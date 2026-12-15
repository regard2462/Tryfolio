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

// Nachbesserung 08.12. (Alarme, Watchlist): Ruhezeit mit gemeinsamer Nachmeldung, ausgeloeste Kursmarken, Ansicht je Liste an der
// festen Kennung, Sortierart gemerkt, breite Wortmarken der Index-Logos.
class Nachbesserung0812ATest {

    private val now = 1_800_000_000_000L

    private fun quote(price: Double, symbol: String = "SAP.DE") = mapOf(symbol to Quote(symbol, price = price, prevClose = 100.0, updatedAt = now))

    // ---- Ruhezeit

    @Test fun ruheMerktAlarmeVorUndMeldetNachDemEndeEinmal() {
        val e = AlarmEinstellung(ruheAn = true, ruheVon = 22 * 60, ruheBis = 7 * 60)
        // 23:30 liegt in der Ruhezeit, 07:00 nicht mehr
        assertTrue(RuheBuendel.leise(e, 23 * 60 + 30, zeitkritisch = false))
        assertFalse(RuheBuendel.leise(e, 23 * 60 + 30, zeitkritisch = true))
        assertFalse(RuheBuendel.leise(e, 12 * 60, zeitkritisch = false))
        val wartend = e.aufgeschoben("alert-1-1").aufgeschoben("alert-1-2").aufgeschoben("alert-1-1")
        assertEquals(listOf("alert-1-1", "alert-1-2"), wartend.aufgeschoben)
        // Mitten in der Ruhezeit nichts, danach faellig
        assertFalse(RuheBuendel.faellig(wartend, 3 * 60))
        assertTrue(RuheBuendel.faellig(wartend, 7 * 60))
        // Ruhezeit ausgeschaltet: auch dann geht das Gesammelte hinaus
        assertTrue(RuheBuendel.faellig(wartend.copy(ruheAn = false), 3 * 60))
        assertFalse(RuheBuendel.faellig(wartend.nachgemeldet(listOf("alert-1-1", "alert-1-2")), 7 * 60))
        // Was waehrend der Meldung dazukam, bleibt vorgemerkt
        assertEquals(listOf("alert-1-2"), wartend.nachgemeldet(listOf("alert-1-1")).aufgeschoben)
    }

    @Test fun aufgeschobenesUeberlebtDasSpeichern() {
        val e = AlarmEinstellung(ruheAn = true).aufgeschoben("alert-9-3").aufgeschoben("alert-9-4")
        assertEquals(listOf("alert-9-3", "alert-9-4"), AlarmEinstellung.lesen(e.kodieren()).aufgeschoben)
        assertEquals(emptyList<String>(), AlarmEinstellung.lesen(AlarmEinstellung().kodieren()).aufgeschoben)
        // Kennungen mit Trennzeichen werden nicht gemerkt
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

    // ---- Kursmarken bleiben ausgeloest stehen

    @Test fun kursmarkeBleibtAusgeloestUndMeldetNichtErneut() {
        val marke = PriceAlert("m", "SAP.DE", "SAP", 120.0, above = true, createdAt = now)
        val konto = Account(alerts = listOf(marke))
        val (nach, treffer) = Trading.checkAlerts(konto, quote(125.0), now)
        assertEquals(1, treffer.size)
        assertEquals(now, nach.alerts.single().ausgeloestAm)
        // Selbst bei weiter hohem Kurs keine zweite Meldung
        assertTrue(Trading.checkAlerts(nach, quote(130.0), now).second.isEmpty())
        // Wieder scharf (ausgeloestAm 0) meldet bei der naechsten Pruefung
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

    // ---- Ansicht je Liste an der Kennung

    @Test fun ansichtHaengtAnDerKennungUndUeberlebtDasLoeschenAndererListen() {
        var a = Account(ersteListeName = "Erste")
        a = Watchlisten.neu(a, "Zweite")
        a = Watchlisten.neu(a, "Dritte")
        a = Watchlisten.kennungenVergeben(a)
        val ids = a.watchlisten.map { it.id }
        assertEquals(3, ids.toSet().size)
        assertTrue(ids.all { it.isNotBlank() })
        // Kennungen aendern sich nicht, wenn nichts fehlt
        assertEquals(a, Watchlisten.kennungenVergeben(a))
        var text = WatchAnsicht.setzen("", ids[2], WatchAnsicht.Eintrag(WatchAnsicht.Kennzahl.BOERSENWERT, WatchAnsicht.Layout.KARTEN, "MANUAL"))
        text = WatchAnsicht.setzen(text, ids[1], WatchAnsicht.Eintrag(layout = WatchAnsicht.Layout.KARTEN))
        // Die zweite Liste wird geloescht: die dritte rueckt an Stelle 1, behaelt aber ihre Ansicht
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
        // Fremde Zeichen in der Sortierart fliegen raus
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
        // Ein Eintrag mit Kennung gewinnt gegen den alten mit der Stelle
        assertEquals("wl-a:1:1", WatchAnsicht.migrieren("wl-a:1:1;0:2:0", listOf("wl-a")))
    }

    // ---- Widget: Sparlinie und Kursspalte nehmen dem Namen nie ein ganzes Wort

    @Test fun sparlinieUndKursspalteBrauchenPlatzNebenDemNamen() {
        val namen = listOf("Apple", "Nestlé", "Microsoft", "NVIDIA")
        val kurse = listOf("324,13 €", "94,24 €", "435,81 €", "120,18 €")
        val proz = listOf("+0,81 %", "−0,56 %", "+3,29 %", "−0,19 %")
        // Breites Widget: alles steht da
        assertTrue(app.tryfolio.data.WidgetSpalten.kursSichtbar(namen, kurse, proz, 400, 1f, app.tryfolio.data.WidgetSpalten.KURVE))
        assertTrue(app.tryfolio.data.WidgetSpalten.kurveSichtbar(namen, kurse, proz, 400, 1f, mitKurs = true))
        // 3 x 2 (etwa 232 dp) mit Schriftgroesse 1,3: die Kursspalte entfaellt, die Linie bleibt (Wort Microsoft passt noch)
        assertFalse(app.tryfolio.data.WidgetSpalten.kursSichtbar(namen, kurse, proz, 232, 1.3f, app.tryfolio.data.WidgetSpalten.KURVE))
        assertTrue(app.tryfolio.data.WidgetSpalten.kurveSichtbar(namen, kurse, proz, 232, 1.3f, mitKurs = false))
        // Noch schmaler: auch die Linie entfaellt, der Name bleibt ganz
        assertFalse(app.tryfolio.data.WidgetSpalten.kurveSichtbar(namen, kurse, proz, 200, 1.3f, mitKurs = false))
        // Kurze Namen, normale Schrift: ohne Kursspalte passt die Linie noch
        val kurz = listOf("Apple", "SAP")
        assertFalse(app.tryfolio.data.WidgetSpalten.kursSichtbar(kurz, kurse.take(2), proz.take(2), 232, 1f, app.tryfolio.data.WidgetSpalten.KURVE))
        assertTrue(app.tryfolio.data.WidgetSpalten.kurveSichtbar(kurz, kurse.take(2), proz.take(2), 232, 1f, mitKurs = false))
        // Unbekannte Breite: wie bisher alles zeigen
        assertTrue(app.tryfolio.data.WidgetSpalten.kurveSichtbar(namen, kurse, proz, 0, 1.3f))
    }

    // ---- Texte und Logos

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
        // Kein MSCI-Zeichen mehr (es wuerde in der Kachel beschnitten), die Laenderindizes tragen ihre Flagge
        assertNull(IndexLogos.url("^990100-USD-STRD"))
        assertEquals("CO", IndexLogos.land("^737809-COP-STRD"))
        assertEquals("JO", IndexLogos.land("^940000-JOD-STRD"))
    }
}
