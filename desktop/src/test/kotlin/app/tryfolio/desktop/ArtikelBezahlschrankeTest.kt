package app.tryfolio.desktop

import app.tryfolio.plattform.Artikel
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The reading mode on the computer circumvents no paywall: pages that declare themselves not freely accessible and
// hidden text remain untouched, JSON-LD is not read as a text source.
class ArtikelBezahlschrankeTest {
    private val a = "a".repeat(60)
    private val b = "b".repeat(60)
    private val c = "c".repeat(60)

    @Test fun freeArticleIsRead() {
        val doc = Jsoup.parse("<article><p>$a</p><p>$b</p></article>")
        assertEquals(2, Artikel.paragraphsOf(doc).size)
    }

    @Test fun paidContentYieldsNothing() {
        val ld = """<script type="application/ld+json">{"@type":"NewsArticle","isAccessibleForFree":false,"articleBody":"$c"}</script>"""
        val doc = Jsoup.parse("<html><head>$ld</head><body><article><p>$a</p><p>$b</p></article></body></html>")
        assertTrue(Artikel.isPaywalled(doc))
        assertTrue(Artikel.paragraphsOf(doc).isEmpty())
        val text = Jsoup.parse("<head><script type=\"application/ld+json\">{\"isAccessibleForFree\":\"False\"}</script></head><body><article><p>$a</p><p>$b</p></article></body>")
        assertTrue(Artikel.paragraphsOf(text).isEmpty())
    }

    @Test fun articleMarkedFreeStaysReadable() {
        val ld = """<script type="application/ld+json">{"@type":"NewsArticle","isAccessibleForFree":true}</script>"""
        val doc = Jsoup.parse("<html><head>$ld</head><body><article><p>$a</p><p>$b</p></article></body></html>")
        assertEquals(2, Artikel.paragraphsOf(doc).size)
    }

    @Test fun hiddenTextIsNotRead() {
        val doc = Jsoup.parse("<article><p>$a</p><p>$b</p><div class=\"paywall-text\"><p>$c</p></div><p style=\"display:none\">${c}x</p><p hidden>${c}y</p></article>")
        assertEquals(listOf(a, b), Artikel.paragraphsOf(doc))
    }
}
