package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.Sec0712Texte
import app.tryfolio.market.AdvManager
import app.tryfolio.market.Investoren
import app.tryfolio.market.SecInsider
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Statements from Form ADV below the metrics of a manager in copy trading [0.88] (market/AdvManager.kt): assets under management, clients,
// employees, headquarters and the link to the entry in the investment adviser directory (IAPD). Without an entry in the directory (Berkshire
// Hathaway, foundations, sovereign wealth funds) the spot stays empty.
@Composable
internal fun AdvRows(state: AppState, inv: Investoren.Investor) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var stand by remember { mutableStateOf(AdvManager.remembered()) }
    LaunchedEffect(inv.id, settings.secKontakt) {
        val ziele = state.investoren.map { AdvManager.Ziel(it.cik, listOf(it.firma, it.name)) }
        val kennung = SecInsider.identifierOf(settings.secKontakt)
        stand = withContext(Dispatchers.Default) {
            val datei = runCatching { SichereDatei(java.io.File(state.store.ordner, "adv_manager.json")) }.getOrNull()
            runCatching { AdvManager.loadFrom(ziele, kennung, datei) }.getOrNull()
        } ?: stand
    }
    val e = stand?.eintraege?.get(inv.cik.trimStart('0')) ?: return
    val s = Sec0712Texte
    val info = s.t("adv.info") + " " + s.t("adv.quelle", e.tag.ifBlank { stand?.datei.orEmpty() }.let { iso -> app.tryfolio.market.Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso })
    val werte = listOfNotNull(
        if (e.treffer == "name") s.t("adv.eintrag") to e.name.toCompanyTitleCase() else null,
        if (e.raum > 0) s.t("adv.raum") to Fmt.compactDollar(e.raum) else null,
        if (e.kunden > 0) s.t("adv.kunden") to Fmt.num(e.kunden.toDouble(), 0) else null,
        if (e.mitarbeiter > 0) s.t("adv.mitarbeiter") to Fmt.num(e.mitarbeiter.toDouble(), 0) else null,
        if (e.ort.isNotBlank()) s.t("adv.sitz") to placeText(e.ort, e.land) else null,
    )
    if (werte.isEmpty()) return
    Kennzahlen(werte, werte.associate { it.first to info })
    val uri = LocalUriHandler.current
    if (e.crd.isNotBlank()) ActionLineWide(s.t("adv.link")) { runCatching { uri.openUri(AdvManager.iapdUrl(e.crd)) } }
}

// "WESTPORT, CT" becomes "Westport, CT"; countries other than the USA come after it.
internal fun placeText(ort: String, land: String): String {
    val teile = ort.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
    val stadt = teile.firstOrNull().orEmpty().toCompanyTitleCase()
    val rest = teile.drop(1).joinToString(", ")
    val ausland = land.trim().takeIf { it.isNotEmpty() && !it.equals("United States", true) }?.toCompanyTitleCase()
    return listOfNotNull(stadt.takeIf { it.isNotEmpty() }, rest.takeIf { it.isNotEmpty() }, ausland).joinToString(", ")
}

// Capitalised names of the directory in the usual spelling ("BRIDGEWATER ASSOCIATES, LP" becomes "Bridgewater Associates, LP").
internal fun String.toCompanyTitleCase(): String {
    if (this != uppercase()) return this
    return split(' ').joinToString(" ") { w ->
        val kurz = w.trimEnd(',', '.')
        if (kurz.length <= 2 || kurz in setOf("LLC", "LLP", "LP", "L.P", "USA", "II", "III", "IV")) w else w.lowercase().replaceFirstChar { it.uppercase() }
    }
}
