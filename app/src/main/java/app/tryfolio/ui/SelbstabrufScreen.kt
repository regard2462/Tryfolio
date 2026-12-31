package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.engine.Boersenlinks
import app.tryfolio.market.IndexSelbst
import app.tryfolio.market.RegisterImportWelt
import app.tryfolio.plattform.SourcesBrowser
import app.tryfolio.plattform.sourcesInBrowser
import kotlinx.coroutines.launch

// Sources for self-retrieval: registries whose data the person loads themselves. The app opens the page and
// takes over the downloaded file.
@Composable
fun SelfFetchScreen(state: AppState, onBack: () -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberScrollState()
    val links = appLinks()
    val scope = rememberCoroutineScope()
    var offenId by rememberSaveable { mutableStateOf<String?>(null) }
    // Expanded source rows, separated by | (remembered)
    var offene by rememberSaveable { mutableStateOf("") }
    // [Globus Boersen 0.73] Stock exchange index in the app's browser
    var indexId by rememberSaveable { mutableStateOf<String?>(null) }
    // Expanded row of the list (type and ID)
    var aufId by rememberSaveable { mutableStateOf<String?>(null) }

    // Opened source or view source: page, allowed extensions, name pattern and title.
    class Ziel(val url: String, val endungen: List<String>, val muster: String, val name: String)

    val ziel = offenId?.let { id ->
        RegisterImportWelt.QUELLEN.firstOrNull { it.id == id }?.let { Ziel(it.url, it.endungen, it.muster, S.saName(it.id)) }
            ?: NUR_ANSEHEN.firstOrNull { it.id == id }?.let { Ziel(it.url, listOf("pdf", "csv", "xlsx", "html", "htm", "json"), "", S.saViewName(it.id)) }
    }

    // Sources open in the app's browser; view sources only on Android, on desktop the default browser remains.
    fun openResource(id: String, url: String, quelle: Boolean) {
        if (sourcesInBrowser() || quelle) offenId = id else runCatching { links.openUri(url) }
    }

    IndexSelbst.QUELLEN.firstOrNull { it.id == indexId }?.let { q ->
        InAppPage(
            Boersenlinks.Link(q.name, q.adresse), onZu = { indexId = null },
            onSeite = { html ->
                indexId = null
                scope.launch { state.showToast(if (state.adoptScrapedIndex(q.id, html)) S.globusIndexSelbstFertig else S.globusIndexSelbstLeer) }
            },
        )
    }
    if (ziel != null) {
        // The browser fills the screen; no swiping away, so that it does not collide with scrolling the page.
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            ScreenHeader(ziel.name, null, onBack = { offenId = null })
            SourcesBrowser(
                ziel.url, ziel.endungen, ziel.muster, Modifier.weight(1f).fillMaxWidth(),
                onDatei = { _, daten -> offenId = null; scope.launch { state.showToast(state.registerImport(daten)) } },
                onFehler = { state.showToast(S.saFehler) },
                onSchliessen = { offenId = null },
            )
        }
        return
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
        ScreenHeader(S.saTitel, null, onBack)
        ExpandableText(S.saEinleitung, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        // One row per source, by region; description, steps and Open only on expanding (one row open)
        val eintraege = selfFetchEntries()
        REGIONEN.forEach { region ->
            val inRegion = eintraege.filter { it.region == region }
            if (inRegion.isEmpty()) return@forEach
            SectionHeader(S.saRegion(region))
            inRegion.forEach { e ->
                val offen = aufId == e.schluessel
                Row(
                    Modifier.fillMaxWidth().clickable { aufId = if (offen) null else e.schluessel }.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(e.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text(S.saType(e.typ), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(8.dp))
                    ExpandArrow(offen)
                }
                if (offen) {
                    when (e.typ) {
                        "import" -> {
                            Text(S.saContent(e.id), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                            S.saSteps(e.id).forEachIndexed { i, st ->
                                Text(
                                    "${i + 1}. $st", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                                )
                            }
                            // Without a page: no button, the way is in the steps
                            if (e.url.isNotBlank()) OpenPageButton { openResource(e.id, e.url, quelle = true) }
                        }
                        "index" -> {
                            Text(e.zusatz, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                            Text(S.saIndexText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                            OpenPageButton { if (sourcesInBrowser()) indexId = e.id else runCatching { links.openUri(e.url) } }
                        }
                        else -> {
                            Text(S.saViewContent(e.id), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                            Text(S.saAnsehenText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                            OpenPageButton { if (e.extern) runCatching { links.openUri(e.url) } else openResource(e.id, e.url, quelle = false) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                SeparatorLine(Modifier, thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

// View-only sources (since 5.92): ID for the texts and page. The app fetches nothing itself here.
// extern: always in the default browser (inventories, freight, margin; previously own rows under „Selbst anstossen“).
internal class AnsehQuelle(val id: String, val url: String, val extern: Boolean = false)

internal val NUR_ANSEHEN = listOf(
    AnsehQuelle("bh", "https://www.bahrainbourse.com/"),
    AnsehQuelle("jm", "https://www.jamstockex.com/"),
    AnsehQuelle("il", "https://www.magna.isa.gov.il/"),
    AnsehQuelle("id", "https://www.idx.co.id/"),
    AnsehQuelle("jp", "https://disclosure2.edinet-fsa.go.jp/"),
    AnsehQuelle("kr", "https://dart.fss.or.kr/"),
    AnsehQuelle("pt", "https://www.cmvm.pt/"),
    AnsehQuelle("hr", "https://zse.hr/en"),
    AnsehQuelle("jefs", "https://pub.jefs.uscourts.gov/"),
    AnsehQuelle("ep", "https://www.europarl.europa.eu/meps/de/home"),
    AnsehQuelle("aph", "https://www.aph.gov.au/Senators_and_Members/Members/Register"),
    AnsehQuelle("oge", "https://www.oge.gov/web/oge.nsf/Officials%20Individual%20Disclosures%20Search%20Collection?OpenForm"),
    AnsehQuelle("lme", Anstossen.LME_BERICHT, extern = true),
    AnsehQuelle("comex", app.tryfolio.engine.ComexLager.BERICHT, extern = true),
    AnsehQuelle("fbx", Anstossen.FBX, extern = true),
    AnsehQuelle("baltic", Anstossen.BALTIC, extern = true),
    AnsehQuelle("finra", Anstossen.FINRA_MARGIN, extern = true),
)

// A row of the list: type is „import“ (read file), „index“ (check stock exchange index) or „ansehen“ (view).
private class SelbstEintrag(val typ: String, val id: String, val region: String, val name: String, val url: String, val extern: Boolean = false, val zusatz: String = "") {
    val schluessel get() = "$typ.$id"
}

// Order of the regions in the list.
private val REGIONEN = listOf("AM", "EU", "AS", "AF", "WL")

// Region per source: AM Americas, EU Europe, AS Asia and Oceania, AF Middle East and Africa, WL markets and commodities.
private val REGION_JE_ID = mapOf(
    "sedi" to "AM", "consob" to "EU", "bund" to "EU", "fca" to "EU", "bse" to "AS", "egx" to "AF", "kw" to "AF",
    "pl" to "EU", "li" to "EU", "mt" to "EU", "asx" to "AS",
    "adx" to "AF", "luse" to "AF", "bvrd" to "AM", "ttse" to "AM", "ilboursa" to "AF",
    "bh" to "AF", "jm" to "AM", "tt" to "AM", "il" to "AF", "id" to "AS", "jp" to "AS", "kr" to "AS", "pt" to "EU", "hr" to "EU",
    "jefs" to "AM", "stooq-ar" to "AM", "ep" to "EU", "aph" to "AS", "oge" to "AM",
)

private fun selfFetchEntries(): List<SelbstEintrag> = buildList {
    RegisterImportWelt.QUELLEN.forEach { add(SelbstEintrag("import", it.id, REGION_JE_ID[it.id] ?: "WL", S.saName(it.id), it.url)) }
    // Uniformly "Land: Quelle" (country: source) in the app's language (912)
    IndexSelbst.QUELLEN.forEach { add(SelbstEintrag("index", it.id, REGION_JE_ID[it.id] ?: "WL", app.tryfolio.i18n.Runde8aTexte.t("sa." + it.id).ifBlank { it.name }, it.adresse, zusatz = it.index)) }
    NUR_ANSEHEN.forEach { add(SelbstEintrag("ansehen", it.id, REGION_JE_ID[it.id] ?: "WL", S.saViewName(it.id), it.url, it.extern)) }
}

@Composable
private fun OpenPageButton(onClick: () -> Unit) {
    Text(
        S.saOeffnen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
        modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { onClick() }.padding(8.dp),
    )
}
