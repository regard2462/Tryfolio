package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.KryptoHintergrund
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.KryptoHgTexte
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs

// Background on cryptocurrencies (0.78): funding rate and open interest of the perpetual contracts and the capital
// locked in the chain's DeFi on the security's page, stablecoin circulating supply and total locked capital
// under „Krypto“ in Discover. One core line per metric, the history when expanded, the explanation behind the
// info icon.

internal fun cryptoText(key: String, vararg w: String): String = KryptoHgTexte.text(I18n.lang == Lang.DE, key, w.toList())

private fun dollar(v: Double): String = Fmt.textWithSymbol(Fmt.compact(v), "$")

internal val LLAMA_QUELLE = QuelleLink(KryptoHintergrund.LLAMA, KryptoHintergrund.LLAMA_SEITE)

private fun cryptoExchangeSource(name: String) =
    QuelleLink(name, if (name == KryptoHintergrund.KRAKEN) KryptoHintergrund.KRAKEN_SEITE else KryptoHintergrund.DERIBIT_SEITE)

// History with a line below it that says what the line shows.
@Composable
private fun HistoryWithRow(punkte: List<Pair<Long, Double>>, farbe: Color, format: (Double) -> String, zeile: String) {
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp)) {
        HistoryDiagram(punkte, farbe, format, fuellen = true)
        Text(zeile, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

// Metric in dollars with history over one year: core line with state and change over 30 days, the line when expanded.
private fun seriesModel(titel: String, reihe: List<Pair<Long, Double>>, info: String, farbe: Color, gross: Boolean): ListenModell? {
    val stand = reihe.lastOrNull()?.second ?: return null
    val d = KryptoHintergrund.changeBetween(reihe)
    val kern = KernZeile(listOfNotNull(KernTeil(dollar(stand)), d?.let { KernTeil(cryptoText("tage30", Fmt.pct(abs(it), 1)), it) }))
    val zeilen = if (reihe.size < 2) emptyList() else listOf(ZeilenDaten("verlauf") { HistoryWithRow(reihe, farbe, ::dollar, cryptoText("jahr")) })
    return ListenModell(titel, gross, kern, zeilen, immerZu = true, info = info)
}

// ------------------------------------------------------------ Page of a cryptocurrency

// Funding rate and open interest: loads when the background is expanded; without a contract on the exchanges
// nothing appears.
@Composable
internal fun CryptoFundingCard(state: AppState, symbol: String, merker: SeitenMerker?) {
    var daten by remembered<KryptoHintergrund.Finanzierung?>(merker, "kyf/$symbol/daten") { null }
    var geladen by remembered(merker, "kyf/$symbol/geladen") { false }
    // [0.88] DVOL from Deribit (Bitcoin and Ether only), only in memory
    var dvol by remembered<app.tryfolio.engine.KryptoDvol.Stand?>(merker, "kyf/$symbol/dvol") { null }
    LaunchedEffect(symbol) {
        if (geladen) return@LaunchedEffect
        daten = state.krypto.fundingData(symbol)
        dvol = state.krypto.dvol(symbol)
        geladen = true
    }
    val f = daten
    if (f != null) ReportSources(cryptoExchangeSource(f.quelle))
    if (dvol != null && f?.quelle != KryptoHintergrund.DERIBIT) ReportSources(cryptoExchangeSource(KryptoHintergrund.DERIBIT))
    val dv = dvol
    val farbe = MaterialTheme.colorScheme.primary
    val modell = remember(f, dv, symbol, farbe, I18n.lang) {
        if (f == null) null else {
            val unten = f.offenDollar?.let { KernTeil(cryptoText("fin.offen.kern", dollar(it))) }
            val kern = KernZeile(listOf(KernTeil(cryptoText("fin.satz8h", Fmt.signedPct(f.satz8h, if (abs(f.satz8h) < 0.01) 4 else 3))), KernTeil(cryptoText("fin.jahr", Fmt.signedPct(f.jahr, 1)))), unten)
            val zeilen = buildList {
                if (f.verlauf.size >= 2) add(ZeilenDaten("verlauf") { HistoryWithRow(f.verlauf, farbe, { Fmt.signedPct(it, 1) }, cryptoText("fin.verlauf")) })
                f.offenDollar?.let { o -> add(ZeilenDaten("offen") { KeyValueRow(cryptoText("fin.offen"), dollar(o), hint = cryptoText("fin.kontrakt", f.quelle)) }) }
                if (dv != null) add(ZeilenDaten("dvol") { DvolRow(dv, KryptoHintergrund.basisOf(symbol).orEmpty()) })
            }
            ListenModell(cryptoText("fin.titel"), true, kern, zeilen, immerZu = true, info = cryptoText("fin.info"))
        }
    }
    ModelOutput(merker, "kyf", modell)
}

// Expected volatility (DVOL) with the realised volatility of the last 30 days below; tapping explains the metric.
@Composable
private fun DvolRow(d: app.tryfolio.engine.KryptoDvol.Stand, basis: String) {
    var info by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val tx = app.tryfolio.i18n.Ideen0712Texte
    if (info) MarketInfoSheet(tx.t("dv.label"), tx.t("dv.info", basis)) { info = false }
    KeyValueRow(
        tx.t("dv.label"), tx.t("dv.wert", Fmt.pct(d.dvol, 1)), onClick = { info = true },
        hint = d.realisiert?.let { tx.t("dv.hint", Fmt.pct(it, 1)) },
    )
}

// Capital locked in the chain's DeFi, only for assets that are themselves a chain.
@Composable
internal fun CryptoChainCard(state: AppState, symbol: String, name: String, merker: SeitenMerker?) {
    val kette = remember(symbol) { KryptoHintergrund.chainOf(KryptoHintergrund.basisOf(symbol)) } ?: return
    var reihe by remembered<List<Pair<Long, Double>>?>(merker, "kyk/$symbol/daten") { null }
    var geladen by remembered(merker, "kyk/$symbol/geladen") { false }
    LaunchedEffect(symbol) {
        if (geladen) return@LaunchedEffect
        reihe = state.krypto.tvl(kette)
        geladen = true
    }
    val r = reihe
    if (!r.isNullOrEmpty()) ReportSources(LLAMA_QUELLE)
    val farbe = MaterialTheme.colorScheme.primary
    val modell = remember(r, farbe, name, I18n.lang) { r?.let { seriesModel(cryptoText("tvl.kette", name), it, cryptoText("tvl.info"), farbe, gross = true) } }
    ModelOutput(merker, "kyk", modell)
}

// Core statement for the background subtitle: annualised funding rate and change of the capital locked in the
// chain over 30 days, depending on what exists; null without both.
internal suspend fun cryptoBackgroundSummary(state: AppState, symbol: String): String? = coroutineScope {
    val kette = KryptoHintergrund.chainOf(KryptoHintergrund.basisOf(symbol))
    val f = async { state.krypto.fundingData(symbol) }
    val t = async { kette?.let { state.krypto.tvl(it) } }
    val teile = listOfNotNull(
        f.await()?.let { cryptoText("hg.fin", Fmt.signedPct(it.jahr, 1)) },
        t.await()?.let { KryptoHintergrund.changeBetween(it) }?.let { cryptoText("hg.tvl", Fmt.signedPct(it, 1)) },
    )
    if (teile.isEmpty()) null else teile.joinToString("  ")
}

internal fun LazyListScope.cryptoBackgroundSections(merker: SeitenMerker) {
    listSection(merker, "kyf")
    listSection(merker, "kyk")
    listSection(merker, "kybtc")
}

// ------------------------------------------------------------ Crypto in Discover

// Stablecoin circulating supply and total locked capital; null as long as nothing is loaded.
internal class KryptoMarkt(val stable: List<Pair<Long, Double>>?, val tvl: List<Pair<Long, Double>>?) {
    val vorhanden: Boolean get() = !stable.isNullOrEmpty() || !tvl.isNullOrEmpty()
}

internal suspend fun loadCryptoMarket(state: AppState): KryptoMarkt = coroutineScope {
    val s = async { state.krypto.stablecoins() }
    val t = async { state.krypto.tvl() }
    KryptoMarkt(s.await(), t.await())
}

@Composable
internal fun CryptoMarketCards(markt: KryptoMarkt) {
    val farbe = MaterialTheme.colorScheme.primary
    val stable = remember(markt, farbe, I18n.lang) { markt.stable?.let { seriesModel(cryptoText("st.titel"), it, cryptoText("st.info"), farbe, gross = false) } }
    val tvl = remember(markt, farbe, I18n.lang) { markt.tvl?.let { seriesModel(cryptoText("tvl.titel"), it, cryptoText("tvl.info"), farbe, gross = false) } }
    Column {
        ModelColumn(stable, "kys")
        ModelColumn(tvl, "kyt")
    }
}
