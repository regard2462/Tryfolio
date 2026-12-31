package app.tryfolio.ui

import kotlinx.coroutines.async
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.Aktienkennzahlen
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.Ertragswert
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.FairesKgv
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Levermann
import app.tryfolio.engine.LynchTyp
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Zahlenreaktion
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.marketPowerFor
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

// Valuation methods per stock (0.78): Levermann score and Lynch type as rows in the section „Bewertung und
// Kennzahlen“, fair P/E and earnings power value without growth in the valuation sheet. The calculations are in engine/
// (Levermann, LynchTyp, FairesKgv, Ertragswert), here only the gathering of the data and the display.

private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

// What the Levermann score needs from the daily prices.
internal class LevermannKurse(val kurs6: Double?, val kurs12: Double?, val umkehr: List<Double>?, val zahlen: Double?)
{
    // Without any price metric (candles not there, e.g. because no exchange rate was available at startup): the fetch is repeated, not memoized
    fun hasNoPriceData(): Boolean = kurs6 == null && kurs12 == null && umkehr == null && zahlen == null
}

// Daily prices of the stock and its benchmark index, from them the price against 6 and 12 months, the three months against the index
// and the reaction to the last quarterly results against the index.
internal suspend fun levermannPrices(state: AppState, symbol: String, p: MarketApi.Profile): LevermannKurse {
    // [0.81] Fetch the security's prices, the index prices and earnings dates concurrently, not one after another
    val (kerzen, index, termine) = kotlinx.coroutines.coroutineScope {
        val k = async { state.earningsCandles(symbol) }
        val i = async { Aktienkennzahlen.index(symbol, p.country)?.let { state.earningsCandles(it.first) }.orEmpty() }
        val t = async { rethrowCancellation { state.nasdaqSurprise(symbol) }.getOrNull().orEmpty().map { it.tag } }
        Triple(k.await(), i.await(), t.await())
    }
    val zone = if ('.' in symbol) Quartalszahlen.placeFor(symbol)?.zone ?: NEW_YORK else NEW_YORK
    val enden = p.quartal?.verlauf.orEmpty().mapNotNull { q -> runCatching { LocalDate.parse(q.ende).toEpochDay() }.getOrNull() }
    val heute = LocalDate.now(zone).toEpochDay()
    val letzte = Zahlenreaktion.earningsReactions(kerzen, termine, enden, zone).firstOrNull()?.takeIf { heute - it.tag in 0..Levermann.ZAHLEN_MAX_TAGE }
    return LevermannKurse(
        Levermann.priceReaction(kerzen, 6), Levermann.priceReaction(kerzen, 12),
        if (index.isEmpty()) null else Levermann.reversalMonths(kerzen, index),
        letzte?.let { Levermann.earningsVersusIndex(it.schritt, it.tag, index, zone) },
    )
}

// Market capitalization in euros: that of the quote, otherwise that of the profile converted from the trading currency.
private fun marketCapInEuro(p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): Double? =
    quote?.marketCap?.takeIf { it > 0 }
        ?: p.marketCap.takeIf { it > 0 }?.let { mc -> ExchangeRates.majorRate(quote?.nativeCurrency.orEmpty(), fx)?.takeIf { it > 0 }?.let { mc / it } }

internal fun levermannInput(
    p: MarketApi.Profile, quote: Quote?, jahre: List<Qualitaet.Jahr>?, schnitt: GewinnSchnitt.Ergebnis?, kurse: LevermannKurse?,
    fx: Map<String, Double>,
): Levermann.Eingabe {
    val letztes = jahre?.lastOrNull()
    val marge = letztes?.let { j -> j.ebit?.let { e -> j.umsatz?.takeIf { it > 0 }?.let { e / it * 100.0 } } } ?: p.operatingMargin.takeIf { it != 0.0 }
    val quote1 = Bewertungsblick.equityRatio(letztes?.bilanzsumme, letztes?.verbindlichkeiten)
        ?: if (p.totalAssets > 0 && p.equity > 0 && p.equity < p.totalAssets) p.equity / p.totalAssets * 100.0 else null
    val kgv = Bewertungsblick.priceEarningsOrNull(p.trailingPe, quote?.peRatio) ?: p.forwardPe.takeIf { it > 0 } ?: if (p.eps < 0) -1.0 else null
    return Levermann.Eingabe(
        ekRendite = p.returnOnEquity.takeIf { it != 0.0 },
        ebitMarge = marge,
        ekQuote = quote1,
        kgv = kgv,
        kgvSchnitt = schnitt?.kgv,
        note = p.recommendationMean.takeIf { it > 0 },
        analysten = p.analystCount,
        zahlen = kurse?.zahlen,
        revision = p.quartal?.let { Levermann.revisionPercent(it.gewinnJetzt, it.gewinnVor30) },
        kurs6 = kurse?.kurs6,
        kurs12 = kurse?.kurs12,
        umkehr = kurse?.umkehr,
        gewinnwachstum = p.mehr.gewinnWachstumFolgejahr.takeIf { it != 0.0 },
        boersenwert = marketCapInEuro(p, quote, fx),
        finanzwert = Qualitaet.isExcludedByTemplate(p.sector, p.industry),
    )
}

// Annual earnings growth from which a value often comes from a weak base year (the same limit as in the report)
private const val LYNCH_AUSREISSER = 30.0

// Note below the type if the earnings growth stems from a low starting year
private fun lynchBasisNote(l: LynchTyp.Ergebnis): String? {
    if (!l.basiseffekt) return null
    val g = l.wachstum ?: return null
    val u = l.umsatzwachstum ?: return null
    return app.tryfolio.i18n.Bewertung086Texte.t("ly.basis", Fmt.signedPct(g, 0), Fmt.signedPct(u, 0))
}

internal fun lynchInput(p: MarketApi.Profile): LynchTyp.Eingabe = LynchTyp.Eingabe(
    gewinne = p.yearly.map { it.earnings },
    umsaetze = p.yearly.map { it.revenue }.filter { it > 0 },
    dividende = p.dividendYield,
    kbv = p.priceToBook,
    zyklisch = BullBear.isCyclical(p.sector, p.industry),
    verschuldung = p.debtToEquity.takeIf { it > 0 }?.let { it * 100.0 },
)

internal fun scorePointsText(v: Int): String = if (v > 0) "+$v" else if (v < 0) "−${abs(v)}" else "0"

// Levermann result: fetches the price metrics once (page memo) and calculates only with the prices and the statements, so that
// the score does not jump afterwards. The row in the section and the „Signale“ block call the same function.
@Composable
internal fun rememberLevermann(
    state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile,
    jahre: List<Qualitaet.Jahr>?, schnitt: GewinnSchnitt.Ergebnis?, merker: SeitenMerker?,
): Levermann.Ergebnis? {
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    var kurse by remembered<LevermannKurse?>(merker, "lev/kurse") { null }
    // [0.81] Signals at the top and row at the bottom both call this: the price metrics are fetched once per page, the score calculated once
    LaunchedEffect(symbol) {
        if (kurse != null) return@LaunchedEffect
        val laden: suspend () -> Unit = {
            var versuch = 0
            while (true) {
                val neu = levermannPrices(state, symbol, p)
                kurse = neu
                if (!neu.hasNoPriceData() || ++versuch >= 4) break
                kotlinx.coroutines.delay(15_000L)
            }
        }
        if (merker != null) merker.startOnce("lev/kurse/laden/$symbol") { laden() } else laden()
    }
    val k = kurse
    val rechne = { if (k == null || jahre == null) null else Levermann.computeFrom(levermannInput(p, quote, jahre, schnitt, k, fx)) }
    return if (merker != null) merker.computed("lev/ergebnis", listOf(p, quote?.marketCap, quote?.peRatio, jahre, schnitt, k, fx), rechne)
    else remember(p, quote?.marketCap, quote?.peRatio, jahre, schnitt, k, fx) { rechne() }
}

// Rows in the section „Bewertung und Kennzahlen“: Levermann score (a tap opens the criteria) and the Lynch
// type. jahre and schnitt come from the section, the price metrics are fetched here once and memoized.
@Composable
internal fun ValuationMethodRows(
    state: AppState, symbol: String, name: String, quote: Quote?, p: MarketApi.Profile,
    jahre: List<Qualitaet.Jahr>?, schnitt: GewinnSchnitt.Ergebnis?, merker: SeitenMerker?,
    oeffnen: ((String) -> Unit)? = null,
) {
    var blatt by remember(symbol) { mutableStateOf(false) }
    var lynchBlatt by remember(symbol) { mutableStateOf(false) }
    val lev = rememberLevermann(state, symbol, quote, p, jahre, schnitt, merker)
    if (lev != null && lev.bewertet > 0) {
        val unter = listOfNotNull(
            // If criteria are missing, it says so
            levermannIncompleteText(lev),
            lev.kaufAb?.let { S.levBuyFromShort(it) },
        ).joinToString(PUNKT).ifEmpty { null }
        TrafficLightRow(S.levTitel, Levermann.trafficLightOf(lev), null, unter) { blatt = true }
    }
    val lynch = remember(p) { LynchTyp.computeFrom(lynchInput(p)) }
    if (lynch != null) {
        val wert = when (lynch.grund) {
            LynchTyp.Grund.KBV -> lynch.kbv?.let { Fmt.num(it, 2) }
            LynchTyp.Grund.GEWINNWACHSTUM -> lynch.wachstum?.let { Fmt.signedPct(it, 0) }
            LynchTyp.Grund.UMSATZWACHSTUM -> lynch.umsatzwachstum?.let { Fmt.signedPct(it, 0) }
            else -> null
        }.orEmpty()
        val liste = lynch.pruefliste
        // In the row only the reason in short form; dividend and checklist below, short texts are shown in full
        val einzelheiten = listOfNotNull(
            lynch.dividende.takeIf { it > 0 && (lynch.typ == LynchTyp.Typ.LANGSAM || lynch.typ == LynchTyp.Typ.STETIG) }?.let { S.lyDividend(Fmt.pct(it, 1)) },
            liste?.verschuldung?.let { S.lyDebt(Fmt.pct(it, 0), liste.schuldenOk == true) },
            S.lyWachstumWarnung.takeIf { liste?.wachstumZuHoch == true },
        ).joinToString("\n")
        val warnt = liste != null && (liste.schuldenOk == false || liste.wachstumZuHoch)
        KeyValueRow(S.lyTitel, S.lyType(lynch.typ.name), valueColor = if (warnt) LocalSignal.current.warn else null, onClick = { lynchBlatt = true }, titel = true, hint = lynchBasisNote(lynch) ?: app.tryfolio.engine.Runde8bLogik.lynchRevenueBrake(lynch)?.let { (g, u) ->
                    // From 30 % per year the page, like the report, names the base year as a possible cause
                    app.tryfolio.i18n.Runde8bTexte.t(if (g > LYNCH_AUSREISSER) "ly.umsatzBasis" else "ly.umsatz", Fmt.signedPct(g, 0), Fmt.signedPct(u, 0))
                } ?: S.lyReason(lynch.grund.name, wert))
        if (einzelheiten.isNotEmpty()) ExpandableText(einzelheiten, Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
        // [0.88] Cyclicals: a row with the industry's cycle, a tap opens its card in the Zyklen (cycles) sheet
        if (lynch.typ == LynchTyp.Typ.ZYKLIKER) CycleRow(state, symbol, p.industry, oeffnen)
        // [R26] What the type means is behind tapping the row
        if (lynchBlatt) MarketInfoSheet(S.lyTitel, Verstaendnis081Texte.t("v.lynch") + if (einzelheiten.isNotEmpty()) "\n\n" + einzelheiten else "") { lynchBlatt = false }
    }
    // Factor grades A+ to F and dividend grades in the sheet (loads the comparison values only on opening)
    FactorGradesRow(state, symbol, name)
    if (blatt && lev != null) LevermannSheet(name, lev, p.analystCount) { blatt = false }
}

internal val FAIR_PLATZ = 480.dp
internal const val FAIR_PLATZ_TAG = "fair-platzhalter"

// Fair P/E and earnings power value without growth in the valuation sheet. Without a basis the respective part is left out.
@Composable
internal fun FairPeAndEarningsValue(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?) {
    val p = profile ?: return
    // In case of a loss the sheet calculates neither a fair P/E nor an earnings power value: only the note below (round 8b, 988)
    if (p.eps <= 0.0) return
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    var jahre by remember(symbol) { mutableStateOf<List<Qualitaet.Jahr>?>(null) }
    // Market power score, only if it has a level (from two components)
    var marktmacht by remember(symbol) { mutableStateOf<Double?>(null) }
    var geholt by remember(symbol) { mutableStateOf(false) }
    LaunchedEffect(symbol) {
        jahre = runCatching { state.annualStatements(symbol) }.getOrNull().orEmpty()
        marktmacht = rethrowCancellation { state.marketPowerFor(symbol) }.getOrNull()?.takeIf { it.stufe != null }?.punkte
        geholt = true
    }
    // Until the statements are there, an empty area of fixed height holds the place: the self-calculator below does not move down
    if (!geholt) {
        androidx.compose.foundation.layout.Spacer(Modifier.fillMaxWidth().height(FAIR_PLATZ).testTag(FAIR_PLATZ_TAG))
        return
    }
    val j = jahre ?: return
    val handel = quote?.nativeCurrency.orEmpty()
    val kurs = quote?.nativePrice ?: 0.0
    // Amounts in the currency in which the page shows prices
    val ziel = Fmt.anzeigeWaehrung
    val seite = remember(ziel, fx) { SeitenWaehrung(ziel, fx) }

    val kgv = Bewertungsblick.priceEarningsOrNull(p.trailingPe, quote?.peRatio)
    val fair = remember(j, p, marktmacht) {
        val ausAbschluss = j.takeLast(5).mapNotNull { it.nettogewinn }
        val gewinne = if (ausAbschluss.size >= FairesKgv.MIN_JAHRE) ausAbschluss else p.yearly.map { it.earnings }
        FairesKgv.computeFrom(gewinne, marktmacht, p.profitMargin.takeIf { it != 0.0 }, p.returnOnEquity.takeIf { it != 0.0 })
    }
    if (fair != null) {
        SectionHeader(S.fkTitel)
        val abstand = FairesKgv.gapOf(kgv, fair.fair)
        TrafficLightRow(
            S.levName(Levermann.Kriterium.KGV.name), FairesKgv.trafficLightOf(abstand), S.fkSentence("${Fmt.num(fair.fair, 1)}×", kgv?.let { "${Fmt.num(it, 2)}×" }),
            abstand?.let { S.fkGap(Fmt.pct(abs(it), 0), it >= 0) }, null,
        )
        // Each row explains itself behind the info icon, with the values it is derived from
        InfoValueRow(S.fkSockel, Fmt.num(FairesKgv.SOCKEL, 1), S.fkSockel, S.fkSockelInfo)
        InfoValueRow(
            S.fkStabil, "+${Fmt.num(fair.stabil, 1)}", S.fkStabil,
            S.fkStabilInfo + "\n\n" + S.fkStableNote(fair.schwankung?.let { Fmt.num(it, 2) }, fair.jahre),
        )
        InfoValueRow(
            S.fkMarkt, "+${Fmt.num(fair.markt, 1)}", S.fkMarkt,
            S.fkMarktInfo + "\n\n" + S.fkMarketNote(fair.ausMarktmacht, if (fair.ausMarktmacht) Fmt.num(fair.marktWert, 0) else Fmt.pct(fair.marktWert, 1)),
        )
        InfoValueRow(
            S.fkRendite, "×${Fmt.num(fair.faktor, 2)}", S.fkRendite,
            S.fkRenditeInfo + "\n\n" + S.fkYieldNote(Fmt.pct(fair.rendite, 1)),
        )
    }

    if (Qualitaet.isExcludedByTemplate(p.sector, p.industry)) return
    val aktien = p.mehr.aktien.takeIf { it > 0 } ?: j.lastOrNull()?.aktien
    // [RM-4] Cost of capital as in the model list: WACC from interest rate, beta, country premium and capital structure
    val umfeld = rememberCapitalEnvironment(state, quote?.nativeCurrency.orEmpty())
    val kapitalkosten = remember(j, p, quote, seite, umfeld) {
        val daten = ModellDaten(null, emptyList(), emptyList(), umfeld?.zins, umfeld?.erp ?: app.tryfolio.engine.Kapitalkosten.ERP_FEST)
        app.tryfolio.engine.Bewertungsmodelle085.wacc(modelInput(p, quote, j, seite, state.riskFree * 100.0, daten, null, countryPremiumFor(p.country)).eingabe).wacc
    }
    val ew = remember(j, p, aktien, kapitalkosten) { Ertragswert.computeFrom(j, p.totalCash.takeIf { it > 0 }, p.totalDebt.takeIf { it > 0 }, aktien, kapitalkosten) } ?: return
    val bericht = j.lastOrNull()?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { handel }
    // Earnings power value and price in the page's currency; without an exchange rate each stays in its currency and the comparison
    // is omitted if the two then differ
    val (wert, waehrung) = seite.convertAmount(ew.jeAktie, bericht)
    val (kursSeite, kursWaehrung) = seite.convertAmount(kurs, handel)
    val vergleichbar = waehrung == kursWaehrung && kurs > 0
    SectionHeader(S.ewTitel)
    if (ew.jeAktie <= 0) TrafficLightRow(S.ewJeAktie, Bewertungsblick.Ampel.ROT, S.ewNegativ, null, null)
    else if (vergleichbar) {
        val abstand = Ertragswert.gapOf(kursSeite, wert) ?: 0.0
        TrafficLightRow(S.ewKurs, Ertragswert.trafficLightOf(kursSeite, wert), S.ewSentence(Fmt.pct(abs(abstand), 0), abstand >= 0), S.ewSubtitle(abstand >= 0), null)
    }
    InfoValueRow(S.ewJeAktie, seite.priceFor(ew.jeAktie, bericht), S.ewJeAktie, S.ewPerShareNote(Fmt.pct(ew.kapitalkosten, 1)))
    if (vergleichbar) KeyValueRow(S.ewKurs, seite.priceFor(kurs, handel))
    InfoValueRow(
        S.ewGewinn, seite.compacted(ew.gewinn, bericht), S.ewGewinn,
        S.ewEarningsNote(Fmt.pct(ew.marge, 1), ew.jahre, Fmt.pct(ew.steuersatz * 100.0, 0)),
    )
    Ertragswert.bookValuePerShare(j, aktien)?.takeIf { it > 0 }?.let { buch ->
        val ueber = if (ew.jeAktie > 0) (ew.jeAktie / buch - 1.0) * 100.0 else null
        KeyValueRow(S.ewBuchwert, seite.priceFor(buch, bericht), hint = ueber?.let { S.ewBookValueNote(Fmt.pct(abs(it), 0), it >= 0) })
    }
}

// "Unvollstaendig: x von y Kriterien" (incomplete: x of y criteria; with an addition if this leaves no firm verdict); null for a complete scoring.
internal fun levermannIncompleteText(e: Levermann.Ergebnis): String? {
    if (e.vollstaendig) return null
    return app.tryfolio.i18n.Runde12Texte.t(if (Levermann.trafficLightOf(e) == null) "lev.unvollKein" else "lev.unvoll", e.bewertet.toString(), e.moeglich.toString())
}
