package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.PriceAlert
import app.tryfolio.data.Quote
import app.tryfolio.i18n.AlarmNachbesserung0812Texte
import app.tryfolio.i18n.AlarmRadar0812Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Rework 08.12. (alerts, watchlist): quiet hours with a joint follow-up notification, triggered price marks, view per list by the
// fixed ID, sort order remembered, wide wordmarks of the index logos.
class Nachbesserung0812ATest {

    private val now = 1_800_000_000_000L

    private fun quote(price: Double, symbol: String = "SAP.DE") = mapOf(symbol to Quote(symbol, price = price, prevClose = 100.0, updatedAt = now))

    // ---- Quiet hours

    @Test fun ruheMerktAlarmeVorUndMeldetNachDemEndeEinmal() {
        val e = AlarmEinstellung(ruheAn = true, ruheVon = 22 * 60, ruheBis = 7 * 60)
        // 23:30 is within quiet hours, 07:00 no longer
        assertTrue(RuheBuendel.leise(e, 23 * 60 + 30, zeitkritisch = false))
        assertFalse(RuheBuendel.leise(e, 23 * 60 + 30, zeitkritisch = true))
        assertFalse(RuheBuendel.leise(e, 12 * 60, zeitkritisch = false))
        val wartend = e.aufgeschoben("alert-1-1").aufgeschoben("alert-1-2").aufgeschoben("alert-1-1")
        assertEquals(listOf("alert-1-1", "alert-1-2"), wartend.aufgeschoben)
        // Nothing in the middle of quiet hours, due afterwards
        assertFalse(RuheBuendel.faellig(wartend, 3 * 60))
        assertTrue(RuheBuendel.faellig(wartend, 7 * 60))
        // Quiet hours switched off: the collected ones go out then too
        assertTrue(RuheBuendel.faellig(wartend.copy(ruheAn = false), 3 * 60))
        assertFalse(RuheBuendel.faellig(wartend.nachgemeldet(listOf("alert-1-1", "alert-1-2")), 7 * 60))
        // What was added during the notification stays pending
        assertEquals(listOf("alert-1-2"), wartend.nachgemeldet(listOf("alert-1-1")).aufgeschoben)
    }

    @Test fun aufgeschobenesUeberlebtDasSpeichern() {
        val e = AlarmEinstellung(ruheAn = true).aufgeschoben("alert-9-3").aufgeschoben("alert-9-4")
        assertEquals(listOf("alert-9-3", "alert-9-4"), AlarmEinstellung.lesen(e.kodieren()).aufgeschoben)
        assertEquals(emptyList<String>(), AlarmEinstellung.lesen(AlarmEinstellung().kodieren()).aufgeschoben)
        // IDs with separators are not remembered
        assertEquals(emptyList<String>(), AlarmEinstellung().aufgeschoben("a,b").aufgeschoben("c;d").aufgeschoben("").aufgeschoben)
    }

    @Test fun gemeinsameMitteilungHatZeilenUndZaehltDenRest() {
        assertEquals("Apple: Kurs über 200 €", RuheBuendel.zeile("Apple", "• Kurs über 200 €\nweitere Zeile"))
        assertEquals("Apple steigt 3,2 %", RuheBuendel.zeile("Apple", "Apple steigt 3,2 %"))
        assertEquals("Apple", RuheBuendel.zeile("Apple", ""))
        val viele = (1..12).map { "Z$it" }
        val text = RuheBuendel.text(viele) { "und $it weitere" }.split("\n")
        assertEquals(RuheBuendel.MAX_ZEILEN, text.size)
        assertEquals("und 5 weitere", text.last())
        assertEquals(3, RuheBuendel.text(listOf("a", "b", "c")) { "x" }.split("\n").size)
    }

    // ---- Price marks stay triggered

    @Test fun kursmarkeBleibtAusgeloestUndMeldetNichtErneut() {
        val marke = PriceAlert("m", "SAP.DE", "SAP", 120.0, above = true, createdAt = now)
        val konto = Account(alerts = listOf(marke))
        val (nach, treffer) = Trading.checkAlerts(konto, quote(125.0), now)
        assertEquals(1, treffer.size)
        assertEquals(now, nach.alerts.single().ausgeloestAm)
        // No second notification even if the price stays high
        assertTrue(Trading.checkAlerts(nach, quote(130.0), now).second.isEmpty())
        // Armed again (ausgeloestAm 0) notifies at the next check
        val scharf = nach.copy(alerts = nach.alerts.map { it.copy(ausgeloestAm = 0L) })
        assertEquals(1, Trading.checkAlerts(scharf, quote(130.0), now).second.size)
    }

    @Test fun ausgeloesteMarkeZaehltNichtAlsKursmarkeInDerZusammenfassung() {
        val scharf = PriceAlert("a", "SAP.DE", "SAP", 150.0, above = true)
        val aus = PriceAlert("b", "SAP.DE", "SAP", 120.0, above = true, ausgeloestAm = now)
        val z = Wertglocke.zusammenfassung(
            listOf(scharf, aus), { it }, { l -> "Marken " + l.joinToString("/") { it.toInt().toString() } }, { "Bewegung" },
            ausgeloest = { n -> "ausgelöst $n" },
        )
        assertEquals("Marken 150  ausgelöst 1", z)
    }

    // ---- View per list by ID

    @Test fun ansichtHaengtAnDerKennungUndUeberlebtDasLoeschenAndererListen() {
        var a = Account(ersteListeName = "Erste")
        a = Watchlisten.neu(a, "Zweite")
        a = Watchlisten.neu(a, "Dritte")
        a = Watchlisten.kennungenVergeben(a)
        val ids = a.watchlisten.map { it.id }
        assertEquals(3, ids.toSet().size)
        assertTrue(ids.all { it.isNotBlank() })
        // IDs do not change if nothing is missing
        assertEquals(a, Watchlisten.kennungenVergeben(a))
        var text = WatchAnsicht.setzen("", ids[2], WatchAnsicht.Eintrag(WatchAnsicht.Kennzahl.BOERSENWERT, WatchAnsicht.Layout.KARTEN, "MANUAL"))
        text = WatchAnsicht.setzen(text, ids[1], WatchAnsicht.Eintrag(layout = WatchAnsicht.Layout.KARTEN))
        // The second list is deleted: the third moves up to position 1 but keeps its view
        val danach = Watchlisten.loeschen(a, 1)
        assertEquals(listOf(ids[0], ids[2]), danach.watchlisten.map { it.id })
        val ohneZweite = WatchAnsicht.entfernen(text, ids[1])
        val dritte = WatchAnsicht.von(ohneZweite, danach.watchlisten[1].id)
        assertEquals(WatchAnsicht.Kennzahl.BOERSENWERT, dritte.kennzahl)
        assertEquals(WatchAnsicht.Layout.KARTEN, dritte.layout)
        assertEquals("MANUAL", dritte.sortierung)
        assertTrue(WatchAnsicht.von(ohneZweite, ids[0]).vorgabe)
    }

    @Test fun loeschenDerErstenListeBringtDieKennungDerNaechstenMit() {
        var a = Account(ersteListeName = "Erste")
        a = Watchlisten.kennungenVergeben(Watchlisten.neu(a, "Zweite"))
        val zweiteId = a.weitereListen.single().id
        val danach = Watchlisten.loeschen(a, 0)
        assertEquals(zweiteId, danach.ersteListeId)
        assertEquals(listOf(zweiteId), danach.watchlisten.map { it.id })
    }

    @Test fun sortierungWirdGemerktUndNameIstDieVorgabe() {
        val text = WatchAnsicht.setzen("", "wl-1-1", WatchAnsicht.Eintrag(sortierung = "MANUAL"))
        assertEquals("wl-1-1:0:0:MANUAL", text)
        assertEquals("MANUAL", WatchAnsicht.von(text, "wl-1-1").sortierung)
        assertEquals("", WatchAnsicht.setzen(text, "wl-1-1", WatchAnsicht.Eintrag()))
        // Foreign characters in the sort order are thrown out
        assertEquals("", WatchAnsicht.lesen("wl-2:0:0:A B").getValue("wl-2").sortierung)
    }

    @Test fun alteAnsichtenMitStelleWandernAufDieKennung() {
        val alt = "0:1:1;2:3:0"
        assertTrue(WatchAnsicht.hatAlte(alt))
        val neu = WatchAnsicht.migrieren(alt, listOf("wl-a", "wl-b", "wl-c"))
        assertFalse(WatchAnsicht.hatAlte(neu))
        assertEquals(WatchAnsicht.Kennzahl.TAG_PROZENT, WatchAnsicht.von(neu, "wl-a").kennzahl)
        assertEquals(WatchAnsicht.Kennzahl.BOERSENWERT, WatchAnsicht.von(neu, "wl-c").kennzahl)
        assertTrue(WatchAnsicht.von(neu, "wl-b").vorgabe)
        // An entry with an ID wins over the old one with the position
        assertEquals("wl-a:1:1", WatchAnsicht.migrieren("wl-a:1:1;0:2:0", listOf("wl-a")))
    }

    // ---- Widget: sparkline and price column never take a whole word from the name

    @Test fun sparlinieUndKursspalteBrauchenPlatzNebenDemNamen() {
        val namen = listOf("Apple", "Nestlé", "Microsoft", "NVIDIA")
        val kurse = listOf("324,13 €", "94,24 €", "435,81 €", "120,18 €")
        val proz = listOf("+0,81 %", "−0,56 %", "+3,29 %", "−0,19 %")
        // Wide widget: everything is there
        assertTrue(app.tryfolio.data.WidgetSpalten.kursSichtbar(namen, kurse, proz, 400, 1f, app.tryfolio.data.WidgetSpalten.KURVE))
        assertTrue(app.tryfolio.data.WidgetSpalten.kurveSichtbar(namen, kurse, proz, 400, 1f, mitKurs = true))
        // 3 x 2 (about 232 dp) with font size 1.3: the price column is dropped, the line stays (the word Microsoft still fits)
        assertFalse(app.tryfolio.data.WidgetSpalten.kursSichtbar(namen, kurse, proz, 232, 1.3f, app.tryfolio.data.WidgetSpalten.KURVE))
        assertTrue(app.tryfolio.data.WidgetSpalten.kurveSichtbar(namen, kurse, proz, 232, 1.3f, mitKurs = false))
        // Even narrower: the line is dropped too, the name stays whole
        assertFalse(app.tryfolio.data.WidgetSpalten.kurveSichtbar(namen, kurse, proz, 200, 1.3f, mitKurs = false))
        // Short names, normal font: without the price column the line still fits
        val kurz = listOf("Apple", "SAP")
        assertFalse(app.tryfolio.data.WidgetSpalten.kursSichtbar(kurz, kurse.take(2), proz.take(2), 232, 1f, app.tryfolio.data.WidgetSpalten.KURVE))
        assertTrue(app.tryfolio.data.WidgetSpalten.kurveSichtbar(kurz, kurse.take(2), proz.take(2), 232, 1f, mitKurs = false))
        // Unknown width: show everything as before
        assertTrue(app.tryfolio.data.WidgetSpalten.kurveSichtbar(namen, kurse, proz, 0, 1.3f))
    }

    // ---- Texts and logos

    @Test fun beideSprachenHabenDieselbenSchluessel() {
        assertEquals(AlarmNachbesserung0812Texte.schluessel(true), AlarmNachbesserung0812Texte.schluessel(false))
        assertEquals(AlarmRadar0812Texte.schluessel(true), AlarmRadar0812Texte.schluessel(false))
    }

    @Test fun sigmaTextIstGrammatischRichtig() {
        val de = AlarmRadar0812Texte.text(true, "sigma.hinweis", "3,0 %", "2,5")
        assertTrue(de, de.startsWith("Meldet, wenn sich der Kurs heute um mindestens 3,0 % bewegt hat"))
        assertFalse(de.contains("bewegt ist"))
        val en = AlarmRadar0812Texte.text(false, "sigma.hinweis", "3.0%", "2.5")
        assertTrue(en, en.startsWith("Alerts when the price has moved at least 3.0%"))
    }

    @Test fun breiteWortmarkenGeltenAbDreiZuEins() {
        assertTrue(LogoAufloesung.zuBreit(256, 56))
        assertTrue(LogoAufloesung.zuBreit(300, 100))
        assertFalse(LogoAufloesung.zuBreit(256, 150))
        assertFalse(LogoAufloesung.zuBreit(100, 0))
    }

    @Test fun msciWeltHatDasGlobusZeichenUndLaenderindizesNicht() {
        assertTrue(IndexLogos.weltweit("^990100-USD-STRD"))
        assertFalse(IndexLogos.weltweit("^GSPC"))
        assertFalse(IndexLogos.weltweit("^737809-COP-STRD"))
        assertFalse(IndexLogos.weltweit("KEININDEX"))
        // No MSCI mark any more (it would be cropped in the tile), the country indices carry their flag
        assertNull(IndexLogos.url("^990100-USD-STRD"))
        assertEquals("CO", IndexLogos.land("^737809-COP-STRD"))
        assertEquals("JO", IndexLogos.land("^940000-JOD-STRD"))
    }
}
