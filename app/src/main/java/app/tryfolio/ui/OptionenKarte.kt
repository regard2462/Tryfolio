package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.NasdaqGriechen
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.Optionszeile
import app.tryfolio.engine.Optionsrechner
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.S

// „Optionen“ (options) section on the security page: put/call ratio, expected move, max pain, implied
// volatility (IV30) and unusual options from the option chain (only securities with US options).
// hv: volatility of the stock over the last year for comparison with the implied volatility.
@Composable
internal fun OptionsCard(state: AppState, symbol: String, waehrung: String, hv: Double?, kopf: Boolean = true, onDerivat: ((String) -> Unit)? = null, onListe: ((String) -> Unit)? = null) {
    var daten by remember(symbol) { mutableStateOf<Pair<Double, Optionsanalyse.Ergebnis>?>(null) }
    var still by remember(symbol) { mutableStateOf<Optionsanalyse.Stillhalter?>(null) }
    var kontrakte by remember(symbol) { mutableStateOf<List<Optionsanalyse.Kontrakt>>(emptyList()) }
    // Remembered so that the calculator comes back with the sheet after a page opened from it
    var rechner by androidx.compose.runtime.saveable.rememberSaveable(symbol) { mutableStateOf(false) }
    // Opened from a „Optionen verkaufen“ (sell options) row: the calculator starts with this option
    var rechnerStart by remember(symbol) { mutableStateOf<app.tryfolio.engine.OptionsrechnerPlan.Start?>(null) }
    // Ticker of the US listing if the chain runs on it; its prices are then in US dollars
    var us by remember(symbol) { mutableStateOf<String?>(null) }
    var kette by remember(symbol) { mutableStateOf<Pair<Double, List<Optionsanalyse.Kontrakt>>?>(null) }
    // Home shares per ADR if the chain runs on the depositary receipt and both prices are known
    var jeAdr by remember(symbol) { mutableStateOf<Double?>(null) }
    var gammas by remember(symbol) { mutableStateOf<Map<NasdaqGriechen.Schluessel, Double>>(emptyMap()) }
    LaunchedEffect(symbol) {
        val k = runCatching { state.market.optionChain(symbol) }.getOrNull() ?: return@LaunchedEffect
        daten = k.first to Optionsanalyse.evaluate(k.first, k.second)
        still = Optionsanalyse.optionWritersCard(k.first, k.second, zins = state.riskFree)
        kontrakte = k.second
        kette = k
        us = state.market.optionsListing(symbol)
        jeAdr = us?.let {
            val q = state.quotes.value[symbol] ?: return@let null
            val fx = state.market.fxKurse.value
            val von = app.tryfolio.engine.ExchangeRates.rate(q.nativeCurrency, fx) ?: return@let null
            val usd = app.tryfolio.engine.ExchangeRates.rate("USD", fx) ?: return@let null
            app.tryfolio.engine.AdrVerhaeltnis.sharesPerAdr(k.first, q.nativePrice / von * usd)
        }
        // Gamma from Nasdaq as soon as the chain is there; without a response the approximation stays
        gammas = state.nasdaqGammas(symbol, k.second)
    }
    var offen by remember(symbol) { mutableStateOf<Set<String>>(emptySet()) }
    val d = daten
    if (d == null) { OwnChains(symbol, kopf); return }
    val waehrung = if (us != null) "$" else waehrung
    val kurs = d.first
    val e = d.second
    if (e.pcrUmsatz == null && e.maxPain == null && e.bewegung == null) { OwnChains(symbol, kopf); return }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    fun priceFor(v: Double) = Fmt.price(v, waehrung)
    fun dayOf(s: Long?) = s?.let { Fmt.dayMonth(it * 1000) } ?: ""

    @Composable
    fun Zeile(schluessel: String, titel: String, wert: String) {
        val auf = schluessel in offen
        Column(Modifier.fillMaxWidth().clickable { offen = if (auf) offen - schluessel else offen + schluessel }.padding(horizontal = 20.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(titel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (wert.isNotEmpty()) {
                    Text(wert, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(6.dp))
                }
                ExpandArrow(auf)
            }
            if (auf) BulletText(S.opExplanation(schluessel), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
        }
    }

    if (kopf) SectionHeader(S.opTitel)
    // Own historical chains from an import (B36)
    OwnChains(symbol, false)
    us?.let {
        Text(S.opUsListing(it) + (jeAdr?.let { n -> " " + app.tryfolio.i18n.Finanz084Texte.t("adr.verhaeltnis", Fmt.num(n, if (n < 1.0) 2 else 0)) } ?: ""), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    }
    // Path to the tradable list: the warrants on this security, near the money first
    onListe?.let { oeffnen -> NavRow(Runde2Texte.t("op.liste")) { oeffnen("derivate/L/$symbol") } }
    // Put/call by volume and by open interest as one share bar each
    e.pcrUmsatz?.let { u ->
        Zeile("pcr", S.opPcr, "")
        // Below the minimum volume the ratio says nothing: no bar, the reason instead
        if (Optionsanalyse.hasEnoughTrading(e.umsatzGesamt)) PcrBar(S.akVolumen, u)
        else Text(app.tryfolio.i18n.Widerspruch081Texte.t("o.zuWenig"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        e.pcrOffen?.let { PcrBar(S.opPcrOffen, it) }
    }
    // Traded premium by estimated side: bought with direction, sold and unclear without
    kette?.let { PremiumSideBlock(it.second) }
    e.bewegung?.let { b -> Zeile("bewegung", S.opMovement(dayOf(e.bewegungVerfall)), "±" + priceFor(b) + " (±" + Fmt.pct(b / kurs * 100, 1) + ")") }
    // The further expiries; the first is already in the row above
    val jeVerfall = remember(kontrakte, e.bewegungVerfall) {
        Optionsrechner.moversCard(kurs, kontrakte, System.currentTimeMillis() / 1000).filter { e.bewegung == null || it.verfall != e.bewegungVerfall }
    }
    if (jeVerfall.isNotEmpty()) MoveTable(jeVerfall, waehrung)
    e.maxPain?.let { m ->
        Zeile("maxpain", S.opMaxPain(dayOf(e.maxPainVerfall)), priceFor(m))
        Text(Runde2Texte.t("op.maxpain"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
    }
    e.iv30?.let { iv ->
        Zeile("iv", S.impliedVol, Fmt.pct(iv * 100, 1))
        hv?.let {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.opHvLabel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(Fmt.pct(it * 100, 1), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
    }
    if (e.auffaellig.isNotEmpty()) {
        Zeile("auffaellig", S.opAuffaellig, e.auffaellig.size.toString())
        Text(Runde2Texte.t("op.seite"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
        e.auffaellig.forEachIndexed { i, a ->
            if (i > 0) SeparatorLine()
            val k = a.kontrakt
            ContractTitle(k.call, priceFor(k.strike), k.verfall * 1000, Modifier.padding(top = 8.dp), zusatz = S.ozSide(a.seite.name),
                zusatz2 = if (Optionsanalyse.isDeepInTheMoney(k.call, k.strike, kurs)) Runde2Texte.t("op.tief") else null)
            ValuePairs(
                listOf(
                    WertPaar(S.akVolumen, Fmt.num(k.umsatz.toDouble(), 0)),
                    WertPaar(S.akOffen, Fmt.num(k.offen.toDouble(), 0)),
                    WertPaar(S.ozGehandelt, Fmt.compactDollar(a.praemie)),
                ),
                Modifier.padding(top = 4.dp, bottom = 4.dp),
            )
        }
    }
    // Sell options (5.94): per side a small table with fixed columns so that nothing wraps
    still?.let { st ->
        Zeile("stillhalter", S.opStillhalter, dayOf(st.verfall) + " (" + S.opDays(st.tage) + ")")
        if ("stillhalter" in offen) {
            @Composable
            fun Tabelle(titel: String, zeilen: List<Optionsanalyse.StillhalterZeile>, call: Boolean) {
                if (zeilen.isEmpty()) return
                Text(titel, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 2.dp))
                // The same figure as in the „Optionen verkaufen“ tool; a tap opens the calculator with this option
                FixedTable(
                    listOf(S.opBasis, S.opPraemie, S.opRenditeJahr, S.slAusserhalb),
                    zeilen.map { z ->
                        listOf(
                            priceFor(z.strike), Fmt.priceWithDecimals(z.praemie, waehrung, Optionszeile.premiumDecimals(z.praemie)),
                            Fmt.pct(z.jahr * 100, 1), z.wertlos?.let { Fmt.pct(it * 100, 0) } ?: "–",
                        )
                    },
                    onZeile = { i ->
                        rechnerStart = app.tryfolio.engine.OptionsrechnerPlan.Start(call, zeilen[i].strike, st.verfall)
                        rechner = true
                    },
                )
            }
            Tabelle(S.opStillCalls, st.calls, true)
            Tabelle(S.opStillPuts, st.puts, false)
            val c = st.calls.firstOrNull()
            val p = st.puts.firstOrNull()
            Text(
                S.opStillExample(
                    c?.let { listOf(priceFor(it.strike), priceFor(it.praemie), Fmt.pct(it.rendite * 100, 1), Fmt.pct((it.ausgeuebt ?: 0.0) * 100, 1), priceFor(it.schwelle)) },
                    p?.let { listOf(priceFor(it.strike), priceFor(it.praemie), Fmt.pct(it.rendite * 100, 1), priceFor(it.schwelle)) },
                ),
                style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
    }
    kette?.let { (k, kontrakte) ->
        OptionsLevelsBlock(k, kontrakte, e.maxPain, waehrung, gammas)
        OptionsVolatilityBlock(state, symbol, k, kontrakte)
    }
    NavRow(S.orKarte) { rechnerStart = null; rechner = true }
    ToolNote(S.opStand)
    if (rechner) OptionsCalculatorSheet(state, symbol, onDismiss = { rechner = false }, onDerivat = onDerivat, start = rechnerStart)
}
