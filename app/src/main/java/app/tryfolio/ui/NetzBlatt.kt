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
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.netzProfil
import app.tryfolio.plattform.LogoBild

// [0.80] Sheet on a company or person of the network with a Wikipedia summary and data from Wikidata. The entry is only there
// if it is unambiguous via an id or a link in the network (market/NetzWiki.kt); otherwise the sheet stays with what
// the network itself knows.

// Name for display: if the node name is in a foreign script, the Latin label of the Wikidata entry
internal fun netzBlattName(k: Netz.Knoten, p: NetzWiki.Profil?): String {
    val name = k.anzeige(NetzAnzeige.deutsch())
    if (!Schrift.hatFremdschrift(name)) return name
    return p?.label?.takeIf { it.isNotBlank() && !Schrift.hatFremdschrift(it) } ?: name
}

// Compound adjectives ("suedafrikanisch-kanadisch-US-amerikanisch") break at the hyphens, never in the middle of a word:
// after every hyphen between two letters there is a zero-width break point (U+200B)
private val BINDESTRICH_ZWISCHEN_BUCHSTABEN = Regex("(?<=\\p{L})-(?=\\p{L})")

internal fun umbruchNachBindestrich(text: String): String = text.replace(BINDESTRICH_ZWISCHEN_BUCHSTABEN, "-​")

// Description with image, below it the article's summary. In the sheets on holders, persons and companies the text is
// shown in full from the start; a tap collapses it.
@Composable
internal fun NetzWikiText(p: NetzWiki.Profil, name: String) {
    var offen by rememberSaveable(p.qid) { mutableStateOf(true) }
    var bildFehler by remember(p.bild) { mutableStateOf(false) }
    // The image only appears with a known free licence (author and licence are in the source appendix)
    val mitBild = p.bildFrei() && !bildFehler
    if (mitBild || p.beschreibung.isNotBlank()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mitBild) {
                LogoBild(
                    url = p.bild, contentDescription = name, // Light background: dark seals and logos with a transparent background would otherwise be invisible on the dark sheet (empty area)
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Color(0xFFF2F2F2)),
                    contentScale = ContentScale.Crop, onSuccess = {}, onError = { bildFehler = true },
                )
                Spacer(Modifier.width(14.dp))
            }
            if (p.beschreibung.isNotBlank()) {
                Text(umbruchNachBindestrich(p.beschreibung), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
        }
    }
    if (p.auszug.isNotBlank()) GekuerzterText(umbruchNachBindestrich(p.auszug), offen) { offen = !offen }
    if (p.auszug.isNotBlank()) WikiSprachHinweis(p.sprache, Modifier.padding(horizontal = 20.dp))
}

// Links: article, SEC (CIK), GLEIF (LEI), Wikidata. Only what the node's ids yield.
@Composable
internal fun NetzLinkZeilen(k: Netz.Knoten, p: NetzWiki.Profil?) {
    val links = appLinks()
    val farbe = MaterialTheme.colorScheme.primary
    fun offne(url: String) { runCatching { links.openUri(url) } }
    p?.takeIf { it.artikel.isNotBlank() }?.let { w ->
        LbZeile(NetzTexte.t("blatt.wikipedia"), w.artikel.substringAfter("://").substringBefore('/'), farbe) { offne(w.artikel) }
    }
    k.cik?.takeIf { it.isNotBlank() }?.let { c ->
        LbZeile(NetzTexte.t("blatt.sec"), NetzTexte.t("blatt.sec.wert", c.trimStart('0').ifEmpty { "0" }), farbe) { offne(secAdresse(c)) }
    }
    k.lei?.takeIf { it.isNotBlank() }?.let { l ->
        LbZeile(NetzTexte.t("blatt.gleif"), NetzTexte.t("blatt.gleif.wert"), farbe) { offne("https://search.gleif.org/#/record/$l") }
    }
    p?.takeIf { it.qid.isNotBlank() }?.let { w ->
        LbZeile(NetzTexte.t("blatt.wikidata"), w.qid, farbe) { offne("https://www.wikidata.org/wiki/${w.qid}") }
    }
}

internal fun secAdresse(cik: String): String = "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=" + cik.trimStart('0').padStart(10, '0')

// Sources of the sheet for the appendix: only what contributed to the display
internal fun netzBlattQuellen(k: Netz.Knoten, p: NetzWiki.Profil?): List<QuelleLink> {
    val l = ArrayList<QuelleLink>()
    if (p != null && p.auszug.isNotBlank()) l += WikiQuellen.artikel(p.artikel, p.titel)
    if (p != null && p.bildFrei()) l += WikiQuellen.bild(p.bildUrheber, p.bildLizenz, p.bildLizenzUrl, p.bildSeite)
    if (p != null && p.qid.isNotBlank()) l += QuelleLink(NetzTexte.t("quelle.wikidata"), "https://www.wikidata.org/wiki/${p.qid}")
    k.cik?.takeIf { it.isNotBlank() }?.let { l += QuelleLink(NetzTexte.t("quelle.sec"), secAdresse(it)) }
    k.lei?.takeIf { it.isNotBlank() }?.let { l += QuelleLink(NetzTexte.t("quelle.gleif"), "https://search.gleif.org/#/record/$it") }
    return l
}

private const val PERSON_MAX_ZEILEN = 6

// Sheet on a person: name, description and summary (if unambiguously matched), the links in the network, life dates
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NetzPersonBlatt(state: AppState, k: Netz.Knoten, graph: Netz.Graph, onDismiss: () -> Unit) {
    var profil by remember(k.id) { mutableStateOf<NetzWiki.Profil?>(null) }
    LaunchedEffect(k.id) { profil = ohneAbbruch { state.netzProfil(k, graph) }.getOrNull() }
    val p = profil
    val name = netzBlattName(k, p)
    val heute = remember { NetzAnzeige.heute() }
    val kanten = remember(graph, k.id) { graph.kanten(k.id).filter { it.aktiv(heute) }.sortedBy { it.art.ordinal } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.Top) {
            Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            p?.let { NetzWikiText(it, name) }
            kanten.take(PERSON_MAX_ZEILEN).forEach { e ->
                LbZeile(e.rolle?.takeIf { it.isNotBlank() } ?: NetzAnzeige.artName(e.art), NetzAnzeige.name(graph, e.andere(k.id)))
            }
            if (kanten.size > PERSON_MAX_ZEILEN) LbHinweis(NetzTexte.zahl("weitere", kanten.size - PERSON_MAX_ZEILEN))
            p?.geboren?.let { LbZeile(NetzTexte.t("person.geboren"), it.toString()) }
            p?.gestorben?.let { LbZeile(NetzTexte.t("person.gestorben"), it.toString()) }
            p?.arbeitgeber?.forEach { LbZeile(NetzTexte.t("person.arbeitgeber"), it) }
            NetzLinkZeilen(k, p)
            QuellenAnhang(netzBlattQuellen(k, p))
        }
    }
}
