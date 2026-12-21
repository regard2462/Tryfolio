package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import app.tryfolio.market.FirmaEmissionen
import app.tryfolio.market.FirmaName
import app.tryfolio.i18n.FirmaFaktenTexte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

// Tonnes in short form: millions with one digit, thousands, otherwise tonnes
private fun tonnesText(t: Double): String = when {
    t >= 1e6 -> companyFactText("t.mio", Fmt.num(t / 1e6, 1))
    t >= 1e4 -> companyFactText("t.tsd", Fmt.num(t / 1e3, 0))
    t >= 1e3 -> companyFactText("t.tsd", Fmt.num(t / 1e3, 1))
    else -> companyFactText("t.t", Fmt.num(t, 0))
}

// Emissions of the last year from the bundled data; null without a unique match. The „Unternehmen“ (Company) block also uses it,
// to know while still collapsed whether the topic exists.
internal suspend fun readCompanyEmissions(symbol: String, name: String, langerName: String?): FirmaEmissionen.Stand? = withContext(Dispatchers.Default) {
    FirmaEmissionen.evaluate(FirmaEmissionen.partsOf(symbol, FirmaName.pageCompanyNames(symbol, name, langerName)))
}

// Block „Direkte Emissionen“ (Direct emissions) on the security page of a stock: core line with the emissions of the last year of the
// data (EPA GHGRP reports, EU emissions trading) and the change versus the previous year, expanded the history per year and the
// collapsed list of the largest sites with country. Only facilities subject to reporting are reported, the area (USA, EU or
// both) is stated as an addition below the core line. The data is bundled (firmen/emissionen.json and
// firmen/emissionen-eu.json), there is no fetch. Without a unique match the block draws nothing.
@Composable
internal fun EmissionsCard(symbol: String, name: String, langerName: String?, merker: SeitenMerker? = null) {
    var stand by remembered<FirmaEmissionen.Stand?>(merker, "fu/emi") { null }
    var gelesen by remembered(merker, "fu/emi/gelesen") { false }
    LaunchedEffect(symbol) {
        if (gelesen) return@LaunchedEffect
        stand = readCompanyEmissions(symbol, name, langerName)
        gelesen = true
    }
    val offen = companySectionOpenState(merker, "fu-emi")
    val standorteOffen = remembered(merker, "fu/emi/standorte") { false }
    val s = stand ?: return
    val aender = s.aenderung
    val teile = buildList {
        add(KernTeil(companyFactText("emi.co2e", tonnesText(s.tonnen))))
        if (aender != null) {
            val rund = Math.round(abs(aender))
            add(KernTeil(Fmt.pct(abs(aender), 0), if (rund == 0L) 0.0 else if (aender > 0) 1.0 else -1.0, umgekehrt = true))
        }
    }
    val gebiet = companyFactText(if (s.gebiete.size > 1) "emi.g.useu" else if (s.gebiete.firstOrNull() == "EU") "emi.g.eu" else "emi.g.us")
    val unten = companyFactText(if (aender != null) "emi.unten.vorjahr" else "emi.unten", gebiet)
    CompanySection(
        companyFactText("emi.titel", s.jahr.toString()), KernZeile(teile, KernTeil(unten)), companyFactText("emi.info"), offen,
    ) {
        IntermediateHeading(companyFactText("emi.verlauf"), oben = 4.dp)
        CompanyBars(s.reihe.map { it.first.toString() to it.second }) { tonnesText(it) }
        if (s.standorte.isNotEmpty()) {
            ExpandRow(companyFactText("emi.standorte"), companyFactText("emi.anlagen", Fmt.num(s.anlagen.toDouble(), 0)), standorteOffen.value) { standorteOffen.value = !standorteOffen.value }
            if (standorteOffen.value) s.standorte.forEach { x ->
                val ort = listOf(x.ort, if (x.gebiet == "EU") FirmaFaktenTexte.countryOf(x.staat) else x.staat).filter { it.isNotBlank() }.joinToString(", ")
                KeyValueRow(x.name, tonnesText(x.tonnen), hint = if (x.anteil in 1..99) companyFactText("emi.standort.unter", ort, x.anteil.toString()) else ort)
            }
        }
    }
}
