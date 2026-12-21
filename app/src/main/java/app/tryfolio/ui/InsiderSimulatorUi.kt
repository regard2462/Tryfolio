package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.InsiderSeltenheit
import app.tryfolio.engine.InsiderSimulator
import app.tryfolio.engine.InsiderSimulator.Je
import app.tryfolio.engine.InsiderSimulator.Regeln
import app.tryfolio.engine.WirktDas
import app.tryfolio.i18n.S
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Insider simulator on „Wirkt das?“ (Does it work?) (0.77): one line with the adjustment knobs as selection boxes. The standard rule shows the
// bundled backtest, every other rule computes in the background from the Form 4 purchases (person, role, amount,
// filing day) and the daily closing prices (CopyKurse, cached on the device).
internal class SimZustand(
    val regeln: Regeln,
    val setzen: (Regeln) -> Unit,
    // Result for the current rules, null during the computation or without evaluable clusters
    val ergebnis: WirktDas.Cluster?,
    // Progress while loading the prices; null if nothing is running
    val laedt: Float?,
    // first day of the filings (YYYY-MM-DD), empty until computed
    val beginn: String,
)

private val REGELN_SAVER = listSaver<Regeln, Any>(
    save = { listOf(it.mindest, it.fenster, it.betrag.je.ordinal, it.betrag.dollar, it.nurFuehrung, it.halten, it.kosten) },
    restore = { Regeln(it[0] as Int, it[1] as Int, InsiderSimulator.Betrag(Je.entries[it[2] as Int], it[3] as Double), it[4] as Boolean, it[5] as Int, it[6] as Double) },
)

@Composable
internal fun rememberInsiderSimulator(state: AppState): SimZustand {
    var regeln by rememberSaveable(stateSaver = REGELN_SAVER) { mutableStateOf(InsiderSimulator.STANDARD) }
    var fertig by remember { mutableStateOf<Pair<Regeln, WirktDas.Cluster?>?>(null) }
    var laedt by remember { mutableStateOf<Float?>(null) }
    var beginn by remember { mutableStateOf("") }
    LaunchedEffect(regeln) {
        if (regeln.standard) { laedt = null; return@LaunchedEffect }
        laedt = 0f
        val e = withContext(Dispatchers.Default) {
            runCatching { SimulatorLauf.calculateIt(state, regeln) { laedt = it } }.getOrNull()
        }
        beginn = e?.second.orEmpty()
        fertig = regeln to e?.first
        laedt = null
    }
    return SimZustand(regeln, { regeln = it }, fertig?.takeIf { it.first == regeln }?.second, laedt, beginn)
}

// The computation with the app's data: purchases from the state of the insider transactions, prices from CopyKurse.
internal object SimulatorLauf {
    // Result and first day of the filings; null without filings or prices of the index
    suspend fun calculateIt(state: AppState, r: Regeln, fortschritt: (Float) -> Unit): Pair<WirktDas.Cluster?, String>? {
        val d = state.sec.value ?: run { state.secWithoutNetwork(); state.sec.value } ?: return null
        val beginn = InsiderSeltenheit.startOf(d.geschaefte) ?: return null
        val cl = InsiderSimulator.cluster(d.geschaefte, r)
        if (cl.isEmpty()) return null to beginn
        val tag = 86_400_000L
        val bedarf = HashMap<String, Long>()
        for (c in cl) bedarf.merge(CopyRouten.symbolFor(c.symbol), java.time.LocalDate.parse(c.tag).toEpochDay() * tag) { a, b -> minOf(a, b) }
        bedarf["^GSPC"] = bedarf.values.min()
        val k = CopyKurse.loadFrom(state, bedarf, fortschritt).kurse
        val stand = d.stand.ifBlank { beginn }
        return InsiderSimulator.calculateIt(cl, { s -> k[CopyRouten.symbolFor(s)] }, k["^GSPC"], r, stand, beginn) to beginn
    }
}

private fun dollarText(v: Double): String = Fmt.textWithSymbol(Fmt.num(v, 0), "$")

private fun amountInputText(b: InsiderSimulator.Betrag): String = S.wsAmount(if (b.keiner) 0 else b.je.ordinal + 1, dollarText(b.dollar))

private fun simCostText(x: Double): String = Fmt.num(x, if (x % 1.0 == 0.0) 0 else if ((x * 10) % 1.0 == 0.0) 1 else 2)

// A line of selection boxes, swipeable to the right; a changed rule colors its box, „Standardregel“ (Standard rule) resets.
@Composable
internal fun SimulatorRow(z: SimZustand) {
    val r = z.regeln
    val s = InsiderSimulator.STANDARD
    Row(
        Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MenuPill(
            S.wsMinimum(r.mindest), r.mindest != s.mindest, InsiderSimulator.MINDEST.map { S.wsMinimum(it) }, InsiderSimulator.MINDEST.indexOf(r.mindest),
        ) { z.setzen(r.copy(mindest = InsiderSimulator.MINDEST[it])) }
        MenuPill(
            S.wsWindow(r.fenster), r.fenster != s.fenster, InsiderSimulator.FENSTER.map { S.wsWindow(it) }, InsiderSimulator.FENSTER.indexOf(r.fenster),
        ) { z.setzen(r.copy(fenster = InsiderSimulator.FENSTER[it])) }
        MenuPill(
            amountInputText(r.betrag), r.betrag != s.betrag, InsiderSimulator.BETRAEGE.map { amountInputText(it) },
            InsiderSimulator.BETRAEGE.indexOf(r.betrag),
        ) { z.setzen(r.copy(betrag = InsiderSimulator.BETRAEGE[it])) }
        MenuPill(
            S.wsRole(r.nurFuehrung), r.nurFuehrung != s.nurFuehrung, listOf(S.wsRole(false), S.wsRole(true)), if (r.nurFuehrung) 1 else 0,
        ) { z.setzen(r.copy(nurFuehrung = it == 1)) }
        MenuPill(
            S.wsHolding(r.halten), r.halten != s.halten, InsiderSimulator.HALTEN.map { S.wsHolding(it) }, InsiderSimulator.HALTEN.indexOf(r.halten),
        ) { z.setzen(r.copy(halten = InsiderSimulator.HALTEN[it])) }
        MenuPill(
            S.wsCosts(simCostText(r.kosten)), r.kosten != s.kosten, InsiderSimulator.KOSTEN.map { S.wsCosts(simCostText(it)) }, InsiderSimulator.KOSTEN.indexOf(r.kosten),
        ) { z.setzen(r.copy(kosten = InsiderSimulator.KOSTEN[it])) }
        if (!r.standard) FilterPill(S.wsStandard) { z.setzen(s) }
    }
}
