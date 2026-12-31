package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.SignalTrefferquote
import app.tryfolio.i18n.Welle3Texte
import app.tryfolio.market.AchtKAbruf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.tryfolio.ui.umbruch.Text

// [0.88 wave 3] Review of the signals below the signals of a security page, collapsed with the core number in the header row.
// Calculation in engine/SignalTrefferquote.kt, texts in i18n/Welle3Texte.kt.

private fun w3(k: String, vararg w: String) = Welle3Texte.t(k, *w)

private fun signOf(anteil: Double, stellen: Int = 0): String = Fmt.signedPct(anteil * 100.0, stellen)

// ---------------------------------------------------------------- Review of the signals

private const val TAG_MS = 86_400_000L

// All measurements of a security from the signals available locally: SEC insider filings and warning signs from 8-K, each against the
// security's total return series. Analyst verdicts are measured by
// Analystenbilanz (the analysts' sheet), they are not listed here twice. Empty without prices or without enough cases.
internal suspend fun signalReviewData(state: AppState, symbol: String, usWert: Boolean, sec: app.tryfolio.market.SecInsider.Datei?): List<SignalTrefferquote.Messung> {
    val reihe = state.positionTotalReturn(symbol).map { Math.floorDiv(it.t, TAG_MS) to it.close }.filter { it.second > 0.0 }
    if (reihe.size < 60) return emptyList()
    fun dayOf(s: String): Long? = runCatching { java.time.LocalDate.parse(s.trim().take(10)).toEpochDay() }.getOrNull()
    val aus = ArrayList<SignalTrefferquote.Messung>()
    fun measureUp(art: SignalTrefferquote.Art, richtung: Int, ereignisse: List<SignalTrefferquote.Ereignis>) {
        if (ereignisse.isNotEmpty()) aus += SignalTrefferquote.allOf(art, richtung, ereignisse, reihe)
    }
    if (usWert && sec != null) {
        val mein = sec.geschaefte.filter { it.k.equals(symbol, true) && it.wert > 0.0 && !it.unplausibel }
        fun eventList(kauf: Boolean) = mein.filter { it.kauf == kauf && (kauf || !it.plan) }.mapNotNull { g -> dayOf(g.f.ifBlank { g.d })?.let { SignalTrefferquote.Ereignis(it, if (kauf) 1 else -1) } }
        measureUp(SignalTrefferquote.Art.INSIDER_KAUF, 1, eventList(true))
        measureUp(SignalTrefferquote.Art.INSIDER_VERKAUF, -1, eventList(false))
    }
    val warn = AchtKAbruf.remembered(symbol)?.warnzeichen.orEmpty().mapNotNull { w -> dayOf(w.tag)?.let { SignalTrefferquote.Ereignis(it, -1) } }
    measureUp(SignalTrefferquote.Art.ACHTK, -1, warn)
    return aus
}

@Composable
internal fun SignalReview(state: AppState, symbol: String, usWert: Boolean) {
    val sec by state.sec.collectAsStateWithLifecycle()
    val liste by produceState<List<SignalTrefferquote.Messung>?>(null, symbol, usWert, sec) {
        value = withContext(Dispatchers.Default) { runCatching { signalReviewData(state, symbol, usWert, sec) }.getOrNull() }
    }
    val messungen = liste?.takeIf { it.isNotEmpty() } ?: return
    val arten = messungen.map { it.art }.distinct()
    ExpandableSection(
        "signale-rueckblick", w3("tq.titel"), w3("tq.info"),
        kern = (if (arten.size == 1) w3("tq.kern1") else w3("tq.kern", arten.size.toString())) to MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        messungen.forEach { m ->
            SignalRow(
                w3("tq.zeile", w3("tq.art." + m.art.name), m.monate.toString()), w3("tq.wert", m.treffer.toString(), m.faelle.toString()),
                w3(if (m.richtung > 0) "tq.hoeher" else "tq.tiefer") + (m.vergleich?.let { "  " + w3("tq.vergleich", Fmt.pct(it * 100.0, 0)) } ?: ""),
                0.0, m.treffer.toFloat(), (m.faelle - m.treffer).toFloat(),
            )
        }
        w3("tq.hinweis").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
    }
}
