package app.tryfolio.desktop

import app.tryfolio.plattform.Artikel
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Der Lesemodus am Rechner umgeht keine Bezahlschranke: Seiten, die sich als nicht frei zugaenglich melden, und
// versteckter Text bleiben unberuehrt, JSON-LD wird nicht als Textquelle gelesen.
class ArtikelBezahlschrankeTest {
    private val a = "a".repeat(60)
    private val b = "b".repeat(60)
    private val c = "c".repeat(60)

    @Test fun freierArtikelWirdGelesen() {
        val doc = Jsoup.parse("<article><p>$a</p><p>$b</p></article>")
        assertEquals(2, Artikel.absaetze(doc).size)
    }

    @Test fun nichtFreiLiefertNichts() {
        val ld = """<script type="application/ld+json">{"@type":"NewsArticle","isAccessibleForFree":false,"articleBody":"$c"}</script>"""
        val doc = Jsoup.parse("<html><head>$ld</head><body><article><p>$a</p><p>$b</p></article></body></html>")
        assertTrue(Artikel.bezahlt(doc))
        assertTrue(Artikel.absaetze(doc).isEmpty())
        val text = Jsoup.parse("<head><script type=\"application/ld+json\">{\"isAccessibleForFree\":\"False\"}</script></head><body><article><p>$a</p><p>$b</p></article></body>")
        assertTrue(Artikel.absaetze(text).isEmpty())
    }

    @Test fun freiMarkierterArtikelBleibtLesbar() {
        val ld = """<script type="application/ld+json">{"@type":"NewsArticle","isAccessibleForFree":true}</script>"""
        val doc = Jsoup.parse("<html><head>$ld</head><body><article><p>$a</p><p>$b</p></article></body></html>")
        assertEquals(2, Artikel.absaetze(doc).size)
    }

    @Test fun versteckterTextWirdNichtGelesen() {
        val doc = Jsoup.parse("<article><p>$a</p><p>$b</p><div class=\"paywall-text\"><p>$c</p></div><p style=\"display:none\">${c}x</p><p hidden>${c}y</p></article>")
        assertEquals(listOf(a, b), Artikel.absaetze(doc))
    }
}
