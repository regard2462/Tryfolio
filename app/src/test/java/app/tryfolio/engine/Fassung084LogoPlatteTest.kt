package app.tryfolio.engine

import app.tryfolio.ui.LogoPlatte
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// storage logic of the logo disk cache without network: upper limit, expiry, re-check, lock after failure.
class Fassung084LogoPlatteTest {
    private fun folderOf(): File = Files.createTempDirectory("logoplatte").toFile().also { it.deleteOnExit() }
    private fun pictureOf(n: Int, fuell: Int = 7) = ByteArray(n) { (fuell + it % 3).toByte() }

    @Test fun version084StoreAndFetch() {
        val dir = folderOf()
        val p = LogoPlatte(dir, uhr = { 1_000L })
        assertNull(p.fetchOrGet("https://a/x.png"))
        val b = pictureOf(500)
        p.persist("https://a/x.png", b)
        val t = p.fetchOrGet("https://a/x.png")
        assertNotNull(t)
        assertArrayEquals(b, t!!.bytes)
        assertFalse(t.nachpruefen)
        // other address stays empty
        assertNull(p.fetchOrGet("https://a/y.png"))
        // a new disk cache in the same folder (second app start) finds the logo
        assertArrayEquals(b, LogoPlatte(dir, uhr = { 2_000L }).fetchOrGet("https://a/x.png")!!.bytes)
    }

    @Test fun version084ExpiryAndRecheck() {
        val dir = folderOf()
        var jetzt = 0L
        val p = LogoPlatte(dir, ablaufMs = 10_000, nachpruefungMs = 4_000, uhr = { jetzt })
        p.persist("u", pictureOf(100))
        jetzt = 3_000
        assertFalse(p.fetchOrGet("u")!!.nachpruefen)
        jetzt = 5_000
        assertTrue(p.fetchOrGet("u")!!.nachpruefen)
        jetzt = 10_001
        assertNull(p.fetchOrGet("u"))
        // expired file is gone
        assertEquals(0, dir.listFiles()!!.count { it.name.endsWith(".l") })
        // saved again counts as fresh again
        p.persist("u", pictureOf(100))
        assertFalse(p.fetchOrGet("u")!!.nachpruefen)
    }

    @Test fun version084LimitEvictsOldestFirst() {
        val dir = folderOf()
        var jetzt = 1_000L
        // per entry 1000 bytes plus 8 header, limit just above three entries
        val p = LogoPlatte(dir, maxBytes = 3_100, uhr = { jetzt })
        for (n in 1..3) { jetzt += 10; p.persist("u$n", pictureOf(1000, n)) }
        assertTrue(p.sizeBytes() <= 3_100)
        // u1 is used and is therefore no longer the oldest
        jetzt += 10
        assertNotNull(p.fetchOrGet("u1"))
        jetzt += 10
        p.persist("u4", pictureOf(1000, 9))
        assertTrue(p.sizeBytes() <= 3_100)
        assertNotNull(p.fetchOrGet("u1"))
        assertNull(p.fetchOrGet("u2"))
        assertNotNull(p.fetchOrGet("u4"))
    }

    @Test fun version084CleanupTrimsToLimit() {
        val dir = folderOf()
        var jetzt = 1_000L
        val gross = LogoPlatte(dir, maxBytes = 10_000_000, uhr = { jetzt })
        for (n in 1..10) { jetzt += 10; gross.persist("u$n", pictureOf(1000, n)) }
        val klein = LogoPlatte(dir, maxBytes = 5_000, uhr = { jetzt })
        klein.cleanUp()
        assertTrue(klein.sizeBytes() <= 5_000)
        // the newest remain
        assertNotNull(klein.fetchOrGet("u10"))
        assertNull(klein.fetchOrGet("u1"))
    }

    @Test fun version084FailureBlocksBriefly() {
        val dir = folderOf()
        var jetzt = 0L
        val p = LogoPlatte(dir, fehlerSperreMs = 6_000, uhr = { jetzt })
        assertFalse(p.isBlocked("bad"))
        p.noteFailure("bad")
        assertTrue(p.isBlocked("bad"))
        jetzt = 5_999
        assertTrue(p.isBlocked("bad"))
        jetzt = 6_000
        assertFalse(p.isBlocked("bad"))
        // lock gone after expiry, new query allowed
        assertEquals(0, dir.listFiles()!!.count { it.name.endsWith(".f") })
        // an image stored later lifts the lock
        p.noteFailure("bad")
        p.persist("bad", pictureOf(50))
        assertFalse(p.isBlocked("bad"))
        assertNotNull(p.fetchOrGet("bad"))
    }

    @Test fun version084EmptyAndOversizedImagesStayOut() {
        val p = LogoPlatte(folderOf(), uhr = { 1L })
        p.persist("leer", ByteArray(0))
        p.persist("riesig", ByteArray(LogoPlatte.MAX_EINZEL + 1))
        assertNull(p.fetchOrGet("leer"))
        assertNull(p.fetchOrGet("riesig"))
        assertEquals(0L, p.sizeBytes())
    }

    @Test fun version084KeyDiffersPerUrl() {
        assertNotEquals(LogoPlatte.identifierOf("https://a/x.png"), LogoPlatte.identifierOf("https://a/x.jpg"))
        assertEquals(LogoPlatte.identifierOf("https://a/x.png"), LogoPlatte.identifierOf("https://a/x.png"))
        assertEquals(32, LogoPlatte.identifierOf("x").length)
    }
}
