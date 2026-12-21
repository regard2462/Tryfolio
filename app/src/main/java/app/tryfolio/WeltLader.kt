package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.engine.Abhaengigkeiten
import app.tryfolio.engine.Durchschau
import app.tryfolio.engine.Einflussverzeichnis
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.engine.Empfindlichkeit
import app.tryfolio.engine.Engpaesse
import app.tryfolio.engine.Enso
import app.tryfolio.engine.GlobusGesamt
import app.tryfolio.engine.Imf
import app.tryfolio.engine.Katastrophen
import app.tryfolio.engine.Klima084
import app.tryfolio.engine.Konflikte
import app.tryfolio.engine.Lagebild
import app.tryfolio.engine.LandRisiko
import app.tryfolio.engine.Spannungen
import app.tryfolio.engine.Taetigkeit
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Catalog
import app.tryfolio.market.KursQuellen
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

// [Grosses Ganzes 0.73] Loading the inputs for the card "Abhaengigkeiten und Risiken", effect network and situation picture. Everything
// uses fetches and storage of the app; nothing is permanently loaded specially. Individual outages only leave out the
// affected row.

// Sector (keys as in Industry) from the Yahoo industry name if the catalog has none; the first match applies
private val YAHOO_BRANCHEN: List<Pair<String, String>> = listOf(
    "semiconductor" to "HALBLEITER", "auto manufacturers" to "FAHRZEUGE", "auto parts" to "FAHRZEUGE", "airlines" to "LUFTFAHRT",
    "aerospace" to "LUFTFAHRT", "oil & gas" to "OEL_GAS", "uranium" to "BERGBAU", "gold" to "BERGBAU", "silver" to "BERGBAU",
    "copper" to "BERGBAU", "metals & mining" to "BERGBAU", "steel" to "BERGBAU", "aluminum" to "BERGBAU", "coal" to "BERGBAU",
    "chemicals" to "CHEMIE", "agricultural inputs" to "CHEMIE", "banks" to "BANKEN", "insurance" to "VERSICHERUNG",
    "reit" to "IMMOBILIEN", "real estate" to "IMMOBILIEN", "utilities" to "VERSORGER", "software" to "SOFTWARE",
    "computer hardware" to "COMPUTER", "consumer electronics" to "ELEKTRO", "electronic components" to "ELEKTRO",
    "electrical equipment" to "ELEKTRO", "biotechnology" to "BIOTECH", "drug manufacturers" to "PHARMA", "medical" to "GESUNDHEIT",
    "healthcare" to "GESUNDHEIT", "telecom" to "TELEKOM", "communication equipment" to "TELEKOM", "machinery" to "MASCHINEN",
    "engineering & construction" to "BAU", "building" to "BAU", "construction" to "BAU", "marine shipping" to "VERKEHR",
    "trucking" to "VERKEHR", "railroads" to "VERKEHR", "freight" to "VERKEHR", "packaged foods" to "NAHRUNG", "beverages" to "NAHRUNG",
    "farm products" to "NAHRUNG", "confectioners" to "NAHRUNG", "solar" to "UMWELT", "waste management" to "UMWELT",
)

internal fun industriesFromYahoo(industry: String?, sector: String? = null): String? {
    val i = industry?.lowercase().orEmpty()
    if (i.isNotBlank()) YAHOO_BRANCHEN.firstOrNull { i.contains(it.first) }?.let { return it.second }
    return null
}

// Headquarters, country of operation and exchange of a single security, the same way as the diversification in the portfolio
suspend fun AppState.stockOrigin(symbol: String, profile: MarketApi.Profile?): Taetigkeit.Herkunft? = runCatching {
    val t = Taetigkeit
    val katalog = withContext(Dispatchers.IO) { Catalog.get() }.aktien.firstOrNull { it.s == symbol }
    val katSitz = katalog?.c?.takeIf { it.isNotBlank() } ?: if (KursQuellen.isExternalSymbol(symbol)) t.exchangeOf(symbol) else null
    val karte = globeMap() ?: return@runCatching Taetigkeit.Herkunft(katSitz, null, t.exchangeOf(symbol))
    val namen = Taetigkeit.Namen(karte.laender.filter { it.a2.isNotEmpty() }.associate { it.en to it.a2 })
    val text = Plattform.asset("globus/taetigkeit.json").decodeToString()
    val sitz = katSitz ?: profile?.country?.takeIf { it.isNotBlank() }?.let { namen.code(it) }
    val roh = t.originOf(sitz, symbol, profile?.description.orEmpty(), t.isResourceBusiness(profile?.sector, katalog?.i), namen)
    t.refineOrigin(roh, symbol, t.parseOriginFile(text), account.value.herkunftWahl[symbol], t.parseHeadquarters(text))
}.getOrNull()

// Value picture of a catalog security or of a security with origin; the sector comes from the catalog, otherwise from Yahoo
// zusatz: further descriptions of the security (Wikipedia, English and German), so that the assignment works with what the
// page shows under "Informationen", even if Yahoo delivers no profile
fun stockPictureOf(symbol: String, herkunft: Taetigkeit.Herkunft?, profile: MarketApi.Profile?, zusatz: String = ""): Wertbild {
    val katalog = Catalog.loaded()?.aktien?.firstOrNull { it.s == symbol }
    val branche = katalog?.i?.takeIf { it.isNotBlank() } ?: industriesFromYahoo(profile?.industry, profile?.sector)
    return Wertbild(
        symbol, branche, herkunft?.land ?: katalog?.c?.takeIf { it.isNotBlank() }, herkunft?.sitz ?: katalog?.c?.takeIf { it.isNotBlank() },
        industrie = profile?.industry?.takeIf { it.isNotBlank() }, beschreibung = listOf(profile?.description.orEmpty(), zusatz).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() },
    )
}

// Index over the catalog (once per loaded catalog): symbol, ISIN and first word of the company name. Without it, for every
// portfolio symbol outside the catalog (currencies, crypto, ETFs, bonds) a name comparison with regex ran against all catalog securities.
private class KatalogIndex(
    val nachKuerzel: Map<String, Catalog.Stock>,
    val nachIsin: Map<String, String>,
    val nachNamenswort: Map<String, List<Catalog.Stock>>,
)

@Volatile private var katalogIndexStand: Pair<List<Catalog.Stock>, KatalogIndex>? = null

private fun catalogIndex(a: List<Catalog.Stock>): KatalogIndex {
    katalogIndexStand?.let { if (it.first === a) return it.second }
    val kuerzel = HashMap<String, Catalog.Stock>(a.size * 2)
    val isins = HashMap<String, String>()
    val worte = HashMap<String, MutableList<Catalog.Stock>>()
    for (x in a) {
        kuerzel.putIfAbsent(x.s, x)
        Symbols.find(x.s)?.isin?.takeIf { it.isNotBlank() }?.let { isins.putIfAbsent(it, x.s) }
        app.tryfolio.market.Gleichwerte.stemOf(x.n).firstOrNull()?.let { worte.getOrPut(it) { ArrayList() }.add(x) }
    }
    val neu = KatalogIndex(kuerzel, isins, worte)
    katalogIndexStand = a to neu
    return neu
}

// Builds the catalog index in advance (call off the main thread)
fun warmUpCatalogIndex() { Catalog.loaded()?.aktien?.let { catalogIndex(it) } }

// Light value picture only from the catalog (without fetches), e.g. for positions in the portfolio and ETF constituents
fun catalogStockPicture(symbol: String, name: String? = null): Wertbild {
    val aktien = Catalog.loaded()?.aktien
    val index = aktien?.let { catalogIndex(it) }
    // If the portfolio holds a different listing (NVD.DE) than the catalog (NVDA), the main listing applies: first the app's
    // assignment, then the same ISIN
    val hauptnotierung = aktien?.takeIf { symbol !in index!!.nachKuerzel }?.let { a ->
        val kandidat = app.tryfolio.market.Symbolabbild.canonicalCycleKey(symbol).takeIf { it != symbol && it in index!!.nachKuerzel }
        kandidat ?: Symbols.find(symbol)?.isin?.takeIf { it.isNotBlank() }?.let { isin -> index!!.nachIsin[isin] }
            // Otherwise the known secondary listings of the same stock, lastly the company name without legal form (NVIDIA Corporation against NVIDIA)
            ?: app.tryfolio.market.Gleichwerte.familien.value[symbol].orEmpty().firstNotNullOfOrNull { f -> index!!.nachKuerzel[f]?.s }
            ?: (name ?: Symbols.find(symbol)?.name)?.takeIf { it.isNotBlank() }?.let { n -> app.tryfolio.market.Gleichwerte.stemOf(n).firstOrNull()?.let { w -> index!!.nachNamenswort[w]?.firstOrNull { x -> app.tryfolio.market.Gleichwerte.namesMatch(n, x.n) }?.s } }
    }
    val k = index?.nachKuerzel?.get(hauptnotierung ?: symbol)
    return Wertbild(symbol, k?.i?.takeIf { it.isNotBlank() }, k?.c?.takeIf { it.isNotBlank() }, k?.c?.takeIf { it.isNotBlank() }, kanon = hauptnotierung)
}

// Map of the world's countries for names and page links; null without data
suspend fun AppState.countryNames(): Map<String, Pair<String, String>> = runCatching {
    // If territories share a code (Australia and its external territories, Brazil and an island), the main territory applies
    globeMap()?.let { k -> k.laender.map { it.a2 }.filter { it.isNotEmpty() }.distinct().mapNotNull { a2 -> k.landByA2(a2)?.let { a2 to (it.de to it.en) } }.toMap() }.orEmpty()
}.getOrDefault(emptyMap())

// Tension values that are already stored (without a fetch)
suspend fun AppState.storedTensions(): Map<String, Spannungen.Wert> = withContext(Dispatchers.IO) {
    Spannungen.GEBIETE.mapNotNull { g -> storedTension(g.id)?.let { g.id to it } }.toMap()
}

// Price sensitivity of a security against market and the proxy series; result null if the series is too short
suspend fun AppState.priceSensitivity(symbol: String): Empfindlichkeit.Ergebnis? = coroutineScope {
    val wert = async { nativePrices(symbol) }
    val markt = async { nativePrices(Empfindlichkeit.Faktor.MARKT.symbol) }
    val weitere = Empfindlichkeit.Faktor.entries.filter { it != Empfindlichkeit.Faktor.MARKT }.map { f -> f to async { nativePrices(f.symbol) } }
    val w = wert.await(); val m = markt.await()
    val reihen = weitere.mapNotNull { (f, a) -> a.await().takeIf { it.size >= 200 }?.let { f to it } }.toMap()
    if (w.size < 200 || m.size < 200) null else withContext(Dispatchers.Default) { Empfindlichkeit.calculateIt(w, m, reihen, 0L) }
}

// Everything for the rows of a stock. nurLeicht: without the fetches of the live states and the price sensitivity.
suspend fun AppState.dependencyInput(w: Wertbild, herkunft: Taetigkeit.Herkunft?, usWert: Boolean): Abhaengigkeiten.Eingabe = coroutineScope {
    val land = w.land
    val karteJob = async { runCatching { globeMap() }.getOrNull() }
    val engpass = async { runCatching { storedChokepoints() }.getOrNull() ?: runCatching { chokepointOverview() }.getOrNull() }
    val spannung = async { runCatching { storedTensions() }.getOrDefault(emptyMap()) }
    val empf = async { runCatching { priceSensitivity(w.symbol) }.getOrNull() }
    val landJob = async { if (land != null) runCatching { loadFinderCountryRisk() } }
    val karte = karteJob.await()
    val l = land?.let { karte?.landByA2(it) }
    landJob.await()
    val landPunkte = land?.let { finderLandFakten?.get(it)?.let { f -> LandRisiko.pointsOf(f) } }
    val imf = runCatching { storedImf() ?: imfData() }.getOrNull()
    val jahr = LocalDate.now().year
    // The same additional figures as the globe layer, so that the points agree
    val zusatz = if (l == null) null else (storedGlobeExtras() ?: runCatching { kotlinx.coroutines.withTimeoutOrNull(10_000L) { globeExtras() } }
        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull())?.get(l.a3)
    val gesamt = if (l != null && imf != null) GlobusGesamt.calculateIt(imf, l.a3, jahr, zusatz) else null
    val kat = if (l != null) runCatching { disasterData() }.getOrNull()?.let { Katastrophen.forItem(it, l.a3, LocalDate.now()) } else null
    val u = engpass.await()
    val e = empf.await()
    Abhaengigkeiten.Eingabe(
        wert = w, taetigkeit = herkunft?.taetig, gesamtbild = gesamt?.punkte, gesamtbildJahr = gesamt?.jahr ?: 0,
        landPunkte = landPunkte, landFakten = land?.let { finderLandFakten?.get(it) },
        katastrophen = kat?.size, katastrophenRot = kat?.count { it.rot } ?: 0,
        engpaesse = u?.lage.orEmpty(),
        spannungen = spannung.await(), empfindlichkeit = e, empfindlichkeitZuKurz = e == null, usWert = usWert,
        landStand = LocalDate.now().toEpochDay(),
    )
}

// ETF: the largest positions with value picture from the catalog and their share
suspend fun AppState.etfLookThroughPositions(symbol: String): Pair<List<Pair<Wertbild, Double>>, Double>? {
    val b = etfHoldings(symbol) ?: return null
    if (b.positionen.isEmpty()) return null
    return b.positionen.map { catalogStockPicture(it.symbol) to it.anteil } to b.positionen.sumOf { it.anteil }
}

// Holdings for the effect network: portfolio (directly held stocks and companies in ETFs with their share of the whole portfolio) and
// watchlist (without share). Derivatives and the ETFs themselves do not count.
suspend fun AppState.impactHoldings(): Pair<List<Bestand>, List<Bestand>> = impactHoldingsWithLookThrough(false).let { it.depot to it.watch }

// [0.88 Welle 2] durchgeschaut: share of the portfolio that the look-through resolved with full holdings lists (null: not computed)
class WirkungsBestand(val depot: List<Bestand>, val watch: List<Bestand>, val durchgeschaut: Double? = null)

// vollstaendig false: as before the ten largest positions per ETF (Yahoo, fast, without large fetches). true: the overall look-through
// with the providers' full holdings lists (only in the effect network itself, never in the background); if it fails, the fast one applies.
// A company counts once: direct share plus share via ETFs (WirkungsDurchschau).
suspend fun AppState.impactHoldingsWithLookThrough(vollstaendig: Boolean): WirkungsBestand {
    val pos = valuation.value.positions.filter { !it.position.isDerivative && it.value > 0 }
    val summe = pos.sumOf { it.value }
    val gewichte = pos.groupBy { it.position.symbol }.mapValues { (_, l) -> if (summe > 0) l.sumOf { it.value } / summe else 0.0 }
    val namen = pos.associate { it.position.symbol to it.position.name }
    var durchgeschaut: Double? = null
    val voll = if (!vollstaendig) null else runCatching { portfolioLookThrough085() }.getOrNull()?.takeIf { it.etfAufgeloest > 0 }
    val etf = if (voll != null) {
        durchgeschaut = voll.abdeckungPct / 100.0
        app.tryfolio.engine.WirkungsDurchschau.sharesFromPortfolio(voll)
    } else app.tryfolio.engine.WirkungsDurchschau.sharesFromLookThrough(runCatching { portfolioLookThrough() }.getOrDefault(emptyList()))
    val direkt = gewichte.filter { (s, _) -> Symbols.typeOf(s) == AssetType.STOCK }.map { (s, g) -> Bestand(catalogStockPicture(s, namen[s]), namen[s] ?: s, g) }
    val depot = app.tryfolio.engine.WirkungsDurchschau.mergeEntries(
        direkt, etf, schluessel = { s -> Durchschau.isSameAs(catalogStockPicture(s).kanon ?: s) }, wertbild = { s, n -> catalogStockPicture(s, n) },
    )
    val gehalten = depot.map { it.wert.symbol }.toSet()
    val watch = account.value.watchlist.filter { it !in gehalten && Symbols.typeOf(it) == AssetType.STOCK }
        .map { Bestand(catalogStockPicture(it), Symbols.find(it)?.name ?: it, 0.0) }
    return WirkungsBestand(depot, watch, durchgeschaut)
}

// Measurements of price sensitivity for the largest positions (at most ten), for the measured direction in the network
suspend fun AppState.impactMeasurements(bestand: List<Bestand>): Map<String, Empfindlichkeit.Ergebnis> = coroutineScope {
    bestand.sortedByDescending { it.gewicht }.take(10).map { b -> async { b.wert.symbol to runCatching { priceSensitivity(b.wert.symbol) }.getOrNull() } }
        .awaitAll().mapNotNull { (s, e) -> e?.let { s to it } }.toMap()
}

// Time limit per fetch of the situation: a fetch that hangs does not hold up the page; what is missing stays from the last state
private const val LAGE_FRIST_MS = 15_000L

private suspend fun <T : Any> withSituationTimeout(ms: Long, block: suspend () -> T?): T? =
    try { kotlinx.coroutines.withTimeoutOrNull(ms) { block() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

// Stored state of a risk source without a fetch (file risiken/<name>.json: "<Abrufzeit>\n<Inhalt>")
private suspend fun <T : Any> AppState.storedRisk(name: String, ser: kotlinx.serialization.KSerializer<T>): T? = withContext(Dispatchers.IO) {
    runCatching {
        val text = SichereDatei(File(File(store.ordner, "risiken"), "$name.json")).readFrom().toString(Charsets.UTF_8)
        app.tryfolio.engine.Laenderrisiken.readFrom(ser, text.substringAfter('\n'))
    }.getOrNull()
}

// Input of the situation picture from the app's storage and fetches.
// gespeichert = true: only what is already on the device, without network (immediate first display).
// Otherwise all fetches run at the same time, each with a time limit and with the app's cache as fallback; the
// breakthroughs (many fetches, only one number of the page) are never awaited if a state already exists.
suspend fun AppState.situationInput(gespeichert: Boolean = false): Lagebild.Eingabe = coroutineScope {
    val jetzt = System.currentTimeMillis()
    if (gespeichert) {
        val konflikte = async { runCatching { conflictState() }.getOrNull() }
        val spannung = async { runCatching { storedTensions() }.getOrDefault(emptyMap()) }
        val engpass = async { runCatching { storedChokepoints() }.getOrNull() }
        val status = async { storedRisk("enso-status", Enso.Status.serializer()) }
        val index = async { storedRisk("enso-index", Enso.Index.serializer()) }
        val kat = async { storedRisk("gdacs", Katastrophen.Stand.serializer()) }
        val klima = async { Klima084.QUELLEN.mapNotNull { q -> storedRisk("klima-" + q.schluessel, Klima084.Reihe.serializer())?.let { q.schluessel to it } }.toMap() }
        return@coroutineScope Lagebild.Eingabe(
            jetzt = jetzt, imf = storedImf(), jahr = LocalDate.now().year, konflikte = konflikte.await(),
            spannungen = spannung.await(), engpaesse = engpass.await(), ensoStatus = status.await(), ensoIndex = index.await(),
            katastrophen = kat.await(), klima = klima.await(), durchbrueche = breakthroughState(),
        )
    }
    val imf = async { withSituationTimeout(LAGE_FRIST_MS) { imfData() } ?: storedImf() }
    val zins = async { withSituationTimeout(LAGE_FRIST_MS) { rateExpectation() } }
    val konflikte = async { runCatching { conflictState() }.getOrNull() }
    val spannung = async { runCatching { storedTensions() }.getOrDefault(emptyMap()) }
    val engpass = async { withSituationTimeout(LAGE_FRIST_MS) { chokepointOverview() } ?: runCatching { storedChokepoints() }.getOrNull() }
    val status = async { withSituationTimeout(LAGE_FRIST_MS) { ensoStatus() } }
    val index = async { withSituationTimeout(LAGE_FRIST_MS) { ensoIndex() } }
    val kat = async { withSituationTimeout(LAGE_FRIST_MS) { disasterData() } }
    val klima = async { withSituationTimeout(LAGE_FRIST_MS) { allClimateSeries() }.orEmpty() }
    val db = async {
        val stand = breakthroughState()
        if (stand != null) { breakthroughsInBackground(); stand }
        else (withSituationTimeout(4_000L) { breakthroughsOf() } ?: run { breakthroughsInBackground(); null })
    }
    Lagebild.Eingabe(
        jetzt = jetzt, imf = imf.await(), jahr = LocalDate.now().year, zins = zins.await(), konflikte = konflikte.await(),
        spannungen = spannung.await(), engpaesse = engpass.await(), ensoStatus = status.await(), ensoIndex = index.await(),
        katastrophen = kat.await(), klima = klima.await(), durchbrueche = db.await(),
    )
}

// Last known state of the situation: in memory, otherwise from lagebild-stand.json
@Volatile private var lagebildLetzterStand: Lagebild.Stand? = null

// Last known state, only from memory (immediately, without file): for the first build of the page without a jump
fun AppState.situationInMemory(): Lagebild.Stand? = lagebildLetzterStand

suspend fun AppState.lastSituation(): Lagebild.Stand? {
    lagebildLetzterStand?.let { return it }
    val s = withContext(Dispatchers.IO) {
        runCatching { Lagebild.parseSituation(SichereDatei(File(store.ordner, "lagebild-stand.json")).readFrom().toString(Charsets.UTF_8)) }.getOrNull()
    }
    if (s != null && lagebildLetzterStand == null) lagebildLetzterStand = s
    return lagebildLetzterStand
}

suspend fun AppState.saveSituation(s: Lagebild.Stand) {
    if (s.aussagen.isEmpty()) return
    lagebildLetzterStand = s
    withContext(Dispatchers.IO) {
        runCatching { SichereDatei(File(store.ordner, "lagebild-stand.json")).writeOut(Lagebild.serializeSituation(s).toByteArray(Charsets.UTF_8)) }
    }
}

// State at the last opening of the situation picture page (lagebild.json in the storage folder)
private fun AppState.situationFile() = SichereDatei(File(store.ordner, "lagebild.json"))

suspend fun AppState.rememberedSituation(): Lagebild.Gemerkt? = withContext(Dispatchers.IO) {
    runCatching { Lagebild.readFrom(situationFile().readFrom().toString(Charsets.UTF_8)) }.getOrNull()
}

suspend fun AppState.rememberSituation(g: Lagebild.Gemerkt) = withContext(Dispatchers.IO) {
    runCatching { situationFile().writeOut(Lagebild.writeOut(g).toByteArray(Charsets.UTF_8)) }
}
