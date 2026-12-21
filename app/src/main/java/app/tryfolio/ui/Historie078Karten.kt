package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Punkt
import app.tryfolio.engine.Historie078.Spanne
import app.tryfolio.engine.MitarbeiterAnsicht
import app.tryfolio.engine.MitarbeiterReihe
import app.tryfolio.engine.Qualitaet
import app.tryfolio.i18n.Finanz084Texte
import app.tryfolio.i18n.Quelle086Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Historie078Abruf
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider
import app.tryfolio.plattform.rememberSpeichern
import java.time.LocalDate
import java.time.ZoneId

// Karten (0.76): Bewertung gegen die eigene Geschichte, Leerverkaufsverlauf mit Fail-to-Deliver und
// Reg-SHO-Liste, Verlaeufe von Umsatz und Marktwert, CSV-Export von Finanzen und Kursen. Rechnen in engine/Historie078.kt.

private fun jahr(tag: Long): String = LocalDate.ofEpochDay(tag).year.toString()

/// ------------------------------------------------------------ Bewertung gegen die eigene Geschichte

// Eine Zeile der Ansicht: das Vielfache mit seiner Spanne und alles, was der aufgeklappte Verlauf und die Quelle brauchen.
// kurs: heutiger Kurs in der Berichtswaehrung; sec: die SEC-Reihen, wenn sie die Basis stellen (sonst Yahoo); seiteGenommen: das
// heutige KGV ist der Wert der Kennzahlenseite statt der eigenen Rechnung.
// herkunft: woher die Zahlen stammen (Yahoo-Quartale, SEC-Berichte, Jahresabschluesse der App); waehrung: Berichtswaehrung, wenn die Kurse
// zum Tageskurs der Waehrung umgerechnet wurden (Hinterlegungsscheine, Zweitnotierungen), sonst null.
internal enum class Herkunft { YAHOO, SEC, JAHRE }

internal class SpannenQuelle(
    val art: Art, val spanne: Spanne, val basen: List<Historie078.Basis>, val kurse: List<Candle>, val faktor: Double, val kurs: Double,
    val heute: Double, val sec: Historie078Abruf.SecReihen?, val seiteGenommen: Boolean, val herkunft: Herkunft, val waehrung: String?,
    // [0.90] Die SEC-Berichte waren nicht erreichbar (Netz- oder Serverfehler, Sperre), die Zahlen kommen darum aus Yahoo; die Quellenzeile sagt es
    val secAus: Boolean = false,
)

private class Rohquelle(val basen: List<Historie078.Basis>, val sec: Historie078Abruf.SecReihen?, val herkunft: Herkunft)

// Ladeweg der Karte; die Bildtests setzen einen Ersatz ohne Netz
internal var spannenLader: suspend (AppState, String, Quote, MarketApi.Profile, String, List<Qualitaet.Jahr>) -> List<SpannenQuelle> =
    { s, sym, q, p, k, j -> spannenLaden(s, sym, q, p, k, j) }

// Werte, bei denen der letzte Aufruf von spannenLaden an einer Quelle ohne Antwort scheiterte oder nur mit einer schwaecheren Quelle zustande kam.
// Eine leere Liste allein sagt das nicht: Junge Firmen haben keine Geschichte.
internal object SpannenAusfall {
    private val werte = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun melden(symbol: String, ausgefallen: Boolean) { if (ausgefallen) werte += symbol else werte -= symbol }
    fun war(symbol: String): Boolean = symbol in werte
}

internal suspend fun spannenLaden(
    state: AppState, symbol: String, quote: Quote, p: MarketApi.Profile, kontakt: String, jahre: List<Qualitaet.Jahr>,
): List<SpannenQuelle> {
    // Bis die Quellen geantwortet haben, gilt der Abruf als ausgefallen
    SpannenAusfall.melden(symbol, true)
    val handel = quote.nativeCurrency
    val bericht = p.financialCurrency.ifBlank { jahre.lastOrNull()?.waehrung.orEmpty() }
    var faktor = Historie078.waehrungsFaktor(handel, bericht)
    var kurse = state.gesamtHistorie(symbol)
    if (kurse.isEmpty()) return emptyList()
    var kurs = quote.nativePrice.takeIf { it > 0 } ?: return emptyList()
    var umgerechnet: String? = null
    if (faktor == null) {
        // Handels- und Berichtswaehrung verschieden: Kurse je Tag zum Wechselkurs desselben Tages in die Berichtswaehrung
        var gefunden: Pair<Historie078.FxPaar, List<Candle>>? = null
        for (paar in Historie078.fxPaare(handel, bericht)) {
            val fx = state.gesamtHistorie(paar.symbol)
            if (fx.size > 20) { gefunden = paar to fx; break }
        }
        val (paar, fx) = gefunden ?: return emptyList()
        kurs *= Historie078.fxJetzt(fx, paar) ?: return emptyList()
        kurse = Historie078.inBerichtswaehrung(kurse, fx, paar)
        if (kurse.isEmpty()) return emptyList()
        faktor = 1.0
        umgerechnet = bericht
    }
    val f = faktor ?: return emptyList()
    val kursB = kurs * f
    val splits = runCatching { state.market.splits(symbol) }.getOrNull().orEmpty()
    val quellen = ArrayList<Rohquelle>()
    Historie078Abruf.yahooBasen(symbol)?.let { quellen += Rohquelle(it, null, Herkunft.YAHOO) }
    // Firmen mit Berichten bei der SEC (US-GAAP oder IFRS, auch in Euro oder anderer Berichtswaehrung): die XBRL-Reihen reichen weiter zurueck
    val kennung = SecInsider.kennung(kontakt)
    if (kennung != null && handel == "USD" && !symbol.contains('.')) {
        Historie078Abruf.secReihen(symbol, kennung, splits, bericht.ifBlank { "USD" })?.let { quellen += Rohquelle(it.basen, it, Herkunft.SEC) }
    }
    SpannenAusfall.melden(symbol, quellen.isEmpty() || Historie078Abruf.secAusgefallen(symbol))
    // Jahresabschluesse der App (bis zu zehn Jahre), wenn sie in der Berichtswaehrung stehen
    if (jahre.isNotEmpty() && jahre.maxBy { it.ende }.waehrung.let { it.isBlank() || it == bericht || bericht.isBlank() }) {
        val b = Historie078.basenAusJahren(jahre, splits, p.mehr.aktien.takeIf { it > 0.0 })
        if (b.isNotEmpty()) quellen += Rohquelle(b, null, Herkunft.JAHRE)
    }
    // Eine Quelle, deren KGV um das Verhaeltnis von Hinterlegungsschein zu Stammaktie vom KGV der Seite abweicht, taugt fuer kein Vielfaches
    val kgvSeite = seitenKgv(p, quote)
    // [0.90] Die SEC-Reihe hinkt der Seite oft ein oder zwei Quartale nach (Exxon: Zahlen bis 31.03., die Seite rechnet mit dem Gewinn bis 30.09. und steht beim 1,6-Fachen
    // des eigenen KGV); ein stark gestiegener Gewinn liess sie am Verhaeltnis 0,6 bis 1,67 scheitern, und die Karte nahm die vier Jahre aus Yahoo ("seit 2023"). Passt die Aktienzahl
    // der Reihe zur Aktienzahl der Seite, sind Kurs und Gewinn je Aktie in derselben Einheit (kein Hinterlegungsschein), dann zaehlt die Reihe trotz des Abstands im KGV.
    val aktienSeite = p.mehr.aktien.takeIf { it > 0.0 }
    val taugliche = quellen.filter { q ->
        Historie078.quelleTauglich(
            q.basen.lastOrNull { Historie078.vielfach(Art.KGV, it, kursB) != null }?.let { Historie078.vielfach(Art.KGV, it, kursB) }, kgvSeite, q.basen, aktienSeite,
            q.herkunft == Herkunft.SEC,
        )
    }
    val aus = ArrayList<SpannenQuelle>()
    for (art in Art.entries) {
        var beste: Triple<List<Punkt>, Historie078.Basis, Rohquelle>? = null
        for (q0 in taugliche) {
            // [0.90] Yahoos Schulden enthalten Leasing, bei US-GAAP vor 2019 (ASC 842) noch nicht: fuer EV/EBITDA zaehlen aus Jahresabschluessen und Yahoo-Quartalen
            // nur Stichtage ab 2019. Die SEC-Begriffe der App (LongTermDebt, Borrowings) enthalten kein Leasing, dort gilt jedes Jahr.
            val q = if (art == Art.EV_EBITDA && q0.herkunft != Herkunft.SEC) Rohquelle(q0.basen.filter { it.tag >= app.tryfolio.engine.Bewertungsmodelle090.LEASING_AB }, q0.sec, q0.herkunft) else q0
            val reihe = Historie078.reihe(art, q.basen, kurse, f)
            val letzte = q.basen.lastOrNull { Historie078.vielfach(art, it, kursB) != null } ?: continue
            if (beste == null || reihe.size > beste.first.size) beste = Triple(reihe, letzte, q)
        }
        val (reihe, letzte, quelle) = beste ?: continue
        val gerechnet = Historie078.vielfach(art, letzte, kursB)
        // Dasselbe KGV wie auf der Kennzahlenseite: weicht die eigene Rechnung nur im Rahmen der Rundung der Quelle ab,
        // zaehlt der Wert der Seite (eine Zahl fuer eine Kennzahl)
        val heute = if (art == Art.KGV) Historie078.kgvDerSeite(gerechnet, kgvSeite) else gerechnet
        // Spanne aus der Wochenreihe (Schlusskurs gegen die jeweils gueltigen TTM-Zahlen); ohne genug Wochen aus den Stichtagen
        val spanne = Historie078.verlauf(art, quelle.basen, kurse, f, kursB, heute)?.spanne ?: Historie078.spanne(reihe, heute) ?: continue
        aus += SpannenQuelle(
            art, spanne, quelle.basen, kurse, f, kursB, heute ?: spanne.heute, quelle.sec, heute != null && heute != gerechnet, quelle.herkunft, umgerechnet,
            secAus = quelle.herkunft != Herkunft.SEC && kennung != null && handel == "USD" && !symbol.contains('.') && Historie078Abruf.secAusgefallen(symbol),
        )
    }
    return aus
}

// Balken mit der ganzen bisherigen Spanne, den mittleren 80 Prozent, dem Median als Strich und dem heutigen Wert als Punkt.
@Composable
private fun SpannenBalken(s: Spanne) {
    val spur = MaterialTheme.colorScheme.outlineVariant
    val band = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val strich = MaterialTheme.colorScheme.onSurface
    val punkt = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(22.dp).padding(vertical = 4.dp)) {
        val lo = minOf(s.min, s.heute)
        val hi = maxOf(s.max, s.heute).let { if (it - lo < 1e-9) lo + 1.0 else it }
        val rand = 7.dp.toPx()
        fun x(v: Double) = rand + ((v - lo) / (hi - lo)).toFloat() * (size.width - 2 * rand)
        val mitte = size.height / 2f
        drawLine(spur, Offset(x(lo), mitte), Offset(x(hi), mitte), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawRoundRect(band, Offset(x(s.unten), mitte - 5.dp.toPx()), Size(x(s.oben) - x(s.unten), 10.dp.toPx()), CornerRadius(5.dp.toPx(), 5.dp.toPx()))
        drawLine(strich, Offset(x(s.median), mitte - 7.dp.toPx()), Offset(x(s.median), mitte + 7.dp.toPx()), strokeWidth = 2.dp.toPx())
        drawCircle(punkt, 6.dp.toPx(), Offset(x(s.heute), mitte))
    }
}

// Jahr als Kommazahl fuer die Zeitachse des Diagramms (Tage seit 1970)
private fun jahrX(tag: Long): Double = 1970.0 + tag / 365.2425

private fun tagListe(text: String): Set<Long> = text.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

// Verlauf des Vielfachen auf Wochenraster: berichtet oder rollierend, mit Median und, beim KGV, dem KGV der US-Branche. Auffaellige
// Stichtage lassen sich ausblenden (gestrichelte Marke im Bild, Zeile darunter nennt die Zahl).
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VerlaufBlock(
    q: SpannenQuelle, v: Historie078.Verlauf, ausgeblendet: Set<Long>, onToggle: (Long) -> Unit, industry: String,
    fenster: Int, angebot: List<Int>, onFenster: (Int) -> Unit, peerMedian: Double? = null, onAlleAusreisser: (Boolean) -> Unit = {},
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var rollend by rememberSaveable("hq-roll-" + q.art.name) { mutableStateOf(false) }
    val reihe = if (rollend) v.rollend else v.raster
    if (reihe.size < 3) return
    FlowRow(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChipPill(Quelle086Texte.t("v.berichtet"), !rollend, dropdown = false) { rollend = false }
        FilterChipPill(Quelle086Texte.t("v.rollend"), rollend, dropdown = false) { rollend = true }
    }
    if (rollend) Text(Quelle086Texte.t("v.geglaettet"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    // Zeitraum: nur was kuerzer ist als die ganze Reihe, dazu "alle"
    if (angebot.isNotEmpty()) FlowRow(
        Modifier.padding(horizontal = 20.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        angebot.forEach { j -> FilterChipPill(S.toolYearsKurz(j), fenster == j, dropdown = false) { onFenster(j) } }
        FilterChipPill(Quelle086Texte.t("v.alle"), fenster == 0, dropdown = false) { onFenster(0) }
    }
    val damodaran = LangeLageDaten.damodaran.rememberDatei()
    val punkte = remember(reihe) { reihe.map { jahrX(it.tag) to it.wert } }
    val von = punkte.first().first
    val bis = punkte.last().first
    val branche = if (q.art != Art.KGV) null else remember(damodaran, industry, von, bis) {
        damodaran?.let { d ->
            Damodaran.branche(d, industry)?.let { b -> d.jahre.mapIndexedNotNull { i, j -> b.werte[i]?.let { w -> (j + 1.0) to w } } }
        }?.filter { it.first in (von - 0.5)..bis }?.takeIf { it.size >= 3 }
    }
    val linien = listOfNotNull(
        HistLinie(S.hqArt(q.art.ordinal), punkte, MaterialTheme.colorScheme.primary),
        v.spanne?.let { HistLinie(Quelle086Texte.t("v.median"), listOf(von to it.median, bis to it.median), grau) },
        v.spanne?.let { HistLinie(Quelle086Texte.t("v.p90"), listOf(von to it.oben, bis to it.oben), grau.copy(alpha = 0.55f)) },
        v.spanne?.let { HistLinie(Quelle086Texte.t("v.p10"), listOf(von to it.unten, bis to it.unten), grau.copy(alpha = 0.55f)) },
        branche?.let { HistLinie(Quelle086Texte.t("v.branche"), it, Kategorie.ocker) },
        // Beim KGV zeigt die Linie der Branche nach Damodaran schon eine Branche: dann nicht zwei Linien mit zwei Werten
        (if (branche == null) peerMedian else null)?.let { HistLinie(app.tryfolio.i18n.BranchenPeerTexte.t("peer.linie"), listOf(von to it, bis to it), MaterialTheme.colorScheme.tertiary) },
    )
    val marken = ausgeblendet.mapNotNull { s -> q.basen.firstOrNull { it.tag == s }?.let { jahrX(Historie078.gueltigAb(it)) } }
    HistDiagramm(
        linien, von, bis, log = false, marken = marken, achsenText = { Fmt.num(it, 0) }, endeText = { Fmt.num(it, 1) + "×" },
        beschreibung = Quelle086Texte.t("v.verlauf", jahr(reihe.first().tag)), hoehe = 160.dp,
    )
    Text(Quelle086Texte.t("v.raster"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    if (branche != null) Text(Quelle086Texte.t("v.brancheQuelle"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    // Auffaellige Stichtage: ein Tipp blendet den Stichtag aus oder wieder ein
    val kandidaten = v.auffaellig.map { it.tag to it.wert } + ausgeblendet.filter { s -> v.auffaellig.none { it.tag == s } }.mapNotNull { s ->
        Historie078.reihe(q.art, q.basen.filter { it.tag == s }, q.kurse, q.faktor).firstOrNull()?.let { s to it.wert }
    }
    if (v.auffaellig.isNotEmpty()) AusreisserSchalter(v.auffaellig.size, Historie078.ausreisserAus(v.auffaellig, ausgeblendet), onAlleAusreisser)
    if (kandidaten.isNotEmpty()) {
        Text(Quelle086Texte.t("v.auffaellig"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
        FlowRow(
            Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            kandidaten.sortedBy { it.first }.forEach { (tag, wert) ->
                FilterChipPill(Fmt.date(tag * 86_400_000L) + PUNKT + Fmt.num(wert, 1) + "×", tag in ausgeblendet, dropdown = false) { onToggle(tag) }
            }
        }
    }
    if (ausgeblendet.isNotEmpty()) Text(
        if (ausgeblendet.size == 1) Quelle086Texte.t("v.ausgeblendet.1") else Quelle086Texte.t("v.ausgeblendet.n", ausgeblendet.size.toString()),
        style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
    )
}

// Quelle und Art der Zahlen hinter dem Vielfachen: bei SEC-Reihen Formular, Periode, Einreichung mit Link, bei Yahoo die Nennung der Quelle.
@Composable
private fun QuelleBlock(q: SpannenQuelle) {
    val sec = q.sec
    val zusatz = ArrayList<String>()
    if (q.seiteGenommen) zusatz += Quelle086Texte.t("q.kgvSeite")
    q.waehrung?.let { zusatz += Quelle086Texte.t("q.fx", it) }
    if (sec == null) {
        zusatz += Quelle086Texte.t(if (q.herkunft == Herkunft.JAHRE) "q.jahre" else if (q.secAus) "q.yahooSecAus" else "q.yahoo")
        FaktQuellenBlock(emptyList(), "", app.tryfolio.engine.Rechnungslegung.Standard.UNBEKANNT, null, zusatz = zusatz)
        return
    }
    val rolle = when (q.art) { Art.KGV -> "eps"; Art.KUV -> "umsatz"; Art.KCV -> "cashflow"; Art.EV_EBITDA -> "ebit"; Art.KBV -> "eigenkapital" }
    val e = sec.quellen[rolle]?.let { listOf(QuellEintrag(rolle, if (q.art == Art.KGV) "verwaessert" else null, it)) }.orEmpty()
    FaktQuellenBlock(e, sec.cik, sec.standard, Historie078.FASSUNG, zusatz = zusatz)
}

@Composable
private fun SpannenZeile(symbol: String, q: SpannenQuelle, kennzahlenSeite: Double = 0.0, industry: String = "", peer: app.tryfolio.engine.BranchenPeer.Ergebnis? = null) {
    val art = q.art
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var aus by rememberSaveable("hq-aus-$symbol-${art.name}") { mutableStateOf("") }
    var offen by rememberSaveable("hq-offen-$symbol-${art.name}") { mutableStateOf(false) }
    var fenster by rememberSaveable("hq-fenster-$symbol-${art.name}") { mutableStateOf(0) }
    var erkl by rememberSaveable("hq-erkl-$symbol-${art.name}") { mutableStateOf("") }
    val ausgeblendet = remember(aus) { tagListe(aus) }
    // Wochenreihe und Spanne ohne die ausgeblendeten Stichtage
    // Dieselbe Rechnung steht im Bericht: Zeitraum 3, 5 oder 10 Jahre, wenn die Reihe laenger ist; sonst alles
    val ansicht = remember(q, ausgeblendet, fenster) { Historie078.bandAnsicht(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute, q.spanne, ausgeblendet, fenster) }
    val angebot = ansicht.angebot
    val wahl = ansicht.jahre
    val verlauf = ansicht.verlauf
    val s = ansicht.spanne
    val veraltet = verlauf?.veraltet == true
    // KGV mit zwei Stellen wie auf der Kennzahlenseite, die anderen Vielfachen mit einer
    fun mal(v: Double) = Fmt.num(v, if (art == Art.KGV) 2 else 1) + "×"
    // Über der Plausibilitätsgrenze (winziger Nenner): kein Wert, kein Vergleich, dafür der Grund
    if (!veraltet && !Historie078.aussagekraeftig(art, s.heute)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(S.hqArt(art.ordinal), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text("–", style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            Text(
                app.tryfolio.i18n.Rest2Texte.t("hq.unp.${art.ordinal}", Fmt.num(Historie078.obergrenze(art), 0)),
                style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp),
            )
        }
        return
    }
    // Antippen der Bezeichnung erklaert die Zeile
    val titelWahl = { erkl = if (erkl == "heute") "" else "heute" }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = titelWahl), verticalAlignment = Alignment.CenterVertically) {
            Text(S.hqArt(art.ordinal), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(if (veraltet) "–" else mal(s.heute), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        }
        if (erkl == "heute") StichpunktText(Quelle086Texte.t("v.erkl.heute"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 4.dp))
        if (veraltet) {
            // Heute ohne Wert (Verlust oder ueber der Grenze): Spanne der Vergangenheit bleibt, Satz und Balken fehlen
            Text(Finanz084Texte.t("band.aktuellKeine"), style = MaterialTheme.typography.bodyMedium)
            Text(Quelle086Texte.t("v.median") + PUNKT + mal(s.median), style = MaterialTheme.typography.bodySmall, color = grau)
        } else {
            // Kernaussage direkt unter der Bezeichnung, darunter der Balken; der Median steht nur einmal im Satz
            Text(
                S.hqSatz(S.hqArt(art.ordinal), mal(s.heute), mal(s.median), Fmt.pct(kotlin.math.abs(s.abstand), 0), s.abstand >= 0),
                style = MaterialTheme.typography.bodyMedium,
            )
            // Dieselbe Kennzahl steht auch auf der Kennzahlenseite, aus Daten der Quelle (Yahoo) statt aus den Abschluessen: weicht
            // sie deutlich ab, stehen beide Werte da und der Unterschied ist benannt
            if (kennzahlenSeite > 0 && kotlin.math.abs(s.heute / kennzahlenSeite - 1.0) > 0.25) Text(
                app.tryfolio.i18n.Runde3Texte.t("hq.andere", mal(kennzahlenSeite)), style = MaterialTheme.typography.bodySmall, color = grau,
            )
            SpannenBalken(s)
        }
        Text(
            S.hqBand(mal(s.unten), mal(s.oben)), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.clickable { erkl = if (erkl == "band") "" else "band" },
        )
        if (erkl == "band") StichpunktText(Quelle086Texte.t("v.erkl.band"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 4.dp))
        Text(S.hqBereich(jahr(s.von), s.n), style = MaterialTheme.typography.labelSmall, color = grau)
        // Ein Median aus wenigen Berichten ist ein schwacher Maßstab: der Hinweis steht daneben
        if (s.n < 8) Text(app.tryfolio.i18n.Bewertung086Texte.t("d3.duenn"), style = MaterialTheme.typography.labelSmall, color = grau)
        // [0.90] Leasing in den Schulden: Yahoo enthaelt es (Stichtage ab 2019), die SEC-Begriffe der App nicht
        if (art == Art.EV_EBITDA) Text(app.tryfolio.i18n.Bewertung090Texte.t(if (q.herkunft == Herkunft.SEC) "hq.leasing.0" else "hq.leasing.1"), style = MaterialTheme.typography.labelSmall, color = grau)
    }
    // Rang: in wie viel Prozent der Wochen das Vielfache teurer oder gleich teuer war (nur mit heutigem Wert); ab der Haelfte "teurer als",
    // darunter "guenstiger als" mit dem Anteil der Wochen, in denen es teurer war
    val rang = ansicht.rang
    if (rang != null) {
        val aussage = Historie078.rangAussage(rang)
        KeyValueRow(
            Finanz084Texte.t(if (aussage.teurer) "band.rang.teurer" else "band.rang.guenstiger"), Finanz084Texte.t("band.rang.wert", Fmt.pct(aussage.anteil, 0)),
            onClick = { erkl = if (erkl == "rang") "" else "rang" },
        )
        if (erkl == "rang") StichpunktText(
            Quelle086Texte.t("v.erkl.rang"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
    }
    // [0.90] Perzentil von heute unter den Stichtagen, erst ab acht Stichtagen (SEC-Reihen), sonst gibt es die Zeile nicht
    ansicht.perzentil?.let { pz ->
        KeyValueRow(
            app.tryfolio.i18n.Bewertung090Texte.t("pz.titel"), app.tryfolio.i18n.Bewertung090Texte.t("pz.wert", Fmt.num(pz.wert, 0)),
            hint = app.tryfolio.i18n.Bewertung090Texte.t("pz.hint", pz.n.toString()),
            onClick = { erkl = if (erkl == "perzentil") "" else "perzentil" },
        )
        if (erkl == "perzentil") StichpunktText(
            app.tryfolio.i18n.Bewertung090Texte.t("pz.info"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
    }
    // Branchenvergleich (SEC frames, nur US-Firmen): Median und Band der SIC-Branche zum selben Vielfachen
    val peerKz = app.tryfolio.engine.BranchenPeer.kennzahlFuer(art)
    val peerVerteilung = if (peer != null && peerKz != null && !veraltet) peer.verteilungen[peerKz] else null
    if (peer != null && peerVerteilung != null) PeerAbschnitt(peer, peerVerteilung, app.tryfolio.engine.BranchenPeer.eigenerWert(s.heute, peerKz?.let { peer.eigene[it] }), ::mal)
    // Verlauf und Quelle: aufgeklappt das Wochenbild mit Umschalter und die Herkunft der Zahlen
    if (verlauf != null) {
        Row(
            Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(Quelle086Texte.t("v.verlauf", jahr(s.von)), style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link, modifier = Modifier.weight(1f))
            AufklappPfeil(offen)
        }
        if (offen) {
            VerlaufBlock(
                q, verlauf, ausgeblendet, { tag -> aus = (if (tag in ausgeblendet) ausgeblendet - tag else ausgeblendet + tag).joinToString(",") }, industry,
                wahl, angebot, { fenster = it }, peerVerteilung?.median,
                { an -> aus = Historie078.ausreisserSchalten(verlauf.auffaellig, ausgeblendet, an).joinToString(",") },
            )
            QuelleBlock(q)
        }
    }
}

internal val SPANNE_PLATZ = 220.dp
internal const val SPANNE_PLATZ_TAG = "hq-platzhalter"

// KGV, KUV, KCV, EV/EBITDA und KBV gegen die Stichtage der letzten Jahre (je Quartal als TTM, sonst je Geschaeftsjahr). Erscheint nur,
// wenn genug Stichtage vorliegen. kopf: mit eigener Abschnittsueberschrift; jahre: Jahresabschluesse, wenn die Aufrufstelle sie schon hat.
@Composable
internal fun BewertungSpanneKarte(
    state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, kopf: Boolean = true, jahre: List<Qualitaet.Jahr>? = null,
    // true: bis die Antwort da ist, steht eine leere Flaeche fester Hoehe da (Karte am Ende eines Blatts, darueber rueckt nichts)
    platzhalter: Boolean = false,
) {
    val p = profile ?: return
    val q = quote ?: return
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var erg by remember(symbol) { mutableStateOf<List<SpannenQuelle>?>(null) }
    val peers = rememberPeers(state, symbol, quote, profile, settings.secKontakt)
    LaunchedEffect(symbol, settings.secKontakt) {
        val abschluesse = jahre ?: runCatching { state.jahresabschluesse(symbol) }.getOrNull().orEmpty()
        erg = runCatching { spannenLader(state, symbol, q, p, settings.secKontakt, abschluesse) }.getOrNull()
    }
    if (erg == null && platzhalter) {
        Spacer(Modifier.fillMaxWidth().height(SPANNE_PLATZ).testTag(SPANNE_PLATZ_TAG))
        return
    }
    val e = erg?.takeIf { it.isNotEmpty() } ?: return
    if (kopf) SectionHeader(S.hqTitel)
    e.forEach { z ->
        val seite = when (z.art) { Art.KGV -> p.trailingPe; Art.KUV -> p.priceToSales; Art.EV_EBITDA -> p.evToEbitda; Art.KCV -> 0.0; Art.KBV -> p.priceToBook }
        SpannenZeile(symbol, z, seite, p.industry, peers)
    }
    // Rangplatz in der Branche: Zeilen im selben Blatt, nur mit Branchenvergleich
    if (peers != null) BranchenRangZeilen(symbol, peers) { k, w ->
        if (k.art == null) Fmt.pct(w, 1) else Fmt.num(w, if (k == app.tryfolio.engine.BranchenPeer.Kennzahl.KGV) 2 else 1) + "×"
    }
}

// Aufrufstelle im Finanzen-Blatt: aufklappbar, die Karte laedt erst beim Oeffnen. Den Wert loest sie aus Kuerzel oder Namen auf.
@Composable
internal fun BewertungSpanneAbschnitt(state: AppState?, symbol: String?, name: String, p: MarketApi.Profile, jahre: List<Qualitaet.Jahr>) {
    if (state == null || jahre.isEmpty()) return
    val sym = remember(state, symbol, name, p.shortName, p.longName) { symbolAufloesen(state, symbol, name, p) } ?: return
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val quote = quotes[sym] ?: return
    var offen by rememberSaveable("band084-offen-$sym") { mutableStateOf(false) }
    Spacer(Modifier.height(12.dp))
    AufklappZeile(Finanz084Texte.t("band.titel"), Finanz084Texte.t("band.untertitel"), offen) { offen = !offen }
    if (offen) BewertungSpanneKarte(state, sym, quote, p, kopf = false, jahre = jahre)
}

private fun symbolAufloesen(state: AppState, symbol: String?, name: String, p: MarketApi.Profile): String? {
    if (!symbol.isNullOrBlank()) return symbol
    val treffer = state.quotes.value.entries.firstOrNull { (k, q) ->
        k.equals(name, true) ||
            q.name.equals(name, true) ||
            (p.shortName.isNotBlank() && q.name.equals(p.shortName, true)) ||
            (p.longName.isNotBlank() && q.name.equals(p.longName, true))
    }?.key
    if (treffer != null) return treffer
    return app.tryfolio.market.Symbols.all.firstOrNull {
        it.symbol.equals(name, true) ||
            it.name.equals(name, true) ||
            (p.shortName.isNotBlank() && it.name.equals(p.shortName, true))
    }?.symbol
}

// ------------------------------------------------------------ Beschaeftigte

// Zahl der Beschaeftigten ueber die Jahre (Wikidata) als Balken, ergaenzt um den Wert der Zeile "Mitarbeitende" aus dem
// letzten Geschaeftsbericht. Ohne Reihe von mindestens zwei Jahren keine Karte.
@Composable
internal fun MitarbeiterKarte(symbol: String, profile: MarketApi.Profile?, name: String) {
    var reihe by remember(symbol) { mutableStateOf<List<MitarbeiterReihe.Punkt>?>(null) }
    LaunchedEffect(symbol) {
        reihe = runCatching { Historie078Abruf.mitarbeiter(listOf(profile?.longName.orEmpty(), name, profile?.shortName.orEmpty()), symbol) }.getOrNull()
    }
    val jahrBericht = profile?.yearly?.lastOrNull()?.let { y ->
        y.endDate.takeIf { it > 0 }?.let { LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L)).year } ?: y.label.take(4).toIntOrNull()
    }
    val r = remember(reihe, profile?.employees, jahrBericht) {
        reihe?.takeIf { it.size >= 2 }?.let { MitarbeiterAnsicht.letzte(MitarbeiterAnsicht.mitAktuell(it, (profile?.employees ?: 0).toLong(), jahrBericht)) }?.takeIf { it.size >= 2 }
    } ?: return
    val veraenderung = remember(r) { MitarbeiterAnsicht.veraenderung(r) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(S.hqMitarbeiter(r.first().jahr), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (veraenderung != null) ChangeValue(veraenderung, Fmt.signedPct(veraenderung, 0))
        }
        MitarbeiterBalken(r)
    }
}

// ------------------------------------------------------------ Leerverkaufsverlauf, Fail-to-Deliver, Reg SHO

private fun ausduennen(l: List<Pair<Long, Double>>, hoechstens: Int = 160): List<Pair<Long, Double>> {
    if (l.size <= hoechstens) return l
    val schritt = l.size.toDouble() / hoechstens
    return (0 until hoechstens).map { l[(it * schritt).toInt()] } + l.last()
}

// Zwei Linien auf gemeinsamer Zeitachse, jede mit eigener Skala: oben der Kurs, darunter die Leerverkaeufe.
@Composable
private fun LeerKursDiagramm(leer: List<Pair<Long, Double>>, kurs: List<Pair<Long, Double>>, leerName: String) {
    if (leer.size < 3 || kurs.size < 3) return
    val farbeLeer = MaterialTheme.colorScheme.primary
    val farbeKurs = MaterialTheme.colorScheme.onSurfaceVariant
    val linie = MaterialTheme.colorScheme.outlineVariant
    val t0 = leer.first().first
    val t1 = leer.last().first.coerceAtLeast(t0 + 1L)
    val k = remember(kurs, t0, t1) { ausduennen(kurs.filter { it.first in t0..t1 }) }
    if (k.size < 3) return
    // Beschriftung in der Farbe der jeweiligen Linie, oberhalb des Diagramms statt einer Legende
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(leerName, style = MaterialTheme.typography.labelMedium, color = farbeLeer, modifier = Modifier.weight(1f))
        Text(S.hqKurs, style = MaterialTheme.typography.labelMedium, color = farbeKurs, maxLines = 1, softWrap = false)
    }
    Canvas(Modifier.fillMaxWidth().height(96.dp).padding(vertical = 4.dp)) {
        fun x(t: Long) = (t - t0).toFloat() / (t1 - t0) * size.width
        fun zeichnen(l: List<Pair<Long, Double>>, farbe: Color, breite: Float) {
            val lo = l.minOf { it.second }
            val hi = l.maxOf { it.second }.let { if (it - lo < 1e-9) lo + 1.0 else it }
            val p = Path()
            l.forEachIndexed { i, (t, v) ->
                val y = size.height * (1f - ((v - lo) / (hi - lo)).toFloat() * 0.9f - 0.05f)
                if (i == 0) p.moveTo(x(t), y) else p.lineTo(x(t), y)
            }
            drawPath(p, farbe, style = Stroke(width = breite, cap = StrokeCap.Round))
        }
        drawLine(linie, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        zeichnen(k, farbeKurs, 1.5.dp.toPx())
        zeichnen(leer, farbeLeer, 2.dp.toPx())
    }
    // Zeitrand: erstes und letztes Datum der Reihe
    RandZeile(Fmt.date(t0), Fmt.date(t1))
}

private fun tagMs(tag: Long) = tag * 86_400_000L

// Short Interest der Nasdaq im Verlauf gegen den Kurs mit Tagen bis Deckung (nur an der Nasdaq notierte Werte), dazu die
// Reg-SHO-Liste der Nasdaq und die Fail-to-Deliver der SEC (alle US-Werte, nur mit Kontaktkennung wie die uebrigen SEC-Abrufe).
@Composable
internal fun LeerverkaufVerlaufKarte(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val nasdaq = Historie078.nasdaqBoerse(quote?.exchange.orEmpty())
    var leer by remember(symbol) { mutableStateOf<List<Historie078.Leer>?>(null) }
    var kurse by remember(symbol) { mutableStateOf<List<Candle>>(emptyList()) }
    var liste by remember(symbol) { mutableStateOf<Set<String>?>(null) }
    var ftd by remember(symbol) { mutableStateOf<List<Historie078.Ftd>?>(null) }
    LaunchedEffect(symbol, nasdaq) {
        if (!nasdaq) return@LaunchedEffect
        leer = runCatching { Historie078Abruf.leerverkauf(symbol) }.getOrNull()
        kurse = runCatching { state.gesamtHistorie(symbol) }.getOrDefault(emptyList())
        liste = runCatching { Historie078Abruf.regShoListe(LocalDate.now(ZoneId.of("America/New_York"))) }.getOrNull()
    }
    LaunchedEffect(symbol, settings.secKontakt) {
        val kennung = SecInsider.kennung(settings.secKontakt) ?: return@LaunchedEffect
        ftd = runCatching { Historie078Abruf.ftd(symbol, kennung, LocalDate.now(ZoneId.of("America/New_York"))) }.getOrNull()
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val zeilen = leer.orEmpty()
    val regSho = liste?.let { symbol.uppercase().replace('-', '.') in it }
    val f = ftd
    if (zeilen.isEmpty() && regSho == null && f == null) return
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        if (zeilen.isNotEmpty()) {
            Text(S.hqLeerTitel, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            val z = zeilen.last()
            val streu = profile?.mehr?.let { Historie078.streubesitz(it.leerAktien, it.leerQuote) }
            val anteil = streu?.let { z.aktien / it * 100.0 }
            Text(
                S.hqLeerStand(Fmt.date(tagMs(z.tag)), Fmt.num(z.aktien / 1e6, 1) + " Mio.", anteil?.let { Fmt.pct(it, 1) }),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            val reihe = remember(zeilen, streu) { zeilen.map { tagMs(it.tag) to (if (streu != null) it.aktien / streu * 100.0 else it.aktien / 1e6) } }
            val kursPunkte = remember(kurse) { kurse.map { it.t to it.close } }
            Column(Modifier.padding(horizontal = 20.dp)) {
                LeerKursDiagramm(reihe, kursPunkte, if (streu != null) S.hqLeerAnteil else S.hqLeerAktien)
                val tage = remember(zeilen) { zeilen.mapNotNull { r -> r.deckung?.let { tagMs(r.tag) to it } } }
                z.deckung?.let { d ->
                    // Titel links, aktueller Wert mit Vorwert rechts, darunter die Reihe
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(S.hqLeerTageReihe, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        Text(
                            S.hqLeerTage(Fmt.num(d, 1), zeilen.getOrNull(zeilen.size - 2)?.deckung?.let { Fmt.num(it, 1) }),
                            style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
                if (tage.size >= 3) {
                    StandSeitZeile(tage)
                    VerlaufFrei(tage, 0.0)
                }
            }
        }
        if (regSho != null) {
            Text(S.hqRegSho(regSho), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
        if (f != null) {
            Text(S.hqFtdTitel, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            if (f.isEmpty()) {
                Text(S.hqFtdKeine, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            } else {
                val letzte = f.last()
                val hoch = f.maxBy { it.menge }
                Text(
                    S.hqFtdStand(Fmt.date(tagMs(letzte.tag)), Fmt.num(letzte.menge, 0)),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                Text(
                    S.hqFtdHoch(Fmt.num(hoch.menge, 0), Fmt.date(tagMs(hoch.tag))),
                    style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp),
                )
                val punkte = remember(f) { f.map { tagMs(it.tag) to it.menge } }
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(S.hqFtdReihe, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
                    VerlaufFrei(punkte, 0.0, wertText = { Fmt.compact(it) })
                }
            }
        }
    }
}

// ------------------------------------------------------------ Verlaeufe, Export

private suspend fun verlaeufeLaden(state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, kontakt: String): Pair<List<Punkt>, List<Punkt>> {
    val kennung = SecInsider.kennung(kontakt)
    val kurse = runCatching { state.gesamtHistorie(symbol) }.getOrDefault(emptyList())
    val yahoo = Historie078Abruf.yahooBasen(symbol).orEmpty()
    var umsatz = yahoo.mapNotNull { b -> b.umsatz?.let { Punkt(b.tag, it) } }
    var basen = yahoo
    if (kennung != null && quote?.nativeCurrency == "USD" && p.financialCurrency.let { it.isBlank() || it == "USD" } && !symbol.contains('.')) {
        val splits = runCatching { state.market.splits(symbol) }.getOrNull().orEmpty()
        Historie078Abruf.secReihen(symbol, kennung, splits)?.let { sec ->
            if (sec.umsatz.size > umsatz.size) umsatz = sec.umsatz
            if (sec.basen.size > basen.size) basen = sec.basen
        }
    }
    val markt = if (kurse.isEmpty()) emptyList() else Historie078.marktwerte(basen, kurse)
    return umsatz to markt
}

// Umsatz (zwoelf Monate) und Marktwert ueber die Stichtage; Betraege in der Waehrung der Seite.
@Composable
internal fun VerlaeufeKarte(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile, seite: SeitenWaehrung) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var erg by remember(symbol) { mutableStateOf<Pair<List<Punkt>, List<Punkt>>?>(null) }
    LaunchedEffect(symbol, settings.secKontakt) { erg = runCatching { verlaeufeLaden(state, symbol, quote, profile, settings.secKontakt) }.getOrNull() }
    val (umsatz, markt) = erg ?: return
    if (umsatz.size < 3 && markt.size < 3) return
    val bericht = profile.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    val handel = quote?.nativeCurrency.orEmpty()
    SectionHeader(S.hqVerlaeufe)
    @Composable
    fun reihe(titel: String, l: List<Punkt>, waehrung: String) {
        if (l.size < 3) return
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(titel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(seite.kompakt(l.last().wert, waehrung), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            val punkte = remember(l) { l.map { tagMs(it.tag) to it.wert } }
            StandSeitZeile(punkte)
            VerlaufFrei(punkte, 0.0, wertText = { seite.kompakt(it, waehrung) }, zeitText = { Fmt.date(it) })
        }
    }
    reihe(S.hqUmsatzTtm, umsatz, bericht)
    reihe(S.hqMarktwert, markt, handel)
}

// CSV-Export von Finanzen und Kursen (OHLCV, alle Tage). Dateiname und Speicherort waehlt die Person.
@Composable
internal fun ExportZeilen(state: AppState, symbol: String, profile: MarketApi.Profile, jahre: List<app.tryfolio.engine.Qualitaet.Jahr> = emptyList()) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val deutsch = settings.sprache == Lang.DE
    val bericht = profile.financialCurrency
    val finanzen = remember(profile, jahre) {
        // Ein Wert 0 im Profil heisst "nicht genannt"
        fun zeile(art: String, p: MarketApi.FinPeriod) = Historie078.FinZeile(
            art,
            p.endDate.takeIf { e -> e > 0 }?.let { e -> LocalDate.ofEpochDay(Math.floorDiv(e, 86_400_000L)).toString() }
                ?: app.tryfolio.engine.FinanzTabelle.periode(p.label),
            p.revenue.takeIf { it != 0.0 }, p.grossProfit.takeIf { it != 0.0 }, p.operatingIncome.takeIf { it != 0.0 }, p.earnings.takeIf { it != 0.0 },
        )
        Historie078.finZeilen(jahre, profile.yearly.map { zeile("Y", it) }, profile.quarterly.map { zeile("Q", it) })
    }
    val finanzenSichern = rememberSpeichern(
        inhalt = { Historie078.finanzenCsv(finanzen, bericht, deutsch) },
        mime = "text/csv",
    ) { _, ok -> state.showToast(if (ok) S.hqExportFertig(finanzen.size) else S.exportFailed) }
    var kerzen by remember(symbol) { mutableStateOf<List<Candle>>(emptyList()) }
    LaunchedEffect(symbol) { kerzen = runCatching { state.gesamtHistorie(symbol) }.getOrDefault(emptyList()) }
    val kurseSichern = rememberSpeichern(
        inhalt = { Historie078.ohlcvCsv(kerzen, deutsch) },
        mime = "text/csv",
    ) { _, ok -> state.showToast(if (ok) S.hqExportFertig(kerzen.size) else S.exportFailed) }
    val name = symbol.replace(Regex("[^A-Za-z0-9._-]"), "_")
    if (finanzen.isNotEmpty()) ActionLineWide(S.hqExportFinanzen) { finanzenSichern("tryfolio-$name-finanzen.csv") }
    if (kerzen.isNotEmpty()) ActionLineWide(S.hqExportKurse) { kurseSichern("tryfolio-$name-kurse.csv") }
}
