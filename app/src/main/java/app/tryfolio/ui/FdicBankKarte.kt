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
import app.tryfolio.data.Quote
import app.tryfolio.engine.Derivatives
import app.tryfolio.i18n.BankFx084Texte
import app.tryfolio.market.FdicApi
import app.tryfolio.market.MarketApi

// US-Banken-Qualitaetskennzahlen und Bankpleiten aus der oeffentlichen FDIC BankFind Suite API (0.84).
// Erscheint nur auf Wertpapierseiten von US-Banken, bleibt bei fehlenden Daten oder Netzfehlern leise unsichtbar.
@Composable
internal fun FdicBankKarte(
    symbol: String,
    name: String,
    quote: Quote?,
    profile: MarketApi.Profile?,
) {
    val p = profile ?: return
    val usBank = remember(symbol, p.country, quote?.nativeCurrency, p.sector, p.industry) {
        FdicApi.istUsBank(symbol, p.country, quote?.nativeCurrency.orEmpty(), p.sector, p.industry)
    }
    if (!usBank) return

    var daten by remember(symbol, name) { mutableStateOf<FdicApi.Kennzahlen?>(null) }
    var pleiten by remember { mutableStateOf<List<FdicApi.Pleite>?>(null) }
    var pleitenOffen by rememberSaveable(symbol, "fdicPleiten") { mutableStateOf(false) }

    LaunchedEffect(symbol, name) {
        daten = runCatching { FdicApi.ladeKennzahlen(name) }.getOrNull()
    }
    LaunchedEffect(pleitenOffen) {
        if (pleitenOffen && pleiten == null) {
            pleiten = runCatching { FdicApi.ladePleiten(5L) }.getOrDefault(emptyList())
        }
    }

    val k = daten ?: return
    QuellenMelden(QuelleLink(FdicApi.QUELLE_NAME, FdicApi.QUELLE_URL))

    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val usdSymbol = Derivatives.currencySymbol("USD")

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(vertical = 14.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp)) {
            Text(BankFx084Texte.t("fdic.titel"), style = MaterialTheme.typography.titleSmall, color = grau)
            val ortStaat = listOf(k.name, k.staat).filter { it.isNotBlank() }.joinToString(" · ")
            val unter = if (k.berichtQuartal.isNotBlank()) BankFx084Texte.t("fdic.unter", ortStaat, k.berichtQuartal) else ortStaat
            if (unter.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                NamenText(unter, style = MaterialTheme.typography.bodySmall, color = grau)
            }
        }
        Spacer(Modifier.height(6.dp))

        k.nimPct?.let { v ->
            KeyValueRow(
                label = BankFx084Texte.t("fdic.nim"),
                value = Fmt.pct(v, 2),
                valueColor = when {
                    v >= 3.0 -> signal.up
                    v < 1.5 -> signal.down
                    else -> null
                },
            )
        }
        k.nplPct?.let { v ->
            KeyValueRow(
                label = BankFx084Texte.t("fdic.npl"),
                value = Fmt.pct(v, 2),
                valueColor = when {
                    v < 1.0 -> signal.up
                    v >= 2.0 -> signal.down
                    else -> null
                },
            )
        }
        k.nettoAbschreibungenTsd?.let { tsd ->
            val betrag = Fmt.mitSymbol(Fmt.compact(tsd * 1_000.0), usdSymbol)
            val hint = k.abschreibungsQuotePct?.let { BankFx084Texte.t("fdic.abschreibungQuote", Fmt.pct(it, 2)) }
            KeyValueRow(
                label = BankFx084Texte.t("fdic.abschreibung"),
                value = betrag,
                hint = hint,
            )
        }
        k.tier1LeveragePct?.let { v ->
            KeyValueRow(
                label = BankFx084Texte.t("fdic.tier1"),
                value = Fmt.pct(v, 2),
                valueColor = when {
                    v >= 8.0 -> signal.up
                    v < 5.0 -> signal.down
                    else -> null
                },
            )
        }
        k.bilanzsummeTsd?.let { tsd ->
            KeyValueRow(
                label = BankFx084Texte.t("fdic.bilanzsumme"),
                value = Fmt.mitSymbol(Fmt.compact(tsd * 1_000.0), usdSymbol),
            )
        }
        k.roaPct?.let { v ->
            KeyValueRow(
                label = BankFx084Texte.t("fdic.roa"),
                value = Fmt.pct(v, 2),
                valueColor = when {
                    v >= 1.0 -> signal.up
                    v < 0.5 -> signal.down
                    else -> null
                },
            )
        }

        // Optionale Liste der US-Bankpleiten der letzten 5 Jahre (aufklappbar)
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { pleitenOffen = !pleitenOffen }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(BankFx084Texte.t("fdic.pleitenTitel"), style = MaterialTheme.typography.titleSmall)
                pleiten?.let { liste ->
                    Text(
                        if (liste.isEmpty()) BankFx084Texte.t("fdic.pleitenKeine")
                        else BankFx084Texte.t("fdic.pleitenAnzahl", liste.size.toString()),
                        style = MaterialTheme.typography.bodySmall,
                        color = grau,
                    )
                }
            }
            AufklappPfeil(pleitenOffen)
        }
        if (pleitenOffen) {
            val liste = pleiten.orEmpty()
            liste.take(15).forEach { pl ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        NamenText(pl.name, style = MaterialTheme.typography.bodySmall)
                        val ort = listOf(pl.ort, pl.staat).filter { it.isNotBlank() }.joinToString(", ")
                        val details = buildList {
                            if (ort.isNotBlank()) add(ort)
                            pl.bilanzsummeTsd?.takeIf { it > 0.0 }?.let {
                                add(BankFx084Texte.t("fdic.pleitenBilanz", Fmt.mitSymbol(Fmt.compact(it * 1_000.0), usdSymbol)))
                            }
                            if (pl.uebernehmer.isNotBlank() && !pl.uebernehmer.equals("NO ACQUIRER", ignoreCase = true)) {
                                add(BankFx084Texte.t("fdic.pleitenUebernehmer", pl.uebernehmer))
                            }
                        }.joinToString(" · ")
                        if (details.isNotBlank()) {
                            Text(details, style = MaterialTheme.typography.labelSmall, color = grau)
                        }
                    }
                    Text(
                        pl.datum,
                        style = MaterialTheme.typography.labelSmall,
                        color = grau,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
    ErklaerungAufklappen(BankFx084Texte.t("fdic.info"), Modifier.padding(top = 2.dp))
}
