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
import app.tryfolio.capitalAllocation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider
import app.tryfolio.market.VerwaesserungAbruf
import app.tryfolio.plattform.SichereDatei
import app.tryfolio.market.ProfilPlausibel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// [0912, IDEEN-088 23 to 27] Inputs for the new bear points of the balance. The traffic lights come from the same functions as the rows
// Bewertung and Bilanz of the security page (valuationSignalForPage, balanceSignalForPage) so that row and point never diverge.

// Traffic light of the valuation row (non-banks) and the priced-in growth it calculates with: at an earnings peak with the average earnings,
// a green verdict at an earnings peak becomes yellow.
internal fun valuationSignalForPage(lage: Bewertungslage, p: MarketApi.Profile, schnitt: GewinnSchnitt.Ergebnis?): Pair<Ampel, ReverseDcf.Ergebnis> {
    val spitze = GewinnSchnitt.peakEarningsPe(schnitt, BullBear.isCyclical(p.sector, p.industry)) != null
    val (e, istSchnitt) = requiredGrowthFor(lage, p, schnitt)
    val ampel = if (istSchnitt) Bewertungsblick.valuationOf(e.wachstum, lage.bisher, lage.erwartet).ampel
        else lage.bewertung.ampel.let { if (spitze && it == Ampel.GRUEN) Ampel.GELB else it }
    return ampel to e
}

// Traffic light of the balance sheet row (non-banks) with its drivers; null without Piotroski and Altman
internal class SeitenBilanz(val ampel: Ampel, val treiber: List<Widerspruch.Treiber>)

internal fun balanceSignalForPage(j: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): SeitenBilanz? {
    val (f, z) = qualityFrom(j, p, quote, fx)
    val b = Bewertungsblick.balanceOf(f, z) ?: return null
    // A critical row under "Stabilitaet" in the sheet downgrades the page's traffic light to yellow
    val stab = Stabilitaet.computeFrom(p.totalDebt, p.totalCash, p.equity, j.lastOrNull()?.freierCashflowLaufend ?: p.freeCashflow, p.ebitda)
    val kritisch = Stabilitaet.criticalRow(stab)
    val ampel = Stabilitaet.sectionLight(b.ampel, stab)
    val bl = Widerspruch.balanceSituation(f, z, kritisch != null)
    return SeitenBilanz(bl?.ampel ?: ampel, bl?.treiber.orEmpty())
}

internal fun balanceReasonMask(t: List<Widerspruch.Treiber>): Int = t.fold(0) { m, x ->
    m or when (x) {
        Widerspruch.Treiber.PIOTROSKI_MITTEL -> BullBearLuecken.G_PIOTROSKI_MITTEL
        Widerspruch.Treiber.PIOTROSKI_SCHWACH -> BullBearLuecken.G_PIOTROSKI_SCHWACH
        Widerspruch.Treiber.ALTMAN_GRAU -> BullBearLuecken.G_ALTMAN_GRAU
        Widerspruch.Treiber.ALTMAN_GEFAEHRDET -> BullBearLuecken.G_ALTMAN_GEFAEHRDET
        Widerspruch.Treiber.SCHULDEN_KRITISCH -> BullBearLuecken.G_SCHULDEN
        else -> 0
    }
}

// Valuation as input of the point: only with a red light; null for banks (own valuation), without P/E or without the data of the switched-off
// main source (then the row gives no verdict)
internal fun valuationInput(p: MarketApi.Profile, quote: Quote?, branche: Double?, schnitt: GewinnSchnitt.Ergebnis?, hauptquelleAus: Boolean): BullBearLuecken.Bewertung? {
    if (Bewertungsblick.isBalanceSheetBusiness(p.industry)) return null
    val lage = assessValuation(p, quote, branche) ?: return null
    if (hauptquelleAus && (lage.erwartet == null || lage.bisher == null)) return null
    val (ampel, e) = valuationSignalForPage(lage, p, schnitt)
    if (ampel != Ampel.ROT) return null
    val vergleich = lage.bisher ?: lage.erwartet
    return BullBearLuecken.Bewertung(e.wachstum, e.ausserhalb && e.wachstum > 0.0, vergleich, lage.bisher != null)
}

// Balance sheet as input of the point: banks and insurers by return on capital and equity ratio, the rest by Piotroski, Altman
// and debt like the row; financials without either have no balance sheet row
internal fun balanceSheetInput(j: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): BullBearLuecken.Bilanz? {
    if (Bewertungsblick.isBalanceSheetBusiness(p.industry)) {
        val letztes = j.lastOrNull()
        val bb = Bewertungsblick.bankBalanceSheet(p.mehr.gesamtkapitalRendite, Bewertungsblick.equityRatio(letztes?.bilanzsumme, letztes?.verbindlichkeiten)) ?: return null
        return if (bb.ampel == Ampel.GRUEN) null else BullBearLuecken.Bilanz(bb.ampel == Ampel.ROT, BullBearLuecken.G_BANK)
    }
    if (Qualitaet.isExcludedByTemplate(p.sector, p.industry)) return null
    val b = balanceSignalForPage(j, p, quote, fx) ?: return null
    return if (b.ampel == Ampel.GRUEN) null else BullBearLuecken.Bilanz(b.ampel == Ampel.ROT, balanceReasonMask(b.treiber))
}

// What follows from the daily series: volatility and trend (null without enough prices)
internal class LueckenKurs(val vola: Double?, val trend: BullBearLuecken.Trend?)

internal fun gapPriceData(kerzen: List<Candle>): LueckenKurs {
    if (kerzen.size < 30) return LueckenKurs(null, null)
    val r = IndikatorReihen.aus(kerzen)
    val abstand200 = r.deutungen.firstOrNull { it.art == "sma200" }?.wert
    return LueckenKurs(BullBearLuecken.volaPercent(kerzen), BullBearLuecken.trend(abstand200, r.gesamt?.wort))
}

// Input of points 23 to 27 for the security page's balance. The daily series is fetched specially (the page otherwise only loads it when
// expanding the indicators), calculated in the background and kept in the page memo. The loader shares the industry P/E with the row
// Bewertung via the same memo keys.
@Composable
internal fun rememberGapInput(
    state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, aktie: Boolean, abschluesse: List<Qualitaet.Jahr>?,
    seite: SeitenWaehrung, fx: Map<String, Double>, merker: SeitenMerker, vertraege: VerwaesserungText.Vertraege? = null,
): BullBearLuecken.Eingabe? {
    var kurs by remembered<LueckenKurs?>(merker, "chancen/lueckenKurs") { null }
    LaunchedEffect(symbol, aktie) {
        if (!aktie || kurs != null) return@LaunchedEffect
        val kerzen = runCatching { state.dailyCloses(symbol) }.getOrDefault(emptyList())
        kurs = withContext(Dispatchers.Default) { runCatching { gapPriceData(kerzen) }.getOrDefault(LueckenKurs(null, null)) }
    }
    val branche = merker.zustand<Double?>("kz/branche") { null }
    val brancheGeholt = merker.zustand("kz/brancheGeholt") { false }
    val hatProfil = profile != null
    LaunchedEffect(symbol, aktie, hatProfil) {
        if (!aktie || !hatProfil || brancheGeholt.value) return@LaunchedEffect
        branche.value = runCatching { sectorPe(state, symbol) }.getOrNull()
        brancheGeholt.value = true
    }
    val schnitt = if (aktie && profile != null) rememberAverageEarnings(state, symbol, quote, profile, seite, abschluesse) else null
    val geholt = brancheGeholt.value
    val kgv = branche.value
    return remember(aktie, profile, quote?.peRatio, quote?.marketCap, quote?.nativeCurrency, abschluesse, fx, kgv, geholt, schnitt, kurs, vertraege) {
        val p = profile
        if (!aktie || p == null) return@remember null
        val k = kurs
        val bewertung = if (geholt) runCatching { valuationInput(p, quote, kgv, schnitt, Quellenwahl.isMainSourceOff()) }.getOrNull() else null
        val bilanz = abschluesse?.takeIf { it.isNotEmpty() }?.let { runCatching { balanceSheetInput(it, p, quote, fx) }.getOrNull() }
        val jahre = ProfilPlausibel.reconcileFiscalYears(p, abschluesse).yearly.map { it.revenue to it.earnings }
        BullBearLuecken.Eingabe(vola = k?.vola, bewertung = bewertung, bilanz = bilanz, trend = k?.trend, marge = BullBearLuecken.marginOf(jahre), vertraege = vertraege)
    }
}

// [0912, point 1] Contracts that can entail new shares: ATM program, variable conversion price, request for more authorized shares (text of
// the filings and reports at the SEC) and authorized versus issued shares (companyfacts). Only US stocks with a contact address at the SEC
// and only once the company's 8-K list is there (like the capital filings of the balance). The companyfacts (around 4 MB) are fetched only
// for a company under 2 Mrd. euros market capitalization or with a finding in the text; for large companies the point costs only the
// documents read.
@Composable
internal fun rememberContracts(
    state: AppState, symbol: String, aktie: Boolean, usWert: Boolean, quote: Quote?, achtkStand: Int?, merker: SeitenMerker,
    // [0.90] becomes true as soon as the fetch (8-K, dilution, capital) is done or not needed; the balance waits for it (at most INSIDER_FRIST_MS) so that it does not jump
    fertig: androidx.compose.runtime.MutableState<Boolean>? = null,
): VerwaesserungText.Vertraege? {
    var v by remembered<VerwaesserungText.Vertraege?>(merker, "chancen/vertraege") { null }
    val kontakt by state.settingsFlow.collectAsStateWithLifecycle()
    val marktwertEur = quote?.marketCap ?: 0.0
    LaunchedEffect(symbol, aktie, usWert, achtkStand, kontakt.secKontakt) {
        // Only on regular completion (also early return): an abort through a new key (the 8-K fetch changes achtkStand) does not count
        loadContracts(state, symbol, aktie, usWert, marktwertEur, kontakt.secKontakt) { v = it }
        fertig?.value = true
    }
    return v
}

private suspend fun loadContracts(
    state: AppState, symbol: String, aktie: Boolean, usWert: Boolean, marktwertEur: Double, secKontakt: String, setze: (VerwaesserungText.Vertraege?) -> Unit,
) {
    run {
        if (!aktie || !usWert) return
        val kennung = SecInsider.identifierOf(secKontakt) ?: return
        // 8-K list like the event track and card „Hintergrund“ (common storage, no additional fetch if already loaded)
        val achtK = AchtKAbruf.remembered(symbol) ?: withContext(Dispatchers.IO) {
            val cik = state.sec.value?.geschaefte?.firstOrNull { it.k.equals(symbol, true) }?.c?.ifBlank { null }
            val datei8k = runCatching { SichereDatei(java.io.File(state.store.ordner, "achtk_gelesen.json")) }.getOrNull()
            runCatching { AchtKAbruf.loadFrom(symbol, kennung, cik, java.time.LocalDate.now(java.time.ZoneOffset.UTC), datei8k) }.getOrNull()
        } ?: return
        val datei = runCatching { SichereDatei(java.io.File(state.store.ordner, "verwaesserung_gelesen.json")) }.getOrNull()
        val gelesen = withContext(Dispatchers.IO) { runCatching { VerwaesserungAbruf.loadFrom(symbol, kennung, achtK.cik, achtK.kandidaten, datei) }.getOrNull() }
        val fund = gelesen != null && (gelesen.atm != null || gelesen.wandel || gelesen.erhoehung)
        if (fund || (marktwertEur in 1.0..2.0e9)) runCatching { state.capitalAllocation(symbol) }
        val genehmigt = VerwaesserungAbruf.cachedAuthorizedShares(achtK.cik)
        setze(VerwaesserungText.contractMap(gelesen?.atm, gelesen?.wandel == true, genehmigt, gelesen?.erhoehung == true))
    }
}
