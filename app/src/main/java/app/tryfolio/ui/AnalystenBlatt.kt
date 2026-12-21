package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import app.tryfolio.engine.AnalystenKarteText
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AnalystenDaten
import app.tryfolio.AppState
import app.tryfolio.analystData
import app.tryfolio.houseCountertrend
import app.tryfolio.cachedHouseCountertrend
import app.tryfolio.data.Quote
import app.tryfolio.engine.AnalystenHalter
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.engine.Haeuserliste
import app.tryfolio.engine.KurszielLage
import app.tryfolio.market.Halter
import app.tryfolio.engine.AnalystenAnzeige
import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import kotlin.math.abs

// Analysts on the security page (5.92): at the top under „Chancen und Risiken“ the recommendation with price target, a tap
// opens the sheet with distribution, individual firms, their track record and the adjusted assessment.

// Card with recommendation, number of assessments and price target. The price target is in the page's currency (like price and
// valuation models), the sheet shows the original currency. A tap on the card opens the sheet.
@Composable
internal fun AnalystCard(p: MarketApi.Profile, quote: Quote?, seite: SeitenWaehrung, onClick: () -> Unit) {
    val zielWaehrung = quote?.nativeCurrency ?: ""
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick).padding(16.dp),
    ) {
        Text(S.analysts, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        // Under three assessments no „klare“ recommendation: the level is simply named
        val stufeRichtung = AnalystenAnzeige.directionOf(p.recommendation)
        val wenige = AnalystenAnzeige.displayForm(p.analystCount) == AnalystenAnzeige.Form.WENIGE && stufeRichtung != null
        Text(
            if (wenige) Korrektur081Texte.t(when (stufeRichtung) { 1 -> "an.kaufen"; 0 -> "an.halten"; else -> "an.verkaufen" })
            else S.recommendation(p.recommendation),
            style = MaterialTheme.typography.titleMedium,
            lineHeight = 26.sp,
        )
        // Line 2: number of assessments and price target, normal and grey; if it does not fit, it wraps at the separator
        // Number and short unit (percent, currency) stay together (non-breaking spaces); words may wrap
        val zahl = if (p.analystCount > 0) Runde2Texte.t(if (p.analystCount == 1) "an.zahl1" else "an.zahl", p.analystCount.toString()) else null
        val zielText = if (p.targetPrice > 0) AnalystenKarteText.keepTogether(Runde2Texte.t("an.zielkurz", seite.priceFor(p.targetPrice, zielWaehrung))) else null
        val teile = listOfNotNull(zahl, zielText)
        if (teile.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            DotSeparated(teile, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val nativePrice = quote?.nativePrice ?: 0.0
        if (p.targetPrice > 0 && nativePrice > 0) {
            Spacer(Modifier.height(4.dp))
            // Always the same basis as in the comparison and in the report: distance of the target to the price, both in the trading currency,
            // in percent of the price
            val potential = AnalystenKarteText.distancePercent(p.targetPrice, nativePrice)
            val richtung = if (abs(potential) < 0.05) 0 else if (potential > 0) 1 else -1
            TargetGapRow(if (richtung == 0) 0.0 else potential, AnalystenKarteText.keepTogether(S.toTargetPosition(Fmt.pct(abs(potential), 1), richtung)))
        }
        // Data provider, number of analysts and date are in the analyst sheet, not again on the card
    }
}

// Distance to the price target: triangle and text like ChangeValue, but the text may wrap („bis zum Kursziel“ into the next line)
// instead of being cut off. The number with unit stays together.
@Composable
private fun TargetGapRow(change: Double, text: String) {
    val tint = LocalSignal.current.forChange(change)
    val zeile = 20.sp
    val zeileDp = with(androidx.compose.ui.platform.LocalDensity.current) { zeile.toDp() }
    Row(verticalAlignment = Alignment.Top) {
        if (change != 0.0) {
            Box(Modifier.height(zeileDp), contentAlignment = Alignment.Center) { DirectionTriangle(change, width = 9.dp, color = tint) }
            Spacer(Modifier.width(5.4.dp))
        }
        Text(text, style = MaterialTheme.typography.titleSmall, color = tint, lineHeight = zeile)
    }
}

// Parts of a line with „·“ in between. If the line does not fit, each part is entirely on its own line and the „·“ is omitted,
// so that neither a value is torn apart nor a „·“ stands at the end or start of a line.
@Composable
private fun DotSeparated(teile: List<String>, style: androidx.compose.ui.text.TextStyle, color: Color) {
    if (teile.size < 2) { Text(teile.first(), style = style, color = color, lineHeight = 26.sp); return }
    Layout(content = {
        Text(teile[0], style = style, color = color, lineHeight = 26.sp)
        Text(" ", style = style, color = color, lineHeight = 26.sp)
        Text(teile[1], style = style, color = color, lineHeight = 26.sp)
    }) { m, c ->
        val breite = c.maxWidth
        val luecke = 6.dp.roundToPx()
        val lose = Constraints(maxWidth = breite)
        val a = m[0].measure(lose)
        val punkt = m[1].measure(Constraints())
        val b = m[2].measure(lose)
        if (a.width + punkt.width + b.width + 2 * luecke <= breite) {
            layout(breite, maxOf(a.height, b.height)) {
                a.placeRelative(0, 0)
                punkt.placeRelative(a.width + luecke, 0)
                b.placeRelative(a.width + 2 * luecke + punkt.width, 0)
            }
        } else {
            layout(breite, a.height + b.height) {
                a.placeRelative(0, 0)
                b.placeRelative(0, a.height)
            }
        }
    }
}

// Row with data provider, figure and date for third-party analyst values.
private fun analystSourceText(anzahl: Int, haeuser: Boolean, stand: Long): String =
    app.tryfolio.engine.AnalystenNennung.zeile(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, anzahl, haeuser, stand) { Fmt.date(it) }

// Colours of the five levels from strong buy (+2) to strong sell (-2).
@Composable
private fun bucketColor(s: Int): Color {
    val signal = LocalSignal.current
    return when (s) {
        // Clearer colours: strong green and lighter green, hold in yellow (not grey), lighter red and strong red
        2 -> signal.up
        1 -> androidx.compose.ui.graphics.lerp(signal.up, Color.White, 0.4f)
        0 -> signal.warn
        -1 -> androidx.compose.ui.graphics.lerp(signal.down, Color.White, 0.4f)
        else -> signal.down
    }
}

// Sheet with all details on the analysts.
@Composable
internal fun AnalystSheet(
    state: AppState, symbol: String, name: String, profile: MarketApi.Profile?, seite: SeitenWaehrung,
    // Routes for the practice suggestion under „Im Preis?“ (5.92), without none
    oeffnen: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var daten by remember(symbol) { mutableStateOf<AnalystenDaten?>(null) }
    var geladen by remember(symbol) { mutableStateOf(false) }
    LaunchedEffect(symbol) { daten = runCatching { state.analystData(symbol, profile?.country) }.getOrNull(); geladen = true }
    // Largest holders and price on the reporting date (5.94): do the firms hold the stock themselves?
    var halter by remember(symbol) { mutableStateOf<Halter.Daten?>(null) }
    var seitStichtag by remember(symbol) { mutableStateOf<Map<Long, Double>>(emptyMap()) }
    LaunchedEffect(symbol) {
        val h = state.holdersFor(symbol) ?: return@LaunchedEffect
        halter = h
        val kurse = state.dailyCloses(symbol)
        val jetzt = kurse.lastOrNull()?.close ?: return@LaunchedEffect
        seitStichtag = h.halter.map { it.stichtag }.distinct().mapNotNull { t ->
            app.tryfolio.engine.PortfolioTools.closeAt(kurse, t)?.takeIf { it > 0 }?.let { t to (jetzt / it - 1) * 100 }
        }.toMap()
    }
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val rangliste = rememberBrokerList().second
    // [0.88] Firms that traded against their own recommendation (13F): one line under the firm
    var gegenlauf by remember(symbol) { mutableStateOf(cachedHouseCountertrend(symbol)) }
    LaunchedEffect(symbol) { gegenlauf = runCatching { state.houseCountertrend(symbol, profile?.country) }.getOrDefault(gegenlauf) }
    ValuationDetailSheet(S.analysts, name, onDismiss) {
        val d = daten
        if (d == null) {
            RevisionsSection(profile)
            ToolNote(if (geladen) S.anKeineDaten else S.anLaedt)
            return@ValuationDetailSheet
        }
        val zielWaehrung = quotes[d.quelle]?.nativeCurrency ?: quotes[symbol]?.nativeCurrency.orEmpty()
        d.verlauf.verteilung.firstOrNull { it.periode == "0m" }?.takeIf { it.summe > 0 }?.let { v ->
            SectionHeader(S.anVerteilung)
            DistributionBar(v)
            DotSeparatedText(analystSourceText(v.summe, false, d.stand), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            val vorher = d.verlauf.verteilung.firstOrNull { it.periode == "-3m" }?.mittel
            val jetzt = v.mittel
            if (vorher != null && jetzt != null) {
                Text(
                    S.anComparison(jetzt - vorher), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
        }
        // Range of price targets: lowest, median and highest target against the price, plus upgrades and downgrades
        val kursNativ = quotes[symbol]?.nativePrice ?: 0.0
        val zWaehrung = quotes[symbol]?.nativeCurrency.orEmpty()
        val spanne = profile?.let { KurszielLage.situationOf(kursNativ, it.targetLow, it.targetHigh, it.mehr.kurszielMedian.takeIf { m -> m > 0 } ?: it.targetPrice.takeIf { m -> m > 0 }) }
        // First the number of the signals line (30 days), below it the longer view (90 days), both with the same counting
        val jetzt = System.currentTimeMillis()
        val kurz = app.tryfolio.engine.Signale.recentRatingChanges(d.verlauf.urteile, jetzt)
        val lang = app.tryfolio.engine.Signale.recentRatingChanges(d.verlauf.urteile, jetzt, 90)?.takeIf { it != kurz }
        if (spanne != null || kurz != null || lang != null) SectionHeader(S.vbKursziele)
        if (spanne != null) {
            PriceTargetRange(
                spanne, seite.priceFor(spanne.tief, zWaehrung), spanne.median?.let { seite.priceFor(it, zWaehrung) },
                seite.priceFor(spanne.hoch, zWaehrung), seite.priceFor(spanne.kurs, zWaehrung),
            )
            DotSeparatedText(analystSourceText(profile?.analystCount ?: 0, false, profile?.analystenStand ?: 0L), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        listOfNotNull(kurz?.let { app.tryfolio.engine.Signale.STUFUNG_TAGE to it }, lang?.let { 90 to it }).forEach { (tage, st) ->
            Text(
                S.vbGrades(tage, st.hoch, st.ab), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        // [0812] Mean price target of the firms today and 3, 6 and 12 months ago (firms with spelling variants merged)
        TargetHistoryRows(remember(d) { app.tryfolio.engine.KurszielVerlauf.cumulativeLevels(d.verlauf.urteile, java.time.LocalDate.now()) }) { seite.priceFor(it, zWaehrung) }
        // [0912] Mean price target from about one month ago from the local storage (grows with use)
        // The same mean as the "heute" line above (firms), without verdicts the mean target from Yahoo
        val hausMittel = remember(d) { app.tryfolio.engine.KurszielVerlauf.cumulativeLevels(d.verlauf.urteile, java.time.LocalDate.now()).firstOrNull { it.monateZurueck == 0 }?.mittel }
        versionLookback(state, if (hausMittel != null) "kzh:$symbol" else "kz:$symbol", hausMittel ?: profile?.targetPrice?.takeIf { it > 0 }) { seite.priceFor(it, zWaehrung) }?.let { r ->
            VersionNoteText(app.tryfolio.i18n.Versionen0912Texte.t("kursziel", app.tryfolio.i18n.Versionen0912Texte.beforeThat(r.tage, r.text)))
        }
        // [0.83] Estimate revisions (come from the profile, even without verdicts of the firms)
        RevisionsSection(profile)
        // Priced in? (5.92): run since the latest upgrade or downgrade
        AnalystsPricedIn(state, d, profile?.country, oeffnen)
        val b = d.bilanz
        if (b == null) {
            if (d.verlauf.urteile.isEmpty()) ToolNote(S.anNurUs)
            return@ValuationDetailSheet
        }
        // Adjusted assessment: firms weighted by hit rate, age and herd
        SectionHeader(S.anBereinigt)
        // All firms against weighted in two columns, the values are in fixed columns per row
        val roh = b.roh
        val ber = b.bereinigt
        if (roh != null || ber != null) {
            // Buy green, hold yellow, sell red (0.84)
            val zeilen = buildList {
                add(Triple(S.anStufeZeile, listOf(roh, ber).map { w -> if (w == null) "–" else S.anLevel(Analystenbilanz.levelFrom(w)) },
                    listOf(roh, ber).map { w -> w?.let { bucketColor(Analystenbilanz.levelFrom(it)) } }))
                add(Triple(S.anMittelwert, listOf(roh, ber).map { w -> if (w == null) "–" else Fmt.num(w, 1) }, emptyList<Color?>()))
                if (b.zielRoh != null && b.zielBereinigt != null) {
                    add(Triple(S.anZiel, listOf(seite.priceFor(b.zielRoh, zielWaehrung), seite.priceFor(b.zielBereinigt, zielWaehrung)), emptyList<Color?>()))
                }
            }
            ColumnTable(listOf(S.anAllFirms(b.aktive), S.anSpalteGewichtet), zeilen)
            DotSeparatedText(analystSourceText(b.aktive, true, d.stand), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            // The stock page states the mean of all estimates, this table that of the firms' latest verdicts
            if (b.zielRoh != null && b.zielZahl > 0) {
                val seiteZiel = profile?.takeIf { it.targetPrice > 0 && it.analystCount > 0 }
                Text(
                    if (seiteZiel != null) Runde2Texte.t(
                        "an.zielQuelle", seite.priceFor(seiteZiel.targetPrice, zielWaehrung), seiteZiel.analystCount.toString(), b.zielZahl.toString(),
                    ) else Runde2Texte.t("an.zielHaeuser", b.zielZahl.toString()),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }
        b.gesamt.getOrNull(b.horizont)?.let { (t, n) ->
            val signal = LocalSignal.current
            val quoten = b.gesamt.map { (tt, nn) -> if (nn > 0) tt * 100.0 / nn else null }
            ColumnTable(
                listOf(S.rangeLabel(app.tryfolio.data.Range.M3), S.rangeLabel(app.tryfolio.data.Range.M6), S.rangeLabel(app.tryfolio.data.Range.Y1)),
                listOf(Triple(S.anTrefferZeile, quoten.map { q -> if (q == null) "–" else Fmt.pct(q, 0) }, quoten.map { q -> if (q == null) null else if (q >= 55) signal.up else if (q <= 45) signal.down else null })),
                spalte = 64.dp, zentriert = true,
            )
            Text(
                S.anHitSentence(Fmt.pct(t * 100.0 / n, 0), n, Analystenbilanz.HORIZONTE[b.horizont] / 21, d.indexName, b.wenigAussagekraft),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        NoteInfo(S.anNote(Fmt.pct(b.herdenAnteil * 100, 0)))

        // Firms: current stance, price target and track record
        SectionHeader(S.anHaeuser)
        var alle by remember(symbol) { mutableStateOf(false) }
        val liste = if (alle) b.haeuser else b.haeuser.take(12)
        val bestaende = halter?.halter.orEmpty()
        // [0812] Verdicts per firm (spelling variants merged), a tap on the firm shows the earlier ones
        val nachHaus = remember(d) { app.tryfolio.engine.KurszielVerlauf.ratingsByFirm(d.verlauf.urteile).associate { app.tryfolio.engine.KurszielVerlauf.houseKeys(it.first) to it.second } }
        liste.forEachIndexed { zi, h ->
            val e = AnalystenHalter.fittingOnes(h.name, bestaende)
            WithDivider(zi > 0) { BrokerRow(h, seite, zielWaehrung, e?.let { it to seitStichtag[it.stichtag] }, rangliste?.findHits(h.name), gegenlauf.firstOrNull { f -> app.tryfolio.engine.HausListe.isSameAs(h.name, f.haus) }, nachHaus[app.tryfolio.engine.KurszielVerlauf.houseKeys(h.name)].orEmpty()) }
        }
        if (b.haeuser.size > 12) {
            Text(
                if (alle) S.less else S.bbAll(b.haeuser.size), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
                modifier = Modifier.textClick(20.dp) { alle = !alle }.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
        if (bestaende.isNotEmpty()) {
            val treffer = b.haeuser.count { AnalystenHalter.fittingOnes(it.name, bestaende) != null }
            if (treffer > 0) NoteInfo(S.anHalterHinweis) else ToolNote(S.anNoHolders(bestaende.size))
        }
        rangliste?.let { BrokerRankingSection(it) }
        DisclosureRow(0L)
    }
}

// Small table: header with one column each, before it the label of the row. Values are on one line on the right in fixed
// columns, the label wraps. The optional colours belong to the values row by row.
@Composable
private fun ColumnTable(kopf: List<String>, zeilen: List<Triple<String, List<String>, List<Color?>>>, spalte: androidx.compose.ui.unit.Dp = 112.dp, zentriert: Boolean = false) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Centred (hit rate): header and value are centred above each other (0.84)
    val ausrichtung = if (zentriert) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.End
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.weight(1f))
            kopf.forEach { k ->
                Text(k, style = MaterialTheme.typography.bodySmall, color = grau, textAlign = ausrichtung, modifier = Modifier.width(spalte))
            }
        }
        zeilen.forEach { (name, werte, farben) ->
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                Text(name, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.weight(1f))
                werte.forEachIndexed { i, w ->
                    Text(
                        w, style = MaterialTheme.typography.bodyMedium, color = farben.getOrNull(i) ?: MaterialTheme.colorScheme.onSurface,
                        textAlign = ausrichtung, maxLines = 1, softWrap = false, modifier = Modifier.width(spalte),
                    )
                }
            }
        }
    }
}

// Distribution as one bar of five parts, below it the numbers per level.
@Composable
private fun DistributionBar(v: Analystenbilanz.Verteilung) {
    val teile = listOf(2 to v.starkKaufen, 1 to v.kaufen, 0 to v.halten, -1 to v.verkaufen, -2 to v.starkVerkaufen)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).height(10.dp).clip(RoundedCornerShape(5.dp))) {
        teile.filter { it.second > 0 }.forEach { (s, n) -> Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(bucketColor(s))) }
    }
    teile.forEach { (s, n) ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(bucketColor(s)))
            Spacer(Modifier.width(8.dp))
            Text(S.anLevel(s), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(n.toString(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
        }
    }
}

// One firm: name, current rating, date with upgrade or downgrade and price target, track record.
@Composable
private fun BrokerRow(h: Analystenbilanz.Haus, seite: SeitenWaehrung, zielWaehrung: String, halt: Pair<Halter.Eintrag, Double?>? = null, rang: Haeuserliste.Haus? = null, fall: app.tryfolio.engine.HausGegenlauf.Fall? = null, frueher: List<Analystenbilanz.Urteil> = emptyList()) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val u = h.letztes
    var frueherOffen by remember(h.name) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().then(if (frueher.size > 1) Modifier.clickable { frueherOffen = !frueherOffen } else Modifier).padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(h.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            val s = h.stufe ?: Analystenbilanz.levelOf(u.nach)
            Text(
                s?.let { S.anLevel(it) } ?: u.nach.ifBlank { "–" }, style = MaterialTheme.typography.titleSmall,
                color = if (h.stufe == null) grau else s?.let { bucketColor(it) } ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1, softWrap = false,
            )
        }
        // Upgrade or downgrade at the last verdict in words.
        val zeile = buildList {
            add(Fmt.date(u.zeit))
            when (u.aktion) {
                "up" -> add(S.anHochgestuft)
                "down" -> add(S.anAbgestuft)
            }
            if (u.ziel > 0) add(S.anPriceTarget(seite.priceFor(u.ziel, zielWaehrung)))
            if (h.stufe == null) add(S.anVeraltet)
        }.joinToString("  ")
        DotSeparatedText(zeile, color = grau)
        // The firm's hit share over all stocks of the ranking
        rang?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(S.hrHausLabel, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                val signal = LocalSignal.current
                Text(
                    Fmt.pct(it.quote * 100, 0), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
                    color = if (it.quote >= 0.55) signal.up else if (it.quote <= 0.45) signal.down else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(8.dp))
                Text(S.hrRatings(Fmt.num(it.urteile.toDouble(), 0)), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
            }
        }
        DotSeparatedText(
            if (h.bewertet < Analystenbilanz.MIN_URTEILE) S.anTooFew(h.bewertet)
            else S.anHits(h.treffer.map { (t, n) -> if (n > 0) "$t/$n" else "–" }, Fmt.pct(h.geschrumpft * 100, 0)),
            color = grau,
        )
        if (h.widerspruch) Text(S.anWiderspruch, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn)
        // [0.88] The firm traded against its recommendation in the same or following quarter (13F)
        fall?.let { f ->
            Text(
                app.tryfolio.i18n.Gegenlauf0712Texte.t(
                    when { f.kauft && f.ausgestiegen -> "zeile.aus"; f.kauft -> "zeile.minus"; f.prozent == null -> "zeile.neu"; else -> "zeile.plus" },
                    app.tryfolio.engine.HausGegenlauf.quarterName(f.stichtag).orEmpty(), f.prozent?.let { Fmt.pct(kotlin.math.abs(it), 0) }.orEmpty(),
                ),
                style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
            )
        }
        // [0812] Earlier verdicts of the firm (newest first, without the last one)
        if (frueherOffen) {
            Text(app.tryfolio.i18n.MarktDaten0812Texte.t("haus.frueher"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(top = 6.dp))
            frueher.drop(1).take(6).forEach { f ->
                DotSeparatedText(listOfNotNull(Fmt.date(f.zeit), Analystenbilanz.levelOf(f.nach)?.let { S.anLevel(it) } ?: f.nach.ifBlank { null }, if (f.ziel > 0) S.anPriceTarget(seite.priceFor(f.ziel, zielWaehrung)) else null).joinToString("  "), color = grau)
            }
        }
        // The firm's own holding according to the latest filing, with price change since the reference date (5.94)
        halt?.let { (e, seit) ->
            Text(
                S.anHolds(Fmt.pct(e.anteil, 2), "", Fmt.date(e.stichtag), seit?.let { Fmt.signedPct(it, 0) }),
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    seit == null -> grau
                    seit >= 0 -> LocalSignal.current.up
                    else -> LocalSignal.current.down
                },
            )
        }
    }
}
