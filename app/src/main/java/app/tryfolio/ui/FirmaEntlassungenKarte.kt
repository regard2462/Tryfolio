package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.S
import app.tryfolio.market.Behoerden
import app.tryfolio.market.FirmaEntlassungen
import app.tryfolio.market.Politik
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// This many notices of the list are shown first, the rest behind „Alle“ (All)
private const val LISTE_KURZ = 12

// Notices of the last twelve months from the bundled data; null without a notice. The „Unternehmen“ block also uses it,
// to know while still collapsed whether the topic exists.
internal suspend fun parseLayoffs(state: AppState, symbol: String): FirmaEntlassungen.Auswertung? = withContext(Dispatchers.Default) {
    FirmaEntlassungen.evaluate(state.behoerden.entlassungen?.firmen?.get(symbol).orEmpty(), Uhr.heute())
}

// Block „Entlassungen“ (Layoffs) on the security page of a stock: core line with number of notices and jobs of the last twelve
// months (WARN Act), expanded the history per quarter and the collapsed list of notices with link to the state's page.
// The data is bundled (behoerden/entlassungen.json), there is no fetch. Without a notice in twelve months
// the block draws nothing.
@Composable
internal fun LayoffsCard(state: AppState, symbol: String, merker: SeitenMerker? = null) {
    var auswertung by remembered<FirmaEntlassungen.Auswertung?>(merker, "fu/entl") { null }
    var gelesen by remembered(merker, "fu/entl/gelesen") { false }
    LaunchedEffect(symbol) {
        if (gelesen) return@LaunchedEffect
        auswertung = parseLayoffs(state, symbol)
        gelesen = true
    }
    val offen = companySectionOpenState(merker, "fu-entl")
    val listeOffen = remembered(merker, "fu/entl/liste") { false }
    val alle = remembered(merker, "fu/entl/alle") { false }
    val uri = appLinks()
    val a = auswertung ?: return
    ReportSources(NennQuellen.WARN)
    val meldungen = companyFactText(if (a.meldungen == 1) "entl.kern.eins" else "entl.kern.mehr", Fmt.num(a.meldungen.toDouble(), 0))
    val teile = buildList {
        add(KernTeil(meldungen))
        if (a.stellen > 0) add(KernTeil(jobCountText(a.stellen)))
    }
    val unten = when (a.schliessungen) {
        0 -> companyFactText("entl.unten")
        1 -> companyFactText("entl.unten.eins")
        else -> companyFactText("entl.unten.mehr", a.schliessungen.toString())
    }
    CompanySection(companyFactText("entl.titel"), KernZeile(teile, KernTeil(unten)), companyFactText("entl.info"), offen) {
        IntermediateHeading(companyFactText("entl.verlauf"), oben = 4.dp)
        CompanyBars(a.quartale.map { companyFactText("quartal", it.q.toString(), (it.jahr % 100).toString().padStart(2, '0')) to it.stellen.toDouble() }) { Fmt.num(it, 0) }
        ExpandRow(companyFactText("entl.liste"), meldungen, listeOffen.value) { listeOffen.value = !listeOffen.value }
        if (listeOffen.value) {
            (if (alle.value) a.liste else a.liste.take(LISTE_KURZ)).forEachIndexed { zi, e -> WithDivider(zi > 0) { ManagerTradeRow(e) { link -> runCatching { uri.openUri(link) } } } }
            if (a.liste.size > LISTE_KURZ) ListArrow(alle.value, label = if (alle.value) S.less else S.bbAll(a.liste.size)) { alle.value = !alle.value }
        }
    }
}

// "1 Stelle" versus "12 Stellen" (1 job versus 12 jobs)
private fun jobCountText(n: Int): String =
    if (n == 1) app.tryfolio.i18n.Runde10aTexte.t("entl.stelle") else companyFactText("entl.stellen", Fmt.num(n.toDouble(), 0))

// A notice: date, state and place on the left, jobs on the right, below it the type; a tap opens the state's page.
@Composable
private fun ManagerTradeRow(e: Behoerden.Entlassung, oeffnen: (String) -> Unit) {
    val link = Behoerden.warnPageUrl(e.s)
    val wo = listOf(Fmt.date(Politik.dayOf(e.d)), e.s, e.o).filter { it.isNotBlank() }.joinToString("  ")
    val art = e.t.takeIf { it.isNotBlank() }?.let { companyFactText("entl.art.$it") }
    KeyValueRow(
        wo, if (e.n > 0) jobCountText(e.n) else "–",
        onClick = link?.let { l -> { oeffnen(l) } }, hint = art,
    )
}
