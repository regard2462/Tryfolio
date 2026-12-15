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

// [0.80] Blatt zu einer Firma oder Person des Netzes mit Wikipedia-Kurzfassung und Angaben aus Wikidata. Der Eintrag steht nur,
// wenn er ueber eine Kennung oder eine Verbindung im Netz eindeutig ist (market/NetzWiki.kt); sonst bleibt das Blatt bei dem,
// was das Netz selbst weiss.

// Name zur Anzeige: steht der Knotenname in fremder Schrift, die lateinische Beschriftung des Wikidata-Eintrags
internal fun netzBlattName(k: Netz.Knoten, p: NetzWiki.Profil?): String {
    val name = k.anzeige(NetzAnzeige.deutsch())
    if (!Schrift.hatFremdschrift(name)) return name
    return p?.label?.takeIf { it.isNotBlank() && !Schrift.hatFremdschrift(it) } ?: name
}

// Zusammengesetzte Eigenschaftswoerter ("suedafrikanisch-kanadisch-US-amerikanisch") brechen an den Bindestrichen um, nie mitten im Wort:
// nach jedem Bindestrich zwischen zwei Buchstaben steht eine Umbruchstelle ohne Breite (U+200B)
private val BINDESTRICH_ZWISCHEN_BUCHSTABEN = Regex("(?<=\\p{L})-(?=\\p{L})")

internal fun umbruchNachBindestrich(text: String): String = text.replace(BINDESTRICH_ZWISCHEN_BUCHSTABEN, "-​")

// Beschreibung mit Bild, darunter die Kurzfassung des Artikels. In den Blaettern zu Haltern, Personen und Firmen steht der Text
// von Anfang an ganz da; ein Tipp klappt ihn zu.
@Composable
internal fun NetzWikiText(p: NetzWiki.Profil, name: String) {
    var offen by rememberSaveable(p.qid) { mutableStateOf(true) }
    var bildFehler by remember(p.bild) { mutableStateOf(false) }
    // Das Bild erscheint nur mit bekannter freier Lizenz (Urheber und Lizenz stehen im Quellenanhang)
    val mitBild = p.bildFrei() && !bildFehler
    if (mitBild || p.beschreibung.isNotBlank()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mitBild) {
                LogoBild(
                    url = p.bild, contentDescription = name, // Heller Grund: dunkle Siegel und Logos mit durchsichtigem Hintergrund sind sonst auf dem dunklen Blatt unsichtbar (leere Flaeche)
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

// Verweise: Artikel, SEC (CIK), GLEIF (LEI), Wikidata. Nur was die Kennungen des Knotens hergeben.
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

// Quellen des Blatts fuer den Anhang: nur was zur Anzeige beitrug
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

// Blatt zu einer Person: Name, Beschreibung und Kurzfassung (wenn eindeutig zugeordnet), die Verbindungen im Netz, Lebensdaten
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
