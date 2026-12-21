package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusLand
import app.tryfolio.halterEbene
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.OrgInfoTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.netzProfil
import app.tryfolio.orgInfo
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// [Countries companies 0.73] Sheet for a company without a stock page (no ticker at Yahoo Finance or not listed):
// industry, headquarters, exchange, owner, value with year and the Wikipedia extract where there is an article.
// Employees, founding and owner from Wikidata (CC0).
internal class FirmaDaten(
    val name: String, val branche: String, val boerse: String, val staat: Boolean, val wert: Double?, val jahr: Int?,
    val sitz: GlobusLand?, val kontext: String,
    // [0.80] Nodes of the network: Wikipedia and Wikidata then come only via its ids and links, never via the name
    val knoten: app.tryfolio.engine.Netz.Knoten? = null, val graph: app.tryfolio.engine.Netz.Graph? = null,
    // Holders from "Eigentuemer und Rechte" (funds, managers): without an article of their own, the brand or group behind them counts
    val halter: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FirmaBlatt(state: AppState, f: FirmaDaten, onDismiss: () -> Unit) {
    val deutsch = I18n.locale.language == "de"
    // Key: the node or the name (FirmaDaten is recreated on every build, the sheet must not reload because of it)
    val schluessel = f.knoten?.id ?: f.name
    var auszug by remember(schluessel) { mutableStateOf<AppState.FirmaAuszug?>(null) }
    var wdName by remember(schluessel) { mutableStateOf<app.tryfolio.market.FirmaWikidata.Angaben?>(null) }
    var profil by remember(schluessel) { mutableStateOf<app.tryfolio.market.NetzWiki.Profil?>(null) }
    // [0.81] Wikipedia short text and link via the same mapping as in the org charts' info sheet (id from Wikidata, otherwise name)
    var wikiInfo by remember(schluessel) { mutableStateOf<app.tryfolio.market.NetzWiki.Profil?>(null) }
    val links = appLinks()
    val nk = f.knoten
    // All fetches finished (even without a match): only then is "Keine Beschreibung gefunden" (no description found) shown
    var fertig by remember(schluessel) { mutableStateOf(false) }
    LaunchedEffect(schluessel) {
        if (nk != null) {
            profil = ohneAbbruch { state.netzProfil(nk, f.graph ?: app.tryfolio.engine.Netz.Graph(mapOf(nk.id to nk), emptyList())) }.getOrNull()
        } else coroutineScope {
            launch { auszug = ohneAbbruch { state.firmaAuszug(f.name) }.getOrNull() }
            launch {
                val w = ohneAbbruch { state.firmaWikidata(f.name) }.getOrNull()
                wdName = w
                val art = app.tryfolio.engine.OrgGrafik.InfoArt.FIRMA
                val anfrage = app.tryfolio.market.OrgInfo.Anfrage(
                    f.name, art, landDe = f.sitz?.name(true).orEmpty(), landEn = f.sitz?.name(false).orEmpty(),
                    qid = w?.kennung.orEmpty(), halter = f.halter,
                )
                suspend fun lies(a: app.tryfolio.market.OrgInfo.Anfrage) =
                    ohneAbbruch { state.orgInfo(a) }.getOrNull()?.profil?.takeIf { it.auszug.isNotBlank() }
                var info = lies(anfrage)
                if (info == null && f.halter) {
                    // Entry with an id but no Wikipedia article: search via the name and the brand behind it
                    if (anfrage.qid.isNotBlank()) info = lies(app.tryfolio.market.OrgInfo.Anfrage(f.name, art, halter = true))
                    // Belongs to (Wikidata, the same level as in the org chart): the article of the owner or the parent
                    if (info == null) {
                        val ebene = ohneAbbruch { state.halterEbene(f.name, w?.kennung.orEmpty()) }.getOrNull()
                        for (m in ebene?.eigner.orEmpty().take(2)) {
                            info = lies(app.tryfolio.market.OrgInfo.Anfrage(m.name, art, qid = m.qid))
                            if (info != null) break
                        }
                    }
                }
                wikiInfo = info
            }
        }
        fertig = true
    }
    // Weak data from Wikidata (old employee count, impossible years) is left out
    val wd = (if (nk != null) profil?.firma else wdName)?.let { app.tryfolio.market.FirmaWikidata.brauchbar(it, app.tryfolio.engine.Uhr.heute().year) }
    val titel = if (nk != null) netzBlattName(nk, profil) else f.name
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(titel, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            if (nk != null) profil?.let { NetzWikiText(it, titel) }
            if (f.branche.isNotBlank()) LbZeile(S.globusFirmaBranche, S.industryName(f.branche))
            // Headquarters: the city from Wikidata, otherwise the country
            val ort = wd?.sitz?.takeIf { it.isNotBlank() } ?: f.sitz?.name(deutsch)
            ort?.let { LbZeile(S.globusFirmaSitz, it) }
            wd?.gegruendet?.let { LbZeile(S.globusFirmaGegruendet, it.toString()) }
            wd?.mitarbeiter?.let { LbZeile(S.globusFirmaMitarbeiter, Fmt.num(it.toDouble(), 0) + (wd?.mitarbeiterJahr?.let { j -> " ($j)" } ?: "")) }
            wd?.eigentuemer?.takeIf { it.isNotBlank() && !f.staat }?.let { LbZeile(S.globusFirmaEigner, it) }
            wd?.mutter?.takeIf { it.isNotBlank() }?.let { LbZeile(S.globusFirmaMutter, it) }
            if (f.boerse.isNotBlank()) LbZeile(S.globusFirmaBoerse, f.boerse)
            if (f.staat) LbZeile(S.globusFirmaEigner, S.globusFirmaStaat)
            wd?.website?.takeIf { it.isNotBlank() }?.let { w ->
                LbZeile(S.globusFirmaWebsite, w.substringAfter("://").removePrefix("www.").trimEnd('/'), MaterialTheme.colorScheme.primary) { runCatching { links.openUri(w) } }
            }
            f.wert?.let { LbZeile(S.globusFirmaWert, Fmt.compactMoney(it) + (f.jahr?.let { j -> " ($j)" } ?: "")) }
            if (nk == null) {
                // Wikipedia: short text with picture (where free), link; without a mapping the simple extract
                val w = wikiInfo
                if (w != null) {
                    // The article belongs to the brand or the group behind it: this is stated
                    if (f.halter && app.tryfolio.market.OrgInfo.andererName(f.name, w.titel)) LbHinweis(OrgInfoTexte.t("konzern", w.titel))
                    NetzWikiText(w, titel)
                } else auszug?.let { LbAbsatz(it.text) }
                if (w != null && w.artikel.isNotBlank()) {
                    LbZeile(app.tryfolio.i18n.NetzTexte.t("blatt.wikipedia"), w.artikel.substringAfter("://").removePrefix("www.").substringBefore('/'), MaterialTheme.colorScheme.primary) {
                        runCatching { links.openUri(w.artikel) }
                    }
                }
                // Holders: never an empty sheet. Without a find there is a sentence, plus the search in Wikipedia and Wikidata
                if (f.halter) {
                    val farbe = MaterialTheme.colorScheme.primary
                    val qid = (w?.qid?.takeIf { it.isNotBlank() } ?: wd?.kennung?.takeIf { it.isNotBlank() }).orEmpty()
                    if (fertig && w == null && auszug == null) {
                        LbAbsatz(OrgInfoTexte.t("keine"), farbe = MaterialTheme.colorScheme.onSurfaceVariant)
                        val sprache = if (deutsch) "de" else "en"
                        val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
                        val wp = app.tryfolio.market.OrgInfo.suchLink(sprache, f.name, enc)
                        LbZeile(OrgInfoTexte.t("suche"), OrgInfoTexte.t("suche.wert"), farbe) { runCatching { links.openUri(wp) } }
                        if (qid.isBlank()) {
                            val wdu = "https://www.wikidata.org/w/index.php?search=" + enc(f.name)
                            LbZeile(OrgInfoTexte.t("suche.wikidata"), OrgInfoTexte.t("suche.wert"), farbe) { runCatching { links.openUri(wdu) } }
                        }
                    }
                    if (qid.isNotBlank()) LbZeile(app.tryfolio.i18n.NetzTexte.t("blatt.wikidata"), qid, farbe) { runCatching { links.openUri("https://www.wikidata.org/wiki/$qid") } }
                }
            }
            if (f.kontext.isNotBlank()) LbHinweis(f.kontext)
            if (nk != null) {
                NetzLinkZeilen(nk, profil)
                QuellenAnhang(netzBlattQuellen(nk, profil))
            }
            // Wikipedia requires title, licence with link and the note on the abridgement wherever an extract is shown
            if (nk == null && wikiInfo != null) QuellenAnhang(orgInfoQuellen(wikiInfo, deutsch))
            else if (nk == null && auszug != null) QuellenAnhang(WikiQuellen.artikel(auszug?.artikel, f.name))
        }
    }
}
