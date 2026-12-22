package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.async
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.KapitalUmfeld
import app.tryfolio.bazinTarget
import app.tryfolio.sbcMode
import app.tryfolio.chosenErp
import app.tryfolio.capitalEnvironment
import app.tryfolio.residualPersistence
import app.tryfolio.riskFreeRateFor
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Bewertungsmodelle.Art
import app.tryfolio.engine.Bewertungsmodelle.Einheit
import app.tryfolio.engine.Bewertungsmodelle085
import app.tryfolio.engine.Bewertungsmodelle090
import app.tryfolio.i18n.Bewertung090Texte
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.LaenderPraemie
import app.tryfolio.engine.LynchTyp
import app.tryfolio.engine.Modelldatenlage
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Splits
import app.tryfolio.i18n.Bewertungsmodelle085Texte
import app.tryfolio.i18n.BewertungsmodelleTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.rethrowCancellation
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Valuation by models on the stock page (0.81): collapsed, one core line (assessment, rating by fixed rules,
// price target, below it "Keine Anlageberatung"), expanded the range bar with the price marker and one row per model with value, distance and
// the assumptions. A tap on a model shows the explanation, the calculation and the source. The calculation is in
// engine/Bewertungsmodelle.kt, here the gathering of the data (modelInput) and the display.

// [0.90] The texts of the models from engine/Bewertungsmodelle090 are in Bewertung090Texte; without an own key this fallback applies
internal fun bmText(key: String, vararg w: String): String =
    BewertungsmodelleTexte.text(I18n.lang == Lang.DE, key, w.toList()).ifBlank { Bewertung090Texte.t(key, *w) }
internal fun bm085Text(key: String, vararg w: String): String =
    Bewertungsmodelle085Texte.text(I18n.lang == Lang.DE, key, w.toList()).ifBlank { Bewertung090Texte.t(key, *w) }
internal fun bm090Text(key: String, vararg w: String): String = Bewertung090Texte.t(key, *w)

// Key of the balance (Waage) in the security page's memo (OpportunitiesAndRisks writes, Bewertung and Export read)
internal const val WAAGE_SCHLUESSEL = "chancen/waage"
// [0.90] true as soon as the balance has its inputs from the network (or the deadline expired): before that the balance and balance row show their placeholder
internal const val WAAGE_BEREIT_SCHLUESSEL = "chancen/waageBereit"

// What the models need besides profile and statements: yield of ten-year US government bonds in percent, daily prices
// in the trading currency and the splits (only fetched if a split is suspected).
// [0.90] zins: risk-free rate by trading currency with source (AppStateKapital.riskFreeRateFor), erp: equity risk premium, residualBleibt: share of the
// excess return in residual income. anleihezins is the old US yield value and applies only without zins.
internal class ModellDaten(
    val anleihezins: Double?, val kurse: List<Candle>, val splits: List<Splits.Split>,
    val zins: app.tryfolio.engine.Kapitalkosten.Zins? = null, val erp: Double = app.tryfolio.engine.Kapitalkosten.ERP_FEST,
    val residualBleibt: Double = Bewertungsmodelle.RESIDUAL_BLEIBT,
    // [0.90] Target yield of the Bazin price ceiling and, for US companies with an SEC identifier, the SEC reference dates for the model's EV/EBITDA history
    val bazinZiel: Double = Bewertungsmodelle090.BAZIN_ZIEL,
    val ebitdaBasen: List<Historie078.Basis> = emptyList(),
    val ebitdaBasenSec: Boolean = false,
    // [0.90] Package 4: switch "SBC abziehen" (deduct SBC; Aktienverguetung.AUTO, IMMER, NIE) and consecutive calendar years with a dividend (null without ex-dates from the source)
    val sbcModus: Int = app.tryfolio.engine.Aktienverguetung.AUTO,
    val dividendenJahre: Int? = null,
    // [0.90] Sum of the ex-dates of the last twelve months per share in trading currency (null without ex-dates): the one dividend for Weiss, Total Payout, Gordon,
    // H-model and the yield in the metrics sheet
    val dividendeTtm: Double? = null,
    // [0.90] Annual dividend growth in percent as in the metrics sheet (sum of ex-dates per calendar year, Analysis.dividends); null without enough years
    val dividendenWachstum: Double? = null,
    // [0.90] Bands of own history (the same ranges as the card in the Finanzen sheet)
    val historie: Map<Historie078.Art, Historie078.Spanne> = emptyMap(),
    // [0.90] The lean version (finder) had no history bands in memory: its median follows the annual statements and can differ from the page's median
    val vereinfacht: Boolean = false,
    // A source of the additional data is still missing or failed (engine/Modelldatenlage): number of models and median can still change
    val vorlaeufig: Boolean = false,
)

// [0.90] The history bands per security as the page last loaded them (twelve hours): the finder calculates with them if they are there and otherwise
// calls its median "vereinfacht" (simplified). This way list and page show the same median once the page has been open.
internal object SpannenSpeicher {
    private const val GUELTIG_MS = 12 * 3_600_000L
    private val eintraege = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Map<Historie078.Art, Historie078.Spanne>>>()

    fun rememberIt(symbol: String, spannen: Map<Historie078.Art, Historie078.Spanne>, jetzt: Long = System.currentTimeMillis()) {
        if (spannen.isNotEmpty()) eintraege[symbol] = jetzt to spannen
    }

    fun fetchOrGet(symbol: String, jetzt: Long = System.currentTimeMillis()): Map<Historie078.Art, Historie078.Spanne>? =
        eintraege[symbol]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second

    internal fun clearAll() = eintraege.clear()
}

// Four values from parallel fetches (Triple is not enough for four)
private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

// [0.90] The loaded additional model data per security (interest rate, prices, SEC reference dates, dividends and history bands), as the second stage last delivered them.
// If they are in memory, the page shows the models immediately with the full state and the report calculates with them; settings (risk premium, SBC switch) always apply fresh.
internal class ModellRoh(
    val zins: app.tryfolio.engine.Kapitalkosten.Zins?, val kurse: List<Candle>, val sec: List<Historie078.Basis>?, val div: Triple<Int?, Double?, Double?>?,
    val baender: Map<Historie078.Art, Historie078.Spanne>,
    // false: at least one source did not respond (engine/Modelldatenlage)
    val vollstaendig: Boolean = true,
)

internal object ModellRohSpeicher {
    private const val GUELTIG_MS = 10 * 60_000L
    private const val GUELTIG_OHNE_BAENDER_MS = 2 * 60_000L
    private const val LETZTER_VOLLER_MS = 24 * 3_600_000L
    private val eintraege = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Any>>()

    // Last complete state per security: the page shows it immediately and keeps it if a source fails on the new fetch
    private val volle = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, ModellRoh>>()

    internal fun rememberIt(symbol: String, roh: Any, jetzt: Long = System.currentTimeMillis()) {
        eintraege[symbol] = jetzt to roh
        if (roh is ModellRoh && roh.vollstaendig && roh.baender.isNotEmpty()) volle[symbol] = jetzt to roh
    }

    internal fun lastCompleteModelData(symbol: String, jetzt: Long = System.currentTimeMillis()): ModellRoh? =
        volle[symbol]?.takeIf { jetzt - it.first < LETZTER_VOLLER_MS }?.second

    private fun cachedModelData(symbol: String, jetzt: Long): ModellRoh? = eintraege[symbol]?.takeIf {
        val r = it.second as ModellRoh
        jetzt - it.first < (if (r.baender.isNotEmpty() && r.vollstaendig) GUELTIG_MS else GUELTIG_OHNE_BAENDER_MS)
    }?.second as? ModellRoh

    // Is the full state (with history bands) in memory? Then the page needs no second stage.
    fun hasModelData(symbol: String, jetzt: Long = System.currentTimeMillis()): Boolean = cachedModelData(symbol, jetzt)?.let { it.vollstaendig && it.baender.isNotEmpty() } == true
    internal fun fetchOrGet(symbol: String, jetzt: Long = System.currentTimeMillis()): Any? = cachedModelData(symbol, jetzt)
    internal fun clearAll() { eintraege.clear(); volle.clear() }
}

// [0.90] How long the page waits for the history bands before it shows the models once, stably, with the first state (as with balance and insiders)
internal const val MODELL_FRIST_MS = 10_000L

// true as soon as the models have their stable state: the bands are there or the deadline expired. Before that the models' row and section show their placeholder
// instead of jumping from "6 Modelle, Median 130,16" to "10 Modelle, Median 144,25".
@Composable
internal fun rememberModelsStable(merker: SeitenMerker?, symbol: String): Boolean {
    val stabil by remembered(merker, "mod/stabil") { false }
    val frist = rememberDeadlineExpired("modelle" to symbol, MODELL_FRIST_MS)
    return stabil || frist
}

internal class ModellLage(val eingabe: Bewertungsmodelle.Eingabe, val bericht: String)

// The page's metrics are missing (EPS, market capitalization, P/E): a median far from the price is then no verdict
internal fun areMetricsMissing(p: MarketApi.Profile, quote: Quote?): Boolean =
    app.tryfolio.engine.Runde20.areMetricsMissing(p.eps, quote?.marketCap, pagePeRatio(p, quote), p.jeAktieGesperrt)

// [RM-12] The source's metrics (revenue, operating margin) are in the currency of the statements or unlabeled
private fun isTtmCurrencyOk(p: MarketApi.Profile, jahre: List<Qualitaet.Jahr>): Boolean {
    val j = jahre.lastOrNull()?.waehrung.orEmpty()
    return p.financialCurrency.isBlank() || j.isBlank() || p.financialCurrency == j
}

// Model input from profile, quote and statements, everything in the reporting currency of the statements. risikofrei in percent
// (on the page the deposit rate of the settings). The report calls it too.
internal fun modelInput(
    p: MarketApi.Profile, quote: Quote?, jahre: List<Qualitaet.Jahr>, seite: SeitenWaehrung, risikofrei: Double,
    daten: ModellDaten?, brancheKgv: Double?, laenderPraemie: Double = 0.0,
): ModellLage {
    val handel = quote?.nativeCurrency.orEmpty()
    val bericht = jahre.lastOrNull()?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { handel }
    val kurs = priceInReportCurrency(quote?.nativePrice ?: 0.0, handel, bericht, seite)
    // Price history only if trading and reporting currency mean the same currency: today's exchange rate would distort the reference dates
    val faktor = Historie078.currencyFactor(handel, bericht)
    val kurse = if (faktor == null || daten == null) emptyList() else daten.kurse.map { if (faktor == 1.0) it else it.copy(close = it.close * faktor) }
    val aktien = p.mehr.aktien.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien
    val eingabe = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.stockCategory(p.sector, p.industry),
        kurs = kurs,
        // [0.90] EPS with a fixed order of precedence: the profile's value (statement, diluted) before the P/E of the quote query, which can mean a different
        // period (Apple 8,98 vs. 8,82 depending on the fetch); only if price and earnings have the same currency
        kgv = pagePeRatio(p, quote),
        verlust = p.eps < 0,
        jahre = jahre,
        aktien = aktien,
        kasse = p.totalCash.takeIf { it > 0 },
        schulden = p.totalDebt.takeIf { it > 0 },
        ekRendite = p.returnOnEquity.takeIf { it != 0.0 },
        // A book value per share that does not match the equity (factor 2) is no good for the model
        buchwertJeAktie = p.mehr.buchwertJeAktie.takeIf {
            it > 0 && (handel == bericht || handel.isBlank()) &&
                app.tryfolio.engine.Runde17x.isBookValuePlausible(it, aktien, app.tryfolio.engine.Runde17x.equityOf(jahre))
        },
        // [0.90] Dividend and yield from the sum of the ex-dates of the last twelve months (as in the Finanzen sheet); without them the source's values
        dividendenrendite = daten?.dividendeTtm?.let { t -> (quote?.nativePrice ?: 0.0).takeIf { it > 0 }?.let { np -> t / np * 100.0 } } ?: p.dividendYield,
        ausschuettung = Bewertungsmodelle.stablePayout(p.payoutRatio, jahre),
        dividendenrendite5J = p.mehr.dividendeFuenfJahre,
        beta = p.beta.takeIf { it != 0.0 },
        // [0.90] The risk-free rate by trading currency (central); without it the deposit rate of the settings. The Graham formula takes the long
        // rate only if it stems from a bond yield (not from the deposit rate).
        risikofrei = daten?.zins?.wert ?: risikofrei,
        zinsQuelle = daten?.zins?.quelle ?: app.tryfolio.engine.Kapitalkosten.ZinsQuelle.EINSTELLUNG,
        erp = daten?.erp ?: app.tryfolio.engine.Kapitalkosten.ERP_FEST,
        residualBleibt = daten?.residualBleibt ?: Bewertungsmodelle.RESIDUAL_BLEIBT,
        bazinZiel = daten?.bazinZiel ?: Bewertungsmodelle090.BAZIN_ZIEL,
        ebitdaBasen = daten?.ebitdaBasen.orEmpty(),
        ebitdaBasenSec = daten?.ebitdaBasenSec ?: false,
        // [0.90] Package 4: analysts' forward P/E and expected earnings growth (next year), SBC switch, consecutive dividend years
        kgvErwartet = p.forwardPe.takeIf { it > 0.0 && it.isFinite() },
        wachstumErwartet = p.mehr.gewinnWachstumFolgejahr.takeIf { it != 0.0 && it.isFinite() },
        sbcModus = daten?.sbcModus ?: app.tryfolio.engine.Aktienverguetung.AUTO,
        dividendenJahre = daten?.dividendenJahre,
        dividendenWachstumSeite = daten?.dividendenWachstum,
        historie = daten?.historie.orEmpty(),
        berichtInDollar = seite.nach("USD").convertAmount(1.0, bericht).takeIf { it.second == "USD" }?.first,
        anleihezins = if (daten?.zins != null) daten.zins.takeIf { it.quelle != app.tryfolio.engine.Kapitalkosten.ZinsQuelle.EINSTELLUNG }?.wert else daten?.anleihezins,
        lynch = LynchTyp.computeFrom(lynchInput(p)),
        kursHistorie = kurse,
        splits = daten?.splits.orEmpty(),
        // An industry P/E outside 3 to 60 (distorted average) does not count
        // [0.90] The US industry P/E counts only where the card "KGV gegen die Branche" supports a verdict: not for companies outside the USA and not for outlier values
        brancheKgv = app.tryfolio.engine.Runde17x.validSectorPe(brancheKgv?.takeIf { app.tryfolio.engine.Damodaran.noVerdictReason(it, p.country) == null }),
        jeAktieGesperrt = p.jeAktieGesperrt,
        // [Gemini review] Source's dividend per share in the reporting currency (converted via the ratio of the prices), only if it matches the yield
        dividendeJeAktie = run {
            val np = quote?.nativePrice ?: 0.0
            val ttm = daten?.dividendeTtm?.takeIf { it > 0 }
            val rate = ttm ?: p.dividendRate
            val passt = ttm != null || (rate > 0 && np > 0 && (p.dividendYield <= 0 || kotlin.math.abs(rate / np * 100.0 / p.dividendYield - 1.0) < 0.5))
            if (passt && np > 0 && kurs != null && kurs > 0) rate * kurs / np else null
        },
        sektor = p.sector,
        branche = p.industry,
        laenderPraemie = laenderPraemie,
        // [RM-12] Revenue and EBIT of the last twelve months (source: page metrics), only in the same currency as the statements
        umsatzTtm = p.revenue.takeIf { it > 0 && isTtmCurrencyOk(p, jahre) },
        ebitTtm = if (p.revenue > 0 && p.operatingMargin != 0.0 && isTtmCurrencyOk(p, jahre)) p.revenue * p.operatingMargin / 100.0 else null,
    )
    return ModellLage(eingabe, bericht)
}

private fun rateSourceOf(w: Double): app.tryfolio.engine.Kapitalkosten.ZinsQuelle =
    app.tryfolio.engine.Kapitalkosten.ZinsQuelle.entries.getOrElse(w.toInt()) { app.tryfolio.engine.Kapitalkosten.ZinsQuelle.EINSTELLUNG }

private fun assumptionValue085(a: Bewertungsmodelle085.Annahme, bericht: String, seite: SeitenWaehrung): String = when (a.art.einheit) {
    // [0.90] Small yields with two decimals (Weiss: 0,46 % instead of 0,5 %) so that the calculation stays traceable
    Einheit.PROZENT -> Fmt.pct(a.wert, if (kotlin.math.abs(a.wert) < 1.0) 2 else 1)
    Einheit.GELD -> seite.amountFor(a.wert, bericht)
    Einheit.FAKTOR -> Fmt.num(a.wert, 1) + "×"
    Einheit.ZAHL -> if (a.art == Bewertungsmodelle085.Art.JAHRE || a.art == Bewertungsmodelle085.Art.HALBWERTSZEIT) {
        bmText("jahre", Fmt.num(a.wert, 0))
    } else if (a.art == Bewertungsmodelle085.Art.LEASING) bm090Text(if (a.wert > 0.5) "leasing.1" else "leasing.0") else if (a.art == Bewertungsmodelle085.Art.ZINS_QUELLE) bmText("zq." + rateSourceOf(a.wert).name) else Fmt.num(a.wert, 2)
}

private fun modelInfo085(e: Bewertungsmodelle085.Ergebnis, bericht: String, seite: SeitenWaehrung, kurs: Double?): String = buildString {
    val n = e.modell.name
    append(bm085Text("e.$n")).append("\n\n")
    append(bmText("rechnung")).append(": ").append(bm085Text("r.$n"))
    if (!e.zaehlt) append("\n\n").append(
        if (e.nebenwert && isShortHistory(e.annahmen.firstOrNull { it.art == Bewertungsmodelle085.Art.JAHRE }?.wert, e.modell.name in app.tryfolio.engine.Bewertungsrouter.HISTORIE_MODELLE)) shortHistoryText(e.annahmen.first { it.art == Bewertungsmodelle085.Art.JAHRE }.wert)
        // [0.90] The default text "same dividend as Gordon" applies only to the H-model; every other model without its own text gets the neutral one (Rule of 40, EV models with a finance arm)
        else if (e.nebenwert) bm085Text("ni.$n").ifBlank { if (e.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL) bm085Text("nebenwertInfo") else bm090Text("nebenwertNeutral") } else bm085Text("orientierungInfo"),
    )
    else e.wertJeAktie?.let { v -> Bewertungsmodelle.safetyMarginPerModel(v, kurs) }?.let { m ->
        append("\n\n").append(bmText("marge", Fmt.signedPct(m, 0), Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0)))
    }
    if (e.annahmen.isNotEmpty()) {
        append("\n\n").append(bmText("annahmen"))
        e.annahmen.forEach { append("\n• ").append(bm085Text("a." + it.art.name)).append(": ").append(assumptionValue085(it, bericht, seite)) }
    }
    bm085Text("q.$n").takeIf { it.isNotBlank() }?.let { append("\n\n").append(bmText("quelle", it)) }
}

// [0.90] History model with too short a series: text with the years of the series and the minimum
private fun isShortHistory(jahre: Double?, historie: Boolean): Boolean = historie && app.tryfolio.engine.Bewertungsrouter.isHistoryTooShort(jahre)

private fun shortHistoryText(jahre: Double): String =
    bm090Text("kurz.historie", Fmt.num(jahre, 0), Fmt.num(app.tryfolio.engine.Bewertungsrouter.HISTORIE_JAHRE_MIN, 0))

// [0.90] History models with a value but too short a series (row name and years): without them companies with few reports (Deutsche Bank) end up with fewer than four models
internal fun shortSeries(stand: ModellStand): List<Pair<String, Double>> =
    stand.erweitert.kurzeHistorie.mapNotNull { m ->
        stand.ergebnisse.firstOrNull { it.modell == m && it.anwendbar }?.annahmen?.firstOrNull { it.art == Art.JAHRE }?.wert?.let { bmText("m." + m.name) to it }
    } + stand.erweitert.modelle.filter { it.anwendbar && it.nebenwert && it.modell.name in app.tryfolio.engine.Bewertungsrouter.HISTORIE_MODELLE }.mapNotNull { e ->
        e.annahmen.firstOrNull { it.art == Bewertungsmodelle085.Art.JAHRE }?.wert?.takeIf { app.tryfolio.engine.Bewertungsrouter.isHistoryTooShort(it) }?.let { bm085Text("m." + e.modell.name) to it }
    }

// Value of an assumption with unit.
private fun assumptionValue(a: Bewertungsmodelle.Annahme, bericht: String, seite: SeitenWaehrung): String = when (a.art.einheit) {
    Einheit.PROZENT -> Fmt.pct(a.wert, 1)
    Einheit.GELD -> seite.amountFor(a.wert, bericht)
    Einheit.FAKTOR -> Fmt.num(a.wert, 1) + "×"
    Einheit.ZAHL -> if (a.art == Art.JAHRE) bmText("jahre", Fmt.num(a.wert, 0)) else if (a.art == Art.ABSCHLUSS_STATT_TTM) app.tryfolio.i18n.Offene3011Texte.t("bm.abschlussStatt") else if (a.art == Art.ZINS_QUELLE) bmText("zq." + rateSourceOf(a.wert).name) else if (a.art == Art.LEASING) bm090Text(if (a.wert > 0.5) "leasing.1" else "leasing.0") else Fmt.num(a.wert, 2)
}

// Profile card (engine/Steckbriefe) for a model: the history and industry rows share that of the own valuation.
internal fun modelProfile(m: Bewertungsmodelle.Modell): String = when (m) {
    Bewertungsmodelle.Modell.DCF -> "dcf"
    Bewertungsmodelle.Modell.GRAHAM_ZAHL -> "graham_zahl"
    Bewertungsmodelle.Modell.GRAHAM_FORMEL -> "graham_formel"
    Bewertungsmodelle.Modell.NETNET -> "netnet"
    Bewertungsmodelle.Modell.EPV -> "epv"
    Bewertungsmodelle.Modell.GORDON -> "gordon"
    Bewertungsmodelle.Modell.RESIDUAL -> "residual"
    Bewertungsmodelle.Modell.LYNCH -> "lynch"
    Bewertungsmodelle.Modell.KGV_HISTORIE, Bewertungsmodelle.Modell.EV_EBIT_HISTORIE, Bewertungsmodelle.Modell.KUV_HISTORIE,
    Bewertungsmodelle.Modell.KGV_BRANCHE -> "bewertung_eigen"
}

// Explanation, calculation, assumptions and source of a model for the sheet.
private fun modelInfo(e: Bewertungsmodelle.Ergebnis, bericht: String, seite: SeitenWaehrung, kurs: Double?, ersetzt: Boolean = false): String = buildString {
    val n = e.modell.name
    // [0.83] The purpose is in the model's profile card, only the rows on own history and industry keep their sentence
    if (modelProfile(e.modell) == "bewertung_eigen") append(bmText("e.$n")).append("\n\n")
    append(bmText("rechnung")).append(": ").append(bmText("r.$n"))
    // Rating of this model: margin and thresholds; net-net only names a lower bound
    val reiheJahre = e.annahmen.firstOrNull { it.art == Art.JAHRE }?.wert
    if (ersetzt && isShortHistory(reiheJahre, e.modell.name in app.tryfolio.engine.Bewertungsrouter.HISTORIE_MODELLE)) append("\n\n").append(shortHistoryText(reiheJahre!!))
    else if (ersetzt) append("\n\n").append(bm090Text("ersetzt." + e.modell.name))
    else if (!e.modell.gesamt) append("\n\n").append(bmText(if (e.modell == Bewertungsmodelle.Modell.NETNET) "untergrenzeInfo" else "nebenwertInfo"))
    else e.wertJeAktie?.let { v -> Bewertungsmodelle.safetyMarginPerModel(v, kurs) }?.let { m ->
        append("\n\n").append(bmText("marge", Fmt.signedPct(m, 0), Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0)))
    }
    if (e.annahmen.isNotEmpty()) {
        append("\n\n").append(bmText("annahmen"))
        e.annahmen.forEach { append("\n• ").append(bmText("a." + it.art.name)).append(": ").append(assumptionValue(it, bericht, seite)) }
    }
    bmText("q.$n").takeIf { it.isNotBlank() }?.let { append("\n\n").append(bmText("quelle", it)) }
}

/// Row of a model (0.81): name and colored rating (pill in the signal colors), below it the bar (filled up to the
// value, mark at the price) and value with distance and price on one line. The assumptions are only in the sheet after the tap.
// Without a price the simple row with name and value remains. The rating applies per model according to the basic thresholds and is
// no investment advice (the notice is at the head of the list).
@Composable
private fun ModellZeile(
    name: String, wert: String, v: Double, kurs: Double?, kursText: String?, abstand: Double?, stufe: Bewertungsmodelle.Einordnung?,
    untergrenze: Boolean, pilleOverride: String? = null, onClick: () -> Unit,
) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = when (stufe) {
        Bewertungsmodelle.Einordnung.UNTERBEWERTET -> signal.up
        Bewertungsmodelle.Einordnung.UEBERBEWERTET -> signal.down
        Bewertungsmodelle.Einordnung.FAIR -> signal.warn
        null -> grau
    }
    val pille = when {
        stufe != null -> bmText("ein." + stufe.name)
        pilleOverride != null -> pilleOverride
        untergrenze -> bmText("untergrenze")
        else -> null
    }
    Column(Modifier.fillMaxWidth().rowClick(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp)) {
        // If the name plus pill does not fit on one line without splitting a word in the middle, the pill goes below the name
        if (pille != null) {
            TitleWithPill(
                Modifier.fillMaxWidth(), titelEinzeilig = false, mitte = false, hatZusatz = false,
                titel = { Text(name, style = MaterialTheme.typography.bodyMedium) }, zusatz = {},
                pille = { RatingPill(pille, farbe) },
                titelText = name, titelStil = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(name, style = MaterialTheme.typography.bodyMedium)
        }
        if (kurs != null && kursText != null) {
            Spacer(Modifier.height(6.dp))
            ModelBar(v, kurs, farbe)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(bmText("wert", wert), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                    if (abstand != null && abs(abstand) >= 0.5) {
                        Spacer(Modifier.width(8.dp))
                        DirectionTriangle(abstand, width = 8.dp, color = farbe)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (abstand <= -100.0 && kurs != null && v > 0) app.tryfolio.i18n.Bewertung086Texte.t("zeile.mal", Fmt.num(kurs / v, 1)) else Fmt.pct(abs(abstand), 0),
                            style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false,
                        )
                    }
                }
                Text(bmText("kursZeile", kursText), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false)
            }
        } else {
            Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// Rating as a pill: text in the signal color on a light background of the same color, single line.
@Composable
internal fun RatingPill(text: String, farbe: androidx.compose.ui.graphics.Color) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(farbe.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

// Bar of a model: filled up to the value, a mark at the price; the scale reaches to the larger of the two. If the
// mark lies before the end of the bar, the value is higher than the price.
@Composable
private fun ModelBar(wert: Double, kurs: Double, farbe: androidx.compose.ui.graphics.Color) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val tinte = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val h = 8.dp.toPx()
        val oben = (size.height - h) / 2f
        val hoechste = max(max(wert, kurs), 1e-9)
        barRect(bahn, Offset(0f, oben), Size(size.width, h))
        val w = (size.width * (max(wert, 0.0) / hoechste)).toFloat()
        if (w > 0f) barRect(farbe, Offset(0f, oben), Size(max(w, h), h))
        val mx = (size.width * (kurs / hoechste)).toFloat().coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
        drawLine(tinte, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 2.dp.toPx())
    }
}

// Note below assessment and median while additional model data is missing
@Composable
private fun PreliminaryNote(stand: ModellStand) {
    if (stand.vorlaeufig) Text(
        bm090Text("vorlaeufig.satz"), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
    )
}

// Range bar: line from the smallest to the largest model value, on it the middle half as a band, the median as a mark
// (name above) and the price as a mark (name below).
@Composable
private fun ValuationRangeBar(g: Bewertungsmodelle.Gesamt, kurs: Double?, werte: List<Double>, kursText: String?) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val primaer = MaterialTheme.colorScheme.primary
    val band = primaer.copy(alpha = 0.35f)
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val tinte = MaterialTheme.colorScheme.onSurface
    val messer = rememberTextMeasurer()
    val klein = MaterialTheme.typography.labelSmall
    val textMedian = bmText("balken.median")
    val textKurs = bmText("balken.kurs") + (kursText?.let { " $it" } ?: "")
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(56.dp)) {
        val klo = werte.min()
        val khi = werte.max()
        val lo0 = if (kurs != null) min(klo, kurs) else klo
        val hi0 = if (kurs != null) max(khi, kurs) else khi
        val rand = (hi0 - lo0).takeIf { it > 0 }?.let { it * 0.04 } ?: 1.0
        val von = lo0 - rand
        val bis = hi0 + rand
        fun x(v: Double): Float = (((v - von) / (bis - von)).toFloat() * size.width).coerceIn(0f, size.width)
        val mitte = size.height / 2f
        val h = 8.dp.toPx()
        drawRoundRect(bahn, Offset(0f, mitte - h / 2), Size(size.width, h), CornerRadius(h / 2))
        drawLine(grau.copy(alpha = 0.7f), Offset(x(klo), mitte), Offset(x(khi), mitte), strokeWidth = 1.dp.toPx())
        val bx = x(g.unten)
        drawRoundRect(band, Offset(bx, mitte - h / 2), Size(max(x(g.oben) - bx, h), h), CornerRadius(h / 2))
        drawLine(primaer, Offset(x(g.median), mitte - 9.dp.toPx()), Offset(x(g.median), mitte + 9.dp.toPx()), strokeWidth = 2.dp.toPx())
        fun drawRangeLabel(t: String, mx: Float, oben: Float, farbe: androidx.compose.ui.graphics.Color) {
            val l = messer.measure(t, klein.copy(color = farbe))
            drawText(l, topLeft = Offset((mx - l.size.width / 2).coerceIn(0f, size.width - l.size.width), oben))
        }
        drawRangeLabel(textMedian, x(g.median), 0f, primaer)
        if (kurs != null) {
            drawLine(tinte, Offset(x(kurs), mitte - 12.dp.toPx()), Offset(x(kurs), mitte + 12.dp.toPx()), strokeWidth = 2.5.dp.toPx())
            drawRangeLabel(textKurs, x(kurs), mitte + 14.dp.toPx(), tinte)
        }
    }
}

// [0.90] DCF in detail: expandable row below the DCF model. Terminal value share, exit multiples, gap between costs and terminal growth, matrix of the
// value per share at other discount rates and terminal growth, reinvestment rate with implicit RONE and the comparison with IDW practice.
@Composable
private fun DcfDetail(
    t: Bewertungsmodelle090.DcfTransparenz, symbol: String, kurs: Double?, bericht: String, seite: SeitenWaehrung, erp: Double,
) {
    var offen by rememberSaveable("dcf090-offen-$symbol") { mutableStateOf(false) }
    val unter = if (t.exitKgv != null) bm090Text("dcf.unter.kgv", Fmt.num(t.endwertAnteil, 0), Fmt.num(t.exitKgv, 1)) else bm090Text("dcf.unter", Fmt.num(t.endwertAnteil, 0))
    ExpandRow(bm090Text("dcf.titel"), unter, offen) { offen = !offen }
    if (!offen) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    KeyValueRow(bm090Text("dcf.endwert"), Fmt.pct(t.endwertAnteil, 0), hint = bm090Text("dcf.endwert.hint"), titel = true)
    t.exitKgv?.let { SeparatorLine(); KeyValueRow(bm090Text("dcf.exitKgv"), Fmt.num(it, 1) + "×", titel = true) }
    t.exitEvEbitda?.let { SeparatorLine(); KeyValueRow(bm090Text("dcf.exitEv"), Fmt.num(it, 1) + "×", titel = true) }
    SeparatorLine()
    KeyValueRow(bm090Text("dcf.exitFcf"), Fmt.num(t.exitFcf, 1) + "×", hint = bm090Text("dcf.exit.hint"), titel = true)
    SeparatorLine()
    KeyValueRow(bm090Text("dcf.abstand"), bm090Text("dcf.abstand.wert", Fmt.num(t.abstand, 1)), titel = true)
    if (t.abstandWarnung) {
        Text(
            bm090Text("dcf.warnung", Fmt.num(t.abstandMin, 1)), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
        )
    }
    DcfMatrix(t, kurs, bericht, seite)
    t.reinvest?.let { r ->
        SeparatorLine()
        val wert = when {
            r.rone != null -> bm090Text("dcf.reinv.wert", Fmt.num(r.rate * 100.0, 0), Fmt.num(r.rone, 1))
            r.rate <= 0.0 -> bm090Text("dcf.reinv.keine")
            else -> bm090Text("dcf.reinv.ohne", Fmt.num(r.rate * 100.0, 0))
        }
        KeyValueRow(bm090Text("dcf.reinv"), wert, hint = bm090Text("dcf.reinv.hint"), titel = true)
        if (r.hinweis != Bewertungsmodelle090.RoneHinweis.OK) {
            Text(
                bm090Text("dcf.rone." + r.hinweis.name), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
            )
        }
    }
    Text(
        bm090Text("dcf.idw", Fmt.num(erp, 2)), style = MaterialTheme.typography.bodySmall, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 6.dp),
    )
}

// 3 by 3 matrix: rows discount rate, columns terminal growth, value per share; the middle is the DCF value. Values above the price green, below red.
@Composable
private fun DcfMatrix(t: Bewertungsmodelle090.DcfTransparenz, kurs: Double?, bericht: String, seite: SeitenWaehrung) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text(bm090Text("dcf.matrix"), style = MaterialTheme.typography.labelMedium, color = grau)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(bm090Text("dcf.matrix.zeilen") + " / " + bm090Text("dcf.matrix.spalten"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1.2f))
            t.wachstum.forEach { w ->
                Text(Fmt.pct(w, 1), style = MaterialTheme.typography.labelMedium, color = grau, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            }
        }
        t.zins.forEachIndexed { i, z ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(Fmt.pct(z, 1), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1.2f))
                t.matrix[i].forEachIndexed { j, v ->
                    val farbe = when {
                        v == null || kurs == null -> MaterialTheme.colorScheme.onSurface
                        v >= kurs -> signal.up
                        else -> signal.down
                    }
                    Text(
                        v?.let { seite.amountFor(it, bericht) } ?: "–", style = MaterialTheme.typography.bodySmall, color = farbe, textAlign = TextAlign.End,
                        fontWeight = if (i == 1 && j == 1) androidx.compose.ui.text.font.FontWeight.Bold else null,
                        maxLines = 1, softWrap = false, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// Core line, sentence on where the price stands against the median.
private fun medianSentence(g: Bewertungsmodelle.Gesamt, bericht: String, seite: SeitenWaehrung): String? {
    val a = g.abstandMedian ?: return null
    val med = seite.amountFor(g.median, bericht)
    return when {
        abs(a) < 0.5 -> bmText("median.gleich", med)
        a < 0 -> bmText("median.unter", Fmt.pct(abs(a), 0), med)
        else -> bmText("median.ueber", Fmt.pct(abs(a), 0), med)
    }
}

// Result of the models including balance: loads the statements and prices (page memo, once per security) and calculates.
// The section and the „Signale“ block at the top of the page call the same function and therefore show the same.
internal class ModellStand(
    val lage: ModellLage, val ergebnisse: List<Bewertungsmodelle.Ergebnis>, val gesamt: Bewertungsmodelle.Gesamt?,
    val waage: BullBear.Waage?, val abschluesse: List<Qualitaet.Jahr>,
    val erweitert: Bewertungsmodelle085.Stand,
    // Additional data still missing (ModellDaten.vorlaeufig)
    val vorlaeufig: Boolean = false,
) {
    // Dispersion and "Uneinheitlich" (inconsistent) from the same values as median and range (Bewertungsmodelle085.auswerten), also in the report
    val streuFaktor: Double? by lazy {
        Bewertungsmodelle085.spreadOf(gesamt, Bewertungsmodelle085.combinedValues(ergebnisse, erweitert, lage.eingabe.gattung))
    }
    val uneinheitlich: Boolean get() = Bewertungsmodelle085.isInconsistent(gesamt, streuFaktor)
}

// [0.90] Rate and premium of the central cost rate for a stock, loaded in the background; null until the response
@Composable
internal fun rememberCapitalEnvironment(state: AppState, handelsWaehrung: String): KapitalUmfeld? {
    val u by androidx.compose.runtime.produceState<KapitalUmfeld?>(null, handelsWaehrung) { value = rethrowCancellation { state.capitalEnvironment(handelsWaehrung) }.getOrNull() }
    return u
}

private val laenderPraemieDatei: LaenderPraemie.Datei? by lazy {
    runCatching { LaenderPraemie.readFrom(app.tryfolio.market.Daten.text(LaenderPraemie.DATEI)) }.getOrNull()
}

internal fun countryPremiumFor(land: String): Double {
    val iso3 = Bewertungsmodelle085.countryToIso3(land) ?: return 0.0
    return laenderPraemieDatei?.let { LaenderPraemie.forItem(it, iso3)?.laenderPraemie } ?: 0.0
}

// [0.90] SEC reference dates (only US companies in dollars with a contact identifier) for the model's EV/EBITDA history; null without
// identifier, without SEC reports or outside the USA. The series are already in the cache of the card "Bewertung gegen die eigene
// Geschichte".
private suspend fun secBasesFor(state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, jahre: List<Qualitaet.Jahr>): List<Historie078.Basis>? {
    val kennung = app.tryfolio.market.SecInsider.identifierOf(state.settingsFlow.value.secKontakt) ?: return null
    if (quote?.nativeCurrency != "USD" || symbol.contains('.')) return null
    val bericht = p.financialCurrency.ifBlank { jahre.lastOrNull()?.waehrung.orEmpty() }.ifBlank { "USD" }
    if (bericht != "USD") return null
    val splits = runCatching { state.market.splits(symbol) }.getOrNull().orEmpty()
    return app.tryfolio.market.Historie078Abruf.secSeries(symbol, kennung, splits, "USD")?.basen?.takeIf { it.isNotEmpty() }
}

// [0.90] The one place that loads the models' additional data: page, report (dossier) and finder call it so that all calculate the same
// input (rates, prices, SEC reference dates and dividends concurrently; if a source hangs, the models calculate without it after twenty
// seconds). schlank: without history bands and without SEC reference dates (finder list: hundreds of securities, no heavy fetch per
// security; their median then follows the annual statements) neu: a preliminary state in memory does not count, the sources are asked once
// more (reloading of the open page)
internal suspend fun loadModelData(
    state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, j: List<Qualitaet.Jahr>, schlank: Boolean = false, neu: Boolean = false,
): ModellDaten {
    val roh = if (schlank) loadModelRawData(state, symbol, quote, p, j, schlank = true)
    else (ModellRohSpeicher.fetchOrGet(symbol) as? ModellRoh)?.takeIf { it.vollstaendig || !neu } ?: sharedModelRawData(state, symbol, quote, p, j)
    return modelDataFrom(state, symbol, p, j, roh, vereinfacht = schlank && roh.baender.isEmpty())
}

// The last complete state of the security (at most one day old), without fetching the sources; null without it
internal suspend fun modelDataFromLastState(state: AppState, symbol: String, p: MarketApi.Profile, j: List<Qualitaet.Jahr>): ModellDaten? =
    ModellRohSpeicher.lastCompleteModelData(symbol)?.let { modelDataFrom(state, symbol, p, j, it, vereinfacht = false) }

private suspend fun modelDataFrom(state: AppState, symbol: String, p: MarketApi.Profile, j: List<Qualitaet.Jahr>, roh: ModellRoh, vereinfacht: Boolean): ModellDaten {
    val aktien = p.mehr.aktien.takeIf { it > 0 } ?: j.lastOrNull()?.aktien
    val splits = if (GewinnSchnitt.isSplitSuspected(j, aktien)) rethrowCancellation { state.market.splits(symbol) }.getOrNull().orEmpty() else emptyList()
    return ModellDaten(
        null, roh.kurse, splits, roh.zins, state.chosenErp(), state.residualPersistence(), state.bazinTarget(), roh.sec.orEmpty(), roh.sec != null, state.sbcMode(),
        roh.div?.first, roh.div?.second, roh.div?.third, roh.baender, vereinfacht = vereinfacht, vorlaeufig = !roh.vollstaendig,
    )
}

// One full fetch per security: page, dossier and reload wait for the same one. It keeps running in the app scope even if the page is
// left beforehand; otherwise the many requests to the SEC would start over at the next opening.
private val modellFlug = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<ModellRoh>>()

private suspend fun sharedModelRawData(state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, j: List<Qualitaet.Jahr>): ModellRoh {
    val neu = state.inAppScope {
        try {
            val geladen = loadModelRawData(state, symbol, quote, p, j, schlank = false)
            // If a source failed, the last complete state continues to apply instead of models disappearing
            (if (geladen.vollstaendig) geladen else ModellRohSpeicher.lastCompleteModelData(symbol) ?: geladen).also {
                if (it === geladen) ModellRohSpeicher.rememberIt(symbol, it)
            }
        } finally { modellFlug.remove(symbol) }
    }
    val laufend = modellFlug.putIfAbsent(symbol, neu)
    if (laufend == null) neu.start() else neu.cancel()
    return (laufend ?: neu).await()
}

private suspend fun loadModelRawData(
    state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, j: List<Qualitaet.Jahr>, schlank: Boolean,
): ModellRoh = kotlinx.coroutines.coroutineScope {
    // Bands of own history: the same function as the card in the Finanzen sheet (loadRanges), so that model and page state one median
    val bj = async<Map<Historie078.Art, Historie078.Spanne>> {
        if (schlank) SpannenSpeicher.fetchOrGet(symbol).orEmpty() else kotlinx.coroutines.withTimeoutOrNull(90_000L) {
            val q = quote ?: return@withTimeoutOrNull null
            rethrowCancellation { loadRanges(state, symbol, q, p, state.settingsFlow.value.secKontakt, j) }.getOrNull()
        }.also { if (it == null) SpannenAusfall.reportIt(symbol, true) }?.associate { it.art to it.spanne }.orEmpty()
    }
    val z = async { kotlinx.coroutines.withTimeoutOrNull(20_000L) { rethrowCancellation { state.riskFreeRateFor(quote?.nativeCurrency.orEmpty()) }.getOrNull() } }
    val k0 = async { kotlinx.coroutines.withTimeoutOrNull(20_000L) { rethrowCancellation { state.nativePrices(symbol) }.getOrNull().orEmpty() }.orEmpty() }
    // Response of the SEC reference dates; false if the time limit kicked in
    var secFertig = schlank
    val s = async {
        if (schlank) null else kotlinx.coroutines.withTimeoutOrNull(90_000L) { rethrowCancellation { secBasesFor(state, symbol, quote, p, j) }.getOrNull().also { secFertig = true } }
    }
    // [0.90] The SEC reference dates go back to 2009, the daily prices (nativePrices) only six years: EV/EBIT, EV/FCF and P/FFO thus only got
    // reference dates of the last six years, for Exxon (loss year 2020) 5.75 years, and counted as too short (secondary value). With an SEC
    // series the whole price series applies (the same as in the page's band).
    val k = async {
        val kurz = k0.await()
        if (s.await() == null) kurz
        else kotlinx.coroutines.withTimeoutOrNull(20_000L) { rethrowCancellation { state.fullPriceHistory(symbol) }.getOrNull().orEmpty() }?.takeIf { it.size > kurz.size } ?: kurz
    }
    // Dividend ex-dates (whole history): consecutive calendar years for Weiss and the sum of the last twelve months
    val d = async {
        if (p.dividendYield <= 0.0 && p.dividendRate <= 0.0) null else kotlinx.coroutines.withTimeoutOrNull(20_000L) {
            rethrowCancellation { state.market.fullDividendsNative(symbol, "1mo") }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { l ->
                val jetzt = System.currentTimeMillis()
                Triple(
                    app.tryfolio.engine.Bewertungsmodelle090Paket4.consecutiveYears(l.map { it.exDate }, jetzt),
                    l.filter { it.exDate > jetzt - 365L * 86_400_000L && it.exDate <= jetzt }.sumOf { it.amount }.takeIf { it > 0.0 },
                    app.tryfolio.engine.Analysis.dividends(l).growth,
                )
            }
        }
    }
    val (zins, kurse, sec, div) = Quad(z.await(), k.await(), s.await(), d.await())
    val baender = bj.await()
    val fehlt = app.tryfolio.engine.Modelldatenlage.failedSources(
        zinsAusgefallen = zins == null,
        kurseLeer = kurse.isEmpty(),
        geschichteAusgefallen = schlank || SpannenAusfall.wasRangeLoaded(symbol),
        secAusgefallen = schlank || !secFertig || (sec == null && app.tryfolio.market.Historie078Abruf.hasSecFailed(symbol)),
        dividendenAusgefallen = div == null && (p.dividendYield > 0.0 || p.dividendRate > 0.0),
    )
    // A state with failed history does not replace good bands
    if (!schlank && (fehlt.isEmpty() || SpannenSpeicher.fetchOrGet(symbol) == null)) SpannenSpeicher.rememberIt(symbol, baender)
    ModellRoh(zins, kurse, sec, div, baender, vollstaendig = fehlt.isEmpty())
}

@Composable
internal fun rememberModelState(
    state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung, merker: SeitenMerker?,
): ModellStand? {
    val p = profile ?: return null
    var jahre by remembered<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
    var keineAbschluesse by remembered(merker, "mod/keineAbschluesse") { false }
    // If the source does not respond, that is not an empty list: try again, otherwise the models would stay away until the page is left
    LaunchedEffect(symbol) {
        for (pause in longArrayOf(0L) + Modelldatenlage.ABSCHLUESSE_MS) {
            if (!jahre.isNullOrEmpty()) break
            kotlinx.coroutines.delay(pause)
            val antwort = rethrowCancellation { state.annualStatementsOrNull(symbol) }.getOrNull()
            if (antwort != null) {
                if (jahre.isNullOrEmpty()) jahre = antwort
                keineAbschluesse = antwort.isEmpty()
                break
            }
        }
    }
    var daten by remembered<ModellDaten?>(merker, "mod/daten") { null }
    var stabil by remembered(merker, "mod/stabil") { false }
    val bereit = rememberModelsStable(merker, symbol)
    // [0.90] The industry P/E (industries file) belongs to the stable state: if the file only loaded after the additional data, one model (P/E against the industry) arrived a second later
    // and the median jumped (5 to 6 models); wait at most three seconds from calling the page, without the file it calculates without it
    val damodaran = LangeLageDaten.damodaran.rememberFileData()
    val damodaranFrist = rememberDeadlineExpired("damodaran" to symbol, 3_000L)
    val seitenStart = remember(symbol) { System.currentTimeMillis() }
    val j = jahre
    LaunchedEffect(symbol, keineAbschluesse) { if (keineAbschluesse) stabil = true }
    LaunchedEffect(symbol, j) {
        if (j.isNullOrEmpty() || daten != null) return@LaunchedEffect
        // [0.81] Signals at the top and section at the bottom both call this function: loading happens once per page (in the page scope)
        // [0.90] Two stages (first without bands and SEC reference dates, then with them, cold up to one minute). The page shows the full state as soon as it is there, for at most
        // MODELL_FRIST_MS; after that the first one, and if the full state arrives later, the display is updated to it exactly once (stable afterwards). If it is already in memory
        // (also filled by the dossier), it is there immediately. The dossier always takes the full state; the page follows. Before that row and section show their placeholder.
        val laden: suspend () -> Unit = {
            if (ModellRohSpeicher.hasModelData(symbol)) {
                daten = loadModelData(state, symbol, quote, p, j)
                stabil = true
            } else {
                val start = seitenStart
                val letzter = modelDataFromLastState(state, symbol, p, j)
                daten = letzter ?: loadModelData(state, symbol, quote, p, j, schlank = true)
                if (letzter != null) stabil = true
                kotlinx.coroutines.coroutineScope {
                    val voll = async { rethrowCancellation { loadModelData(state, symbol, quote, p, j) }.getOrNull() }
                    val rest = (MODELL_FRIST_MS - (System.currentTimeMillis() - start)).coerceAtLeast(0L)
                    kotlinx.coroutines.withTimeoutOrNull(rest) { voll.await() }?.let { daten = it }
                    stabil = true
                    // The late switch to the full state; until then the display is marked as preliminary
                    voll.await()?.let { daten = it }
                }
                // If a source failed, the open page asks it again with growing pauses
                for (pause in Modelldatenlage.NACHLADEN_MS) {
                    if (daten?.vorlaeufig != true) break
                    kotlinx.coroutines.delay(pause)
                    rethrowCancellation { loadModelData(state, symbol, quote, p, j, neu = true) }.getOrNull()?.let { daten = it }
                }
            }
        }
        if (merker != null) merker.startOnce("mod/daten/laden/$symbol") { laden() } else laden()
    }
    // Before the stable state it calculates and shows nothing (placeholder in the signal row, no section)
    if (!bereit || (damodaran == null && !damodaranFrist)) return null
    val brancheKgv = remember(damodaran, p.industry) { damodaran?.let { d -> Damodaran.sectorOf(d, p.industry)?.werte?.lastOrNull() } }
    val abschluesse = j?.takeIf { it.isNotEmpty() } ?: return null
    val d = daten ?: return null
    val risikofrei = state.riskFree * 100.0
    // Balance from the pros and cons of the same page (OpportunitiesAndRisks stores it in the memo); without a balance the basic thresholds
    val waage = merker?.zustand<BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }?.value
    // [0.81] Signals at the top and section at the bottom need the same models: calculation happens once per input (in the page memo), not
    // on each of the two calls and not on every composition of the page
    val laenderPraemie = remember(p.country) { countryPremiumFor(p.country) }
    val eingaben = listOf(p, quote?.nativePrice, quote?.peRatio, quote?.nativeCurrency, abschluesse, d, seite, risikofrei, brancheKgv, waage?.wert, laenderPraemie, d.zins?.wert, d.erp, d.residualBleibt)
    val rechne = {
        val l = modelInput(p, quote, abschluesse, seite, risikofrei, d, brancheKgv, laenderPraemie)
        // One source for set of models, median and verdict: the same function as in the report and in the finder
        val aus = Bewertungsmodelle085.evaluate(l.eingabe, waage?.wert, areMetricsMissing(p, quote))
        ModellStand(l, aus.basis, aus.gesamt, waage, abschluesse, aus.erweitert, vorlaeufig = d.vorlaeufig)
    }
    val stand = if (merker != null) merker.computed("mod/stand", eingaben, rechne) else remember(*eingaben.toTypedArray()) { rechne() }
    val gesamt = stand.gesamt
    // [0.81] Without an overall value the section is omitted, unless models were dropped as implausible (then the reason is shown) or there are models
    // with a value that are not enough for a verdict (fewer than four, [0.90]): then their values and secondary values are shown without assessment
    if (gesamt == null && stand.ergebnisse.none { it.grund == Bewertungsmodelle.Grund.UNPLAUSIBEL } &&
        stand.erweitert.modelle.none { it.grund == Bewertungsmodelle085.Grund.UNPLAUSIBEL } && shortSeries(stand).isEmpty() &&
        stand.ergebnisse.none { it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 } && stand.erweitert.modelle.none { it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 }
    ) return null
    return stand
}

@Composable
internal fun ValuationModelsSection(
    state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung, merker: SeitenMerker?,
) {
    val p = profile ?: return
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    val stand = rememberModelState(state, symbol, quote, profile, seite, merker) ?: return
    ValuationModelsView(stand, symbol, quote, p, seite, merker, fx) { zu -> BalanceSheetSheet(state, symbol, name, quote, profile, zu) }
}

// [0.90] A list row without assessment (too few models): name, value, note and the sheet with the assumptions
private class NullZeile(val name: String, val wert: String, val hint: String, val klick: () -> Unit)

// Rendering of the section from the finished state of the models. Separated from loading the numbers so that the screenshot tests show it without
// AppState with fixed data; bilanzBlatt is the sheet of the balance sheet check (needs the AppState).
@Composable
internal fun ValuationModelsView(
    stand: ModellStand, symbol: String, quote: Quote?, p: MarketApi.Profile, seite: SeitenWaehrung, merker: SeitenMerker?,
    fx: Map<String, Double>, jetzt: Long = 0L, bilanzBlatt: @Composable (zu: () -> Unit) -> Unit,
) {
    val abschluesse = stand.abschluesse
    val lage = stand.lage
    val ergebnisse = stand.ergebnisse
    val waage = stand.waage
    val gesamt = stand.gesamt
    val bericht = lage.bericht
    if (gesamt == null) {
        // No assessment: too few counting models (below Bewertungsmodelle.SPANNE_MIN_MODELLE) or values that do not match the price.
        // The models and secondary values are shown with their values; a median exists only as information (infoMedian), never as a verdict.
        val unplausibel = ergebnisse.any { it.grund == Bewertungsmodelle.Grund.UNPLAUSIBEL } || stand.erweitert.modelle.any { it.grund == Bewertungsmodelle085.Grund.UNPLAUSIBEL }
        val zaehlWerte = remember(ergebnisse, stand.erweitert, lage.eingabe.gattung) { Bewertungsmodelle085.combinedValues(ergebnisse, stand.erweitert, lage.eingabe.gattung) }
        val zuWenig = !unplausibel && zaehlWerte.size < Bewertungsmodelle.SPANNE_MIN_MODELLE
        val ersetztNull = remember(stand.erweitert, lage.eingabe.gattung) { Bewertungsmodelle085.replacedModels(stand.erweitert, lage.eingabe.gattung) }
        var infoNull by remember(symbol) { mutableStateOf<Bewertungsmodelle.Ergebnis?>(null) }
        var infoNull085 by remember(symbol) { mutableStateOf<Bewertungsmodelle085.Ergebnis?>(null) }
        CompanySection(
            bmText("titel"), KernZeile(listOf(KernTeil(if (zuWenig) bm090Text("zuwenig.kern") else bmText("ohneGesamt.kern"))), KernTeil(bmText("keineBeratung"))), bmText("info"), companySectionOpenState(merker, "modelle"), titelGross = true,
        ) {
            PreliminaryNote(stand)
            val kurzeZeilen = shortSeries(stand)
            // [0.90] Too few counting models: the sentence names the number, the minimum and, if short series are the reason, this reason
            Text(
                when {
                    zuWenig -> bm090Text("zuwenig.satz", Fmt.num(zaehlWerte.size.toDouble(), 0), Fmt.num(Bewertungsmodelle.SPANNE_MIN_MODELLE.toDouble(), 0)) +
                        (if (kurzeZeilen.isNotEmpty()) " " + bm090Text("kurz.grund", Fmt.num(app.tryfolio.engine.Bewertungsrouter.HISTORIE_JAHRE_MIN.toDouble(), 0)) else "")
                    else -> bmText("ohneGesamt.satz")
                },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
            )
            // Median for information only, with the number of models; without assessment, range and price target
            Bewertungsmodelle.infoMedian(zaehlWerte)?.takeIf { zuWenig }?.let { m ->
                Text(
                    bm090Text("zuwenig.median", Fmt.num(zaehlWerte.size.toDouble(), 0), seite.amountFor(m, bericht)),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
                )
            }
            val kurzeNamen = kurzeZeilen.map { it.first }.toSet()
            // Models with a value: counting ones (hint "zaehlt") and secondary values (hint "Nebenwert"), each without a verdict per row; a tap opens the sheet with the assumptions
            val mitWertZeilen = if (unplausibel) emptyList() else {
                ergebnisse.filter { it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 && bmText("m." + it.modell.name) !in kurzeNamen }.map { e ->
                    val zaehlt = e.modell.gesamt && e.modell !in ersetztNull
                    NullZeile(bmText("m." + e.modell.name), seite.amountFor(e.wertJeAktie!!, bericht), bm090Text(if (zaehlt) "kurz.zaehlt" else "zuwenig.nebenwert")) { infoNull = e }
                } + stand.erweitert.modelle.filter { it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 && bm085Text("m." + it.modell.name) !in kurzeNamen }.map { e ->
                    NullZeile(bm085Text("m." + e.modell.name), seite.amountFor(e.wertJeAktie!!, bericht), bm090Text(if (e.zaehlt) "kurz.zaehlt" else "zuwenig.nebenwert")) { infoNull085 = e }
                }
            }
            val ohneWert = ergebnisse.filter { !it.anwendbar && it.grund != Bewertungsmodelle.Grund.BANK && it.grund != Bewertungsmodelle.Grund.REIT }
            var zeile = 0
            ohneWert.forEach { e ->
                if (zeile++ > 0) SeparatorLine()
                KeyValueRow(bmText("m." + e.modell.name), "–", hint = e.grund?.let { bmText("g." + it.name) }, titel = true)
            }
            mitWertZeilen.forEach { z ->
                if (zeile++ > 0) SeparatorLine()
                KeyValueRow(z.name, z.wert, hint = z.hint, titel = true, onClick = z.klick)
            }
            kurzeZeilen.forEach { (name, jahre) ->
                if (zeile++ > 0) SeparatorLine()
                KeyValueRow(name, "–", hint = bm090Text("kurz.hint", Fmt.num(jahre, 0), Fmt.num(app.tryfolio.engine.Bewertungsrouter.HISTORIE_JAHRE_MIN, 0)), titel = true)
            }
        }
        infoNull?.let { e ->
            val sb = modelProfile(e.modell)
            MarketInfoSheet(bmText("m." + e.modell.name), modelInfo(e, bericht, seite, lage.eingabe.kurs, e.modell in ersetztNull), sb, steckbriefName = sb == "bewertung_eigen") { infoNull = null }
        }
        infoNull085?.let { e ->
            MarketInfoSheet(bm085Text("m." + e.modell.name), modelInfo085(e, bericht, seite, lage.eingabe.kurs)) { infoNull085 = null }
        }
        return
    }
    val kurs = lage.eingabe.kurs
    val erweitert = stand.erweitert
    // [0.90] Base models that a counting additional model replaces in the range (bank: excess return instead of residual income): they stay visible as secondary values
    val ersetzt = remember(erweitert, lage.eingabe.gattung) { Bewertungsmodelle085.replacedModels(erweitert, lage.eingabe.gattung) }
    var zusatzInfo by remember(symbol) { mutableStateOf<String?>(null) }
    val werte = remember(ergebnisse, erweitert, lage.eingabe.gattung) {
        Bewertungsmodelle085.combinedValues(ergebnisse, erweitert, lage.eingabe.gattung)
    }
    val pruefung = remember(abschluesse, p, quote?.marketCap, fx, bericht) {
        Bewertungsmodelle.qualityCheck(abschluesse, marketCapInReportCurrency(bericht, p, quote, fx), p.sector, p.industry, seite.nach("USD").convertAmount(1.0, bericht).takeIf { it.second == "USD" }?.first)
    }

    // Core statement: assessment, rating by the fixed rules and price target, below it the notice clearly visible
    // Own calculation and analyst consensus are shown separately and with source: „Fair bewertet“ is the verdict of the models,
    // „Raten zum Kauf“ the analysts' opinion. The rating by rules and balance is in the row below.
    val analystenRichtung = app.tryfolio.engine.AnalystenAnzeige.directionOf(p.recommendation)
    val analystenLage = app.tryfolio.engine.SignalUeberblick.analystSituation(analystenRichtung, p.analystCount)
    val kern = KernZeile(
        listOfNotNull(
            gesamt.einordnung?.let { KernTeil(Widerspruch081Texte.t("w.kern.modelle", if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("ein.uneinheitlich") else bmText("ein." + it.name))) },
            if (analystenLage != null) KernTeil(
                Widerspruch081Texte.t(
                    "w.kern.analysten",
                    Verstaendnis081Texte.t(when (analystenRichtung) { 1 -> "sb.an.kaufen"; 0 -> "sb.an.halten"; else -> "sb.an.verkaufen" }),
                ),
            ) else null,
            KernTeil(bmText("kursziel", seite.amountFor(gesamt.kursziel, bericht))),
        ),
        KernTeil(bmText("keineBeratung")),
    )
    var infoBlatt by remember(symbol) { mutableStateOf<Bewertungsmodelle.Ergebnis?>(null) }
    var infoBlatt085 by remember(symbol) { mutableStateOf<Bewertungsmodelle085.Ergebnis?>(null) }
    var bilanz by remember(symbol) { mutableStateOf(false) }
    var herleitungBlatt by remember(symbol) { mutableStateOf(false) }
    var grenzenBlatt by remember(symbol) { mutableStateOf(false) }
    val de = I18n.lang == Lang.DE
    CompanySection(bmText("titel"), kern, bmText("info"), companySectionOpenState(merker, "modelle"), titelGross = true) {
        PreliminaryNote(stand)
        // Rating: a tap explains the rules with their thresholds and the balance
        gesamt.einstufung?.let { st ->
            InfoValueRow(
                Widerspruch081Texte.t("w.stufe"), if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("ein.uneinheitlich") else bmText("stufe." + st.name), bmText("stufeZeile"),
                bmText(
                    "regel", Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0),
                    Fmt.num(Bewertungsmodelle.WAAGE_SCHIEBT, 0), BewertungsmodelleTexte.balanceNumber(Bewertungsmodelle.WAAGE_FALLE),
                    Fmt.pct(Bewertungsmodelle.USUAL_ABOVE, 0),
                ) + "\n\n" + app.tryfolio.i18n.Bewertung086Texte.t("regel.spanne", Fmt.pct(Bewertungsmodelle.SPANNE_MARGE_MIN, 0)) +
                    "\n\n" + app.tryfolio.i18n.Bewertung086Texte.t("regel.uneinheitlich", Fmt.num(Bewertungsmodelle085.STREUUNG_UNEINHEITLICH, 0), Fmt.num(app.tryfolio.engine.Runde17x.QUARTIL_UNEINHEITLICH, 0)),
            )
            // Uncertainty level by number of models, number of families and spread, a short line below the rating
            uncertaintyText(gesamt)?.let { u ->
                Text(
                    u, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
                )
            }
        }
        Text(
            bmText("keineBeratung"), style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
        )
        // Calculation path with this stock's numbers and the limits of the method, both as a sheet
        if (gesamt.herleitung != null) {
            TrafficLightRow(bmText("herl.titel"), null, BewertungsmodelleTexte.shortDerivation(de, gesamt) { Fmt.signedPct(it, 0) }.orEmpty()) { herleitungBlatt = true }
        }
        TrafficLightRow(bmText("grenzen.titel"), null, if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("grenze.uneinheitlich") else BewertungsmodelleTexte.shortLimitText(de, gesamt.einordnung)) { grenzenBlatt = true }
        medianSentence(gesamt, bericht, seite)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) }
        ValuationRangeBar(gesamt, kurs, werte, kurs?.let { seite.amountFor(it, bericht) })
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(app.tryfolio.i18n.Bewertung086Texte.t("bal.tief", seite.amountFor(werte.first(), bericht)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Text(app.tryfolio.i18n.Bewertung086Texte.t("bal.hoch", seite.amountFor(werte.last(), bericht)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        val unter = listOfNotNull(
            gesamt.ueberKurs?.let { bmText("kern.ueber", it.toString(), gesamt.anzahl.toString()) } ?: bmText("kern.ohneKurs", gesamt.anzahl.toString()),
            if (gesamt.anzahl >= Bewertungsmodelle.VIERTEL_AB) app.tryfolio.i18n.Bewertung086Texte.t("kern.haelfte", seite.amountFor(gesamt.unten, bericht), seite.amountFor(gesamt.oben, bericht))
                else bmText("kern.spanne", seite.amountFor(gesamt.unten, bericht), seite.amountFor(gesamt.oben, bericht)),
            gesamt.lage?.let { if (gesamt.anzahl >= Bewertungsmodelle.VIERTEL_AB) app.tryfolio.i18n.Bewertung086Texte.t("lage." + it.name) else bmText("lage." + it.name) },
            bmText("streuung", Fmt.pct(gesamt.streuung, 0)),
            bmText("gattung." + lage.eingabe.gattung.name).takeIf { lage.eingabe.gattung != Bewertungsmodelle.Gattung.NORMAL },
        ).joinToString(PUNKT)
        DotSeparatedText(unter, Modifier.padding(horizontal = 20.dp).padding(top = 6.dp))

        val mitWert = ergebnisse.filter { it.anwendbar && it.wertJeAktie != null }
        val fehlt = ergebnisse.filter { !it.anwendbar && it.grund != Bewertungsmodelle.Grund.BANK && it.grund != Bewertungsmodelle.Grund.REIT }
        // The ratings of the rows are verdicts: the notice is right next to them
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) { IntermediateHeading(bmText("kopf.modelle")) }
            Text(
                bmText("keineBeratung"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 20.dp, bottom = 4.dp),
            )
        }
        val kursText = kurs?.let { seite.amountFor(it, bericht) }
        mitWert.forEachIndexed { i, e ->
            if (i > 0) SeparatorLine()
            val v = e.wertJeAktie ?: return@forEachIndexed
            val istErsetzt = e.modell in ersetzt
            ModellZeile(
                // The percentage next to the arrow is the same margin of safety as in the sheet and in the rating (round 8b, 972)
                bmText("m." + e.modell.name), seite.amountFor(v, bericht), v, kurs, kursText, Bewertungsmodelle.safetyMarginPerModel(v, kurs),
                if (istErsetzt) null else Bewertungsmodelle.classificationPerModel(e.modell, v, kurs), !e.modell.gesamt && !istErsetzt,
                if (e.modell == Bewertungsmodelle.Modell.GRAHAM_FORMEL || istErsetzt) bmText("nebenwert") else null,
            ) { infoBlatt = e }
            // [0.90] How the DCF comes about: terminal value share, matrix, exit multiples, reinvestment (expandable, remembered per security)
            if (e.modell == Bewertungsmodelle.Modell.DCF && !istErsetzt) erweitert.zusatz.dcf?.let { t ->
                SeparatorLine()
                DcfDetail(t, symbol, kurs, bericht, seite, lage.eingabe.erp)
            }
            // [0.90] Franchise value (earnings power value minus rough replacement cost) as an explanatory line below the earnings power value
            if (e.modell == Bewertungsmodelle.Modell.EPV) erweitert.zusatz.franchise?.let { f ->
                SeparatorLine()
                KeyValueRow(
                    bm090Text("fv.titel"), if (f.franchise > 0.0) bm090Text("fv.wert", seite.amountFor(f.franchise, bericht)) else bm090Text("fv.keine"),
                    hint = bm090Text("fv.hint", seite.amountFor(f.epv, bericht), seite.amountFor(f.arv, bericht)), titel = true, onClick = { zusatzInfo = "fv" },
                )
            }
        }
        val mitWert085 = erweitert.modelle.filter { it.anwendbar && it.wertJeAktie != null }
        // [0.90] Secondary values without a value (Bazin, Rankia, justified P/B, book value without AOCI) are not in the list of missing models
        val fehlt085 = erweitert.modelle.filter {
            !it.anwendbar && it.grund != Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG && it.grund != Bewertungsmodelle085.Grund.KEIN_SAAS &&
                it.modell !in Bewertungsmodelle090.OHNE_FEHLZEILE
        }
        if (mitWert085.isNotEmpty()) {
            IntermediateHeading(bm085Text("kopf.neu"))
            mitWert085.forEachIndexed { i, e ->
                if (i > 0) SeparatorLine()
                val v = e.wertJeAktie ?: return@forEachIndexed
                val stufe = if (!e.zaehlt) null else Bewertungsmodelle.safetyMarginPerModel(v, kurs)?.let { Bewertungsmodelle.classificationFor(Bewertungsmodelle.ratingFor(it)) }
                ModellZeile(
                    bm085Text("m." + e.modell.name), seite.amountFor(v, bericht), v, kurs, kursText, Bewertungsmodelle.safetyMarginPerModel(v, kurs),
                    stufe, !e.zaehlt, if (!e.zaehlt) bm085Text(if (e.nebenwert) "nebenwert" else "orientierung") else null,
                ) { infoBlatt085 = e }
            }
        }
        val zu = erweitert.zusatz
        val hatVertiefung = erweitert.fcfReverseDcf != null || erweitert.evaAnalyse != null || erweitert.shareholderYield != null || erweitert.ruleOf40 != null ||
            zu.szenario != null || zu.bank != null || zu.kiyohara != null || zu.capex != null || zu.rendite != null || zu.ruleOfX != null
        if (hatVertiefung) {
            IntermediateHeading(bm085Text("kopf.kennzahlen"))
            var zIdx = 0
            erweitert.fcfReverseDcf?.let { f ->
                if (zIdx++ > 0) SeparatorLine()
                KeyValueRow(
                    bm085Text("d.fcfRev.titel"),
                    bm085Text("d.fcfRev.wert", Fmt.signedPct(f.implizitesWachstum, 1)),
                    hint = bm085Text("d.fcfRev.hint", Fmt.pct(f.fcfYieldEv, 1), Fmt.num(f.evFcf, 1) + "×", Fmt.pct(f.wacc, 1)),
                    titel = true,
                )
            }
            erweitert.evaAnalyse?.let { ev ->
                if (zIdx++ > 0) SeparatorLine()
                val lageText = bm085Text(if (ev.wertschaffend) "d.eva.wertschaffend" else "d.eva.vernichtend")
                KeyValueRow(
                    bm085Text("d.eva.titel"),
                    bm085Text("d.eva.wert", Fmt.signedPct(ev.spread, 1)),
                    hint = bm085Text("d.eva.hint", Fmt.pct(ev.roic, 1), Fmt.pct(ev.wacc, 1)) + PUNKT + lageText,
                    titel = true,
                )
            }
            erweitert.shareholderYield?.let { sy ->
                if (zIdx++ > 0) SeparatorLine()
                val chowder = sy.chowder?.let { PUNKT + bm085Text("d.tsy.chowder", Fmt.pct(it, 1)) }.orEmpty()
                KeyValueRow(
                    bm085Text("d.tsy.titel"),
                    bm085Text("d.tsy.wert", Fmt.pct(sy.gesamtRendite, 1)),
                    hint = bm085Text("d.tsy.hint", Fmt.pct(sy.dividendenRendite, 1), Fmt.pct(sy.rueckkaufRendite, 1)) + chowder,
                    titel = true,
                )
            }
            erweitert.ruleOf40?.let { r40 ->
                if (zIdx++ > 0) SeparatorLine()
                KeyValueRow(
                    bm085Text("d.r40.titel"),
                    bm085Text("d.r40.wert", Fmt.pct(r40.punktzahl, 0)),
                    hint = bm085Text("d.r40.hint", Fmt.signedPct(r40.umsatzWachstum, 0), Fmt.pct(r40.marge, 0)) + PUNKT + bm085Text("d.r40." + r40.stufe.name),
                    titel = true,
                )
            }
            // [0.90] Rows without a range value: scenario DCF, P/TBV against ROTCE, P/PPNR, net cash after Kiyohara, EV/(EBITDA minus capex)
            zu.szenario?.let { s ->
                if (zIdx++ > 0) SeparatorLine()
                KeyValueRow(
                    bm090Text("sz.titel"), bm090Text("sz.wert", seite.amountFor(s.baer, bericht), seite.amountFor(s.bulle, bericht)),
                    hint = bm090Text("sz.hint", seite.amountFor(s.baer, bericht), seite.amountFor(s.basis, bericht), seite.amountFor(s.bulle, bericht), Fmt.num(s.streuung, 0)),
                    titel = true, onClick = { zusatzInfo = "sz" },
                )
            }
            zu.bank?.let { b ->
                if (b.ptbv != null || b.rotce != null) {
                    if (zIdx++ > 0) SeparatorLine()
                    val wert = when {
                        b.ptbv != null && b.rotce != null -> bm090Text("bk.ptbv.wert", Fmt.num(b.ptbv, 1), Fmt.num(b.rotce, 1))
                        b.ptbv != null -> bm090Text("bk.ptbv.nurptbv", Fmt.num(b.ptbv, 1))
                        else -> bm090Text("bk.ptbv.nurrotce", Fmt.num(b.rotce ?: 0.0, 1))
                    }
                    KeyValueRow(bm090Text("bk.ptbv.titel"), wert, hint = bm090Text("bk.ptbv.hint", Fmt.num(b.kapitalkosten, 1)), titel = true, onClick = { zusatzInfo = "bk.ptbv" })
                }
                b.pPpnr?.let { p2 ->
                    if (zIdx++ > 0) SeparatorLine()
                    KeyValueRow(bm090Text("bk.ppnr.titel"), bm090Text("bk.ppnr.wert", Fmt.num(p2, 1)), hint = bm090Text("bk.ppnr.hint"), titel = true, onClick = { zusatzInfo = "bk.ppnr" })
                }
            }
            zu.kiyohara?.let { k ->
                if (zIdx++ > 0) SeparatorLine()
                KeyValueRow(
                    bm090Text("ki.titel"), bm090Text("ki.wert", Fmt.num(k.quote * 100.0, 0)),
                    hint = bm090Text("ki.hint") + (if (k.finanzsparte) PUNKT + bm090Text("ki.finanz") else "") + (k.cnper?.let { PUNKT + bm090Text("ki.cnper", Fmt.num(it, 1)) }.orEmpty()) + (if (k.mitWertpapieren) "" else PUNKT + bm090Text("ki.ohneWp")),
                    titel = true, onClick = { zusatzInfo = "ki" },
                )
            }
            zu.capex?.let { c ->
                if (zIdx++ > 0) SeparatorLine()
                KeyValueRow(
                    bm090Text("cx.titel"), bm090Text("cx.wert", Fmt.num(c.evEbitdaCapex, 1)),
                    hint = bm090Text("cx.hint", Fmt.num(c.evEbitda, 1), Fmt.num(c.capexAnteil, 0)), titel = true, onClick = { zusatzInfo = "cx" },
                )
            }
            // [0.90] Package 4: expected annual return (calculation of the fair value calculator) and Rule of X next to the Rule of 40, both without a range value
            zu.rendite?.let { r ->
                if (zIdx++ > 0) SeparatorLine()
                KeyValueRow(
                    bm090Text("re.titel"), bm090Text("re.wert", Fmt.num(r.rendite, 1)),
                    hint = bm090Text("re.hint", Fmt.num(r.wachstum, 1), bm090Text(if (r.analysten) "re.quelle.analysten" else "re.quelle.bisher"), Fmt.num(r.exitKgv, 1) + "×"),
                    titel = true, onClick = { zusatzInfo = "re" },
                )
            }
            zu.ruleOfX?.let { x ->
                if (zIdx++ > 0) SeparatorLine()
                KeyValueRow(
                    bm090Text("rx.titel"), bm090Text("rx.wert", Fmt.num(x.punktzahl, 0)),
                    hint = bm090Text("rx.hint", Fmt.num(x.wachstum, 0), Fmt.num(x.marge, 0)), titel = true, onClick = { zusatzInfo = "rx" },
                )
            }
        }
        if (fehlt.isNotEmpty() || fehlt085.isNotEmpty()) {
            IntermediateHeading(bmText("kopf.fehlt"))
            var fIdx = 0
            fehlt.forEach { e ->
                if (fIdx++ > 0) SeparatorLine()
                KeyValueRow(bmText("m." + e.modell.name), "–", hint = e.grund?.let { bmText("g." + it.name) }, titel = true)
            }
            fehlt085.forEach { e ->
                if (fIdx++ > 0) SeparatorLine()
                KeyValueRow(bm085Text("m." + e.modell.name), "–", hint = e.grund?.let { bm085Text("g." + it.name) }, titel = true)
            }
        }
        // Quality check next to the values: Piotroski, Altman, Beneish, Ohlson O-score; a tap opens the balance sheet sheet
        val teile = balanceSheetChecks(pruefung.piotroski, pruefung.altman, false) +
            listOfNotNull(
                pruefung.beneish?.let { bmText(if (it.auffaellig) "q.m.auffaellig" else "q.m.unauffaellig") },
                pruefung.ohlson?.let { bm085Text("d.ohlson." + it.zone.name, Fmt.pct(it.wahrscheinlichkeit * 100.0, 0)) },
                app.tryfolio.i18n.Scores090Texte.cFlag(abschluesse, p.sector, p.industry),
                bm090Text("q.altmanFinanz").takeIf { pruefung.finanzsparte },
            )
        if (teile.isNotEmpty()) {
            TrafficLightRow(bmText("q.titel"), null, teile.first(), teile.drop(1).joinToString(PUNKT).ifEmpty { null }) { bilanz = true }
        }
        DisclosureRow(
            quote?.let { it.marketTime.takeIf { m -> m > 0L } ?: it.updatedAt } ?: 0L,
            app.tryfolio.ui.ExportBauer.displayZone(symbol, quote), jetzt,
        )
    }
    infoBlatt?.let { e ->
        val sb = modelProfile(e.modell)
        MarketInfoSheet(bmText("m." + e.modell.name), modelInfo(e, bericht, seite, kurs, e.modell in ersetzt), sb, steckbriefName = sb == "bewertung_eigen") { infoBlatt = null }
    }
    infoBlatt085?.let { e ->
        MarketInfoSheet(bm085Text("m." + e.modell.name), modelInfo085(e, bericht, seite, kurs)) { infoBlatt085 = null }
    }
    zusatzInfo?.let { k ->
        val text = when (k) {
            "sz" -> bm090Text("sz.info", Fmt.num(Bewertungsmodelle090.SZENARIO_STREUUNG, 0))
            "ki" -> bm090Text("ki.info") + "\n\n" + bmText("quelle", bm090Text("ki.quelle"))
            else -> bm090Text("$k.info")
        }
        MarketInfoSheet(bm090Text("$k.titel"), text) { zusatzInfo = null }
    }
    if (herleitungBlatt) {
        val zeilen = BewertungsmodelleTexte.ratingDerivation(
            de, gesamt, seite.amountFor(gesamt.median, bericht), kurs?.let { seite.amountFor(it, bericht) } ?: "–", waage?.let { S.bbLevel(it.stufe.ordinal) },
            { Fmt.pct(it, 0) }, { Fmt.signedPct(it, 0) }, { Fmt.num(it, 1) },
            uneinheitlich = if (stand.uneinheitlich) (stand.streuFaktor ?: 0.0) to (gesamt.einstufung?.let { s -> bmText("stufe." + s.name) }.orEmpty()) else null,
        )
        MarketInfoSheet(bmText("herl.titel"), zeilen.joinToString("\n") { "• $it" } + "\n\n" + bmText("keineBeratung")) { herleitungBlatt = false }
    }
    if (grenzenBlatt) {
        MarketInfoSheet(bmText("grenzen.titel"), BewertungsmodelleTexte.boundsOf(de) { Fmt.pct(it, 0) }.joinToString("\n") { "• $it" }) { grenzenBlatt = false }
    }
    if (bilanz) bilanzBlatt { bilanz = false }
    if (ergebnisse.any { it.modell == Bewertungsmodelle.Modell.KGV_BRANCHE && it.anwendbar }) {
        ReportSources(QuelleLink("Aswath Damodaran, NYU Stern", Damodaran.SEITE))
    }
}
