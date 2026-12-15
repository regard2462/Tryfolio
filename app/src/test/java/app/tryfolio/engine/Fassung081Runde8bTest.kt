package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Side
import app.tryfolio.data.These
import app.tryfolio.data.WidgetGrafik
import app.tryfolio.i18n.Runde8bTexte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Quartalszahlen
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TreeMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Runde 8b: Widgets, Kurzanleitung, Lizenzseite und Wertpapierseite.
class Fassung081Runde8bTest {

    private fun utc(j: Int, m: Int, t: Int, h: Int, min: Int = 0): Long =
        LocalDate.of(j, m, t).atTime(h, min).toInstant(ZoneOffset.UTC).toEpochMilli()

    // 932: Indexstand in Punkten statt in der Anzeigewaehrung
    @Test fun indexPunkte() {
        // DAX: 26.034 Punkte, in Euro gefuehrt, nativ gleich
        assertEquals(26_034.0, Runde8bLogik.indexPunkte(26_034.0, 26_034.0, 26_034.0), 1e-9)
        // S&P 500: 7.338 Punkte, in Euro 6.693 gefuehrt
        assertEquals(7_338.0, Runde8bLogik.indexPunkte(6_693.0, 6_693.0, 7_338.0), 1e-9)
        // Aenderung in Punkten: 1 % von 6.693 Euro sind 1 % von 7.338 Punkten
        assertEquals(73.38, Runde8bLogik.indexPunkte(66.93, 6_693.0, 7_338.0), 1e-9)
        // Ohne nativen Stand bleibt der Wert
        assertEquals(5.0, Runde8bLogik.indexPunkte(5.0, 100.0, 0.0), 1e-9)
    }

    // 938: dieselbe Meldung nur einmal
    @Test fun meldungNurEinmal() {
        val l = listOf("Wasserstoff erstmals", "  wasserstoff   erstmals", "Etwas anderes")
        assertEquals(2, Runde8bLogik.eindeutig(l) { it }.size)
    }

    // 933, 934: Punkte und Zeilen gleich viele
    @Test fun ampelnFolgenDenZeilen() {
        val g = WidgetGrafik(WidgetGrafik.AMPELN, ton = listOf(2, 2, 2, 1, 0, 0, 0, 0, 0))
        assertEquals(8, Runde8bLogik.ampelnZuZeilen(g, 9, 8).ton.size)
        assertEquals(listOf(2, 2, 2), Runde8bLogik.ampelnZuZeilen(g, 9, 3).ton)
        assertEquals(9, Runde8bLogik.ampelnZuZeilen(g, 9, 9).ton.size)
        // Eine Reihe, die nicht zu den Zeilen gehoert, bleibt
        assertEquals(9, Runde8bLogik.ampelnZuZeilen(g, 7, 3).ton.size)
    }

    // 939: Prognosemarkt-Frage im Widget uebersetzt
    @Test fun prognoseFrageDeutsch() {
        assertEquals("Größtes Unternehmen Ende Dezember 2026?", PmRegeln.deutsch("Largest Company end of December 2026?"))
        assertEquals("Fed-Entscheidung im Dezember?", PmRegeln.deutsch("Fed decision in December?"))
    }

    // 937: Rechtsform und Zusatz am Namensende fallen weg
    @Test fun terminNameKurz() {
        assertEquals("Aura Minerals", Quartalszahlen.name("Aura Minerals Inc. Common Shares"))
        assertEquals("Advanced Micro Devices", Quartalszahlen.name("Advanced Micro Devices, Inc."))
    }

    // 944 bis 946: Lizenzseite
    @Test fun lizenzenMarkdownUndPaket() {
        assertEquals("Origin", Lizenztext.bereinigen("**Origin**"))
        assertEquals("README.ijg", Lizenztext.bereinigen("[README.ijg](README.ijg)"))
        assertEquals("zlib License (https://opensource.org/licenses/Zlib)", Lizenztext.bereinigen("[zlib License](https://opensource.org/licenses/Zlib)"))
        assertEquals("All Rights Reserved.", Lizenztext.bereinigen("All Rights Reserved.<br>"))
        // Sternenreihen und Pfadmuster bleiben
        assertEquals("**********************", Lizenztext.bereinigen("**********************"))
        assertEquals("src/jogl/classes/jogamp/opengl/util/pngj/**", Lizenztext.bereinigen("src/jogl/classes/jogamp/opengl/util/pngj/**"))

        val roh = "==========\nTryfolio: third-party licences\n==========\n\n" +
            "Tryfolio itself is licensed under the GNU AGPL 3.0 or later (LICENSE in the source code). Mehr Text in der Einleitung des Pakets.\n\n" +
            "==========\nLibraries per package\n==========\n\nAndroid app\n-----------\n- Kotlin\n\n" +
            "Desktop app (Windows, Linux, macOS)\n-----------------------------------\n- Skiko\n\n" +
            "iOS app\n-------\n- Okio\n\n" +
            "Inside the Skiko native library (desktop and iOS)\n-------------------------------------------------\n- Skia\n\n" +
            "==========\nApache License 2.0\n==========\n\nLizenztext.\n"
        val alle = Lizenztext.absaetze(roh)
        val android = Lizenztext.fuerPaket(alle, Lizenztext.Paket.ANDROID) { Runde8bTexte.lizenzUebersetzung(true, it) }
        val texte = android.map { it.text }
        assertTrue(texte.contains("Android-App"))
        assertTrue(texte.contains("Tryfolio: Lizenzen von Drittanbietern"))
        assertFalse(texte.any { it.contains("Skiko") })
        assertFalse(texte.any { it.startsWith("Desktop") || it.startsWith("iOS") })
        assertTrue(texte.any { it.startsWith("Tryfolio steht unter der GNU AGPL") })
        assertTrue(texte.contains("Lizenztext."))
        val ios = Lizenztext.fuerPaket(alle, Lizenztext.Paket.IOS).map { it.text }
        assertTrue(ios.any { it.contains("Okio") } && ios.any { it.contains("Skia") })
        assertFalse(ios.any { it.contains("Kotlin") })
        // Englisch bleibt im Original
        assertNull(Runde8bTexte.lizenzUebersetzung(false, "Android app"))
    }

    // 960: Zeiten der Heimatboerse bei einem Wert einer anderen Boerse
    @Test fun heimatboerseStatt() {
        val vormittag = Instant.ofEpochMilli(utc(2026, 11, 18, 11, 0)) // 12:00 in Berlin
        val h = Runde8bLogik.heimatStatus("SAP.DE", "US", vormittag)
        assertNotNull(h)
        assertTrue(h!!.offen)
        val abend = Instant.ofEpochMilli(utc(2026, 11, 18, 20, 0)) // 21:00 in Berlin
        val z = Runde8bLogik.heimatStatus("SAP.DE", "US", abend)!!
        assertFalse(z.offen)
        assertFalse(z.heute)
        assertEquals(9, z.uhr.hour)
        assertEquals(ZoneId.of("Europe/Berlin"), z.zone)
        // Dieselbe Boerse wie das Depot oder ein Depot ohne Landeszeiten: keine eigene Aussage
        assertNull(Runde8bLogik.heimatStatus("AAPL", "US", abend))
        assertNull(Runde8bLogik.heimatStatus("SAP.DE", null, abend))
        // Moskau
        assertNotNull(Runde8bLogik.heimatStatus("MOEX:SBER", "US", abend))
    }

    // 961: Zeitachse nach Uhrzeit, Datum bei einem Ende nach Mitternacht
    @Test fun zeitachse() {
        val von = utc(2026, 11, 18, 9)
        val bis = utc(2026, 11, 19, 1)
        assertEquals(0f, Runde8bLogik.zeitX(von, von, bis, 500f), 1e-3f)
        assertEquals(500f, Runde8bLogik.zeitX(bis, von, bis, 500f), 1e-3f)
        // 13:00 liegt nach vier von sechzehn Stunden
        assertEquals(125f, Runde8bLogik.zeitX(utc(2026, 11, 18, 13), von, bis, 500f), 1e-3f)
        assertEquals(500f, Runde8bLogik.zeitX(utc(2026, 11, 20, 0), von, bis, 500f), 1e-3f)
        assertTrue(Runde8bLogik.andererTag(von, bis, ZoneOffset.UTC))
        assertFalse(Runde8bLogik.andererTag(von, utc(2026, 11, 18, 21), ZoneOffset.UTC))
    }

    // 962: gestern gekauft ist nicht heute
    @Test fun kalenderTage() {
        val gekauft = utc(2026, 11, 17, 17, 15)
        val jetzt = utc(2026, 11, 18, 14, 20)
        assertEquals(1L, Runde8bLogik.kalenderTage(gekauft, jetzt, ZoneOffset.UTC))
        assertEquals(0L, Runde8bLogik.kalenderTage(utc(2026, 11, 18, 8), jetzt, ZoneOffset.UTC))
        assertEquals(0L, Runde8bLogik.kalenderTage(jetzt, gekauft, ZoneOffset.UTC))
    }

    // 965: These einer stornierten Kauforder faellt weg
    @Test fun theseNachStorno() {
        val order = Order("o1", "INTC", "Intel", "INTC", Side.BUY, OrderType.LIMIT, 1.0, 40.0, OrderStatus.CANCELLED, createdAt = 1_000_000L)
        val konto = Account(
            orders = listOf(order), thesen = mapOf("INTC" to These(ausstieg = "x", seit = 1_000_500L, grund = "Test Kaufgrund")),
            notizen = mapOf("INTC" to "Test Kaufgrund"),
        )
        val neu = Runde8bLogik.theseNachStorno(konto, order)
        assertTrue(neu.thesen.isEmpty())
        assertTrue(neu.notizen.isEmpty())
        // Eine Notiz, die schon vorher da war, bleibt (nur der Kaufgrund faellt heraus)
        val mitAlt = konto.copy(notizen = mapOf("INTC" to "Alt\n\nTest Kaufgrund"))
        assertEquals("Alt", Runde8bLogik.theseNachStorno(mitAlt, order).notizen["INTC"])
        // Gekauft: die These bleibt
        val position = app.tryfolio.data.Position("INTC", "Intel", "INTC", 1.0, 40.0, 1L)
        assertEquals(1, Runde8bLogik.theseNachStorno(konto.copy(positions = listOf(position)), order).thesen.size)
        // Eine weitere offene Kauforder: die These bleibt
        val zweite = order.copy(id = "o2", status = OrderStatus.OPEN)
        assertEquals(1, Runde8bLogik.theseNachStorno(konto.copy(orders = listOf(order, zweite)), order).thesen.size)
        // Eine ältere These gehoert nicht zu dieser Order
        val alt = konto.copy(thesen = mapOf("INTC" to These(seit = 1L, grund = "Test Kaufgrund")))
        assertEquals(1, Runde8bLogik.theseNachStorno(alt, order).thesen.size)
    }

    // 969: SAR nur an Tagen mit Wert, nicht fortgeschrieben
    @Test fun sarOhneLuecken() {
        val tage = TreeMap<Long, Double>()
        tage[Math.floorDiv(utc(2026, 11, 2, 12), 86_400_000L)] = 50.0
        tage[Math.floorDiv(utc(2026, 11, 4, 12), 86_400_000L)] = 49.0
        val zeiten = listOf(utc(2026, 11, 2, 12), utc(2026, 11, 3, 12), utc(2026, 11, 4, 12))
        val r = Runde8bLogik.aufChartTage(zeiten, tage, 2.0)
        assertEquals(100.0, r[0]!!, 1e-9)
        assertNull(r[1])
        assertEquals(98.0, r[2]!!, 1e-9)
    }

    // 971: Wert heute mit wieder angelegten Dividenden
    @Test fun mitDividenden() {
        assertTrue(Runde8bLogik.mitDividenden(50.49, 61.82))
        assertFalse(Runde8bLogik.mitDividenden(50.49, 50.49))
        assertFalse(Runde8bLogik.mitDividenden(null, 61.82))
    }

    // 974: freier Cashflow nie ueber dem operativen
    @Test fun freierCashflow() {
        assertEquals(0.0, Runde8bLogik.freierCashflow(9.88e9, 10.04e9), 0.0)
        assertEquals(8.42e9, Runde8bLogik.freierCashflow(9.16e9, 8.42e9), 0.0)
        assertEquals(-84e9, Runde8bLogik.freierCashflow(0.0, -84e9), 0.0)
    }

    // 977: Rendite gehoert zum gezeigten Betrag
    @Test fun dividendenRenditeZumBetrag() {
        val zone = ZoneOffset.UTC
        val now = utc(2026, 11, 18, 12)
        fun ex(t: LocalDate, b: Double) = MarketApi.DividendEvent(t.atStartOfDay(zone).toInstant().toEpochMilli(), b)
        val w = DividendenUeberblick.werte(listOf(ex(LocalDate.of(2026, 5, 6), 2.5)), 1.17, 36.0, 0L, 0L, 198.6, now, zone)!!
        assertEquals(2.5, w.jeAktieEuro!!, 1e-9)
        assertEquals(2.5 / 198.6 * 100.0, w.rendite!!, 1e-9)
        assertEquals(LocalDate.of(2026, 5, 6).atStartOfDay(zone).toInstant().toEpochMilli(), w.letzterExTag)
        // Ohne Historie bleibt die Rendite der Quelle
        assertEquals(3.1, DividendenUeberblick.werte(emptyList(), 3.1, 0.0, 0L, 0L, 0.0, now, zone)!!.rendite!!, 1e-9)
    }

    // 978: stetiger Wachser trotz hohem Gewinnwachstum, weil der Umsatz nur langsam waechst
    @Test fun lynchUmsatzBremst() {
        val e = LynchTyp.berechne(
            LynchTyp.Eingabe(gewinne = listOf(2.0, 3.0, 5.0, 8.2), umsaetze = listOf(30.0, 31.0, 33.0, 34.0), dividende = 1.0, kbv = 5.0, zyklisch = false),
        )!!
        assertEquals(LynchTyp.Typ.STETIG, e.typ)
        val (g, u) = Runde8bLogik.lynchUmsatzBremst(e)!!
        assertTrue(g >= 20.0 && u < 10.0)
        val schnell = LynchTyp.berechne(
            LynchTyp.Eingabe(gewinne = listOf(2.0, 3.0, 5.0, 8.2), umsaetze = listOf(10.0, 13.0, 17.0, 22.0), dividende = 0.0, kbv = 5.0, zyklisch = false),
        )!!
        assertNull(Runde8bLogik.lynchUmsatzBremst(schnell))
    }

    // 980, 991: Schlagzeilen ohne falsche Einordnung
    @Test fun schlagzeilenThemen() {
        assertFalse(BullBear.Thema.RUECKRUF in BullBear.themen("SAP warnt vor Welle neuer KI-gestützter Cyberangriffe"))
        assertTrue(BullBear.Thema.RUECKRUF in BullBear.themen("Data breach hits SAP customers"))
        assertFalse(BullBear.Thema.KI in BullBear.themen("Nach Huang-Affäre: Nvidia verkauft keine KI-Chips mehr nach China"))
        assertTrue(BullBear.Thema.KI in BullBear.themen("Nvidia sees AI demand surge"))
    }

    // 985: Namen in Grossbuchstaben
    @Test fun personName() {
        assertEquals("Tan Lip Bu", Runde8bLogik.personName("TAN LIP BU"))
        assertEquals("O'Neil Mary-Ann", Runde8bLogik.personName("O'NEIL MARY-ANN"))
        assertEquals("Miller Boise April", Runde8bLogik.personName("Miller Boise April"))
        assertEquals("IBM", Runde8bLogik.personName("IBM"))
    }

    // Beide Sprachen fuehren dieselben Schluessel
    @Test fun texteBeideSprachen() {
        assertEquals(Runde8bTexte.schluessel(true), Runde8bTexte.schluessel(false))
        for (k in Runde8bTexte.schluessel(true)) {
            assertTrue(k, Runde8bTexte.text(true, k, "a", "b").isNotBlank())
            assertTrue(k, Runde8bTexte.text(false, k, "a", "b").isNotBlank())
        }
        assertEquals("5,0 % vom Tief", Runde8bTexte.text(true, "mp.vomTief", "5,0 %"))
    }
}
