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

// round 8b: widgets, quick guide, license page and security page.
class Fassung081Runde8bTest {

    private fun utc(j: Int, m: Int, t: Int, h: Int, min: Int = 0): Long =
        LocalDate.of(j, m, t).atTime(h, min).toInstant(ZoneOffset.UTC).toEpochMilli()

    // 932: index level in points instead of the display currency
    @Test fun indexPoints() {
        // DAX: 26,034 points, kept in euros, natively identical
        assertEquals(26_034.0, Runde8bLogik.indexPoints(26_034.0, 26_034.0, 26_034.0), 1e-9)
        // S&P 500: 7,338 points, kept in euros 6,693
        assertEquals(7_338.0, Runde8bLogik.indexPoints(6_693.0, 6_693.0, 7_338.0), 1e-9)
        // change in points: 1 % of 6,693 euros is 1 % of 7,338 points
        assertEquals(73.38, Runde8bLogik.indexPoints(66.93, 6_693.0, 7_338.0), 1e-9)
        // without native level the value stays
        assertEquals(5.0, Runde8bLogik.indexPoints(5.0, 100.0, 0.0), 1e-9)
    }

    // 938: the same notification only once
    @Test fun reportOnlyOnce() {
        val l = listOf("Wasserstoff erstmals", "  wasserstoff   erstmals", "Etwas anderes")
        assertEquals(2, Runde8bLogik.makeUnique(l) { it }.size)
    }

    // 933, 934: points and rows in equal number
    @Test fun lightsFollowTheRows() {
        val g = WidgetGrafik(WidgetGrafik.AMPELN, ton = listOf(2, 2, 2, 1, 0, 0, 0, 0, 0))
        assertEquals(8, Runde8bLogik.lightsForRows(g, 9, 8).ton.size)
        assertEquals(listOf(2, 2, 2), Runde8bLogik.lightsForRows(g, 9, 3).ton)
        assertEquals(9, Runde8bLogik.lightsForRows(g, 9, 9).ton.size)
        // a series that does not belong to the rows stays
        assertEquals(9, Runde8bLogik.lightsForRows(g, 7, 3).ton.size)
    }

    // 939: prediction market question in the widget translated
    @Test fun predictionQuestionGerman() {
        assertEquals("Größtes Unternehmen Ende Dezember 2026?", PmRegeln.inGerman("Largest Company end of December 2026?"))
        assertEquals("Fed-Entscheidung im Dezember?", PmRegeln.inGerman("Fed decision in December?"))
    }

    // 937: legal form and suffix at the end of the name are dropped
    @Test fun dateNameShort() {
        assertEquals("Aura Minerals", Quartalszahlen.name("Aura Minerals Inc. Common Shares"))
        assertEquals("Advanced Micro Devices", Quartalszahlen.name("Advanced Micro Devices, Inc."))
    }

    // 944 to 946: license page
    @Test fun licensesMarkdownAndBundle() {
        assertEquals("Origin", Lizenztext.tidyUp("**Origin**"))
        assertEquals("README.ijg", Lizenztext.tidyUp("[README.ijg](README.ijg)"))
        assertEquals("zlib License (https://opensource.org/licenses/Zlib)", Lizenztext.tidyUp("[zlib License](https://opensource.org/licenses/Zlib)"))
        assertEquals("All Rights Reserved.", Lizenztext.tidyUp("All Rights Reserved.<br>"))
        // rows of stars and path patterns stay
        assertEquals("**********************", Lizenztext.tidyUp("**********************"))
        assertEquals("src/jogl/classes/jogamp/opengl/util/pngj/**", Lizenztext.tidyUp("src/jogl/classes/jogamp/opengl/util/pngj/**"))

        val roh = "==========\nTryfolio: third-party licences\n==========\n\n" +
            "Tryfolio itself is licensed under the GNU AGPL 3.0 or later (LICENSE in the source code). Mehr Text in der Einleitung des Pakets.\n\n" +
            "==========\nLibraries per package\n==========\n\nAndroid app\n-----------\n- Kotlin\n\n" +
            "Desktop app (Windows, Linux, macOS)\n-----------------------------------\n- Skiko\n\n" +
            "iOS app\n-------\n- Okio\n\n" +
            "Inside the Skiko native library (desktop and iOS)\n-------------------------------------------------\n- Skia\n\n" +
            "==========\nApache License 2.0\n==========\n\nLizenztext.\n"
        val alle = Lizenztext.paragraphsOf(roh)
        val android = Lizenztext.paragraphsForPackage(alle, Lizenztext.Paket.ANDROID) { Runde8bTexte.licenseTranslation(true, it) }
        val texte = android.map { it.text }
        assertTrue(texte.contains("Android-App"))
        assertTrue(texte.contains("Tryfolio: Lizenzen von Drittanbietern"))
        assertFalse(texte.any { it.contains("Skiko") })
        assertFalse(texte.any { it.startsWith("Desktop") || it.startsWith("iOS") })
        assertTrue(texte.any { it.startsWith("Tryfolio steht unter der GNU AGPL") })
        assertTrue(texte.contains("Lizenztext."))
        val ios = Lizenztext.paragraphsForPackage(alle, Lizenztext.Paket.IOS).map { it.text }
        assertTrue(ios.any { it.contains("Okio") } && ios.any { it.contains("Skia") })
        assertFalse(ios.any { it.contains("Kotlin") })
        // English stays in the original
        assertNull(Runde8bTexte.licenseTranslation(false, "Android app"))
    }

    // 960: hours of the home exchange for a stock of another exchange
    @Test fun homeExchangeInstead() {
        val vormittag = Instant.ofEpochMilli(utc(2026, 11, 18, 11, 0)) // 12:00 in Berlin
        val h = Runde8bLogik.homeMarketStatus("SAP.DE", "US", vormittag)
        assertNotNull(h)
        assertTrue(h!!.offen)
        val abend = Instant.ofEpochMilli(utc(2026, 11, 18, 20, 0)) // 21:00 in Berlin
        val z = Runde8bLogik.homeMarketStatus("SAP.DE", "US", abend)!!
        assertFalse(z.offen)
        assertFalse(z.heute)
        assertEquals(9, z.uhr.hour)
        assertEquals(ZoneId.of("Europe/Berlin"), z.zone)
        // same exchange as the portfolio or a portfolio without national hours: no statement of its own
        assertNull(Runde8bLogik.homeMarketStatus("AAPL", "US", abend))
        assertNull(Runde8bLogik.homeMarketStatus("SAP.DE", null, abend))
        // Moscow
        assertNotNull(Runde8bLogik.homeMarketStatus("MOEX:SBER", "US", abend))
    }

    // 961: time axis by time of day, date for an end after midnight
    @Test fun timeAxisCase() {
        val von = utc(2026, 11, 18, 9)
        val bis = utc(2026, 11, 19, 1)
        assertEquals(0f, Runde8bLogik.timeToX(von, von, bis, 500f), 1e-3f)
        assertEquals(500f, Runde8bLogik.timeToX(bis, von, bis, 500f), 1e-3f)
        // 13:00 is after four of sixteen hours
        assertEquals(125f, Runde8bLogik.timeToX(utc(2026, 11, 18, 13), von, bis, 500f), 1e-3f)
        assertEquals(500f, Runde8bLogik.timeToX(utc(2026, 11, 20, 0), von, bis, 500f), 1e-3f)
        assertTrue(Runde8bLogik.isDifferentDay(von, bis, ZoneOffset.UTC))
        assertFalse(Runde8bLogik.isDifferentDay(von, utc(2026, 11, 18, 21), ZoneOffset.UTC))
    }

    // 962: bought yesterday is not today
    @Test fun calendarDaysUntil() {
        val gekauft = utc(2026, 11, 17, 17, 15)
        val jetzt = utc(2026, 11, 18, 14, 20)
        assertEquals(1L, Runde8bLogik.calendarDaysUntil(gekauft, jetzt, ZoneOffset.UTC))
        assertEquals(0L, Runde8bLogik.calendarDaysUntil(utc(2026, 11, 18, 8), jetzt, ZoneOffset.UTC))
        assertEquals(0L, Runde8bLogik.calendarDaysUntil(jetzt, gekauft, ZoneOffset.UTC))
    }

    // 965: thesis of a cancelled buy order is dropped
    @Test fun thesisAfterCancel() {
        val order = Order("o1", "INTC", "Intel", "INTC", Side.BUY, OrderType.LIMIT, 1.0, 40.0, OrderStatus.CANCELLED, createdAt = 1_000_000L)
        val konto = Account(
            orders = listOf(order), thesen = mapOf("INTC" to These(ausstieg = "x", seit = 1_000_500L, grund = "Test Kaufgrund")),
            notizen = mapOf("INTC" to "Test Kaufgrund"),
        )
        val neu = Runde8bLogik.thesisAfterCancel(konto, order)
        assertTrue(neu.thesen.isEmpty())
        assertTrue(neu.notizen.isEmpty())
        // a note that was there before stays (only the purchase reason is removed)
        val mitAlt = konto.copy(notizen = mapOf("INTC" to "Alt\n\nTest Kaufgrund"))
        assertEquals("Alt", Runde8bLogik.thesisAfterCancel(mitAlt, order).notizen["INTC"])
        // bought: the thesis stays
        val position = app.tryfolio.data.Position("INTC", "Intel", "INTC", 1.0, 40.0, 1L)
        assertEquals(1, Runde8bLogik.thesisAfterCancel(konto.copy(positions = listOf(position)), order).thesen.size)
        // another open buy order: the thesis stays
        val zweite = order.copy(id = "o2", status = OrderStatus.OPEN)
        assertEquals(1, Runde8bLogik.thesisAfterCancel(konto.copy(orders = listOf(order, zweite)), order).thesen.size)
        // an older thesis does not belong to this order
        val alt = konto.copy(thesen = mapOf("INTC" to These(seit = 1L, grund = "Test Kaufgrund")))
        assertEquals(1, Runde8bLogik.thesisAfterCancel(alt, order).thesen.size)
    }

    // 969: SAR only on days with a value, not carried forward
    @Test fun sarWithoutGaps() {
        val tage = TreeMap<Long, Double>()
        tage[Math.floorDiv(utc(2026, 11, 2, 12), 86_400_000L)] = 50.0
        tage[Math.floorDiv(utc(2026, 11, 4, 12), 86_400_000L)] = 49.0
        val zeiten = listOf(utc(2026, 11, 2, 12), utc(2026, 11, 3, 12), utc(2026, 11, 4, 12))
        val r = Runde8bLogik.alignToChartDays(zeiten, tage, 2.0)
        assertEquals(100.0, r[0]!!, 1e-9)
        assertNull(r[1])
        assertEquals(98.0, r[2]!!, 1e-9)
    }

    // 971: value today with reinvested dividends
    @Test fun hasDividendEffect() {
        assertTrue(Runde8bLogik.hasDividendEffect(50.49, 61.82))
        assertFalse(Runde8bLogik.hasDividendEffect(50.49, 50.49))
        assertFalse(Runde8bLogik.hasDividendEffect(null, 61.82))
    }

    // 974: free cash flow never above operating cash flow
    @Test fun unleveredCashFlow() {
        assertEquals(0.0, Runde8bLogik.unleveredCashFlow(9.88e9, 10.04e9), 0.0)
        assertEquals(8.42e9, Runde8bLogik.unleveredCashFlow(9.16e9, 8.42e9), 0.0)
        assertEquals(-84e9, Runde8bLogik.unleveredCashFlow(0.0, -84e9), 0.0)
    }

    // 977: yield belongs to the shown amount
    @Test fun dividendYieldForAmount() {
        val zone = ZoneOffset.UTC
        val now = utc(2026, 11, 18, 12)
        fun ex(t: LocalDate, b: Double) = MarketApi.DividendEvent(t.atStartOfDay(zone).toInstant().toEpochMilli(), b)
        val w = DividendenUeberblick.valuesOf(listOf(ex(LocalDate.of(2026, 5, 6), 2.5)), 1.17, 36.0, 0L, 0L, 198.6, now, zone)!!
        assertEquals(2.5, w.jeAktieEuro!!, 1e-9)
        assertEquals(2.5 / 198.6 * 100.0, w.rendite!!, 1e-9)
        assertEquals(LocalDate.of(2026, 5, 6).atStartOfDay(zone).toInstant().toEpochMilli(), w.letzterExTag)
        // without history the yield of the source stays
        assertEquals(3.1, DividendenUeberblick.valuesOf(emptyList(), 3.1, 0.0, 0L, 0L, 0.0, now, zone)!!.rendite!!, 1e-9)
    }

    // 978: steady grower despite high earnings growth, because revenue grows only slowly
    @Test fun lynchRevenueBrake() {
        val e = LynchTyp.computeFrom(
            LynchTyp.Eingabe(gewinne = listOf(2.0, 3.0, 5.0, 8.2), umsaetze = listOf(30.0, 31.0, 33.0, 34.0), dividende = 1.0, kbv = 5.0, zyklisch = false),
        )!!
        assertEquals(LynchTyp.Typ.STETIG, e.typ)
        val (g, u) = Runde8bLogik.lynchRevenueBrake(e)!!
        assertTrue(g >= 20.0 && u < 10.0)
        val schnell = LynchTyp.computeFrom(
            LynchTyp.Eingabe(gewinne = listOf(2.0, 3.0, 5.0, 8.2), umsaetze = listOf(10.0, 13.0, 17.0, 22.0), dividende = 0.0, kbv = 5.0, zyklisch = false),
        )!!
        assertNull(Runde8bLogik.lynchRevenueBrake(schnell))
    }

    // 980, 991: headlines without wrong classification
    @Test fun headlineTopics() {
        assertFalse(BullBear.Thema.RUECKRUF in BullBear.topicsOf("SAP warnt vor Welle neuer KI-gestützter Cyberangriffe"))
        assertTrue(BullBear.Thema.RUECKRUF in BullBear.topicsOf("Data breach hits SAP customers"))
        assertFalse(BullBear.Thema.KI in BullBear.topicsOf("Nach Huang-Affäre: Nvidia verkauft keine KI-Chips mehr nach China"))
        assertTrue(BullBear.Thema.KI in BullBear.topicsOf("Nvidia sees AI demand surge"))
    }

    // 985: names in capital letters
    @Test fun personName() {
        assertEquals("Tan Lip Bu", Runde8bLogik.personName("TAN LIP BU"))
        assertEquals("O'Neil Mary-Ann", Runde8bLogik.personName("O'NEIL MARY-ANN"))
        assertEquals("Miller Boise April", Runde8bLogik.personName("Miller Boise April"))
        assertEquals("IBM", Runde8bLogik.personName("IBM"))
    }

    // both languages carry the same keys
    @Test fun textsBothLanguages() {
        assertEquals(Runde8bTexte.keyOf(true), Runde8bTexte.keyOf(false))
        for (k in Runde8bTexte.keyOf(true)) {
            assertTrue(k, Runde8bTexte.text(true, k, "a", "b").isNotBlank())
            assertTrue(k, Runde8bTexte.text(false, k, "a", "b").isNotBlank())
        }
        assertEquals("5,0 % vom Tief", Runde8bTexte.text(true, "mp.vomTief", "5,0 %"))
    }
}
