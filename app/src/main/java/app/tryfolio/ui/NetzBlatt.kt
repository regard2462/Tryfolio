package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Netz
import app.tryfolio.engine.Schrift
import app.tryfolio.i18n.NetzTexte
import app.tryfolio.market.NetzWiki
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.networkProfile
import app.tryfolio.plattform.LogoImage

// [0.80] Sheet on a company or person of the network with a Wikipedia summary and data from Wikidata. The entry is only there
// if it is unambiguous via an id or a link in the network (market/NetzWiki.kt); otherwise the sheet stays with what
// the network itself knows.

// Name for display: if the node name is in a foreign script, the Latin label of the Wikidata entry
internal fun netSheetName(k: Netz.Knoten, p: NetzWiki.Profil?): String {
    val name = k.displayOf(NetzAnzeige.inGerman())
    if (!Schrift.hasForeignScript(name)) return name
    return p?.label?.takeIf { it.isNotBlank() && !Schrift.hasForeignScript(it) } ?: name
}

// Compound adjectives ("suedafrikanisch-kanadisch-US-amerikanisch") break at the hyphens, never in the middle of a word:
// after every hyphen between two letters there is a zero-width break point (U+200B)
private val BINDESTRICH_ZWISCHEN_BUCHSTABEN = Regex("(?<=\\p{L})-(?=\\p{L})")

internal fun breakAfterHyphen(text: String): String = text.replace(BINDESTRICH_ZWISCHEN_BUCHSTABEN, "-​")

// Description with image, below it the article's summary. In the sheets on holders, persons and companies the text is
// shown in full from the start; a tap collapses it.
@Composable
internal fun NetWikiText(p: NetzWiki.Profil, name: String) {
    var offen by rememberSaveable(p.qid) { mutableStateOf(true) }
    var bildFehler by remember(p.bild) { mutableStateOf(false) }
    // The image only appears with a known free licence (author and licence are in the source appendix)
    val mitBild = p.isImageFree() && !bildFehler
    if (mitBild || p.beschreibung.isNotBlank()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mitBild) {
                LogoImage(
                    url = p.bild, contentDescription = name, // Light background: dark seals and logos with a transparent background would otherwise be invisible on the dark sheet (empty area)
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Color(0xFFF2F2F2)),
                    contentScale = ContentScale.Crop, onSuccess = {}, onError = { bildFehler = true },
                )
                Spacer(Modifier.width(14.dp))
            }
            if (p.beschreibung.isNotBlank()) {
                Text(breakAfterHyphen(p.beschreibung), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
        }
    }
    if (p.auszug.isNotBlank()) TruncatedText(breakAfterHyphen(p.auszug), offen) { offen = !offen }
    if (p.auszug.isNotBlank()) WikiLanguageNote(p.sprache, Modifier.padding(horizontal = 20.dp))
}

// Links: article, SEC (CIK), GLEIF (LEI), Wikidata. Only what the node's ids yield.
@Composable
internal fun NetLinkRows(k: Netz.Knoten, p: NetzWiki.Profil?) {
    val links = appLinks()
    val farbe = MaterialTheme.colorScheme.primary
    fun openExternalUrl(url: String) { runCatching { links.openUri(url) } }
    p?.takeIf { it.artikel.isNotBlank() }?.let { w ->
        LbRow(NetzTexte.t("blatt.wikipedia"), w.artikel.substringAfter("://").substringBefore('/'), farbe) { openExternalUrl(w.artikel) }
    }
    k.cik?.takeIf { it.isNotBlank() }?.let { c ->
        LbRow(NetzTexte.t("blatt.sec"), NetzTexte.t("blatt.sec.wert", c.trimStart('0').ifEmpty { "0" }), farbe) { openExternalUrl(secUrl(c)) }
    }
    k.lei?.takeIf { it.isNotBlank() }?.let { l ->
        LbRow(NetzTexte.t("blatt.gleif"), NetzTexte.t("blatt.gleif.wert"), farbe) { openExternalUrl("https://search.gleif.org/#/record/$l") }
    }
    p?.takeIf { it.qid.isNotBlank() }?.let { w ->
        LbRow(NetzTexte.t("blatt.wikidata"), w.qid, farbe) { openExternalUrl("https://www.wikidata.org/wiki/${w.qid}") }
    }
}

internal fun secUrl(cik: String): String = "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=" + cik.trimStart('0').padStart(10, '0')

// Sources of the sheet for the appendix: only what contributed to the display
internal fun netSheetSources(k: Netz.Knoten, p: NetzWiki.Profil?): List<QuelleLink> {
    val l = ArrayList<QuelleLink>()
    if (p != null && p.auszug.isNotBlank()) l += WikiQuellen.wikiArticleSourceLink(p.artikel, p.titel)
    if (p != null && p.isImageFree()) l += WikiQuellen.pictureOf(p.bildUrheber, p.bildLizenz, p.bildLizenzUrl, p.bildSeite)
    if (p != null && p.qid.isNotBlank()) l += QuelleLink(NetzTexte.t("quelle.wikidata"), "https://www.wikidata.org/wiki/${p.qid}")
    k.cik?.takeIf { it.isNotBlank() }?.let { l += QuelleLink(NetzTexte.t("quelle.sec"), secUrl(it)) }
    k.lei?.takeIf { it.isNotBlank() }?.let { l += QuelleLink(NetzTexte.t("quelle.gleif"), "https://search.gleif.org/#/record/$it") }
    return l
}

private const val PERSON_MAX_ZEILEN = 6

// Sheet on a person: name, description and summary (if unambiguously matched), the links in the network, life dates
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NetPersonSheet(state: AppState, k: Netz.Knoten, graph: Netz.Graph, onDismiss: () -> Unit) {
    var profil by remember(k.id) { mutableStateOf<NetzWiki.Profil?>(null) }
    LaunchedEffect(k.id) { profil = rethrowCancellation { state.networkProfile(k, graph) }.getOrNull() }
    val p = profil
    val name = netSheetName(k, p)
    val heute = remember { NetzAnzeige.heute() }
    val kanten = remember(graph, k.id) { graph.edgesOf(k.id).filter { it.activeOnes(heute) }.sortedBy { it.art.ordinal } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.Top) {
            Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            p?.let { NetWikiText(it, name) }
            kanten.take(PERSON_MAX_ZEILEN).forEach { e ->
                LbRow(e.rolle?.takeIf { it.isNotBlank() } ?: NetzAnzeige.relationKindName(e.art), NetzAnzeige.name(graph, e.oppositeEnd(k.id)))
            }
            if (kanten.size > PERSON_MAX_ZEILEN) LbNote(NetzTexte.numberFrom("weitere", kanten.size - PERSON_MAX_ZEILEN))
            p?.geboren?.let { LbRow(NetzTexte.t("person.geboren"), it.toString()) }
            p?.gestorben?.let { LbRow(NetzTexte.t("person.gestorben"), it.toString()) }
            p?.arbeitgeber?.forEach { LbRow(NetzTexte.t("person.arbeitgeber"), it) }
            NetLinkRows(k, p)
            SourcesAppendix(netSheetSources(k, p))
        }
    }
}
