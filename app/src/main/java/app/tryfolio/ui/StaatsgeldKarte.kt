package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.StaatsgeldTexte
import app.tryfolio.market.Behoerden
import app.tryfolio.market.FirmaName
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Staatsgeld
import app.tryfolio.market.StaatsgeldAbruf
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs

// Building block „Staatsgeld“ in the „Unternehmen“ block of a stock: what the company receives from the state as a contractor and as a
// recipient of grants, payments and loans. Core line: total of the last twelve months, change versus the
// twelve before, share of revenue. Expanded: history per year, split into contracts and grants, the sources
// (USA, EU, United Kingdom, EU budget) and, collapsed, the largest clients, programs and contracts. The fetches
// run in the page's scope, the model lives in the Merker (listSection).

// Dollars per unit of a currency from the exchange rates (units per euro); null without a rate
internal fun usdPerUnitForPublicFunds(waehrung: String, fx: Map<String, Double>): Double? {
    if (waehrung == "USD") return 1.0
    val usd = ExchangeRates.rate("USD", fx) ?: return null
    val w = ExchangeRates.rate(waehrung, fx) ?: return null
    return usd / w
}

@Composable
internal fun PublicFundsCard(state: AppState, symbol: String, name: String, langerName: String?, profil: MarketApi.Profile?, merker: SeitenMerker?) {
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    var erg by remembered<StaatsgeldAbruf.Ergebnis?>(merker, "fa-sg/$symbol") { null }
    var geladen by remembered(merker, "fa-sg/$symbol/geladen") { false }
    LaunchedEffect(symbol) {
        if (geladen) return@LaunchedEffect
        val lade: suspend CoroutineScope.() -> Unit = {
            erg = runCatching { state.behoerden.stateMoneyStatements(symbol, FirmaName.pageCompanyNames(symbol, name, langerName)) }.getOrNull()
            // Without any response the fetch stays open and restarts on the next call
            if (erg != null) geladen = true
        }
        if (merker != null) merker.fetchUntilDone("fa-sg/$symbol", { geladen }, lade) else lade()
    }
    val umsatz = remember(profil?.revenue, profil?.financialCurrency, fx) {
        val p = profil
        if (p == null || p.revenue <= 0 || p.financialCurrency.isBlank()) null else usdPerUnitForPublicFunds(p.financialCurrency, fx)?.let { p.revenue * it }
    }
    val modell = remember(erg, fx, umsatz) { erg?.let { publicFundsListModel(it, fx, umsatz, symbol, merker) } }
    val quellen = remember(erg) {
        val q = erg?.posten?.map { it.quelle }.orEmpty().toSet()
        buildList {
            if (Staatsgeld.Quelle.TED in q) add(QuelleLink(StaatsgeldTexte.t("q.ted"), "https://ted.europa.eu/en/"))
            if (Staatsgeld.Quelle.UK in q) add(QuelleLink(StaatsgeldTexte.t("q.uk"), "https://www.contractsfinder.service.gov.uk/"))
            if (Staatsgeld.Quelle.EU in q) add(QuelleLink(StaatsgeldTexte.t("q.eu"), "https://ec.europa.eu/budget/financial-transparency-system/"))
        }
    }
    if (modell != null && quellen.isNotEmpty()) ReportSources(*quellen.toTypedArray())
    ModelOutput(merker, "fa-staatsgeld", modell)
}

internal fun publicFundsListModel(e: StaatsgeldAbruf.Ergebnis, fx: Map<String, Double>, umsatzUsd: Double?, symbol: String, merker: SeitenMerker?): ListenModell? {
    val euro = usdPerUnitForPublicFunds("EUR", fx)
    val st = Staatsgeld.evaluate(
        e.posten, Uhr.heute(), { usdPerUnitForPublicFunds(it, fx) }, e.usaAuftraggeber, e.usaProgramme,
        if (euro == null) emptyList() else e.euProgramme.map { it.first to it.second * euro },
    ) ?: return null
    val anteil = Staatsgeld.shareOf(st.zwoelf, umsatzUsd)
    val teile = buildList {
        add(KernTeil(if (st.zwoelf > 0) StaatsgeldTexte.t("kern.zwoelf", Fmt.compactDollar(st.zwoelf)) else StaatsgeldTexte.t("kern.keine")))
        st.aenderung?.let { a ->
            val rund = Math.round(abs(a))
            add(KernTeil(app.tryfolio.i18n.Runde10aTexte.t("sg.aenderung", Fmt.pct(abs(a), 0)), if (rund == 0L) 0.0 else if (a > 0) 1.0 else -1.0))
        }
    }
    // Nothing in the last twelve months, but earlier: the last year with an amount is in the second line
    val letztesJahr = st.jahre.lastOrNull { it.second > 0 }
    val unten = when {
        st.zwoelf <= 0 && letztesJahr != null -> KernTeil(app.tryfolio.i18n.Runde10aTexte.t("sg.zuletzt", letztesJahr.first.toString(), Fmt.compactDollar(letztesJahr.second)))
        anteil != null -> KernTeil(if (anteil < 0.1) StaatsgeldTexte.t("kern.anteil.klein") else StaatsgeldTexte.t("kern.anteil", Fmt.pct(anteil, 1)))
        st.auftraege > 0 && st.zuschuesse > 0 -> KernTeil(StaatsgeldTexte.t("kern.unten", Fmt.compactDollar(st.auftraege), Fmt.compactDollar(st.zuschuesse)))
        st.auftraege > 0 -> KernTeil(StaatsgeldTexte.t("kern.unten.auftraege", Fmt.compactDollar(st.auftraege)))
        st.zuschuesse > 0 -> KernTeil(StaatsgeldTexte.t("kern.unten.zuschuesse", Fmt.compactDollar(st.zuschuesse)))
        else -> null
    }
    val zeilen = ArrayList<ZeilenDaten>()
    if (st.jahre.size >= 2) zeilen.add(ZeilenDaten("verlauf") {
        Column {
            IntermediateHeading(StaatsgeldTexte.t("verlauf"), oben = 4.dp)
            CompanyBars(st.jahre.map { it.first.toString() to it.second }) { Fmt.compactDollar(it) }
        }
    })
    if (st.auftraege > 0 && st.zuschuesse > 0) zeilen.add(ZeilenDaten("anteil") { ContractGrantBars(st.auftraege, st.zuschuesse) })
    if (st.auftraege > 0) zeilen.add(ZeilenDaten("auftraege") { ColorLegendRow(MaterialTheme.colorScheme.primary, StaatsgeldTexte.t("auftraege"), Fmt.compactDollar(st.auftraege)) })
    if (st.zuschuesse > 0) zeilen.add(ZeilenDaten("zuschuesse") { ColorLegendRow(MaterialTheme.colorScheme.tertiary, StaatsgeldTexte.t("zuschuesse"), Fmt.compactDollar(st.zuschuesse)) })
    if (st.kredite > 0) zeilen.add(ZeilenDaten("kredite") { KeyValueRow(StaatsgeldTexte.t("kredite"), Fmt.compactDollar(st.kredite), hint = StaatsgeldTexte.t("kredite.hinweis")) })
    if (st.zeilen.size >= 2) for (z in st.zeilen) {
        val q = z.quelle.name
        val label = if (z.quelle == Staatsgeld.Quelle.EU) StaatsgeldTexte.t("q.EU", z.jahr.toString()) else StaatsgeldTexte.t("q.$q")
        zeilen.add(ZeilenDaten("q-$q") { KeyValueRow(label, if (z.summe > 0) Fmt.compactDollar(z.summe) else "–", hint = StaatsgeldTexte.t("q.$q.hinweis")) })
    }
    if (st.auftraggeber.isNotEmpty()) zeilen.add(ZeilenDaten("auftraggeber") { CollapsibleList(StaatsgeldTexte.t("auftraggeber"), st.auftraggeber, "fu/sg/$symbol/auftraggeber", merker) })
    if (st.programme.isNotEmpty()) zeilen.add(ZeilenDaten("programme") { CollapsibleList(StaatsgeldTexte.t("programme"), st.programme, "fu/sg/$symbol/programme", merker) })
    if (e.groesste.isNotEmpty()) zeilen.add(ZeilenDaten("groesste") { LargestContracts(e.groesste, "fu/sg/$symbol/groesste", merker) })
    return ListenModell(
        titel = StaatsgeldTexte.t("titel"), gross = true, kern = KernZeile(teile, unten), zeilen = zeilen,
        immerZu = true, info = StaatsgeldTexte.t("info"),
    )
}

// Shares of contracts and grants in the total as a two-color bar
@Composable
private fun ContractGrantBars(auftraege: Double, zuschuesse: Double) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).height(8.dp).clip(RoundedCornerShape(4.dp))) {
        Box(Modifier.weight(auftraege.toFloat()).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        Box(Modifier.weight(zuschuesse.toFloat()).fillMaxHeight().background(MaterialTheme.colorScheme.tertiary))
    }
}

// Row with a color dot in the bar color, label left, value right on one line
@Composable
private fun ColorLegendRow(farbe: Color, bezeichnung: String, wert: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(farbe))
        Spacer(Modifier.width(10.dp))
        Text(bezeichnung, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
    }
}

// Collapsed list: title with the largest entry as an addition, expanded name and amount per row
@Composable
private fun CollapsibleList(titel: String, liste: List<Pair<String, Double>>, schluessel: String, merker: SeitenMerker?) {
    val offen = remembered(merker, schluessel) { false }
    Column {
        ExpandRow(titel, liste.first().first, offen.value) { offen.value = !offen.value }
        if (offen.value) liste.forEach { (n, b) -> KeyValueRow(n, Fmt.compactDollar(b)) }
    }
}

// Largest contracts of the last twelve months (amount of the whole award) with a link to the award
@Composable
private fun LargestContracts(liste: List<Behoerden.Auftrag>, schluessel: String, merker: SeitenMerker?) {
    val offen = remembered(merker, schluessel) { false }
    val links = appLinks()
    Column {
        ExpandRow(StaatsgeldTexte.t("groesste"), Fmt.compactDollar(liste.first().betrag), offen.value) { offen.value = !offen.value }
        if (offen.value) liste.forEach { x ->
            KeyValueRow(
                x.behoerde.ifBlank { x.empfaenger }, Fmt.compactDollar(x.betrag),
                onClick = x.intern.takeIf { it.isNotBlank() }?.let { i -> { links.openUri(Behoerden.contractUrl(i)) } },
                hint = x.beginn.take(10).takeIf { it.isNotBlank() },
            )
        }
    }
}
