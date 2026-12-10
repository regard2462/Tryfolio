package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalScrollMaus
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.prognoseFuerWert
import app.tryfolio.data.Lang
import app.tryfolio.data.Wette
import app.tryfolio.i18n.S
import app.tryfolio.i18n.PrognoseQuellenTexte
import app.tryfolio.market.Prognose
import app.tryfolio.market.PrognoseWeitere
import app.tryfolio.plattform.LogoBild
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.net.URLEncoder

// Routen der Prediction Markets im Seitenstapel.
object PmRouten {
    const val START = "pm"
    // Prognosemaerkte zu einem Wert (Wertpapierseite): pm-w/KUERZEL
    fun wert(symbol: String): String = "pm-w/" + URLEncoder.encode(symbol, "UTF-8")
    fun wertSymbol(route: String): String = URLDecoder.decode(route.removePrefix("pm-w/"), "UTF-8")
    fun ereignis(q: Prognose.Quelle, id: String): String = "pm-e/${q.name}/" + URLEncoder.encode(id, "UTF-8")
    fun teile(route: String): Pair<Prognose.Quelle, String> {
        val rest = route.removePrefix("pm-e/")
        val q = runCatching { Prognose.Quelle.valueOf(rest.substringBefore('/')) }.getOrDefault(Prognose.Quelle.POLYMARKET)
        return q to URLDecoder.decode(rest.substringAfter('/'), "UTF-8")
    }
}

// Darstellung

// Wahrscheinlichkeit 0 bis 1 als Prozent; unter 1 % als „< 1 %“.
fun pmProzent(p: Double): String = when {
    p < 0.005 -> "< 1" + if (Fmt.decimalSep == ',') " %" else "%"
    p > 0.995 -> "> 99" + if (Fmt.decimalSep == ',') " %" else "%"
    else -> Fmt.pct(p * 100, 0)
}

// Name einer Seite in der Sprache der App (Yes/No uebersetzt, Mannschaften wie geliefert).
fun pmSeite(name: String): String = when (name.lowercase()) {
    "yes" -> S.pmYes
    "no" -> S.no
    else -> pmText(name)
}

// Uebersetzungen der Marktinhalte. Polymarket und Kalshi liefern Titel und Ausgaenge nur auf Englisch;
// mit einem eigenen DeepL-Schluessel fuellt die App diese Tabelle (siehe AppState.pmUebersetzen), sonst greift nur
// das kleine Woerterbuch in pmText.
object PmTexte {
    val karte = androidx.compose.runtime.mutableStateMapOf<String, String>()

    // Ob die Uebersetzung eingeschaltet ist (Deutsch mit DeepL-Schluessel); AppState.pmUebersetzen setzt es. Nur dann
    // werden Woerter in sonst englischen Titeln ersetzt.
    @Volatile var aktiv: Boolean = false
}

private val UNENTSCHIEDEN = Regex("^(Tie|Draw)(\\s*\\(.*\\))?$", RegexOption.IGNORE_CASE)

// Text eines Markts in der Sprache der App: auf Deutsch die DeepL-Uebersetzung, sonst feste Begriffe aus dem
// Woerterbuch („Tie“, „Draw“, „Other“, „More Markets“); auf Englisch unveraendert.
fun pmText(s: String): String {
    if (app.tryfolio.i18n.I18n.lang != Lang.DE || s.isBlank()) return s
    PmTexte.karte[s]?.let { return it }
    // Wiederkehrende Fragen (Zinsentscheid, Rezession, Oelpreis, Hormus, Wahlen) uebersetzt das Woerterbuch ohne Dienst
    app.tryfolio.engine.PmRegeln.deutsch(s)?.let { return it }
    UNENTSCHIEDEN.matchEntire(s.trim())?.let { m -> return "Unentschieden" + m.groupValues[2] }
    return when (s.trim().lowercase()) {
        "other", "others" -> "Andere"
        "yes" -> S.pmYes
        "no" -> S.no
        // Datumsangaben stehen in der Sprache der App („December 31, 2027“ wird „31.12.2027“)
        else -> app.tryfolio.engine.Runde2Logik.datumDeutsch(s).let { d ->
            d.replace(Regex("\\s+-\\s+More Markets$"), ", weitere Märkte").replace(Regex("\\bWinner\\b"), "Sieger").takeIf { PmTexte.aktiv } ?: d
        }
    }
}

// Feste Begriffe, die das Woerterbuch selbst uebersetzt (kosten bei DeepL keine Zeichen).
fun pmFesterBegriff(s: String): Boolean =
    UNENTSCHIEDEN.matchEntire(s.trim()) != null || s.trim().lowercase() in setOf("yes", "no", "other", "others") || app.tryfolio.engine.PmRegeln.deutsch(s) != null

// Kategorie eines Ereignisses in der Sprache der App, soweit sie in den Kategorien der Boerse vorkommt.
private fun pmKategorie(e: Prognose.Ereignis): String {
    val liste = Prognose.kategorien(e.quelle)
    val k = liste.firstOrNull { it.schluessel.isNotBlank() && (it.schluessel.equals(e.kategorie, true) || it.en.equals(e.kategorie, true)) }
    return k?.let { kategorieName(it) } ?: e.kategorie
}

private fun kategorieName(k: Prognose.Kategorie): String = if (app.tryfolio.i18n.I18n.lang == Lang.DE) k.de else k.en

private enum class PmReiter { WERT, POLYMARKET, KALSHI, MANIFOLD, METACULUS, GROSS, WETTEN }

// Umfang eines Ereignisses in der Einheit der Quelle: Umsatz in Dollar, Umsatz in Mana (Spielgeld) oder die Zahl der
// Prognostiker. So steht kein Spielgeld als Dollarbetrag da.
private fun pmUmfang(e: Prognose.Ereignis): String? = when (e.quelle) {
    Prognose.Quelle.MANIFOLD -> e.volumen.takeIf { it > 0 }?.let { S.pmVolume(PrognoseQuellenTexte.t("mana", Fmt.compact(it))) }
    Prognose.Quelle.METACULUS -> e.teilnehmer.takeIf { it > 0 }?.let { PrognoseQuellenTexte.t("prognostiker", Fmt.num(it.toDouble(), 0)) }
    else -> e.volumen.takeIf { it > 0 }?.let { S.pmVolume(Fmt.dollarKompakt(it)) }
}

// Seite der Quelle fuer den Quellenanhang (nur die Quellen ohne Echtgeld).
private fun pmQuellen(q: Prognose.Quelle): List<QuelleLink> = when (q) {
    Prognose.Quelle.MANIFOLD -> listOf(QuelleLink(q.anzeige, PrognoseWeitere.MANIFOLD_SEITE))
    Prognose.Quelle.METACULUS -> listOf(QuelleLink(q.anzeige, PrognoseWeitere.METACULUS_SEITE))
    else -> emptyList()
}

// Prediction Markets: Reiter Polymarket, Kalshi und Meine Wetten. Je Boerse Kategorien als Chips, eine
// Suche und die Liste der Ereignisse mit Wahrscheinlichkeit, Veraenderung und Umsatz. Ein Tipp oeffnet das Ereignis
// mit Verlauf, Ausgaengen und dem Blatt zum Wetten mit Uebungsgeld.
@Composable
fun PrognoseScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit, wert: String? = null) {
    val account by state.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // Metaculus antwortet nur mit dem Token eines eigenen Kontos: ohne Token kein Reiter (der Token steht unter Zugaenge)
    val mitToken = state.settingsFlow.collectAsStateWithLifecycle().value.keyMetaculus.isNotBlank()
    val reiter = remember(mitToken, wert) { PmReiter.entries.filter { (it != PmReiter.METACULUS || mitToken) && (it != PmReiter.WERT || wert != null) } }
    var gewaehlt by rememberSaveable { mutableStateOf((if (wert != null) PmReiter.WERT else PmReiter.POLYMARKET).name) }
    val pager = rememberPagerState(initialPage = reiter.indexOfFirst { it.name == gewaehlt }.coerceAtLeast(0)) { reiter.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { i -> reiter.getOrNull(i)?.let { gewaehlt = it.name } } }
    val listen = remember(reiter) { List(reiter.size) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)
    LaunchedEffect(Unit) { runCatching { state.wettenPruefen() } }
    val offen = account.wetten.count { it.offen }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.pmTitle, null, onBack)
        val wm = rememberReiterWidgetMenue(state) { i -> reiter.getOrNull(i)?.takeIf { it != PmReiter.WERT }?.let { app.tryfolio.data.WidgetVorgabe.prognose(it.name) } }
        MitlaufendeReiter(
            anzahl = reiter.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.menue(i) },
            titel = { i ->
                when (reiter[i]) {
                    PmReiter.WERT -> app.tryfolio.i18n.Nachrichten0812Texte.t("pw.reiter", wert?.substringBefore('.').orEmpty())
                    PmReiter.POLYMARKET -> "Polymarket"
                    PmReiter.KALSHI -> "Kalshi"
                    PmReiter.MANIFOLD -> "Manifold"
                    PmReiter.METACULUS -> "Metaculus"
                    PmReiter.GROSS -> S.pmGross
                    PmReiter.WETTEN -> S.pmMyBets
                }
            },
            modifier = Modifier.padding(vertical = 12.dp),
            zusatz = { i -> if (reiter[i] == PmReiter.WETTEN && offen > 0) offen.toString() else null },
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mausWischen(pager), beyondViewportPageCount = 1) { seite ->
            when (reiter[seite]) {
                PmReiter.WERT -> WertListe(state, wert.orEmpty(), listen[seite], oeffnen)
                PmReiter.POLYMARKET -> BoersenListe(state, Prognose.Quelle.POLYMARKET, listen[seite], oeffnen)
                PmReiter.KALSHI -> BoersenListe(state, Prognose.Quelle.KALSHI, listen[seite], oeffnen)
                PmReiter.MANIFOLD -> BoersenListe(state, Prognose.Quelle.MANIFOLD, listen[seite], oeffnen)
                PmReiter.METACULUS -> BoersenListe(state, Prognose.Quelle.METACULUS, listen[seite], oeffnen)
                PmReiter.GROSS -> GrosseWettenListe(state, listen[seite], oeffnen)
                PmReiter.WETTEN -> WettenListe(state, listen[seite], oeffnen)
            }
        }
    }
}

// Feste Gruppen der grossen Wetten (5.94) in dieser Reihenfolge, je mit den Themen aus Prognose.THEMEN, die dazu
// zaehlen. Krypto, Sport, Kultur und Sonstiges stehen nur unter „Alle“.
private val GROSS_GRUPPEN: List<Pair<Prognose.Kategorie, Set<String>>> = listOf(
    Prognose.Kategorie("economy", "Wirtschaft", "Economy") to setOf("economy", "fed", "tariffs"),
    Prognose.Kategorie("finance", "Finanzen", "Finance") to setOf("finance", "earnings"),
    Prognose.Kategorie("geopolitics", "Geopolitik", "Geopolitics") to setOf("geopolitics", "ukraine", "middle-east"),
    Prognose.Kategorie("middle-east", "Nahost", "Middle East") to setOf("middle-east"),
    Prognose.Kategorie("politics", "Politik", "Politics") to setOf("politics"),
    Prognose.Kategorie("world", "Welt", "World") to setOf("world", "weather"),
    Prognose.Kategorie("elections", "Wahlen", "Elections") to setOf("elections"),
    Prognose.Kategorie("tech", "Technik", "Tech") to setOf("tech", "ai"),
)

// Groesste Wetten bei Polymarket im gewaehlten Zeitraum, nach Einsatz, auf Wunsch nur ein Thema oder ohne Sport.
// Seit 5.92 zweite Ansicht: auffaellige Wetten erfolgreicher Haendler (Wettprofis).
@Composable
private fun GrosseWettenListe(state: AppState, liste: LazyListState, oeffnen: (String) -> Unit) {
    var zeit by rememberSaveable { mutableStateOf(Prognose.WettZeit.TAG) }
    var thema by rememberSaveable { mutableStateOf(app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL) }
    var profis by rememberSaveable { mutableStateOf(false) }
    var ohneSport by rememberSaveable { mutableStateOf(false) }
    var wetten by remember(zeit) { mutableStateOf<List<Prognose.GrosseWette>?>(null) }
    var fehler by remember(zeit) { mutableStateOf(false) }
    var auffaellig by remember(zeit) { mutableStateOf<List<app.tryfolio.engine.Wettprofis.Auffaellig>?>(null) }
    var profiFehler by remember(zeit) { mutableStateOf(false) }
    LaunchedEffect(zeit) {
        wetten = runCatching { state.prognose.grosseWetten(zeit) }.getOrNull()
        fehler = wetten == null
        wetten?.let { l -> runCatching { state.pmUebersetzen(l.map { it.titel } + l.map { it.ausgang }) } }
    }
    // Die Profis erst laden, wenn die Ansicht gewaehlt ist (rund 35 Abfragen)
    LaunchedEffect(zeit, profis) {
        if (!profis || auffaellig != null) return@LaunchedEffect
        auffaellig = runCatching { state.prognose.auffaelligeWetten(zeit) }.getOrNull()
        profiFehler = auffaellig == null
        auffaellig?.let { l -> runCatching { state.pmUebersetzen(l.map { it.wette.titel } + l.map { it.wette.ausgang }) } }
    }
    val l = wetten
    // Feste Gruppen in fester Reihenfolge (5.94)
    val gruppe = GROSS_GRUPPEN.firstOrNull { it.first.schluessel == thema }?.second
    val gezeigt = remember(l, thema, ohneSport) {
        if (thema == app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL) l?.let { app.tryfolio.engine.PrognoseAuswahl.grosse(it) }
        else l?.filter { (gruppe == null || it.thema in gruppe) && (!ohneSport || it.thema != "sports") }
    }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "ansicht") {
            Row(
                Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip(S.pmGrossGroesste, active = !profis) { profis = false }
                Chip(S.pmProfis, active = profis) { profis = true }
            }
        }
        item(key = "zeit") {
            ZeitLeiste(Prognose.WettZeit.entries.map { S.pmGrossZeit2(it.name) }, selected = zeit.ordinal,
                onSelect = { zeit = Prognose.WettZeit.entries[it] }, modifier = Modifier.padding(horizontal = 12.dp))
        }
        // Was Farbe und Dreieck der Betraege sagen (2538f)
        item(key = "legende") {
            Text(app.tryfolio.i18n.Runde10cTexte.t("gw.legende"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        item(key = "ggl") {
            Text(PrognoseQuellenTexte.t("ggl.hinweis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        if (profis) {
            val a = auffaellig
            when {
                a == null && !profiFehler -> item { Lade(S.pmProfisLaedt) }
                a.isNullOrEmpty() -> item { Hinweis(if (profiFehler) S.pmGrossKeine else S.pmProfisKeine) }
                else -> items(a.size, key = { "p-$it" }) { i ->
                    if (i > 0) Trennlinie()
                    ProfiWetteZeile(a[i]) { if (a[i].wette.ereignis.isNotBlank()) oeffnen(PmRouten.ereignis(Prognose.Quelle.POLYMARKET, a[i].wette.ereignis)) }
                }
            }
            item { AufklappText(S.pmProfisText, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), nachZeile = true) }
            item { Spacer(Modifier.height(40.dp)) }
            return@LazyColumn
        }
        item(key = "themen") {
            Row(
                Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip(S.pmWichtigste, active = thema == app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL) { thema = app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL; ohneSport = false }
                Chip(S.all, active = thema.isEmpty() && !ohneSport) { thema = ""; ohneSport = false }
                GROSS_GRUPPEN.forEach { (k, _) -> Chip(kategorieName(k), active = k.schluessel == thema) { thema = k.schluessel; ohneSport = false } }
                if (l.orEmpty().any { it.thema == "sports" }) Chip(S.pmOhneSport, active = ohneSport && thema.isEmpty()) { ohneSport = !ohneSport; thema = "" }
            }
        }
        when {
            l == null && !fehler -> item { Lade(S.pmLoading) }
            gezeigt.isNullOrEmpty() -> item { Hinweis(S.pmGrossKeine) }
            else -> items(gezeigt.size, key = { "g-$it" }) { i ->
                if (i > 0) Trennlinie()
                GrosseWetteZeile(gezeigt[i]) { if (gezeigt[i].ereignis.isNotBlank()) oeffnen(PmRouten.ereignis(Prognose.Quelle.POLYMARKET, gezeigt[i].ereignis)) }
            }
        }
        item { AufklappText(S.pmGrossText2 + "\n" + S.pmWichtigsteAus, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), nachZeile = true) }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Auffaellige Wette eines erfolgreichen Haendlers: Markt, Seite und Preis, darunter Platz in der Rangliste und Gruende.
@Composable
private fun ProfiWetteZeile(a: app.tryfolio.engine.Wettprofis.Auffaellig, onClick: () -> Unit) {
    val w = a.wette
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(pmText(w.titel), style = MaterialTheme.typography.titleSmall)
            Text(
                S.pmGrossZeile(pmText(w.ausgang), pmProzent(w.preis), Fmt.relative(w.zeit)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PunktText(
                (listOfNotNull(a.profi.name.takeIf { it.isNotBlank() }, S.pmProfiPlatz(a.profi.rang, a.profi.kategorie, a.profi.zeit == "MONTH")) + a.gruende.map { S.pmProfiGrund(it.name) }).joinToString("  "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.width(12.dp))
        ChangeValue(if (w.kauf) 1.0 else -1.0, Fmt.dollarKompakt(w.betrag), nullAusText = false)
    }
}

// Eine echte Position: Markt, Seite, Anteile zum Einstand, heutiger Wert und Ergebnis in Dollar.
@Composable
private fun EchteZeile(p: Prognose.EchtePosition, onClick: () -> Unit) {
    val signal = LocalSignal.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(pmText(p.titel), style = MaterialTheme.typography.titleSmall)
            PunktText(
                S.pmEchtZeile(pmText(p.ausgang), Fmt.num(p.anteile, 0), pmProzent(p.einstand), pmProzent(p.kurs)) + if (p.einloesbar) "  " + S.pmEchtEinloesbar else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.dollarKompakt(p.wert), style = MaterialTheme.typography.titleSmall)
            Text((if (p.gewinn >= 0) "+" else "−") + Fmt.dollarKompakt(kotlin.math.abs(p.gewinn)), style = MaterialTheme.typography.bodySmall, color = signal.forChange(p.gewinn))
        }
    }
}

@Composable
private fun GrosseWetteZeile(w: Prognose.GrosseWette, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(pmText(w.titel), style = MaterialTheme.typography.titleSmall)
            Text(
                S.pmGrossZeile(pmText(w.ausgang), pmProzent(w.preis), Fmt.relative(w.zeit)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        ChangeValue(if (w.kauf) 1.0 else -1.0, Fmt.dollarKompakt(w.betrag), nullAusText = false)
    }
}

// Liste einer Boerse: Suche, Kategorien, Ereignisse; am Ende „Mehr laden“.
@Composable
private fun BoersenListe(state: AppState, quelle: Prognose.Quelle, liste: LazyListState, oeffnen: (String) -> Unit) {
    val kategorien = Prognose.kategorien(quelle)
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    // Metaculus antwortet nur mit dem Token eines eigenen Kontos (Zugaenge)
    val token = einstellungen.keyMetaculus
    val ohneToken = quelle == Prognose.Quelle.METACULUS && token.isBlank()
    var kategorie by rememberSaveable(quelle) { mutableStateOf(app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL) }
    var suche by rememberSaveable(quelle) { mutableStateOf("") }
    var ereignisse by remember(quelle, kategorie) { mutableStateOf<List<Prognose.Ereignis>?>(null) }
    var weiter by remember(quelle, kategorie) { mutableStateOf<String?>(null) }
    var fehler by remember(quelle, kategorie) { mutableStateOf(false) }
    var laedt by remember(quelle, kategorie) { mutableStateOf(false) }
    var treffer by remember(quelle) { mutableStateOf<List<Prognose.Ereignis>?>(null) }
    // Fragen, deren Wahrscheinlichkeit die Quelle dem Konto nicht ausgibt
    var verborgen by remember(quelle, kategorie) { mutableStateOf(0) }
    // Die Liste stammt aus dem Speicher, der frische Abruf kam nicht an
    var gemerkt by remember(quelle, kategorie) { mutableStateOf(false) }
    // Stand der gemerkten Liste (ms), 0 unbekannt
    var listenStand by remember(quelle, kategorie) { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()
    // Ohne Verbindung steht der Hinweis samt Stand der Liste auch dann, wenn der Ausfall erst nach dem Laden auffiel
    val offline by androidx.compose.runtime.produceState(false) { while (true) { value = state.market.ohneVerbindung(); delay(2_000) } }
    LaunchedEffect(quelle, kategorie, offline, laedt) {
        if (offline && !laedt && !ereignisse.isNullOrEmpty() && listenStand == 0L) {
            val wichtig = kategorie == app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL
            listenStand = runCatching { if (wichtig) state.prognose.sofortStandWichtigste(quelle) else state.prognose.sofortStand(quelle, kategorie) }.getOrDefault(0L)
        }
    }

    LaunchedEffect(quelle, kategorie, token) {
        if (ohneToken) return@LaunchedEffect
        laedt = true
        val wichtig = kategorie == app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL
        // Zuerst der letzte Stand (Speicher oder Geraet), dann frisch aus dem Netz
        val alt = runCatching { if (wichtig) state.prognose.sofortWichtigste(quelle) else state.prognose.sofort(quelle, kategorie) }.getOrNull()
        if (alt != null && alt.ereignisse.isNotEmpty()) {
            ereignisse = alt.ereignisse
            weiter = alt.weiter
            verborgen = alt.verborgen
        }
        val s = runCatching { if (wichtig) state.prognose.wichtigste(quelle) else state.prognose.liste(quelle, kategorie) }.getOrNull()
        if (s != null || ereignisse == null) {
            ereignisse = s?.ereignisse ?: emptyList()
            weiter = s?.weiter
            fehler = s == null
            verborgen = s?.verborgen ?: 0
        }
        val ausSpeicher = s == null || state.prognose.ausGemerktem(quelle, kategorie, wichtig)
        gemerkt = ausSpeicher && !ereignisse.isNullOrEmpty()
        if (ausSpeicher || state.market.ohneVerbindung()) listenStand = runCatching { if (wichtig) state.prognose.sofortStandWichtigste(quelle) else state.prognose.sofortStand(quelle, kategorie) }.getOrDefault(0L)
        laedt = false
    }
    LaunchedEffect(quelle, suche) {
        val q = suche.trim()
        if (q.length < 2 || ohneToken) { treffer = null; return@LaunchedEffect }
        delay(400)
        treffer = runCatching { state.prognose.suche(quelle, q) }.getOrNull() ?: emptyList()
    }
    val gezeigt = treffer ?: ereignisse
    // Marktinhalte ins Deutsche (mit DeepL-Schluessel); bekannte Uebersetzungen kosten nichts
    LaunchedEffect(gezeigt) {
        gezeigt?.let { l -> state.pmUebersetzen(l.flatMap { e -> listOf(e.titel) + e.maerkte.take(3).map { it.titel } }) }
    }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        if (quelle.wettbar) item(key = "ggl") {
            Text(PrognoseQuellenTexte.t("ggl.hinweis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        // Art der Quelle: kein Echtgeld
        if (!quelle.wettbar && PrognoseQuellenTexte.t("art.${quelle.name}").isNotBlank()) item(key = "art") { HinweisInfo(PrognoseQuellenTexte.t("art.${quelle.name}")) }
        if (ohneToken) {
            item(key = "ohne-token") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Text(PrognoseQuellenTexte.t("mc.ohneToken"), style = MaterialTheme.typography.bodyMedium)
                    Text(PrognoseQuellenTexte.t("mc.tokenEintragen"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textKlick(0.dp) { oeffnen("zugaenge") }.padding(vertical = 6.dp))
                }
            }
            return@LazyColumn
        }
        // Auch ein Speicherstand, den die Abruffunktion statt eines Fehlers lieferte, steht mit dem Hinweis da (wie im Kalender)
        if (gemerkt || (!laedt && !ereignisse.isNullOrEmpty() && offline)) item(key = "gemerkt") {
            Text(app.tryfolio.i18n.Runde10cTexte.t("of.gemerkt") + (if (listenStand > 0) " " + standText(listenStand) else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        item(key = "suche") {
            OutlinedTextField(
                value = suche,
                onValueChange = { suche = it.take(60) },
                placeholder = { Text(S.pmSearchHint) },
                singleLine = true,
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        if (treffer == null) {
            item(key = "kategorien") {
                Row(
                    Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Chip(S.pmWichtigste, active = kategorie == app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL) { kategorie = app.tryfolio.engine.PrognoseAuswahl.SCHLUESSEL }
                    kategorien.forEach { k -> Chip(kategorieName(k), active = k.schluessel == kategorie) { kategorie = k.schluessel } }
                }
            }
        }
        when {
            gezeigt == null -> item { Lade(S.pmLoading) }
            gezeigt.isEmpty() && treffer == null && verborgen > 0 -> item { Hinweis(PrognoseQuellenTexte.t("mc.verborgen", verborgen.toString())) }
            gezeigt.isEmpty() -> item { EmptyHint(if (fehler) S.pmUnreachable else S.pmNoResults) }
            else -> itemsIndexed(gezeigt.distinctBy { it.quelle to it.id }, key = { _, it -> "e-${it.quelle}-${it.id}" }) { zi, e -> MitTrenner(zi > 0) { EreignisZeile(state, e) { oeffnen(PmRouten.ereignis(e.quelle, e.id)) } } }
        }
        if (treffer == null && weiter != null && !gezeigt.isNullOrEmpty()) {
            item(key = "mehr") {
                Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                    if (laedt) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else FloatingPill(S.pmMore, filled = false) {
                        scope.launch {
                            laedt = true
                            val s = runCatching { state.prognose.liste(quelle, kategorie, weiter) }.getOrNull()
                            if (s != null) {
                                val schon = ereignisse.orEmpty().map { it.id }.toHashSet()
                                ereignisse = ereignisse.orEmpty() + s.ereignisse.filter { it.id !in schon }
                                weiter = s.weiter
                            }
                            laedt = false
                        }
                    }
                }
            }
        }
        // Auf Deutsch ohne DeepL-Schluessel: woher das Englisch kommt und wie man uebersetzen laesst
        if (app.tryfolio.i18n.I18n.lang == Lang.DE && einstellungen.keyDeepl.isBlank()) {
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Text(if (quelle.wettbar) S.pmTranslateHint else PrognoseQuellenTexte.t("englisch", quelle.anzeige), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(S.newsKeyEnter, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textKlick(0.dp) { oeffnen("zugaenge") }.padding(vertical = 6.dp))
                }
            }
        }
        if (quelle.wettbar) item { HinweisInfo(S.pmDataNote(quelle.anzeige)) }
        else {
            item { HinweisInfo(PrognoseQuellenTexte.t("daten", quelle.anzeige)) }
            item(key = "quellen") { QuellenAnhang(pmQuellen(quelle)) }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Prognosemaerkte zu einem Wert (PrognoseWert): Treffer der offenen Suche bei Polymarket, die den Firmennamen oder das Kuerzel nennen.
@Composable
private fun WertListe(state: AppState, symbol: String, liste: LazyListState, oeffnen: (String) -> Unit) {
    var ereignisse by remember(symbol) { mutableStateOf<List<Prognose.Ereignis>?>(null) }
    LaunchedEffect(symbol) { ereignisse = runCatching { state.prognoseFuerWert(symbol) }.getOrDefault(emptyList()) }
    val gezeigt = ereignisse
    LaunchedEffect(gezeigt) {
        gezeigt?.let { l -> state.pmUebersetzen(l.flatMap { e -> listOf(e.titel) + e.maerkte.take(3).map { it.titel } }) }
    }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        when {
            gezeigt == null -> item(key = "lade") { Lade(S.pmLoading) }
            gezeigt.isEmpty() -> item(key = "leer") { Hinweis(app.tryfolio.i18n.Nachrichten0812Texte.t("pw.leer")) }
            else -> itemsIndexed(gezeigt, key = { _, it -> "w-${it.id}" }, contentType = { _, _ -> "ereignis" }) { zi, e -> MitTrenner(zi > 0) { EreignisZeile(state, e) { oeffnen(PmRouten.ereignis(e.quelle, e.id)) } } }
        }
        item(key = "hinweis") { HinweisInfo(app.tryfolio.i18n.Nachrichten0812Texte.t("pw.hinweis")) }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun Lade(text: String) {
    Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Hinweis(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
    )
}

// Bild des Ereignisses (Polymarket) oder der Anfangsbuchstabe der Boerse.
@Composable
private fun EreignisBild(e: Prognose.Ereignis, groesse: androidx.compose.ui.unit.Dp = 40.dp, abstandRechts: androidx.compose.ui.unit.Dp = 0.dp) {
    var fehler by remember(e.bild) { mutableStateOf(e.bild.isBlank() || Vorfuehrung.aktiv) }
    // Manifold und Metaculus ohne Bild: keine Kachel, der Text nimmt die Breite
    if (fehler && e.quelle in OHNE_PLATZHALTER) return
    // Fotos und Flaggen im Original, einfache Symbole nach der Logo-Einstellung
    if (!fehler) SymbolBild(e.bild, null, groesse, RoundedCornerShape(10.dp), MaterialTheme.colorScheme.surfaceContainerHigh, 0.dp, ContentScale.Crop) { fehler = true }
    else Box(
        Modifier.size(groesse).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        // ohne Bild (Kalshi liefert in der Suche keine): Anfangsbuchstabe des Ereignisses
        Text(e.titel.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: e.quelle.anzeige.take(1),
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.width(abstandRechts))
}

private val OHNE_PLATZHALTER = setOf(Prognose.Quelle.MANIFOLD, Prognose.Quelle.METACULUS)

// Eine Zeile der Liste: Bild, Titel, die wichtigsten Ausgaenge oder Umsatz und Ende, rechts die Wahrscheinlichkeit.
@Composable
private fun EreignisZeile(state: AppState, e: Prognose.Ereignis, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val oben = e.maerkte.first()
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        EreignisBild(e, abstandRechts = 12.dp)
        Column(Modifier.weight(1f)) {
            Text(pmText(e.titel), style = MaterialTheme.typography.titleSmall)
            if (e.binaer) {
                PunktText(
                    listOfNotNull(
                        pmUmfang(e),
                        e.ende.takeIf { it > 0 }?.let { S.pmEnds(Fmt.date(it)) },
                    ).joinToString("  ")
                )
            } else {
                AusgangsZeilen(e.maerkte.take(3))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(pmProzent(oben.chance), style = MaterialTheme.typography.titleMedium)
            val d = oben.aenderung
            if (d != null && kotlin.math.abs(d) >= 0.5) {
                Text(
                    (if (d > 0) "+" else "−") + Fmt.num(kotlin.math.abs(d), 0) + " " + S.fwPunkte,
                    style = MaterialTheme.typography.bodySmall, color = signal.forChange(d), maxLines = 1, softWrap = false,
                )
                // Bezug der Aenderung: die letzten 24 Stunden
                Text(S.pmIn24h, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            } else if (d != null) {
                // Ohne Bewegung steht dieselbe Angabe mit null, damit jede Karte sie zeigt
                Text("0 " + S.fwPunkte, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                Text(S.pmIn24h, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
            // [0912] Stand von vor etwa einem Monat aus der lokalen Ablage; erst nach ein paar Wochen Nutzung
            versionsRueck(state, "pm:${e.quelle}:${oben.id}", oben.chance) { pmProzent(it) }?.let { r ->
                Text(
                    app.tryfolio.i18n.Versionen0912Texte.vor(r.tage, r.text), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false,
                )
            }
        }
    }
}

// Die ersten Ausgaenge eines Ereignisses als kleine Tabelle: Name links, Balken mit der Wahrscheinlichkeit, Wert rechts
// in fester Spalte. Der Name bricht um, der Wert nie.
@Composable
private fun AusgangsZeilen(maerkte: List<Prognose.Markt>) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.padding(top = 2.dp)) {
        maerkte.forEachIndexed { i, m ->
            val farbe = AnteilsFarben.folge(i)
            val anteil = m.chance.coerceIn(0.0, 1.0).toFloat()
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(pmText(m.titel), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Canvas(Modifier.width(48.dp).height(5.dp)) {
                    drawRoundRect(bahn, size = size, cornerRadius = CornerRadius(size.height / 2))
                    if (anteil > 0f) drawRoundRect(farbe, size = Size((size.width * anteil).coerceAtLeast(size.height), size.height), cornerRadius = CornerRadius(size.height / 2))
                }
                Text(
                    pmProzent(m.chance), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(44.dp), maxLines = 1, softWrap = false, textAlign = TextAlign.End,
                )
            }
        }
    }
}

// Meine Wetten

@Composable
private fun WettenListe(state: AppState, liste: LazyListState, oeffnen: (String) -> Unit) {
    val account by state.account.collectAsStateWithLifecycle()
    val kurse by state.wettKurse.collectAsStateWithLifecycle()
    val offen = account.wetten.filter { it.offen }.sortedByDescending { it.eroeffnet }
    val zu = account.wetten.filter { !it.offen }.sortedByDescending { it.geschlossen }
    var verkaufen by remember { mutableStateOf<Wette?>(null) }
    // Echte Positionen bei Polymarket, wenn unter Zugaenge eine Adresse steht
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val adresse = einstellungen.polyAdresse
    var echte by remember(adresse) { mutableStateOf<List<Prognose.EchtePosition>?>(null) }
    LaunchedEffect(adresse) {
        if (adresse.isBlank()) return@LaunchedEffect
        echte = runCatching { state.prognose.echtePositionen(adresse) }.getOrNull()
        echte?.let { l -> runCatching { state.pmUebersetzen(l.map { it.titel } + l.map { it.ausgang }) } }
    }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        if (adresse.isNotBlank()) {
            item(key = "echt-kopf") { SectionHeader(S.pmEchtTitel) }
            val l = echte
            when {
                l == null -> item(key = "echt-lade") { Lade(S.pmLoading) }
                l.isEmpty() -> item(key = "echt-leer") { Hinweis(S.pmEchtKeine) }
                else -> {
                    item(key = "echt-summe") {
                        val signal = LocalSignal.current
                        val g = l.sumOf { it.gewinn }
                        KeyValueRow(S.pmValue, Fmt.dollarKompakt(l.sumOf { it.wert }))
                        KeyValueRow(S.result, (if (g >= 0) "+" else "−") + Fmt.dollarKompakt(kotlin.math.abs(g)), signal.forChange(g))
                    }
                    itemsIndexed(l.sortedByDescending { it.wert }, key = { _, it -> "echt-${it.ereignis}-${it.ausgang}-${it.titel}" }) { zi, p ->
                        MitTrenner(zi > 0) { EchteZeile(p) { if (p.ereignis.isNotBlank()) oeffnen(PmRouten.ereignis(Prognose.Quelle.POLYMARKET, p.ereignis)) } }
                    }
                }
            }
            item(key = "echt-hinweis") { HinweisInfo(S.pmEchtHinweis) }
            item(key = "echt-uebung") { SectionHeader(S.pmUebungTitel) }
        }
        if (account.wetten.isEmpty()) {
            item { EmptyHint(S.pmNoBets) }
        } else {
            item {
                val u = app.tryfolio.engine.Wetten.uebersicht(account.wetten, kurse)
                val signal = LocalSignal.current
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    KartenZeile(S.pmOpenBets, u.offen.toString())
                    KartenZeile(S.pmAmount, Fmt.euro(u.einsatz))
                    KartenZeile(S.pmValue, Fmt.euro(u.wert))
                    if (u.abgeschlossen == 0) {
                        KartenZeile(S.result, Fmt.signedEuro(u.ergebnisOffen), signal.forChange(u.ergebnisOffen), betont = true)
                    } else {
                        // Mit abgeschlossenen Wetten: beide Teile und die Summe (wie am Ende des Verlaufs)
                        KartenZeile(S.pmResultOpen, Fmt.signedEuro(u.ergebnisOffen), signal.forChange(u.ergebnisOffen))
                        KartenZeile(S.pmResultClosed, Fmt.signedEuro(u.ergebnisAbgeschlossen), signal.forChange(u.ergebnisAbgeschlossen),
                            unter = S.pmClosedCount(u.abgeschlossen))
                        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outline)
                        KartenZeile(S.pmResultTotal, Fmt.signedEuro(u.gesamt), signal.forChange(u.gesamt), betont = true)
                    }
                }
            }
            item(key = "verlauf") { WettVerlauf(state) }
            if (offen.isNotEmpty()) item { SectionHeader(S.open) }
            itemsIndexed(offen, key = { _, it -> "w-${it.id}" }) { zi, w ->
                MitTrenner(zi > 0) {
                    WettZeile(w, kurse[w.id] ?: w.kurs, onVerkaufen = { verkaufen = w }) {
                        oeffnen(PmRouten.ereignis(Prognose.Quelle.valueOf(w.quelle), w.ereignis))
                    }
                }
            }
            if (zu.isNotEmpty()) item { SectionHeader(S.pmClosed) }
            itemsIndexed(zu, key = { _, it -> "z-${it.id}" }) { zi, w ->
                MitTrenner(zi > 0) { WettZeile(w, w.kurs, onVerkaufen = null) { oeffnen(PmRouten.ereignis(Prognose.Quelle.valueOf(w.quelle), w.ereignis)) } }
            }
        }
        item { HinweisInfo(praxisNotiz()) }
        item { Spacer(Modifier.height(40.dp)) }
    }
    verkaufen?.let { w -> VerkaufenDialog(state, w) { verkaufen = null } }
}

// Zeitraeume des Wettverlaufs; 0 = alles.
private enum class WettZeitraum(val tage: Int) { W1(7), M1(30), MAX(0) }

// Portfoliograph der Wetten: Ergebnis aller Wetten in Euro ueber die Zeit, mit Marken fuer Kaeufe und
// Abschluesse. Die Kursverlaeufe der einzelnen Wetten laedt die Karte selbst (zehn Minuten zwischengespeichert).
@Composable
private fun WettVerlauf(state: AppState) {
    val account by state.account.collectAsStateWithLifecycle()
    val kurse by state.wettKurse.collectAsStateWithLifecycle()
    val wetten = account.wetten
    var verlaeufe by remember { mutableStateOf<Map<String, List<Pair<Long, Double>>>?>(null) }
    LaunchedEffect(wetten.map { it.id to it.status }) {
        verlaeufe = kotlinx.coroutines.coroutineScope {
            wetten.map { w -> async { w.id to runCatching { state.prognose.wettVerlauf(w) }.getOrDefault(emptyList()) } }.awaitAll()
        }.toMap()
    }
    var zeitraum by rememberSaveable { mutableStateOf(WettZeitraum.MAX) }
    val v = verlaeufe
    val jetzt = remember(account.transactions.size, v) { System.currentTimeMillis() }
    val aktuell = remember(kurse, wetten) { wetten.filter { it.offen }.associate { it.id to (kurse[it.id] ?: it.kurs) } }
    val punkte = remember(account.transactions, v, aktuell) {
        if (v == null) emptyList() else app.tryfolio.engine.Wetten.verlauf(account.transactions, v, aktuell, jetzt)
    }
    val buchungen = remember(account.transactions) { app.tryfolio.engine.Wetten.buchungen(account.transactions) }
    if (wetten.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        SectionHeader(S.pmHistory)
        if (v == null) {
            Text(S.pmHistoryLoading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
            return@Column
        }
        val start = if (zeitraum.tage == 0) 0L else jetzt - zeitraum.tage * 86_400_000L
        val sichtbar = punkte.filter { it.first >= start }.let { l ->
            // ein Punkt am Anfang des Zeitraums, damit die Linie dort beginnt
            val davor = punkte.lastOrNull { it.first < start }
            if (davor != null && start > 0) listOf(start to davor.second) + l else l
        }
        val marken = buchungen.filter { it.t >= start }.map { b ->
            val datum = Fmt.date(b.t)
            Marke(b.t, S.pmHistoryMark(b.tag, datum, Fmt.euro(kotlin.math.abs(b.betrag)), pmSeite(b.seite), b.titel), b.kauf)
        }
        ZeitLeiste(WettZeitraum.entries.map { S.pmHistoryRange(it.tage) }, selected = zeitraum.ordinal,
            onSelect = { zeitraum = WettZeitraum.entries[it] }, modifier = Modifier.padding(horizontal = 12.dp))
        if (sichtbar.size < 2) {
            Text(S.pmHistoryNone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
        } else {
            VergleichsChart(
                linien = listOf(Linie(S.result, sichtbar, MaterialTheme.colorScheme.onSurface)),
                format = { Fmt.signedEuro(it) },
                modifier = Modifier.padding(top = 6.dp),
                hoehe = 190.dp,
                marken = marken,
                // bis zwei Tage mit Uhrzeit, sonst das Datum
                zeit = { if (sichtbar.last().first - sichtbar.first().first < 2 * 86_400_000L) Fmt.dayMonth(it) + " " + Fmt.time(it) else Fmt.date(it) },
                nullLinie = 0.0,
            )
        }
        HinweisInfo(S.pmHistoryNote)
    }
}

// Zeile der Ergebniskarte: Beschriftung links (darf umbrechen), Wert rechts auf Hoehe der ersten Zeile, Unterzeile klein unter der Beschriftung.
@Composable
private fun KartenZeile(beschriftung: String, wert: String, farbe: androidx.compose.ui.graphics.Color? = null, unter: String? = null, betont: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                beschriftung,
                style = if (betont) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                color = if (betont) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (unter != null) {
                Text(unter, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            wert,
            style = if (betont) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = farbe ?: MaterialTheme.colorScheme.onSurface,
            maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
private fun WettZeile(w: Wette, kurs: Double, onVerkaufen: (() -> Unit)?, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val wert = if (w.offen) w.anteile * kurs else w.erloes
    val ergebnis = wert - w.einsatz
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(pmText(w.titel), style = MaterialTheme.typography.titleSmall)
            PunktText(
                listOf(
                    if (w.frage.isNotBlank() && w.frage != w.titel) "${pmText(w.frage)}: ${pmSeite(w.seitenName)}" else pmSeite(w.seitenName),
                    if (w.offen) S.pmSharesAt(Fmt.qty(Math.round(w.anteile * 100) / 100.0), pmProzent(w.einstand), pmProzent(kurs)) else S.pmStatus(w.status),
                ).joinToString("  "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.euro(wert), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            Text(Fmt.signedEuro(ergebnis), style = MaterialTheme.typography.bodySmall, color = signal.forChange(ergebnis), maxLines = 1, softWrap = false)
            if (onVerkaufen != null) {
                Text(
                    S.sell, style = MaterialTheme.typography.labelMedium, color = signal.link,
                    modifier = Modifier.offset(x = 6.dp).textKlick(6.dp, onClick = onVerkaufen).padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun VerkaufenDialog(state: AppState, w: Wette, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var laeuft by remember { mutableStateOf(false) }
    // Geld- und Mittelkurs frisch laden: verkauft wird zum Geldkurs, und der liegt bei wenig gehandelten Seiten oft
    // weit unter dem angezeigten Kurs
    var angebot by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var geladen by remember { mutableStateOf(false) }
    LaunchedEffect(w.id) { angebot = state.wetteAngebot(w.id); geladen = true }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.pmSellTitle) },
        text = {
            val a = angebot
            when {
                !geladen -> Text(S.pmSellLaedt)
                a == null -> Text(S.pmFehler("NETZ"))
                else -> Column {
                    Text(S.pmSellErloes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Fmt.euro(w.anteile * a.first), style = MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false)
                    Spacer(Modifier.height(12.dp))
                    VerkaufZeile(S.pmSellGeldkurs, pmProzent(a.first), null)
                    VerkaufZeile(S.pmSellWert, Fmt.euro(w.anteile * a.second), null)
                    VerkaufZeile(S.pmSellAbschlag, Fmt.signedEuro(-(w.anteile * (a.second - a.first)).coerceAtLeast(0.0)), LocalSignal.current.down)
                    // Der Verlust oder Gewinn des Verkaufs steht da, nicht nur Erloes und Abschlag einzeln (2538g)
                    (w.anteile * (a.first - w.einstand)).let { VerkaufZeile(app.tryfolio.i18n.Runde10cTexte.t("pm.ergebnisVerkauf"), Fmt.signedEuro(it), LocalSignal.current.forChange(it)) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !laeuft && angebot != null, onClick = {
                laeuft = true
                scope.launch { state.wetteVerkaufen(w.id); laeuft = false; onDismiss() }
            }) { Text(S.sell) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(S.cancel) } },
    )
}

// Zeile der kleinen Tabelle im Verkaufsdialog: Bezeichnung links (darf umbrechen), Wert rechts in einer Zeile
@Composable
private fun VerkaufZeile(label: String, wert: String, farbe: androidx.compose.ui.graphics.Color?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium, color = farbe ?: MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
    }
}

// Ereignis

// Ein Ereignis: Kopf mit Bild, Kategorie, Ende und Umsatz; Verlauf der Wahrscheinlichkeiten (bis zu vier Ausgaenge);
// die Ausgaenge mit Ja- und Nein-Knopf; eigene Wetten auf dieses Ereignis; Beschreibung bzw. Regeln und der Link zur
// Boerse. Die Kurse laden alle 30 Sekunden neu.
@Composable
fun PrognoseEreignisScreen(state: AppState, quelle: Prognose.Quelle, id: String, onBack: () -> Unit) {
    val account by state.account.collectAsStateWithLifecycle()
    val kurse by state.wettKurse.collectAsStateWithLifecycle()
    var ereignis by remember { mutableStateOf<Prognose.Ereignis?>(null) }
    var fehler by remember { mutableStateOf(false) }
    var bereich by rememberSaveable { mutableStateOf(Prognose.Bereich.MONAT) }
    val verlaeufe = remember { mutableStateMapOf<String, List<Pair<Long, Double>>>() }
    var wettenAuf by remember { mutableStateOf<Pair<Prognose.Markt, Int>?>(null) }
    var verkaufen by remember { mutableStateOf<Wette?>(null) }
    var grosseWetten by remember { mutableStateOf<List<Prognose.GrosseWette>?>(null) }
    val uri = appLinks()
    val liste = rememberLazyListState()
    val dismiss = rememberSwipeDownDismiss(onBack)

    LaunchedEffect(quelle, id) {
        while (true) {
            val e = runCatching { state.prognose.ereignis(quelle, id, neu = ereignis != null) }.getOrNull()
            if (e != null) ereignis = e else if (ereignis == null) fehler = true
            delay(30_000L)
        }
    }
    val e = ereignis
    val gezeigt = e?.maerkte?.filter { it.offen }?.take(4).orEmpty()
    LaunchedEffect(e?.nummer) {
        val n = e?.nummer?.takeIf { quelle == Prognose.Quelle.POLYMARKET && it.isNotBlank() } ?: return@LaunchedEffect
        grosseWetten = runCatching { state.prognose.grosseWetten(n) }.getOrNull()
    }
    LaunchedEffect(e?.id, e?.maerkte?.size) {
        e?.let { x -> state.pmUebersetzen(listOf(x.titel, x.untertitel) + x.maerkte.map { it.titel }) }
    }
    LaunchedEffect(e?.id, bereich, gezeigt.map { it.id }) {
        gezeigt.forEach { m ->
            val v = runCatching { state.prognose.verlauf(m, 0, bereich) }.getOrDefault(emptyList())
            verlaeufe["${m.id}|$bereich"] = v
        }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { liste.canScrollBackward != true },
    ) {
        ScreenHeader(e?.titel?.let { pmText(it) } ?: "", null, onBack)
        when {
            e == null && fehler -> EmptyHint(S.pmUnreachable)
            e == null -> Lade(S.pmLoading)
            else -> LazyColumn(Modifier.fillMaxSize(), state = liste) {
                item {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        EreignisBild(e, 44.dp, 12.dp)
                        PunktText(
                            listOfNotNull(
                                e.quelle.anzeige,
                                // Ohne Echtgeld: gleich neben dem Namen der Quelle
                                if (e.quelle.wettbar) null else PrognoseQuellenTexte.t("art.kurz.${e.quelle.name}").takeIf { it.isNotBlank() },
                                pmKategorie(e).takeIf { it.isNotBlank() },
                                e.ende.takeIf { it > 0 }?.let { S.pmEnds(Fmt.date(it)) },
                                pmUmfang(e),
                            ).joinToString("  "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (e.untertitel.isNotBlank()) {
                        Text(pmText(e.untertitel), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                    }
                }
                // Eigene Wetten gleich unter dem Titel, damit eine neue Wette sofort zu sehen ist
                val meine = account.wetten.filter { it.quelle == quelle.name && it.ereignis == id }
                if (meine.isNotEmpty()) {
                    item { SectionHeader(S.pmYourBets) }
                    itemsIndexed(meine, key = { _, it -> "mw-${it.id}" }) { zi, w ->
                        MitTrenner(zi > 0) { WettZeile(w, kurse[w.id] ?: w.kurs, onVerkaufen = if (w.offen) ({ verkaufen = w }) else null) {} }
                    }
                }
                // Verlauf
                item {
                    val linien = gezeigt.mapIndexedNotNull { i, m ->
                        val v = verlaeufe["${m.id}|$bereich"].orEmpty()
                        if (v.size < 2) null else Linie(if (e.binaer) pmSeite(m.seiten[0].name) else pmText(m.titel), v, if (i == 0) LocalSignal.current.line else VERGLEICHS_FARBEN[(i - 1) % VERGLEICHS_FARBEN.size])
                    }
                    Spacer(Modifier.height(8.dp))
                    if (linien.isEmpty()) {
                        Text(S.pmNoHistory, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 30.dp))
                    } else {
                        VergleichsChart(
                            linien, format = { pmProzent(it) }, yMin = 0.0, yMax = 1.0, hoehe = 190.dp,
                            zeit = { if (bereich == Prognose.Bereich.TAG) Fmt.time(it) else Fmt.dayMonth(it) },
                        )
                    }
                    ZeitLeiste(Prognose.Bereich.entries.map { S.pmRange(it) }, selected = bereich.ordinal,
                        onSelect = { bereich = Prognose.Bereich.entries[it] }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                }
                // Ausgaenge
                item { SectionHeader(if (!e.binaer) S.pmOutcomes else if (e.quelle.wettbar) S.pmBet else PrognoseQuellenTexte.t("wahrscheinlichkeit")) }
                itemsIndexed(e.maerkte.filter { it.offen }, key = { _, it -> "m-${it.id}" }) { zi, m ->
                    MitTrenner(zi > 0) { MarktZeile(m, e.binaer, e.quelle.wettbar) { seite -> wettenAuf = m to seite } }
                }
                val aufgeloest = e.maerkte.filter { !it.offen }
                if (aufgeloest.isNotEmpty() && !e.binaer) {
                    item { Hinweis(S.pmResolvedCount(aufgeloest.size)) }
                }
                // Groesste Wetten auf dieses Ereignis (nur Polymarket)
                val gross = grosseWetten
                if (!gross.isNullOrEmpty()) {
                    item { SectionHeader(S.pmGross) }
                    items(gross.size, key = { "gw-$it" }) { i -> MitTrenner(i > 0) { GrosseWetteZeile(gross[i]) {} } }
                }
                // Beschreibung und Regeln
                val text = e.beschreibung.ifBlank { e.maerkte.firstOrNull()?.regeln.orEmpty() }
                if (text.isNotBlank()) {
                    item {
                        SectionHeader(S.pmRules)
                        // Kurze Regeln stehen ganz da, lange klappen auf (AufklappText misst die Zeilen)
                        AufklappText(text, Modifier.padding(horizontal = 20.dp))
                    }
                }
                if (e.link.isNotBlank()) item {
                    Text(
                        S.pmOpenAt(e.quelle.anzeige), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp).textKlick(0.dp) { runCatching { uri.openUri(e.link) } },
                    )
                }
                if (e.quelle.wettbar) item { HinweisInfo(praxisNotiz()) }
                else {
                    PrognoseQuellenTexte.t("art.${e.quelle.name}").takeIf { it.isNotBlank() }?.let { n -> item { HinweisInfo(n) } }
                    item(key = "quellen") { QuellenAnhang(pmQuellen(e.quelle)) }
                }
                item { Spacer(Modifier.height(60.dp).navigationBarsPadding()) }
            }
        }
    }
    val auswahl = wettenAuf
    if (auswahl != null && e != null) WettBlatt(state, e, auswahl.first, auswahl.second) { wettenAuf = null }
    verkaufen?.let { w -> VerkaufenDialog(state, w) { verkaufen = null } }
}

// Ein Ausgang: Titel, Wahrscheinlichkeit, Veraenderung; zwei Knoepfe fuer die beiden Seiten mit ihrem Kaufkurs.
@Composable
private fun MarktZeile(m: Prognose.Markt, binaer: Boolean, wettbar: Boolean, onWetten: (Int) -> Unit) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        if (!binaer) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pmText(m.titel), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(pmProzent(m.chance), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
            }
            val d = m.aenderung
            if (d != null && kotlin.math.abs(d) >= 0.5) {
                Text((if (d > 0) "+" else "−") + Fmt.num(kotlin.math.abs(d), 0) + " " + S.fwPunkte + " " + S.pmIn24h,
                    style = MaterialTheme.typography.bodySmall, color = signal.forChange(d))
            }
            Spacer(Modifier.height(6.dp))
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(pmProzent(m.chance), style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.width(8.dp))
                Text(S.pmChanceOf(pmSeite(m.seiten[0].name)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp))
            }
            Spacer(Modifier.height(10.dp))
        }
        // Knoepfe fuer Uebungswetten nur an Echtgeldboersen
        if (wettbar) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            m.seiten.forEachIndexed { i, s ->
                FloatingPill(
                    "${pmSeite(s.name)} ${pmProzent(s.kauf)}",
                    modifier = Modifier.weight(1f),
                    filled = true,
                    accent = if (i == 0) signal.up else signal.down,
                ) { onWetten(i) }
            }
        }
    }
}

// Wette platzieren: Seite, Kaufkurs, Einsatz (Uebungsgeld), Anteile und Auszahlung bei Eintreten.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WettBlatt(state: AppState, e: Prognose.Ereignis, m: Prognose.Markt, seite: Int, onDismiss: () -> Unit) {
    val account by state.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val s = m.seiten[seite]
    var betragText by remember { mutableStateOf("10") }
    var laeuft by remember { mutableStateOf(false) }
    // Der Einsatz steht in der Anzeigewaehrung; betrag ist der Euro-Betrag der Wette
    val eingabe = betragLesen(betragText) ?: 0.0
    val betrag = Fmt.ausEingabe(eingabe)
    val anteile = if (s.kauf > 0) betrag / s.kauf else 0.0
    val verfuegbar = account.frei
    val geht = betrag >= app.tryfolio.engine.Wetten.MINDESTEINSATZ && betrag <= verfuegbar + 1e-9 && !laeuft && s.kauf in 0.001..0.999
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(pmText(e.titel), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
            if (!e.binaer) Text(pmText(m.titel), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            Text(
                S.pmSideAt(pmSeite(s.name), pmProzent(s.kauf)), style = MaterialTheme.typography.bodyMedium,
                color = if (seite == 0) LocalSignal.current.up else LocalSignal.current.down,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            OutlinedTextField(
                value = betragText,
                onValueChange = { t -> betragText = t.filter { it.isDigit() || it == ',' || it == '.' }.take(9) },
                label = { Text(S.pmAmount) }, singleLine = true, suffix = { Text(Fmt.eingabeSymbol) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 25, 50, 100).forEach { b -> Chip(Fmt.rund(b.toDouble(), 0), active = eingabe == b.toDouble()) { betragText = b.toString() } }
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.padding(horizontal = 4.dp)) {
                KeyValueRow(S.pmSharesLabel, Fmt.num(anteile, 2))
                KeyValueRow(S.pmPayoutIf, Fmt.euro(anteile))
                KeyValueRow(S.pmProfitIf, Fmt.signedEuro(anteile - betrag), LocalSignal.current.up)
                KeyValueRow(S.available, Fmt.euro(verfuegbar))
            }
            HinweisInfo(praxisNotiz())
            Box(
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(Radius.chip))
                    .background(if (geht) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = geht) {
                        laeuft = true
                        scope.launch {
                            val ok = state.wetteKaufen(e, m, seite, betrag)
                            laeuft = false
                            if (ok) onDismiss()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(S.pmPlaceBet, style = MaterialTheme.typography.titleMedium,
                    color = if (geht) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// Ein Anteil zahlt 1 Euro Uebungsgeld; in der Anzeigewaehrung der App steht der Betrag in dieser Waehrung (Runde 10a)
private fun praxisNotiz(): String = S.pmPracticeNote.replace("1 €", Fmt.euro(1.0)).replace("€1", Fmt.euro(1.0))
