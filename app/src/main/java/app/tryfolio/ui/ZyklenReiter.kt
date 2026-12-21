package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.ZyklenAbruf
import app.tryfolio.engine.FredRegeln
import app.tryfolio.engine.Zyklen
import app.tryfolio.engine.Zyklen.Einheit
import app.tryfolio.engine.ZyklenEreignisse
import app.tryfolio.engine.ZyklenKatalog
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.ZyklenTexte
import app.tryfolio.i18n.ZyklenWirkung
import app.tryfolio.data.Lang
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// Tab „Zyklen“ (cycles) of the markets (0.88): per cycle a card with the current phase, duration against the average of previous
// phases, signs of a change, affected sectors and stocks and events. The series arrive fresh on every opening
// (FRED must not be stored) and lie only in this view's memory.

private const val NB = " "

private fun de() = I18n.lang == Lang.DE

internal fun zt(key: String, vararg w: String): String = ZyklenTexte.t(key, *w)

// Month as „04/2020“
internal fun cycleMonthText(m: Int): String = "%02d/%d".format(Zyklen.monthOfYear(m), Zyklen.yearFor(m))

// Start of a phase: annual cycles only state the year
internal fun cycleStartText(m: Int, einheit: Einheit): String = if (einheit == Einheit.JAHRE) Zyklen.yearFor(m).toString() else cycleMonthText(m)

// Duration in months as text; annual cycles show whole years
internal fun cycleDurationText(monate: Double, einheit: Einheit): String {
    if (einheit == Einheit.JAHRE) {
        val j = monate / 12.0
        return if (Math.round(j) == 1L) zt("d.jahr").replace(" ", NB) else zt("d.jahre", Fmt.num(j, if (j == Math.floor(j)) 0 else 1)).replace(" ", NB)
    }
    return if (Math.round(monate) == 1L) zt("d.monat").replace(" ", NB) else zt("d.monate", Fmt.num(monate, if (monate == Math.floor(monate)) 0 else 1)).replace(" ", NB)
}

internal fun cycleDurationShort(monate: Int, einheit: Einheit): String {
    val j = monate / 12.0
    return if (einheit == Einheit.JAHRE) Fmt.num(j, if (j == Math.floor(j)) 0 else 1) else monate.toString()
}

internal fun cyclePhaseText(art: String): String = zt("ph.$art")

// Phases in which the series rises (green bands) versus falls (red)
internal fun isCycleRising(d: ZyklenKatalog.Def, art: String): Boolean =
    if (d.quelle == ZyklenKatalog.Quelle.CLI) art == "AUFSCHWUNG" || art == "ERHOLUNG" else art == d.steigend

// Usual effect of a phase on stocks (color), separate from the direction of the series (triangle):
// expansion, upswing, rate cut, easing green; recession, downturn, rate hike, tightening red.
// Commodity prices and inventories affect sectors differently, hence yellow.
internal enum class ZWirkung { GUT, SCHLECHT, GEMISCHT }

internal fun cycleEffect(d: ZyklenKatalog.Def, art: String): ZWirkung = when {
    d.id == "rohstoffe" || d.id == "lager" || d.id == "ruestung" -> ZWirkung.GEMISCHT
    d.id == "zins" || d.id == "kredit" -> if (isCycleRising(d, art)) ZWirkung.SCHLECHT else ZWirkung.GUT
    else -> if (isCycleRising(d, art)) ZWirkung.GUT else ZWirkung.SCHLECHT
}

internal fun cycleEffectColor(w: ZWirkung, s: Signal): Color = when (w) { ZWirkung.GUT -> s.up; ZWirkung.SCHLECHT -> s.down; ZWirkung.GEMISCHT -> s.warn }

// Current value of the series with unit for the chart of the collapsed card; null without a series
internal fun cycleCurrentText(d: ZyklenKatalog.Def, e: ZyklenKatalog.Ergebnis): String? {
    val v = e.reihe.lastOrNull()?.second ?: return null
    val s = when {
        d.quelle == ZyklenKatalog.Quelle.CLI -> S.indexPoints(Fmt.num(v, 1))
        d.id == "zins" || d.id == "ruestung" -> Fmt.pct(v, 2)
        d.id == "kredit" -> Fmt.pct(v, 0)
        d.id == "halbleiter" -> Fmt.signedPct(v, 1)
        d.id == "bau" -> Fmt.num(v, 0) + NB + (if (de()) "Tsd." else "k")
        d.id == "investition" -> if (de()) Fmt.num(v / 1000.0, 1) + NB + "Mrd." + NB + "$" else "$" + Fmt.num(v / 1000.0, 1) + "B"
        d.id == "lager" -> Fmt.num(v, 2)
        else -> S.indexPoints(Fmt.num(v, 0))
    }
    return s.replace(' ', ' ')
}

private fun cycleSignText(einheit: String, w: Double): String = when (einheit) {
    "pct" -> Fmt.pct(w, 0)
    "pct1" -> Fmt.signedPct(w, 1)
    "pkt2" -> Fmt.signedPoints(w, 2)
    "zahl2" -> (if (w > 0.0049) "+" else "") + Fmt.num(w, 2)
    else -> Fmt.signedPoints(w, 2)
}

// Limit of a rule without the tolerance the app computes it with („0,5“, „30 %“)
private fun percentLimitText(einheit: String, grenze: Double): String {
    val g = Math.round(grenze * 100.0) / 100.0
    val zahl = if (g == Math.floor(g)) Fmt.num(g, 0) else if (Math.round(g * 10.0) / 10.0 == g) Fmt.num(g, 1) else Fmt.num(g, 2)
    return if (einheit.startsWith("pct")) zahl + (if (de()) NB + "%" else "%") else zahl
}

@Composable
internal fun CyclesTab(state: AppState, liste: LazyListState, aktiv: Boolean, onOpen: (String) -> Unit, startAbschnitt: String? = null) {
    val defs = ZyklenKatalog.ALLE
    val ergebnisse = remember { mutableStateMapOf<String, ZyklenKatalog.Ergebnis>() }
    val fertig = remember { mutableStateMapOf<String, Boolean>() }
    var versuch by remember { mutableStateOf(0) }
    var land by rememberSaveable { mutableStateOf(if (de()) "DEU" else "USA") }
    val konto by state.account.collectAsStateWithLifecycle()
    val eigene = remember(konto) { (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet() }
    val katalog = rememberCatalog()
    val werte = remember(katalog) { katalog?.aktien.orEmpty().map { Zyklen.Wert(it.s, it.n, it.c, it.i) } }

    fun keyOf(d: ZyklenKatalog.Def) = if (d.id == ZyklenKatalog.LAENDER_ID) "${d.id}:$land" else d.id

    suspend fun loadCycle(d: ZyklenKatalog.Def) {
        val k = keyOf(d)
        if (ergebnisse.containsKey(k)) return
        val e = ZyklenAbruf.computeCycle(state, d, if (d.id == ZyklenKatalog.LAENDER_ID) land else null)
        if (e != null) ergebnisse[k] = e
        fertig[k] = true
    }

    // All cycles one after another, at most three at once; the requested card first
    LaunchedEffect(aktiv, versuch) {
        if (!aktiv) return@LaunchedEffect
        val sem = Semaphore(3)
        val reihenfolge = defs.sortedBy { if (it.id == startAbschnitt) 0 else 1 }
        coroutineScope { reihenfolge.forEach { d -> launch { sem.withPermit { loadCycle(d) } } } }
    }
    LaunchedEffect(land, aktiv) {
        if (!aktiv) return@LaunchedEffect
        defs.firstOrNull { it.id == ZyklenKatalog.LAENDER_ID }?.let { loadCycle(it) }
    }
    LaunchedEffect(startAbschnitt, liste) {
        val i = defs.indexOfFirst { it.id == startAbschnitt }
        if (i >= 0) {
            // After the first build of the page, otherwise the list lands before the card
            kotlinx.coroutines.delay(500)
            liste.scrollToItem(i)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        itemsIndexed(defs, key = { _, d -> "zyklus-" + d.id }, contentType = { _, _ -> "zyklus" }) { i, d ->
            WithDivider(i > 0) {
                val k = keyOf(d)
                CycleCard(
                    state = state, d = d, e = ergebnisse[k], fertig = fertig[k] == true, werte = werte, eigene = eigene,
                    land = land, onLand = { land = it }, startOffen = d.id == startAbschnitt, onOpen = onOpen,
                    nochmal = { versuch++; fertig.remove(k) },
                )
            }
        }
        // The page shows ratings (good, bad, signs): the note is visible at the end, before the sources (open version only)
        item(key = "zyklen-hinweis", contentType = "hinweis") {
            Text(S.agHinweis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp))
        }
        item(key = "zyklen-quellen", contentType = "quellen") {
            SourcesAppendix(cycleSources(ergebnisse.values.toList()), Modifier.padding(top = 12.dp))
        }
        item(key = "zyklen-ende") { Spacer(Modifier.height(40.dp)) }
    }
}

// Sources of the shown cycles: FRED with the owner per series, NBER, World Bank, NY Fed, plus the pages of the events
private fun cycleSources(es: List<ZyklenKatalog.Ergebnis>): List<QuelleLink> {
    val aus = ArrayList<QuelleLink>()
    val ids = LinkedHashSet<String>()
    var weltbank = false
    var nber = false
    for (e in es) {
        val d = e.def
        if (d.quelle == ZyklenKatalog.Quelle.NBER) nber = true
        if (d.quelle == ZyklenKatalog.Quelle.WELTBANK) weltbank = true
        ids += ZyklenKatalog.fredSeriesIds(d)
        if (d.quelle == ZyklenKatalog.Quelle.CLI && e.land != null) ids += ZyklenKatalog.cliSeriesId(e.land)
        if (d.anzeichen.any { it.quelle == ZyklenKatalog.NYFED }) aus += nyFedSourceLink()
        d.anzeichen.forEach { a -> ZyklenAbruf.ERSATZ_FRED[a.quelle]?.let { ids += it } }
    }
    if (nber) aus += QuelleLink("NBER, US Business Cycle Expansions and Contractions", "https://www.nber.org/research/data/us-business-cycle-expansions-and-contractions")
    if (weltbank) aus += QuelleLink(zt("q.weltbank"), "https://data.worldbank.org/indicator/${ZyklenAbruf.WELTBANK_KENNZAHL}")
    ids.forEach { aus += QuelleLink(FredRegeln.seriesCitation(it, de()), FredRegeln.seriesPage(it)) }
    if (es.isNotEmpty()) aus += QuelleLink("Wikipedia (CC BY-SA 4.0)", "https://en.wikipedia.org")
    return aus
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleCard(
    state: AppState, d: ZyklenKatalog.Def, e: ZyklenKatalog.Ergebnis?, fertig: Boolean, werte: List<Zyklen.Wert>, eigene: Set<String>,
    land: String, onLand: (String) -> Unit, startOffen: Boolean, onOpen: (String) -> Unit, nochmal: () -> Unit,
) {
    var offen by rememberSaveable(d.id) { mutableStateOf(startOffen) }
    var erklaerung by remember { mutableStateOf<Pair<String, String>?>(null) }
    val a = e?.a
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val ein = d.einheit
    Column(Modifier.fillMaxWidth()) {
        // Header: direction sign and name on the left, current phase on the right, below since when, how long, average
        val signal = LocalSignal.current
        val hoch = a?.let { isCycleRising(d, it.aktuell.art) }
        val gs = a?.let { ZyklenWirkung.pairOf(de(), d.id, it.aktuell.art) }
        val wirkung = a?.let { cycleEffect(d, it.aktuell.art) }
        val farbe = wirkung?.let { cycleEffectColor(it, signal) } ?: grau
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = !offen }.heightIn(min = 56.dp).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = if (gs != null) 8.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DirectionMark(hoch, farbe)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(zt("z.${d.id}.name"), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                val unter = when {
                    a != null -> {
                        val dauer = cycleDurationText(a.dauer.toDouble(), ein)
                        if (a.n >= Zyklen.MIN_N && a.mittel != null) zt("kopf.hint", cycleStartText(a.aktuell.von, ein), dauer, cycleDurationShort(Math.round(a.mittel).toInt(), ein))
                        else zt("kopf.hint.ohne", cycleStartText(a.aktuell.von, ein), dauer)
                    }
                    fertig -> zt("fehlt")
                    else -> zt("laedt")
                }
                // On the country card the selected country comes first („Deutschland: seit 05/2026, ...“)
                val landName = if (d.id == ZyklenKatalog.LAENDER_ID) ZyklenKatalog.LAENDER.firstOrNull { it.first == land }?.let { java.util.Locale("", it.second).getDisplayCountry(I18n.locale) } else null
                Text(if (landName != null) "$landName: $unter" else unter, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
            }
            if (a != null) {
                Spacer(Modifier.width(12.dp))
                Text(cyclePhaseText(a.aktuell.art), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = farbe, softWrap = false)
            }
            Spacer(Modifier.width(8.dp))
            ExpandArrow(offen, color = grau)
        }
        // What the current phase is good for and what it is bad for
        if (gs != null) {
            Column(Modifier.fillMaxWidth().padding(start = 70.dp, end = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                GoodBadRow(zt("w.gut"), gs.gut, signal.up)
                GoodBadRow(zt("w.schlecht"), gs.schlecht, signal.down)
            }
        }
        // Collapsed: the last phases as a strip with the course, the current one strong
        if (!offen && e != null && a != null) MiniCycle(d, e)
        if (offen) {
            if (d.id == ZyklenKatalog.LAENDER_ID) CountriesPicker(land, onLand)
            if (e == null || a == null) {
                if (fertig) EmptyHint(zt("fehlt"), zt("neu") to nochmal) else EmptyHint(zt("laedt"))
            } else {
                CycleCardContent(state, d, e, a, werte, eigene, onOpen) { titel, text -> erklaerung = titel to text }
            }
        }
    }
    erklaerung?.let { (titel, text) -> MarketInfoSheet(titel, text) { erklaerung = null } }
}

@Composable
private fun GoodBadRow(label: String, text: String, farbe: Color) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(color = farbe, fontWeight = FontWeight.SemiBold))
            append(label)
            pop()
            append(NB)
            append(text)
        },
        style = MaterialTheme.typography.bodySmall, color = grau,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CountriesPicker(land: String, onLand: (String) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((alpha3, alpha2) in ZyklenKatalog.LAENDER) {
            FilterPill(java.util.Locale("", alpha2).getDisplayCountry(I18n.locale), active = alpha3 == land) { onLand(alpha3) }
        }
    }
}

@Composable
private fun CycleCardContent(
    state: AppState, d: ZyklenKatalog.Def, e: ZyklenKatalog.Ergebnis, a: Zyklen.Auswertung, werte: List<Zyklen.Wert>, eigene: Set<String>,
    onOpen: (String) -> Unit, erklaere: (String, String) -> Unit,
) {
    val ein = d.einheit
    val genug = a.n >= Zyklen.MIN_N
    val von = a.von
    val bis = a.bis
    val regel = zt("z.${d.id}.regel")
    Column(Modifier.fillMaxWidth()) {
        val s = LocalSignal.current
        Text(zt("z.${d.id}.kurz"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
        KeyValueRow(
            zt("l.phase"), cyclePhaseText(a.aktuell.art),
            onClick = { erklaere(zt("l.phase"), zt("erk.phase") + "\n\n" + regel) },
        )
        KeyValueRow(zt("l.seit"), cycleStartText(a.aktuell.von, ein), onClick = { erklaere(zt("l.seit"), zt("erk.seit")) })
        KeyValueRow(zt("l.dauer"), cycleDurationText(a.dauer.toDouble(), ein), onClick = { erklaere(zt("l.dauer"), zt("erk.dauer")) })
        if (genug) {
            KeyValueRow(zt("l.median"), cycleDurationText(a.median!!, ein), onClick = { erklaere(zt("l.median"), zt("erk.median")) })
            KeyValueRow(zt("l.mittel"), cycleDurationText(a.mittel!!, ein), onClick = { erklaere(zt("l.mittel"), zt("erk.mittel")) })
        }
        KeyValueRow(
            zt("l.n"),
            if (genug && von != null && bis != null) zt("n.wert", a.n.toString(), von.toString(), bis.toString()) else zt("n.wenig", a.n.toString()),
            onClick = { erklaere(zt("l.n"), zt("erk.n", Zyklen.MIN_N.toString())) },
        )
        val einordnung = when {
            !genug -> zt("e.wenig", a.n.toString())
            a.kuerzer == a.n -> zt("e.alle", a.kuerzer.toString(), a.n.toString())
            a.kuerzer == 0 && a.gleich == 0 -> zt("e.keine", "0", a.n.toString())
            else -> zt("e.teil", a.kuerzer.toString(), a.n.toString())
        }
        KeyValueRow(zt("l.einordnung"), einordnung, onClick = { erklaere(zt("l.einordnung"), zt("erk.einordnung")) })

        // Graphic: series with phase bands, below it the duration per phase
        Spacer(Modifier.height(20.dp))
        Text(
            zt("g.phasen"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 20.dp).clickable { erklaere(zt("g.phasen"), zt("erk.grafik")) },
        )
        PhaseGraphic(d, e)
        if (a.dauern.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text(
                zt("g.dauern"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 20.dp).clickable { erklaere(zt("g.dauern"), zt("erk.grafik")) },
            )
            DurationGraphic(d, a)
        }

        // Indications
        Spacer(Modifier.height(24.dp))
        Text(zt("h.anzeichen"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp).clickable { erklaere(zt("h.anzeichen"), zt("erk.anzeichen")) })
        Text(zt("anz.hinweis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp))
        val steigend = e.steigend
        val defs = if (d.quelle == ZyklenKatalog.Quelle.CLI) emptyList() else d.anzeichen
        for (an in e.anzeichen) {
            val ad = defs.firstOrNull { it.id == an.id }
            val name = zt("a.${an.id}")
            val stand = ad?.messung == ZyklenKatalog.Messung.LETZTER || ad == null
            val wert = an.wert?.let { if (stand && (ad?.einheit ?: "pkt") == "pkt") Fmt.num(it, 2) + NB + "Pkt." else cycleSignText(ad?.einheit ?: "pkt", it) } ?: "–"
            val ergebnis = when {
                an.wert == null -> zt("anz.ohne")
                an.deutet == null -> zt("anz.keine")
                an.deutet -> zt("anz.ja")
                else -> zt("anz.nein")
            }
            val bed = if (steigend) ad?.beiSteigend else ad?.beiFallend
            val regelText = when {
                d.quelle == ZyklenKatalog.Quelle.CLI -> zt("a.${an.id}.regel")
                bed == null -> zt("anz.keine")
                else -> zt(if (bed.ueber) "anz.regel.ueber" else "anz.regel.unter", percentLimitText(ad?.einheit ?: "pkt", bed.grenze))
            }
            KeyValueRow(
                name, wert, valueColor = if (an.deutet == true) s.warn else null, hint = ergebnis,
                onClick = { erklaere(name, regelText + "\n\n" + zt("anz.hinweis")) },
            )
        }

        // Affected sectors and stocks
        Spacer(Modifier.height(24.dp))
        Text(zt("h.betroffen"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp).clickable { erklaere(zt("h.betroffen"), zt("erk.betroffen")) })
        if (d.branchen.isNotEmpty()) {
            Text(
                zt("b.branchen") + ": " + d.branchen.joinToString(", ") { S.industryName(it) },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }
        val land = if (d.quelle == ZyklenKatalog.Quelle.CLI) ZyklenKatalog.LAENDER.firstOrNull { it.first == e.land }?.second else null
        val b = remember(werte, eigene, d.id, land) { Zyklen.affectedOnes(werte, eigene, d.branchen, d.beispiele, land) }
        if (b.eigene.isEmpty() && b.beispiele.isEmpty()) {
            Text(
                zt(if (land != null) "b.keinLand" else "b.keine"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        if (b.eigene.isNotEmpty()) {
            Text(zt("b.eigene"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 6.dp))
            b.eigene.take(8).forEachIndexed { i, w -> WertZeile(state, w, i > 0, onOpen) }
        }
        if (b.beispiele.isNotEmpty()) {
            Text(zt("b.beispiele"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 6.dp))
            b.beispiele.forEachIndexed { i, w -> WertZeile(state, w, i > 0, onOpen) }
        }

        // Events
        val ereignisse = remember(d.id) { ZyklenEreignisse.forItem(d.ereignisse) }
        if (ereignisse.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(zt("h.ereignisse"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp).clickable { erklaere(zt("h.ereignisse"), zt("erk.ereignisse")) })
            var alle by rememberSaveable("ev-" + d.id) { mutableStateOf(false) }
            val sicht = if (alle || ereignisse.size <= 4) ereignisse else ereignisse.take(3)
            sicht.forEachIndexed { i, ev -> CycleEventCard(d, e, ev, i > 0) }
            if (ereignisse.size > 4) ListArrow(alle, label = if (alle) zt("e.weniger") else zt("e.mehr", ereignisse.size.toString())) { alle = !alle }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun WertZeile(state: AppState, w: Zyklen.Wert, trenner: Boolean, onOpen: (String) -> Unit) {
    AssetRow(
        state = state, symbol = w.symbol, name = w.name, subtitle = S.industryName(w.branche).takeIf { w.branche.isNotBlank() },
        trenner = trenner, onClick = { onOpen(w.symbol) },
    )
}

@Composable
private fun CycleEventCard(d: ZyklenKatalog.Def, e: ZyklenKatalog.Ergebnis, ev: ZyklenEreignisse.Ereignis, trenner: Boolean) {
    val links = appLinks()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val damals = remember(e, ev) { ZyklenEreignisse.phaseAtMonth(e.laeufe, ev.monatszahl) }
    WithDivider(trenner) {
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { links.openUri(ev.adresse) }.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Text(
                Fmt.date(java.time.LocalDate.of(ev.jahr, ev.monat, ev.tag).toEpochDay() * 86_400_000L + 43_200_000L).replace(" ", NB) + " " + zt("ev.${ev.id}.t"),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(zt("ev.${ev.id}.w"), style = MaterialTheme.typography.bodySmall, color = grau)
            if (damals != null && !damals.rand) {
                Text(zt("e.damals", cyclePhaseText(damals.art), cycleStartText(damals.von, d.einheit)), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            Text(ev.quelle, style = MaterialTheme.typography.labelSmall, color = grau)
        }
    }
}

// Series with bands in the color of the phase's effect (green, red, yellow). Without a series (NBER) only the bands stand.
@Composable
private fun PhaseGraphic(d: ZyklenKatalog.Def, e: ZyklenKatalog.Ergebnis) {
    val s = LocalSignal.current
    val achse = MaterialTheme.colorScheme.onSurfaceVariant
    val linie = MaterialTheme.colorScheme.onSurface
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.labelSmall.copy(color = achse)
    val reihe = e.reihe
    val laeufe = e.laeufe
    val start = reihe.firstOrNull()?.first ?: laeufe.firstOrNull()?.von ?: return
    val ende = maxOf(e.jetzt, start + 1)
    val beschriftung = with(androidx.compose.ui.platform.LocalDensity.current) { messer.measure("2026", stil).size.height.toDp() }
    Canvas(Modifier.fillMaxWidth().height(116.dp + beschriftung).padding(horizontal = 20.dp, vertical = 4.dp)) {
        val unten = beschriftung.toPx() + 4.dp.toPx()
        val h = size.height - unten
        val w = size.width
        fun x(m: Int) = ((m - start).toFloat() / (ende - start).toFloat()).coerceIn(0f, 1f) * w
        for (l in laeufe) {
            if (l.rand) continue
            val a = x(maxOf(l.von, start))
            val b = x(l.bis ?: ende)
            if (b <= a) continue
            drawRect(cycleEffectColor(cycleEffect(d, l.art), s).copy(alpha = 0.22f), Offset(a, 0f), Size(b - a, h))
        }
        if (reihe.size > 1) {
            var lo = reihe.minOf { it.second }
            var hi = reihe.maxOf { it.second }
            if (hi - lo < 1e-9) { lo -= 1.0; hi += 1.0 }
            val pfad = Path()
            reihe.forEachIndexed { i, (m, v) ->
                val px = x(m)
                val py = h - ((v - lo) / (hi - lo)).toFloat() * (h - 4.dp.toPx()) - 2.dp.toPx()
                if (i == 0) pfad.moveTo(px, py) else pfad.lineTo(px, py)
            }
            drawPath(pfad, linie, style = Stroke(width = 1.5.dp.toPx()))
        }
        drawLine(achse.copy(alpha = 0.4f), Offset(0f, h), Offset(w, h), strokeWidth = 1.dp.toPx())
        val links = Zyklen.yearFor(start).toString()
        val rechts = Zyklen.yearFor(ende).toString()
        drawText(messer, links, Offset(0f, h + 2.dp.toPx()), stil)
        val br = messer.measure(rechts, stil).size.width
        drawText(messer, rechts, Offset(w - br, h + 2.dp.toPx()), stil)
    }
}

// One bar per completed phase of the same kind, the current one highlighted, plus the line of the median
@Composable
private fun DurationGraphic(d: ZyklenKatalog.Def, a: Zyklen.Auswertung) {
    val farbe = MaterialTheme.colorScheme.primary
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.labelSmall.copy(color = grau)
    val stilFett = MaterialTheme.typography.labelSmall.copy(color = farbe, fontWeight = FontWeight.SemiBold)
    val alle = a.dauern + a.dauer
    val groesst = alle.max().coerceAtLeast(1)
    val ein = d.einheit
    Canvas(Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 20.dp, vertical = 4.dp)) {
        val oben = 20.dp.toPx()
        val h = size.height - oben
        val n = alle.size
        val luecke = 3.dp.toPx()
        val breite = ((size.width - luecke * (n - 1)) / n).coerceAtLeast(2.dp.toPx())
        alle.forEachIndexed { i, v ->
            val bh = v.toFloat() / groesst * h
            val ist = i == n - 1
            drawRect(if (ist) farbe else grau.copy(alpha = 0.45f), Offset(i * (breite + luecke), oben + h - bh), Size(breite, bh))
        }
        a.median?.takeIf { a.n >= Zyklen.MIN_N }?.let { m ->
            val y = oben + h - (m / groesst).toFloat() * h
            drawLine(grau, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
        }
        // Value of the current phase above its bar, right-aligned
        val text = cycleDurationShort(a.dauer, ein)
        val br = messer.measure(text, stilFett).size.width
        val bx = ((n - 1) * (breite + luecke) + breite / 2 - br / 2f).coerceIn(0f, (size.width - br).coerceAtLeast(0f))
        val by = (oben + h - a.dauer.toFloat() / groesst * h - 14.dp.toPx()).coerceAtLeast(0f)
        drawText(messer, text, Offset(bx, by), stilFett)
        a.median?.takeIf { a.n >= Zyklen.MIN_N }?.let { m ->
            val mt = zt("g.median") + " " + cycleDurationShort(Math.round(m).toInt(), ein)
            drawText(messer, mt, Offset(0f, 0f), stil)
        }
    }
}

// Circle with direction triangle: the triangle shows the direction of the series (neutral), the circle carries the color of the effect
@Composable
private fun DirectionMark(hoch: Boolean?, farbe: Color) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(farbe.copy(alpha = 0.30f)), contentAlignment = Alignment.Center) {
        if (hoch != null) DirectionTriangle(if (hoch) 1.0 else -1.0, width = 14.dp, color = MaterialTheme.colorScheme.onSurface)
    }
}

// Chart of the collapsed card: the last six phases as bands in the color of their effect (the current one strong,
// with an edge at the top), thin separator lines at the changes, above them the series as a strong line, on the right at the end point the current
// value with unit, at the bottom start and end year. Without a series (NBER) the bands stand with the years of their start.
@Composable
private fun MiniCycle(d: ZyklenKatalog.Def, e: ZyklenKatalog.Ergebnis) {
    val s = LocalSignal.current
    val linie = MaterialTheme.colorScheme.onSurface
    val achse = MaterialTheme.colorScheme.onSurfaceVariant
    val messer = rememberTextMeasurer()
    val stilJahr = MaterialTheme.typography.labelSmall.copy(color = achse)
    val stilWert = MaterialTheme.typography.labelLarge.copy(color = linie, fontWeight = FontWeight.SemiBold)
    val sicht = e.laeufe.filter { !it.rand }.takeLast(6)
    val start = sicht.firstOrNull()?.von ?: return
    val ende = maxOf(e.jetzt, start + 1)
    val reihe = e.reihe.filter { it.first >= start }
    val wert = remember(e) { cycleCurrentText(d, e) }.takeIf { reihe.size > 1 }
    val jahrHoehe = with(androidx.compose.ui.platform.LocalDensity.current) { messer.measure("2026", stilJahr).size.height.toDp() }
    Canvas(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 18.dp).height(84.dp + jahrHoehe)
            .clip(RoundedCornerShape(Radius.card)).background(achse.copy(alpha = 0.07f)),
    ) {
        val rand = 14.dp.toPx()
        val oben = 12.dp.toPx()
        val unten = size.height - jahrHoehe.toPx() - 10.dp.toPx()
        val wertBreite = if (wert != null) messer.measure(wert, stilWert).size.width + 10.dp.toPx() else 0f
        val links = rand
        val rechts = size.width - rand - wertBreite
        fun x(m: Int) = links + ((m - start).toFloat() / (ende - start).toFloat()).coerceIn(0f, 1f) * (rechts - links)
        sicht.forEachIndexed { i, l ->
            val a = x(l.von)
            val b = x(l.bis ?: ende)
            if (b <= a) return@forEachIndexed
            val farbe = cycleEffectColor(cycleEffect(d, l.art), s)
            val laufend = l.bis == null
            drawRect(farbe.copy(alpha = if (laufend) 0.55f else if (i % 2 == 0) 0.34f else 0.20f), Offset(a, oben), Size(b - a, unten - oben))
            if (laufend) drawRect(farbe, Offset(a, oben), Size(b - a, 2.dp.toPx()))
            if (i > 0) drawLine(achse.copy(alpha = 0.45f), Offset(a, oben), Offset(a, unten), strokeWidth = 1.dp.toPx())
        }
        val jahrY = unten + 5.dp.toPx()
        val l0 = Zyklen.yearFor(start).toString()
        val r0 = Zyklen.yearFor(ende).toString()
        val rBreite = messer.measure(r0, stilJahr).size.width
        drawText(messer, l0, Offset(links, jahrY), stilJahr)
        drawText(messer, r0, Offset(rechts - rBreite, jahrY), stilJahr)
        if (wert == null) {
            // Without a series: year of the start of each phase, where there is enough room
            var frei = links + messer.measure(l0, stilJahr).size.width + 6.dp.toPx()
            sicht.drop(1).forEach { l ->
                val t = Zyklen.yearFor(l.von).toString()
                val tb = messer.measure(t, stilJahr).size.width
                val tx = x(l.von) + 3.dp.toPx()
                if (tx >= frei && tx + tb <= rechts - rBreite - 6.dp.toPx()) {
                    drawText(messer, t, Offset(tx, jahrY), stilJahr)
                    frei = tx + tb + 6.dp.toPx()
                }
            }
        } else {
            var lo = reihe.minOf { it.second }
            var hi = reihe.maxOf { it.second }
            if (hi - lo < 1e-9) { lo -= 1.0; hi += 1.0 }
            val pad = 10.dp.toPx()
            fun y(v: Double) = unten - pad - ((v - lo) / (hi - lo)).toFloat() * (unten - oben - 2 * pad)
            val pfad = Path()
            reihe.forEachIndexed { i, (m, v) -> if (i == 0) pfad.moveTo(x(m), y(v)) else pfad.lineTo(x(m), y(v)) }
            drawPath(pfad, linie, style = Stroke(width = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            val px = x(reihe.last().first)
            val py = y(reihe.last().second)
            drawCircle(linie, 4.5.dp.toPx(), Offset(px, py))
            val tm = messer.measure(wert!!, stilWert)
            val ty = (py - tm.size.height / 2f).coerceIn(2.dp.toPx(), (unten - tm.size.height).coerceAtLeast(2.dp.toPx()))
            drawText(messer, wert, Offset(px + 10.dp.toPx(), ty), stilWert)
        }
    }
}
