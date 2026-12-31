package app.tryfolio.engine

import java.time.LocalTime
import java.time.ZoneId

// User's country with time zone, currency and trading hours of the most important exchange, suggested from the time zone.
// Germany: LS Exchange 7:30 to 23:00, leveraged products 8:00 to 22:00. Otherwise the main session of the home exchange
// in local time, without lunch breaks and holidays.
object Regionen {

    data class Land(
        val code: String,
        val de: String,
        val en: String,
        val zone: String,
        val waehrung: String,
        val oeffnet: LocalTime,
        val schliesst: LocalTime,
        val boerse: String,
    ) {
        fun name(deutsch: Boolean) = if (deutsch) de else en
        val zoneId: ZoneId get() = ZoneId.of(zone)
    }

    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    // Main session in local time on day jetzt. B3 and the Bolsa Mexicana trade in parallel with New York: during
    // US winter time B3 closes at 18:00 and Mexico trades 8:30 to 15:00, during US summer time B3 until 17:00
    // and Mexico 7:30 to 14:00 (Mexico has had no daylight saving time since 2022).
    fun sessionOf(l: Land, jetzt: java.time.Instant = java.time.Instant.now()): Pair<LocalTime, LocalTime> {
        val usSommer = ZoneId.of("America/New_York").rules.isDaylightSavings(jetzt)
        return when (l.code) {
            "BR" -> t(10) to if (usSommer) t(17) else t(18)
            "MX" -> if (usSommer) t(7, 30) to t(14) else t(8, 30) to t(15)
            else -> l.oeffnet to l.schliesst
        }
    }

    val DE = Land("DE", "Deutschland", "Germany", "Europe/Berlin", "EUR", t(7, 30), t(23), "LS Exchange")

    val LAENDER: List<Land> = listOf(
        DE,
        Land("AT", "Österreich", "Austria", "Europe/Vienna", "EUR", t(9), t(17, 30), "Wiener Börse"),
        Land("CH", "Schweiz", "Switzerland", "Europe/Zurich", "CHF", t(9), t(17, 30), "SIX Swiss Exchange"),
        Land("US", "USA", "United States", "America/New_York", "USD", t(9, 30), t(16), "NYSE, Nasdaq"),
        Land("GB", "Großbritannien", "United Kingdom", "Europe/London", "GBP", t(8), t(16, 30), "London Stock Exchange"),
        Land("FR", "Frankreich", "France", "Europe/Paris", "EUR", t(9), t(17, 30), "Euronext Paris"),
        Land("NL", "Niederlande", "Netherlands", "Europe/Amsterdam", "EUR", t(9), t(17, 30), "Euronext Amsterdam"),
        Land("BE", "Belgien", "Belgium", "Europe/Brussels", "EUR", t(9), t(17, 30), "Euronext Brussels"),
        Land("LU", "Luxemburg", "Luxembourg", "Europe/Luxembourg", "EUR", t(9), t(17, 30), "Euronext"),
        Land("IT", "Italien", "Italy", "Europe/Rome", "EUR", t(9), t(17, 30), "Borsa Italiana"),
        Land("ES", "Spanien", "Spain", "Europe/Madrid", "EUR", t(9), t(17, 30), "Bolsa de Madrid"),
        Land("PT", "Portugal", "Portugal", "Europe/Lisbon", "EUR", t(8), t(16, 30), "Euronext Lisbon"),
        Land("IE", "Irland", "Ireland", "Europe/Dublin", "EUR", t(8), t(16, 30), "Euronext Dublin"),
        Land("SE", "Schweden", "Sweden", "Europe/Stockholm", "SEK", t(9), t(17, 30), "Nasdaq Stockholm"),
        Land("DK", "Dänemark", "Denmark", "Europe/Copenhagen", "DKK", t(9), t(17), "Nasdaq Copenhagen"),
        Land("NO", "Norwegen", "Norway", "Europe/Oslo", "NOK", t(9), t(16, 20), "Oslo Børs"),
        Land("FI", "Finnland", "Finland", "Europe/Helsinki", "EUR", t(10), t(18, 30), "Nasdaq Helsinki"),
        Land("PL", "Polen", "Poland", "Europe/Warsaw", "PLN", t(9), t(17), "GPW Warschau"),
        Land("CZ", "Tschechien", "Czechia", "Europe/Prague", "CZK", t(9), t(16, 20), "Prager Börse"),
        Land("HU", "Ungarn", "Hungary", "Europe/Budapest", "HUF", t(9), t(17), "Budapester Börse"),
        Land("CA", "Kanada", "Canada", "America/Toronto", "CAD", t(9, 30), t(16), "Toronto Stock Exchange"),
        Land("MX", "Mexiko", "Mexico", "America/Mexico_City", "MXN", t(8, 30), t(15), "Bolsa Mexicana"),
        Land("BR", "Brasilien", "Brazil", "America/Sao_Paulo", "BRL", t(10), t(17), "B3"),
        Land("JP", "Japan", "Japan", "Asia/Tokyo", "JPY", t(9), t(15, 30), "Tokyo Stock Exchange"),
        Land("CN", "China", "China", "Asia/Shanghai", "CNY", t(9, 30), t(15), "Shanghai, Shenzhen"),
        Land("HK", "Hongkong", "Hong Kong", "Asia/Hong_Kong", "HKD", t(9, 30), t(16), "HKEX"),
        Land("TW", "Taiwan", "Taiwan", "Asia/Taipei", "TWD", t(9), t(13, 30), "Taiwan Stock Exchange"),
        Land("KR", "Südkorea", "South Korea", "Asia/Seoul", "KRW", t(9), t(15, 30), "Korea Exchange"),
        Land("IN", "Indien", "India", "Asia/Kolkata", "INR", t(9, 15), t(15, 30), "NSE, BSE"),
        Land("SG", "Singapur", "Singapore", "Asia/Singapore", "SGD", t(9), t(17), "SGX"),
        Land("IL", "Israel", "Israel", "Asia/Jerusalem", "ILS", t(9, 59), t(17, 25), "Tel Aviv Stock Exchange"),
        Land("ZA", "Südafrika", "South Africa", "Africa/Johannesburg", "ZAR", t(9), t(17), "JSE"),
        Land("AU", "Australien", "Australia", "Australia/Sydney", "AUD", t(10), t(16), "ASX"),
        Land("NZ", "Neuseeland", "New Zealand", "Pacific/Auckland", "NZD", t(10), t(16, 45), "NZX"),
    )

    // Currencies to choose from: euro and all those for which the app loads exchange rates.
    val WAEHRUNGEN: List<String> = listOf(
        "EUR", "USD", "CHF", "GBP", "SEK", "DKK", "NOK", "PLN", "CZK", "HUF", "CAD", "MXN", "BRL",
        "JPY", "CNY", "HKD", "TWD", "KRW", "INR", "SGD", "ILS", "ZAR", "AUD", "NZD",
    )

    fun countryOf(code: String): Land = LAENDER.firstOrNull { it.code == code } ?: DE

    // Country from the settings for places without access to them, such as the finance knowledge section.
    @Volatile var aktuell: String = DE.code

    // Address part for the finance knowledge section: country, display currency (calculators follow its symbol) and home currency of the
    // country (currency effect). Codes of letters only, otherwise the part stays empty and the web app calculates in euros.
    fun knowledgeParameter(anzeigeWaehrung: String, land: String = aktuell): String {
        fun code(x: String) = x.takeIf { it.length == 3 && it.all { c -> c in 'A'..'Z' } }
        val heim = Regionen.countryOf(land).waehrung
        return "region=${land.lowercase()}" +
            (code(anzeigeWaehrung)?.let { "&waehrung=$it" } ?: "") +
            (code(heim)?.let { "&heim=$it" } ?: "")
    }

    // Home currency of the chosen country (USA: USD); the foreign currency of the portfolio check and the currency shock
    // are measured against it.
    fun homeCurrency(): String = countryOf(aktuell).waehrung

    // The same zone, otherwise a country whose zones start like this (US zones except Toronto, Mexico and Sao Paulo),
    // otherwise the country of the system language, otherwise Germany.
    fun suggestionFor(zone: String = ZoneId.systemDefault().id, landDerSprache: String = java.util.Locale.getDefault().country): String {
        LAENDER.firstOrNull { it.zone == zone }?.let { return it.code }
        ZONEN[zone]?.let { return it }
        if (zone.startsWith("America/") && US_ZONEN.any { zone.startsWith(it) }) return "US"
        if (zone.startsWith("Australia/")) return "AU"
        if (zone.startsWith("Canada/")) return "CA"
        return LAENDER.firstOrNull { it.code == landDerSprache.uppercase() }?.code ?: DE.code
    }

    private val US_ZONEN = listOf(
        "America/New_York", "America/Chicago", "America/Denver", "America/Los_Angeles", "America/Phoenix", "America/Anchorage",
        "America/Detroit", "America/Indiana", "America/Kentucky", "America/Boise", "America/North_Dakota", "America/Juneau",
        "America/Adak", "America/Menominee", "America/Nome", "America/Sitka", "America/Yakutat", "America/Metlakatla",
    )

    private val ZONEN = mapOf(
        "Pacific/Honolulu" to "US", "US/Eastern" to "US", "US/Central" to "US", "US/Mountain" to "US", "US/Pacific" to "US",
        "America/Vancouver" to "CA", "America/Edmonton" to "CA", "America/Winnipeg" to "CA", "America/Halifax" to "CA",
        "America/St_Johns" to "CA", "America/Regina" to "CA", "America/Montreal" to "CA",
        "Europe/Busingen" to "DE", "Asia/Calcutta" to "IN", "Asia/Chongqing" to "CN", "Asia/Harbin" to "CN", "Asia/Urumqi" to "CN",
        "Asia/Macau" to "HK", "Europe/Belfast" to "GB", "Asia/Tel_Aviv" to "IL", "America/Monterrey" to "MX", "America/Cancun" to "MX",
        "America/Tijuana" to "MX", "America/Fortaleza" to "BR", "America/Recife" to "BR", "America/Manaus" to "BR",
    )
}
