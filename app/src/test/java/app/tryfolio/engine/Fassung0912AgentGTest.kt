package app.tryfolio.engine

import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild
import app.tryfolio.i18n.Politik0912Texte
import app.tryfolio.i18n.WerKauft0912Texte
import app.tryfolio.market.Handelnde
import app.tryfolio.market.Investoren
import app.tryfolio.market.Kongress
import app.tryfolio.market.SecBericht
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Agent G (09.12.2026): chart markers for headlines, posts of the president and events (no. 13), "Wer kauft gerade" (who is buying now) with
// investors and politicians (no. 19), politics and revenue per country in the impact network (no. 18).
class Fassung0912AgentGTest {

    private fun tag(s: String) = LocalDate.parse(s).toEpochDay()

    // ------------------------------------------------------------ Nr. 13

    private val tage: LongArray = (0 until 30).map { tag("2026-11-02") + it }.filter { LocalDate.ofEpochDay(it).dayOfWeek.value <= 5 }.toLongArray()

    @Test fun kuenftigerTerminStehtAnDerLetztenKerze() {
        val e = Ereignis(tag("2026-12-30"), Art.TERMIN, "Quartalszahlen, Termin")
        assertEquals(tage.size - 1, ChartEreignisse.markerIndex(e, tage))
        assertEquals(mapOf(tage.size - 1 to listOf(e)), ChartEreignisse.nachIndex(listOf(e), tage))
    }

    @Test fun terminZuWeitInDerZukunftUndAndereArtenBleibenDraussen() {
        assertEquals(-1, ChartEreignisse.markerIndex(Ereignis(tage.last() + ChartEreignisse.TERMIN_VORAUS_TAGE + 1, Art.TERMIN, "x"), tage))
        assertEquals(-1, ChartEreignisse.markerIndex(Ereignis(tage.last() + 3, Art.NEWS, "x"), tage))
        assertEquals(-1, ChartEreignisse.markerIndex(Ereignis(tage.last() + 3, Art.TRUMP, "x"), tage))
    }

    @Test fun neueArtenStehenHintenUndNurDieSchlagzeileIstAnlass() {
        val ord = Art.entries
        assertTrue(ord.indexOf(Art.NEWS) > ord.indexOf(Art.SPLIT))
        assertTrue(Art.NEWS.anlass)
        assertFalse(Art.TRUMP.anlass)
        assertFalse(Art.TERMIN.anlass)
    }

    @Test fun schlagzeilenJeTagNurDieWichtigste() {
        val l = listOf(
            ChartEreignisseZusatz.Meldung(100, 10, "klein", "A", null, 3),
            ChartEreignisseZusatz.Meldung(100, 11, "wichtig", "B", "https://x", 9),
            ChartEreignisseZusatz.Meldung(100, 12, "mittel", "C", null, 6),
            ChartEreignisseZusatz.Meldung(101, 17, "nach Schluss", "D", null, 8),
        )
        val e = ChartEreignisseZusatz.nachrichten(l, 5, "Schlagzeile")
        assertEquals(listOf("nach Schluss", "wichtig"), e.map { it.zusatz })
        assertTrue(e.all { it.titel == "Schlagzeile" })
        assertTrue(e.all { it.art == Art.NEWS })
        // after 16:00 the news only takes effect the next day, the marker is on the day of the news
        assertEquals(101L, e[0].tag)
        assertEquals(102L, e[0].wirksam)
        assertEquals(100L, e[1].wirksam)
    }

    @Test fun beitraegeNurMitFirmaUndEinsProTag() {
        val firmen = listOf("Apple", "Boeing")
        val nennt = { t: String -> ChartEreignisseZusatz.nenntFirma(t, "Apple", "AAPL", firmen) }
        assertTrue(nennt("Apple will invest 500 billion in the USA. Great!"))
        assertTrue(nennt("Buy \$AAPL now"))
        assertFalse(nennt("Boeing is doing great"))
        assertFalse(nennt("Tim Apple is a great guy"))
        val l = listOf(
            ChartEreignisseZusatz.Beitrag(200, 9, "Apple will invest 500 billion. More text.", "l1"),
            ChartEreignisseZusatz.Beitrag(200, 15, "Apple again, tariffs on Apple chips", "l2"),
            ChartEreignisseZusatz.Beitrag(201, 9, "Nothing about firms here", "l3"),
        )
        val e = ChartEreignisseZusatz.trump(l, "Beitrag", "Archiv", nennt)
        assertEquals(1, e.size)
        assertEquals("l2", e[0].link)
        assertEquals(Art.TRUMP, e[0].art)
    }

    @Test fun kuerzelOhneBoersenendung() {
        assertEquals("SAP", ChartEreignisseZusatz.kuerzelFuerBeitraege("SAP.DE"))
        assertEquals("BRK-B", ChartEreignisseZusatz.kuerzelFuerBeitraege("BRK-B"))
        assertNull(ChartEreignisseZusatz.kuerzelFuerBeitraege("^GSPC"))
    }

    // ------------------------------------------------------------ Nr. 19

    private fun geschaeft(kauf: Boolean, gemeldet: Long, mitte: Long) = Kongress.Geschaeft(
        "", "", "AAPL", "ST", if (kauf) Kongress.Art.KAUF else Kongress.Art.VERKAUF, gemeldet, gemeldet, mitte, mitte,
    )

    private val jetzt = tag("2026-12-09") * 86_400_000L
    private fun ms(s: String) = tag(s) * 86_400_000L

    @Test fun werKauftMitInvestorenUndPolitikern() {
        val e = listOf(
            Handelnde.Eintrag(Handelnde.Gruppe.INVESTOR, "a", "Anna Fonds", wandel = Investoren.Wandel.NEU, stichtag = "2026-09-30", wert = 5e6),
            Handelnde.Eintrag(Handelnde.Gruppe.INVESTOR, "b", "Bernd Fonds", wandel = Investoren.Wandel.ERHOEHT, stichtag = "2026-09-30", wert = 9e6),
            Handelnde.Eintrag(Handelnde.Gruppe.INVESTOR, "c", "Carl Fonds", wandel = Investoren.Wandel.VERRINGERT, stichtag = "2026-09-30", wert = 9e9),
            Handelnde.Eintrag(Handelnde.Gruppe.INVESTOR, "d", "Dora Fonds", wandel = Investoren.Wandel.GLEICH, stichtag = "2026-09-30"),
            Handelnde.Eintrag(Handelnde.Gruppe.HAUS, "p1", "Abg Eins", geschaefte = listOf(geschaeft(true, ms("2026-11-20"), 50_000), geschaeft(false, ms("2026-11-21"), 90_000))),
            Handelnde.Eintrag(Handelnde.Gruppe.SENAT, "p2", "Sen Zwei", geschaefte = listOf(geschaeft(true, ms("2026-05-01"), 50_000))),
            Handelnde.Eintrag(Handelnde.Gruppe.REGIERUNG, "p3", "Min Drei", geschaefte = listOf(geschaeft(true, ms("2026-10-15"), 200_000), geschaeft(true, ms("2026-12-01"), 100_000))),
        )
        val z = WerKauft0912.zusammenfassen(e, jetzt)
        // new before increased, sellers and holders not
        assertEquals(listOf("Anna Fonds", "Bernd Fonds"), z.fonds.map { it.name })
        assertTrue(z.fonds[0].neu)
        assertFalse(z.fonds[1].neu)
        assertEquals("2026-09-30", z.stichtag)
        // only purchases of the last 90 days, largest sum first; the Senate purchase in May does not count
        assertEquals(listOf("Min Drei", "Abg Eins"), z.politiker.map { it.name })
        assertEquals(2, z.politiker[0].kaeufe)
        assertEquals(300_000.0, z.politiker[0].summe, 0.0)
        assertFalse(z.leer)
        assertTrue(WerKauft0912.zusammenfassen(emptyList(), jetzt).leer)
    }

    // ------------------------------------------------------------ Nr. 18

    private val namen = mapOf(
        "CN" to ("China" to "China"), "MX" to ("Mexiko" to "Mexico"), "CA" to ("Kanada" to "Canada"), "JP" to ("Japan" to "Japan"),
        "DE" to ("Deutschland" to "Germany"), "US" to ("Vereinigte Staaten" to "United States"), "GE" to ("Georgien" to "Georgia"),
    )
    private val zuA2 = UmsatzLaender0912.namenZuA2(namen)

    @Test fun umsatzJeLandNurEindeutigeAngaben() {
        val regionen = listOf(
            SecBericht.Posten("US", 0.4, "US", 3),
            SecBericht.Posten("Greater China", 0.2),
            SecBericht.Posten("Europe", 0.25),
            SecBericht.Posten("Domestic", 0.1, k = 4),
            SecBericht.Posten("Rest of Asia Pacific", 0.05),
        )
        val a = UmsatzLaender0912.anteile(regionen, 0, "DE", zuA2)
        assertEquals(0.4, a.getValue("US"), 1e-9)
        assertEquals(0.2, a.getValue("CN"), 1e-9)
        assertEquals(0.1, a.getValue("DE"), 1e-9)
        assertEquals(3, a.size)
        assertEquals(0.3, UmsatzLaender0912.anteilIn(a, setOf("CN", "DE", "MX")), 1e-9)
        assertTrue(UmsatzLaender0912.anteile(regionen, 1, "DE", zuA2).isEmpty())
        assertEquals(0.2, UmsatzLaender0912.anteile(regionen, 0, null, zuA2).getValue("CN"), 1e-9)
        assertFalse(UmsatzLaender0912.anteile(regionen, 0, null, zuA2).containsKey("DE"))
    }

    private val heute = tag("2026-12-09")

    private fun eingabe(posts: List<PolitikWirkung0912.Post>, umsatz: Map<String, Pair<Int, Map<String, Double>>> = emptyMap(), firmen: Map<String, List<String>> = emptyMap()) =
        PolitikWirkung0912.Eingabe(
            posts, heute, zuA2, { a, _ -> namen[a]?.second ?: a }, firmen, umsatz, { t, _ -> LocalDate.ofEpochDay(t).toString() }, listOf("Apple"),
        )

    @Test fun zollBeitragVerbindetLaenderBranchenUndUmsatz() {
        val posts = listOf(
            PolitikWirkung0912.Post(heute - 2, "We will put 25% tariffs on steel from China and Mexico. Georgia is great.", "p1"),
            PolitikWirkung0912.Post(heute - 100, "Tariffs on Japan", "alt"),
            PolitikWirkung0912.Post(heute - 1, "Happy Birthday to everybody", "p3"),
        )
        val umsatz = mapOf(
            "AAA" to (2025 to mapOf("CN" to 0.30, "US" to 0.50)),
            "BBB" to (2025 to mapOf("CN" to 0.02, "MX" to 0.01)),
            "CCC" to (2025 to mapOf("JP" to 0.60)),
        )
        val erg = PolitikWirkung0912.aufbauen(eingabe(posts, umsatz))
        assertEquals(listOf(PolitikWirkung0912.ZOLL), erg.groessen.map { it.id })
        val ziele = erg.kanten.map { it.ziel.art to it.ziel.schluessel }
        assertTrue(Einflussverzeichnis.ZielArt.LAND to "CN" in ziele)
        assertTrue(Einflussverzeichnis.ZielArt.LAND to "MX" in ziele)
        // ambiguous name (Georgia) and a too old post (Japan) do not apply
        assertFalse(Einflussverzeichnis.ZielArt.LAND to "GE" in ziele)
        assertFalse(Einflussverzeichnis.ZielArt.LAND to "JP" in ziele)
        assertTrue(Einflussverzeichnis.ZielArt.BRANCHE to "ROHSTOFFE" in ziele)
        // Revenue in the named countries: AAA 30 %, BBB only 3 % (below the limit), CCC (Japan not named) nothing
        val werte = erg.kanten.filter { it.ziel.art == Einflussverzeichnis.ZielArt.WERT }
        assertEquals(listOf("AAA"), werte.map { it.ziel.schluessel })
        assertTrue(werte[0].beleg.contains("30 %"))
        assertTrue(werte[0].belegEn.contains("Sales"))
        assertEquals(0, werte[0].richtung)
        assertTrue(erg.groessen[0].ablauf == heute - 2 + PolitikWirkung0912.GUELTIG)
    }

    @Test fun groessenFindenDieBestaende() {
        val posts = listOf(PolitikWirkung0912.Post(heute - 2, "Tariffs on China are coming.", "p1"))
        val umsatz = mapOf("AAA" to (2025 to mapOf("CN" to 0.30)))
        val erg = PolitikWirkung0912.aufbauen(eingabe(posts, umsatz))
        val leer = Einflussverzeichnis.Index(emptyMap(), emptyList(), emptyMap(), emptyMap(), 0L, "", 0, 0L)
        val index = PolitikWirkung0912.erweitern(leer, erg)
        val bestand = listOf(
            Bestand(Wertbild("AAA", "COMPUTER", "US", "US"), "Aaa", 0.10),
            Bestand(Wertbild("DDD", "BANKEN", "DE", "DE"), "Ddd", 0.05),
        )
        val treffer = Einflussverzeichnis.imDepot(index, PolitikWirkung0912.ZOLL, bestand, heute)
        assertEquals(listOf("AAA"), treffer.map { it.bestand.wert.symbol })
        // after expiry (30 days beyond the last post) the quantity is gone
        val spaeter = heute + 40
        assertTrue(PolitikWirkung0912.aufbauen(PolitikWirkung0912.Eingabe(posts, spaeter, zuA2, { a, _ -> a }, emptyMap(), umsatz, { t, _ -> "$t" }, listOf("Apple"))).leer)
    }

    @Test fun beitragMitFirmaWirdZurGroesseTrump() {
        val posts = listOf(PolitikWirkung0912.Post(heute - 3, "Apple should build more in America. Great company!", "p1"))
        val erg = PolitikWirkung0912.aufbauen(eingabe(posts, firmen = mapOf("Apple" to listOf("AAPL"))))
        assertEquals(listOf(PolitikWirkung0912.TRUMP), erg.groessen.map { it.id })
        val k = erg.kanten.single { it.ziel.art == Einflussverzeichnis.ZielArt.WERT }
        assertEquals("AAPL", k.ziel.schluessel)
        assertTrue(k.beleg.startsWith("Genannt im Beitrag vom 2026-12-06"))
    }

    @Test fun landBlattZaehltUmsatzNichtNurSitz() {
        val leer = Einflussverzeichnis.Index(emptyMap(), emptyList(), emptyMap(), emptyMap(), 0L, "", 0, 0L)
        val bestand = listOf(
            Bestand(Wertbild("AAA", "COMPUTER", "US", "US"), "Aaa", 0.30),
            Bestand(Wertbild("BBB", "BANKEN", "CN", "CN"), "Bbb", 0.10),
            Bestand(Wertbild("CCC", "CHEMIE", "DE", "DE"), "Ccc", 0.20),
        )
        val umsatz = mapOf("AAA" to (2025 to mapOf("CN" to 0.18)), "CCC" to (2025 to mapOf("CN" to 0.03)))
        val e = Wirkungsnetz.eintrag(leer, "land:CN", bestand, emptyList(), emptyMap(), heute, umsatz) { a, _ -> a }!!
        // AAA via revenue, BBB via headquarters, CCC (3 %) not
        assertEquals(listOf("AAA", "BBB"), e.depot.map { it.bestand.wert.symbol })
        assertTrue(e.depot[0].kante.beleg.contains("18 %"))
        // without revenue data the headquarters still applies
        assertEquals(listOf("BBB"), Wirkungsnetz.eintrag(leer, "land:CN", bestand, emptyList(), emptyMap(), heute)!!.depot.map { it.bestand.wert.symbol })
    }

    @Test fun texteHabenInBeidenSprachenDieselbenSchluessel() {
        assertEquals(Politik0912Texte.schluessel(true), Politik0912Texte.schluessel(false))
        assertEquals(WerKauft0912Texte.schluessel(true), WerKauft0912Texte.schluessel(false))
        assertNotNull(Politik0912Texte.t("zoll.name"))
    }
}
