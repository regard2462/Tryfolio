package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.BullBearLuecken
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.engine.ReverseDcf
import app.tryfolio.engine.Stabilitaet
import app.tryfolio.engine.VerwaesserungText
import app.tryfolio.engine.Widerspruch
import app.tryfolio.kapitalverwendung
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider
import app.tryfolio.market.VerwaesserungAbruf
import app.tryfolio.plattform.SichereDatei
import app.tryfolio.market.ProfilPlausibel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0912, IDEEN-088 23 bis 27] Eingaben fuer die neuen Bear-Punkte der Waage. Die Ampeln kommen aus denselben Funktionen wie die Zeilen
// Bewertung und Bilanz der Wertpapierseite (bewertungAmpelSeite, bilanzAmpelSeite), damit Zeile und Punkt nie auseinanderlaufen.

// Ampel der Zeile Bewertung (Nicht-Banken) und das im Kurs steckende Wachstum, mit dem sie rechnet: bei einer Gewinnspitze mit dem Schnittgewinn,
// ein gruenes Urteil bei Gewinnspitze wird gelb.
internal fun bewertungAmpelSeite(lage: Bewertungslage, p: MarketApi.Profile, schnitt: GewinnSchnitt.Ergebnis?): Pair<Ampel, ReverseDcf.Ergebnis> {
    val spitze = GewinnSchnitt.spitzenKgv(schnitt, BullBear.zyklisch(p.sector, p.industry)) != null
    val (e, istSchnitt) = noetigWachstum(lage, p, schnitt)
    val ampel = if (istSchnitt) Bewertungsblick.bewertung(e.wachstum, lage.bisher, lage.erwartet).ampel
        else lage.bewertung.ampel.let { if (spitze && it == Ampel.GRUEN) Ampel.GELB else it }
    return ampel to e
}

// Ampel der Zeile Bilanz (Nicht-Banken) mit ihren Treibern; null ohne Piotroski und Altman
internal class SeitenBilanz(val ampel: Ampel, val treiber: List<Widerspruch.Treiber>)

internal fun bilanzAmpelSeite(j: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): SeitenBilanz? {
    val (f, z) = qualitaetAus(j, p, quote, fx)
    val b = Bewertungsblick.bilanz(f, z) ?: return null
    // Eine kritische Zeile unter "Stabilitaet" im Blatt stuft die Ampel der Seite auf Gelb
    val stab = Stabilitaet.berechne(p.totalDebt, p.totalCash, p.equity, j.lastOrNull()?.freierCashflowLaufend ?: p.freeCashflow, p.ebitda)
    val kritisch = Stabilitaet.kritisch(stab)
    val ampel = Stabilitaet.seitenAmpel(b.ampel, stab)
    val bl = Widerspruch.bilanzLage(f, z, kritisch != null)
    return SeitenBilanz(bl?.ampel ?: ampel, bl?.treiber.orEmpty())
}

internal fun bilanzGruendeMaske(t: List<Widerspruch.Treiber>): Int = t.fold(0) { m, x ->
    m or when (x) {
        Widerspruch.Treiber.PIOTROSKI_MITTEL -> BullBearLuecken.G_PIOTROSKI_MITTEL
        Widerspruch.Treiber.PIOTROSKI_SCHWACH -> BullBearLuecken.G_PIOTROSKI_SCHWACH
        Widerspruch.Treiber.ALTMAN_GRAU -> BullBearLuecken.G_ALTMAN_GRAU
        Widerspruch.Treiber.ALTMAN_GEFAEHRDET -> BullBearLuecken.G_ALTMAN_GEFAEHRDET
        Widerspruch.Treiber.SCHULDEN_KRITISCH -> BullBearLuecken.G_SCHULDEN
        else -> 0
    }
}

// Bewertung als Eingabe des Punkts: nur bei roter Ampel; null bei Banken (eigene Bewertung), ohne KGV oder ohne die Angaben der abgeschalteten
// Hauptquelle (dann gibt die Zeile kein Urteil)
internal fun bewertungEingabe(p: MarketApi.Profile, quote: Quote?, branche: Double?, schnitt: GewinnSchnitt.Ergebnis?, hauptquelleAus: Boolean): BullBearLuecken.Bewertung? {
    if (Bewertungsblick.bilanzgeschaeft(p.industry)) return null
    val lage = bewertungslage(p, quote, branche) ?: return null
    if (hauptquelleAus && (lage.erwartet == null || lage.bisher == null)) return null
    val (ampel, e) = bewertungAmpelSeite(lage, p, schnitt)
    if (ampel != Ampel.ROT) return null
    val vergleich = lage.bisher ?: lage.erwartet
    return BullBearLuecken.Bewertung(e.wachstum, e.ausserhalb && e.wachstum > 0.0, vergleich, lage.bisher != null)
}

// Bilanz als Eingabe des Punkts: Banken und Versicherer nach Kapitalrendite und Eigenkapitalquote, die uebrigen nach Piotroski, Altman
// und Schulden wie die Zeile; Finanzwerte ohne beides haben keine Bilanzzeile
internal fun bilanzEingabe(j: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): BullBearLuecken.Bilanz? {
    if (Bewertungsblick.bilanzgeschaeft(p.industry)) {
        val letztes = j.lastOrNull()
        val bb = Bewertungsblick.bankBilanz(p.mehr.gesamtkapitalRendite, Bewertungsblick.ekQuote(letztes?.bilanzsumme, letztes?.verbindlichkeiten)) ?: return null
        return if (bb.ampel == Ampel.GRUEN) null else BullBearLuecken.Bilanz(bb.ampel == Ampel.ROT, BullBearLuecken.G_BANK)
    }
    if (Qualitaet.ausgenommen(p.sector, p.industry)) return null
    val b = bilanzAmpelSeite(j, p, quote, fx) ?: return null
    return if (b.ampel == Ampel.GRUEN) null else BullBearLuecken.Bilanz(b.ampel == Ampel.ROT, bilanzGruendeMaske(b.treiber))
}

// Was aus der Tagesreihe folgt: Schwankung und Trend (null ohne genug Kurse)
internal class LueckenKurs(val vola: Double?, val trend: BullBearLuecken.Trend?)

internal fun lueckenKurs(kerzen: List<Candle>): LueckenKurs {
    if (kerzen.size < 30) return LueckenKurs(null, null)
    val r = IndikatorReihen.aus(kerzen)
    val abstand200 = r.deutungen.firstOrNull { it.art == "sma200" }?.wert
    return LueckenKurs(BullBearLuecken.vola(kerzen), BullBearLuecken.trend(abstand200, r.gesamt?.wort))
}

// Eingabe der Punkte 23 bis 27 fuer die Waage der Wertpapierseite. Die Tagesreihe wird eigens geholt (die Seite laedt sie sonst erst beim
// Aufklappen der Indikatoren), im Hintergrund gerechnet und im Merker der Seite gehalten. Das Branchen-KGV teilt sich der Lader mit der Zeile
// Bewertung ueber dieselben Merker-Schluessel.
@Composable
internal fun rememberLueckenEingabe(
    state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, aktie: Boolean, abschluesse: List<Qualitaet.Jahr>?,
    seite: SeitenWaehrung, fx: Map<String, Double>, merker: SeitenMerker, vertraege: VerwaesserungText.Vertraege? = null,
): BullBearLuecken.Eingabe? {
    var kurs by gemerkt<LueckenKurs?>(merker, "chancen/lueckenKurs") { null }
    LaunchedEffect(symbol, aktie) {
        if (!aktie || kurs != null) return@LaunchedEffect
        val kerzen = runCatching { state.dailyCloses(symbol) }.getOrDefault(emptyList())
        kurs = withContext(Dispatchers.Default) { runCatching { lueckenKurs(kerzen) }.getOrDefault(LueckenKurs(null, null)) }
    }
    val branche = merker.zustand<Double?>("kz/branche") { null }
    val brancheGeholt = merker.zustand("kz/brancheGeholt") { false }
    val hatProfil = profile != null
    LaunchedEffect(symbol, aktie, hatProfil) {
        if (!aktie || !hatProfil || brancheGeholt.value) return@LaunchedEffect
        branche.value = runCatching { branchenKgv(state, symbol) }.getOrNull()
        brancheGeholt.value = true
    }
    val schnitt = if (aktie && profile != null) rememberGewinnSchnitt(state, symbol, quote, profile, seite, abschluesse) else null
    val geholt = brancheGeholt.value
    val kgv = branche.value
    return remember(aktie, profile, quote?.peRatio, quote?.marketCap, quote?.nativeCurrency, abschluesse, fx, kgv, geholt, schnitt, kurs, vertraege) {
        val p = profile
        if (!aktie || p == null) return@remember null
        val k = kurs
        val bewertung = if (geholt) runCatching { bewertungEingabe(p, quote, kgv, schnitt, Quellenwahl.hauptquelleAus()) }.getOrNull() else null
        val bilanz = abschluesse?.takeIf { it.isNotEmpty() }?.let { runCatching { bilanzEingabe(it, p, quote, fx) }.getOrNull() }
        val jahre = ProfilPlausibel.jahreAbgeglichen(p, abschluesse).yearly.map { it.revenue to it.earnings }
        BullBearLuecken.Eingabe(vola = k?.vola, bewertung = bewertung, bilanz = bilanz, trend = k?.trend, marge = BullBearLuecken.marge(jahre), vertraege = vertraege)
    }
}

// [0912, Punkt 1] Vertraege, die neue Aktien nach sich ziehen koennen: ATM-Programm, variabler Wandlungspreis, Antrag auf mehr genehmigte Aktien
// (Text der Meldungen und Berichte bei der SEC) und genehmigte gegen ausgegebene Aktien (companyfacts). Nur US-Aktien mit Kontaktadresse bei der SEC
// und erst, wenn die 8-K-Liste der Firma da ist (wie die Kapitalmeldungen der Waage). Die companyfacts (rund 4 MB) holt nur eine Firma unter 2 Mrd. Euro
// Boersenwert oder mit Fund im Text; bei grossen Firmen kostet der Punkt nur die gelesenen Dokumente.
@Composable
internal fun rememberVertraege(
    state: AppState, symbol: String, aktie: Boolean, usWert: Boolean, quote: Quote?, achtkStand: Int?, merker: SeitenMerker,
    // [0.90] wird true, sobald der Abruf (8-K, Verwaesserung, Kapital) durch ist oder entfaellt; die Waage wartet darauf (hoechstens INSIDER_FRIST_MS), damit sie nicht springt
    fertig: androidx.compose.runtime.MutableState<Boolean>? = null,
): VerwaesserungText.Vertraege? {
    var v by gemerkt<VerwaesserungText.Vertraege?>(merker, "chancen/vertraege") { null }
    val kontakt by state.settingsFlow.collectAsStateWithLifecycle()
    val marktwertEur = quote?.marketCap ?: 0.0
    LaunchedEffect(symbol, aktie, usWert, achtkStand, kontakt.secKontakt) {
        // Nur bei regulaerem Ende (auch frueher Rueckkehr): ein Abbruch durch neuen Schluessel (der 8-K-Abruf aendert achtkStand) zaehlt nicht
        vertraegeLaden(state, symbol, aktie, usWert, marktwertEur, kontakt.secKontakt) { v = it }
        fertig?.value = true
    }
    return v
}

private suspend fun vertraegeLaden(
    state: AppState, symbol: String, aktie: Boolean, usWert: Boolean, marktwertEur: Double, secKontakt: String, setze: (VerwaesserungText.Vertraege?) -> Unit,
) {
    run {
        if (!aktie || !usWert) return
        val kennung = SecInsider.kennung(secKontakt) ?: return
        // 8-K-Liste wie Ereignisspur und Karte „Hintergrund“ (gemeinsamer Speicher, kein zusaetzlicher Abruf, wenn schon geladen)
        val achtK = AchtKAbruf.gemerkt(symbol) ?: withContext(Dispatchers.IO) {
            val cik = state.sec.value?.geschaefte?.firstOrNull { it.k.equals(symbol, true) }?.c?.ifBlank { null }
            val datei8k = runCatching { SichereDatei(java.io.File(state.store.ordner, "achtk_gelesen.json")) }.getOrNull()
            runCatching { AchtKAbruf.laden(symbol, kennung, cik, java.time.LocalDate.now(java.time.ZoneOffset.UTC), datei8k) }.getOrNull()
        } ?: return
        val datei = runCatching { SichereDatei(java.io.File(state.store.ordner, "verwaesserung_gelesen.json")) }.getOrNull()
        val gelesen = withContext(Dispatchers.IO) { runCatching { VerwaesserungAbruf.laden(symbol, kennung, achtK.cik, achtK.kandidaten, datei) }.getOrNull() }
        val fund = gelesen != null && (gelesen.atm != null || gelesen.wandel || gelesen.erhoehung)
        if (fund || (marktwertEur in 1.0..2.0e9)) runCatching { state.kapitalverwendung(symbol) }
        val genehmigt = VerwaesserungAbruf.genehmigtGemerkt(achtK.cik)
        setze(VerwaesserungText.vertraege(gelesen?.atm, gelesen?.wandel == true, genehmigt, gelesen?.erhoehung == true))
    }
}
