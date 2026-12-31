package app.tryfolio.ui

import app.tryfolio.companyOutlook
import app.tryfolio.companyTranscript
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.cachedAnalysts
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.Quartalsueberblick
import app.tryfolio.engine.Quartalsueberblick.PunktArt
import app.tryfolio.engine.Quartalsueberblick.Quelle
import app.tryfolio.i18n.S
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.Symbols
import app.tryfolio.market.rethrowCancellation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

// Home time zone of the dates and conference calls from the Yahoo profile.
private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

// Overview of a stock's quarterly figures as a sheet from below (5.97): date with time and conference call,
// expectations from calendar and Yahoo, points that put the figures into context, and the sources of the values. A tap on
// „Zur Aktie“ (to the stock) opens the listing from the portfolio or the app's directory.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuarterlyOverviewSheet(
    state: AppState,
    termin: Quartalszahlen.Termin,
    eigene: Set<String>,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    // Security of the page the sheet lies on: if the path leads to it, the sheet just closes
    hier: String? = null,
) {
    // After the opened security the sheet is there again
    ReturnableSheet("quartal-" + termin.symbol + "-" + termin.tag) { w ->
        QuarterlyOverviewContent(state, termin, eigene, onDismiss) { s -> if (s == hier) onDismiss() else { w.leave(); onOpen(s) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuarterlyOverviewContent(
    state: AppState,
    termin: Quartalszahlen.Termin,
    eigene: Set<String>,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
) {
    // Fetch the profile in the background; from it the Yahoo expectations for the date
    var profil by remember(termin.symbol) { mutableStateOf<MarketApi.Profile?>(null) }
    var geladen by remember(termin.symbol) { mutableStateOf(false) }
    LaunchedEffect(termin.symbol) {
        profil = rethrowCancellation { state.profileFor(termin.symbol) }.getOrNull()
        geladen = true
    }
    // Ratings of the analyst houses; already fetched ones count without a new fetch
    var urteile by remember(termin.symbol) { mutableStateOf<List<Analystenbilanz.Urteil>>(emptyList()) }
    LaunchedEffect(termin.symbol) {
        urteile = (cachedAnalysts(termin.symbol)?.verlauf
            ?: rethrowCancellation { state.market.analystSituation(termin.symbol) }.getOrNull())?.urteile.orEmpty()
    }
    // Management's outlook from the SEC press release; without a hit it stays null and the section is dropped
    var fund by remember(termin.symbol) { mutableStateOf<app.tryfolio.market.Ausblick.Fund?>(null) }
    LaunchedEffect(termin.symbol) { fund = rethrowCancellation { state.companyOutlook(termin.symbol) }.getOrNull() }
    // [0.82] Transcript of the conference call (prepared remarks from the 8-K exhibit), without a find the row is dropped
    var protokoll by remember(termin.symbol) { mutableStateOf<app.tryfolio.market.Transkripte.Protokoll?>(null) }
    var protokollOffen by remember(termin.symbol) { mutableStateOf(false) }
    // Re-read as soon as the transcript package is loaded or deleted (a setting, TranskriptPaket.zustand)
    val paketZustand by app.tryfolio.market.TranskriptPaket.zustand.collectAsStateWithLifecycle()
    val paketDa = paketZustand is app.tryfolio.market.TranskriptPaket.Zustand.Da
    LaunchedEffect(termin.symbol, paketDa) { protokoll = rethrowCancellation { state.companyTranscript(termin.symbol) }.getOrNull() }
    val yAlle = profil?.quartal
    val ue = remember(termin, yAlle) { Quartalsueberblick.buildOverview(termin, yAlle) }
    // Date, conference call and sources from Yahoo only if they belong to this date
    val y = yAlle?.takeIf { Quartalsueberblick.fitsTo(termin, it) }
    // Listing meant on opening: your own, otherwise a known one of the same stock
    val catalog = rememberCatalog()
    val familie = Gleichwerte.familien.collectAsStateWithLifecycle().value[termin.symbol].orEmpty()
    val ziel = remember(termin, eigene, familie, catalog) {
        Quartalsueberblick.listing(termin.symbol, termin.name, eigene, familie, catalog?.aktien.orEmpty())
    }
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val anbieter = Quartalszahlen.fundProvider(settings.keyFinnhub, settings.keyAlphaVantage)
    val name = Quartalszahlen.stripShareClass(Symbols.find(termin.symbol)?.name ?: termin.name)
    val tag = LocalDate.ofEpochDay(termin.tag)
    val uhr = reportTimeOf(termin)
    val gemeldetSchon = termin.eps != null || termin.tag < LocalDate.now(NEW_YORK).toEpochDay()
    val haeuser = remember(urteile) { Quartalsueberblick.firmsCard(urteile, System.currentTimeMillis()) }

    // Own transcripts (import, B36) next to the SEC transcript
    val importStand by app.tryfolio.market.EigeneImporte.stand.collectAsStateWithLifecycle()
    val eigene = remember(termin.symbol, importStand) { app.tryfolio.engine.ImportTranskript.forItem(termin.symbol) }
    var eigenOffen by remember(termin.symbol) { mutableStateOf<app.tryfolio.engine.ImportTranskript.Dokument?>(null) }
    protokoll?.takeIf { protokollOffen }?.let { pr -> TranscriptSheet(pr, state, name, termin.symbol) { protokollOffen = false } }
    eigenOffen?.let { d -> TranscriptSheet(app.tryfolio.engine.ImportTranskript.toTranscript(d), state, d.titel) { eigenOffen = null } }
    // [0.86] Keyword search in the company's SEC filings, only with CIK (US securities)
    val primaerCik = rememberPrimaryCik(state, termin.symbol)
    var primaerOffen by remember(termin.symbol) { mutableStateOf(false) }
    primaerCik?.takeIf { primaerOffen }?.let { c -> PrimarySourcesSheet(state, name, termin.symbol, c) { primaerOffen = false } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            // Header: name, below it ticker and quarter
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(name, style = MaterialTheme.typography.headlineLarge)
                    DotSeparatedText(
                        listOfNotNull(termin.symbol, ue.quartal?.let { S.qzbQuarter(it) }).joinToString(PUNKT),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            // Management's outlook in the company's own wording, only with sentences
            val ausblickSaetze = app.tryfolio.market.AusblickBlatt.isShown(fund?.saetze.orEmpty())
            if (ausblickSaetze.isNotEmpty()) item(key = "ausblick-management") {
                val datum = fund?.datum.orEmpty()
                val vom = app.tryfolio.market.Politik.dayOf(datum).takeIf { it > 0 }?.let { Fmt.date(it) } ?: datum
                Column {
                    IntermediateHeading(app.tryfolio.i18n.Runde24Texte.t("au.kopf"))
                    ausblickSaetze.forEach { s ->
                        Text(
                            s, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        app.tryfolio.i18n.Runde24Texte.t("au.quelle", vom), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
            item {
                NavRow(S.qzbZurAktie, name + PUNKT + ziel) { onOpen(ziel) }
            }
            protokoll?.let { pr -> item(key = "telefonkonferenz", contentType = "telefonkonferenz") { TranscriptRow(pr) { protokollOffen = true } } }
            eigene.forEachIndexed { i, d ->
                item(key = "eigenes-transkript-$i", contentType = "telefonkonferenz") { TranscriptRow(app.tryfolio.engine.ImportTranskript.toTranscript(d)) { eigenOffen = d } }
            }
            if (primaerCik != null) item(key = "primaerquellen", contentType = "telefonkonferenz") { PrimarySourcesRow { primaerOffen = true } }
            // Without a loaded transcript package the button to load it is here (the same card as in the guide)
            if (!paketDa) item(key = "transkriptpaket", contentType = "transkriptpaket") {
                TranscriptPackCard(state, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            // Broadcast of the event: directly to the address the company names in its quarterly release; otherwise the
            // investor relations page or company website (and for US securities the SEC filings) as before, only here in the sheet
            item(key = "uebertragung") {
                val uri = externalLinks()
                val webcast = fund?.webcast
                Column {
                    webcast?.let { w ->
                        NavRow(app.tryfolio.i18n.Runde24Texte.t("ev.uebertragung"), app.tryfolio.engine.EreignisLink.host(w).orEmpty()) { uri.openUri(w) }
                    }
                    EventLinks(state, termin.symbol, profil)
                }
            }
            // If the calendar's ticker leads to another listing, it is added
            if (ziel != termin.symbol) item {
                NavRow(S.qzbCalendarListing(termin.symbol), S.qzbKalenderNotierungText) { onOpen(termin.symbol) }
            }
            item { SectionHeader(S.qzbTermin) }
            item {
                Column {
                    // Second date from Yahoo as a range if it falls on a different calendar day
                    val von = y?.termin
                    val bis = y?.terminBis
                    val spanne = if (y?.geschaetzt == true && von != null && bis != null && localDeviceDate(bis) != localDeviceDate(von))
                        S.qzbDateRange(Fmt.date(von), Fmt.date(bis)) else null
                    KeyValueRow(S.qzbTag, spanne ?: weekdayLabel(tag) + ", " + Fmt.date(noonMillis(tag)))
                    if (termin.geschaetzt || y?.geschaetzt == true) {
                        ExpandableText(S.qzbGeschaetztText, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                    }
                    if (app.tryfolio.engine.Zahlenzeit.showsTimeRow(gemeldetSchon, uhr)) {
                        KeyValueRow(S.qzbUhrzeit, longReportTime(uhr, tag))
                    }
                    // Conference call only with a fixed date and only if it is on or next to the date
                    val konferenz = y?.takeIf { it.geschaetzt != true }?.konferenz
                        ?.takeIf { k -> abs(newYorkDate(k).toEpochDay() - tag.toEpochDay()) <= 1 }
                    if (konferenz != null) KeyValueRow(
                        S.qzbKonferenz,
                        if (localDeviceDate(konferenz) != tag) Fmt.dateTime(konferenz) else Fmt.time(konferenz),
                    )
                    if (!gemeldetSchon) ExpandableText(S.qzbUhrText, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                }
            }
            item { SourceLine(S.qzTimeZone(ZoneId.systemDefault().id)) }
            // Priced in versus actual (0.76): expected, usual and actual move, earnings series
            item {
                EarningsReactionCard(
                    state, termin.symbol, termin.tag, termin.zeit == Quartalszahlen.Zeit.NACH, gemeldetSchon, yAlle?.verlauf.orEmpty(),
                    epsAbweichung = ue.abweichung.takeIf { termin.eps != null },
                    epsText = { epsValueText(it, ue.gemeldetWaehrung) },
                    umsatzAbweichung = app.tryfolio.engine.Zahlenreaktion.surpriseOf(termin.umsatzIst, termin.umsatz),
                )
            }
            // Press release of the reported figures (0.78), only for US securities with 8-K
            if (gemeldetSchon) item { EarningsNotificationCard(state, termin.symbol) }
            item {
                val zahlenTitel = if (gemeldetSchon) {
                    if (app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) "Gemeldete Zahlen" else "Reported results"
                } else S.qzbZahlen
                SectionHeader(zahlenTitel, unten = TITEL_VOR_ZWISCHENKOPF)
            }
            // After the figures, the reported earnings are above the expectations
            if (ue.gewinn.isNotEmpty()) {
                item { IntermediateHeading(S.qzbGewinn, oben = 0.dp) }
                val gemeldet = ue.gemeldet
                if (gemeldet != null) item {
                    KeyValueRow(S.qzbGemeldet, epsValueText(gemeldet, ue.gemeldetWaehrung), valueColor = colorOfDeviation(ue.abweichung))
                }
                expectedOnes(ue.gewinn, ::epsValueText)
            }
            if (ue.umsatz.isNotEmpty()) {
                item { IntermediateHeading(S.qzbUmsatz) }
                expectedOnes(ue.umsatz, ::revenueValueText)
            }
            if (ue.gewinn.isEmpty() && ue.umsatz.isEmpty()) item { EmptyHint(if (geladen) S.qzbKeineErwartung else S.loading) }
            item { NoteInfo(S.qzbAusblickText, kurz = S.qzbAusblick) }
            // Points that put the figures into context
            item { SectionHeader(S.qzbBewertung) }
            itemsIndexed(ue.punkte, key = { zi, p -> "punkt-${p.art}-$zi" }) { _, p ->
                Text(
                    overviewPointSentence(p, ue),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            if (ue.punkte.isEmpty() && geladen) item {
                Text(
                    S.qzbKeineBewertung,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            // Reported quarters against the respective expectation, newest first
            if (ue.verlauf.isNotEmpty()) {
                item { SectionHeader(S.qzbVerlauf) }
                val waehrung = yAlle?.gewinnWaehrung ?: "USD"
                val skala = ue.verlauf.maxOf { abs(it.abweichung ?: 0.0) }.coerceAtLeast(5.0)
                itemsIndexed(ue.verlauf.asReversed(), key = { zi, q -> "quartal-${q.ende}-$zi" }) { _, q ->
                    val ende = runCatching { LocalDate.parse(q.ende) }.getOrNull()
                    val ist = q.ist
                    val soll = q.erwartet
                    DeviationRow(
                        label = S.qzbQuarterUpTo(ende?.let { Fmt.date(noonMillis(it)) } ?: q.ende),
                        hint = if (ist != null && soll != null) S.epsActualVsEstimate(epsValueText(ist, waehrung), epsValueText(soll, waehrung)) else null,
                        abweichung = q.abweichung, skala = skala,
                        value = q.abweichung?.let { Fmt.signedPct(it, 1) } ?: "–",
                        farbe = colorOfDeviation(q.abweichung),
                    )
                }
            }
            // Sources of the values
            item { SectionHeader(S.qzbVonWem) }
            val kalenderDa = ue.gewinn.any { it.quelle == Quelle.KALENDER } || ue.umsatz.any { it.quelle == Quelle.KALENDER } ||
                termin.epsErwartet != null || termin.epsVorjahr != null || termin.umsatz != null
            if (kalenderDa) item {
                Text(
                    S.qzbCalendarLine(termin.schaetzungen),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            if (yAlle != null && (y?.gewinn != null || y?.umsatz != null || yAlle.verlauf.isNotEmpty())) item {
                Text(
                    S.qzbAnalystLine(y?.gewinn?.analysten, y?.umsatz?.analysten),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            if (geladen && yAlle == null) item {
                Text(
                    S.qzbYahooFehlt,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            if (haeuser.isNotEmpty()) item {
                Text(
                    S.qzbFirms(haeuser.joinToString(", ")),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            item { ExpandableText(S.qzbVonWemText, Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
            item { SourcesAppendix(Quartalsquellen.listOfItems(anbieter)) }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

// Row of a reported quarter: date and actual against expectation on the left, centered bar (right above, left below the
// expectation), deviation on the right in a fixed column.
@Composable
internal fun DeviationRow(label: String, hint: String?, abweichung: Double?, skala: Double, value: String, farbe: Color?) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHighest
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val balken = farbe ?: grau
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = grau)
        }
        Spacer(Modifier.width(10.dp))
        Canvas(Modifier.width(64.dp).height(8.dp)) {
            val mitte = size.width / 2f
            drawRoundRect(spur, size = size, cornerRadius = CornerRadius(size.height / 2))
            if (abweichung != null) {
                val w = (mitte * (abs(abweichung) / skala).coerceIn(0.0, 1.0).toFloat()).coerceAtLeast(2.dp.toPx())
                barRect(balken, Offset(if (abweichung >= 0) mitte else mitte - w, 0f), Size(w, size.height))
            }
            drawRect(grau, topLeft = Offset(mitte - 0.5.dp.toPx(), 0f), size = Size(1.dp.toPx(), size.height))
        }
        Spacer(Modifier.width(10.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = farbe ?: MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(64.dp), maxLines = 1, softWrap = false, textAlign = TextAlign.End)
    }
}

// The rows of an expectation list: mean, range and previous year. If several expectations name the same previous year,
// it appears only once.
private fun LazyListScope.expectedOnes(liste: List<Quartalsueberblick.Erwartung>, betrag: (Double, String) -> String) {
    val gesehen = HashSet<Double>()
    liste.forEach { e ->
        val mittel = e.mittel
        if (mittel != null) item {
            KeyValueRow(S.qzbErwartet, betrag(mittel, e.waehrung), hint = S.qzbExpectedBy(e.quelle.ordinal, e.analysten))
        }
        val tief = e.tief
        val hoch = e.hoch
        if (tief != null && hoch != null) item {
            KeyValueRow(S.qzbSpanne, S.qzbFromTo(betrag(tief, e.waehrung), betrag(hoch, e.waehrung)))
        }
        val vorjahr = e.vorjahr
        if (vorjahr != null && gesehen.add(vorjahr)) item { KeyValueRow(S.qzbVorjahr, betrag(vorjahr, e.waehrung)) }
    }
}

// EPS in the currency of the expectation, always with two decimals.
private fun epsValueText(v: Double, waehrung: String): String =
    (if (v < 0) "−" else "") + Fmt.textWithSymbol(Fmt.num(abs(v), 2), Derivatives.currencySymbol(waehrung))

// Revenue in the currency of the expectation, in short form.
private fun revenueValueText(v: Double, waehrung: String): String =
    (if (v < 0) "−" else "") + Fmt.textWithSymbol(Fmt.compact(abs(v)), Derivatives.currencySymbol(waehrung))

// Color of the deviation of a reported number from the expectation, as for the surprises of the dates.
@Composable
private fun colorOfDeviation(abweichung: Double?): Color? = when {
    (abweichung ?: 0.0) > app.tryfolio.engine.Gewinnueberraschung.SCHWELLE -> LocalSignal.current.up
    (abweichung ?: 0.0) < -app.tryfolio.engine.Gewinnueberraschung.SCHWELLE -> LocalSignal.current.down
    else -> null
}

// Calendar day of a time in New York, the home venue of the Yahoo dates.
private fun newYorkDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(NEW_YORK).toLocalDate()

// Calendar day of a time in the local time of whoever uses the app.
private fun localDeviceDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

// A valuation point as a sentence; the currency comes from the expectation the values come from: range and
// estimate from Yahoo, earnings from the expectation with previous year, reported figures from the calendar.
private fun overviewPointSentence(p: Quartalsueberblick.Punkt, ue: Quartalsueberblick.Ueberblick): String {
    val yahoo = ue.gewinn.firstOrNull { it.quelle == Quelle.YAHOO }?.waehrung ?: "USD"
    val gewinn = ue.gewinn.firstOrNull { it.mittel != null && it.vorjahr != null }?.waehrung ?: "USD"
    val umsatz = ue.umsatz.firstOrNull { it.vorjahr != null }?.waehrung ?: "USD"
    fun epsAmountText(v: Double, waehrung: String = gewinn) = epsValueText(v, waehrung)
    return when (p.art) {
        PunktArt.GEWINN_WACHSTUM -> S.qzbEarningsGrowth(epsAmountText(p.a!!), epsAmountText(p.b!!), Fmt.pct(abs(p.p!!), 1))
        PunktArt.GEWINN_RUECKGANG -> S.qzbEarningsDecline(epsAmountText(p.a!!), epsAmountText(p.b!!), Fmt.pct(abs(p.p!!), 1))
        PunktArt.GEWINN_AUS_VERLUST -> S.qzbProfitFromLoss(epsAmountText(p.a!!), epsAmountText(abs(p.b!!)))
        PunktArt.VERLUST_ERWARTET -> S.qzbLossExpected(epsAmountText(abs(p.a!!)), p.b?.let { epsAmountText(it) })
        PunktArt.UMSATZ_VERAENDERUNG -> S.qzbRevenueChange(revenueValueText(p.a!!, umsatz), revenueValueText(p.b!!, umsatz), Fmt.signedPct(p.p!!, 1))
        PunktArt.SPANNE_WEIT -> S.qzbRangeWide(epsAmountText(p.a!!, yahoo), epsAmountText(p.b!!, yahoo), p.n)
        PunktArt.SPANNE_ENG -> S.qzbRangeNarrow(epsAmountText(p.a!!, yahoo), epsAmountText(p.b!!, yahoo), p.n)
        PunktArt.SCHAETZUNG_HOCH -> S.qzbEstimateUp(epsAmountText(p.a!!, yahoo), epsAmountText(p.b!!, yahoo), Fmt.signedPct(p.p!!, 1), p.n, p.m)
        PunktArt.SCHAETZUNG_RUNTER -> S.qzbEstimateDown(epsAmountText(p.a!!, yahoo), epsAmountText(p.b!!, yahoo), Fmt.signedPct(p.p!!, 1), p.n, p.m)
        PunktArt.SCHAETZUNG_GLEICH -> S.qzbEstimateSame(epsAmountText(p.a!!, yahoo))
        PunktArt.TREFFER -> S.qzbHits(p.n!!, p.m!!, Fmt.signedPct(p.p ?: 0.0, 1))
        PunktArt.GEMELDET_UEBER -> S.qzbReportedAbove(epsAmountText(p.a!!, ue.gemeldetWaehrung), epsAmountText(p.b!!, ue.gemeldetWaehrung), Fmt.pct(abs(p.p!!), 1))
        PunktArt.GEMELDET_UNTER -> S.qzbReportedBelow(epsAmountText(p.a!!, ue.gemeldetWaehrung), epsAmountText(p.b!!, ue.gemeldetWaehrung), Fmt.pct(abs(p.p!!), 1))
        PunktArt.GEMELDET_WIE_ERWARTET -> S.qzbReportedInLine(epsAmountText(p.a!!, ue.gemeldetWaehrung), epsAmountText(p.b!!, ue.gemeldetWaehrung))
    }
}
