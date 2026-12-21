package app.tryfolio

import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.Kapitalkosten
import app.tryfolio.engine.LaenderMarkt
import app.tryfolio.market.ohneAbbruch
import java.util.concurrent.ConcurrentHashMap

// [0.90] Fetches for the central cost rate (engine/Kapitalkosten.kt): risk-free rate by trading currency of the stock and
// equity risk premium. Security page, stock finder, report and bank traffic light call the same functions and therefore compute with
// the same rate. Cache in working memory, six hours.
internal object KapitalCache {
    private const val GUELTIG_MS = 6 * 3_600_000L
    private val zinsen = ConcurrentHashMap<String, Pair<Long, Kapitalkosten.Zins>>()

    fun holen(code: String, jetzt: Long): Kapitalkosten.Zins? = zinsen[code]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second
    fun merken(code: String, z: Kapitalkosten.Zins, jetzt: Long) { zinsen[code] = jetzt to z }

    val damodaran: Damodaran.Datei? by lazy { runCatching { Damodaran.lesen(app.tryfolio.market.Daten.text(Damodaran.DATEI)) }.getOrNull() }
}

// Result for one stock: risk-free rate with source and equity risk premium
internal class KapitalUmfeld(val zins: Kapitalkosten.Zins, val erp: Double)

// Country (alpha-2 code) of a currency for which FRED carries the OECD series of the ten-year yield; null otherwise
internal fun fredLandFuerWaehrung(code: String): String? =
    LaenderMarkt.WAEHRUNG.entries.firstOrNull { it.value == code && it.key in LaenderMarkt.FRED_LAENDER }?.key

// Risk-free rate in percent by trading currency (Kapitalkosten.sichererZins): USD ^TNX, EUR German Bund (ECB), FRED countries the series of the
// ten-year yield, otherwise the deposit rate of the settings as fallback. Without network or response also the fallback.
internal suspend fun AppState.sichererZinsFuer(handelsWaehrung: String): Kapitalkosten.Zins {
    val code = Kapitalkosten.waehrungsCode(handelsWaehrung)
    val jetzt = System.currentTimeMillis()
    KapitalCache.holen(code, jetzt)?.let { return it }
    val einstellung = riskFree * 100.0
    val lm = LaenderMarkt
    val tag = 24 * 3_600_000L
    val us = if (code == "USD") ohneAbbruch { market.kurseRoh(listOf("^TNX"))["^TNX"]?.price }.getOrNull() else null
    val euro = if (code == "EUR") runCatching {
        globusMarktText("ezb-rendite", lm.EZB_ADRESSE, tag, 400_000, lm::ezbKuerzen)?.let { lm.ezbLesen(it)["DE"]?.wert }
    }.getOrNull() else null
    // [0.90] Yen: first the Ministry of Finance (daily value), then the OECD series at FRED
    val amt = if (code == "JPY") runCatching {
        globusMarktText("mof-rendite", lm.MOF_ADRESSE, 6 * 3_600_000L, 100_000, lm::mofKuerzen)?.let { lm.mofLesen(it) }
            ?.takeIf { it.monat != null && it.monat >= java.time.YearMonth.now().minusMonths(2) }?.wert
    }.getOrNull() else null
    val land = amt ?: fredLandFuerWaehrung(code)?.let { a2 ->
        runCatching {
            globusMarktText("fred-$a2", lm.fredAdresse(a2, java.time.LocalDate.now().minusMonths(18)), tag, 200_000, lm::fredKuerzen)
                ?.let { lm.fredLesen(it) }
                ?.takeIf { it.monat != null && it.monat >= java.time.YearMonth.now().minusMonths(lm.FRED_MAX_MONATE) }?.wert
        }.getOrNull()
    }
    val z = Kapitalkosten.sichererZins(handelsWaehrung, Kapitalkosten.Zinsen(us, euro, land, einstellung, landAmtlich = amt != null))
    // Only a read source is remembered: the fallback is retried on the next call
    if (z.quelle != Kapitalkosten.ZinsQuelle.EINSTELLUNG) KapitalCache.merken(code, z, jetzt)
    return z
}

// Equity risk premium in percent according to the choice in the settings: fixed 5 % or the last read implied premium (Damodaran)
internal fun AppState.erpWahl(): Double {
    val modus = if (settingsFlow.value.erpDamodaran) Kapitalkosten.ErpModus.DAMODARAN else Kapitalkosten.ErpModus.FEST
    return Kapitalkosten.erp(modus, KapitalCache.damodaran?.praemie?.letzte()?.second)
}

internal suspend fun AppState.kapitalUmfeld(handelsWaehrung: String): KapitalUmfeld = KapitalUmfeld(sichererZinsFuer(handelsWaehrung), erpWahl())

// Share of the excess return in the residual income according to the setting (0.8 / 0.9 / 1.0); otherwise the default
internal fun AppState.residualBleibt(): Double =
    (settingsFlow.value.residualBleibtProzent / 100.0).takeIf { it in listOf(0.8, 0.9, 1.0) } ?: app.tryfolio.engine.Bewertungsmodelle.RESIDUAL_BLEIBT

// [0.90] Target yield of the Bazin price ceiling in percent according to the setting (5 to 8), otherwise 6
internal fun AppState.bazinZiel(): Double =
    settingsFlow.value.bazinZielProzent.takeIf { it in 5..8 }?.toDouble() ?: app.tryfolio.engine.Bewertungsmodelle090.BAZIN_ZIEL

// [0.90] Switch "SBC abziehen" (deduct SBC) of the valuation models: 0 automatic (default), 1 always, 2 never (engine/Aktienverguetung.kt)
internal fun AppState.sbcModus(): Int =
    settingsFlow.value.sbcModus.takeIf { it in 0..2 } ?: app.tryfolio.engine.Aktienverguetung.AUTO
