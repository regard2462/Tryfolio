package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Politik
import app.tryfolio.market.Praesidialdokumente
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Presidential documents (0.77): list in the Copytrading tab Politik under government and a row under „Politik und
// Behoerden“ (politics and authorities) on the page of a security. A document appears there if its title names a company of the catalog or a
// product of the security's sector; the row says what is in the title.

// Document with what is named in the title (catalog companies, products per fixed list).
internal class PraesidialEintrag(val dokument: Praesidialdokumente.Dokument, val genannt: List<String>)

private fun genannt(d: Praesidialdokumente.Dokument, firmen: List<String>): List<String> =
    firmen + Praesidialdokumente.themen(d).map { S.pdThema(it.id) }

// Line of the details: date, type, what is named in the title.
internal fun praesidialMeta(d: Praesidialdokumente.Dokument, genannt: List<String>): String =
    listOfNotNull(
        Politik.tag(d.tag).takeIf { it > 0 }?.let { Fmt.date(it) } ?: d.tag,
        S.pdArt(d.art.name),
        genannt.takeIf { it.isNotEmpty() }?.let { S.pdImTitel(it.joinToString(", ")) },
    ).joinToString(PUNKT)

private fun ab(): String = Uhr.heute().minusYears(1).toString()

// Documents of the last twelve months for the list in politics; null until they are there or if the fetch fails.
@Composable
internal fun rememberPraesidial(): List<PraesidialEintrag>? {
    var liste by remember { mutableStateOf<List<PraesidialEintrag>?>(null) }
    val versuch by PraesidialStatus.versuch.collectAsStateWithLifecycle()
    LaunchedEffect(versuch) {
        PraesidialStatus.laedt.value = true
        val dokumente = runCatching { Praesidialdokumente.laden(ab()) }.getOrNull()
        PraesidialStatus.laedt.value = false
        if (dokumente == null) return@LaunchedEffect
        // An error during assignment never ends the app: then the list is shown without company reference
        liste = withContext(Dispatchers.Default) {
            runCatching {
                val namen = Praesidialdokumente.vorbereiten(Catalog.get().aktien.map { it.n })
                dokumente.map { PraesidialEintrag(it, genannt(it, Praesidialdokumente.firmenVorbereitet(it, namen))) }
            }.getOrElse { dokumente.map { PraesidialEintrag(it, emptyList()) } }
        }
    }
    return liste
}

// State of the fetch: loading, and a counter for new attempts (button, network back)
internal object PraesidialStatus {
    val laedt = kotlinx.coroutines.flow.MutableStateFlow(true)
    val versuch = kotlinx.coroutines.flow.MutableStateFlow(0)
    fun nochmal() { versuch.value = versuch.value + 1 }
}

// Number of documents of the last 30 days.
internal fun praesidialNeu(liste: List<PraesidialEintrag>): Int {
    val grenze = Uhr.heute().minusDays(30).toString()
    return liste.count { it.dokument.tag >= grenze }
}

// Request from a link (News tab „Trump“): show the list under Politik > Regierung (politics > government) expanded right away.
internal object PraesidialStart {
    var offen = false
    fun nehmen(): Boolean = offen.also { offen = false }
}

// Links in the News tab „Trump“: Truth page with market reaction and the presidential documents with the count of the
// last 30 days; the tap leads to the expanded list.
@Composable
internal fun TrumpVerweise(oeffnen: (String) -> Unit) {
    NavRow(S.truthTitle, S.trumpMarktreaktion) { oeffnen(CopyRouten.TRUTH) }
    val liste = rememberPraesidial()
    // The row is shown even while the list is loading or the fetch failed (without a number), it is dropped only without documents
    if (liste == null || liste.isNotEmpty()) {
        NavRow(S.pdTitel, liste?.let { S.pdNeu(praesidialNeu(it)) }.orEmpty()) {
            PraesidialStart.offen = true
            CopyStart.setzen(app.tryfolio.data.WidgetZiel.COPY_REGIERUNG)
            oeffnen(CopyRouten.START)
        }
    }
}

// Collapsed: number of the last 30 days and the date of the latest, expanded the ten latest, below them the arrow
// for the rest of the twelve months.
internal fun LazyListScope.praesidialAbschnitt(
    state: app.tryfolio.AppState,
    liste: List<PraesidialEintrag>?,
    offen: Boolean,
    onOffen: () -> Unit,
    alle: Boolean,
    onAlle: () -> Unit,
) {
    if (liste.isNullOrEmpty()) return
    val neu = praesidialNeu(liste)
    val juengste = Politik.tag(liste.first().dokument.tag).takeIf { it > 0 }?.let { Fmt.date(it) }.orEmpty()
    item(key = "praesidial-kopf", contentType = "kern-kopf") {
        var info by rememberBlattOffen("PraesidialDokumente:info#1")
        WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.praesidial(), Modifier.fillMaxWidth()) {
            KernKopf(
                S.pdTitel,
                KernZeile(listOf(KernTeil(S.pdNeu(neu)), KernTeil(S.pdZuletzt(juengste)))),
                offen,
                onInfo = { info = true },
            ) { onOffen() }
        }
        if (info) MarktInfoBlatt(S.pdTitel, S.dp("pd.info")) { info = false }
    }
    if (!offen) return
    val sichtbar = if (alle) liste.take(MAX_LISTE) else liste.take(10)
    itemsIndexed(sichtbar, key = { _, e -> "praesidial-" + e.dokument.nummer.ifBlank { e.dokument.adresse } }, contentType = { _, _ -> "praesidial-zeile" }) { zeile, e ->
        val uri = appLinks()
        Column {
            if (zeile > 0) Trennlinie()
            Column(Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(e.dokument.adresse) } }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                PunktText(praesidialMeta(e.dokument, e.genannt), style = MaterialTheme.typography.bodySmall)
                Text(e.dokument.titel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
    if (liste.size > 10) item(key = "praesidial-mehr", contentType = "pfeil") {
        ListenPfeil(alle, label = if (alle) S.less else "${S.more} (${minOf(liste.size, MAX_LISTE) - 10})") { onAlle() }
    }
}

private const val MAX_LISTE = 80

// Documents of the last twelve months related to this security (company in the title or product of its sector), fetched once
// per page. Empty without a relation or on errors.
@Composable
internal fun praesidialFuerWert(symbol: String, name: String, industrie: String, merker: SeitenMerker?): List<Pair<Praesidialdokumente.Dokument, List<String>>> {
    var treffer by gemerkt<List<Pair<Praesidialdokumente.Dokument, List<String>>>?>(merker, "pd/$symbol") { null }
    LaunchedEffect(symbol, name, industrie) {
        if (treffer != null) return@LaunchedEffect
        val dokumente = runCatching { Praesidialdokumente.laden(ab()) }.getOrNull() ?: return@LaunchedEffect
        treffer = withContext(Dispatchers.Default) {
            val katalog = Catalog.get().aktien.firstOrNull { it.s == symbol }
            val katalogName = katalog?.n ?: name
            Praesidialdokumente.fuerWert(dokumente, ab(), katalogName, industrie, katalog?.i.orEmpty()).map { (d, b) ->
                d to (if (b.firma) listOf(katalogName) else emptyList()) + b.themen.map { S.pdThema(it.id) }
            }
        }
    }
    return treffer.orEmpty()
}
