package app.tryfolio.engine

import app.tryfolio.market.EuInsider
import app.tryfolio.market.Nahestehend
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Aus keiner mitgelieferten Datei lassen sich Indexstaende, normierte Indexreihen oder Jahresrenditen eines Index
// zuruecklesen; die App holt die Kursreihe selbst. Dazu die Rechnung der Linie Halten und die Namen von Angehoerigen.
class Fassung085DateienTest {

    private fun asset(name: String): File =
        listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }

    private fun json(name: String): JsonObject = Json.parseToJsonElement(asset(name).readText(Charsets.UTF_8)).jsonObject

    @Test fun warnRueckblickTraegtKeineNormierteIndexreihe() {
        val d = json("indikatoren/warnzeichen_rueckblick.json")
        val indizes = d["indizes"]!!.jsonArray.map { it.jsonObject }
        assertEquals(3, indizes.size)
        for (ix in indizes) {
            assertTrue(ix.containsKey("kurvenTage"))
            assertTrue("indizes[] ohne halten", !ix.containsKey("halten"))
            // Die Strategiekurve steht nicht in der Datei: je Zeichen nur der Beginn und die Wechsel zwischen Index und Bargeld
            for (z in ix["zeichen"]!!.jsonArray.map { it.jsonObject }) {
                assertTrue("zeichen[] ohne kurve", !z.containsKey("kurve"))
                val folgen = z["folgen"]
                if (folgen != null && folgen !is kotlinx.serialization.json.JsonNull) {
                    assertEquals(folgen.jsonObject["wechsel"]!!.jsonPrimitive.content.toInt(), z["lagen"]!!.jsonArray.size)
                }
            }
            // hoch und tief sind Tage seit 1970, keine Staende: ganze Zahlen im Bereich der Handelstage
            for (e in ix["ereignisse"]!!.jsonArray.map { it.jsonObject }) {
                assertTrue(e["hoch"]!!.jsonPrimitive.content.toLong() in -16000L..30000L)
                assertTrue(e["tief"]!!.jsonPrimitive.content.toLong() in -16000L..30000L)
            }
        }
        assertNotNull(WarnRueckblick.lesen(asset("indikatoren/warnzeichen_rueckblick.json").readText(Charsets.UTF_8)))
    }

    @Test fun finderRueckblickTraegtKeineWerteDerIndizes() {
        val d = json("indikatoren/finder_rueckblick.json")
        for (j in d["jahre"]!!.jsonArray.map { it.jsonObject }) assertTrue(!j.containsKey("spx") && !j.containsKey("msci"))
        val halten = d["haltenHeute"]!!.jsonObject
        assertTrue(!halten.containsKey("spx") && !halten.containsKey("msci"))
        assertTrue(halten.containsKey("top20"))
        for (k in d["risiko"]!!.jsonObject["krisen"]!!.jsonArray.map { it.jsonObject }) {
            assertTrue(!k.containsKey("spx") && !k.containsKey("msci"))
            assertTrue(k.containsKey("top20"))
        }
        // Die Datei bleibt lesbar; die Werte der Indizes fehlen, bis die App sie rechnet
        val g = FinderRueckblickMessung.lesen(asset("indikatoren/finder_rueckblick.json").readText(Charsets.UTF_8))!!
        assertNull(g.haltenHeute!!.spx)
        assertTrue(g.risiko!!.krisen.isNotEmpty() && g.risiko!!.krisen.all { it.spx == null && it.msci == null })
        // Der Bauer schreibt die Felder nicht: Schreiben und Lesen verliert sie
        val mit = g.copy(haltenHeute = g.haltenHeute!!.copy(spx = 1.0, msci = 2.0))
        val text = FinderRueckblickMessung.schreiben(mit)
        assertTrue(!text.contains("\"spx\": 1.0") && !text.contains("\"msci\": 2.0"))
    }

    private fun kerzen(start: java.time.LocalDate, tage: Int, kurs: (Int) -> Double): List<app.tryfolio.data.Candle> =
        (0 until tage).map { i -> kurs(i).let { app.tryfolio.data.Candle(start.plusDays(i.toLong()).toEpochDay() * 86_400_000L, it, it, it, it) } }

    @Test fun finderIndexWerteWerdenAusDenKursreihenGerechnet() {
        val start = java.time.LocalDate.of(2019, 12, 1)
        // S&P 500: flach, Einbruch um 30 % von Mitte Februar bis Ende Maerz 2020, danach Erholung; MSCI World steigt gleichmaessig
        val einbruch = java.time.LocalDate.of(2020, 2, 19).toEpochDay() - start.toEpochDay()
        val tief = java.time.LocalDate.of(2020, 3, 23).toEpochDay() - start.toEpochDay()
        val spx = kerzen(start, 500) { i -> if (i < einbruch) 100.0 else if (i <= tief) 100.0 - 30.0 * (i - einbruch) / (tief - einbruch) else minOf(110.0, 70.0 + (i - tief) * 0.5) }
        val msci = kerzen(start, 500) { i -> 100.0 + i * 0.1 }
        val stichtage = (0 until 8).map { java.time.LocalDate.of(2019, 12, 31).plusMonths(it.toLong()).let { d -> d.withDayOfMonth(d.lengthOfMonth()).toEpochDay() } }
        val abdeckung = stichtage.map { FinderRueckblickMessung.Abdeckung(FinderRueckblick.datum(it), 500, 400) }
        val krise = FinderRisiko.Krise("2020-02-19", "2020-03-23", FinderRisiko.Phase(0.25, 3))
        val datei = FinderRueckblickMessung.Datei(
            stichtage = 8, abdeckung = abdeckung, risiko = FinderRisiko.Block(krisen = listOf(krise)),
            haltenHeute = FinderRueckblickMessung.HaltenHeute("2019-12-31", "2020-06-30", 0.5, 0.3, null, null, 0.2, 20),
        )
        val m = FinderRueckblickMessung.mitIndexReihen(datei, spx, msci)
        val k = m.risiko!!.krisen.single()
        // Monatsenden: der Verlust des S&P 500 ist der groesste Rueckgang der verketteten Monatsstaende, der MSCI World faellt nie
        assertTrue(k.spx!!.verlust in 0.15..0.35)
        assertEquals(0.0, k.msci!!.verlust, 0.0)
        // Vorhandene Werte der Datei bleiben
        assertEquals(0.25, k.top20.verlust, 0.0)
        // Kaufen und halten vom Stichtag bis zum Stand der Datei: Kurs am Tag der Datei durch Kurs am Stichtag
        val kursAm = { t: java.time.LocalDate, r: List<app.tryfolio.data.Candle> -> r.last { it.t / 86_400_000L <= t.toEpochDay() }.close }
        val von = java.time.LocalDate.of(2019, 12, 31)
        val bis = java.time.LocalDate.of(2020, 6, 30)
        assertEquals(kursAm(bis, msci) / kursAm(von, msci) - 1, m.haltenHeute!!.msci!!, 1e-12)
        assertEquals(kursAm(bis, spx) / kursAm(von, spx) - 1, m.haltenHeute!!.spx!!, 1e-12)
        // Ohne Kursreihen bleibt alles leer
        val leer = FinderRueckblickMessung.mitIndexReihen(datei, emptyList(), emptyList())
        assertNull(leer.haltenHeute!!.spx)
        assertNull(leer.risiko!!.krisen.single().spx)
    }

    @Test fun weisheitenTragenKeineJahresrenditenEinesIndex() {
        val karten = json("indikatoren/weisheiten.json")["karten"]!!.jsonArray.map { it.jsonObject }
        assertTrue(karten.none { it["id"]!!.jsonPrimitive.content == "EINBAHN" })
        assertTrue("EINBAHN" in Weisheiten.LAUFZEIT_IDS)
        assertNotNull(Weisheiten.lesen(asset(Weisheiten.DATEI).readText(Charsets.UTF_8)))
    }

    // Linie Halten: Kursreihe des Index plus gleichmaessiger Zuschlag, damit das Ende zur Rendite pro Jahr der Datei passt
    @Test fun haltenKurveStartetBeiHundertUndTrifftDieRendite() {
        val start = java.time.LocalDate.of(2000, 1, 3).toEpochDay()
        val serieTage = LongArray(5000) { start + it }
        val serieKurs = DoubleArray(5000) { 50.0 * Math.pow(1.05, it / 365.25) }
        val punkte = (0 until 5000 step 63).map { (start + it).toInt() } + (start + 4999).toInt()
        val kurve = WarnRueckblick.haltenKurve(punkte, serieTage, serieKurs, 8.0)!!
        assertEquals(punkte.size, kurve.size)
        assertEquals(100.0, kurve.first(), 1e-9)
        val jahre = (punkte.last() - punkte.first()) / 365.25
        assertEquals(100.0 * Math.pow(1.08, jahre), kurve.last(), 1e-6)
        assertTrue(kurve.zipWithNext().all { it.second > it.first })
        // Ohne Dividenden (Rendite wie der Kurs): die Linie folgt dem Kurs
        val rein = WarnRueckblick.haltenKurve(punkte, serieTage, serieKurs, 5.0)!!
        assertEquals(100.0 * Math.pow(1.05, jahre), rein.last(), 1e-6)
    }

    // Der gespeicherte Insider-Stand wird ohne Zwischenbaum und ohne den ganzen Text gelesen: gleiches Ergebnis wie Lesen aus dem Text
    @Test fun secInsiderLiestAusDenBytesWieAusDemText() {
        val g = { p: String, a: String -> app.tryfolio.market.SecInsider.Geschaeft(a = a, k = "XYZ", e = "Firma {Test} ]", p = p, kauf = true, d = "2026-11-20") }
        val d = app.tryfolio.market.SecInsider.Datei(
            stand = "2026-11-20", geschaefte = listOf(g("Muster \"Max\" } ] { \\ Ä é", "1"), g("Weeks Brad", "2"), g("Leer", "3")),
            lueckeVon = "2026-11-01", lueckeBis = "2026-11-10",
        )
        val text = app.tryfolio.market.SecInsider.schreiben(d)
        assertEquals(app.tryfolio.market.SecInsider.lesen(text), app.tryfolio.market.SecInsider.lesen(text.encodeToByteArray()))
        assertEquals(d, app.tryfolio.market.SecInsider.lesen(text.encodeToByteArray()))
        // Ohne Kennzeichen (aeltere Staende): Namen werden beim Lesen in die Anzeigeform gebracht, gleich in beiden Wegen
        val roh = kotlinx.serialization.json.Json.encodeToString(app.tryfolio.market.SecInsider.Datei.serializer(), d)
        val ausBytes = app.tryfolio.market.SecInsider.lesen(roh.encodeToByteArray())!!
        assertEquals(app.tryfolio.market.SecInsider.lesen(roh), ausBytes)
        assertEquals("Brad Weeks", ausBytes.geschaefte[1].p)
        // Leere Liste und Text ohne Liste
        assertEquals(0, app.tryfolio.market.SecInsider.lesen(app.tryfolio.market.SecInsider.schreiben(d.copy(geschaefte = emptyList())).encodeToByteArray())!!.geschaefte.size)
        assertNull(app.tryfolio.market.SecInsider.lesen("kein json".encodeToByteArray()))
        // Ein Stand mit vielen Meldungen
        val a = app.tryfolio.market.SecInsider.lesen(
            app.tryfolio.market.SecInsider.schreibenBytes(d.copy(geschaefte = List(2_000) { i -> d.geschaefte[i % d.geschaefte.size].copy(a = "0001-26-%06d".format(i)) })),
        )!!
        assertEquals(2_000, a.geschaefte.size)
        // Schreiben ohne Textpuffer: dieselben Bytes wie der Text, und zurueckgelesen derselbe Stand
        val geschrieben = app.tryfolio.market.SecInsider.schreibenBytes(a)
        assertEquals(app.tryfolio.market.SecInsider.schreiben(a), geschrieben.decodeToString())
        assertEquals(a, app.tryfolio.market.SecInsider.lesen(geschrieben))
    }

    // Linie Warnung befolgen: dieselbe Rechnung wie lauf(), aber aus Kursreihe, Zinsreihe und den Wechseln der Datei
    @Test fun strategieKurveFolgtDemLaufDerDatei() {
        val start = java.time.LocalDate.of(2000, 1, 3).toEpochDay()
        val n = 3000
        val tage = LongArray(n) { start + it }
        val kurs = DoubleArray(n) { 100.0 * Math.pow(1.05, it / 365.25) * (1 + 0.1 * Math.sin(it / 40.0)) }
        val zins = DoubleArray(n) { 3.0 + 2.0 * Math.sin(it / 500.0) }
        // Zustand mit einer langen Warnung und danach kurzen, die oft wechseln
        val zustand = IntArray(n) { if ((it in 700..1200) || (it % 97 < 5 && it > 1500)) 3 else 1 }
        val ab = 126
        val l = WarnRueckblick.lauf(tage, kurs, zins, null, zustand, 3, ab)
        assertTrue(l.wechselTage.size == l.wechsel && l.wechsel > 10)
        val punkte = (ab until n step 63).map { tage[it].toInt() } + tage[n - 1].toInt()
        val rendite = (Math.pow(kurs.last() / kurs[ab], 365.25 / (tage[n - 1] - tage[ab])) - 1) * 100
        val k = WarnRueckblick.strategieKurve(punkte, tage, kurs, tage, zins, l.wechselTage, rendite)!!
        assertEquals(punkte.size, k.size)
        assertEquals(100.0, k.first(), 1e-9)
        for ((i, p) in punkte.withIndex()) {
            val soll = l.kurve[(p - tage[ab]).toInt()]
            assertEquals("Punkt $i", soll, k[i], 1e-6 * soll)
        }
        // Ohne Wechsel (nie gewarnt) folgt die Linie dem Index, mit Wechseln weicht sie ab
        val halten = WarnRueckblick.haltenKurve(punkte, tage, kurs, rendite)!!
        val ohne = WarnRueckblick.strategieKurve(punkte, tage, kurs, tage, zins, emptyList(), rendite)!!
        for (i in punkte.indices) assertEquals(halten[i], ohne[i], 1e-6 * halten[i])
        assertTrue(Math.abs(k.last() - halten.last()) > 1e-3)
        // Ohne Zinsreihe, ohne Deckung der Zinsreihe oder zu wenige Punkte: null
        assertNull(WarnRueckblick.strategieKurve(punkte, tage, kurs, LongArray(0), DoubleArray(0), l.wechselTage, rendite))
        assertNull(WarnRueckblick.strategieKurve(punkte, tage, kurs, LongArray(1) { tage[0] + 3000 }, DoubleArray(1) { 3.0 }, l.wechselTage, rendite))
        assertNull(WarnRueckblick.strategieKurve(listOf(1, 2, 3), LongArray(0), DoubleArray(0), tage, zins, emptyList(), 5.0))
        assertNull(WarnRueckblick.strategieKurve(punkte.take(2), tage, kurs, tage, zins, l.wechselTage, rendite))
    }

    // Mit Dividenden (schwankende Rendite): die Linie trifft am Ende die Rendite pro Jahr der Strategie aus der Datei und bleibt nahe am echten Lauf
    @Test fun strategieKurveTrifftDieRenditeDerStrategie() {
        val start = java.time.LocalDate.of(2000, 1, 3).toEpochDay()
        val n = 3000
        val tage = LongArray(n) { start + it }
        val kurs = DoubleArray(n) { 100.0 * Math.pow(1.05, it / 365.25) * (1 + 0.1 * Math.sin(it / 40.0)) }
        val zins = DoubleArray(n) { 3.0 + 2.0 * Math.sin(it / 500.0) }
        val dividende = DoubleArray(n) { if (it < 1500) 4.0 else 1.0 }
        val zustand = IntArray(n) { if ((it in 700..1200) || (it % 97 < 5 && it > 1500)) 3 else 1 }
        val ab = 126
        val l = WarnRueckblick.lauf(tage, kurs, zins, dividende, zustand, 3, ab)
        val h = WarnRueckblick.lauf(tage, kurs, zins, dividende, null, 3, ab)
        val rl = WarnRueckblick.rechnung(l, tage, ab)
        val rh = WarnRueckblick.rechnung(h, tage, ab)
        val punkte = (ab until n step 63).map { tage[it].toInt() } + tage[n - 1].toInt()
        val jahre = (punkte.last() - punkte.first()) / 365.25
        val k = WarnRueckblick.strategieKurve(punkte, tage, kurs, tage, zins, l.wechselTage, rh.rendite, folgenProzent = rl.rendite)!!
        assertEquals(100.0 * Math.pow(1 + rl.rendite / 100, jahre), k.last(), 2e-3 * k.last())
        for ((i, p) in punkte.withIndex()) {
            val soll = l.kurve[(p - tage[ab]).toInt()]
            assertEquals("Punkt $i", soll, k[i], 0.06 * soll)
        }
        // Ohne Angabe der Strategie gilt der Zuschlag der Linie Halten
        val ohne = WarnRueckblick.strategieKurve(punkte, tage, kurs, tage, zins, l.wechselTage, rh.rendite)!!
        assertTrue(ohne.last() != k.last())
    }

    @Test fun haltenKurveOhneDeckungGibtNull() {
        val start = java.time.LocalDate.of(2010, 1, 4).toEpochDay()
        val serieTage = LongArray(1000) { start + it }
        val serieKurs = DoubleArray(1000) { 100.0 + it }
        // Kurve beginnt vor der Reihe
        assertNull(WarnRueckblick.haltenKurve(listOf((start - 400).toInt(), (start + 100).toInt(), (start + 900).toInt()), serieTage, serieKurs, 5.0))
        // Kurve endet nach der Reihe
        assertNull(WarnRueckblick.haltenKurve(listOf(start.toInt(), (start + 500).toInt(), (start + 1500).toInt()), serieTage, serieKurs, 5.0))
        // Leere Reihe, zu wenige Punkte
        assertNull(WarnRueckblick.haltenKurve(listOf(1, 2, 3), LongArray(0), DoubleArray(0), 5.0))
        assertNull(WarnRueckblick.haltenKurve(listOf(start.toInt()), serieTage, serieKurs, 5.0))
    }

    @Test fun indexSymboleDeckenDieIndizesDerDatei() {
        val d = WarnRueckblick.lesen(asset("indikatoren/warnzeichen_rueckblick.json").readText(Charsets.UTF_8))!!
        for (ix in d.indizes) assertNotNull(ix.id, WarnRueckblick.INDEX_SYMBOLE[ix.id])
    }
}
