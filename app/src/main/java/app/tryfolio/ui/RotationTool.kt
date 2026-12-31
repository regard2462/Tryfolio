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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.engine.Handelsstil
import app.tryfolio.engine.Rotation
import app.tryfolio.engine.StrategieLabor
import app.tryfolio.engine.Taktik
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Momentum rotation tool (0.78): key number against buy and hold, history with benchmark index, today's
// selection, below it collapsed securities, rule and the checks of the strategy test. Calculation in engine/Rotation.kt.

private const val JAHR_MS = 365L * 86_400_000L

// Choice and loaded prices stay as long as the app runs.
private object RotationStand {
    var werte by mutableStateOf<List<String>?>(null)
    var ausweich by mutableStateOf<String?>(null)
    var wahl by mutableStateOf(Rotation.Wahl())
    // Years of the period, 0 = whole common price history
    var jahre by mutableStateOf(10)
    var index by mutableStateOf(Portfolioverlauf.MASSSTAEBE.first().id)
    val offen = mutableStateMapOf<String, Boolean>()
    val kerzen = HashMap<String, List<Candle>>()
}

// symbole: securities with prices in the order of d.werte. ohne: securities without usable prices.
private class RotationKurse(val symbole: List<String>, val ausweich: String?, val d: Rotation.Daten?, val ohne: List<String>, val ohneNetz: Boolean, val kuerzeste: String?)

private suspend fun rotationCandles(state: AppState, symbol: String): Pair<List<Candle>, Boolean> {
    RotationStand.kerzen[symbol]?.let { return it to false }
    val (k, ohneNetz) = loadTestCandles(state, symbol)
    if (k.size >= 300) RotationStand.kerzen[symbol] = k
    return k to ohneNetz
}

private fun rotationYearText(v: Double?): String = v?.let { Fmt.signedPct(it * 100, 1) } ?: "–"

private fun rotationMonthsText(m: Int): String = if (m == 1) tacticText("rot.monat1") else tacticText("rot.monate", m.toString())

// Opened from the strategy test: own sheet with title and subtitle as in the tool list.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RotationSheet(state: AppState, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(S.ptTitle(PortfolioTool.ROTATION.name), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            Text(
                S.ptSubtitle(PortfolioTool.ROTATION.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(4.dp))
            RotationTool(state, null)
        }
    }
}

// onOpen: opens a security from the selection; null where the sheet lies above another.
@Composable
internal fun RotationTool(state: AppState, onOpen: ((String) -> Unit)?) {
    val stand = RotationStand
    val signal = LocalSignal.current
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val konto by state.account.collectAsStateWithLifecycle()
    remember(konto.positions) { cacheNames(konto.positions); true }
    val kosten = StrategieLabor.Kosten(settings.spreadStockBps.toDouble())
    val etfAuswahl = remember { Taktik.rotationSelection(Catalog.get().etfs) }
    val eigene = remember(konto.positions, konto.watchlist) {
        Taktik.defaultSelection(
            konto.positions.filter { !it.isDerivative }.map { it.symbol }.filter { Symbols.typeOf(it).directlyTradable },
            konto.watchlist.filter { Symbols.typeOf(it).directlyTradable }, etfAuswahl,
        )
    }
    val werte = stand.werte ?: eigene
    var versuch by remember { mutableStateOf(0) }
    // 1 = add security, 2 = fallback security
    var suche by remember { mutableStateOf(0) }

    val geladen by produceState<RotationKurse?>(null, werte, stand.ausweich, versuch) {
        value = null
        val reihen = HashMap<String, List<Candle>>()
        val ohne = ArrayList<String>()
        var ohneNetz = false
        for (s in werte + listOfNotNull(stand.ausweich)) {
            val (k, netz) = rotationCandles(state, s)
            if (netz) ohneNetz = true
            if (k.size >= 300) reihen[s] = k else ohne += s
        }
        val da = werte.filter { it in reihen }
        val aus = stand.ausweich?.takeIf { it in reihen }
        val d = if (da.size < Rotation.MIN_WERTE) null else withContext(Dispatchers.Default) {
            Rotation.daten(da.map { reihen.getValue(it) }, aus?.let { reihen.getValue(it) })
        }
        value = RotationKurse(da, aus, d, ohne, ohneNetz && d == null, (da + listOfNotNull(aus)).maxByOrNull { reihen.getValue(it).first().t })
    }

    val g = geladen
    val d = g?.d?.takeIf { it.n > 0 }
    val zeit = d?.werte?.first()?.kerzen
    val wahl = stand.wahl.copy(halten = stand.wahl.halten.coerceIn(1, (g?.symbole?.size ?: werte.size).coerceAtLeast(1)))
    // Periods that the common price history allows; 0 = all
    val zeiten = remember(zeit) {
        val vorhanden = if (zeit == null) 0.0 else (zeit.last().t - zeit.first().t) / JAHR_MS.toDouble()
        listOf(3, 5, 10, 20).filter { it <= vorhanden + 0.05 } + 0
    }
    val jahre = stand.jahre.takeIf { it in zeiten } ?: 0
    val berechnet by produceState<List<Rotation.Bericht>?>(null, d, wahl, jahre, kosten) {
        value = null
        if (d == null || zeit == null) return@produceState
        val ab = if (jahre == 0) 0 else StrategieLabor.indexFrom(zeit, zeit.last().t - jahre * JAHR_MS)
        value = withContext(Dispatchers.Default) { listOfNotNull(Rotation.mainReport(d, ab, kosten, wahl)) }
    }
    val bericht = berechnet?.firstOrNull()
    val massstab = Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == stand.index } ?: Portfolioverlauf.MASSSTAEBE.first()
    val index by produceState<StrategieLabor.Ergebnis?>(null, massstab, bericht, kosten) {
        value = null
        val b = bericht ?: return@produceState
        val k = rotationCandles(state, massstab.symbol).first
        value = withContext(Dispatchers.Default) { Rotation.index(k, b.gesamt.verlauf.first().first, b.gesamt.verlauf.last().first, kosten) }
    }

    val farbeRotation = Kategorie.blau
    val farbeHalten = Kategorie.farben.last()
    val farbeIndex = Kategorie.ocker
    when {
        g == null -> ToolNote(S.toolLoading)
        g.ohneNetz -> EmptyHint(S.ohneVerbindung, S.erneutVersuchen to { versuch++ })
        d == null -> ToolNote(tacticText("rot.zuwenigWerte"))
        berechnet == null -> ToolNote(S.toolLoading)
        bericht == null -> ToolNote(tacticText("rot.zuwenig"))
        else -> {
            val rot = bericht.gesamt
            val halten = bericht.haltenGesamt
            val vorsprung = rot.renditeJahr?.let { r -> halten.renditeJahr?.let { r - it } }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp)) {
                Text(tacticText("rot.kern.titel"), style = MaterialTheme.typography.titleSmall)
                Text(
                    vorsprung?.let { tacticText("rot.kern.zahl", Fmt.signedPoints(it * 100, 1)) } ?: "–",
                    style = MaterialTheme.typography.headlineSmall, color = vorsprung?.let { signal.forChange(it) } ?: Color.Unspecified, maxLines = 1, softWrap = false,
                )
                Text(
                    tacticText("rot.kern.satz", Fmt.date(rot.verlauf.first().first), Fmt.date(rot.verlauf.last().first)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // [0.81] What Pkt. means; with as many places as securities each stays in the portfolio, the difference is the rebalancing of the weights
                Text(app.tryfolio.i18n.Rest081Texte.t("rot.pp"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Hindsight: the selection of securities is only fixed today
                Text(app.tryfolio.i18n.Runde6Texte.t("rot.bias"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                if (app.tryfolio.engine.Rest081Logik.doesRotationKeepAll(wahl.halten, g?.symbole?.size ?: werte.size, wahl.absolut)) Text(
                    app.tryfolio.i18n.Rest081Texte.t("rot.alle", (g?.symbole?.size ?: werte.size).toString()),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
                )
            }
            LinesChart(
                listOfNotNull(
                    index?.let { StrategieLabor.thinOut(it.verlauf.map { p -> p.second }) to farbeIndex },
                    StrategieLabor.thinOut(halten.verlauf.map { it.second }) to farbeHalten,
                    StrategieLabor.thinOut(rot.verlauf.map { it.second }) to farbeRotation,
                ),
                Modifier.fillMaxWidth().height(176.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                baseline = StrategieLabor.START, scrubben = false,
                startLabel = Fmt.date(rot.verlauf.first().first), endLabel = Fmt.date(rot.verlauf.last().first), wertText = { Fmt.compactEuro(it) },
            )
            // One row per line with a dot in its color, final value and return per year in fixed columns
            val messer = rememberTextMeasurer()
            val dichte = LocalDensity.current
            val stilWert = MaterialTheme.typography.titleSmall
            val stilProzent = MaterialTheme.typography.bodySmall
            val zeilen = listOf(rot, halten) + listOfNotNull(index)
            val (breiteWert, breiteProzent) = remember(zeilen, stilWert, stilProzent, dichte) {
                val wert = zeilen.maxOf { messer.measure(Fmt.parseEuroAmount(it.endwert, 0), stilWert, maxLines = 1, softWrap = false).size.width }
                val prozent = zeilen.maxOf { messer.measure(rotationYearText(it.renditeJahr), stilProzent, maxLines = 1, softWrap = false).size.width }
                with(dichte) { wert.toDp() to prozent.toDp() }
            }
            @Composable
            fun lineFor(farbe: Color, name: String, e: StrategieLabor.Ergebnis?, unter: String? = null, onClick: (() -> Unit)? = null) {
                Row(
                    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                        .padding(start = 12.dp, end = 20.dp).heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(width = 30.dp, height = 40.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(10.dp).clip(CircleShape).background(farbe)) }
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
                            if (onClick != null) { Spacer(Modifier.width(6.dp)); ChevronDown(width = 10.dp) }
                        }
                        if (unter != null) Text(unter, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(e?.let { Fmt.parseEuroAmount(it.endwert, 0) } ?: "–", style = stilWert, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(breiteWert))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        rotationYearText(e?.renditeJahr), style = stilProzent, color = e?.renditeJahr?.let { signal.forChange(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(breiteProzent),
                    )
                }
            }
            lineFor(farbeRotation, tacticText("rot.name"), rot)
            lineFor(farbeHalten, S.slHalten, halten)
            var indexMenue by remember { mutableStateOf(false) }
            Box {
                lineFor(farbeIndex, S.ptBenchName(massstab.schluessel), index, tacticText("rot.index")) { indexMenue = true }
                androidx.compose.material3.DropdownMenu(
                    expanded = indexMenue, onDismissRequest = { indexMenue = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Portfolioverlauf.MASSSTAEBE.forEach { m ->
                        DropdownMenuItem(
                            text = { Text(S.ptBenchName(m.schluessel)) },
                            trailingIcon = if (m.id == massstab.id) { { CheckMark(size = 15.dp) } } else null,
                            onClick = { stand.index = m.id; indexMenue = false },
                        )
                    }
                }
            }
        }
    }

    if (zeit != null && zeiten.size > 1) TimeBar(
        zeiten.map { if (it == 0) S.toolMax else S.toolYearsShort(it) }, selected = zeiten.indexOf(jahre).coerceAtLeast(0),
        onSelect = { stand.jahre = zeiten[it] }, modifier = Modifier.padding(horizontal = 12.dp).padding(top = 6.dp),
    )

    // Securities of the universe
    val werteOffen = stand.offen["werte"] == true
    CollapsibleHeader(tacticText("rot.werte"), tacticText("rot.werte.kurz", werte.size.toString()), werteOffen) { stand.offen["werte"] = !werteOffen }
    if (werteOffen) {
        werte.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(securityName(s), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
                if (werte.size > Rotation.MIN_WERTE) IconButton(onClick = { stand.werte = werte - s }) {
                    Icon(Icons.Filled.Close, tacticText("rot.entfernen", securityName(s)), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (werte.size < Rotation.MAX_WERTE) FilterPill(tacticText("rot.hinzu")) { suche = 1 }
            if (werte != eigene && eigene != etfAuswahl) FilterPill(tacticText("rot.depot")) { stand.werte = null }
            if (werte != etfAuswahl && etfAuswahl.size >= Rotation.MIN_WERTE) FilterPill(tacticText("rot.etfs")) { stand.werte = etfAuswahl }
        }
    }

    // Rule of the rotation
    val regelOffen = stand.offen["regel"] == true
    CollapsibleHeader(
        tacticText("rot.regel"), tacticText("rot.regel.kurz", rotationMonthsText(wahl.monate), wahl.halten.toString(), tacticText("rot." + wahl.gewichtung.name)), regelOffen,
    ) { stand.offen["regel"] = !regelOffen }
    if (regelOffen) {
        ToolChoice(tacticText("rot.rueckblick"), Rotation.MONATE.map { tacticText("rot.m", it.toString()) to it }, wahl.monate) { stand.wahl = wahl.copy(monate = it) }
        ToolChoice(tacticText("rot.plaetze"), (1..minOf(werte.size, 5)).map { it.toString() to it }, wahl.halten) { stand.wahl = wahl.copy(halten = it) }
        ToolChoice(tacticText("rot.gewichtung"), Rotation.Gewichtung.entries.map { tacticText("rot." + it.name) to it }, wahl.gewichtung) { stand.wahl = wahl.copy(gewichtung = it) }
        Spacer(Modifier.height(6.dp))
        LabeledSwitchRow(tacticText("rot.absolut"), wahl.absolut) { stand.wahl = wahl.copy(absolut = it) }
        NavRow(tacticText("rot.ausweich"), stand.ausweich?.let { securityName(it) } ?: tacticText("tk.bargeld")) { suche = 2 }
    }

    // Report and prices load separately: for one frame the report may still belong to the old pool (crash on security change)
    if (g != null && bericht != null && d != null && bericht.heute.size == d.alle.size && d.alle.size == g.symbole.size + (if (g.ausweich != null) 1 else 0)) RotationDetails(g, d, bericht, wahl, jahre, kosten, onOpen)
    if (g != null && g.ohne.isNotEmpty()) ToolNote(tacticText("rot.ohne", g.ohne.joinToString(", ") { securityName(it) }))
    // Common start day and method in a note block at the end: first line visible, the rest behind it
    val start = if (zeit != null && g?.kuerzeste != null) "\n" + tacticText("rot.start", Fmt.date(zeit.first().t), securityName(g.kuerzeste)) else ""
    NoteInfo(euroDisplayText(tacticText("rot.methode", Fmt.pct(kosten.spreadBps / 200.0, 2))) + start)

    when (suche) {
        1 -> AssetPickerSheet(
            state, tacticText("rot.hinzu"), etfAuswahl + eigene, werte.toSet() + listOfNotNull(stand.ausweich), null, alleArten = false,
            onWahl = { if (it != null) stand.werte = (werte + it).distinct().take(Rotation.MAX_WERTE); suche = 0 }, onDismiss = { suche = 0 },
        )
        2 -> AssetPickerSheet(
            state, tacticText("rot.ausweich"), remember { Taktik.fallbackSuggestions(Catalog.get().etfs) }, werte.toSet(), tacticText("tk.bargeld"), alleArten = false,
            onWahl = { stand.ausweich = it; suche = 0 }, onDismiss = { suche = 0 },
        )
    }
}

// Today's selection, comparison with buy and hold in the training and test period, significance, trading style; collapsed
// the metrics per trade, the ranking and the same rotation with the other lookbacks.
@Composable
private fun RotationDetails(
    g: RotationKurse, d: Rotation.Daten, b: Rotation.Bericht, wahl: Rotation.Wahl, jahre: Int, kosten: StrategieLabor.Kosten, onOpen: ((String) -> Unit)?,
) {
    val signal = LocalSignal.current
    val offen = RotationStand.offen
    SectionHeader(tacticText("rot.heute", Fmt.date(b.entscheidung)))
    // Weights as bars: per security a subtle own color (fixed place in the universe), fallback security and cash gray
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        g.symbole.forEachIndexed { k, s ->
            if (b.heute[k] > 0.0005) SituationBarRow(securityName(s), Fmt.pct(b.heute[k] * 100, 0), b.heute[k], AnteilsFarben.sequenceOf(k), onOpen?.let { o -> { o(s) } })
        }
        val ausweichAnteil = if (g.ausweich != null && b.heute.size > g.symbole.size) b.heute[g.symbole.size] else 0.0
        if (g.ausweich != null && ausweichAnteil > 0.0005) SituationBarRow(securityName(g.ausweich), Fmt.pct(ausweichAnteil * 100, 0), ausweichAnteil, grau, onOpen?.let { o -> { o(g.ausweich) } })
        val bargeld = 1.0 - b.heute.sum()
        if (bargeld > 0.0005) SituationBarRow(tacticText("tk.bargeld"), Fmt.pct(bargeld * 100, 0), bargeld, grau, null)
    }

    val rot = b.gesamt
    val halten = b.haltenGesamt
    val grenze = b.pruef.verlauf.first().first
    // Columns like the lines in the chart above: rotation blue, buy and hold gray
    val spalten = listOf(VergleichSpalte(tacticText("rot.name"), Kategorie.blau), VergleichSpalte(S.slHalten, Kategorie.farben.last()))
    Spacer(Modifier.height(6.dp))
    ComparisonTable(
        spalten,
        listOf(
            VergleichZeile(S.copyMaxDrawdown, listOf("−" + Fmt.pct(rot.maxRueckgang * 100, 1), "−" + Fmt.pct(halten.maxRueckgang * 100, 1))),
            VergleichZeile(
                tacticText("vt.lern"), listOf(rotationYearText(b.lern.renditeJahr), rotationYearText(b.haltenLern.renditeJahr)),
                returnColors(b.lern.renditeJahr, b.haltenLern.renditeJahr), hint = tacticText("vt.lern.hint", Fmt.date(grenze)),
            ),
            VergleichZeile(
                tacticText("vt.pruef"), listOf(rotationYearText(b.pruef.renditeJahr), rotationYearText(b.haltenPruef.renditeJahr)),
                returnColors(b.pruef.renditeJahr, b.haltenPruef.renditeJahr), hint = tacticText("vt.pruef.hint", Fmt.date(grenze)),
            ),
        ),
        info = learnTimeText(S.slLernText), infoTitel = tacticText("vt.info.titel"),
    )
    FindingRow(tacticText("vt.aussage.gesamt"), rot)
    FindingRow(S.slAussagePruef, b.pruef)
    val stil = remember(rot) { Handelsstil.computeRotation(rot) }
    KeyValueRow(S.st("hs.zeile"), S.st("hs." + stil.name), hint = S.st("hs.dauer." + stil.name))

    fun shareOf(v: Double?) = v?.let { Fmt.pct(it * 100, 0) } ?: "–"
    CheckSection(S.slKennzahlen, S.slKennzahlenText, offen, "kennzahlen", tacticText("vt.kz.kurz", shareOf(rot.treffer), shareOf(halten.treffer))) {
        val kr = remember(rot) { StrategieLabor.metricsFor(rot.geschaefte) }
        val kh = remember(halten) { StrategieLabor.metricsFor(halten.geschaefte) }
        var trefferInfo by rememberSheetOpen("RotationTool:trefferInfo#1")
        fun numberFrom(v: Double?) = v?.let { Fmt.num(it, 2) } ?: "–"
        fun expectationOf(k: StrategieLabor.Kennzahlen?) = k?.let { Fmt.signedPct(it.bilanz.erwartung * 100, 1) } ?: "–"
        ComparisonTable(
            spalten,
            listOf(
                VergleichZeile(S.calTrades, listOf(rot.trades.toString(), halten.trades.toString())),
                VergleichZeile(S.slTreffer, listOf(shareOf(rot.treffer), shareOf(halten.treffer)), onClick = { trefferInfo = true }),
                VergleichZeile(S.slGv, listOf(numberFrom(kr?.verhaeltnis), numberFrom(kh?.verhaeltnis))),
                VergleichZeile(S.slErwartung, listOf(expectationOf(kr), expectationOf(kh))),
                VergleichZeile(S.slGewinnfaktor, listOf(numberFrom(kr?.bilanz?.gewinnfaktor), numberFrom(kh?.bilanz?.gewinnfaktor))),
                VergleichZeile(S.slHaltedauer, listOf(kr?.let { Fmt.num(it.haltedauer, 0) } ?: "–", kh?.let { Fmt.num(it.haltedauer, 0) } ?: "–")),
                VergleichZeile(S.slVerlustserie, listOf(kr?.verlustserie?.toString() ?: "–", kh?.verlustserie?.toString() ?: "–")),
                VergleichZeile(S.slImMarkt, listOf(Fmt.pct(rot.imMarkt * 100, 0), Fmt.pct(halten.imMarkt * 100, 0))),
            ),
        )
        if (trefferInfo) MarketInfoSheet(S.slTreffer, tacticText("vt.treffer")) { trefferInfo = false }
    }
    val vorn = b.rang.firstOrNull()?.let { r ->
        g.symbole.getOrNull(r.wert)?.let { s -> tacticText("vt.rang.kurz", securityName(s), Fmt.signedPct(r.rendite * 100, 0)) }
    } ?: ""
    CheckSection(tacticText("rot.rang"), tacticText("rot.rang.info"), offen, "rang", vorn) {
        // Bar relative to the largest move, color by sign
        val groesste = b.rang.maxOfOrNull { kotlin.math.abs(it.rendite) }?.takeIf { it > 0 } ?: 1.0
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            b.rang.forEach { r ->
                g.symbole.getOrNull(r.wert)?.let { s ->
                    SituationBarRow(securityName(s), Fmt.signedPct(r.rendite * 100, 1), kotlin.math.abs(r.rendite) / groesste, signal.forChange(r.rendite), onOpen?.let { o -> { o(s) } })
                }
            }
        }
    }
    CheckSection(tacticText("rot.andere"), tacticText("rot.andere.info"), offen, "andere", tacticText("vt.andere.kurz")) {
        val liste by produceState<List<Pair<Int, Rotation.Bericht>>?>(null, d, wahl, jahre, kosten) {
            value = null
            val zeit = d.werte.first().kerzen
            val ab = if (jahre == 0) 0 else StrategieLabor.indexFrom(zeit, zeit.last().t - jahre * JAHR_MS)
            value = withContext(Dispatchers.Default) { Rotation.lookbackReports(d, ab, kosten, wahl) }
        }
        val l = liste
        when {
            l == null -> ToolNote(S.toolLoading)
            l.isEmpty() -> ToolNote(tacticText("rot.zuwenig"))
            else -> {
                // Return per year over the whole period and in the test period, bar for the whole period by sign;
                // the selected lookback is highlighted, buy and hold is below it for comparison
                val h = l.first().second
                val groesste = (l.map { it.second.gesamt.renditeJahr } + h.haltenGesamt.renditeJahr).maxOfOrNull { kotlin.math.abs(it ?: 0.0) }?.takeIf { it > 0 } ?: 1.0
                ComparisonTable(
                    listOf(VergleichSpalte(tacticText("vt.gesamt")), VergleichSpalte(tacticText("vt.pruefzeit"))),
                    l.map { (m, e) ->
                        val gewaehlt = m == wahl.monate
                        VergleichZeile(
                            rotationMonthsText(m), listOf(rotationYearText(e.gesamt.renditeJahr), rotationYearText(e.pruef.renditeJahr)),
                            returnColors(e.gesamt.renditeJahr, e.pruef.renditeJahr),
                            balken = kotlin.math.abs(e.gesamt.renditeJahr ?: 0.0) / groesste,
                            balkenFarbe = signal.forChange(e.gesamt.renditeJahr ?: 0.0), balkenAlpha = if (gewaehlt) 1f else 0.5f, fett = gewaehlt,
                        )
                    } + VergleichZeile(
                        S.slHalten, listOf(rotationYearText(h.haltenGesamt.renditeJahr), rotationYearText(h.haltenPruef.renditeJahr)),
                        returnColors(h.haltenGesamt.renditeJahr, h.haltenPruef.renditeJahr),
                        balken = kotlin.math.abs(h.haltenGesamt.renditeJahr ?: 0.0) / groesste, balkenFarbe = Kategorie.farben.last(), balkenAlpha = 0.5f,
                    ),
                )
            }
        }
    }
}
