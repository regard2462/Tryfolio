package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.data.Lang
import app.tryfolio.engine.Alter
import app.tryfolio.engine.GlobusLand
import app.tryfolio.i18n.I18n
import app.tryfolio.market.EmberFaoApi
import app.tryfolio.market.EurostatApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

// Compact macro card for the country sheet:
// 1. Eurostat (CC BY 4.0): HICP inflation and unemployment rate, only for EU and EFTA countries with their own series
//    (never the euro area on the page of another country).
// 2. Ember (CC BY 4.0): electricity mix (solar, wind, nuclear, coal, gas) and CO2 intensity.
// 3. FAO (CC BY 4.0): global food price index (total, cereals, oils, dairy, meat, sugar).
private fun eeaText(de: String, en: String): String = if (I18n.lang == Lang.DE) de else en

// "2025-12" becomes "12/2025", as in the rest of the country sheet
private fun eurostatMonthLabel(periode: String): String = Alter.markOf(periode).ifBlank { periode }

@Composable
internal fun EuropeEnergyAgricultureCard(land: GlobusLand) {
    // [Ruckeln] Kept in the sheet: when scrolling back the section is there with full height right away, without a new fetch
    var eurostat by rememberSheetState("eea.eurostat") { null as EurostatApi.LandStand? }
    var ember by rememberSheetState("eea.ember") { null as EmberFaoApi.EmberStromMix? }
    var fao by rememberSheetState("eea.fao") { null as EmberFaoApi.FaoStand? }
    var geholt by rememberSheetState("eea.geholt") { false }

    LaunchedEffect(land.a2) {
        if (geholt) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            coroutineScope {
                val eJob = async { runCatching { EurostatApi.loadCountryStats(land.a2, fallbackEuroraum = false) }.getOrNull() }
                val mJob = async { runCatching { EmberFaoApi.loadEmber(land.a3.ifBlank { land.a2 }, fallbackWelt = true) }.getOrNull() }
                val fJob = async { runCatching { EmberFaoApi.loadFao() }.getOrNull() }
                eurostat = eJob.await()
                ember = mJob.await()
                fao = fJob.await()
            }
        }
        geholt = true
    }

    val hatEurostat = eurostat?.vorhanden == true
    val hatEmber = ember?.vorhanden == true
    val hatFao = fao != null
    if (!hatEurostat && !hatEmber && !hatFao) return

    val quellen = buildList {
        if (hatEurostat) add(EurostatApi.QUELLE_NAME to EurostatApi.QUELLE_URL)
        if (hatEmber) add(EmberFaoApi.QUELLE_EMBER to EmberFaoApi.EMBER_URL)
        if (hatFao) add(EmberFaoApi.QUELLE_FAO to EmberFaoApi.FAO_URL)
    }

    CountrySection(
        titel = eeaText("Europa, Energie und Agrar", "Europe, energy and food"),
        schluessel = "eea",
        startOffen = false,
    ) {
        eurostat?.takeIf { it.vorhanden }?.let { es ->
            LbSubHeader("Eurostat (${es.geo})")
            es.hvpi?.aktuell?.let { p ->
                LbRow(
                    eeaText("HVPI-Inflation (${eurostatMonthLabel(p.periode)})", "HICP inflation (${eurostatMonthLabel(p.periode)})"),
                    Fmt.signedPct(p.wert, 1),
                )
            }
            es.arbeitslosigkeit?.aktuell?.let { p ->
                LbRow(
                    eeaText("Arbeitslosenquote (${eurostatMonthLabel(p.periode)})", "Unemployment rate (${eurostatMonthLabel(p.periode)})"),
                    Fmt.pct(p.wert, 1),
                )
            }
            // Outdated values carry the note, as elsewhere in the app (as-of date past the warning threshold of the monthly series)
            val aelter = listOfNotNull(es.hvpi?.aktuell?.periode, es.arbeitslosigkeit?.aktuell?.periode)
                .any { Alter.zustand(it, Alter.MONATSREIHE, System.currentTimeMillis()) != Alter.Zustand.FRISCH }
            if (aelter) LbNote(eeaText("Letzter Wert von Eurostat, älter als vier Monate", "Latest Eurostat value, older than four months"))
        }

        ember?.takeIf { it.vorhanden }?.let { em ->
            // Own country: name from the globe (German or English), otherwise the Ember name (e.g. World as a fallback)
            val eigen = land.a3.isNotBlank() && em.iso3.equals(land.a3, ignoreCase = true)
            val de = if (eigen) land.de else if (em.land.equals("World", ignoreCase = true)) "Welt" else em.land
            val en = if (eigen) land.en else em.land
            LbSubHeader(eeaText("Strommix $de (${em.jahr})", "Electricity mix $en (${em.jahr})"))
            em.solarPct?.let { LbRow(eeaText("Solar", "Solar"), Fmt.pct(it, 1)) }
            em.windPct?.let { LbRow(eeaText("Wind", "Wind"), Fmt.pct(it, 1)) }
            em.kernkraftPct?.let { LbRow(eeaText("Kernkraft", "Nuclear"), Fmt.pct(it, 1)) }
            em.kohlePct?.let { LbRow(eeaText("Kohle", "Coal"), Fmt.pct(it, 1)) }
            em.gasPct?.let { LbRow(eeaText("Gas", "Gas"), Fmt.pct(it, 1)) }
            em.co2Intensitaet?.let {
                LbRow(
                    eeaText("CO2-Intensität", "CO2 intensity"),
                    "${Fmt.num(it, 0)} gCO2/kWh",
                )
            }
        }

        fao?.let { f ->
            val m = f.aktuell
            LbSubHeader(eeaText("FAO Lebensmittelpreisindex (${eurostatMonthLabel(m.monat)})", "FAO Food Price Index (${eurostatMonthLabel(m.monat)})"))
            val gesamtWert = buildString {
                append(Fmt.num(m.gesamt, 1))
                f.vorjahrAenderungPct?.let { d ->
                    append(" (")
                    append(Fmt.signedPct(d, 1))
                    append(eeaText(" ggü. Vj.", " YoY"))
                    append(")")
                }
            }
            LbRow(eeaText("Gesamtindex", "Overall index"), gesamtWert)
            m.getreide?.let { LbRow(eeaText("Getreide", "Cereals"), Fmt.num(it, 1)) }
            m.oele?.let { LbRow(eeaText("Pflanzenöle", "Vegetable oils"), Fmt.num(it, 1)) }
            m.milch?.let { LbRow(eeaText("Milchprodukte", "Dairy"), Fmt.num(it, 1)) }
            m.fleisch?.let { LbRow(eeaText("Fleisch", "Meat"), Fmt.num(it, 1)) }
            m.zucker?.let { LbRow(eeaText("Zucker", "Sugar"), Fmt.num(it, 1)) }
        }

        SourceBar(quellen)
    }
}
