package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.FinderRueckblickMessung
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.UniversumTexte
import kotlin.math.abs
import kotlin.math.max

// Second universe in the stock finder's look back (0.78): the same measurement against the members of the
// Nasdaq-100 at the time (indizes/ndx100_mitglieder.json). The summary indikatoren/finder_rueckblick_ndx100.json is created
// with :desktop:finderRueckblick -Puniversum=ndx100; while it is missing, there is no choice.

internal const val UNIVERSUM_NDX100 = "ndx100"
internal const val NDX100_QUELLE = "https://github.com/jmccarrell/n100tickers"

private fun universeText(key: String, vararg w: String): String = UniversumTexte.text(I18n.lang == Lang.DE, key, w.toList())

internal val FINDER_RUECKBLICK_NDX100: FinderRueckblickMessung.Datei? by lazy {
    runCatching {
        FinderRueckblickMessung.readFrom(app.tryfolio.plattform.Plattform.asset("indikatoren/finder_rueckblick_ndx100.json").decodeToString())
    }.getOrNull()?.takeIf { it.stichtage > 0 }
}

// Choice of the universe; gewaehlt is empty for the S&P 500.
@Composable
internal fun FinderUniverseChoice(gewaehlt: String, onWahl: (String) -> Unit) {
    ToolChoice(universeText("wahl"), listOf("S&P 500" to "", "Nasdaq-100" to UNIVERSUM_NDX100), gewaehlt, onWahl)
}

// Look back against the second universe: core line, mean return over twelve months as bars, coverage,
// random portfolios.
@Composable
internal fun FinderUniverseBlock(r: FinderRueckblickMessung.Datei) {
    val h = r.bestHorizon(12) ?: return
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp)) {
        Text(
            universeText(if (h.mehr >= 0) "kern.vor" else "kern.hinter", Fmt.num(abs(h.mehr) * 100, 1)), style = MaterialTheme.typography.titleMedium,
            color = if (abs(h.mehr) <= 2 * h.mehrSe) MaterialTheme.colorScheme.onSurface else signal.forChange(h.mehr),
        )
        Text(universeText("zeitraum", r.von.take(4), r.bis.take(4), r.werte.toString()), style = MaterialTheme.typography.bodySmall, color = grau)
        val hoechste = max(max(h.top20, h.universum), max(h.msci, h.spx)).takeIf { it > 0 } ?: 1.0
        fun shareOf(v: Double) = (v / hoechste).coerceIn(0.0, 1.0)
        SituationBarRow(universeText("top20"), Fmt.signedPct(h.top20 * 100, 1), shareOf(h.top20), signal.forChange(h.top20), null)
        SituationBarRow(universeText("alle"), Fmt.signedPct(h.universum * 100, 1), shareOf(h.universum), Kategorie.blau, null)
        SituationBarRow("MSCI World", Fmt.signedPct(h.msci * 100, 1), shareOf(h.msci), Kategorie.blau, null)
        SituationBarRow("S&P 500", Fmt.signedPct(h.spx * 100, 1), shareOf(h.spx), Kategorie.blau, null)
    }
    KeyValueRow(universeText("treffer"), Fmt.pct(h.treffer * 100, 0), hint = universeText("trefferHinweis", h.stichtage.toString()))
    r.averageCoverage()?.let { KeyValueRow(universeText("abdeckung"), Fmt.pct(it * 100, 0), hint = universeText("abdeckungHinweis")) }
    FinderRandomSection(r)
    NoteInfo(universeText("hinweis"), kurz = infoNoteText("histPrognose"))
}
