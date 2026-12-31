package app.tryfolio.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Alter
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.Leitzins
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.LeitzinsTexte
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

// [Policy rate 0.78] Country sheet: central bank policy rate from the BIS data. The core line (rate and since when) is always
// there, expanded the history as a step chart and the latest rate moves.

private fun lt(key: String, vararg w: String): String = LeitzinsTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Years the history goes back at most
private const val VERLAUF_JAHRE = 30

// Rate moves the list shows
private const val SCHRITTE_GEZEIGT = 6

// The file read once, applies to all countries
internal object LeitzinsLader {
    @Volatile private var stand: Leitzins.Datei? = null
    @Volatile private var versucht = false

    fun storedValue(): Leitzins.Datei? = stand

    suspend fun loadFrom(): Leitzins.Datei? {
        if (versucht) return stand
        val d = withContext(Dispatchers.Default) {
            runCatching { Leitzins.readFrom(app.tryfolio.market.Daten.text(Leitzins.DATEI)) }.getOrNull()
        }
        stand = d
        versucht = true
        return d
    }
}

private fun dateOf(tag: LocalDate): String = Fmt.date(tag.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

@Composable
internal fun CountryPolicyRate(state: AppState, land: GlobusLand) {
    var datei by remember { mutableStateOf(LeitzinsLader.storedValue()) }
    LaunchedEffect(Unit) { if (datei == null) datei = LeitzinsLader.loadFrom() }
    val d = datei ?: return
    val gebuendelt = remember(d, land) { Leitzins.forItem(d, land.a2) } ?: return
    // Newer daily values of the BIS (stored for one day); without network the bundled state remains
    var reihe by remember(gebuendelt) { mutableStateOf(gebuendelt) }
    LaunchedEffect(gebuendelt) {
        rethrowCancellation { state.globePolicyRateDays(Leitzins.rateArea(land.a2), gebuendelt) }.getOrNull()?.let { reihe = Leitzins.supplement(gebuendelt, it) }
    }
    val kern = remember(reihe) { Leitzins.coreOf(reihe) } ?: return
    // If the series ends more than two years ago (country without ongoing reporting), the section is omitted
    val heute = remember { LocalDate.now() }
    if (reihe.bis < heute.year * 12 + heute.monthValue - 1 - 24) return
    var offen by rememberSaveable("leitzins") { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    SourceBar(listOf(LaenderQuellen.untilFor()))

    CountryHistoryHeader(lt("titel"), offen) { offen = !offen }
    Row(Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Text(Fmt.pct(kern.satz, 2), style = MaterialTheme.typography.headlineSmall, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
        Spacer(Modifier.width(10.dp))
        val seit = if (kern.nurMonat) Fmt.monthShortYear(YearMonth.of(kern.seit.year, kern.seit.monthValue)) else dateOf(kern.seit)
        Text(lt("seit", seit), style = MaterialTheme.typography.bodyMedium, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
    }
    if (offen) {
        val ab = remember(reihe) { Leitzins.historyFrom(reihe, VERLAUF_JAHRE) }
        val punkte = remember(reihe, ab) { Leitzins.stepLine(reihe, ab) }
        val abJahr = (ab / 12).toString()
        if (punkte.size >= 2) {
            LbSubHeader(lt("verlauf", abJahr))
            HistChart(
                listOf(HistLinie("", punkte, MaterialTheme.colorScheme.primary)), punkte.first().first, punkte.last().first, log = false, marken = emptyList(),
                achsenText = { Fmt.pct(it, if (abs(it - Math.round(it)) < 1e-9) 0 else 1) }, endeText = { Fmt.pct(it, 2) },
                beschreibung = lt("verlauf", abJahr), hoehe = 170.dp,
            )
            Leitzins.spreadOf(reihe, ab)?.let { (tief, hoch) -> LbRow(lt("spanne", abJahr), lt("spanne.wert", Fmt.pct(tief, 2), Fmt.pct(hoch, 2))) }
        }
        val schritte = reihe.schritte.takeLast(SCHRITTE_GEZEIGT).reversed()
        if (schritte.isNotEmpty()) {
            LbSubHeader(lt("schritte"))
            for (s in schritte) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dateOf(s.tag), style = MaterialTheme.typography.bodyMedium, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                    ChangeValue(
                        s.aenderung, lt("schritt", Fmt.num(abs(s.aenderung), 2), Fmt.pct(s.nachher, 2)), style = MaterialTheme.typography.bodyMedium,
                        colored = false, nullAusText = false,
                    )
                }
            }
        }
    }
    if (info) {
        val stand = Alter.dayOf(d.stand)?.let { Fmt.date(it * 86_400_000L) } ?: d.stand
        MarketInfoSheet(lt("titel"), lt("info", stand)) { info = false }
    }
}
