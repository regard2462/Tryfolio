package app.tryfolio.engine

import app.tryfolio.engine.RedditAuswertung.Beitrag
import app.tryfolio.i18n.KiForenTexte
import app.tryfolio.market.ArcticShiftApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// tile „KI-Foren“ (AI forums): detection of the stocks with counterexamples, activity, tone, fetch address and response excerpt. The excerpt in
// kiforen/arctic_ki_forum.json has keys and types of a real response of the archive interface (test fetch 17.11.2026,
// shortened to the fields read); titles and texts are invented. No network.
class Fassung081KiForenTest {
    private val tag = KiForen.TAG

    private fun excerptOf(): String =
        javaClass.classLoader!!.getResourceAsStream("kiforen/arctic_ki_forum.json")!!.readBytes().decodeToString()

    @Test fun detectsStocks() {
        assertEquals(setOf("NVDA"), KiForen.recognize("Nvidia earnings tomorrow"))
        assertEquals(setOf("AMD"), KiForen.recognize("amd gpus are cheaper now"))
        assertEquals(setOf("AMD"), KiForen.recognize("\$AMD to the moon"))
        assertEquals(setOf("TSM", "ASML"), KiForen.recognize("TSMC and ASML set the pace"))
        assertEquals(setOf("TSM"), KiForen.recognize("Taiwan Semiconductor is the bottleneck"))
        assertEquals(setOf("META"), KiForen.recognize("Meta Platforms raised capex"))
        assertEquals(setOf("META"), KiForen.recognize("Meta's capex guidance"))
        assertEquals(setOf("META"), KiForen.recognize("Meta stock is up"))
        assertEquals(setOf("META"), KiForen.recognize("bought \$META"))
        assertEquals(setOf("ARM"), KiForen.recognize("Arm Holdings reports"))
        assertEquals(setOf("ARM"), KiForen.recognize("\$ARM breaks out"))
        assertEquals(setOf("ARM"), KiForen.recognize("Arm stock jumped"))
        assertEquals(setOf("SMCI"), KiForen.recognize("Super Micro and supermicro servers"))
        assertEquals(setOf("GOOGL"), KiForen.recognize("Google announced a new model"))
        assertEquals(setOf("GOOGL"), KiForen.recognize("Alphabet earnings"))
        assertEquals(setOf("MU"), KiForen.recognize("Micron Technology memory prices"))
        assertEquals(setOf("MU"), KiForen.recognize("Micron beat estimates"))
        assertEquals(setOf("AMZN"), KiForen.recognize("Amazon builds a new data center"))
        assertEquals(setOf("PLTR", "SMCI"), KiForen.recognize("Palantir and SMCI"))
        assertEquals(setOf("AAPL"), KiForen.recognize("Apple stock after the event"))
        assertEquals(setOf("ORCL"), KiForen.recognize("Oracle Cloud contract"))
        assertEquals(setOf("NVDA"), KiForen.recognize("Nvidia Tesla T4 GPU"))
    }

    @Test fun counterExamples() {
        val keine = listOf(
            "Meta analysis of quantization benchmarks", "the meta in this game is shifting", "Meta is a word here",
            "broken ARM after the fall", "ARM CPUs run it fine", "my arm hurts", "the arm of the robot",
            "Amazon rainforest and river basin", "apple pie recipe", "Apple Silicon runs it", "Oracle of Delphi",
            "5 micron precision", "intel gathering report", "google it yourself", "Nikola Tesla and the coil",
            "Tesla P40 vs 3090 for inference", "Tesla V100 16GB cheap", "Tesla cards on eBay",
            "AI agents and LLMs", "now is the time", "alphabet soup",
        )
        for (t in keine) assertEquals(t, emptySet<String>(), KiForen.recognize(t))
    }

    @Test fun toneWithMarketContext() {
        fun b(titel: String, text: String = "", sub: String = "OpenAI") = Beitrag("x", titel, text, sub, 0, 0, 0L, "")
        assertEquals(1, KiForen.toneOf(b("Nvidia stock is bullish after the rally")))
        assertEquals(-1, KiForen.toneOf(b("The AI bubble will crash, stocks look overvalued")))
        assertEquals(0, KiForen.toneOf(b("I will buy a used 3090 to run llama")))
        assertEquals(0, KiForen.toneOf(b("Bullish and worried about Nvidia stock")))
        assertEquals(0, KiForen.toneOf(b("Nvidia driver crash on Linux")))
        assertEquals(0, KiForen.toneOf(b("Should I buy a 5090 for Nvidia work")))
        assertEquals(0, KiForen.toneOf(b("Strong record numbers for this Nvidia model")))
        assertEquals(1, KiForen.toneOf(b("bought more today", sub = "NVDA_Stock")))
        assertEquals(0, KiForen.toneOf(b("Model release crash course")))
    }

    @Test fun timeAsIso() {
        assertEquals("1970-01-01T00:00:00Z", KiForen.iso(0L))
        assertEquals("2023-11-14T22:13:20Z", KiForen.iso(1_700_000_000_000L))
        assertEquals("2000-02-29T00:00:00Z", KiForen.iso(951_782_400_000L))
        assertEquals("2026-11-17T12:00:00Z", KiForen.iso(1_794_916_800_000L))
    }

    @Test fun urlAndExcerpt() {
        val u = ArcticShiftApi.newPostsUrl("LocalLLaMA")
        assertEquals("https://arctic-shift.photon-reddit.com/api/posts/search?subreddit=LocalLLaMA&limit=100&sort=desc", u)
        assertTrue(ArcticShiftApi.newPostsUrl("OpenAI", 1_700_000_000_000L).endsWith("&before=2023-11-14T22:13:21Z"))
        val text = excerptOf()
        assertEquals(5, ArcticShiftApi.rawPostCount(text))
        assertEquals(1794589200_000L, ArcticShiftApi.oldestPostMillis(text))
        assertNull(ArcticShiftApi.oldestPostMillis("kein json"))
        val l = ArcticShiftApi.parsePosts(text)!!
        // pinned and over-18 are dropped
        assertEquals(listOf("1k0aaa", "1k0bbb", "1k0eee"), l.map { it.id })
        assertEquals(setOf("NVDA", "TSM"), KiForen.recognize(l[0].titel + "\n" + l[0].text))
        assertEquals(emptySet<String>(), KiForen.recognize(l[1].titel + "\n" + l[1].text))
        assertEquals(setOf("PLTR", "SMCI"), KiForen.recognize(l[2].titel + "\n" + l[2].text))
        assertEquals(listOf(0, 0, -1), l.map(KiForen::toneOf))
    }

    // forum A is fully covered: 20 posts in 24 hours against 10 per day before. Forum B is cut off at 1.5 days.
    private fun contributionOf(id: String, titel: String, sub: String, zeit: Long, komm: Int = 2) = Beitrag(id, titel, "", sub, 0, komm, zeit, "")

    private fun forumA(jetzt: Long): KiForen.SubAbruf {
        val l = ArrayList<Beitrag>()
        for (i in 0 until 14) {
            val n = if (i == 0) 20 else 10
            val pos = Math.round(n * 0.7).toInt()
            for (j in 0 until n) {
                val titel = if (i >= 7) "Local model question" else if (j < pos) "Nvidia stock bullish rally" else "AI bubble crash stock"
                l.add(contributionOf("a${i}_$j", titel, "OpenAI", jetzt - i * tag - (j + 1) * 60_000L))
            }
        }
        return KiForen.SubAbruf("OpenAI", l, false)
    }

    private fun forumB(jetzt: Long): KiForen.SubAbruf {
        val l = ArrayList<Beitrag>()
        for (j in 0 until 4) l.add(contributionOf("b0_$j", "Local model question", "ChatGPT", jetzt - (j + 1) * 3_600_000L))
        for (j in 0 until 3) l.add(contributionOf("b1_$j", "Local model question", "ChatGPT", jetzt - tag - j * 3_600_000L - 3_600_000L))
        l.add(contributionOf("b1_old", "Local model question", "ChatGPT", jetzt - tag * 3 / 2))
        return KiForen.SubAbruf("ChatGPT", l, true)
    }

    @Test fun activityAndMentions() {
        val jetzt = 100 * tag
        val e = KiForen.evaluate(listOf(forumA(jetzt), forumB(jetzt)), jetzt)!!
        val a = e.subs.first { it.sub == "OpenAI" }
        assertEquals(20, a.beitraege24)
        assertEquals(20 + 6 * 10, a.beitraege7)
        assertEquals(40, a.kommentare24)
        assertEquals(10.0, a.schnitt!!, 1e-9)
        assertEquals(1.0, a.aktivitaet!!, 1e-9)
        assertTrue(a.tag24Voll && a.tage7Voll)
        val b = e.subs.first { it.sub == "ChatGPT" }
        assertEquals(4, b.beitraege24)
        assertTrue(b.tag24Voll)
        assertTrue(!b.tage7Voll)
        // fewer than two fully covered previous days: no comparison
        assertNull(b.schnitt)
        assertNull(b.aktivitaet)
        assertEquals(24, e.beitraege24)
        assertTrue(!e.tage7Voll)
        // overall comparison only with forums that have an average
        assertEquals(1.0, e.aktivitaet!!, 1e-9)
        val nv = e.nennungen.first { it.symbol == "NVDA" }
        assertEquals(14, nv.h24)
        assertEquals(14 + 6 * 7, nv.t7)
        assertEquals("Nvidia", nv.name)
        assertEquals(1, e.nennungen.size)
    }

    @Test fun toneAndHistory() {
        val jetzt = 100 * tag
        val e = KiForen.evaluate(listOf(forumA(jetzt), forumB(jetzt)), jetzt)!!
        val bar = e.barometer!!
        // 70 % confident posts, posts without stock reference do not count
        assertEquals(70.0, bar.wert, 0.5)
        assertEquals(Stimmungsbarometer.Stufe.GIER, bar.stufe)
        assertEquals(e.mitTon, 14 + 6 + 6 * 10)
        // one point per day with at least eight posts with tone, the older days have none
        assertEquals(7, bar.verlauf.size)
        assertEquals(jetzt, bar.verlauf.last().first)
        assertTrue(bar.verlauf.all { it.second in 69.0..71.0 })
        assertEquals(jetzt - 6 * tag, bar.verlauf.first().first)
    }

    @Test fun tooLittleToneAndEmpty() {
        val jetzt = 100 * tag
        val wenig = KiForen.SubAbruf("OpenAI", (0 until 5).map { contributionOf("w$it", "Nvidia stock bullish", "OpenAI", jetzt - it * 60_000L - 60_000L) }, false)
        val e = KiForen.evaluate(listOf(wenig), jetzt)!!
        assertNull(e.barometer)
        assertEquals(5, e.mitTon)
        assertNotNull(e.nennungen.firstOrNull())
        assertNull(KiForen.evaluate(listOf(KiForen.SubAbruf("OpenAI", emptyList(), false)), jetzt))
        assertNull(KiForen.evaluate(emptyList(), jetzt))
    }

    @Test fun duplicateAndOldPosts() {
        val jetzt = 100 * tag
        val a = KiForen.SubAbruf(
            "OpenAI",
            listOf(
                contributionOf("d1", "Nvidia news", "OpenAI", jetzt - 1_000L), contributionOf("d1", "Nvidia news", "OpenAI", jetzt - 1_000L),
                contributionOf("alt", "Nvidia old", "OpenAI", jetzt - 20 * tag),
            ),
            false,
        )
        val e = KiForen.evaluate(listOf(a), jetzt)!!
        assertEquals(1, e.subs[0].beitraege24)
        assertEquals(1, e.nennungen.single().t7)
    }

    @Test fun forums() {
        assertEquals(8, KiForen.SUBS.size)
        assertEquals(KiForen.SUBS.size, KiForen.SUBS.toSet().size)
    }

    @Test fun textsInBothLanguages() {
        assertEquals(KiForenTexte.keyOf(true), KiForenTexte.keyOf(false))
        for (deutsch in listOf(true, false)) for (k in KiForenTexte.keyOf(deutsch)) {
            val t = KiForenTexte.text(deutsch, k, "1", "2")
            assertTrue(k, t.isNotBlank())
            assertTrue(k, !t.contains('—') && !t.contains('–') && !t.contains(';') && !t.contains('?') && !t.contains("{0}") && !t.contains("{1}"))
        }
        assertEquals("KI-Foren", KiForenTexte.text(true, "kachel"))
        assertEquals("AI forums", KiForenTexte.text(false, "kachel"))
    }
}
