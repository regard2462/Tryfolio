package app.tryfolio.market

import app.tryfolio.engine.Faktorzerlegung
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

// Factor returns for the factor decomposition of the portfolio (0.78), loaded at runtime from the publishers and kept only in
// memory; none of it ships with the app.
// - Kenneth R. French Data Library (Fama/French five factors and momentum, USA, monthly): files with the note
//   „Copyright Eugene F. Fama and Kenneth R. French“, without further conditions on the page.
// - Global Factor Data (Jensen, Kelly, Pedersen): market and themes per region, monthly, CC BY-NC 4.0.
object FaktorAbruf {

    const val FRENCH_SEITE = "https://mba.tuck.dartmouth.edu/pages/faculty/ken.french/data_library.html"
    private const val FRENCH = "https://mba.tuck.dartmouth.edu/pages/faculty/ken.french/ftp/"
    private const val FRENCH_FUENF = FRENCH + "F-F_Research_Data_5_Factors_2x3_CSV.zip"
    private const val FRENCH_MOMENTUM = FRENCH + "F-F_Momentum_Factor_CSV.zip"
    private const val FRENCH_SECHS = FRENCH + "6_Portfolios_2x3_CSV.zip"

    const val JKP_SEITE = "https://jkpfactors.com/"
    const val JKP_LIZENZ = "https://creativecommons.org/licenses/by-nc/4.0/"
    private const val JKP = "https://jkpfactors-data.s3.amazonaws.com/public/"

    // Regions of the worldwide factors
    const val WELT = "world"
    const val WELT_OHNE_USA = "world_ex_us"

    private const val HALTBAR = 24 * 3_600_000L
    private const val MAX_ENTPACKT = 16_000_000

    private val api by lazy { MarketApi() }
    private val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA)
    private val speicher = ConcurrentHashMap<String, Pair<Long, Faktorzerlegung.Faktordaten>>()
    private val sperre = Mutex()

    // [0.81] Which source did not answer last ("french" or "jkp"), null after a success; the display names it in the note
    @Volatile var ausfall: String? = null
        private set

    private fun freshOne(k: String): Faktorzerlegung.Faktordaten? = speicher[k]?.takeIf { System.currentTimeMillis() - it.first < HALTBAR }?.second

    // File of a theme per region: [region]_[thema]_[monthly]_[vw_cap].zip
    fun jkpUrl(region: String, thema: String): String = "$JKP%5B$region%5D_%5B$thema%5D_%5Bmonthly%5D_%5Bvw_cap%5D.zip"

    // First CSV file of a ZIP archive as text; null if it is missing or larger than the limit.
    fun csvFromZip(zip: ByteArray): String? = runCatching {
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.name.endsWith(".csv", true)) continue
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(65_536)
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_ENTPACKT) return@use null
                }
                return@use out.toByteArray().toString(Charsets.UTF_8)
            }
            null
        }
    }.getOrNull()

    private suspend fun csv(url: String): String? = api.fileOf(url, 4_000_000, kopf)?.let { csvFromZip(it) }

    // Five factors and momentum for the USA with the monthly interest rate; null without an answer.
    suspend fun french(): Faktorzerlegung.Faktordaten? {
        freshOne("french")?.let { return it }
        return sperre.withLock {
            freshOne("french")?.let { return@withLock it }
            val fuenf = csv(FRENCH_FUENF) ?: run { ausfall = "french"; return@withLock null }
            val mom = csv(FRENCH_MOMENTUM) ?: run { ausfall = "french"; return@withLock null }
            Faktorzerlegung.factorsFromFrench(fuenf, mom)?.also { speicher["french"] = System.currentTimeMillis() to it; ausfall = null } ?: run { ausfall = "french"; null }
        }
    }

    private var kleinWert: Pair<Long, Map<Int, Double>>? = null

    // Annual returns of US small-cap value stocks (portfolio SMALL HiBM from six portfolios by size and
    // book-to-market, value-weighted, nominal, as fractions) for the market history; null without an answer.
    suspend fun smallValueYears(): Map<Int, Double>? {
        kleinWert?.takeIf { System.currentTimeMillis() - it.first < HALTBAR }?.let { return it.second }
        return sperre.withLock {
            kleinWert?.takeIf { System.currentTimeMillis() - it.first < HALTBAR }?.let { return@withLock it.second }
            val text = csv(FRENCH_SECHS) ?: return@withLock null
            app.tryfolio.engine.LangeReihen.parseSmallValue(text).takeIf { it.size >= 30 }
                ?.also { kleinWert = System.currentTimeMillis() to it }
        }
    }

    // Market and themes of a region; the interest rate (US Treasury bills, the returns are excess returns in dollars) comes from
    // the Fama/French files. null without an answer.
    suspend fun jkp(region: String): Faktorzerlegung.Faktordaten? {
        freshOne("jkp|$region")?.let { return it }
        val zins = french()?.zins ?: return null
        return sperre.withLock {
            freshOne("jkp|$region")?.let { return@withLock it }
            val markt = csv(jkpUrl(region, "mkt")) ?: run { ausfall = "jkp"; return@withLock null }
            val themen = csv(jkpUrl(region, "all_themes")) ?: run { ausfall = "jkp"; return@withLock null }
            Faktorzerlegung.factorsFromJkp(markt, themen, zins)?.also { speicher["jkp|$region"] = System.currentTimeMillis() to it; ausfall = null } ?: run { ausfall = "jkp"; null }
        }
    }
}
