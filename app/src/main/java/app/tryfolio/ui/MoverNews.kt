package app.tryfolio.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.MoverGrund
import app.tryfolio.engine.NachrichtArt
import app.tryfolio.engine.NewsInfoAuswahl
import app.tryfolio.engine.NachrichtEinordnung
import app.tryfolio.i18n.S
import app.tryfolio.market.Rss
import app.tryfolio.plattform.horizontalScrollMaus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

// Mover und Schlagzeilen: Hinweise zu Zahlen und Analystenstufen, Zeile mit Grund und RVOL, Art und
// Kursbewegung je Schlagzeile mit den Filtern dazu.

// Zeitraeume der Mover in Tagen: 1T, 1W, 1M, 1J, 3J, 5J
internal val MOVER_TAGE = listOf(1, 7, 30, 365, 1095, 1825)

internal class MoverEintrag(val symbol: String, val name: String, val q: Quote, val aenderung: Double)

internal class MoverHinweise(val zahlen: Set<String>, val analyst: Set<String>) {
    companion object { val LEER = MoverHinweise(emptySet(), emptySet()) }
}

// Zahlen aus dem Kalender der Nasdaq (heute und gestern, montags auch der Freitag) und aus Schlagzeilen, Analystenstufen
// aus den Schlagzeilen der letzten zwei Tage. Genannte Werte erkennt der Katalog der Kandidaten.
@Composable
internal fun rememberMoverHinweise(state: AppState, kandidaten: List<Pair<String, String>>): MoverHinweise {
    val stand by state.news.stand.collectAsStateWithLifecycle()
    var kalender by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(Unit) {
        val heute = LocalDate.now(ZoneId.of("America/New_York"))
        val tage = buildList {
            add(heute); add(heute.minusDays(1))
            if (heute.dayOfWeek == DayOfWeek.MONDAY) add(heute.minusDays(3))
        }
        kalender = runCatching { state.quartalszahlen(tage).values.filterNotNull().flatten().map { it.symbol }.toSet() }.getOrDefault(emptySet())
    }
    LaunchedEffect(Unit) { if (stand.eintraege.isEmpty()) runCatching { state.newsLaden() } }
    var aus by remember { mutableStateOf(MoverHinweise.LEER) }
    LaunchedEffect(stand.eintraege, kandidaten, kalender) {
        if (kandidaten.isEmpty()) { aus = MoverHinweise(kalender, emptySet()); return@LaunchedEffect }
        val grenze = System.currentTimeMillis() - 2 * 86_400_000L
        aus = withContext(Dispatchers.Default) {
            val zahlen = HashSet(kalender)
            val analyst = HashSet<String>()
            for (e in stand.eintraege) {
                if (e.zeit in 1 until grenze) continue
                val arten = NachrichtArt.arten(e.titel)
                val z = NachrichtArt.Art.ZAHLEN in arten
                val a = NachrichtArt.Art.ANALYST in arten
                if (!z && !a) continue
                for ((s, _) in NachrichtEinordnung.firmenIn(e.titel, kandidaten)) { if (z) zahlen += s; if (a) analyst += s }
            }
            MoverHinweise(zahlen, analyst)
        }
    }
    return aus
}

// Zeile eines Movers: darunter Kurs und Grund, rechts die Aenderung mit RVOL.
@Composable
internal fun MoverZeile(state: AppState, e: MoverEintrag, hinweise: MoverHinweise, onOpen: (String) -> Unit) {
    // Unter 0,1 steht kein Wert (861: "0,0" bei Auslandsnotierungen mit kleinem Handel)
    val rvol = MoverGrund.rvol(e.q)?.takeIf { it >= 0.1 }
    val grund = MoverGrund.grund(e.q, e.symbol in hinweise.zahlen, e.symbol in hinweise.analyst)
    AssetRow(
        state = state, symbol = e.symbol, name = e.name,
        subtitle = Fmt.quotePreis(e.q),
        zusatz = listOfNotNull(app.tryfolio.sitzungsMarke(e.q).ifBlank { null }, rvol?.let { S.moverRvol(Fmt.num(it, 1)) }, grund?.let { S.moverGrund(it.ordinal) }).joinToString(PUNKT).ifBlank { null },
        change = e.aenderung, changeText = Fmt.pct(abs(e.aenderung)),
        onClick = { onOpen(e.symbol) },
    )
}

// Schlagzeile mit Art und, wenn eine Aktie genannt ist, deren Symbol
internal class NewsInfo(val arten: List<NachrichtArt.Art>, val symbol: String?)

// Art und genannte Aktie der juengsten 1000 Schlagzeilen (NewsInfoAuswahl), dazu aller Schlagzeilen aus extra (Reiter Depot, aeltere Schlagzeilen
// einer Art), im Hintergrund gerechnet. Schluessel ist die Kennung der Meldung; Gerechnetes bleibt erhalten.
@Composable
internal fun rememberNewsInfos(eintraege: List<Rss.Eintrag>, extra: List<Rss.Eintrag> = emptyList()): Map<String, NewsInfo> {
    var aus by remember { mutableStateOf<Map<String, NewsInfo>>(emptyMap()) }
    val katalog = remember { app.tryfolio.market.Catalog.get().aktien.map { it.s to it.n } }
    val bekannt = remember { java.util.concurrent.ConcurrentHashMap<String, NewsInfo>() }
    LaunchedEffect(eintraege, extra) {
        aus = withContext(Dispatchers.Default) {
            NewsInfoAuswahl.auswaehlen(eintraege, extra).associate { e ->
                e.id to bekannt.getOrPut(e.id + "|" + e.titel) { NewsInfo(NachrichtArt.arten(e.titel), NachrichtEinordnung.firmenIn(e.titel, katalog).firstOrNull()?.first) }
            }
        }
    }
    return aus
}

// Filter der Schlagzeilen: Art (null = alle) und Mindestbewegung der genannten Aktie in Prozent (0 = aus)
internal fun newsFilter(
    liste: List<Rss.Eintrag>, art: NachrichtArt.Art?, kursAb: Int, infos: Map<String, NewsInfo>, kurse: Map<String, Quote>,
): List<Rss.Eintrag> {
    if (art == null && kursAb <= 0) return liste
    return liste.filter { e ->
        val i = infos[e.id]
        (art == null || (i != null && art in i.arten)) &&
            (kursAb <= 0 || (i?.symbol?.let { s -> kurse[s]?.heutePct(System.currentTimeMillis())?.let { abs(it) >= kursAb } } == true))
    }
}

internal val NEWS_KURS_AB = listOf(1, 2, 5)

// Pillen ueber der Liste: Art der Schlagzeile und Mindestbewegung
@Composable
internal fun NewsArtenLeiste(
    art: NachrichtArt.Art?, kursAb: Int, onArt: (NachrichtArt.Art?) -> Unit, onKurs: (Int) -> Unit,
    // Themen-Filter (0.81): eine Pille vor den Arten, die ein Filterblatt oeffnet; ohne onThema fehlt sie
    thema: app.tryfolio.engine.NewsThemen.Thema? = null, onThema: ((app.tryfolio.engine.NewsThemen.Thema?) -> Unit)? = null,
    // Themen mit Meldungen in der Liste (0.88), haeufigste zuerst; ohne Angabe stehen alle Themen da
    themenListe: List<app.tryfolio.engine.NewsThemen.Thema>? = null,
    // Kategorien der Themen im Reiter Wichtigste (0.88); ohne onKat fehlen sie
    kategorien: List<app.tryfolio.engine.WichtigThemen.Kat> = emptyList(), kat: app.tryfolio.engine.WichtigThemen.Kat? = null,
    onKat: ((app.tryfolio.engine.WichtigThemen.Kat?) -> Unit)? = null,
    // Branche oder Thema (0.86): eine Pille nach den Themen mit Auswahlblatt; ohne onBranche fehlt sie
    branche: String? = null, brancheEintraege: List<Rss.Eintrag> = emptyList(), onBranche: ((String?) -> Unit)? = null,
) {
    val rollen = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().horizontalScrollMaus(rollen).padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(S.all, active = art == null && thema == null && branche == null && kat == null) { onArt(null); onThema?.invoke(null); onBranche?.invoke(null); onKat?.invoke(null) }
        if (onKat != null) kategorien.forEach { k -> Chip(app.tryfolio.i18n.WichtigTexte.kat(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, k), active = kat == k) { onKat(if (kat == k) null else k) } }
        if (onThema != null) NewsThemenPillen(themenListe ?: app.tryfolio.engine.NewsThemen.Thema.entries.filter { it != app.tryfolio.engine.NewsThemen.Thema.ANALYSEN }, thema, onThema)
        if (onBranche != null) NewsBranchenPille(branche, brancheEintraege, onBranche, rollen)
        NachrichtArt.Art.entries.forEach { a -> Chip(S.nwArt(a.ordinal), active = art == a) { onArt(if (art == a) null else a) } }
        NEWS_KURS_AB.forEach { x -> Chip(S.nwKursAb(x), active = kursAb == x) { onKurs(if (kursAb == x) 0 else x) } }
    }
}

// Zeile unter der Schlagzeile: Art, genannte Aktie und deren Kursaenderung
@Composable
internal fun NewsArtZeile(art: NachrichtArt.Art?, symbol: String?, aenderung: Double?, modifier: Modifier = Modifier) {
    if (art == null && (symbol == null || aenderung == null)) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val grau = MaterialTheme.colorScheme.onSurfaceVariant
        if (art != null) Text(S.nwArt(art.ordinal), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        if (art != null && symbol != null && aenderung != null) Text(PUNKT, style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        // Zahlenkuerzel (7203.T, 000660.KS) ersetzt der Name aus dem Katalog; ohne Namen entfaellt die Angabe
        val anzeige = symbol?.let { HeatmapBeschriftung.bezeichnung(it, app.tryfolio.market.Symbols.find(it)?.name, ohneEndung = false) }
        if (anzeige != null && aenderung != null) {
            Text(anzeige + " ", style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
            MetricValue(aenderung, Fmt.pct(abs(aenderung)), style = MaterialTheme.typography.labelSmall)
        }
    }
}

// Stand der Prozente in den Listen der groessten Bewegungen, wenn er nicht der heutige Handelstag ist (0.86): kleine Zeile unter der Ueberschrift
@Composable
internal fun BewegungenStandZeile(text: String) {
    Text(
        text, Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
