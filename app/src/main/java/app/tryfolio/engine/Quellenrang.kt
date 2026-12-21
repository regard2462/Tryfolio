package app.tryfolio.engine

import app.tryfolio.data.AssetType

// [0.81] Central ranking of the data sources: per data type and asset class the sources in the order in which they are asked.
// The main source is always first. The chains in market/MarketApi.kt are built from this list (kette), the other
// places in the code carry markers "rang:art:quelle" that a test checks against this list. The UI (profile,
// Datenquellen) shows the same list. Pure calculation, without network.
//
// Optional additional sources hook in via QuellenrangZusatz, not in the lists below.
object Quellenrang {

    enum class Datenart {
        KURS, HISTORIE_TAGE, HISTORIE_INTRADAY, SUCHE, PROFIL, ABSCHLUESSE, DIVIDENDEN, SPLITS, ETF_BESTAND, OPTIONSKETTE, TERMINE,
        ANALYSTEN, NACHRICHTEN,
    }

    enum class Klasse { US_AKTIE, EU_AKTIE, WELT_AKTIE, ETF_USA, ETF_EUROPA, INDEX, KRYPTO, DEVISEN, ROHSTOFF, ANLEIHE }

    // When a level is asked. SONDERQUELLE and KENNNUMMER run outside the chain (own fetch) and do not count
    // in the common order.
    enum class Bedingung(val inKette: Boolean) {
        IMMER(true), MIT_SCHLUESSEL(true), MIT_KONTAKT(true), OFFENE_SEITE(true), SONDERQUELLE(false), KENNNUMMER(false),
    }

    // What the consent dialog warns about: INOFFIZIELL = undocumented endpoint of the website, BEDINGUNGEN = documented
    // API whose terms restrict use (such as to private, non-commercial use).
    enum class Hinweis { INOFFIZIELL, BEDINGUNGEN }

    data class Stufe(val quelle: String, val bedingung: Bedingung = Bedingung.IMMER)

    enum class Zugang { OFFEN, SCHLUESSEL, KONTAKT }

    // schluessel: ID in lists and settings; artId: entry in the source bundle that can block the source; hosts: addresses
    // that are not even asked when the source is switched off (only hosts serving exclusively this source);
    // schaltbar: false for sources on the device (catalog).
    data class Quelle(
        val schluessel: String, val name: String, val nameEn: String = name, val artId: String? = null,
        val hosts: List<String> = emptyList(), val zugang: Zugang = Zugang.OFFEN, val schaltbar: Boolean = true,
        // Unofficial API or terms only for personal and educational use: off after installation
        // until the user switches it on and confirms the note (Quellenwahl.zugestimmt)
        val zustimmung: Boolean = false,
        // [Legal] Type of the note in the consent dialog: unofficial API or open API with terms
        val hinweis: Hinweis = Hinweis.INOFFIZIELL,
    ) {
        fun displayOf(deutsch: Boolean) = if (deutsch) name else nameEn
    }

    object Q {
        const val YAHOO = "yahoo"
        const val KRAKEN = "kraken"
        const val BINANCE = "binance"
        const val FINNHUB = "finnhub"
        const val MASSIVE = "massive"
        const val TIINGO = "tiingo"
        const val TWELVE = "twelve"
        const val EZB = "ezb"
        const val FRANKFURTER = "frankfurter"
        const val EIA = "eia"
        const val PINKSHEET = "pinksheet"
        const val EIGENE = "eigene"
        const val SEC = "sec"
        const val COINGECKO = "coingecko"
        const val NASDAQ = "nasdaq"
        const val ALPHAVANTAGE = "alphavantage"
        const val GOOGLENEWS = "googlenews"
        const val OPENFIGI = "openfigi"
        const val MOEX = "moex"
        const val TREASURY = "treasury"
        const val BUNDESBANK = "bundesbank"
        const val LOKAL = "lokal"
        const val CNNFG = "cnnfg"
        const val AAII = "aaii"
        const val CBOE = "cboe"
        const val STOOQ = "stooq"
        const val INDIENBOERSEN = "indienboersen"
        const val FMPLOGOS = "fmplogos"
    }

    private val BASIS_QUELLEN: List<Quelle> = listOf(
        Quelle(Q.YAHOO, "Yahoo Finance", artId = "yahoo", hosts = listOf("yahoo.com"), zustimmung = true),
        Quelle(Q.KRAKEN, "Kraken", artId = "kursfrei", hosts = listOf("api.kraken.com", "futures.kraken.com"), zustimmung = true, hinweis = Hinweis.BEDINGUNGEN),
        Quelle(Q.BINANCE, "Binance", artId = "kursfrei", hosts = listOf("data-api.binance.vision")),
        Quelle(Q.FINNHUB, "Finnhub", artId = "nachrichten", hosts = listOf("finnhub.io"), zugang = Zugang.SCHLUESSEL),
        Quelle(Q.MASSIVE, "Massive", artId = "kursrueckfall", hosts = listOf("massive.com", "polygon.io"), zugang = Zugang.SCHLUESSEL),
        Quelle(Q.TIINGO, "Tiingo", artId = "kursrueckfall", hosts = listOf("tiingo.com"), zugang = Zugang.SCHLUESSEL),
        Quelle(Q.TWELVE, "Twelve Data", artId = "kursrueckfall", hosts = listOf("twelvedata.com"), zugang = Zugang.SCHLUESSEL),
        Quelle(Q.EZB, "EZB", "ECB", artId = "ezb"),
        Quelle(Q.FRANKFURTER, "Frankfurter", artId = "kursfrei", hosts = listOf("api.frankfurter.dev")),
        Quelle(Q.EIA, "EIA Spot", "EIA spot"),
        Quelle(Q.PINKSHEET, "Weltbank Pink Sheet", "World Bank Pink Sheet", hosts = listOf("thedocs.worldbank.org")),
        Quelle(Q.EIGENE, "Eigene Kursdatei", "Own price file"),
        Quelle(Q.SEC, "SEC", artId = "sec", hosts = listOf("sec.gov"), zugang = Zugang.KONTAKT),
        Quelle(Q.COINGECKO, "CoinGecko", artId = "coingecko", hosts = listOf("api.coingecko.com")),
        Quelle(Q.NASDAQ, "Nasdaq", artId = "nasdaq", hosts = listOf("api.nasdaq.com"), zustimmung = true),
        Quelle(Q.ALPHAVANTAGE, "Alpha Vantage", artId = "nachrichten", hosts = listOf("alphavantage.co"), zugang = Zugang.SCHLUESSEL),
        Quelle(Q.GOOGLENEWS, "Google News", hosts = listOf("news.google.com"), zustimmung = true),
        Quelle(Q.OPENFIGI, "OpenFIGI", hosts = listOf("api.openfigi.com")),
        Quelle(Q.MOEX, "Moskauer Börse", "Moscow Exchange", hosts = listOf("iss.moex.com"), zustimmung = true, hinweis = Hinweis.BEDINGUNGEN),
        Quelle(Q.CNNFG, "CNN Fear & Greed", "CNN Fear & Greed", hosts = listOf("cnn.io", "cnn.com"), zustimmung = true),
        Quelle(Q.AAII, "AAII Stimmungsumfrage", "AAII sentiment survey", hosts = listOf("aaii.com"), zustimmung = true),
        Quelle(Q.CBOE, "Cboe", "Cboe", hosts = listOf("cboe.com"), zustimmung = true, hinweis = Hinweis.BEDINGUNGEN),
        Quelle(Q.STOOQ, "Stooq", "Stooq", hosts = listOf("stooq.com", "stooq.pl"), zustimmung = true),
        Quelle(Q.INDIENBOERSEN, "NSE und BSE Indien", "NSE and BSE India", hosts = listOf("nseindia.com", "bseindia.com"), zustimmung = true),
        Quelle(Q.FMPLOGOS, "FMP-Logos", "FMP logos", hosts = listOf("images.financialmodelingprep.com"), zustimmung = true, hinweis = Hinweis.BEDINGUNGEN),
        Quelle(Q.TREASURY, "US-Finanzministerium", "US Treasury"),
        Quelle(Q.BUNDESBANK, "Bundesbank"),
        Quelle(Q.LOKAL, "Katalog der App", "App catalog", schaltbar = false),
    )

    // All sources including optional additional sources
    val QUELLEN: List<Quelle> get() = allOf()

    private val BASIS_INDEX: Map<String, Quelle> = BASIS_QUELLEN.associateBy { it.schluessel }

    // Without additional sources (normal case) without a new list: every fetch asks here
    internal fun allSources(): List<Quelle> = allOf()

    private fun allOf(): List<Quelle> = QuellenrangZusatz.sourcesOf().let { z -> if (z.isEmpty()) BASIS_QUELLEN else BASIS_QUELLEN + z }

    fun quelle(schluessel: String): Quelle? = BASIS_INDEX[schluessel] ?: QuellenrangZusatz.sourcesOf().firstOrNull { it.schluessel == schluessel }

    fun name(schluessel: String, deutsch: Boolean): String = quelle(schluessel)?.displayOf(deutsch) ?: schluessel

    // Source for the identifier a price carries in Quote.exchange (Kraken, Finnhub, Massive ...); null for any other name
    fun sourceByDisplayName(name: String?): Quelle? =
        name?.takeIf { it.isNotBlank() }?.let { n ->
            // The own price file is in Quote.exchange as "Eigene Datei"
            if (n.equals("Eigene Datei", true)) quelle(Q.EIGENE) else QUELLEN.firstOrNull { it.name.equals(n, true) || it.nameEn.equals(n, true) }
        }

    // Levels a source gets without an addition: from its access
    private fun sourceCondition(schluessel: String): Bedingung = when (quelle(schluessel)?.zugang) {
        Zugang.SCHLUESSEL -> Bedingung.MIT_SCHLUESSEL
        Zugang.KONTAKT -> Bedingung.MIT_KONTAKT
        else -> Bedingung.IMMER
    }

    private fun s(vararg k: String): List<Stufe> = k.map { Stufe(it, sourceCondition(it)) }

    private fun specialStage(k: String, b: Bedingung = Bedingung.SONDERQUELLE) = Stufe(k, b)

    private val US_KURS = s(Q.YAHOO, Q.FINNHUB, Q.MASSIVE, Q.TIINGO, Q.TWELVE, Q.EIGENE)
    private val NUR_YAHOO_EIGENE = s(Q.YAHOO, Q.EIGENE)
    private val KRYPTO_KURS = s(Q.YAHOO, Q.KRAKEN, Q.BINANCE, Q.FINNHUB, Q.EIGENE)
    // Commodities: Yahoo, then the EIA spot prices (only crude oil and natural gas, daily values), last the own price file
    private val ROHSTOFF_KURS = s(Q.YAHOO, Q.EIA, Q.EIGENE)
    private val YAHOO = s(Q.YAHOO)
    private val LEER = emptyList<Stufe>()

    private val BASIS: Map<Datenart, Map<Klasse, List<Stufe>>> = mapOf(
        Datenart.KURS to mapOf(
            Klasse.US_AKTIE to US_KURS,
            Klasse.ETF_USA to US_KURS,
            Klasse.EU_AKTIE to NUR_YAHOO_EIGENE,
            Klasse.WELT_AKTIE to listOf(specialStage(Q.MOEX), Stufe(Q.YAHOO), Stufe(Q.EIGENE)),
            Klasse.ETF_EUROPA to NUR_YAHOO_EIGENE,
            Klasse.INDEX to NUR_YAHOO_EIGENE,
            Klasse.KRYPTO to KRYPTO_KURS,
            Klasse.DEVISEN to s(Q.YAHOO, Q.EZB, Q.FRANKFURTER, Q.EIGENE),
            Klasse.ROHSTOFF to ROHSTOFF_KURS,
            Klasse.ANLEIHE to listOf(specialStage(Q.TREASURY), specialStage(Q.EZB), specialStage(Q.BUNDESBANK)),
        ),
        Datenart.HISTORIE_TAGE to mapOf(
            Klasse.US_AKTIE to US_KURS,
            Klasse.ETF_USA to US_KURS,
            Klasse.EU_AKTIE to NUR_YAHOO_EIGENE,
            Klasse.WELT_AKTIE to listOf(specialStage(Q.MOEX), Stufe(Q.YAHOO), Stufe(Q.EIGENE)),
            Klasse.ETF_EUROPA to NUR_YAHOO_EIGENE,
            Klasse.INDEX to NUR_YAHOO_EIGENE,
            Klasse.KRYPTO to s(Q.YAHOO, Q.KRAKEN, Q.BINANCE, Q.EIGENE),
            Klasse.DEVISEN to s(Q.YAHOO, Q.FRANKFURTER, Q.EIGENE),
            Klasse.ROHSTOFF to s(Q.YAHOO, Q.EIA, Q.PINKSHEET, Q.EIGENE),
            Klasse.ANLEIHE to LEER,
        ),
        Datenart.HISTORIE_INTRADAY to mapOf(
            Klasse.US_AKTIE to YAHOO, Klasse.EU_AKTIE to YAHOO, Klasse.WELT_AKTIE to YAHOO, Klasse.ETF_USA to YAHOO,
            Klasse.ETF_EUROPA to YAHOO, Klasse.INDEX to YAHOO, Klasse.KRYPTO to s(Q.YAHOO, Q.KRAKEN, Q.BINANCE),
            Klasse.DEVISEN to YAHOO, Klasse.ROHSTOFF to YAHOO, Klasse.ANLEIHE to LEER,
        ),
        Datenart.SUCHE to mapOf(
            Klasse.US_AKTIE to listOf(Stufe(Q.LOKAL), Stufe(Q.YAHOO), Stufe(Q.OPENFIGI, Bedingung.KENNNUMMER), Stufe(Q.FINNHUB, Bedingung.MIT_SCHLUESSEL), Stufe(Q.SEC, Bedingung.MIT_KONTAKT)),
            Klasse.ETF_USA to listOf(Stufe(Q.LOKAL), Stufe(Q.YAHOO), Stufe(Q.OPENFIGI, Bedingung.KENNNUMMER), Stufe(Q.FINNHUB, Bedingung.MIT_SCHLUESSEL)),
            Klasse.EU_AKTIE to listOf(Stufe(Q.LOKAL), Stufe(Q.YAHOO), Stufe(Q.OPENFIGI, Bedingung.KENNNUMMER)),
            Klasse.WELT_AKTIE to listOf(Stufe(Q.LOKAL), specialStage(Q.MOEX), Stufe(Q.YAHOO), Stufe(Q.OPENFIGI, Bedingung.KENNNUMMER)),
            Klasse.ETF_EUROPA to listOf(Stufe(Q.LOKAL), Stufe(Q.YAHOO), Stufe(Q.OPENFIGI, Bedingung.KENNNUMMER)),
            Klasse.INDEX to listOf(Stufe(Q.LOKAL), Stufe(Q.YAHOO)),
            Klasse.KRYPTO to listOf(Stufe(Q.LOKAL), Stufe(Q.YAHOO), Stufe(Q.COINGECKO)),
            Klasse.DEVISEN to listOf(Stufe(Q.LOKAL), Stufe(Q.YAHOO)),
            Klasse.ROHSTOFF to listOf(Stufe(Q.LOKAL), Stufe(Q.YAHOO)),
            Klasse.ANLEIHE to listOf(Stufe(Q.LOKAL)),
        ),
        Datenart.PROFIL to mapOf(
            Klasse.US_AKTIE to s(Q.YAHOO, Q.SEC), Klasse.EU_AKTIE to YAHOO, Klasse.WELT_AKTIE to YAHOO, Klasse.ETF_USA to YAHOO,
            Klasse.ETF_EUROPA to YAHOO, Klasse.INDEX to YAHOO, Klasse.KRYPTO to YAHOO, Klasse.DEVISEN to YAHOO,
            Klasse.ROHSTOFF to YAHOO, Klasse.ANLEIHE to LEER,
        ),
        Datenart.ABSCHLUESSE to mapOf(
            Klasse.US_AKTIE to YAHOO, Klasse.EU_AKTIE to YAHOO, Klasse.WELT_AKTIE to YAHOO,
        ),
        Datenart.DIVIDENDEN to mapOf(
            Klasse.US_AKTIE to s(Q.YAHOO, Q.MASSIVE, Q.TIINGO), Klasse.ETF_USA to s(Q.YAHOO, Q.MASSIVE, Q.TIINGO),
            Klasse.EU_AKTIE to YAHOO, Klasse.WELT_AKTIE to YAHOO, Klasse.ETF_EUROPA to YAHOO,
        ),
        Datenart.SPLITS to mapOf(
            Klasse.US_AKTIE to s(Q.YAHOO, Q.TIINGO), Klasse.ETF_USA to s(Q.YAHOO, Q.TIINGO),
            Klasse.EU_AKTIE to YAHOO, Klasse.WELT_AKTIE to YAHOO, Klasse.ETF_EUROPA to YAHOO,
        ),
        Datenart.ETF_BESTAND to mapOf(
            Klasse.ETF_USA to s(Q.YAHOO, Q.SEC, Q.LOKAL), Klasse.ETF_EUROPA to s(Q.YAHOO, Q.LOKAL),
        ),
        Datenart.OPTIONSKETTE to mapOf(
            Klasse.US_AKTIE to s(Q.YAHOO, Q.NASDAQ), Klasse.EU_AKTIE to s(Q.YAHOO, Q.NASDAQ), Klasse.WELT_AKTIE to s(Q.YAHOO, Q.NASDAQ),
            Klasse.ETF_USA to s(Q.YAHOO, Q.NASDAQ), Klasse.INDEX to s(Q.YAHOO, Q.NASDAQ),
        ),
        Datenart.TERMINE to mapOf(
            Klasse.US_AKTIE to s(Q.YAHOO, Q.NASDAQ, Q.FINNHUB, Q.ALPHAVANTAGE), Klasse.EU_AKTIE to YAHOO, Klasse.WELT_AKTIE to YAHOO,
        ),
        Datenart.ANALYSTEN to mapOf(
            Klasse.US_AKTIE to YAHOO, Klasse.EU_AKTIE to YAHOO, Klasse.WELT_AKTIE to YAHOO,
        ),
        Datenart.NACHRICHTEN to mapOf(
            Klasse.US_AKTIE to s(Q.YAHOO, Q.GOOGLENEWS, Q.SEC), Klasse.EU_AKTIE to s(Q.YAHOO, Q.GOOGLENEWS),
            Klasse.WELT_AKTIE to s(Q.YAHOO, Q.GOOGLENEWS), Klasse.ETF_USA to s(Q.YAHOO, Q.GOOGLENEWS),
            Klasse.ETF_EUROPA to s(Q.YAHOO, Q.GOOGLENEWS), Klasse.INDEX to s(Q.YAHOO, Q.GOOGLENEWS),
            Klasse.KRYPTO to s(Q.YAHOO, Q.GOOGLENEWS), Klasse.DEVISEN to s(Q.YAHOO, Q.GOOGLENEWS), Klasse.ROHSTOFF to s(Q.YAHOO, Q.GOOGLENEWS),
        ),
    )

    // Ranking of a data type for a class, including optional additional levels. Empty if the data type
    // does not apply to the class.
    fun sourcePriority(art: Datenart, klasse: Klasse): List<Stufe> {
        val liste = (BASIS[art]?.get(klasse) ?: emptyList()).toMutableList()
        for (e in QuellenrangZusatz.sourceHooks()) {
            if (e.art != art || klasse !in e.klassen || liste.any { it.quelle == e.stufe.quelle }) continue
            val i = e.hinter?.let { h -> liste.indexOfFirst { it.quelle == h } }?.takeIf { it >= 0 }?.plus(1)
                ?: liste.indexOfFirst { it.quelle == Q.EIGENE }.takeIf { it >= 0 } ?: liste.size
            liste.add(i, e.stufe)
        }
        return liste
    }

    fun appliesTo(art: Datenart, klasse: Klasse): Boolean = sourcePriority(art, klasse).isNotEmpty()

    // Common order of a data type for all classes: the order of each class is preserved. From it arises the
    // chain in the code that asks all sources in turn for every security, each of which stays silent for foreign securities.
    // strikt: report an error (test) for contradictory lists instead of choosing an order.
    fun chainOf(art: Datenart, strikt: Boolean = false): List<String> {
        val listen = Klasse.values().map { k -> sourcePriority(art, k).filter { it.bedingung.inKette }.map { it.quelle } }.filter { it.isNotEmpty() }
        val aus = ArrayList<String>()
        while (true) {
            val rest = listen.map { l -> l.filter { it !in aus } }.filter { it.isNotEmpty() }
            if (rest.isEmpty()) break
            val kopf = rest.map { it.first() }.firstOrNull { k -> rest.none { l -> l.indexOf(k) > 0 } }
            if (kopf == null && strikt) error("Rangfolgen widersprechen sich bei $art")
            aus += kopf ?: rest.first().first()
        }
        return aus
    }

    // All sources a data type uses in any class (also outside the chain), in the order of appearance
    fun sourcesFor(art: Datenart): List<String> = Klasse.values().flatMap { k -> sourcePriority(art, k).map { it.quelle } }.distinct()

    // Sources behind Yahoo that prices fall back to, for the display at Yahoo
    fun priceFallbackSources(): List<Quelle> = chainOf(Datenart.KURS).filter { it != Q.YAHOO }.mapNotNull { quelle(it) }

    // Sources that only deliver the close of a day: a buy or sale at this price gets a note in the ticket
    val NUR_SCHLUSS = setOf(Q.MASSIVE, Q.TIINGO, Q.TWELVE, Q.EIGENE, Q.EZB, Q.FRANKFURTER, Q.EIA)

    // Source of a price if it only delivers the closing price (Quote.exchange names it); otherwise null
    fun closingPriceSource(exchange: String?): Quelle? = sourceByDisplayName(exchange)?.takeIf { it.schluessel in NUR_SCHLUSS }

    // ------------------------------------------------------------ Class of a security

    private val US_KUERZEL = Regex("^[A-Z]{1,5}(-[A-Z])?$")

    private val EUROPA_ENDUNGEN = setOf(
        "DE", "F", "L", "PA", "AS", "MI", "MC", "SW", "ST", "CO", "HE", "OL", "VI", "BR", "LS", "IR", "WA", "PR", "AT", "IS", "BE",
        "DU", "HM", "MU", "SG", "VX", "BD", "RO", "IC", "TL", "RG", "VS",
    )

    fun isUsTicker(symbol: String): Boolean = US_KUERZEL.matches(symbol)

    fun classFor(symbol: String, typ: AssetType): Klasse {
        val endung = symbol.substringAfterLast('.', "").uppercase()
        val europaeisch = ':' !in symbol && endung in EUROPA_ENDUNGEN
        return when (typ) {
            AssetType.BOND -> Klasse.ANLEIHE
            AssetType.CRYPTO -> Klasse.KRYPTO
            AssetType.CURRENCY -> Klasse.DEVISEN
            AssetType.COMMODITY -> Klasse.ROHSTOFF
            AssetType.INDEX -> Klasse.INDEX
            AssetType.ETF -> if (isUsTicker(symbol)) Klasse.ETF_USA else Klasse.ETF_EUROPA
            AssetType.STOCK -> if (isUsTicker(symbol)) Klasse.US_AKTIE else if (europaeisch) Klasse.EU_AKTIE else Klasse.WELT_AKTIE
        }
    }

    // ------------------------------------------------------------ State of a source

    sealed class Zustand {
        object AusNutzer : Zustand()
        object AusBuendel : Zustand()
        object KeinSchluessel : Zustand()
        object KeinKontakt : Zustand()
        data class Ruht(val bis: Long) : Zustand()
        data class Antwortet(val vorMs: Long) : Zustand()
        object NochNicht : Zustand()
    }

    // State for the display. pausiertBis: time until which the source rests after an error (0 = not); letzte: time
    // of the last response (0 = none yet)
    fun zustand(q: Quelle, aus: Boolean, buendelAus: Boolean, hatZugang: Boolean, pausiertBis: Long, letzte: Long, jetzt: Long): Zustand = when {
        buendelAus -> Zustand.AusBuendel
        aus -> Zustand.AusNutzer
        q.zugang == Zugang.SCHLUESSEL && !hatZugang -> Zustand.KeinSchluessel
        q.zugang == Zugang.KONTAKT && !hatZugang -> Zustand.KeinKontakt
        pausiertBis > jetzt -> Zustand.Ruht(pausiertBis)
        letzte > 0 -> Zustand.Antwortet((jetzt - letzte).coerceAtLeast(0))
        else -> Zustand.NochNicht
    }
}

// Kill switch per source. The user switches off individual sources on the Datenquellen page; what the signed source bundle
// blocks, they cannot switch on. A switched-off source is skipped in every chain, the main source too.
object Quellenwahl {
    private val _aus = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())

    // Sources requiring consent that the user has consented to (keys). Without consent the source counts as off.
    private val _zugestimmt = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    val zugestimmtFlow: kotlinx.coroutines.flow.StateFlow<Set<String>> get() = _zugestimmt

    // For the UI: changes with every switch. Contains the switched-off sources and those lacking consent.
    private val _wirksamAus = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(effectiveDisabled(emptySet(), emptySet()))
    val ausFlow: kotlinx.coroutines.flow.StateFlow<Set<String>> get() = _wirksamAus
    private val aus: Set<String> get() = _aus.value

    private fun effectiveDisabled(nutzer: Set<String>, zugestimmt: Set<String>): Set<String> =
        nutzer + Quellenrang.allSources().filter { it.zustimmung && it.schluessel !in zugestimmt }.map { it.schluessel }

    // Is there a kill switch for the entry (artId) in the bundle? Set by the runtime (market.Quellen); default: no.
    @Volatile var buendelAus: (String) -> Boolean = { id -> app.tryfolio.market.Quellen.aktiv.quelle(id).aus }

    fun setTo(schluessel: Set<String>) { _aus.value = schluessel; _wirksamAus.value = effectiveDisabled(schluessel, _zugestimmt.value) }

    // Saves a new consent list in the settings; the app sets this at start
    @Volatile var zustimmungSpeichern: (Set<String>) -> Unit = { setConsents(it) }

    // Switches a source like the Datenquellen page (saves, refetches prices and news); the app sets this at start
    @Volatile var nutzerSchalten: (String, Boolean) -> Unit = { k, an -> setTo(toggledSet(_aus.value, k, an)) }

    fun setConsents(schluessel: Set<String>) { _zugestimmt.value = schluessel; _wirksamAus.value = effectiveDisabled(_aus.value, schluessel) }

    fun needsConsent(schluessel: String): Boolean = Quellenrang.quelle(schluessel)?.zustimmung == true

    // All sources requiring consent in the order of the list
    fun consentSources(): List<Quellenrang.Quelle> = Quellenrang.allSources().filter { it.zustimmung }

    // Is consent missing for a source that needs it?
    fun lacksConsent(schluessel: String): Boolean = needsConsent(schluessel) && schluessel !in _zugestimmt.value

    // Give or withdraw consent
    fun recordConsent(schluessel: String, an: Boolean) {
        if (!needsConsent(schluessel)) return
        zustimmungSpeichern(if (an) _zugestimmt.value + schluessel else _zugestimmt.value - schluessel)
    }

    fun isDisabledByUser(schluessel: String): Boolean = schluessel in aus || lacksConsent(schluessel)

    fun isBlockedByBundle(schluessel: String): Boolean {
        val id = Quellenrang.quelle(schluessel)?.artId ?: return false
        return buendelAus(id)
    }

    // Is the source asked? Only if neither the user nor the bundle has switched it off.
    fun allowed(schluessel: String): Boolean {
        val q = Quellenrang.quelle(schluessel)
        if (q != null && !q.schaltbar) return true
        return schluessel !in aus && !lacksConsent(schluessel) && !isBlockedByBundle(schluessel)
    }

    // Can the user switch the source on? No if the bundle blocks it.
    fun canEnable(schluessel: String): Boolean = !isBlockedByBundle(schluessel)

    // New state of the kill switches after a switch; switching on against a bundle block changes nothing about the user's choice.
    fun toggledSet(alt: Set<String>, schluessel: String, an: Boolean): Set<String> =
        if (Quellenrang.quelle(schluessel)?.schaltbar == false) alt else if (an) alt - schluessel else alt + schluessel

    // Setting as text (keys with comma) and back
    fun text(m: Set<String>): String = m.sorted().joinToString(",")

    fun readFrom(text: String): Set<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    // Main source switched off? Then the page shows a clear note.
    fun isMainSourceOff(): Boolean = !allowed(Quellenrang.Q.YAHOO)

    // Source whose hosts are blocked when it is off (key) for a host; null if the host belongs to no switchable
    // source
    fun sourceKeyForHost(host: String): String? {
        val h = host.lowercase().trimEnd('.')
        return Quellenrang.allSources().firstOrNull { q -> q.hosts.any { h == it || h.endsWith(".$it") } }?.schluessel
    }
}

// When a source last answered, per data type. The chains record it, the Datenquellen page reads it.
object Quellenstand {
    private val zuletzt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun recordAnswer(art: Quellenrang.Datenart, schluessel: String, jetzt: Long = Uhr.nowValue()) { zuletzt["${art.name}|$schluessel"] = jetzt }

    fun zuletzt(art: Quellenrang.Datenart, schluessel: String): Long = zuletzt["${art.name}|$schluessel"] ?: 0L

    // Last response of the source in any data type
    fun lastAnswerAnywhere(schluessel: String): Long = Quellenrang.Datenart.values().maxOf { zuletzt(it, schluessel) }

    fun resetState() = zuletzt.clear()
}
