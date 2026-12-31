package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Splits
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import kotlin.math.abs

// P/E on average earnings for the security page: computation in engine/GewinnSchnitt.kt, here the price in the
// reporting currency and the split list, which is only fetched when a split is suspected.
@Composable
internal fun rememberAverageEarnings(
    state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, seite: SeitenWaehrung, jahre: List<Qualitaet.Jahr>?,
): GewinnSchnitt.Ergebnis? {
    val aktien = p.mehr.aktien
    // If the current P/E is blocked (per-share figures implausible), the average of the last years is also omitted
    val gesperrt = p.jeAktieGesperrt
    var splits by remember(symbol) { mutableStateOf<List<Splits.Split>>(emptyList()) }
    val verdacht = remember(jahre, aktien) { jahre != null && GewinnSchnitt.isSplitSuspected(jahre, aktien) }
    LaunchedEffect(symbol, verdacht) {
        if (verdacht) splits = runCatching { state.market.splits(symbol) }.getOrNull().orEmpty()
    }
    val handel = quote?.nativeCurrency.orEmpty()
    val kurs = quote?.nativePrice ?: 0.0
    return remember(jahre, splits, aktien, kurs, handel, seite, p.financialCurrency, gesperrt) {
        if (gesperrt) return@remember null
        val j = jahre?.takeIf { it.isNotEmpty() } ?: return@remember null
        val bericht = j.last().waehrung.ifBlank { p.financialCurrency }.ifBlank { handel }
        val k = priceInReportCurrency(kurs, handel, bericht, seite) ?: return@remember null
        GewinnSchnitt.computeFrom(j, splits, aktien, k)
    }
}

// Price of the trading currency in the reporting currency of the earnings; null without exchange rate.
internal fun priceInReportCurrency(kurs: Double, handel: String, bericht: String, seite: SeitenWaehrung): Double? {
    if (kurs <= 0) return null
    Historie078.currencyFactor(handel, bericht)?.let { return kurs * it }
    val (v, w) = seite.nach(bericht).convertAmount(kurs, handel)
    return v.takeIf { w == bericht }
}

// One line, only if the last annual earnings deviate far from the average.
internal fun averageEarningsNote(e: GewinnSchnitt.Ergebnis?): String? {
    if (e == null || e.lage == GewinnSchnitt.Lage.GLEICH) return null
    return S.kgvAverageNote(e.letztesJahr, Fmt.pct(abs(e.abweichung), 0), e.jahre, e.lage == GewinnSchnitt.Lage.UEBER)
}
