package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.engine.ComexLager
import app.tryfolio.engine.LmeLager
import app.tryfolio.engine.Tendenz
import app.tryfolio.engine.WeitereQuellen
import app.tryfolio.i18n.S
import app.tryfolio.market.LagerDatei
import app.tryfolio.plattform.rememberRawFileOpener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.tryfolio.market.InsiderWelt
import kotlin.math.abs

// Further sources in the UI (since 5.92): container freight, US railroads
// and semiconductor sales under „Fracht, Lieferketten, Halbleiter“, federal judges, British House of Commons and further parliaments under Politics,
// Bluesky in the trends of a security and links for sources that can only be viewed in the browser.

private const val TAG_MS = 86_400_000L

private fun openIt(uri: androidx.compose.ui.platform.UriHandler, url: String) { runCatching { uri.openUri(url) } }

// ------------------------------------------------------------ Freight, rail, semiconductors

// Rows below the monthly series from FRED: container freight (week), US railroads (week), semiconductor sales (month).
@Composable
internal fun MoreSignalRows(w: AppState.WeitereSignale) {
    var offen by remember { mutableStateOf<String?>(null) }
    fun tapSourceEntry(k: String) { offen = if (offen == k) null else k }
    w.wci?.let { x ->
        val ampel = WeitereQuellen.wciLight(x.woche)
        RemainingRow(
            k = "wci", ampel = ampel, steigt = x.woche > 0, wert = "$" + Fmt.num(x.dollar, 0), auf = offen == "wci", onClick = { tapSourceEntry("wci") },
            details = listOf(S.wqWeek(Fmt.signedPct(x.woche, 0)), S.wqAsOfDay(Fmt.date(x.tag * TAG_MS))),
            tendenz = Tendenz.containerFreightStance(x.woche),
        )
    }
    w.bahn?.let { x ->
        RemainingRow(
            k = "aar", ampel = WeitereQuellen.yearOverYearLight(x.gesamt), steigt = x.gesamt > 0, wert = Fmt.signedPct(x.gesamt, 1), auf = offen == "aar", onClick = { tapSourceEntry("aar") },
            details = listOfNotNull(
                S.wqUnits(Fmt.num(x.einheiten.toDouble(), 0)),
                S.wqRailParts(x.wagen?.let { Fmt.signedPct(it, 1) }, x.container?.let { Fmt.signedPct(it, 1) }).ifBlank { null },
                S.wqWeekUpTo(Fmt.date(x.ende * TAG_MS)),
            ),
            tendenz = Tendenz.fallbackFor("aar", WeitereQuellen.yearOverYearLight(x.gesamt)),
        )
    }
    w.halbleiter?.let { x ->
        RemainingRow(
            k = "wsts", ampel = WeitereQuellen.yearOverYearLight(x.vorjahr), steigt = x.vorjahr > 0, wert = Fmt.signedPct(x.vorjahr, 1), auf = offen == "wsts", onClick = { tapSourceEntry("wsts") },
            details = listOf(S.ersBillionDollars(Fmt.num(x.milliarden, 1)), S.ersAsOf(fallbackMonthText(x.stand))),
            tendenz = Tendenz.fallbackFor("wsts", WeitereQuellen.yearOverYearLight(x.vorjahr)),
        )
    }
}

@Composable
private fun RemainingRow(k: String, ampel: Ampel, steigt: Boolean, wert: String, auf: Boolean, onClick: () -> Unit, details: List<String>, tendenz: Tendenz.Lage) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            TrafficLightDot(earlyWarningLightSymbol(ampel), earlyWarningLightColor(ampel))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                NameAndValue(S.wqName(k), wert)
                Text(S.wqSentence(k, ampel.ordinal, steigt), style = MaterialTheme.typography.bodySmall, color = grau)
                TendencyRow(tendenz, Modifier.padding(top = 2.dp), outlookStrength(k))
            }
        }
        if (auf) {
            DotSeparatedText(details.joinToString("  "), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 28.dp, top = 6.dp), color = androidx.compose.ui.graphics.Color.Unspecified)
            BulletText(S.wqExplanation(k), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(start = 28.dp, top = 4.dp))
        }
    }
}

// Freight indices whose data can only be viewed in the browser.
@Composable
internal fun FreightBrowserLinks() {
    val uri = appLinks()
    SourceLine(S.wqFbxLink, onClick = { openIt(uri, Anstossen.FBX) })
    SourceLine(S.wqBalticLink, onClick = { openIt(uri, Anstossen.BALTIC) })
}

// Warehouses of the metal exchanges: the LME with stocks per metal from the monthly files (market/LmeLagerAbruf.kt) and the COMEX
// from the files per metal (market/ComexLagerAbruf.kt). The person downloads both kinds of files in the browser themselves and opens
// them with the app; a selection recognizes the kind by the content.
@Composable
internal fun MetalInventoryLinks(state: AppState) {
    val uri = appLinks()
    val scope = rememberCoroutineScope()
    var ergebnis by remember { mutableStateOf<app.tryfolio.market.LmeLagerAbruf.Ergebnis?>(null) }
    var comex by remember { mutableStateOf<ComexLager.Stand?>(null) }
    LaunchedEffect(Unit) {
        ergebnis = state.lmeStockState()
        comex = withContext(Dispatchers.Default) { state.comexStockState() }
    }
    val einlesen = rememberRawFileOpener { _, daten ->
        scope.launch {
            val art = if (daten == null) LagerDatei.Art.KEINE else withContext(Dispatchers.Default) { LagerDatei.readIn(daten, state.lmeLager, state.comexLager).art }
            when (art) {
                LagerDatei.Art.LME -> ergebnis = state.lmeStockState()
                LagerDatei.Art.COMEX -> comex = withContext(Dispatchers.Default) { state.comexStockState() }
                LagerDatei.Art.KEINE -> state.showToast(S.lmeUnbekannt)
            }
        }
    }
    val tage = ergebnis?.tage
    val stand = remember(tage) { tage?.let { LmeLager.evaluate(it) } }
    if (stand != null) LmeInventoryCard(stand)
    comex?.let { ComexInventoryCard(it) }
    SourceLine(S.lmeBrowser, onClick = { openIt(uri, Anstossen.LME_BERICHT) })
    SourceLine(S.wqComexLink, onClick = { openIt(uri, ComexLager.BERICHT) })
    SourceLine(S.lmeEinlesen, onClick = einlesen)
    val quellen = listOfNotNull(
        stand?.let { QuelleLink("London Metal Exchange", LmeLager.BERICHT) },
        comex?.let { QuelleLink("CME Group", ComexLager.BERICHT) },
    )
    if (quellen.isNotEmpty()) SourcesAppendix(quellen)
}

private fun lmeTonnes(v: Double) = S.lmeTonnes(Fmt.num(v, 0))

private fun comexQuantity(v: Double, einheit: String) = S.comexQuantity(Fmt.num(v, 0), einheit)

// One row of the warehouse card: name, change, history, value, plus, on tapping, individual values and the history large.
private class LagerZeile(
    val schluessel: String, val name: String, val aenderung: Double?, val verlauf: List<Pair<Long, Double>>, val wert: String,
    val format: (Double) -> String, val einzel: List<Pair<String, String>>, val verlaufText: String,
)

// Key statement first (core metal, stock, change, date), the list of all metals collapsed.
@Composable
private fun InventoryCard(titel: String, kern: LagerZeile, stand: String, vergleich: String, zeilen: List<LagerZeile>) {
    var offen by rememberSaveable { mutableStateOf(false) }
    var gewaehlt by rememberSaveable { mutableStateOf<String?>(null) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = !offen }.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(kern.name + " " + kern.wert, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                kern.aenderung?.let { a ->
                    Spacer(Modifier.width(10.dp))
                    ChangeValue(a, Fmt.pct(abs(a), 1), style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(stand, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.width(12.dp))
        ExpandArrow(offen)
    }
    if (offen) {
        // The comparison row only if there is a change to show
        if (zeilen.any { it.aenderung != null }) Text(vergleich, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 2.dp))
        for (z in zeilen) {
            InventoryRowView(z, gewaehlt == z.schluessel) { gewaehlt = if (gewaehlt == z.schluessel) null else z.schluessel }
        }
    }
}

// One row per metal: name with change, small history line (from two values), stock on the right. A tap shows
// below it the individual values and, from two values, the history large.
@Composable
private fun InventoryRowView(z: LagerZeile, gross: Boolean, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(z.name, style = MaterialTheme.typography.bodyMedium)
                z.aenderung?.let { a -> ChangeValue(a, Fmt.pct(abs(a), 1), style = MaterialTheme.typography.bodySmall) }
            }
            Spacer(Modifier.width(8.dp))
            HistorySparkline(z.verlauf.map { it.second }, grau, Modifier.width(56.dp).height(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(z.wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
        }
        if (gross) {
            for ((k, v) in z.einzel) KeyValueRow(k, v)
            if (z.verlauf.size >= 2) {
                val punkte = remember(z.verlauf) { z.verlauf.map { it.first * TAG_MS to it.second } }
                HistoryDiagram(punkte, grau, z.format, Modifier.padding(horizontal = 20.dp).padding(top = 8.dp))
                Text(z.verlaufText, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun LmeInventoryCard(stand: LmeLager.Stand) {
    val zeilen = remember(stand) {
        stand.metalle.map { m ->
            val monate = m.verlauf.map { java.time.LocalDate.ofEpochDay(it.first).let { d -> d.year * 12 + d.monthValue } }.distinct().size
            LagerZeile(m.kuerzel, S.lmeName(m.kuerzel), m.aenderung, m.verlauf, lmeTonnes(m.tonnen), { lmeTonnes(it) }, emptyList(), S.lmeHistory(monate.coerceAtMost(LmeLager.MONATE)))
        }
    }
    InventoryCard(S.lmeTitel, zeilen.first(), S.lmeAsOf(Fmt.date(stand.tag * TAG_MS)), S.lmeVormonat, zeilen)
}

@Composable
private fun ComexInventoryCard(stand: ComexLager.Stand) {
    val zeilen = remember(stand) {
        stand.metalle.map { m ->
            val e = m.letzter
            LagerZeile(
                m.schluessel, S.comexName(m.schluessel), m.aenderung, m.verlauf, comexQuantity(e.gesamt, e.einheit), { comexQuantity(it, e.einheit) },
                listOfNotNull(
                    e.registered?.let { S.comexLieferbar to comexQuantity(it, e.einheit) },
                    e.eligible?.let { S.comexEingelagert to comexQuantity(it, e.einheit) },
                ),
                S.comexHistory(m.verlauf.size),
            )
        }
    }
    InventoryCard(S.comexTitel, zeilen.first(), S.lmeAsOf(Fmt.date(stand.tag * TAG_MS)), S.comexVorigerTag, zeilen)
}

// Thin line over all values, without axes; only the history, without assessment.
@Composable
private fun HistorySparkline(werte: List<Double>, farbe: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    if (werte.size < 2) { Spacer(modifier); return }
    val lo = werte.min()
    val hi = werte.max()
    Canvas(modifier) {
        val spanne = (hi - lo).takeIf { it > 0 } ?: 1.0
        val p = androidx.compose.ui.graphics.Path()
        werte.forEachIndexed { i, v ->
            val x = i.toFloat() / (werte.size - 1) * size.width
            val y = size.height * (1f - ((v - lo) / spanne).toFloat())
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, farbe, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

// FINRA margin statistics, in the bubble detector at the margin loans.
@Composable
internal fun FinraLink() {
    val uri = appLinks()
    SourceLine(S.wqFinraLink, Modifier.padding(start = 8.dp), onClick = { openIt(uri, Anstossen.FINRA_MARGIN) })
}

// ------------------------------------------------------------ Insiders: only in the browser

@Composable
internal fun InsiderBrowserNote(land: String) {
    val url = InsiderWelt.NUR_BROWSER[land] ?: return
    val uri = appLinks()
    Column {
        SectionHeader(S.vdKarteTitel)
        Text(S.wqBrowserText(land), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Text(
            S.wqBrowserLink(land), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link,
            modifier = Modifier.textClick(20.dp) { openIt(uri, url) }.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
}

// ------------------------------------------------------------ Politics: federal judges and further parliaments

// Amount of a value range in dollars, short.
private fun dollar(v: Long) = Fmt.textWithSymbol(Fmt.compact(v.toDouble()), "$")

@Composable
internal fun MorePoliticsList(state: AppState, liste: LazyListState, oeffnen: (String) -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val token = settings.keyCourtListener.isNotBlank()
    var richter by remember { mutableStateOf<app.tryfolio.market.WeitereAbrufe.Richter?>(null) }
    var geladen by remember { mutableStateOf(false) }
    LaunchedEffect(settings.keyCourtListener) {
        geladen = false
        richter = if (token) state.fetchJudge() else null
        geladen = true
    }
    val uri = appLinks()
    val signal = LocalSignal.current
    val r = richter
    val geschaefte = remember(r) { r?.geschaefte.orEmpty().sortedByDescending { it.tag }.take(40) }
    // Ten rows first, an arrow shows all; the registers in the browser are bundled in one row
    var alleRichter by rememberSaveable { mutableStateOf(false) }
    var registerAuf by rememberSaveable { mutableStateOf(false) }
    // Reported holdings of British MPs (0.78, ui/UkRegisterUi.kt)
    val uk = rememberUkRegister(state)
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        ukRegisterSection(uk)
        // The description is behind the info icon at the heading
        item { MarketInfoHeader(S.wqRichterTitel, S.wqRichterIntro) }
        when {
            !token -> item {
                Text(
                    S.wqRichterOhneZugang, style = MaterialTheme.typography.bodyMedium, color = signal.link,
                    modifier = Modifier.fillMaxWidth().clickable { oeffnen("zugaenge") }.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
            !geladen -> item { EmptyHint(S.wqRichterLaedt) }
            r == null -> item { EmptyHint(state.weitere.clMeldung?.let { S.wqNotice(it) } ?: S.copyUnavailable) }
            geschaefte.isEmpty() -> item { EmptyHint(S.wqRichterLeer) }
            else -> itemsIndexed(if (alleRichter) geschaefte else geschaefte.take(10), key = { i, g -> "r-$i-${g.erklaerung}" }) { zi, g ->
                WithDivider(zi > 0) { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        NameText(r.namen[g.person] ?: S.wqRichterName, style = MaterialTheme.typography.titleSmall)
                        Text(g.anlage, style = MaterialTheme.typography.bodySmall)
                        Text(
                            S.wqRichterLine(g.jahr, g.tag.takeIf { it.isNotBlank() }?.let { app.tryfolio.market.Politik.dayOf(it) }?.takeIf { it > 0 }?.let { Fmt.date(it) } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            S.euArt(g.art), style = MaterialTheme.typography.titleSmall,
                            color = when (g.art) { "K" -> signal.up; "V" -> signal.down; else -> MaterialTheme.colorScheme.onSurface },
                        )
                        WeitereQuellen.courtListenerRange(g.code)?.let { (von, bis) ->
                            Text(S.wqRange(dollar(von), bis?.let { dollar(it) }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } }
            }
        }
        if (geschaefte.size > 10) item(key = "richter-mehr") {
            ListArrow(alleRichter, label = if (alleRichter) null else S.bbAll(geschaefte.size)) { alleRichter = !alleRichter }
        }
        item(key = "register-browser") {
            Row(
                Modifier.fillMaxWidth().clickable { registerAuf = !registerAuf }.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.wqRegisterBrowser, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                ExpandArrow(registerAuf)
            }
        }
        if (registerAuf) {
            item { ParliamentLink(S.wqJefsLink) { openIt(uri, WeitereQuellen.JEFS_SEITE) } }
            item { ParliamentLink(S.wqEuLink) { openIt(uri, "https://www.europarl.europa.eu/meps/en/full-list/all") } }
            item { ParliamentLink(S.wqAusHausLink) { openIt(uri, "https://www.aph.gov.au/Senators_and_Members/Members/Register") } }
            item { ParliamentLink(S.wqAusSenatLink) { openIt(uri, "https://www.aph.gov.au/Parliamentary_Business/Committees/Senate/Senators_Interests") } }
        }
        // All sources in one appendix at the end of the page; the UK register under the Open Parliament Licence, as soon as data is visible
        item(key = "quellen") {
            SourcesAppendix(
                listOfNotNull(
                    if (token) QuelleLink("CourtListener (Free Law Project)", WeitereQuellen.CL_SEITE) else null,
                    if (!uk.liste.value.isNullOrEmpty()) UK_REGISTER_QUELLE else null,
                ),
            )
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun ParliamentLink(text: String, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    )
}

// ------------------------------------------------------------ Trends: Bluesky and links to X and Stocktwits

// Ticker under which X and Stocktwits list a security: only simple US tickers without exchange suffix.
private val CASHTAG = Regex("^[A-Z]{1,5}$")

internal fun cashtag(symbol: String): String? = symbol.uppercase().takeIf { CASHTAG.matches(it) }

@Composable
internal fun SocialLinks(symbol: String) {
    val tag = cashtag(symbol) ?: return
    val uri = appLinks()
    SourceLine(S.wqXLink, onClick = { openIt(uri, "https://x.com/search?q=%24$tag&f=live") })
    SourceLine(S.wqStocktwitsLink, onClick = { openIt(uri, "https://stocktwits.com/symbol/$tag") })
}

// Change versus the previous week in % for the display on the right, null if it says nothing.
internal fun blueskyChange(b: WeitereQuellen.BlueskyWoche): Double? = b.veraenderung?.takeIf { abs(it) < 10_000 }
