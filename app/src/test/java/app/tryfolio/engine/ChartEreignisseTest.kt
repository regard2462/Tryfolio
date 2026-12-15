package app.tryfolio.engine

import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

// Ereignismarker im Chart: Bündelung, Sprungerkennung und Zuordnung plus minus einen Handelstag (Wochenende).
class ChartEreignisseTest {

    // 120 Handelstage ab Montag, 5. Januar 2026, ohne Wochenenden
    private val tage: LongArray = generateSequence(LocalDate.of(2026, 1, 5)) { it.plusDays(1) }
        .filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }.take(120).map { it.toEpochDay() }.toList().toLongArray()

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()
    private fun index(s: String) = tage.indexOf(tag(s))
    private fun e(s: String, art: Art, titel: String = art.name, bekannt: String = s) = Ereignis(tag(s), art, titel, bekannt = tag(bekannt))

    // ruhige Reihe: Tagesaenderungen wechseln zwischen +0,4 % und -0,4 %
    private fun ruhig(n: Int = tage.size): DoubleArray {
        val a = DoubleArray(n)
        var k = 100.0
        for (i in 0 until n) { if (i > 0) k *= if (i % 2 == 0) 1.004 else 0.996; a[i] = k }
        return a
    }

    @Test fun handelsIndexSetztWochenendeAufMontag() {
        assertEquals(index("2026-02-09"), ChartEreignisse.handelsIndex(tag("2026-02-07"), tage))
        assertEquals(index("2026-02-09"), ChartEreignisse.handelsIndex(tag("2026-02-08"), tage))
        assertEquals(index("2026-02-06"), ChartEreignisse.handelsIndex(tag("2026-02-06"), tage))
    }

    @Test fun handelsIndexAusserhalbDesZeitraums() {
        assertEquals(-1, ChartEreignisse.handelsIndex(tag("2026-01-02"), tage))
        assertEquals(-1, ChartEreignisse.handelsIndex(tage.last() + 1, tage))
        assertEquals(-1, ChartEreignisse.handelsIndex(tag("2026-02-09"), LongArray(0)))
    }

    @Test fun gleicheTageStehenZusammen() {
        val m = ChartEreignisse.nachIndex(listOf(e("2026-02-09", Art.ZAHLEN), e("2026-02-08", Art.WARNZEICHEN), e("2026-02-10", Art.DIVIDENDE)), tage)
        assertEquals(listOf(index("2026-02-09"), index("2026-02-10")), m.keys.toList())
        assertEquals(2, m.getValue(index("2026-02-09")).size)
    }

    @Test fun buendelnFasstNaheTageZusammen() {
        val roh = listOf(
            e("2026-02-09", Art.ZAHLEN), e("2026-02-10", Art.INSIDER_KAUF), e("2026-02-11", Art.WARNZEICHEN),
            e("2026-04-01", Art.ANALYST_HOCH), e("2026-05-04", Art.DIVIDENDE),
        )
        val proIndex = ChartEreignisse.nachIndex(roh, tage)
        // 4 Pixel je Handelstag: drei aufeinanderfolgende Tage (8 Pixel) bleiben unter 14 Pixel und werden ein Zeichen
        val gruppen = ChartEreignisse.buendeln(proIndex, { it * 4f }, 14f)
        assertEquals(3, gruppen.size)
        assertEquals(3, gruppen[0].ereignisse.size)
        assertTrue(gruppen[0].mehrere)
        assertEquals(Art.ZAHLEN, gruppen[0].art)
        assertEquals(1, gruppen[1].ereignisse.size)
        assertTrue(gruppen[0].x < gruppen[1].x && gruppen[1].x < gruppen[2].x)
    }

    @Test fun buendelnLaesstWeitAuseinanderLiegendeTageEinzeln() {
        val roh = listOf(e("2026-02-09", Art.ZAHLEN), e("2026-02-12", Art.INSIDER_KAUF), e("2026-02-17", Art.ANALYST_HOCH))
        val gruppen = ChartEreignisse.buendeln(ChartEreignisse.nachIndex(roh, tage), { it * 20f }, 14f)
        assertEquals(3, gruppen.size)
        assertTrue(gruppen.none { it.mehrere })
    }

    @Test fun buendelnOhneEreignisse() {
        assertTrue(ChartEreignisse.buendeln(emptyMap(), { it * 4f }, 14f).isEmpty())
    }

    @Test fun sprungWirdErkannt() {
        val k = ruhig()
        val i = index("2026-03-25")
        for (j in i until k.size) k[j] *= 1.08
        val s = ChartEreignisse.sprunge(tage, k)
        assertEquals(listOf(i), s.map { it.index })
        assertTrue(s[0].aenderung > 0.07)
        assertTrue(s[0].vielfaches > ChartEreignisse.SPRUNG_FAKTOR)
    }

    @Test fun ruhigeReiheHatKeinenSprung() {
        assertTrue(ChartEreignisse.sprunge(tage, ruhig()).isEmpty())
    }

    @Test fun bewegungInnerhalbDerUeblichenSchwankungIstKeinSprung() {
        // unruhige Reihe mit Schwankung um 2 %: eine Bewegung von knapp 4 % liegt unter 2,5 Schwankungen
        val k = DoubleArray(tage.size)
        var x = 100.0
        for (i in k.indices) { if (i > 0) x *= if (i % 2 == 0) 1.02 else 0.98; k[i] = x }
        val i = index("2026-03-25")
        for (j in i until k.size) k[j] *= 1.06
        // Tagesveraenderung am Sprungtag rund 3,9 %, die Schwelle liegt bei 2,5 mal 2 % = 5 %
        assertTrue(ChartEreignisse.sprunge(tage, k).none { it.index == i })
    }

    @Test fun zuWenigVorgeschichteMeldetNichts() {
        val kurz = tage.copyOf(15)
        val k = ruhig(15)
        k[14] = k[13] * 1.2
        assertTrue(ChartEreignisse.sprunge(kurz, k).isEmpty())
        // ein Sprung gleich nach den ersten Tagen hat noch keine 20 Tage Vorlauf
        val k2 = ruhig()
        for (j in 10 until k2.size) k2[j] *= 1.2
        assertTrue(ChartEreignisse.sprunge(tage, k2).none { it.index == 10 })
    }

    @Test fun wochenkerzenUndMinutenkerzenHabenKeinenSprung() {
        val woche = LongArray(80) { tage[0] + it * 7L }
        val k = ruhig(80); k[60] *= 1.3
        assertTrue(ChartEreignisse.sprunge(woche, k).isEmpty())
        val minuten = LongArray(120) { tage[0] + it / 30 }
        assertTrue(ChartEreignisse.sprunge(minuten, DoubleArray(120) { i -> 100.0 + (i % 2) + (if (i == 100) 20.0 else 0.0) }).isEmpty())
    }

    @Test fun zuordnungAmGleichenTag() {
        val i = index("2026-03-25")
        val s = ChartEreignisse.Sprung(i, 0.08, 6.0)
        val z = e("2026-03-25", Art.ZAHLEN)
        assertEquals(listOf(z), ChartEreignisse.anlass(s, tage, listOf(z)))
    }

    @Test fun zuordnungUeberDasWochenendeVorMontag() {
        // Sprung am Montag, 9. Februar: Meldung am Freitag davor (nach Boersenschluss) und am Sonntag zaehlen, Donnerstag nicht
        val s = ChartEreignisse.Sprung(index("2026-02-09"), -0.1, 7.0)
        val freitag = e("2026-02-06", Art.WARNZEICHEN, "freitag")
        val sonntag = e("2026-02-08", Art.ZAHLEN, "sonntag")
        val donnerstag = e("2026-02-05", Art.ANALYST_RUNTER, "donnerstag")
        val r = ChartEreignisse.anlass(s, tage, listOf(donnerstag, freitag, sonntag))
        assertEquals(listOf("sonntag", "freitag"), r.map { it.titel })
    }

    @Test fun zuordnungAmNaechstenHandelstagNachFreitag() {
        // Sprung am Freitag: ein Ereignis am Samstag steht am Montag, dem naechsten Handelstag, und passt
        val s = ChartEreignisse.Sprung(index("2026-02-06"), 0.09, 5.0)
        assertEquals(1, ChartEreignisse.anlass(s, tage, listOf(e("2026-02-07", Art.ZAHLEN))).size)
        // Sprung am Donnerstag: Ereignis am Freitag ist der Folgetag und passt
        val s2 = ChartEreignisse.Sprung(index("2026-02-05"), 0.09, 5.0)
        assertEquals(1, ChartEreignisse.anlass(s2, tage, listOf(e("2026-02-06", Art.ZAHLEN))).size)
        // Sprung am Donnerstag, Ereignis am Samstag (Handelstag Montag): zwei Handelstage spaeter, zu weit
        assertTrue(ChartEreignisse.anlass(s2, tage, listOf(e("2026-02-07", Art.ZAHLEN))).isEmpty())
    }

    @Test fun meldetagZaehltFuerDieZuordnung() {
        // Geschaeft am Freitag, gemeldet am Dienstag: die Bewegung am Dienstag passt, die am Freitag nicht
        val ins = e("2026-02-06", Art.INSIDER_KAUF, "kauf", bekannt = "2026-02-10")
        assertEquals(1, ChartEreignisse.anlass(ChartEreignisse.Sprung(index("2026-02-10"), 0.05, 4.0), tage, listOf(ins)).size)
        assertTrue(ChartEreignisse.anlass(ChartEreignisse.Sprung(index("2026-02-06"), 0.05, 4.0), tage, listOf(ins)).isEmpty())
    }

    @Test fun dividendeUndSplitSindKeinAnlass() {
        val s = ChartEreignisse.Sprung(index("2026-03-25"), -0.06, 4.0)
        assertTrue(ChartEreignisse.anlass(s, tage, listOf(e("2026-03-25", Art.DIVIDENDE), e("2026-03-25", Art.SPLIT))).isEmpty())
    }

    @Test fun reihenfolgeGleicherTagVorVortagVorFolgetag() {
        val s = ChartEreignisse.Sprung(index("2026-03-25"), 0.08, 6.0)
        val folge = e("2026-03-26", Art.ZAHLEN, "folge")
        val vor = e("2026-03-24", Art.ZAHLEN, "vor")
        val gleich = e("2026-03-25", Art.ANALYST_HOCH, "gleich")
        assertEquals(listOf("gleich", "vor", "folge"), ChartEreignisse.anlass(s, tage, listOf(folge, vor, gleich)).map { it.titel })
    }

    @Test fun ohnePassendesEreignisKeinAnlass() {
        val k = ruhig()
        val i = index("2026-03-25")
        for (j in i until k.size) k[j] *= 1.08
        assertTrue(ChartEreignisse.anlaesse(tage, k, listOf(e("2026-01-20", Art.ZAHLEN))).isEmpty())
        assertTrue(ChartEreignisse.anlaesse(tage, k, emptyList()).isEmpty())
        val m = ChartEreignisse.anlaesse(tage, k, listOf(e("2026-03-24", Art.ZAHLEN, "zahlen"), e("2026-01-20", Art.ZAHLEN)))
        assertEquals(listOf(i), m.keys.toList())
        assertEquals("zahlen", m.getValue(i).second.single().titel)
    }

    @Test fun naechsteGruppeNurInReichweite() {
        val proIndex = mapOf(0 to listOf(e("2026-01-05", Art.ZAHLEN)), 10 to listOf(e("2026-01-19", Art.DIVIDENDE)), 11 to listOf(e("2026-01-20", Art.SPLIT)))
        val gruppen = ChartEreignisse.buendeln(proIndex, { it * 20f }, 30f)
        assertEquals(2, gruppen.size)
        assertEquals(listOf(0), ChartEreignisse.naechsteGruppe(gruppen, 6f, 20f)?.indizes)
        assertEquals(listOf(10, 11), ChartEreignisse.naechsteGruppe(gruppen, 200f, 20f)?.indizes)
        assertEquals(listOf(10, 11), ChartEreignisse.naechsteGruppe(gruppen, 230f, 20f)?.indizes)
        // zu weit von jedem Zeichen: der Tipp gilt dem Chart
        assertEquals(null, ChartEreignisse.naechsteGruppe(gruppen, 100f, 20f))
        assertEquals(null, ChartEreignisse.naechsteGruppe(emptyList(), 100f, 20f))
    }
}
