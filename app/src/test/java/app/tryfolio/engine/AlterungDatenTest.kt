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

// Datenbuendel: Signaturkette (Hauptschluessel, Zertifikat, Datenschluessel, Manifest) als Rechenteil, die mitgelieferten Dateien als
// einzige Quelle (kein Abruf aus dem Netz) und die Zeitreise um ein, drei und fuenf Jahre.
class AlterungDatenTest {

    private val sha512: (ByteArray) -> ByteArray = { MessageDigest.getInstance("SHA-512").digest(it) }
    private fun sha256(b: ByteArray) = Datenbuendel.hexVon(MessageDigest.getInstance("SHA-256").digest(b))
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun sig(seed: ByteArray, text: String) = hex(Ed25519.signieren(seed, text.toByteArray(), sha512))

    // Testschluessel: nie die echten
    private val hauptSeed = ByteArray(32) { 1 }
    private val datenSeed = ByteArray(32) { 2 }
    private val datenSeed2 = ByteArray(32) { 3 }
    private val fremdSeed = ByteArray(32) { 9 }
    private val hauptPub = Ed25519.oeffentlich(hauptSeed, sha512)

    private lateinit var ordner: File
    private val assets = HashMap<String, ByteArray>()

    private val NAME = "steuerwerte.json"
    private val ALT = """{"v":1,"stand":"2026-11-09","jahre":{"2026":{"pauschbetrag":1000,"pauschbetragPaar":2000,"basiszins":3.2}}}"""
    private val NEU = """{"v":1,"stand":"2027-02-01","unbekanntesFeld":true,"jahre":{"2026":{"pauschbetrag":1000,"pauschbetragPaar":2000,"basiszins":3.2},"2027":{"pauschbetrag":1100,"pauschbetragPaar":2200,"basiszins":2.9}}}"""

    @Before fun vorbereiten() {
        ordner = Files.createTempDirectory("daten-test").toFile()
        assets.clear()
        assets[NAME] = ALT.toByteArray()
        assets["daten/manifest.json"] = manifestText(1, "2026-11-09", mapOf(NAME to eintrag(ALT, 1, "2026-11-09"))).toByteArray()
        Daten.assetLeser = { assets[it] ?: error("kein Asset $it") }
        Daten.fuerTest()
    }

    @After fun aufraeumen() {
        Daten.assetLeser = { error("kein Asset") }
        Daten.fuerTest()
        Uhr.vorstellenTage(0)
        ordner.deleteRecursively()
    }

    private fun eintrag(inhalt: String, fassung: Int, stand: String, schema: Int = 1, minApp: String = "0.73", sha: String? = null, bytes: Int? = null): String =
        """{"fassung":$fassung,"sha256":"${sha ?: sha256(inhalt.toByteArray())}","bytes":${bytes ?: inhalt.toByteArray().size},"stand":"$stand","schema":$schema,"minApp":"$minApp"}"""

    private fun manifestText(version: Long, erzeugt: String, dateien: Map<String, String>): String =
        """{"manifest":1,"version":$version,"erzeugt":"$erzeugt","dateien":{""" + dateien.entries.joinToString(",") { "\"${it.key}\":${it.value}" } + "}}"

    private fun zertText(version: Long, seed: ByteArray, bis: String) =
        """{"zertifikat":1,"version":$version,"schluessel":"${hex(Ed25519.oeffentlich(seed, sha512))}","ausgestellt":"2026-11-10","gueltigBis":"$bis"}"""

    // ------------------------------------------------------------ Kette

    @Test fun datenschluesselSigniertNieDasQuellenbuendel() {
        val buendel = """{"version":9,"notices":[{"id":"x","title":"T"}]}"""
        val pk = listOf(hauptPub)
        assertTrue(Quellenbuendel.pruefen(buendel.toByteArray(), sig(hauptSeed, buendel), pk, 1, sha512) is Quellenbuendel.Ergebnis.Angenommen)
        assertEquals(Quellenbuendel.Ergebnis.Abgelehnt(Quellenbuendel.Grund.SIGNATUR), Quellenbuendel.pruefen(buendel.toByteArray(), sig(datenSeed, buendel), pk, 1, sha512))
        // Auch nicht mit den echten Schluesseln der App
        assertEquals(Quellenbuendel.Ergebnis.Abgelehnt(Quellenbuendel.Grund.SIGNATUR), Quellenbuendel.pruefen(buendel.toByteArray(), sig(datenSeed, buendel), Quellen.schluessel, 1, sha512))
    }

    @Test fun unsichererNameWirdVerworfen() {
        val m = manifestText(2, "2027-02-01", mapOf("../x.json" to eintrag("{}", 1, "2027-02-01"), "/etc/x.json" to eintrag("{}", 1, "2027-02-01"), NAME to eintrag(NEU, 2, "2027-02-01")))
        val mf = Datenbuendel.manifestLesen(m)!!
        assertEquals(setOf(NAME), mf.dateien.keys)
        assertTrue(Datenbuendel.nameSicher("globus/strukturen.json"))
        assertFalse(Datenbuendel.nameSicher("globus/../x.json"))
        assertFalse(Datenbuendel.nameSicher("x.exe"))
    }

    // ------------------------------------------------------------ Mitgelieferte Dateien

    @Test fun nurDieMitgelieferteDateiGilt() {
        assertEquals(ALT, Daten.text(NAME))
        assertEquals("2026-11-09", Daten.stand(NAME))
        assertEquals(1, Daten.fassung(NAME))
        assertEquals(listOf(NAME), Daten.dateien().map { it.name })
        assertFalse(Daten.dateien().single().vomBuendel)
    }

    @Test fun einAltesGeholtesBuendelWirdEntfernt() {
        val alt = File(ordner, "daten/steuerwerte.json")
        alt.parentFile!!.mkdirs()
        alt.writeText(NEU)
        Daten.aufraeumen(ordner)
        assertFalse(File(ordner, "daten").exists())
        assertEquals(ALT, Daten.text(NAME))
    }

    @Test fun zertifikatUndManifestLassenSichEinzelnPruefen() {
        val z = zertText(1, datenSeed, "2030-11-10")
        val ok = Datenbuendel.zertifikatPruefen(z.toByteArray(), sig(hauptSeed, z), listOf(hauptPub), 0, "2026-11-10", sha512)
        assertTrue(ok is Datenbuendel.Ergebnis.Ok)
        val zert = (ok as Datenbuendel.Ergebnis.Ok).wert
        assertFalse(zert.abgelaufen("2030-11-10"))
        assertTrue(zert.abgelaufen("2030-11-11"))
        val abgelaufen = Datenbuendel.zertifikatPruefen(z.toByteArray(), sig(hauptSeed, z), listOf(hauptPub), 0, "2031-01-01", sha512)
        assertEquals(Datenbuendel.Grund.ABGELAUFEN, (abgelaufen as Datenbuendel.Ergebnis.Nein).grund)
        // Ohne Ablaufpruefung (Laden vom Geraet) gilt es
        assertTrue(Datenbuendel.zertifikatPruefen(z.toByteArray(), sig(hauptSeed, z), listOf(hauptPub), 0, "2031-01-01", sha512, ablaufPruefen = false) is Datenbuendel.Ergebnis.Ok)
        // Form
        val kaputt = """{"zertifikat":1,"version":1}"""
        assertEquals(Datenbuendel.Grund.FORM, (Datenbuendel.zertifikatPruefen(kaputt.toByteArray(), sig(hauptSeed, kaputt), listOf(hauptPub), 0, "2026-11-10", sha512) as Datenbuendel.Ergebnis.Nein).grund)
    }

    // ------------------------------------------------------------ Zeitreise

    @Test fun zeitreiseUmEinDreiUndFuenfJahre() {
        val namen = Datenbuendel.manifestLesen(String(assets["daten/manifest.json"]!!))!!.dateien.keys
        for (jahre in listOf(1, 3, 5)) {
            Uhr.vorstellenTage(365L * jahre)
            for (n in namen) {
                // Nichts stuerzt ab, der Zustand ist immer bestimmt
                val z = Daten.alter(n)
                assertTrue(z in Alter.Zustand.values())
                assertTrue(Daten.stand(n).isNotEmpty())
                assertTrue(Daten.text(n).isNotEmpty())
            }
        }
    }
}
