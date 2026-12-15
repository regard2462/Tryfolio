package app.tryfolio.engine

import app.tryfolio.data.AssetType

// [0.81] Zentrale Rangfolge der Datenquellen: je Datenart und Anlageklasse die Quellen in der Reihenfolge, in der sie gefragt
// werden. Die Hauptquelle steht immer vorn. Die Ketten in market/MarketApi.kt entstehen aus dieser Liste (kette), die uebrigen
// Stellen im Code tragen Markierungen "rang:art:quelle", die ein Test gegen diese Liste prueft. Die Oberflaeche (Profil,
// Datenquellen) zeigt dieselbe Liste an. Reine Rechnung, ohne Netz.
//
// Optionale Zusatzquellen haengen ueber QuellenrangZusatz ein, nicht in den Listen unten.
object Quellenrang {

    enum class Datenart {
        KURS, HISTORIE_TAGE, HISTORIE_INTRADAY, SUCHE, PROFIL, ABSCHLUESSE, DIVIDENDEN, SPLITS, ETF_BESTAND, OPTIONSKETTE, TERMINE,
        ANALYSTEN, NACHRICHTEN,
    }

    enum class Klasse { US_AKTIE, EU_AKTIE, WELT_AKTIE, ETF_USA, ETF_EUROPA, INDEX, KRYPTO, DEVISEN, ROHSTOFF, ANLEIHE }

    // Wann eine Stufe gefragt wird. SONDERQUELLE und KENNNUMMER laufen ausserhalb der Kette (eigener Abruf) und zaehlen nicht
    // in der gemeinsamen Reihenfolge.
    enum class Bedingung(val inKette: Boolean) {
        IMMER(true), MIT_SCHLUESSEL(true), MIT_KONTAKT(true), OFFENE_SEITE(true), SONDERQUELLE(false), KENNNUMMER(false),
    }

    // Wovor der Zustimmungsdialog warnt: INOFFIZIELL = undokumentierter Endpunkt der Webseite, BEDINGUNGEN = dokumentierte
    // Schnittstelle, deren Bedingungen die Nutzung beschraenken (etwa auf privaten, nicht kommerziellen Gebrauch).
    enum class Hinweis { INOFFIZIELL, BEDINGUNGEN }

    data class Stufe(val quelle: String, val bedingung: Bedingung = Bedingung.IMMER)

    enum class Zugang { OFFEN, SCHLUESSEL, KONTAKT }

    // schluessel: Kennung in Listen und Einstellung; artId: Eintrag im Quellenbuendel, der die Quelle sperren kann; hosts: Adressen,
    // die bei abgeschalteter Quelle gar nicht erst gefragt werden (nur Hosts, die ausschliesslich dieser Quelle dienen);
    // schaltbar: false fuer Quellen auf dem Geraet (Katalog).
    data class Quelle(
        val schluessel: String, val name: String, val nameEn: String = name, val artId: String? = null,
        val hosts: List<String> = emptyList(), val zugang: Zugang = Zugang.OFFEN, val schaltbar: Boolean = true,
        // Inoffizielle Schnittstelle oder Bedingungen nur fuer persoenliche und Bildungsnutzung: nach der Installation aus,
        // bis der Nutzer sie einschaltet und den Hinweis bestaetigt (Quellenwahl.zugestimmt)
        val zustimmung: Boolean = false,
        // [Recht] Art des Hinweises im Zustimmungsdialog: inoffizielle Schnittstelle oder offene Schnittstelle mit Bedingungen
        val hinweis: Hinweis = Hinweis.INOFFIZIELL,
    ) {
        fun anzeige(deutsch: Boolean) = if (deutsch) name else nameEn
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

    // Alle Quellen einschliesslich optionaler Zusatzquellen
    val QUELLEN: List<Quelle> get() = alle()

    private val BASIS_INDEX: Map<String, Quelle> = BASIS_QUELLEN.associateBy { it.schluessel }

    // Ohne Zusatzquellen (Normalfall) ohne neue Liste: jeder Abruf fragt hier nach
    internal fun alleQuellen(): List<Quelle> = alle()

    private fun alle(): List<Quelle> = QuellenrangZusatz.quellen().let { z -> if (z.isEmpty()) BASIS_QUELLEN else BASIS_QUELLEN + z }

    fun quelle(schluessel: String): Quelle? = BASIS_INDEX[schluessel] ?: QuellenrangZusatz.quellen().firstOrNull { it.schluessel == schluessel }

    fun name(schluessel: String, deutsch: Boolean): String = quelle(schluessel)?.anzeige(deutsch) ?: schluessel

    // Quelle zu der Kennung, die ein Kurs in Quote.exchange traegt (Kraken, Finnhub, Massive ...); null fuer jeden anderen Namen
    fun quelleZuAnzeige(name: String?): Quelle? =
        name?.takeIf { it.isNotBlank() }?.let { n ->
            // Die eigene Kursdatei steht in Quote.exchange als "Eigene Datei"
            if (n.equals("Eigene Datei", true)) quelle(Q.EIGENE) else QUELLEN.firstOrNull { it.name.equals(n, true) || it.nameEn.equals(n, true) }
        }

    // Stufen, die eine Quelle ohne Zusatz bekommen: aus ihrem Zugang
    private fun bedingung(schluessel: String): Bedingung = when (quelle(schluessel)?.zugang) {
        Zugang.SCHLUESSEL -> Bedingung.MIT_SCHLUESSEL
        Zugang.KONTAKT -> Bedingung.MIT_KONTAKT
        else -> Bedingung.IMMER
    }

    private fun s(vararg k: String): List<Stufe> = k.map { Stufe(it, bedingung(it)) }

    private fun sonder(k: String, b: Bedingung = Bedingung.SONDERQUELLE) = Stufe(k, b)

    private val US_KURS = s(Q.YAHOO, Q.FINNHUB, Q.MASSIVE, Q.TIINGO, Q.TWELVE, Q.EIGENE)
    private val NUR_YAHOO_EIGENE = s(Q.YAHOO, Q.EIGENE)
    private val KRYPTO_KURS = s(Q.YAHOO, Q.KRAKEN, Q.BINANCE, Q.FINNHUB, Q.EIGENE)
    // Rohstoffe: Yahoo, dann die Spotpreise der EIA (nur Erdoel und Erdgas, Tageswerte), zuletzt die eigene Kursdatei
    private val ROHSTOFF_KURS = s(Q.YAHOO, Q.EIA, Q.EIGENE)
    private val YAHOO = s(Q.YAHOO)
    private val LEER = emptyList<Stufe>()

    private val BASIS: Map<Datenart, Map<Klasse, List<Stufe>>> = mapOf(
        Datenart.KURS to mapOf(
            Klasse.US_AKTIE to US_KURS,
            Klasse.ETF_USA to US_KURS,
            Klasse.EU_AKTIE to NUR_YAHOO_EIGENE,
            Klasse.WELT_AKTIE to listOf(sonder(Q.MOEX), Stufe(Q.YAHOO), Stufe(Q.EIGENE)),
            Klasse.ETF_EUROPA to NUR_YAHOO_EIGENE,
            Klasse.INDEX to NUR_YAHOO_EIGENE,
            Klasse.KRYPTO to KRYPTO_KURS,
            Klasse.DEVISEN to s(Q.YAHOO, Q.EZB, Q.FRANKFURTER, Q.EIGENE),
            Klasse.ROHSTOFF to ROHSTOFF_KURS,
            Klasse.ANLEIHE to listOf(sonder(Q.TREASURY), sonder(Q.EZB), sonder(Q.BUNDESBANK)),
        ),
        Datenart.HISTORIE_TAGE to mapOf(
            Klasse.US_AKTIE to US_KURS,
            Klasse.ETF_USA to US_KURS,
            Klasse.EU_AKTIE to NUR_YAHOO_EIGENE,
            Klasse.WELT_AKTIE to listOf(sonder(Q.MOEX), Stufe(Q.YAHOO), Stufe(Q.EIGENE)),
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
            Klasse.WELT_AKTIE to listOf(Stufe(Q.LOKAL), sonder(Q.MOEX), Stufe(Q.YAHOO), Stufe(Q.OPENFIGI, Bedingung.KENNNUMMER)),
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

    // Rangfolge einer Datenart fuer eine Klasse, einschliesslich optionaler Zusatzstufen. Leer, wenn die Datenart
    // fuer die Klasse nicht gilt.
    fun rangfolge(art: Datenart, klasse: Klasse): List<Stufe> {
        val liste = (BASIS[art]?.get(klasse) ?: emptyList()).toMutableList()
        for (e in QuellenrangZusatz.einhaenge()) {
            if (e.art != art || klasse !in e.klassen || liste.any { it.quelle == e.stufe.quelle }) continue
            val i = e.hinter?.let { h -> liste.indexOfFirst { it.quelle == h } }?.takeIf { it >= 0 }?.plus(1)
                ?: liste.indexOfFirst { it.quelle == Q.EIGENE }.takeIf { it >= 0 } ?: liste.size
            liste.add(i, e.stufe)
        }
        return liste
    }

    fun gilt(art: Datenart, klasse: Klasse): Boolean = rangfolge(art, klasse).isNotEmpty()

    // Gemeinsame Reihenfolge einer Datenart fuer alle Klassen: die Reihenfolge jeder Klasse bleibt erhalten. Daraus entsteht die
    // Kette im Code, die fuer jeden Wert alle Quellen der Reihe nach fragt, von denen jede fuer fremde Werte still bleibt.
    // strikt: bei widerspruechlichen Listen einen Fehler melden (Test) statt eine Reihenfolge zu waehlen.
    fun kette(art: Datenart, strikt: Boolean = false): List<String> {
        val listen = Klasse.values().map { k -> rangfolge(art, k).filter { it.bedingung.inKette }.map { it.quelle } }.filter { it.isNotEmpty() }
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

    // Alle Quellen, die eine Datenart in irgendeiner Klasse nutzt (auch ausserhalb der Kette), in der Reihenfolge des Auftretens
    fun quellenVon(art: Datenart): List<String> = Klasse.values().flatMap { k -> rangfolge(art, k).map { it.quelle } }.distinct()

    // Quellen hinter Yahoo, auf die die Kurse zurueckfallen, fuer die Anzeige bei Yahoo
    fun ersatzFuerKurse(): List<Quelle> = kette(Datenart.KURS).filter { it != Q.YAHOO }.mapNotNull { quelle(it) }

    // Quellen, die nur den Schluss eines Tages liefern: ein Kauf oder Verkauf zu diesem Kurs bekommt einen Hinweis im Ticket
    val NUR_SCHLUSS = setOf(Q.MASSIVE, Q.TIINGO, Q.TWELVE, Q.EIGENE, Q.EZB, Q.FRANKFURTER, Q.EIA)

    // Quelle eines Kurses, wenn sie nur den Schlusskurs liefert (Quote.exchange nennt sie); sonst null
    fun schlusskursQuelle(exchange: String?): Quelle? = quelleZuAnzeige(exchange)?.takeIf { it.schluessel in NUR_SCHLUSS }

    // ------------------------------------------------------------ Klasse eines Werts

    private val US_KUERZEL = Regex("^[A-Z]{1,5}(-[A-Z])?$")

    private val EUROPA_ENDUNGEN = setOf(
        "DE", "F", "L", "PA", "AS", "MI", "MC", "SW", "ST", "CO", "HE", "OL", "VI", "BR", "LS", "IR", "WA", "PR", "AT", "IS", "BE",
        "DU", "HM", "MU", "SG", "VX", "BD", "RO", "IC", "TL", "RG", "VS",
    )

    fun istUsKuerzel(symbol: String): Boolean = US_KUERZEL.matches(symbol)

    fun klasse(symbol: String, typ: AssetType): Klasse {
        val endung = symbol.substringAfterLast('.', "").uppercase()
        val europaeisch = ':' !in symbol && endung in EUROPA_ENDUNGEN
        return when (typ) {
            AssetType.BOND -> Klasse.ANLEIHE
            AssetType.CRYPTO -> Klasse.KRYPTO
            AssetType.CURRENCY -> Klasse.DEVISEN
            AssetType.COMMODITY -> Klasse.ROHSTOFF
            AssetType.INDEX -> Klasse.INDEX
            AssetType.ETF -> if (istUsKuerzel(symbol)) Klasse.ETF_USA else Klasse.ETF_EUROPA
            AssetType.STOCK -> if (istUsKuerzel(symbol)) Klasse.US_AKTIE else if (europaeisch) Klasse.EU_AKTIE else Klasse.WELT_AKTIE
        }
    }

    // ------------------------------------------------------------ Zustand einer Quelle

    sealed class Zustand {
        object AusNutzer : Zustand()
        object AusBuendel : Zustand()
        object KeinSchluessel : Zustand()
        object KeinKontakt : Zustand()
        data class Ruht(val bis: Long) : Zustand()
        data class Antwortet(val vorMs: Long) : Zustand()
        object NochNicht : Zustand()
    }

    // Zustand fuer die Anzeige. pausiertBis: Zeitpunkt, bis zu dem die Quelle nach einem Fehler ruht (0 = nicht); letzte: Zeitpunkt
    // der letzten Antwort (0 = noch keine)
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

// Abschalter je Quelle. Der Nutzer schaltet in der Seite Datenquellen einzelne Quellen ab; was das signierte Quellenbuendel
// sperrt, kann er nicht einschalten. Eine abgeschaltete Quelle wird in jeder Kette uebersprungen, auch die Hauptquelle.
object Quellenwahl {
    private val _aus = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())

    // Quellen mit Zustimmungspflicht, denen der Nutzer zugestimmt hat (Schluessel). Ohne Zustimmung gilt die Quelle als aus.
    private val _zugestimmt = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    val zugestimmtFlow: kotlinx.coroutines.flow.StateFlow<Set<String>> get() = _zugestimmt

    // Fuer die Oberflaeche: aendert sich mit jedem Schalter. Enthaelt die abgeschalteten Quellen und die, denen die Zustimmung fehlt.
    private val _wirksamAus = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(wirksam(emptySet(), emptySet()))
    val ausFlow: kotlinx.coroutines.flow.StateFlow<Set<String>> get() = _wirksamAus
    private val aus: Set<String> get() = _aus.value

    private fun wirksam(nutzer: Set<String>, zugestimmt: Set<String>): Set<String> =
        nutzer + Quellenrang.alleQuellen().filter { it.zustimmung && it.schluessel !in zugestimmt }.map { it.schluessel }

    // Gibt es im Buendel einen Abschalter fuer den Eintrag (artId)? Setzt die Laufzeit (market.Quellen); Standard: nein.
    @Volatile var buendelAus: (String) -> Boolean = { id -> app.tryfolio.market.Quellen.aktiv.quelle(id).aus }

    fun setzen(schluessel: Set<String>) { _aus.value = schluessel; _wirksamAus.value = wirksam(schluessel, _zugestimmt.value) }

    // Speichert eine neue Zustimmungsliste in den Einstellungen; die App setzt das beim Start
    @Volatile var zustimmungSpeichern: (Set<String>) -> Unit = { zustimmungSetzen(it) }

    // Schaltet eine Quelle wie die Seite Datenquellen (speichert, holt Kurse und Nachrichten neu); die App setzt das beim Start
    @Volatile var nutzerSchalten: (String, Boolean) -> Unit = { k, an -> setzen(umgeschaltet(_aus.value, k, an)) }

    fun zustimmungSetzen(schluessel: Set<String>) { _zugestimmt.value = schluessel; _wirksamAus.value = wirksam(_aus.value, schluessel) }

    fun zustimmungNoetig(schluessel: String): Boolean = Quellenrang.quelle(schluessel)?.zustimmung == true

    // Alle Quellen mit Zustimmungspflicht in der Reihenfolge der Liste
    fun zustimmungsQuellen(): List<Quellenrang.Quelle> = Quellenrang.alleQuellen().filter { it.zustimmung }

    // Fehlt die Zustimmung zu einer Quelle, die sie braucht?
    fun ohneZustimmung(schluessel: String): Boolean = zustimmungNoetig(schluessel) && schluessel !in _zugestimmt.value

    // Zustimmung geben oder entziehen
    fun zustimmen(schluessel: String, an: Boolean) {
        if (!zustimmungNoetig(schluessel)) return
        zustimmungSpeichern(if (an) _zugestimmt.value + schluessel else _zugestimmt.value - schluessel)
    }

    fun nutzerAus(schluessel: String): Boolean = schluessel in aus || ohneZustimmung(schluessel)

    fun vomBuendelGesperrt(schluessel: String): Boolean {
        val id = Quellenrang.quelle(schluessel)?.artId ?: return false
        return buendelAus(id)
    }

    // Wird die Quelle gefragt? Nur wenn weder der Nutzer noch das Buendel sie abgeschaltet hat.
    fun erlaubt(schluessel: String): Boolean {
        val q = Quellenrang.quelle(schluessel)
        if (q != null && !q.schaltbar) return true
        return schluessel !in aus && !ohneZustimmung(schluessel) && !vomBuendelGesperrt(schluessel)
    }

    // Kann der Nutzer die Quelle einschalten? Nein, wenn das Buendel sie sperrt.
    fun einschaltbar(schluessel: String): Boolean = !vomBuendelGesperrt(schluessel)

    // Neuer Stand der Abschalter nach einem Schalter; ein Einschalten gegen eine Buendel-Sperre aendert nichts an der Wahl des Nutzers.
    fun umgeschaltet(alt: Set<String>, schluessel: String, an: Boolean): Set<String> =
        if (Quellenrang.quelle(schluessel)?.schaltbar == false) alt else if (an) alt - schluessel else alt + schluessel

    // Einstellung als Text (Schluessel mit Komma) und zurueck
    fun text(m: Set<String>): String = m.sorted().joinToString(",")

    fun lesen(text: String): Set<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    // Hauptquelle abgeschaltet? Dann zeigt die Seite einen deutlichen Hinweis.
    fun hauptquelleAus(): Boolean = !erlaubt(Quellenrang.Q.YAHOO)

    // Quelle, deren Hosts gesperrt werden, wenn sie aus ist (Schluessel) zu einem Host; null, wenn der Host keiner abschaltbaren
    // Quelle gehoert
    fun quelleZuHost(host: String): String? {
        val h = host.lowercase().trimEnd('.')
        return Quellenrang.alleQuellen().firstOrNull { q -> q.hosts.any { h == it || h.endsWith(".$it") } }?.schluessel
    }
}

// Wann eine Quelle zuletzt geantwortet hat, je Datenart. Die Ketten tragen es ein, die Seite Datenquellen liest es.
object Quellenstand {
    private val zuletzt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun geantwortet(art: Quellenrang.Datenart, schluessel: String, jetzt: Long = Uhr.jetzt()) { zuletzt["${art.name}|$schluessel"] = jetzt }

    fun zuletzt(art: Quellenrang.Datenart, schluessel: String): Long = zuletzt["${art.name}|$schluessel"] ?: 0L

    // Letzte Antwort der Quelle in irgendeiner Datenart
    fun zuletztIrgendwo(schluessel: String): Long = Quellenrang.Datenart.values().maxOf { zuletzt(it, schluessel) }

    fun zuruecksetzen() = zuletzt.clear()
}
