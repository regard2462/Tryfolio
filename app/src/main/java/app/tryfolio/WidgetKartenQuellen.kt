package app.tryfolio

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.TxType
import app.tryfolio.engine.DepotCheck
import app.tryfolio.engine.Kategorien
import app.tryfolio.market.Symbols
import app.tryfolio.ui.classOf
import app.tryfolio.data.Candle
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Side
import app.tryfolio.data.Valuation
import app.tryfolio.data.WidgetKarte
import app.tryfolio.data.WidgetKarten
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.data.WidgetZeile
import app.tryfolio.data.WidgetZiel
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Ausblickgesamt
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.Blasen
import app.tryfolio.engine.Lagebild
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.Strategien
import app.tryfolio.ui.CrashData
import app.tryfolio.ui.loadCrashData
import app.tryfolio.ui.bubbleNameAll
import app.tryfolio.ui.bubbleValueText
import app.tryfolio.ui.portfolioValueSeries
import app.tryfolio.ui.takeoverPrices
import app.tryfolio.ui.lbValueText
import app.tryfolio.ui.moveIn
import app.tryfolio.ui.shocked
import app.tryfolio.engine.Performanceanalyse
import app.tryfolio.engine.Rueckgang
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Politik
import app.tryfolio.market.Prognose
import app.tryfolio.market.Region
import app.tryfolio.market.rethrowCancellation
import app.tryfolio.plattform.SichereDatei
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.PmRouten
import app.tryfolio.ui.outlookContributions
import app.tryfolio.ui.abbreviatedName
import app.tryfolio.ui.pmText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs

// Data of the category widgets (0.73) from what the app has anyway: stored ranking, storage of the
// stock finder, account and the already cached fetches of the pages. Each source is a small function, so that
// a change to the page behind it can be followed up in one place. The layout of the card is in WidgetKartenBau.

private const val STUNDE = 3_600_000L
private const val TAG_HALB = 12 * STUNDE

// Time limit before which a card is not recomputed. The stock finder costs nothing (app storage) and is therefore
// only in KARTEN_ABLAGE and is computed on every run.
private val KARTEN_FRIST = mapOf(
    WidgetKarten.AUSBLICK to 3 * STUNDE, WidgetKarten.DURCHBRUECHE to 3 * STUNDE, WidgetKarten.COPYTRADING to 3 * STUNDE,
    WidgetKarten.PROGNOSE to STUNDE / 2, WidgetKarten.TRENDS to STUNDE / 2, WidgetKarten.BEWEGUNGEN to STUNDE / 4,
    WidgetKarten.LAGE to STUNDE, WidgetKarten.FRUEHWARNUNG to STUNDE, WidgetKarten.MARKTPHASE to STUNDE, WidgetKarten.BLASEN to 3 * STUNDE,
    WidgetKarten.TERMINE to 3 * STUNDE,
    // Since 0.78: theme baskets, index, sectors (prices), Congress flow and signals (many fetches, only every six hours)
    WidgetKarten.THEMEN to STUNDE / 2, WidgetKarten.INDEXBEWEGER to STUNDE / 2, WidgetKarten.SEKTOREN to STUNDE / 2,
    WidgetKarten.KONGRESSFLOW to 6 * STUNDE, WidgetKarten.SIGNALE to 6 * STUNDE, WidgetKarten.VOLATILITAET to 3 * STUNDE,
    // From shipped files, without network: different only after an app update
    WidgetKarten.MEISTGEKAUFT to STUNDE, WidgetKarten.HAEUSER to STUNDE,
    // Sections from 0.77: insider state, Congress and Federal Register every six hours, 8-K filings every twelve, bundle and
    // stock finder storage hourly
    WidgetKarten.KONVERGENZ to 6 * STUNDE, WidgetKarten.INSIDERSELTEN to 6 * STUNDE, WidgetKarten.PRAESIDIAL to 6 * STUNDE,
    WidgetKarten.WARNZEICHEN to TAG_HALB, WidgetKarten.INSIDERSIM to STUNDE, WidgetKarten.VORSCHLAG to STUNDE, WidgetKarten.BRANCHE to STUNDE,
)

// Cards from the account that rest on network fetches (performance, crash test): at most every six hours, in memory only.
private const val KONTO_FRIST = 6 * STUNDE

// Cards that stay on the device: only contents from public sources and the user's choice; orders and
// everything from the account are computed on every draw and stored nowhere.
// The option writer comes from the tool in Analytics (rememberWidgetOptionWriters), not from a background run.
private val KARTEN_ABLAGE = KARTEN_FRIST.keys + WidgetKarten.AKTIENFINDER + WidgetKarten.STILLHALTER

private val kartenJson = Json { ignoreUnknownKeys = true }
private val kartenSerializer = MapSerializer(String.serializer(), WidgetKarte.serializer())

// The store carries the app's version: cards of another version have a different layout and are recomputed,
// instead of staying until their time limit expires.
private const val KARTEN_STAND = "_fassung"
private val KARTEN_AUS_DER_APP = setOf(WidgetKarten.AKTIENFINDER, WidgetKarten.STILLHALTER, WidgetKarten.VORSCHLAG, WidgetKarten.BRANCHE)

internal fun widgetCardBytes(ablage: Map<String, WidgetKarte>, fassung: String = app.tryfolio.market.Aktualisierung.FASSUNG): ByteArray =
    kartenJson.encodeToString(kartenSerializer, ablage + (KARTEN_STAND to WidgetKarte(fassung))).toByteArray(Charsets.UTF_8)

internal fun readWidgetCards(bytes: ByteArray, fassung: String = app.tryfolio.market.Aktualisierung.FASSUNG): Map<String, WidgetKarte> {
    val roh = runCatching { kartenJson.decodeFromString(kartenSerializer, bytes.toString(Charsets.UTF_8)) }.getOrDefault(emptyMap())
    if (roh[KARTEN_STAND]?.titel == fassung) return roh - KARTEN_STAND
    // Other version: cards that only a run in the app fills (stock finder, option writer) stay with an expired
    // time limit until the app recomputes them; all others are fetched fresh by the next background run.
    return (roh - KARTEN_STAND).filterKeys { WidgetVorgabe.kindFor(it) in KARTEN_AUS_DER_APP }.mapValues { it.value.copy(am = 1L) }
}

private object WidgetKartenSpeicher {
    @Volatile var karten: Map<String, WidgetKarte>? = null
    // Computed from the account, in memory only
    @Volatile var konto: Map<String, WidgetKarte> = emptyMap()
    // Option writer values last computed by the tool, so that the card follows a language change
    @Volatile var stillhalt: List<WidgetKartenBau.Stillhalt> = emptyList()
}

internal fun rememberWidgetOptionWriting(werte: List<WidgetKartenBau.Stillhalt>) { WidgetKartenSpeicher.stillhalt = werte }

// Identifier under which a card was computed: language and display currency. If either changes, the card is
// recomputed; otherwise amounts in the old currency would stay (round 8b, 935).
internal fun widgetCardsSignature(): String = app.tryfolio.i18n.I18n.lang.name + "|" + Fmt.anzeigeWaehrung

private fun AppState.cardsFile() = SichereDatei(File(store.ordner, "widget-karten.json"))

// Last computed cards: in memory, otherwise from disk.
internal fun AppState.storedWidgetCards(): Map<String, WidgetKarte> {
    WidgetKartenSpeicher.karten?.let { return it }
    val gelesen = runCatching { readWidgetCards(cardsFile().readFrom()) }.getOrDefault(emptyMap())
    WidgetKartenSpeicher.karten = gelesen
    return gelesen
}

// Put a card that the app computed itself (option writer) with the last computed ones and remember it on the device.
internal suspend fun AppState.storeWidgetCard(schluessel: String, gerechnet: WidgetKarte) {
    val karte = gerechnet.copy(sprache = widgetCardsSignature())
    val alt = storedWidgetCards()
    if (alt[schluessel] == karte) return
    val neu = HashMap(alt)
    neu[schluessel] = karte
    WidgetKartenSpeicher.karten = neu
    val ablage = neu.filterKeys { WidgetVorgabe.kindFor(it) in KARTEN_ABLAGE }
    withContext(Dispatchers.IO) { runCatching { cardsFile().writeOut(widgetCardBytes(ablage)) } }
}

// Cards from the account that a background run has computed (performance, crash test).
internal fun accountWidgetCards(): Map<String, WidgetKarte> = WidgetKartenSpeicher.konto

// With app lock nothing is left lying.
internal fun AppState.forgetWidgetCards() {
    WidgetKartenSpeicher.konto = emptyMap()
    WidgetKartenSpeicher.stillhalt = emptyList()
    if (WidgetKartenSpeicher.karten.isNullOrEmpty() && !File(store.ordner, "widget-karten.json").exists()) return
    WidgetKartenSpeicher.karten = emptyMap()
    runCatching { cardsFile().writeOut(widgetCardBytes(emptyMap())) }
}

// Recompute the cards of the keys that are on the home screen (kind, for a variant with it appended), as far as
// their time limit has passed. If a source fails, the last card stays.
internal suspend fun AppState.loadWidgetCards(schluessel: Set<String>, jetzt: Long) {
    val alt = storedWidgetCards()
    val neu = HashMap(alt)
    val stand = S.widgetAsOf(Fmt.time(jetzt))
    val sprache = widgetCardsSignature()
    for (key in schluessel) {
        val art = WidgetVorgabe.kindFor(key)
        val variante = WidgetVorgabe.widgetVariant(key)
        if (art !in WidgetKarten.ARTEN || art !in KARTEN_ABLAGE) continue
        val vorher = alt[key]
        if (vorher != null && vorher.am > 0 && vorher.sprache == sprache && jetzt - vorher.am < (KARTEN_FRIST[art] ?: 0L)) continue
        val karte = rethrowCancellation {
            when (art) {
                WidgetKarten.AUSBLICK -> outlookCardSource(stand, jetzt)
                WidgetKarten.BEWEGUNGEN -> moversCardSource(stand, jetzt)
                WidgetKarten.TRENDS -> trendsCardSource(stand, jetzt)
                WidgetKarten.DURCHBRUECHE -> breakthroughsCardSource(stand, jetzt)
                WidgetKarten.AKTIENFINDER -> stockFinderCardSource(stand, jetzt)?.let { (code, k) ->
                    // Every loaded universe keeps its card; a widget with another universe shows the last remembered one
                    neu[WidgetVorgabe.cardKeys(WidgetKarten.AKTIENFINDER, code)] = k
                    if (variante == null || variante == code) k else null
                }
                WidgetKarten.COPYTRADING -> copytradingCardSource(variante, stand, jetzt)
                WidgetKarten.PROGNOSE -> predictionCardSource(variante, stand, jetzt)
                WidgetKarten.LAGE -> situationCardSource(stand, jetzt)
                WidgetKarten.FRUEHWARNUNG -> earlyWarningCardSource(stand, jetzt)
                WidgetKarten.MARKTPHASE -> marketPhaseCardSource(stand, jetzt)
                WidgetKarten.BLASEN -> bubbleCardSource(stand, jetzt)
                WidgetKarten.TERMINE -> eventsCardSource(variante ?: WidgetVorgabe.TERMIN_DIVIDENDEN, stand, jetzt)
                WidgetKarten.THEMEN -> themesCardSource(stand, jetzt)
                WidgetKarten.INDEXBEWEGER -> indexMoversCardSource(variante, stand, jetzt)
                WidgetKarten.SEKTOREN -> sectorsCardSource(stand, jetzt)
                WidgetKarten.KONGRESSFLOW -> congressFlowCardSource(stand, jetzt)
                WidgetKarten.SIGNALE -> widgetSymbolOrDefault(variante)?.let { signalsCardSource(it, vorher, stand, jetzt) }
                WidgetKarten.VOLATILITAET -> widgetSymbolOrDefault(variante)?.let { volatilityCardSource(it, vorher, stand, jetzt) }
                WidgetKarten.MEISTGEKAUFT -> mostBoughtCardSource(jetzt)
                WidgetKarten.HAEUSER -> firmsCardSource(jetzt)
                WidgetKarten.KONVERGENZ -> convergenceCardSource(vorher, jetzt)
                WidgetKarten.INSIDERSELTEN -> rareInsiderCardSource(vorher, jetzt)
                WidgetKarten.INSIDERSIM -> insiderSimCardSource(jetzt)
                WidgetKarten.VORSCHLAG -> suggestionCardSource(vorher, jetzt)
                WidgetKarten.BRANCHE -> sectorCardSource(variante, vorher, jetzt)
                WidgetKarten.WARNZEICHEN -> widgetSymbolOrDefault(variante)?.let { warningFlagsCardSource(it, vorher, stand, jetzt) }
                WidgetKarten.PRAESIDIAL -> presidentialCardSource(vorher, stand, jetzt)
                // Only the tool computes; until then the hint where it is (instead of "Lädt")
                WidgetKarten.STILLHALTER -> when {
                    vorher == null -> WidgetKartenBau.optionWritersCard(emptyList(), stand, jetzt)
                    vorher.sprache == sprache -> null
                    vorher.zeilen.isEmpty() -> WidgetKartenBau.optionWritersCard(emptyList(), stand, jetzt)
                    WidgetKartenSpeicher.stillhalt.isNotEmpty() ->
                        WidgetKartenBau.optionWritersCard(WidgetKartenSpeicher.stillhalt, S.widgetAsOf(Fmt.time(vorher.am)), vorher.am)
                    else -> null
                }
                else -> null
            }
        }.getOrNull()
        if (karte != null) neu[key] = karte.copy(sprache = sprache)
        else if ((vorher == null || vorher.isNoteInOtherLanguage(sprache)) && needsNoDataCard(art, variante)) neu[key] = noDataCard(art, jetzt, KARTEN_FRIST[art] ?: 0L).copy(sprache = sprache)
    }
    // Cards for securities that no widget shows any more (another security chosen) are dropped
    for (a in listOf(WidgetKarten.SIGNALE, WidgetKarten.VOLATILITAET, WidgetKarten.INDEXBEWEGER, WidgetKarten.WARNZEICHEN, WidgetKarten.BRANCHE)) {
        neu.keys.filter { WidgetVorgabe.kindFor(it) == a && it !in schluessel }.forEach { neu.remove(it) }
    }
    if (neu != alt) {
        WidgetKartenSpeicher.karten = neu
        val ablage = neu.filterKeys { WidgetVorgabe.kindFor(it) in KARTEN_ABLAGE }
        withContext(Dispatchers.IO) { runCatching { cardsFile().writeOut(widgetCardBytes(ablage)) } }
    }
    loadAccountWidgetCards(schluessel, jetzt)
}

// A card with only a hint, computed in another language: it is replaced in the new language.
private fun WidgetKarte.isNoteInOtherLanguage(sprache: String): Boolean = this.sprache != sprache && zeilen.isEmpty() && haupt.isBlank()

// Kinds that get a card with a hint without a result, instead of showing "Laedt" permanently. Signals, volatility and
// warning signs need a chosen security and have their own hint; the own bets come from the account.
private fun needsNoDataCard(art: String, variante: String?): Boolean =
    art !in setOf(WidgetKarten.SIGNALE, WidgetKarten.VOLATILITAET, WidgetKarten.WARNZEICHEN) && variante != WidgetVorgabe.PM_WETTEN

// Card without rows with the reason. It counts as already computed until ten minutes before the time limit expires: the next attempt
// comes soon, without asking the network on every draw.
private fun noDataCard(art: String, jetzt: Long, frist: Long, hinweis: String? = null): WidgetKarte = WidgetKarte(
    WidgetKarten.titleOf(art),
    hinweis = hinweis ?: when (art) {
        WidgetKarten.AKTIENFINDER -> S.widgetFinderLeer
        WidgetKarten.PROGNOSE -> S.pmUnreachable
        else -> S.widgetKeineDaten
    },
    ziel = WidgetKarten.targetOf(art), am = if (frist > 0L) jetzt - frist + 10 * 60_000L else 1L,
)

// Cards from the account with network fetches: in memory only, emptied on app lock.
private suspend fun AppState.loadAccountWidgetCards(schluessel: Set<String>, jetzt: Long) {
    val arten = schluessel.map { WidgetVorgabe.kindFor(it) }.toSet()
    // The portfolio check computes the foreign currency with the countries of the funds
    if (WidgetKarten.DEPOTCHECK in arten) rethrowCancellation { etfCountries() }
    val neu = HashMap(WidgetKartenSpeicher.konto)
    for (art in listOf(WidgetKarten.PERFORMANCE, WidgetKarten.CRASHTEST)) {
        if (art !in arten) continue
        val vorher = neu[art]
        if (vorher != null && vorher.am > 0 && vorher.sprache == widgetCardsSignature() && jetzt - vorher.am < KONTO_FRIST) continue
        val karte = rethrowCancellation {
            if (art == WidgetKarten.PERFORMANCE) performanceCardSource(jetzt) else crashTestCardSource(jetzt)
        }.getOrNull()
        if (karte != null) neu[art] = karte.copy(sprache = widgetCardsSignature())
        else if (vorher == null || vorher.isNoteInOtherLanguage(widgetCardsSignature())) neu[art] = noDataCard(
            art, jetzt, KONTO_FRIST, if (account.value.positions.isEmpty()) S.widgetKeinePositionen else S.widgetKeineDaten,
        ).copy(sprache = widgetCardsSignature())
    }
    WidgetKartenSpeicher.konto = neu
}

// ------------------------------------------------------------ Sources per category

// Outlook: the same cached fetches as the Ausblick tab, from them the overall statement for stocks.
private suspend fun AppState.outlookCardSource(stand: String, jetzt: Long): WidgetKarte? = coroutineScope {
    val fruehe = async { rethrowCancellation { earlySignals(Fruehindikatoren.AUSBLICK) }.getOrNull() }
    val ersatz = async { rethrowCancellation { fallbackSignals() }.getOrNull() }
    val weitere = async { rethrowCancellation { moreSignals() }.getOrNull() }
    val zins = async { rethrowCancellation { rateExpectation() }.getOrNull() }
    val erwartet = async { rethrowCancellation { marketExpectations() }.getOrNull() }
    val blasen = async { rethrowCancellation { bubbleSituation() }.getOrNull() }
    val f = fruehe.await(); val e = ersatz.await(); val w = weitere.await(); val z = zins.await(); val x = erwartet.await(); val b = blasen.await()
    if (f == null && e == null && w == null && z == null && x == null && b == null) return@coroutineScope null
    val beitraege = outlookContributions(z, x, f, e, w, java.time.LocalDate.now().toEpochDay())
    val einheiten = Ausblickgesamt.groupUnits(beitraege)
    val aktien = Ausblickgesamt.Markt.AKTIEN
    val wochen = Ausblickgesamt.evaluate(einheiten, aktien, Ausblickgesamt.Horizont.KURZ)
    val monate = Ausblickgesamt.evaluate(einheiten, aktien, Ausblickgesamt.Horizont.MITTEL)
    val gesamt = Ausblickgesamt.evaluate(einheiten, aktien)
    val gruende = (gesamt.treiberPositiv + gesamt.treiberNegativ).sortedByDescending { it.gewicht * abs(it.wert) }.take(4).map { S.widgetReasonName(it.schluessel, it.name) to (it.wert > 0) }
    WidgetKartenBau.outlookCard(wochen.urteil.ordinal, monate.urteil.ordinal, gruende, stand, jetzt)
}

// Movers: the gainers and losers of the US market according to Yahoo (stored for 15 minutes) with price; securities without notable
// trading volume do not count, as on the page.
private suspend fun AppState.moversCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val symbole = yahooMovers().takeIf { it.isNotEmpty() } ?: return null
    val kurse = market.snapshot(symbole)
    val liste = symbole.mapNotNull { s ->
        kurse[s]?.takeIf { it.prevClose > 0 && it.price > 0 && it.price * it.volume >= 2_000_000.0 }?.let { s to it }
    }
    if (liste.isEmpty()) return null
    fun reviewMove(p: Pair<String, app.tryfolio.data.Quote>) = WidgetKartenBau.Bewegung(p.first, abbreviatedName(p.first, p.second.name), p.second.sitzungPct)
    val gewinner = liste.filter { it.second.sitzungPct > 0 }.sortedByDescending { it.second.sitzungPct }.take(3).map(::reviewMove)
    val verlierer = liste.filter { it.second.sitzungPct < 0 }.sortedBy { it.second.sitzungPct }.take(3).map(::reviewMove)
    return WidgetKartenBau.moversCard(gewinner, verlierer, stand, jetzt)
}

// Trends: the most discussed stocks on Reddit (ApeWisdom, stored for 20 minutes).
private suspend fun AppState.trendsCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val liste = redditTrends().takeIf { it.isNotEmpty() } ?: return null
    val werte = liste.take(6).map { e -> WidgetKartenBau.Trendwert(e.ticker, abbreviatedName(e.ticker, e.name.ifBlank { e.ticker }), e.erwaehnungen, e.erwaehnungenVorher) }
    return WidgetKartenBau.trendsCard(werte, stand, jetzt)
}

// Breakthroughs: reports of the last 14 days (stored for one hour) and the curated content of the topics.
private suspend fun AppState.breakthroughsCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val meldungen = (breakthroughState() ?: breakthroughsOf()).orEmpty()
    val inhalt = breakthroughContent()
    val deutsch = settingsFlow.value.sprache.code == "de"
    val blocks = Durchbrueche.viewFor(inhalt, meldungen.orEmpty(), jetzt)
    val neu = blocks.filter { it.neu.isNotEmpty() }.take(4).map { b ->
        val m = b.neu.first()
        val alter = Durchbrueche.relativeAge(m.zeit, jetzt).let { S.dbAge(it.wert, it.einheit) }
        WidgetKartenBau.Durchbruch(m.titel, b.thema.name(deutsch), alter)
    }
    // Expected milestones, not yet expired, by expiry month
    val erwartet = blocks.flatMap { b -> b.expectedOnes(jetzt).map { e -> Triple(b.thema.name(deutsch), e.markOf(deutsch), e) } }
        .filter { it.third.text(deutsch).isNotBlank() }
        .sortedBy { it.third.bis }
        .map { (thema, marke, e) -> WidgetKartenBau.Durchbruch(e.text(deutsch), thema, marke) }
    if (meldungen.isNullOrEmpty() && inhalt == null) return null
    return WidgetKartenBau.breakthroughsOf(neu, erwartet, stand, jetzt)
}

// Stock finder: the last loaded result in memory (the market the app last showed) with the default weights.
// Without a result in memory the last card stays; the finder loads nothing for the widget.
private fun AppState.stockFinderCardSource(stand: String, jetzt: Long): Pair<String, WidgetKarte>? {
    val z = FinderLauf.zustand.value
    val code = z.universum ?: AktienfinderSpeicher.universum ?: return null
    val daten = z.daten.ifEmpty { AktienfinderSpeicher.daten }.takeIf { it.isNotEmpty() } ?: return null
    val ergebnisse = Aktienfinder.selectionOf(Aktienfinder.assess(daten), Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt, regionVon = { Region.ofCountry(it) })
    val markt = if (code in FINDER_REGIONEN) S.dfUniverseName(code) else Catalog.indexName(code)
    val werte = ergebnisse.take(6).map { WidgetKartenBau.Fund(it.symbol, abbreviatedName(it.symbol, it.daten.name), it.gesamt) }
    return code to WidgetKartenBau.stockFinderCard(markt, werte, stand, if (z.stand > 0) z.stand else jetzt)
}

// Copytrading: the respective last trade of every followed person (House of Representatives from the filings, Senate from the
// mirror, investors by 13F), otherwise the stored ranking.
private suspend fun AppState.copytradingCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val gefolgt = followedPeople().sorted().take(8)
    val repo = copy
    if (repo != null && gefolgt.any { it.startsWith("k:") }) rethrowCancellation { repo.investorDirectory() }
    fun text(g: List<app.tryfolio.market.Kongress.Geschaeft>): Pair<String, Boolean?>? {
        val e = g.firstOrNull() ?: return null
        val art = if (e.kauf) S.vdKaeufe1 else if (e.verkauf) S.copySell else S.copyExchange
        val mehr = if (g.size > 1) " +" + (g.size - 1) else ""
        return (art + " " + (e.kuerzel ?: e.wert) + mehr) to (if (e.kauf) true else if (e.verkauf) false else null)
    }
    val handel = ArrayList<WidgetKartenBau.Handel>()
    for (key in gefolgt) {
        when {
            key.startsWith("k:") && repo != null -> {
                val person = key.removePrefix("k:")
                val m = repo.stand.value.meldungen.filter { it.person == person }.maxByOrNull { it.datum } ?: continue
                val (t, kauf) = text(rethrowCancellation { repo.tradesOf(m) }.getOrNull().orEmpty()) ?: continue
                handel += WidgetKartenBau.Handel(m.name, t, kauf, Fmt.date(m.datum + TAG_HALB), m.datum)
            }
            key.startsWith("n:") -> {
                val person = key.removePrefix("n:")
                val m = senat?.meldungen?.filter { it.person == person }?.maxByOrNull { Politik.dayOf(it.eingang) } ?: continue
                val tag = Politik.dayOf(m.eingang)
                val (t, kauf) = text(m.geschaefte.map { Politik.businessOf(it, tag) }) ?: continue
                handel += WidgetKartenBau.Handel(m.name, t, kauf, Fmt.date(tag + TAG_HALB), tag)
            }
            key.startsWith("i:") -> {
                val inv = investoren.firstOrNull { it.id == key.removePrefix("i:") } ?: continue
                val tag = runCatching { java.time.LocalDate.parse(inv.aktuell?.stichtag.orEmpty()).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull() ?: continue
                handel += WidgetKartenBau.Handel(inv.name, "13F", null, Fmt.date(tag + TAG_HALB), tag)
            }
        }
    }
    val raenge = if (handel.isEmpty()) storedRanking()?.second.orEmpty().sortedByDescending { it.vorsprung }.map { WidgetKartenBau.Platz(it.name, it.vorsprung, it.kaeufe) } else emptyList()
    return WidgetKartenBau.copytrading(handel, raenge, stand, jetzt)
}

// Prediction markets: the events of the first category at Polymarket as when opening the page (cached),
// each with the leading side.
private suspend fun AppState.predictionCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val ereignisse = prognose.listOfItems(Prognose.Quelle.POLYMARKET, Prognose.POLY_KATEGORIEN.first().schluessel)?.ereignisse?.takeIf { it.isNotEmpty() } ?: return null
    val wetten = ereignisse.filter { it.maerkte.isNotEmpty() }.take(5).map { e ->
        val oben = if (e.binaer) e.maerkte.first() else e.maerkte.maxBy { it.chance }
        WidgetKartenBau.Wette(
            pmText(e.titel), oben.chance, oben.aenderung, if (e.binaer) "" else pmText(oben.titel), PmRouten.eventOf(e.quelle, e.id),
        )
    }
    return WidgetKartenBau.forecastOf(wetten, stand, jetzt)
}

// ------------------------------------------------------------ Cards from the account (on every draw)

// Orders, analytics and the portfolio tools from the account; amounts only without „Betraege ausblenden“.
// rueckgang: the value computed in AppState.maxRueckgang as in Analytics; without it the recorded history applies.
// kategorien: stored categories (Settings.kategorien) for rebalancing, quotes for the currencies of the portfolio check.
internal fun widgetCardsFromAccount(
    acc: Account, v: Valuation, verdeckt: Boolean, jetzt: Long, rueckgang: Double? = null,
    kategorien: String = "", quotes: Map<String, app.tryfolio.data.Quote> = emptyMap(),
    // Countries of the funds for the foreign currency of the portfolio check (AppState.etfLaender), empty without look-through.
    etfLaender: Map<String, Map<String, Double>> = emptyMap(),
): Map<String, WidgetKarte> {
    val offen = acc.orders.filter { it.status == OrderStatus.OPEN }.sortedByDescending { it.createdAt }.map { o ->
        val art = if (o.side == Side.BUY) S.buy else S.sell
        val typ = when (o.type) { OrderType.LIMIT -> S.limit; OrderType.STOP, OrderType.TRAILING_STOP -> S.stop; OrderType.MARKET -> "" }
        WidgetKartenBau.Auftrag(
            abbreviatedName(o.symbol, o.name), o.symbol, listOf(art, Fmt.qty(o.qty) + " " + S.pieces, typ).filter { it.isNotBlank() }.joinToString("  "),
            if (o.type == OrderType.MARKET) "" else Fmt.priceEuro(o.limitPrice),
        )
    }
    val plaene = acc.plans.filter { !it.paused }.map { p ->
        val naechster = Trading.nextExecution(p, jetzt)
        WidgetKartenBau.Plan(abbreviatedName(p.symbol, p.name), if (verdeckt) "••••" else Fmt.parseEuroAmount(p.amount), naechster, if (naechster > 0) Fmt.dayMonthNum(naechster) else "")
    }
    val aktiv = v.positions.filter { it.value > 0 }
    // Sold options: result with, premium as amount in the stake
    val einsatz = v.positions.sumOf { kotlin.math.abs(it.invested) }
    val rendite = if (aktiv.isNotEmpty() && einsatz > 0) (aktiv.sumOf { it.profit } + v.positions.filter { it.position.verkauft }.sumOf { it.profit }) / einsatz * 100 else null
    val groesste = aktiv.maxByOrNull { it.value }
    val gesamt = v.securities
    val aus = HashMap<String, WidgetKarte>()
    aus[WidgetKarten.ORDERS] = WidgetKartenBau.orders(offen, plaene, "", 0L)
    aus[WidgetVorgabe.cardKeys(WidgetKarten.ORDERS, WidgetVorgabe.ORDERS_ORDERS)] = WidgetKartenBau.orders(offen, plaene, "", 0L, WidgetVorgabe.ORDERS_ORDERS)
    aus[WidgetVorgabe.cardKeys(WidgetKarten.ORDERS, WidgetVorgabe.ORDERS_PLAENE)] = WidgetKartenBau.orders(offen, plaene, "", 0L, WidgetVorgabe.ORDERS_PLAENE)
    aus[WidgetKarten.ANALYTICS] = WidgetKartenBau.analytics(
        rendite, if (aktiv.isNotEmpty()) (rueckgang ?: widgetDrawdown(acc)) else null,
        groesste?.let { if (it.position.isDerivative) it.position.name else abbreviatedName(it.position.symbol, it.position.name) },
        groesste?.takeIf { gesamt > 0 }?.let { it.value / gesamt * 100 }, "", 0L,
    )
    // Own bets on the prediction markets: open bets with the probability of the chosen side
    val wetten = acc.wetten.filter { it.offen }.sortedByDescending { it.eroeffnet }.take(5).map {
        WidgetKartenBau.Wette(pmText(it.titel), it.kurs, null, pmText(it.seitenName.ifBlank { it.frage }), runCatching { PmRouten.eventOf(Prognose.Quelle.valueOf(it.quelle), it.ereignis) }.getOrDefault(""))
    }
    aus[WidgetVorgabe.cardKeys(WidgetKarten.PROGNOSE, WidgetVorgabe.PM_WETTEN)] =
        WidgetKartenBau.forecastOf(wetten, "", 0L, S.pmMyBets).copy(hinweis = S.widgetWettenLeer)
    // Without a position the portfolio check, diversification and rebalancing have nothing to show; the hint is already in the card
    if (aktiv.isEmpty()) {
        for (a in listOf(WidgetKarten.DEPOTCHECK, WidgetKarten.STREUUNG, WidgetKarten.UMSCHICHTEN)) aus[a] = WidgetKarte(WidgetKarten.titleOf(a), hinweis = S.widgetKeinePositionen, ziel = WidgetKarten.targetOf(a))
        return aus
    }

    // Portfolio check without ongoing fund costs (no fetch); sold options with the amount of their liability
    val werte = v.positions.filter { it.value > 0 || it.position.verkauft }.map { vp ->
        val s = vp.position.symbol
        val typ = Symbols.typeOf(s)
        DepotCheck.Wert(
            app.tryfolio.ui.positionDisplayName(vp.position), kotlin.math.abs(vp.value),
            when {
                vp.position.isDerivative -> DepotCheck.Art.DERIVAT
                typ == AssetType.ETF -> DepotCheck.Art.ETF
                typ == AssetType.CRYPTO -> DepotCheck.Art.KRYPTO
                typ == AssetType.STOCK -> DepotCheck.Art.AKTIE
                else -> DepotCheck.Art.SONST
            },
            quotes[s]?.nativeCurrency?.takeIf { it.isNotBlank() } ?: Symbols.find(s)?.currency ?: "EUR",
            Catalog.industryOf(s)?.let { S.industryName(it) } ?: Symbols.find(s)?.sector?.takeIf { it.isNotBlank() }?.let { S.sectorName(it) },
            vp.profitPct, symbol = if (vp.position.isDerivative) "" else s,
        )
    }
    val seit = jetzt - 365L * 86_400_000L
    val ordersJahr = acc.transactions.filter { (it.type == TxType.BUY || it.type == TxType.SELL) && it.ts >= seit && !it.via.startsWith("IMPORT") }
    val befunde = DepotCheck.verify(werte, acc.cash - acc.gebunden, ordersJahr.sumOf { it.fee }, ordersJahr.sumOf { it.qty * it.price }, ordersJahr.size, acc.plans.size, heim = app.tryfolio.engine.Regionen.homeCurrency(), etf = { s -> etfLaender[s] })
    aus[WidgetKarten.DEPOTCHECK] = WidgetKartenBau.portfolioCheckCard(
        befunde.map { b -> WidgetKartenBau.Befund(S.widgetCheckName(b.regel.name), when (b.stufe) { DepotCheck.Stufe.GUT -> 0; DepotCheck.Stufe.ACHTUNG -> 1; DepotCheck.Stufe.KRITISCH -> 2; DepotCheck.Stufe.HINWEIS -> 3 }) }, 0L,
    )

    // Diversification by asset classes
    val klassen = aktiv.groupBy { classOf(it) }.map { (k, l) -> WidgetKartenBau.Anteil(S.assetClass(k), l.sumOf { it.value } / aktiv.sumOf { it.value }) }
    aus[WidgetKarten.STREUUNG] = WidgetKartenBau.dispersionOf(
        groesste?.let { if (it.position.isDerivative) it.position.name else abbreviatedName(it.position.symbol, it.position.name) },
        groesste?.takeIf { gesamt > 0 }?.let { it.value / aktiv.sumOf { p -> p.value } }, klassen, 0L,
    )

    // Rebalancing: deviation from the stored target weights per category as on the page (without derivatives)
    val ohneDerivate = aktiv.filter { !it.position.isDerivative }
    if (ohneDerivate.size >= 2) {
        val gespeichert = Kategorien.readFrom(kategorien)
        val stand = if (gespeichert.vorgeschlagen) gespeichert else Kategorien.suggestionFor(ohneDerivate.map { Kategorien.Wert(it.key, it.value, S.assetClass(classOf(it))) })
        val plan = Kategorien.planOf(stand, ohneDerivate.map { it.key to it.value }, 0.0, true, S.katOhne)
        aus[WidgetKarten.UMSCHICHTEN] = WidgetKartenBau.rebalanceCard(plan.zeilen.filter { it.id != null }.map { WidgetKartenBau.Abweichung(it.name.ifBlank { "-" }, it.ist * 100.0, it.ziel * 100.0) }, 0L)
    } else aus[WidgetKarten.UMSCHICHTEN] = WidgetKarte(WidgetKarten.titleOf(WidgetKarten.UMSCHICHTEN), hinweis = S.widgetZuWenigPositionen, ziel = WidgetKarten.targetOf(WidgetKarten.UMSCHICHTEN))
    return aus
}

// Largest drawdown from the recorded history if AppState.maxRueckgang has no value yet.
private fun widgetDrawdown(acc: Account): Double = Rueckgang.recordedCapital(acc)

// ------------------------------------------------------------ Since 0.77: subpages and tools

private fun copyText(g: List<app.tryfolio.market.Kongress.Geschaeft>): Pair<String, Boolean?>? {
    val e = g.firstOrNull() ?: return null
    val art = if (e.kauf) S.vdKaeufe1 else if (e.verkauf) S.copySell else S.copyExchange
    val mehr = if (g.size > 1) " +" + (g.size - 1) else ""
    return (art + " " + (e.kuerzel ?: e.wert) + mehr) to (if (e.kauf) true else if (e.verkauf) false else null)
}

// Copytrading per tab: politics as ranking, Senate with the latest filings, executives with the largest purchases of the
// SEC filings (already loaded), investors with the last 13F, strategies with their risk, followed as before. The
// government has no rows for the widget; a tap opens the page.
private suspend fun AppState.copytradingCardSource(variante: String?, stand: String, jetzt: Long): WidgetKarte? {
    val ziel = WidgetKarten.targetOf(WidgetKarten.COPYTRADING)
    return when (variante) {
        null, WidgetVorgabe.COPY_GEFOLGT -> copytradingCardSource(stand, jetzt)?.let { k ->
            // With the tab „Gefolgt“ (followed) chosen, no ranking replaces the empty list
            if (variante == null || k.stand.startsWith(S.rgTitel).not()) k else k.copy(zeilen = emptyList(), hinweis = S.widgetCopyNiemand, stand = stand, titel = S.copyFollowing)
        }
        WidgetVorgabe.COPY_POLITIK -> {
            val raenge = storedRanking()?.second.orEmpty().sortedByDescending { it.vorsprung }.map { WidgetKartenBau.Platz(it.name, it.vorsprung, it.kaeufe) }
            WidgetKartenBau.copytrading(emptyList(), raenge, stand, jetzt)
        }
        WidgetVorgabe.COPY_SENAT -> {
            val d = senat ?: return null
            val handel = d.meldungen.sortedByDescending { Politik.dayOf(it.eingang) }.mapNotNull { m ->
                val tag = Politik.dayOf(m.eingang)
                val (t, kauf) = copyText(m.geschaefte.map { Politik.businessOf(it, tag) }) ?: return@mapNotNull null
                WidgetKartenBau.Handel(m.name, t, kauf, Fmt.date(tag + TAG_HALB), tag)
            }.take(6)
            WidgetKarte(S.copySenate, handel.map { WidgetZeile(it.person, it.text, it.kauf, unter = it.datum) }, hinweis = S.widgetCopyLeer, stand = stand, ziel = ziel, am = jetzt)
        }
        WidgetVorgabe.COPY_REGIERUNG -> WidgetKarte(S.copyGovernment, hinweis = S.widgetCopyRegierung, stand = stand, ziel = ziel, am = jetzt)
        WidgetVorgabe.COPY_VORSTAENDE -> {
            val ab = java.time.LocalDate.now().minusDays(30).toString()
            val l = sec.value?.geschaefte.orEmpty().filter { it.kauf && it.d >= ab && it.wert > 0 }.sortedByDescending { it.wert }.take(5)
            WidgetKarte(
                S.copyExecutives,
                l.map { WidgetZeile(it.e, Fmt.compactDollar(it.wert), true, unter = it.anzeigeName + "  " + Fmt.date(java.time.LocalDate.parse(it.d).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() + TAG_HALB), ziel = WidgetZiel.instrumentLink(it.k)) },
                hinweis = S.widgetCopyLeer, stand = stand, ziel = ziel, am = jetzt,
            )
        }
        WidgetVorgabe.COPY_INVESTOREN -> {
            val l = investoren.mapNotNull { inv -> inv.aktuell?.let { q -> Triple(inv.name, q.summe, q.stichtag) } }.sortedByDescending { it.second }.take(5)
            WidgetKarte(
                S.copyInvestors,
                l.map { (name, summe, tag) ->
                    val ms = runCatching { java.time.LocalDate.parse(tag).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() + TAG_HALB }.getOrNull()
                    WidgetZeile(name, Fmt.compactDollar(summe), unter = ms?.let { Fmt.date(it) }.orEmpty())
                },
                hinweis = S.widgetCopyLeer, stand = stand, ziel = ziel, am = jetzt,
            )
        }
        WidgetVorgabe.COPY_STRATEGIEN -> {
            val deutsch = settingsFlow.value.sprache.code == "de"
            val l = Strategien.alle.take(5)
            WidgetKarte(
                S.copyStrategies, l.map { WidgetZeile(if (deutsch) it.nameDe else it.nameEn, unter = when (it.risiko) { Strategien.Risiko.DEFENSIV -> S.copyDefensive; Strategien.Risiko.AUSGEWOGEN -> S.copyBalanced; Strategien.Risiko.OFFENSIV -> S.copyOffensive }) },
                hinweis = S.widgetCopyLeer, stand = stand, ziel = ziel, am = jetzt,
            )
        }
        else -> null
    }
}

// Prediction markets per tab: Kalshi like Polymarket, big bets of the day with amount; own bets come from the account.
private suspend fun AppState.predictionCardSource(variante: String?, stand: String, jetzt: Long): WidgetKarte? = when (variante) {
    WidgetVorgabe.PM_KALSHI -> {
        val ereignisse = prognose.listOfItems(Prognose.Quelle.KALSHI, Prognose.KALSHI_KATEGORIEN.first().schluessel)?.ereignisse?.takeIf { it.isNotEmpty() }
        ereignisse?.let { WidgetKartenBau.forecastOf(betsFrom(it), stand, jetzt, "Kalshi") }
    }
    // Without real money: the subline of the title says so
    WidgetVorgabe.PM_MANIFOLD -> {
        val ereignisse = prognose.listOfItems(Prognose.Quelle.MANIFOLD, app.tryfolio.market.PrognoseWeitere.MANIFOLD_KATEGORIEN.first().schluessel)?.ereignisse?.takeIf { it.isNotEmpty() }
        ereignisse?.let { WidgetKartenBau.forecastOf(betsFrom(it), stand, jetzt, "Manifold") }
    }
    WidgetVorgabe.PM_METACULUS -> {
        val ereignisse = prognose.mostImportant(Prognose.Quelle.METACULUS)?.ereignisse?.takeIf { it.isNotEmpty() }
        ereignisse?.let { WidgetKartenBau.forecastOf(betsFrom(it), stand, jetzt, "Metaculus  " + app.tryfolio.i18n.PrognoseQuellenTexte.t("art.kurz.METACULUS")) }
    }
    WidgetVorgabe.PM_GROSS -> {
        val l = app.tryfolio.engine.PrognoseAuswahl.largestOfferings(prognose.largeBets(Prognose.WettZeit.TAG).orEmpty()).take(5)
        if (l.isEmpty()) null else WidgetKarte(
            S.pmGross,
            l.map { WidgetZeile(pmText(it.titel), Fmt.compactDollar(it.betrag), it.kauf, unter = pmText(it.ausgang)) },
            hinweis = S.pmUnreachable, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.PROGNOSE), am = jetzt,
        )
    }
    WidgetVorgabe.PM_WETTEN -> null
    else -> predictionCardSource(stand, jetzt)
}

private fun betsFrom(ereignisse: List<Prognose.Ereignis>): List<WidgetKartenBau.Wette> = ereignisse.filter { it.maerkte.isNotEmpty() }.take(5).map { e ->
    val oben = if (e.binaer) e.maerkte.first() else e.maerkte.maxBy { it.chance }
    WidgetKartenBau.Wette(pmText(e.titel), oben.chance, oben.aenderung, if (e.binaer) "" else pmText(oben.titel), PmRouten.eventOf(e.quelle, e.id))
}

// Situation: the statements of the page last formed (memory, otherwise file, otherwise what is already on the device); no fetch.
private suspend fun AppState.situationCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val aussagen = lastSituation()?.aussagen ?: Lagebild.statementsOf(situationInput(gespeichert = true)).takeIf { it.isNotEmpty() } ?: return null
    val ereignisse = aussagen.flatMap { a ->
        a.kennzahlen.map { k ->
            val name = if (k.schluessel == "ENGPASS_SCHLECHTESTER") S.engName(k.zusatz.orEmpty()) else S.widgetSituationName(k.schluessel, k.zusatz.orEmpty())
            WidgetKartenBau.Ereignis(S.lbTopic(a.thema.name), name, lbValueText(k), k.auffaellig)
        }
    }
    return WidgetKartenBau.situationOf(ereignisse, stand, jetzt)
}

// Early warning signs: the same cached fetches as the Stimmung page.
private suspend fun AppState.earlyWarningCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val zeichen = earlyWarning().takeIf { it.isNotEmpty() } ?: return null
    return WidgetKartenBau.earlyWarning(zeichen.map { WidgetKartenBau.Warnzeichen(S.fwName(it.schluessel), warningValueText(it), it.ampel.ordinal) }, stand, jetzt)
}

// Market phase: the markets of the Stimmung page with phase and distance to the high.
private suspend fun AppState.marketPhaseCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val phasen = marketPhase().takeIf { it.isNotEmpty() } ?: return null
    return WidgetKartenBau.marketPhase(phasen.map { WidgetKartenBau.Phase(S.mpIndex(it.schluessel), it.art.name, it.korrektur, it.vomHoch, it.vomTief) }, stand, jetzt)
}

// Bubble risk: only the existing query of the bubble detector (stored for six hours).
private suspend fun AppState.bubbleCardSource(stand: String, jetzt: Long): WidgetKarte? {
    val b = bubbleSituation()
    val stufe = Blasen.overallOf(b.indikatoren) ?: return null
    val z = Blasen.tallyOf(b.indikatoren)
    val staerkste = Blasen.strongestIndicators(b.indikatoren, 5).map { WidgetKartenBau.Anzeichen(S.widgetBubbleName(it.schluessel, bubbleNameAll(it.schluessel)), bubbleValueText(it), it.ampel == Fruehwarnung.Ampel.ROT) }
    return WidgetKartenBau.bubbleSituation(stufe.ordinal, z.rot, z.gesamt, Blasen.shareOf(b.indikatoren) ?: 0.0, staerkste, Blasen.GRENZE_ERHOEHT, Blasen.GRENZE_HOCH, stand, jetzt)
}

// Dates: the next dates of the chosen kind from the Nasdaq calendars (cached), securities from portfolio and
// watchlist marked.
private suspend fun AppState.eventsCardSource(variante: String, stand: String, jetzt: Long): WidgetKarte? {
    val art = WidgetVorgabe.eventBaseVariant(variante)
    val ny = java.time.ZoneId.of("America/New_York")
    val heute = java.time.LocalDate.now(ny)
    val konto = account.value
    val eigene = (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet()
    fun dateOf(tag: Long) = Fmt.dayMonthNum(tag * 86_400_000L + TAG_HALB)
    val termine: List<WidgetKartenBau.Termin> = when (art) {
        WidgetVorgabe.TERMIN_WIRTSCHAFT -> {
            val tage = (0..6).map { heute.plusDays(it.toLong()) }
            val d = nasdaqEconomy(tage)
            if (d.values.all { it == null }) return null
            tage.flatMap { t -> d[t].orEmpty() }.filter { it.erwartet != null || it.ist != null }.take(40).map {
                WidgetKartenBau.Termin(it.name, dateOf(it.tag), it.land, false, it.tag * 1440L + (it.minute ?: 0))
            }
        }
        WidgetVorgabe.TERMIN_QUARTALE -> {
            val tage = (0..6).map { heute.plusDays(it.toLong()) }
            val d = quarterlyDates(tage)
            if (d.values.all { it == null }) return null
            val alle = tage.flatMap { t -> d[t].orEmpty() }
            // Scope (0.88): my securities, members of S&P 500, Nasdaq 100 and Dow Jones, the largest reports by market capitalization
            val auswahlQ = when (variante) {
                WidgetVorgabe.TERMIN_QUARTALE_MEINE -> alle.filter { it.symbol in eigene || it.eigen }
                WidgetVorgabe.TERMIN_QUARTALE_INDEX -> {
                    val mitglieder = app.tryfolio.market.Catalog.get().aktien.filter { a -> a.x.any { it == "SP500" || it == "NDX" || it == "DJIA" } }.map { it.s }.toSet()
                    alle.filter { it.symbol in mitglieder }
                }
                WidgetVorgabe.TERMIN_QUARTALE_GROSS -> alle.sortedByDescending { it.wert ?: 0.0 }.take(8)
                else -> alle
            }
            auswahlQ.map {
                WidgetKartenBau.Termin(Quartalszahlen.name(it.name), dateOf(it.tag), it.quartal.orEmpty(), it.symbol in eigene || it.eigen, it.tag)
            }
        }
        WidgetVorgabe.TERMIN_IPO -> {
            val l = ipoCalendar() ?: return null
            l.filter { (it.tag ?: 0L) >= heute.toEpochDay() }.map {
                WidgetKartenBau.Termin(it.name, dateOf(it.tag ?: heute.toEpochDay()), listOfNotNull(it.boerse, it.preis?.let { p -> app.tryfolio.ui.ipoPriceText(p) }).joinToString("  "), false, it.tag ?: 0L)
            }
        }
        else -> {
            val tage = (0..9).map { heute.plusDays(it.toLong()) }.filter { it.dayOfWeek != java.time.DayOfWeek.SATURDAY && it.dayOfWeek != java.time.DayOfWeek.SUNDAY }
            val d = nasdaqDividends(tage)
            if (d.values.all { it == null }) return null
            tage.flatMap { t -> d[t].orEmpty() }.map {
                WidgetKartenBau.Termin(
                    Quartalszahlen.name(it.name), dateOf(it.exTag), it.betrag?.let { b -> Fmt.price(b, "$") }.orEmpty(),
                    it.symbol in eigene || it.eigen, it.exTag,
                )
            }
        }
    }
    // Own securities first, then the rest; for dividends and quarterly reports with many dates the own and watched ones remain
    val auswahl = if (variante !in WidgetVorgabe.QUARTAL_UMFAENGE && termine.count { it.eigen } >= 3) termine.filter { it.eigen } else termine
    return WidgetKartenBau.eventsOf(variante, auswahl, stand, jetzt)
}

// Value of an early warning sign in the page's unit.
private fun warningValueText(z: Fruehwarnung.Zeichen): String = when (z.schluessel) {
    Fruehwarnung.ZINSKURVE, Fruehwarnung.SAHM -> (if (z.wert >= 0) "+" else "−") + Fmt.num(abs(z.wert), 2) + " " + S.fwPunkte
    Fruehwarnung.VIX -> Fmt.num(z.wert, 1)
    Fruehwarnung.VIX_STRUKTUR -> Fmt.num(z.wert, 2)
    Fruehwarnung.STRESS -> (if (z.wert >= 0) "+" else "−") + Fmt.num(abs(z.wert), 2)
    Fruehwarnung.HOCHZINS -> Fmt.num(z.wert, 2) + " " + S.fwPunkte
    else -> (if (z.wert >= 0) "+" else "−") + Fmt.pct(abs(z.wert), 1)
}

// Performance: time-weighted return since 1.1. and for one year, internal rate of return and largest drawdown since the start from the
// value series of the portfolio as in the tool; in memory only.
private suspend fun AppState.performanceCardSource(jetzt: Long): WidgetKarte? {
    val acc = account.value
    val bew = valuation.value
    if (acc.positions.isEmpty()) return null
    val reihe = portfolioValueSeries(this, bew).takeIf { it.size >= 2 } ?: return null
    val zone = java.time.ZoneId.systemDefault()
    val jahrAnfang = java.time.LocalDate.now(zone).withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val mk = takeoverPrices(this, acc.transactions)
    val (ytd, eins, alles) = withContext(Dispatchers.Default) {
        Triple(
            Performanceanalyse.calculate(reihe, acc.transactions, acc.cash, jahrAnfang, jetzt, zone, mk),
            Performanceanalyse.calculate(reihe, acc.transactions, acc.cash, jetzt - app.tryfolio.engine.PortfolioTools.JAHR_MS, jetzt, zone, mk),
            Performanceanalyse.calculate(reihe, acc.transactions, acc.cash, 0L, jetzt, zone, mk),
        )
    }
    return WidgetKartenBau.performance(
        ytd?.let { it.ttwror * 100 }, eins?.let { it.ttwror * 100 }, alles?.izf?.let { it * 100 }, alles?.maxRueckgang?.let { it * 100 },
        ytd?.kurve?.map { it.second }.orEmpty().let { WidgetZiel.thinOut(it, 40) }, jetzt,
    )
}

// Crash test: the value of the portfolio in the crises of the page (S&P 500 for comparison), worst case first; in memory only.
private suspend fun AppState.crashTestCardSource(jetzt: Long): WidgetKarte? {
    val items = valuation.value.positions.filter { it.value > 0 }
    if (items.isEmpty()) return null
    val symbole = items.map { it.position.symbol }.distinct()
    // The same prices as the crash test on the page: securities and S&P 500 as total return
    val cd = loadCrashData(this, symbole, jetzt)
    if (cd.refDaily.isEmpty() && cd.refLong.isEmpty()) return null
    val gesamt = items.sumOf { it.value }
    val krisen = app.tryfolio.engine.PortfolioTools.CRASHES.mapNotNull { crash ->
        val refMove = app.tryfolio.engine.PortfolioTools.windowReturn(cd.refDaily, crash.from, crash.to)
            ?: app.tryfolio.engine.PortfolioTools.windowReturn(cd.refLong, crash.from, crash.to) ?: return@mapNotNull null
        val danach = items.sumOf { vp -> shocked(this, vp, moveIn(vp.position.symbol, crash, cd, refMove).first, jetzt) }
        WidgetKartenBau.Krise(S.ptCrashName(crash.key), if (gesamt > 0) danach / gesamt - 1.0 else 0.0)
    }
    return if (krisen.isEmpty()) null else WidgetKartenBau.crashTestCard(krisen, jetzt)
}
