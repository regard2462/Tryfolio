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
import app.tryfolio.market.ohneAbbruch
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

// Termine des naechsten Handelstags, die im Reiter Ausblick ohne Aufklappen stehen
private const val WIRTSCHAFT_VORSCHAU = 6
// Hoehe der Zeile "Alle (n)" unter den Wirtschaftsterminen, im Platzhalter mit reserviert
private const val WIRTSCHAFT_PFEIL_HOEHE = 48

// Dividendentermine, Aktiensplits und Wirtschaftstermine aus den Kalendern der Nasdaq (5.95): die Wochen als
// wischbare Reiter, je Handelstag die Termine. Bei den Dividenden zuerst nur bekannte Werte (Depot, Merkliste und
// Verzeichnis der App), auf Wunsch alle. Dazu der Abschnitt Wirtschaftstermine fuer den Reiter Ausblick und der
// Abschnitt Ex-Tage fuer den Reiter Bewegungen.

// Ex-Tage der Woche: Vorwoche bis in zwei Wochen, je Handelstag die Dividenden und darunter die am selben Tag
// wirksamen Splits. Rechts der Betrag je Aktie, darunter die Summe eines Jahres laut Quelle.
@Composable
fun DividendenPage(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    // Wahl Bekannte oder Alle bleibt gespeichert und gilt auch fuer die Vorschau im Reiter Bewegungen (0.68)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val alle = settings.dividendenAlle
    // Heute in New York; wechselt um Mitternacht dort, auch wenn die Seite offen bleibt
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
    val wochen = remember(heute) { versaetze.map { Quartalszahlen.woche(heute, it) } }
    val pager = rememberPagerState(initialPage = versaetze.indexOf(0)) { versaetze.size }
    val listen = remember { versaetze.map { LazyListState() } }
    // Geladene Wochen bleiben, auch wenn der Pager eine Seite ausser Sicht verwirft; die Splits je Seite einmal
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
        val wm = rememberReiterWidgetMenue(state) { app.tryfolio.data.WidgetVorgabe.termine(app.tryfolio.data.WidgetVorgabe.TERMIN_DIVIDENDEN) }
        MitlaufendeReiter(
            anzahl = wochen.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.menue(i) },
            titel = { i -> wochenText(wochen[i]) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mausWischen(pager)) { seite ->
            DividendenWoche(state, wochen[seite], heute, alle, { v -> scope.launch { state.settings.update { it.copy(dividendenAlle = v) } } }, eigeneSymbole, geladen[seite], listen[seite], onOpen, oeffnen)
        }
    }
}

// Eine Woche: Einleitung, Wahl Bekannte oder Alle, dann die Handelstage mit Ex-Tagen und Splits.
@Composable
private fun DividendenWoche(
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
    // Die Termine kommen von Nasdaq (Zustimmungspflicht): ohne Zustimmung Hinweis mit Schalter, nach der Zustimmung laedt die Woche neu
    val nasdaqAus = rememberNasdaqAus()
    LaunchedEffect(tage, nasdaqAus) {
        if (nasdaqAus) { geladen.value = null; return@LaunchedEffect }
        if (geladen.value != null) return@LaunchedEffect
        val d = ohneAbbruch { state.nasdaqDividenden(tage) }.getOrElse { tage.associateWith { null } }
        val s = ohneAbbruch { state.nasdaqSplits() }.getOrNull()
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
                Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChipPill(S.qzBekannte, selected = !alle, dropdown = false) { alleSetzen(false) }
                FilterChipPill(S.qzAlle, selected = alle, dropdown = false) { alleSetzen(true) }
            }
        }
        val d = daten
        if (nasdaqAus && (d == null || d.values.all { it == null })) item(key = "nasdaq-aus") { NasdaqKalenderHinweis(oeffnen) }
        if (d == null) {
            if (!nasdaqAus) item(key = "lade", contentType = "kalender-platz") { KalenderPlatzhalter(zeilen = 5) }
        } else {
            // auch wenn alle Dividendentage fehlen, folgen darunter noch die Tage mit Splits
            if (d.values.all { it == null } && !nasdaqAus) item(key = "fehlt") { EmptyHint(S.nkNichtVerfuegbar) }
            // Splits je Ausfuehrungstag; am Wochenende wirksame zaehlen zum folgenden Montag
            val splitsJeTag = mutableMapOf<LocalDate, MutableList<NasdaqKalender.Split>>()
            for (s in splits.orEmpty()) {
                var st = LocalDate.ofEpochDay(s.tag)
                if (st.dayOfWeek == DayOfWeek.SATURDAY) st = st.plusDays(2)
                if (st.dayOfWeek == DayOfWeek.SUNDAY) st = st.plusDays(1)
                splitsJeTag.getOrPut(st) { mutableListOf() }.add(s)
            }
            val alleFehlen = d.values.all { it == null }
            for (t in tage.filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }) {
                // ohne alle Dividendendaten nur die Tage mit Splits
                if (alleFehlen && splitsJeTag[t].isNullOrEmpty()) continue
                val gesamt = jeTag[t].orEmpty()
                val zeigen = if (alle) NasdaqKalender.dividendenOrdnen(gesamt) else NasdaqKalender.dividendenBekannte(gesamt)
                val fehlt = d[t] == null
                item(key = "tag-$t") { TagKopf(t, t == heute, zeigen.size, gesamt.size, fehlt) }
                if (zeigen.isEmpty() && !fehlt) item(key = "leer-$t") {
                    Text(
                        if (gesamt.isEmpty()) S.nkDivKeine else S.nkDivKeineBekannten(gesamt.size),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                itemsIndexed(zeigen, key = { _, it -> "d-$t-" + it.symbol + "-" + it.exTag }, contentType = { _, _ -> "dividende" }) { zi, e ->
                    MitTrenner(zi > 0) { DividendenZeile(e, state) { onOpen(e.symbol) } }
                }
                // Am selben Tag wirksame Splits, unabhaengig von der Wahl oben und von den Dividendendaten
                val tagSplits = splitsJeTag[t].orEmpty()
                if (tagSplits.isNotEmpty()) {
                    item(key = "splits-$t") {
                        Text(
                            S.nkSplits, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 2.dp),
                        )
                    }
                    itemsIndexed(tagSplits, key = { _, it -> "s-$t-" + it.symbol + "-" + it.tag }, contentType = { _, _ -> "split" }) { zi, s ->
                        MitTrenner(zi > 0) { SplitZeile(s, s.symbol in eigeneSymbole) { onOpen(s.symbol) } }
                    }
                }
            }
        }
        item(key = "hinweis") { HinweisInfo(S.nkDivHinweis) }
        item(key = "ende") { Spacer(Modifier.height(40.dp)) }
    }
}

// Eine Dividende: Name aus dem eigenen Verzeichnis, sonst von der Quelle; darunter Kuerzel, Zahltag und Depot-Hinweis.
// Rechts der Betrag je Aktie, darunter die Summe eines Jahres laut Quelle.
@Composable
internal fun DividendenZeile(d: NasdaqKalender.Dividende, state: AppState? = null, onClick: () -> Unit) {
    // Erhoehung gegen die letzte Zahlung (0.76), aus der Historie des Werts; nur fuer US-Werte mit Betrag
    var erhoeht by remember(d.symbol, d.exTag) { mutableStateOf<Double?>(null) }
    LaunchedEffect(d.symbol, d.exTag, d.betrag) {
        val b = d.betrag
        if (state == null || b == null || '.' in d.symbol) return@LaunchedEffect
        val historie = ohneAbbruch { state.dividendsFor(d.symbol) }.getOrNull().orEmpty()
        // Die Historie steht in Euro, der Betrag der Quelle in Dollar: ohne Umrechnung erschien bei allen der Kurs des Dollars als Erhoehung (9,9 %)
        val usdJeEuro = Fmt.usdJeEuro
        if (usdJeEuro <= 0.0) return@LaunchedEffect
        erhoeht = app.tryfolio.engine.DividendenUeberblick.erhoehung(b / usdJeEuro, d.exTag * 86_400_000L, historie)
    }
    val erhoehung = erhoeht
    AssetRow(
        symbol = d.symbol,
        name = Symbols.find(d.symbol)?.name ?: d.name,
        subtitle = listOfNotNull(
            d.symbol,
            d.zahltag?.let { S.nkZahltag(Fmt.dayMonthNum(mittag(LocalDate.ofEpochDay(it)))) },
            erhoehung?.let { S.nkErhoeht(Fmt.pct(it, 1)) },
            if (d.eigen) S.qzEigen else null,
        ).joinToString(PUNKT),
        subtitleColor = if (erhoehung != null) LocalSignal.current.up else null,
        rightPlain = d.betrag?.let { Fmt.mitSymbol(Fmt.num(it, if (it < 0.10) 4 else 2), "$") },
        rightCaption = d.jeJahr?.let { S.nkJeJahr(Fmt.mitSymbol(Fmt.num(it, 2), "$")) },
        onClick = onClick,
    )
}

// Ein Split: rechts das Verhaeltnis, darunter in Worten, wie viele alte Aktien in wie viele neue uebergehen.
@Composable
internal fun SplitZeile(s: NasdaqKalender.Split, eigen: Boolean, onClick: () -> Unit) {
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

// Wirtschaftstermine der Woche: Vorwoche bis naechste Woche, je Tag Montag bis Freitag. Zuerst nur wichtige Laender,
// auf Wunsch alle. Rechts der gemeldete Wert, darunter die Erwartung der Fachleute.
@Composable
fun WirtschaftPage(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit = {}) {
    var wichtige by rememberSaveable { mutableStateOf(true) }
    // Heute in New York; wechselt um Mitternacht dort, auch wenn die Seite offen bleibt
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
    val wochen = remember(heute) { versaetze.map { Quartalszahlen.woche(heute, it) } }
    val pager = rememberPagerState(initialPage = versaetze.indexOf(0)) { versaetze.size }
    val listen = remember { versaetze.map { LazyListState() } }
    // Geladene Wochen bleiben, auch wenn der Pager eine Seite ausser Sicht verwirft
    val geladen = remember(wochen) { wochen.map { mutableStateOf<Map<LocalDate, List<NasdaqKalender.Wirtschaftstermin>?>?>(null) } }
    val scope = rememberCoroutineScope()
    val dismiss = rememberSwipeDownDismiss(onBack)

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.nkWiTitel, null, onBack)
        val wm = rememberReiterWidgetMenue(state) { app.tryfolio.data.WidgetVorgabe.termine(app.tryfolio.data.WidgetVorgabe.TERMIN_WIRTSCHAFT) }
        MitlaufendeReiter(
            anzahl = wochen.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.menue(i) },
            titel = { i -> wochenText(wochen[i]) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mausWischen(pager)) { seite ->
            WirtschaftWoche(state, wochen[seite], heute, wichtige, { wichtige = it }, geladen[seite], listen[seite], oeffnen)
        }
    }
}

// Eine Woche: Einleitung, Wahl Wichtige Laender oder Alle, dann die Tage Montag bis Freitag.
@Composable
private fun WirtschaftWoche(
    state: AppState,
    tage: List<LocalDate>,
    heute: LocalDate,
    wichtige: Boolean,
    wichtigeSetzen: (Boolean) -> Unit,
    geladen: MutableState<Map<LocalDate, List<NasdaqKalender.Wirtschaftstermin>?>?>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
) {
    // Die Termine kommen von Nasdaq (Zustimmungspflicht): ohne Zustimmung Hinweis mit Schalter, nach der Zustimmung laedt die Woche neu
    val nasdaqAus = rememberNasdaqAus()
    LaunchedEffect(tage, nasdaqAus) {
        if (nasdaqAus) { geladen.value = null; return@LaunchedEffect }
        if (geladen.value != null) return@LaunchedEffect
        val d = ohneAbbruch { state.nasdaqWirtschaft(tage) }.getOrElse { tage.associateWith { null } }
        currentCoroutineContext().ensureActive()
        geladen.value = d
    }
    val daten = geladen.value

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "auswahl") {
            Row(
                Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChipPill(S.nkWichtige, selected = wichtige, dropdown = false) { wichtigeSetzen(true) }
                FilterChipPill(S.qzAlle, selected = !wichtige, dropdown = false) { wichtigeSetzen(false) }
            }
        }
        val d = daten
        when {
            nasdaqAus -> item(key = "nasdaq-aus") { NasdaqKalenderHinweis(oeffnen) }
            d == null -> item(key = "lade", contentType = "kalender-platz") { KalenderPlatzhalter(zeilen = WIRTSCHAFT_VORSCHAU, zeilenHoehe = KalenderZustand.WIRTSCHAFT_HOEHE, mitLogo = false) }
            d.values.all { it == null } -> item(key = "fehlt") { EmptyHint(S.nkNichtVerfuegbar) }
            else -> for (t in tage.filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }) {
                val gesamt = d[t].orEmpty()
                val zeigen0 = if (wichtige) NasdaqKalender.wirtschaftWichtige(gesamt) else gesamt
                // Termine des eigenen Landes zuerst, dann nach Uhrzeit (sortedBy ist stabil)
                val eigen = Regionen.LAENDER.firstOrNull { it.code == Regionen.aktuell }?.en
                val zeigen = if (eigen != null) zeigen0.sortedBy { if (it.land == eigen) 0 else 1 } else zeigen0
                val fehlt = d[t] == null
                item(key = "tag-$t") { TagKopf(t, t == heute, zeigen.size, gesamt.size, fehlt) }
                if (zeigen.isEmpty() && !fehlt) item(key = "leer-$t") {
                    Text(
                        S.qzKeine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                // Index im Schluessel: gleicher Name und gleiche Uhrzeit mit verschiedenen Werten kommen vor
                // Gleichnamige Preiskennzahlen: Monat und Vorjahr unterscheiden (877)
                val perioden = Runde8aLogik.periodenZusatz(zeigen.map { it.name }, zeigen.map { it.land }, zeigen.map { it.minute }, zeigen.map { Runde8aLogik.zahlAusText(it.erwartet ?: it.vorher ?: it.ist) })
                itemsIndexed(zeigen, key = { i, _ -> "w-$t-$i" }, contentType = { _, _ -> "termin" }) { zi, e ->
                    MitTrenner(zi > 0) { WirtschaftZeile(e, perioden.getOrNull(zi)?.let { p -> app.tryfolio.i18n.Runde8aTexte.t(if (p == "MONAT") "wt.monat" else "wt.jahr") }) }
                }
            }
        }
        item(key = "hinweis") { HinweisInfo(S.nkWiHinweis) }
        item(key = "ende") { Spacer(Modifier.height(40.dp)) }
    }
}

// Ein Wirtschaftstermin, eigene Zeile ohne Klick (AssetRow verlangte einen): Name wie bei der Quelle, darunter Uhrzeit,
// Land und Vorwert. Rechts der gemeldete Wert, darunter die Erwartung der Fachleute.
@Composable
internal fun WirtschaftZeile(t: NasdaqKalender.Wirtschaftstermin, periode: String? = null) {
    val deutsch = I18n.lang == Lang.DE
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(if (deutsch) app.tryfolio.engine.WirtschaftNamen.deutsch(t.name) else t.name, style = MaterialTheme.typography.titleSmall)
            PunktText(
                listOfNotNull(
                    NasdaqKalender.zeitpunkt(t)?.let(Fmt::time) ?: S.nkGanztags,
                    nkLandName(t.land),
                    periode,
                    t.vorher?.let { S.nkVorher(NasdaqKalender.wertText(it, deutsch)) },
                ).joinToString(PUNKT),
            )
            WirkungBedeutung(t)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            t.ist?.let { ist ->
                Text(NasdaqKalender.wertText(ist, deutsch), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            t.erwartet?.let { erwartet ->
                Text(
                    S.qzErwartet(NasdaqKalender.wertText(erwartet, deutsch)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
                )
            }
            // Abweichung des gemeldeten Werts von der Erwartung, ohne Wertung
            app.tryfolio.engine.Abweichung.diff(t.ist, t.erwartet)?.let { d ->
                val z = if (d.zusatz.length <= 2) d.zusatz else ""
                val text = (if (d.betrag > 0) "+" else if (d.betrag < 0) "−" else "") + Fmt.num(kotlin.math.abs(d.betrag), d.nachkommastellen) + (if (z == "%" && deutsch) " %" else z)
                Text(
                    S.vbAbweichung(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

// Landesname in der Sprache der App; der Euroraum fehlt im Verzeichnis
internal fun nkLandName(en: String): String =
    Regionen.LAENDER.firstOrNull { it.en == en }?.name(I18n.lang == Lang.DE) ?: (if (en == "Euro Zone") S.nkEuroraum else en)

// Reiter „Ausblick“: die wichtigsten Termine des naechsten Handelstags, die ganze Woche auf eigener Seite. Ein
// einzelnes LazyColumn-item, darum alles in einer Column.
@Composable
internal fun WirtschaftAbschnitt(state: AppState, oeffnen: (String) -> Unit) {
    var tag by remember { mutableStateOf<LocalDate?>(null) }
    // null: wird noch geladen
    var termine by remember { mutableStateOf<List<NasdaqKalender.Wirtschaftstermin>?>(null) }
    var fehlt by remember { mutableStateOf(false) }
    // Die Termine kommen von Nasdaq (Zustimmungspflicht): ohne Zustimmung steht der Hinweis mit Schalter da, nach der Zustimmung laedt der Block neu
    val nasdaqAus = rememberNasdaqAus()
    LaunchedEffect(nasdaqAus) {
        val heute = LocalDate.now(NEW_YORK)
        val t = Quartalszahlen.woche(heute, 0).first { it >= heute || it.dayOfWeek == DayOfWeek.FRIDAY }
        tag = t
        termine = null
        fehlt = false
        if (nasdaqAus) return@LaunchedEffect
        val l = ohneAbbruch { state.nasdaqWirtschaft(listOf(t))[t] }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (l == null) { fehlt = true; return@LaunchedEffect }
        val w = NasdaqKalender.wirtschaftWichtige(l)
        // Bevorzugt Termine mit Erwartung, danach in Zeitreihenfolge (ganztaegige ohne Uhrzeit ans Ende)
        fun folgen(g: List<NasdaqKalender.Wirtschaftstermin>) = g.sortedBy { NasdaqKalender.zeitpunkt(it) ?: Long.MAX_VALUE }
        // Wichtigste zuerst (mit Erwartung), die ersten sechs stehen da, der Rest hinter „Alle“
        val eigen = Regionen.LAENDER.firstOrNull { it.code == Regionen.aktuell }?.en
        termine = (folgen(w.filter { it.erwartet != null }) + folgen(w.filter { it.erwartet == null })).let { l2 -> if (eigen != null) l2.sortedBy { if (it.land == eigen) 0 else 1 } else l2 }
    }
    var alleTermine by rememberSaveable { mutableStateOf(false) }
    val uri = appLinks()
    Column {
        WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.termine(app.tryfolio.data.WidgetVorgabe.TERMIN_WIRTSCHAFT), Modifier.fillMaxWidth()) { SectionHeader(S.nkWiTitel, chevron = true, onClick = { oeffnen("discover/economy") }) }
        val l = termine
        when {
            KalenderZustand.von(nasdaqAus, l != null, fehlt) == KalenderAnsicht.HINWEIS -> NasdaqKalenderHinweis(oeffnen)
            l == null && !fehlt -> KalenderPlatzhalter(zeilen = WIRTSCHAFT_VORSCHAU, zeilenHoehe = KalenderZustand.WIRTSCHAFT_HOEHE, zusatzDp = WIRTSCHAFT_PFEIL_HOEHE, mitLogo = false)
            l == null -> EmptyHint(S.nkNichtVerfuegbar)
            l.isEmpty() -> EmptyHint(S.nkWiKeine)
            else -> {
                Text(
                    wochentag(tag!!) + " " + Fmt.dayMonthNum(mittag(tag!!)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                val sicht = if (alleTermine || l.size <= WIRTSCHAFT_VORSCHAU) l else l.take(WIRTSCHAFT_VORSCHAU)
                sicht.sortedBy { NasdaqKalender.zeitpunkt(it) ?: Long.MAX_VALUE }.forEachIndexed { i, t -> MitTrenner(i > 0) { WirtschaftZeile(t) } }
                if (l.size > WIRTSCHAFT_VORSCHAU) ListenPfeil(alleTermine, label = if (alleTermine) S.less else "${S.all} (${l.size})") { alleTermine = !alleTermine }
            }
        }
    }
}

// Reiter „Bewegungen“: die Ex-Tage des naechsten Handelstags (bekannte oder alle, wie gewaehlt), die ganze Woche auf eigener Seite. Ein
// einzelnes LazyColumn-item, darum alles in einer Column.
@Composable
internal fun DividendenAbschnitt(state: AppState, tag: LocalDate, onOpen: (String) -> Unit, oeffnen: (String) -> Unit, hinweisZeigen: Boolean = true) {
    val konto by state.account.collectAsStateWithLifecycle()
    val eigeneSymbole = remember(konto) { (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet() }
    var gesamt by remember { mutableStateOf<List<NasdaqKalender.Dividende>?>(null) }
    var fehlt by remember { mutableStateOf(false) }
    // Die Termine kommen von Nasdaq (Zustimmungspflicht): ohne Zustimmung nur der Hinweis, nach der Zustimmung laedt der Block neu
    val nasdaqAus = rememberNasdaqAus()
    LaunchedEffect(tag, nasdaqAus) {
        gesamt = null
        fehlt = false
        if (nasdaqAus) return@LaunchedEffect
        val l = ohneAbbruch { state.nasdaqDividenden(listOf(tag))[tag] }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (l == null) { fehlt = true; return@LaunchedEffect }
        gesamt = l
    }
    // Gleiche Wahl Bekannte oder Alle wie auf der Seite der Dividendentermine (0.68)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val alle = settings.dividendenAlle
    // abgeleitet, damit auch spaeter auf die Merkliste gesetzte Werte weiterhin erkannt werden
    val zeigen = remember(gesamt, eigeneSymbole, alle) { gesamt?.let { l -> NasdaqKalender.dividendenVorschau(l.map { if (it.symbol in eigeneSymbole) it.copy(eigen = true) else it }, alle) } }
    // Steht der Hinweis schon bei den Quartalszahlen, entfaellt der Block ganz
    if (nasdaqAus && gesamt == null && !hinweisZeigen) return
    Column {
        WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.termine(app.tryfolio.data.WidgetVorgabe.TERMIN_DIVIDENDEN), Modifier.fillMaxWidth()) { SectionHeader(S.nkDivTitel, chevron = true, onClick = { oeffnen("discover/dividends") }) }
        val g = gesamt
        when {
            KalenderZustand.von(nasdaqAus, g != null, fehlt) == KalenderAnsicht.HINWEIS -> NasdaqKalenderHinweis(oeffnen)
            g == null && !fehlt -> KalenderPlatzhalter(zeilen = 5)
            g == null -> EmptyHint(S.nkNichtVerfuegbar)
            else -> {
                Text(
                    wochentag(tag) + " " + Fmt.dayMonthNum(mittag(tag)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                val b = zeigen.orEmpty()
                if (b.isEmpty()) {
                    if (g.isEmpty()) EmptyHint(S.nkDivKeine)
                    else Text(
                        S.nkDivKeineBekannten(g.size),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                } else b.forEachIndexed { i, d -> MitTrenner(i > 0) { DividendenZeile(d, state) { onOpen(d.symbol) } } }
            }
        }
    }
}
