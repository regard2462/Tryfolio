package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Quote
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Side
import app.tryfolio.data.TxType
import app.tryfolio.i18n.Runde12Texte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NasdaqAbruf
import app.tryfolio.market.NasdaqAbrufe
import app.tryfolio.market.Symbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// Runde 12: Ausfalltest ohne Netz und mit abgeschaltetem Yahoo. Jeder Orderweg handelt nur zu einem aktuellen Kurs, leere Anzeigen
// nennen ihren Grund, fehlende Angaben machen ein Urteil nie guenstiger.
class Fassung081Runde12Test {

    private val jetzt = LocalDate.parse("2026-03-04").atTime(12, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
    private fun kurs(preis: Double, alterMs: Long, symbol: String = "UBER") = Quote(symbol, price = preis, updatedAt = jetzt - alterMs)

    // ------------------------------------------------------------ 1. Handelskurs: eine Regel, jeder Orderweg

    @Test fun regelStehtAnEinerStelleUndGiltFuerGemerkteKurseNicht() {
        assertEquals(300_000L, Runde12.HANDEL_MAX_ALTER_MS)
        assertFalse(Runde12.handelbar(null, jetzt))
        assertTrue(Runde12.handelbar(kurs(69.45, 10_000L), jetzt))
        assertTrue(Runde12.handelbar(kurs(69.45, 300_000L), jetzt))
        assertFalse(Runde12.handelbar(kurs(69.45, 301_000L), jetzt))
        // gemerkter Kurs des letzten Starts: updatedAt liegt Stunden zurueck oder fehlt
        assertFalse(Runde12.handelbar(kurs(69.45, 3 * 3_600_000L), jetzt))
        assertFalse(Runde12.handelbar(Quote("UBER", price = 69.45), jetzt))
        assertFalse(Runde12.handelbar(kurs(0.0, 1_000L), jetzt))
        // Trading.isQuoteFresh ist dieselbe Regel
        for (alter in listOf(0L, 299_999L, 300_000L, 300_001L, 9_999_999L)) {
            assertEquals(Trading.isQuoteFresh(kurs(10.0, alter), jetzt), Runde12.handelbar(kurs(10.0, alter), jetzt))
        }
    }

    @Test fun ticketPreisOhneAktuellenKursIstNull() {
        assertEquals(6.96, Runde12.ticketPreis(kurs(69.45, 1_000L), jetzt, 6.96), 1e-9)
        assertEquals(0.0, Runde12.ticketPreis(kurs(69.45, 600_000L), jetzt, 6.96), 1e-9)
        assertEquals(0.0, Runde12.ticketPreis(null, jetzt, 6.96), 1e-9)
    }

    private val schein = Derivative(id = "mf1", underlying = "UBER", underlyingName = "Uber", kind = DerivativeKind.KO_LONG, strike = 60.0, barrier = 60.0)

    private fun order(art: OrderType, seite: Side, limit: Double, produkt: Derivative? = null, id: String = "o1") =
        Order(id, produkt?.id ?: "UBER", "Uber", "UBER", seite, art, 1.0, limit, createdAt = jetzt - 3_600_000L, derivative = produkt)

    private fun konto(o: Order) = Trading.placeOrder(Account(cash = 100_000.0), o)

    @Test fun limitOrderAktieWirdOhneAktuellenKursNichtAusgeloest() {
        val a = konto(order(OrderType.LIMIT, Side.BUY, 1_000.0))
        val alt = Trading.runOrders(a, mapOf("UBER" to kurs(69.45, 20 * 60_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.OPEN, alt.orders.single().status)
        assertTrue(alt.transactions.none { it.type == TxType.BUY })
        val frisch = Trading.runOrders(a, mapOf("UBER" to kurs(69.45, 1_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.FILLED, frisch.orders.single().status)
    }

    @Test fun limitOrderDerivatWirdOhneAktuellenKursDesBasiswertsNichtAusgeloest() {
        val a = konto(order(OrderType.LIMIT, Side.BUY, 1_000.0, schein))
        val alt = Trading.runOrders(a, mapOf("UBER" to kurs(69.45, 20 * 60_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.OPEN, alt.orders.single().status)
        assertTrue(alt.positions.isEmpty())
        val ohne = Trading.runOrders(a, emptyMap(), jetzt, respectHours = false)
        assertEquals(OrderStatus.OPEN, ohne.orders.single().status)
        val frisch = Trading.runOrders(a, mapOf("UBER" to kurs(69.45, 1_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.FILLED, frisch.orders.single().status)
    }

    @Test fun stoppOrderWirdOhneAktuellenKursNichtAusgeloest() {
        val pos = app.tryfolio.data.Position("UBER", "Uber", "UBER", 10.0, 50.0, jetzt - 86_400_000L)
        val a = Trading.placeOrder(Account(cash = 1_000.0, positions = listOf(pos)), order(OrderType.STOP, Side.SELL, 80.0))
        val alt = Trading.runOrders(a, mapOf("UBER" to kurs(69.45, 20 * 60_000L)), jetzt, respectHours = false)
        assertEquals(OrderStatus.OPEN, alt.orders.single().status)
        assertEquals(10.0, alt.positions.single().qty, 1e-9)
    }

    @Test fun sparplanLaeuftOhneAktuellenKursNicht() {
        val tag = LocalDate.parse("2026-03-16").atTime(12, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val plan = SavingsPlan("p", "UBER", "Uber", 100.0, 2, createdAt = LocalDate.parse("2026-02-01").atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli())
        val konto = Account(cash = 500.0, plans = listOf(plan))
        val alt = Trading.runPlans(konto, mapOf("UBER" to Quote("UBER", price = 69.45, updatedAt = tag - 3_600_000L)), tag)
        assertTrue(alt.transactions.none { it.type == TxType.BUY })
        assertEquals(0, alt.plans.single().executions)
        val frisch = Trading.runPlans(konto, mapOf("UBER" to Quote("UBER", price = 69.45, updatedAt = tag - 1_000L)), tag)
        assertEquals(1, frisch.plans.single().executions)
    }

    // ------------------------------------------------------------ 2, 3. Gruende statt leerer Anzeigen

    @Test fun grundNennztZuerstDasNetzDannDieAbgeschalteteHauptquelle() {
        assertEquals(Runde12.Grund.NETZ, Runde12.grund(ohneVerbindung = true, hauptquelleAus = true))
        assertEquals(Runde12.Grund.NETZ, Runde12.grund(true, false))
        assertEquals(Runde12.Grund.QUELLE_AUS, Runde12.grund(false, true))
        assertEquals(Runde12.Grund.UNBEKANNT, Runde12.grund(false, false))
    }

    @Test fun abgeschaltetesYahooHatKeineHauptquelleMehrInDerKopfzeile() {
        val stufen = listOf(Quellenrang.Q.YAHOO, Quellenrang.Q.FINNHUB, Quellenrang.Q.MASSIVE)
        assertEquals(Quellenrang.Q.YAHOO, Runde12.hauptquelle(stufen) { true })
        assertEquals(Quellenrang.Q.FINNHUB, Runde12.hauptquelle(stufen) { it != Quellenrang.Q.YAHOO })
        assertNull(Runde12.hauptquelle(stufen) { false })
    }

    @Test fun abgeschaltetesYahooSperrtAlleYahooAdressenAufHttpEbene() {
        // Der Abfang der Quellen bricht jeden Abruf an diese Hosts ab; deshalb laufen Depot und Seiten nicht an Yahoo vorbei
        assertEquals(Quellenrang.Q.YAHOO, Quellenwahl.quelleZuHost("query1.finance.yahoo.com"))
        assertEquals(Quellenrang.Q.YAHOO, Quellenwahl.quelleZuHost("query2.finance.yahoo.com"))
        assertEquals(Quellenrang.Q.YAHOO, Quellenwahl.quelleZuHost("fc.yahoo.com"))
        val vorher = Quellenwahl.ausFlow.value
        try {
            Quellenwahl.setzen(setOf(Quellenrang.Q.YAHOO))
            assertFalse(Quellenwahl.erlaubt(Quellenrang.Q.YAHOO))
            assertTrue(Quellenwahl.hauptquelleAus())
        } finally {
            Quellenwahl.setzen(vorher)
        }
    }

    @Test fun aktienfinderBrichtBeiAbgeschaltetemYahooOderOhneNetzAb() {
        assertTrue(Runde12.kennzahlenAbbrechen(sammelLeer = true, ohneVerbindung = true, yahooAus = false, anzahl = 5, ergaenzungMax = 20))
        assertTrue(Runde12.kennzahlenAbbrechen(true, false, true, 100, 20))
        // kleine Listen (Wertpapierseite) behalten die Ergaenzung aus anderen Quellen
        assertFalse(Runde12.kennzahlenAbbrechen(true, false, true, 5, 20))
        assertFalse(Runde12.kennzahlenAbbrechen(false, true, true, 100, 20))
        assertFalse(Runde12.kennzahlenAbbrechen(true, false, false, 100, 20))
    }

    @Test fun ladeanzeigeHaeltNichtEwig() {
        assertFalse(Runde12.fristAbgelaufen(1_000L, 1_000L + 19_999L))
        assertTrue(Runde12.fristAbgelaufen(1_000L, 1_000L + Runde12.LADEFRIST_MS))
        assertTrue(Runde12.fristAbgelaufen(5_000L, 1_000L))
    }

    @Test fun kachelnOhneBezugskursWerdenGezaehlt() {
        assertEquals(2, Runde12.ohneAenderung(listOf(1.0, null, -0.5, null)))
        assertEquals(0, Runde12.ohneAenderung(emptyList()))
    }

    // ------------------------------------------------------------ 6. Gattung aus gemerkten Stammdaten

    @Test fun gemerkteGattungBleibtOhneNetzErhalten() {
        assertEquals("art|ZZETF", Runde12.artSchluessel("ZZETF"))
        val gelesen = Runde12.artLesen("art|ZZETF", "ETF")
        assertEquals("ZZETF" to AssetType.ETF, gelesen)
        assertNull(Runde12.artLesen("ZZETF", "ETF"))
        assertNull(Runde12.artLesen("art|ZZETF", "Unsinn"))
        assertNull(Runde12.artLesen("art|", "ETF"))
        // beim Start eingelesen: der ETF ist ohne Abruf ein ETF und keine Aktie
        gelesen?.let { (s, a) -> Symbols.merkeArt(s, a) }
        assertEquals(AssetType.ETF, Symbols.typeOf("ZZETF"))
        assertEquals(AssetType.STOCK, Symbols.typeOf("ZZAKTIE"))
    }

    // ------------------------------------------------------------ 5. Wertungen mit fehlenden Angaben

    @Test fun festesUrteilNurWennFehlendeKriterienEsNichtAendernKoennen() {
        val stufe = { p: Int -> if (p >= 4) "kauf" else if (p < 0) "minus" else "mitte" }
        assertEquals("kauf", Runde12.festesUrteil(4, 0, stufe))
        assertNull(Runde12.festesUrteil(1, 3, stufe))
        assertEquals("kauf", Runde12.festesUrteil(9, 3, stufe))
        assertEquals("minus", Runde12.festesUrteil(-9, 3, stufe))
        // Eigenschaft: ein festes Urteil ist in jedem Ausgang gleich, also nie guenstiger als mit allen Angaben
        for (p in -13..13) for (f in 0..13) {
            val u = Runde12.festesUrteil(p, f, stufe)
            if (u != null) {
                assertEquals(u, stufe(p - f)); assertEquals(u, stufe(p + f))
            }
        }
    }

    private fun voll() = Levermann.Eingabe(
        ekRendite = 25.0, ebitMarge = 15.0, ekQuote = 30.0, kgv = 10.0, kgvSchnitt = 10.0, note = 3.0, analysten = 10, zahlen = 2.0,
        revision = 6.0, kurs6 = 6.0, kurs12 = 6.0, umkehr = listOf(-1.0, -1.0, -1.0), gewinnwachstum = 10.0, boersenwert = 10e9,
    )

    @Test fun levermannMitAllenAngabenUrteiltWieVorher() {
        val e = Levermann.berechne(voll())
        assertTrue(e.vollstaendig)
        assertEquals(Bewertungsblick.Ampel.GRUEN, Levermann.ampel(e))
        assertEquals(true, e.kauf)
    }

    @Test fun levermannOhneEinenTeilDerAngabenGibtKeinGuenstigeresUrteil() {
        // Ausfalltest: ohne Netz fehlen Kennzahlen und Kursreihen, die vorhandenen ergeben +4 von 13
        val e = Levermann.berechne(Levermann.Eingabe(ekRendite = 25.0, kgv = 10.0, kurs6 = 6.0, kurs12 = 6.0, boersenwert = 10e9))
        assertFalse(e.vollstaendig)
        assertTrue(e.bewertet < e.moeglich)
        assertEquals(13, e.moeglich)
        assertEquals(4, e.punkte)
        // kein "Eher kaufend" und keine Gelb-Einstufung aus den wenigen Zahlen: kein Urteil
        assertNull(Levermann.ampel(e))
        assertNull(e.kauf)
    }

    @Test fun levermannMitFehlendenAngabenBleibtBeiFestemUrteil() {
        // Zwei Kriterien fehlen, selbst mit zwei Minuspunkten waere die Schwelle erreicht
        val e = Levermann.berechne(voll().copy(zahlen = null, revision = null))
        assertFalse(e.vollstaendig)
        assertEquals(Bewertungsblick.Ampel.GRUEN, Levermann.ampel(e))
        // Ohne alle Angaben: keine Wertung
        assertNull(Levermann.ampel(Levermann.berechne(Levermann.Eingabe())))
    }

    private fun pio(vararg p: Boolean?) = Qualitaet.Piotroski(
        "2025", "2024", p.mapIndexed { i, b -> Qualitaet.Pruefung(Qualitaet.Punkt.entries[i], b) },
    )

    @Test fun piotroskiStufeBrauchtFesteGrundlage() {
        // alle neun geprueft: wie bisher
        assertEquals(Qualitaet.Stufe.STARK, Qualitaet.stufe(pio(true, true, true, true, true, true, true, false, false)))
        assertEquals(Qualitaet.Stufe.SCHWACH, Qualitaet.stufe(pio(true, true, true, false, false, false, false, false, false)))
        // sechs geprueft, sechs erfuellt: mit den drei fehlenden waeren es 6 bis 9 Punkte, also mittel oder stark
        assertNull(Qualitaet.stufe(pio(true, true, true, true, true, true, null, null, null)))
        // acht geprueft, sieben erfuellt: stark in jedem Ausgang
        assertEquals(Qualitaet.Stufe.STARK, Qualitaet.stufe(pio(true, true, true, true, true, true, true, false, null)))
        // unter sechs geprueften keine Stufe
        assertNull(Qualitaet.stufe(pio(true, true, true, true, true, null, null, null, null)))
    }

    @Test fun waageAusWenigenAngabenTraegtEinenVorbehalt() {
        val eins = BullBear.waage(listOf(BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.WACHSTUM)))
        assertNotNull(eins)
        assertEquals(1, eins!!.anzahl)
        assertTrue(eins.duenn)
        val drei = BullBear.waage(List(3) { BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.WACHSTUM) })
        assertFalse(drei!!.duenn)
        // Waagen ohne Punktezahl (Rohstoffe) bekommen keinen Vorbehalt
        assertFalse(BullBear.Waage(10, BullBear.Stufe.AUSGEWOGEN, 1.0, 0.5).duenn)
    }

    // ------------------------------------------------------------ Nasdaq-Pause nach Netzrueckkehr

    @Test fun netzRueckkehrErreichtAlleAbruferDerNasdaq() = kotlinx.coroutines.runBlocking {
        val zeit = 1_000_000L
        val kalender = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(0, null) }, uhr = { zeit }, abstandMs = 0)
        val kette = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(0, null) }, uhr = { zeit }, abstandMs = 0)
        kalender.holen("a", { 60_000L }) { it }
        kette.holen("b", { 60_000L }) { it }
        assertTrue(kalender.pausiert())
        assertTrue(kette.pausiert())
        NasdaqAbrufe.netzNeu()
        assertFalse(kalender.pausiert())
        assertFalse(kette.pausiert())
        // eine Ablehnung bleibt
        val abgelehnt = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(429, null) }, uhr = { zeit }, abstandMs = 0)
        abgelehnt.holen("c", { 60_000L }) { it }
        NasdaqAbrufe.netzNeu()
        assertTrue(abgelehnt.pausiert())
    }

    @Test fun optionsketteWertetKeineVerbindungNichtAlsFehlerMitLangerPause() = kotlinx.coroutines.runBlocking {
        // Die Kette der Nasdaq nutzt denselben Abrufer: Code 0 pausiert nur zehn Sekunden und zaehlt nicht als Fehler
        var zeit = 1_000_000L
        val kette = NasdaqAbruf(netz = { _ -> MarketApi.Antwort(0, null) }, uhr = { zeit }, abstandMs = 0)
        kette.holen("kette", { 60_000L }) { it }
        assertTrue(kette.pausiert())
        zeit += 10_001L
        assertFalse(kette.pausiert())
    }

    // ------------------------------------------------------------ Texte

    @Test fun texteHabenBeideSprachenMitDenselbenSchluesseln() {
        assertEquals(Runde12Texte.schluessel(true), Runde12Texte.schluessel(false))
        for (s in Runde12Texte.schluessel(true)) {
            val de = Runde12Texte.text(true, s, "A", "B")
            val en = Runde12Texte.text(false, s, "A", "B")
            assertTrue(s, de.isNotBlank() && en.isNotBlank())
            // keine Gedankenstriche, keine Fragen
            for (t in listOf(de, en)) {
                assertFalse(s, t.contains('–') || t.contains('—') || t.contains(" - "))
                assertFalse(s, t.contains('?'))
                assertFalse(s, t.contains("{0}") || t.contains("{1}"))
            }
        }
    }

    @Test fun textePlatzhalterWerdenGefuellt() {
        assertEquals("Unvollständig: 3 von 13 Kriterien", Runde12Texte.text(true, "lev.unvoll", "3", "13"))
        assertEquals("Incomplete: 3 of 13 criteria", Runde12Texte.text(false, "lev.unvoll", "3", "13"))
        assertEquals("Ohne aktuellen Kurs kann nicht gehandelt werden. Yahoo Finance ist abgeschaltet.", Runde12Texte.text(true, "han.aus", "Yahoo Finance"))
    }
}
