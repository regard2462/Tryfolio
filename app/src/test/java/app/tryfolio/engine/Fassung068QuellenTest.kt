package app.tryfolio.engine

import org.junit.Assert.*
import org.junit.Test

class Fassung068QuellenTest {

    // https and http with host name are valid, whitespace at the edge is removed.
    @Test fun urlAcceptsWebLinks() {
        assertEquals("https://www.destatis.de/DE", WissenQuellen.addressFrom("https://www.destatis.de/DE"))
        assertEquals("http://example.org", WissenQuellen.addressFrom("http://example.org"))
        assertEquals("https://example.org/a", WissenQuellen.addressFrom("  https://example.org/a \n"))
    }

    // Foreign schemes, missing host name, spaces and null are rejected.
    @Test fun urlRejectsInvalid() {
        assertNull(WissenQuellen.addressFrom("javascript:alert(1)"))
        assertNull(WissenQuellen.addressFrom("ftp://x.de"))
        assertNull(WissenQuellen.addressFrom("https://"))
        assertNull(WissenQuellen.addressFrom("https://example.org/a b"))
        assertNull(WissenQuellen.addressFrom(null))
    }

    // Provider without www. and without port, lowercase.
    @Test fun providerReturnsHostName() {
        assertEquals("destatis.de", WissenQuellen.fundProvider("https://www.destatis.de/DE/Presse"))
        assertEquals("pages.stern.nyu.edu", WissenQuellen.fundProvider("https://pages.stern.nyu.edu:443/~adamodar"))
    }

    // Long titles end at 300 characters at the latest and without an appended character.
    @Test fun titleShortensLongOnes() {
        val lang = "wort ".repeat(200)
        val t = WissenQuellen.titleOf(lang)
        assertTrue(t.length <= 300)
        assertFalse(t.endsWith("…"))
        assertTrue(t.endsWith("wort"))
    }

    // Line breaks and multiple whitespace become a single space.
    @Test fun titleFoldsLineBreaks() {
        assertEquals("Erste Zeile zweite Zeile", WissenQuellen.titleOf("  Erste\nZeile \r\n  zweite   Zeile "))
        assertEquals("", WissenQuellen.titleOf(null))
    }
}
