package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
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
import app.tryfolio.OrgInfoAntwort
import app.tryfolio.data.Lang
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.NetzTexte
import app.tryfolio.i18n.OrgInfoTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.OrgInfo
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.orgInfo

// [0.81] Infoblatt zu einem Kasten eines Organigramms, in Liste und Grafik derselbe Weg: Kurztext aus Wikipedia (Zuordnung und
// Lizenz in market/OrgInfo.kt), darunter Verweise auf Artikel, Webseite, Verband, GLEIF und Wikidata. Abgerufen wird erst hier.

private fun host(url: String): String = url.substringAfter("://").removePrefix("www.").substringBefore('/')

// Quellen des Blatts fuer den Anhang: nur was zur Anzeige beitrug (Text der Wikipedia, Bild)
internal fun orgInfoQuellen(p: app.tryfolio.market.NetzWiki.Profil?, deutsch: Boolean): List<QuelleLink> {
    if (p == null || p.auszug.isBlank()) return emptyList()
    val l = ArrayList<QuelleLink>()
    l += QuelleLink(OrgInfoTexte.text(deutsch, "quelle.wikipedia", listOf(p.titel)), p.artikel.ifBlank { null })
    l += WikiQuellen.lizenz(deutsch)
    if (p.bildFrei()) l += WikiQuellen.bild(p.bildUrheber, p.bildLizenz, p.bildLizenzUrl, p.bildSeite, deutsch)
    return l
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrgInfoBlatt(state: AppState, z: OrgGrafik.Ziel.Info, onDismiss: () -> Unit) {
    val anfrage = remember(z) { OrgInfo.Anfrage(z.name, z.art, z.landDe, z.landEn, z.qid, z.landA2, z.firma) }
    var antwort by remember(z) { mutableStateOf<OrgInfoAntwort?>(null) }
    LaunchedEffect(z) { antwort = ohneAbbruch { state.orgInfo(anfrage) }.getOrNull() ?: OrgInfoAntwort(null, true) }
    val deutsch = I18n.lang == Lang.DE
    val links = appLinks()
    val farbe = MaterialTheme.colorScheme.primary
    fun offne(url: String) { runCatching { links.openUri(url) } }
    val a = antwort
    val p = a?.profil
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        // Eigener Griff mit deutscher Beschriftung: die Vorgabe der Bibliothek heisst fuer ein Blatt "Tabelle schliessen"
        dragHandle = {
            val zu = app.tryfolio.i18n.Runde7eTexte.t("blatt.zu")
            androidx.compose.foundation.layout.Box(
                Modifier.padding(vertical = 22.dp).size(width = 32.dp, height = 4.dp).clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)).semantics { contentDescription = zu },
            ) {}
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.Top) {
            Text(z.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            z.unter?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            }
            when {
                a == null -> EmptyHint(S.trLaedt)
                p != null -> NetzWikiText(p, z.name)
                a.spaeter -> LbAbsatz(OrgInfoTexte.t("spaeter"), farbe = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> LbAbsatz(OrgInfoTexte.t("leer"), farbe = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (p != null && p.artikel.isNotBlank()) LbZeile(NetzTexte.t("blatt.wikipedia"), host(p.artikel), farbe) { offne(p.artikel) }
            else if (a != null) {
                val sprache = if (deutsch) "de" else "en"
                val url = OrgInfo.suchLink(sprache, OrgInfo.suchtext(anfrage, sprache)) { java.net.URLEncoder.encode(it, "UTF-8") }
                LbZeile(OrgInfoTexte.t("suche"), OrgInfoTexte.t("suche.wert"), farbe) { offne(url) }
            }
            z.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { u ->
                LbZeile(OrgInfoTexte.t("webseite"), host(u), farbe) { offne(u) }
            }
            z.verband?.let { (name, u) -> LbZeile(OrgInfoTexte.t("verband"), name, farbe) { offne(u) } }
            z.lei.takeIf { it.isNotBlank() }?.let { l ->
                LbZeile(NetzTexte.t("blatt.gleif"), NetzTexte.t("blatt.gleif.wert"), farbe) { offne("https://search.gleif.org/#/record/$l") }
            }
            (p?.qid?.takeIf { it.isNotBlank() } ?: z.qid.takeIf { it.isNotBlank() })?.let { q ->
                LbZeile(NetzTexte.t("blatt.wikidata"), q, farbe) { offne("https://www.wikidata.org/wiki/$q") }
            }
            QuellenAnhang(orgInfoQuellen(p, deutsch))
        }
    }
}
