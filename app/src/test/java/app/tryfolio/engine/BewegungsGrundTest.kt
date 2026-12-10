package app.tryfolio.engine

import app.tryfolio.engine.BewegungsGrund.Art
import app.tryfolio.engine.BewegungsGrund.Kandidat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Warum bewegt sich die Aktie (engine/BewegungsGrund.kt): Zeitfenster, Rangfolge und Richtung, von Hand gerechnet.
class BewegungsGrundTest {

    // 29 Handelstage (Tage 0 bis 28) mit abwechselnd 100 und 101 (+1 %, dann -0,99 %), am Tag 29 ein Sprung auf 111
    private val tage = LongArray(30) { it.toLong() }
    private fun kurse(letzter: Double) = DoubleArray(30) { if (it == 29) letzter else if (it % 2 == 0) 100.0 else 101.0 }

    private fun k(art: Art, tag: Long, titel: String, richtung: Int = 0, zeitBekannt: Boolean = false, punkte: Int = 0) =
        Kandidat(art, tag, titel, "", "", null, richtung, zeitBekannt, punkte)

    @Test
    fun sprungNurAmLetztenHandelstag() {
        val s = BewegungsGrund.letzterSprung(tage, kurse(111.0))
        assertNotNull(s)
        // 111/100 - 1 = 11 % gegen 1 % Schwankung: weit ueber dem 2,5-Fachen
        assertEquals(29, s!!.index)
        assertEquals(0.11, s.aenderung, 1e-9)
        assertTrue(s.vielfaches > 2.5)
        // Eine ruhige letzte Kerze (100): kein Sprung
        assertNull(BewegungsGrund.letzterSprung(tage, kurse(100.0)))
        // Zu wenig Tage: kein Sprung
        assertNull(BewegungsGrund.letzterSprung(LongArray(10) { it.toLong() }, DoubleArray(10) { 100.0 }))
    }

    @Test
    fun fensterUndRichtung() {
        val s = BewegungsGrund.letzterSprung(tage, kurse(111.0))!!
        val kand = listOf(
            k(Art.ZAHLEN, 29, "Zahlen heute"),
            k(Art.ZAHLEN, 28, "Zahlen gestern"),
            k(Art.ZAHLEN, 27, "Zahlen vorgestern"),
            k(Art.ZAHLEN, 30, "Zahlen morgen"),
            k(Art.MELDUNG, 28, "Schlagzeile Vortag", zeitBekannt = true, punkte = 3),
            k(Art.MELDUNG, 29, "Schlagzeile heute", zeitBekannt = true, punkte = 3),
            k(Art.ANALYST, 29, "Abstufung", richtung = -1),
            k(Art.ANALYST, 28, "Hochstufung", richtung = 1),
        )
        val titel = BewegungsGrund.gruende(s, tage, kand).map { it.kandidat.titel }
        // Zahlen vom selben Tag vor Zahlen vom Vortag, dann die Hochstufung (Richtung passt), dann die Schlagzeile von heute.
        // Vorgestern und morgen fehlen, die Abstufung widerspricht der Richtung, die Schlagzeile vom Vortag hat eine Uhrzeit.
        // MAX_GRUENDE = 4 schneidet nichts ab, es bleiben genau vier.
        assertEquals(listOf("Zahlen heute", "Zahlen gestern", "Hochstufung", "Schlagzeile heute"), titel)
    }

    @Test
    fun rangfolgeNachArtDannTagDannPunkte() {
        val s = BewegungsGrund.letzterSprung(tage, kurse(111.0))!!
        val kand = listOf(
            k(Art.MELDUNG, 29, "klein", zeitBekannt = true, punkte = 2),
            k(Art.MELDUNG, 29, "mittel", zeitBekannt = true, punkte = 4),
            k(Art.MELDUNG_WICHTIG, 29, "wichtig", zeitBekannt = true, punkte = 6),
            k(Art.GROSSHALTER, 28, "13D"),
            k(Art.UEBERNAHME, 29, "Uebernahme"),
            k(Art.WARNZEICHEN, 29, "Warnzeichen"),
        )
        val titel = BewegungsGrund.gruende(s, tage, kand).map { it.kandidat.titel }
        assertEquals(listOf("Uebernahme", "Warnzeichen", "13D", "wichtig"), titel)
        // Innerhalb einer Art zaehlt die Punktzahl
        val nur = BewegungsGrund.gruende(s, tage, kand.filter { it.art == Art.MELDUNG }).map { it.kandidat.titel }
        assertEquals(listOf("mittel", "klein"), nur)
    }

    @Test
    fun gleicheArtMitGleichemTitelNurEinmal() {
        val s = BewegungsGrund.letzterSprung(tage, kurse(111.0))!!
        val kand = listOf(k(Art.ZAHLEN, 28, "Quartalszahlen"), k(Art.ZAHLEN, 29, "Quartalszahlen"))
        val g = BewegungsGrund.gruende(s, tage, kand)
        assertEquals(1, g.size)
        // der vom selben Tag bleibt
        assertEquals(0, g[0].abstand)
    }

    @Test
    fun fallenderSprungLaesstHochstufungAus() {
        // Letzter Kurs 89 (-11 %): Hochstufung passt nicht, Abstufung schon
        val s = BewegungsGrund.letzterSprung(tage, kurse(89.0))!!
        val kand = listOf(k(Art.ANALYST, 29, "Hochstufung", richtung = 1), k(Art.ANALYST, 28, "Abstufung", richtung = -1))
        assertEquals(listOf("Abstufung"), BewegungsGrund.gruende(s, tage, kand).map { it.kandidat.titel })
    }

    @Test
    fun wochenendeLandetAmMontag() {
        // Tage 0 bis 29 mit einer Luecke von drei Tagen vor dem Sprungtag: Tag 28 und dann Tag 31 (Montag nach Freitag 28)
        val t = LongArray(30) { if (it == 29) 31L else it.toLong() }
        val s = BewegungsGrund.letzterSprung(t, kurse(111.0))!!
        // Ein Ereignis am Samstag (Tag 29) oder Sonntag (Tag 30) gehoert zum Handelstag 31, also zum Sprungtag
        val g = BewegungsGrund.gruende(s, t, listOf(k(Art.ZAHLEN, 29, "Samstag"), k(Art.ZAHLEN, 30, "Sonntag"), k(Art.ANALYST, 28, "Freitag", richtung = 1)))
        // Bei gleichem Rang kommt der juengere Meldetag zuerst
        assertEquals(listOf("Sonntag", "Samstag", "Freitag"), g.map { it.kandidat.titel })
        assertEquals(listOf(0, 0, -1), g.map { it.abstand })
    }

    @Test
    fun erklaerenLiefertStreuungUndLeereGruende() {
        val e = BewegungsGrund.erklaeren(tage, kurse(111.0), emptyList())!!
        assertTrue(e.gruende.isEmpty())
        assertEquals(29L, e.tag)
        // Streuung = Betrag der Aenderung durch das Vielfache, ungefaehr 1 %
        assertEquals(0.01, e.streuung, 0.002)
        assertNull(BewegungsGrund.erklaeren(tage, kurse(100.0), emptyList()))
    }

    @Test
    fun schlagzeileBrauchtPunkte() {
        assertNull(BewegungsGrund.ausSchlagzeile("Zehn Aktien zum Kaufen", 29, 0, 5))
        assertEquals(Art.MELDUNG, BewegungsGrund.ausSchlagzeile("Firma meldet Rueckruf", 29, 3, 5)!!.art)
        assertEquals(Art.MELDUNG_WICHTIG, BewegungsGrund.ausSchlagzeile("Firma uebernimmt Konkurrenten", 29, 5, 5)!!.art)
        assertTrue(BewegungsGrund.ausSchlagzeile("x", 29, 5, 5)!!.zeitBekannt)
    }

    @Test
    fun ausEreignissenNimmtNurAusloeser() {
        val liste = listOf(
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.ZAHLEN, "Zahlen"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.DIVIDENDE, "Dividende"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.SPLIT, "Split"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.INSIDER_KAUF, "Insider"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.ANALYST_RUNTER, "Abstufung"),
            ChartEreignisse.Ereignis(10, ChartEreignisse.Art.ANALYST_HOCH, "Hochstufung", bekannt = 12),
        )
        val k = BewegungsGrund.ausEreignissen(liste)
        assertEquals(listOf(Art.ZAHLEN, Art.ANALYST, Art.ANALYST), k.map { it.art })
        assertEquals(listOf(0, -1, 1), k.map { it.richtung })
        // Der Meldetag 12 gilt, nicht der Tag 10 des Ereignisses
        assertEquals(12L, k[2].tag)
    }
}
