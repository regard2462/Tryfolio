package app.tryfolio.engine

import org.junit.Assert.*
import org.junit.Test

class Fassung068QuellenTest {

    // https and http with host name are valid, whitespace at the edge is removed.
    @Test fun adresseNimmtWebLinks() {
        assertEquals("https://www.destatis.de/DE", WissenQuellen.adresse("https://www.destatis.de/DE"))
        assertEquals("http://example.org", WissenQuellen.adresse("http://example.org"))
        assertEquals("https://example.org/a", WissenQuellen.adresse("  https://example.org/a \n"))
    }

    // Foreign schemes, missing host name, spaces and null are rejected.
    @Test fun adresseLehntUngueltigesAb() {
        assertNull(WissenQuellen.adresse("javascript:alert(1)"))
        assertNull(WissenQuellen.adresse("ftp://x.de"))
        assertNull(WissenQuellen.adresse("https://"))
        assertNull(WissenQuellen.adresse("https://example.org/a b"))
        assertNull(WissenQuellen.adresse(null))
    }

    // Provider without www. and without port, lowercase.
    @Test fun anbieterLiefertRechnernamen() {
        assertEquals("destatis.de", WissenQuellen.anbieter("https://www.destatis.de/DE/Presse"))
        assertEquals("pages.stern.nyu.edu", WissenQuellen.anbieter("https://pages.stern.nyu.edu:443/~adamodar"))
    }

    // Long titles end at 300 characters at the latest and without an appended character.
    @Test fun titelKuerztLange() {
        val lang = "wort ".repeat(200)
        val t = WissenQuellen.titel(lang)
        assertTrue(t.length <= 300)
        assertFalse(t.endsWith("…"))
        assertTrue(t.endsWith("wort"))
    }

    // Line breaks and multiple whitespace become a single space.
    @Test fun titelFaltetUmbrueche() {
        assertEquals("Erste Zeile zweite Zeile", WissenQuellen.titel("  Erste\nZeile \r\n  zweite   Zeile "))
        assertEquals("", WissenQuellen.titel(null))
    }
}
