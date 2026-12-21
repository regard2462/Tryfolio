package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import app.tryfolio.engine.Stabilitaet
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi

// Stability in the balance sheet view: net debt against equity, free cash flow and EBITDA, each with traffic light and thresholds.
// Without debt information nothing appears.
@Composable
internal fun StabilitySection(p: MarketApi.Profile, state: app.tryfolio.AppState? = null, symbol: String = "") {
    // Interest coverage of the last fiscal year (earnings before interest divided by interest expense), where the source states the interest expense
    val jahre by produceState<List<app.tryfolio.engine.Qualitaet.Jahr>?>(null, symbol) {
        value = if (state == null) null else runCatching { state.annualStatements(symbol) }.getOrNull()
    }
    // The free cash flow is the same as in „Alle Kennzahlen“: the last twelve months from the financial statements, otherwise the source's value
    val zeilen = remember(p, jahre) { Stabilitaet.computeFrom(p.totalDebt, p.totalCash, p.equity, jahre?.lastOrNull()?.freierCashflowLaufend ?: p.freeCashflow, p.ebitda) }
    val zins = remember(jahre) { jahre?.lastOrNull()?.let { app.tryfolio.engine.Kapitalkennzahlen.interestCoverage(it) }?.takeIf { it.isFinite() } }
    val zinsFrei = remember(jahre) { jahre?.lastOrNull()?.let { app.tryfolio.engine.Kapitalkennzahlen.isInterestFree(it) } == true }
    if (zeilen.isEmpty() && zins == null && !zinsFrei) return
    SectionHeader(S.stabTitel)
    // If cash covers the debt, there are not three identical rows "Keine Nettoschulden", but one (round 8b, 976)
    if (zeilen.isNotEmpty() && zeilen.all { it.lage == Stabilitaet.Lage.KEINE_NETTOSCHULDEN }) {
        TrafficLightRow(app.tryfolio.i18n.Runde8bTexte.t("stab.netto"), app.tryfolio.engine.Bewertungsblick.Ampel.GRUEN, S.stabKeine, app.tryfolio.i18n.Runde8bTexte.t("stab.kasse"), null)
    } else zeilen.forEach { z ->
        val satz = when (z.lage) {
            Stabilitaet.Lage.KEINE_NETTOSCHULDEN -> S.stabKeine
            Stabilitaet.Lage.NENNER_NEGATIV -> S.stabNegative(z.kennzahl.name)
            Stabilitaet.Lage.WERT -> S.stabSentence(
                z.kennzahl.name,
                when (z.kennzahl) {
                    Stabilitaet.Kennzahl.GEARING -> Fmt.pct(z.wert, 0)
                    else -> Fmt.num(z.wert, 1)
                },
            )
        }
        TrafficLightRow(S.stabName(z.kennzahl.name), z.ampel, satz, S.stabThreshold(z.kennzahl.name), null)
    }
    if (zins == null && zinsFrei) TrafficLightRow(app.tryfolio.i18n.Runde8bTexte.t("stab.zins"), app.tryfolio.engine.Bewertungsblick.Ampel.GRUEN, app.tryfolio.i18n.Runde8bTexte.t("stab.zinsFrei"), app.tryfolio.i18n.Runde8bTexte.t("stab.zinsSchwelle"), null)
    zins?.let {
        val ampel = if (it >= 5.0) app.tryfolio.engine.Bewertungsblick.Ampel.GRUEN else if (it >= 2.0) app.tryfolio.engine.Bewertungsblick.Ampel.GELB else app.tryfolio.engine.Bewertungsblick.Ampel.ROT
        TrafficLightRow(app.tryfolio.i18n.Runde8bTexte.t("stab.zins"), ampel, Fmt.num(it, 1) + "×", app.tryfolio.i18n.Runde8bTexte.t("stab.zinsSchwelle"), null)
    }
}
