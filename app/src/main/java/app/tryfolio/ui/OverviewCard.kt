package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.MarketAround
import app.tryfolio.data.Quote
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.GrowthFade
import app.tryfolio.engine.MarketEnvironment
import app.tryfolio.engine.SignalEvidence
import app.tryfolio.engine.StockOverview
import app.tryfolio.i18n.OverviewTexts
import app.tryfolio.i18n.S
import app.tryfolio.marketAround
import app.tryfolio.market.MarketApi
import kotlin.math.abs

// The overall picture near the top of a stock's page: strongest points for and against with their evidence, the largest risk, the market around the company and
// whether the growth in the price fits it. Points and weights are those of "Für und Wider" further down, the valuation is that of the models section.

private fun ov(key: String, vararg w: String) = OverviewTexts.t(key, *w)

// Loads the market once per page and draws the card as soon as the balance is there
@Composable
internal fun OverviewSection(
    state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile, stand: ModellStand?, seite: SeitenWaehrung, merker: SeitenMerker, onOpen: () -> Unit,
) {
    val scale = merker.zustand<BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }.value
    var around by remembered<MarketAround?>(merker, "overview/market") { null }
    LaunchedEffect(symbol, profile.industry) {
        if (around != null && around?.failed != true) return@LaunchedEffect
        // The page's own figures go first
        kotlinx.coroutines.delay(1_500L)
        around = state.marketAround(symbol, quote?.name.orEmpty().ifBlank { symbol }, profile.industry)
    }
    if (scale == null) return
    OverviewCard(scale, around, stand, quote, profile, seite, onOpen)
}

@Composable
internal fun OverviewCard(
    scale: BullBear.Waage, around: MarketAround?, stand: ModellStand?, quote: Quote?, profile: MarketApi.Profile, seite: SeitenWaehrung, onOpen: () -> Unit,
) {
    val market = around?.market
    val required = remember(market, stand) {
        val growth = market?.growth
        if (market == null || growth == null || stand == null) null else MarketEnvironment.required(market.share, growth, stand.lage.eingabe)
    }
    val overview = remember(scale, required, stand, market) {
        val available = buildSet {
            if (stand?.gesamt?.einordnung != null && !stand.uneinheitlich) add(StockOverview.Basis.MODELS)
            if (!scale.duenn) add(StockOverview.Basis.BALANCE)
            if (market?.growth != null) add(StockOverview.Basis.MARKET)
            if (stand != null && GrowthFade.implied(stand.lage.eingabe) != null) add(StockOverview.Basis.GROWTH)
        }
        StockOverview.of(scale.punkte, required?.demand, available)
    }
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    val side = Modifier.padding(horizontal = 20.dp)
    val currency = profile.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    fun text(p: BullBear.Punkt) = bullBearPointText(p, quote?.nativeCurrency.orEmpty()) { seite.compacted(it, currency) }

    Column(Modifier.fillMaxWidth()) {
        SectionHeader(ov("title"), onClick = onOpen)
        Row(side) { RatingPill(S.bbLevel(scale.stufe.ordinal), trendColor(scale.wert)) }
        PointList(ov("pro"), signal.up, overview.pro, true, ::text)
        PointList(ov("contra"), signal.down, overview.contra, false, ::text)
        overview.risk?.let { r ->
            Text(ov("risk"), style = smallHeadingStyle(), color = signal.warn, modifier = side.padding(top = 12.dp, bottom = 2.dp))
            val p = r.point
            if (p == null) Text(ov("risk.price"), style = MaterialTheme.typography.bodyMedium, modifier = side)
            else PointRow(text(p), p, false)
        }

        Text(ov("market"), style = smallHeadingStyle(), modifier = side.padding(top = 14.dp, bottom = 2.dp))
        Text(marketText(around) { v, w -> seite.compacted(v, w) }, style = MaterialTheme.typography.bodyMedium, color = if (market == null) grey else MaterialTheme.colorScheme.onSurface, modifier = side)
        if (required != null && market != null) {
            Text(ov("priced"), style = smallHeadingStyle(), modifier = side.padding(top = 12.dp, bottom = 2.dp))
            Text(requiredText(required, market.share), style = MaterialTheme.typography.bodyMedium, modifier = side)
        }
        // While the market is loading, nothing is reported as missing
        if (around != null) Text(
            ov("d." + overview.level.name, overview.missing.joinToString(", ") { ov("b." + it.name) }), style = MaterialTheme.typography.bodySmall, color = grey,
            modifier = side.padding(top = 10.dp),
        )
        var open by rememberSaveable("overview-how") { mutableStateOf(false) }
        ExpandRow(ov("how"), ov("how.sub"), open) { open = !open }
        if (open) listOf("how.evidence", "how.market", "how.priced", "how.note").forEach {
            Text(ov(it), style = MaterialTheme.typography.bodySmall, color = grey, modifier = side.padding(bottom = 6.dp))
        }
        Spacer(Modifier.height(8.dp))
    }
}

// Size, growth and share in up to four sentences
internal fun marketText(around: MarketAround?, money: (Double, String) -> String): String {
    val m = around?.market ?: return ov(if (around == null) "m.loading" else if (around.failed) "m.failed" else "m.none")
    val years = m.years
    val growth = m.growth
    val before = m.shareBefore
    fun share(v: Double) = Fmt.pct(v * 100.0, if (v < 0.05) 1 else 0)
    return listOfNotNull(
        ov("m.size", m.companies.toString(), money(m.size, around.currency)),
        if (years != null && growth != null) ov(if (growth >= 0.0) "m.grew" else "m.shrank", years.toString(), Fmt.pct(abs(growth), 0)) else null,
        around.expected?.let { ov("m.expected", Fmt.signedPct(it.first, 0)) },
        if (years != null && before != null) ov("m.shareBefore", share(m.share), years.toString(), share(before)) else ov("m.share", share(m.share)),
    ).joinToString(" ")
}

internal fun requiredText(r: MarketEnvironment.Required, share: Double): String {
    fun pct(v: Double) = Fmt.pct(v * 100.0, if (v < 0.05) 1 else 0)
    val basis = ov(if (r.atLeast) "p.factorOver" else "p.factor", Fmt.num(r.earnings, 1), Fmt.num(r.market, 1))
    // The verdict first, then the figures behind it
    val verdict = if (r.share > 1.0) ov("p.whole") else ov("p." + r.demand.name, pct(share), pct(r.share))
    return "$verdict $basis"
}

@Composable
private fun PointList(title: String, color: androidx.compose.ui.graphics.Color, points: List<BullBear.Punkt>, up: Boolean, text: (BullBear.Punkt) -> String) {
    if (points.isEmpty()) return
    Text(title, style = smallHeadingStyle(), color = color, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 2.dp))
    points.forEach { PointRow(text(it), it, up) }
}

// A point with, below it, what it is worth when choosing stocks
@Composable
private fun PointRow(text: String, p: BullBear.Punkt, up: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        DirectionTriangle(if (up) 1.0 else -1.0, Modifier.padding(top = 6.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Text(ov("e." + SignalEvidence.of(p).name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
