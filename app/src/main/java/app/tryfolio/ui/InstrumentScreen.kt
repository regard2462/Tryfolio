package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import app.tryfolio.engine.ChartSprung
import app.tryfolio.engine.Indikatoren
import app.tryfolio.engine.LivePunkt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.EditNote as EditNoteLeer
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.LaunchedEffect
import app.tryfolio.market.StandRegel
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.kapitalverwendung
import app.tryfolio.risikoWarnungen
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.data.Side
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.EigeneMarken
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.MarketHours
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NachrichtenApis
import app.tryfolio.market.Symbols
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// Handelsstatus fuer die Zeile unter dem Kurs. Laeuft der Handel, steht dort nichts (an einem verkuerzten Handelstag der
// vorzeitige Schluss); bei geschlossener Boerse steht, wann sie wieder oeffnet.
fun hoursLabel(status: MarketHours.Status, symbol: String = "", jetzt: java.time.Instant = java.time.Instant.now()): String {
    // Depot nach den Zeiten eines Landes und Wert einer anderen Boerse (SAP bei US-Zeiten): die Zeiten der Heimatboerse (Runde 8b, 960)
    if (symbol.isNotEmpty()) heimatBoerse(symbol, jetzt)?.let { h ->
        if (h.offen) return ""
        val uhr = "${h.uhr.hour}:${"%02d".format(h.uhr.minute)}"
        val morgen = !h.heute && jetzt.atZone(h.zone).dayOfWeek.plus(1) == h.wochentag
        val wann = oeffnetWann(h.heute, morgen, h.wochentag, uhr)
        return app.tryfolio.i18n.Runde8bTexte.t("h.heimatZu", h.name, wann)
    }
    val w = status.window ?: return ""
    fun t(lt: java.time.LocalTime) = "${lt.hour}:${"%02d".format(lt.minute)}"
    // [7b] Die Handelszeiten gelten in der Ortszeit der eingestellten Handelsplatz-Region (bei den USA New York, nicht Brüssel oder Berlin):
    // ohne Ortszeit las sich "9:30 Uhr" bei einem Wert aus Brüssel falsch
    val ort = MarketHours.zone.id.substringAfterLast('/').replace('_', ' ')
    fun mitOrt(text: String) = text
    if (status.open) return status.kurzSchluss?.let { mitOrt(S.kurzerHandelstag(t(it))) } ?: ""
    return mitOrt(
        app.tryfolio.i18n.Runde8bTexte.t("h.boerse", oeffnetWann(status.opensToday, morgenAllgemein(status, jetzt), status.nextOpenWeekday, t(w.open))),
    )
}

// Text "heute 9:00", "morgen 9:00" oder "Montag 9:00" fuer die Statuszeile (Runde8bTexte, ohne "Uhr")
internal fun oeffnetWann(heute: Boolean, morgen: Boolean, wochentag: java.time.DayOfWeek?, uhr: String): String {
    val r = app.tryfolio.i18n.Runde8bTexte
    return when {
        heute -> r.t("h.oeffnetHeute", uhr)
        morgen -> r.t("h.oeffnetMorgen", uhr)
        else -> r.t("h.oeffnetAm", wochentag?.let { S.weekday(it) } ?: "", uhr)
    }
}

// Morgen: der naechste Handelsbeginn liegt am Tag nach heute (Zone der Handelszeiten, MarketHours.zone)
internal fun morgenAllgemein(status: MarketHours.Status, jetzt: java.time.Instant): Boolean {
    if (status.opensToday || status.nextOpen <= 0L) return false
    val naechster = java.time.Instant.ofEpochMilli(status.nextOpen).atZone(MarketHours.zone).toLocalDate()
    return naechster == jetzt.atZone(MarketHours.zone).toLocalDate().plusDays(1)
}

// Heimatboerse eines Werts mit der naechsten Oeffnung in der Zeit des Geraets: bei einem Depot nach Landeszeiten die Boerse eines anderen
// Landes, bei den Zeiten Deutschlands (LS Exchange) jede Boerse ausser den US-Plaetzen; sonst null.
internal fun heimatBoerse(symbol: String, jetzt: java.time.Instant = java.time.Instant.now()): app.tryfolio.engine.Runde8bLogik.Heimat? {
    val h = app.tryfolio.engine.Runde8bLogik.heimatStatus(symbol, MarketHours.zeiten.land, jetzt)
        ?: if (MarketHours.zeiten === MarketHours.DEUTSCHLAND) app.tryfolio.engine.Runde8bLogik.heimatStatusLs(symbol, jetzt) else null
    return h?.amGeraet(jetzt, java.time.ZoneId.systemDefault())
}

// Uhrzeit der naechsten Oeffnung (Ortszeit der Boerse); leer, wenn der Handel laeuft oder rund um die Uhr geht.
fun oeffnungsZeit(status: MarketHours.Status): String {
    val w = status.window ?: return ""
    if (status.open) return ""
    return "${w.open.hour}:${"%02d".format(w.open.minute)}"
}

// Oeffnung der Boerse des Werts (Heimatboerse wie in der Statuszeile, sonst die eingestellte Region), nicht fest 9:30
fun oeffnungsZeitFuer(symbol: String, status: MarketHours.Status): String {
    heimatBoerse(symbol)?.let { h ->
        return if (h.offen) "" else "${h.uhr.hour}:${"%02d".format(h.uhr.minute)}"
    }
    return oeffnungsZeit(status)
}

// Wertpapierseite im Breitbild: ab diesen Eintraegen steht der Inhalt in der rechten Spalte
private val SPALTE_RECHTS_AB: Set<Any> = setOf("stand-hinweis", "archiv-stand", "kennzahlen-fehlen", "kennzahlen-luecke", "kennzahlen")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstrumentScreen(
    state: AppState,
    symbol: String,
    onBack: () -> Unit,
    onOpenDerivative: (String) -> Unit,
    onOpenRoute: (String) -> Unit = {},
) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    // Kurs des letzten Starts, nur zur Anzeige bis der frische Kurs da ist; Orders und Kaeufe nehmen nur quote
    val altKurse by state.market.altKurse.collectAsStateWithLifecycle()
    val account by state.account.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val companies by state.companies.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // Schalter der Quellen: die Seite zeichnet neu, wenn die Hauptquelle ab- oder eingeschaltet wird
    val ausWahlKz by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahlKz.size
    val signal = LocalSignal.current
    val clipboard = LocalClipboardManager.current

    val instrument = Symbols.find(symbol)
    val type = Symbols.typeOf(symbol)
    val quote = quotes[symbol]
    val altKurs = if (quote == null) altKurse[symbol] else null
    val kursQuote = quote ?: altKurs?.quote
    // Kopf bei nur gemerktem Kurs: von heute mit Prozent und Stand, von einem anderen Tag erst nach dem Abruf und ohne Tagesprozent
    // (Bezugskurs und Prozent gehoeren zu dem alten Tag), solange der frische Kurs noch kommt gar nicht (ChartStart.kopf)
    var kursLaedt by remember(symbol) { mutableStateOf(true) }
    val kopfZeige = if (altKurs == null) app.tryfolio.engine.ChartStart.KopfZeige.ALLES else
        app.tryfolio.engine.ChartStart.kopf(altKurs.quote.marketTime.takeIf { it > 0 } ?: altKurs.abgerufen, System.currentTimeMillis(), MarketHours.zone, kursLaedt)
    // Kurze Namen aus bekannten Werten und Katalog vor dem langen Yahoo-Namen („Gold Dec 26“)
    // [0.78] Firmen der Laenderliste tragen ihren Namen von dort, auch ohne Antwort der Kursquelle
    val name = instrument?.name ?: remember(symbol) { state.firmenListeName(symbol) } ?: kursQuote?.name?.ifBlank { null } ?: symbol
    // Nur der frische Kurs: Kaufen, Verkaufen, Brief und Geld rechnen damit, nie mit dem gespeicherten
    val price = quote?.price ?: 0.0
    val anzeigePreis = if (price > 0) price else if (kopfZeige != app.tryfolio.engine.ChartStart.KopfZeige.NICHTS) altKurs?.quote?.price ?: 0.0 else 0.0
    // Gehandelt wird nur zu einem aktuellen Kurs (dieselbe Regel wie in AppState.buy); sie gilt auch, wenn ein Kurs dieser Sitzung altert
    val handelJetzt by rememberHandelJetzt()
    val handelKursDa = app.tryfolio.engine.Runde12.handelbar(quote, handelJetzt)
    val info = companies[symbol]
    // Fremde Betraege per Tippen in Original, Dollar und Euro
    val fremd = rememberGeldanzeige(state, symbol)
    // Kurs, Kennzahlen und Position per Tippen auf den Kurs auch in der Heimatwaehrung
    val fxKurse by state.market.fxKurse.collectAsStateWithLifecycle()
    val heimatWaehrung = Heimatwaehrung.waehrung(kursQuote?.nativeCurrency, fxKurse)
    var inHeimat by rememberSaveable(symbol) { mutableStateOf(false) }
    val paarFaktor = kursQuote?.takeIf { app.tryfolio.market.EzbKurse.paar(symbol) != null && it.price > 0 && it.nativePrice > 0 }?.let { it.nativePrice / it.price } ?: 0.0
    // Ein Index steht in Punkten: ohne Waehrungszeichen und ohne Umrechnung
    val punkteFaktor = if (type == app.tryfolio.data.AssetType.INDEX) kursQuote?.takeIf { it.price > 0 && it.nativePrice > 0 }?.let { it.nativePrice / it.price } ?: 0.0 else 0.0
    val nativFaktor = kursQuote?.takeIf { it.price > 0 && it.nativePrice > 0 }?.let { it.nativePrice / it.price } ?: 0.0
    // [0.90] Verlauf der Heimatwaehrung fuer den Kaufwert mit dem Kurs vom Kauftag, wenn die Seite gerade in ihr zeigt
    LaunchedEffect(heimatWaehrung, inHeimat) {
        val w = heimatWaehrung?.takeIf { inHeimat && it != "EUR" && !app.tryfolio.engine.KaufTagKurs.hat(it) } ?: return@LaunchedEffect
        runCatching { state.market.wechselkursVerlauf(w) }.getOrNull()?.takeIf { it.size >= 2 }?.let {
            app.tryfolio.engine.KaufTagKurs.setzen(w, it)
            Fmt.kaufkursStand = app.tryfolio.engine.KaufTagKurs.stand
        }
    }
    val kf = KursFormat(heimatWaehrung?.takeIf { inHeimat }, heimatWaehrung?.let { ExchangeRates.rate(it, fxKurse) }, paarFaktor, punkteFaktor, nativFaktor, kursQuote?.nativeCurrency.orEmpty())
    // [0.90] Kaufwert mit dem Kurs vom Kauftag: Faktor auf den Euro-Kaufwert fuer die Waehrung, in der die Seite gerade zeigt
    fun kaufFaktor(p: app.tryfolio.data.Position): Double {
        Fmt.kaufkursStand
        // Zeigt die Seite die Notierungswaehrung mit dem Kurs der Notierung (KursFormat.nativ), rechnet der Kaufwert mit demselben Kurs
        kf.nativKurs?.let { return app.tryfolio.engine.KaufTagKurs.faktor(p, Fmt.anzeigeWaehrung, it) }
        val w = heimatWaehrung?.takeIf { kf.inHeimat } ?: return app.tryfolio.engine.KaufTagKurs.faktor(p)
        val heute = ExchangeRates.rate(w, fxKurse) ?: return 1.0
        return app.tryfolio.engine.KaufTagKurs.faktor(p, w, heute)
    }
    // Kursziel in der Waehrung der Seite (Anzeigewaehrung oder Heimatwaehrung, immer die gerade gezeigte), per Tippen auch in den anderen
    val ziel = rememberGeldanzeigeFolgend(state, "$symbol#ziel", if (kf.inHeimat) app.tryfolio.engine.Waehrungsfolge.ORIGINAL else Fmt.anzeigeWaehrung)
    val kursTippen: () -> Unit = {
        val (stufe, heimat) = Heimatwaehrung.naechste(Fmt.stufe, Fmt.stufen.size, heimatWaehrung != null, kf.inHeimat)
        inHeimat = heimat
        if (!heimat && stufe != Fmt.stufe) {
            if (stufe == (Fmt.stufe + 1) % Fmt.stufen.size) state.waehrungUmschalten() else state.waehrungStufe(stufe)
        }
    }

    var range by rememberSaveable { mutableStateOf(Range.D1) }
    // [0.78] Kein laufender Kurs (ausgesetzt, nicht mehr gehandelt, Quelle liefert nur den alten Stand): Die Seite zeigt den
    // letzten Stand mit Datum, der Chart endet dort, Kaufen und Sparplan sind gesperrt
    val kursZeit = kursQuote?.marketTime ?: 0L
    val veraltet = app.tryfolio.market.Kursarchiv.veraltet(kursZeit, System.currentTimeMillis())
    var rangeGewaehlt by rememberSaveable { mutableStateOf(false) }
    // Ohne laufenden Kurs sagt der Tageschart nichts: einmal auf ein Jahr stellen, solange nichts gewaehlt ist
    // Kurs der zweiten Kursquelle: Schlusskurs des letzten Handelstags, ohne Kerzen innerhalb des Tages
    val eigeneDatei = kursQuote?.exchange == app.tryfolio.market.EigeneKurse.NAME
    val kursAnbieter = kursQuote?.exchange?.takeIf {
        it == app.tryfolio.market.MassiveKurse.NAME || it == app.tryfolio.market.TiingoKurse.NAME || it == app.tryfolio.market.TwelveDataKurse.NAME
    }
    val nurSchluss = kursAnbieter != null || eigeneDatei
    LaunchedEffect(veraltet, nurSchluss) { if ((veraltet || nurSchluss) && !rangeGewaehlt && range == Range.D1) range = Range.Y1 }
    // Eigener Zeitraum: ganze Tage seit 1970, 0 = es gilt ein fester Zeitraum
    var eigenVon by rememberSaveable { mutableLongStateOf(0L) }
    var eigenBis by rememberSaveable { mutableLongStateOf(0L) }
    var zeitraumWahl by remember { mutableStateOf(false) }
    val eigen = eigenVon > 0
    // Eigene Intraday-Reihe aus einem Import: in 1T, 1W und 1M gilt sie statt der Kursquelle, bis zum letzten Tag der Datei
    val intraStand by app.tryfolio.market.EigeneImporte.stand.collectAsStateWithLifecycle()
    val fremdReihe = remember(symbol, intraStand, range, eigen) { range.intraday && !eigen && app.tryfolio.engine.ImportIntraday.hat(symbol) }
    var series by remember(symbol) { mutableStateOf(Series(emptyList())) }
    // Die zuvor gezeigte Reihe, solange sie von der neuen ueberblendet wird (nur wenn die neue wirklich anders ist, ChartStart.wechsel)
    var ablose by remember(symbol, range) { mutableStateOf<Series?>(null) }
    var blende by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    fun serieUebernehmen(neu: Series) {
        when (app.tryfolio.engine.ChartStart.wechsel(series, neu)) {
            app.tryfolio.engine.ChartStart.Wechsel.KEINER -> {}
            app.tryfolio.engine.ChartStart.Wechsel.SOFORT -> series = neu
            app.tryfolio.engine.ChartStart.Wechsel.SANFT -> { blende = 0f; ablose = series; series = neu }
        }
    }
    LaunchedEffect(ablose) {
        if (ablose != null) {
            androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(220)) { v, _ -> blende = v }
            ablose = null
        }
    }
    var scrub by remember { mutableStateOf<Candle?>(null) }
    var vol by remember(symbol) { mutableStateOf(Derivatives.defaultVol(type)) }
    var sheet by remember { mutableStateOf<Side?>(null) }
    val seitenQuellen = remember(symbol) { SeitenQuellen() }
    var profile by remember(symbol) { mutableStateOf<MarketApi.Profile?>(null) }
    var news by remember(symbol) { mutableStateOf<List<MarketApi.NewsItem>>(emptyList()) }
    var openNews by remember { mutableStateOf<MarketApi.NewsItem?>(null) }
    // Nachrichten ueber EODHD (5.95) mit eigenem Schluessel
    var eodhdArtikel by remember(symbol) { mutableStateOf<MarketApi.NewsItem?>(null) }
    var eodhdText by remember(symbol) { mutableStateOf<List<String>>(emptyList()) }
    var showAll by remember(symbol) { mutableStateOf(false) }
    // Stammdaten angefragt: vorher steht bei Aktien keine Ersatzbeschreibung, sonst wechselt der Text nach einer Sekunde
    var stammdatenFertig by remember(symbol) { mutableStateOf(false) }
    var tool by remember(symbol) { mutableStateOf<StockTool?>(null) }
    var planSheet by rememberBlattOffen("InstrumentScreen:planSheet#1")
    var alertSheet by rememberBlattOffen("InstrumentScreen:alertSheet#1")
    var notizSheet by rememberBlattOffen("InstrumentScreen:notizSheet#1")
    var eventsSheet by rememberBlattOffen("InstrumentScreen:eventsSheet#1")
    // Depot-Werkzeug „Was waere, wenn“ aus der Karte „Abhaengigkeiten und Risiken“
    var szenarienBlatt by rememberBlattOffen("InstrumentScreen:szenarienBlatt#1")
    var financialsSheet by remember { mutableStateOf(false) }
    // [R26] Satz zum Ausreisserjahr aus der Zeile Finanzen, im Blatt statt in der Zeile
    var finHinweis by remember { mutableStateOf<String?>(null) }
    // Strategie-Labor (seit 5.91)
    var labor by remember(symbol) { mutableStateOf(false) }
    // Intraday-Rueckblick (0.78), nur fuer Aktien und ETFs mit bekanntem Hauptplatz
    var intraday by remember(symbol) { mutableStateOf(false) }
    val intradayMoeglich = remember(symbol, type) { type.directlyTradable && type != app.tryfolio.data.AssetType.CRYPTO && app.tryfolio.engine.Intraday.platz(symbol) != null }
    var absoluteChange by rememberSaveable { mutableStateOf(false) }
    // Chart-Indikatoren wie in 5.9: alle zehn mit Lesehilfe, je einzeln einschaltbar, Tageskurse ueber zehn Jahre als
    // Grundlage (5.92)
    val indikatoren = setOfNotNull(
        "sma50".takeIf { settings.indSma50 }, "sma200".takeIf { settings.indSma200 }, "bb".takeIf { settings.indBollinger },
        "rsi".takeIf { settings.indRsi }, "macd".takeIf { settings.indMacd }, "stoch".takeIf { settings.indStoch },
        "atr".takeIf { settings.indAtr }, "obv".takeIf { settings.indObv }, "ichimoku".takeIf { settings.indIchimoku },
        "sar".takeIf { settings.indSar }, "kerzen".takeIf { settings.indKerzen }, "kreuz".takeIf { settings.indKreuz },
    )
    // Eingeklappt: erst ein Tipp auf „Indikatoren“ zeigt Namen, Linien und Deutung
    var indOffen by rememberSaveable { mutableStateOf(false) }
    val indikatorScope = rememberCoroutineScope()
    fun indikatorUmschalten(k: String) {
        indikatorScope.launch {
            state.settings.update { indikatorSchalten(it, k) }
        }
    }
    var tagesreihe by remember(symbol) { mutableStateOf<List<Candle>?>(null) }
    val indGezeigt = indOffen && indikatoren.isNotEmpty()
    // Die Gesamtrichtung steht auch ohne eingeschaltete Indikatoren da, die Tagesreihe wird dafuer beim Aufklappen geladen
    LaunchedEffect(symbol, indOffen) { if (indOffen && tagesreihe.isNullOrEmpty()) tagesreihe = state.dailyCloses(symbol) }
    // Trefferbilanz je Indikator ueber die ganze Kursgeschichte (seit Beginn der Notierung), im Hintergrund gerechnet und
    // je Wert zwischengespeichert; ohne lange Reihe die zehn Jahre der Anzeige
    var bilanzen by remember(symbol) { mutableStateOf(TrefferSpeicher.lesen(symbol)) }
    LaunchedEffect(symbol, indGezeigt) {
        if (!indGezeigt || bilanzen != null) return@LaunchedEffect
        val r = state.gesamtHistorie(symbol).takeIf { it.size > 250 } ?: tagesreihe?.takeIf { it.isNotEmpty() } ?: state.dailyCloses(symbol)
        if (r.isNotEmpty()) bilanzen = withContext(Dispatchers.Default) { TrefferSpeicher.rechnen(symbol, r) }
    }
    val marketOpen = state.marketOpen(symbol, null)
    // Devisen handeln nach eigener Zeit (Sonntagabend bis Freitagabend), nicht nach den Zeiten der Boerse
    val hoursBasis = if (type == app.tryfolio.data.AssetType.CURRENCY) (if (marketOpen) "" else app.tryfolio.i18n.Runde2Texte.t("fx.zu"))
        else hoursLabel(MarketHours.status(type, false), symbol)
    // [0.81] Bei geschlossener Boerse sagt die Zeile, ob der bewegte Kurs vor- oder nachboerslich ist
    val hoursText = if (hoursBasis.isNotBlank() && type != app.tryfolio.data.AssetType.CURRENCY && kursQuote?.isExtendedHours == true)
        hoursBasis + PUNKT + app.tryfolio.i18n.Rest081Texte.t(if (kursQuote.marketState.equals("PRE", true)) "kurs.vor" else "kurs.nach") else hoursBasis
    // Nachts (US-Werte, Nachtkurs der Nasdaq vorhanden): dahinter die Marke „Overnight“ mit der Aenderung zum Schluss
    val nachtMarke = kursQuote?.takeIf { it.overnightPrice > 0 && !it.marketState.equals("PRE", true) && !it.marketState.equals("POST", true) }
        ?.let { app.tryfolio.sitzungsMarke(it) }.orEmpty()
    val hoursMitNacht = if (nachtMarke.isNotBlank() && hoursText.isNotBlank()) hoursText + PUNKT + nachtMarke else hoursText
    // Live-Strom (Finnhub, nur mit Schluessel): die offene Seite gehoert zu den sichtbaren Werten; „Live“, solange der Kurs vom Strom kommt
    androidx.compose.runtime.DisposableEffect(symbol) { state.stromSeiteOeffnen(symbol); onDispose { state.stromSeiteSchliessen(symbol) } }

    // [0.81] Kurs mit Vorrang vor den Nebenabrufen der Seite; wenige Sekunden nach dem letzten Abruf kein zweiter. Solange er unterwegs ist,
    // sagt die Zeile unter dem gespeicherten Kurs „wird aktualisiert“.
    LaunchedEffect(symbol) {
        state.market.track(listOf(symbol))
        try { withContext(app.tryfolio.market.AbrufVorrangMarke) { state.market.refreshOne(symbol, 5_000L) } } finally { kursLaedt = false }
    }
    // Solange die Seite offen ist, bleibt ihr Kurs frisch, auch wenn die Kursschleife haengt (sonst waere Kaufen nach fuenf Minuten grau)
    LaunchedEffect(symbol) {
        while (true) {
            delay(45_000L)
            if (state.imVordergrund) runCatching { state.market.refreshOne(symbol, 30_000L) }
        }
    }
    // Chart: zuerst der gespeicherte Stand (mit Zeitangabe, wenn er aelter als die Frist ist), dann der Abruf. Waehrend
    // des Ladens steht nur ein Platzhalter da; „Kein Verlauf“ erst nach einem Abruf ohne Daten.
    var serieLaedt by remember(symbol) { mutableStateOf(true) }
    var serieStand by remember(symbol) { mutableStateOf<Long?>(null) }
    // Eigene Kursdatei eingelesen: Kurs und Chart neu laden (ui/KursDateiImport.kt)
    var kursdateiStand by remember(symbol) { mutableStateOf(0) }
    val kursdateiEinlesen = rememberKursdateiEinlesen(state, symbol) { kursdateiStand++ }
    LaunchedEffect(kursdateiStand) { if (kursdateiStand > 0) state.market.refreshOne(symbol) }
    // Das Netz ist nach einem Ausfall zurueck: Kurs und Chart dieser Seite kommen ohne Zutun frisch
    val netzNeu by state.market.netzZaehler.collectAsStateWithLifecycle()
    LaunchedEffect(netzNeu) { if (netzNeu > 0) runCatching { withContext(app.tryfolio.market.AbrufVorrangMarke) { state.market.refreshOne(symbol) } } }
    LaunchedEffect(symbol, range, eigenVon, eigenBis, veraltet, kursdateiStand, netzNeu, fremdReihe, intraStand) {
        scrub = null; serieLaedt = true; serieStand = null; series = Series(emptyList())
        if (fremdReihe) {
            series = runCatching { state.series(symbol, range) }.getOrNull() ?: Series(emptyList())
            serieLaedt = false
            return@LaunchedEffect
        }
        // Ohne laufenden Kurs reicht der Zeitraum bis zum letzten Stand zurueck statt bis heute
        val fenster = if (veraltet && eigenVon <= 0) app.tryfolio.market.Kursarchiv.fensterTage(range.yahooRange, kursZeit) else null
        val gespeichert = if (eigenVon > 0 || fenster != null) null else state.market.serieGespeichert(symbol, range)
        // Ein gespeicherter Tageschart steht nur da, wenn er zum selben Platz und Tag gehoert wie die erwartete Antwort (ChartStart.zeigbar):
        // sonst bleibt der Platzhalter, bis die Antwort kommt (sie ersetzt ihn; ohne Antwort bleibt der alte Stand mit Datum)
        val altVerborgen = range == Range.D1 && gespeichert != null &&
            !app.tryfolio.engine.ChartStart.zeigbar(gespeichert.wert, gespeichert.frisch, state.market.erwarteterPlatz(symbol, range), true, System.currentTimeMillis(), MarketHours.zone)
        val aktiv = this
        StandRegel.laden(gespeichert, { System.currentTimeMillis() }, {
            // [0.81] Chart mit Vorrang vor den Nebenabrufen der Seite
            withContext(app.tryfolio.market.AbrufVorrangMarke) {
                (if (eigenVon > 0) state.zeitraum(symbol, eigenVon, eigenBis) else if (fenster != null) state.zeitraum(symbol, fenster.first, fenster.second)
                else state.series(symbol, range) { v -> if (aktiv.isActive && app.tryfolio.engine.ChartStart.vorabZeigen(series, true)) { series = v; serieStand = null; serieLaedt = true } }).takeIf { it.candles.isNotEmpty() }
            }
        }) { a ->
            if (altVerborgen && a.laedt) { series = Series(emptyList()); serieStand = null; serieLaedt = true }
            else { serieUebernehmen(a.wert ?: Series(emptyList())); serieStand = if (a.alt) a.abgerufen else null; serieLaedt = a.laedt }
        }
    }
    // Tages- und Wochenchart laufen mit: im Vordergrund alle 60 s (1T) bzw. 5 min neu abrufen, solange der Wert
    // gehandelt wird; dazwischen fuehrt der Kurs oben die letzte Kerze fort (LivePunkt)
    // [0.83] auch in Vor- und Nachboerse (Handelsfenster der Reihe laeuft), nicht nur bei offener Boerse
    val reiheLaeuft by rememberUpdatedState(
        marketOpen || System.currentTimeMillis() - (quote?.marketTime ?: 0L) < 20 * 60_000L || kursQuote?.isExtendedHours == true ||
            app.tryfolio.engine.ChartTag.fensterLaeuft(series, System.currentTimeMillis()),
    )
    LaunchedEffect(symbol, range, eigenVon, fremdReihe) {
        if (eigenVon > 0 || !range.intraday || fremdReihe) return@LaunchedEffect
        while (true) {
            delay(if (range == Range.D1) 60_000L else 5 * 60_000L)
            if (!reiheLaeuft || !state.imVordergrund) continue
            runCatching { state.series(symbol, range) }.getOrNull()?.takeIf { it.candles.isNotEmpty() }?.let { series = it; serieStand = null }
        }
    }
    // [0.86] Der Heimatplatz fehlte im Tageschart wegen eines Netzfehlers und wurde nachgeholt: nur die Linie wird getauscht, Achse und Hoehe bleiben
    val serieNeu by state.market.serieNeu.collectAsStateWithLifecycle()
    LaunchedEffect(serieNeu) {
        if (serieNeu.second != symbol || range != Range.D1 || eigenVon > 0 || fremdReihe) return@LaunchedEffect
        runCatching { state.series(symbol, range) }.getOrNull()?.takeIf { it.candles.isNotEmpty() }?.let { series = it; serieStand = null }
    }
    LaunchedEffect(symbol) { vol = state.volatilityFor(symbol) }
    // Schwankung bei den Kennzahlen nur aus gemessenen Kursen, ohne genug Kurse ein Strich; vol mit Ersatzwert
    // bleibt fuer die Preise der Derivate
    var schwankungGemessen by remember(symbol) { mutableStateOf<Double?>(null) }
    LaunchedEffect(symbol) { schwankungGemessen = runCatching { state.historischeVol(symbol) }.getOrNull() }
    // Kennzahlen und Nachrichten: der gespeicherte Stand steht sofort da; kommt keine neue Antwort, bleibt er mit Zeitangabe
    var profilStand by remember(symbol) { mutableStateOf<Long?>(null) }
    var newsStand by remember(symbol) { mutableStateOf<Long?>(null) }
    LaunchedEffect(symbol) {
        StandRegel.laden(state.profileGespeichert(symbol), { System.currentTimeMillis() }, { state.profileFor(symbol) }) { a ->
            a.wert?.let { profile = it }; profilStand = if (a.alt && !a.laedt) a.abgerufen else null
        }
    }
    // [0.88 Welle 3] Leere Felder europaeischer Firmen aus den ESEF-Abschluessen (nur hier, bei offener Seite)
    LaunchedEffect(symbol, profile != null) {
        if (profile != null) runCatching { state.esefFuerSeite(symbol) }.getOrNull()?.let { profile = it }
    }
    // Google sucht nur mit einem echten Namen, nicht mit dem Kuerzel
    val googleName = instrument?.name ?: quote?.name?.ifBlank { null }.orEmpty()
    LaunchedEffect(symbol, settings.sprache, googleName) {
        StandRegel.laden(state.newsGespeichert(symbol, googleName), { System.currentTimeMillis() }, { state.newsFor(symbol, googleName).takeIf { it.isNotEmpty() } }) { a ->
            a.wert?.let { news = it }; newsStand = if (a.alt && !a.laedt) a.abgerufen else null
        }
    }
    // Geoeffnete Wertpapierseite: das Logo des Werts wird im Hintergrund gesucht (siehe LogoSuche)
    androidx.compose.runtime.remember(symbol) { Logos.geoeffnet(symbol); true }
    LaunchedEffect(symbol) { state.companyInfoFor(symbol, name); stammdatenFertig = true }

    // [0.81] Der laufende Kurs haengt als vorlaeufiger Endpunkt an der Kurve (nur bei offener Boerse, nur in Zeitraeumen mit Intraday-Kerzen)
    val candles = remember(series, quote, range, eigen, veraltet, marketOpen, fremdReihe) {
        if (range.intraday && !eigen && !veraltet && !fremdReihe) LivePunkt.anhaengen(series, quote, System.currentTimeMillis(), offen = marketOpen, mehrtaegig = range != Range.D1) else series.candles
    }
    val now = System.currentTimeMillis()
    val tagVorbei = System.currentTimeMillis() > series.dayEnd
    val domain = if (eigen || veraltet || fremdReihe) null else remember(range, series.dayStart, series.dayEnd, candles, tagVorbei) {
        dayAxis(range, series.dayStart, series.dayEnd, candles, if (tagVorbei) System.currentTimeMillis() else 0L, symbol)
    }
    val position = valuation.positions.firstOrNull { it.position.key == symbol }
    val reference = if (range == Range.D1 && !eigen && !veraltet && !fremdReihe) (if (kopfZeige == app.tryfolio.engine.ChartStart.KopfZeige.ALLES) kursQuote?.prevClose ?: 0.0 else 0.0) else (candles.firstOrNull()?.close ?: 0.0)
    val beschreibung = state.descriptionFor(symbol, profile)
    // Der englische Profiltext erscheint erst, wenn feststeht, dass Wikipedia nichts liefert
    val description = if (beschreibung.wikipedia || info != null || stammdatenFertig || type != app.tryfolio.data.AssetType.STOCK) beschreibung.text else ""
    val fromWiki = beschreibung.wikipedia
    val isin = state.isinFor(symbol)

    // Eigene Kaeufe, Verkaeufe und Dividenden als Marken, Orders, Alarme und KO-Schwellen als dezente Linien (seit
    // 5.91); der Einstand steht bei der Position
    val markenAn by state.chartEigeneMarken.collectAsStateWithLifecycle()
    val tagVon = remember { { t: Long -> java.time.Instant.ofEpochMilli(t).atZone(MarketHours.zone).toLocalDate().toEpochDay() } }
    val eigene = remember(account, symbol, fxKurse) { EigeneMarken.fuer(account, symbol, fxKurse, tagVon) }
    // Ereignismarker im kleinen Chart: derselbe globale Schalter und dieselbe Sammlung wie im erweiterten Chart (standardmaessig aus);
    // ohne Schalter wird nichts geladen und nichts gerechnet
    val ereignisseAn = settings.chartEreignisse
    val ereignisListe = rememberChartEreignisse(state, symbol, quotes[symbol]?.nativeCurrency, ereignisseAn)
    val ereignisIndex = remember(ereignisListe, candles, ereignisseAn) {
        if (!ereignisseAn || candles.size < 2) null else app.tryfolio.engine.ChartEreignisse.nachIndex(ereignisListe, LongArray(candles.size) { tagVon(candles[it].t) })
    }
    var ereignisBlatt by remember { mutableStateOf<EreignisAuswahl?>(null) }
    ereignisBlatt?.let { EreignisBlatt(it) { ereignisBlatt = null } }

    // Kennzahlen (5.91): sechs Kernwerte auf der Seite, alle im Blatt. Beta steht nur unter „Rendite und Risiko“.
    val aktie = type == app.tryfolio.data.AssetType.STOCK
    // ETFs ohne Rendite im Profil: die Rendite folgt aus den Ausschuettungen der letzten zwoelf Monate (wie im Block Dividende)
    val etfAusschuettungen by androidx.compose.runtime.produceState<List<MarketApi.DividendEvent>?>(null, symbol, type) {
        value = if (type == app.tryfolio.data.AssetType.ETF || type == app.tryfolio.data.AssetType.STOCK) state.dividendenVerlauf(symbol) else null
    }
    val kennzahlen = run {
        val (geld, brief) = state.bidAsk(symbol)
        val q = quote
        val p = profile
        val currency = p?.financialCurrency?.ifBlank { q?.nativeCurrency.orEmpty() }.orEmpty()
        // Unternehmenswert und Gewinn je Aktie in der Waehrung der Seite wie Kurs und Marktkapitalisierung
        val zielWaehrung = if (kf.inHeimat) heimatWaehrung.orEmpty() else Fmt.anzeigeWaehrung
        fun inSeite(wert: Double): Pair<Double, String> {
            if (currency.isBlank() || currency == zielWaehrung) return wert to currency.ifBlank { zielWaehrung }
            val von = ExchangeRates.rate(currency, fxKurse) ?: return wert to currency
            val nach = ExchangeRates.rate(zielWaehrung, fxKurse) ?: return wert to currency
            return wert / von * nach to zielWaehrung
        }
        val ev = p?.takeIf { it.enterpriseValue > 0 }?.let { inSeite(it.enterpriseValue) }
            ?.let { (v, w) -> Fmt.mitSymbol(Fmt.compact(v), Derivatives.currencySymbol(w)) }
        val kgv = seitenKgv(p, q)?.let { "${Fmt.num(it)}×" }
        val gewinn = p?.takeIf { it.eps != 0.0 }?.let { inSeite(it.eps) }?.let { (v, w) -> Fmt.price(v, Derivatives.currencySymbol(w)) }
        val dividende = p?.let {
            // Rendite aus Dividende je Aktie und Kurs (wie im Blatt Dividende), solange beide in derselben Waehrung stehen;
            // die Rendite der Quelle (anderer Bezugskurs) nur sonst
            val ausRate = it.dividendRate.takeIf { r -> r > 0 }?.let { r ->
                val kursNativ = q?.nativePrice?.takeIf { k -> k > 0 }
                if (kursNativ != null && (it.financialCurrency.isBlank() || it.financialCurrency == q.nativeCurrency)) r / kursNativ * 100.0 else null
            }
            // [0.90] Aktien: dieselbe Rendite wie im Blatt Finanzen, Summe der Ex-Tage der letzten zwoelf Monate durch den Kurs (nicht die Vorwaertsrate der Quelle)
            val ausEx = if (aktie) etfAusschuettungen?.takeIf { ev -> ev.isNotEmpty() }?.let { ev ->
                app.tryfolio.engine.Analysis.dividends(ev).trailing.takeIf { t -> t > 0 }?.let { t -> q?.price?.takeIf { k -> k > 0 }?.let { k -> t / k * 100.0 } }
            } else null
            if (ausEx != null) Fmt.pct(ausEx)
            else if (ausRate != null) Fmt.pct(ausRate)
            else if (it.dividendYield > 0) Fmt.pct(it.dividendYield)
            else etfAusschuettungen?.let { ev ->
                app.tryfolio.engine.DividendenUeberblick.werte(
                    ev, 0.0, 0.0, 0L, 0L, quote?.price ?: 0.0, jeAktieProfilEuro = it.dividendRate * inEuro(quote), land = app.tryfolio.engine.Alarmarten.land(symbol),
                )?.rendite?.takeIf { r -> r > 0 }?.let { r -> Fmt.pct(r) }
            } ?: "–"
        }
        val schwankung = if (q != null) schwankungGemessen?.let { Fmt.pct(it * 100) } ?: "–" else null
        // Ohne laufenden Kurs (Archivstand) gehoeren die Felder der Quote nicht zu den 52 Wochen des Charts: Strich statt falscher Spanne (Runde 8b, 994)
        val hoch = q?.takeIf { !veraltet && it.weekHigh52 > 0 }?.let { kf.preis(it.weekHigh52) }
        val tief = q?.takeIf { !veraltet && it.weekLow52 > 0 }?.let { kf.preis(it.weekLow52) }
        val boersenwert = q?.takeIf { it.marketCap > 0 }?.let { kf.kompakt(it.marketCap) }
        // Bei Krypto ist das Volumen ein Umsatz in der Notierungswaehrung des Paars (kein Stueckzahl): die Waehrung steht dabei
        // Das Volumen einer Kryptowaehrung steht in der Anzeigewaehrung wie alle anderen Betraege der Seite; ohne Kurs in der Notierungswaehrung
        val umsatz = q?.takeIf { it.volume > 0 }?.let {
            if (type == app.tryfolio.data.AssetType.CRYPTO && it.nativeCurrency.isNotBlank()) {
                val von = ExchangeRates.rate(it.nativeCurrency, fxKurse)
                val nach = ExchangeRates.rate(zielWaehrung, fxKurse)
                if (von != null && nach != null) Fmt.mitSymbol(Fmt.compact(it.volume / von * nach), Derivatives.currencySymbol(zielWaehrung))
                else Fmt.compact(it.volume) + " " + it.nativeCurrency
            } else Fmt.compact(it.volume)
        }
        val vortag = q?.takeIf { it.prevClose > 0 }?.let { kf.preis(it.prevClose) }
        val ter = if (type == app.tryfolio.data.AssetType.ETF) app.tryfolio.market.Catalog.loaded()?.etfs?.firstOrNull { it.s == symbol }?.ter else null
        // Erwartetes KGV und ISIN stehen vorn bei den Kernwerten (0.77)
        // [0.81] Nennt Yahoo kein erwartetes KGV, rechnet die App eine Schaetzung aus ihren Analysten- und Gewinnzahlen; der Wert
        // traegt den Zusatz "geschaetzt", der Rechenweg steht hinter dem Antippen der Zeile
        val kgvSchaetzung = if (aktie) KgvSchaetzungAnzeige.fuer(p, q) else null
        val kgvErwartet = p?.let { if (it.forwardPe > 0) "${Fmt.num(it.forwardPe)}×" else if (it.forwardPe < 0) S.kgvVerlust else kgvSchaetzung?.let { e -> KgvSchaetzungAnzeige.wert(e) } }
        if (kgvSchaetzung != null && kgvErwartet != null && p?.forwardPe == 0.0) {
            KennzahlHinweise.setzen(S.forwardPe, kgvErwartet, KgvSchaetzungAnzeige.rechenweg(kgvSchaetzung, q?.nativeCurrency.orEmpty()))
            KennzahlHinweise.unterSetzen(S.forwardPe, kgvErwartet, app.tryfolio.i18n.Bewertung086Texte.t("kz.forwardPe.hint"))
        }
        // Felder, die Yahoo leer ließ und die aus den SEC-Abschluessen gerechnet sind: Herkunft als eigene Zeile
        val herkunftSec = p?.takeIf { it.secFelder.isNotEmpty() }?.let { app.tryfolio.i18n.RueckfallTexte.t("herkunft") to app.tryfolio.i18n.RueckfallTexte.t("herkunft.wert") }
        // ESEF-Zeile ebenfalls als eigene Zeile (sonst bliebe die Erklaerung ohne Zeile)
        val herkunft = herkunftSec ?: p?.takeIf { it.esefFelder.isNotEmpty() }?.let { app.tryfolio.i18n.RueckfallTexte.t("herkunft") to app.tryfolio.i18n.Welle3Texte.t("esef.herkunft.wert") }
        if (herkunftSec != null) KennzahlHinweise.setzen(herkunftSec.first, herkunftSec.second, app.tryfolio.i18n.RueckfallTexte.t("herkunft.erklaerung"))
        // [0.88 Welle 3] Ergaenzt aus den ESEF-Abschluessen europaeischer Firmen (filings.xbrl.org)
        else if (p != null && p.esefFelder.isNotEmpty()) KennzahlHinweise.setzen(app.tryfolio.i18n.RueckfallTexte.t("herkunft"), app.tryfolio.i18n.Welle3Texte.t("esef.herkunft.wert"), app.tryfolio.i18n.Welle3Texte.t("esef.erklaerung"))
        // ETF und Krypto bekommen Erklaerungen, die zu ihnen passen (TER, Ausschuettung, Umlauf, Handelsplatz)
        if (type == app.tryfolio.data.AssetType.ETF) {
            ter?.let { KennzahlHinweise.ersetzen(S.bwTer, Fmt.pct(it, 2), app.tryfolio.i18n.Runde18Texte.t("ter")) }
            dividende?.let { KennzahlHinweise.ersetzen(S.dividendYield, it, app.tryfolio.i18n.Runde18Texte.t("etfDividende")) }
        }
        if (type == app.tryfolio.data.AssetType.CRYPTO) {
            boersenwert?.let { KennzahlHinweise.ersetzen(S.marketCap, it, app.tryfolio.i18n.Runde18Texte.t("kryptoWert")) }
            umsatz?.let { KennzahlHinweise.ersetzen(S.volume, it, app.tryfolio.i18n.Runde18Texte.t("kryptoUmsatz")) }
            q?.exchange?.takeIf { it.isNotBlank() }?.let { KennzahlHinweise.ersetzen(S.exchange, it, app.tryfolio.i18n.Runde18Texte.t("kryptoPlatz")) }
        }
        val isinZeile = if (isin.isNotBlank()) listOf(S.isin to isin) else emptyList()
        // Kernwerte je Art: Aktien immer gleich aufgebaut (fehlende als Strich), sonst nur vorhandene
        val kern = when (type) {
            app.tryfolio.data.AssetType.STOCK -> listOf(
                S.peRatio to (kgv ?: "–"), S.forwardPe to (kgvErwartet ?: "–"), S.dividendYield to (dividende ?: "–"),
                S.marketCap to (boersenwert ?: "–"), S.high52 to (hoch ?: "–"), S.low52 to (tief ?: "–"),
                S.volatility1y to (schwankung ?: "–"),
            ) + isinZeile
            app.tryfolio.data.AssetType.ETF -> listOfNotNull(
                ter?.let { S.bwTer to Fmt.pct(it, 2) }, dividende?.let { S.dividendYield to it }, boersenwert?.let { S.marketCap to it },
                hoch?.let { S.high52 to it }, tief?.let { S.low52 to it }, schwankung?.let { S.volatility1y to it }, umsatz?.let { S.volume to it },
            ).take(if (isinZeile.isEmpty()) 6 else 5) + isinZeile
            app.tryfolio.data.AssetType.CRYPTO -> listOfNotNull(
                boersenwert?.let { S.marketCap to it }, umsatz?.let { S.volume to it }, hoch?.let { S.high52 to it },
                tief?.let { S.low52 to it }, schwankung?.let { S.volatility1y to it }, vortag?.let { S.prevClose to it },
            )
            else -> listOfNotNull(
                vortag?.let { S.prevClose to it }, q?.takeIf { it.dayHigh > 0 }?.let { S.dayHigh to kf.preis(it.dayHigh) },
                q?.takeIf { it.dayLow > 0 }?.let { S.dayLow to kf.preis(it.dayLow) }, hoch?.let { S.high52 to it },
                tief?.let { S.low52 to it }, schwankung?.let { S.volatility1y to it },
            )
        }
        // Alle Kennzahlen: bei Aktien zuerst die des Unternehmens, fehlende als Strich. KGV, erwartetes KGV und Gewinn
        // je Aktie stehen in der Gruppe „Bewertung“, die Dividendenrendite unter „Dividende“.
        val vorn = if (aktie) {
            // [0.90] Banken und Versicherer: Unternehmenswert (Deutsche Bank minus 39 Mrd. EUR) und Schulden sind bei ihnen Bilanzsummen, die Zeile entfaellt
            listOfNotNull(
                S.marketCap to (boersenwert ?: "–"),
                if (p != null && app.tryfolio.engine.Qualitaet.ausgenommen(p.sector, p.industry)) null else S.enterpriseValue to (ev ?: "–"),
                S.volume to (umsatz ?: "–"),
            )
        } else emptyList()
        val einsortiert = if (aktie) {
            listOf(S.peRatio to (kgv ?: "–"), S.forwardPe to (kgvErwartet ?: "–"), S.eps to (gewinn ?: "–")) to
                listOf(S.dividendYield to (dividende ?: "–"))
        } else null
        val alle = vorn + listOf(
            ter?.let { S.bwTer to Fmt.pct(it, 2) },
            // Beim Paar sind Geld und Brief Euro je Fremdwaehrung; der Wechselkurs ist ihr Kehrwert, Geld und Brief tauschen
            if (price > 0) S.bid to (if (kf.paar && brief > 0) Fmt.paarKurs(1.0 / brief) else kf.preis(geld)) else null,
            if (price > 0) S.ask to (if (kf.paar && geld > 0) Fmt.paarKurs(1.0 / geld) else kf.preis(brief)) else null,
            if (price > 0) S.spread to Fmt.pct(spreadPct(geld, brief)) else null,
            q?.takeIf { it.open > 0 }?.let { S.openPrice to kf.preis(it.open) },
            q?.takeIf { it.dayHigh > 0 }?.let { S.dayHigh to kf.preis(it.dayHigh) },
            q?.takeIf { it.dayLow > 0 }?.let { S.dayLow to kf.preis(it.dayLow) },
            vortag?.let { S.prevClose to it },
            hoch?.let { S.high52 to it },
            (tief ?: if (aktie) "–" else null)?.let { S.low52 to it },
            boersenwert?.takeIf { !aktie }?.let { S.marketCap to it },
            ev?.takeIf { !aktie }?.let { S.enterpriseValue to it },
            kgv?.takeIf { !aktie }?.let { S.peRatio to it },
            kgvErwartet?.takeIf { !aktie }?.let { S.forwardPe to it },
            gewinn?.takeIf { !aktie }?.let { S.eps to it },
            dividende?.takeIf { !aktie && type != app.tryfolio.data.AssetType.CRYPTO }?.let { S.dividendYield to it },
            umsatz?.takeIf { !aktie }?.let { S.volume to it },
            q?.takeIf { it.nativeCurrency != "EUR" && !kf.paar }?.let { S.priceIn(it.nativeCurrency) to fremd.preis(it.nativePrice, it.nativeCurrency) },
            schwankung?.let { S.volatility1y to it },
            if (isin.isNotBlank()) S.isin to isin else null,
            S.kind to typeLabel(type),
            p?.takeIf { it.sector.isNotBlank() }?.let { S.sector to S.sectorName(it.sector) }
                ?: instrument?.takeIf { it.sector.isNotBlank() && !aktie }?.let { S.sector to S.sectorName(it.sector) },
            p?.takeIf { it.industry.isNotBlank() }?.let { S.industry to S.sectorName(it.industry) }
                ?: instrument?.takeIf { it.sector.isNotBlank() && aktie && p?.industry.isNullOrBlank() }?.let { S.industry to S.sectorName(it.sector) },
            p?.takeIf { it.country.isNotBlank() }?.let { S.country to S.countryName(it.country) },
            p?.takeIf { it.employees > 0 }?.let { S.employees to Fmt.num(it.employees.toDouble(), 0) },
            q?.takeIf { it.exchange.isNotBlank() }?.let { S.exchange to (if (it.exchange == app.tryfolio.market.EigeneKurse.NAME) app.tryfolio.i18n.KursDateiTexte.t("quelle") else app.tryfolio.engine.Handelsplatz.anzeige(it.exchange)) },
            herkunft,
        ).filterNotNull()
        Triple(kern, alle, einsortiert)
    }
    // Ein Tipp erklaert die Kennzahl; der Kurs in Fremdwaehrung wechselt direkt die Waehrung, die ISIN laesst sich aus
    // dem Erklaerfenster kopieren
    val kennzahlTipp: (String) -> Unit = { label -> quote?.let { if (label == S.priceIn(it.nativeCurrency)) fremd.weiter(it.nativeCurrency) } }
    val kennzahlAktion: (String) -> Pair<String, () -> Unit>? = { label ->
        if (label == S.isin && isin.isNotBlank()) S.isinKopieren to {
            clipboard.setText(AnnotatedString(isin))
            state.showToast(S.isinCopied)
        } else null
    }
    var alleKennzahlen by remember { mutableStateOf(false) }
    // Betraege aus der Berichtswaehrung in der Waehrung, in der die Seite gerade Kurse zeigt (5.92)
    val seite = SeitenWaehrung(if (kf.inHeimat) heimatWaehrung.orEmpty() else Fmt.anzeigeWaehrung, fxKurse)

    // Hintergrund (5.91): Register-, Behoerden- und Marktdaten in einem eingeklappten Abschnitt. Die Karten laden erst
    // beim Aufklappen; der Kopf nennt die Themen, die fuer diesen Wert in Frage kommen.
    val usWert = istUsAktie(symbol, quote?.nativeCurrency)
    val euInsider = aktie && (app.tryfolio.market.InsiderWelt.ort(symbol, isin) != null ||
        app.tryfolio.market.InsiderWelt.nurBrowser(symbol, isin) != null ||
        (!usWert && isin.length == 12 && !isin.startsWith("DE")))
    // Steht vorab fest, dass es für diesen Wert keine Insiderquelle gibt (Börse oder Sitzland ohne Meldungen), fehlt die Zeile im Block von Anfang an
    val insiderQuelle = usWert || isin.startsWith("DE") || symbol.endsWith(".DE") || app.tryfolio.market.InsiderWelt.ort(symbol, isin)?.first in app.tryfolio.market.InsiderBehoerde.JE_AKTIE ||
        app.tryfolio.market.EuInsider.landFuerIsin(isin) != null ||
        app.tryfolio.market.InsiderBehoerde.sitzland(symbol, isin, app.tryfolio.market.Catalog.landVon(symbol), app.tryfolio.market.Gleif.land(isin)) in app.tryfolio.market.InsiderBehoerde.EIGENE_KARTEN
    // Optionen und Leerverkaeufe stehen seit 5.92 unter „Chancen und Risiken“
    val etf = type == app.tryfolio.data.AssetType.ETF
    // Zustand der Hintergrund-Karten fuer diesen Wert, bleibt beim Scrollen erhalten (0.68)
    val merker = remember(symbol) { SeitenMerker() }
    merker.bereich = androidx.compose.runtime.rememberCoroutineScope()
    // [0.73] Werte weiterer Kursquellen (etwa Moskauer Boerse, Kuerzel "MOEX:GAZP") haben Kurs, Chart, Dividenden und Splits
    // von der Boerse; was Yahoo oder US-Behoerden braucht (Kennzahlen, Analysten, Waage, Hintergrund, Hebel), entfaellt still
    val extern = remember(symbol) { app.tryfolio.market.KursQuellen.istExtern(symbol) }
    // Signale (0.77): eine Zeile zwischen „Indikatoren“ und „Erweiterter Chart“, standardmaessig zu
    // [0.90] Waage und Insiderzeile rechnen erst mit dem Netzstand der Insider-Meldungen (hoechstens INSIDER_FRIST_MS), vorher steht ihr Platzhalter da
    val insiderBereit = rememberInsiderBereit(state, symbol, isin, usWert, euInsider, aktie && !extern)
    val signale = rememberSignale(state, symbol, isin, profile, usWert, aktie && !extern, insiderBereit)
    var sigOffen by rememberSaveable { mutableStateOf(false) }
    // Beim Aufklappen der Marker holt die Seite die Insider-Meldungen des Werts nach (wie das Thema Insider im Hintergrund)
    val markerLaedt = markerNachladen(state, symbol, isin, usWert, euInsider, sigOffen, aktie && !extern)
    // Rohstoffe mit eigenem Preis (0.78): Signale aus dem Kurs, Fuer und Wider, Terminkurve und Optionshandel ueber den ETF
    val rohstoff = remember(symbol) { app.tryfolio.engine.Rohstoffe.schluessel(symbol)?.takeIf { app.tryfolio.engine.RohstoffWaage.gruppe(it) != null } }
    // Rueckblick und Vergleich klappt unter dem Chart auf
    var vglOffen by rememberSaveable { mutableStateOf(false) }
    // Warnzeichen und Uebernahmen aus den 8-K (0.77): erst im Thema, wenn der Abruf Daten gebracht hat
    val achtkWarn by merker.zustand<Boolean>("achtk/warn") { (app.tryfolio.market.AchtKAbruf.gemerkt(symbol)?.anzahl ?: 0) > 0 }
    val achtkDeal by merker.zustand<Boolean>("achtk/deal") { app.tryfolio.market.AchtKAbruf.gemerkt(symbol)?.let { it.vorgaenge.isNotEmpty() || it.ereignisse.isNotEmpty() } == true }
    val themen = if (extern) emptyList() else buildList {
        if (aktie || etf || type == app.tryfolio.data.AssetType.CRYPTO) add(HintergrundThema.TRENDS)
        // Kryptowerte (0.78): unbefristete Kontrakte und, bei Werten mit eigener Kette, das dort gebundene Kapital
        if (type == app.tryfolio.data.AssetType.CRYPTO && app.tryfolio.engine.KryptoHintergrund.basis(symbol) != null) add(HintergrundThema.FINANZIERUNG)
        if (type == app.tryfolio.data.AssetType.CRYPTO && app.tryfolio.engine.KryptoHintergrund.kette(app.tryfolio.engine.KryptoHintergrund.basis(symbol)) != null) add(HintergrundThema.KETTE)
        if (aktie || etf) add(HintergrundThema.HANDELNDE)
        if (aktie) add(HintergrundThema.FUEHRUNG)
        if (aktie) add(HintergrundThema.HALTER)
        if (aktie) add(HintergrundThema.STRUKTUR)
        if (aktie && app.tryfolio.market.Fda.betroffen(profile?.industry.orEmpty(), profile?.sector.orEmpty())) add(HintergrundThema.FDA)
        if (aktie && usWert) add(HintergrundThema.BEHOERDEN)
        if (aktie) add(HintergrundThema.LOBBY)
        if (aktie && app.tryfolio.market.Fda.betroffen(profile?.industry.orEmpty(), profile?.sector.orEmpty())) add(HintergrundThema.STUDIEN)
        if (aktie && app.tryfolio.market.Fahrzeugrueckrufe.betroffen(profile?.industry.orEmpty())) add(HintergrundThema.FAHRZEUGE)
        if (aktie && app.tryfolio.market.Produktrueckrufe.betroffen(profile?.industry.orEmpty())) add(HintergrundThema.PRODUKTE)
        if (aktie && usWert && app.tryfolio.market.Verbraucherbeschwerden.betroffen(profile?.industry.orEmpty())) add(HintergrundThema.BESCHWERDEN)
        if (aktie && usWert && achtkWarn) add(HintergrundThema.ACHTK_WARN)
        if (aktie && usWert && achtkDeal) add(HintergrundThema.ACHTK_DEAL)
    }
    var hintergrundOffen by rememberSaveable(symbol) { mutableStateOf(false) }
    // Unternehmen: Standorte, Geschichte, Auftragsbestand, Pruefer, Rechtsstreit, Entlassungen, Patente, Emissionen
    val unternehmen = rememberUnternehmenThemen(state, symbol, name, profile?.longName, aktie, usWert, extern, merker)
    val unternehmenMoeglich = rememberUnternehmenThemen(state, symbol, name, profile?.longName, aktie, usWert, extern, merker, pruefeLeer = false)
    var unternehmenOffen by rememberSaveable(symbol) { mutableStateOf(false) }
    // Kryptowerte: die Unterzeile des Hintergrunds sagt Finanzierungssatz und gebundenes Kapital, statt Themen zu zaehlen
    val kryptoKern by androidx.compose.runtime.produceState<String?>(null, symbol, app.tryfolio.i18n.I18n.lang) {
        value = if (type == app.tryfolio.data.AssetType.CRYPTO && (HintergrundThema.FINANZIERUNG in themen || HintergrundThema.KETTE in themen)) kryptoHintergrundKern(state, symbol) else null
    }
    var alleNews by remember(symbol) { mutableStateOf(false) }
    // Blatt einer Stimmrechtsmeldung von Investegate (5.95)
    var igMeldung by remember(symbol) { mutableStateOf<app.tryfolio.market.Investegate.Meldung?>(null) }

    // Nach unten wischen schliesst die Seite, sobald die Liste oben steht (auch an der Kopfzeile)
    val liste = rememberLazyListState()
    // Desktop ab 1200 dp Inhaltsbreite: zwei Spalten, die rechte mit eigenem Rollzustand (ui/BreitSpalten.kt)
    val zweiSpalten = zweiSpaltenAktiv()
    val listeR = rememberLazyListState()
    val rechteSchluessel = remember { HashSet<Any>() }
    val spalteFuer: (Any) -> androidx.compose.foundation.lazy.LazyListState = { k -> if (zweiSpalten && k in rechteSchluessel) listeR else liste }
    // Erster Eintrag mit Inhalt unter dem Chart: sein Abschnittstitel rueckt naeher an die Knopfzeile. Ist der Chart
    // aus dem Bild gerollt, bleibt der zuletzt gefundene gemerkt, damit beim Rollen nichts springt.
    var nachChart by remember(symbol) { mutableStateOf<Any?>(null) }
    LaunchedEffect(liste, symbol) {
        androidx.compose.runtime.snapshotFlow {
            val sichtbar = liste.layoutInfo.visibleItemsInfo
            val chart = sichtbar.firstOrNull { it.key == "chart" }
            if (chart == null) null else sichtbar.firstOrNull { it.index > chart.index && it.size > 0 }?.key
        }.collect { if (it != null) nachChart = it }
    }
    // Tipp auf die Trends-Zeile der Signale: Hintergrund und Trends aufklappen und dorthin rollen
    val trendsZeigen: () -> Unit = {
        hintergrundOffen = true
        merker.zustand<Boolean>("kern/trends") { false }.value = true
        indikatorScope.launch {
            val trendKeys = setOf("trends-kopf", "trends-kern", "trends-titel")
            val z = spalteFuer("hintergrund")
            var schritte = 0
            while (schritte++ < 80 && z.layoutInfo.visibleItemsInfo.none { it.key == "hintergrund" } && z.canScrollForward) {
                z.scrollBy(z.layoutInfo.viewportSize.height * 0.7f)
            }
            z.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "hintergrund" }?.let { z.animateScrollToItem(it.index) }
            // Die Trends laden erst, wenn der Abschnitt im Bild ist
            repeat(40) {
                z.layoutInfo.visibleItemsInfo.firstOrNull { it.key in trendKeys }?.let { z.animateScrollToItem(it.index); return@launch }
                kotlinx.coroutines.delay(100)
            }
        }
    }
    // Tipp auf eine Zeile im Block „Einschätzungen im Überblick“: zum Eintrag der Seite rollen, die Modelle klappen dabei auf
    val zuAbschnitt: (String) -> Unit = { schluessel ->
        if (schluessel == "bewertung-modelle") merker.zustand<Boolean>("kern/modelle") { false }.value = true
        indikatorScope.launch {
            val z = spalteFuer(schluessel)
            var schritte = 0
            while (schritte++ < 80 && z.layoutInfo.visibleItemsInfo.none { it.key == schluessel } && z.canScrollForward) {
                z.scrollBy(z.layoutInfo.viewportSize.height * 0.7f)
            }
            z.layoutInfo.visibleItemsInfo.firstOrNull { it.key == schluessel }?.let { z.animateScrollToItem(it.index) }
        }
    }
    val abhZustand = remember(symbol) { AbhaengigkeitenZustand() }
    // Nachrichtenliste der Seite einmal je Stand der Nachrichten gefiltert, nicht bei jedem Aufbau der Liste
    val newsListe = remember(news) { news.distinctBy { it.id } }
    val newsGemerkt = rememberGemerkteNachrichten(state)
    // Aktie exportieren (Kurzuebersicht als Bild oder PDF, Bericht als PDF), ui/ExportAktie.kt
    // [0.90] Der Export wartet auf Waage und Insider-Stand der Seite (hoechstens INSIDER_FRIST_MS ab Aufruf der Seite, Waage und Insider tragen dieselbe Frist), dann ist er auch kurz nach dem Oeffnen vollstaendig
    val waageBereitExport = merker.zustand<Boolean>(WAAGE_BEREIT_SCHLUESSEL) { false }
    val exportWartet = aktie && !extern
    val aktienExport = rememberAktienExport(state, symbol, name, bereit = {
        if (exportWartet) kotlinx.coroutines.withTimeoutOrNull(INSIDER_FRIST_MS + 3_000L) { androidx.compose.runtime.snapshotFlow { waageBereitExport.value }.first { it } }
    }) {
        ExportEingang(quote, profile, news, merker.zustand<app.tryfolio.engine.BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }.value, type)
    }
    val dismiss = rememberSwipeDownDismiss(onBack)
    // Am Seitenanfang aktualisiert Ziehen nach unten (Kurs, Profil, Chart); die Seite schliesst sich nur am Kopf mit dem Pfeil
    var neuLaedt by remember(symbol) { mutableStateOf(false) }
    val neuLaden: () -> Unit = {
        if (!neuLaedt) {
            neuLaedt = true
            indikatorScope.launch {
                try {
                    runCatching { state.market.refreshOne(symbol, 0L) }
                    runCatching { state.profilNeuLaden(symbol) }.getOrNull()?.let { profile = it; profilStand = null }
                    if (eigenVon <= 0 && !veraltet) runCatching { state.series(symbol, range) }.getOrNull()?.takeIf { it.candles.isNotEmpty() }?.let { series = it; serieStand = null }
                } finally { neuLaedt = false }
            }
        }
    }
    Scaffold(
        // Wie in 0.80 am ganzen Blatt, nicht nur an der Kopfzeile: die Liste liegt mit ihrem Wisch darunter
        modifier = Modifier.sheetDismiss(dismiss) { !liste.canScrollBackward },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { NamenText(name, style = MaterialTheme.typography.titleMedium) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) } },
                actions = {
                    // Notiz und Preisalarm (5.92) als Symbole links neben dem Plus; gefuellt, wenn es eine Notiz bzw.
                    // aktive Alarme gibt
                    if ((aktie || type == app.tryfolio.data.AssetType.ETF || type == app.tryfolio.data.AssetType.CRYPTO) && !extern) Box {
                        KopfSymbol(Icons.Outlined.FileDownload, app.tryfolio.i18n.ExportTexte.t("symbol")) { aktienExport.menue.value = true }
                        AktienExportMenue(aktienExport)
                    }
                    val notizDa = account.notizen[symbol].orEmpty().isNotBlank()
                    KopfSymbol(if (notizDa) Icons.Filled.EditNote else Icons.Outlined.EditNoteLeer, if (notizDa) S.notiz else S.notizHinzufuegen) { notizSheet = true }
                    val alarme = account.alerts.count { it.symbol == symbol && it.ausgeloestAm == 0L }
                    KopfSymbol(
                        if (alarme > 0) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone,
                        if (alarme > 0) S.bwPreisalarmZahl(alarme) else S.bwPreisalarm,
                    ) { alertSheet = true }
                    val watched = symbol in account.watchlist
                    Box(
                        Modifier
                            .padding(end = 5.dp)
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { state.watchTippen(symbol) }
                            .semantics { contentDescription = if (account.weitereListen.isNotEmpty()) S.wllWaehlen else if (watched) S.removeFromWatchlist else S.addToWatchlist },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (watched) CheckMark(size = 15.dp)
                            else PlusGlyph(size = 15.dp, color = MaterialTheme.colorScheme.onSurface, stroke = 2.dp)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
      // [0.84] Die Aktionsleiste liegt ohne eigene Flaeche ueber der Liste; die Liste haelt unten Platz frei (Wunsch 29.11.)
      val mitLeiste = position != null || type.directlyTradable || type.devisenHandel
      Box(Modifier.padding(padding).fillMaxSize()) {
       CompositionLocalProvider(LocalSeitenQuellen provides seitenQuellen) {
        val spaltenAbstand = androidx.compose.foundation.layout.PaddingValues(bottom = if (mitLeiste) 80.dp else 0.dp)
        val inhalt: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {

            item(key = "kopf", contentType = "kopf") {
                // Der Wert am Fadenkreuz wird erst hier gelesen: Beim Ziehen entsteht nur dieser Kopf neu.
                val selected = scrub
                val shownPrice = selected?.close ?: anzeigePreis
                val diff = if (reference > 0) shownPrice - reference else 0.0
                val diffPct = if (reference > 0) diff / reference * 100.0 else 0.0
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        InstrumentLogo(symbol, name, size = 48, info = info)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(typeLabel(type), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            NamenText(name, style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(if (anzeigePreis > 0) kf.preis(shownPrice) else "–", style = MaterialTheme.typography.displayMedium,
                            modifier = Modifier.waehrungWechsel(kursTippen))
                        Spacer(Modifier.width(12.dp))
                        // Ohne Bezugskurs (nie geoeffnet, kein Netz) steht ein Strich statt einer falschen Null
                        if (reference > 0) ChangeValue(
                            change = diff,
                            text = if (absoluteChange) kf.aenderung(abs(diff)) else Fmt.pct(abs(diffPct)),
                            colored = false,
                            style = MaterialTheme.typography.titleSmall,
                            triangleWidth = 10.dp,
                            modifier = Modifier
                                .textKlick(8.dp) { absoluteChange = !absoluteChange }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        ) else Text("–", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                    }
                    // Am Fadenkreuz auch die eigenen Geschaefte dieses Tages
                    val amTag = if (selected != null && markenAn) EigeneMarken.amTag(eigene.marken, selected.t, tagVon) else emptyList()
                    // [0.88] Statuszeile einzeilig: passt "öffnet ... · vorbörslicher Kurs" nicht in eine Zeile, entfaellt der Zusatz
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val zeilenMesser = androidx.compose.ui.text.rememberTextMeasurer()
                    val zeilenStil = MaterialTheme.typography.bodySmall
                    val hoursEinzeilig = if (hoursMitNacht == hoursBasis) hoursMitNacht else {
                        val breite = constraints.maxWidth
                        if (zeilenMesser.measure(hoursMitNacht, zeilenStil, softWrap = false).size.width <= breite) hoursMitNacht else if (zeilenMesser.measure(hoursText, zeilenStil, softWrap = false).size.width <= breite) hoursText else hoursBasis
                    }
                    Text(
                        // Kein Hinweis auf vor- oder nachboerslichen Handel, gehandelt wird ueber den ganzen Tag
                        selected?.let { s ->
                            (listOf(Fmt.dateTime(s.t)) + amTag.map { S.kcMarke(it.art.name, Fmt.qty(it.stueck), kf.geld(it.betrag), if (kf.paar && it.kurs > 0) Fmt.paarKurs(1.0 / it.kurs) else kf.preis(it.kurs)) }).joinToString("  ")
                        } ?: if (eigen) zeitraumText(eigenVon, eigenBis) else if (altKurs != null && kopfZeige != app.tryfolio.engine.ChartStart.KopfZeige.NICHTS) standText(altKurs.abgerufen) else hoursEinzeilig,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // Der Stand eines gemerkten Kurses fuehrt per Tipp zu den Datenquellen
                        modifier = (if (altKurs != null && selected == null && !eigen) Modifier.textKlick(0.dp) { onOpenRoute(app.tryfolio.ui.DATENQUELLEN) } else Modifier).padding(top = 2.dp),
                    )
                    }
                    // [0.88] Warum bewegt sich die Aktie: bei ungewoehnlicher Tagesbewegung eine Zeile mit dem wahrscheinlichen Anlass
                    if (aktie && !extern && selected == null && quote != null) BewegungsGrundZeile(state, symbol, quote.nativeCurrency, newsListe)
                    // Weder frischer noch gemerkter Kurs: der Grund steht da, nicht nur ein Strich
                    // Bei abgeschaltetem Yahoo steht die Ursache (mit Sprung zu den Datenquellen) darunter, nicht "Gerade kein Kurs erreichbar"
                    if (anzeigePreis <= 0 && !kursLaedt && (state.market.ohneVerbindung() || app.tryfolio.engine.Quellenwahl.erlaubt(app.tryfolio.engine.Quellenrang.Q.YAHOO))) Text(
                        app.tryfolio.i18n.Runde10cTexte.t(if (state.market.ohneVerbindung()) "of.keineVerbindung" else "of.keinKurs"),
                        style = MaterialTheme.typography.bodySmall, color = signal.warn, modifier = Modifier.padding(top = 2.dp),
                    )
                    // [0.78] Kein laufender Kurs: deutlich, mit dem Datum des letzten Stands
                    if (veraltet) {
                        Text(S.kursOhneLauf, style = MaterialTheme.typography.titleSmall, color = signal.warn, modifier = Modifier.padding(top = 8.dp))
                        Text(S.kursLetzterStand(Fmt.date(kursZeit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (nurSchluss && !veraltet) {
                        Text(app.tryfolio.i18n.KursRueckfallTexte.t("schluss", Fmt.date(kursZeit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                        if (!eigeneDatei) LaunchedEffect(kursAnbieter) {
                            val seite = when (kursAnbieter) {
                                app.tryfolio.market.TiingoKurse.NAME -> app.tryfolio.market.TiingoKurse.SEITE
                                app.tryfolio.market.TwelveDataKurse.NAME -> app.tryfolio.market.TwelveDataKurse.SEITE
                                else -> app.tryfolio.market.MassiveKurse.SEITE
                            }
                            seitenQuellen.melden(QuelleLink(kursAnbieter ?: app.tryfolio.market.MassiveKurse.NAME, seite))
                        }
                    }
                    // Eine abgeschaltete Quelle, die diese Seite betrifft (Kraken bei Krypto, EZB bei Devisen, Yahoo bei gemerktem Kurs)
                    val ausQuellen = app.tryfolio.engine.Runde11.betroffeneQuellen(type.name, quote == null) { app.tryfolio.engine.Quellenwahl.erlaubt(it) }
                    if (ausQuellen.isNotEmpty()) QuellenAusHinweis(ausQuellen, onOpenRoute, Modifier.padding(top = 2.dp))
                    // Kurs von Finnhub (laufend, Rueckfall hinter Yahoo) oder Wechselkurs der EZB: Herkunft im Quellenanhang
                    if (kursQuote?.exchange == app.tryfolio.market.FinnhubKurse.NAME) LaunchedEffect(Unit) {
                        seitenQuellen.melden(QuelleLink(app.tryfolio.market.FinnhubKurse.NAME, app.tryfolio.market.FinnhubKurse.SEITE))
                    }
                    // Kurs aus den Quellen ohne Schluessel (Kraken, Binance, Frankfurter): Herkunft im Quellenanhang
                    val freiName = kursQuote?.exchange?.takeIf { it == app.tryfolio.market.FrankfurterKurse.NAME || app.tryfolio.market.KryptoFreiKurse.anbieterZu(it) != null }
                    if (freiName != null) LaunchedEffect(freiName) {
                        val anbieter = app.tryfolio.market.KryptoFreiKurse.anbieterZu(freiName)
                        seitenQuellen.melden(QuelleLink(
                            app.tryfolio.i18n.KursRueckfallTexte.t("name." + freiName.lowercase()),
                            anbieter?.seite ?: app.tryfolio.market.FrankfurterKurse.SEITE,
                        ))
                    }
                    if (kursQuote?.exchange == app.tryfolio.market.EzbKurse.NAME) LaunchedEffect(Unit) {
                        seitenQuellen.melden(QuelleLink(if (app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) "EZB" else "ECB", app.tryfolio.market.EzbKurse.SEITE))
                    }
                    // Kurse oder Luecken aus einer eigenen Kursdatei: Herkunft im Quellenanhang
                    if (eigeneDatei || app.tryfolio.market.EigeneKurse.hat(symbol)) {
                        LaunchedEffect(Unit) { seitenQuellen.melden(QuelleLink(app.tryfolio.i18n.KursDateiTexte.t("quelle"))) }
                    }
                    // Antwortet die Kursquelle eines Moskauer Werts mehrfach nicht, steht einmal ein ruhiger Hinweis da
                    if (extern && (price <= 0 || candles.isEmpty()) && state.market.quelleAntwortetNicht(symbol)) Text(
                        S.kursquelleAntwortetNicht, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            item(key = "chart", contentType = "chart") {
                RangeSelector(
                    ranges = Range.entries,
                    selected = if (eigen) null else range,
                    onSelect = { range = it; rangeGewaehlt = true; eigenVon = 0L; eigenBis = 0L; scrub = null },
                    // [0.83] Abstand Kursblock zur Leiste und Leiste zur Kurve je etwa 22 dp (Tippflaeche der Tabs 36 dp hoch)
                    modifier = Modifier.padding(horizontal = 8.dp),
                    mindestHoehe = 36.dp,
                    trailing = { ZeitraumKnopf(aktiv = eigen) { zeitraumWahl = true } },
                )
                val mitIndikatoren = if (eigen) eigenBis - eigenVon >= 20 else range != Range.D1 && range != Range.W1
                val ind = if (mitIndikatoren && indOffen) indikatoren else emptySet()
                val reihen = remember(tagesreihe) { tagesreihe?.let { IndikatorReihen.aus(it) } }
                val faktor = if (reihen != null && candles.isNotEmpty() && reihen.letzterKurs > 0) candles.last().close / reihen.letzterKurs else 1.0
                val dk = LocalSignal.current.dark
                val ueberlagerung = remember(candles, reihen, ind, faktor, dk) {
                    if (reihen == null) emptyList() else listOfNotNull(
                        if ("bb" in ind) Indikatoren.aufChart(candles, reihen.bbOben, faktor) to indFarbe(BOLLINGER_FARBE, dk).copy(alpha = 0.7f) else null,
                        if ("bb" in ind) Indikatoren.aufChart(candles, reihen.bbUnten, faktor) to indFarbe(BOLLINGER_FARBE, dk).copy(alpha = 0.7f) else null,
                        if ("sma50" in ind || "kreuz" in ind) Indikatoren.aufChart(candles, reihen.sma50, faktor) to indFarbe(SMA50_FARBE, dk) else null,
                        if ("sma200" in ind || "kreuz" in ind) Indikatoren.aufChart(candles, reihen.sma200, faktor) to indFarbe(SMA200_FARBE, dk) else null,
                        if ("ichimoku" in ind) Indikatoren.aufChart(candles, reihen.ichimokuA, faktor) to indFarbe(ICHIMOKU_FARBE, dk).copy(alpha = 0.55f) else null,
                        if ("ichimoku" in ind) Indikatoren.aufChart(candles, reihen.ichimokuB, faktor) to indFarbe(ICHIMOKU_FARBE, dk).copy(alpha = 0.55f) else null,
                        if ("ichimoku" in ind) Indikatoren.aufChart(candles, reihen.ichimokuKijun, faktor) to indFarbe(ICHIMOKU_FARBE, dk) else null,
                    )
                }
                // Parabolic SAR als einzelne Punkte, unter dem Kurs im Aufwaertstrend und darueber im Abwaertstrend; nur an den Tagen
                // mit Wert (eine Linie ueber die Luecken zeichnete lange waagerechte Stufen, Runde 8b, 969)
                val sarPunkte = remember(candles, reihen, ind, faktor, dk) {
                    if (reihen == null || "sar" !in ind) emptyList() else listOf(reihen.sarUnten, reihen.sarOben).map { m ->
                        app.tryfolio.engine.Runde8bLogik.aufChartTage(candles.map { it.t }, m, faktor) to indFarbe(SAR_FARBE, dk)
                    }
                }
                val grau = MaterialTheme.colorScheme.onSurfaceVariant
                // Ohne Einstand (steht bei der Position); Orders, Alarme und KO-Schwellen zeichnet der Chart dezent
                val kursLinien = if (!markenAn) emptyList() else eigene.linien.filter { it.art != EigeneMarken.LinienArt.EINSTAND }.map { l ->
                    val farbe = when (l.art) {
                        EigeneMarken.LinienArt.EINSTAND -> grau
                        EigeneMarken.LinienArt.LIMIT -> Kategorie.farbe(2)
                        EigeneMarken.LinienArt.ALARM -> signal.warn
                        EigeneMarken.LinienArt.STOPP, EigeneMarken.LinienArt.KO -> signal.down
                    }
                    KursLinie(l.preis, (if (l.ziel) app.tryfolio.i18n.Runde8aTexte.t("ch.ziel") else S.kcLinie(l.art.name)) + " " + kf.preis(l.preis), farbe)
                }
                val eigeneKursMarken = if (!markenAn) emptyList() else eigene.marken.map { m ->
                    when (m.art) {
                        EigeneMarken.Art.KAUF -> KursMarke(m.t, signal.up, 1)
                        EigeneMarken.Art.VERKAUF -> KursMarke(m.t, signal.down, -1)
                        EigeneMarken.Art.DIVIDENDE -> KursMarke(m.t, grau, 0)
                    }
                }
                // Kreuzen der 50- und 200-Tage-Linie als Raute auf dem Kurs: Golden Cross gruen, Death Cross rot
                val kursMarken = if ("kreuz" in ind && reihen != null) {
                    eigeneKursMarken + reihen.kreuzungen.map { (tag, auf) -> KursMarke(tag * 86_400_000L + 43_200_000L, if (auf) signal.up else signal.down, KursMarke.KREUZ) }
                } else eigeneKursMarken
                // Auf der Zeichenflaeche bewegt Ziehen nur den Cursor, die Seite schliesst sich dort nie
                val logAn = remember(range, candles) { app.tryfolio.engine.PreisSkala.logAktiv(range, candles) }
                var logHinweis by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth().height(210.dp).wischSperre()) {
                    // Wechsel auf eine andere Reihe: die alte blendet aus, die neue ein (nur der Kurs, ohne Beigaben)
                    val abloeseReihe = ablose
                    if (abloeseReihe != null) {
                        val achseAlt = remember(abloeseReihe, range) { dayAxis(range, abloeseReihe.dayStart, abloeseReihe.dayEnd, abloeseReihe.candles, if (System.currentTimeMillis() > abloeseReihe.dayEnd) System.currentTimeMillis() else 0L, symbol) }
                        PriceChart(
                            candles = abloeseReihe.candles,
                            modifier = Modifier.fillMaxWidth().height(210.dp).graphicsLayer { alpha = 1f - blende },
                            baseline = if (reference > 0) reference else null,
                            domain = if (eigen || veraltet || fremdReihe) null else achseAlt,
                            padOben = 8.dp,
                            mindestAnteil = if (range == Range.D1) TAGES_MINDEST_ANTEIL else 0.0,
                            logSkala = app.tryfolio.engine.PreisSkala.logAktiv(range, abloeseReihe.candles),
                        )
                    }
                    PriceChart(
                        candles = candles,
                        modifier = Modifier.fillMaxWidth().height(210.dp).graphicsLayer { alpha = if (ablose != null) blende else 1f },
                        laedt = serieLaedt,
                        baseline = if (reference > 0) reference else null,
                        onScrub = { scrub = it },
                        domain = domain,
                        overlays = ueberlagerung,
                        punkte = sarPunkte,
                        linien = kursLinien,
                        marken = kursMarken,
                        preisText = { kf.preis(it) },
                        padOben = 8.dp,
                        mindestAnteil = if (range == Range.D1) TAGES_MINDEST_ANTEIL else 0.0,
                        logSkala = logAn,
                        onLogTipp = { logHinweis = !logHinweis },
                        ereignisse = ereignisIndex,
                        onEreignisTipp = { idx -> ereignisBlatt = ereignisAuswahl(idx, candles.map { it.t }, ereignisIndex.orEmpty(), emptyMap()) },
                    )
                    ChartCrosshair(
                        candles = candles,
                        selected = scrub,
                        color = signal.line,
                        baseline = if (reference > 0) reference else null,
                        modifier = Modifier.fillMaxWidth().height(210.dp),
                        domain = domain,
                        overlays = ueberlagerung,
                        punkte = sarPunkte,
                        linien = kursLinien,
                        padOben = 8.dp,
                        mindestAnteil = if (range == Range.D1) TAGES_MINDEST_ANTEIL else 0.0,
                        logSkala = logAn,
                    )
                }
                // [0.86] Tipp auf "log." erklaert die Achse kurz, verschwindet nach einigen Sekunden
                if (logAn && logHinweis) {
                    LaunchedEffect(logHinweis) { delay(7000); logHinweis = false }
                    Text(app.tryfolio.i18n.LogSkalaTexte.t("erklaer"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp))
                }
                // Gespeicherter Chart: die Zeit des Stands steht unter dem Chart, nicht im Bild (dort lag sie auf dem Hoechstkurs, 2545)
                // Nennt die Zeile unter dem Kurs schon denselben Stand, steht er hier nicht noch einmal (3303, 3310)
                // [0.84] Keine Zeile "Stand" unter dem Chart (Wunsch 29.11.)
                serieStand?.takeIf { false }?.let {
                    val kopfStand = if (altKurs != null && scrub == null && !eigen) standText(altKurs.abgerufen) else null
                    if (standText(it) != kopfStand || serieLaedt) Text(standText(it) + (if (serieLaedt) PUNKT + app.tryfolio.i18n.SchnellerStandTexte.t("laedt") else ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, top = 2.dp))
                }
                // Eigene Reihe aus einem Import: sagen, woher sie kommt und bis wann sie reicht
                if (fremdReihe) app.tryfolio.engine.ImportIntraday.info(symbol)?.let { inf ->
                    Text(
                        app.tryfolio.i18n.ImportTexte.t("intra.reihe", Fmt.date(inf.bis)), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 2.dp),
                    )
                    LaunchedEffect(Unit) { seitenQuellen.melden(QuelleLink(app.tryfolio.i18n.ImportTexte.t("intra.quelle"))) }
                }
                // Im 1T-Chart bei frueher Vorboerse / kurzer Tagesabdeckung eine klare Zeitachse zeigen, damit die Kurve nicht abgeschnitten wirkt
                val frueherTag = domain != null && domain.second > domain.first && candles.size >= 2 &&
                    domain.anteil(candles.last().t) < 0.65f
                // [0.84] Keine Zeitachse unter dem Chart (Wunsch 29.11.)
                if (false && frueherTag) {
                    PriceChartRand(
                        candles = candles,
                        domain = domain,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    )
                }
                // Keine Kurse geladen: eigene Kursdatei einlesen
                if (!serieLaedt && candles.isEmpty()) {
                    // Auch ohne Kurse im Zeitraum steht ein Satz da, nicht nur eine leere Flaeche (Runde 8b, 995)
                    Text(
                        when (app.tryfolio.engine.Runde12.grund(state.market.ohneVerbindung(), app.tryfolio.engine.Quellenwahl.hauptquelleAus())) {
                            app.tryfolio.engine.Runde12.Grund.NETZ -> app.tryfolio.i18n.Runde10cTexte.t("of.verlaufOffline")
                            app.tryfolio.engine.Runde12.Grund.QUELLE_AUS -> app.tryfolio.i18n.Runde12Texte.t("of.verlaufAus", app.tryfolio.i18n.Runde12Texte.quelleName(app.tryfolio.engine.Quellenrang.Q.YAHOO))
                            app.tryfolio.engine.Runde12.Grund.UNBEKANNT -> app.tryfolio.i18n.Runde8bTexte.t("ch.leer")
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    KursdateiLink(kursdateiEinlesen)
                }
                if (ind.isNotEmpty() && reihen != null) {
                    if ("rsi" in ind) {
                        RsiPanel(
                            candles, remember(candles, reihen) { Indikatoren.aufChart(candles, reihen.rsi) }, MaterialTheme.colorScheme.onSurface,
                            Modifier.fillMaxWidth().height(64.dp).padding(top = 2.dp), domain = domain, titel = S.chartIndikatorName("rsi"),
                        )
                    }
                    if ("stoch" in ind) {
                        RsiPanel(
                            candles, remember(candles, reihen) { Indikatoren.aufChart(candles, reihen.stochK) }, indFarbe(STOCH_FARBE, dk),
                            Modifier.fillMaxWidth().height(64.dp).padding(top = 2.dp), domain = domain, grenzen = listOf(20.0, 80.0), titel = S.chartIndikatorName("stoch"),
                        )
                    }
                    if ("macd" in ind) {
                        MacdPanel(
                            candles,
                            remember(candles, reihen) { Indikatoren.aufChart(candles, reihen.macd) },
                            remember(candles, reihen) { Indikatoren.aufChart(candles, reihen.macdSignal) },
                            remember(candles, reihen) { Indikatoren.aufChart(candles, reihen.macdHist) },
                            Modifier.fillMaxWidth().height(64.dp).padding(top = 2.dp), domain = domain, titel = S.chartIndikatorName("macd"),
                        )
                    }
                    if ("atr" in ind) {
                        LinienPanel(
                            candles, remember(candles, reihen) { Indikatoren.aufChart(candles, reihen.atr) }, indFarbe(ATR_FARBE, dk),
                            Modifier.fillMaxWidth().height(56.dp).padding(top = 2.dp), domain = domain, beschreibung = "ATR", titel = S.chartIndikatorName("atr"),
                            wertFormat = { Fmt.num(it, 2) },
                        )
                    }
                    if ("obv" in ind && reihen.obv.isNotEmpty()) {
                        LinienPanel(
                            candles, remember(candles, reihen) { Indikatoren.aufChart(candles, reihen.obv) }, indFarbe(OBV_FARBE, dk),
                            Modifier.fillMaxWidth().height(56.dp).padding(top = 2.dp), domain = domain, beschreibung = "OBV", titel = S.chartIndikatorName("obv"),
                            wertFormat = { Fmt.compact(it) },
                        )
                    }
                }
                // Kleiner Knopf „Indikatoren“ links unter dem Chart; aufgeklappt folgen die Namen aller zehn zum Ein- und
                // Ausschalten, rechts der Weg zum erweiterten Chart. Bei 1T und 1W zeichnet der Chart keine Indikatoren;
                // die Namen stehen dann gedaempft mit Hinweis da
                // Unter der Schrift der Knoepfe liegt nur leere Tippflaeche. Solange nichts aufgeklappt ist, zaehlt sie
                // nicht zur Hoehe der Zeile, damit der naechste Abschnitt dicht anschliesst; 4 dp unter der Schrift bleiben.
                val knopfMesser = androidx.compose.ui.text.rememberTextMeasurer()
                val knopfStil = MaterialTheme.typography.labelSmall
                val knopfDichte = androidx.compose.ui.platform.LocalDensity.current
                val knopfLeer = remember(knopfStil, knopfDichte) {
                    with(knopfDichte) { ((48.dp.roundToPx() - knopfMesser.measure("Ag", knopfStil).size.height) / 2 - 2.dp.roundToPx()).coerceAtLeast(0) }
                }
                val knopfZeileZu = !(sigOffen || vglOffen || indOffen)
                ZeileMitUmbruch(
                    Modifier.fillMaxWidth()
                        .layout { messbar, grenzen ->
                            val p = messbar.measure(grenzen)
                            val weg = if (knopfZeileZu) knopfLeer else 0
                            layout(p.width, (p.height - weg).coerceAtLeast(0)) { p.place(0, 0) }
                        }
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                ) {
                    IndikatorKnopf(indOffen, { indOffen = !indOffen })
                    if (signale != null) { SignaleKnopf(state, symbol, signale, sigOffen) { sigOffen = !sigOffen } }
                    else if ((aktie && !extern) || rohstoff != null) {
                        // Ohne Signale bleibt der Knopf an seinem Platz, die Zeile sieht bei jeder Aktie gleich aus; bei Rohstoffen
                        // klappt er die Signale aus dem Kurs auf
                        Row(
                            Modifier.textKlick(4.dp) { sigOffen = !sigOffen }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                S.sigTitel, style = MaterialTheme.typography.labelSmall, color = if (sigOffen) MaterialTheme.colorScheme.onSurface else grau,
                                fontWeight = if (sigOffen) androidx.compose.ui.text.font.FontWeight.SemiBold else null, maxLines = 1, softWrap = false,
                            )
                        }
                    }
                    Row(
                        Modifier.textKlick(4.dp) { vglOffen = !vglOffen }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            S.rvKnopf, style = MaterialTheme.typography.labelSmall, color = if (vglOffen) MaterialTheme.colorScheme.onSurface else grau,
                            fontWeight = if (vglOffen) androidx.compose.ui.text.font.FontWeight.SemiBold else null, maxLines = 1, softWrap = false,
                        )
                    }
                    Row(
                        Modifier.textKlick(4.dp) { onOpenRoute("chart/$symbol") }
                            .heightIn(min = 48.dp).padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(S.chartProfi, style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1)
                    }
                }
                if (sigOffen && markerLaedt) InsiderLadezeile()
                if (sigOffen) signale?.let { SignaleListe(state, symbol, isin, name, quote, profile, it, usWert, euInsider, seite, type == app.tryfolio.data.AssetType.CRYPTO, onTrends = if (HintergrundThema.TRENDS in themen) trendsZeigen else null, onOpenRoute = onOpenRoute) }
                if (sigOffen && signale == null && aktie && !extern && !markerLaedt) Text(
                    S.sigKeine, style = MaterialTheme.typography.bodySmall, color = grau,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
                if (sigOffen && signale == null) rohstoff?.let { RohstoffSignaleListe(state, symbol, it) }
                if (vglOffen) RueckblickEingebettet(state, symbol, name)
                if (indOffen) IndikatorNamen(indikatoren, ::indikatorUmschalten, Modifier.fillMaxWidth().padding(horizontal = 14.dp), imChart = mitIndikatoren)
                if (indGezeigt) {
                    if (reihen == null) Text(
                        S.toolLoading, style = MaterialTheme.typography.bodySmall, color = grau,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) else IndikatorDeutung(
                        reihen.deutungen, indikatoren, Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp), bilanzen = bilanzen,
                        kerzenRoute = reihen.kerzenMarke?.let { ChartSprung.route(symbol, it) }, onRoute = onOpenRoute,
                        kerzenText = reihen.kerzenMarke?.let { S.kzImChart(S.kzName(it.muster), Fmt.date(it.bisTag * 86_400_000L + 43_200_000L)) }.orEmpty(),
                    )
                }
                // Gesamtrichtung unter dem gewaehlten Indikator
                if (indOffen) reihen?.regime?.let { TrendregimeZeile(it) }
                if (indOffen) reihen?.gesamt?.let { GesamtRichtung(it, Modifier.padding(horizontal = 20.dp)) }
            }

            // Indizes und ETFs: Heatmap der Komponenten direkt unter Chart und Knopfzeile (Flaeche = Gewicht, Farbe = Tagesaenderung)
            if (type == app.tryfolio.data.AssetType.ETF || type == app.tryfolio.data.AssetType.INDEX) {
                item(key = "komponenten-heatmap", contentType = "heatmap") {
                    KomponentenHeatmap(
                        state, symbol, merker, etf = type == app.tryfolio.data.AssetType.ETF,
                        onFinder = { finderEtfOeffnen(symbol, kurzName(symbol, name)); onOpenRoute(AKTIENFINDER_ROUTE) },
                        onRoute = onOpenRoute,
                    ) { onOpenRoute("instrument/$it") }
                }
            }

            // Deine Position (falls gehalten) mit Einstand, Haltedauer und Sparplan, darunter eine vorhandene Notiz und
            // offene Orders dieses Werts. Preisalarm und Notiz stehen seit 5.92 als Symbole in der Kopfzeile, der
            // Sparplan ohne Position wieder als schwebender Knopf neben Kaufen.
            item(key = "position-aktionen") { AbschnittNah(nachChart == "position-aktionen") {
                if (position != null) {
                    SectionHeader(S.yourPosition)
                    val seit = position.position.openedAt.takeIf { it > 0 }
                    StatPages(
                        statPages(
                            listOf(
                                // Devisenpaar: was man haelt und was es gekostet hat („110 USD“, „100 €“), kein Stueck
                                *(app.tryfolio.engine.Runde2Logik.devisenWaehrung(symbol)?.let { w ->
                                    arrayOf(
                                        app.tryfolio.i18n.Runde2Texte.t("fx.haelst") to "${Fmt.num(position.qty, 2)} $w",
                                        // [7b] in Euro, wie getauscht wurde: in der Fremdwaehrung stuende neben der Menge ein zweiter, fast gleicher Betrag
                                        app.tryfolio.i18n.Runde2Texte.t("fx.gezahlt") to Fmt.euroFest(position.qty * position.position.avgPrice),
                                        // [0.81] Kurs, zu dem getauscht wurde
                                        app.tryfolio.i18n.Runde4Texte.t("fx.einstand") to Fmt.kursJe(symbol, position.position.avgPrice),
                                    )
                                } ?: arrayOf(
                                    S.quantity to "${Fmt.qty(position.qty)} ${S.pieces}",
                                    S.avgPrice to kf.preis(position.position.avgPrice * kaufFaktor(position.position)),
                                )),
                                seit?.let { S.p1SeitKauf to Fmt.date(it) },
                                S.value to (if (app.tryfolio.engine.Runde2Logik.devisenWaehrung(symbol) != null) Fmt.euroFest(position.value) else kf.geld(position.value)),
                                S.result to (kaufFaktor(position.position) * position.position.invested).let { inv ->
                                    val gewinn = position.value - inv
                                    "${kf.geldMitVorzeichen(gewinn)}  ${Fmt.signedPct(if (inv != 0.0) gewinn / kotlin.math.abs(inv) * 100.0 else 0.0)}"
                                },
                            ),
                            perPage = 5,
                        )
                    )
                    // Wert und Ergebnis stammen aus dem gemerkten Kurs: der Stand steht dabei
                    altKurs?.let { Text(standText(it.abgerufen), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
                    // [0.81] Die Kaufgebuehr steckt nicht im Ergebnis, nur im Guthaben
                    app.tryfolio.engine.Posten.von(position.position).sumOf { it.fee }.takeIf { it > 0.0 }?.let { KeyValueRow(app.tryfolio.i18n.Rest081Texte.t("pos.gebuehr"), kf.geld(it)) }
                    // Unten steht bei gehaltener Position Verkaufen statt Sparplan: der Sparplan bleibt hier erreichbar
                    if (type.directlyTradable && !veraltet) ActionLineWide(S.savingsPlan) { planSheet = true }
                }
                NotizZeile(account.notizen[symbol].orEmpty()) { notizSheet = true }
                OffeneOrdersKurz(
                    account.orders.filter { it.status == app.tryfolio.data.OrderStatus.OPEN && it.symbol == symbol && it.derivative == null },
                ) { onOpenRoute("orders") }
            } }

            // Anlage-These mit Prueftermin (seit 5.91)
            account.thesen[symbol]?.let { t ->
                item(key = "these") { AbschnittNah(nachChart == "these") { TheseKarte(state, symbol, t, gehalten = position != null) { sheet = Side.SELL } } }
            }

            // Lader von Chancen und Risiken ohne Inhalt (Zeilen weiter unten in chancenAbschnitt); steht oben vor dem Block
            // „Einschätzungen im Überblick“, damit die Waage schon bereitliegt, wenn der Block sie braucht (der Lader zeichnet nichts)
            if ((aktie || etf) && (!extern || profile != null)) {
                item(key = "chancen-lader", contentType = "lader") {
                    ChancenUndRisiken(
                        state, symbol, isin, quote, profile, news, aktie = aktie, usWert = usWert,
                        mitOptionen = usWert || aktie, seite = seite, ziel = ziel, signale = signale, merker = merker, insiderBereit = insiderBereit, onNews = { openNews = it },
                    )
                }
            }

            // [0.81] Signale: je Quelle eine Zeile mit Einstufung (Modelle, Analysten, Levermann, Insider, Waage)
            // Gerüst steht auch vor dem Profil da (Zeilen mit Platzhalter), die Einstufungen kommen nach
            if (aktie && !extern) item(key = "signale-block", contentType = "karte") {
                AbschnittNah(nachChart == "signale-block") {
                    SignaleBlock(state, symbol, name, quote, profile, seite, merker, signale?.insider, zuAbschnitt, insiderMoeglich = insiderQuelle, insiderBereit = insiderBereit)
                }
            }

            if (description.isNotBlank()) {
                item(key = "beschreibung") { AbschnittNah(nachChart == "beschreibung") {
                    // Ohne Pfeil an der Ueberschrift; ein kleiner Pfeil am Ende des gekuerzten Texts zeigt, dass er
                    // aufklappt (5.92)
                    SectionHeader(S.information, onClick = { showAll = !showAll })
                    // Fremdsprachiger Text und DeepL-Schluessel unter Zugaenge: ein Knopf uebersetzt den Text (je Text gemerkt)
                    val appSprache = if (settings.sprache == Lang.DE) "de" else "en"
                    val ziel = if (settings.sprache == Lang.DE) "DE" else "EN-US"
                    val uebersetzbar = settings.keyDeepl.isNotBlank() && beschreibung.sprache != appSprache
                    var uebersetzt by remember(symbol, description, ziel) { mutableStateOf<String?>(state.beschreibungUebersetzt(description, ziel)) }
                    var zeigeUebersetzt by remember(symbol, description, ziel) { mutableStateOf(uebersetzt != null) }
                    var uebersetzFehler by remember(symbol, description, ziel) { mutableStateOf(false) }
                    var uebersetzLaeuft by remember(symbol, description, ziel) { mutableStateOf(false) }
                    GekuerzterText(if (uebersetzbar && zeigeUebersetzt) uebersetzt ?: description else description, showAll) { showAll = !showAll }
                    if (uebersetzbar) {
                        UebersetzenKnopf(
                            when {
                                uebersetzFehler -> S.uebersetzenFehler
                                zeigeUebersetzt -> S.uebersetzenOriginal
                                else -> S.uebersetzen
                            },
                        ) {
                            if (uebersetzLaeuft) return@UebersetzenKnopf
                            if (zeigeUebersetzt) { zeigeUebersetzt = false; return@UebersetzenKnopf }
                            uebersetzFehler = false
                            if (uebersetzt != null) { zeigeUebersetzt = true; return@UebersetzenKnopf }
                            uebersetzLaeuft = true
                            indikatorScope.launch {
                                val t = state.beschreibungUebersetzen(description, ziel)
                                if (t == null) uebersetzFehler = true else { uebersetzt = t; zeigeUebersetzt = true }
                                uebersetzLaeuft = false
                            }
                        }
                    }
                    // Wikipedia verlangt Nennung mit Titel, Lizenz (Link auf den Lizenztext), Link auf den Artikel und den Hinweis
                    // auf die Kuerzung (CC BY-SA): Sie steht im Quellenanhang am Seitenende
                    if (fromWiki) QuellenMelden(*WikiQuellen.artikel(beschreibung.artikel).toTypedArray())
                    // Voller Artikel in der App (eigenes Blatt), in der Sprache des gezeigten Textes; der Browser steht unten im Blatt
                    if (fromWiki && beschreibung.artikel.isNotBlank()) {
                        var artikelOffen by rememberBlattOffen("InstrumentScreen:artikelBlatt#1")
                        ActionLineWide(app.tryfolio.i18n.WikiArtikelTexte.t("lesen")) { artikelOffen = true }
                        if (artikelOffen) WikiArtikelBlatt(state, beschreibung.artikel) { artikelOffen = false }
                    }
                } }
            }

            // ETFs: was drinsteckt und wie viel davon im eigenen Depot landet
            if (type == app.tryfolio.data.AssetType.ETF) {
                item(key = "etf-durchschau-lader", contentType = "lader") { AbschnittNah(nachChart == "etf-durchschau-lader") { EtfDurchschauKarte(state, symbol, merker, onOpenRoute) } }
                etfDurchschauAbschnitt(merker)
            }
            // Indizes: Komponenten mit Gewicht, Tagesaenderung und Beitrag zur Bewegung
            if (type == app.tryfolio.data.AssetType.INDEX) {
                item(key = "index-komponenten-lader", contentType = "lader") { AbschnittNah(nachChart == "index-komponenten-lader") { IndexKomponentenKarte(state, symbol, merker) { onOpenRoute("instrument/$it") } } }
                indexKomponentenAbschnitt(merker)
            }
            // Abstand zum Index (0.78): Meldungen von US-Indexfonds an die SEC; ohne Meldung zum Kuerzel bleibt der Abschnitt weg
            if (type == app.tryfolio.data.AssetType.ETF) item(key = "etf-abstand") { AbschnittNah(nachChart == "etf-abstand") { EtfAbstandKarte(state, symbol) } }
            // Tracking Difference (5.94): ohne freie Indexrenditen nicht selbst rechenbar, daher die Seite von extraETF in der
            // App. Zeigt die Abstand-Karte schon den Abstand zum Index aus SEC-Daten, entfaellt die Zeile.
            if (type == app.tryfolio.data.AssetType.ETF && isin.length == 12 &&
                AbstandLader.gespeichert()?.let { app.tryfolio.engine.IndexAbstand.fuer(it, symbol) } == null
            ) item(key = "etf-td") {
                var tdOffen by remember(symbol) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(S.etfTdHinweis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                    QuellenZeile(S.etfTdLink, onClick = { tdOffen = true })
                }
                if (tdOffen) NewsSheet(
                    MarketApi.NewsItem(title = S.etfTdLink, link = "https://extraetf.com/de/etf-profile/$isin?tab=td", published = 0L, source = "extraETF"),
                    onDismiss = { tdOffen = false }, actionsTop = true,
                )
            }

            // Rohstoffe und Rohstoff-ETCs: was es ist, was den Preis bewegt, wie man anlegt
            app.tryfolio.engine.Rohstoffe.schluessel(symbol)?.let { k ->
                item(key = "rohstoff") { AbschnittNah(nachChart == "rohstoff") { RohstoffKarte(symbol, k) } }
            }

            // Fruehe Signale (5.92): Lager bei Oel und Gas, Duerre bei Getreide, Fluggaeste bei Fluglinien, Oellager bei
            // Oel- und Gasfirmen; ohne passendes Signal leer
            if (!extern) item(key = "fruehsignale") { AbschnittNah(nachChart == "fruehsignale") { FruehSignalKarte(state, symbol, profile?.industry.orEmpty(), onOpenRoute) } }
            // Rohstoffe (0.78): bei Oel die Welt neben den US-Lagern, dann Fuer und Wider aus Messgroessen
            if (rohstoff == "OEL") {
                item(key = "oelwelt-lader", contentType = "lader") { OelWeltLader(merker) }
                oelWeltAbschnitt(merker)
            }
            // Oel und Erdgas je Land (Foerderung, Verbrauch, Ausfuhr, Gasfackeln als Schaetzung)
            if (rohstoff == "OEL" || rohstoff == "GAS") {
                item(key = "energiewelt-lader", contentType = "lader") { EnergieWeltLader(merker, rohstoff!!) }
                energieWeltAbschnitt(merker, rohstoff!!)
                item(key = "jodiwelt-lader", contentType = "lader") { JodiWeltLader(state, merker, rohstoff!!) }
                jodiWeltAbschnitt(merker, rohstoff!!)
            }
            // Goldreserven der Zentralbanken je Land (IWF)
            if (rohstoff == "GOLD") {
                item(key = "goldreserven-lader", contentType = "lader") { GoldReservenLader(merker) }
                goldReservenAbschnitt(merker)
            }
            rohstoff?.let { k ->
                item(key = "rohwaage-lader", contentType = "lader") { RohstoffWaageLader(state, symbol, k, merker) }
                rohstoffWaageAbschnitt(merker)
            }

            // Bewertung und Kennzahlen (5.92): Kernwerte, bei Aktien Ampeln fuer Bewertung, Bilanz und Wachstum, alle
            // Kennzahlen im Blatt und der Vergleich mit aehnlichen Aktien
            listOfNotNull(profilStand, newsStand).minOrNull()?.let { stand ->
                item(key = "stand-hinweis") {
                    Text(standText(stand), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                }
            }
            // [0.78] Werte weiterer Kursquellen: Kennzahlen, Bewertung und das Fuer und Wider aus den Firmendaten zum letzten
            // bekannten Stand, mit Datum
            if (veraltet && aktie && profile != null) item(key = "archiv-stand") {
                Text(S.kursKennzahlenStand(Fmt.date(kursZeit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            // Ohne Profil stehen die Kennzahlen als Striche da: nach der Ladefrist sagt ein Satz, warum
            if (aktie && !extern && profile == null) item(key = "kennzahlen-fehlen") { KennzahlenFehlenHinweis(state, false, symbol, onOpenRoute) }
            // Yahoo abgeschaltet: die Kennzahlen kommen aus Ersatzquellen und sind lueckenhaft, das sagt ein Satz mit der Quelle (3301)
            val kennzahlenLuecke = aktie && !extern && profile != null && app.tryfolio.engine.Quellenwahl.hauptquelleAus()
            if (kennzahlenLuecke) item(key = "kennzahlen-luecke") { KennzahlenLueckeHinweis(onOpenRoute) }
            if (!extern || profile != null) item(key = "kennzahlen") { AbschnittNah(nachChart == "kennzahlen") {
                BewertungUndKennzahlen(
                    state, symbol, name, quote, profile, aktie, kennzahlen.first, seite, kennzahlTipp, kennzahlAktion,
                    onAlle = { alleKennzahlen = true }, onFinanzen = { h -> finHinweis = h; financialsSheet = true },
                    onVergleich = { onOpenRoute("kennzahlvergleich/$symbol") },
                    merker = merker, luecke = kennzahlenLuecke, oeffnen = onOpenRoute,
                )
            } }

            // [0.88] Einsichten (unter „Bewertung und Kennzahlen“, wie die Reihenfolge von 0.87): kurze Saetze aus vorhandenen Zahlen, ein Tipp zeigt die Rechnung dahinter
            if (aktie && !extern && profile != null && quote != null) item(key = "einsichten", contentType = "karte") {
                AbschnittNah(nachChart == "einsichten") { EinsichtenAbschnitt(state, symbol, quote, profile, settings.secKontakt) { kf.preis(it) } }
            }

            // [0.81] Bewertung nach Modellen: Kernzeile mit Spanne, aufgeklappt je Modell Wert, Abstand und Annahmen
            if (aktie && !extern && profile != null) item(key = "bewertung-modelle", contentType = "karte") {
                LadeGeruest(symbol, bmText("titel"), 120.dp, leer = bmText("keineModelle")) { BewertungModelleAbschnitt(state, symbol, name, quote, profile, seite, merker) }
            }

            // [Lange Lage] KGV gegen das KGV der US-Branche (Damodaran), nur mit Zuordnung der Branche und positivem KGV
            // [0.90] Nicht bei Banken und Versicherern: das KGV gegen die Branche ist bei ihnen kein Modell (Gewinne schwanken mit Rueckstellungen), die Karte nennt dort nur eine Zahl ohne Bezug
            if (aktie && !extern && profile != null && !app.tryfolio.engine.Qualitaet.ausgenommen(profile?.sector.orEmpty(), profile?.industry.orEmpty())) item(key = "branche-kgv", contentType = "karte") {
                val brancheKgv = app.tryfolio.engine.Bewertungsblick.kgv(profile?.trailingPe, quote?.peRatio)
                if (!profile?.industry.isNullOrBlank() && (brancheKgv ?: 0.0) > 0.0) LadeGeruest(symbol, langeText("b.titel"), 110.dp) {
                    BrancheKgvKarte(profile?.industry.orEmpty(), brancheKgv, merker, symbol, profile?.longName?.ifBlank { null } ?: name, { s -> onOpenRoute("instrument/$s") }, profile?.country.orEmpty())
                } else BrancheKgvKarte(profile?.industry.orEmpty(), brancheKgv, merker, symbol, profile?.longName?.ifBlank { null } ?: name, { s -> onOpenRoute("instrument/$s") }, profile?.country.orEmpty())
            }

            // [0.77] Erklaer-Assistent: nur mit hinterlegtem Schluessel, schickt die Kennzahlen der Seite ohne Depotangaben
            if (!extern && (aktie || etf)) item(key = "erklaeren", contentType = "knopf") {
                ErklaerKnopf(state, {
                    val q = quote
                    val nativ = (q?.nativePrice ?: 0.0) > 0
                    app.tryfolio.engine.Erklaerer.kontextWertpapier(
                        name, symbol, if (etf) "ETF" else "stock",
                        if (nativ) q?.nativePrice ?: 0.0 else q?.price ?: 0.0, if (nativ) q?.nativeCurrency.orEmpty() else q?.currency.orEmpty(),
                        q?.takeIf { it.prevClose > 0 && it.price > 0 }?.let { (it.price / it.prevClose - 1) * 100 }, profile,
                    )
                }, symbol = symbol)
            }

            // ETFs: Ausschuettungen kompakt unter den Kennzahlen (5.97), ohne Ausschuettung leer
            if (etf) item(key = "etf-dividende") { EtfDividende(state, symbol, profile, quote?.price ?: 0.0, inEuro(quote), seite, position?.takeIf { it.position.derivative == null }?.qty, merker) }

            // Chancen und Risiken (5.92): Analysten, Stimmung aus Optionen und Leerverkaeufen, was dafuer und was dagegen
            // spricht; ein Tipp auf einen Punkt oeffnet die Einzelheiten
            // Lader ohne Inhalt, danach je Zeile ein Eintrag (Modell im Merker); die Dialoge stehen unten ausserhalb der Liste
            // [0.81] Der Lader steht vor der Bewertung nach Modellen (die Waage fliesst in deren Einstufung ein)
            if ((aktie || etf) && (!extern || profile != null)) {
                chancenAbschnitt(merker)
            }

            // Abhaengigkeiten und Risiken (0.73): Land, Rohstoffe, Einfluesse, Politik und Kursempfindlichkeit; zu beim Oeffnen
            if (!extern && (aktie || etf || type == app.tryfolio.data.AssetType.COMMODITY)) {
                item(key = "abhaengigkeiten-lader", contentType = "lader") {
                    AbhaengigkeitenKarte(state, symbol, type, profile, usWert, merker, abhZustand, onWasWaere = if (position != null) ({ buendelNeuOeffnen(PortfolioTool.SCENARIO.name); szenarienBlatt = true }) else null, oeffnen = onOpenRoute)
                }
                abhaengigkeitenAbschnitt(merker)
            }

            // Verflechtungen (0.80): Zulieferer, Abnehmer, Beteiligungen, Wettbewerber, Mandate, Staatsgeld; ohne Kante keine Karte
            if (!extern && aktie) {
                item(key = "verflechtungen-lader", contentType = "lader") {
                    VerflechtungenKarte(state, symbol, name, type, merker, onOpenRoute)
                }
                verflechtungenAbschnitt(merker)
            }

            // Was Investoren schreiben (5.92): Auszuege aus Briefen von Fondsmanagern mit Einordnung des Eigeninteresses;
            // ohne Fundstelle leer (bei US-Aktien nur der Link zur Suche)
            if (aktie && !extern) {
                item(key = "investorenbriefe-lader", contentType = "lader") {
                    InvestorenBriefeKarte(state, symbol, profile?.longName?.ifBlank { null } ?: name, usWert, onOpenRoute, merker)
                }
                investorenBriefeAbschnitt(merker)
            }

            // Ereignisse: naechste Termine mit Erwartung, letzte Zahlen gegen die Erwartung (5.92)
            // Ereignisse mit Zahlen, Terminen und Firmenverweisen gibt es nur fuer Firmen, nicht fuer Kryptowerte
            profile?.takeIf { type != app.tryfolio.data.AssetType.CRYPTO }?.let { p -> item(key = "ereignisse", contentType = "karte") { LadeGeruest(symbol, S.events, 150.dp) { EreignisseAbschnitt(state, symbol, p, seite, merker, name = name, onOpenSymbol = { onOpenRoute("instrument/$it") }, onOpenRoute = onOpenRoute) { eventsSheet = true } } } }

            // Prognosemaerkte zu diesem Wert: eine Zeile unter den Ereignissen, Tipp oeffnet das Prognoseblatt
            if (aktie && !extern) item(key = "prognose-wert", contentType = "zeile") { PrognoseWertZeile(state, symbol, onOpenRoute) }

            // [Lange Lage] Ton der Berichte ueber die Firma (GDELT): Abruf im Bereich der Seite, ohne Daten keine Karte
            if (aktie && !extern) item(key = "ton-lader", contentType = "lader") {
                TonKarte(state, symbol, name, profile?.longName, merker)
            }

            // News: die drei neuesten, der Pfeil darunter klappt den Rest auf der Seite auf, duenne Linien dazwischen (5.92)
            if (newsListe.isNotEmpty()) {
                item(key = "news-kopf", contentType = "kopf") { SectionHeader(S.news) }
                itemsIndexed(if (alleNews) newsListe else newsListe.take(3), key = { _, n -> n.id }, contentType = { _, _ -> "news" }) { i, n ->
                    if (i > 0) Trennlinie()
                    WertNachrichtZeile(state, n, newsGemerkt) { openNews = n }
                }
                if (newsListe.size > 3) item(key = "news-mehr", contentType = "pfeil") { ListenPfeil(alleNews, label = if (alleNews) S.less else "${S.more} (${newsListe.size - 3})") { alleNews = !alleNews } }
            }

            // Nachrichten ueber EODHD (5.95): eigener Schluessel, der Abschnitt laedt erst beim Aufklappen
            if (settings.keyEodhd.isNotBlank() && NachrichtenApis.eodhdTicker(symbol) != null) {
                item(key = "eodhd-lader", contentType = "lader") {
                    EodhdAbschnitt(state, symbol, { n, absaetze -> eodhdArtikel = n; eodhdText = absaetze }, merker)
                }
                eodhdAbschnitt(merker)
            }

            // Rohstoffe (0.78): Terminkurve und Optionshandel ueber den passenden ETF
            if (rohstoff != null) item(key = "rohstoff-handel") {
                RohstoffHandelKarte(state, symbol, name, quote?.nativePrice ?: 0.0, quote?.nativeCurrency?.ifBlank { null } ?: "USD", merker)
            }

            // Derivate: Long/Short-Balken aus dem Optionsumsatz, ohne Daten die Pillen (5.93)
            if (type.directlyTradable && !extern) item(key = "hebel") {
                HebelKarte(
                    state, symbol, mitOptionen = usWert || aktie,
                    onLong = { onOpenRoute("derivate/L/$symbol") }, onShort = { onOpenRoute("derivate/S/$symbol") },
                    // Verweis zum Blatt „Optionen“, das die Dialoge von Chancen und Risiken fuehren
                    onOptionen = if ((aktie || etf) && state.market.optionenMoeglich(symbol)) ({ merker.zustand<Detail?>("chancen/detail") { null }.value = Detail.OPTIONEN }) else null,
                )
            }

            // Hintergrund: eingeklappt, die Karten laden erst beim Aufklappen (5.91)
            if (themen.isNotEmpty()) {
                item(key = "hintergrund") {
                    // Lobbyarbeit Europa steht als Zeile unter „Politik und Behoerden“, wenn es dieses Thema gibt
                    val mitDaten = hintergrundThemenMitDaten(merker, themen)
                    // Der Kopf wird nur länger, nie kürzer: Themen, die einmal Daten hatten, bleiben genannt (Runde 9a, 2015)
                    val gesehen = remember(symbol) { mutableStateOf(emptySet<HintergrundThema>()) }
                    LaunchedEffect(mitDaten) { gesehen.value = gesehen.value + mitDaten }
                    // Zahl und Themen nach Daten nur aufgeklappt und geladen; zugeklappt steht immer dieselbe Liste der möglichen Themen ohne Zahl
                    val geladenHg = hintergrundOffen && merker.torOffen("hintergrund") && mitDaten.isNotEmpty()
                    val genannt = if (geladenHg) sprungZiele().map { it.thema }.filter { it in gesehen.value || it in mitDaten }
                        else themen.filter { it != HintergrundThema.LOBBY || HintergrundThema.BEHOERDEN !in themen }
                    // Die Zahl der Themen steht erst, wenn die Karten geladen sind (dieselbe Menge wie im aufgeklappten Inhalt); davor nur die Namen
                    val namenHg = genannt.map { S.bwThema(it.name) }
                    AufklappKopf(S.bwHintergrund, kryptoKern ?: if (geladenHg) S.bwHintergrundUnter(namenHg) else namenHg.joinToString(", "), hintergrundOffen) { hintergrundOffen = !hintergrundOffen }
                }
                if (hintergrundOffen) run {
                    // Laden und Rechnen der langen Listen (Trends, Handelnde, Insider, Halter): ein Eintrag ohne Inhalt, die Zeilen
                    // kommen danach als einzelne Eintraege der Seite (Modelle im Merker)
                    item(key = "hintergrund-lader", contentType = "lader") {
                        // Trends zum Wert: Reddit, Yahoo Finance, Wikipedia; nur mit Daten
                        if (HintergrundThema.TRENDS in themen) WertTrends(state, symbol, name, type, profile?.sector, merker = merker)
                        if (HintergrundThema.FINANZIERUNG in themen) KryptoFinanzierungKarte(state, symbol, merker)
                        if (HintergrundThema.KETTE in themen) KryptoKetteKarte(state, symbol, name, merker)
                        if (HintergrundThema.FINANZIERUNG in themen || HintergrundThema.KETTE in themen) BitcoinOnChainKarte(symbol, merker)
                        // Wer den Wert handelt: Personen aus Kongress, Senat und Regierung und Investoren mit ihren Geschaeften
                        if (HintergrundThema.HANDELNDE in themen) HandelndeAbschnitt(state, symbol, onOpenRoute, usWert = usWert, merker = merker)
                        // Britische Abgeordnete mit gemeldeter Beteiligung an genau dieser Firma (Name samt Rechtsform)
                        if (HintergrundThema.HANDELNDE in themen && aktie) UkRegisterKarte(state, profile?.longName?.ifBlank { null }, merker)
                        // Insider: BaFin (Deutschland), Register weiterer Laender, SEC Form 4 und Form 144/13D (USA)
                        if (HintergrundThema.FUEHRUNG in themen) InsiderInhalt(state, symbol, isin, name, usWert, euInsider, onOpenRoute, merker = merker)
                        // Groesste institutionelle Halter (5.93)
                        if (HintergrundThema.HALTER in themen) HalterKarte(state, symbol, quote?.nativeCurrency.orEmpty(), seite, merker = merker)
                        // In welchen ETFs die Aktie steckt
                        // Eigentuemer und Rechte: Organigramm, Gattungen, Deine Rechte, Hauptversammlung, Aktivisten
                        if (HintergrundThema.HALTER in themen) EtfRueckwaertsKarte(state, symbol, merker) { onOpenRoute("instrument/$it") }
                        // Stimmrechtsmeldungen britischer Firmen (Investegate), FDA, Behoerden und Lobbyarbeit in Europa
                        if (HintergrundThema.HALTER in themen) app.tryfolio.market.Investegate.ticker(symbol)?.let { k -> StimmrechteGbKarte(state, k, { igMeldung = it }, merker) }
                        if (HintergrundThema.FDA in themen) FdaKarte(state, symbol, profile?.longName?.ifBlank { null } ?: name, merker = merker)
                        if (HintergrundThema.BEHOERDEN in themen) BehoerdenKarte(state, symbol, name, onOpenRoute, merker, industrie = profile?.industry.orEmpty())
                        if (aktie && usWert) AchtKKarte(state, symbol, merker)
                        if (HintergrundThema.LOBBY in themen) LobbyWeltKarte(state, symbol, merker)
                        if (HintergrundThema.STUDIEN in themen) StudienKarte(state, symbol, profile?.longName?.ifBlank { null } ?: name, merker)
                        if (HintergrundThema.FAHRZEUGE in themen) FahrzeugKarte(state, symbol, profile?.longName?.ifBlank { null } ?: name, merker)
                        if (HintergrundThema.PRODUKTE in themen) ProduktKarte(state, symbol, profile?.longName?.ifBlank { null } ?: name, merker)
                        if (HintergrundThema.BESCHWERDEN in themen) BeschwerdenKarte(profile?.longName?.ifBlank { null } ?: name, merker)
                    }
                    // Eigene Ladeeintraege (ohne Hoehe) fuer Struktur und Konzern: Die Karten laden erst beim Aufklappen und muessen ihr
                    // Modell neu melden, wenn der Abruf fertig ist; im gemeinsamen Ladeeintrag oben waere sie dann meist schon aus dem
                    // Bild verworfen
                    if (HintergrundThema.STRUKTUR in themen) item(key = "struktur-lader", contentType = "lader") {
                        StrukturKarte(state, symbol, profile?.longName?.ifBlank { null } ?: name, isin, position?.takeIf { it.position.derivative == null }?.qty, merker)
                    }
                    // Konzern und Leitung: Organigramm der Firma (Organe, Mutter, Segmente, Toechter), eigener Ladeeintrag wie bei Eigentuemer und Rechte
                    if (HintergrundThema.STRUKTUR in themen) item(key = "konzern-lader", contentType = "lader") {
                        KonzernKarte(state, symbol, profile?.longName?.ifBlank { null } ?: name, onOpenRoute, merker)
                    }
                    // Tor (0.81): Karten, die spaeter fertig werden, schieben die frueheren nicht mehr nach unten. Zuerst steht eine
                    // Zeile "wird geladen", nach den Abrufen (spaetestens nach drei Sekunden) alle Abschnitte in fester Reihenfolge.
                    item(key = "hintergrund-tor", contentType = "lader") {
                        BlockTorLader(merker, "hintergrund", listOf(
                            "trends/$symbol/geladen", "kyf/$symbol/geladen", "kyk/$symbol/geladen", "kybtc/$symbol/geladen", "handelnde/$symbol/geladen", "ukreg/geladen",
                            "sec/$symbol/geladen", "secformen/$symbol/geladen", "eu/$symbol/$isin/geladen", "halter/$symbol/geladen", "sr/geladen",
                            "struktur/$symbol/geladen", "konzern/$symbol/geladen", "lobby/geladen", "achtk/geladen", "vg/$symbol/geladen",
                        ))
                    }
                    if (merker.torOffen("hintergrund")) {
                        // Feste, kanonische Reihenfolge nach HintergrundReihenfolge.HINTERGRUND_REIHENFOLGE (B20)
                        // und kleinere Ueberschriften fuer alle Unterkategorien ueber UnterkategorieScope (B21).
                        UnterkategorieScope(this).hintergrundAbschnitte(
                            merker = merker,
                            themen = themen,
                            state = state,
                            symbol = symbol,
                            isin = isin,
                            aktie = aktie,
                            usWert = usWert,
                            euInsider = euInsider,
                            onOpenRoute = onOpenRoute,
                        )
                    }
                }
            }

            // Unternehmen: eingeklappt, nennt die Themen mit Daten; jeder Baustein hat einen eigenen Ladeeintrag vor seinen Zeilen
            unternehmenAbschnitt(
                unternehmen, unternehmenMoeglich, unternehmenOffen, { unternehmenOffen = !unternehmenOffen },
                state, symbol, profile?.longName?.ifBlank { null } ?: name, name, profile?.longName, onOpenRoute, merker,
                profil = profile,
            )

            // Werkzeuge zur Analyse, darin aufklappbar „Wie tief kann es fallen“ (laedt erst beim Aufklappen), zuletzt
            // das Strategie-Labor
            item(key = "werkzeuge") {
                StockToolsSection(toolsFor(type, position != null && position.position.derivative == null, profile)) { tool = it }
            }
            item(key = "rendite-risiko-lader", contentType = "lader") { RenditeRisiko(state, symbol, profile?.country, merker) }
            renditeRisikoAbschnitt(merker)
            item(key = "labor") { NavRow(S.slTitel, S.slUntertitel) { labor = true } }
            if (intradayMoeglich) item(key = "intraday") { NavRow(intradayTitel, intradayUnter) { intraday = true } }

            item(key = "quellen") { QuellenAnhang(seitenQuellen.liste.toList()) }
            item(key = "abstand", contentType = "abstand") {
                Spacer(Modifier.height(24.dp))
            }
        }
        if (zweiSpalten) {
            // Links Chart und Einordnung, rechts ab den Kennzahlen; jede Spalte rollt fuer sich
            Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = liste, contentPadding = spaltenAbstand) {
                    SpaltenScope(this, false, SPALTE_RECHTS_AB, rechteSchluessel).inhalt()
                }
                androidx.compose.material3.VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = listeR, contentPadding = spaltenAbstand) {
                    SpaltenScope(this, true, SPALTE_RECHTS_AB, rechteSchluessel).inhalt()
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = liste, contentPadding = spaltenAbstand, content = inhalt)
        }
       }

        // Feste Aktionsleiste unter dem scrollbaren Inhalt, damit Grafiken und Kennzahlen beim Scrollen nicht verdeckt werden
        if (mitLeiste) {
            Column(Modifier.fillMaxWidth(if (zweiSpalten) 0.5f else 1f).align(if (zweiSpalten) Alignment.BottomStart else Alignment.BottomCenter)) {
                AktionsZeile(
                    listOfNotNull(
                        if (position != null) S.sell to 0.dp else if (type.directlyTradable) S.savingsPlan to 0.dp else null,
                        if (type.devisenHandel) S.buy to 29.dp else null,
                    ),
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                ) { knopf ->
                    // Ohne Position steht der Sparplan wieder neben Kaufen, mit Position in der Positionszeile (5.92)
                    if (position != null) {
                        FloatingPill(label = S.sell, filled = false, modifier = knopf) { sheet = Side.SELL }
                    } else if (type.directlyTradable) {
                        SparplanKnopf(enabled = !veraltet && !(extern && price <= 0) && handelKursDa, modifier = knopf) { planSheet = true }
                    }
                    // Aktien, ETFs, Krypto und seit 0.80 Devisen; Rohstoffe und Indizes nur ueber Derivate
                    if (type.devisenHandel) {
                        FloatingPill(label = S.buy, plus = true, filled = true, enabled = price > 0 && !veraltet && handelKursDa, modifier = knopf) { sheet = Side.BUY }
                    }
                }
            }
        }
      }
    }


    // Dialoge und Blaetter der Karten, deren Zeilen als Eintraege der Liste stehen
    if ((aktie || etf) && (!extern || profile != null)) ChancenDialoge(state, merker, symbol, isin, name, quote, profile, seite, usWert, euInsider, signale?.kongress, onOpenRoute)
    if (aktie && !extern) InvestorenBriefeDialoge(merker)
    if (aktie && !extern) StandorteBlatt(state, profile?.longName?.ifBlank { null } ?: name, onOpenRoute, merker)

    if (alertSheet) AlertsSheet(state, symbol, name, onDismiss = { alertSheet = false }, direktAlarm = true)
    if (notizSheet) NotizSheet(state, symbol, name, onDismiss = { notizSheet = false })
    if (zeitraumWahl) ZeitraumDialog(eigenVon, eigenBis, onDismiss = { zeitraumWahl = false }) { von, bis ->
        eigenVon = minOf(von, bis); eigenBis = maxOf(von, bis); scrub = null; zeitraumWahl = false
    }
    // Aus der Positionsgroesse: Kaufmaske mit Stueckzahl, Stopp und Ziel (Stueck, Stoppkurs, Zielkurs; Ziel 0 = ohne)
    var orderVorgabe by remember(symbol) { mutableStateOf<Triple<Double, Double, Double>?>(null) }
    tool?.let { t ->
        WiederkehrBlatt("werkzeug-" + t.name) { w ->
            StockToolSheet(state, t, symbol, name, profile, onDismiss = { tool = null }, onSteuer = { w.verlassen(); onOpenRoute("tax") },
                onOrder = { stueck, stopp, ziel -> orderVorgabe = Triple(stueck, stopp, ziel); sheet = Side.BUY })
        }
    }
    if (alleKennzahlen) {
        // Bei Aktien zuerst die weiteren Kennzahlen in Gruppen, danach Handel und Stammdaten (5.92)
        val gruppen = profile?.takeIf { aktie }?.let { p -> mehrKennzahlen(state, symbol, quote, p, seite, kennzahlen.third).map { (k, z) -> S.bkGruppe(k) to z } }.orEmpty()
        AlleKennzahlenBlatt(
            name, gruppen + ((if (gruppen.isEmpty()) null else S.bkGruppe("HANDEL")) to kennzahlen.second), kennzahlTipp, kennzahlAktion,
            { alleKennzahlen = false },
        ) { if (aktie) MitarbeiterKarte(symbol, profile, name) }
    }
    if (labor) StrategieLaborSheet(state, symbol, name, onDismiss = { labor = false })
    if (intraday) IntradaySheet(state, symbol, name, onDismiss = { intraday = false })

    if (planSheet) PlanSheet(state, symbol, name, onDismiss = { planSheet = false })

    if (eventsSheet) EventsSheet(state, symbol, name, profile, seite, onDismiss = { eventsSheet = false })
    val szenarienRueck = rememberWiederkehr()
    if (szenarienBlatt) WiederkehrBlatt("szenarien", szenarienRueck) { PortfolioToolSheet(
        state, PortfolioTool.SCENARIO, onDismiss = { szenarienBlatt = false; szenarienRueck.vergessen() },
        onOpen = { s -> szenarienRueck.verlassen(); onOpenRoute(if ('/' in s) s else "instrument/$s") }, sofort = szenarienRueck.sofort,
    ) }

    if (financialsSheet) profile?.let {
        // Gewinnrechnung fuer das Sankey-Diagramm erst beim Oeffnen (5.94)
        var guv by remember(symbol) { mutableStateOf<app.tryfolio.engine.Sankey.Guv?>(null) }
        // Bilanz und Cashflow ueber die Jahre (5.94), aus denselben Jahresabschluessen wie Piotroski und Altman
        var jahre by remember(symbol) { mutableStateOf<List<app.tryfolio.engine.Qualitaet.Jahr>>(emptyList()) }
        // Kompakte Dividende (5.97) aus der Dividendenhistorie und den Profilangaben
        var dividenden by remember(symbol) { mutableStateOf<List<app.tryfolio.market.MarketApi.DividendEvent>?>(null) }
        LaunchedEffect(symbol) { guv = state.guv(symbol) }
        LaunchedEffect(symbol) { jahre = state.jahresabschluesse(symbol) }
        LaunchedEffect(symbol) { dividenden = state.dividendenVerlauf(symbol) }
        // [0.83] Kapitalverwendung und Schuldenfaelligkeiten (SEC, US-Firmen)
        var kapital by remember(symbol) { mutableStateOf<app.tryfolio.engine.Kapitalverwendung.Ergebnis?>(null) }
        LaunchedEffect(symbol) { kapital = state.kapitalverwendung(symbol) }
        val divWerte = remember(dividenden, it, quote?.price) {
            dividenden?.let { ev ->
                app.tryfolio.engine.DividendenUeberblick.werte(
                    ev, it.dividendYield, it.payoutRatio, it.exDividendDate, it.dividendDate, quote?.price ?: 0.0,
                    jeAktieProfilEuro = it.dividendRate * inEuro(quote), land = app.tryfolio.engine.Alarmarten.land(symbol),
                )
            }
        }
        // [0.88] Boersenwert in der Berichtswaehrung der SEC-Betraege (null, wenn keine Umrechnung moeglich ist: dann fehlen die Renditezeilen)
        val bwBericht = kapital?.let { k -> app.tryfolio.ui.boersenwertBericht(k.waehrung, it, quote, fxKurse) }
        FinancialsSheet(name, it, seite, guv = guv, jahre = jahre, dividende = divWerte, state = state, kapital = kapital, boersenwert = bwBericht,
            stueck = position?.takeIf { p -> p.position.derivative == null }?.qty,
            zusatz = {
                finHinweis?.let { h -> Text(h, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) }
                VerlaeufeKarte(state, symbol, quote, it, seite); ExportZeilen(state, symbol, it, jahre)
            },
            onDismiss = { financialsSheet = false })
    }

    // Dasselbe Blatt wie im News-Reiter (mit Einordnung). Aus dem Artikel zu einem anderen Wert: das Blatt wartet und
    // kommt nach dem Zurueck wieder
    openNews?.let { n ->
        NachrichtBlatt(state, remember(n) { app.tryfolio.engine.WertNachrichten.eintrag(n) }, onOpen = { s -> onOpenRoute("instrument/$s") }, symbole = listOf(symbol), ohneSymbol = symbol) { openNews = null }
    }

    // Nachricht aus EODHD mit dem schon geholten Text
    val eodhdRueck = rememberWiederkehr()
    eodhdArtikel?.let { n -> WiederkehrBlatt("eodhd", eodhdRueck) { NewsSheet(n, onDismiss = { eodhdArtikel = null; eodhdRueck.vergessen() }, text = eodhdText.ifEmpty { null }, symbole = listOf(symbol), onOpenSymbol = { s -> eodhdRueck.verlassen(); onOpenRoute("instrument/$s") }, ohneSymbol = symbol) } }

    // Stimmrechtsmeldung von Investegate mit dem schon geholten Bogen
    igMeldung?.let { m -> InvestegateMeldungBlatt(state, m, onDismiss = { igMeldung = null }) }

    sheet?.let { side ->
        TradeSheet(
            title = name,
            subtitle = typeLabel(type),
            price = state.bidAskAktuell(symbol).let { if (side == Side.BUY) it.second else it.first },
            side = side,
            cash = account.frei.coerceAtLeast(0.0),
            reserviert = account.reserved,
            gebundenGeld = account.gebunden,
            ownedQty = position?.qty ?: 0.0,
            gebunden = account.gebundeneStueck(symbol),
            allowFractional = true,
            derivative = null,
            // Devisen nur zum Marktpreis
            allowOrders = type != app.tryfolio.data.AssetType.CURRENCY,
            marketOpen = marketOpen,
            hoursHint = hoursBasis,
            kursHinweis = app.tryfolio.engine.Quellenrang.schlusskursQuelle(kursQuote?.exchange)?.let { q ->
                app.tryfolio.i18n.QuellenrangTexte.t("ticket.schluss", Fmt.date((kursQuote?.marketTime ?: 0L).takeIf { it > 0 } ?: kursQuote?.updatedAt ?: 0L), q.anzeige(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE))
            }.orEmpty(),
            oeffnetUm = oeffnungsZeitFuer(symbol, MarketHours.status(type, false)),
            einheit = app.tryfolio.engine.Runde2Logik.devisenWaehrung(symbol),
            kursText = { p: Double -> Fmt.kursJe(symbol, p) },
            kursAlt = if (altKurs != null) app.tryfolio.i18n.Runde10cTexte.t("tk.letzter", kf.preis(altKurs.quote.price), standText(altKurs.abgerufen)) else "",
            kursDa = { state.kursAktuell(symbol) },
            onDismiss = { sheet = null; orderVorgabe = null },
            onMarket = { qty, note -> if (side == Side.BUY) state.buy(symbol, name, symbol, qty, note = note) else state.sell(symbol, qty, note) },
            onLimit = { qty, limit, type2, validity, note, trail -> state.placeOrder(symbol, name, symbol, side, type2, qty, limit, validity = validity, note = note, trailPct = trail) },
            startStueck = if (side == Side.BUY) orderVorgabe?.first ?: 0.0 else 0.0,
            stoppDanach = if (side == Side.BUY) orderVorgabe?.second ?: 0.0 else 0.0,
            zielDanach = if (side == Side.BUY) orderVorgabe?.third ?: 0.0 else 0.0,
            // Mit Ziel ueber dem Kurs als verknuepftes Paar, sonst der Stopp allein
            onStoppDanach = { qty ->
                orderVorgabe?.let {
                    if (it.third > state.bidAsk(symbol).second) state.stoppMitZiel(symbol, name, symbol, qty, it.second, it.third)
                    else state.placeOrder(symbol, name, symbol, Side.SELL, app.tryfolio.data.OrderType.STOP, qty, it.second)
                }
            },
            risikoWarnungen = { kurs, stueck, stopp, ziel -> state.risikoWarnungen(kurs, stueck, stopp, ziel).map { risikoVerstossText(it) } },
            atrPct = rememberAtrProzent(state, symbol),
            onStoppMitZiel = { qty, stopp, ziel, validity, note -> state.stoppMitZiel(symbol, name, symbol, qty, stopp, ziel, validity = validity, note = note) },
            theseErlaubt = true,
            regelWarnungen = { betrag, grenze -> state.kaufWarnungen(symbol, betrag, grenze, hebel = false).map { theseVerstossText(it) } },
            onGekauft = { these, bruch -> state.theseNachKauf(symbol, these, bruch) },
            vorschauState = state, vorschauKey = symbol, vorschauSymbol = symbol,
        )
    }
}

// Terminzeile mit Datumsplakette, wie sie unter "Ereignisse" steht.
@Composable
fun EventRow(
    title: String, ts: Long, subtitle: String? = null, onClick: (() -> Unit)? = null,
    // Geschaeftszahlen gegen die Erwartung: Ampel und Abweichung rechts (5.92)
    ueberraschung: app.tryfolio.engine.Bewertungsblick.Ueberraschung? = null,
    // Statt der Prozentzahl, wenn sie nichts sagt (Vorzeichenwechsel, Erwartung nahe null): Unterschied in der Waehrung
    unterschied: String? = null,
    // Kleine Glocke am Termin: oeffnet das Glocken-Blatt des Werts; gefuellt, wenn die Glocke dieser Art an ist
    onGlocke: (() -> Unit)? = null,
    glockeAn: Boolean = false,
) {
    EreignisZeile(title, ts, subtitle, onClick, ueberraschung, unterschied, onGlocke, glockeAn)
}

private fun spreadPct(bid: Double, ask: Double): Double =
    if (bid > 0) (ask - bid) / ((ask + bid) / 2.0) * 100.0 else 0.0

// Umrechnung von der Handelswaehrung in Euro aus Euro- und Handelskurs, 0 ohne Kurs (5.97).
private fun inEuro(q: app.tryfolio.data.Quote?): Double =
    q?.takeIf { it.nativePrice > 0 && it.price > 0 }?.let { it.price / it.nativePrice } ?: 0.0

// ETFs ohne Finanzen: Ausschuettungen als kompakter Abschnitt unter den Kennzahlen (5.97)
@Composable
private fun EtfDividende(state: AppState, symbol: String, profile: MarketApi.Profile?, kursEuro: Double, inEuro: Double, seite: SeitenWaehrung, stueck: Double?, merker: SeitenMerker) {
    // Im Merker der Seite: Beim Zurueckscrollen steht der Abschnitt sofort da, ohne Neuabruf und ohne Hoehensprung
    var events by gemerkt<List<MarketApi.DividendEvent>?>(merker, "etfdiv/events") { null }
    LaunchedEffect(symbol) { if (events == null) events = state.dividendenVerlauf(symbol) }
    val ev = events ?: return
    val w = app.tryfolio.engine.DividendenUeberblick.werte(
        ev, profile?.dividendYield ?: 0.0, 0.0, profile?.exDividendDate ?: 0L, profile?.dividendDate ?: 0L, kursEuro,
        jeAktieProfilEuro = (profile?.dividendRate ?: 0.0) * inEuro, land = app.tryfolio.engine.Alarmarten.land(symbol),
    ) ?: return
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(S.finDivTitel)
        DividendenKompakt(w, seite, stueck)
    }
}

// Feste Slot-Ausgabe fuer den Bereich Hintergrund (0.84 B20): durchlaeuft strikt
// HintergrundReihenfolge.HINTERGRUND_REIHENFOLGE, damit kein spaeterer Abschnitt vor einen frueheren rutscht.
// Noch ladende Abschnitte halten ihren festen Platz ueber einen kompakten Platzhalter.
private fun androidx.compose.foundation.lazy.LazyListScope.hintergrundAbschnitte(
    merker: SeitenMerker,
    themen: List<HintergrundThema>,
    state: AppState,
    symbol: String,
    isin: String,
    aktie: Boolean,
    usWert: Boolean,
    euInsider: Boolean,
    onOpenRoute: (String) -> Unit,
) {
    val krypto = HintergrundThema.FINANZIERUNG in themen || HintergrundThema.KETTE in themen
    val sec = usWert || state.usKuerzel(symbol, isin) != null
    val grossaktionaer = HintergrundThema.HALTER in themen && HintergrundThema.FUEHRUNG in themen
    val gbStimmrechte = HintergrundThema.HALTER in themen && app.tryfolio.market.Investegate.ticker(symbol) != null
    val insiderModelleDa = listOf("bafin-eigen", "eu", "sec-eigen").any { merker.zustand<ListenModell?>("modell/$it") { null }.value != null }

    for (id in HintergrundReihenfolge.HINTERGRUND_REIHENFOLGE) {
        when (id) {
            "trends" -> if (HintergrundThema.TRENDS in themen) {
                hintergrundSlotOderPlatzhalter(merker, id, "trends/$symbol/geladen", S.bwThema("TRENDS"))
            }
            "kyf" -> if (HintergrundThema.FINANZIERUNG in themen) {
                hintergrundSlotOderPlatzhalter(merker, id, "kyf/$symbol/geladen", S.bwThema("FINANZIERUNG"))
            }
            "kyk" -> if (HintergrundThema.KETTE in themen) {
                hintergrundSlotOderPlatzhalter(merker, id, "kyk/$symbol/geladen", S.bwThema("KETTE"))
            }
            "kybtc" -> if (krypto) {
                hintergrundSlotOderPlatzhalter(merker, id, "kybtc/$symbol/geladen", S.bwThema("KETTE"))
            }
            "handelnde" -> if (HintergrundThema.HANDELNDE in themen) {
                hintergrundSlotOderPlatzhalter(merker, id, "handelnde/$symbol/geladen", S.bwThema("HANDELNDE"))
            }
            "ukreg" -> if (HintergrundThema.HANDELNDE in themen && aktie) listenAbschnitt(merker, id)
            "bafin-eigen", "bafin-einstieg", "bafin-verkauft" -> if (HintergrundThema.FUEHRUNG in themen) listenAbschnitt(merker, id)
            "eu" -> if (HintergrundThema.FUEHRUNG in themen && euInsider) {
                if (!insiderModelleDa) hintergrundSlotOderPlatzhalter(merker, id, "eu/$symbol/$isin/geladen", S.bwThema("FUEHRUNG"))
                else listenAbschnitt(merker, id)
            }
            "eu-einstieg", "eu-verkauft" -> if (HintergrundThema.FUEHRUNG in themen && euInsider) listenAbschnitt(merker, id)
            "sec-eigen" -> if (HintergrundThema.FUEHRUNG in themen && sec) {
                if (!insiderModelleDa && (!euInsider || merker.geladenOderFehlt("eu/$symbol/$isin/geladen"))) {
                    hintergrundSlotOderPlatzhalter(merker, id, "sec/$symbol/geladen", S.bwThema("FUEHRUNG"))
                } else {
                    listenAbschnitt(merker, id)
                }
            }
            "sec-einstieg", "sec-verkauft", "sec-best" -> if (HintergrundThema.FUEHRUNG in themen && sec) listenAbschnitt(merker, id)
            "insider-impreis" -> if (HintergrundThema.FUEHRUNG in themen) {
                item(key = "insider-impreis", contentType = "impreis") { InsiderImPreis(state, symbol, isin, oeffnen = onOpenRoute) }
            }
            "f144", "fnpx", "vg" -> if (HintergrundThema.FUEHRUNG in themen && sec) listenAbschnitt(merker, id)
            "halter" -> if (HintergrundThema.HALTER in themen) {
                hintergrundSlotOderPlatzhalter(merker, id, "halter/$symbol/geladen", S.bwThema("HALTER"))
            }
            "bafin-gross" -> if (grossaktionaer) listenAbschnitt(merker, id)
            "f13" -> if (grossaktionaer && sec) listenAbschnitt(merker, id)
            "etfrw" -> if (HintergrundThema.HALTER in themen) listenAbschnitt(merker, id)
            "sr" -> if (gbStimmrechte) stimmrechteGbAbschnitt(merker)
            "struktur" -> if (HintergrundThema.STRUKTUR in themen) {
                hintergrundSlotOderPlatzhalter(merker, id, "struktur/$symbol/geladen", S.bwThema("STRUKTUR"))
            }
            "konzern" -> if (HintergrundThema.STRUKTUR in themen) {
                hintergrundSlotOderPlatzhalter(merker, id, "konzern/$symbol/geladen", S.bwThema("STRUKTUR"))
            }
            "fda-kopf" -> if (HintergrundThema.FDA in themen) fdaAbschnitte(merker)
            "fda-zul", "fda-rueck", "fda-fuss" -> Unit
            "beh" -> if (HintergrundThema.BEHOERDEN in themen) behoerdenAbschnitt(merker)
            "lobby" -> if (HintergrundThema.LOBBY in themen) {
                if (merker.zustand<ListenModell?>("modell/lobby") { null }.value != null) lobbyAbschnitt(merker)
                else hintergrundSlotOderPlatzhalter(merker, id, "lobby/geladen", S.bwThema("LOBBY"))
            }
            "achtk-warn" -> if (aktie && usWert) {
                hintergrundSlotOderPlatzhalter(merker, id, "achtk/geladen", S.bwThema("ACHTK_WARN"))
            }
            "achtk-deal" -> if (aktie && usWert) listenAbschnitt(merker, id)
            "stu-kopf", "stu-bald", "stu-fertig" -> if (HintergrundThema.STUDIEN in themen) listenAbschnitt(merker, id)
            "fz-kopf", "fz-rueck", "fz-unter" -> if (HintergrundThema.FAHRZEUGE in themen) listenAbschnitt(merker, id)
            "pr-liste" -> if (HintergrundThema.PRODUKTE in themen) listenAbschnitt(merker, id)
            "bs-link" -> if (HintergrundThema.BESCHWERDEN in themen) listenAbschnitt(merker, id)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.hintergrundSlotOderPlatzhalter(
    merker: SeitenMerker,
    id: String,
    ladeKey: String,
    titel: String,
) {
    val modell = merker.zustand<ListenModell?>("modell/$id") { null }.value
    if (modell != null) {
        listenAbschnitt(merker, id)
    } else if (!merker.geladenOderFehlt(ladeKey)) {
        item(key = "$id-platzhalter", contentType = "platzhalter") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 8.dp)) {
                Text(titel, style = grosseUeberschrift(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(S.loading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
