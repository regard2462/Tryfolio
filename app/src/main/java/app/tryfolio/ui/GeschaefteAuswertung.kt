package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Account
import app.tryfolio.engine.Geschaeftsauswertung
import app.tryfolio.i18n.S
import kotlin.math.abs
import kotlin.math.roundToLong

// How many of the latest sales are listed individually before „Alle n“ (All n) comes
private const val LETZTE = 8

// Own completed trades by holding period and trigger, collapsed below the sales record of the portfolio history:
// the line names mean holding period and longest losing streak, expanded the classes are bars (sum in euros,
// color by gain or loss) and the latest sales.
@Composable
internal fun TradesAnalysis(konto: Account) {
    val a = remember(konto.transactions.size, konto.orders.size, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { Geschaeftsauswertung.evaluate(konto.transactions, konto.orders) } ?: return
    var offen by rememberSaveable { mutableStateOf(false) }
    var alle by rememberSaveable { mutableStateOf(false) }
    val signal = LocalSignal.current
    // Below half a day it says „unter 1 Tag“ (under 1 day), not „0 Tage“ (0 days)
    fun daysOf(t: Double) = if (app.tryfolio.engine.Runde9bLogik.isUnderOneDay(t)) app.tryfolio.i18n.Runde9bTexte.t("tage.unter") else S.days(t.roundToLong().coerceAtLeast(0))
    fun countOf(n: Int) = if (n == 1) S.st("ga.verkauf1") else S.st("ga.verkaeufe", listOf(Fmt.num(n.toDouble(), 0)))
    val serie = countOf(a.verlustserie)
    ExpandRow(
        S.st("ga.titel"),
        a.mittelTage?.let { S.st("ga.unter", listOf(daysOf(it), serie)) } ?: S.st("ga.unterOhne", listOf(serie)),
        offen,
    ) { offen = !offen }
    if (!offen) return

    // The longest bar is the largest sum of all classes
    val groesste = (a.dauer.values + a.ausloeser.values).maxOfOrNull { abs(it.summe) } ?: 0.0

    @Composable
    fun zeile(name: String, g: Geschaeftsauswertung.Gruppe) {
        Column {
            ShareBar(name, Fmt.signedEuro(g.summe), if (groesste > 0.0) abs(g.summe) / groesste else 0.0, signal.forChange(g.summe))
            Text(
                S.st(if (g.anzahl == 1) "ga.zeile1" else "ga.zeile", listOf(Fmt.num(g.anzahl.toDouble(), 0), Fmt.pct(g.trefferquote * 100, 0))),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 4.dp),
            )
        }
    }
    if (a.dauer.isNotEmpty()) {
        IntermediateHeading(S.st("ga.dauer"))
        a.dauer.forEach { (d, g) -> zeile(S.st("ga." + d.name), g) }
    }
    IntermediateHeading(S.st("ga.ausloeser"))
    a.ausloeser.forEach { (k, g) -> zeile(S.st("ga." + k.name), g) }
    IntermediateHeading(S.st("ga.letzte"))
    val neueste = a.geschaefte.asReversed()
    (if (alle) neueste else neueste.take(LETZTE)).forEach { g ->
        val wie = S.st("ga." + g.ausloeser.name)
        KeyValueRow(
            g.name, Fmt.signedEuro(g.euro), valueColor = signal.forChange(g.euro),
            hint = g.tage?.let { S.st("ga.gehalten", listOf(daysOf(it), wie)) } ?: wie,
        )
    }
    if (neueste.size > LETZTE) ListArrow(alle, label = if (alle) S.less else S.bbAll(neueste.size)) { alle = !alle }
}
