package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.i18n.S
import app.tryfolio.market.AchtK
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.Politik
import app.tryfolio.market.SecInsider
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset

// Warning signs and takeovers from the 8-K filings at the SEC [0.77]: two sections in the background of a US stock,
// each only with at least one entry. The card loads only when the background is opened (once per page, the result
// stays remembered for twelve hours) and computes; the rows come as entries of the page (eightKSections).
@Composable
internal fun EightKCard(state: AppState, symbol: String, merker: SeitenMerker? = null) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val sec by state.sec.collectAsStateWithLifecycle()
    var erg by remembered<AchtKAbruf.Ergebnis?>(merker, "achtk/erg") { AchtKAbruf.remembered(symbol) }
    var kerzen by remembered<List<Candle>>(merker, "achtk/kerzen") { emptyList() }
    var geladen by remembered(merker, "achtk/geladen") { false }
    LaunchedEffect(symbol, settings.secKontakt) {
        if (geladen) return@LaunchedEffect
        val kennung = SecInsider.identifierOf(settings.secKontakt) ?: return@LaunchedEffect
        try {
            val cik = sec?.geschaefte?.firstOrNull { it.k.equals(symbol, true) }?.c?.ifBlank { null }
            val r = withContext(Dispatchers.Default) {
                val datei = runCatching { SichereDatei(java.io.File(state.store.ordner, "achtk_gelesen.json")) }.getOrNull()
                runCatching { AchtKAbruf.loadFrom(symbol, kennung, cik, LocalDate.now(ZoneOffset.UTC), datei) }.getOrNull()
            }
            erg = r
            if (r != null && r.vorgaenge.isNotEmpty()) kerzen = runCatching { state.totalReturnHistory(symbol) }.getOrDefault(emptyList())
        } finally {
            if (isActive) geladen = true
        }
    }
    val uri = LocalUriHandler.current
    val geschaefte = sec?.geschaefte
    val warn = remember(erg, geschaefte) { erg?.takeIf { it.anzahl > 0 }?.let { eightKWarningModel(it, geschaefte.orEmpty(), symbol, uri, state) } }
    val deal = remember(erg, kerzen) { erg?.takeIf { it.vorgaenge.isNotEmpty() || it.ereignisse.isNotEmpty() }?.let { dealSectionModel(it, kerzen, uri) } }
    // The topic appears in the summary of the background as soon as data is there
    val warnDa = merker?.zustand<Boolean>("achtk/warn") { false }
    val dealDa = merker?.zustand<Boolean>("achtk/deal") { false }
    // [0.88] 6-K and 20-F of foreign issuers are in the list of warning signs
    val ausland = foreignFlowModel(state, symbol, merker)
    val warnAnzeige = remember(warn, ausland) { combineForeignWithWarnings(warn, ausland, erg?.anzahl ?: 0) }
    SideEffect {
        if (warnDa != null && warnDa.value != (warnAnzeige != null)) warnDa.value = warnAnzeige != null
        if (dealDa != null && dealDa.value != (deal != null)) dealDa.value = deal != null
    }
    ModelOutput(merker, "achtk-warn", warnAnzeige)
    ModelOutput(merker, "achtk-deal", deal)
}

internal fun LazyListScope.eightKSections(merker: SeitenMerker) {
    listSection(merker, "achtk-warn")
    listSection(merker, "achtk-deal")
}

private fun dayText(iso: String): String = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

private fun addressFrom(cik: String, accession: String, datei: String) = SecInsider.filingArchiveUrl(cik, accession, datei)

private fun eightKWarningModel(erg: AchtKAbruf.Ergebnis, geschaefte: List<SecInsider.Geschaeft>, symbol: String, uri: androidx.compose.ui.platform.UriHandler, state: AppState): ListenModell {
    val liste = erg.warnzeichen
    // One explanation per classification: for listing notices the subtype read, otherwise the type
    val schluessel = liste.map { it.detail?.unterart?.name ?: it.art.name }.distinct()
    return ListenModell(
        titel = S.achtWarnTitle(erg.anzahl), gross = true, kern = null,
        widgetState = state, widget = app.tryfolio.data.WidgetVorgabe.warningFlagsCard(symbol),
        info = S.achtInfoWarn + schluessel.joinToString("") { k -> "\n\n" + S.achtKind(k) + ": " + S.achtExplanation(k) },
        zeilen = liste.mapIndexed { zi, w ->
            val davor = if (AchtK.countsMetric(w)) AchtK.insiderActivityBefore(geschaefte, symbol, w.tag) else null
            val unter = w.detail?.unterart
            ZeilenDaten(w.accession + "-" + w.art.name) { WithDivider(zi > 0) {
                EightKRow(
                    titel = when {
                        unter != null -> S.achtKind(unter.name)
                        w.art == AchtK.Art.FUEHRUNG -> S.achtRole(w.rolle.name)
                        else -> S.achtKind(w.art.name)
                    },
                    ton = when {
                        unter == AchtK.Unterart.WECHSEL -> Ton.NEUTRAL
                        unter == AchtK.Unterart.ENTWARNUNG -> Ton.GUT
                        AchtK.isSevere(w) -> Ton.WARNUNG
                        else -> Ton.NORMAL
                    },
                    angaben = listOfNotNull(
                        listOf(dayText(w.tag)),
                        warningDetailText(w)?.let { listOf(it) },
                        warningDeadlineText(w)?.let { listOf(it) },
                        davor?.let { listOf(S.achtInsider(it.verkaeufer), Fmt.compactDollar(it.summe)) },
                    ),
                    onClick = { runCatching { uri.openUri(addressFrom(erg.cik, w.accession, w.datei)) } },
                )
            } }
        },
    )
}

// Title of the section: takeovers (groups of transactions) and, since wave 1, spin-offs and merger filings from the forms.
private fun dealGroupTitle(gruppen: Int, ereignisse: Int): String =
    if (ereignisse == 0) S.achtDealTitle(gruppen)
    else (gruppen + ereignisse).let { n -> app.tryfolio.i18n.Welle1SecTexte.t(if (n == 1) "deal.titel.1" else "deal.titel.n", n.toString()) }

// Sentence on the statements read from a filing; null if nothing has been read reliably.
private fun warningDetailText(w: AchtK.Warnzeichen): String? {
    val d = w.detail ?: return null
    fun dayOf(iso: String) = dayText(iso)
    return when (w.art) {
        AchtK.Art.DELISTING -> {
            if (d.unterart == AchtK.Unterart.WECHSEL || d.grund == null) null
            else {
                val zusatz = d.berichte.joinToString(", ") { b -> b.substringBefore(';') .let { f -> S.achtReport(f, b.substringAfter(';', "")) } }
                S.achtReason(d.grund.name, zusatz)
            }
        }
        AchtK.Art.FUEHRUNG -> d.ereignis?.let { S.achtManagementDetail(d.person, it.name, d.sofort, if (d.wirksam.isEmpty()) "" else dayOf(d.wirksam), d.nachfolge) }
        AchtK.Art.PRUEFER -> d.ereignis?.let { S.achtAuditorDetail(d.pruefer, d.neuerPruefer, it.name, d.streit, d.maengel) }
        AchtK.Art.KORREKTUR -> if (d.jahrVon > 0) S.achtRestatementDetail(d.jahrVon, d.jahrBis) else null
        AchtK.Art.INSOLVENZ -> if (d.kapitel > 0) S.achtInsolvencyDetail(d.kapitel) else null
        AchtK.Art.ABSCHREIBUNG -> if (d.betrag > 0) S.achtImpairmentDetail(Fmt.compactDollar(d.betrag)) else null
        AchtK.Art.VERBINDLICHKEIT, AchtK.Art.CYBER, AchtK.Art.RESTRUKTURIERUNG, AchtK.Art.SATZUNG -> null
        AchtK.Art.BERICHT_KORREKTUR -> app.tryfolio.i18n.Welle1SecTexte.reportDetail(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, d.form, d.ernst)
        AchtK.Art.KUENDIGUNG, AchtK.Art.NEUE_SCHULD ->
            app.tryfolio.i18n.Welle1SecTexte.eightKDetail(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, w.art.name, d.anzahl, d.routine)
        AchtK.Art.VERSPAETET, AchtK.Art.ABMELDUNG, AchtK.Art.SHELF, AchtK.Art.AKTIENANGEBOT, AchtK.Art.PRIVATPLATZIERUNG,
        AchtK.Art.MITARBEITERAKTIEN, AchtK.Art.REVERSE_SPLIT ->
            app.tryfolio.i18n.AchtK088Texte.eightKDetail(
                app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, w.art.name, d.form, d.anzahl, d.nachgereicht, d.ernst, d.umkehr,
            )
    }
}

// Deadline of a listing notice (date or number of days).
private fun warningDeadlineText(w: AchtK.Warnzeichen): String? {
    val f = w.detail?.frist.orEmpty()
    return when {
        f.isEmpty() -> null
        f.endsWith("d") -> f.dropLast(1).toIntOrNull()?.let { S.achtDeadlineDays(it) }
        else -> S.achtDeadlineDate(dayText(f))
    }
}

private fun dealSectionModel(erg: AchtKAbruf.Ergebnis, kerzen: List<Candle>, uri: androidx.compose.ui.platform.UriHandler): ListenModell {
    val liste = erg.vorgaenge
    val arten = liste.map { it.art }.distinct().sortedBy { it.ordinal }
    return ListenModell(
        titel = dealGroupTitle(liste.map { it.gruppe }.distinct().size, erg.ereignisse.size), gross = true, kern = null,
        info = S.achtInfoDeal + arten.joinToString("") { a -> "\n\n" + S.achtKind(a.name) + ": " + S.achtExplanation(a.name) } +
            erg.ereignisse.map { it.art }.distinct().joinToString("") { a -> "\n\n" + S.achtKind(a.name) + ": " + S.achtExplanation(a.name) },
        zeilen = (liste.map { it.tag to it } + erg.ereignisse.map { it.tag to it }).sortedByDescending { it.first }.mapIndexed { zi, paar ->
            val e = paar.second as? AchtK.FormEreignis
            if (e != null) return@mapIndexed ZeilenDaten(e.accession + "-" + e.art.name) { WithDivider(zi > 0) {
                EightKRow(
                    titel = S.achtKind(e.art.name), ton = Ton.NORMAL,
                    angaben = listOf(listOf(dayText(e.tag), app.tryfolio.i18n.Welle1SecTexte.t(if (e.anzahl > 1) "det.ereignis.n" else "det.ereignis.1", e.form, e.anzahl.toString()))),
                    onClick = { runCatching { uri.openUri(addressFrom(erg.cik, e.accession, e.datei)) } },
                )
            } }
            val v = paar.second as AchtK.Vorgang
            val reaktion = if (kerzen.isEmpty()) null else AchtK.marketReaction(kerzen, v.tag)
            ZeilenDaten(v.accession + "-" + v.art.name) { WithDivider(zi > 0) {
                EightKRow(
                    titel = S.achtKind(v.art.name), ton = Ton.NORMAL,
                    angaben = listOf(
                        listOfNotNull(
                            dayText(v.tag), v.gegenseite?.let { S.achtCounterparty(it) },
                            v.preis?.let { S.achtPrice(Fmt.price(it, "$")) },
                        ),
                    ),
                    onClick = { runCatching { uri.openUri(addressFrom(erg.cik, v.accession, v.datei)) } },
                ) {
                    if (reaktion != null) {
                        PriceMoveRow(S.achtKursTag, reaktion.tag0)
                        reaktion.tag5?.let { PriceMoveRow(S.achtKurs5, it) }
                    }
                }
            } }
        },
    )
}

private enum class Ton { NORMAL, WARNUNG, GUT, NEUTRAL }

// Row of an entry: type on top (serious signs in the warning colour), below one bullet line each with date and
// details, last the price movement.
@Composable
private fun EightKRow(titel: String, ton: Ton, angaben: List<List<String>>, onClick: () -> Unit, unten: @Composable () -> Unit = {}) {
    val farbe = when (ton) {
        Ton.WARNUNG -> LocalSignal.current.warn
        Ton.GUT -> LocalSignal.current.up
        Ton.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        Ton.NORMAL -> MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(titel, style = MaterialTheme.typography.titleSmall, color = farbe)
        angaben.forEach { DotSeparatedRow(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        unten()
    }
}

// Label on the left, change in percent with triangle on the right, both in one line.
@Composable
private fun PriceMoveRow(label: String, prozent: Double) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        ChangeValue(prozent, Fmt.signedPct(prozent, 1), style = MaterialTheme.typography.bodySmall, triangleWidth = 8.dp)
    }
}
