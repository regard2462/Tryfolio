package app.tryfolio.engine

import app.tryfolio.market.Region

// Entry points indices, commodities, currencies and crypto of the search: group per security and maintained additional lists besides
// the underlyings of the catalogue. All tickers are those of the price source; lists as of 12.11.2026.
object Suchgruppen {

    // land: ISO code of the home market (indices only); waehrung: trading currency according to the price source.
    class Wert(val symbol: String, val de: String, val en: String = de, val land: String = "", val waehrung: String = "EUR")

    // ------------------------------------------------------------ Indices

    // Order of the regions in the selection.
    val REGIONEN = listOf("DEUTSCHLAND", "EUROPA", "NORDAMERIKA", "ASIEN_PAZIFIK", "SCHWELLENLAENDER")

    val INDIZES = listOf(
        Wert("^IXIC", "Nasdaq Composite", land = "US", waehrung = "USD"),
        Wert("^GSPTSE", "S&P/TSX Composite", land = "CA", waehrung = "CAD"),
        Wert("^STOXX", "Stoxx Europe 600", land = "EU"),
        Wert("^IBEX", "IBEX 35", land = "ES"),
        Wert("FTSEMIB.MI", "FTSE MIB", land = "IT"),
        Wert("^AEX", "AEX", land = "NL"),
        Wert("^ATX", "ATX", land = "AT"),
        Wert("^BFX", "BEL 20", land = "BE"),
        Wert("PSI20.LS", "PSI", land = "PT"),
        Wert("^OMX", "OMX Stockholm 30", land = "SE", waehrung = "SEK"),
        Wert("^OMXC25", "OMX Copenhagen 25", land = "DK", waehrung = "DKK"),
        Wert("^OMXH25", "OMX Helsinki 25", land = "FI"),
        Wert("OBX.OL", "OBX", land = "NO", waehrung = "NOK"),
        Wert("WIG20.WA", "WIG20", land = "PL", waehrung = "PLN"),
        Wert("^AXJO", "S&P/ASX 200", land = "AU", waehrung = "AUD"),
        Wert("^NZ50", "S&P/NZX 50", land = "NZ", waehrung = "NZD"),
        Wert("^KS11", "KOSPI", land = "KR", waehrung = "KRW"),
        Wert("^TWII", "TAIEX", land = "TW", waehrung = "TWD"),
        Wert("^STI", "Straits Times", land = "SG", waehrung = "SGD"),
        Wert("000001.SS", "SSE Composite", land = "CN", waehrung = "CNY"),
        Wert("^BSESN", "BSE Sensex", land = "IN", waehrung = "INR"),
        Wert("^NSEI", "Nifty 50", land = "IN", waehrung = "INR"),
        Wert("^JKSE", "IDX Composite", land = "ID", waehrung = "IDR"),
        Wert("^BVSP", "Bovespa", land = "BR", waehrung = "BRL"),
        Wert("^MXX", "S&P/BMV IPC", land = "MX", waehrung = "MXN"),
        Wert("XU100.IS", "BIST 100", land = "TR", waehrung = "TRY"),
        Wert("^TA125.TA", "TA-125", land = "IL", waehrung = "ILS"),
    )

    // Region of an index: that of the catalogue, otherwise that of the home market; indices across several European countries count
    // as Europe. Without information „GLOBAL“.
    fun indexRegion(land: String, katalogRegion: String = ""): String = when {
        katalogRegion.isNotBlank() && katalogRegion != "GLOBAL" -> katalogRegion
        land == "EU" -> "EUROPA"
        else -> Region.ofCountry(land)
    }

    // ------------------------------------------------------------ Commodities

    val ROHSTOFF_GRUPPEN = listOf("EDELMETALLE", "ENERGIE", "INDUSTRIEMETALLE", "AGRAR")

    val ROHSTOFFE = listOf(
        Wert("HO=F", "Heizöl", "Heating Oil", waehrung = "USD"),
        Wert("RB=F", "Benzin", "Gasoline", waehrung = "USD"),
        Wert("ALI=F", "Aluminium", "Aluminium", waehrung = "USD"),
        Wert("ZS=F", "Sojabohnen", "Soybeans", waehrung = "USX"),
        Wert("ZL=F", "Sojaöl", "Soybean Oil", waehrung = "USX"),
        Wert("ZM=F", "Sojaschrot", "Soybean Meal", waehrung = "USD"),
        Wert("CT=F", "Baumwolle", "Cotton", waehrung = "USX"),
        Wert("OJ=F", "Orangensaft", "Orange Juice", waehrung = "USX"),
        Wert("ZO=F", "Hafer", "Oats", waehrung = "USX"),
        Wert("ZR=F", "Reis", "Rough Rice", waehrung = "USD"),
        Wert("LE=F", "Lebendrind", "Live Cattle", waehrung = "USX"),
        Wert("HE=F", "Mageres Schwein", "Lean Hogs", waehrung = "USX"),
    )

    private val ROHSTOFF_GRUPPE: Map<String, String> = buildMap {
        listOf("GC", "SI", "PL", "PA").forEach { put(it, "EDELMETALLE") }
        listOf("CL", "BZ", "NG", "HO", "RB").forEach { put(it, "ENERGIE") }
        listOf("HG", "ALI").forEach { put(it, "INDUSTRIEMETALLE") }
        listOf("ZW", "ZC", "ZS", "ZL", "ZM", "ZO", "ZR", "KC", "CC", "SB", "CT", "OJ", "LE", "HE").forEach { put(it, "AGRAR") }
    }

    // Group of a commodity future by its ticker („GC=F“); empty if it is not listed in any group.
    fun rohstoffGruppe(symbol: String): String = ROHSTOFF_GRUPPE[symbol.substringBefore('=').uppercase()].orEmpty()

    // ------------------------------------------------------------ Currencies

    val WAEHRUNGS_GRUPPEN = listOf("HAUPT", "NEBEN", "SCHWELLEN", "OHNE_EURO")

    private val HAUPT = setOf("USD", "JPY", "GBP", "CHF", "AUD", "CAD", "NZD")
    private val NEBEN = setOf("SEK", "NOK", "DKK", "SGD", "HKD", "ILS")
    private val SCHWELLEN = setOf("PLN", "CZK", "HUF", "TRY", "ZAR", "MXN", "BRL", "INR", "CNY", "KRW", "IDR", "THB")

    val WAEHRUNGEN: List<Wert> = (listOf("AUD", "CAD", "NZD") + NEBEN + SCHWELLEN).map { Wert("EUR$it=X", "EUR/$it", waehrung = it) }

    // Group of a currency pair („EURUSD=X“) from the euro's point of view: major pairs with the most traded currencies,
    // minor pairs with other currencies of developed countries, emerging markets; pairs without the euro form their own group.
    // Empty for an unknown counter currency or unreadable ticker.
    fun waehrungsGruppe(symbol: String): String {
        val paar = symbol.substringBefore('=').uppercase()
        if (paar.length != 6) return ""
        val a = paar.take(3)
        val b = paar.drop(3)
        if (a != "EUR" && b != "EUR") return "OHNE_EURO"
        return when (if (a == "EUR") b else a) {
            in HAUPT -> "HAUPT"
            in NEBEN -> "NEBEN"
            in SCHWELLEN -> "SCHWELLEN"
            else -> ""
        }
    }

    // Group in the list Handeln > Waehrungen (Trade > Currencies) (866): major pairs are the pairs of the seven major currencies with the dollar
    // (EUR/USD, USD/JPY, GBP/USD, USD/CHF, AUD/USD, USD/CAD, NZD/USD), crosses of the major currencies without the dollar (EUR/GBP, EUR/CHF)
    // count among the minor pairs. Trading spreads are still based on waehrungsGruppe.
    fun listenGruppe(symbol: String): String {
        val paar = symbol.substringBefore('=').uppercase()
        if (paar.length != 6) return waehrungsGruppe(symbol)
        val a = paar.take(3)
        val b = paar.drop(3)
        val gross = HAUPT + "EUR"
        if (a in gross && b in gross && a != b) return if (a == "USD" || b == "USD") "HAUPT" else "NEBEN"
        return waehrungsGruppe(symbol)
    }

    // Pair with the currency of the display (dollar for country USA) first, otherwise the order of the groups
    fun paarMitWaehrung(symbol: String, waehrung: String): Boolean {
        val paar = symbol.substringBefore('=').uppercase()
        return paar.length == 6 && waehrung.isNotEmpty() && (paar.take(3) == waehrung || paar.drop(3) == waehrung)
    }

    // ------------------------------------------------------------ Crypto

    val KRYPTO_KATEGORIEN = listOf("LAYER1", "ZAHLUNG", "STABLECOIN", "DEFI", "INFRASTRUKTUR", "MEME")

    val KRYPTO = listOf(
        Wert("BNB-EUR", "BNB"), Wert("TRX-EUR", "TRON"), Wert("USDT-EUR", "Tether"), Wert("USDC-EUR", "USDC"),
        Wert("DAI-EUR", "Dai"), Wert("SHIB-EUR", "Shiba Inu"), Wert("BCH-EUR", "Bitcoin Cash"), Wert("XLM-EUR", "Stellar"),
        Wert("XMR-EUR", "Monero"), Wert("ETC-EUR", "Ethereum Classic"), Wert("ATOM-EUR", "Cosmos"), Wert("ALGO-EUR", "Algorand"),
        Wert("HBAR-EUR", "Hedera"), Wert("ICP-EUR", "Internet Computer"), Wert("FIL-EUR", "Filecoin"), Wert("AAVE-EUR", "Aave"),
        Wert("MKR-EUR", "Maker"), Wert("UNI7083-EUR", "Uniswap"), Wert("POL28321-EUR", "Polygon"), Wert("CRO-EUR", "Cronos"),
        Wert("VET-EUR", "VeChain"), Wert("CRV-EUR", "Curve DAO"), Wert("XTZ-EUR", "Tezos"), Wert("EOS-EUR", "EOS"),
    )

    private val KRYPTO_KATEGORIE: Map<String, String> = buildMap {
        // Own base networks with smart contracts or own chain
        listOf("BTC", "ETH", "SOL", "ADA", "DOT", "AVAX", "BNB", "TRX", "ETC", "ATOM", "ALGO", "HBAR", "ICP", "XTZ", "EOS", "VET", "CRO").forEach { put(it, "LAYER1") }
        listOf("XRP", "LTC", "BCH", "XLM", "XMR").forEach { put(it, "ZAHLUNG") }
        listOf("USDT", "USDC", "DAI").forEach { put(it, "STABLECOIN") }
        listOf("AAVE", "MKR", "UNI", "CRV").forEach { put(it, "DEFI") }
        // Oracles, storage, second layer
        listOf("LINK", "FIL", "POL").forEach { put(it, "INFRASTRUKTUR") }
        listOf("DOGE", "SHIB").forEach { put(it, "MEME") }
    }

    // Coin ticker from the price ticker: „UNI7083-EUR“ becomes „UNI“ (the price source appends a number to
    // ambiguous tickers).
    fun kryptoKuerzel(symbol: String): String = symbol.substringBefore('-').uppercase().trimEnd { it.isDigit() }

    // Category of a cryptocurrency; empty if it is not listed in any.
    fun kryptoKategorie(symbol: String): String = KRYPTO_KATEGORIE[kryptoKuerzel(symbol)].orEmpty()

    // ------------------------------------------------------------ Lists of the crypto page

    enum class KryptoListe { MARKTWERT, GEWINNER, VERLIERER, UMSATZ, HOCH }

    // tag and woche: change in percent; marktwert and umsatz (24 hours) in euros; hoch52: 52-week high in euros.
    // 0 or null means unknown.
    data class KryptoZeile(
        val symbol: String,
        val name: String,
        val kurs: Double = 0.0,
        val tag: Double? = null,
        val woche: Double? = null,
        val marktwert: Double = 0.0,
        val umsatz: Double = 0.0,
        val hoch52: Double = 0.0,
    ) {
        val kategorie: String get() = kryptoKategorie(symbol)
        // Distance to the 52-week high in percent (0 at the high); null without price or high.
        val unterHoch: Double? get() = if (kurs > 0 && hoch52 > 0) ((hoch52 - kurs) / hoch52 * 100.0).coerceAtLeast(0.0) else null
    }

    // Rows of a list in their order; securities without the required information are dropped. Winners are only securities in
    // the plus, losers only securities in the minus. wochenweise selects the week instead of the day for winners and losers.
    // kategorie empty: all.
    fun kryptoListe(zeilen: List<KryptoZeile>, liste: KryptoListe, wochenweise: Boolean = false, kategorie: String = ""): List<KryptoZeile> {
        val z0 = if (kategorie.isEmpty()) zeilen else zeilen.filter { it.kategorie == kategorie }
        // Stablecoins are pegged to the dollar and hardly move: they lead neither winners nor losers nor the distance
        // to the high, except in their own category (871)
        val z = if (kategorie != "STABLECOIN" && liste in setOf(KryptoListe.GEWINNER, KryptoListe.VERLIERER, KryptoListe.HOCH)) z0.filter { it.kategorie != "STABLECOIN" } else z0
        fun aenderung(k: KryptoZeile): Double? = (if (wochenweise) k.woche else k.tag)?.takeIf { it.isFinite() }
        return when (liste) {
            KryptoListe.MARKTWERT -> z.filter { it.marktwert > 0 }.sortedByDescending { it.marktwert }
            KryptoListe.UMSATZ -> z.filter { it.umsatz > 0 }.sortedByDescending { it.umsatz }
            KryptoListe.GEWINNER -> z.filter { (aenderung(it) ?: 0.0) > 0 }.sortedByDescending { aenderung(it) }
            KryptoListe.VERLIERER -> z.filter { (aenderung(it) ?: 0.0) < 0 }.sortedBy { aenderung(it) }
            KryptoListe.HOCH -> z.filter { it.unterHoch != null }.sortedBy { it.unterHoch }
        }
    }

    // Bitcoin's share of the market value of the listed coins in percent and the number of coins with a market value. Only
    // if a market value is available for at least four fifths of the list, otherwise null. This is not the dominance in the
    // whole market: coins outside the list are missing from the sum.
    fun bitcoinAnteil(zeilen: List<KryptoZeile>): Pair<Double, Int>? {
        val mit = zeilen.filter { it.marktwert > 0 }
        val btc = mit.firstOrNull { kryptoKuerzel(it.symbol) == "BTC" } ?: return null
        if (zeilen.isEmpty() || mit.size * 5 < zeilen.size * 4) return null
        return btc.marktwert / mit.sumOf { it.marktwert } * 100.0 to mit.size
    }
}
