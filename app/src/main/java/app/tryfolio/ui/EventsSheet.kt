package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import app.tryfolio.quarterlyResults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.EreignisLink
import app.tryfolio.engine.Zahlentermine
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.rethrowCancellation
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi

// Upcoming dates (business results with expected EPS and revenue, ex-dividend, payment date) and past ones
// (dividends paid, quarterly results with actual and expectation, traffic light and deviation). With seite in the currency in which
// the security page currently shows prices (5.92).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsSheet(state: AppState, symbol: String, name: String, profile: MarketApi.Profile?, seite: SeitenWaehrung? = null, onDismiss: () -> Unit) {
    val glocke = rememberEventReminder(state, symbol, name)
    var dividends by remember(symbol) { mutableStateOf<List<MarketApi.DividendEvent>>(emptyList()) }
    LaunchedEffect(symbol) { dividends = state.dividendsFor(symbol, leerNeu = true) }
    // Known publication days (days since 1970), for past business results
    var meldetage by remember(symbol) { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(symbol) { meldetage = rethrowCancellation { state.nasdaqSurprise(symbol) }.getOrNull().orEmpty().map { it.tag } }
    val now = System.currentTimeMillis()
    val glocken = activeDateBells(state, symbol)
    val fw = profile?.financialCurrency.orEmpty()
    val umr = seite ?: SeitenWaehrung(fw, emptyMap())

    data class Ev(val title: String, val ts: Long, val subtitle: String?, val ueberraschung: Bewertungsblick.Ueberraschung? = null, val unterschied: String? = null)
    val upcoming = buildList {
        profile?.earningsDate?.takeIf { areResultsPending(profile, now, meldetage) }?.let {
            add(Ev(S.eventEarnings, it, listOfNotNull(estimatedNoteText(profile), expectationText(profile, umr)).joinToString("  ").ifEmpty { null }))
        }
        profile?.exDividendDate?.takeIf { it > now - 86_400_000L }?.let { add(Ev(S.eventExDividend, it, null)) }
        profile?.dividendDate?.takeIf { it > now - 86_400_000L }?.let { add(Ev(S.eventDividendPayment, it, null)) }
    }.sortedBy { it.ts }
    val past = buildList {
        // The amounts already arrive in euros per share from the market service (converted at today's rate): they are brought as euros
        // into the page's currency, never once more from the security's trading currency (yen: otherwise too small by a factor of 175)
        EreignisAnzeige.pastDividends(dividends, now, umr).forEach { d -> add(Ev(S.eventExDividend, d.ts, d.text)) }
        val termine = knownReportDates(profile, meldetage, now)
        // Two quarters with the same publication day are one date: the one ending closer before it applies
        val verdraengt = Zahlentermine.displacedQuarters(profile?.epsHistory.orEmpty().mapNotNull { quarterEndDay(it.label) }, termine)
        // A quarter whose reporting day is unknown (it shares it with a later one) is not dropped: it is shown with its
        // quarter end and says so (round 8b, 982)
        profile?.epsHistory.orEmpty().forEach { e ->
            val eigen = if (quarterEndDay(e.label) in verdraengt) null else reportDayFor(e.label, termine)
            val ts = eigen ?: quarterStartDay(e.label)
            val eps = EreignisAnzeige.epsComparisonText(e.actual, e.estimate, fw, umr)
            if (ts != null) add(Ev(S.eventEarnings, ts, if (eigen == null) app.tryfolio.i18n.Runde8bTexte.t("ev.quartalsende") + "  " + eps else eps, Bewertungsblick.surpriseOf(e.actual, e.estimate), EreignisAnzeige.surpriseText(e.actual, e.estimate, fw, umr)))
        }
    }.sortedByDescending { it.ts }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(S.events, style = MaterialTheme.typography.headlineLarge)
                    NameText(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { SectionHeader(S.upcomingEvents) }
            if (upcoming.isEmpty()) item { EmptyHint(S.noEvents) }
            itemsIndexed(upcoming, key = { zi, e -> "kommt-${e.title}-${e.ts}-$zi" }) { zi, e -> WithDivider(zi > 0) { EventRow(e.title, e.ts, subtitle = listOfNotNull(Fmt.untilDay(e.ts), e.subtitle).joinToString("  "), onGlocke = bellKeyForDate(e.title)?.let { art -> { glocke(art, e.ts) } }, glockeAn = bellKeyForDate(e.title) in glocken) } }
            // The links to the webcast are in the sheet of the quarterly results, not outside the events. [Runde 25] Without
            // a known date of the business results this sheet does not exist: then investor relations page and SEC remain reachable here
            if (upcoming.none { it.title == S.eventEarnings }) item(key = "ereignis-links") { Column { EventLinks(state, symbol, profile) } }
            if (past.isNotEmpty()) {
                item { SectionHeader(app.tryfolio.i18n.Ereignis0112Texte.t("past.termine")) }
                itemsIndexed(past, key = { zi, e -> "war-${e.title}-${e.ts}-$zi" }) { zi, e ->
                    WithDivider(zi > 0) { EventRow(e.title, e.ts, subtitle = listOfNotNull(EreignisAnzeige.yearSuffix(e.ts, now), e.subtitle).joinToString("  "), ueberraschung = e.ueberraschung, unterschied = e.unterschied) }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

// Kind of bell for a date row: business results and ex-date have one, other dates do not.
private fun bellKeyForDate(titel: String): String? = when (titel) {
    S.eventEarnings -> app.tryfolio.engine.Alarmarten.QUARTAL
    S.eventExDividend -> app.tryfolio.engine.Alarmarten.EXDIV
    else -> null
}

// Enabled bell kinds of the security.
@Composable
private fun activeDateBells(state: AppState, symbol: String): Set<String> {
    val konto by state.account.collectAsStateWithLifecycle()
    return remember(konto.alerts, symbol) { konto.alerts.filter { it.symbol == symbol }.mapTo(HashSet()) { it.art } }
}

// Quarter end („2025-09-30“) as a day since 1970; null for another format.
private fun quarterEndDay(label: String): Long? = runCatching { java.time.LocalDate.parse(label).toEpochDay() }.getOrNull()

// Is the date of the next business results still pending? A date that is already past and for which the numbers exist
// belongs only to the past ones (Yahoo sometimes keeps naming it for days).
private fun areResultsPending(p: MarketApi.Profile, jetzt: Long, meldetage: List<Long>): Boolean =
    Zahlentermine.isUpcoming(p.earningsDate, jetzt, newYorkEpochDay(p.earningsDate), meldetage, p.epsHistory.mapNotNull { quarterEndDay(it.label) })

// Quarter end („2025-09-30“) as a point in time; null for another format.
private fun quarterStartDay(label: String): Long? =
    runCatching { java.time.LocalDate.parse(label).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()

// Days (since 1970) on which business results were published: the reported dates and the confirmed
// date of the profile, once it is past.
private fun knownReportDates(p: MarketApi.Profile?, meldetage: List<Long>, jetzt: Long): List<Long> =
    meldetage + listOfNotNull(p?.earningsDate?.takeIf { it > 0 && it <= jetzt && p.quartal?.geschaetzt != true }?.let { newYorkEpochDay(it) })

// Publication day for a quarter end as a point in time; null if none is known.
private fun reportDayFor(label: String, termine: List<Long>): Long? {
    val ende = runCatching { java.time.LocalDate.parse(label).toEpochDay() }.getOrNull() ?: return null
    val tag = Zahlentermine.publicationDateFor(ende, termine) ?: return null
    return java.time.LocalDate.ofEpochDay(tag).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
}

// Marker of a merely estimated date of the next numbers; null for a confirmed date.
private fun estimatedNoteText(p: MarketApi.Profile): String? = if (p.quartal?.geschaetzt == true) S.qzGeschaetzt else null

// Entry of the earnings calendar for a day (days since 1970) for this stock or one of its listings; null without
// an entry or without a response.
private suspend fun calendarDate(state: AppState, symbol: String, tag: Long): Quartalszahlen.Termin? {
    val familie = Gleichwerte.familien.value[symbol].orEmpty() + symbol
    val d = java.time.LocalDate.ofEpochDay(tag)
    return withTimeoutOrNull(4_000L) {
        rethrowCancellation { state.quarterlyDates(listOf(d)) }.getOrNull()?.get(d)?.firstOrNull { it.symbol in familie }
    }
}

// What is expected for the next business results: EPS and revenue; null without expectation.
private fun expectationText(p: MarketApi.Profile, umr: SeitenWaehrung): String? {
    val fw = p.financialCurrency
    val eps = p.earningsEstimate.takeIf { it != 0.0 }?.let { umr.priceFor(it, fw) }
    val umsatz = p.mehr.umsatzErwartet.takeIf { it > 0 }?.let { umr.compacted(it, fw) }
    if (eps == null && umsatz == null) return null
    return S.evExpected(eps, umsatz)
}

// Events on the security page (5.92): the next two dates, for business results with the expectation, and
// the latest numbers against the expectation. Arrows only on the rows, a tap opens all dates.
@Composable
internal fun EventsSection(
    state: AppState, symbol: String, profile: MarketApi.Profile, seite: SeitenWaehrung, merker: SeitenMerker? = null,
    name: String = symbol, onOpenSymbol: (String) -> Unit = {}, onOpenRoute: (String) -> Unit = {}, onOpen: () -> Unit,
) {
    val now = System.currentTimeMillis()
    val glocke = rememberEventReminder(state, symbol, name)
    val glocken = activeDateBells(state, symbol)
    // Known publication days; the card below fetches the same list, no second fetch arises
    var meldetage by remembered<List<Long>?>(merker, "evt/$symbol") { null }
    LaunchedEffect(symbol) {
        // Outside the USA the earnings calendar does not know the day: the app's remembered, confirmed dates
        if (meldetage == null) meldetage = rethrowCancellation { state.nasdaqSurprise(symbol) }.getOrNull().orEmpty().map { it.tag } + state.earningsDays(symbol)
    }
    // A tap on business results opens the calendar's quarterly overview; without a calendar entry, all dates
    val scope = rememberCoroutineScope()
    var ueberblick by remember(symbol) { mutableStateOf<Quartalszahlen.Termin?>(null) }
    val konto by state.account.collectAsStateWithLifecycle()
    fun openResults(tag: Long?) {
        if (tag == null) return onOpen()
        scope.launch { calendarDate(state, symbol, tag)?.let { ueberblick = it } ?: onOpen() }
    }
    val upcoming = listOfNotNull(
        profile.earningsDate.takeIf { areResultsPending(profile, now, meldetage.orEmpty()) }?.let {
            Triple(S.eventEarnings, it, listOfNotNull(estimatedNoteText(profile), expectationText(profile, seite)).joinToString("  ").ifEmpty { null })
        },
        profile.exDividendDate.takeIf { it > now - 86_400_000L }?.let { Triple(S.eventExDividend, it, null) },
        profile.dividendDate.takeIf { it > now - 86_400_000L }?.let { Triple(S.eventDividendPayment, it, null) },
    ).sortedBy { it.second }
    // Latest published numbers; Yahoo names the quarter end, publication happens some weeks later
    val letzte = profile.epsHistory.mapNotNull { e -> quarterStartDay(e.label)?.let { it to e } }.filter { it.first <= now }
        .maxByOrNull { it.first }?.takeIf { now - it.first < 200 * 86_400_000L }
    // Without a date and without latest numbers the card remains if the company has links (website, investor relations, SEC)
    val hatLinks = false
    // Yahoo disabled: the date of the business results comes from there; without it the reason is shown, the card remains
    val ausWahlEv by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahlEv.size
    val termineLuecke = app.tryfolio.engine.Quellenwahl.isMainSourceOff() && upcoming.none { it.first == S.eventEarnings }
    if (upcoming.isEmpty() && letzte == null && !hatLinks && !termineLuecke) return
    SectionHeader(S.events, onClick = onOpen)
    if (termineLuecke) {
        Text(
            app.tryfolio.i18n.Runde15Texte.t("term.luecke"), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        DisabledSourcesNote(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), onOpenRoute)
    }
    upcoming.take(2).forEachIndexed { zi, (titel, ts, erwartung) ->
        WithDivider(zi > 0) { EventRow(
            titel, ts, subtitle = listOfNotNull(Fmt.untilDay(ts), erwartung).joinToString("  "),
            onClick = if (titel == S.eventEarnings) ({ openResults(newYorkEpochDay(ts)) }) else onOpen,
            onGlocke = bellKeyForDate(titel)?.let { art -> { glocke(art, ts) } }, glockeAn = bellKeyForDate(titel) in glocken,
        ) }
    }
    // The link to the webcast is in the sheet of the quarterly results (tap on the date)
    // The further dates are in the sheet behind the heading with arrow
    letzte?.let { (ts, e) ->
        val fw = profile.financialCurrency
        // The badge shows the publication day as far as it is known, otherwise the quarter end
        val meldung = reportDayFor(e.label, knownReportDates(profile, meldetage.orEmpty(), now))
        WithDivider(upcoming.isNotEmpty() && upcoming.size <= 2) { EventRow(
            if (meldung != null) S.evLetzteZahlen else app.tryfolio.i18n.Finanz084Texte.t("ev.letztesQuartal"), meldung ?: ts, subtitle = S.evQuarter(Fmt.date(ts)) + "\n" + EreignisAnzeige.epsComparisonText(e.actual, e.estimate, fw, seite),
            onClick = { openResults(meldung?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay() }) },
            ueberraschung = Bewertungsblick.surpriseOf(e.actual, e.estimate),
            unterschied = EreignisAnzeige.surpriseText(e.actual, e.estimate, fw, seite),
        ) }
    }
    ueberblick?.let { t ->
        val eigene = remember(konto) { (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet() }
        QuarterlyOverviewSheet(state, t, eigene, onDismiss = { ueberblick = null }, onOpen = onOpenSymbol, hier = symbol)
    }
    // Priced in versus actual (0.76): for upcoming numbers the expected move, otherwise that of the last date
    if (profile.quartal != null || letzte != null) {
        // If the next date is far off, there is no expectation yet; then the last date counts
        val bevor = profile.earningsDate.takeIf { it > now - 86_400_000L && (letzte == null || it - now < 45 * 86_400_000L) }
        // [08.12.] If Yahoo lacks the prior-year quarter, the latest SEC 10-Q delivers revenue and prior-year revenue
        val yahooVorjahr = remember(profile.quarterly) { app.tryfolio.engine.UmsatzVorjahr.percentOf(profile.quarterly, null) }
        val secGeladen = remember(symbol) { androidx.compose.runtime.mutableStateOf(false) }
        val secQuartal by androidx.compose.runtime.produceState<app.tryfolio.market.QuartalsXbrl.Auswertung?>(null, symbol, yahooVorjahr == null) {
            value = if (yahooVorjahr == null && profile.quarterly.isNotEmpty()) runCatching { state.quarterlyResults(symbol)?.auswertung }.getOrNull() else null
            secGeladen.value = true
        }
        val umsatzVorjahr = if (bevor == null) yahooVorjahr ?: app.tryfolio.engine.UmsatzVorjahr.percentOf(profile.quarterly, secQuartal, profile.yearly) else null
        // If revenue versus the prior-year quarter is missing because the SEC is paused, the reason is shown in the line
        val secHinweis = if (umsatzVorjahr == null && bevor == null && profile.quarterly.isNotEmpty() && secGeladen.value) activeSecNotice(symbol) else null
        EarningsReactionCard(
            state, symbol, bevor?.let { newYorkEpochDay(it) }, bevor != null && newYorkHourOf(bevor) >= 16, vergangen = bevor == null,
            verlauf = profile.quartal?.verlauf.orEmpty(),
            epsAbweichung = if (bevor == null) profile.quartal?.verlauf?.lastOrNull()?.abweichung else null,
            umsatzVorjahr = umsatzVorjahr, secHinweis = secHinweis,
            epsText = { EreignisAnzeige.priceFor(seite, it, profile.financialCurrency) },
            merker = merker,
        )
    }
}
