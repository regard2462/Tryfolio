package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Branchentrends
import app.tryfolio.engine.Tagesrueckblick
import app.tryfolio.engine.Tagesrueckblick.Bewegung
import app.tryfolio.engine.Tagesrueckblick.Markt
import app.tryfolio.engine.Tagesrueckblick.Nachricht
import app.tryfolio.engine.Tagesrueckblick.Rueckblick
import app.tryfolio.engine.Tagesrueckblick.Spitze
import app.tryfolio.engine.Tagesrueckblick.Woche
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.Rss
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

// Fixed spacing of the cards: between rows, before section and before group headings.
private val ZEILE = 6.dp
private val ABSCHNITT = 16.dp
private val GRUPPE = 10.dp

// Daily and weekly reviews by week, newest first. Per week the overview on top, below it each day with
// a short introduction; expanded (the newest by itself) follow markets, sectors, portfolio, watchlist and news.
@Composable
fun RueckblickScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val archiv by state.rueckblicke.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var laeuft by remember { mutableStateOf(false) }
    var fehler by remember { mutableStateOf(false) }
    var nachricht by remember { mutableStateOf<Nachricht?>(null) }
    val onNachricht: (Nachricht) -> Unit = { nachricht = it }
    LaunchedEffect(Unit) { state.rueckblickeLaden() }
    val wochen = remember(archiv) { archiv?.let { Tagesrueckblick.wochen(it) }.orEmpty() }
    val neuester = archiv?.tage?.firstOrNull()?.tag
    var offen by remember(neuester) { mutableStateOf(setOfNotNull(neuester)) }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(S.rbTitel, null, onBack) }
        item {
            ToggleRow(S.rbSchalter, settings.tagesrueckblick) { v -> scope.launch { state.settings.update { it.copy(tagesrueckblick = v) } } }
            if (settings.tagesrueckblick) RueckblickUhrzeit(state)
            if (settings.tagesrueckblick && app.tryfolio.plattform.Plattform.mitteilungen) {
                ToggleRow(S.rbMitteilung, settings.rueckblickMitteilung) { v -> scope.launch { state.settings.update { it.copy(rueckblickMitteilung = v) } } }
                HinweisInfo(S.rbMitteilungHinweis)
            }
            if (settings.tagesrueckblick && settings.rueckblickMitteilung && !settings.notifications && app.tryfolio.plattform.Plattform.mitteilungen) Hinweiszeile(S.copyBellNotificationsOff)
            // Morning report and week preview (0.88), off by default
            if (app.tryfolio.plattform.Plattform.mitteilungen) {
                ToggleRow(app.tryfolio.i18n.Nachrichten0812Texte.t("bericht.morgen"), settings.morgenBericht) { v -> scope.launch { state.settings.update { it.copy(morgenBericht = v) } } }
                ToggleRow(app.tryfolio.i18n.Nachrichten0812Texte.t("bericht.woche"), settings.wochenVorschau) { v -> scope.launch { state.settings.update { it.copy(wochenVorschau = v) } } }
                HinweisInfo(app.tryfolio.i18n.Nachrichten0812Texte.t("bericht.hinweis"))
                if ((settings.morgenBericht || settings.wochenVorschau) && !settings.notifications) Hinweiszeile(S.copyBellNotificationsOff)
            }
            if (laeuft) Hinweiszeile(S.rbJetztLaeuft)
            else ActionLineWide(S.rbJetzt) {
                laeuft = true
                fehler = false
                scope.launch {
                    fehler = !runCatching { state.rueckblickJetzt() }.getOrDefault(false)
                    laeuft = false
                }
            }
            if (fehler) Hinweiszeile(S.rbJetztFehler)
        }
        if (archiv != null && wochen.isEmpty()) item { EmptyHint(S.rbLeer) }
        wochen.forEach { w ->
            item(key = "w-${w.montag}") {
                SectionHeader(S.rbWoche(Fmt.dayMonth(Tagesrueckblick.beginn(w.montag)), Fmt.dayMonth(Tagesrueckblick.beginn(w.freitag))))
                if (w.tage.size > 1) WochenKarte(w, onOpen, onNachricht)
            }
            items(w.tage, key = { "t-${it.tag}" }) { r ->
                TagKarte(state, r, r.tag in offen, onOpen, onNachricht) { offen = if (r.tag in offen) offen - r.tag else offen + r.tag }
            }
        }
        item { HinweisInfo(S.rbHinweis) }
        item { Spacer(Modifier.height(40.dp)) }
    }

    nachricht?.let { n -> NachrichtBlatt(state, rueckblickEintrag(state, n), onOpen = onOpen, onDismiss = { nachricht = null }) }
}

// Headline for a news item of the review: the feed entry with the same link, otherwise an entry from the review data.
internal fun rueckblickEintrag(state: AppState, n: Nachricht): Rss.Eintrag =
    state.news.stand.value.eintraege.firstOrNull { it.link == n.link && n.link.isNotBlank() }
        ?: Rss.Eintrag(n.titel, n.link, n.zeit, herausgeber = n.quelle, quelle = n.quelle)

// Time of the review: row with the selected time, expanded the selection and the note.
@Composable
internal fun RueckblickUhrzeit(state: AppState) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var offen by rememberSaveable { mutableStateOf(false) }
    Column {
        KeyValueRow(S.rbUhrzeit, Tagesrueckblick.uhrzeit(settings.rueckblickMinute), onClick = { offen = !offen })
        if (offen) {
            // The selected time is always in the selection, even if it is not a full hour (default 22:10)
            val zeiten = (Tagesrueckblick.UHRZEITEN + settings.rueckblickMinute).distinct().sorted()
            BpsRow(zeiten, settings.rueckblickMinute, labels = zeiten.map { Tagesrueckblick.uhrzeit(it) }) { m ->
                scope.launch { state.settings.update { it.copy(rueckblickMinute = m) } }
            }
        }
    }
}

@Composable
private fun WochenKarte(w: Woche, onOpen: (String) -> Unit, onNachricht: (Nachricht) -> Unit) {
    Karte {
        Text(S.rbWocheUeberblick, style = MaterialTheme.typography.titleSmall)
        Fliesstext(wochenEinleitung(w))
        Abschnitt(S.rbMarkt)
        MarktListe(w.markt)
        if (w.branchen.size >= 2) {
            Abschnitt(S.etfBranchen)
            BranchenListe(w.branchen)
        }
        if (w.tage.any { it.depotWert > 0 }) {
            Abschnitt(S.ptYourDepot)
            DepotZeilen(w.depotProzent, w.depotAenderung, null)
        }
        if (w.bewegungen.isNotEmpty()) {
            Abschnitt(S.rbBewegungen)
            w.bewegungen.forEach { BewegungZeile(it, onOpen, onNachricht) }
        }
        if (w.nachrichten.isNotEmpty()) {
            Abschnitt(S.rbNachrichten)
            w.nachrichten.forEach { NachrichtZeile(it, onNachricht, mitTag = true) }
        }
    }
}

@Composable
private fun TagKarte(state: AppState, r: Rueckblick, offen: Boolean, onOpen: (String) -> Unit, onNachricht: (Nachricht) -> Unit, umschalten: () -> Unit) {
    val datum = remember(r.tag) { LocalDate.ofEpochDay(r.tag).format(DateTimeFormatter.ofPattern(if (I18n.lang == Lang.DE) "EEEE, d. MMMM" else "EEEE, d MMMM", I18n.locale)) }
    val einleitung = remember(r, I18n.lang) { rueckblickEinleitung(r) }
    Karte {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = umschalten)
                .semantics { stateDescription = if (offen) S.rbAufgeklappt else S.rbZugeklappt },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(datum, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (r.depotWert > 0) r.depotProzent?.let { MetricValue(it, Fmt.pct(abs(it), 1)) }
            Spacer(Modifier.width(10.dp))
            AufklappPfeil(offen)
        }
        if (r.vorlaeufig) Fliesstext(vorlaeufigText(r))
        if (r.nachtraeglich) Unterzeile(S.rbNachtraeglich)
        if (einleitung.isNotBlank()) Text(einleitung, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp).textKlick(0.dp, onClick = umschalten))
        WirkungTageszeile(state, r.tag)
        if (!offen) return@Karte
        RueckblickDetails(r, onOpen, onNachricht)
    }
}

// Preliminary review: on the same day with a note pointing to the evening, for past days without this note
private fun vorlaeufigText(r: Rueckblick): String =
    if (r.tag < Tagesrueckblick.tag(System.currentTimeMillis())) S.rbVorlaeufigAlt else S.rbVorlaeufig

// Review of a day as a card, e.g. in the trade calendar: introduction and all sections expanded.
@Composable
internal fun RueckblickTagKarte(r: Rueckblick, onOpen: (String) -> Unit, onNachricht: (Nachricht) -> Unit) {
    val einleitung = remember(r, I18n.lang) { rueckblickEinleitung(r) }
    Karte {
        if (r.vorlaeufig) Fliesstext(vorlaeufigText(r))
        if (r.nachtraeglich) Unterzeile(S.rbNachtraeglich)
        if (einleitung.isNotBlank()) Text(einleitung, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
        RueckblickDetails(r, onOpen, onNachricht)
    }
}

// The sections of a daily review: markets, sectors, winners, losers, portfolio, watchlist, news.
@Composable
private fun RueckblickDetails(r: Rueckblick, onOpen: (String) -> Unit, onNachricht: (Nachricht) -> Unit) {
    run {
        Abschnitt(S.rbMarkt)
        MarktListe(r.markt)
        if (r.branchen.size >= 2) {
            Abschnitt(S.etfBranchen)
            BranchenListe(r.branchen)
        }
        if (r.gewinner.isNotEmpty()) {
            Abschnitt(S.rbGewinner)
            r.gewinner.forEach { SpitzeZeile(it, onOpen, onNachricht) }
        }
        if (r.verlierer.isNotEmpty()) {
            Abschnitt(S.rbVerlierer)
            r.verlierer.forEach { SpitzeZeile(it, onOpen, onNachricht) }
        }
        Abschnitt(S.ptYourDepot)
        if (r.depotWert <= 0) Fliesstext(S.rbKeinDepot)
        else DepotZeilen(r.depotProzent, r.depotAenderung, r.depotWert)
        if (r.depotWert > 0) {
            Abschnitt(S.rbBewegungen)
            if (r.bewegungen.isEmpty()) Fliesstext(S.rbKeineBewegung) else r.bewegungen.forEach { BewegungZeile(it, onOpen, onNachricht) }
        }
        if (r.merkliste.isNotEmpty()) {
            Abschnitt(S.rbMerkliste)
            r.merkliste.forEach { SpitzeZeile(it, onOpen, onNachricht) }
        }
        Abschnitt(S.rbNachrichten)
        if (r.nachrichten.isEmpty()) Fliesstext(S.rbKeineNachrichten) else r.nachrichten.forEach { NachrichtZeile(it, onNachricht) }
    }
}

// Conclusion of a day: how the portfolio did, compared with the MSCI World, and which security moved it the
// most; without a portfolio, how the market closed. branchen: plus the strongest and the weakest sector.
internal fun rueckblickFazit(r: Rueckblick, branchen: Boolean = true): String =
    fazit(r.markt, r.depotWert, r.depotProzent, r.depotAenderung, r.bewegungen.firstOrNull(), if (branchen) r.branchen else emptyList(), woche = false)

// Conclusion of a week, like rueckblickFazit.
internal fun wochenFazit(w: Woche, branchen: Boolean = true): String =
    fazit(w.markt, if (w.tage.any { it.depotWert > 0 }) 1.0 else 0.0, w.depotProzent, w.depotAenderung, w.bewegungen.firstOrNull(),
        if (branchen) w.branchen else emptyList(), woche = true)

// Short introduction of a day: portfolio against the benchmark market, without a portfolio the market. Details are in the lists below.
internal fun rueckblickEinleitung(r: Rueckblick): String = einleitung(r.markt, r.depotWert, r.depotProzent, woche = false)

// Short introduction of a week, like rueckblickEinleitung.
internal fun wochenEinleitung(w: Woche): String =
    einleitung(w.markt, if (w.tage.any { it.depotWert > 0 }) 1.0 else 0.0, w.depotProzent, woche = true)

// Level of the development: 1 clearly positive, -1 clearly negative, otherwise 0 (week 2 percent, day 1 percent).
private fun stufe(prozent: Double, woche: Boolean): Int {
    val grenze = if (woche) 2.0 else 1.0
    return when { prozent >= grenze -> 1; prozent <= -grenze -> -1; else -> 0 }
}

// The tone follows the stronger move of portfolio and benchmark market: if the market falls by 2 percent, it is not a calm day,
// even if the portfolio loses only 0.9 percent.
private fun tonStufe(prozent: Double, leit: Markt?, woche: Boolean): Int {
    val m = leit?.aenderung
    return stufe(if (m != null && abs(m) > abs(prozent) && m * prozent >= 0.0) m else prozent, woche)
}

// Tone of the day; if it comes from the market and not from the portfolio, "am Markt" (in the market) is added: "Ein schwacher Tag am Markt: Dein Depot fiel um
// 0,1 %" does not contradict itself (902).
private fun tonText(prozent: Double, leit: Markt?, woche: Boolean): String {
    val s = tonStufe(prozent, leit, woche)
    val ton = S.rbFazitTon(s, woche)
    return if (s != stufe(prozent, woche)) app.tryfolio.i18n.Runde8aTexte.t("rb.markt", ton) else ton
}

private fun einleitung(markt: List<Markt>, depotWert: Double, prozent: Double?, woche: Boolean): String {
    val leit = Tagesrueckblick.leitmarkt(markt)
    if (depotWert > 0 && prozent != null) {
        val depot = S.rbEinleitungDepot(tonText(prozent, leit, woche), prozent >= 0, Fmt.pct(abs(prozent), 1))
        if (leit == null) return "$depot."
        val d = prozent - leit.aenderung
        return depot + S.rbFazitVergleich(Tagesrueckblick.marktName(leit.schluessel), Fmt.num(abs(d), 1), lage(d))
    }
    return leit?.let { S.rbFazitMarkt(Tagesrueckblick.marktName(it.schluessel), Fmt.pct(abs(it.aenderung), 1), lage(it.aenderung), woche) }.orEmpty()
}

private fun fazit(markt: List<Markt>, depotWert: Double, prozent: Double?, betrag: Double, beweger: Bewegung?, branchen: List<Markt>, woche: Boolean): String {
    val leit = Tagesrueckblick.leitmarkt(markt)
    val saetze = mutableListOf<String>()
    if (depotWert > 0 && prozent != null) {
        val depot = S.rbFazitDepot(tonText(prozent, leit, woche), prozent >= 0, Fmt.pct(abs(prozent), 1), Fmt.signedEuro(betrag))
        saetze += if (leit == null) "$depot." else {
            val d = prozent - leit.aenderung
            depot + S.rbFazitVergleich(Tagesrueckblick.marktName(leit.schluessel), Fmt.num(abs(d), 1), lage(d))
        }
        beweger?.let { saetze += S.rbFazitBeweger(it.name, Fmt.signedPct(it.prozent, 1)) }
    } else if (leit != null) {
        saetze += S.rbFazitMarkt(Tagesrueckblick.marktName(leit.schluessel), Fmt.pct(abs(leit.aenderung), 1), lage(leit.aenderung), woche)
    }
    if (branchen.size >= 2) {
        val (b, s) = branchen.first() to branchen.last()
        saetze += S.rbFazitBranchen(branchenName(b.schluessel), Fmt.signedPct(b.aenderung, 1), branchenName(s.schluessel), Fmt.signedPct(s.aenderung, 1))
    }
    return saetze.joinToString(" ")
}

// Ahead, level or behind: below 0.2 percentage points it counts as equal.
private fun lage(d: Double): Int = when { d >= 0.2 -> 1; d <= -0.2 -> -1; else -> 0 }

private fun branchenName(symbol: String): String =
    Branchentrends.BRANCHEN.firstOrNull { it.symbol == symbol }?.let { if (I18n.lang == Lang.DE) it.de else it.en } ?: symbol

// A row in the grid: name on the left (may wrap), value on the right (stays on one line).
// Color matching the display with one decimal: what appears as 0,0 % stays neutral
private fun gerundet(v: Double): Double = if (abs(v) < 0.05) 0.0 else v

@Composable
private fun RasterZeile(name: String, wert: String, farbe: Color, onClick: (() -> Unit)? = null, wert2: String? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(top = ZEILE),
        verticalAlignment = Alignment.Top,
    ) {
        NamenText(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium, color = farbe, maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = if (wert2 != null) 64.dp else 0.dp))
        // Second value in its own column instead of after a dot
        if (wert2 != null) {
            Spacer(Modifier.width(10.dp))
            Text(wert2, style = MaterialTheme.typography.bodyMedium, color = farbe, maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 76.dp))
        }
    }
}

// Small heading above a group of rows.
@Composable
private fun Gruppe(titel: String) {
    Text(titel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = GRUPPE))
}

// Markets as rows with the colored change on the right.
@Composable
private fun MarktListe(liste: List<Markt>) {
    val signal = LocalSignal.current
    liste.forEach { m -> RasterZeile(Tagesrueckblick.marktName(m.schluessel), Fmt.signedPct(m.aenderung, 1), signal.forChange(gerundet(m.aenderung))) }
}

// The three strongest and the three weakest sectors.
@Composable
private fun BranchenListe(liste: List<Markt>) {
    val signal = LocalSignal.current
    val n = minOf(3, liste.size / 2)
    Gruppe(S.rbStaerkste)
    liste.take(n).forEach { m -> RasterZeile(branchenName(m.schluessel), Fmt.signedPct(m.aenderung, 1), signal.forChange(gerundet(m.aenderung))) }
    Gruppe(S.rbSchwaechste)
    liste.takeLast(n).reversed().forEach { m -> RasterZeile(branchenName(m.schluessel), Fmt.signedPct(m.aenderung, 1), signal.forChange(gerundet(m.aenderung))) }
}

// Portfolio in the grid: change in percent and euros, for a day also the value.
@Composable
private fun DepotZeilen(prozent: Double?, aenderung: Double, wert: Double?) {
    val signal = LocalSignal.current
    // The reference is in the row: previous day's close per position (2538h)
    if (prozent != null) RasterZeile(S.rbVeraenderung + " " + app.tryfolio.i18n.Runde10cTexte.t("rb.bezug"), Fmt.signedPct(prozent, 1), signal.forChange(aenderung), wert2 = Fmt.signedEuro(aenderung))
    else RasterZeile(S.rbVeraenderung, Fmt.signedEuro(aenderung), signal.forChange(aenderung))
    if (wert != null) RasterZeile(S.rbWert, Fmt.euro(wert), MaterialTheme.colorScheme.onSurface)
}

// A move: security, percent and euros, below it the likely reason or the market.
@Composable
private fun BewegungZeile(b: Bewegung, onOpen: (String) -> Unit, onNachricht: (Nachricht) -> Unit) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth()) {
        RasterZeile(b.name, Fmt.signedPct(b.prozent, 1), signal.forChange(b.betrag), { onOpen(b.symbol) }, wert2 = Fmt.signedEuro(b.betrag))
        // How unusual the move is and what kind the explaining news is (BewegungsDeutung)
        val deutung = listOfNotNull(
            b.sigma?.takeIf { it >= app.tryfolio.engine.BewegungsDeutung.ANZEIGE_AB }?.let { app.tryfolio.i18n.Nachrichten0812Texte.t("bew.sigma", Fmt.num(it, 1)) },
            app.tryfolio.engine.BewegungsDeutung.artAus(b.art)?.takeIf { b.grund != null }?.let { app.tryfolio.i18n.Nachrichten0812Texte.t("bew.art." + it.name.lowercase()) },
        )
        if (deutung.isNotEmpty()) Unterzeile(deutung.joinToString("  "))
        val g = b.grund
        when {
            g != null -> GrundZeile(g, onNachricht)
            b.markt != null && b.marktAenderung != null ->
                // If the security fell or rose more than one and a half times as much as the market, "lief mit dem Markt" (moved with the market) would be wrong
                if (app.tryfolio.engine.Runde10a.staerkerAlsMarkt(b.prozent, b.marktAenderung))
                    Unterzeile(app.tryfolio.i18n.Runde10aTexte.t("rb.staerker", Tagesrueckblick.marktName(b.markt), Fmt.signedPct(b.marktAenderung, 1)))
                else Unterzeile(S.rbMitMarkt(Tagesrueckblick.marktName(b.markt), Fmt.signedPct(b.marktAenderung, 1)))
            else -> Unterzeile(S.rbOhneGrund)
        }
    }
}

// A security on the market or on the watchlist: name and percent, below it the reason, if one was found.
@Composable
private fun SpitzeZeile(sp: Spitze, onOpen: (String) -> Unit, onNachricht: (Nachricht) -> Unit) {
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth()) {
        RasterZeile(sp.name, Fmt.signedPct(sp.prozent, 1), signal.forChange(gerundet(sp.prozent)), { onOpen(sp.symbol) })
        sp.grund?.let { GrundZeile(it, onNachricht) }
    }
}

@Composable
private fun GrundZeile(g: Nachricht, onNachricht: (Nachricht) -> Unit) {
    val klickbar = g.link.startsWith("http")
    Text(
        S.rbWahrscheinlich(g.titel, g.quelle), style = MaterialTheme.typography.bodySmall,
        color = if (klickbar) LocalSignal.current.link else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp).then(if (klickbar) Modifier.textKlick(0.dp) { onNachricht(g) } else Modifier),
    )
}

@Composable
private fun Unterzeile(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
}

@Composable
private fun NachrichtZeile(n: Nachricht, onNachricht: (Nachricht) -> Unit, mitTag: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().padding(top = ZEILE)
            .then(if (n.link.startsWith("http")) Modifier.clickable { onNachricht(n) } else Modifier),
    ) {
        Text(n.titel, style = MaterialTheme.typography.bodyMedium)
        PunktText(listOf(n.quelle, if (mitTag) Fmt.dayMonth(n.zeit) + " " + Fmt.time(n.zeit) else Fmt.time(n.zeit)).filter { it.isNotBlank() }.joinToString("  "), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Karte(inhalt: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) { inhalt() }
}

@Composable
private fun Abschnitt(titel: String) {
    ZeilenTitel(titel, Modifier.padding(top = ABSCHNITT))
}

@Composable
private fun Fliesstext(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Hinweiszeile(text: String) {
    AufklappText(text, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}

// Row for the daily review in profile and notifications: number of reviews and frequency, plus whether the notification is on, so that
// the row does not contradict the switch.
internal fun rueckblickZeile(anzahl: Int, s: app.tryfolio.data.Settings): String =
    S.rbProfil(anzahl, s.tagesrueckblick) +
        if (s.tagesrueckblick && app.tryfolio.plattform.Plattform.mitteilungen) PUNKT + app.tryfolio.i18n.Korrektur081Texte.t(if (s.rueckblickMitteilung) "rb.mit.an" else "rb.mit.aus") else ""
