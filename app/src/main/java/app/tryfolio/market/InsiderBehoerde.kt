package app.tryfolio.market

// Mapping of a stock to the authority that keeps its insider filings. Under Art. 19 MAR the manager files with the
// authority of the issuer's home state, not of the trading venue. So the home state counts first (country of the
// ISIN, otherwise domicile per GLEIF, otherwise country in the catalog); the exchange suffix is only a fallback. Secondary listings
// (Dutch company in Paris, Danish one in Frankfurt, US stocks with .DE) thus get the filings of the home authority.
object InsiderBehoerde {
    // Countries whose ISIN only names the place of registration, not the seat of management
    private val DOMIZIL = setOf("KY", "BM", "VG", "BS", "PA", "MH", "CW", "GI", "LR", "MU", "BB", "AN")

    // ISIN prefixes without a country (international securities)
    private val OHNE_LAND = setOf("XS", "EU", "XA", "XB", "XC", "XD", "XF")

    // Channel Islands and Isle of Man file with the British regulator
    private fun countryOf(code: String) = when (code) { "JE", "GG", "IM" -> "GB"; else -> code }

    // Country of the ISIN; null for an invalid or international prefix
    fun countryOfIsin(isin: String): String? {
        if (isin.length != 12) return null
        val p = isin.take(2).uppercase()
        if (!p.all { it in 'A'..'Z' } || p in OHNE_LAND) return null
        return countryOf(p)
    }

    private fun twoLetterCode(s: String) = s.trim().uppercase().takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } }?.let { countryOf(it) }

    // Home state of the issuer. Order: country of the ISIN, GLEIF country (if already loaded), catalog country. ISINs of
    // registration places (Cayman Islands, Bermuda ...) and US ISINs of depositary receipts of foreign companies only count
    // if nothing else is available. null if nothing is known.
    fun domicileCountry(symbol: String, isin: String, katalogLand: String = "", gleifLand: String = ""): String? {
        val k = twoLetterCode(katalogLand)
        val g = twoLetterCode(gleifLand)
        val i = countryOfIsin(isin)
        val hinterlegung = i == "US" && ((k != null && k != "US") || (g != null && g != "US"))
        return when {
            i != null && i !in DOMIZIL && !hinterlegung -> i
            g != null && g !in DOMIZIL -> g
            k != null && k !in DOMIZIL -> k
            g != null -> g
            k != null -> k
            i != null && !hinterlegung -> i
            else -> null
        }
    }

    private val US_KUERZEL = Regex("^[A-Z]{1,5}$")

    // US ticker of a US stock quoted under a foreign suffix (.DE, .F, .MI ...): the SEC lists it under the
    // ticker of the US listing. notierung: remembered US listing (optionsListing), otherwise the symbol stem. null for
    // symbols without a suffix and for stocks whose home state is not the USA.
    fun usTicker(symbol: String, isin: String, notierung: String? = null, katalogLand: String = "", gleifLand: String = ""): String? {
        val s = symbol.uppercase()
        if ('.' !in s) return null
        if (domicileCountry(s, isin, katalogLand, gleifLand) != "US") return null
        notierung?.uppercase()?.takeIf { US_KUERZEL.matches(it) }?.let { return it }
        return s.substringBefore('.').takeIf { US_KUERZEL.matches(it) }
    }

    // Countries with their own card or own register: US (SEC), DE (BaFin), SE, FR, NL, CH and GB (country snapshots).
    val EIGENE_KARTEN = setOf("US", "DE", "SE", "FR", "NL", "CH", "GB")

    // Countries whose filings the app fetches per stock or reads from own files (place with identifier).
    val JE_AKTIE: Set<String> = InsiderEuropa.LAENDER.toSet() + setOf("IN", "HK", "AU", "CA", "LK", "OM", "EG", "NG", "KW", "QA", "BR", "KR", "TW")
}
