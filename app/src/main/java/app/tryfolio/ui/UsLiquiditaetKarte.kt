package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.i18n.UsLiquiditaetTexte
import app.tryfolio.market.MakroKreditApi
import app.tryfolio.market.UsLiquiditaetApi
import app.tryfolio.market.ohneAbbruch
import kotlin.math.abs

// Kompakte Makro-Karte fuer US-Dollar-Liquiditaet (TGA, ON RRP, SOFR und kombinierte Kennzahl),
// juengste US-Staatsanleihe-Auktionen (Bid-to-Cover, Rendite) sowie Top-Auslandsgläubiger (TIC).
@Composable
internal fun UsLiquiditaetKarte(state: AppState) {
    var stand by remember { mutableStateOf<UsLiquiditaetApi.Stand?>(null) }
    var schulden by remember { mutableStateOf<List<MakroKreditApi.SchuldenPunkt>>(emptyList()) }
    var detailsOffen by rememberSaveable("us_liq_details") { mutableStateOf(false) }
    var infoOffen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        stand = ohneAbbruch { state.usLiquiditaet() }.getOrNull()
    }
    LaunchedEffect(Unit) {
        schulden = ohneAbbruch { state.usSchulden() }.getOrNull().orEmpty()
    }

    val daten = stand?.takeIf { it.hatDaten } ?: return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().clickable { infoOffen = !infoOffen },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                UsLiquiditaetTexte.t("titel"),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                UsLiquiditaetTexte.t("unter"),
                style = MaterialTheme.typography.bodySmall,
                color = grau,
            )
        }

        // Kombinierte Liquiditaetskennzahl (TGA + ON RRP)
        daten.gebundeneLiquiditaetMrd?.let { summe ->
            val lage = daten.lage
            val delta = daten.gebundeneAenderungMrd
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(UsLiquiditaetTexte.t("gebunden"), style = MaterialTheme.typography.bodySmall, color = grau)
                    Text(
                        UsLiquiditaetTexte.t("mrdUsd", Fmt.num(summe, 1)),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (delta != null) {
                        val vz = if (delta >= 0.0) "+" else "−"
                        // Negatives Delta bei TGA+RRP bedeutet Zufluss in den Markt (positiv fuer Liquiditaet)
                        val farbe = when {
                            abs(delta) < 1.0 -> grau
                            delta < 0.0 -> signal.up
                            else -> signal.down
                        }
                        Text(
                            vz + UsLiquiditaetTexte.t("mrdUsd", Fmt.num(abs(delta), 1)),
                            style = MaterialTheme.typography.titleSmall,
                            color = farbe,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (lage != null) {
                        Text(
                            UsLiquiditaetTexte.t("lage." + lage.name),
                            style = MaterialTheme.typography.bodySmall,
                            color = grau,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        // Einzelwerte: TGA, Reverse Repo, SOFR
        daten.tga?.let { tga ->
            val deltaText = tga.aenderungMrd?.let { d ->
                // Rundet der Betrag auf null, steht kein Vorzeichen davor (nie "−0,0")
                val vz = if (abs(d) < 0.05) "" else if (d >= 0.0) "+" else "−"
                "$vz${Fmt.num(abs(d), 1)}"
            }
            LiquiditaetZeile(
                label = UsLiquiditaetTexte.t("tga"),
                wert = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(tga.bestandMrd, 1)),
                zusatz = deltaText,
                stand = standText(tga.datum),
            )
        }
        daten.rrp?.let { rrp ->
            val deltaText = rrp.aenderungMrd?.let { d ->
                val vz = if (abs(d) < 0.005) "" else if (d >= 0.0) "+" else "−"
                "$vz${Fmt.num(abs(d), 2)}"
            }
            LiquiditaetZeile(
                label = UsLiquiditaetTexte.t("rrp"),
                wert = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(rrp.volumenMrd, 2)),
                zusatz = deltaText,
                stand = standText(rrp.datum),
            )
        }
        daten.sofr?.let { sofr ->
            LiquiditaetZeile(
                label = UsLiquiditaetTexte.t("sofr"),
                wert = Fmt.pct(sofr.satzProzent, 2),
                zusatz = sofr.volumenMrd?.let { UsLiquiditaetTexte.t("sofrVol", Fmt.num(it, 0)) },
                stand = standText(sofr.datum),
            )
        }

        // Geldmarktfonds (Form N-MFP, ueber die Monatsreihen des OFR): Vermoegen, Anteil Repo und Anteil Treasuries
        daten.mmf?.let { m ->
            val s = app.tryfolio.i18n.Sec0712Texte
            LiquiditaetZeile(
                label = s.t("mmf.label"),
                wert = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(m.gesamtMrd, 0)),
                zusatz = m.aenderungMrd?.let { d -> s.t("mmf.vor", (if (abs(d) < 0.5) "" else if (d >= 0.0) "+" else "−") + Fmt.num(abs(d), 0)) },
                stand = standText(m.datum),
            )
            LiquiditaetZeile(label = s.t("mmf.repo"), wert = Fmt.pct(m.repoAnteil, 1), zusatz = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(m.repoMrd, 0)))
            LiquiditaetZeile(label = s.t("mmf.treasury"), wert = Fmt.pct(m.treasuryAnteil, 1), zusatz = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(m.treasuryMrd, 0)))
        }

        // Bundesschuld (brutto) und ihre Veraenderung gegenueber dem aeltesten der letzten 30 Tage
        schulden.lastOrNull()?.let { jung ->
            val frueh = schulden.firstOrNull()?.takeIf { it.datum != jung.datum }
            val delta = frueh?.let { jung.gesamtMrd - it.gesamtMrd }
            LiquiditaetZeile(
                label = UsLiquiditaetTexte.t("schuld"),
                wert = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(jung.gesamtMrd, 1)),
                zusatz = if (delta != null && frueh != null) {
                    UsLiquiditaetTexte.t("schuldSeit", (if (delta >= 0.0) "+" else "−") + Fmt.num(abs(delta), 1), isoDatum(frueh.datum))
                } else null,
                stand = standText(jung.datum),
            )
        }

        if (infoOffen) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                UsLiquiditaetTexte.t("info"),
                style = MaterialTheme.typography.bodySmall,
                color = grau,
            )
            if (daten.mmf != null) Text(app.tryfolio.i18n.Sec0712Texte.t("mmf.info"), style = MaterialTheme.typography.bodySmall, color = grau)
        }

        val hatDetails = daten.auktionen.isNotEmpty() || (daten.tic?.top?.isNotEmpty() == true)
        if (hatDetails) {
            Text(
                UsLiquiditaetTexte.t(if (detailsOffen) "weniger" else "mehr"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { detailsOffen = !detailsOffen }.padding(vertical = 2.dp),
            )
        }

        if (detailsOffen) {
            if (daten.auktionen.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(UsLiquiditaetTexte.t("auktionenTitel"), style = MaterialTheme.typography.titleSmall)
                daten.auktionen.take(4).forEach { a ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                UsLiquiditaetTexte.auktionName(a.laufzeit, a.typ, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                isoDatum(a.ausgabeDatum),
                                style = MaterialTheme.typography.bodySmall,
                                color = grau,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                Fmt.pct(a.renditeProzent, 2),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                UsLiquiditaetTexte.t("btc", Fmt.num(a.bidToCover, 2)),
                                style = MaterialTheme.typography.bodySmall,
                                color = grau,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            daten.tic?.takeIf { it.top.isNotEmpty() }?.let { tic ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        UsLiquiditaetTexte.t("ticTitel"),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (tic.standLabel.isNotEmpty()) {
                        Text(
                            UsLiquiditaetTexte.t("ticStand", tic.standLabel),
                            style = MaterialTheme.typography.bodySmall,
                            color = grau,
                        )
                    }
                }
                tic.top.take(5).forEach { g ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            UsLiquiditaetTexte.glaeubigerLand(g.land, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                UsLiquiditaetTexte.t("mrdUsd", Fmt.num(g.bestandMrd, 1)),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                softWrap = false,
                            )
                            g.aenderungMonatMrd?.let { dm ->
                                val vz = if (abs(dm) < 0.05) "" else if (dm >= 0.0) "+" else "−"
                                val farbe = when {
                                    abs(dm) < 0.1 -> grau
                                    dm > 0.0 -> signal.up
                                    else -> signal.down
                                }
                                Text(
                                    "$vz${Fmt.num(abs(dm), 1)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = farbe,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(2.dp))
        Text(
            UsLiquiditaetTexte.t("quellen"),
            style = MaterialTheme.typography.labelSmall,
            color = grau,
        )
        if (daten.mmf != null) Text(app.tryfolio.i18n.Sec0712Texte.t("mmf.quelle"), style = MaterialTheme.typography.labelSmall, color = grau)
    }
}

// ISO-Datum der Quellen ("2026-11-25") im Datumsformat der App, sonst unverändert.
private fun isoDatum(iso: String): String =
    runCatching { Fmt.date(java.time.LocalDate.parse(iso.take(10)).toEpochDay() * 86_400_000L) }.getOrDefault(iso)

private fun standText(iso: String): String? = iso.takeIf { it.isNotBlank() }?.let { UsLiquiditaetTexte.t("stand", isoDatum(it)) }

@Composable
private fun LiquiditaetZeile(label: String, wert: String, zusatz: String? = null, stand: String? = null) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Bezeichnung links und Wert rechts in einer Zeile; Zusatz und Stand stehen darunter ueber die volle Breite rechtsbuendig. So presst der
    // lange Zusatz die Bezeichnung nicht mitten im Wort auseinander (Geldmarktfonds, SOFR-Tagesgeldsatz bei Schrift 1.3).
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = grau,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
        }
        if (!zusatz.isNullOrEmpty()) {
            Text(zusatz, style = MaterialTheme.typography.bodySmall, color = grau, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.fillMaxWidth())
        }
        if (!stand.isNullOrEmpty()) {
            Text(stand, style = MaterialTheme.typography.bodySmall, color = grau, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.fillMaxWidth())
        }
    }
}
