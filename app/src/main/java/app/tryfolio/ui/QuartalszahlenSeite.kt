package app.tryfolio.ui

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import app.tryfolio.plattform.mouseSwipe
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Zahlenzeit
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.horizontalMouseScroll
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

// Noon of the day as the time for the date formats.
internal fun noonMillis(tag: LocalDate): Long = tag.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 12 * 3_600_000L

internal fun weekdayLabel(tag: LocalDate): String =
    tag.format(DateTimeFormatter.ofPattern("EEEE", if (I18n.lang == Lang.DE) Locale.GERMAN else Locale.ENGLISH))

internal fun weekRangeText(tage: List<LocalDate>): String = Fmt.dayMonthNum(noonMillis(tage.first())) + "–" + Fmt.dayMonthNum(noonMillis(tage.last()))

// Time of a date: point in time or window at the home venue, relative to the calendar day in New York.
internal fun reportTimeOf(e: Quartalszahlen.Termin): Zahlenzeit.Uhrzeit =
    Zahlenzeit.calculate(LocalDate.ofEpochDay(e.tag), e.zeit, e.zeitpunkt, Quartalszahlen.placeFor(e.symbol))

// "HH:mm" in the user's local time, with a note if the day is a different one; null without a time.
private fun formatMillis(ms: Long?, tag: LocalDate, zone: ZoneId): String? =
    ms?.let { val o = Zahlenzeit.placeOffset(it, tag, zone); S.qzTimeDay(Zahlenzeit.hhmm(o), o.tagVersatz) }

// Short form of the time for rows and group headings; null if there is no time.
internal fun shortReportTime(u: Zahlenzeit.Uhrzeit, tag: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String? =
    S.qzClockShort(u.art.ordinal, formatMillis(u.von, tag, zone), formatMillis(u.bis, tag, zone))

// Long version with type of time, for the single view of a date.
internal fun longReportTime(u: Zahlenzeit.Uhrzeit, tag: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String =
    S.qzClockLong(u.art.ordinal, formatMillis(u.von, tag, zone), formatMillis(u.bis, tag, zone))

// Quarterly figures of the week (5.94): the weeks as swipeable tabs (previous week up to in two weeks), per trading day the
// dates, split into before market open, during trading, after market close and without time. Since 5.95
// the calendar comes without a key from Nasdaq, supplemented with a key from Finnhub or Alpha Vantage. At first only
// known securities (portfolio, watchlist and the largest ones), optionally all. On the right the expected EPS, after the
// figures the actual one, colored by the deviation.
@Composable
fun EarningsCalendarPage(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    // The choice Known or All stays saved and also applies to the preview in the movers tab (0.68)
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val alle = einstellungen.quartalszahlenAlle
    // Today in New York; changes at midnight there, even if the page stays open
    var heute by remember { mutableStateOf(LocalDate.now(NEW_YORK)) }
    LaunchedEffect(Unit) {
        while (true) {
            val jetzt = java.time.ZonedDateTime.now(NEW_YORK)
            val mitternacht = jetzt.toLocalDate().plusDays(1).atStartOfDay(NEW_YORK)
            kotlinx.coroutines.delay(mitternacht.toInstant().toEpochMilli() - jetzt.toInstant().toEpochMilli() + 1_000)
            heute = LocalDate.now(NEW_YORK)
        }
    }
    val versaetze = remember { (-1..2).toList() }
    val wochen = remember(heute) { versaetze.map { Quartalszahlen.weekOf(heute, it) } }
    val pager = rememberPagerState(initialPage = versaetze.indexOf(0)) { versaetze.size }
    val listen = remember { versaetze.map { LazyListState() } }
    // Loaded weeks stay even if the pager discards a page out of view
    val geladen = remember(wochen) { wochen.map { mutableStateOf<Pair<Map<LocalDate, List<Quartalszahlen.Termin>?>, List<Quartalszahlen.Termin>>?>(null) } }
    val scope = rememberCoroutineScope()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val konto by state.account.collectAsStateWithLifecycle()
    val eigeneSymbole = remember(konto) { (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet() }
    // A tap on a date first shows the overview, from there it goes to the stock (5.97)
    var blatt by remember { mutableStateOf<Quartalszahlen.Termin?>(null) }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.qzTitel, null, onBack)
        val wm = rememberTabWidgetMenu(state) { app.tryfolio.data.WidgetVorgabe.eventsOf(app.tryfolio.data.WidgetVorgabe.TERMIN_QUARTALE) }
        TrackingTabs(
            anzahl = wochen.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.openTabMenu(i) },
            titel = { i -> weekRangeText(wochen[i]) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mouseSwipe(pager)) { seite ->
            EarningsWeekPage(state, wochen[seite], heute, alle, { v -> scope.launch { state.settings.update { it.copy(quartalszahlenAlle = v) } } }, eigeneSymbole, geladen[seite], listen[seite], oeffnen) { blatt = it }
        }
    }
    blatt?.let { QuarterlyOverviewSheet(state, it, eigeneSymbole, onDismiss = { blatt = null }, onOpen = onOpen) }
}

// One week: introduction, choice of known ones or all, then the days.
@Composable
private fun EarningsWeekPage(
    state: AppState,
    tage: List<LocalDate>,
    heute: LocalDate,
    alle: Boolean,
    alleSetzen: (Boolean) -> Unit,
    eigeneSymbole: Set<String>,
    geladen: androidx.compose.runtime.MutableState<Pair<Map<LocalDate, List<Quartalszahlen.Termin>?>, List<Quartalszahlen.Termin>>?>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
    waehlen: (Quartalszahlen.Termin) -> Unit,
) {
    var versuch by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Network back: a failed fetch (only empty days) reloads by itself
    val netzNeu by state.market.netzZaehler.collectAsStateWithLifecycle()
    LaunchedEffect(netzNeu) {
        // Even if only single days are missing (short outage in the middle of loading), the week reloads
        if (netzNeu > 0 && geladen.value?.let { (d, _) -> d.values.any { it == null } } == true) { geladen.value = null; versuch++ }
    }
    LaunchedEffect(tage, versuch) {
        if (geladen.value != null) return@LaunchedEffect
        val d = rethrowCancellation { state.quarterlyDates(tage) }.getOrElse { tage.associateWith { null } }
        val e = rethrowCancellation { state.ownEarningsDates(tage, d.values.flatMap { it.orEmpty() }.map { it.symbol }.toSet()) }.getOrDefault(emptyList())
        currentCoroutineContext().ensureActive()
        geladen.value = d to e
    }
    val daten = geladen.value?.first
    val eigene = geladen.value?.second.orEmpty()
    val jeTag = remember(daten, eigene, eigeneSymbole) {
        tage.associateWith { t ->
            Quartalszahlen.dedupeShareClasses(daten?.get(t).orEmpty().map { if (it.symbol in eigeneSymbole) it.copy(eigen = true) else it }) +
                eigene.filter { it.tag == t.toEpochDay() }
        }
    }
    val uri = appLinks()
    // Does a key of the user supplement the Nasdaq calendar?
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val anbieter = Quartalszahlen.fundProvider(settings.keyFinnhub, settings.keyAlphaVantage)
    // [0812] Stored selection, members of the indices from the bundled lists, watchlist from the account
    val wahl = settings.quartalszahlenWahl
    val wahlScope = androidx.compose.runtime.rememberCoroutineScope()
    val wahlSetzen = { w: String, a: Boolean -> wahlScope.launch { state.settings.update { it.copy(quartalszahlenWahl = w, quartalszahlenAlle = a) } }; Unit }
    val sp500 = remember { app.tryfolio.engine.QuartalAuswahl.todaysTickers(runCatching { app.tryfolio.market.Daten.text("indizes/sp500_mitglieder.json") }.getOrNull()) }
    val ndx100 = remember { app.tryfolio.engine.QuartalAuswahl.todaysTickers(runCatching { app.tryfolio.market.Daten.text("indizes/ndx100_mitglieder.json") }.getOrNull()) }
    val merkliste = state.account.collectAsStateWithLifecycle().value.watchlist.toSet()
    // The dates come from Nasdaq (consent required); with a Finnhub or Alpha Vantage key it also works without
    val nasdaqAus = rememberNasdaqOff() && anbieter == null
    var ersterLauf by remember { mutableStateOf(true) }
    LaunchedEffect(nasdaqAus) {
        if (ersterLauf) { ersterLauf = false; return@LaunchedEffect }
        geladen.value = null; versuch++
    }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        // Times at the home venue, given in the device's time zone (5.97)
        // The time zone is only shown if a row has a time (2539b)
        if (jeTag.entries.any { (t, l) -> l.any { shortReportTime(reportTimeOf(it), t) != null } }) item(key = "zone") {
            Text(
                S.qzTimeZone(ZoneId.systemDefault().id), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        item(key = "auswahl") {
            Row(
                Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // [0812] Selection known, S&P 500, Nasdaq-100, watchlist or all; it stays stored
                FilterChipPill(S.qzBekannte, selected = wahl.isEmpty() && !alle, dropdown = false) { wahlSetzen("", false) }
                FilterChipPill("S&P 500", selected = wahl == app.tryfolio.engine.QuartalAuswahl.SP500, dropdown = false) { wahlSetzen(app.tryfolio.engine.QuartalAuswahl.SP500, alle) }
                FilterChipPill("Nasdaq-100", selected = wahl == app.tryfolio.engine.QuartalAuswahl.NDX100, dropdown = false) { wahlSetzen(app.tryfolio.engine.QuartalAuswahl.NDX100, alle) }
                FilterChipPill(app.tryfolio.i18n.MarktDaten0812Texte.t("qz.merkliste"), selected = wahl == app.tryfolio.engine.QuartalAuswahl.MERKLISTE, dropdown = false) { wahlSetzen(app.tryfolio.engine.QuartalAuswahl.MERKLISTE, alle) }
                FilterChipPill(S.qzAlle, selected = wahl.isEmpty() && alle, dropdown = false) { wahlSetzen("", true) }
            }
        }
        val d = daten
        if (nasdaqAus) item(key = "nasdaq-aus") { NasdaqCalendarNote(oeffnen) }
        when {
            d == null -> item(key = "lade", contentType = "kalender-platz") { CalendarPlaceholder(zeilen = 5, gruppen = 2) }
            d.values.all { it == null } && eigene.isEmpty() -> if (!nasdaqAus) item(key = "fehlt") {
                EmptyHint(if (state.market.isOffline()) S.ohneVerbindung else S.qzFehlt, S.erneutVersuchen to { geladen.value = null; versuch++ })
            }
            else -> for (t in tage) {
                val gesamt = jeTag[t].orEmpty()
                val zeigen = app.tryfolio.engine.QuartalAuswahl.showIt(gesamt, wahl, alle, sp500, ndx100, merkliste)
                val fehlt = d[t] == null
                item(key = "tag-$t") { DayHeader(t, t == heute, zeigen.size, gesamt.size, fehlt) }
                if (fehlt) item(key = "erneut-$t") {
                    Text(
                        S.erneutVersuchen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.padding(horizontal = 20.dp).textClick(0.dp) { geladen.value = null; versuch++ }.padding(vertical = 6.dp),
                    )
                }
                if (zeigen.isEmpty() && !fehlt) item(key = "leer-$t") {
                    Text(
                        if (gesamt.isEmpty()) S.qzKeine else if (wahl.isNotEmpty()) app.tryfolio.i18n.MarktDaten0812Texte.t("qz.keineAuswahl", gesamt.size.toString()) else S.qzNoneKnown(gesamt.size),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                for (z in Quartalszahlen.Zeit.entries) {
                    val g = zeigen.filter { it.zeit == z }
                    if (g.isEmpty()) continue
                    // If all dates have the same time, it is in the group heading, otherwise per row
                    val gemeinsam = Zahlenzeit.sharedPart(g.map { reportTimeOf(it) })
                    item(key = "zeit-$t-$z") {
                        DotSeparatedText(
                            listOfNotNull(S.qzTime(z.ordinal), gemeinsam?.let { shortReportTime(it, t) }).joinToString(PUNKT),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 2.dp),
                        )
                    }
                    itemsIndexed(g, key = { _, it -> "z-$t-" + it.symbol }, contentType = { _, _ -> "termin" }) { zi, e ->
                        WithDivider(zi > 0) { ReportDateRow(e, uhr = if (gemeinsam == null) shortReportTime(reportTimeOf(e), t) else null) { waehlen(e) } }
                    }
                }
            }
        }
        item(key = "hinweis") { NoteInfo(S.nkQzHinweis) }
        item(key = "quelle") { SourcesAppendix(Quartalsquellen.listOfItems(anbieter)) }
        item(key = "ende") { Spacer(Modifier.height(40.dp)) }
    }
}

// Header of a day: weekday and date, on the right how many dates are shown.
@Composable
internal fun DayHeader(tag: LocalDate, heute: Boolean, gezeigt: Int, gesamt: Int, fehlt: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 24.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(weekdayLabel(tag), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false)
        Text(
            " " + Fmt.dayMonthNum(noonMillis(tag)) + if (heute) "  " + S.qzHeute else "",
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
        )
        Spacer(Modifier.weight(1f))
        Text(
            when {
                fehlt -> S.qzTagFehlt
                gezeigt == gesamt -> gesamt.toString()
                else -> S.qzOf(gezeigt, gesamt)
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
        )
    }
}

// One date: name from your own directory, otherwise from the source; below it ticker, time, market value or
// expected revenue and portfolio note. The time is missing if it is already in the group heading.
// On the right, before the figures the expected EPS with previous year, after them the actual with the expectation.
@Composable
internal fun ReportDateRow(e: Quartalszahlen.Termin, uhr: String? = null, onClick: () -> Unit) {
    val name = Quartalszahlen.stripShareClass(Symbols.find(e.symbol)?.name ?: e.name)
    val unter = listOfNotNull(
        e.symbol, uhr, if (e.geschaetzt) S.qzGeschaetzt else null,
        e.wert?.let { Fmt.compactDollar(it) } ?: e.umsatz?.let { S.qzRevenue(Fmt.compactDollar(it)) }, if (e.eigen) S.qzEigen else null,
    ).joinToString("  ")
    // EPS always with two digits, even below one dollar
    fun usd(v: Double) = (if (v < 0) "−" else "") + Fmt.textWithSymbol(Fmt.num(kotlin.math.abs(v), 2), "$")
    when {
        // Result and expectation in different units: only the result, without color and expectation (876)
        e.eps != null && !app.tryfolio.engine.Gewinnueberraschung.isComparable(e.eps, e.epsErwartet) -> AssetRow(
            symbol = e.symbol, name = name, subtitle = unter, rightPlain = usd(e.eps),
            // Why there is no expectation next to the result (2539b)
            rightCaption = app.tryfolio.i18n.Runde10cTexte.t(if (e.epsErwartet == null) "qz.keineErwartung" else "qz.andereEinheit"), onClick = onClick,
        )
        e.eps != null -> {
            val abw = app.tryfolio.engine.Gewinnueberraschung.deviationFromEstimate(e.eps, e.epsErwartet) ?: e.abweichung ?: 0.0
            AssetRow(
                symbol = e.symbol, name = name, subtitle = unter, change = abw, changeText = usd(e.eps),
                rightCaption = e.epsErwartet?.let { S.qzExpected(usd(it)) }, onClick = onClick,
            )
        }
        else -> AssetRow(
            symbol = e.symbol, name = name, subtitle = unter, rightPlain = e.epsErwartet?.let { usd(it) },
            rightCaption = e.epsVorjahr?.let { S.qzPriorYear(usd(it)) }, onClick = onClick,
        )
    }
}

// Sources of the quarterly dates with mandatory attribution or unclear terms: the additional providers, as far as they are used.
internal object Quartalsquellen {
    fun listOfItems(anbieter: String?): List<QuelleLink> = when (anbieter) {
        "finnhub" -> listOf(QuelleLink("Finnhub", "https://finnhub.io"))
        "alphavantage" -> listOf(QuelleLink("Alpha Vantage", "https://www.alphavantage.co"))
        else -> emptyList()
    }
}
