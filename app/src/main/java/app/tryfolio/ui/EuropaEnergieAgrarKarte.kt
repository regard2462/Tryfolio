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

// Kompakte Makro-Karte fuer das Laenderblatt:
// 1. Eurostat (CC BY 4.0): HVPI-Inflation und Arbeitslosenquote, nur fuer Laender der EU und der EFTA mit eigener Reihe
//    (nie der Euroraum auf der Seite eines anderen Landes).
// 2. Ember (CC BY 4.0): Strommix (Solar, Wind, Kernkraft, Kohle, Gas) und CO2-Intensitaet.
// 3. FAO (CC BY 4.0): Weltweiter Lebensmittelpreisindex (Gesamt, Getreide, Oele, Milch, Fleisch, Zucker).
private fun eeaText(de: String, en: String): String = if (I18n.lang == Lang.DE) de else en

// "2025-12" wird zu "12/2025", wie im restlichen Laenderblatt
private fun eurostatMonat(periode: String): String = Alter.marke(periode).ifBlank { periode }

@Composable
internal fun EuropaEnergieAgrarKarte(land: GlobusLand) {
    // [Ruckeln] Im Blatt gehalten: beim Zurueckrollen steht der Abschnitt gleich mit voller Hoehe da, ohne neuen Abruf
    var eurostat by rememberBlatt("eea.eurostat") { null as EurostatApi.LandStand? }
    var ember by rememberBlatt("eea.ember") { null as EmberFaoApi.EmberStromMix? }
    var fao by rememberBlatt("eea.fao") { null as EmberFaoApi.FaoStand? }
    var geholt by rememberBlatt("eea.geholt") { false }

    LaunchedEffect(land.a2) {
        if (geholt) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            coroutineScope {
                val eJob = async { runCatching { EurostatApi.ladeLand(land.a2, fallbackEuroraum = false) }.getOrNull() }
                val mJob = async { runCatching { EmberFaoApi.ladeEmber(land.a3.ifBlank { land.a2 }, fallbackWelt = true) }.getOrNull() }
                val fJob = async { runCatching { EmberFaoApi.ladeFao() }.getOrNull() }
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

    LaenderAbschnitt(
        titel = eeaText("Europa, Energie und Agrar", "Europe, energy and food"),
        schluessel = "eea",
        startOffen = false,
    ) {
        eurostat?.takeIf { it.vorhanden }?.let { es ->
            LbUnterkopf("Eurostat (${es.geo})")
            es.hvpi?.aktuell?.let { p ->
                LbZeile(
                    eeaText("HVPI-Inflation (${eurostatMonat(p.periode)})", "HICP inflation (${eurostatMonat(p.periode)})"),
                    Fmt.signedPct(p.wert, 1),
                )
            }
            es.arbeitslosigkeit?.aktuell?.let { p ->
                LbZeile(
                    eeaText("Arbeitslosenquote (${eurostatMonat(p.periode)})", "Unemployment rate (${eurostatMonat(p.periode)})"),
                    Fmt.pct(p.wert, 1),
                )
            }
            // Veraltete Werte tragen den Hinweis, wie sonst in der App (Stand ab der Warnschwelle der Monatsreihen)
            val aelter = listOfNotNull(es.hvpi?.aktuell?.periode, es.arbeitslosigkeit?.aktuell?.periode)
                .any { Alter.zustand(it, Alter.MONATSREIHE, System.currentTimeMillis()) != Alter.Zustand.FRISCH }
            if (aelter) LbHinweis(eeaText("Letzter Wert von Eurostat, älter als vier Monate", "Latest Eurostat value, older than four months"))
        }

        ember?.takeIf { it.vorhanden }?.let { em ->
            // Eigenes Land: Name aus dem Globus (deutsch oder englisch), sonst der Ember-Name (z. B. Welt als Rueckfall)
            val eigen = land.a3.isNotBlank() && em.iso3.equals(land.a3, ignoreCase = true)
            val de = if (eigen) land.de else if (em.land.equals("World", ignoreCase = true)) "Welt" else em.land
            val en = if (eigen) land.en else em.land
            LbUnterkopf(eeaText("Strommix $de (${em.jahr})", "Electricity mix $en (${em.jahr})"))
            em.solarPct?.let { LbZeile(eeaText("Solar", "Solar"), Fmt.pct(it, 1)) }
            em.windPct?.let { LbZeile(eeaText("Wind", "Wind"), Fmt.pct(it, 1)) }
            em.kernkraftPct?.let { LbZeile(eeaText("Kernkraft", "Nuclear"), Fmt.pct(it, 1)) }
            em.kohlePct?.let { LbZeile(eeaText("Kohle", "Coal"), Fmt.pct(it, 1)) }
            em.gasPct?.let { LbZeile(eeaText("Gas", "Gas"), Fmt.pct(it, 1)) }
            em.co2Intensitaet?.let {
                LbZeile(
                    eeaText("CO2-Intensität", "CO2 intensity"),
                    "${Fmt.num(it, 0)} gCO2/kWh",
                )
            }
        }

        fao?.let { f ->
            val m = f.aktuell
            LbUnterkopf(eeaText("FAO Lebensmittelpreisindex (${eurostatMonat(m.monat)})", "FAO Food Price Index (${eurostatMonat(m.monat)})"))
            val gesamtWert = buildString {
                append(Fmt.num(m.gesamt, 1))
                f.vorjahrAenderungPct?.let { d ->
                    append(" (")
                    append(Fmt.signedPct(d, 1))
                    append(eeaText(" ggü. Vj.", " YoY"))
                    append(")")
                }
            }
            LbZeile(eeaText("Gesamtindex", "Overall index"), gesamtWert)
            m.getreide?.let { LbZeile(eeaText("Getreide", "Cereals"), Fmt.num(it, 1)) }
            m.oele?.let { LbZeile(eeaText("Pflanzenöle", "Vegetable oils"), Fmt.num(it, 1)) }
            m.milch?.let { LbZeile(eeaText("Milchprodukte", "Dairy"), Fmt.num(it, 1)) }
            m.fleisch?.let { LbZeile(eeaText("Fleisch", "Meat"), Fmt.num(it, 1)) }
            m.zucker?.let { LbZeile(eeaText("Zucker", "Sugar"), Fmt.num(it, 1)) }
        }

        QuellenLeiste(quellen)
    }
}
