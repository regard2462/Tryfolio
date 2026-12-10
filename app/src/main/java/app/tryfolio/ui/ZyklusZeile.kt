package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.ZyklenAbruf
import app.tryfolio.engine.Zyklen
import app.tryfolio.engine.ZyklenEreignisse
import app.tryfolio.engine.ZyklenKatalog
import app.tryfolio.ui.umbruch.Text

// Zeile unter dem Typ nach Lynch auf der Wertpapierseite (0.88), nur bei Zyklikern: „Zyklus: Halbleiter, Abschwung seit 7
// Monaten (Schnitt 11)“, bei Werten, die ein Ereignis praegt, dazu „Treiber: Ukraine-Krieg seit 02/2022“. Ein Tipp oeffnet
// die Karte im Blatt Zyklen. Keine neue Kachel: eine Zeile an der bestehenden Stelle.
@Composable
internal fun ZyklusZeile(state: AppState, symbol: String, industrie: String, oeffnen: ((String) -> Unit)?) {
    val katalog = rememberCatalog()
    val branche = remember(katalog, symbol) { katalog?.aktien?.firstOrNull { it.s == symbol }?.i }
    val d = remember(symbol, branche, industrie) { ZyklenKatalog.zyklusFuer(symbol, branche, industrie) }
    var e by remember(d.id, symbol) { mutableStateOf<ZyklenKatalog.Ergebnis?>(null) }
    // Land des Werts fuer den Zyklus der Laender gibt es hier nicht: Die Zuordnung nimmt nie diesen Zyklus
    LaunchedEffect(d.id, symbol) { e = ZyklenAbruf.rechne(state, d, null, mitAnzeichen = false) }
    val a = e?.a ?: return
    val ein = d.einheit
    fun dauerText(monate: Double): String {
        val z = Zyklen.inEinheit(monate, ein)
        val n = Math.round(z)
        val ganz = if (z == Math.floor(z)) Fmt.num(z, 0) else Fmt.num(z, 1)
        return when {
            ein == Zyklen.Einheit.JAHRE -> if (n == 1L) zt("ly.jahr") else zt("ly.jahre", ganz)
            else -> if (n == 1L) zt("ly.monat") else zt("ly.monate", ganz)
        }.replace(" ", " ")
    }
    val phase = zt("ph.${a.aktuell.art}")
    val schnitt = a.mittel?.takeIf { a.n >= Zyklen.MIN_N }
    val zeile = if (schnitt != null) {
        zt("ly.zeile", zt("z.${d.id}.kn"), phase, dauerText(a.dauer.toDouble()), zDauerKurz(Math.round(schnitt).toInt(), ein))
    } else {
        zt("ly.zeile.ohne", zt("z.${d.id}.kn"), phase, dauerText(a.dauer.toDouble()))
    }
    val treiber = d.treiber?.let { ZyklenEreignisse.ereignis(it) }?.let { ev ->
        zt("ly.treiber", zt("ev.${ev.id}.k"), zMonat(ev.monatszahl))
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth()
            .then(if (oeffnen != null) Modifier.clickable(role = Role.Button) { oeffnen("$MAERKTE_ROUTE/zyklen/${d.id}") } else Modifier)
            .heightIn(min = 32.dp).padding(horizontal = 20.dp, vertical = 4.dp),
    ) {
        Text(zeile, style = MaterialTheme.typography.bodySmall, color = grau)
        if (treiber != null) Text(treiber, style = MaterialTheme.typography.bodySmall, color = grau)
    }
}
