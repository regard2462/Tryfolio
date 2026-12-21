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
import app.tryfolio.market.rethrowCancellation
import kotlin.math.abs

// Compact macro card for US dollar liquidity (TGA, ON RRP, SOFR and combined metric),
// latest US government bond auctions (bid-to-cover, yield) and top foreign creditors (TIC).
@Composable
internal fun UsLiquidityCard(state: AppState) {
    var stand by remember { mutableStateOf<UsLiquiditaetApi.Stand?>(null) }
    var schulden by remember { mutableStateOf<List<MakroKreditApi.SchuldenPunkt>>(emptyList()) }
    var detailsOffen by rememberSaveable("us_liq_details") { mutableStateOf(false) }
    var infoOffen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        stand = rethrowCancellation { state.usLiquidity() }.getOrNull()
    }
    LaunchedEffect(Unit) {
        schulden = rethrowCancellation { state.usDebt() }.getOrNull().orEmpty()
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

        // Combined liquidity metric (TGA + ON RRP)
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
                        // A negative delta in TGA+RRP means an inflow into the market (positive for liquidity)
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

        // Individual values: TGA, reverse repo, SOFR
        daten.tga?.let { tga ->
            val deltaText = tga.aenderungMrd?.let { d ->
                // If the amount rounds to zero, there is no sign in front of it (never "−0,0")
                val vz = if (abs(d) < 0.05) "" else if (d >= 0.0) "+" else "−"
                "$vz${Fmt.num(abs(d), 1)}"
            }
            LiquidityRow(
                label = UsLiquiditaetTexte.t("tga"),
                wert = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(tga.bestandMrd, 1)),
                zusatz = deltaText,
                stand = dataStateText(tga.datum),
            )
        }
        daten.rrp?.let { rrp ->
            val deltaText = rrp.aenderungMrd?.let { d ->
                val vz = if (abs(d) < 0.005) "" else if (d >= 0.0) "+" else "−"
                "$vz${Fmt.num(abs(d), 2)}"
            }
            LiquidityRow(
                label = UsLiquiditaetTexte.t("rrp"),
                wert = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(rrp.volumenMrd, 2)),
                zusatz = deltaText,
                stand = dataStateText(rrp.datum),
            )
        }
        daten.sofr?.let { sofr ->
            LiquidityRow(
                label = UsLiquiditaetTexte.t("sofr"),
                wert = Fmt.pct(sofr.satzProzent, 2),
                zusatz = sofr.volumenMrd?.let { UsLiquiditaetTexte.t("sofrVol", Fmt.num(it, 0)) },
                stand = dataStateText(sofr.datum),
            )
        }

        // Money market funds (Form N-MFP, via the OFR's monthly series): assets, share of repo and share of Treasuries
        daten.mmf?.let { m ->
            val s = app.tryfolio.i18n.Sec0712Texte
            LiquidityRow(
                label = s.t("mmf.label"),
                wert = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(m.gesamtMrd, 0)),
                zusatz = m.aenderungMrd?.let { d -> s.t("mmf.vor", (if (abs(d) < 0.5) "" else if (d >= 0.0) "+" else "−") + Fmt.num(abs(d), 0)) },
                stand = dataStateText(m.datum),
            )
            LiquidityRow(label = s.t("mmf.repo"), wert = Fmt.pct(m.repoAnteil, 1), zusatz = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(m.repoMrd, 0)))
            LiquidityRow(label = s.t("mmf.treasury"), wert = Fmt.pct(m.treasuryAnteil, 1), zusatz = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(m.treasuryMrd, 0)))
        }

        // Federal debt (gross) and its change compared with the oldest of the last 30 days
        schulden.lastOrNull()?.let { jung ->
            val frueh = schulden.firstOrNull()?.takeIf { it.datum != jung.datum }
            val delta = frueh?.let { jung.gesamtMrd - it.gesamtMrd }
            LiquidityRow(
                label = UsLiquiditaetTexte.t("schuld"),
                wert = UsLiquiditaetTexte.t("mrdUsd", Fmt.num(jung.gesamtMrd, 1)),
                zusatz = if (delta != null && frueh != null) {
                    UsLiquiditaetTexte.t("schuldSeit", (if (delta >= 0.0) "+" else "−") + Fmt.num(abs(delta), 1), parseIsoDate(frueh.datum))
                } else null,
                stand = dataStateText(jung.datum),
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
                                UsLiquiditaetTexte.auctionName(a.laufzeit, a.typ, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                parseIsoDate(a.ausgabeDatum),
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
                            UsLiquiditaetTexte.creditorCountry(g.land, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE),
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

// ISO date of the sources ("2026-11-25") in the app's date format, otherwise unchanged.
private fun parseIsoDate(iso: String): String =
    runCatching { Fmt.date(java.time.LocalDate.parse(iso.take(10)).toEpochDay() * 86_400_000L) }.getOrDefault(iso)

private fun dataStateText(iso: String): String? = iso.takeIf { it.isNotBlank() }?.let { UsLiquiditaetTexte.t("stand", parseIsoDate(it)) }

@Composable
private fun LiquidityRow(label: String, wert: String, zusatz: String? = null, stand: String? = null) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Label left and value right on one line; addition and date stand below across the full width, right-aligned. This way the
    // long addition does not push the label apart in the middle of a word (money market funds, SOFR overnight rate at font scale 1.3).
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
