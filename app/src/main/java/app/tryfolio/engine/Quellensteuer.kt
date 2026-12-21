package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.min

// Foreign withholding tax on dividends for investors resident in Germany. quellensteuer.json takes from the overview of the Federal
// Central Tax Office (Bundeszentralamt fuer Steuern, as of 1. January 2026), per country, the rate under national law (gesetzlich), the
// maximum rate creditable under the double tax treaty (dba) and the result up to which it is credited against the flat tax (anrechenbar).
// Reclaimable is the part of the statutory rate above the creditable one: you get it back from the source country,
// otherwise it stays unused. All amounts are an upper bound assuming that the full statutory rate was withheld.
object Quellensteuer {

    const val DATEI = "quellensteuer.json"

    @Serializable
    data class Land(
        val de: String = "",
        val en: String = "",
        val gesetzlich: Double = 0.0,
        val gesetzlichRoh: String = "",
        val dba: Double = 0.0,
        val anrechenbar: Double = 0.0,
        val anrechenbarRoh: String = "",
        val seite: Int = 0,
        // The BZSt names an exemption or refund in the source country that applies fully or partly
        val teilweise: Boolean = false,
        val hinweis: String = "",
        val hinweisEn: String = "",
        // Source of the note (document, page, column) and address
        val hinweisQuelle: String = "",
        val hinweisAdresse: String = "",
        // With a certificate of residence (USA: form W-8BEN) the country withholds only the treaty rate; source for this
        val w8ben: Boolean = false,
        val w8benQuelle: String = "",
        val w8benAdresse: String = "",
    ) {
        // Rate withheld by the paying party: with the form (only where it exists) the treaty rate, otherwise the statutory one
        fun withheldRate(mitFormular: Boolean): Double = if (w8ben && mitFormular) min(gesetzlich, dba) else gesetzlich
        fun reclaimableRate(mitFormular: Boolean): Double = max(0.0, withheldRate(mitFormular) - anrechenbar)
        fun creditedRate(mitFormular: Boolean): Double = min(withheldRate(mitFormular), anrechenbar)
        // Part of the statutory rate in percentage points that the source country returns or that is not credited
        val rueckforderbar: Double get() = reclaimableRate(false)
        // Rate credited against German tax when the full statutory rate was withheld
        val angerechnet: Double get() = creditedRate(false)
        fun name(deutsch: Boolean): String = (if (deutsch) de else en).ifBlank { de }
        fun noteFor(deutsch: Boolean): String = if (deutsch) hinweis else hinweisEn.ifBlank { hinweis }
    }

    @Serializable
    data class Quelle(
        val titel: String = "", val adresse: String = "", val bmf: String = "", val lizenz: String = "", val spalten: String = "",
    )

    @Serializable
    data class Datei(val v: Int = 1, val stand: String = "", val quelle: Quelle = Quelle(), val laender: Map<String, Land> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    private fun validated(l: Land): Boolean = listOf(l.gesetzlich, l.dba, l.anrechenbar).all { it.isFinite() && it in 0.0..100.0 }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d -> d.laender.isNotEmpty() && d.laender.all { (c, l) -> c.length == 2 && validated(l) } }

    @Volatile private var datei: Datei? = null
    private val geladen: Datei by lazy {
        runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() ?: Datei()
    }
    val daten: Datei get() = datei ?: geladen

    // For tests only: set the file (null: the bundled one)
    internal fun setTo(d: Datei?) { datei = d }

    fun countryOf(code: String, d: Datei = daten): Land? = d.laender[code.uppercase()]

    // Calculation for an expected dividend (gross, euros) of one country
    data class Rechnung(
        val code: String,
        val land: Land?,
        val brutto: Double,
        // Amount withheld at the full statutory rate
        val einbehalten: Double,
        // Of this, credited against the flat withholding tax
        val angerechnet: Double,
        // Of this, to be reclaimed from the source country
        val rueckforderbar: Double,
    )

    // mitFormular: the person has submitted the certificate of residence (USA: W-8BEN); then the treaty rate applies there
    fun calculateIt(code: String, brutto: Double, d: Datei = daten, mitFormular: Boolean = false): Rechnung {
        val l = countryOf(code, d)
        val b = max(0.0, brutto)
        if (l == null) return Rechnung(code, null, b, 0.0, 0.0, 0.0)
        return Rechnung(code, l, b, b * l.withheldRate(mitFormular) / 100.0, b * l.creditedRate(mitFormular) / 100.0, b * l.reclaimableRate(mitFormular) / 100.0)
    }

    // Country of a security: country of domicile from the catalog, otherwise the first two characters of the ISIN (no entry for Germany).
    fun sourceCountry(katalogLand: String, isin: String): String {
        val k = katalogLand.trim().uppercase()
        if (k.length == 2) return k
        val i = isin.trim().uppercase()
        return if (i.length >= 2 && i[0].isLetter() && i[1].isLetter()) i.take(2) else ""
    }
}
