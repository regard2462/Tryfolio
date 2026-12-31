package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.LocalDate
import java.time.YearMonth

// [Globe economy] Market in the country sheet: key interest rate (BIS), yield of the ten-year government bond (ECB, FRED),
// currency and country ETF (Yahoo). Everything read and calculated without network is here.
object LaenderMarkt {
    // Euro area (as of 2026). The BIS carries the key rate under XM, the ECB interest series of the individual states end before the euro.
    val EURO = setOf("AT", "BE", "BG", "HR", "CY", "EE", "FI", "FR", "DE", "GR", "IE", "IT", "LV", "LT", "LU", "MT", "NL", "PT", "SK", "SI", "ES")
    const val EURORAUM = "XM"

    // Key rate older than this many days: add the date
    const val ZINS_ALT_TAGE = 60L

    // ---- Key interest rate (BIS WS_CBPOL, CSV: FREQ,REF_AREA,TIME_PERIOD,OBS_VALUE)
    const val BIS_ADRESSE = "https://stats.bis.org/api/v2/data/dataflow/BIS/WS_CBPOL/1.0/D?lastNObservations=1&detail=dataonly&format=csv"

    data class Zins(val datum: LocalDate, val wert: Double)

    fun parseRates(csv: String): Map<String, Zins> {
        val aus = HashMap<String, Zins>()
        for (z in csvRecords(csv)) {
            val land = z["REF_AREA"] ?: continue
            val tp = z["TIME_PERIOD"] ?: continue
            val datum = runCatching { LocalDate.parse(tp) }.getOrNull() ?: continue
            val wert = z["OBS_VALUE"]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            val alt = aus[land]
            if (alt == null || alt.datum < datum) aus[land] = Zins(datum, wert)
        }
        return aus
    }

    // Key rate of a country (alpha-2 code); euro countries take the value of the euro area.
    fun interestRateFor(a2: String, alle: Map<String, Zins>): Zins? = alle[if (a2 in EURO) EURORAUM else a2]

    // ---- Yield of ten-year government bonds
    data class Rendite(val monat: YearMonth?, val wert: Double)

    // ECB, data set IRS, one value per euro country and month; REF_AREA is alpha-2.
    const val EZB_ADRESSE = "https://data-api.ecb.europa.eu/service/data/IRS/M..L.L40.CI.0000.EUR.N.Z?lastNObservations=1&detail=dataonly&format=csvdata"

    fun parseEcbIndex(csv: String): Map<String, Rendite> {
        val aus = HashMap<String, Rendite>()
        for (z in csvRecords(csv)) {
            val land = z["REF_AREA"] ?: continue
            val tp = z["TIME_PERIOD"] ?: continue
            val monat = runCatching { YearMonth.parse(tp) }.getOrNull() ?: continue
            val wert = z["OBS_VALUE"]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            val alt = aus[land]
            if (alt == null || (alt.monat != null && alt.monat < monat)) aus[land] = Rendite(monat, wert)
        }
        return aus
    }

    // Reduces the ECB response to the three columns needed for storage.
    fun shortenEcbCsv(csv: String): String? {
        val l = parseEcbIndex(csv)
        if (l.isEmpty()) return null
        return "REF_AREA,TIME_PERIOD,OBS_VALUE\n" + l.entries.joinToString("\n") { "${it.key},${it.value.monat},${it.value.wert}" }
    }

    // Countries outside the euro area for which FRED carries the OECD series IRLTLT01<A2>M156N (checked as of 06.11.2026).
    // Series with an old end (Iceland, Russia) or without a series (Turkey, Brazil, India, China ...) are missing.
    val FRED_LAENDER = setOf("AU", "CA", "CH", "CL", "CZ", "DK", "GB", "HU", "IL", "JP", "KR", "MX", "NO", "NZ", "PL", "SE", "ZA")

    fun fredUrl(a2: String, ab: LocalDate): String =
        "https://fred.stlouisfed.org/graph/fredgraph.csv?id=IRLTLT01${a2}M156N&cosd=$ab"

    // CSV: header "observation_date,<Reihe>" (older files "DATE"), then "2026-09-01,5.2421"; missing values appear as ".".
    // The most recent value with month; null without a value.
    fun parseFredSeries(csv: String): Rendite? {
        var best: Rendite? = null
        for (zeile in csv.lineSequence().drop(1)) {
            val t = zeile.trim().split(',')
            if (t.size < 2) continue
            val monat = runCatching { YearMonth.from(LocalDate.parse(t[0].trim())) }.getOrNull() ?: continue
            val wert = t[1].trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            if (best == null || best.monat!! <= monat) best = Rendite(monat, wert)
        }
        return best
    }

    fun shortenFredCsv(csv: String): String? = parseFredSeries(csv)?.let { "observation_date,wert\n${it.monat}-01,${it.wert}" }

    // [0.90] Japan: the Ministry of Finance publishes government bond yields per trading day (current month, small file). Second source for the yen,
    // more precise and more current than the monthly OECD series at FRED.
    const val MOF_ADRESSE = "https://www.mof.go.jp/english/policy/jgbs/reference/interest_rate/jgbcme.csv"

    // Latest ten-year yield in percent from the Ministry of Finance CSV: header "Date,1Y,...,10Y,...", then "2026/12/1,1.678,...". null without a row with a value.
    // Manual calculation: header with 10Y at position 10, last row "2026/12/1,1.678,1.81,1.871,2.012,2.117,2.2,2.311,2.446,2.581,2.724,...": 2.724.
    fun parseMofCsv(csv: String): Rendite? {
        var spalte = -1
        var best: Rendite? = null
        for (zeile in csv.lineSequence()) {
            val t = zeile.trim().split(',')
            if (t.size < 2) continue
            if (t[0].trim() == "Date") { spalte = t.indexOfFirst { it.trim() == "10Y" }; continue }
            if (spalte < 0 || spalte >= t.size) continue
            val d = t[0].trim().split('/')
            if (d.size != 3) continue
            val monat = runCatching { YearMonth.of(d[0].toInt(), d[1].toInt()) }.getOrNull() ?: continue
            val wert = t[spalte].trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            best = Rendite(monat, wert)
        }
        return best
    }

    fun shortenMofCsv(csv: String): String? = parseMofCsv(csv)?.let { "Date,10Y\n${it.monat!!.year}/${it.monat!!.monthValue}/1,${it.wert}" }

    // Age from which a FRED series is considered no longer maintained: months
    const val FRED_MAX_MONATE = 8L

    // ---- Currency (Yahoo EUR<Code>=X: units of the currency per euro)
    fun indexPriceSymbol(code: String) = "EUR$code=X"

    // Comparison currency of the currency figures in the country sheet (tile and market section): the user's home
    // currency, as in the section "Wert der Waehrung". null if the country uses the home currency itself or no
    // currency is known: then only the name of the currency is shown.
    fun comparisonCode(landCode: String?, heimatCode: String?): String? {
        val heimat = heimatCode ?: "EUR"
        return if (landCode == null || landCode == heimat) null else heimat
    }

    // [0.90] A price series with outliers is no basis for rate and annual change (Sudan: Yahoo carries EUR/SDG with a
    // low of 63 with a mean around 650, the header showed -0.3 % instead of a loss of over 30 %). All closes must
    // lie within five times and a fifth of the median; real devaluations of a year stay below that.
    fun isPlausible(kerzen: List<Candle>?): Boolean {
        val c = kerzen?.map { it.close }?.filter { it > 0 }.orEmpty()
        if (c.size < 20) return true
        val m = c.sorted()[c.size / 2]
        return c.all { it <= m * 5.0 && it >= m / 5.0 }
    }

    // Rate of the local currency in units per unit of the comparison currency, per common day from the euro rates
    // of both currencies (units per euro). null for a series means: this currency is the euro.
    fun crossRate(landJeEuro: List<Candle>?, gegenJeEuro: List<Candle>?): List<Pair<Long, Double>> {
        val tag = 86_400_000L
        if (gegenJeEuro == null) return landJeEuro.orEmpty().filter { it.close > 0 }.map { it.t to it.close }
        if (landJeEuro == null) return gegenJeEuro.filter { it.close > 0 }.map { it.t to 1.0 / it.close }
        val gegen = gegenJeEuro.filter { it.close > 0 }.associate { Math.floorDiv(it.t, tag) to it.close }
        return landJeEuro.filter { it.close > 0 }.mapNotNull { k -> gegen[Math.floorDiv(k.t, tag)]?.let { k.t to k.close / it } }
    }

    // Change of the local currency over a series from kreuzkurs in percent: positive if it has gained (the rate
    // in units per comparison currency has thus fallen). null if the series is too short.
    fun crossRateChange(reihe: List<Pair<Long, Double>>, mindestTage: Int = 300): Double? {
        val erste = reihe.firstOrNull() ?: return null
        val letzte = reihe.last()
        if (erste.second <= 0 || letzte.second <= 0 || letzte.first - erste.first < mindestTage * 86_400_000L) return null
        return (erste.second / letzte.second - 1) * 100
    }

    // Change of the local currency against the euro over the series in percent: positive if the currency has gained
    // against the euro (the rate in units per euro has thus fallen). null if the series is too short.
    fun currencyChange(kerzen: List<Candle>, mindestTage: Int = 300): Double? {
        val erste = kerzen.firstOrNull() ?: return null
        val letzte = kerzen.last()
        if (erste.close <= 0 || letzte.close <= 0 || letzte.t - erste.t < mindestTage * 86_400_000L) return null
        return (erste.close / letzte.close - 1) * 100
    }

    // Price change of a security over the series in percent
    fun priceChange(kerzen: List<Candle>, mindestTage: Int = 300): Double? {
        val erste = kerzen.firstOrNull() ?: return null
        val letzte = kerzen.last()
        if (erste.close <= 0 || letzte.close <= 0 || letzte.t - erste.t < mindestTage * 86_400_000L) return null
        return (letzte.close / erste.close - 1) * 100
    }

    // Local currency per country (alpha-2): ISO 4217 code. EUR means: euro, no rate.
    val WAEHRUNG: Map<String, String> = mapOf(
        "AF" to "AFN", "AL" to "ALL", "DZ" to "DZD", "AO" to "AOA", "AR" to "ARS", "AM" to "AMD", "AU" to "AUD", "AZ" to "AZN",
        "BS" to "BSD", "BH" to "BHD", "BD" to "BDT", "BB" to "BBD", "BY" to "BYN", "BZ" to "BZD", "BM" to "BMD", "BT" to "BTN",
        "BO" to "BOB", "BA" to "BAM", "BW" to "BWP", "BR" to "BRL", "BN" to "BND", "BI" to "BIF", "KH" to "KHR", "CM" to "XAF",
        "CA" to "CAD", "CV" to "CVE", "KY" to "KYD", "TD" to "XAF", "CL" to "CLP", "CN" to "CNY", "CO" to "COP", "KM" to "KMF",
        "CG" to "XAF", "CD" to "CDF", "CR" to "CRC", "CI" to "XOF", "CU" to "CUP", "CZ" to "CZK", "DK" to "DKK", "DJ" to "DJF",
        "DO" to "DOP", "EC" to "USD", "EG" to "EGP", "SV" to "USD", "GQ" to "XAF", "ER" to "ERN", "ET" to "ETB", "FJ" to "FJD",
        "GA" to "XAF", "GM" to "GMD", "GE" to "GEL", "GH" to "GHS", "GT" to "GTQ", "GN" to "GNF", "GW" to "XOF", "GY" to "GYD",
        "HT" to "HTG", "HN" to "HNL", "HK" to "HKD", "HU" to "HUF", "IS" to "ISK", "IN" to "INR", "ID" to "IDR", "IR" to "IRR",
        "IQ" to "IQD", "IL" to "ILS", "JM" to "JMD", "JP" to "JPY", "JO" to "JOD", "KZ" to "KZT", "KE" to "KES", "KW" to "KWD",
        "KG" to "KGS", "LA" to "LAK", "LB" to "LBP", "LS" to "LSL", "LR" to "LRD", "LY" to "LYD", "MO" to "MOP", "MG" to "MGA",
        "MW" to "MWK", "MY" to "MYR", "MV" to "MVR", "ML" to "XOF", "MR" to "MRU", "MU" to "MUR", "MX" to "MXN", "MD" to "MDL",
        "MN" to "MNT", "MA" to "MAD", "MZ" to "MZN", "MM" to "MMK", "NA" to "NAD", "NP" to "NPR", "NZ" to "NZD", "NI" to "NIO",
        "NE" to "XOF", "NG" to "NGN", "NO" to "NOK", "OM" to "OMR", "PK" to "PKR", "PA" to "USD", "PG" to "PGK", "PY" to "PYG",
        "PE" to "PEN", "PH" to "PHP", "PL" to "PLN", "QA" to "QAR", "RO" to "RON", "RU" to "RUB", "RW" to "RWF", "WS" to "WST",
        "ST" to "STN", "SA" to "SAR", "SN" to "XOF", "RS" to "RSD", "SC" to "SCR", "SL" to "SLE", "SG" to "SGD", "SB" to "SBD",
        "SO" to "SOS", "ZA" to "ZAR", "KR" to "KRW", "SS" to "SSP", "LK" to "LKR", "SD" to "SDG", "SR" to "SRD", "SZ" to "SZL",
        "SE" to "SEK", "CH" to "CHF", "SY" to "SYP", "TW" to "TWD", "TJ" to "TJS", "TZ" to "TZS", "TH" to "THB", "TG" to "XOF",
        "TO" to "TOP", "TT" to "TTD", "TN" to "TND", "TR" to "TRY", "TM" to "TMT", "UG" to "UGX", "UA" to "UAH", "AE" to "AED",
        "GB" to "GBP", "US" to "USD", "UY" to "UYU", "UZ" to "UZS", "VU" to "VUV", "VE" to "VES", "VN" to "VND", "YE" to "YER",
        "ZM" to "ZMW", "ZW" to "ZWG", "BJ" to "XOF", "BF" to "XOF", "CF" to "XAF", "MK" to "MKD", "KP" to "KPW",
        "GI" to "GIP", "GG" to "GBP", "JE" to "GBP", "IM" to "GBP", "FO" to "DKK", "GL" to "DKK",
        "PR" to "USD", "GU" to "USD", "AS" to "USD", "VI" to "USD", "MP" to "USD", "TC" to "USD", "VG" to "USD", "PW" to "USD",
        "MH" to "USD", "FM" to "USD", "TL" to "USD", "NC" to "XPF", "PF" to "XPF", "WF" to "XPF", "AW" to "AWG", "CW" to "ANG",
        "SX" to "ANG", "AI" to "XCD", "AG" to "XCD", "DM" to "XCD", "GD" to "XCD", "KN" to "XCD", "LC" to "XCD", "VC" to "XCD",
        "MS" to "XCD", "CK" to "NZD", "NU" to "NZD", "PN" to "NZD", "TV" to "AUD", "KI" to "AUD", "NR" to "AUD", "NF" to "AUD",
        "PS" to "ILS", "LI" to "CHF", "UM" to "USD", "HM" to "AUD", "EH" to "MAD", "SH" to "SHP", "FK" to "FKP", "BG" to "EUR", "HR" to "EUR", "ME" to "EUR", "XK" to "EUR", "AD" to "EUR", "MC" to "EUR",
        "SM" to "EUR", "VA" to "EUR", "AX" to "EUR", "BL" to "EUR", "MF" to "EUR", "PM" to "EUR",
    ) + EURO.associateWith { "EUR" }

    fun currencyCodeFor(a2: String): String? = WAEHRUNG[a2]

    // ---- Country ETF (Yahoo, listed in US dollars)
    data class Etf(val symbol: String, val name: String)

    val ETF: Map<String, List<Etf>> = mapOf(
        "DE" to listOf(Etf("EWG", "iShares MSCI Germany")), "JP" to listOf(Etf("EWJ", "iShares MSCI Japan")),
        "IN" to listOf(Etf("INDA", "iShares MSCI India")), "GB" to listOf(Etf("EWU", "iShares MSCI United Kingdom")),
        "FR" to listOf(Etf("EWQ", "iShares MSCI France")), "IT" to listOf(Etf("EWI", "iShares MSCI Italy")),
        "ES" to listOf(Etf("EWP", "iShares MSCI Spain")), "CH" to listOf(Etf("EWL", "iShares MSCI Switzerland")),
        "NL" to listOf(Etf("EWN", "iShares MSCI Netherlands")), "SE" to listOf(Etf("EWD", "iShares MSCI Sweden")),
        "DK" to listOf(Etf("EDEN", "iShares MSCI Denmark")), "NO" to listOf(Etf("ENOR", "iShares MSCI Norway")),
        "FI" to listOf(Etf("EFNL", "iShares MSCI Finland")), "IE" to listOf(Etf("EIRL", "iShares MSCI Ireland")),
        "BE" to listOf(Etf("EWK", "iShares MSCI Belgium")), "AT" to listOf(Etf("EWO", "iShares MSCI Austria")),
        "PL" to listOf(Etf("EPOL", "iShares MSCI Poland")), "TR" to listOf(Etf("TUR", "iShares MSCI Turkey")),
        "GR" to listOf(Etf("GREK", "Global X MSCI Greece")), "CA" to listOf(Etf("EWC", "iShares MSCI Canada")),
        "AU" to listOf(Etf("EWA", "iShares MSCI Australia")), "NZ" to listOf(Etf("ENZL", "iShares MSCI New Zealand")),
        "BR" to listOf(Etf("EWZ", "iShares MSCI Brazil")), "MX" to listOf(Etf("EWW", "iShares MSCI Mexico")),
        "CL" to listOf(Etf("ECH", "iShares MSCI Chile")), "AR" to listOf(Etf("ARGT", "Global X MSCI Argentina")),
        "PE" to listOf(Etf("EPU", "iShares MSCI Peru and Global Exposure")),
        "CN" to listOf(Etf("MCHI", "iShares MSCI China"), Etf("FXI", "iShares China Large-Cap")),
        "HK" to listOf(Etf("EWH", "iShares MSCI Hong Kong")), "TW" to listOf(Etf("EWT", "iShares MSCI Taiwan")),
        "KR" to listOf(Etf("EWY", "iShares MSCI South Korea")), "SG" to listOf(Etf("EWS", "iShares MSCI Singapore")),
        "MY" to listOf(Etf("EWM", "iShares MSCI Malaysia")), "TH" to listOf(Etf("THD", "iShares MSCI Thailand")),
        "ID" to listOf(Etf("EIDO", "iShares MSCI Indonesia")), "PH" to listOf(Etf("EPHE", "iShares MSCI Philippines")),
        "VN" to listOf(Etf("VNM", "VanEck Vietnam")), "ZA" to listOf(Etf("EZA", "iShares MSCI South Africa")),
        "SA" to listOf(Etf("KSA", "iShares MSCI Saudi Arabia")), "AE" to listOf(Etf("UAE", "iShares MSCI UAE")),
        "QA" to listOf(Etf("QAT", "iShares MSCI Qatar")), "IL" to listOf(Etf("EIS", "iShares MSCI Israel")),
        "US" to listOf(Etf("SPY", "SPDR S&P 500")),
    )

    // ---- World Bank: which year is the usual one?
    // The most recent year for which at least a seventh of the countries of the series have a value.
    fun usualYear(r: Weltbank.Reihe): Int? {
        if (r.werte.isEmpty()) return null
        val je = r.werte.values.groupingBy { it.jahr }.eachCount()
        val schwelle = maxOf(1, r.werte.size / 7)
        return je.filterValues { it >= schwelle }.keys.maxOrNull() ?: je.keys.maxOrNull()
    }

    // Add the year to the value: unless it is the usual year of the series and at most two years old.
    fun shouldShowYear(w: Weltbank.Wert, ueblich: Int?, aktuell: Int): Boolean = !(w.jahr == ueblich && w.jahr >= aktuell - 2)

    // ---- Result for a country
    data class EtfStand(val etf: Etf, val tag: Double?, val jahr: Double?)

    // gegen: code of the comparison currency (the user's home currency); kurs: units of the local currency per unit
    // of it; kursJahr: change of the local currency against it in percent
    data class Markt(
        val zins: Zins? = null,
        val rendite: Pair<Kennzahl, Rendite>? = null,
        val kurs: Double? = null,
        val kursJahr: Double? = null,
        val etfs: List<EtfStand> = emptyList(),
        val gegen: String = "EUR",
    )

    data class Struktur(val werte: Map<Kennzahl, Weltbank.Wert>, val ueblich: Map<Kennzahl, Int?>)

    // ---- Metrics with info text (texts in Strings: globusEconomyLabel, globusEconomyInfo)
    enum class Kennzahl(val weltbank: String? = null) {
        WACHSTUM, INFLATION, ARBEITSLOS, SCHULDEN, LEISTUNG, HAUSHALT, BIP_KOPF, BIP_KOPF_KKP, WELT_ANTEIL, BEVOELKERUNG,
        AGRAR("NV.AGR.TOTL.ZS"), INDUSTRIE("NV.IND.TOTL.ZS"), VERARBEITUNG("NV.IND.MANF.ZS"), DIENSTE("NV.SRV.TOTL.ZS"),
        EXPORTE("NE.EXP.GNFS.ZS"), TREIBSTOFF("TX.VAL.FUEL.ZS.UN"), ROHSTOFF("NY.GDP.TOTL.RT.ZS"), HIGHTECH("TX.VAL.TECH.MF.ZS"),
        DIREKTINVEST("BX.KLT.DINV.WD.GD.ZS"), BOERSENWERT("CM.MKT.LCAP.GD.ZS"), FIRMEN("CM.MKT.LDOM.NO"), GINI("SI.POV.GINI"),
        LEITZINS, KREDITZINS("FR.INR.LEND"), REALZINS("FR.INR.RINR"), RENDITE_EZB, RENDITE_USA, RENDITE_FRED, WAEHRUNG, WAEHRUNG_JAHR, WAEHRUNG_EURO,
    }

    // World Bank series on interest rates: worldwide substitute where the BIS carries no key rate
    val ZINS_WELTBANK = listOf(Kennzahl.KREDITZINS, Kennzahl.REALZINS)
    val STRUKTUR = Kennzahl.entries.filter { it.weltbank != null && it !in ZINS_WELTBANK }

    // Rows of a CSV file with header as column -> value
    private fun csvRecords(csv: String): Sequence<Map<String, String>> {
        val zeilen = csv.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.iterator()
        if (!zeilen.hasNext()) return emptySequence()
        val kopf = zeilen.next().split(',').map { it.trim().trim('"') }
        return zeilen.asSequence().map { z ->
            val t = z.split(',')
            kopf.indices.filter { it < t.size }.associate { kopf[it] to t[it].trim().trim('"') }
        }
    }
}
