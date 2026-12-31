package app.tryfolio.engine

import app.tryfolio.market.Daten
import app.tryfolio.market.Quellen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.time.LocalDate

// Data bundle: signature chain (main key, certificate, data key, manifest) as a computing part, the shipped files as the
// only source (no fetch from the network) and the time travel by one, three and five years.
class AlterungDatenTest {

    private val sha512: (ByteArray) -> ByteArray = { MessageDigest.getInstance("SHA-512").digest(it) }
    private fun sha256(b: ByteArray) = Datenbuendel.hexOf(MessageDigest.getInstance("SHA-256").digest(b))
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun significantDigits(seed: ByteArray, text: String) = hex(Ed25519.signMessage(seed, text.toByteArray(), sha512))

    // Test keys: never the real ones
    private val hauptSeed = ByteArray(32) { 1 }
    private val datenSeed = ByteArray(32) { 2 }
    private val datenSeed2 = ByteArray(32) { 3 }
    private val fremdSeed = ByteArray(32) { 9 }
    private val hauptPub = Ed25519.publicKeyOf(hauptSeed, sha512)

    private lateinit var ordner: File
    private val assets = HashMap<String, ByteArray>()

    private val NAME = "steuerwerte.json"
    private val ALT = """{"v":1,"stand":"2026-11-09","jahre":{"2026":{"pauschbetrag":1000,"pauschbetragPaar":2000,"basiszins":3.2}}}"""
    private val NEU = """{"v":1,"stand":"2027-02-01","unbekanntesFeld":true,"jahre":{"2026":{"pauschbetrag":1000,"pauschbetragPaar":2000,"basiszins":3.2},"2027":{"pauschbetrag":1100,"pauschbetragPaar":2200,"basiszins":2.9}}}"""

    @Before fun prepareFor() {
        ordner = Files.createTempDirectory("daten-test").toFile()
        assets.clear()
        assets[NAME] = ALT.toByteArray()
        assets["daten/manifest.json"] = manifestText(1, "2026-11-09", mapOf(NAME to entryFor(ALT, 1, "2026-11-09"))).toByteArray()
        Daten.assetLeser = { assets[it] ?: error("kein Asset $it") }
        Daten.resetForTest()
    }

    @After fun cleanUp() {
        Daten.assetLeser = { error("kein Asset") }
        Daten.resetForTest()
        Uhr.advanceDays(0)
        ordner.deleteRecursively()
    }

    private fun entryFor(inhalt: String, fassung: Int, stand: String, schema: Int = 1, minApp: String = "0.73", sha: String? = null, bytes: Int? = null): String =
        """{"fassung":$fassung,"sha256":"${sha ?: sha256(inhalt.toByteArray())}","bytes":${bytes ?: inhalt.toByteArray().size},"stand":"$stand","schema":$schema,"minApp":"$minApp"}"""

    private fun manifestText(version: Long, erzeugt: String, dateien: Map<String, String>): String =
        """{"manifest":1,"version":$version,"erzeugt":"$erzeugt","dateien":{""" + dateien.entries.joinToString(",") { "\"${it.key}\":${it.value}" } + "}}"

    private fun certificateText(version: Long, seed: ByteArray, bis: String) =
        """{"zertifikat":1,"version":$version,"schluessel":"${hex(Ed25519.publicKeyOf(seed, sha512))}","ausgestellt":"2026-11-10","gueltigBis":"$bis"}"""

    // ------------------------------------------------------------ Chain

    @Test fun dataKeyNeverSignsSourceBundle() {
        val buendel = """{"version":9,"notices":[{"id":"x","title":"T"}]}"""
        val pk = listOf(hauptPub)
        assertTrue(Quellenbuendel.verify(buendel.toByteArray(), significantDigits(hauptSeed, buendel), pk, 1, sha512) is Quellenbuendel.Ergebnis.Angenommen)
        assertEquals(Quellenbuendel.Ergebnis.Abgelehnt(Quellenbuendel.Grund.SIGNATUR), Quellenbuendel.verify(buendel.toByteArray(), significantDigits(datenSeed, buendel), pk, 1, sha512))
        // Also not with the app's real keys
        assertEquals(Quellenbuendel.Ergebnis.Abgelehnt(Quellenbuendel.Grund.SIGNATUR), Quellenbuendel.verify(buendel.toByteArray(), significantDigits(datenSeed, buendel), Quellen.schluessel, 1, sha512))
    }

    @Test fun unsafeNameIsDiscarded() {
        val m = manifestText(2, "2027-02-01", mapOf("../x.json" to entryFor("{}", 1, "2027-02-01"), "/etc/x.json" to entryFor("{}", 1, "2027-02-01"), NAME to entryFor(NEU, 2, "2027-02-01")))
        val mf = Datenbuendel.parseManifest(m)!!
        assertEquals(setOf(NAME), mf.dateien.keys)
        assertTrue(Datenbuendel.isSafeName("globus/strukturen.json"))
        assertFalse(Datenbuendel.isSafeName("globus/../x.json"))
        assertFalse(Datenbuendel.isSafeName("x.exe"))
    }

    // ------------------------------------------------------------ Shipped files

    @Test fun onlyBundledFileApplies() {
        assertEquals(ALT, Daten.text(NAME))
        assertEquals("2026-11-09", Daten.stateOf(NAME))
        assertEquals(1, Daten.modelVariant(NAME))
        assertEquals(listOf(NAME), Daten.listedFiles().map { it.name })
        assertFalse(Daten.listedFiles().single().vomBuendel)
    }

    @Test fun oldFetchedBundleIsRemoved() {
        val alt = File(ordner, "daten/steuerwerte.json")
        alt.parentFile!!.mkdirs()
        alt.writeText(NEU)
        Daten.cleanUp(ordner)
        assertFalse(File(ordner, "daten").exists())
        assertEquals(ALT, Daten.text(NAME))
    }

    @Test fun certificateAndManifestCanBeCheckedSeparately() {
        val z = certificateText(1, datenSeed, "2030-11-10")
        val ok = Datenbuendel.verifyCertificate(z.toByteArray(), significantDigits(hauptSeed, z), listOf(hauptPub), 0, "2026-11-10", sha512)
        assertTrue(ok is Datenbuendel.Ergebnis.Ok)
        val zert = (ok as Datenbuendel.Ergebnis.Ok).wert
        assertFalse(zert.isExpired("2030-11-10"))
        assertTrue(zert.isExpired("2030-11-11"))
        val abgelaufen = Datenbuendel.verifyCertificate(z.toByteArray(), significantDigits(hauptSeed, z), listOf(hauptPub), 0, "2031-01-01", sha512)
        assertEquals(Datenbuendel.Grund.ABGELAUFEN, (abgelaufen as Datenbuendel.Ergebnis.Nein).grund)
        // Without expiry check (loading from the device) it applies
        assertTrue(Datenbuendel.verifyCertificate(z.toByteArray(), significantDigits(hauptSeed, z), listOf(hauptPub), 0, "2031-01-01", sha512, ablaufPruefen = false) is Datenbuendel.Ergebnis.Ok)
        // Format
        val kaputt = """{"zertifikat":1,"version":1}"""
        assertEquals(Datenbuendel.Grund.FORM, (Datenbuendel.verifyCertificate(kaputt.toByteArray(), significantDigits(hauptSeed, kaputt), listOf(hauptPub), 0, "2026-11-10", sha512) as Datenbuendel.Ergebnis.Nein).grund)
    }

    // ------------------------------------------------------------ Time travel

    @Test fun timeTravelByOneThreeAndFiveYears() {
        val namen = Datenbuendel.parseManifest(String(assets["daten/manifest.json"]!!))!!.dateien.keys
        for (jahre in listOf(1, 3, 5)) {
            Uhr.advanceDays(365L * jahre)
            for (n in namen) {
                // Nothing crashes, the state is always determined
                val z = Daten.relativeAge(n)
                assertTrue(z in Alter.Zustand.values())
                assertTrue(Daten.stateOf(n).isNotEmpty())
                assertTrue(Daten.text(n).isNotEmpty())
            }
        }
    }
}
