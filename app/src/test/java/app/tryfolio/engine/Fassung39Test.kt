package app.tryfolio.engine

import app.tryfolio.market.Aktualisierung
import app.tryfolio.market.Handelstage
import app.tryfolio.market.Kongress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Check for new versions: response from GitHub, comparison, when asked and when reported. Plus the
// calendar of a person's reported transactions. All transactions are made up.
class Fassung39Test {

    private fun answerFor(tag: String, draft: Boolean = false, pre: Boolean = false) = """
        {"url":"https://api.github.com/repositories/1/releases/1","tag_name":"$tag","name":"Tryfolio",
         "html_url":"https://github.com/beispiel/Tryfolio/releases/tag/$tag","draft":$draft,"prerelease":$pre,
         "published_at":"2026-10-17T15:22:03Z","assets":[{"name":"tryfolio-debug.apk","size":1}]}
    """.trimIndent()

    @Test
    fun parseResponse() {
        val n = Aktualisierung.readFrom(answerFor("v3.10"))
        assertNotNull(n)
        assertEquals("3.10", n!!.fassung)
        assertEquals("https://github.com/beispiel/Tryfolio/releases/tag/v3.10", n.link)
        assertNull(Aktualisierung.readFrom(answerFor("v4.0", draft = true)))
        assertNull(Aktualisierung.readFrom(answerFor("v4.0", pre = true)))
        assertNull(Aktualisierung.readFrom(answerFor("neu")))
        assertNull(Aktualisierung.readFrom("""{"message":"Not Found","documentation_url":"https://docs.github.com"}"""))
        assertNull(Aktualisierung.readFrom("kein json"))
        // Foreign links do not end up in the notification
        assertNull(Aktualisierung.readFrom(answerFor("v3.10").replace("https://github.com/", "https://example.org/")))
    }

    @Test
    fun comparesVersions() {
        assertTrue(Aktualisierung.isNewerVersion("3.10", "3.9"))
        assertTrue(Aktualisierung.isNewerVersion("3.9.1", "3.9"))
        assertTrue(Aktualisierung.isNewerVersion("4.0", "3.9"))
        assertFalse(Aktualisierung.isNewerVersion("3.9", "3.9"))
        assertFalse(Aktualisierung.isNewerVersion("3.9.0", "3.9"))
        assertFalse(Aktualisierung.isNewerVersion("3.8", "3.9"))
        assertFalse(Aktualisierung.isNewerVersion("", "3.9"))
        assertFalse(Aktualisierung.isNewerVersion("3.x", "3.9"))
        assertTrue(Aktualisierung.isNewerVersion("3.10-beta", "3.9"))
    }

    @Test
    fun onceADay() {
        val h = 3_600_000L
        val t = 1_800_000_000_000L
        assertTrue(Aktualisierung.dueOnes(t, 0L, false))
        assertFalse(Aktualisierung.dueOnes(t, t - 23 * h, true))
        assertTrue(Aktualisierung.dueOnes(t, t - 24 * h, true))
        // without network again after an hour
        assertFalse(Aktualisierung.dueOnes(t, t - h / 2, false))
        assertTrue(Aktualisierung.dueOnes(t, t - h, false))
        // Clock set back
        assertTrue(Aktualisierung.dueOnes(t, t + 5 * h, true))
    }

    @Test
    fun reportsEveryVersionOnce() {
        val neu = Aktualisierung.Neu("3.10", "https://github.com/x/y/releases/tag/v3.10")
        val erst = Aktualisierung.evaluate(neu, "3.9", "", hinweis = true)
        assertEquals("3.10", erst.fassung)
        assertTrue(erst.melden)
        assertFalse(Aktualisierung.evaluate(neu, "3.9", "3.10", hinweis = true).melden)
        // Switched off: visible in the profile, but no notification
        val aus = Aktualisierung.evaluate(neu, "3.9", "", hinweis = false)
        assertEquals("3.10", aus.fassung)
        assertFalse(aus.melden)
        // Same or older version and no response give nothing
        assertEquals("", Aktualisierung.evaluate(Aktualisierung.Neu("3.9", neu.link), "3.9", "", true).fassung)
        assertEquals("", Aktualisierung.evaluate(null, "3.9", "", true).fassung)
    }

    @Test
    fun versionMatchesTheBuild() {
        val wurzel = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/build.gradle.kts").isFile }
        val app = File(wurzel, "app/build.gradle.kts").readText()
        val desktop = File(wurzel, "desktop/build.gradle.kts").readText()
        assertTrue(app.contains("versionName = \"${Aktualisierung.FASSUNG}\""))
        assertTrue(desktop.contains("tryfolioVersion = \"${Aktualisierung.FASSUNG}.0\""))
    }

    private fun g(tag: String, art: Kongress.Art, von: Long, bis: Long?, kuerzel: String? = "AAA") =
        Kongress.Geschaeft("", "Wert $kuerzel", kuerzel, "ST", art, java.time.LocalDate.parse(tag).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), 0L, von, bis)

    @Test
    fun businessCalendar() {
        val liste = listOf(
            g("2026-07-01", Kongress.Art.VERKAUF, 1_001, 15_000),
            g("2026-07-01", Kongress.Art.KAUF, 15_001, 50_000, "BBB"),
            g("2026-07-01", Kongress.Art.KAUF, 1_001, 15_000, "CCC"),
            g("2026-07-31", Kongress.Art.TEILVERKAUF, 50_001, 100_000),
            g("2026-07-31", Kongress.Art.TAUSCH, 1_001, 15_000),
            g("2025-03-14", Kongress.Art.KAUF, 5_000_001, null),
        )
        val tage = Handelstage.daysOf(liste)
        assertEquals(3, tage.size)
        val erster = tage.getValue(java.time.LocalDate.parse("2026-07-01"))
        // Purchases before sales, the largest first
        assertEquals(listOf("BBB", "CCC", "AAA"), erster.geschaefte.map { it.kuerzel })
        assertEquals(2, erster.kaeufe)
        assertEquals(1, erster.verkaeufe)
        assertEquals(32_500.5 + 8_000.5, erster.kaufSumme, 1e-6)
        assertTrue(erster.netto > 0)
        val letzter = tage.getValue(java.time.LocalDate.parse("2026-07-31"))
        assertTrue(letzter.netto < 0)
        // Exchange counts as a transaction, but neither as purchase nor as sale
        assertEquals(2, letzter.geschaefte.size)
        assertEquals(1, letzter.verkaeufe)
        val juli = Handelstage.monthOf(tage, java.time.YearMonth.of(2026, 7))
        assertEquals(5, juli.geschaefte)
        assertEquals(2, juli.tage)
        assertEquals(2, juli.kaeufe)
        assertEquals(2, juli.verkaeufe)
        // Over 5 million counts with the lower bound
        assertEquals(5_000_001.0, Handelstage.monthOf(tage, java.time.YearMonth.of(2025, 3)).kaufSumme, 1e-6)
        assertEquals(java.time.YearMonth.of(2025, 3)..java.time.YearMonth.of(2026, 7), Handelstage.spreadOf(tage, java.time.YearMonth.of(2026, 10)))
        assertEquals(java.time.YearMonth.of(2026, 10)..java.time.YearMonth.of(2026, 10), Handelstage.spreadOf(emptyMap(), java.time.YearMonth.of(2026, 10)))
    }
}
