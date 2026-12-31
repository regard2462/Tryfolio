package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.FirmaTexte
import app.tryfolio.market.Arbeitsschutz
import app.tryfolio.market.ArbeitsschutzAbruf
import app.tryfolio.market.Auftragsbestand
import app.tryfolio.market.AuftragsbestandAbruf
import app.tryfolio.market.JahresberichtAbruf
import app.tryfolio.market.Klagen
import app.tryfolio.market.KlagenAbruf
import app.tryfolio.market.Pcaob
import app.tryfolio.market.PcaobAbruf
import app.tryfolio.market.Politik
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Verfahren
import app.tryfolio.market.VerfahrenAbruf
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset

// Three blocks in the „Unternehmen“ block of a US stock: order backlog, auditor, litigation and penalties. Each
// block is its own loading item directly before its lines (UnternehmenBlock.kt) and appears only with data. The fetches
// run in the page's scope (SeitenMerker.fetchUntilDone), the models are in the memo.

private fun dayText(iso: String): String = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

private fun heute(): LocalDate = LocalDate.now(ZoneOffset.UTC)

private fun fileOf(state: AppState, name: String): SichereDatei? = runCatching { SichereDatei(java.io.File(state.store.ordner, name)) }.getOrNull()

// ------------------------------------------------------------ Order backlog

@Composable
internal fun BacklogCard(state: AppState, symbol: String, merker: SeitenMerker?) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var erg by remembered<Auftragsbestand.Ergebnis?>(merker, "fa-ab/$symbol") { null }
    var geladen by remembered(merker, "fa-ab/$symbol/geladen") { false }
    LaunchedEffect(symbol, settings.secKontakt) {
        val lade: suspend CoroutineScope.() -> Unit = lade@{
            val kennung = SecInsider.identifierOf(settings.secKontakt) ?: return@lade
            val cik = runCatching { state.ipoCik(symbol) }.getOrNull() ?: return@lade
            erg = runCatching { AuftragsbestandAbruf.loadFrom(cik, kennung) }.getOrNull()
            geladen = true
        }
        if (geladen) return@LaunchedEffect
        if (merker != null) merker.fetchUntilDone("fa-ab/$symbol", { geladen }, lade) else lade()
    }
    val modell = remember(erg) { erg?.let { backlogModel(it) } }
    ModelOutput(merker, "fa-auftrag", modell)
}

internal fun backlogModel(e: Auftragsbestand.Ergebnis): ListenModell {
    val zeilen = ArrayList<ZeilenDaten>()
    zeilen.add(ZeilenDaten("kern") { BacklogSummary(e) })
    if (e.verlauf.size >= 2) zeilen.add(ZeilenDaten("verlauf") { BacklogLine(e.verlauf) })
    zeilen.add(ZeilenDaten("stand") { KeyValueRow(FirmaTexte.t("ab.stand"), dayText(e.aktuell.ende)) })
    e.vorjahr?.let { v -> zeilen.add(ZeilenDaten("vorjahr") { KeyValueRow(FirmaTexte.t("ab.vorjahr"), Fmt.compactDollar(v.wert)) }) }
    e.umsatz?.let { u -> zeilen.add(ZeilenDaten("umsatz") { KeyValueRow(FirmaTexte.t("ab.umsatz", e.umsatzJahr?.toString().orEmpty()).trim(), Fmt.compactDollar(u)) }) }
    return ListenModell(titel = FirmaTexte.t("ab.titel"), gross = true, kern = null, zeilen = zeilen, immerOffen = true, info = FirmaTexte.t("ab.info"))
}

// Core line as text: „38,6 Mrd. $, das 1,6-Fache des Jahresumsatzes“ (38.6 bn $, 1.6 times annual revenue)
internal fun backlogSummaryText(e: Auftragsbestand.Ergebnis): String =
    listOfNotNull(Fmt.compactDollar(e.aktuell.wert), e.faktor?.let { FirmaTexte.t("ab.faktor", Fmt.num(it, 1)) }).joinToString(", ")

// Core line: amount, on the right the change versus the previous year with triangle, below it the multiple of annual revenue
@Composable
private fun BacklogSummary(e: Auftragsbestand.Ergebnis) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Fmt.compactDollar(e.aktuell.wert), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            e.aenderung?.let { a -> ChangeValue(a, Fmt.signedPct(a, 1), style = MaterialTheme.typography.titleSmall) }
        }
        e.faktor?.let { f -> Text(FirmaTexte.t("ab.faktor", Fmt.num(f, 1)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

// History of the quarterly snapshots as a line across the full width, start and end labeled with date and value
@Composable
private fun BacklogLine(punkte: List<Auftragsbestand.Punkt>) {
    val farbe = MaterialTheme.colorScheme.primary
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val werte = remember(punkte) { punkte.map { it.wert } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            val min = werte.min()
            val spanne = (werte.max() - min).takeIf { it > 0 } ?: 1.0
            val rand = 6.dp.toPx()
            val xy = werte.mapIndexed { i, v ->
                Offset(
                    rand + (size.width - 2 * rand) * i / (werte.size - 1),
                    rand + (size.height - 2 * rand) * (1f - ((v - min) / spanne).toFloat()),
                )
            }
            val pfad = Path().apply { xy.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(pfad, farbe, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(farbe, 3.5.dp.toPx(), xy.last())
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(dayText(punkte.first().ende) + PUNKT + Fmt.compactDollar(punkte.first().wert), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
            Text(dayText(punkte.last().ende) + PUNKT + Fmt.compactDollar(punkte.last().wert), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        }
    }
}

// ------------------------------------------------------------ Auditor

@Composable
internal fun AuditorCard(state: AppState, symbol: String, merker: SeitenMerker?) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var bericht by remembered<JahresberichtAbruf.Ergebnis?>(merker, "fa-pr/$symbol") { null }
    var cik by remembered(merker, "fa-pr/$symbol/cik") { "" }
    var geladen by remembered(merker, "fa-pr/$symbol/geladen") { false }
    val indexStand by PcaobAbruf.stand.collectAsStateWithLifecycle()
    val laeuft by PcaobAbruf.laeuft.collectAsStateWithLifecycle()
    val pdatei = remember(state) { fileOf(state, "pcaob_index.txt") }
    LaunchedEffect(symbol, settings.secKontakt) {
        val lade: suspend CoroutineScope.() -> Unit = lade@{
            val kennung = SecInsider.identifierOf(settings.secKontakt) ?: return@lade
            val c = runCatching { state.ipoCik(symbol) }.getOrNull() ?: return@lade
            withContext(Dispatchers.Default) { PcaobAbruf.isAvailableNow(pdatei) }
            cik = c
            bericht = runCatching {
                JahresberichtAbruf.loadFrom(c, kennung, heute().year, datei = fileOf(state, "jahresbericht_befund.json"))
            }.getOrNull()
            geladen = true
        }
        if (geladen) return@LaunchedEffect
        if (merker != null) merker.fetchUntilDone("fa-pr/$symbol", { geladen }, lade) else lade()
    }
    val partner = remember(cik, indexStand) { if (cik.isEmpty()) null else PcaobAbruf.isAvailableNow(pdatei)?.forItem(cik) }
    val kannLaden = remember(cik, indexStand, laeuft) { cik.isNotEmpty() && PcaobAbruf.isOutdated(pdatei, heute()) }
    val uri = LocalUriHandler.current
    val modell = remember(bericht, partner, kannLaden, laeuft) {
        auditorModel(bericht, partner, if (kannLaden) laeuft else null, uri, { PcaobAbruf.startUp(pdatei, heute()) })
    }
    if (partner != null) ReportSources(QuelleLink(Pcaob.QUELLE, Pcaob.QUELLE_ADRESSE))
    ModelOutput(merker, "fa-pruefer", modell)
}

private const val PCAOB_MB = "13"

// Auditor change (8-K Item 4.01) is already shown by the topic „Warnzeichen“ (Warning signs) and is not repeated here.
// laeuft: null if there is nothing to load; otherwise whether the fetch is currently running
internal fun auditorModel(
    jb: JahresberichtAbruf.Ergebnis?, partner: Pcaob.Ergebnis?, laeuft: Boolean?,
    uri: androidx.compose.ui.platform.UriHandler, laden: () -> Unit,
): ListenModell? {
    val b = jb?.befund
    val name = b?.pruefer?.takeIf { it.isNotBlank() } ?: partner?.aktuell?.firma.orEmpty()
    val warn = listOf(b?.zweifel == true, b?.schwaeche == true).count { it }
    val camListe = b?.cams?.let { app.tryfolio.market.Jahresbericht.camTitles(it) }.orEmpty()
    if (name.isBlank() && warn == 0 && camListe.isEmpty()) return null
    val jahre = b?.seit?.takeIf { it > 0 }?.let { heute().year - it }
    val unten = when {
        warn > 0 -> FirmaTexte.t("pr.warn", warn.toString())
        b != null && b.seit > 0 -> FirmaTexte.t("pr.seitWert", b.seit.toString(), (jahre ?: 0).toString())
        else -> null
    }
    val zeilen = ArrayList<ZeilenDaten>()
    if (b != null && b.seit > 0) zeilen.add(ZeilenDaten("seit") { KeyValueRow(FirmaTexte.t("pr.seit"), FirmaTexte.t("pr.seitWert", b.seit.toString(), (jahre ?: 0).toString())) })
    if (b != null && b.ort.isNotBlank()) zeilen.add(ZeilenDaten("ort") { KeyValueRow(FirmaTexte.t("pr.ort"), b.ort) })
    if (partner != null) {
        val a = partner.aktuell
        if (a.partner.isNotBlank()) zeilen.add(ZeilenDaten("partner") { KeyValueRow(FirmaTexte.t("pr.partner"), a.partner) })
        val seit = partner.partnerSeit
        // Form AP has existed only since 2017, the index keeps the last four years
        val ganz = partner.eintraege.size >= 4 && partner.eintraege.all { it.partnerId == a.partnerId && it.firmaId == a.firmaId }
        if (a.partner.isNotBlank() && seit > 0) zeilen.add(ZeilenDaten("partnerseit") {
            KeyValueRow(FirmaTexte.t("pr.partnerSeit"), if (ganz) FirmaTexte.t("pr.partnerSeitFrueher", seit.toString()) else seit.toString())
        })
        a.andere.forEachIndexed { i, x -> zeilen.add(ZeilenDaten("andere-" + x.firma) { KeyValueRow(x.firma, FirmaTexte.t("pr.anteil", x.ab.toString()), hint = if (i == 0) FirmaTexte.t("pr.andere") else null) }) }
    } else if (laeuft != null) {
        zeilen.add(ZeilenDaten("partner-laden") {
            KeyValueRow(
                FirmaTexte.t("pr.partner"), if (laeuft) FirmaTexte.t("pr.laedt") else app.tryfolio.i18n.Runde10aTexte.t("pr.namenLaden", PCAOB_MB),
                valueColor = MaterialTheme.colorScheme.primary, onClick = if (laeuft) null else laden,
            )
        })
    }
    if (b?.zweifel == true) zeilen.add(ZeilenDaten("zweifel") { KeyValueRow(FirmaTexte.t("pr.zweifel"), FirmaTexte.t("pr.zweifelJa"), valueColor = LocalSignal.current.warn) })
    if (b?.schwaeche == true) zeilen.add(ZeilenDaten("schwaeche") { KeyValueRow(FirmaTexte.t("pr.schwaeche"), FirmaTexte.t("pr.schwaecheJa"), valueColor = LocalSignal.current.warn) })
    if (camListe.isNotEmpty()) zeilen.add(ZeilenDaten("cams") { TitledList(FirmaTexte.t("pr.cams"), camListe) })
    if (jb != null && b != null) zeilen.add(ZeilenDaten("bericht") {
        KeyValueRow(FirmaTexte.t("pr.bericht"), FirmaTexte.t("pr.berichtWert", jb.stichtag.take(4)), onClick = { runCatching { uri.openUri(jb.adresse) } })
    })
    if (zeilen.isEmpty()) return null
    return ListenModell(
        titel = FirmaTexte.t("pr.titel"), gross = true,
        kern = KernZeile(listOf(KernTeil(name.ifBlank { FirmaTexte.t("pr.bericht") })), unten?.let { KernTeil(it) }),
        zeilen = zeilen, immerZu = true, info = FirmaTexte.t("pr.info"),
    )
}

// Label with a list of titles below it; the titles wrap and stay complete
@Composable
private fun TitledList(label: String, titel: List<String>) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        titel.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
    }
}

// ------------------------------------------------------------ Litigation and penalties

@Composable
internal fun LitigationCard(state: AppState, symbol: String, firma: String, merker: SeitenMerker?) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var erg by remembered<Verfahren.Ergebnis?>(merker, "fa-rs/$symbol") { null }
    var geladen by remembered(merker, "fa-rs/$symbol/geladen") { false }
    var secFertig by remembered(merker, "fa-rs/$symbol/sec") { false }
    // OSHA penalties (Department of Labor), only with a key under Zugaenge; dolFertig: queried for this key
    var osha by remembered<Arbeitsschutz.Ergebnis?>(merker, "fa-rs/$symbol/osha") { null }
    var dolFertig by remembered(merker, "fa-rs/$symbol/dol") { "" }
    // [0.88] Correspondence with the SEC (CORRESP and UPLOAD) from the list of filings: the same fetch as in the 8-K card
    var achtk by remembered<app.tryfolio.market.AchtKAbruf.Ergebnis?>(merker, "fa-rs/$symbol/achtk") { app.tryfolio.market.AchtKAbruf.remembered(symbol) }
    // Lawsuits and rulings: free (EU courts, CMA, Department of Justice) and with token (CourtListener, federal courts)
    var frei by remembered<Klagen.Ergebnis?>(merker, "fa-rs/$symbol/kl") { null }
    var freiFertig by remembered(merker, "fa-rs/$symbol/klf") { false }
    var gericht by remembered<Klagen.Ergebnis?>(merker, "fa-rs/$symbol/cl") { null }
    var clFertig by remembered(merker, "fa-rs/$symbol/clt") { "" }
    LaunchedEffect(symbol, settings.secKontakt, settings.keyDol, settings.keyCourtListener) {
        val dol = settings.keyDol.trim()
        val cl = settings.keyCourtListener.trim()
        val kennung = SecInsider.identifierOf(settings.secKontakt)
        val fertig: () -> Boolean = { geladen && (kennung == null || secFertig) && (dol.isEmpty() || dolFertig == dol) && (cl.isEmpty() || clFertig == cl) }
        val lade: suspend CoroutineScope.() -> Unit = lade@{ kotlinx.coroutines.coroutineScope {
            // Lawsuits and rulings run alongside the SEC part; hits from CMA and DOJ appear before the slow EU query
            val freiAbruf = if (freiFertig) null else async {
                frei = runCatching { KlagenAbruf.loadFrom(firma) { t -> frei = t.takeIf { !it.leer } } }.getOrNull()?.takeIf { !it.leer } ?: frei
                freiFertig = true
            }
            if (kennung != null && !secFertig) {
                val cik = runCatching { state.ipoCik(symbol) }.getOrNull()
                if (cik != null) {
                    val jb = runCatching {
                        JahresberichtAbruf.loadFrom(cik, kennung, heute().year, datei = fileOf(state, "jahresbericht_befund.json"))
                    }.getOrNull()
                    erg = runCatching {
                        VerfahrenAbruf.loadFrom(cik, firma, kennung, jb?.befund?.verfahren.orEmpty(), jb?.adresse.orEmpty())
                    }.getOrNull()?.takeIf { !it.leer }
                    if (app.tryfolio.market.SecRueckfall.US_KUERZEL.matches(symbol)) {
                        achtk = runCatching { app.tryfolio.market.AchtKAbruf.loadFrom(symbol, kennung, cik, heute(), fileOf(state, "achtk_gelesen.json")) }.getOrNull() ?: achtk
                    }
                }
                secFertig = true
            }
            if (dol.isNotEmpty() && dolFertig != dol) {
                osha = runCatching { ArbeitsschutzAbruf.loadFrom(firma, dol, state.kontingent) }.getOrNull()
                dolFertig = dol
            }
            if (cl.isNotEmpty() && clFertig != cl) {
                gericht = runCatching { KlagenAbruf.germanCourtName(firma, cl, holen = { u -> state.weitere.fetchCourtDockets(u, cl) }) }.getOrNull()?.takeIf { !it.leer }
                clFertig = cl
            }
            freiAbruf?.await()
            geladen = true
        } }
        if (fertig()) return@LaunchedEffect
        if (merker != null) merker.fetchUntilDone("fa-rs/$symbol", fertig, lade) else lade()
    }
    val uri = LocalUriHandler.current
    if (osha != null) ReportSources(NennQuellen.OSHA)
    val klagen = remember(frei, gericht) { Klagen.joinTogether(frei, gericht) }
    val quellen = remember(klagen) { klagen?.faelle.orEmpty().map { it.quelle }.distinct().map { lawsuitSource(it) } }
    if (quellen.isNotEmpty()) ReportSources(*quellen.toTypedArray())
    val briefe = achtk?.zusatz?.takeIf { it.briefe > 0 && it.brief != null }
    val briefLink = briefe?.brief?.let { b -> SecInsider.filingArchiveUrl(achtk?.cik.orEmpty(), b.accession, b.datei) }.orEmpty()
    val modell = remember(erg, osha, klagen, briefe) {
        if (erg == null && osha == null && klagen == null && briefe == null) null
        else litigationModel(
            (erg ?: Verfahren.Ergebnis(emptyList(), null, null, null)).copy(arbeitsschutz = osha), firma, uri, klagen, erg != null,
            briefe = briefe, briefLink = briefLink,
        )
    }
    ModelOutput(merker, "fa-recht", modell)
}

// Keyword search of the news page (the former search /search?keys= no longer exists)
private fun dojUrl(firma: String): String = "https://www.justice.gov/news?search_api_fulltext=" +java.net.URLEncoder.encode(Verfahren.shortSecurityName(firma), "UTF-8")

// klagen: lawsuits, rulings and authority decisions (market/FirmaKlagen.kt); us: result from the SEC sources is available
internal fun litigationModel(
    e: Verfahren.Ergebnis, firma: String, uri: androidx.compose.ui.platform.UriHandler,
    klagen: Klagen.Ergebnis? = null, us: Boolean = false, stichtag: LocalDate = heute(),
    briefe: app.tryfolio.market.AchtK.Zusatz? = null, briefLink: String = "",
): ListenModell {
    val anzahl = e.eintraege.count { it.art != Verfahren.Art.UMWELT && it.art != Verfahren.Art.ARBEITSSCHUTZ }
    val teile = ArrayList<KernTeil>()
    if (klagen != null && klagen.offeneBund > 0) {
        teile.add(KernTeil(FirmaTexte.t(if (klagen.mehr) "rs.offenBundMind" else "rs.offenBund", klagen.offeneBund.toString())))
    }
    if (anzahl > 0) teile.add(KernTeil(FirmaTexte.t("rs.verfahren", anzahl.toString())))
    e.rueckstellung?.let { teile.add(KernTeil(FirmaTexte.t("rs.rueck", Fmt.compactDollar(it)))) }
    val osha = e.arbeitsschutz
    if (osha != null) teile.add(KernTeil(FirmaTexte.t(if (osha.mindestens) "rs.oshaMind" else "rs.osha", Fmt.compactDollar(osha.summe))))
    val rest = ArrayList<String>()
    e.umwelt?.let { rest.add(FirmaTexte.t("rs.bussgeld", Fmt.compactDollar(it))) }
    val vergleiche = klagen?.penaltyTotal(stichtag) ?: 0.0
    if (vergleiche > 0) rest.add(FirmaTexte.t("rs.vergleiche", Fmt.compactDollar(vergleiche)))
    if (teile.isEmpty() && rest.isNotEmpty()) teile.add(KernTeil(rest.removeAt(0)))
    if (teile.isEmpty() && klagen != null && !klagen.leer) teile.add(KernTeil(FirmaTexte.t("rs.verfahren", klagen.faelle.size.toString())))
    val unten = if (rest.isEmpty()) null else KernTeil(rest.joinToString(PUNKT))
    val zeilen = ArrayList<ZeilenDaten>()
    e.rueckstellung?.let { r -> zeilen.add(ZeilenDaten("rueck") { KeyValueRow(FirmaTexte.t("rs.rueckZeile"), Fmt.compactDollar(r)) }) }
    e.moeglich?.let { m -> zeilen.add(ZeilenDaten("moeglich") { KeyValueRow(FirmaTexte.t("rs.moeglich"), Fmt.compactDollar(m)) }) }
    // Charts and cases: SEC filings count in the proceedings per year, OSHA penalties in the penalties per year
    if (klagen != null) {
        val sec = e.eintraege.filter { it.art == Verfahren.Art.SEC_URTEIL || it.art == Verfahren.Art.SEC_VERFAHREN }.map { it.jahr }.filter { it > 0 }
        val osStrafen = osha?.faelle.orEmpty().mapNotNull { f -> f.datum.take(4).toIntOrNull()?.let { it to f.strafe } }
        zeilen.addAll(lawsuitRows(klagen, sec, osStrafen, stichtag, uri))
    }
    e.sortiert.forEachIndexed { i, v -> zeilen.add(ZeilenDaten("v$i-" + v.titel) { WithDivider(i > 0) { ProceedingRow(v, uri) } }) }
    if (osha != null) {
        zeilen.add(ZeilenDaten("osha-zahl") { KeyValueRow(FirmaTexte.t("rs.oshaInsp"), osha.inspektionen.toString()) })
        osha.faelle.forEachIndexed { i, f -> zeilen.add(ZeilenDaten("osha-" + f.nummer) { WithDivider(i > 0) { ProceedingRow(oshaEntry(f), uri) } }) }
    }
    if (us && Klagen.makeUnique(firma)) {
        zeilen.add(ZeilenDaten("cl-web") { KeyValueRow(FirmaTexte.t("rs.cl"), FirmaTexte.t("rs.clWert"), valueColor = MaterialTheme.colorScheme.primary, onClick = { runCatching { uri.openUri(Klagen.courtListenerWebUrl(firma)) } }) })
    }
    // [0.88] Correspondence with the SEC: number of letters (CORRESP and UPLOAD, 24 months), last date, tap opens the last letter
    briefe?.takeIf { it.briefe > 0 && it.brief != null }?.let { b ->
        val z = app.tryfolio.i18n.AchtK088Texte
        zeilen.add(ZeilenDaten("briefe") {
            KeyValueRow(
                z.t("brief.label"), b.briefe.toString(),
                hint = z.t(if (b.briefe == 1) "brief.hint.1" else "brief.hint.n", b.briefe.toString(), dayText(b.brief!!.eingang)),
                onClick = if (briefLink.isBlank()) null else ({ runCatching { uri.openUri(briefLink) } }),
            )
        })
    }
    zeilen.add(ZeilenDaten("doj") { KeyValueRow(FirmaTexte.t("rs.doj"), FirmaTexte.t("rs.dojWert"), valueColor = MaterialTheme.colorScheme.primary, onClick = { runCatching { uri.openUri(dojUrl(firma)) } }) })
    return ListenModell(
        titel = FirmaTexte.t("rs.titel"), gross = true,
        kern = if (teile.isEmpty()) null else KernZeile(teile, unten),
        zeilen = zeilen, immerZu = teile.isNotEmpty(),
        info = FirmaTexte.t("rs.info") + (if (osha != null) " " + FirmaTexte.t("rs.infoOsha") else "") + (if (klagen != null) " " + FirmaTexte.t("rs.infoKlagen") else "") +
            (if (briefe != null && briefe.briefe > 0) " " + app.tryfolio.i18n.AchtK088Texte.t("brief.info") else ""),
        kappe = 14,
    )
}

// A case from the OSHA data as a line: establishment, penalty on the right, below it place, type of violation with regulation and date
private fun oshaEntry(f: Arbeitsschutz.Fall): Verfahren.Eintrag {
    val art = when (f.art) {
        "W" -> FirmaTexte.t("rs.vW")
        "R" -> FirmaTexte.t("rs.vR")
        "S" -> FirmaTexte.t("rs.vS")
        "O" -> FirmaTexte.t("rs.vO")
        else -> ""
    }
    val menge = if (f.verstoesse == 1) FirmaTexte.t("rs.verstoss1") else FirmaTexte.t("rs.verstoss", f.verstoesse.toString())
    return Verfahren.Eintrag(
        Verfahren.Art.ARBEITSSCHUTZ, Arbeitsschutz.isReadable(f.betrieb), listOf(f.ort.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }, f.staat)
            .filter { it.isNotBlank() }.joinToString(", "),
        f.datum.take(4).toIntOrNull() ?: 0, f.strafe, f.link, f.datum, listOf(art, menge, f.norm).filter { it.isNotBlank() }.joinToString(", "),
    )
}

private fun kindText(a: Verfahren.Art): String = FirmaTexte.t(
    when (a) {
        Verfahren.Art.BERICHT -> "rs.bericht"
        Verfahren.Art.SEC_URTEIL -> "rs.secUrteil"
        Verfahren.Art.SEC_VERFAHREN -> "rs.secVerfahren"
        Verfahren.Art.UMWELT -> "rs.umwelt"
        Verfahren.Art.ARBEITSSCHUTZ -> "rs.arbeit"
        Verfahren.Art.SEC_AUSSETZUNG -> "rs.secAussetzung"
        Verfahren.Art.SEC_AAER -> "rs.secAaer"
    },
)

// Title (wraps) with amount on the right on one line, below it source, court or authority and year
@Composable
private fun ProceedingRow(v: Verfahren.Eintrag, uri: androidx.compose.ui.platform.UriHandler) {
    Column(
        Modifier.fillMaxWidth()
            .then(if (v.link.isNotBlank()) Modifier.clickable { runCatching { uri.openUri(v.link) } } else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(v.titel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            v.betrag?.let { b ->
                Text(Fmt.compactDollar(b), style = MaterialTheme.typography.titleSmall, color = LocalSignal.current.warn, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 12.dp))
            }
        }
        // Subject as a quote of the English original (SEC), written out in full
        if (v.gegenstand.isNotBlank()) {
            Text(
                "“" + v.gegenstand + "”", style = MaterialTheme.typography.bodySmall,
                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        DotSeparatedRow(
            listOf(kindText(v.art), v.stelle, v.zusatz, if (v.datum.isNotBlank()) dayText(v.datum) else if (v.jahr > 0) v.jahr.toString() else ""),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
