package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.Position
import app.tryfolio.data.TxType
import app.tryfolio.market.Symbols
import app.tryfolio.engine.Alarmarten
import app.tryfolio.engine.TradeCalendar
import app.tryfolio.engine.TradeCalendar.Art
import app.tryfolio.i18n.KalenderTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

// Further markers of the trading calendar (0.79): loading the data from the existing sources and caching,
// signs of the markers, tappable legend and the sections in the day sheet. The calculation is in TradeCalendar.

// Ex-days from the dividend plan: past ones per portfolio key (ms), expected ones with symbol, name and ex-day (ms).
internal class ExQuelle(val historie: Map<String, List<Long>>, val erwartet: List<Triple<String, String, Long>>)

// Additional markers of the held securities; everything in the background, the calendar is there immediately. If a source is missing
// or blocked, the marker is silently omitted.
@Composable
internal fun rememberCalendarExtras(state: AppState, account: Account, aktien: List<Position>, exQuelle: ExQuelle?): TradeCalendar.Zusatz {
    val zone = remember { ZoneId.systemDefault() }
    val gehalten = aktien.associate { it.symbol to (Symbols.find(it.symbol)?.name ?: it.name) }
    val schluessel = aktien.joinToString("|") { it.symbol }
    val kurse by state.quotes.collectAsState()
    val us = aktien.map { it.symbol }.filter { isUsStock(it, kurse[it]?.nativeCurrency) }

    var zahlen by remember { mutableStateOf<List<TradeCalendar.Zahlen>>(emptyList()) }
    LaunchedEffect(schluessel) { zahlen = runCatching { loadEarningsDates(state, gehalten) }.getOrDefault(emptyList()) }

    var kongress by remember { mutableStateOf<List<TradeCalendar.Kongress>>(emptyList()) }
    LaunchedEffect(schluessel) {
        kongress = if (us.isEmpty()) emptyList()
        else runCatching { TradeCalendar.congressOf(state.tradesOfCongress(), gehalten.filterKeys { it in us }) }.getOrDefault(emptyList())
    }

    var stufungen by remember { mutableStateOf<List<TradeCalendar.Stufung>>(emptyList()) }
    LaunchedEffect(schluessel) { stufungen = runCatching { loadAnalystDates(state, gehalten.filterKeys { it in us }, zone) }.getOrDefault(emptyList()) }

    val buchungen = account.transactions
    val anleihen = remember(account.positions, account.watchlist) {
        TradeCalendar.bondSeries(
            account.positions.map { it.key }.filter { Symbols.isBondSymbol(it) }, account.watchlist.filter { Symbols.isBondSymbol(it) },
            LocalDate.now(zone),
        )
    }
    val kaeufe = remember(buchungen) { buchungen.filter { TradeCalendar.isPurchase(it) } }
    val verfaelle = remember(account.positions) { TradeCalendar.expiryDates(account.positions, zone) }
    val exDiv = remember(buchungen, exQuelle) {
        exQuelle?.let { q ->
            TradeCalendar.exDividendDays(buchungen.filter { it.type == TxType.DIVIDEND }.map { TradeCalendar.dividendOf(it) }, q.historie, q.erwartet)
        }.orEmpty()
    }
    return remember(zahlen, kongress, stufungen, kaeufe, verfaelle, exDiv, anleihen) {
        TradeCalendar.Zusatz(zahlen = zahlen, exDiv = exDiv, kongress = kongress, stufungen = stufungen, verfaelle = verfaelle, kaeufe = kaeufe, anleihen = anleihen)
    }
}

// Earnings dates: earlier results per security (Nasdaq, cached), the coming 21 days from the earnings calendar
// (cached per day), beyond that and for all other securities the date from the price fetch. Without Nasdaq (pause after
// errors) the dates from the price fetch remain.
private suspend fun loadEarningsDates(state: AppState, gehalten: Map<String, String>): List<TradeCalendar.Zahlen> = withContext(Dispatchers.Default) {
    if (gehalten.isEmpty()) return@withContext emptyList()
    val heute = LocalDate.now(ZoneId.of("America/New_York"))
    val ueber = HashMap<String, List<NasdaqKalender.Ueberraschung>>()
    for (s in gehalten.keys) {
        if (state.isNasdaqPaused()) break
        rethrowCancellation { state.nasdaqSurprise(s) }.getOrNull()?.let { ueber[s] = it }
    }
    val termine = ArrayList<Quartalszahlen.Termin>()
    if (!state.isNasdaqPaused()) {
        rethrowCancellation { state.quarterlyDates((0L..20L).map { heute.plusDays(it) }) }.getOrNull()
            ?.values?.forEach { l -> l?.let { termine += it.filter { t -> t.symbol in gehalten } } }
    }
    val bekannt = termine.map { it.symbol }.toSet()
    termine += rethrowCancellation { state.ownEarningsDates((0L..180L).map { heute.plusDays(it) }, bekannt) }.getOrNull().orEmpty()
    TradeCalendar.numbersIn(termine, ueber, gehalten)
}

// Analyst ratings per US security from the cache of the ratings page, otherwise fetched one after another with a pause; after
// two errors in a row it stops.
private suspend fun loadAnalystDates(state: AppState, gehalten: Map<String, String>, zone: ZoneId): List<TradeCalendar.Stufung> = withContext(Dispatchers.Default) {
    val aus = ArrayList<TradeCalendar.Stufung>()
    var fehler = 0
    for ((s, name) in gehalten) {
        val alt = StufenUrteile.karte[s]
        var urteile = alt?.takeIf { System.currentTimeMillis() - it.first < StufenUrteile.FRIST_MS }?.second
        if (urteile == null) {
            if (fehler >= 2) continue
            delay(StufenUrteile.PAUSE_MS)
            val neu = rethrowCancellation { state.market.analystSituation(s)?.urteile }.getOrNull()
            if (neu != null) { StufenUrteile.karte[s] = System.currentTimeMillis() to neu; fehler = 0 } else fehler++
            urteile = neu ?: alt?.second
        }
        if (urteile != null) aus += TradeCalendar.recentRatingChanges(s, name, urteile, zone)
    }
    aus
}

// Exchange countries of the held securities for the holidays.
internal fun holidayCountries(symbole: List<String>): Set<String> = symbole.map { Alarmarten.countryOf(it) }.filter { it.isNotEmpty() }.toSet()

// ------------------------------------------------------------ Signs

private val KONGRESS_FARBE = Color(0xFF9F57E8)
private val ANALYSTEN_FARBE = Color(0xFF0E8A8A)
private val VERFALL_FARBE = Color(0xFFDB7432)
private val KAUF_FARBE = Color(0xFF5B7CF0)
private val MAKRO_FARBE = Color(0xFF7F8BA0)

// Sign of a kind: dot (review, dividend received), ring (dividend expected), square (results), diamond (expiry),
// bar (ex-dividend), plus (purchase), frame (macro), triangles for insiders, Congress and analysts (up green or in
// own colour, down red or in own colour). hoch and runter say which directions occur.
@Composable
internal fun MarkerGlyph(art: Art, hoch: Boolean = false, runter: Boolean = false, groesse: Dp = 5.dp) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    when (art) {
        Art.RUECKBLICK -> Canvas(Modifier.size(groesse)) { drawCircle(signal.link) }
        Art.DIV_ERHALTEN -> Canvas(Modifier.size(groesse)) { drawCircle(signal.warn) }
        Art.DIV_ERWARTET -> Canvas(Modifier.size(groesse)) { drawCircle(signal.warn, radius = size.minDimension / 2f - 0.6.dp.toPx(), style = Stroke(1.2.dp.toPx())) }
        Art.ZAHLEN -> Canvas(Modifier.size(groesse)) { drawRoundRect(Kategorie.blau, cornerRadius = CornerRadius(size.width * 0.2f)) }
        Art.VERFALL -> Canvas(Modifier.size(groesse)) {
            val m = size.width / 2f
            drawPath(Path().apply { moveTo(m, 0f); lineTo(size.width, m); lineTo(m, size.height); lineTo(0f, m); close() }, VERFALL_FARBE)
        }
        Art.EXDIV -> Canvas(Modifier.size(groesse * 1.5f, groesse * 0.6f)) { drawRoundRect(signal.warn, cornerRadius = CornerRadius(size.height / 2f)) }
        Art.KAUF -> Canvas(Modifier.size(groesse)) {
            val d = size.width * 0.34f
            drawRoundRect(KAUF_FARBE, Offset(0f, (size.height - d) / 2f), Size(size.width, d), CornerRadius(d / 3f))
            drawRoundRect(KAUF_FARBE, Offset((size.width - d) / 2f, 0f), Size(d, size.height), CornerRadius(d / 3f))
        }
        Art.MAKRO -> Canvas(Modifier.size(groesse)) {
            val w = 1.2.dp.toPx()
            drawRoundRect(MAKRO_FARBE, Offset(w / 2f, w / 2f), Size(size.width - w, size.height - w), CornerRadius(size.width * 0.2f), Stroke(w))
        }
        // Two lines like a coupon, in the colour from the category sequence
        Art.ANLEIHE -> Canvas(Modifier.size(groesse)) {
            val h = size.height * 0.34f
            drawRoundRect(Kategorie.colorFor(4), Offset(0f, 0f), Size(size.width, h), CornerRadius(h / 2f))
            drawRoundRect(Kategorie.colorFor(4), Offset(0f, size.height - h), Size(size.width, h), CornerRadius(h / 2f))
        }
        // A single coupon: one line in the same colour
        Art.KUPON -> Canvas(Modifier.size(groesse)) {
            val h = size.height * 0.34f
            drawRoundRect(Kategorie.colorFor(4), Offset(0f, (size.height - h) / 2f), Size(size.width, h), CornerRadius(h / 2f))
        }
        Art.INSIDER, Art.KONGRESS, Art.ANALYSTEN -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            val b = groesse + 1.dp
            if (hoch) DirectionTriangle(1.0, width = b, color = if (art == Art.INSIDER) signal.up else if (art == Art.KONGRESS) KONGRESS_FARBE else ANALYSTEN_FARBE)
            if (runter) DirectionTriangle(-1.0, width = b, color = if (art == Art.INSIDER) signal.down else if (art == Art.KONGRESS) KONGRESS_FARBE else ANALYSTEN_FARBE)
        }
        Art.FEIERTAG -> Box(
            Modifier.size(groesse * 2f, groesse * 1.6f).clip(RoundedCornerShape(3.dp))
                .background(grau.copy(alpha = 0.18f)).border(1.dp, grau.copy(alpha = 0.35f), RoundedCornerShape(3.dp)),
        )
    }
}

// Row of markers below a tile's number: at most three, in order of importance.
@Composable
internal fun PriceLevelRow(arten: List<Art>, tag: TradeCalendar.Tag?, modifier: Modifier = Modifier, boerse: Boolean = false) {
    if (arten.isEmpty() && !boerse) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (boerse) MarkerGlyph(Art.FEIERTAG, groesse = 7.dp)
        arten.forEach { a ->
            val (hoch, runter) = tag?.directionOf(a) ?: (false to false)
            MarkerGlyph(a, hoch, runter, 7.dp)
        }
    }
}

// ------------------------------------------------------------ Legend

internal fun legendText(art: Art): String = when (art) {
    Art.RUECKBLICK -> S.calLegendReview
    Art.ZAHLEN -> KalenderTexte.t("zahlen")
    Art.INSIDER -> KalenderTexte.t("insider")
    Art.KONGRESS -> KalenderTexte.t("kongress")
    Art.VERFALL -> KalenderTexte.t("verfall")
    Art.EXDIV -> KalenderTexte.t("exdiv")
    Art.DIV_ERHALTEN -> S.calLegendReceived
    Art.DIV_ERWARTET -> S.calLegendExpected
    Art.ANALYSTEN -> KalenderTexte.t("analysten")
    Art.KAUF -> KalenderTexte.t("kauf")
    Art.MAKRO -> KalenderTexte.t("makro.legende")
    Art.ANLEIHE -> KalenderTexte.t("anleihe.legende")
    Art.KUPON -> KalenderTexte.t("kupon.legende")
    Art.FEIERTAG -> KalenderTexte.t("feiertag")
}

// Legend in two columns of equal width, all signs exactly below one another. Each entry hides and shows its kind in the calendar
// (hidden: muted). An entry wraps at word boundaries at most.
@Composable
internal fun CalendarLegend(aus: Set<Art>, onSchalten: (Art, Boolean) -> Unit) {
    // With a large system font one column, so no entry breaks in the middle of a word
    AdaptiveGrid(2, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), abstandX = 12.dp) {
        Art.entries.forEach { art ->
            val an = art !in aus
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Switch) { onSchalten(art, !an) }
                    .padding(vertical = 7.dp).alpha(if (an) 1f else 0.4f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(22.dp), contentAlignment = Alignment.CenterStart) { MarkerGlyph(art, hoch = true, runter = true, groesse = 8.dp) }
                Text(legendText(art), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

// ------------------------------------------------------------ Sections in the day sheet

private const val KURZ_BIS = 5

private fun isOpenSecurity(symbol: String): Boolean = symbol.isNotBlank() && !symbol.startsWith(app.tryfolio.engine.TradeRepublicImport.OHNE_KURS)

// Section with a title; from six rows on collapsed with „Alle n“ (all n).
@Composable
private fun <T> ShortSection(titel: String, daten: List<T>, schluessel: Any, zeile: @Composable (T) -> Unit) {
    if (daten.isEmpty()) return
    var alle by remember(schluessel) { mutableStateOf(false) }
    SectionHeader(titel)
    (if (alle || daten.size <= KURZ_BIS) daten else daten.take(KURZ_BIS)).forEachIndexed { i, d -> WithDivider(i > 0) { zeile(d) } }
    if (daten.size > KURZ_BIS) {
        Text(
            if (alle) S.less else S.bbAll(daten.size), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
            modifier = Modifier.textClick(20.dp) { alle = !alle }.padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

@Composable
internal fun EarningsSection(tag: TradeCalendar.Tag, state: AppState, onOpen: (String) -> Unit) {
    ShortSection(KalenderTexte.t("zahlen"), tag.zusatz.zahlen, tag.datum) { z ->
        val erw = z.epsErwartet?.let { Fmt.price(it, "$") }
        val unter = when {
            z.eps != null -> if (erw != null) KalenderTexte.t("zahlen.ergebnis", erw) else KalenderTexte.t("zahlen.ergebnis.ohne")
            z.geschaetzt -> if (erw != null) KalenderTexte.t("zahlen.geschaetzt.erwartung", erw) else KalenderTexte.t("zahlen.geschaetzt")
            else -> if (erw != null) KalenderTexte.t("zahlen.erwartet", erw) else KalenderTexte.t("zahlen.erwartet.ohne")
        }
        val signal = LocalSignal.current
        TradeRow(
            state, z.symbol, abbreviatedName(z.symbol, z.name), unter, z.eps?.let { Fmt.price(it, "$") }.orEmpty(),
            z.abweichung?.takeIf { z.eps == null || z.epsErwartet == null || app.tryfolio.engine.Gewinnueberraschung.isPercentMeaningful(z.eps, z.epsErwartet) }?.let { Fmt.signedPct(it, 1) }, if (z.abweichung != null) signal.forChange(z.abweichung) else MaterialTheme.colorScheme.onSurface,
        ) { if (isOpenSecurity(z.symbol)) onOpen(z.symbol) }
    }
}

@Composable
internal fun CongressDaySection(tag: TradeCalendar.Tag, state: AppState, onOpen: (String) -> Unit) {
    val geld = rememberInsiderMoney(state)
    ShortSection(KalenderTexte.t("kongress"), tag.zusatz.kongress.sortedByDescending { it.betrag }, tag.datum) { g ->
        InsiderZeile(
            name = abbreviatedName(g.symbol, g.name),
            angaben = listOf(g.person, KalenderTexte.t(if (g.kauf) "insider.kauf" else "insider.verkauf") + "  " + KalenderTexte.t(if (g.haus) "kongress.haus" else "kongress.senat")),
            kauf = g.kauf, verkauf = !g.kauf, betrag = if (g.betrag > 0) geld.text(g.betrag, "USD").first else "–", datum = "",
            onClick = { if (isOpenSecurity(g.symbol)) onOpen(g.symbol) },
        )
    }
}

@Composable
internal fun ExpirySection(tag: TradeCalendar.Tag, state: AppState, onOpen: (String) -> Unit) {
    ShortSection(KalenderTexte.t("verfall"), tag.zusatz.verfaelle, tag.datum) { v ->
        TradeRow(
            state, v.basis, v.produkt,
            if (v.verkauft) KalenderTexte.t("verfall.verkauft") else KalenderTexte.t("verfall"),
            S.usShares(Fmt.qty(v.stueck)), null, MaterialTheme.colorScheme.onSurface,
        ) { onOpen(if (v.kennung.isNotBlank()) DERIVAT_ROUTE + v.kennung else v.basis) }
    }
}

@Composable
internal fun ExDivSection(tag: TradeCalendar.Tag, state: AppState, onOpen: (String) -> Unit) {
    ShortSection(KalenderTexte.t("exdiv"), tag.zusatz.exDiv, tag.datum) { e ->
        TradeRow(
            state, e.symbol, abbreviatedName(e.symbol, e.name), KalenderTexte.t(if (e.erwartet) "exdiv.erwartet" else "exdiv.erhalten"), "", null,
            MaterialTheme.colorScheme.onSurface,
        ) { if (isOpenSecurity(e.symbol)) onOpen(e.symbol) }
    }
}

@Composable
internal fun RatingChangeSection(tag: TradeCalendar.Tag, state: AppState, onOpen: (String) -> Unit) {
    ShortSection(KalenderTexte.t("analysten"), tag.zusatz.stufungen, tag.datum) { s ->
        InsiderZeile(
            name = abbreviatedName(s.symbol, s.name),
            angaben = listOf(KalenderTexte.t(if (s.hoch) "analysten.hoch" else "analysten.runter") + "  " + s.haus),
            kauf = s.hoch, verkauf = !s.hoch, betrag = app.tryfolio.engine.Analystenbilanz.levelOf(s.nach)?.let { n -> S.anLevel(n) } ?: s.nach.ifBlank { "–" }, datum = "",
            onClick = { if (isOpenSecurity(s.symbol)) onOpen(s.symbol) },
        )
    }
}

@Composable
internal fun PurchaseSection(tag: TradeCalendar.Tag, state: AppState, hideBalances: Boolean, onOpen: (String) -> Unit) {
    ShortSection(KalenderTexte.t("kauf"), tag.zusatz.kaeufe, tag.datum) { tx ->
        val art = KalenderTexte.t(if (tx.via == "PLAN") "sparplan.stueck" else "kauf.stueck", Fmt.qty(tx.qty), Fmt.exchangeRateText(tx.symbol, tx.price, tx.derivative != null, tx.ts))
        TradeRow(
            state, tx.symbol, tx.title, art, if (hideBalances) "•••• " + Fmt.symbol else Fmt.moneyAtTradeDay(tx.qty * tx.price, tx.ts), null,
            MaterialTheme.colorScheme.onSurface,
        ) { if (isOpenSecurity(tx.symbol)) onOpen(tx.symbol) }
    }
}

@Composable
internal fun BondSection(tag: TradeCalendar.Tag, state: AppState, onOpen: (String) -> Unit) {
    val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
    ShortSection(KalenderTexte.t("anleihe"), tag.zusatz.anleihen, tag.datum) { t ->
        val name = app.tryfolio.engine.Anleihen.displayNameOf(t.symbol, deutsch) ?: t.symbol
        val unter = KalenderTexte.t(
            if (t.art == TradeCalendar.AnleiheArt.FAELLIG) (if (t.gehalten) "anleihe.faellig.depot" else "anleihe.faellig.watch")
            else (if (t.gehalten) "anleihe.kupon.depot" else "anleihe.kupon.watch"),
        )
        TradeRow(state, t.symbol, name, unter, "", null, MaterialTheme.colorScheme.onSurface) { onOpen(t.symbol) }
    }
}

@Composable
internal fun MacroSection(tag: TradeCalendar.Tag, onOpen: (String) -> Unit) {
    ShortSection(KalenderTexte.t("makro"), tag.zusatz.makro, tag.datum) { m ->
        Box(Modifier.fillMaxWidth().clickable { onOpen(SEITEN_PRAEFIX + "discover/economy") }) { EconomyRow(m.termin) }
    }
    // Exchange live blog (0.89) only on the day of a rate decision by the Fed or ECB
    if (isRateDecisionToday(tag.zusatz.makro, tag.datum, LocalDate.now(ZoneId.of("America/New_York")))) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { LiveblogRow("boerse-kalender") }
    }
}

// Rate decision by Fed or ECB on this day, and the day is today (New York time as in the calendar)
internal fun isRateDecisionToday(makro: List<TradeCalendar.Makro>, datum: LocalDate, heute: LocalDate): Boolean =
    datum == heute && makro.any { it.art == TradeCalendar.MakroArt.FED || it.art == TradeCalendar.MakroArt.EZB }
