package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import app.tryfolio.engine.findAllSparsam

// Rueckfaelle hinter Yahoo, nur mit Quellen, die den automatischen Abruf erlauben (SEC, CoinGecko, Wikimedia). Hier stehen nur
// Adressen und Leser als reine Funktionen, ohne Netz; der Abruf steht in SecRueckfallAbruf.kt.
//  1. Kennzahlen aus den SEC-Abschluessen (companyfacts) mit Eigenrechnung: KGV, KBV, Margen und Boersenwert aus Kurs mal Aktienzahl
//  2. Suche: company_tickers_exchange.json (US) und die Suche von CoinGecko (Krypto)
//  3. Nachrichten: Einreichungen 8-K als Atom-Feed der SEC
//  4. Trends: Coins im Trend bei CoinGecko, meistgelesene Artikel der Wikipedia
object SecRueckfall {
    const val TICKER_ADRESSE = "https://www.sec.gov/files/company_tickers_exchange.json"
    const val COINGECKO_SUCHE = "https://api.coingecko.com/api/v3/search?query="
    const val COINGECKO_TREND = "https://api.coingecko.com/api/v3/search/trending"
    const val COINGECKO_SEITE = "https://www.coingecko.com"
    const val COINGECKO_NAME = "CoinGecko"

    // Die Bedingungen der Schnittstelle verlangen die Nennung an den Daten
    const val COINGECKO_NENNUNG = "Powered by CoinGecko"

    // Die Nennung steht nur dort, wo ein Treffer wirklich von CoinGecko kommt.
    fun ausCoinGecko(treffer: List<MarketApi.SearchHit>): Boolean = treffer.any { it.exchange == COINGECKO_NAME }

    // Kuerzel der Treffer, die von CoinGecko stammen
    fun coinSymbole(treffer: List<MarketApi.SearchHit>): Set<String> = treffer.filter { it.exchange == COINGECKO_NAME }.map { it.symbol }.toSet()

    // Nennung nur, wenn eines der gezeigten Kuerzel von CoinGecko stammt (Treffer oder Trendliste).
    fun zeigtCoinGecko(gezeigt: List<String>, coin: Set<String>): Boolean = gezeigt.any { it in coin }
    const val QUELLE_NAME = "SEC EDGAR"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun factsAdresse(cik: Long) = "https://data.sec.gov/api/xbrl/companyfacts/CIK${cik.toString().padStart(10, '0')}.json"

    fun achtKAdresse(cik: Long) =
        "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=${cik.toString().padStart(10, '0')}&type=8-K&dateb=&owner=include&count=10&output=atom"

    fun wikiTopAdresse(sprache: String, tag: Long): String {
        val d = java.time.LocalDate.ofEpochDay(tag)
        return "https://wikimedia.org/api/rest_v1/metrics/pageviews/top/$sprache.wikipedia/all-access/" +
            "${d.year.toString().padStart(4, '0')}/${d.monthValue.toString().padStart(2, '0')}/${d.dayOfMonth.toString().padStart(2, '0')}"
    }

    // ------------------------------------------------------------ Kuerzelliste

    class Firma(val cik: Long, val name: String, val ticker: String, val boerse: String)

    // {"fields":["cik","name","ticker","exchange"],"data":[[320193,"Apple Inc.","AAPL","Nasdaq"], ...]}
    fun firmen(text: String): List<Firma> = runCatching {
        val daten = json.parseToJsonElement(text).jsonObject["data"]!!.jsonArray
        daten.mapNotNull { e ->
            val z = e as? JsonArray ?: return@mapNotNull null
            val cik = (z.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
            val name = (z.getOrNull(1) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val ticker = (z.getOrNull(2) as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase().orEmpty()
            if (name.isEmpty() || ticker.isEmpty()) return@mapNotNull null
            Firma(cik, name, ticker, (z.getOrNull(3) as? JsonPrimitive)?.contentOrNull.orEmpty())
        }
    }.getOrDefault(emptyList())

    // Kuerzel einer US-Aktie wie bei Yahoo (AAPL, BRK-B); Kuerzel mit Boersenzusatz (SAP.DE) und Indizes sind keine
    val US_KUERZEL = Regex("^[A-Z]{1,5}(-[A-Z])?$")

    fun firmaZu(liste: List<Firma>, symbol: String): Firma? {
        val s = symbol.trim().uppercase()
        if (!US_KUERZEL.matches(s)) return null
        return liste.firstOrNull { it.ticker == s }
    }

    private val RECHTSFORM = setOf(
        "inc", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "llc", "lp", "sa", "nv", "ag", "se", "holdings", "holding",
        "group", "the", "trust", "etf", "fund",
    )

    // Einmal uebersetzt: nameKern lief je Firma der Liste (rund zehntausend) und uebersetzte den Ausdruck jedes Mal neu, auf dem Hauptthread ein ANR
    private val NICHT_NAME = Regex("[^a-z0-9 ]")

    // Name ohne Rechtsform und Satzzeichen, Kleinbuchstaben
    fun nameKern(s: String): String = s.lowercase().replace('&', ' ').replace(NICHT_NAME, " ").split(' ')
        .filter { it.isNotEmpty() && it !in RECHTSFORM }.joinToString(" ")

    // Treffer der Kuerzelliste: das Kuerzel selbst zuerst, dann Namen, die mit dem Suchwort beginnen, dann Namen, die es enthalten
    fun suche(liste: List<Firma>, text: String, hoechstens: Int = 8): List<MarketApi.SearchHit> {
        val q = text.trim().lowercase()
        if (q.length < 2) return emptyList()
        val k = nameKern(q).ifEmpty { q }
        fun rang(f: Firma): Int {
            if (f.ticker.lowercase() == q) return 0
            val n = nameKern(f.name)
            return when {
                n == k -> 1
                f.name.lowercase().startsWith(q) || n.startsWith(k) -> 2
                n.split(' ').any { it.startsWith(k) } || n.contains(k) -> 3
                else -> 9
            }
        }
        return liste.map { it to rang(it) }.filter { it.second < 9 }
            .sortedWith(compareBy<Pair<Firma, Int>>({ it.second }, { it.first.name.length }))
            .distinctBy { it.first.ticker }
            .take(hoechstens)
            .map { (f, _) -> MarketApi.SearchHit(f.ticker, Edgar13f.lesbar(f.name), if (istFondsName(f.name)) "ETF" else "EQUITY", f.boerse) }
    }

    // Fonds der Kuerzelliste erkennt man am Namen (Zusatz ETF, ETN oder ETP, grosse Anbieter): ohne Yahoo gibt es keine Art aus der Kursabfrage,
    // und die Seite zeigte den Fonds als Aktie ohne Heatmap
    private val FONDS_NAME = Regex("""\b(ETF|ETN|ETP)\b|^(ishares|spdr|proshares|direxion|wisdomtree|invesco qqq)""", RegexOption.IGNORE_CASE)
    fun istFondsName(name: String): Boolean = FONDS_NAME.containsMatchIn(name.trim())

    // ------------------------------------------------------------ Krypto: CoinGecko

    // {"coins":[{"id":"bitcoin","name":"Bitcoin","symbol":"BTC","market_cap_rank":1, ...}]}
    class Coin(val id: String, val name: String, val kuerzel: String, val rang: Int?)

    private fun coins(wurzel: JsonArray?, item: Boolean): List<Coin> = wurzel.orEmpty().mapNotNull { e ->
        val o = (e as? JsonObject)?.let { if (item) it["item"] as? JsonObject else it } ?: return@mapNotNull null
        val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val name = (o["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val kuerzel = (o["symbol"] as? JsonPrimitive)?.contentOrNull?.uppercase() ?: return@mapNotNull null
        Coin(id, name, kuerzel, (o["market_cap_rank"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull())
    }

    fun coinSuche(text: String): List<Coin> = runCatching { coins(json.parseToJsonElement(text).jsonObject["coins"] as? JsonArray, false) }.getOrDefault(emptyList())

    fun coinTrend(text: String): List<Coin> = runCatching { coins(json.parseToJsonElement(text).jsonObject["coins"] as? JsonArray, true) }.getOrDefault(emptyList())

    // Kuerzel in der Form der App (BTC-USD). Nur Coins mit einem Rang bis maxRang und einem Kuerzel, das die Preisquellen kennen
    // (Buchstaben und Ziffern, hoechstens zehn Zeichen); der Kurs kommt aus Kraken oder Binance.
    const val COIN_MAX_RANG = 250

    fun coinSymbol(c: Coin): String? {
        val k = c.kuerzel
        if (c.rang == null || c.rang > COIN_MAX_RANG || !Regex("^[A-Z0-9]{2,10}$").matches(k)) return null
        return "$k-USD"
    }

    fun coinTreffer(coins: List<Coin>, hoechstens: Int = 6): List<MarketApi.SearchHit> =
        coins.mapNotNull { c -> coinSymbol(c)?.let { MarketApi.SearchHit(it, c.name, "CRYPTOCURRENCY", COINGECKO_NAME) } }
            .distinctBy { it.symbol }.take(hoechstens)

    // ------------------------------------------------------------ Kennzahlen aus companyfacts

    // Ein Wert der companyfacts: start fehlt bei Bestandsgroessen (Bilanz), Tage seit 1970
    class Eintrag(val start: Long?, val ende: Long, val wert: Double, val form: String, val eingereicht: Long, val konto: String) {
        val dauer: Long get() = if (start == null) 0L else ende - start
    }

    // Was die Rechnung braucht, in der Berichtswaehrung (US-Dollar); null = nicht gemeldet. gewinnJeAktie, umsatz, nettoergebnis,
    // bruttogewinn und betriebsergebnis sind die letzten zwoelf Monate (Geschaeftsjahr plus laufendes Jahr minus Vorjahreszeitraum,
    // sonst das letzte Geschaeftsjahr), eigenkapital und aktien der juengste Stand. stand: juengster Stichtag (Tag seit 1970).
    class Fakten(
        val umsatz: Double?, val nettoergebnis: Double?, val bruttogewinn: Double?, val betriebsergebnis: Double?,
        val gewinnJeAktie: Double?, val eigenkapital: Double?, val aktien: Double?, val stand: Long,
    )

    private val UMSATZ = listOf(
        "Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RevenueFromContractWithCustomerIncludingAssessedTax",
        "SalesRevenueNet", "SalesRevenueGoodsNet",
    )
    private val ERGEBNIS = listOf("NetIncomeLoss", "ProfitLoss", "NetIncomeLossAvailableToCommonStockholdersBasic")
    private val EIGENKAPITAL = listOf("StockholdersEquity", "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest")

    // [0.90] Alle Begriffe, die dieser Leser aus den companyfacts braucht (FaktenFilter)
    val BEGRIFFE: Set<String> = (UMSATZ + ERGEBNIS + EIGENKAPITAL + listOf(
        "EarningsPerShareDiluted", "EarningsPerShareBasic", "GrossProfit", "OperatingIncomeLoss", "EntityCommonStockSharesOutstanding",
    )).toSet()

    private fun reihe(konzept: JsonObject?, einheit: String): List<Eintrag> {
        val arr = ((konzept?.get("units") as? JsonObject)?.get(einheit) as? JsonArray).orEmpty()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val form = (o["form"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (!form.startsWith("10-")) return@mapNotNull null
            val wert = (o["val"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val ende = (o["end"] as? JsonPrimitive)?.contentOrNull?.let(MassiveKurse::tagAus) ?: return@mapNotNull null
            val start = (o["start"] as? JsonPrimitive)?.contentOrNull?.let(MassiveKurse::tagAus)
            val filed = (o["filed"] as? JsonPrimitive)?.contentOrNull?.let(MassiveKurse::tagAus) ?: 0L
            Eintrag(start, ende, wert, form, filed, (o["accn"] as? JsonPrimitive)?.contentOrNull.orEmpty())
        }
    }

    // Von mehreren moeglichen Konzepten das mit dem juengsten Stichtag (alte Bezeichnungen enden irgendwann)
    private fun beste(gaap: JsonObject?, namen: List<String>, einheit: String): List<Eintrag> =
        namen.map { reihe(gaap?.get(it) as? JsonObject, einheit) }.filter { it.isNotEmpty() }.maxByOrNull { l -> l.maxOf { it.ende } }.orEmpty()

    // Letzte zwoelf Monate einer Stromgroesse: letztes Geschaeftsjahr (10-K, rund 365 Tage) plus laufender Zeitraum seit dessen
    // Ende minus derselbe Zeitraum des Vorjahres; fehlt ein Teil, gilt das Geschaeftsjahr allein. null ohne Geschaeftsjahr.
    fun zwoelfMonate(e: List<Eintrag>): Double? {
        val jahr = e.filter { it.start != null && it.form.startsWith("10-K") && it.dauer in 340L..380L }.maxByOrNull { it.ende } ?: return null
        val neu = e.filter { it.start != null && it.form.startsWith("10-Q") && it.ende > jahr.ende && it.dauer in 60L..290L }
            .maxWithOrNull(compareBy<Eintrag>({ it.ende }, { it.dauer }))
        if (neu != null) {
            val vor = e.filter { it.start != null && abs((neu.ende - it.ende) - 365L) <= 10L && abs(it.dauer - neu.dauer) <= 10L }.maxByOrNull { it.eingereicht }
            if (vor != null) return jahr.wert + neu.wert - vor.wert
        }
        return jahr.wert
    }

    // Juengster Stand einer Bestandsgroesse
    fun juengster(e: List<Eintrag>): Eintrag? = e.filter { it.start == null }.maxWithOrNull(compareBy<Eintrag>({ it.ende }, { it.eingereicht }))

    // Aktien im Umlauf laut Deckblatt (dei). Nennt das Deckblatt je Gattung eine Zahl (gleicher Stichtag und gleiche Meldung,
    // verschiedene Werte), zaehlen alle Gattungen zusammen.
    fun aktienZahl(dei: List<Eintrag>): Double? {
        val neu = juengster(dei) ?: return null
        val gleiche = dei.filter { it.start == null && it.ende == neu.ende && it.konto == neu.konto }.map { it.wert }.distinct()
        return gleiche.sum().takeIf { it > 0 }
    }

    fun fakten(text: String): Fakten? = runCatching {
        val facts = json.parseToJsonElement(text).jsonObject["facts"] as? JsonObject ?: return@runCatching null
        val gaap = facts["us-gaap"] as? JsonObject ?: return@runCatching null
        val dei = facts["dei"] as? JsonObject
        val umsatz = beste(gaap, UMSATZ, "USD")
        val ergebnis = beste(gaap, ERGEBNIS, "USD")
        val eigen = beste(gaap, EIGENKAPITAL, "USD")
        val gewinn = beste(gaap, listOf("EarningsPerShareDiluted", "EarningsPerShareBasic"), "USD/shares")
        val brutto = beste(gaap, listOf("GrossProfit"), "USD")
        val betrieb = beste(gaap, listOf("OperatingIncomeLoss"), "USD")
        val aktien = aktienZahl(reihe(dei?.get("EntityCommonStockSharesOutstanding") as? JsonObject, "shares"))
        val f = Fakten(
            umsatz = zwoelfMonate(umsatz), nettoergebnis = zwoelfMonate(ergebnis), bruttogewinn = zwoelfMonate(brutto),
            betriebsergebnis = zwoelfMonate(betrieb), gewinnJeAktie = zwoelfMonate(gewinn), eigenkapital = juengster(eigen)?.wert, aktien = aktien,
            stand = (ergebnis + umsatz + eigen).maxOfOrNull { it.ende } ?: 0L,
        )
        if (f.umsatz == null && f.nettoergebnis == null && f.eigenkapital == null) null else f
    }.getOrNull()

    // Ergebnis der Eigenrechnung; alles null, was nicht rechenbar ist
    class Rechnung(
        val kgv: Double?, val kbv: Double?, val nettomarge: Double?, val bruttomarge: Double?, val betriebsmarge: Double?,
        val boersenwert: Double?, val gewinnJeAktie: Double?, val umsatz: Double?, val nettoergebnis: Double?,
        val eigenkapital: Double?, val aktien: Double?, val buchwertJeAktie: Double?, val stand: Long,
    )

    // kurs in US-Dollar. Das KGV gibt es nur bei positivem Gewinn je Aktie, das KBV nur bei positivem Eigenkapital.
    fun rechnen(f: Fakten, kurs: Double): Rechnung {
        val k = kurs.takeIf { it > 0 && it.isFinite() }
        val aktien = f.aktien?.takeIf { it > 0 }
        val wert = if (k != null && aktien != null) k * aktien else null
        val umsatz = f.umsatz?.takeIf { it > 0 }
        fun marge(x: Double?) = if (umsatz != null && x != null) x / umsatz * 100.0 else null
        return Rechnung(
            kgv = if (k != null && f.gewinnJeAktie != null && f.gewinnJeAktie > 0) k / f.gewinnJeAktie else null,
            kbv = if (wert != null && f.eigenkapital != null && f.eigenkapital > 0) wert / f.eigenkapital else null,
            nettomarge = marge(f.nettoergebnis), bruttomarge = marge(f.bruttogewinn), betriebsmarge = marge(f.betriebsergebnis),
            boersenwert = wert, gewinnJeAktie = f.gewinnJeAktie, umsatz = f.umsatz, nettoergebnis = f.nettoergebnis,
            eigenkapital = f.eigenkapital, aktien = aktien,
            buchwertJeAktie = if (aktien != null && f.eigenkapital != null && f.eigenkapital > 0) f.eigenkapital / aktien else null, stand = f.stand,
        )
    }

    // Kennzeichen der Felder, die aus der SEC kommen (MarketApi.Profile.secFelder)
    object Feld {
        const val KGV = "kgv"
        const val KBV = "kbv"
        const val MARGE = "marge"
        const val BOERSENWERT = "boersenwert"
        const val GEWINN = "gewinn"
        const val UMSATZ = "umsatz"
        const val BILANZ = "bilanz"
    }

    // Wie viele der sechs Kernfelder Yahoo leer laesst; ab drei lohnt der Abruf bei der SEC (die Datei ist mehrere MB gross)
    fun leereFelder(p: MarketApi.Profile?): Int {
        if (p == null) return 6
        return listOf(p.trailingPe, p.priceToBook, p.profitMargin, p.marketCap, p.eps, p.revenue).count { it == 0.0 }
    }

    const val MIN_LEER = 3

    // Nur leere Felder werden gefuellt; was Yahoo liefert, bleibt. Jedes gefuellte Feld steht in secFelder.
    fun ergaenzen(p: MarketApi.Profile, r: Rechnung): MarketApi.Profile {
        val felder = LinkedHashSet<String>(p.secFelder)
        var q = p
        fun setze(feld: String, aendern: (MarketApi.Profile) -> MarketApi.Profile) { q = aendern(q); felder += feld }
        if (q.trailingPe == 0.0 && r.kgv != null) setze(Feld.KGV) { it.copy(trailingPe = r.kgv) }
        if (q.priceToBook == 0.0 && r.kbv != null) setze(Feld.KBV) { it.copy(priceToBook = r.kbv) }
        if (q.profitMargin == 0.0 && r.nettomarge != null) setze(Feld.MARGE) { it.copy(profitMargin = r.nettomarge) }
        if (q.grossMargin == 0.0 && r.bruttomarge != null) setze(Feld.MARGE) { it.copy(grossMargin = r.bruttomarge) }
        if (q.operatingMargin == 0.0 && r.betriebsmarge != null) setze(Feld.MARGE) { it.copy(operatingMargin = r.betriebsmarge) }
        if (q.marketCap == 0.0 && r.boersenwert != null) setze(Feld.BOERSENWERT) { it.copy(marketCap = r.boersenwert) }
        if (q.eps == 0.0 && r.gewinnJeAktie != null) setze(Feld.GEWINN) { it.copy(eps = r.gewinnJeAktie) }
        if (q.revenue == 0.0 && r.umsatz != null) setze(Feld.UMSATZ) { it.copy(revenue = r.umsatz) }
        if (q.netIncome == 0.0 && r.nettoergebnis != null) setze(Feld.UMSATZ) { it.copy(netIncome = r.nettoergebnis) }
        if (q.equity == 0.0 && r.eigenkapital != null) setze(Feld.BILANZ) { it.copy(equity = r.eigenkapital) }
        if (q.mehr.aktien == 0.0 && r.aktien != null) setze(Feld.BILANZ) { it.copy(mehr = it.mehr.copy(aktien = r.aktien)) }
        if (q.mehr.buchwertJeAktie == 0.0 && r.buchwertJeAktie != null) setze(Feld.BILANZ) { it.copy(mehr = it.mehr.copy(buchwertJeAktie = r.buchwertJeAktie)) }
        if (felder.isEmpty()) return p
        return q.copy(financialCurrency = q.financialCurrency.ifBlank { "USD" }, secFelder = felder.toList())
    }

    // ------------------------------------------------------------ Nachrichten: 8-K als Atom-Feed

    class AchtK(val tag: Long, val link: String, val punkte: String)

    private fun feld(x: String, tag: String): String =
        Regex("<$tag[^>]*>\\s*([^<]*?)\\s*</$tag>").find(x)?.groupValues?.get(1)?.trim().orEmpty()

    // Einreichungen vom Typ 8-K: Tag der Einreichung, Link zur Uebersicht, Punkte ("items 8.01 and 9.01")
    fun achtK(atom: String, hoechstens: Int = 8): List<AchtK> =
        Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAllSparsam(atom).mapNotNull { m ->
            val z = m.groupValues[1]
            if (feld(z, "filing-type") != "8-K") return@mapNotNull null
            val tag = MassiveKurse.tagAus(feld(z, "filing-date")) ?: return@mapNotNull null
            val link = feld(z, "filing-href").replace("&amp;", "&").takeIf { it.startsWith("https://www.sec.gov/") } ?: return@mapNotNull null
            AchtK(tag, link, feld(z, "items-desc"))
        }.take(hoechstens).toList()

    // ------------------------------------------------------------ Trends: Wikipedia

    // {"items":[{"articles":[{"article":"Jensen_Huang","views":194070,"rank":10}, ...]}]}
    fun wikiTop(text: String): List<String> = runCatching {
        val arr = json.parseToJsonElement(text).jsonObject["items"]!!.jsonArray.first().jsonObject["articles"]!!.jsonArray
        arr.mapNotNull { (it as? JsonObject)?.get("article")?.jsonPrimitive?.contentOrNull?.replace('_', ' ') }
    }.getOrDefault(emptyList())

    // Artikel der Wikipedia, die genau eine Firma der Kuerzelliste nennen (Name ohne Rechtsform gleich dem Artikeltitel ohne
    // Klammerzusatz). Reihenfolge der Wikipedia (meistgelesen zuerst), je Firma einmal, nur Kuerzel einer US-Aktie.
    fun trendKuerzel(artikel: List<String>, liste: List<Firma>, hoechstens: Int = 10): List<String> {
        val nachName = HashMap<String, MutableList<Firma>>()
        for (f in liste) if (US_KUERZEL.matches(f.ticker)) nachName.getOrPut(nameKern(f.name)) { ArrayList() } += f
        val aus = LinkedHashSet<String>()
        for (a in artikel) {
            if (a.contains(':') || a.startsWith("List of")) continue
            val k = nameKern(a.substringBefore(" (")).takeIf { it.length >= 3 } ?: continue
            val treffer = nachName[k] ?: continue
            // Mehrere Firmen mit demselben Namen (verschiedene Gattungen oder Verwandte): die mit dem kuerzesten Kuerzel, das ist meist die Stammaktie
            treffer.minByOrNull { it.ticker.length }?.let { aus += it.ticker }
            if (aus.size >= hoechstens) break
        }
        return aus.toList()
    }
}
