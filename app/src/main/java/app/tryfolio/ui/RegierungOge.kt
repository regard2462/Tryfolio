package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.Politik
import app.tryfolio.market.RegierungOge
import app.tryfolio.engine.VermoegenAnzeige
import app.tryfolio.market.Vermoegen

// Further members of the government (since 5.91): secretaries, Fed governors and senior officials with transaction
// reports (OGE 278-T) at the OGE or on whitehouse.gov. The app fetches list and filings on the device, for
// personal use; the president's page stays as it is.

// Route of a person's page.
internal fun ogeRoute(id: String) = "copy-o/$id"

// People below the president in the government list, newest filing first.
internal fun LazyListScope.ogePeopleItems(state: AppState, d: RegierungOge.Datei?, laedt: Boolean, gefolgt: Set<String>, oeffnen: (String) -> Unit) {
    item(key = "oge-kopf") { SectionHeader(S.ogeTitel) }
    val personen = d?.personen.orEmpty()
    if (personen.isEmpty()) {
        item(key = "oge-leer") { if (laedt) CopyLoading() else CopyNote(S.ogeLeer) }
        return
    }
    // While the filings are still being read, the numbers rise before your eyes: until then only name and office (round 9a, 2509)
    if (laedt) item(key = "oge-laedt") { CopyLoading() }
    itemsIndexed(personen, key = { _, it -> "oge-" + it.id }, contentType = { _, _ -> "oge-person" }) { zi, p ->
        val foto = remember(p.id) { Fotos.von(state, "o:${p.id}") }
        val anzahl = remember(p) { p.meldungen.sumOf { it.geschaefte.size } }
        // Office on its own line, below it wealth (since 5.92), trades and latest filing
        val punkte = if (laedt) emptyList() else listOfNotNull(
            RegierungOge.currentAssetFiling(p)?.let { v -> netWorthAbove(RegierungOge.toAssetRange(p, v))?.let { S.rgWealth(it) } },
            if (anzahl > 0) S.copyTradesCount(anzahl) else S.ogeFilings(p.meldungen.size),
            p.letzte.takeIf { it.isNotBlank() }?.let { S.copyLast(Fmt.date(Politik.dayOf(it))) },
        )
        val amt = remember(p.amt, p.behoerde) { listOf(p.amt, p.behoerde).filter { it.isNotBlank() }.distinct().joinToString(", ") }
        WithDivider(zi > 0) { GovernmentRow(p.name, amt, punkte, "o:${p.id}" in gefolgt, foto) { oeffnen(ogeRoute(p.id)) } }
    }
}

// Items of a line joined with „ · “; wrapping only between the items (non-breaking spaces inside).
internal fun joinBulletPoints(punkte: List<String>): String =
    punkte.filter { it.isNotBlank() }.joinToString("\u00A0 ") { it.trim().replace(' ', '\u00A0') }

// Government person in the list (since 5.92): name, office in at most two lines, below it the items.
@Composable
internal fun GovernmentRow(
    name: String, amt: String?, punkte: List<String>, gefolgt: Boolean,
    foto: app.tryfolio.market.Personenbilder.Foto? = null, onClick: () -> Unit,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        PersonPicture(foto, name, size = 38)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            if (!amt.isNullOrBlank()) Text(amt, style = MaterialTheme.typography.bodySmall, color = grau)
            if (punkte.isNotEmpty()) Text(joinBulletPoints(punkte), style = MaterialTheme.typography.bodySmall, color = grau)
        }
        if (gefolgt) Icon(Icons.Filled.Star, S.copyFollowing, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
    }
}

// Lower bound of net worth as „ueber X“ (over X) for the list; null if the loans can push it below zero.
internal fun netWorthAbove(v: Vermoegen.E): String? = VermoegenAnzeige.partsOf(v).nettoVon?.takeIf { it > 0 }?.let { S.copyOver(vmSingleText(it)) }

// Wealth per the newest financial disclosure (since 5.92), expandable with parts, short note and the PDF.
@Composable
internal fun OgeWealthRow(p: RegierungOge.Person, m: RegierungOge.VMeldung, laden: (String) -> Unit) {
    var offen by remember(m.pdf) { mutableStateOf(false) }
    val t = remember(p, m) { VermoegenAnzeige.partsOf(RegierungOge.toAssetRange(p, m)) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable { offen = !offen }.padding(vertical = 8.dp)) {
        Text(S.ogeVmTitle(m.art, m.jahr), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
        AssetPartRows(t)
        if (offen) Column(Modifier.padding(horizontal = 20.dp)) {
            Text(listOfNotNull(vmUnknownText(t), S.vmItems(t.posten)).joinToString(" "), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 4.dp))
            BulletText(S.ogeVmHinweis, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 4.dp))
        }
    }
    if (offen) {
        // Original of the filing into the download folder
        Row(
            Modifier.fillMaxWidth().clickable { laden(m.pdf) }.padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.ogeVmPdf(Fmt.date(Politik.dayOf(m.stand))), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f))
            Text(S.pdfKurz, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link)
            Icon(Icons.Outlined.FileDownload, S.pdfLaden, tint = LocalSignal.current.link, modifier = Modifier.padding(start = 4.dp).size(16.dp))
        }
    }
}

@Composable
fun OgePersonScreen(state: AppState, id: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val d by state.ogeRegierung.collectAsStateWithLifecycle()
    var laedt by remember(id) { mutableStateOf(true) }
    LaunchedEffect(id) {
        runCatching { state.loadOge(id) }
        laedt = false
    }
    val p = d?.personen?.firstOrNull { it.id == id }
    val alle = remember(p) { p?.let { RegierungOge.daten(it) }.orEmpty() }
    val gelesen = remember(alle) { alle.filter { it.second != null } }
    val offen = alle.size - gelesen.size
    val laden = rememberPdfLoader(state)
    PoliticianPage(
        state = state, titel = p?.name ?: id, untertitel = p?.let { listOf(it.amt, it.behoerde).filter { s -> s.isNotBlank() }.distinct().joinToString(", ") }?.ifBlank { null },
        folgeKey = "o:$id",
        // While PDFs are still being read, the page counts as loading
        daten = if (laedt && offen > 0 && gelesen.isEmpty()) null else gelesen,
        meldungenText = S.copyFilingsAll, papier = emptyList(),
        verlaufBereit = !laedt, verlauf = { g -> VerlaufLader.congressOf(state, "o:$id", g) },
        hinweis = S.ogeHinweis, notiz = null, onBack = onBack, onOpen = onOpen,
        meldungenAnzahl = alle.size, leer = !laedt && p == null,
        zusatz = p?.meldungen?.firstOrNull()?.let { m ->
            {
                RegierungOge.currentAssetFiling(p)?.let { v -> OgeWealthRow(p, v, laden) }
                if (offen > 0 && !laedt) CopyNote(S.ogeUnparsed(offen))
                NavRow(S.ogePdf(Fmt.date(Politik.dayOf(m.tag))), S.pdfLaden) { laden(m.pdf) }
            }
        },
        // Picture, party and PDF of each filing (since 5.92); filing header o-<id>-<number> as in RegierungOge.daten
        foto = Fotos.von(state, "o:$id"),
        // The Fed is non-partisan: no party line for the chair and the members of the Board of Governors (round 9a, 2511)
        info = Infos.von(state, "o:$id")?.let { i -> if (app.tryfolio.engine.Runde9a.isNonPartisanOffice(p?.amt.orEmpty() + " " + p?.behoerde.orEmpty())) i.copy(pa = "") else i },
        pdf = { k -> k.docId.substringAfterLast('-').toIntOrNull()?.let { p?.meldungen?.getOrNull(it)?.pdf } },
    )
}
