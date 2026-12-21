package java.util

import platform.Foundation.ISOCountryCodes
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.localeIdentifier
import platform.Foundation.localizedStringForCountryCode
import platform.Foundation.localizedStringForLanguageCode
import platform.Foundation.preferredLanguages

/**
 * Substitute for java.util.Locale: language, country, variant, default language of the device and country names
 * via NSLocale.
 */
class Locale(language: String, country: String = "", variant: String = "") {

    val language: String = language.lowercase()
    val country: String = country.uppercase()
    val variant: String = variant

    /** How Kotlin sees the Java getter getDisplayCountry(). */
    val displayCountry: String get() = getDisplayCountry(getDefault())
    val displayLanguage: String get() = getDisplayLanguage(getDefault())
    val displayName: String get() = getDisplayName(getDefault())

    fun getDisplayCountry(): String = getDisplayCountry(getDefault())

    /** Name of the country in the language of [inLocale]; without a name the code itself, without a country "". */
    fun getDisplayCountry(inLocale: Locale): String =
        if (country.isEmpty()) "" else jsDisplayName(country, "region", inLocale.languageTagKey())

    fun getDisplayLanguage(): String = getDisplayLanguage(getDefault())

    fun getDisplayLanguage(inLocale: Locale): String =
        if (language.isEmpty()) "" else jsDisplayName(language, "language", inLocale.languageTagKey())

    fun getDisplayName(): String = getDisplayName(getDefault())

    fun getDisplayName(inLocale: Locale): String {
        val sprache = getDisplayLanguage(inLocale)
        val land = getDisplayCountry(inLocale)
        return when {
            sprache.isEmpty() -> land
            land.isEmpty() -> sprache
            else -> "$sprache ($land)"
        }
    }

    /** How Kotlin sees the Java getter getISO3Country(); without a country "", unknown country throws as in Java. */
    val isO3Country: String get() = getISO3Country()

    fun getISO3Country(): String {
        if (country.isEmpty()) return ""
        return iso3Laender[country] ?: throw MissingResourceException("Couldn't find 3-letter country code for $country", "FormatData_", "ShortCountry")
    }

    fun toLanguageTag(): String {
        val teile = mutableListOf(language.ifEmpty { "und" })
        if (country.isNotEmpty()) teile += country
        if (variant.isNotEmpty()) teile += variant
        return teile.joinToString("-")
    }

    /** Identifier for NSLocale: empty language (ROOT) counts as English. */
    internal fun languageTagKey(): String = if (language.isEmpty()) "en" else toLanguageTag()

    override fun toString(): String {
        val sb = StringBuilder(language)
        if (country.isNotEmpty() || variant.isNotEmpty()) sb.append('_').append(country)
        if (variant.isNotEmpty()) sb.append('_').append(variant)
        return sb.toString()
    }

    override fun equals(other: Any?): Boolean =
        other is Locale && other.language == language && other.country == country && other.variant == variant

    override fun hashCode(): Int = (language.hashCode() * 31 + country.hashCode()) * 31 + variant.hashCode()

    enum class Category { DISPLAY, FORMAT }

    companion object {
        val ENGLISH = Locale("en")
        val FRENCH = Locale("fr")
        val GERMAN = Locale("de")
        val ITALIAN = Locale("it")
        val JAPANESE = Locale("ja")
        val KOREAN = Locale("ko")
        val CHINESE = Locale("zh")
        val SIMPLIFIED_CHINESE = Locale("zh", "CN")
        val TRADITIONAL_CHINESE = Locale("zh", "TW")
        val FRANCE = Locale("fr", "FR")
        val GERMANY = Locale("de", "DE")
        val ITALY = Locale("it", "IT")
        val JAPAN = Locale("ja", "JP")
        val KOREA = Locale("ko", "KR")
        val CHINA = SIMPLIFIED_CHINESE
        val PRC = SIMPLIFIED_CHINESE
        val TAIWAN = TRADITIONAL_CHINESE
        val UK = Locale("en", "GB")
        val US = Locale("en", "US")
        val CANADA = Locale("en", "CA")
        val CANADA_FRENCH = Locale("fr", "CA")
        val ROOT = Locale("", "")

        private var standard: Locale? = null

        /** Preferred language of the device, otherwise the device's region. */
        fun getDefault(): Locale = standard ?: forLanguageTag(jsDefaultLanguage()).also { standard = it }

        fun getDefault(category: Category): Locale = getDefault()

        fun setDefault(newLocale: Locale) { standard = newLocale }

        fun setDefault(category: Category, newLocale: Locale) { standard = newLocale }

        /** "de-DE" -> de_DE; script and extension parts are dropped. */
        fun forLanguageTag(languageTag: String): Locale {
            val teile = languageTag.replace('_', '-').split('-').filter { it.isNotEmpty() }
            if (teile.isEmpty()) return ROOT
            val sprache = teile[0].takeIf { it.length in 2..8 && it.all { c -> c.isLetter() } && !it.equals("und", true) } ?: ""
            var land = ""
            var variante = ""
            for (t in teile.drop(1)) {
                if (t.length == 1) break  // Extension (-u-, -x-)
                when {
                    land.isEmpty() && t.length == 4 && t.all { it.isLetter() } -> {}  // Script
                    land.isEmpty() && ((t.length == 2 && t.all { it.isLetter() }) || (t.length == 3 && t.all { it.isDigit() })) -> land = t
                    variante.isEmpty() && t.length >= 4 -> variante = t
                }
            }
            return Locale(sprache, land, variante)
        }

        fun getAvailableLocales(): Array<Locale> = arrayOf(ROOT, ENGLISH, US, UK, GERMAN, GERMANY, FRENCH, FRANCE, ITALIAN, ITALY)

        fun getISOCountries(): Array<String> = jsCountryCodes().split(',').filter { it.length == 2 }.toTypedArray()
    }
}

private fun jsDefaultLanguage(): String =
    (platform.Foundation.NSLocale.preferredLanguages.firstOrNull() as? String ?: platform.Foundation.NSLocale.currentLocale.localeIdentifier).replace('_', '-')

private fun jsDisplayName(code: String, art: String, sprache: String): String {
    val l = platform.Foundation.NSLocale(localeIdentifier = sprache)
    val n = if (art == "region") l.localizedStringForCountryCode(code) else l.localizedStringForLanguageCode(code)
    return n ?: code
}

private fun jsCountryCodes(): String = platform.Foundation.NSLocale.ISOCountryCodes.joinToString(",")

/** ISO 3166 codes: two-letter country to three letters, like the table in java.util.Locale. */
private val iso3Laender: Map<String, String> by lazy {
    val t = "AD AND AE ARE AF AFG AG ATG AI AIA AL ALB AM ARM AO AGO AQ ATA AR ARG AS ASM AT AUT AU AUS AW ABW AX ALA AZ AZE BA BIH BB BRB BD BGD BE BEL BF BFA BG BGR BH BHR BI BDI BJ BEN BL BLM BM BMU BN BRN BO BOL BQ BES BR BRA BS BHS BT BTN BV BVT BW BWA BY BLR BZ BLZ CA CAN CC CCK CD COD CF CAF CG COG CH CHE CI CIV CK COK CL CHL CM CMR CN CHN CO COL CR CRI CU CUB CV CPV CW CUW CX CXR CY CYP CZ CZE DE DEU DJ DJI DK DNK DM DMA DO DOM DZ DZA EC ECU EE EST EG EGY EH ESH ER ERI ES ESP ET ETH FI FIN FJ FJI FK FLK FM FSM FO FRO FR FRA GA GAB GB GBR GD GRD GE GEO GF GUF GG GGY GH GHA GI GIB GL GRL GM GMB GN GIN GP GLP GQ GNQ GR GRC GS SGS GT GTM GU GUM GW GNB GY GUY HK HKG HM HMD HN HND HR HRV HT HTI HU HUN ID IDN IE IRL IL ISR IM IMN IN IND IO IOT IQ IRQ IR IRN IS ISL IT ITA JE JEY JM JAM JO JOR JP JPN KE KEN KG KGZ KH KHM KI KIR KM COM KN KNA KP PRK KR KOR KW KWT KY CYM KZ KAZ LA LAO LB LBN LC LCA LI LIE LK LKA LR LBR LS LSO LT LTU LU LUX LV LVA LY LBY MA MAR MC MCO MD MDA ME MNE MF MAF MG MDG MH MHL MK MKD ML MLI MM MMR MN MNG MO MAC MP MNP MQ MTQ MR MRT MS MSR MT MLT MU MUS MV MDV MW MWI MX MEX MY MYS MZ MOZ NA NAM NC NCL NE NER NF NFK NG NGA NI NIC NL NLD NO NOR NP NPL NR NRU NU NIU NZ NZL OM OMN PA PAN PE PER PF PYF PG PNG PH PHL PK PAK PL POL PM SPM PN PCN PR PRI PS PSE PT PRT PW PLW PY PRY QA QAT RE REU RO ROU RS SRB RU RUS RW RWA SA SAU SB SLB SC SYC SD SDN SE SWE SG SGP SH SHN SI SVN SJ SJM SK SVK SL SLE SM SMR SN SEN SO SOM SR SUR SS SSD ST STP SV SLV SX SXM SY SYR SZ SWZ TC TCA TD TCD TF ATF TG TGO TH THA TJ TJK TK TKL TL TLS TM TKM TN TUN TO TON TR TUR TT TTO TV TUV TW TWN TZ TZA UA UKR UG UGA UM UMI US USA UY URY UZ UZB VA VAT VC VCT VE VEN VG VGB VI VIR VN VNM VU VUT WF WLF WS WSM YE YEM YT MYT ZA ZAF ZM ZMB ZW ZWE".split(' ')
    HashMap<String, String>().also { for (i in t.indices step 2) it[t[i]] = t[i + 1] }
}

/** Substitute for java.util.MissingResourceException. */
open class MissingResourceException(s: String?, private val className: String, private val key: String) : RuntimeException(s) {
    fun getClassName(): String = className
    fun getKey(): String = key
}
