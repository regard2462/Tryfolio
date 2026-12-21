package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Investorenbriefe
import app.tryfolio.i18n.S
import app.tryfolio.market.Handelnde
import app.tryfolio.market.Investoren
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// What investors write (5.92): excerpts from fund managers' letters on a stock with direction and assessment of
// self-interest (position per 13F, major shareholder filing or own statement, whether the statement fits it, type of
// sender, promotion). A summary at the top. Without a match, US stocks only get the link to the search on
// hfbestideas.com and the note about the SEC field, otherwise nothing. Tapping ‚Mehr aus dem Brief‘ (more from the letter) shows the
// passage from the stored letter.

private fun quarterFromDate(stichtag: String): String =
    runCatching { java.time.LocalDate.parse(stichtag.take(10)) }.getOrNull()?.let { "Q${(it.monthValue - 1) / 3 + 1} ${it.year}" } ?: stichtag

private fun to13fChange(w: Investoren.Wandel?): Investorenbriefe.F13 = when (w) {
    Investoren.Wandel.NEU -> Investorenbriefe.F13.NEU
    Investoren.Wandel.ERHOEHT -> Investorenbriefe.F13.ERHOEHT
    Investoren.Wandel.VERRINGERT -> Investorenbriefe.F13.VERRINGERT
    Investoren.Wandel.VERKAUFT -> Investorenbriefe.F13.VERKAUFT
    else -> Investorenbriefe.F13.HAELT
}

// Domain for the source line: „givernycapital.com“.
private val DOMAIN_MUSTER = Regex("^https?://(?:www\\.|info\\.)?([^/:?#]+)")

private fun domain(link: String): String =
    DOMAIN_MUSTER.find(link)?.groupValues?.get(1) ?: link

// This many reports the table shows, the rest is behind the list arrow.
private const val ANZAHL_ZEILEN = 8

private class Zeile(val f: Investorenbriefe.Fundstelle, val e: Investorenbriefe.Einordnung, val stand13f: String)

// Loader of the card: fetches the letters, searches for the matches and computes the rows once (all in the page's memo) and passes
// them as a model to the page's LazyColumn (investorLettersSection): one entry per letter. Draws nothing itself;
// info and passage are in InvestorLetterDialogs.
@Composable
internal fun InvestorLettersCard(state: AppState, symbol: String, name: String, usWert: Boolean, onOpenRoute: (String) -> Unit, merker: SeitenMerker) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val secFormen by state.secFormen.collectAsStateWithLifecycle()
    val uri = appLinks()
    val mitSec = usWert && SecInsider.identifierOf(settings.secKontakt) != null
    var eigene by remembered<List<Investorenbriefe.Fundstelle>?>(merker, "briefe/eigene") { null }
    var briefe by remembered<List<Investorenbriefe.Brief>>(merker, "briefe/briefe") { emptyList() }
    var sec by remembered<List<Investorenbriefe.Fundstelle>>(merker, "briefe/sec") { emptyList() }
    // For which name the matches were searched: nothing is searched again when scrolling back
    var eigeneFuer by remembered<String?>(merker, "briefe/eigeneFuer") { null }
    var secFuer by remembered<String?>(merker, "briefe/secFuer") { null }
    val alleZustand = merker.zustand("briefe/alle") { false }
    val wahlZustand = merker.zustand<Int?>("briefe/wahl") { null }
    val geoeffnet = merker.zustand("briefe/geoeffnet") { emptySet<String>() }
    val info = merker.zustand("briefe/info") { false }
    val offen = merker.zustand<Zeile?>("briefe/offen") { null }

    LaunchedEffect(symbol, name) {
        if (eigeneFuer == name && eigene != null) return@LaunchedEffect
        val suche = Investorenbriefe.Suche(name, symbol)
        suspend fun suchen(briefe: List<Investorenbriefe.Brief>) = withContext(Investorenbriefe.rechnen) {
            briefe.mapNotNull { b -> runCatching { Investorenbriefe.cachedLetterFinding(b, suche, Investorenbriefe.displayNameOf(b)) }.getOrNull() }
        }
        // First the state on the device, then fetch due letters
        val vorhanden = state.investorLetters(netz = false)
        if (vorhanden.isNotEmpty()) {
            briefe = vorhanden
            eigene = suchen(vorhanden)
        }
        // Even on a fetch error the card counts as loaded afterwards, so the overview does not remain a scaffold permanently
        val geladen = runCatching { state.investorLetters() }.getOrNull()
        if (geladen != null) {
            briefe = geladen
            eigene = suchen(geladen)
        } else if (eigene == null) eigene = emptyList()
        eigeneFuer = name
    }
    LaunchedEffect(symbol, name, mitSec) {
        if (!mitSec) return@LaunchedEffect
        val schluessel = "$name|$mitSec"
        if (secFuer == schluessel) return@LaunchedEffect
        sec = runCatching { state.secInvestorLetters(symbol, name) }.getOrDefault(emptyList())
        secFuer = schluessel
    }

    LaunchedEffect(symbol) { runCatching { state.fetchSplits(listOf(symbol)) } }
    val splitStand = app.tryfolio.engine.SplitFaktoren.stand.collectAsState().value
    val zeilen = merker.computed("briefe/zeilen", listOf(eigene, sec, secFormen[symbol], splitStand)) {
        val heute = java.time.LocalDate.now()
        val passt = HandelndeLader.fitsTo(symbol)
        val halter = secFormen[symbol]?.halter.orEmpty()
        val basis = symbol.uppercase()
        Investorenbriefe.recentFindings(eigene.orEmpty() + sec, heute).map { f ->
            val a = Investorenbriefe.letterSender(f.absender)
            val inv = a?.investor?.let { id -> state.investoren.firstOrNull { it.id == id } }
            val eintrag = inv?.let { Handelnde.investorEntries(listOf(it), passt).firstOrNull() }
            val f13 = when {
                inv == null -> null
                eintrag == null -> Investorenbriefe.F13.KEINE
                else -> to13fChange(eintrag.wandel)
            }
            // Major shareholder: the first part of the sender's name appears in a filing under 13D/13G
            val kern = (a?.name ?: f.name).substringBefore(" (").substringBefore(",").split(' ').first().lowercase()
            val schedule13 = kern.length >= 4 && halter.any { it.name.lowercase().contains(kern) }
            val firma = a != null && (basis in a.kuerzel || basis.substringBefore('.') in a.kuerzel)
            Zeile(f, Investorenbriefe.findingClassification(f, a?.art ?: Investorenbriefe.Art.FONDSGESELLSCHAFT, f13, schedule13, firma), quarterFromDate(inv?.aktuell?.stichtag.orEmpty()))
        }
    }

    if (eigene == null || (zeilen.isEmpty() && !usWert)) {
        ReportModel(merker, "briefe", null)
        return
    }
    val alle = alleZustand.value
    val wahl = wahlZustand.value
    val secOhneKennung = SecInsider.identifierOf(settings.secKontakt) == null
    // The overview's numbers only count once device state, fetch and SEC reports are there: the same data set as the list
    val laedt = eigeneFuer != name || (mitSec && secFuer != "$name|$mitSec")
    val modell = remember(zeilen, alle, wahl, usWert, secOhneKennung, symbol, laedt) {
        lettersModel(merker, zeilen, alle, wahl, usWert, secOhneKennung, symbol, uri, onOpenRoute, alleZustand, wahlZustand, geoeffnet, info, offen, laedt)
    }
    ReportModel(merker, "briefe", modell)
}

// The letters as entries of the LazyColumn: header, overview, one entry per letter, arrow and footer.
internal fun LazyListScope.investorLettersSection(merker: SeitenMerker) {
    listSection(merker, "briefe")
}

private fun lettersModel(
    merker: SeitenMerker, zeilen: List<Zeile>, alle: Boolean, wahl: Int?, usWert: Boolean, secOhneKennung: Boolean, symbol: String,
    uri: androidx.compose.ui.platform.UriHandler, onOpenRoute: (String) -> Unit,
    alleZustand: MutableState<Boolean>, wahlZustand: MutableState<Int?>, geoeffnet: MutableState<Set<String>>, info: MutableState<Boolean>,
    offen: MutableState<Zeile?>,
    laedt: Boolean = false,
): ListenModell {
    val rows = ArrayList<ZeilenDaten>()
    if (zeilen.isEmpty()) {
        rows.add(ZeilenDaten("leer") { Text(S.ibLeer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) })
    } else {
        val richtungen = Investorenbriefe.directionCounts(zeilen.map { it.f })
        rows.add(ZeilenDaten("uebersicht") {
            Column {
                if (laedt) OverviewSkeleton() else DirectionOverview(richtungen, wahlZustand.value) { r -> wahlZustand.value = if (wahlZustand.value == r) null else r; alleZustand.value = false }
                Spacer(Modifier.height(4.dp))
            }
        })
        val sicht = Investorenbriefe.selectionOf(zeilen, wahl) { it.f.richtung }
        val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
        val benutzt = HashSet<String>()
        // Up to two letters more than the limit are all shown; otherwise „Mehr“ names which directions lie behind it
        val sichtbar = if (sicht.size <= ANZAHL_ZEILEN + 2) sicht.size else ANZAHL_ZEILEN
        (if (alle) sicht else sicht.take(sichtbar)).forEachIndexed { i, zl ->
            val f = zl.f
            val schluessel = f.absender + "|" + f.name + "|" + f.link
            // Identical letters (rare) get their own id so the list entries stay unique
            val kennung = if (benutzt.add(schluessel)) "b-$schluessel" else "b-$schluessel#$i"
            rows.add(ZeilenDaten(kennung) { LetterRow(zl, i > 0, schluessel in geoeffnet.value, deutsch, uri, { geoeffnet.value = if (schluessel in geoeffnet.value) geoeffnet.value - schluessel else geoeffnet.value + schluessel }) { offen.value = zl } })
        }
        if (sicht.size > sichtbar) {
            val dahinter = sicht.drop(sichtbar).groupingBy { it.f.richtung.coerceIn(-1, 1) }.eachCount()
            val beschriftung = listOf(1, 0, -1).filter { (dahinter[it] ?: 0) > 0 }.joinToString(", ") { "${dahinter[it]} ${S.ibDirectionShort(it)}" }
                .let { app.tryfolio.i18n.Marker0212Texte.t("briefe.mehr", it) }
            rows.add(ZeilenDaten("mehr") { ListArrow(alleZustand.value, label = if (alleZustand.value) null else beschriftung) { alleZustand.value = !alleZustand.value } })
        }
    }
    // Search on an aggregator page only as a link, plus the note about the SEC field
    rows.add(ZeilenDaten("fuss") {
        Column {
            if (usWert) {
                SourceLine(S.ibSuchen) { runCatching { uri.openUri("https://www.hfbestideas.com/stock/" + symbol.uppercase().replace('-', '.')) } }
                if (secOhneKennung) {
                    Text(
                        S.ibSecHinweis, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
                        modifier = Modifier.textClick(20.dp) { onOpenRoute("zugaenge") }.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    })
    return ListenModell(
        titel = "", gross = true, kern = null, zeilen = rows, immerOffen = true,
        // Header like SectionHeader, tapping the heading explains
        kopf = {
            Row(
                Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info.value = true }
                    .padding(start = 20.dp, end = 8.dp).padding(top = 28.dp, bottom = 4.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.ibTitel, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
        },
    )
}

// One letter: name, quarter, direction, arrow; everything else only after expanding. The state lives in the page's memo.
@Composable
private fun LetterRow(zl: Zeile, mitLinie: Boolean, auf: Boolean, deutsch: Boolean, uri: androidx.compose.ui.platform.UriHandler, umschalten: () -> Unit, mehrAusBrief: () -> Unit) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val f = zl.f
    val e = zl.e
    Column {
        if (mitLinie) SeparatorLine()
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClick = umschalten)
                .heightIn(min = 44.dp).padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NameText(f.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (f.quartal.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(f.quartal, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.width(10.dp))
            ChangeValue(f.richtung.toDouble(), S.ibDirection(f.richtung), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(8.dp))
            ExpandArrow(auf)
        }
        if (auf) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp)) {
                (if (f.sec) S.ibSecBericht else e.art?.let { S.ibKind(it.name) })?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = grau) }
                WithFade(f.gekuerzt, Modifier.padding(top = 4.dp, bottom = 4.dp)) {
                    Text(if (deutsch) "„${f.auszug}“" else "“${f.auszug}”", style = MaterialTheme.typography.bodyMedium)
                }
                // Assessment: position, fit, promotion
                e.belege.forEach { b ->
                    Text(S.ibEvidence(b.name, zl.stand13f), style = MaterialTheme.typography.bodySmall, color = grau)
                }
                e.passt?.let { p ->
                    Text(S.ibMatches(p.name), style = MaterialTheme.typography.bodySmall, color = if (e.inEigenerSache) signal.warn else grau)
                }
                if (e.werbung) Text(S.ibWerbung, style = MaterialTheme.typography.bodySmall, color = signal.warn)
            }
            // The whole passage from the stored letter, in the sheet
            if (!f.sec) {
                Text(
                    S.ibMehrBrief, style = MaterialTheme.typography.bodySmall, color = signal.link,
                    modifier = Modifier.textClick(20.dp, onClick = mehrAusBrief).heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 20.dp),
                )
            }
            SourceLine(S.ibSource(if (f.sec) "SEC" else domain(f.link))) { runCatching { uri.openUri(f.link) } }
        }
    }
}

// Info and passage of the card, outside the list: they stay even when the entries scroll out of view.
@Composable
internal fun InvestorLetterDialogs(merker: SeitenMerker) {
    var info by merker.zustand("briefe/info") { false }
    var offen by merker.zustand<Zeile?>("briefe/offen") { null }
    val briefe = merker.zustand<List<Investorenbriefe.Brief>>("briefe/briefe") { emptyList() }.value
    val uri = appLinks()
    if (info) {
        AlertDialog(
            onDismissRequest = { info = false },
            title = { Text(S.ibTitel) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    BulletText(S.ibInfoKurz, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            },
            confirmButton = { TextButton(onClick = { info = false }) { Text(S.ok) } },
        )
    }

    // Sheet with the whole passage on the stock from the stored letter; without stored text the excerpt remains
    offen?.let { zl ->
        val text = briefe.firstOrNull { it.absender == zl.f.absender && it.link == zl.f.link }?.text
        val stelle = text?.let { Investorenbriefe.surroundingPiece(it, zl.f.auszug) } ?: Investorenbriefe.Stueck(zl.f.auszug, zl.f.gekuerzt)
        AlertDialog(
            onDismissRequest = { offen = null },
            title = { Text(zl.f.name) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    WithFade(stelle.gekuerzt, flaeche = MaterialTheme.colorScheme.surfaceContainerHigh) { Text(stelle.text, style = MaterialTheme.typography.bodyMedium) }
                    Spacer(Modifier.height(8.dp))
                    SourceLine(S.ibSource(domain(zl.f.link))) { runCatching { uri.openUri(zl.f.link) } }
                }
            },
            confirmButton = { TextButton(onClick = { offen = null }) { Text(S.ok) } },
        )
    }
}

// Place of the overview while the letters are still loading: same height as bar and number row, so nothing jumps
@Composable
private fun OverviewSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)))
        Spacer(Modifier.height(44.dp))
    }
}

// Split bar with the counts positive, neutral, negative; a tap on a segment selects these reports,
// a second one clears the selection. The number is directly on the segment.
@Composable
private fun DirectionOverview(z: Investorenbriefe.Richtungen, wahl: Int?, onWahl: (Int) -> Unit) {
    val signal = LocalSignal.current
    val abschnitte = listOf(1 to signal.up, 0 to signal.neutral, -1 to signal.down)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
            abschnitte.filter { (r, _) -> z.von(r) > 0 }.forEach { (r, farbe) ->
                Box(
                    Modifier.weight(z.von(r).toFloat()).fillMaxHeight()
                        .background(farbe.copy(alpha = if (wahl == null || wahl == r) 1f else 0.3f)),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            abschnitte.forEach { (r, farbe) ->
                Row(
                    Modifier.weight(1f).clickable(role = Role.Button) { onWahl(r) }.heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (r != 0) {
                        DirectionTriangle(r.toDouble(), color = farbe)
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        "${z.von(r)} ${S.ibDirectionShort(r)}", style = MaterialTheme.typography.bodySmall,
                        color = farbe, fontWeight = if (wahl == r) FontWeight.Bold else null, maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}
