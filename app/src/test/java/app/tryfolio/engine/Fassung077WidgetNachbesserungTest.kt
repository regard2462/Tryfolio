package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.data.WidgetKarte
import app.tryfolio.data.WidgetKarten
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.bubbleNameAll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Widgets, rework W1: fixed labels and rows never wrap in the widget, the default size is filled, the
// headlines in the news widget only appear in full, signals and security page compute the same rows.
// Measure: on the device (1080 px, cell about 110 dp), three cells wide were measured at about 254 dp, two cells high 222 dp, three
// 342 dp, four 462 dp. Less 28 dp of margin, 226 dp of width remain for text and value.
class Fassung077WidgetNachbesserungTest {

    @Before fun inGerman() { I18n.lang = Lang.DE }

    private val breite = 254
    private fun heightOf(zellen: Int) = 120 * zellen - 18
    private val innen = breite - 28f

    // Room for a fixed label next to the widest usual value (for example +12,3 Pkt.)
    private val wertMax = WidgetKarten.textWidth("+12,3 Pkt.", 13f, fett = true) + 8f
    private val obergrenze = innen - wertMax

    private fun bothLanguages(block: (Lang) -> Unit) { for (l in listOf(Lang.DE, Lang.EN)) { I18n.lang = l; block(l) } }

    private fun fitsTo(label: String, platz: Float = obergrenze) = WidgetKarten.textWidth(label, 13f) <= platz

    // ------------------------------------------------------------ Labels

    @Test fun outlookNamesAreShort() = bothLanguages { l ->
        val namen = mutableListOf<Pair<String, String>>()
        namen += "zins" to S.zeTitel
        for (k in listOf("fed", "fed_jahr", "ezb", "rezession", "inflation", "oel", "hormus", "iran")) namen += k to S.meTopic(k)
        for (k in listOf("rohoel", "benzin", "destillat", "cushing", "spr", "gas_us", "gas_eu", "erstantraege", "fluggaeste", "duerre")) namen += k to S.fiName(k)
        for (k in listOf("lieferketten", "fracht", "bahn", "halbleiter")) namen += k to S.ersName(k)
        for (k in listOf("wci", "aar", "wsts")) namen += k to S.wqName(k)
        // The word on the right is at most "dagegen" (English against)
        val wort = maxOf(
            WidgetKarten.textWidth(S.widgetGrundDagegen, 13f, true), WidgetKarten.textWidth(S.widgetGrundDafuer, 13f, true),
            (0..4).maxOf { WidgetKarten.textWidth(S.agWord(it), 13f, true) },
        ) + 8f
        for ((k, n) in namen) {
            val kurz = S.widgetReasonName(k, n)
            assertTrue("$l $k: '$kurz' ist zu lang", fitsTo(kurz, innen - wort))
        }
        I18n.lang = Lang.DE
        assertEquals("Arbeitslosenanträge USA", S.widgetReasonName("erstantraege", S.fiName("erstantraege")))
    }

    @Test fun situationNamesAreShort() = bothLanguages { l ->
        val schluessel = listOf("WACHSTUM", "INFLATION", "ZINS_HEUTE", "ZINS_SCHRITTE", "KRIEGE", "SPANNUNG", "ENGPASS_GESTOERT", "ENSO_ZUSTAND", "ENSO_INDEX", "KATASTROPHEN", "DURCHBRUCH_NEU", "DURCHBRUCH_THEMEN")
        for (k in schluessel) {
            val n = S.widgetSituationName(k, "2026")
            // The value (6 von 28, El Nino laeuft) is on the right; if it does not fit next to the name, it slides into the small line,
            // but the name stays on one line even then
            assertTrue("$l $k: '$n' ist breiter als die Zeile", fitsTo(n, innen))
        }
        assertTrue(fitsTo(S.widgetSituationName("ENGPASS_GESTOERT", "")))
    }

    @Test fun portfolioCheckNamesAreShort() = bothLanguages { l ->
        val wert = WidgetKarten.textWidth(S.widgetStufeKritisch, 13f, true) + 8f
        for (r in DepotCheck.Regel.entries) {
            val n = S.widgetCheckName(r.name)
            assertTrue("$l ${r.name}: '$n' ist zu lang", fitsTo(n, innen - wert))
        }
    }

    @Test fun fixedNamesOfCategoryWidgetsFitBesideValue() = bothLanguages { l ->
        val alle = ArrayList<Pair<String, String>>()
        for (k in listOf("zinskurve", "sahm", "vix", "vix_struktur", "trend_sp500", "trend_dax", "stress", "hochzins")) alle += "Fruehwarnung" to S.fwName(k)
        for (k in listOf("sp500", "nasdaq", "world", "dax", "stoxx", "nikkei", "bitcoin")) alle += "Marktphase" to S.mpIndex(k)
        for (i in 0..11) alle += "Themen" to S.basketName(i)
        for (b in Branchentrends.BRANCHEN) alle += "Sektoren" to (if (l == Lang.DE) b.de else b.en)
        for (k in listOf("DOTCOM", "FINANCIAL", "EURO", "COVID", "RATES", "TARIFFS")) alle += "Crash-Test" to S.ptCrashName(k)
        for (k in Blasen.DAFUER + Blasen.DAGEGEN) alle += "Blasen" to S.widgetBubbleName(k, bubbleNameAll(k))
        for (k in listOf("STOCKS", "ETFS", "CRYPTO", "INDEX", "DERIVATIVES")) alle += "Streuung" to S.assetClass(k)
        // For sector and basket the change is on the right, such as +12,3 % or -10,5 %
        val wert = WidgetKarten.textWidth("−12,3 %", 13f, true) + 8f
        val zuLang = alle.filter { !fitsTo(it.second, innen - wert) }
        assertTrue("$l zu lang fuer die Zeile mit Wert: $zuLang", zuLang.isEmpty())
    }

    @Test fun titlesFitInLine() = bothLanguages { l ->
        for (a in WidgetKarten.ARTEN) {
            val t = WidgetKarten.titleOf(a)
            assertTrue("$l $a: Titel '$t' ist zu lang", WidgetKarten.textWidth(t, 11f, fett = true) <= innen)
        }
    }

    // ------------------------------------------------------------ Layout: no wrapping, default size filled

    // Every row has its text on one line (headings with klemmen excepted); a value that does not fit next to the
    // text goes in the small line below
    private fun assertNoWrap(name: String, z: WidgetKarten.Zuschnitt) {
        for (e in z.zeilen) {
            if (e.klemmen > 0) continue
            val text = e.text
            val wert = if (e.wert.isBlank()) 0f else WidgetKarten.textWidth(e.wert, 13f, fett = true) + 8f
            val platz = if (e.gestapelt) innen else innen - wert
            assertEquals("$name: $text bricht um", 1, WidgetKarten.textLineCount(text, platz, 13f))
        }
    }

    private fun fillRatio(z: WidgetKarten.Zuschnitt): Double = (z.genutzt / z.verfuegbar).toDouble()

    private fun checkIt(name: String, karte: WidgetKarte, zellenHoch: Int, mindestens: Double = 2.0 / 3) {
        val z = WidgetKarten.trimCard(karte, breite, heightOf(zellenHoch))
        assertTrue("$name: ohne Titel", z.titel)
        assertTrue("$name: Zeilen oder Hauptaussage fehlen", z.zeilen.isNotEmpty() || z.haupt)
        assertNoWrap(name, z)
        val prozent = (fillRatio(z) * 100).toInt()
        assertTrue("$name: nur zu $prozent % gefuellt (${z.zeilen.size} Zeilen)", fillRatio(z) >= mindestens)
        // More height never shows fewer rows
        var vorher = 0
        for (h in 1..4) {
            val n = WidgetKarten.trimCard(karte, breite, heightOf(h)).zeilen.size
            assertTrue("$name: bei ${heightOf(h)} dp weniger Zeilen als bei weniger Hoehe", n >= vorher)
            assertTrue("$name: mehr als acht Zeilen", n <= 8)
            vorher = n
        }
    }

    private fun exportCards(): List<Triple<String, WidgetKarte, Int>> {
        val l = ArrayList<Triple<String, WidgetKarte, Int>>()
        // Outlook 3x2: weeks, months and four reasons
        l += Triple("Ausblick", WidgetKartenBau.outlookCard(3, 3, listOf(
            S.widgetReasonName("erstantraege", S.fiName("erstantraege")) to true, S.widgetReasonName("zins", S.zeTitel) to false,
            S.widgetReasonName("rezession", S.meTopic("rezession")) to true, S.widgetReasonName("lieferketten", S.ersName("lieferketten")) to false,
        ), "Stand 10:00", 1L), 2)
        // Situation 3x3
        val ereignisse = listOf(
            WidgetKartenBau.Ereignis(S.lbTopic("ZINSEN"), S.widgetSituationName("ZINS_SCHRITTE", ""), S.lbSteps("+3,1"), true),
            WidgetKartenBau.Ereignis(S.lbTopic("ROHSTOFFE"), S.widgetSituationName("ENGPASS_GESTOERT", ""), S.lbOfTotal("6", "28"), true),
            WidgetKartenBau.Ereignis(S.lbTopic("KLIMA"), S.widgetSituationName("ENSO_ZUSTAND", ""), S.ensoStateText("EL_NINO_ADVISORY"), true),
            WidgetKartenBau.Ereignis(S.lbTopic("KONJUNKTUR"), S.widgetSituationName("WACHSTUM", "2026"), "3,1 %", false),
            WidgetKartenBau.Ereignis(S.lbTopic("KONJUNKTUR"), S.widgetSituationName("INFLATION", "2026"), "4,1 %", false),
            WidgetKartenBau.Ereignis(S.lbTopic("GEOPOLITIK"), S.widgetSituationName("SPANNUNG", ""), S.lbOfTotal("3", "30"), false),
            WidgetKartenBau.Ereignis(S.lbTopic("KLIMA"), S.widgetSituationName("KATASTROPHEN", ""), S.lbRed("12", "3"), false),
            WidgetKartenBau.Ereignis(S.lbTopic("TECHNIK"), S.widgetSituationName("DURCHBRUCH_NEU", ""), "14", false),
        )
        l += Triple("Lage", WidgetKartenBau.situationOf(ereignisse, "Stand 10:00", 1L), 3)
        // Bubble risk 3x3
        val blasen = (Blasen.DAFUER + Blasen.DAGEGEN).take(5).mapIndexed { i, k -> WidgetKartenBau.Anzeichen(S.widgetBubbleName(k, bubbleNameAll(k)), if (i == 1) "−0,9 " + S.fwPunkte else "228 %", i % 2 == 0) }
        l += Triple("Blasen", WidgetKartenBau.bubbleSituation(1, 5, 12, 0.4, blasen, Blasen.GRENZE_ERHOEHT, Blasen.GRENZE_HOCH, "Stand 10:00", 1L), 3)
        // Early warning 3x3: all eight signs
        val fw = listOf(
            "zinskurve" to "+0,25 ${S.fwPunkte}", "sahm" to "+0,30 ${S.fwPunkte}", "vix" to "18,3", "vix_struktur" to "0,92", "trend_sp500" to "+4,1 %",
            "trend_dax" to "−1,2 %", "stress" to "−0,45", "hochzins" to "3,10 ${S.fwPunkte}",
        )
        l += Triple("Fruehwarnung", WidgetKartenBau.earlyWarning(fw.mapIndexed { i, (k, w) -> WidgetKartenBau.Warnzeichen(S.fwName(k), w, i % 3) }, "Stand 10:00", 1L), 3)
        // Market phase 3x3
        val mp = listOf("sp500", "nasdaq", "world", "dax", "stoxx", "nikkei", "bitcoin")
        l += Triple("Marktphase", WidgetKartenBau.marketPhase(mp.mapIndexed { i, k -> WidgetKartenBau.Phase(S.mpIndex(k), if (i == 5) "BAER" else "BULLE", i == 2, -3.4 * i) }, "Stand 10:00", 1L), 3)
        // Breakthroughs 3x2
        l += Triple("Durchbrueche", WidgetKartenBau.breakthroughsOf(listOf(
            WidgetKartenBau.Durchbruch("Erste Zulassung einer Gentherapie gegen Sichelzellanämie in Europa", "Medizin", "vor 2 Std."),
            WidgetKartenBau.Durchbruch("Fusionsreaktor hält Plasma erstmals über zehn Minuten", "Energie", "vor 5 Std."),
            WidgetKartenBau.Durchbruch("Neuer Batterietyp erreicht 500 Wattstunden je Kilogramm", "Batterien", "vor 1 Tag"),
            WidgetKartenBau.Durchbruch("Quantenrechner löst Aufgabe mit korrigierten Fehlern", "Technik", "vor 2 Tagen"),
        ), emptyList(), "Stand 10:00", 1L), 2)
        // Dates 3x2
        val firmen = listOf("Johnson & Johnson", "Taiwan Semiconductor Manufacturing", "Coca-Cola", "Procter & Gamble", "Verizon", "Apple")
        l += Triple("Termine", WidgetKartenBau.eventsOf("dividenden", (1..6).map {
            WidgetKartenBau.Termin(firmen[it - 1], "1$it.11.", Fmt.price(0.45 * it, "USD"), it % 2 == 0, it.toLong())
        }, "Stand 10:00", 1L), 2)
        // Portfolio check 3x3: eight rules, three with a finding
        val dc = DepotCheck.Regel.entries.take(8).mapIndexed { i, r -> WidgetKartenBau.Befund(S.widgetCheckName(r.name), if (i < 3) i else 0) }
        l += Triple("Depotcheck", WidgetKartenBau.portfolioCheckCard(dc, 1L), 3)
        // Performance 3x2
        l += Triple("Performance", WidgetKartenBau.performance(12.3, 8.1, 7.4, -9.8, (0..30).map { 100.0 + it }, 1L), 2)
        // Diversification 3x2
        val klassen = listOf(WidgetKartenBau.Anteil(S.assetClass("STOCKS"), 0.7), WidgetKartenBau.Anteil(S.assetClass("ETFS"), 0.2), WidgetKartenBau.Anteil(S.assetClass("CRYPTO"), 0.1))
        l += Triple("Streuung", WidgetKartenBau.dispersionOf("NVIDIA", 0.38, klassen, 1L), 2)
        // Rebalancing 3x3
        l += Triple("Umschichten", WidgetKartenBau.rebalanceCard(listOf(
            WidgetKartenBau.Abweichung("Aktien USA", 62.0, 50.0), WidgetKartenBau.Abweichung("Aktien Europa", 8.0, 20.0), WidgetKartenBau.Abweichung("Anleihen", 5.0, 15.0),
            WidgetKartenBau.Abweichung("Rohstoffe", 15.0, 10.0), WidgetKartenBau.Abweichung("Krypto", 10.0, 5.0),
        ), 1L), 3)
        // Crash test 3x2
        val krisen = listOf("DOTCOM", "FINANCIAL", "EURO", "COVID", "RATES", "TARIFFS").mapIndexed { i, k -> WidgetKartenBau.Krise(S.ptCrashName(k), -0.45 + i * 0.06) }
        l += Triple("Crashtest", WidgetKartenBau.crashTestCard(krisen, 1L), 2)
        // Themes 3x3
        l += Triple("Themen", WidgetKartenBau.topicsOf((0..11).map { WidgetKartenBau.Korb(S.basketName(it), 3.0 - it * 0.4, 12 - it, 12) }, "Stand 10:00", 1L), 3)
        // Index movers 3x3
        val hoch = listOf("NVDA", "AAPL", "MSFT", "AMZN", "GOOGL").mapIndexed { i, k -> WidgetKartenBau.Treiber(k, k, 0.3 - i * 0.05) }
        val runter = listOf("META", "TSLA", "AVGO", "NFLX", "ORCL").mapIndexed { i, k -> WidgetKartenBau.Treiber(k, k, -0.2 + i * 0.03) }
        l += Triple("Indexbeweger", WidgetKartenBau.indexMoversCard("S&P 500", "SP500", 0.8, hoch, runter, "Stand 10:00", 1L), 3)
        // Sectors 3x3
        l += Triple("Sektoren", WidgetKartenBau.sectorsCard(Branchentrends.BRANCHEN.mapIndexed { i, b -> WidgetKartenBau.Sektor(if (I18n.lang == Lang.DE) b.de else b.en, 2.0 - i * 0.25) }, "Stand 10:00", 1L), 3)
        // Congress flow 3x3
        l += Triple("Kongressflow", WidgetKartenBau.congressFlowCard(listOf("HALBLEITER", "SOFTWARE", "BANKEN", "PHARMA", "EINZELHANDEL", "VERSORGER").mapIndexed { i, k ->
            WidgetKartenBau.FlussSektor(S.industryShort(k), 2_000_000.0 - i * 200_000, 900_000.0 + i * 50_000, 12 - i, 5 + i)
        }, "Stand 10:00", 1L), 3)
        // Option writer 3x3
        val verfall = 1_800_000_000_000L
        l += Triple("Stillhalter", WidgetKartenBau.optionWritersCard(listOf(
            WidgetKartenBau.Stillhalt("Super Micro Computer", "SMCI", false, 31.0, 1.2, verfall, 0.31),
            WidgetKartenBau.Stillhalt("NVIDIA", "NVDA", false, 120.0, 3.1, verfall, 0.27),
            WidgetKartenBau.Stillhalt("Palantir Technologies", "PLTR", true, 80.0, 2.0, verfall, 0.22),
            WidgetKartenBau.Stillhalt("Apple", "AAPL", false, 200.0, 2.5, verfall, 0.18),
        ), "Stand 10:00", 1L), 3)
        // Volatility 3x2
        l += Triple("Volatilitaet", WidgetKartenBau.volatilityCard("AAPL", 0.31, 0.24, 1.29, 0.55, "Stand 10:00", 1L, "Apple"), 2)
        // Signals 3x2
        l += Triple("Signale", WidgetKartenBau.signalsOf("AAPL", listOf(
            WidgetKartenBau.Signal(S.sgInsider, S.sgInsiderValue(2, 5), 5.0, 2.0), WidgetKartenBau.Signal(S.sgKongress, S.sgBuysSales(3, 1), 1.0, 3.0),
            WidgetKartenBau.Signal(S.sgStufungen, S.sgHighsLows(4, 1), 1.0, 4.0), WidgetKartenBau.Signal(S.sgOptionen, S.sgOptionsValue(3, 1, 2), 2.0, 1.0),
        ), "Stand 10:00", 1L, "Apple"), 2)
        return l
    }

    @Test fun defaultSizeIsFilledAndDoesNotWrap() = bothLanguages { l ->
        for ((name, karte, zellen) in exportCards()) checkIt("$l $name", karte, zellen)
    }

    // Performance, signals, diversification and crash test do not fill three cells of height, but two; bubble risk fills three cells better than four
    @Test fun defaultSizesMatchContent() = bothLanguages { l ->
        val nach = exportCards().associate { it.first to it.second }.toMutableMap()
        // Signals often have only three rows (insiders, analysts, options), as in the finding of the visual inspection
        nach["Signale"] = WidgetKartenBau.signalsOf("AAPL", listOf(
            WidgetKartenBau.Signal(S.sgInsider, S.sgInsiderValue(2, 5), 5.0, 2.0),
            WidgetKartenBau.Signal(S.sgStufungen, S.sgHighsLows(4, 1), 1.0, 4.0), WidgetKartenBau.Signal(S.sgOptionen, S.sgOptionsValue(3, 1, 2), 2.0, 1.0),
        ), "Stand 10:00", 1L, "Apple")
        for (n in listOf("Performance", "Signale", "Streuung", "Crashtest")) {
            val k = nach.getValue(n)
            val drei = fillRatio(WidgetKarten.trimCard(k, breite, heightOf(3)))
            val zwei = fillRatio(WidgetKarten.trimCard(k, breite, heightOf(2)))
            assertTrue("$l $n: bei drei Zellen schon zu ${(drei * 100).toInt()} % gefuellt", drei < 2.0 / 3)
            assertTrue("$l $n: bei zwei Zellen nur ${(zwei * 100).toInt()} %", zwei >= 2.0 / 3)
        }
        val blasen = nach.getValue("Blasen")
        val vier = fillRatio(WidgetKarten.trimCard(blasen, breite, heightOf(4)))
        val drei = fillRatio(WidgetKarten.trimCard(blasen, breite, heightOf(3)))
        assertTrue("$l Blasen bei drei Zellen nur ${(drei * 100).toInt()} % gefuellt", drei >= 0.8)
        assertTrue("$l Blasen: drei Zellen fuellen besser als vier", drei > vier)
    }

    // The gauge uses the width: at three cells it is clearly taller than the earlier 52 dp
    @Test fun gaugeUsesArea() {
        val blasen = exportCards().first { it.first == "Blasen" }.second
        val z = WidgetKarten.trimCard(blasen, breite, heightOf(3))
        assertTrue(z.grafikHoehe >= 90)
    }

    // ------------------------------------------------------------ Height determines the number of rows

    @Test fun moreHeightShowsMoreRowsUpToEight() {
        val krisen = WidgetKartenBau.crashTestCard((0 until 9).map { WidgetKartenBau.Krise("Krise $it", -0.1 * (it + 1)) }, 1L)
        val n = (1..4).map { WidgetKarten.trimCard(krisen, breite, heightOf(it)).zeilen.size }
        assertEquals(n.sorted(), n)
        assertTrue(n.last() > n.first())
        assertTrue(n.all { it <= 8 })
        // Tall enough for all rows: never more than seven (the first crisis is shown large)
        assertEquals(7, WidgetKarten.trimCard(krisen, breite, 900).zeilen.size)
    }

    @Test fun rowWithLongNameDoesNotWrap() {
        val k = WidgetKartenBau.crashTestCard(listOf(
            WidgetKartenBau.Krise("Corona-Crash", -0.6), WidgetKartenBau.Krise("Ein sehr langer Name einer Krise der Weltwirtschaft", -0.5),
            WidgetKartenBau.Krise("Zollschock", -0.1),
        ), 1L)
        val z = WidgetKarten.trimCard(k, breite, heightOf(3))
        assertNoWrap("lang", z)
    }

    // ------------------------------------------------------------ News: only complete items

    @Test fun newsOnlyWholeEntries() {
        val titel = listOf(
            "EQS-Adhoc: Allianz SE: Allianz erzielt Rekordergebnis von 14,1 Milliarden", "Megaspeed und Chinas Kampf um den Zugang zu High-End-Chips von Nvidia",
            "Neue Chancen: DAX auf Rekordhoch: Wall Street erholt", "DAX vor Rekordhoch: Siemens Energy und Infineon treiben den Markt",
        )
        // 3x2 (222 dp): three items with source line, the fourth would be there without one
        assertEquals(3, WidgetKarten.newsRowCount(titel, breite, heightOf(2)))
        // 3x3: all four
        assertEquals(4, WidgetKarten.newsRowCount(titel, breite, heightOf(3)))
        // Never fewer than one, even if the widget is very low
        assertEquals(1, WidgetKarten.newsRowCount(titel, breite, 40))
        assertEquals(0, WidgetKarten.newsRowCount(emptyList(), breite, heightOf(2)))
        // With large font less fits in
        assertTrue(WidgetKarten.newsRowCount(titel, breite, heightOf(3), 1.5f) < 4)
    }

    // ------------------------------------------------------------ Notes instead of "Laedt" (loading)

    @Test fun shortNoteWithoutData() = bothLanguages { _ ->
        assertTrue(S.widgetFinderLeer.length < 40)
        assertFalse(S.widgetFinderLeer.contains("…"))
        assertTrue(S.widgetKeineDaten.isNotBlank() && S.widgetZuWenigPositionen.isNotBlank())
        // A card without rows shows its note, not an empty box
        val karte = WidgetKartenBau.stockFinderCard("", emptyList(), "", 1L)
        val z = WidgetKarten.trimCard(karte, breite, heightOf(2))
        assertEquals(S.widgetFinderLeer, z.hinweis)
        assertTrue(z.zeilen.isEmpty())
    }

    // ------------------------------------------------------------ Signals: the same calculation as the security page

    @Test fun signalRowsAreSameForPageAndWidget() {
        val zeilen = app.tryfolio.widgetSignalRows(null, null, null, Signale.Optionen(3, 1, 2, 1.0e6))
        assertEquals(1, zeilen.size)
        assertEquals(S.sgOptionsValue(3, 1, 2), zeilen[0].wert)
        // Different state of the page, different row: the widget takes it over
        val neu = app.tryfolio.widgetSignalRows(null, null, null, Signale.Optionen(3, 0, 3, 1.0e6))
        assertEquals(S.sgOptionsValue(3, 0, 3), neu[0].wert)
    }
}
