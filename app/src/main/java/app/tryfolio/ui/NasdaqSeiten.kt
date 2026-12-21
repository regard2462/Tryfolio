package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Regionen
import app.tryfolio.engine.Runde8aLogik
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.Symbols
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.plattform.horizontalMouseScroll
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

// Dates of the next trading day that are shown in the outlook tab without expanding
private const val WIRTSCHAFT_VORSCHAU = 6
// Height of the "Alle (n)" (all n) row below the economic dates, also reserved in the placeholder
private const val WIRTSCHAFT_PFEIL_HOEHE = 48

// Dividend dates, stock splits and economic dates from the Nasdaq calendars (5.95): the weeks as
// swipeable tabs, per trading day the dates. For dividends at first only known securities (portfolio, watchlist and
// the app's directory), on request all. Plus the economic dates section for the outlook tab and the
// ex-days section for the movers tab.

// Ex-days of the week: previous week up to two weeks ahead, per trading day the dividends and below them the splits
// taking effect the same day. On the right the amount per share, below it the total of a year per the source.
@Composable
fun DividendsPage(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    // The choice Known or All stays saved and also applies to the preview in the movers tab (0.68)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val alle = settings.dividendenAlle
    // Today in New York; changes at midnight there, even if the page stays open
    var heute by remember { mutableStateOf(LocalDate.now(NEW_YORK)) }
    LaunchedEffect(Unit) {
        while (true) {
            val jetzt = ZonedDateTime.now(NEW_YORK)
            val mitternacht = jetzt.toLocalDate().plusDays(1).atStartOfDay(NEW_YORK)
            delay(mitternacht.toInstant().toEpochMilli() - jetzt.toInstant().toEpochMilli() + 1_000)
            heute = LocalDate.now(NEW_YORK)
        }
    }
    val versaetze = remember { (-1..2).toList() }
    val wochen = remember(heute) { versaetze.map { Quartalszahlen.weekOf(heute, it) } }
    val pager = rememberPagerState(initialPage = versaetze.indexOf(0)) { versaetze.size }
    val listen = remember { versaetze.map { LazyListState() } }
    // Loaded weeks stay even if the pager discards a page out of view; the splits once per page
    val geladen = remember(wochen) { wochen.map { mutableStateOf<Pair<Map<LocalDate, List<NasdaqKalender.Dividende>?>, List<NasdaqKalender.Split>?>?>(null) } }
    val scope = rememberCoroutineScope()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val konto by state.account.collectAsStateWithLifecycle()
    val eigeneSymbole = remember(konto) { (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet() }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.nkDivTitel, null, onBack)
        val wm = rememberTabWidgetMenu(state) { app.tryfolio.data.WidgetVorgabe.eventsOf(app.tryfolio.data.WidgetVorgabe.TERMIN_DIVIDENDEN) }
        TrackingTabs(
            anzahl = wochen.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.openTabMenu(i) },
            titel = { i -> weekRangeText(wochen[i]) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mouseSwipe(pager)) { seite ->
            DividendWeek(state, wochen[seite], heute, alle, { v -> scope.launch { state.settings.update { it.copy(dividendenAlle = v) } } }, eigeneSymbole, geladen[seite], listen[seite], onOpen, oeffnen)
        }
    }
}

// A week: introduction, choice Known or All, then the trading days with ex-days and splits.
@Composable
private fun DividendWeek(
    state: AppState,
    tage: List<LocalDate>,
    heute: LocalDate,
    alle: Boolean,
    alleSetzen: (Boolean) -> Unit,
    eigeneSymbole: Set<String>,
    geladen: MutableState<Pair<Map<LocalDate, List<NasdaqKalender.Dividende>?>, List<NasdaqKalender.Split>?>?>,
    liste: LazyListState,
    onOpen: (String) -> Unit,
    oeffnen: (String) -> Unit,
) {
    // The dates come from Nasdaq (consent required): without consent a note with a switch, after consenting the week reloads
    val nasdaqAus = rememberNasdaqOff()
    LaunchedEffect(tage, nasdaqAus) {
        if (nasdaqAus) { geladen.value = null; return@LaunchedEffect }
        if (geladen.value != null) return@LaunchedEffect
        val d = rethrowCancellation { state.nasdaqDividends(tage) }.getOrElse { tage.associateWith { null } }
        val s = rethrowCancellation { state.nasdaqSplits() }.getOrNull()
        currentCoroutineContext().ensureActive()
        geladen.value = d to s
    }
    val daten = geladen.value?.first
    val splits = geladen.value?.second
    val jeTag = remember(daten, eigeneSymbole) {
        tage.associateWith { t ->
            daten?.get(t).orEmpty().map { if (it.symbol in eigeneSymbole) it.copy(eigen = true) else it }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "auswahl") {
            Row(
                Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChipPill(S.qzBekannte, selected = !alle, dropdown = false) { alleSetzen(false) }
                FilterChipPill(S.qzAlle, selected = alle, dropdown = false) { alleSetzen(true) }
            }
        }
        val d = daten
        if (nasdaqAus && (d == null || d.values.all { it == null })) item(key = "nasdaq-aus") { NasdaqCalendarNote(oeffnen) }
        if (d == null) {
            if (!nasdaqAus) item(key = "lade", contentType = "kalender-platz") { CalendarPlaceholder(zeilen = 5) }
        } else {
            // even if all dividend days are missing, the days with splits still follow below
            if (d.values.all { it == null } && !nasdaqAus) item(key = "fehlt") { EmptyHint(S.nkNichtVerfuegbar) }
            // Splits per execution day; those taking effect on the weekend count towards the following Monday
            val splitsJeTag = mutableMapOf<LocalDate, MutableList<NasdaqKalender.Split>>()
            for (s in splits.orEmpty()) {
                var st = LocalDate.ofEpochDay(s.tag)
                if (st.dayOfWeek == DayOfWeek.SATURDAY) st = st.plusDays(2)
                if (st.dayOfWeek == DayOfWeek.SUNDAY) st = st.plusDays(1)
                splitsJeTag.getOrPut(st) { mutableListOf() }.add(s)
            }
            val alleFehlen = d.values.all { it == null }
            for (t in tage.filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }) {
                // without all dividend data only the days with splits
                if (alleFehlen && splitsJeTag[t].isNullOrEmpty()) continue
                val gesamt = jeTag[t].orEmpty()
                val zeigen = if (alle) NasdaqKalender.sortDividends(gesamt) else NasdaqKalender.knownDividends(gesamt)
                val fehlt = d[t] == null
                item(key = "tag-$t") { DayHeader(t, t == heute, zeigen.size, gesamt.size, fehlt) }
                if (zeigen.isEmpty() && !fehlt) item(key = "leer-$t") {
                    Text(
                        if (gesamt.isEmpty()) S.nkDivKeine else S.nkDivNoneKnown(gesamt.size),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                itemsIndexed(zeigen, key = { _, it -> "d-$t-" + it.symbol + "-" + it.exTag }, contentType = { _, _ -> "dividende" }) { zi, e ->
                    WithDivider(zi > 0) { DividendenZeile(e, state) { onOpen(e.symbol) } }
                }
                // Splits taking effect the same day, independent of the choice above and of the dividend data
                val tagSplits = splitsJeTag[t].orEmpty()
                if (tagSplits.isNotEmpty()) {
                    item(key = "splits-$t") {
                        Text(
                            S.nkSplits, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 2.dp),
                        )
                    }
                    itemsIndexed(tagSplits, key = { _, it -> "s-$t-" + it.symbol + "-" + it.tag }, contentType = { _, _ -> "split" }) { zi, s ->
                        WithDivider(zi > 0) { SplitRow(s, s.symbol in eigeneSymbole) { onOpen(s.symbol) } }
                    }
                }
            }
        }
        item(key = "hinweis") { NoteInfo(S.nkDivHinweis) }
        item(key = "ende") { Spacer(Modifier.height(40.dp)) }
    }
}

// One dividend: name from the own directory, otherwise from the source; below it ticker, pay date and portfolio note.
// On the right the amount per share, below it the total of a year per the source.
@Composable
internal fun DividendenZeile(d: NasdaqKalender.Dividende, state: AppState? = null, onClick: () -> Unit) {
    // Increase versus the last payment (0.76), from the security's history; only for US securities with an amount
    var erhoeht by remember(d.symbol, d.exTag) { mutableStateOf<Double?>(null) }
    LaunchedEffect(d.symbol, d.exTag, d.betrag) {
        val b = d.betrag
        if (state == null || b == null || '.' in d.symbol) return@LaunchedEffect
        val historie = rethrowCancellation { state.dividendsFor(d.symbol) }.getOrNull().orEmpty()
        // The history is in euros, the source's amount in dollars: without conversion the dollar rate appeared as an increase for all (9,9 %)
        val usdJeEuro = Fmt.usdJeEuro
        if (usdJeEuro <= 0.0) return@LaunchedEffect
        erhoeht = app.tryfolio.engine.DividendenUeberblick.dividendIncrease(b / usdJeEuro, d.exTag * 86_400_000L, historie)
    }
    val erhoehung = erhoeht
    AssetRow(
        symbol = d.symbol,
        name = Symbols.find(d.symbol)?.name ?: d.name,
        subtitle = listOfNotNull(
            d.symbol,
            d.zahltag?.let { S.nkPayDate(Fmt.dayMonthNum(noonMillis(LocalDate.ofEpochDay(it)))) },
            erhoehung?.let { S.nkRaised(Fmt.pct(it, 1)) },
            if (d.eigen) S.qzEigen else null,
        ).joinToString(PUNKT),
        subtitleColor = if (erhoehung != null) LocalSignal.current.up else null,
        rightPlain = d.betrag?.let { Fmt.textWithSymbol(Fmt.num(it, if (it < 0.10) 4 else 2), "$") },
        rightCaption = d.jeJahr?.let { S.nkPerYear(Fmt.textWithSymbol(Fmt.num(it, 2), "$")) },
        onClick = onClick,
    )
}

// A split: on the right the ratio, below it in words how many old shares turn into how many new ones.
@Composable
internal fun SplitRow(s: NasdaqKalender.Split, eigen: Boolean, onClick: () -> Unit) {
    AssetRow(
        symbol = s.symbol,
        name = Symbols.find(s.symbol)?.name ?: s.name,
        subtitle = listOfNotNull(
            s.symbol,
            if (s.zusammenlegung) S.nkZusammenlegung else S.nkSplit,
            if (eigen) S.qzEigen else null,
        ).joinToString(PUNKT),
        rightPlain = s.verhaeltnis,
        rightCaption = S.nkSplitText(s.neu, s.alt),
        onClick = onClick,
    )
}

// Economic dates of the week: previous week to next week, per day Monday to Friday. At first only important countries,
// on request all. On the right the reported value, below it the experts' expectation.
@Composable
fun EconomyPage(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit = {}) {
    var wichtige by rememberSaveable { mutableStateOf(true) }
    // Today in New York; changes at midnight there, even if the page stays open
    var heute by remember { mutableStateOf(LocalDate.now(NEW_YORK)) }
    LaunchedEffect(Unit) {
        while (true) {
            val jetzt = ZonedDateTime.now(NEW_YORK)
            val mitternacht = jetzt.toLocalDate().plusDays(1).atStartOfDay(NEW_YORK)
            delay(mitternacht.toInstant().toEpochMilli() - jetzt.toInstant().toEpochMilli() + 1_000)
            heute = LocalDate.now(NEW_YORK)
        }
    }
    val versaetze = remember { (-1..1).toList() }
    val wochen = remember(heute) { versaetze.map { Quartalszahlen.weekOf(heute, it) } }
    val pager = rememberPagerState(initialPage = versaetze.indexOf(0)) { versaetze.size }
    val listen = remember { versaetze.map { LazyListState() } }
    // Loaded weeks stay even if the pager discards a page out of view
    val geladen = remember(wochen) { wochen.map { mutableStateOf<Map<LocalDate, List<NasdaqKalender.Wirtschaftstermin>?>?>(null) } }
    val scope = rememberCoroutineScope()
    val dismiss = rememberSwipeDownDismiss(onBack)

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.nkWiTitel, null, onBack)
        val wm = rememberTabWidgetMenu(state) { app.tryfolio.data.WidgetVorgabe.eventsOf(app.tryfolio.data.WidgetVorgabe.TERMIN_WIRTSCHAFT) }
        TrackingTabs(
            anzahl = wochen.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.openTabMenu(i) },
            titel = { i -> weekRangeText(wochen[i]) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mouseSwipe(pager)) { seite ->
            EconomyWeek(state, wochen[seite], heute, wichtige, { wichtige = it }, geladen[seite], listen[seite], oeffnen)
        }
    }
}

// A week: introduction, choice Important countries or All, then the days Monday to Friday.
@Composable
private fun EconomyWeek(
    state: AppState,
    tage: List<LocalDate>,
    heute: LocalDate,
    wichtige: Boolean,
    wichtigeSetzen: (Boolean) -> Unit,
    geladen: MutableState<Map<LocalDate, List<NasdaqKalender.Wirtschaftstermin>?>?>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
) {
    // The dates come from Nasdaq (consent required): without consent a note with a switch, after consenting the week reloads
    val nasdaqAus = rememberNasdaqOff()
    LaunchedEffect(tage, nasdaqAus) {
        if (nasdaqAus) { geladen.value = null; return@LaunchedEffect }
        if (geladen.value != null) return@LaunchedEffect
        val d = rethrowCancellation { state.nasdaqEconomy(tage) }.getOrElse { tage.associateWith { null } }
        currentCoroutineContext().ensureActive()
        geladen.value = d
    }
    val daten = geladen.value

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "auswahl") {
            Row(
                Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChipPill(S.nkWichtige, selected = wichtige, dropdown = false) { wichtigeSetzen(true) }
                FilterChipPill(S.qzAlle, selected = !wichtige, dropdown = false) { wichtigeSetzen(false) }
            }
        }
        val d = daten
        when {
            nasdaqAus -> item(key = "nasdaq-aus") { NasdaqCalendarNote(oeffnen) }
            d == null -> item(key = "lade", contentType = "kalender-platz") { CalendarPlaceholder(zeilen = WIRTSCHAFT_VORSCHAU, zeilenHoehe = KalenderZustand.WIRTSCHAFT_HOEHE, mitLogo = false) }
            d.values.all { it == null } -> item(key = "fehlt") { EmptyHint(S.nkNichtVerfuegbar) }
            else -> for (t in tage.filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }) {
                val gesamt = d[t].orEmpty()
                val zeigen0 = if (wichtige) NasdaqKalender.importantEconomicEvents(gesamt) else gesamt
                // Dates of the own country first, then by time (sortedBy is stable)
                val eigen = Regionen.LAENDER.firstOrNull { it.code == Regionen.aktuell }?.en
                val zeigen = if (eigen != null) zeigen0.sortedBy { if (it.land == eigen) 0 else 1 } else zeigen0
                val fehlt = d[t] == null
                item(key = "tag-$t") { DayHeader(t, t == heute, zeigen.size, gesamt.size, fehlt) }
                if (zeigen.isEmpty() && !fehlt) item(key = "leer-$t") {
                    Text(
                        S.qzKeine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                // Index in the key: the same name and same time with different values do occur
                // Price metrics of the same name: distinguish month and previous year (877)
                val perioden = Runde8aLogik.periodSuffixes(zeigen.map { it.name }, zeigen.map { it.land }, zeigen.map { it.minute }, zeigen.map { Runde8aLogik.numberFromText(it.erwartet ?: it.vorher ?: it.ist) })
                itemsIndexed(zeigen, key = { i, _ -> "w-$t-$i" }, contentType = { _, _ -> "termin" }) { zi, e ->
                    WithDivider(zi > 0) { EconomyRow(e, perioden.getOrNull(zi)?.let { p -> app.tryfolio.i18n.Runde8aTexte.t(if (p == "MONAT") "wt.monat" else "wt.jahr") }) }
                }
            }
        }
        item(key = "hinweis") { NoteInfo(S.nkWiHinweis) }
        item(key = "ende") { Spacer(Modifier.height(40.dp)) }
    }
}

// An economic date, own row without click (AssetRow required one): name as at the source, below it time,
// country and previous value. On the right the reported value, below it the experts' expectation.
@Composable
internal fun EconomyRow(t: NasdaqKalender.Wirtschaftstermin, periode: String? = null) {
    val deutsch = I18n.lang == Lang.DE
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(if (deutsch) app.tryfolio.engine.WirtschaftNamen.inGerman(t.name) else t.name, style = MaterialTheme.typography.titleSmall)
            DotSeparatedText(
                listOfNotNull(
                    NasdaqKalender.instantOf(t)?.let(Fmt::time) ?: S.nkGanztags,
                    nkCountryName(t.land),
                    periode,
                    t.vorher?.let { S.nkPrevious(NasdaqKalender.economicValueText(it, deutsch)) },
                ).joinToString(PUNKT),
            )
            ImpactMeaning(t)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            t.ist?.let { ist ->
                Text(NasdaqKalender.economicValueText(ist, deutsch), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            t.erwartet?.let { erwartet ->
                Text(
                    S.qzExpected(NasdaqKalender.economicValueText(erwartet, deutsch)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                )
            }
            // Deviation of the reported value from the expectation, without judgment
            app.tryfolio.engine.Abweichung.diff(t.ist, t.erwartet)?.let { d ->
                val z = if (d.zusatz.length <= 2) d.zusatz else ""
                val text = (if (d.betrag > 0) "+" else if (d.betrag < 0) "−" else "") + Fmt.num(kotlin.math.abs(d.betrag), d.nachkommastellen) + (if (z == "%" && deutsch) " %" else z)
                Text(
                    S.vbDeviation(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

// Country name in the app's language; the euro area is missing from the directory
internal fun nkCountryName(en: String): String =
    Regionen.LAENDER.firstOrNull { it.en == en }?.name(I18n.lang == Lang.DE) ?: (if (en == "Euro Zone") S.nkEuroraum else en)

// „Ausblick“ (outlook) tab: the most important dates of the next trading day, the whole week on its own page. A
// single LazyColumn item, hence everything in one Column.
@Composable
internal fun EconomySection(state: AppState, oeffnen: (String) -> Unit) {
    var tag by remember { mutableStateOf<LocalDate?>(null) }
    // null: still loading
    var termine by remember { mutableStateOf<List<NasdaqKalender.Wirtschaftstermin>?>(null) }
    var fehlt by remember { mutableStateOf(false) }
    // The dates come from Nasdaq (consent required): without consent the note with a switch is shown, after consenting the block reloads
    val nasdaqAus = rememberNasdaqOff()
    LaunchedEffect(nasdaqAus) {
        val heute = LocalDate.now(NEW_YORK)
        val t = Quartalszahlen.weekOf(heute, 0).first { it >= heute || it.dayOfWeek == DayOfWeek.FRIDAY }
        tag = t
        termine = null
        fehlt = false
        if (nasdaqAus) return@LaunchedEffect
        val l = rethrowCancellation { state.nasdaqEconomy(listOf(t))[t] }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (l == null) { fehlt = true; return@LaunchedEffect }
        val w = NasdaqKalender.importantEconomicEvents(l)
        // Preferably dates with an expectation, then in time order (all-day ones without a time at the end)
        fun setFollowing(g: List<NasdaqKalender.Wirtschaftstermin>) = g.sortedBy { NasdaqKalender.instantOf(it) ?: Long.MAX_VALUE }
        // Most important first (with expectation), the first six are shown, the rest behind „Alle“ (all)
        val eigen = Regionen.LAENDER.firstOrNull { it.code == Regionen.aktuell }?.en
        termine = (setFollowing(w.filter { it.erwartet != null }) + setFollowing(w.filter { it.erwartet == null })).let { l2 -> if (eigen != null) l2.sortedBy { if (it.land == eigen) 0 else 1 } else l2 }
    }
    var alleTermine by rememberSaveable { mutableStateOf(false) }
    val uri = appLinks()
    Column {
        WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.eventsOf(app.tryfolio.data.WidgetVorgabe.TERMIN_WIRTSCHAFT), Modifier.fillMaxWidth()) { SectionHeader(S.nkWiTitel, chevron = true, onClick = { oeffnen("discover/economy") }) }
        val l = termine
        when {
            KalenderZustand.von(nasdaqAus, l != null, fehlt) == KalenderAnsicht.HINWEIS -> NasdaqCalendarNote(oeffnen)
            l == null && !fehlt -> CalendarPlaceholder(zeilen = WIRTSCHAFT_VORSCHAU, zeilenHoehe = KalenderZustand.WIRTSCHAFT_HOEHE, zusatzDp = WIRTSCHAFT_PFEIL_HOEHE, mitLogo = false)
            l == null -> EmptyHint(S.nkNichtVerfuegbar)
            l.isEmpty() -> EmptyHint(S.nkWiKeine)
            else -> {
                Text(
                    weekdayLabel(tag!!) + " " + Fmt.dayMonthNum(noonMillis(tag!!)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                val sicht = if (alleTermine || l.size <= WIRTSCHAFT_VORSCHAU) l else l.take(WIRTSCHAFT_VORSCHAU)
                sicht.sortedBy { NasdaqKalender.instantOf(it) ?: Long.MAX_VALUE }.forEachIndexed { i, t -> WithDivider(i > 0) { EconomyRow(t) } }
                if (l.size > WIRTSCHAFT_VORSCHAU) ListArrow(alleTermine, label = if (alleTermine) S.less else "${S.all} (${l.size})") { alleTermine = !alleTermine }
            }
        }
    }
}

// „Bewegungen“ (movers) tab: the ex-days of the next trading day (known or all, as chosen), the whole week on its own page. A
// single LazyColumn item, hence everything in one Column.
@Composable
internal fun DividendDaySection(state: AppState, tag: LocalDate, onOpen: (String) -> Unit, oeffnen: (String) -> Unit, hinweisZeigen: Boolean = true) {
    val konto by state.account.collectAsStateWithLifecycle()
    val eigeneSymbole = remember(konto) { (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet() }
    var gesamt by remember { mutableStateOf<List<NasdaqKalender.Dividende>?>(null) }
    var fehlt by remember { mutableStateOf(false) }
    // The dates come from Nasdaq (consent required): without consent only the note, after consenting the block reloads
    val nasdaqAus = rememberNasdaqOff()
    LaunchedEffect(tag, nasdaqAus) {
        gesamt = null
        fehlt = false
        if (nasdaqAus) return@LaunchedEffect
        val l = rethrowCancellation { state.nasdaqDividends(listOf(tag))[tag] }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (l == null) { fehlt = true; return@LaunchedEffect }
        gesamt = l
    }
    // Same choice Known or All as on the dividend dates page (0.68)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val alle = settings.dividendenAlle
    // derived, so securities added to the watchlist later are still recognised
    val zeigen = remember(gesamt, eigeneSymbole, alle) { gesamt?.let { l -> NasdaqKalender.dividendPreview(l.map { if (it.symbol in eigeneSymbole) it.copy(eigen = true) else it }, alle) } }
    // If the note is already shown for the quarterly results, the block is dropped entirely
    if (nasdaqAus && gesamt == null && !hinweisZeigen) return
    Column {
        WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.eventsOf(app.tryfolio.data.WidgetVorgabe.TERMIN_DIVIDENDEN), Modifier.fillMaxWidth()) { SectionHeader(S.nkDivTitel, chevron = true, onClick = { oeffnen("discover/dividends") }) }
        val g = gesamt
        when {
            KalenderZustand.von(nasdaqAus, g != null, fehlt) == KalenderAnsicht.HINWEIS -> NasdaqCalendarNote(oeffnen)
            g == null && !fehlt -> CalendarPlaceholder(zeilen = 5)
            g == null -> EmptyHint(S.nkNichtVerfuegbar)
            else -> {
                Text(
                    weekdayLabel(tag) + " " + Fmt.dayMonthNum(noonMillis(tag)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                val b = zeigen.orEmpty()
                if (b.isEmpty()) {
                    if (g.isEmpty()) EmptyHint(S.nkDivKeine)
                    else Text(
                        S.nkDivNoneKnown(g.size),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                } else b.forEachIndexed { i, d -> WithDivider(i > 0) { DividendenZeile(d, state) { onOpen(d.symbol) } } }
            }
        }
    }
}
