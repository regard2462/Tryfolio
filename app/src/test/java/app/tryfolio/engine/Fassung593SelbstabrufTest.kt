package app.tryfolio.engine

import app.tryfolio.market.RegisterImportWelt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.93: files of the self-fetch. passt/stabil for the folder watching on the desktop, dateiname and
// dataUrl for the download of the app browser, downloadFolderFromXdg for the localized downloads folder and
// the source list without NGX.
class Fassung593SelbstabrufTest {

    @Test fun fileMatchesTheSource() {
        assertTrue(SelbstabrufDatei.fitsTo("PncPubbl.xlsx", listOf("xlsx"), "pncpubbl"))
        assertTrue(SelbstabrufDatei.fitsTo("pncpubbl20261026.xlsx", listOf("xlsx"), "pncpubbl"))
        assertFalse(SelbstabrufDatei.fitsTo("bericht.pdf", listOf("xlsx"), "pncpubbl"))
        // Partial files of the browser and hidden files never count
        assertFalse(SelbstabrufDatei.fitsTo("x.pdf.crdownload", listOf("pdf"), ""))
        assertFalse(SelbstabrufDatei.fitsTo("x.pdf.part", listOf("pdf"), ""))
        assertFalse(SelbstabrufDatei.fitsTo("a.tmp", listOf("pdf", "tmp"), ""))
        assertFalse(SelbstabrufDatei.fitsTo(".hidden.pdf", listOf("pdf"), ""))
        assertFalse(SelbstabrufDatei.fitsTo("ohnepunkt", listOf("pdf"), ""))
        // An empty pattern takes every name with a matching extension, capitals count too
        assertTrue(SelbstabrufDatei.fitsTo("Bericht.PDF", listOf("pdf"), ""))
        assertTrue(SelbstabrufDatei.fitsTo("seite.html", listOf("html", "htm"), ""))
        // Pattern must be contained in the name
        assertFalse(SelbstabrufDatei.fitsTo("andere.xlsx", listOf("xlsx"), "pncpubbl"))
    }

    @Test fun sizeIsStable() {
        assertFalse(SelbstabrufDatei.isStableSize(null, 5L))
        assertTrue(SelbstabrufDatei.isStableSize(5L, 5L))
        assertFalse(SelbstabrufDatei.isStableSize(5L, 6L))
        assertFalse(SelbstabrufDatei.isStableSize(0L, 0L))
    }

    @Test fun fileNameFromDispositionOrUrl() {
        assertEquals("PncPubbl.xlsx", SelbstabrufDatei.fileNameFor("attachment; filename=\"PncPubbl.xlsx\"", "https://x.y/f"))
        assertEquals("Bericht ä.pdf", SelbstabrufDatei.fileNameFor("attachment; filename*=UTF-8''Bericht%20%C3%A4.pdf", "https://x.y/f"))
        assertEquals("Bericht ä.pdf", SelbstabrufDatei.fileNameFor("attachment; filename*=utf-8''Bericht%20%C3%A4.pdf", "https://x.y/f"))
        // The simple filename= ends before semicolon and quotation marks
        assertEquals("a", SelbstabrufDatei.fileNameFor("attachment; filename=\"a;b.pdf\"", "https://x.y/f"))
        assertEquals("datei.pdf", SelbstabrufDatei.fileNameFor(null, "https://x.y/a/b/datei.pdf?x=1"))
        assertEquals("datei.pdf", SelbstabrufDatei.fileNameFor(null, "https://x.y/a/b/datei.pdf#anker"))
        assertEquals("download", SelbstabrufDatei.fileNameFor(null, "blob:https://x/123"))
        assertEquals("download", SelbstabrufDatei.fileNameFor(null, "data:text/plain,x"))
        assertEquals("download", SelbstabrufDatei.fileNameFor("attachment", "https://x.y/"))
        assertEquals("download", SelbstabrufDatei.fileNameFor("   ", "https://x.y/"))
        // Long names are limited to 120 characters
        assertEquals(120, SelbstabrufDatei.fileNameFor("attachment; filename=\"" + "l".repeat(200) + ".pdf\"", "https://x.y/").length)
    }

    @Test fun decodeDataUrl() {
        assertEquals("Hallo", String(SelbstabrufDatei.dataUrl("data:text/plain;base64,SGFsbG8=")!!))
        assertEquals("a,b", String(SelbstabrufDatei.dataUrl("data:text/csv,a%2Cb")!!))
        // A plus in the non-base64 part stays a plus
        assertEquals("a+b", String(SelbstabrufDatei.dataUrl("data:text/csv,a+b")!!))
        assertNull(SelbstabrufDatei.dataUrl("data:text/plain"))
        assertNull(SelbstabrufDatei.dataUrl("data:text/plain;base64,!!!"))
        assertNull(SelbstabrufDatei.dataUrl("https://x.y/f"))
    }

    @Test fun downloadsFolderFromXdg() {
        assertEquals("/home/u/Herunterladen", SelbstabrufDatei.downloadFolderFromXdg("XDG_DOWNLOAD_DIR=\"\$HOME/Herunterladen\"\n", "/home/u"))
        assertEquals("/home/u/Downloads", SelbstabrufDatei.downloadFolderFromXdg("XDG_DOWNLOAD_DIR=/home/u/Downloads\n", "/home/u"))
        assertNull(SelbstabrufDatei.downloadFolderFromXdg("XDG_DESKTOP_DIR=\"\$HOME/Schreibtisch\"\n", "/home/u"))
        assertNull(SelbstabrufDatei.downloadFolderFromXdg("", "/home/u"))
    }

    @Test fun sourcesWithoutNgx() {
        assertEquals(11, RegisterImportWelt.QUELLEN.size)
        assertTrue(RegisterImportWelt.QUELLEN.none { it.id == "ngx" })
        assertEquals(RegisterImportWelt.QUELLEN.size, RegisterImportWelt.QUELLEN.map { it.id }.distinct().size)
        assertTrue(RegisterImportWelt.QUELLEN.all { it.endungen.isNotEmpty() })
        val consob = RegisterImportWelt.QUELLEN.first { it.id == "consob" }
        assertEquals(listOf("xlsx"), consob.endungen)
        assertEquals("pncpubbl", consob.muster)
        assertTrue("html" in RegisterImportWelt.QUELLEN.first { it.id == "kw" }.endungen)
        assertTrue(RegisterImportWelt.QUELLEN.none { it.id == "qse" })
        assertEquals(RegisterImportWelt.CONSOB_DATEI, consob.url)
        assertEquals("leerverkaeufe", RegisterImportWelt.QUELLEN.first { it.id == "bund" }.muster)
        assertEquals(listOf("pdf"), RegisterImportWelt.QUELLEN.first { it.id == "mt" }.endungen)
    }
}
