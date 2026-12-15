package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import app.tryfolio.market.UmsatzAnteil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.82, Pruefung der exportierten Berichte (NVIDIA, Apple, ASR Nederland): Seitenumbruch (Absaetze, Listen, Tabellenkopf), Auswahl der
// Nachrichten (Werbung, Memes, Quartalszahlen), Branchen-Umsatzanteil.
class Fassung082BerichtLayoutTest {

    private fun zeilen(n: Int, ende: Set<Int> = emptySet()) = List(n) { if (it in ende) "Satz $it endet hier." else "Zeile $it laeuft weiter" }

    // ---- Absaetze

    @Test fun kurzerAbsatzTrenntNie() {
        assertEquals(6, SeitenRegeln.absatzTeilung(zeilen(6), 6))
        for (frei in 0..5) assertEquals(0, SeitenRegeln.absatzTeilung(zeilen(6), frei))
        // acht Zeilen sind noch kurz, neun nicht
        assertEquals(0, SeitenRegeln.absatzTeilung(zeilen(8), 7))
        assertTrue(SeitenRegeln.absatzTeilung(zeilen(9), 7) > 0)
    }

    @Test fun langerAbsatzLaesstZweiZeilenJeSeite() {
        val z = zeilen(14)
        assertEquals(14, SeitenRegeln.absatzTeilung(z, 14))
        // eine Zeile Platz: der ganze Absatz zieht um
        assertEquals(0, SeitenRegeln.absatzTeilung(z, 1))
        assertEquals(0, SeitenRegeln.absatzTeilung(z, 0))
        for (frei in 2..13) {
            val k = SeitenRegeln.absatzTeilung(z, frei)
            assertTrue("frei $frei k $k", k >= 2 && k <= frei && 14 - k >= 2)
        }
        // eine Zeile fehlt: es bleiben zwei Zeilen fuer die naechste Seite
        assertEquals(12, SeitenRegeln.absatzTeilung(z, 13))
    }

    @Test fun satzendeWirdBevorzugt() {
        val z = zeilen(14, setOf(8))
        // Platz fuer zehn Zeilen: nach der neunten Zeile (Index 8) endet ein Satz, das liegt innerhalb von drei Zeilen vor dem Seitenende
        assertEquals(9, SeitenRegeln.absatzTeilung(z, 10))
        // ohne Satzende in Reichweite wird die Seite gefuellt
        assertEquals(10, SeitenRegeln.absatzTeilung(zeilen(14), 10))
    }

    // ---- Listen und Tabellen

    @Test fun kurzeListeBleibtZusammen() {
        val h = List(5) { 23f }
        assertEquals(5, SeitenRegeln.listeTeilung(h, 120f))
        assertEquals(0, SeitenRegeln.listeTeilung(h, 100f))
        assertEquals(0, SeitenRegeln.listeTeilung(h, 20f))
    }

    @Test fun langeListeLaesstZweiEintraegeJeSeite() {
        val h = List(12) { 23f }
        assertEquals(12, SeitenRegeln.listeTeilung(h, 300f))
        // Platz fuer genau einen Eintrag: alles zieht um
        assertEquals(0, SeitenRegeln.listeTeilung(h, 30f))
        assertEquals(3, SeitenRegeln.listeTeilung(h, 75f))
        // Platz fuer elf Eintraege: es bleiben zwei fuer die naechste Seite
        assertEquals(10, SeitenRegeln.listeTeilung(h, 11 * 23f + 1f))
    }

    @Test fun tabelleStartetMitKopfUndZweiZeilen() {
        assertEquals(14f + 100f, SeitenRegeln.tabellenStart(14f, 100f, 13.5f), 0.01f)
        assertEquals(14f + 2 * 13.5f, SeitenRegeln.tabellenStart(14f, 400f, 13.5f), 0.01f)
        assertEquals(14f + 2 * 13.5f, SeitenRegeln.tabellenStart(14f, 0f, 13.5f), 0.01f)
    }

    // ---- Seitenbau am ganzen Bericht

    private fun basis(fueller: Int, beschreibung: String = "", krisen: Int = 0, nachrichten: Int = 0): ExportDaten = ExportDaten(
        symbol = "TST", name = "Test", stand = "23.11.2026 00:00 (UTC)", beschreibung = beschreibung, sektor = "Technologie", branche = "Software", land = "USA",
        aktuell = ExportDaten.Aktuell(emptyList(), List(fueller) { "Fuellsatz $it steht hier als kurzer Absatz mit einigen Woertern." }, emptyList(), ""),
        szenarien = if (krisen > 0) ExportDaten.SzenarienDaten(emptyList(), List(krisen) { ExportDaten.Krise("Krise $it", "2020", -0.3, -0.2) }, null) else null,
        nachrichten = List(nachrichten) { ExportDaten.Nachricht("Nachricht Nummer $it zur Firma", "Quelle", "22.11.2026") },
    )

    private fun seitenTexte(d: ExportDaten): List<List<String>> =
        ExportBericht.bericht(d, true).map { s -> s.befehle.filterIsInstance<SeitenText>().map { it.text } }

    // Zahl der Treffer je Seite (Seiten ohne Treffer fehlen)
    private fun jeSeite(seiten: List<List<String>>, muster: Regex): List<Int> = seiten.map { s -> s.count { muster.containsMatchIn(it) } }.filter { it > 0 }

    @Test fun kurzerAbsatzStehtImBerichtNieAufZweiSeiten() {
        val worte = (1..90).joinToString(" ") { "wort$it" }
        for (fueller in 0..60) {
            val n = jeSeite(seitenTexte(basis(fueller, worte)), Regex("wort\\d+"))
            assertEquals("Fueller $fueller", 1, n.size)
        }
    }

    @Test fun langerAbsatzHatAufJederSeiteMindestensZweiZeilen() {
        val worte = (1..300).joinToString(" ") { "wort$it" }
        var geteilt = 0
        for (fueller in 0..60) {
            val n = jeSeite(seitenTexte(basis(fueller, worte)), Regex("wort\\d+"))
            assertTrue("Fueller $fueller: $n", n.all { it >= 2 })
            if (n.size > 1) geteilt++
        }
        assertTrue("der lange Absatz muss in manchen Faellen geteilt werden", geteilt > 0)
    }

    @Test fun krisentabelleTraegtKopfzeileAufJederSeite() {
        val kopf = ExportSchrift.bereinigen(ExportTexte.text(true, "sz.aktie", emptyList()))
        var geteilt = 0
        for (fueller in 0..60) {
            val seiten = seitenTexte(basis(fueller, krisen = 12))
            val mitZeilen = seiten.filter { s -> s.any { it.matches(Regex("Krise \\d+")) } }
            assertTrue(mitZeilen.isNotEmpty())
            for (s in mitZeilen) assertTrue("Fueller $fueller: Kopfzeile fehlt", s.any { it == kopf })
            if (mitZeilen.size > 1) geteilt++
        }
        assertTrue("die Tabelle muss in manchen Faellen auf zwei Seiten laufen", geteilt > 0)
    }

    @Test fun nachrichtenBleibenZusammenOderLassenZweiJeSeite() {
        for (n in listOf(4, 5, 12)) for (fueller in 0..60) {
            val s = jeSeite(seitenTexte(basis(fueller, nachrichten = n)), Regex("Nachricht Nummer \\d+ zur Firma"))
            assertTrue("n $n Fueller $fueller: $s", s.all { it >= 2 })
        }
    }

    // ---- Nachrichtenauswahl

    @Test fun werbungUndRabattmeldungenFallenWeg() {
        val werbung = listOf(
            "Apple-Kracher! Amazon haut zum Black Friday AirPods Pro 3 günstig raus",
            "Seit heute günstig wie nie bei Amazon: Neuer Apple Mac Mini mit M6-Chip",
            "Apple zum Black Friday: Starke Angebote gibt es hier",
            "Black Week bei Amazon: Apple Watch Series 12 so günstig wie selten",
            "Black Friday für Apple-Fans: Bis zu 57 % Rabatt auf MacBooks, iPads, Apple Watch & Co.",
            "Cyber Monday: Die besten Apple Deals im Überblick",
            "iPhone 17 Angebote: Jetzt zuschlagen",
            "Apple Gutschein: 20 Euro sparen",
            "Apple Preisvergleich: iPhone 17 ab 799 Euro",
            "Black Friday deals: Apple AirPods at lowest price ever",
            "Apple iPhone 17 Rabatt bei Telekom",
            "Apple deals: save up to 30% on iPad",
        )
        for (t in werbung) assertTrue(t, NachrichtenRegeln.istWerbung(t))
    }

    @Test fun firmennachrichtenBleiben() {
        val echt = listOf(
            "Apple knackt 5-Billionen-Marke, doch Analysten bremsen",
            "Nvidia schließt Milliarden-Deal mit OpenAI",
            "Amazon Deal mit Nvidia über Rechenzentren",
            "Übernahme-Angebot für Firma X abgelehnt",
            "Kaufangebot für ASR Nederland",
            "Aktie jetzt günstig bewertet? Das sagen Analysten",
            "Apple Quartalszahlen: Umsatz steigt um 8 Prozent",
            "Schutz vor KI-Agenten: Das ändert Apple beim Festplattenzugriff am Mac",
            "ASR Nederland: JPMorgan hebt Rating auf Overweight",
        )
        for (t in echt) assertFalse(t, NachrichtenRegeln.istWerbung(t))
        for (t in echt) assertTrue(t, NachrichtenRegeln.brauchbar(t))
    }

    @Test fun memesUndAbgeschnittenesFallenWeg() {
        assertTrue(NachrichtenRegeln.istUnterhaltung("Nvidia: Wie KI-Memes den Ex-Chef Jensen Huang zum Gespött machen"))
        assertFalse(NachrichtenRegeln.brauchbar("Nvidia: Wie KI-Memes den Ex-Chef Jensen Huang zum Gespött machen"))
        assertTrue(NachrichtenRegeln.istAbgeschnitten("BOTSI-Advisor Hochstufung ASR Nederland von Rang 323 auf ..."))
        assertTrue(NachrichtenRegeln.istAbgeschnitten("Hochstufung von Rang 323 auf…"))
        assertFalse(NachrichtenRegeln.brauchbar("BOTSI-Advisor Hochstufung ASR Nederland von Rang 323 auf ..."))
        assertTrue(NachrichtenRegeln.brauchbar("ASR Nederland-Aktie mit neuem All-Time-High"))
    }

    private val tag = 86_400_000L
    private val jetzt = 1_800_000_000_000L
    private fun m(t: String, vorTagen: Int) = ExportHilfen.Meldung(t, "Quelle", jetzt - vorTagen * tag)

    @Test fun zahlenMeldungenHabenVorrang() {
        val liste = (1..10).map { m("Apple Thema $it im Ueberblick", it) } + m("Apple Quartalszahlen: Rekordumsatz im September-Quartal", 40) + m("Apple hebt Ausblick an", 60)
        val a = NachrichtenRegeln.auswaehlen(liste, 8, jetzt)
        assertEquals(8, a.size)
        assertTrue(a.any { it.titel.contains("Quartalszahlen") })
        assertTrue(a.any { it.titel.contains("Ausblick") })
        // Anzeige neueste zuerst
        assertEquals(a.sortedByDescending { it.ms }.map { it.titel }, a.map { it.titel })
        // zu alte Zahlenmeldungen (ueber 100 Tage) bekommen keinen Vorrang
        val alt = (1..10).map { m("Apple Thema $it im Ueberblick", it) } + m("Apple Quartalszahlen", 150)
        assertFalse(NachrichtenRegeln.auswaehlen(alt, 8, jetzt).any { it.titel.contains("Quartalszahlen") })
        // ohne Zahlenmeldung bleiben die neuesten
        assertEquals((1..8).map { "Apple Thema $it im Ueberblick" }, NachrichtenRegeln.auswaehlen((1..10).map { m("Apple Thema $it im Ueberblick", it) }, 8, jetzt).map { it.titel })
    }

    @Test fun auswahlDesBerichtsFiltertWerbungAus() {
        val liste = listOf(
            ExportHilfen.Meldung("Apple knackt 5-Billionen-Marke", "FOCUS", jetzt - tag),
            ExportHilfen.Meldung("Apple zum Black Friday: Starke Angebote gibt es hier", "CHIP", jetzt - tag),
            ExportHilfen.Meldung("Black Week bei Amazon: Apple Watch Series 12 so günstig wie selten", "T-Online", jetzt - tag),
            ExportHilfen.Meldung("Apple Quartalszahlen übertreffen die Erwartungen", "Reuters", jetzt - 20 * tag),
            ExportHilfen.Meldung("Apple lanciert neues Modell mit KI", "t3n", jetzt - 2 * tag),
        )
        val a = ExportHilfen.nachrichten(liste, "Apple Inc.", "AAPL", jetzt)
        assertEquals(3, a.behalten.size)
        assertTrue(a.behalten.none { it.titel.contains("Black") })
        assertNotNull(a.behalten.firstOrNull { it.titel.contains("Quartalszahlen") })
        assertEquals(5, a.gesamt)
    }

    // ---- Branchen-Umsatzanteil

    @Test fun branchenAnteilEntfaelltBeiApple() {
        // Apple 100 % neben zwei Kleinfirmen (Sonos, Universal Electronics)
        fun f(s: String, u: Double) = UmsatzAnteil.Firma(s, s, u, "USD", "2025-12-31")
        assertNull(UmsatzAnteil.berechnen(f("AAPL", 435e9), listOf(f("SONO", 1.5e9), f("UEIC", 0.4e9))))
        // dasselbe mit mehr Kleinfirmen: ueber 70 % allein
        assertNull(UmsatzAnteil.berechnen(f("AAPL", 435e9), listOf(f("SONO", 1.5e9), f("UEIC", 0.4e9), f("KOSS", 0.01e9), f("GPRO", 0.6e9))))
        // eine Branche mit mehreren grossen Firmen bleibt
        assertNotNull(UmsatzAnteil.berechnen(f("A", 100e9), listOf(f("B", 80e9), f("C", 60e9), f("D", 40e9))))
    }

    @Test fun branchenAnteilGrenzen() {
        assertTrue(UmsatzAnteil.aussagekraeftig(0.70, listOf(0.70, 0.20, 0.10)))
        assertFalse(UmsatzAnteil.aussagekraeftig(0.71, listOf(0.71, 0.20, 0.09)))
        // uebrige unter 10 %
        assertFalse(UmsatzAnteil.aussagekraeftig(0.92, listOf(0.92, 0.05, 0.03)))
        // weniger als drei Firmen mit mindestens 2 %
        assertFalse(UmsatzAnteil.aussagekraeftig(0.50, listOf(0.50, 0.49, 0.01)))
        assertTrue(UmsatzAnteil.aussagekraeftig(0.50, listOf(0.50, 0.30, 0.03, 0.0)))
        assertFalse(UmsatzAnteil.aussagekraeftig(0.40, listOf(0.40, 0.59, 0.01, 0.0)))
    }
}
