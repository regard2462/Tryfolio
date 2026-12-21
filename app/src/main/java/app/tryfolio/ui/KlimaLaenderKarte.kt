package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusLand
import app.tryfolio.i18n.KlimaLaender084Texte
import app.tryfolio.market.KlimaLaenderApi
import app.tryfolio.plattform.horizontalScrollMaus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

// [0.84] B18: coloured climate change country view in the country sheet (OFFEN version, CC BY 4.0 only:
// World Bank CCKP + World Bank indicators). Scenario and period selection, coloured exposure bar/badge,
// warming, hot days, precipitation, structure/transition and global GDP ranges without a country figure.
@Composable
internal fun KlimaLaenderKarte(state: AppState, land: GlobusLand) {
    if (land.a3.length != 3) return

    var szenarioIndex by rememberSaveable(land.a3) { mutableStateOf(KlimaLaenderApi.Szenario.SSP245.ordinal) }
    var zeitraumIndex by rememberSaveable(land.a3) { mutableStateOf(KlimaLaenderApi.Zeitraum.MITTE.ordinal) }
    val szenario = KlimaLaenderApi.Szenario.entries[szenarioIndex.coerceIn(0, KlimaLaenderApi.Szenario.entries.lastIndex)]
    val zeitraum = KlimaLaenderApi.Zeitraum.entries[zeitraumIndex.coerceIn(0, KlimaLaenderApi.Zeitraum.entries.lastIndex)]

    // [Ruckeln] Kept in the sheet: when scrolling back the section is there with full height right away, without a new fetch
    var daten by rememberBlatt("klima.daten.$szenario.$zeitraum") { null as KlimaLaenderApi.KlimaLandDaten? }
    var laedt by rememberBlatt("klima.laedt.$szenario.$zeitraum") { true }
    var erkOffen by rememberSaveable(land.a3) { mutableStateOf(false) }

    LaunchedEffect(land.a3, szenario, zeitraum) {
        if (!laedt && daten != null) return@LaunchedEffect
        laedt = true
        daten = withContext(Dispatchers.IO) {
            runCatching { KlimaLaenderApi.ladeLand(land.a3, szenario, zeitraum) }.getOrNull()
        }
        laedt = false
    }

    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant

    LaenderAbschnitt(
        titel = KlimaLaender084Texte.t("titel"),
        schluessel = "klima-laender-" + land.a3,
        startOffen = false,
    ) {
        // Scenario selection (SSP1-2.6 to SSP5-8.5)
        LbUnterkopf(KlimaLaender084Texte.t("szenario"))
        Row(
            Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KlimaLaenderApi.Szenario.entries.forEachIndexed { idx, s ->
                Chip(s.kurz, idx == szenarioIndex) { szenarioIndex = idx }
            }
        }

        // Period selection (2040 to 2059 vs. 2080 to 2099)
        LbUnterkopf(KlimaLaender084Texte.t("zeitraum"))
        Row(
            Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KlimaLaenderApi.Zeitraum.entries.forEachIndexed { idx, z ->
                Chip(KlimaLaender084Texte.t("zeit." + z.name), idx == zeitraumIndex) { zeitraumIndex = idx }
            }
        }

        if (laedt && daten == null) {
            LbHinweis(KlimaLaender084Texte.t("laedt"))
            return@LaenderAbschnitt
        }

        val stand = daten
        if (stand == null || !stand.vorhanden) {
            LbHinweis(KlimaLaender084Texte.t("keineDaten"))
            return@LaenderAbschnitt
        }

        // Coloured exposure bar and badge (own calculation from CCKP + World Bank)
        stand.exposition?.let { exp ->
            val stufeFarbe = expositionsFarbe(exp.stufe, signal)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { erkOffen = !erkOffen }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        KlimaLaender084Texte.t("exposition.titel"),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    ExpositionsBadge(KlimaLaender084Texte.t("stufe." + exp.stufe.name), stufeFarbe)
                }
                Spacer(Modifier.height(8.dp))
                ExpositionsBalken(exp.punktzahl, stufeFarbe, signal)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        KlimaLaender084Texte.t("exposition.punkte", Fmt.num(exp.punktzahl, 0)),
                        style = MaterialTheme.typography.labelLarge,
                        color = stufeFarbe,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        KlimaLaender084Texte.t("exposition.faktoren", exp.genutzteFaktoren.toString(), exp.moeglicheFaktoren.toString()),
                        style = MaterialTheme.typography.labelSmall,
                        color = grau,
                    )
                }
                val teilWerte = buildList {
                    exp.physisch?.let { add(KlimaLaender084Texte.t("exposition.physisch") + ": " + Fmt.num(it, 0)) }
                    exp.uebergang?.let { add(KlimaLaender084Texte.t("exposition.uebergang") + ": " + Fmt.num(it, 0)) }
                }
                if (teilWerte.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(teilWerte.joinToString(", "), style = MaterialTheme.typography.labelSmall, color = grau)
                }
                if (erkOffen) {
                    Spacer(Modifier.height(6.dp))
                    Text(KlimaLaender084Texte.t("exposition.erk"), style = MaterialTheme.typography.bodySmall, color = grau)
                }
            }
        }

        // CCKP climate projection (coloured by burden)
        stand.cckp?.takeIf { it.vorhanden }?.let { cckp ->
            LbUnterkopf(
                KlimaLaender084Texte.t(
                    "cckp.kopf",
                    cckp.szenario.kurz,
                    KlimaLaender084Texte.t("zeit." + cckp.zeitraum.name),
                ),
            )
            cckp.erwaermungGrad?.let { erw ->
                val erwFarbe = erwaermungsFarbe(erw.median, signal)
                LbZeile(
                    KlimaLaender084Texte.t("cckp.erwaermung"),
                    klimaVorzeichenGrad(erw.median),
                    farbe = erwFarbe,
                )
                if (erw.p10 != null && erw.p90 != null) {
                    LbZeile(
                        KlimaLaender084Texte.t("cckp.spanne"),
                        klimaVorzeichenGrad(erw.p10) + " / " + klimaVorzeichenGrad(erw.p90),
                    )
                }
            }
            cckp.heisseTage35?.let { hd ->
                val hdFarbe = when {
                    hd >= 30.0 -> signal.down
                    hd >= 12.0 -> signal.warn
                    else -> null
                }
                LbZeile(
                    KlimaLaender084Texte.t("cckp.heisseTage"),
                    klimaVorzeichenZahl(hd, 1) + " " + KlimaLaender084Texte.t("cckp.einheit.tage"),
                    farbe = hdFarbe,
                )
            }
            cckp.heissesterTagGrad?.let { txx ->
                LbZeile(
                    KlimaLaender084Texte.t("cckp.heissesterTag"),
                    klimaVorzeichenGrad(txx),
                    farbe = erwaermungsFarbe(txx, signal),
                )
            }
            cckp.niederschlagMm?.let { pr ->
                val prFarbe = when {
                    pr <= -80.0 || pr >= 150.0 -> signal.warn
                    else -> null
                }
                LbZeile(
                    KlimaLaender084Texte.t("cckp.niederschlag"),
                    klimaVorzeichenZahl(pr, 0) + " " + KlimaLaender084Texte.t("cckp.einheit.mm"),
                    farbe = prFarbe,
                )
            }
        }

        // World Bank structure and transition risk
        stand.weltbank?.takeIf { it.vorhanden }?.let { wb ->
            LbUnterkopf(KlimaLaender084Texte.t("wb.kopf"))
            wb.kuesteUnter5mPct?.let { w ->
                LbZeile(
                    KlimaLaender084Texte.t("wb.kueste", w.jahr.toString()),
                    Fmt.pct(w.wert, 1),
                    farbe = if (w.wert >= 15.0) signal.down else if (w.wert >= 5.0) signal.warn else null,
                )
            }
            wb.landwirtschaftBipPct?.let { w ->
                LbZeile(
                    KlimaLaender084Texte.t("wb.agrar", w.jahr.toString()),
                    Fmt.pct(w.wert, 1),
                    farbe = if (w.wert >= 20.0) signal.warn else null,
                )
            }
            wb.wasserstressPct?.let { w ->
                LbZeile(
                    KlimaLaender084Texte.t("wb.wasser", w.jahr.toString()),
                    Fmt.pct(w.wert, 1),
                    farbe = if (w.wert >= 70.0) signal.down else if (w.wert >= 25.0) signal.warn else null,
                )
            }
            wb.co2JeKopfT?.let { w ->
                LbZeile(
                    KlimaLaender084Texte.t("wb.co2Kopf", w.jahr.toString()),
                    Fmt.num(w.wert, 1) + " t",
                )
            }
            wb.co2IntensitaetBip?.let { w ->
                LbZeile(
                    KlimaLaender084Texte.t("wb.co2Intensitaet", w.jahr.toString()),
                    Fmt.num(w.wert, 2) + " kg/USD",
                    farbe = if (w.wert >= 0.6) signal.warn else null,
                )
            }
            wb.erneuerbarStromPct?.let { w ->
                LbZeile(
                    KlimaLaender084Texte.t("wb.erneuerbar", w.jahr.toString()),
                    Fmt.pct(w.wert, 1),
                    farbe = if (w.wert >= 50.0) signal.up else null,
                )
            }
            wb.rohstoffrentenPct?.let { w ->
                LbZeile(
                    KlimaLaender084Texte.t("wb.rohstoffrenten", w.jahr.toString()),
                    Fmt.pct(w.wert, 1),
                    farbe = if (w.wert >= 15.0) signal.warn else null,
                )
            }
        }

        // Emissions per Climate TRACE (satellites and sensors, independent of the reports of the states)
        stand.climateTrace?.let { ct ->
            LbUnterkopf(KlimaLaender084Texte.t("ct.kopf", ct.jahr.toString()))
            LbZeile(KlimaLaender084Texte.t("ct.co2e"), Fmt.num(ct.co2eMegatonnen, if (ct.co2eMegatonnen >= 100.0) 0 else 1) + " " + KlimaLaender084Texte.t("ct.einheit"))
            ct.rang?.let { LbZeile(KlimaLaender084Texte.t("ct.rang"), it.toString()) }
            ct.weltAnteilProzent?.let { LbZeile(KlimaLaender084Texte.t("ct.anteil"), Fmt.pct(it, 1)) }
            LbHinweis(KlimaLaender084Texte.t("ct.hinweis"))
        }

        // ND-GAIN: vulnerability and readiness per University of Notre Dame
        KlimaNdGainZeilen(state, land)

        // Global GDP ranges (explicitly without a country figure, with a note on the retraction of Kotz et al. 2024)
        LbUnterkopf(KlimaLaender084Texte.t("bip.kopf"))
        LbHinweis(KlimaLaender084Texte.t("bip.hinweis"))
        LbStichpunkt(KlimaLaender084Texte.t("bip.kalkuhl"))
        LbStichpunkt(KlimaLaender084Texte.t("bip.burke"))
        LbStichpunkt(KlimaLaender084Texte.t("bip.ngfs"))

        Spacer(Modifier.height(4.dp))
        LbHinweis(KlimaLaender084Texte.t("quelle"))
        QuellenLeiste(
            listOf(
                KlimaLaenderApi.QUELLE_CCKP_NAME to KlimaLaenderApi.QUELLE_CCKP_URL,
                KlimaLaenderApi.QUELLE_CCKP_NAME to KlimaLaenderApi.QUELLE_WB_URL,
                KlimaLaenderApi.QUELLE_CT_NAME to KlimaLaenderApi.QUELLE_CT_URL,
            ),
        )
    }
}

private fun klimaVorzeichenZahl(wert: Double, stellen: Int): String =
    (if (wert > 0.0) "+" else if (wert < 0.0) "−" else "") + Fmt.num(abs(wert), stellen)

private fun klimaVorzeichenGrad(wert: Double): String =
    klimaVorzeichenZahl(wert, 1) + " °C"

private fun expositionsFarbe(stufe: KlimaLaenderApi.ExpositionsStufe, signal: Signal): Color = when (stufe) {
    KlimaLaenderApi.ExpositionsStufe.NIEDRIG -> signal.up
    KlimaLaenderApi.ExpositionsStufe.MITTEL -> Kategorie.ocker
    KlimaLaenderApi.ExpositionsStufe.ERHOEHT -> signal.warn
    KlimaLaenderApi.ExpositionsStufe.HOCH -> signal.down
}

private fun erwaermungsFarbe(grad: Double, signal: Signal): Color = when {
    grad >= 3.5 -> signal.down
    grad >= 2.0 -> signal.warn
    grad >= 1.2 -> Kategorie.ocker
    else -> signal.up
}

@Composable
private fun ExpositionsBadge(text: String, farbe: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(farbe.copy(alpha = 0.16f))
            .border(1.dp, farbe.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ExpositionsBalken(punktzahl: Double, farbe: Color, signal: Signal) {
    val anteil = (punktzahl / 100.0).toFloat().coerceIn(0.03f, 1f)
    val bahn = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val verlauf = Brush.horizontalGradient(listOf(signal.up, Kategorie.ocker, signal.warn, signal.down))
    Box(
        Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bahn),
    ) {
        Box(
            Modifier
                .fillMaxWidth(anteil)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(verlauf)
                .border(1.dp, farbe.copy(alpha = 0.35f), RoundedCornerShape(5.dp)),
        )
    }
}
