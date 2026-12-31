package app.tryfolio.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Lang
import app.tryfolio.data.TxType
import app.tryfolio.engine.PortfolioTools
import app.tryfolio.engine.Boersenzeiten
import app.tryfolio.engine.KalenderTermine
import app.tryfolio.engine.TradeCalendar
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import app.tryfolio.data.Position
import app.tryfolio.i18n.KalenderTexte
import app.tryfolio.market.EuInsider
import app.tryfolio.market.InsiderWelt
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs


// Days and pageable months of the trade calendar; expected dividends load afterwards in the background.
// rueckblicke: days with a stored daily review; erster: day of the first booking (reviews for the past
// can be created from then on).
class KalenderDaten(
    val tage: Map<LocalDate, TradeCalendar.Tag>,
    val spanne: ClosedRange<YearMonth>,
    val rueckblicke: Set<LocalDate> = emptySet(),
    val erster: LocalDate? = null,
    // Exchange countries of the held securities (Alarmarten.land), for the exchange holidays
    val feiertagLaender: Set<String> = emptySet(),
)

// Data of the trade calendar: closed positions and received dividends from the bookings, plus the
// expected dividends of the next twelve months as in the dividend calendar of Analytics (distributions
// of the last twelve months carried forward, on the payment day and after taxes, see Dividendenerwartung).
@Composable
fun rememberCalendarData(state: AppState, account: Account): KalenderDaten {
    val zone = remember { ZoneId.systemDefault() }
    val holdings = account.positions.filter {
        it.derivative == null && !it.isKnockedOut && Symbols.typeOf(it.symbol).let { t -> t == AssetType.STOCK || t == AssetType.ETF }
    }
    val bestand = holdings.joinToString("|") { "${it.key}:${it.qty}" }
    var erwartet by remember { mutableStateOf<List<TradeCalendar.Dividende>>(emptyList()) }
    var exQuelle by remember { mutableStateOf<ExQuelle?>(null) }
    LaunchedEffect(bestand, account.tax) {
        val now = System.currentTimeMillis()
        val quellen = coroutineScope {
            holdings.map { p -> async { p to dividendSource(state, p.key, p.name, p.symbol, p.qty) } }.awaitAll()
        }
        val symbolVon = quellen.associate { (p, q) -> q.key to p.symbol }
        val liste = PortfolioTools.expectedDividends(quellen.map { it.second }, now)
        val zahlungen = app.tryfolio.engine.Dividendenerwartung.forAccount(liste, account.tax, state.settingsFlow.value.allowance, now)
        exQuelle = ExQuelle(
            quellen.associate { (_, q) -> q.key to q.events.map { it.first } },
            zahlungen.map { e -> Triple(symbolVon[e.key].orEmpty().ifBlank { e.key }, e.name, e.exTag) },
        )
        erwartet = zahlungen.map { e ->
            TradeCalendar.Dividende(
                key = e.key, name = e.name, symbol = symbolVon[e.key].orEmpty(), ts = e.zahltag,
                brutto = e.brutto, steuer = e.brutto - e.netto, stueck = holdings.firstOrNull { it.key == e.key }?.qty ?: 0.0,
                jeStueck = 0.0, erwartet = true,
            )
        }
    }
    // Insider transactions of the held stocks from the stored states, in the background; the calendar is there immediately
    val aktien = holdings.filter { Symbols.typeOf(it.symbol) == AssetType.STOCK }
    val aktienSchluessel = aktien.joinToString("|") { it.symbol }
    var insider by remember { mutableStateOf<List<TradeCalendar.Insider>>(emptyList()) }
    LaunchedEffect(aktienSchluessel) { insider = runCatching { loadInsiderExport(state, aktien) }.getOrDefault(emptyList()) }
    val zusatz = rememberCalendarExtras(state, account, aktien, exQuelle)
    val feiertage = remember(bestand) { holidayCountries(holdings.map { it.symbol }) }
    val buchungen = account.transactions
    LaunchedEffect(Unit) { runCatching { state.loadDailyReviews() } }
    val archiv by state.rueckblicke.collectAsStateWithLifecycle()
    return remember(buchungen, erwartet, archiv, insider, zusatz, feiertage, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) {
        val relevant = buchungen.filter { TradeCalendar.closesPosition(it) || it.type == TxType.DIVIDEND }
        KalenderDaten(
            TradeCalendar.daysOf(relevant, erwartet, zone, insider, zusatz),
            TradeCalendar.spreadOf(buchungen, erwartet, YearMonth.now(zone), zone),
            archiv?.tage.orEmpty().mapTo(HashSet()) { LocalDate.ofEpochDay(it.tag) },
            TradeCalendar.firstDayOfMonthIndex(buchungen, zone),
            feiertage,
        )
    }
}

// Stored states (SEC, BaFin, registers of further countries) without network fetch, assigned to the held stocks.
private suspend fun loadInsiderExport(state: AppState, aktien: List<Position>): List<TradeCalendar.Insider> = withContext(Dispatchers.Default) {
    if (aktien.isEmpty()) return@withContext emptyList()
    val kurse = state.quotes.value
    val gehalten = aktien.map { p ->
        TradeCalendar.Aktie(
            p.symbol, p.name, state.isinFor(p.symbol), isUsStock(p.symbol, kurse[p.symbol]?.nativeCurrency),
            listOfNotNull(Symbols.find(p.symbol)?.name, p.name, kurse[p.symbol]?.name?.takeIf { it.isNotBlank() }).distinct(),
        )
    }
    val bafin = runCatching { state.loadBafin(netz = false) }.getOrNull()
    val sec = if (gehalten.any { it.us }) runCatching { state.loadSecInsiders(netz = false) }.getOrNull() else null
    val laender = LinkedHashSet<String>(EuInsider.LAENDER)
    gehalten.forEach { a ->
        InsiderWelt.placeOffset(a.symbol, a.isin)?.first?.let { laender += it }
        if (a.isin.length == 12 && !a.isin.startsWith("US") && !a.isin.startsWith("DE")) laender += a.isin.take(2).uppercase()
    }
    val eu = laender.mapNotNull { l -> runCatching { state.loadEuInsiders(l, netz = false) }.getOrNull()?.let { l to it.geschaefte } }.toMap()
    TradeCalendar.insiderForPortfolio(gehalten, sec?.geschaefte.orEmpty(), eu, bafin?.eigengeschaefte.orEmpty())
}

// Rows for the day sheet: exchanges with a holiday (with occasion) and shortened trading, USA and Germany always, plus those of the held securities.
internal fun exchangeHolidayLines(d: LocalDate, gehalten: Set<String>): List<String> {
    val deutsch = I18n.lang == Lang.DE
    fun name(land: String) = Boersenzeiten.NACH_LAND[land]?.name ?: land
    val zu = KalenderTermine.closedExchanges(d, gehalten).map { land ->
        name(land) + ": " + KalenderTexte.t("boerse.zu") + (KalenderTermine.jumpTrigger(land, d, deutsch)?.let { " ($it)" } ?: "")
    }
    val kurz = KalenderTermine.shortForm(d, gehalten).map { land -> name(land) + ": " + KalenderTexte.t(if (land == "US") "boerse.kurz.us" else "boerse.kurz") }
    return zu + kurz
}

// Calendar icon to the right of „Max“: switches from the chart to the month view.
@Composable
fun CalendarToggle(active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = S.calToggle },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Outlined.CalendarMonth, null, modifier = Modifier.size(22.dp),
            tint = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

fun monthNameText(ym: YearMonth): String = ym.format(DateTimeFormatter.ofPattern("MMMM", I18n.locale))

internal fun monthWithYear(ym: YearMonth): String = ym.format(DateTimeFormatter.ofPattern("MMMM yyyy", I18n.locale))

internal fun dayTitle(d: LocalDate): String =
    d.format(DateTimeFormatter.ofPattern(if (I18n.lang == Lang.DE) "EEEE, d. MMMM yyyy" else "EEEE, d MMMM yyyy", I18n.locale))

// Percent for a calendar cell: short, one decimal place, from 100 on without.
private fun cellPercentText(v: Double): String = Fmt.signedPct(v, if (abs(v) >= 100) 0 else 1)

// Month view of the trade calendar: days with closed positions green or red (stronger for
// large results) with the day's result in percent, dividends as a golden dot (filled received,
// hollow expected), today outlined. Below it the sums of the month. A tap on a day shows the details.
@Composable
fun TradeCalendarView(
    daten: KalenderDaten,
    monat: YearMonth,
    onMonat: (YearMonth) -> Unit,
    hideBalances: Boolean,
    state: AppState,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    // Opens a page of the stack (earnings, IPOs); without it the entry point „Termine“ is omitted
    onTermine: ((String) -> Unit)? = null,
) {
    val signal = LocalSignal.current
    val heute = remember { LocalDate.now(ZoneId.systemDefault()) }
    var offen by remember { mutableStateOf<LocalDate?>(null) }
    // Hidden markers (remembered) and macro dates of the displayed month, which only arrive when paging
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val aus = remember(einstellungen.kalenderAus) { TradeCalendar.Art.readFrom(einstellungen.kalenderAus) }
    var makro by remember { mutableStateOf<Map<YearMonth, List<TradeCalendar.Makro>>>(emptyMap()) }
    val makroAn = TradeCalendar.Art.MAKRO !in aus
    LaunchedEffect(monat, makroAn) {
        if (!makroAn || monat in makro || state.isNasdaqPaused()) return@LaunchedEffect
        val tage = (1..monat.lengthOfMonth()).map { monat.atDay(it) }.filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }
        val antwort = rethrowCancellation { state.nasdaqEconomy(tage) }.getOrNull() ?: return@LaunchedEffect
        val termine = antwort.values.filterNotNull().flatten()
        if (antwort.values.any { it != null }) makro = makro + (monat to TradeCalendar.macroOf(termine))
    }
    val gesamt = remember(daten, makro) { KalenderDaten(TradeCalendar.withMacro(daten.tage, KalenderTermine.withFixedEvents(makro.values.flatten())), daten.spanne, daten.rueckblicke, daten.erster, daten.feiertagLaender) }
    val summe = remember(gesamt, monat, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { TradeCalendar.monthOf(gesamt.tage, monat) }

    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(monthWithYear(monat), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            MonthButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, S.calPrevMonth, enabled = monat > gesamt.spanne.start) { onMonat(monat.minusMonths(1)) }
            MonthButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, S.calNextMonth, enabled = monat < gesamt.spanne.endInclusive) { onMonat(monat.plusMonths(1)) }
        }
        // Without a connection, dates and numbers come from the last fetch
        if (state.market.isOffline()) Text(app.tryfolio.i18n.Runde10cTexte.t("of.kalender"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 2.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            S.calWeekdays.forEachIndexed { i, w ->
                Text(
                    w, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (i >= 5) 0.6f else 1f),
                )
            }
        }
        Box(Modifier.swipeMonths(
            vor = if (monat < gesamt.spanne.endInclusive) ({ onMonat(monat.plusMonths(1)) }) else null,
            zurueck = if (monat > gesamt.spanne.start) ({ onMonat(monat.minusMonths(1)) }) else null,
        )) {
        AnimatedContent(
            targetState = monat,
            transitionSpec = {
                val vor = targetState > initialState
                (slideInHorizontally(tween(260)) { w -> if (vor) w / 3 else -w / 3 } + fadeIn(tween(260)))
                    .togetherWith(slideOutHorizontally(tween(220)) { w -> if (vor) -w / 3 else w / 3 } + fadeOut(tween(180)))
            },
            label = "monat",
        ) { ym ->
            MonthGrid(ym, gesamt, heute, signal, aus) { offen = it }
        }
        }
        // Sums of the month
        AdaptiveGrid(3, Modifier.fillMaxWidth().padding(top = 14.dp, start = 8.dp, end = 8.dp), abstandX = 10.dp, abstandY = 8.dp) {
            Summe(
                S.calRealized,
                if (hideBalances) "•••• " + Fmt.symbol else Fmt.signedMoney(summe.realisiert),
                if (summe.trades > 0 && !hideBalances) signal.forChange(summe.realisiert) else MaterialTheme.colorScheme.onSurface,
                null, Modifier,
            )
            Summe(
                S.calTrades, summe.trades.toString(), MaterialTheme.colorScheme.onSurface,
                null, Modifier,
                unten = if (summe.trades > 0) ({ PlusMinus(summe.gewinne, summe.verluste, signal) }) else null,
            )
            // Received dividends in gold; in months without a payment but with an expected one, the expected one in gray
            val nurErwartet = summe.dividendenErhalten <= 0 && summe.dividendenErwartet > 0
            Summe(
                S.widgetDividenden,
                when {
                    hideBalances -> "•••• " + Fmt.symbol
                    nurErwartet -> Fmt.money(summe.dividendenErwartet)
                    else -> Fmt.money(summe.dividendenErhalten)
                },
                when {
                    nurErwartet -> MaterialTheme.colorScheme.onSurfaceVariant
                    summe.dividendenErhalten > 0 -> LocalSignal.current.warn
                    else -> MaterialTheme.colorScheme.onSurface
                },
                when {
                    nurErwartet -> S.calDivExpected
                    summe.dividendenErwartet > 0 && !hideBalances -> S.calExpectedAmount(Fmt.money(summe.dividendenErwartet))
                    else -> null
                },
                Modifier,
            )
        }
        // Entry point to upcoming dates: earnings and IPOs of all securities
        if (onTermine != null) {
            // Dates and references stand at the same page margin as the rest of the page (20 dp), not indented by the calendar's margin
            Column(Modifier.breakOutOfPadding(12.dp)) {
                IntermediateHeading(app.tryfolio.i18n.Verstaendnis081Texte.t("kal.termine"))
                NavRow(S.qzTitel) { onTermine("discover/earnings") }
                NavRow(S.ipos) { onTermine("discover/ipos") }
            }
        }
        CalendarLegend(aus) { art, an -> state.toggleCalendarKind(art, an) }
        // No more large space below the legend: the holdings follow below, and the start page itself leaves room at the end for the button Handeln
        Spacer(Modifier.height(8.dp))
    }

    // After the opened security, the day again
    val rueck = rememberReturnState()
    offen?.let { d ->
        val tag = gesamt.tage[d] ?: TradeCalendar.Tag(d, emptyList(), emptyList())
        val boersen = exchangeHolidayLines(d, gesamt.feiertagLaender)
        val rueckblick = d in gesamt.rueckblicke || TradeCalendar.isReviewPossible(d, gesamt.erster, heute)
        ReturnableSheet("kalendertag", rueck) { DaySheet(tag, hideBalances, state, rueckblick, boersen, onDismiss = { offen = null; rueck.forgetAll() }, onOpen = { rueck.leave(); onOpen(it) }, sofort = rueck.sofort) }
        SheetSnapshot(rueck, "kalendertag") { DayContent(tag, hideBalances, state, rueckblick, boersen, onOpen = {}) }
    }
}

@Composable
internal fun MonthButton(icon: androidx.compose.ui.graphics.vector.ImageVector, beschreibung: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = beschreibung },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.3f))
    }
}

@Composable
internal fun Summe(titel: String, wert: String, farbe: Color, zusatz: String?, modifier: Modifier, unten: (@Composable () -> Unit)? = null) {
    Column(modifier) {
        Text(titel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(wert.nonBreaking(), style = MaterialTheme.typography.titleSmall, color = farbe, modifier = Modifier.padding(top = 2.dp))
        if (zusatz != null) {
            // Two lines so that „erwartet, vor Steuern“ is not cut off in the narrow third column
            Beschriftung(zusatz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        unten?.invoke()
    }
}

// Winners and losers of the month in their colors; if space gets tight, the second entry moves to the next line as a whole
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlusMinus(plus: Int, minus: Int, signal: Signal) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(S.calWins(plus), style = MaterialTheme.typography.labelSmall, color = if (plus > 0) signal.up else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        Text(S.calLosses(minus), style = MaterialTheme.typography.labelSmall, color = if (minus > 0) signal.down else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

// Grid of a month: weeks from Monday to Sunday, days of the previous and following month pale.
@Composable
private fun MonthGrid(ym: YearMonth, gesamt: KalenderDaten, heute: LocalDate, signal: Signal, aus: Set<TradeCalendar.Art>, onTag: (LocalDate) -> Unit) {
    val erster = ym.atDay(1)
    val start = erster.minusDays((erster.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())
    val wochen = ((erster.dayOfWeek.value - 1) + ym.lengthOfMonth() + 6) / 7
    // Coloring relative to the month's largest day result
    val groesster = gesamt.tage.values.filter { YearMonth.from(it.datum) == ym && it.hatTrades }.maxOfOrNull { abs(it.realisiert) } ?: 0.0
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(wochen) { w ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(7) { i ->
                    val d = start.plusDays((w * 7 + i).toLong())
                    DayCell(
                        datum = d,
                        imMonat = YearMonth.from(d) == ym,
                        tag = gesamt.tage[d],
                        arten = TradeCalendar.marksOf(gesamt.tage[d], d in gesamt.rueckblicke, aus),
                        feiertag = TradeCalendar.Art.FEIERTAG !in aus && TradeCalendar.isHoliday(d, KalenderTermine.relevantExchanges(gesamt.feiertagLaender).toSet()),
                        boerse = TradeCalendar.Art.FEIERTAG !in aus && KalenderTermine.isNotable(d, gesamt.feiertagLaender),
                        antippbar = d in gesamt.rueckblicke || TradeCalendar.isReviewPossible(d, gesamt.erster, heute),
                        heute = heute,
                        groesster = groesster,
                        signal = signal,
                        modifier = Modifier.weight(1f),
                        onClick = onTag,
                    )
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    datum: LocalDate,
    imMonat: Boolean,
    tag: TradeCalendar.Tag?,
    arten: List<TradeCalendar.Art>,
    feiertag: Boolean,
    boerse: Boolean,
    antippbar: Boolean,
    heute: LocalDate,
    groesster: Double,
    signal: Signal,
    modifier: Modifier,
    onClick: (LocalDate) -> Unit,
) {
    val form = RoundedCornerShape(12.dp)
    val handel = imMonat && tag?.hatTrades == true
    val farbe = if (handel) signal.forChange(tag!!.realisiert).takeIf { abs(tag.realisiert) >= 0.005 } ?: MaterialTheme.colorScheme.onSurfaceVariant else null
    val staerke = if (handel) TradeCalendar.strengthOf(tag!!.realisiert, groesster) else 0f
    val istHeute = datum == heute
    val wochenende = datum.dayOfWeek == DayOfWeek.SATURDAY || datum.dayOfWeek == DayOfWeek.SUNDAY
    val zukunft = datum.isAfter(heute)
    val klickbar = imMonat && (tag != null || antippbar || boerse)
    val gezeigt = if (boerse) arten.take(2) else arten
    Box(
        modifier
            .height(58.dp)
            .clip(form)
            .then(
                when {
                    farbe != null -> Modifier
                        .background(farbe.copy(alpha = 0.08f + 0.22f * staerke))
                        .border(BorderStroke(1.dp, farbe.copy(alpha = 0.3f + 0.45f * staerke)), form)
                    istHeute && imMonat -> Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurface, form)
                    boerse && imMonat -> Modifier.background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f), form)
                    else -> Modifier
                },
            )
            .clickable(enabled = klickbar) { onClick(datum) }
            .alpha(if (!imMonat) 0.28f else if (feiertag) 0.6f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                datum.dayOfMonth.toString(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (istHeute || handel) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    farbe != null -> farbe
                    zukunft || wochenende -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            if (handel) {
                Text(
                    cellPercentText(tag!!.prozent), color = farbe ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                )
            }
        }
        if (imMonat) PriceLevelRow(gezeigt, tag, Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp), boerse)
    }
}

// Details of a day: number of closed trades, realized result in euros and percent, fees,
// taxes and what remains after them; below it the individual positions and the day's dividends.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaySheet(tag: TradeCalendar.Tag, hideBalances: Boolean, state: AppState, rueckblick: Boolean, boersen: List<String>, onDismiss: () -> Unit, onOpen: (String) -> Unit, sofort: Boolean = false) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        DayContent(tag, hideBalances, state, rueckblick, boersen, onOpen)
    }
}

@Composable
private fun DayContent(tag: TradeCalendar.Tag, hideBalances: Boolean, state: AppState, rueckblick: Boolean, boersen: List<String>, onOpen: (String) -> Unit) {
    val signal = LocalSignal.current
    fun moneyText(v: Double, mitVorzeichen: Boolean = false) = if (hideBalances) "•••• " + Fmt.symbol else if (mitVorzeichen) Fmt.signedMoney(v) else Fmt.money(v)
    run {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(dayTitle(tag.datum), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            // Exchanges that are closed or trade shortened on this day
            boersen.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp)) }
            if (tag.hatTrades) {
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 6.dp),
                ) {
                    KeyValueRow(S.calClosedTrades, tag.trades.size.toString())
                    KeyValueRow(S.calRealized, moneyText(tag.realisiert, true), valueColor = if (hideBalances) null else signal.forChange(tag.realisiert))
                    KeyValueRow(S.calDayResult, Fmt.signedPct(tag.prozent), valueColor = signal.forChange(tag.prozent))
                    if (tag.gebuehren > 0) KeyValueRow(S.calFees, moneyText(tag.gebuehren))
                    if (tag.steuern > 0.005) KeyValueRow(S.taxes, moneyText(tag.steuern))
                    KeyValueRow(S.calAfterCosts, moneyText(tag.realisiert - tag.gebuehren - tag.steuern, true))
                }
                SectionHeader(S.calPositions)
                tag.trades.forEachIndexed { zi, t ->
                    val tx = t.tx
                    val art = when (tx.type) {
                        TxType.KNOCKOUT -> S.knockOut
                        TxType.EXPIRY -> S.calTradeExpiry
                        TxType.BUY -> S.shTrade(false) + "  " + S.dvQtyAt(Fmt.qty(tx.qty), Fmt.exchangeRateText(tx.symbol, tx.price, tx.derivative != null, tx.ts))
                        else -> S.calTradeSell(Fmt.qty(tx.qty), Fmt.exchangeRateText(tx.symbol, tx.price, tx.derivative != null, tx.ts))
                    }
                    WithDivider(zi > 0) { TradeRow(state, tx.symbol, tx.title, art, moneyText(t.realisiert, true), Fmt.signedPct(t.prozent), signal.forChange(t.realisiert)) { if (!tx.symbol.startsWith(app.tryfolio.engine.TradeRepublicImport.OHNE_KURS)) onOpen(tx.symbol) } }
                }
            }
            // Sections in the order of the markers
            if (rueckblick) CalendarReview(tag.datum, state, onOpen)
            EarningsSection(tag, state, onOpen)
            if (tag.insider.isNotEmpty()) CalendarInsiderSection(tag, state, onOpen)
            CongressDaySection(tag, state, onOpen)
            ExpirySection(tag, state, onOpen)
            ExDivSection(tag, state, onOpen)
            if (tag.dividenden.isNotEmpty()) {
                SectionHeader(S.widgetDividenden)
                tag.dividenden.forEachIndexed { zi, d ->
                    val zeile = if (d.erwartet) S.calDivExpected else S.calDivReceived(Fmt.qty(d.stueck), Fmt.price(d.jeStueck))
                    WithDivider(zi > 0) {
                        TradeRow(
                            state, d.symbol, d.name, zeile, moneyText(d.netto, !d.erwartet),
                            null, if (d.erwartet) MaterialTheme.colorScheme.onSurfaceVariant else LocalSignal.current.warn,
                        ) { if (d.symbol.isNotBlank() && !d.symbol.startsWith(app.tryfolio.engine.TradeRepublicImport.OHNE_KURS)) onOpen(d.symbol) }
                    }
                }
            }
            RatingChangeSection(tag, state, onOpen)
            PurchaseSection(tag, state, hideBalances, onOpen)
            MacroSection(tag, onOpen)
            BondSection(tag, state, onOpen)
        }
    }
}

// Insider transactions of the day in held stocks, one row per transaction; from six on collapsed with „Alle n“.
@Composable
private fun CalendarInsiderSection(tag: TradeCalendar.Tag, state: AppState, onOpen: (String) -> Unit) {
    val geld = rememberInsiderMoney(state)
    var alle by remember(tag.datum) { mutableStateOf(false) }
    val liste = remember(tag) { tag.insider.sortedWith(compareByDescending<TradeCalendar.Insider> { it.wert }.thenBy { it.symbol }) }
    SectionHeader(KalenderTexte.t("insider"))
    (if (alle || liste.size <= 5) liste else liste.take(5)).forEachIndexed { zi, g ->
        val (betrag, orig) = if (g.wert > 0) geld.text(g.wert, g.waehrung) else "–" to null
        val rolle = g.rolle.ifBlank {
            when (g.quelle) { "US" -> S.usRole(g.rolleCode); "EU" -> S.euRole(g.rolleCode); else -> "" }
        }
        // If the person is already called „Nahestehende Person ...“, the role is not shown next to it again
        val nahe = g.person.startsWith(app.tryfolio.market.Nahestehend.displayOf(app.tryfolio.market.Nahestehend.PLATZHALTER)) &&
            (rolle == S.euRole("N") || rolle.equals("in enger Beziehung", ignoreCase = true))
        WithDivider(zi > 0) {
            InsiderZeile(
                name = abbreviatedName(g.symbol, g.name),
                angaben = listOf(g.person, listOf(KalenderTexte.t(if (g.kauf) "insider.kauf" else "insider.verkauf"), if (nahe) "" else rolle).filter { it.isNotBlank() }.joinToString("  ")),
                kauf = g.kauf, verkauf = !g.kauf, betrag = betrag, datum = "", zusatz = orig,
                onClick = { if (!g.symbol.startsWith(app.tryfolio.engine.TradeRepublicImport.OHNE_KURS)) onOpen(g.symbol) },
            )
        }
    }
    if (liste.size > 5) {
        Text(
            if (alle) S.less else S.bbAll(liste.size), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
            modifier = Modifier.textClick(20.dp) { alle = !alle }.padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

@Composable
internal fun TradeRow(state: AppState, symbol: String, name: String, unter: String, betrag: String, prozent: String?, farbe: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InstrumentLogo(state, symbol, name)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NameText(name, style = MaterialTheme.typography.titleSmall)
            DotSeparatedText(unter)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (betrag.isNotEmpty()) Text(betrag, style = MaterialTheme.typography.titleSmall, color = farbe, maxLines = 1)
            if (prozent != null) Text(prozent, style = MaterialTheme.typography.bodySmall, color = farbe, maxLines = 1)
        }
    }
}

// Daily review of a day in the day sheet: the stored one, for a past trading day otherwise created retroactively.
@Composable
private fun CalendarReview(datum: LocalDate, state: AppState, onOpen: (String) -> Unit) {
    val tag = datum.toEpochDay()
    var fertig by remember(tag) { mutableStateOf(false) }
    var rueckblick by remember(tag) { mutableStateOf<app.tryfolio.engine.Tagesrueckblick.Rueckblick?>(null) }
    // Remembered so that the article comes back with the day sheet after a page opened from it
    var nachricht by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = androidx.compose.runtime.saveable.listSaver<app.tryfolio.engine.Tagesrueckblick.Nachricht?, String>(
        save = { app.tryfolio.engine.Blattzustand.newsFields(it) }, restore = { app.tryfolio.engine.Blattzustand.newsFromFields(it) },
    )) { mutableStateOf<app.tryfolio.engine.Tagesrueckblick.Nachricht?>(null) }
    LaunchedEffect(tag) {
        rueckblick = runCatching { state.reviewForDay(tag) }.getOrNull()
        fertig = true
    }
    SectionHeader(S.rbTitel)
    val r = rueckblick
    when {
        r != null -> ReviewDayCard(r, onOpen) { nachricht = it }
        !fertig -> Text(S.calReviewLaedt, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        else -> Text(S.calReviewKeineKurse, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    }
    nachricht?.let { n -> ArticleSheet(state, reviewFeedEntry(state, n), onOpen = onOpen, onDismiss = { nachricht = null }) }
}

// Draws the content wider than the parent area by rand and shifts it left by rand: cancels a page margin of the parent area
private fun Modifier.breakOutOfPadding(rand: androidx.compose.ui.unit.Dp): Modifier = this.layout { measurable, constraints ->
    val extra = rand.roundToPx() * 2
    val breite = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val p = measurable.measure(constraints.copy(minWidth = breite, maxWidth = breite))
    layout(constraints.maxWidth, p.height) { p.place(-rand.roundToPx(), 0) }
}
