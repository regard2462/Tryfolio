package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.Depotzerlegung
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Portfolioverlauf.Waehrung
import app.tryfolio.market.Reihe
import kotlin.math.abs

// This many of the latest trades show portfolio history and orders; all are in the activity view.
internal const val GESCHAEFTE_GEZEIGT = 5

// Bookings that count as purchase or sale in the portfolio history.
private val HANDEL = setOf(TxType.BUY, TxType.SELL, TxType.KNOCKOUT, TxType.EXPIRY)

// Purchase and sale marks of the own portfolio: per day and direction one mark with the securities and amounts.
fun ownTradeMarkers(transaktionen: List<Transaction>, jetzt: Long = System.currentTimeMillis(), verdeckt: Boolean = false): List<Marke> =
    transaktionen.filter { it.type in HANDEL && it.qty > 0 }
        // On the curves of the first days (fine points) one mark per quarter hour, otherwise per day
        .groupBy { Triple(Depotzerlegung.utcDayStart(it.ts), it.bestandsDelta > 0, app.tryfolio.engine.Runde9bLogik.markerSlot(it.ts, jetzt)) }
        .map { (k, l) ->
            val (tag, kauf, _) = k
            val werte = l.groupBy { it.title }.map { (n, h) -> n to h.sumOf { it.qty * it.price } }.sortedByDescending { it.second }
                .joinToString(", ") { (n, b) -> if (verdeckt) n else "$n ${Fmt.money(b)}" }
            val datum = Fmt.date(tag + 12 * 3_600_000L)
            Marke(l.minOf { it.ts }, if (kauf) S.pvMarkBuys(datum, werte) else S.pvMarkSells(datum, werte), kauf)
        }.sortedBy { it.t }

// Portfolio history: curve of the own portfolio with purchase and sale marks, plus the largest rises and
// falls with the positions driving them, the result per security and the own trades in the selected period.
// imBlatt: in the sheet above analytics, with a title instead of a back arrow; the sheet handles swiping away.
@Composable
fun PortfolioHistoryScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, imBlatt: Boolean = false, startAbschnitt: String? = null) =
    ProvideHiddenAmounts(state) { PortfolioHistoryContent(state, onBack, onOpen, imBlatt, startAbschnitt) }

@Composable
private fun PortfolioHistoryContent(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, imBlatt: Boolean, startAbschnitt: String?) {
    val account by state.account.collectAsStateWithLifecycle()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val signal = LocalSignal.current

    var reihe by remember { mutableStateOf<Reihe?>(null) }
    var zerlegung by remember { mutableStateOf<AppState.Zerlegung?>(null) }
    // In the sheet scroll position and selection stay when it returns after an opened page
    val liste = if (imBlatt) rememberSheetListState("analytics-verlauf", "liste", bereit = zerlegung != null) else rememberLazyListState()
    var laedt by remember { mutableStateOf(true) }
    LaunchedEffect(account.transactions.size, account.positions.size) {
        laedt = true
        reihe = runCatching { VerlaufLader.seriesOf(state, VerlaufLader.DEPOT)?.first }.getOrNull()
        zerlegung = runCatching { state.portfolioBreakdown() }.getOrNull()
        laedt = false
    }
    var von by remember { mutableLongStateOf(0L) }
    var bis by remember { mutableLongStateOf(Long.MAX_VALUE) }
    var raster by (if (imBlatt) rememberSheetValue("analytics-verlauf", "raster", Depotzerlegung.Raster.TAG) else rememberSaveable { mutableStateOf(Depotzerlegung.Raster.TAG) })
    var offen by (if (imBlatt) rememberSheetValue("analytics-verlauf", "offen", "") else rememberSaveable { mutableStateOf("") })
    var alleWerte by (if (imBlatt) rememberSheetValue("analytics-verlauf", "alle", false) else rememberSaveable { mutableStateOf(false) })
    // Jump to a section (key of the list entry) as soon as the list is there
    var startErledigt by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(zerlegung != null, startAbschnitt) {
        if (!startErledigt && startAbschnitt != null && zerlegung != null) { startErledigt = true; liste.scrollToKey(startAbschnitt) }
    }
    val verdeckt = LocalBetraegeVerdeckt.current
    val marken = remember(account.transactions, verdeckt) { ownTradeMarkers(account.transactions, verdeckt = verdeckt) }
    // With purchases in the portfolio an empty history is a lack of prices, not "Noch keine Kaeufe" (no purchases yet)
    val hatKaeufe = account.transactions.any { it.type in HANDEL && it.qty > 0 }
    val leerSatz = if (!hatKaeufe) S.dvNone else app.tryfolio.i18n.Runde12Texte.t(
        when (app.tryfolio.engine.Runde12.groundFor(state.market.isOffline(), app.tryfolio.engine.Quellenwahl.isMainSourceOff())) {
            app.tryfolio.engine.Runde12.Grund.NETZ -> "dv.netz"; app.tryfolio.engine.Runde12.Grund.QUELLE_AUS -> "dv.aus"; app.tryfolio.engine.Runde12.Grund.UNBEKANNT -> "dv.ohne"
        },
        app.tryfolio.i18n.Runde12Texte.sourceNameOf(app.tryfolio.engine.Quellenrang.Q.YAHOO),
    )

    val z = zerlegung
    // If the period begins with the portfolio (Max), everything counts; the curve only starts on the day after the first purchase
    val ab = remember(z, von) {
        val erster = z?.tage?.firstOrNull()?.beginn ?: 0L
        if (von <= erster + Depotzerlegung.TAG) 0L else Depotzerlegung.utcDayStart(von)
    }
    val tage = remember(z, ab, bis) { z?.tage?.filter { it.beginn >= ab && it.beginn <= bis }.orEmpty() }
    // Per grid the three largest rises and falls
    val bewegungen = remember(tage) {
        Depotzerlegung.Raster.entries.map { r ->
            val abschnitte = Depotzerlegung.comexSections(tage, r)
            Depotzerlegung.largestSegments(abschnitte, 3, anstieg = true) to Depotzerlegung.largestSegments(abschnitte, 3, anstieg = false)
        }
    }
    val summen = remember(tage) { Depotzerlegung.totalOf(tage) }
    val geschaefte = remember(account.transactions, ab, bis) {
        account.transactions.filter { it.type in HANDEL && it.qty > 0 && it.ts >= ab && it.ts <= bis }.sortedByDescending { it.ts }
    }
    val name = { k: String -> z?.namen?.get(k) ?: k }
    // While dragging through the graph: only the day under the finger, with the securities that moved it
    val jeTag = remember(z) { z?.tage?.associateBy { it.beginn }.orEmpty() }
    val handelJeTag = remember(account.transactions) {
        account.transactions.filter { it.type in HANDEL && it.qty > 0 }.groupBy { Depotzerlegung.utcDayStart(it.ts) }
    }

    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .then(if (imBlatt) Modifier else Modifier.sheetDismiss(dismiss) { !liste.canScrollBackward }),
        state = liste,
    ) {
        if (imBlatt) item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.pvTitle, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                PortfolioImageButton(state, reihe, ab, bis)
            }
        } else item { ScreenHeader(S.pvTitle, null, onBack, trailing = { PortfolioImageButton(state, reihe, ab, bis) }) }
        item {
            PortfolioChartCard(
                state, titel = Runde2Texte.t("dv.wertpapiere"), haupt = reihe?.let { it to Waehrung.EUR }, laedt = laedt && reihe == null,
                hinweis = S.ptTimeWeightedHint + " " + app.tryfolio.i18n.Runde6Texte.t("rendite.unter"), eigener = VerlaufLader.DEPOT, marken = marken,
                standardZeitraum = VerlaufZeitraum.MAX, leerText = leerSatz, onZeitraum = { von = it },
                eigenerZeitraum = true, onEnde = { bis = it },
                onJahr = { state.jumpTo(app.tryfolio.data.WidgetZiel.PERFORMANCE) },
                erklaerung = { t ->
                    val tag = Depotzerlegung.utcDayStart(t)
                    DayExplanation(jeTag[tag], handelJeTag[tag].orEmpty(), name)
                },
            )
        }
        if (z == null) {
            item {
                Text(if (laedt) S.pvLoading else leerSatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
            }
            return@LazyColumn
        }

        // Largest rises and falls with their causes
        item { SectionHeader(S.dvMoves) }
        item {
            // Day, week, month in the timeline as in the chart, without pills and without swiping
            TimeBar(
                Depotzerlegung.Raster.entries.map { S.dvGrid(it.name) }, selected = raster.ordinal,
                onSelect = { raster = Depotzerlegung.Raster.entries[it] }, modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        // Days with a purchase calculate from the purchase price, the curve above from its first price after it
        if (tage.any { it.zufluss > 0.0 }) item(key = "bew-hinweis") {
            Text(app.tryfolio.i18n.Runde9bTexte.t("dv.bewegungenKauf"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp))
        }
        listOf(true, false).forEach { hoch ->
            item(key = "kopf-$hoch") {
                Text(if (hoch) S.dvRises else S.dvDrops, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 2.dp))
            }
            val je = bewegungen.map { if (hoch) it.first else it.second }
            val r = raster
            val zeilen = je[r.ordinal]
            if (zeilen.isEmpty()) item(key = "leer-$hoch") {
                Text(S.dvNoMoves, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            items(zeilen.size, key = { i -> "b-$hoch-${r.name}-$i" }) { i ->
                val a = zeilen[i]
                val id = "$hoch-${r.name}-${a.beginn}"
                WithDivider(i > 0) { PortfolioMoveRow(a, r, name, offen == id) { offen = if (offen == id) "" else id } }
            }
        }

        // Result per security in the period
        if (summen.isNotEmpty()) {
            item { SectionHeader(S.dvContrib) }
            val groesst = summen.maxOf { abs(it.second) }
            itemsIndexed(if (alleWerte) summen else summen.take(8), key = { _, it -> "w-" + it.first }) { zi, (k, betrag) ->
                val zusatz = when {
                    k in z.geschaetzt -> S.dvEstimated
                    k in z.imDepot -> S.dvHeld
                    else -> S.copySold
                }
                WithDivider(zi > 0) {
                Column(
                    Modifier.fillMaxWidth().clickable { z.symbole[k]?.let(onOpen) }.padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InstrumentLogo(state, z.symbole[k] ?: k, name(k), size = 28)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            NameText(name(k), style = MaterialTheme.typography.bodyMedium)
                            Text(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ChangeValue(betrag, maskedSignedMoney(betrag), style = MaterialTheme.typography.bodyMedium)
                    }
                    Balken(abs(betrag) / groesst, if (betrag >= 0) signal.up else signal.down)
                }
                }
            }
            // Arrow shows the effect (down to expand, up to collapse), text in the page margin
            if (summen.size > 8) item { ListArrow(alleWerte, label = if (alleWerte) S.dvFewer else S.dvAll(summen.size)) { alleWerte = !alleWerte } }
        }

        // Closed sales and the same money in the index
        item(key = "markt") { Column(Modifier.fillMaxWidth()) { MarketComparisonParts(state, onOpen) } }

        // Own purchases and sales in the period
        if (geschaefte.isNotEmpty()) {
            item { SectionHeader(S.dvTrades) }
            itemsIndexed(geschaefte.take(GESCHAEFTE_GEZEIGT), key = { _, it -> "g-" + it.id }) { zi, t ->
                // Units into the portfolio: purchase, buyback and offsetting of a sold option
                val kauf = t.bestandsDelta > 0
                WithDivider(zi > 0) {
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(t.symbol.ifBlank { t.posKey }) }.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(28.dp)) { DirectionTriangle(if (kauf) 1.0 else -1.0, color = if (kauf) signal.up else signal.down) }
                    Column(Modifier.weight(1f)) {
                        NameText(t.title.ifBlank { t.symbol }, style = MaterialTheme.typography.bodyMedium)
                        DotSeparatedText(
                            tradeKindLabel(t) + "  " + Fmt.date(t.ts) + "  " + S.dvQtyAt(Fmt.qty(t.qty), Fmt.exchangeRateText(t.symbol, t.price, t.derivative != null, t.ts)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(maskedMoney(t.qty * t.price * app.tryfolio.engine.VerkaufTagKurs.factorOn(t.ts)), style = MaterialTheme.typography.bodyMedium)
                }
                }
            }
            // All trades are in the activity view under trading
            item { NavRow(S.dp("dv.alle")) { onOpen(SEITEN_PRAEFIX + AKTIVITAET_HANDEL) } }
        }

        item {
            NoteInfo(S.dvNote)
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

// Explanation below the graph while dragging: the day's change, the at most two securities that drove
// it, and that day's purchases and sales with names only.
@Composable
private fun DayExplanation(tag: Depotzerlegung.Tag?, handel: List<Transaction>, name: (String) -> String) {
    val verdeckt = LocalBetraegeVerdeckt.current
    val signal = LocalSignal.current
    val leise = MaterialTheme.colorScheme.onSurfaceVariant
    val a = tag?.let { Depotzerlegung.Abschnitt(it.beginn, it.beginn + Depotzerlegung.TAG - 1, it.je, it.wertVorher) }
    if (a != null && abs(a.summe) >= 0.01) {
        val hoch = a.summe >= 0
        val farbe = if (hoch) signal.up else signal.down
        // The header shows the point under the finger, this line the whole day; with a purchase the day counts from the purchase price
        Text(
            app.tryfolio.i18n.Runde9bTexte.t(app.tryfolio.engine.Runde9bLogik.dayHeaderKey(tag?.zufluss ?: 0.0)) + " " +
                maskedSignedMoney(a.summe) + (a.prozent?.let { "  " + Fmt.signedPct(it, 2) } ?: ""),
            style = MaterialTheme.typography.bodyMedium, color = farbe,
        )
        val haupt = Depotzerlegung.crashCauses(a).filter { if (hoch) it.second > 0 else it.second < 0 }.take(2)
        if (haupt.isNotEmpty()) Text(
            S.dvBy(haupt.joinToString(", ") { (k, v) -> name(k) + " " + (if (verdeckt) hiddenAmountPlaceholder() else Fmt.signedMoney(v)) }),
            style = MaterialTheme.typography.bodySmall, color = leise,
        )
    }
    fun shortForm(namen: List<String>) =
        namen.take(2).joinToString(", ") + if (namen.size > 2) " " + S.dvAndMore(namen.size - 2) else ""
    val kaeufe = handel.filter { it.bestandsDelta > 0 }.map { it.title.ifBlank { it.symbol } }.distinct()
    val verkaeufe = handel.filter { it.bestandsDelta <= 0 }.map { it.title.ifBlank { it.symbol } }.distinct()
    if (kaeufe.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
        DirectionTriangle(1.0, color = signal.up)
        Spacer(Modifier.width(6.dp))
        Text(S.dvDayBuy(shortForm(kaeufe)), style = MaterialTheme.typography.bodySmall, color = signal.up)
    }
    if (verkaeufe.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
        DirectionTriangle(-1.0, color = signal.down)
        Spacer(Modifier.width(6.dp))
        Text(S.dvDaySell(shortForm(verkaeufe)), style = MaterialTheme.typography.bodySmall, color = signal.down)
    }
}

// A rise or fall: period, result and the securities that drove it; expanded all securities.
@Composable
private fun PortfolioMoveRow(
    a: Depotzerlegung.Abschnitt,
    raster: Depotzerlegung.Raster,
    name: (String) -> String,
    offen: Boolean,
    onClick: () -> Unit,
) {
    val signal = LocalSignal.current
    val verdeckt = LocalBetraegeVerdeckt.current
    val hoch = a.summe >= 0
    val farbe = if (hoch) signal.up else signal.down
    val mitte = a.beginn + 12 * 3_600_000L
    val wann = when (raster) {
        Depotzerlegung.Raster.TAG -> Fmt.date(mitte)
        Depotzerlegung.Raster.WOCHE -> S.dvWeek(Fmt.date(mitte))
        Depotzerlegung.Raster.MONAT -> java.time.Instant.ofEpochMilli(mitte).atZone(java.time.ZoneOffset.UTC)
            .let { Fmt.monthYear(java.time.YearMonth.of(it.year, it.monthValue)) }
        Depotzerlegung.Raster.QUARTAL -> java.time.Instant.ofEpochMilli(mitte).atZone(java.time.ZoneOffset.UTC)
            .let { "Q" + ((it.monthValue - 1) / 3 + 1) + " " + it.year }
        Depotzerlegung.Raster.JAHR -> java.time.Instant.ofEpochMilli(mitte).atZone(java.time.ZoneOffset.UTC).year.toString()
    }
    val ursachen = Depotzerlegung.crashCauses(a)
    val haupt = ursachen.filter { if (hoch) it.second > 0 else it.second < 0 }.take(3)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(28.dp)) { DirectionTriangle(if (hoch) 1.0 else -1.0, color = farbe) }
            Text(wann, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                // Amounts and percent stay on one line
                Text(maskedSignedMoney(a.summe), style = MaterialTheme.typography.bodyMedium, color = farbe, maxLines = 1, softWrap = false)
                a.prozent?.let { Text(Fmt.signedPct(it, 2), style = MaterialTheme.typography.bodySmall, color = farbe, maxLines = 1, softWrap = false) }
            }
        }
        if (haupt.isNotEmpty()) Text(
            S.dvBy(haupt.joinToString(", ") { (k, v) -> name(k) + " " + (if (verdeckt) hiddenAmountPlaceholder() else Fmt.signedMoney(v)) }),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 28.dp, top = 2.dp),
        )
        if (offen) {
            val groesst = ursachen.maxOfOrNull { abs(it.second) } ?: 1.0
            Column(Modifier.padding(start = 28.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ursachen.forEach { (k, v) ->
                    Column {
                        Row {
                            NameText(name(k), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Text(maskedSignedMoney(v), style = MaterialTheme.typography.bodySmall, color = if (v >= 0) signal.up else signal.down)
                        }
                        Balken(abs(v) / groesst, if (v >= 0) signal.up else signal.down)
                    }
                }
            }
        }
    }
}

// Horizontal share bar (0 to 1) in farbe on a grey background.
@Composable
private fun Balken(anteil: Double, farbe: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier.padding(top = 4.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Box(Modifier.fillMaxWidth(anteil.coerceIn(0.01, 1.0).toFloat()).height(4.dp).barFor(farbe))
    }
}
