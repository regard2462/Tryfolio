package app.tryfolio.engine

import app.tryfolio.engine.Quellenbuendel.Ampel
import app.tryfolio.engine.Quellenbuendel.Ausgang
import app.tryfolio.engine.Quellenbuendel.Befund
import app.tryfolio.engine.Quellenbuendel.Ergebnis
import app.tryfolio.engine.Quellenbuendel.Fehler
import app.tryfolio.engine.Quellenbuendel.Gesundheit
import app.tryfolio.engine.Quellenbuendel.Grund
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.EdECPrivateKeySpec
import java.security.spec.NamedParameterSpec
import kotlin.random.Random

// Version 5.92: self-repair of the data sources, signature check, host list, version, merging, counter.
class Fassung592QuellenTest {

    private val sha512: (ByteArray) -> ByteArray = { MessageDigest.getInstance("SHA-512").digest(it) }
    private fun hex(s: String) = Quellenbuendel.hex(s)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    // Private test key from RFC 8032 (test 1), never the real one
    private val seed = hex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
    private val pk = Ed25519.publicKeyOf(seed, sha512)

    private fun signedFixture(text: String) = hex(Ed25519.signMessage(seed, text.toByteArray(), sha512))

    // ------------------------------------------------------------ verify Ed25519

    @Test fun ed25519VerifyRfc8032() {
        val pk2 = hex("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
        val sig2 = hex("92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00")
        assertTrue(Ed25519.verify(pk2, hex("72"), sig2, sha512))
        assertFalse(Ed25519.verify(pk2, hex("73"), sig2, sha512))
        val kaputt = sig2.copyOf().also { it[10] = (it[10].toInt() xor 1).toByte() }
        assertFalse(Ed25519.verify(pk2, hex("72"), kaputt, sha512))
        // Wrong key
        assertFalse(Ed25519.verify(pk, hex("72"), sig2, sha512))
        // S + L is mathematically equivalent but must be rejected
        val l = hex("edd3f55c1a631258d69cf7a2def9de1400000000000000000000000000000010")
        val s = sig2.copyOfRange(32, 64)
        var uebertrag = 0
        val sPlusL = ByteArray(32) { i -> val z = (s[i].toInt() and 0xff) + (l[i].toInt() and 0xff) + uebertrag; uebertrag = z shr 8; z.toByte() }
        assertFalse(Ed25519.verify(pk2, hex("72"), sig2.copyOfRange(0, 32) + sPlusL, sha512))
        // Wrong lengths
        assertFalse(Ed25519.verify(pk2, hex("72"), sig2.copyOf(63), sha512))
        assertFalse(Ed25519.verify(pk2.copyOf(31), hex("72"), sig2, sha512))
    }

    @Test fun ed25519VerifyAgainstJava() {
        val r = Random(592)
        repeat(20) {
            val geheim = r.nextBytes(32)
            val text = r.nextBytes(r.nextInt(0, 300))
            val key = KeyFactory.getInstance("Ed25519").generatePrivate(EdECPrivateKeySpec(NamedParameterSpec.ED25519, geheim))
            val sig = Signature.getInstance("Ed25519").apply { initSign(key); update(text) }.sign()
            val oeff = Ed25519.publicKeyOf(geheim, sha512)
            assertTrue(Ed25519.verify(oeff, text, sig, sha512))
            if (text.isNotEmpty()) assertFalse(Ed25519.verify(oeff, text.copyOf().also { it[0] = (it[0] + 1).toByte() }, sig, sha512))
        }
    }

    // Signature from tools/quellen/signieren.py (same test key): Python and Kotlin match
    @Test fun signatureFromTheTool() {
        val text = "{\"version\":2,\"sources\":{\"yahoo\":{\"off\":true}}}"
        val sig = "546e96c7a25509f6b4587ee6fd6f09ab97a3c5cc2bba877ccddf420d72d5be21c09f7758ab6e56e35e482062db16bab969f3e4584edbb8983ae4a20e2af00b00"
        assertEquals("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a", hex(pk))
        val e = Quellenbuendel.verify(text.toByteArray(), sig + "\n", pk, 1, sha512)
        assertTrue(e is Ergebnis.Angenommen)
        assertTrue((e as Ergebnis.Angenommen).buendel.quelle("yahoo").aus)
    }

    // ------------------------------------------------------------ reading and merging

    @Test fun missingKeysUseBuiltInValue() {
        // ID only for Yahoo (5.94); for other sources it is dropped
        val c = Quellenbuendel.readFrom("{\"version\":5,\"sources\":{\"sec\":{\"headers\":{\"User-Agent\":\"Mozilla/5.0 Test\",\"X-A\":\"1\"}}}}")!!
        assertNull(c.quelle("sec").kopf["User-Agent"])
        assertEquals("1", c.quelle("sec").kopf["X-A"])
        val b = Quellenbuendel.readFrom("{\"version\":5,\"sources\":{\"yahoo\":{\"headers\":{\"User-Agent\":\"Mozilla/5.0 Test\"}}}}")
        assertNotNull(b)
        b!!
        assertEquals(5L, b.version)
        val y = b.quelle("yahoo")
        assertEquals("Mozilla/5.0 Test", y.kopf["User-Agent"])
        // Fallback hosts and fields come from the built-in one
        assertEquals(listOf("query2.finance.yahoo.com"), y.ersatz["query1.finance.yahoo.com"])
        assertTrue(y.felder["kennzahlen"]!!.contains("trailingPE"))
        assertEquals(emptyList<String>(), b.adressen)
        assertEquals(Quellenbuendel.EINGEBAUT.links, b.links)
        assertFalse(y.aus)
        assertFalse(b.quelle("sec").aus)
    }

    @Test fun wrongShapeIsNull() {
        assertNull(Quellenbuendel.readFrom("kein json"))
        assertNull(Quellenbuendel.readFrom("{\"sources\":{}}"))
        assertNull(Quellenbuendel.readFrom("{\"version\":\"2\"}"))
        assertNull(Quellenbuendel.readFrom("{\"version\":0}"))
        assertNull(Quellenbuendel.readFrom("{\"version\":2,\"sources\":{\"yahoo\":{\"off\":\"ja\"}}}"))
        assertNull(Quellenbuendel.readFrom("{\"version\":2,\"sources\":{\"yahoo\":{\"paths\":{\"/v7\":\"../x\"}}}}"))
        assertNull(Quellenbuendel.readFrom("{\"version\":2,\"notices\":[{\"title\":\"ohne id\"}]}"))
        // Unknown source from a later version does not disturb
        assertNotNull(Quellenbuendel.readFrom("{\"version\":2,\"sources\":{\"neu\":{\"off\":true}}}"))
    }

    @Test fun limitsAndNotes() {
        val b = Quellenbuendel.readFrom(
            "{\"version\":3,\"sources\":{\"sec\":{\"timeoutMs\":999999,\"gapMs\":-5,\"pauseMs\":120000}}," +
                "\"notices\":[{\"id\":\"a\",\"level\":\"urgent\",\"title\":\"T\",\"body\":\"B\",\"url\":\"http://x\"}],\"tuning\":{\"x\":2.5}}",
        )!!
        assertEquals(120_000, b.quelle("sec").zeitlimitMs)
        assertEquals(0, b.quelle("sec").abstandMs)
        assertEquals(120_000, b.quelle("sec").pauseMs)
        assertTrue(b.hinweise.single().dringend)
        // Only https links
        assertEquals("", b.hinweise.single().link)
        assertEquals(2.5, b.einstellungen["x"]!!, 0.0)
    }

    @Test fun headersSanitized() {
        assertNotNull(Quellenbuendel.sanitizedHeader("User-Agent", "Mozilla/5.0 (X11)"))
        assertNull(Quellenbuendel.sanitizedHeader("User-Agent", ""))
        assertNull(Quellenbuendel.sanitizedHeader("User-Agent", "x".repeat(401)))
        assertNull(Quellenbuendel.sanitizedHeader("User-Agent", "Zeile\nNeu"))
        assertNull(Quellenbuendel.sanitizedHeader("User-Agent", "Gerät"))
        assertNull(Quellenbuendel.sanitizedHeader("Cookie", "a=b"))
        assertNull(Quellenbuendel.sanitizedHeader("Authorization", "Bearer x"))
        assertNull(Quellenbuendel.sanitizedHeader("Kopf mit Leerzeichen", "x"))
        // Invalid header line drops out, valid one stays
        val b = Quellenbuendel.readFrom("{\"version\":2,\"sources\":{\"yahoo\":{\"headers\":{\"Cookie\":\"a=b\",\"Accept\":\"text/html\"}}}}")!!
        assertEquals(mapOf("Accept" to "text/html"), b.quelle("yahoo").kopf)
    }

    // ------------------------------------------------------------ Hosts

    @Test fun sourceKeyForHost() {
        assertEquals("yahoo", Quellenbuendel.sourceForHost("query2.finance.yahoo.com"))
        assertEquals("ezb", Quellenbuendel.sourceForHost("data-api.ecb.europa.eu"))
        assertEquals("sec", Quellenbuendel.sourceForHost("www.sec.gov"))
        assertEquals("github", Quellenbuendel.sourceForHost("api.github.com"))
        assertNull(Quellenbuendel.sourceForHost("raw.githubusercontent.com"))
        assertNull(Quellenbuendel.sourceForHost("evilyahoo.com"))
        assertNull(Quellenbuendel.sourceForHost("api.bitstamp.net"))
        assertNull(Quellenbuendel.sourceForHost("api-free.deepl.com"))
    }

    @Test fun hostList() {
        assertTrue(Quellenbuendel.areHostsAllowed(Quellenbuendel.EINGEBAUT))
        fun mit(json: String) = Quellenbuendel.areHostsAllowed(Quellenbuendel.readFrom("{\"version\":2,$json}")!!)
        assertTrue(mit("\"sources\":{\"yahoo\":{\"moves\":{\"query1.finance.yahoo.com\":\"query3.finance.yahoo.com\"}}}"))
        assertFalse(mit("\"sources\":{\"yahoo\":{\"moves\":{\"query1.finance.yahoo.com\":\"yahoo.evil.com\"}}}"))
        assertFalse(mit("\"sources\":{\"yahoo\":{\"fallbacks\":{\"query1.finance.yahoo.com\":[\"sec.gov\"]}}}"))
        assertFalse(mit("\"sources\":{\"sec\":{\"fallbacks\":{\"www.sec.gov\":[\"www.sec.gov:8080\"]}}}"))
        assertFalse(mit("\"bundleUrls\":[\"http://raw.githubusercontent.com/x/quellen.json\"]"))
        assertFalse(mit("\"bundleUrls\":[\"https://example.com/quellen.json\"]"))
        assertTrue(mit("\"bundleUrls\":[\"https://codeberg.org/x/quellen.json\"]"))
        assertFalse(mit("\"links\":{\"unbekannt\":\"https://github.com/x\"}"))
        assertFalse(mit("\"links\":{\"repo\":\"https://example.com/x\"}"))
    }

    // ------------------------------------------------------------ check with signature and version

    @Test fun acceptOnlySignedAllowedAndNewer() {
        val gut = "{\"version\":2,\"sources\":{\"yahoo\":{\"off\":true}}}"
        assertTrue(Quellenbuendel.verify(gut.toByteArray(), signedFixture(gut), pk, 1, sha512) is Ergebnis.Angenommen)
        // Same or lower version
        assertEquals(Ergebnis.Abgelehnt(Grund.VERSION), Quellenbuendel.verify(gut.toByteArray(), signedFixture(gut), pk, 2, sha512))
        // Content changed after signing
        val anders = gut.replace("true", "false")
        assertEquals(Ergebnis.Abgelehnt(Grund.SIGNATUR), Quellenbuendel.verify(anders.toByteArray(), signedFixture(gut), pk, 1, sha512))
        // Signature in wrong form
        assertEquals(Ergebnis.Abgelehnt(Grund.SIGNATUR), Quellenbuendel.verify(gut.toByteArray(), "abc", pk, 1, sha512))
        // Correctly signed, but foreign host
        val boese = "{\"version\":9,\"sources\":{\"yahoo\":{\"moves\":{\"query1.finance.yahoo.com\":\"evil.example\"}}}}"
        assertEquals(Ergebnis.Abgelehnt(Grund.HOST), Quellenbuendel.verify(boese.toByteArray(), signedFixture(boese), pk, 1, sha512))
        // Correctly signed, but not a bundle
        val muell = "[1,2,3]"
        assertEquals(Ergebnis.Abgelehnt(Grund.FORM), Quellenbuendel.verify(muell.toByteArray(), signedFixture(muell), pk, 1, sha512))
        // The app's real key does not fit the test key
        val echt = hex(app.tryfolio.market.Quellen.SCHLUESSEL)
        assertEquals(Ergebnis.Abgelehnt(Grund.SIGNATUR), Quellenbuendel.verify(gut.toByteArray(), signedFixture(gut), echt, 1, sha512))
    }

    // The quellen.json in the repo is readable, names only allowed hosts, has a higher version than the built-in one (otherwise
    // the app does not adopt it) and keeps its values
    @Test fun bundleInRepo() {
        val f = listOf(File("../quellen.json"), File("quellen.json")).first { it.exists() }
        val b = Quellenbuendel.readFrom(f.readText())!!
        assertTrue(Quellenbuendel.areHostsAllowed(b))
        assertTrue(b.version > Quellenbuendel.EINGEBAUT.version)
        assertEquals(Quellenbuendel.EINGEBAUT.links, b.links)
        assertEquals(Quellenbuendel.EINGEBAUT.quelle("yahoo"), b.quelle("yahoo"))
    }

    // ------------------------------------------------------------ rewriting and fallback

    @Test fun migrationPathsAndAttempts() {
        val q = Quellenbuendel.Quelle(
            umzug = mapOf("query1.finance.yahoo.com" to "query3.finance.yahoo.com"),
            pfade = mapOf("/v7/finance/quote" to "/v8/finance/quote", "/v7" to "/v9"),
            ersatz = mapOf("query3.finance.yahoo.com" to listOf("query2.finance.yahoo.com")),
        )
        assertEquals("query3.finance.yahoo.com" to "/v8/finance/quote", Quellenbuendel.rewriteRequest(q, "query1.finance.yahoo.com", "/v7/finance/quote"))
        assertEquals("query2.finance.yahoo.com" to "/v9/finance/options/X", Quellenbuendel.rewriteRequest(q, "query2.finance.yahoo.com", "/v7/finance/options/X"))
        assertEquals(listOf("query3.finance.yahoo.com", "query2.finance.yahoo.com"), Quellenbuendel.hostAttempts(q, "query3.finance.yahoo.com", null))
        // Fresh detour comes first
        assertEquals(listOf("query2.finance.yahoo.com", "query3.finance.yahoo.com"), Quellenbuendel.hostAttempts(q, "query3.finance.yahoo.com", "query2.finance.yahoo.com"))
        // Without fallback only the host itself, a foreign detour does not count
        assertEquals(listOf("www.sec.gov"), Quellenbuendel.hostAttempts(Quellenbuendel.Quelle(), "www.sec.gov", "query2.finance.yahoo.com"))
    }

    // ------------------------------------------------------------ Health

    @Test fun countersAndLight() {
        val t = 1_000_000_000_000L
        assertEquals(Ampel.GRAU, Quellenbuendel.trafficLightOf(null, false, t))
        var g = Quellenbuendel.markSuccess(Gesundheit(), t)
        assertEquals(Ampel.GRUEN, Quellenbuendel.trafficLightOf(g, false, t))
        assertEquals(Ampel.GRAU, Quellenbuendel.trafficLightOf(g, true, t))
        g = Quellenbuendel.fehler(g, t + 1, Fehler.GESPERRT, 429)
        assertEquals(Ampel.GELB, Quellenbuendel.trafficLightOf(g, false, t + 1))
        g = Quellenbuendel.fehler(Quellenbuendel.fehler(g, t + 2, Fehler.NETZ), t + 3, Fehler.ZEIT)
        assertEquals(3, g.inFolge)
        // Three errors, but the last success is fresh: still yellow
        assertEquals(Ampel.GELB, Quellenbuendel.trafficLightOf(g, false, t + 4))
        assertEquals(Ampel.ROT, Quellenbuendel.trafficLightOf(g, false, t + 7 * 3_600_000L))
        assertEquals(1, g.erfolge)
        assertEquals(3, g.fehler)
        assertEquals(Fehler.ZEIT, g.art)
        g = Quellenbuendel.markSuccess(g, t + 10, "query2.finance.yahoo.com")
        assertEquals(0, g.inFolge)
        assertEquals("query2.finance.yahoo.com", Quellenbuendel.activeDetour(g, t + 60_000))
        assertNull(Quellenbuendel.activeDetour(g, t + 31 * 60_000L))
        // Saving and loading
        val m = mapOf("yahoo" to g, "sec" to Quellenbuendel.fehler(Gesundheit(), t, Fehler.FORM))
        assertEquals(m, Quellenbuendel.parseHealth(Quellenbuendel.serializeHealth(m)))
        assertEquals(emptyMap<String, Gesundheit>(), Quellenbuendel.parseHealth("kaputt"))
    }

    @Test fun classifyPauseDispersionFinding() {
        assertEquals(Ausgang.OK, Quellenbuendel.classify(200, false))
        assertEquals(Ausgang.LEER, Quellenbuendel.classify(200, true))
        assertEquals(Ausgang.OK, Quellenbuendel.classify(204, true))
        assertEquals(Ausgang.GESPERRT, Quellenbuendel.classify(429, false))
        assertEquals(Ausgang.GESPERRT, Quellenbuendel.classify(403, false))
        assertEquals(Ausgang.SERVER, Quellenbuendel.classify(503, false))
        // 404 for an unknown ticker does not make the source sick
        assertEquals(Ausgang.NEUTRAL, Quellenbuendel.classify(404, false))
        assertEquals(Ausgang.NEUTRAL, Quellenbuendel.classify(401, false))
        assertEquals(30_000L, Quellenbuendel.pause("30", 60_000))
        assertEquals(60_000L, Quellenbuendel.pause("Wed, 21 Oct 2026 07:28:00 GMT", 60_000))
        assertEquals(3_600_000L, Quellenbuendel.pause("99999", 60_000))
        assertEquals(750L, Quellenbuendel.dispersionOf(1000, 0.0))
        assertEquals(1250L, Quellenbuendel.dispersionOf(1000, 1.0))
        assertEquals(1000L, Quellenbuendel.dispersionOf(1000, 0.5))
        assertEquals(Befund.OK, Quellenbuendel.findingFor(true, Fehler.GESPERRT))
        assertEquals(Befund.BLOCKED, Quellenbuendel.findingFor(false, Fehler.GESPERRT))
        assertEquals(Befund.BLOCKED, Quellenbuendel.findingFor(false, Fehler.NETZ))
        assertEquals(Befund.DRIFT, Quellenbuendel.findingFor(false, Fehler.FORM))
        assertEquals(Befund.DRIFT, Quellenbuendel.findingFor(false, null))
    }
}
