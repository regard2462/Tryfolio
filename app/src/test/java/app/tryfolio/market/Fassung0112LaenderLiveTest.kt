package app.tryfolio.market

import app.tryfolio.engine.Ranglisten
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate

// Runtime fetches of the country data (TI-CPI, JST, JODI, ND-GAIN, Comtrade) and of the country sources with fallback path (Eurostat, Ember, FAO,
// World Bank, ClimateTrace). Procedure and switches: KettenLiveBasis (tryfolio.live=laender). Examples: Germany, USA.
class Fassung0112LaenderLiveTest : KettenLiveBasis() {

    private val kopf get() = mapOf("User-Agent" to MarketApi.BROWSER_UA)
    private val heute: LocalDate = LocalDate.now(java.time.ZoneOffset.UTC)

    @Test fun laender() {
        assumeTrue(aktiv("laender"))

        // ---- Transparency International: page of the edition (year), Excel file linked there, otherwise fixed address
        probe("laender", "TI-CPI laufender Weg (Seite, Link, XLSX)", 240) {
            val t = TiKorruptionAbruf.holen(api, heute) ?: return@probe null
            val r = Ranglisten.lesen(t) ?: throw Unplausibel("Datei unlesbar")
            "ok ${t.length} Zeichen, Ausgabe ${Regex("Index (\\d{4})").find(t)?.groupValues?.get(1)}, DEU ${Regex("\"DEU\":\\[([^]]*)]").find(t)?.groupValues?.get(1)}, USA ${Regex("\"USA\":\\[([^]]*)]").find(t)?.groupValues?.get(1)}"
        }
        probe("laender", "TI-CPI Ersatzadresse images.transparencycdn.org CPI2025_Results.xlsx (feste Adresse)", 180) {
            val x = api.datei("https://images.transparencycdn.org/images/CPI2025_Results.xlsx", 10_000_000, kopf) ?: return@probe null
            val t = TiKorruptionAbruf.ausXlsx(x, 2025, heute.toString()) ?: throw Unplausibel("XLSX unlesbar")
            "ok ${t.length} Zeichen"
        }

        // ---- JST Macrohistory
        probe("laender", "JST macrohistory.net (Seite, XLSX)", 240) {
            val t = HistorieJstAbruf.holen(api, heute) ?: return@probe null
            "ok ${t.length} Zeichen"
        }

        // ---- ND-GAIN
        probe("laender", "ND-GAIN (Seite, ZIP)", 240) {
            val d = NdGainAbruf.holen(api, heute) ?: return@probe null
            "ok ${d.toString().take(100)}"
        }

        // ---- JODI: each address separately
        for (u in JodiAbruf.oelAdressen(heute.year) + JodiAbruf.oelAdressen(heute.year - 1)) {
            probe("laender", "JODI Oel ${u.substringAfterLast('/')}", 240) {
                val b = api.datei(u, 24_000_000, kopf) ?: return@probe null
                val roh = JodiAbruf.Roh()
                JodiAbruf.lesen(b.decodeToString(), "oel", roh)
                if (roh.laender.isEmpty()) throw Unplausibel("keine Laender gelesen")
                "ok ${roh.laender.size} Laender, USA: ${roh.laender["US"]?.keys}"
            }
        }
        probe("laender", "JODI Gas Dateiliste und ZIP", 300) {
            val l = api.datei(JodiAbruf.GAS_LISTE, 100_000, kopf)?.decodeToString()
            val ausgabe = l?.let { JodiAbruf.gasAusgabe(it) } ?: throw Unplausibel("keine Ausgabe in der Liste: ${l?.take(80)}")
            val z = api.datei(JodiAbruf.GAS_ZIP.format(ausgabe), 8_000_000, kopf) ?: return@probe null
            val csv = ZipLeser.lesen(z, 60_000_000) { n -> n.endsWith(".csv", ignoreCase = true) }?.values?.firstOrNull()?.decodeToString() ?: throw Unplausibel("ZIP ohne CSV")
            val roh = JodiAbruf.Roh()
            JodiAbruf.lesen(csv, "gas", roh)
            if (roh.laender.isEmpty()) throw Unplausibel("keine Laender gelesen")
            "Ausgabe $ausgabe, ${roh.laender.size} Laender"
        }

        // ---- Comtrade (UN)
        val dir = java.nio.file.Files.createTempDirectory("kette").toFile()
        probe("laender", "UN Comtrade Deutschland (Berichter, Partner, Gueter)", 240) {
            val h = HandelAbruf.Lader(dir, api).laden("DEU") ?: return@probe null
            "ok ${h.toString().take(110)}"
        }
        probe("laender", "UN Comtrade USA (Berichter, Partner, Gueter)", 240) {
            val h = HandelAbruf.Lader(dir, api).laden("USA") ?: return@probe null
            "ok ${h.toString().take(110)}"
        }

        // ---- Eurostat (country, otherwise euro area as fallback)
        probe("laender", "Eurostat HVPI und Arbeitslosigkeit DE", 120) {
            einhaengenApi()
            EurostatApi.ladeLand("DE")?.let { "ok geo ${it.geo} hvpi ${it.hvpi?.punkte?.lastOrNull()} une ${it.arbeitslosigkeit?.punkte?.lastOrNull()}" }
        }
        probe("laender", "Eurostat fuer USA (kein EU-Land: Euroraum als Ersatz)", 120) {
            EurostatApi.ladeLand("US")?.let { "ok geo ${it.geo} Ersatz=${it.istEuroraumFallback}" }
        }

        // ---- Electricity (Ember) and food prices (FAO)
        probe("laender", "Ember Strommix DE", 180) { EmberFaoApi.ladeEmber("DE")?.let { "ok ${it.toString().take(100)}" } }
        probe("laender", "Ember Strommix US", 180) { EmberFaoApi.ladeEmber("US")?.let { "ok ${it.toString().take(100)}" } }
        probe("laender", "FAO Nahrungsmittelpreisindex", 120) { EmberFaoApi.ladeFao()?.let { "ok ${it.toString().take(100)}" } }

        // ---- Climate: World Bank CCKP, World Bank indicators, Climate TRACE
        probe("laender", "World Bank Klimaprofil DEU", 180) { KlimaLaenderApi.ladeWeltbankProfil("DEU")?.let { "ok ${it.toString().take(100)}" } }
        probe("laender", "World Bank CCKP DEU", 180) { KlimaLaenderApi.ladeCckpLand("DEU")?.let { "ok ${it.toString().take(100)}" } }
        probe("laender", "Climate TRACE DEU", 180) { KlimaLaenderApi.ladeClimateTrace("DEU")?.let { "ok ${it.toString().take(100)}" } }
        probe("laender", "World Bank Klimaprofil USA", 180) { KlimaLaenderApi.ladeWeltbankProfil("USA")?.let { "ok ${it.toString().take(100)}" } }
        nichtPruefbar("laender", "Comtrade Spiegelabruf (spiegelPartner...)", "Ersatzweg der App ueber Partnermeldungen, nur bei fehlender Meldung des Landes; nicht erzwungen")
    }

    private fun einhaengenApi() {
        val u = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val uk = u.javaClass
        for (o in listOf<Any>(EurostatApi, EmberFaoApi, KlimaLaenderApi)) {
            val f = runCatching { o.javaClass.getDeclaredField("api\$delegate") }.getOrNull() ?: continue
            val base = uk.getMethod("staticFieldBase", java.lang.reflect.Field::class.java).invoke(u, f)
            val off = uk.getMethod("staticFieldOffset", java.lang.reflect.Field::class.java).invoke(u, f) as Long
            uk.getMethod("putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java).invoke(u, base, off, lazyOf(api))
        }
    }
}
