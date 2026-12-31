package app.tryfolio.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.FirmaFaktenTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.FirmaName
import app.tryfolio.market.FirmaPatente
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs

// Block „Patente“ (Patents) on the security page of a stock, only with the USPTO key under Zugaenge: core line with the
// US patents granted in the last full year and the change versus the previous year. Loaded in stages: applicant names and
// the last two years for the core line immediately, history over ten years, technology fields and research only on expanding.
// Without a key or without a uniquely assigned applicant the block draws nothing.
@Composable
internal fun PatentsCard(state: AppState, symbol: String, name: String, langerName: String?, merker: SeitenMerker? = null) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val schluessel = settings.keyUspto
    if (schluessel.isBlank()) return
    val repo = state.behoerden
    val firma = remember(symbol, name, langerName) { FirmaName.pageCompanyNames(symbol, name, langerName) }
    val letztes = Uhr.heute().year - 1
    var namen by remembered<List<String>?>(merker, "fu/pat/namen") { null }
    var jahre by remembered<Map<Int, Int>>(merker, "fu/pat/jahre") { emptyMap() }
    var felder by remembered<FirmaPatente.Felder?>(merker, "fu/pat/felder") { null }
    var forschung by remembered<Pair<Double, String>?>(merker, "fu/pat/forschung") { null }
    var stufe2 by remembered(merker, "fu/pat/stufe2") { false }
    val offen = companySectionOpenState(merker, "fu-pat")

    // Both stages run in the page's scope: if the item scrolls out of view during the fetch, it is not
    // cancelled, and a half state does not remain at „Wird geladen“ (Loading).
    // Stage 1: names and the last two years
    LaunchedEffect(symbol, schluessel) {
        val fertig1 = { namen != null && (namen!!.isEmpty() || jahre.containsKey(letztes)) }
        val lade: suspend CoroutineScope.() -> Unit = lade@{
            val n = repo.patentAssigneeNames(firma, schluessel) ?: return@lade
            if (n.isNotEmpty()) {
                val neu = jahre.toMutableMap()
                for (j in listOf(letztes, letztes - 1)) repo.patentsInYear(n, j, schluessel)?.let { neu[j] = it }
                jahre = neu
            }
            namen = n
        }
        if (fertig1()) return@LaunchedEffect
        if (merker != null) merker.fetchUntilDone("fu/pat/1", fertig1, lade) else lade()
    }
    // Stage 2: only on expanding
    LaunchedEffect(symbol, schluessel, offen.value, namen) {
        val n = namen?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        if (!offen.value || stufe2) return@LaunchedEffect
        val lade: suspend CoroutineScope.() -> Unit = {
            for (j in letztes - FirmaPatente.JAHRE + 1..letztes - 2) {
                if (jahre.containsKey(j)) continue
                val z = repo.patentsInYear(n, j, schluessel) ?: continue
                jahre = jahre + (j to z)
            }
            felder = repo.patentFields(n, schluessel)
            forschung = state.incomeStatementFlow(symbol)?.takeIf { it.waehrung == "USD" }?.let { g -> g.forschung?.takeIf { it > 0 }?.let { it to g.ende.take(4) } }
            stufe2 = jahre.size >= FirmaPatente.JAHRE
        }
        if (merker != null) merker.fetchUntilDone("fu/pat/2", { stufe2 }, lade) else lade()
    }

    val kern = FirmaPatente.coreOf(jahre.toList(), letztes) ?: return
    val teile = listOf(KernTeil(companyFactText(if (kern.anzahl == 1) "pat.kern.eins" else "pat.kern.mehr", *(if (kern.anzahl == 1) arrayOf(letztes.toString()) else arrayOf(Fmt.num(kern.anzahl.toDouble(), 0), letztes.toString())))))
    val unten = kern.aenderung?.let { a ->
        val rund = Math.round(abs(a))
        KernTeil(companyFactText("pat.vorjahr", Fmt.pct(abs(a), 0)), if (rund == 0L) 0.0 else if (a > 0) 1.0 else -1.0)
    }
    CompanySection(companyFactText("pat.titel"), KernZeile(teile, unten), companyFactText("pat.info", namen.orEmpty().joinToString(", ")), offen) {
        val reihe = (letztes - FirmaPatente.JAHRE + 1..letztes).map { it to jahre[it] }
        if (reihe.all { it.second != null }) {
            IntermediateHeading(companyFactText("pat.verlauf"), oben = 4.dp)
            CompanyBars(reihe.map { it.first.toString() to (it.second ?: 0).toDouble() }) { Fmt.num(it, 0) }
        } else {
            IntermediateHeading(S.loading, oben = 4.dp)
        }
        val f = felder
        if (f != null) {
            IntermediateHeading(companyFactText("pat.felder"))
            val farbe = MaterialTheme.colorScheme.primary
            f.klassen.take(6).forEach { (code, n) ->
                val anteil = n.toDouble() / f.patente
                Box(Modifier.padding(horizontal = 20.dp)) {
                    SituationBarRow(code + " " + FirmaFaktenTexte.cpc(code), Fmt.pct(anteil * 100, 0), anteil, farbe, null)
                }
            }
            Text(
                companyFactText("pat.felder.unter", f.patente.toString()), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }
        val je = forschung?.let { (b, _) -> FirmaPatente.patentsPerBillion(kern.anzahl, b) }
        if (je != null && forschung != null) {
            KeyValueRow(
                companyFactText("pat.forschung"), Fmt.num(je, 1),
                hint = companyFactText("pat.forschung.unter", forschung!!.second, Fmt.compactDollar(forschung!!.first)),
            )
        }
    }
}
