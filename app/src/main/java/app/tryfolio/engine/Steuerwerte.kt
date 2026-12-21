package app.tryfolio.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.floor

// Tax values per year (steuerwerte.json, can be delivered later via the data bundle): flat withholding tax, solidarity surcharge,
// saver's allowance, base interest rate and, for the finance knowledge section, the income tax tariff with basic allowance and the
// solidarity surcharge exemption limits. The finance knowledge web app reads the same file (finanzwissen/data/steuerwerte.json).
// Every field of a year is optional: if it is missing, the value of the latest earlier year that has the field applies (if there is
// none before, that of the oldest year with the field), and the field counts as estimated for this year.
// Versions from 0.73 read the file with ignoreUnknownKeys and default values; therefore all years still carry abgeltung,
// soli, pauschbetrag and pauschbetragPaar.
object Steuerwerte {

    // A zone of the tariff according to § 32a EStG for taxable income up to bis (inclusive; missing in the last zone).
    // Tax = (a * y + b) * y + c + satz * x - abzug with y = (x - ab) / 10,000, rounded down to whole euros.
    @Serializable
    data class Zone(
        val bis: Double? = null,
        val ab: Double = 0.0,
        val a: Double = 0.0,
        val b: Double = 0.0,
        val c: Double = 0.0,
        val satz: Double = 0.0,
        val abzug: Double = 0.0,
    )

    @Serializable
    data class Jahr(
        @SerialName("abgeltung") val abgeltungFeld: Double? = null,
        @SerialName("soli") val soliFeld: Double? = null,
        @SerialName("pauschbetrag") val pauschbetragFeld: Double? = null,
        @SerialName("pauschbetragPaar") val pauschbetragPaarFeld: Double? = null,
        // Base interest rate according to § 18 InvStG in percent; null as long as it is not set (never 0 as a substitute)
        val basiszins: Double? = null,
        val grundfreibetrag: Double? = null,
        val tarif: List<Zone>? = null,
        // Exemption limits of the solidarity surcharge on income tax (individual and joint assessment)
        val soliFreigrenze: Double? = null,
        val soliFreigrenzePaar: Double? = null,
    ) {
        val abgeltung: Double get() = abgeltungFeld ?: 25.0
        val soli: Double get() = soliFeld ?: 5.5
        val pauschbetrag: Double get() = pauschbetragFeld ?: 1_000.0
        val pauschbetragPaar: Double get() = pauschbetragPaarFeld ?: 2_000.0

        // Rate including solidarity surcharge, as a fraction (0,26375)
        val satz: Double get() = abgeltung / 100.0 * (1 + soli / 100.0)
    }

    @Serializable
    data class Datei(val v: Int = 1, val stand: String = "", val jahre: Map<String, Jahr> = emptyMap())

    private fun basisOf(basiszins: Double) = Jahr(abgeltungFeld = 25.0, soliFeld = 5.5, pauschbetragFeld = 1_000.0, pauschbetragPaarFeld = 2_000.0, basiszins = basiszins)

    // Basic tariff 2026 (§ 32a para. 1 EStG)
    private val TARIF_2026 = listOf(
        Zone(bis = 12_348.0),
        Zone(bis = 17_799.0, ab = 12_348.0, a = 914.51, b = 1_400.0),
        Zone(bis = 69_878.0, ab = 17_799.0, a = 173.10, b = 2_397.0, c = 1_034.87),
        Zone(bis = 277_825.0, satz = 0.42, abzug = 11_135.63),
        Zone(satz = 0.45, abzug = 19_470.38),
    )

    // Built in: the values at the time of publication of this version; the file replaces them.
    val EINGEBAUT = Datei(
        v = 1, stand = "2026-11-10",
        jahre = mapOf(
            "2023" to basisOf(2.55), "2024" to basisOf(2.29), "2025" to basisOf(2.53),
            "2026" to basisOf(3.20).copy(grundfreibetrag = 12_348.0, tarif = TARIF_2026, soliFreigrenze = 20_350.0, soliFreigrenzePaar = 40_700.0),
        ),
    )

    private val json = Json { ignoreUnknownKeys = true }

    private fun Double?.isNullOrInRange(r: ClosedFloatingPointRange<Double>) = this == null || (isFinite() && this in r)

    // Tariff: at least one zone, all but the last with ascending upper limit, the last without, rates between 0 and 1.
    internal fun isTariffValid(t: List<Zone>): Boolean {
        if (t.isEmpty() || t.last().bis != null) return false
        val grenzen = t.dropLast(1).map { it.bis ?: return false }
        if (grenzen.zipWithNext().any { (x, y) -> y <= x } || grenzen.any { !it.isFinite() || it < 0 }) return false
        return t.all { z -> listOf(z.ab, z.a, z.b, z.c, z.abzug).all { it.isFinite() } && z.satz in 0.0..1.0 }
    }

    private fun validated(j: Jahr): Boolean =
        j.abgeltungFeld.isNullOrInRange(0.0..60.0) && j.soliFeld.isNullOrInRange(0.0..20.0) && j.pauschbetragFeld.isNullOrInRange(0.0..1e6) &&
            j.pauschbetragPaarFeld.isNullOrInRange(0.0..1e6) && j.basiszins.isNullOrInRange(-5.0..20.0) && j.grundfreibetrag.isNullOrInRange(0.0..1e6) &&
            j.soliFreigrenze.isNullOrInRange(0.0..1e7) && j.soliFreigrenzePaar.isNullOrInRange(0.0..1e7) && (j.tarif?.let(::isTariffValid) ?: true)

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d -> d.jahre.isNotEmpty() && d.jahre.keys.all { it.toIntOrNull() != null } && d.jahre.values.all(::validated) }

    @Volatile private var datei: Datei? = null
    private val geladen: Datei by lazy {
        runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() ?: EINGEBAUT
    }

    const val DATEI = "steuerwerte.json"

    // Path under which the finance knowledge web app fetches the file (relative to the folder assets/); the platforms intercept it.
    const val WEB_PFAD = "finanzwissen/data/steuerwerte.json"

    // Content for the web app: the checked state from the device, otherwise the built-in file; null if both are missing.
    fun bytesForWebView(): ByteArray? = runCatching { app.tryfolio.market.Daten.bytes(DATEI) }.getOrNull()

    val aktiv: Datei get() = datei ?: geladen

    // For tests only: set the file (null: the bundled one)
    internal fun setTo(d: Datei?) { datei = d }

    // Year from which a field for this year comes: the year itself, otherwise the latest before it with the field, otherwise the
    // oldest with the field; null if no year has the field.
    fun yearForField(jahr: Int, d: Datei = aktiv, feld: (Jahr) -> Any?): Int? {
        val mit = d.jahre.mapNotNull { (k, v) -> k.toIntOrNull()?.takeIf { feld(v) != null } }.sorted()
        return mit.lastOrNull { it <= jahr } ?: mit.firstOrNull()
    }

    // Values for a year, assembled field by field according to yearForField.
    fun forItem(jahr: Int, d: Datei = aktiv): Jahr {
        fun <T> takeNext(feld: (Jahr) -> T?): T? = yearForField(jahr, d, feld)?.let { feld(d.jahre.getValue(it.toString())) }
        return Jahr(
            abgeltungFeld = takeNext { it.abgeltungFeld }, soliFeld = takeNext { it.soliFeld },
            pauschbetragFeld = takeNext { it.pauschbetragFeld }, pauschbetragPaarFeld = takeNext { it.pauschbetragPaarFeld },
            basiszins = takeNext { it.basiszins }, grundfreibetrag = takeNext { it.grundfreibetrag }, tarif = takeNext { it.tarif },
            soliFreigrenze = takeNext { it.soliFreigrenze }, soliFreigrenzePaar = takeNext { it.soliFreigrenzePaar },
        )
    }

    // Latest year with its own entry
    fun latestCommonYear(d: Datei = aktiv): Int = d.jahre.keys.maxOf { it.toInt() }

    // Does the app calculate this year with the values of an earlier year?
    fun isEstimated(jahr: Int, d: Datei = aktiv): Boolean = !d.jahre.containsKey(jahr.toString())

    // Does a single field for this year come from another year (or is missing entirely)?
    fun isEstimated(jahr: Int, d: Datei = aktiv, feld: (Jahr) -> Any?): Boolean = yearForField(jahr, d, feld) != jahr

    // Values of the current year (clock)
    fun nowValue(): Jahr = forItem(Uhr.heute().year)

    // Income tax according to a tariff (taxable income rounded down to whole euros).
    fun incomeTax(zve: Double, tarif: List<Zone>): Double {
        val x = floor(zve)
        val z = tarif.firstOrNull { it.bis == null || x <= it.bis } ?: tarif.last()
        var s = 0.0
        if (z.a != 0.0 || z.b != 0.0) {
            val y = (x - z.ab) / 10_000.0
            s = (z.a * y + z.b) * y
        }
        s += z.c
        if (z.satz != 0.0) s += z.satz * x - z.abzug
        return floor(s)
    }
}
