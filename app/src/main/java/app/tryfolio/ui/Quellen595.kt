package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.InsiderEuropa
import app.tryfolio.market.Investegate
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NachrichtenApis
import app.tryfolio.market.NasdaqNordic
import app.tryfolio.market.NewsRepository
import app.tryfolio.market.Politik
import kotlinx.coroutines.launch

// Sources of version 5.95: British director dealings via Investegate, managers' transactions of Nasdaq
// Nordic and news via EODHD. Investegate requires confirmation before the first fetch that you are a private investor
// and will use the filings only personally. All results stay in memory.

// Open an address in the browser; errors have no effect.
// Investegate requires the unaltered reproduction of the filings.
internal val INVESTEGATE_QUELLE = QuelleLink("Investegate (Meldungen unverändert)", "https://www.investegate.co.uk")

private fun openIt(uri: androidx.compose.ui.platform.UriHandler, url: String) { runCatching { uri.openUri(url) } }

// Date and time of a filing on one line; the time in the device's time zone.
private fun timestampLine(ms: Long): String = Fmt.dateTime(ms)

// ------------------------------------------------------------ Investegate: a British stock

// Director dealings of a British stock via Investegate (5.95). Without confirmation the question on the
// private-investor status is shown; with no there is the hint to the page of the country.
@Composable
internal fun InvestegateCard(state: AppState, kuerzel: String) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // No hides the question only for this view
    var abgelehnt by remember(kuerzel) { mutableStateOf(false) }
    when {
        !settings.okInvestegate && !abgelehnt -> {
            Column {
                SectionHeader(S.vdKarteTitel)
                Text(S.q5IgPrivat, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                InvestegateConfirmation(state, onNein = { abgelehnt = true })
            }
        }
        !settings.okInvestegate -> InsiderBrowserNote("GB")
        else -> { ReportSources(INVESTEGATE_QUELLE); InvestegateCompanyList(state, kuerzel) }
    }
}

// The two buttons of the Investegate confirmation, built like the confirmation on 5 U.S.C. 13107.
@Composable
internal fun InvestegateConfirmation(state: AppState, onNein: () -> Unit) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onNein) { Text(S.q5IgNein) }
        TextButton(onClick = { scope.launch { state.confirmInvestegate() } }) { Text(S.q5IgJa) }
    }
}

// Filings of a company after confirmation: the newest five, the arrow below shows up to twenty.
@Composable
private fun InvestegateCompanyList(state: AppState, kuerzel: String) {
    val uri = appLinks()
    var liste by remember(kuerzel) { mutableStateOf<List<Investegate.Meldung>?>(null) }
    var geladen by remember(kuerzel) { mutableStateOf(false) }
    var alle by remember(kuerzel) { mutableStateOf(false) }
    var offen by remember { mutableStateOf<Investegate.Meldung?>(null) }
    LaunchedEffect(kuerzel) {
        liste = try { state.investegateCompany(kuerzel) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        geladen = true
    }
    Column {
        val l = liste
        when {
            l == null && !geladen -> { SectionHeader(S.vdKarteTitel); EmptyHint(S.trLaedt) }
            l == null -> {
                InsiderBrowserNote("GB")
                Text(S.q5Nicht, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            else -> {
                SectionHeader(S.vdKarteTitel)
                if (l.isEmpty()) {
                    Text(S.q5IgKeine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                } else {
                    l.take(if (alle) 20 else 5).forEachIndexed { zi, m ->
                        if (zi > 0) SeparatorLine()
                        Column(Modifier.fillMaxWidth().clickable { offen = m }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                            Text(m.titel, style = MaterialTheme.typography.titleSmall)
                            DotSeparatedText(listOf(timestampLine(m.zeit), m.quelle).filter { it.isNotBlank() }.joinToString("  "))
                        }
                    }
                    if (l.size > 5) ListArrow(alle) { alle = !alle }
                    SourceLine(S.q5IgSeite, Modifier.padding(horizontal = 20.dp), onClick = { openIt(uri, Investegate.companyPageUrl(kuerzel)) })
                }
            }
        }
    }
    offen?.let { m -> InvestegateFilingSheet(state, m, onDismiss = { offen = null }) }
}

// ------------------------------------------------------------ Investegate: sheet of a filing

// The form of an Investegate filing (5.95): every line unaltered, values each on their own line, so that none
// wraps in a narrow column. Small gaps, no truncation.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InvestegateFilingSheet(state: AppState, meldung: Investegate.Meldung, onDismiss: () -> Unit) {
    var bogen by remember(meldung.link) { mutableStateOf<Investegate.Bogen?>(null) }
    var geladen by remember(meldung.link) { mutableStateOf(false) }
    LaunchedEffect(meldung.link) {
        bogen = try { state.investegateNotice(meldung.link) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        geladen = true
    }
    val uri = appLinks()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(meldung.titel, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 20.dp))
            DotSeparatedText(listOf(meldung.firma, Fmt.date(meldung.zeit), meldung.quelle).filter { it.isNotBlank() }.joinToString("  "), Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            val b = bogen
            when {
                b == null && !geladen -> EmptyHint(S.trLaedt)
                b == null -> Text(S.q5Nicht, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                else -> Column(Modifier.padding(horizontal = 20.dp)) {
                    b.zeilen.forEach { zeile ->
                        if (zeile.size == 1) {
                            Text(zeile[0], style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                        } else {
                            Column(Modifier.padding(vertical = 2.dp)) {
                                Text(zeile.first(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                zeile.drop(1).forEach { wert -> Text(wert, style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                }
            }
            Text(
                if (meldung.quelle.isBlank()) S.q5IgQuelleOhne else S.q5IgSourceNotice(meldung.quelle),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            SourceLine(S.q5IgOeffnen, Modifier.padding(horizontal = 20.dp), onClick = { openIt(uri, meldung.link) })
        }
    }
}

// ------------------------------------------------------------ Investegate: all filings

// British director dealings as a sheet (5.95): page by page, „Mehr“ (more) loads the next up to at most
// page three. Without confirmation the question comes first; no closes the sheet.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InvestegateListSheet(state: AppState, onDismiss: () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val uri = appLinks()
    var liste by remember { mutableStateOf<List<Investegate.Meldung>?>(null) }
    var geladen by remember { mutableStateOf(false) }
    var seite by remember { mutableStateOf(1) }
    var fehler by remember { mutableStateOf(false) }
    var laedtMehr by remember { mutableStateOf(false) }
    var offen by remember { mutableStateOf<Investegate.Meldung?>(null) }
    LaunchedEffect(settings.okInvestegate) {
        if (!settings.okInvestegate || geladen) return@LaunchedEffect
        liste = try { state.investegateList(1) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        geladen = true
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(S.q5IgAlleTitel, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 20.dp))
            if (!settings.okInvestegate) {
                Text(S.q5IgPrivat, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                InvestegateConfirmation(state, onNein = onDismiss)
            } else {
                val l = liste
                when {
                    l == null && !geladen -> EmptyHint(S.trLaedt)
                    l == null -> Text(S.q5Nicht, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                    else -> {
                        l.forEachIndexed { zi, m ->
                            if (zi > 0) SeparatorLine()
                            Column(Modifier.fillMaxWidth().clickable { offen = m }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                                NameText(app.tryfolio.engine.Runde9a.nameCasing(m.firma), style = MaterialTheme.typography.titleSmall)
                                Text(m.titel, style = MaterialTheme.typography.bodyMedium)
                                DotSeparatedText(listOf(timestampLine(m.zeit), app.tryfolio.engine.Runde9a.reportingService(m.quelle)).filter { it.isNotBlank() }.joinToString("  "))
                            }
                        }
                        if (seite < 3) Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                            FilterPill(S.trMehr) {
                                if (!laedtMehr) {
                                    laedtMehr = true
                                    scope.launch {
                                        val ziel = seite + 1
                                        try {
                                            val n = try { state.investegateList(ziel) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
                                            if (n == null) fehler = true
                                            else { fehler = false; liste = (liste.orEmpty() + n).distinctBy { it.link }; seite = ziel }
                                        } finally {
                                            laedtMehr = false
                                        }
                                    }
                                }
                            }
                        }
                        if (fehler) Text(S.q5Nicht, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                        SourceLine(S.q5IgKategorie, Modifier.padding(horizontal = 20.dp), onClick = { openIt(uri, Investegate.SEITE_LISTE) })
                        SourcesAppendix(listOf(INVESTEGATE_QUELLE))
                    }
                }
            }
        }
    }
    offen?.let { m -> InvestegateFilingSheet(state, m, onDismiss = { offen = null }) }
}

// ------------------------------------------------------------ Nasdaq Nordic

// Managers' transactions of Nasdaq Nordic (5.95): company announcements from Denmark, Finland, Iceland and the
// Baltics on your own stock. Tapping opens the announcement in the browser, attachments are below with file names.
@Composable
internal fun NasdaqNordicCard(state: AppState, land: String, name: String) {
    var liste by remember(land, name) { mutableStateOf<List<NasdaqNordic.Meldung>?>(null) }
    var geladen by remember(land, name) { mutableStateOf(false) }
    var alle by remember(land, name) { mutableStateOf(false) }
    var angefordert by remember(land, name) { mutableStateOf(false) }
    LaunchedEffect(land, name, angefordert) {
        if (!angefordert) return@LaunchedEffect
        liste = try { state.nordicFilings(land, name) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        geladen = true
    }
    val uri = appLinks()
    Column {
        val l = liste
        when {
            !angefordert -> { SectionHeader(S.vdKarteTitel); ActionLineWide(S.q5NnLaden) { angefordert = true } }
            l == null && !geladen -> { SectionHeader(S.vdKarteTitel); EmptyHint(S.trLaedt) }
            l == null -> {
                InsiderBrowserNote(land)
                Text(S.q5Nicht, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            l.isEmpty() -> {
                InsiderBrowserNote(land)
                Text(S.q5NnKeine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            else -> {
                SectionHeader(S.vdKarteTitel)
                l.take(if (alle) 20 else 5).forEachIndexed { zi, m ->
                    if (zi > 0) SeparatorLine()
                    Column(Modifier.fillMaxWidth().clickable { openIt(uri, m.link) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Text(m.titel, style = MaterialTheme.typography.titleSmall.priceHeadline())
                        DotSeparatedText(listOf(Fmt.date(m.zeit), m.markt).filter { it.isNotBlank() }.joinToString("  "))
                    }
                    m.anhaenge.forEach { (datei, adresse) ->
                        SourceLine(datei, Modifier.padding(horizontal = 20.dp), onClick = { openIt(uri, adresse) })
                    }
                }
                if (l.size > 5) ListArrow(alle) { alle = !alle }
            }
        }
    }
}

// Hungary (MNB): managers' notifications as links; the person opens the notification with its PDFs themselves.
@Composable
internal fun MnbCard(state: AppState, name: String) {
    var liste by remember(name) { mutableStateOf<List<InsiderEuropa.MnbMeldung>?>(null) }
    var geladen by remember(name) { mutableStateOf(false) }
    var alle by remember(name) { mutableStateOf(false) }
    LaunchedEffect(name) {
        liste = try { state.mnbFilings(name) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        geladen = true
    }
    val uri = appLinks()
    Column {
        SectionHeader(S.vdKarteTitel)
        val l = liste
        when {
            l == null && !geladen -> EmptyHint(S.trLaedt)
            l == null -> Text(S.q5Nicht, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            l.isEmpty() -> Text(S.q5MnbKeine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            else -> {
                l.take(if (alle) 20 else 5).forEachIndexed { zi, m ->
                    if (zi > 0) SeparatorLine()
                    Column(Modifier.fillMaxWidth().clickable { openIt(uri, m.link) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Text(m.emittent, style = MaterialTheme.typography.titleSmall)
                        DotSeparatedText(listOf(Politik.dayOf(m.tag).takeIf { it > 0 }?.let { Fmt.date(it) } ?: m.tag, m.id).joinToString("  "))
                    }
                }
                if (l.size > 5) ListArrow(alle) { alle = !alle }
            }
        }
    }
}

// ------------------------------------------------------------ EODHD

// News via EODHD (5.95): own key. The section stays collapsed and loads only on
// expanding; each fetch costs part of the provider's daily quota.
@Composable
internal fun EodhdSection(state: AppState, symbol: String, oeffnen: (MarketApi.NewsItem, List<String>) -> Unit, merker: SeitenMerker? = null) {
    val offenZustand = remembered(merker, "eodhd/offen") { false }
    val offen = offenZustand.value
    var erg by remembered<NachrichtenApis.Ergebnis?>(merker, "eodhd/erg") { null }
    var geladen by remembered(merker, "eodhd/geladen") { false }
    val alleZustand = remembered(merker, "eodhd/alle") { false }
    LaunchedEffect(offen, symbol) {
        if (!offen || geladen) return@LaunchedEffect
        erg = try { state.eodhdNews(symbol) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        geladen = true
    }
    val rows = ArrayList<ZeilenDaten>()
    if (offen) {
        val e = erg
        val meldung = e?.meldung
        val grau = MaterialTheme.colorScheme.onSurfaceVariant
        when {
            e == null && !geladen -> rows.add(ZeilenDaten("laedt") { EmptyHint(S.trLaedt) })
            e == null -> rows.add(ZeilenDaten("nicht") { Text(S.q5Nicht, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) })
            meldung != null -> rows.add(ZeilenDaten("meldung") {
                Text(
                    if (meldung == NewsRepository.LIMIT) S.q5EodLimit else serviceMessageText(meldung),
                    style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            })
            e.eintraege.isEmpty() -> rows.add(ZeilenDaten("keine") { Text(S.q5EodKeine, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) })
            else -> {
                e.eintraege.take(if (alleZustand.value) e.eintraege.size else 10).forEachIndexed { i, ein ->
                    rows.add(ZeilenDaten("n$i") {
                      WithDivider(i > 0) {
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                oeffnen(
                                    MarketApi.NewsItem(
                                        title = ein.titel, link = ein.link, published = ein.zeit,
                                        summary = ein.zusammenfassung, source = "EODHD",
                                    ),
                                    ein.absaetze,
                                )
                            }.padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text(ein.titel, style = MaterialTheme.typography.titleSmall)
                            DotSeparatedText(
                                listOfNotNull(
                                    ein.zeit.takeIf { it > 0 }?.let { Fmt.relative(it) },
                                    ein.herausgeber.ifBlank { ein.quelle }.ifBlank { null },
                                ).joinToString("  ")
                            )
                        }
                      }
                    })
                }
                if (e.eintraege.size > 10) rows.add(ZeilenDaten("mehr") {
                    ListArrow(alleZustand.value, label = if (alleZustand.value) S.less else S.bbAll(e.eintraege.size)) { alleZustand.value = !alleZustand.value }
                })
                // Quota behind the info icon; when the limit is reached the sentence is at the top (q5EodLimit)
                rows.add(ZeilenDaten("quelle") { InfoRow(null, S.q5EodTitel, S.q5EodQuelle) })
            }
        }
    }
    ModelOutput(
        merker, "eodhd",
        ListenModell(titel = "", gross = true, kern = null, zeilen = rows, immerOffen = true,
            kopf = { SectionHeader(S.q5EodTitel, chevron = true, onClick = { offenZustand.value = !offenZustand.value }) }),
    )
}

internal fun LazyListScope.eodhdListSection(merker: SeitenMerker) {
    listSection(merker, "eodhd")
}
