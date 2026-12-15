package app.tryfolio.ui

import androidx.compose.foundation.clickable
import app.tryfolio.engine.Dividendenlage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.sbcModus
import app.tryfolio.data.Quote
import app.tryfolio.engine.Analysis
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.FinderRaster
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.Kapitalkennzahlen
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Runde18
import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.engine.ReverseDcf
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import kotlin.math.abs
import kotlin.math.roundToInt

// Bewertung und Kennzahlen auf der Wertpapierseite (5.92): sechs Kernwerte, darunter bei Aktien drei Ampelzeilen
// (Bewertung, Bilanz, Wachstum) in Alltagssprache, jede antippbar fuer die Einzelheiten. Alle Kennzahlen stehen im
// Blatt, der Vergleich mit aehnlichen Aktien auf eigener Seite.

// Betraege aus der Berichtswaehrung in der Waehrung, in der die Seite gerade Kurse zeigt. Ohne Wechselkurs bleibt ein
// Betrag in seiner Waehrung.
class SeitenWaehrung(val ziel: String, private val fx: Map<String, Double>) {

    // [0.81] Gleich ist, wer gleich umrechnet: Die Seite baut das Objekt bei jedem Aufbau neu, Rechnungen, die es als Schluessel
    // tragen (Bewertungsmodelle), liefen sonst bei jedem Aufbau neu
    override fun equals(other: Any?): Boolean = other is SeitenWaehrung && other.ziel == ziel && other.fx == fx

    override fun hashCode(): Int = ziel.hashCode() * 31 + fx.size

    fun umrechnen(wert: Double, waehrung: String): Pair<Double, String> {
        if (waehrung.isBlank() || ziel.isBlank() || waehrung == ziel) return wert to waehrung.ifBlank { ziel }
        val von = ExchangeRates.rate(waehrung, fx) ?: return wert to waehrung
        val nach = ExchangeRates.rate(ziel, fx) ?: return wert to waehrung
        return wert / von * nach to ziel
    }

    fun kompakt(wert: Double, waehrung: String): String {
        val (v, w) = umrechnen(wert, waehrung)
        return (if (v < 0) "−" else "") + Fmt.mitSymbol(Fmt.compact(abs(v)), Derivatives.currencySymbol(w))
    }

    fun preis(wert: Double, waehrung: String): String {
        val (v, w) = umrechnen(wert, waehrung)
        return Fmt.price(v, Derivatives.currencySymbol(w))
    }

    // [0.90] Betrag je Aktie (Dividende, Modellwert): ab zehn Cent zwei Nachkommastellen wie alle anderen Betraege (0,76 $ statt 0,7600 $); darunter wie preis
    fun betrag(wert: Double, waehrung: String): String {
        val (v, w) = umrechnen(wert, waehrung)
        return if (abs(v) >= 0.1 && abs(v) < 1.0) Fmt.mitSymbol(Fmt.num(v, 2), Derivatives.currencySymbol(w)) else Fmt.price(v, Derivatives.currencySymbol(w))
    }

    // Dieselben Wechselkurse mit anderer Zielwaehrung.
    fun nach(waehrung: String): SeitenWaehrung = SeitenWaehrung(waehrung, fx)
}

@Composable
internal fun ampelFarbe(a: Ampel?): Color = when (a) {
    Ampel.GRUEN -> LocalSignal.current.up
    Ampel.GELB -> LocalSignal.current.warn
    Ampel.ROT -> LocalSignal.current.down
    null -> MaterialTheme.colorScheme.onSurfaceVariant
}

internal fun ampelZeichen(a: Ampel?): String = when (a) {
    Ampel.GRUEN -> AmpelZeichen.GUT
    Ampel.GELB -> AmpelZeichen.ACHTUNG
    Ampel.ROT -> AmpelZeichen.KRITISCH
    null -> AmpelZeichen.HINWEIS
}

// Titel einer Zeile aus Titel, Hauptaussage und Nebenangaben: weiss, halbfett, nie grau.
@Composable
internal fun ZeilenTitel(text: String, modifier: Modifier = Modifier) {
    Text(
        KlammerUmbruch.fuerAnzeige(text), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface, modifier = modifier,
    )
}

// Zeile mit Ampel, Titel und einem Satz; ein Tipp oeffnet die Einzelheiten.
@Composable
internal fun AmpelZeile(titel: String, ampel: Ampel?, satz: String?, unter: String? = null, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AmpelPunkt(ampelZeichen(ampel), ampelFarbe(ampel), Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            // [R26] Titel weiss und halbfett, Hauptaussage weiss, Nebenangabe grau und hoechstens zwei Zeilen
            ZeilenTitel(titel)
            if (!satz.isNullOrBlank()) Text(KlammerUmbruch.fuerAnzeige(satz), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (!unter.isNullOrBlank()) PunktText(unter, maxZeilen = 2)
        }
        if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            ChevronRight()
        }
    }
}

// Blatt fuer Einzelheiten: Titel, Name des Werts, darunter der Inhalt zum Rollen.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailBlatt(titel: String, name: String, onDismiss: () -> Unit, inhalt: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().rollenMitStand().padding(bottom = 32.dp)) {
            Text(titel, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            NamenText(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            UnterkategorieInhalt { MitQuellenAnhang { inhalt() } }
        }
    }
}

// Was die Bewertungszeile braucht: heutiges KGV, Ziel-KGV (Branche oder 15), eingepreistes, bisheriges und
// erwartetes Wachstum.
internal data class Bewertungslage(
    val kgv: Double, val zielKgv: Double, val noetig: ReverseDcf.Ergebnis, val bisher: Double?, val erwartet: Double?,
    val bewertung: Bewertungsblick.Bewertung,
    // Geschaeftsjahre, aus denen das bisherige Wachstum gerechnet ist (erstes und letztes Jahr der Gewinnreihe)
    val von: String? = null, val bis: String? = null,
    // [0.90] Jahr, dessen Gewinn weit unter den uebrigen lag (LynchTyp.basiseffekt): das bisherige Wachstum misst dann die Erholung davon
    val basisJahr: String? = null,
)

// Im Kurs steckendes Wachstum der Bewertungszeile: bei einer Gewinnspitze mit dem KGV auf den Schnittgewinn. Zweiter Wert: true, wenn
// der Schnitt gilt. Seite und Bericht rufen dieselbe Funktion auf, damit beide dieselbe Zahl nennen.
internal fun noetigWachstum(lage: Bewertungslage, p: MarketApi.Profile, schnitt: GewinnSchnitt.Ergebnis?): Pair<ReverseDcf.Ergebnis, Boolean> {
    val spitze = GewinnSchnitt.spitzenKgv(schnitt, app.tryfolio.engine.BullBear.zyklisch(p.sector, p.industry)) != null
    val schnittNoetig = if (spitze && schnitt != null && schnitt.kgv > 0) {
        ReverseDcf.wachstum(schnitt.kgv, Bewertungsblick.RENDITE, lage.zielKgv, Bewertungsblick.JAHRE, p.dividendYield)
    } else null
    return (schnittNoetig ?: lage.noetig) to (schnittNoetig != null)
}

// [0.90] Das eine KGV der Seite: Kurs der Handelswaehrung durch den Gewinn je Aktie des Profils (Abschluss, verwaessert), solange beide dieselbe Waehrung
// meinen; sonst das KGV der Quelle (Profil vor Kursabruf). Kennzahlenblatt, Bewertungskarte, Reverse DCF, Baender und Modelle rechnen alle damit, damit das
// KGV und der Gewinn je Aktie nicht mit dem Abruf springen (Apple 37,72 gegen 37,05, Gewinn 8,82 gegen 8,98 $).
internal fun seitenKgv(p: MarketApi.Profile?, quote: Quote?): Double? {
    if (p != null && !p.jeAktieGesperrt && p.eps > 0.0) {
        val handel = quote?.nativeCurrency.orEmpty()
        val np = quote?.nativePrice ?: 0.0
        if (np > 0.0 && (p.financialCurrency.isBlank() || handel.isBlank() || p.financialCurrency == handel)) {
            (np / p.eps).takeIf { it.isFinite() && it > 0.0 }?.let { return it }
        }
    }
    return Bewertungsblick.kgv(p?.trailingPe, quote?.peRatio)
}

internal fun bewertungslage(p: MarketApi.Profile, quote: Quote?, branche: Double?): Bewertungslage? {
    val kgv = seitenKgv(p, quote) ?: return null
    if (p.eps < 0 || p.jeAktieGesperrt) return null
    val zielKgv = Bewertungsblick.zielKgv(branche)
    val noetig = ReverseDcf.wachstum(kgv, Bewertungsblick.RENDITE, zielKgv, Bewertungsblick.JAHRE, p.dividendYield) ?: return null
    val bisher = ReverseDcf.bisher(p.yearly.map { it.earnings })
    val erwartet = p.forwardPe.takeIf { it > 0 }?.let { (kgv / it - 1.0) * 100.0 }
        ?: p.mehr.gewinnWachstumFolgejahr.takeIf { it != 0.0 }
    val jahre = p.yearly.map { it.label.take(4) }.filter { j -> j.length == 4 && j.all { it.isDigit() } }
    val mitZeitraum = bisher != null && jahre.size == p.yearly.size && jahre.size >= 2
    return Bewertungslage(
        kgv, zielKgv, noetig, bisher, erwartet, Bewertungsblick.bewertung(noetig.wachstum, bisher, erwartet),
        von = jahre.firstOrNull().takeIf { mitZeitraum }, bis = jahre.lastOrNull().takeIf { mitZeitraum },
        basisJahr = jahre.firstOrNull().takeIf { bisher != null && jahre.size == p.yearly.size && app.tryfolio.engine.LynchTyp.startjahrSchwach(p.yearly.map { it.earnings }) },
    )
}

// Boersenwert in der Berichtswaehrung; quote.marketCap steht in Euro. null, wenn keine Umrechnung moeglich ist.
internal fun boersenwertBericht(waehrung: String, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): Double? = run {
    val r = ExchangeRates.rate(waehrung, fx) ?: return@run null
    quote?.marketCap?.takeIf { it > 0 }?.let { it * r }
        ?: p.marketCap.takeIf { it > 0 }?.let { mc -> ExchangeRates.rateHaupt(quote?.nativeCurrency.orEmpty(), fx)?.let { mc / it * r } }
}

// Messungen der Bilanz-Zeile mit Namen: Piotroski misst die Entwicklung zum Vorjahr, Altman den Stand. Dieselben Stufen wie in
// der Karte „Bilanzqualitaet“ (Qualitaet.stufe, Zone), auch fuer die Qualitaetspruefung bei den Modellen.
internal fun bilanzMessungen(f: Qualitaet.Piotroski?, z: Qualitaet.Altman?, schuldenKritisch: Boolean): List<String> {
    val t = Widerspruch081Texte
    return listOfNotNull(
        f?.takeIf { it.geprueft > 0 }?.let { p ->
            val stufe = Qualitaet.stufe(p)
            if (stufe == null) t.t("b.pio.ohne", p.score.toString(), p.geprueft.toString())
            else t.t("b.pio", p.score.toString(), p.geprueft.toString(), t.t("b.stufe." + stufe.name))
        },
        z?.let { t.t("b.alt", t.t("b.zone." + it.zone.name)) },
        if (schuldenKritisch) t.t("b.schulden") else null,
    )
}

// Zeilen unter der Finanzen-Zeile: Zeitraum, Grund der Ampel (jede Ampel ausser Gruen nennt ihren) und bei einem
// Ausreisserjahr beide Lesarten des Wachstums (ohne und mit dem Jahr).
internal fun finanzenUnter(
    zeitraum: String?, urteil: Widerspruch.Urteil?, umsatzPct: Double?, gewinnPct: Double?,
    lesarten: Widerspruch.Lesarten?, sonder: Widerspruch.Sonder?,
    verlustLage: Widerspruch.VerlustLage = Widerspruch.VerlustLage.KEINE, betrag: (Double) -> String,
): String? {
    val t = Widerspruch081Texte
    val zeilen = ArrayList<String>()
    zeitraum?.let { zeilen.add(it) }
    val gruende = urteil?.gruende.orEmpty()
    val normal = gruende.filter { it != Widerspruch.Grund.AUSREISSER }.map {
        when (it) {
            Widerspruch.Grund.UMSATZ_FAELLT -> t.t("g.umsatz.faellt", Fmt.pct(abs(umsatzPct ?: 0.0), 0))
            Widerspruch.Grund.UMSATZ_FLACH -> t.t("g.umsatz.flach", Fmt.signedPct(umsatzPct ?: 0.0, 0))
            Widerspruch.Grund.VERLUST -> t.t("g.verlust")
            Widerspruch.Grund.GEWINN_FAELLT ->
                if (verlustLage == Widerspruch.VerlustLage.GROESSER) Runde7bTexte.t("a.verlust.groesser", Fmt.pct(abs(gewinnPct ?: 0.0), 0))
                else t.t("g.gewinn.faellt", Fmt.pct(abs(gewinnPct ?: 0.0), 0))
            Widerspruch.Grund.VERLUST_BLEIBT -> app.tryfolio.i18n.Rest081Texte.t("fin.verlust")
            else ->
                if (verlustLage == Widerspruch.VerlustLage.GROESSER) Runde7bTexte.t("a.verlust.groesser", Fmt.pct(abs(gewinnPct ?: 0.0), 0))
                // „leicht“ nur bis minus 5 Prozent, darüber einfach rückläufig (ab minus 15 Prozent „fällt um“)
                else t.t(if ((gewinnPct ?: 0.0) > -5.0) "g.gewinn.minus" else "g.gewinn.minus2", Fmt.signedPct(gewinnPct ?: 0.0, 0))
        }
    }
    if (normal.isNotEmpty()) zeilen.add(t.t("g.grund", normal.joinToString(", ")))
    return zeilen.joinToString("\n").ifEmpty { null }
}

// Satz zum Ausreisserjahr: steht nur im Blatt der Finanzen, nicht in der Zeile.
internal fun finanzenAusreisser(
    urteil: Widerspruch.Urteil?, lesarten: Widerspruch.Lesarten?, sonder: Widerspruch.Sonder?, betrag: (Double) -> String,
): String? {
    val t = Widerspruch081Texte
    val ausreisser = Widerspruch.Grund.AUSREISSER in urteil?.gruende.orEmpty()
    val satz = when {
        // Ausreisserjahr zwischen Anfang und Ende: beide Reihen haben dasselbe Wachstum, eine Zahl sagt es ehrlicher als zwei gleiche
        lesarten != null && lesarten.gleich -> Runde7bTexte.t(
            "a.ausreisser.mitte", lesarten.jahr.toString(), lesarten.mit?.let { Fmt.signedPct(it, 1) }.orEmpty(), betrag(lesarten.medianOhne),
        )
        lesarten != null -> t.t(
            "g.ausreisser", lesarten.jahr.toString(), lesarten.ohne?.let { Fmt.signedPct(it, 1) } ?: t.t("g.na"),
            lesarten.mit?.let { Fmt.signedPct(it, 1) } ?: t.t("g.na"), betrag(lesarten.medianOhne),
        )
        ausreisser && sonder != null -> t.t("g.ausreisser.median", sonder.jahr.toString(), betrag(sonder.median))
        else -> null
    }
    return satz?.let { if (ausreisser) t.t("g.grund", it) else it }
}

// Piotroski und Altman aus den Jahresabschluessen; der Boersenwert fuer Altman in der Berichtswaehrung.
internal fun qualitaetAus(jahre: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): Pair<Qualitaet.Piotroski?, Qualitaet.Altman?> {
    val f = Qualitaet.piotroski(jahre)
    val letztes = jahre.lastOrNull()
    val waehrung = letztes?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    // [0.90] Hersteller mit Finanzsparte: kein Altman Z (Kundenkredite zaehlten als Industrieschulden)
    val z = letztes?.takeIf { !Qualitaet.finanzsparte(p.industry, jahre) }?.let { l -> Qualitaet.fassung(p.sector, p.industry)?.let { Qualitaet.altman(l, boersenwertBericht(waehrung, p, quote, fx), it) } }
    return f to z
}

// Kurs/Cashflow, Zinsdeckung, ROIC und Owner Earnings aus dem letzten Geschaeftsjahr; Banken und Versicherer wie bei
// Piotroski und Altman ausgenommen.
internal fun kapitalAus(jahre: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>, sbcModus: Int = app.tryfolio.engine.Aktienverguetung.AUTO): Kapitalkennzahlen.Ergebnis? {
    if (Qualitaet.ausgenommen(p.sector, p.industry)) return null
    val waehrung = jahre.lastOrNull()?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    return Kapitalkennzahlen.berechne(jahre, boersenwertBericht(waehrung, p, quote, fx), sbcModus)
}

// Gewinn- und Kapitalrendite der Zauberformel; Banken, Versicherer und Versorger ausgenommen wie in der Finder-Vorlage.
internal fun zauberformelAus(jahre: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): Pair<Double, Double>? {
    if (Qualitaet.ausgenommen(p.sector, p.industry) || p.sector.lowercase().contains("utilit")) return null
    val waehrung = jahre.lastOrNull()?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    return FinderRaster.zauberformel(jahre, boersenwertBericht(waehrung, p, quote, fx))
}

@Composable
internal fun BewertungUndKennzahlen(
    state: AppState,
    symbol: String,
    name: String,
    quote: Quote?,
    profile: MarketApi.Profile?,
    aktie: Boolean,
    kern: List<Pair<String, String>>,
    seite: SeitenWaehrung,
    onRowClick: (String) -> Unit,
    aktion: (String) -> Pair<String, () -> Unit>?,
    onAlle: () -> Unit,
    onFinanzen: (String?) -> Unit,
    onVergleich: () -> Unit,
    // Auf der Wertpapierseite bleiben geladene Daten im Merker: Beim Zurueckscrollen wird nichts neu geholt
    merker: SeitenMerker? = null,
    // Die Hauptquelle der Kennzahlen ist abgeschaltet: Urteile, die auf Angaben von dort beruhen, gibt es nicht
    luecke: Boolean = false,
    // Oeffnet eine Route der App (Zeile Zyklus unter dem Typ nach Lynch)
    oeffnen: ((String) -> Unit)? = null,
) {
    var blatt by remember(symbol) { mutableStateOf<String?>(null) }
    SectionHeader(if (aktie) S.bkTitel else S.keyFigures)
    // Ohne Kennzahlen (Krypto, ETF, Index ohne Netz) steht der Grund da, nicht nur "Alle Kennzahlen" (3310)
    if (!aktie && kern.isEmpty()) Text(
        app.tryfolio.i18n.Runde12Texte.t(if (state.market.ohneVerbindung()) "leer.netz" else "kz.fehlen"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
    val p = profile
    // Werte, die Yahoo leer ließ und die aus den SEC-Abschluessen gerechnet sind: Quelle im Anhang der Seite
    if (p != null && p.secFelder.isNotEmpty()) QuellenMelden(QuelleLink("SEC EDGAR", "https://www.sec.gov/edgar/sec-api-documentation"))
    if (p != null && p.esefFelder.isNotEmpty()) QuellenMelden(QuelleLink(app.tryfolio.market.EsefRueckfall.QUELLE_NAME, app.tryfolio.market.EsefRueckfall.QUELLE_SEITE))
    // KGV auf den Durchschnittsgewinn: eigene Zeile unter dem erwarteten KGV, der Hinweis zu Gewinnspitzen und
    // Verlustjahren steht in der Bewertung
    var jahreSchnitt by gemerkt<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
    LaunchedEffect(symbol, aktie) { if (aktie && jahreSchnitt == null) jahreSchnitt = state.jahresabschluesse(symbol) }
    val schnitt = if (aktie && p != null) rememberGewinnSchnitt(state, symbol, quote, p, seite, jahreSchnitt) else null
    val zeilen = remember(kern, schnitt) {
        val i = kern.indexOfFirst { it.first == S.forwardPe }
        if (schnitt == null || i < 0) kern else kern.take(i + 1) + (S.kgvSchnitt to "${Fmt.num(schnitt.kgv)}×") + kern.drop(i + 1)
    }
    StatPages(listOf(zeilen), onRowClick = onRowClick, aktion = aktion)
    if (aktie && p != null) {
        val fx by state.market.fxKurse.collectAsStateWithLifecycle()
        // Bewertung: eingepreistes Wachstum gegen das bisherige, dazu der faire Wert bei bisherigem Wachstum
        var branche by gemerkt<Double?>(merker, "kz/branche") { null }
        var brancheGeholt by gemerkt(merker, "kz/brancheGeholt") { false }
        LaunchedEffect(symbol) {
            if (brancheGeholt) return@LaunchedEffect
            branche = branchenKgv(state, symbol)
            brancheGeholt = true
        }
        val lage = remember(p, quote?.peRatio, branche) { bewertungslage(p, quote, branche) }
        // Gewinnspitze: der letzte Jahresgewinn liegt weit ueber dem Schnitt, und die Gewinne schwanken (zyklische Branche
        // oder ein Rueckgang in der Reihe). KGV und fairer Wert aus dem Spitzengewinn wirken dann zu guenstig. Wer jedes
        // Jahr mehr verdient, behaelt seine Bewertung und bekommt nur den Hinweis.
        val spitze = GewinnSchnitt.spitzenKgv(schnitt, app.tryfolio.engine.BullBear.zyklisch(p.sector, p.industry)) != null
        val bank = Bewertungsblick.bilanzgeschaeft(p.industry)
        if (bank) {
            // Banken und Versicherer nach Buchwert und Eigenkapitalrendite (5.94), das KGV sagt bei ihnen wenig
            // [0.90] Kapitalkosten der Bank aus dem zentralen Satz (Zins nach Handelswaehrung, Praemie, Beta, Laenderpraemie), wie in den Modellen
            val umfeld = rememberKapitalUmfeld(state, quote?.nativeCurrency.orEmpty())
            val kosten = remember(p, umfeld, state.riskFree) {
                val z = umfeld?.zins ?: app.tryfolio.engine.Kapitalkosten.Zins(state.riskFree * 100.0, app.tryfolio.engine.Kapitalkosten.ZinsQuelle.EINSTELLUNG)
                app.tryfolio.engine.Kapitalkosten.satz(z.wert, z.quelle, p.beta.takeIf { it != 0.0 }, umfeld?.erp ?: app.tryfolio.engine.Kapitalkosten.ERP_FEST, laenderPraemieFuer(p.country)).eigenkapital
            }
            val b = remember(p, kosten) { Bewertungsblick.bankBewertung(p.priceToBook, p.returnOnEquity, p.beta.takeIf { it != 0.0 }, kosten) }
            if (b != null) AmpelZeile(
                S.bkBewertung, b.ampel,
                S.bkBankSatz(Fmt.num(b.kbv, 2), Fmt.pct(b.roe, 1), b.angemessen?.let { Fmt.num(it, 2) }),
                S.bkBankUnter(Fmt.pct(b.kapitalkosten, 1), Fmt.pct(Bewertungsblick.BANK_WACHSTUM, 0)),
                onClick = onAlle,
            )
        } else if (lage != null && luecke && (lage.erwartet == null || lage.bisher == null)) {
            // Ohne die Angaben der abgeschalteten Quelle faellt das Urteil anders aus als mit ihnen: keins statt eines schiefen
            AmpelZeile(S.bkBewertung, null, app.tryfolio.i18n.Runde15Texte.t("kz.keinUrteil", app.tryfolio.i18n.Runde12Texte.quelleName(app.tryfolio.engine.Quellenrang.Q.YAHOO)), null) { blatt = "bewertung" }
        } else if (lage != null) {
            // Bei einer Gewinnspitze rechnet die Zeile mit dem Schnittgewinn der letzten Jahre: Das KGV aus dem Spitzengewinn
            // setzte sonst fast kein Wachstum voraus und gaebe ein falsches Bild
            val (e, istSchnitt) = noetigWachstum(lage, p, schnitt)
            val schnittNoetig = e.takeIf { istSchnitt }
            // Art: 1 mehr als (oberer Rand), -1 weniger als (unterer Rand), 2 der Gewinn darf sogar schrumpfen
            val art = when {
                e.ausserhalb -> if (e.wachstum > 0) 1 else -1
                e.wachstum < 0 -> 2
                else -> 0
            }
            // Die Zeile nennt dieselben zwei Zahlen wie das Blatt dahinter: das im Kurs steckende Wachstum (Reverse DCF) und das bisherige
            // (sonst das erwartete) Wachstum. Die Ampel vergleicht genau diese beiden.
            fun wz(v: Double) = if (v >= 0) Fmt.pct(v, 1) else Fmt.signedPct(v, 1)
            val steckt = if (e.ausserhalb) app.tryfolio.i18n.Bewertung086Texte.t(if (e.wachstum > 0) "z.ueber" else "z.unter", Fmt.pct(abs(e.wachstum), 0)) else wz(e.wachstum)
            val vgl = lage.bisher ?: lage.erwartet
            val abstandText = app.tryfolio.i18n.Bewertung086Texte.t(
                when {
                    vgl == null -> "z.wachstum.nur"
                    lage.bisher != null && lage.von != null && lage.bis != null -> "z.wachstum.bisherJahre"
                    lage.bisher != null -> "z.wachstum.bisher"
                    else -> "z.wachstum.erwartet"
                },
                steckt, vgl?.let { wz(it) }.orEmpty(), lage.von.orEmpty(), lage.bis.orEmpty(),
            ) + (lage.basisJahr?.takeIf { lage.bisher != null }?.let { ". " + app.tryfolio.i18n.Fassung090Befunde2Texte.t("z.basisjahr", it) } ?: "")
            // [0912] Eine Entscheidung fuer Zeile und Punkt der Waage (bewertungAmpelSeite)
            val ampel = bewertungAmpelSeite(lage, p, schnitt).first
            // Zeitraum im Titel: das KGV rechnet mit den letzten zwoelf Monaten, bei einer Gewinnspitze mit dem Schnitt der Jahre
            AmpelZeile(Widerspruch081Texte.t(if (schnittNoetig != null) "z.bewertung.schnitt" else "z.bewertung"), ampel, abstandText, null) { blatt = "bewertung" }
        } else if (p.eps < 0 || (quote?.peRatio ?: 0.0) < 0) {
            AmpelZeile(S.bkBewertung, null, S.bkBewertungVerlust, null) { blatt = "bewertung" }
        }
        // Bilanz einer Bank: Gesamtkapitalrendite und Eigenkapitalquote (5.94)
        if (bank) {
            var jahre by gemerkt<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
            LaunchedEffect(symbol) { if (jahre == null) jahre = state.jahresabschluesse(symbol) }
            val letztes = jahre?.lastOrNull()
            val bb = remember(p, letztes) {
                // [0.90] Versicherer: die Eigenkapitalquote-Schwellen (8 % und 5 %) sind Bankregeln; ein Versicherer wird nur an der Gesamtkapitalrendite gemessen
                Bewertungsblick.bankBilanz(p.mehr.gesamtkapitalRendite, Bewertungsblick.ekQuote(letztes?.bilanzsumme, letztes?.verbindlichkeiten).takeIf { !p.industry.lowercase().contains("insurance") })
            }
            if (bb != null) AmpelZeile(
                S.balance, bb.ampel, S.bkBankBilanzSatz(bb.roa?.let { Fmt.pct(it, 2) }, bb.ekQuote?.let { Fmt.pct(it, 1) }), S.bkBankBilanzUnter,
                onClick = onAlle,
            )
            // [0.84] US-Banken-Qualitaetskennzahlen und Bankpleiten (FDIC BankFind Suite API, Public Domain)
            FdicBankKarte(symbol, name, quote, p)
        }
        // Bilanz: Ampel und ein Satz, Piotroski und Altman erst im Blatt
        if (!Qualitaet.ausgenommen(p.sector, p.industry)) {
            var jahre by gemerkt<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
            // Eine leere Antwort (Netz, Pause der Quelle) bleibt nicht stehen: ein zweiter Versuch nach kurzer Frist
            LaunchedEffect(symbol) {
                if (jahre.isNullOrEmpty()) jahre = state.jahresabschluesse(symbol)
                if (jahre.isNullOrEmpty()) { kotlinx.coroutines.delay(4_000L); jahre = state.jahresabschluesse(symbol) }
            }
            val j = jahre
            if (j == null) AmpelZeile(S.balance, null, S.loading, null, null)
            else {
                // [0912] Eine Entscheidung fuer Zeile und Punkt der Waage (bilanzAmpelSeite): Piotroski und Altman, eine kritische Zeile unter
                // „Stabilitaet“ im Blatt stuft Gruen auf Gelb
                // Die Zeile steht immer da, auch ohne Abschluesse oder ohne Ampel (Zugang zum Blatt nie verlieren): Beneish und
                // Ertragsqualitaet im Blatt brauchen weder Piotroski noch Altman. Ist die Liste leer, sagen Zeile und Blatt es
                // mit demselben Hinweis (S.qsKeineDaten, im Blatt von der Qualitaetskarte).
                val sb = remember(j, p, quote?.marketCap, fx) { bilanzAmpelSeite(j, p, quote, fx) }
                run {
                    val jahr = j.lastOrNull()?.ende?.take(4).orEmpty()
                    AmpelZeile(
                        if (jahr.isBlank()) S.balance else Widerspruch081Texte.t("b.titel", jahr), sb?.ampel,
                        null, if (j.isEmpty()) S.qsKeineDaten else null,
                    ) { blatt = "bilanz" }
                }
            }
        }
        // Wachstum: Umsatz und Gewinn des letzten Geschaeftsjahrs in der Waehrung der Seite
        // Gewinn und Umsatz aus den Jahresabschluessen, wo das Diagramm der Quelle abweicht: Seite und Bericht nennen dieselbe Zahl
        val pj = remember(p, jahreSchnitt) { app.tryfolio.market.ProfilPlausibel.jahreAbgeglichen(p, jahreSchnitt) }
        val latest = pj.yearly.lastOrNull()
        val prev = pj.yearly.dropLast(1).lastOrNull()
        val umsatz = latest?.revenue?.takeIf { it > 0 } ?: p.revenue.takeIf { it > 0 }
        if (umsatz != null) {
            val fw = p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
            // Das Quartalswachstum nur ohne Geschaeftsjahr, sonst passte es nicht zur Beschriftung
            val uw = Bewertungsblick.veraenderung(Widerspruch.jahreswert(latest?.revenue), Widerspruch.jahreswert(prev?.revenue)) ?: p.revenueGrowth.takeIf { it != 0.0 && latest == null }
            // Ein fehlender Gewinn kommt als 0 an und ist keine Aussage: ohne Wert keine Zeile, keine Veraenderung, kein Grund
            val gewinn = Widerspruch.jahreswert(latest?.earnings)
            val gewinnVor = Widerspruch.jahreswert(prev?.earnings)
            val gw = Bewertungsblick.veraenderung(gewinn, gewinnVor)
            val verlustLage = Widerspruch.verlustLage(gewinn, gewinnVor)
            // Zwei klare Zeilen: Umsatz und Gewinn mit Betrag rechts und der Veraenderung als farbiges Dreieck mit Prozent
            val wechsel = Bewertungsblick.wechsel(gewinn, gewinnVor)
            // Sondersituation und Ausreisserjahr aus den Jahresabschluessen: kein rotes Kreuz allein wegen eines Einmaljahres, der
            // Grund jeder Ampel steht unter der Zeile, bei einem Ausreisser beide Lesarten des Wachstums
            val sonder = remember(jahreSchnitt) { jahreSchnitt?.let { Widerspruch.sondersituation(it) } }
            val lesarten = remember(jahreSchnitt) { jahreSchnitt?.let { Widerspruch.lesarten(it) } }
            val urteil = Widerspruch.urteil(uw, gw, gewinn, gewinnVor, sonder != null)
            val finUnter = finanzenUnter(
                null, urteil, uw, gw, lesarten, sonder, verlustLage = verlustLage,
            ) { seite.kompakt(it, fw) }
            val ausreisserSatz = finanzenAusreisser(urteil, lesarten, sonder) { seite.kompakt(it, fw) }
            FinanzenZeile(
                urteil?.ampel,
                seite.kompakt(umsatz, fw), uw,
                gewinn?.let { seite.kompakt(it, fw) }, gw, wechsel?.let { S.finWechsel(it.name) }, wechsel?.let { if (it == Bewertungsblick.Wechsel.VERLUST_ZU_GEWINN) 1.0 else -1.0 },
                // Der Zeitraum steht im Titel (Geschaeftsjahr und Vorjahr), nicht in einer eigenen Zeile darunter
                finUnter, latest?.label?.takeIf { it.isNotBlank() }?.let { Widerspruch081Texte.t("g.titelJahr", it.take(4)) } ?: Widerspruch081Texte.t("g.titel"),
                gewinnVerlust = gw?.let { g ->
                    when (verlustLage) {
                        Widerspruch.VerlustLage.KLEINER -> Runde7bTexte.t("a.verlust.kleiner", Fmt.pct(abs(g), 0))
                        Widerspruch.VerlustLage.GROESSER -> Runde7bTexte.t("a.verlust.groesser", Fmt.pct(abs(g), 0))
                        Widerspruch.VerlustLage.KEINE -> null
                    }
                },
            ) { onFinanzen(ausreisserSatz) }
        }
        // [0.78] Levermann-Punkte und Typ nach Lynch
        BewertungMethodenZeilen(state, symbol, name, quote, p, jahreSchnitt, schnitt, merker, oeffnen)
    }
    ActionLineWide(S.bwAlleKennzahlen, onClick = onAlle)
    if (aktie) NavRow(S.kvEinstieg, onClick = onVergleich)
    // Branche der Firma: die gewichtigsten Werte des Sektors, Unterbranchen, Fonds
    val sektor = profile?.sector.orEmpty()
    if (aktie && sektor.isNotBlank()) NavRow(app.tryfolio.i18n.Runde24Texte.t("br.zeile", S.sectorName(sektor)), onClick = { blatt = "branche" })

    when (blatt) {
        "bewertung" -> BewertungBlatt(state, symbol, name, quote, profile, seite) { blatt = null }
        "bilanz" -> BilanzBlatt(state, symbol, name, quote, profile) { blatt = null }
        "branche" -> BrancheBlatt(state, profile?.sector.orEmpty(), profile?.industry.orEmpty(), onRowClick) { blatt = null }
    }
}

// Einzelheiten zur Bewertung: was im Kurs steckt (mit waehlbaren Annahmen) und der faire Wert zum Selbstrechnen.
@Composable
internal fun BewertungBlatt(state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung, onDismiss: () -> Unit) {
    // Gewinnspitze: dasselbe KGV auf den Schnittgewinn wie in der Bewertungszeile der Seite, damit Zeile, Blatt und
    // Rechner dasselbe im Kurs steckende Wachstum nennen
    var jahre by remember(symbol) { mutableStateOf<List<Qualitaet.Jahr>?>(null) }
    LaunchedEffect(symbol) { if (jahre == null) jahre = runCatching { state.jahresabschluesse(symbol) }.getOrNull() }
    val schnitt = if (profile != null) rememberGewinnSchnitt(state, symbol, quote, profile, seite, jahre) else null
    val spitzenKgv = profile?.let { GewinnSchnitt.spitzenKgv(schnitt, app.tryfolio.engine.BullBear.zyklisch(it.sector, it.industry)) }
    DetailBlatt(S.bkBewertung, name, onDismiss) {
        BewertungBlattInhalt(state, symbol, quote, profile, spitzenKgv)
    }
}

// Inhalt des Bewertungsblatts in seiner endgueltigen Reihenfolge. Was sofort aus dem Profil steht (Was im Kurs steckt, faire Werte,
// Selbstrechner) kommt zuerst; die Karte „Bewertung gegen die eigene Geschichte“ laedt Kurse und Berichte aus dem Netz und steht
// deshalb ganz unten mit festem Platzhalter. So rueckt beim Laden nichts Sichtbares nach unten (frueher stand sie oben, blieb bis
// zur Antwort leer und schob dann alles weg).
@Composable
internal fun BewertungBlattInhalt(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, spitzenKgv: Double?) {
    ReverseDcfKarte(state, symbol, quote, profile, spitzenKgv)
    FairesKgvUndErtragswert(state, symbol, quote, profile)
    if ((profile?.eps ?: 0.0) > 0) {
        SectionHeader(S.bkFairSelbst)
        FairValueTool(state, symbol, profile, spitzenKgv)
    } else ToolNote(S.bkBewertungVerlust)
    BewertungSpanneKarte(state, symbol, quote, profile, platzhalter = true)
}

// Einzelheiten zur Bilanz: Piotroski-F-Score mit allen Pruefungen und Altman-Z-Score.
@Composable
internal fun BilanzBlatt(state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, onDismiss: () -> Unit) {
    DetailBlatt(S.balance, name, onDismiss) {
        QualitaetKarte(state, symbol, quote, profile)
        profile?.let { StabilitaetAbschnitt(it, state, symbol) }
    }
}

// Weitere Kennzahlen einer Aktie fuer das Blatt „Alle Kennzahlen“, in Gruppen. Dividendenwachstum und Veraenderung der
// Aktienzahl kommen aus Dividenden und Jahresabschluessen, die erst im Blatt geladen werden.
@Composable
internal fun mehrKennzahlen(
    state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, seite: SeitenWaehrung,
    // Zeilen der Seite, die vorn in „Bewertung“ und „Dividende“ gehoeren
    vorn: Pair<List<Pair<String, String>>, List<Pair<String, String>>>? = null,
): List<Pair<String, List<Pair<String, String>>>> {
    var dividendenWachstum by remember(symbol) { mutableStateOf<Double?>(null) }
    // Dividende der letzten zwoelf Monate aus den Zahlungen in Euro, dieselbe Zahl wie im Finanzblatt
    var dividendeZwoelf by remember(symbol) { mutableStateOf<Double?>(null) }
    // Kursaenderung zwoelf Monate aus den Tageskursen, dieselbe Rechnung wie bei den Levermann-Punkten
    var kurs12 by remember(symbol) { mutableStateOf<Double?>(null) }
    var aktienJahr by remember(symbol) { mutableStateOf<Double?>(null) }
    var abschluss by remember(symbol) { mutableStateOf<List<Qualitaet.Jahr>>(emptyList()) }
    LaunchedEffect(symbol) {
        // Die lange Reihe: das Wachstum braucht mindestens zwei volle Jahre
        val ev = runCatching { state.dividendenVerlauf(symbol) }.getOrDefault(emptyList())
        if (ev.isNotEmpty()) {
            val d = Analysis.dividends(ev)
            dividendenWachstum = d.growth
            dividendeZwoelf = d.trailing.takeIf { it > 0 }
        }
        kurs12 = runCatching { app.tryfolio.engine.Levermann.kursGegen(state.zahlenKerzen(symbol), 12) }.getOrNull()
        val j = runCatching { state.jahresabschluesse(symbol) }.getOrDefault(emptyList())
        abschluss = j
        val a = j.lastOrNull()?.aktien
        val b = j.dropLast(1).lastOrNull()?.aktien
        aktienJahr = Bewertungsblick.veraenderung(a, b)
    }
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    val m = p.mehr
    val fw = p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    val hw = quote?.nativeCurrency.orEmpty()
    fun mal(v: Double) = "${Fmt.num(v, 1)}×"
    fun pct(v: Double) = Fmt.pct(v, 1)
    // Boersenwert in der Berichtswaehrung fuer die Free-Cashflow-Rendite
    val boersenwert = p.marketCap.takeIf { it > 0 }?.let { mc -> seite.nach(fw).umrechnen(mc, ExchangeRates.hauptwaehrung(hw)).takeIf { it.second == fw }?.first }
    val kap = remember(abschluss, p, quote?.marketCap, fx) { kapitalAus(abschluss, p, quote, fx, state.sbcModus()) }
    val zauber = remember(abschluss, p, quote?.marketCap, fx) { zauberformelAus(abschluss, p, quote, fx) }
    val schnitt = rememberGewinnSchnitt(state, symbol, quote, p, seite, abschluss)
    // [0.81] Ein Wert fuer den freien Cashflow in der Zeile und in der Rendite: die letzten zwoelf Monate aus den Abschluessen, sonst Yahoos Wert
    // aus financialData (vorher stand in der Zeile der eine, in der Rendite der andere, mit 85 Mio. neben 5,3 % Rendite)
    // Bei Banken und Versicherern sagt der freie Cashflow nichts (Einlagen und Kredite laufen durch den operativen Cashflow): ohne Zeile (Runde 8b, 987)
    val fcfWert = if (Qualitaet.ausgenommen(p.sector, p.industry)) null else abschluss.lastOrNull()?.freierCashflowLaufend ?: p.freeCashflow.takeIf { it != 0.0 }
    val bewertung = listOfNotNull(
        schnitt?.let { S.kgvSchnitt to "${Fmt.num(it.kgv)}×" },
        p.priceToSales.takeIf { it > 0 }?.let { S.bkKuv to mal(it) },
        p.priceToBook.takeIf { it > 0 }?.let { S.priceToBook to mal(it) },
        p.evToEbitda.takeIf { it > 0 }?.let { KennzahlHinweise.unterSetzen(S.bkEvEbitda, mal(it), app.tryfolio.i18n.Bewertung086Texte.t("kz.evEbitda.hint")); S.bkEvEbitda to mal(it) },
        kap?.kursCashflow?.let { S.bkKursCashflow to mal(it) },
        m.peg.takeIf { it > 0 }?.let { S.bkPeg to Fmt.num(it, 2) },
        // Freier Cashflow der letzten zwoelf Monate aus den Abschluessen, sonst Yahoos Wert aus financialData
        fcfWert?.let { fcf ->
            if (boersenwert != null && boersenwert > 0) S.bkFcfRendite to Fmt.signedPct(fcf / boersenwert * 100, 1) else null
        },
        kap?.ownerRendite?.let { S.bkOwnerEarnings to Fmt.signedPct(it, 1) },
    )
    // Marge, EBITDA-Marge und Aktienzahl der Quelle nur, wenn sie zu den Abschluessen und zum Boersenwert passen
    val letzterAbschluss = abschluss.lastOrNull()
    fun margeBrauchbar(v: Double, betrag: Double?) = Runde18.margeOk(v, betrag, letzterAbschluss?.umsatz)
    val ebitdaBetrag = m.ebitdaMarge.takeIf { it != 0.0 }?.let { mm -> letzterAbschluss?.umsatz?.let { u -> u * mm / 100.0 } }
    val rentabel = listOfNotNull(
        p.returnOnEquity.takeIf { it != 0.0 }?.let { S.returnOnEquity to pct(it) },
        m.gesamtkapitalRendite.takeIf { it != 0.0 }?.let { S.bkGesamtkapitalRendite to pct(it) },
        kap?.roic?.let { S.bkRoic to pct(it) },
        zauber?.let { S.bkZauberGewinn to pct(it.first) },
        zauber?.let { S.bkZauberKapital to pct(it.second) },
        // [0.90] Banken und Versicherer: Bruttomarge und Liquiditaetsgrad der Quelle sagen bei ihnen nichts (Allianz: Liquiditaetsgrad 173), die Zeilen entfallen
        p.grossMargin.takeIf { it != 0.0 && !Qualitaet.ausgenommen(p.sector, p.industry) && margeBrauchbar(it, letzterAbschluss?.bruttogewinn) }?.let { S.grossMargin to pct(it) },
        p.operatingMargin.takeIf { it != 0.0 && margeBrauchbar(it, letzterAbschluss?.ebit) }?.let { S.operatingMargin to pct(it) },
        m.ebitdaMarge.takeIf { it != 0.0 && !app.tryfolio.engine.Runde20.ebitdaFalsch(ebitdaBetrag ?: 0.0, letzterAbschluss?.umsatz, p.grossMargin, letzterAbschluss?.bruttogewinn) }?.let { S.bkEbitdaMarge to pct(it) },
        // [0.90] Passt die Marge der Quelle nicht zum Abschluss (Nestle: Quelle 8,4 %, Abschluss anders), steht die Marge des letzten Abschlusses da statt keiner Zeile
        (p.profitMargin.takeIf { it != 0.0 && margeBrauchbar(it, letzterAbschluss?.nettogewinn) }
            ?: letzterAbschluss?.let { j -> j.nettogewinn?.takeIf { it.isFinite() }?.let { n -> j.umsatz?.takeIf { it > 0.0 && it.isFinite() }?.let { u -> n / u * 100.0 } } }
                ?.takeIf { it.isFinite() && it != 0.0 && kotlin.math.abs(it) < 100.0 })?.let { S.profitMargin to pct(it) },
    )
    val kraft = listOfNotNull(
        p.debtToEquity.takeIf { it > 0 }?.let { S.bkVerschuldung to Fmt.num(it, 2) },
        kap?.zinsdeckung?.let { S.bkZinsdeckung to mal(it) },
        m.liquiditaet1.takeIf { it > 0 && !Qualitaet.ausgenommen(p.sector, p.industry) }?.let { S.bkLiquiditaet to Fmt.num(it, 2) },
        // [0.90] Banken und Versicherer: Liquide Mittel und Schulden der Quelle sind Bilanzsummen (Deutsche Bank 706 und 603 Mrd.), die Zeilen entfallen
        p.totalCash.takeIf { it > 0 && !Qualitaet.ausgenommen(p.sector, p.industry) }?.let { S.totalCash to seite.kompakt(it, fw) },
        p.totalDebt.takeIf { it > 0 && !Qualitaet.ausgenommen(p.sector, p.industry) }?.let { S.totalDebt to seite.kompakt(it, fw) },
        fcfWert?.let { app.tryfolio.i18n.Finanz084Texte.t("fcf.zwoelf") to seite.kompakt(it, fw) },
    )
    // Eine Aktie ohne laufende Dividende zeigt keine Werte aus alter Zeit (Schnitt von fuenf Jahren, Wachstum): sie stuenden
    // neben dem Strich bei der Dividendenrendite als Widerspruch
    val zahltDividende = Dividendenlage.zahlt(p.dividendYield, p.dividendRate)
    val dividende = listOfNotNull(
        dividendeZwoelf?.let { S.dividendPerShare to seite.betrag(it, "EUR") }
            ?: p.dividendRate.takeIf { it > 0 }?.let { S.dividendPerShare to seite.betrag(it, hw) },
        p.payoutRatio.takeIf { it > 0 }?.let { S.payoutRatio to pct(it) },
        m.dividendeFuenfJahre.takeIf { it > 0 && zahltDividende }?.let { S.bkDividendeFuenf to Fmt.pct(it, 2) },
        dividendenWachstum?.takeIf { zahltDividende }?.let { S.bkDividendenWachstum to Fmt.signedPct(it, 1) },
    )
    // Prüfung der Aktienzahl gegen Börsenwert durch Kurs. Ohne Kurs der Seite (noch nicht geladen) galt die Zahl ungeprüft als brauchbar
    // und stand falsch da (Novo Nordisk: nur B-Aktien); dann zählen Börsenwert und Kurs des Profils, beide in der Handelswährung.
    val kursDa = quote != null && quote.marketCap > 0 && quote.price > 0
    val bwPruefung = if (kursDa) quote?.marketCap else p.marketCap.takeIf { it > 0 }
    val kursPruefung = if (kursDa) quote?.price else p.currentPrice.takeIf { it > 0 }
    val aktionaere = listOfNotNull(
        m.leerQuote.takeIf { it > 0 }?.let { S.bkLeerQuote to Fmt.pct(it, 2) },
        m.leerTage.takeIf { it > 0 }?.let { KennzahlHinweise.unterSetzen(S.bkLeerTage, Fmt.num(it, 1), app.tryfolio.i18n.Bewertung086Texte.t("kz.leerTage.hint")); S.bkLeerTage to Fmt.num(it, 1) },
        m.insider.takeIf { it > 0 }?.let { S.bkInsider to Fmt.pct(it, 1) },
        m.institutionen.takeIf { it > 0 }?.let { S.bkInstitutionen to Fmt.pct(it, 1) },
        // Mit Hinweis steht die Zahl auch dann da, wenn sie unter Boersenwert durch Kurs liegt: sie zaehlt dort nur eine Gattung
        m.aktien.takeIf { it > 0 && (m.aktienNurGattung || Runde18.aktienOk(it, bwPruefung, kursPruefung)) }?.let {
            val wert = Fmt.compact(it)
            if (m.aktienNurGattung) KennzahlHinweise.unterSetzen(S.bkAktien, wert, app.tryfolio.i18n.Runde18Texte.t("aktienGattung"))
            S.bkAktien to wert
        },
        aktienJahr?.let { S.bkAktienVeraenderung to Fmt.signedPct(it, 1) },
    )
    val erwartung = listOfNotNull(
        if (p.targetLow > 0 && p.targetHigh > 0) S.bkZielSpanne to S.bkVonBis(seite.preis(p.targetLow, hw), seite.preis(p.targetHigh, hw)) else null,
        m.kurszielMedian.takeIf { it > 0 }?.let { S.bkZielMedian to seite.preis(it, hw) },
        m.gewinnErwartet.takeIf { it != 0.0 }?.let { S.bkGewinnErwartet to seite.preis(it, fw) },
        m.gewinnWachstumJahr.takeIf { it != 0.0 }?.let { S.bkGewinnWachstumJahr to Fmt.signedPct(it, 1) },
        m.gewinnWachstumFolgejahr.takeIf { it != 0.0 }?.let { S.bkGewinnWachstumFolge to Fmt.signedPct(it, 1) },
        m.umsatzWachstumFolgejahr.takeIf { it != 0.0 }?.let { S.bkUmsatzWachstumFolge to Fmt.signedPct(it, 1) },
        p.earningsDate.takeIf { it > System.currentTimeMillis() - 86_400_000L }?.let { S.bkNaechsteZahlen to Fmt.date(it) },
        (kurs12 ?: m.jahresVeraenderung.takeIf { it != 0.0 })?.let { S.bkJahresVeraenderung to Fmt.signedPct(it, 1) },
    )
    return listOf("BEWERTUNG" to vorn?.first.orEmpty() + bewertung, "RENTABILITAET" to rentabel, "FINANZKRAFT" to kraft,
        "DIVIDENDE" to vorn?.second.orEmpty() + dividende,
        "AKTIONAERE" to aktionaere, "ERWARTUNG" to erwartung).filter { it.second.isNotEmpty() }
}
