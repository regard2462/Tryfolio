package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.KursFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

// [0.90] Der echte Weg: getippter Preis -> Fmt.kaufpreisAusEingabe -> Trading.importPosition -> ValuedPosition und KursFormat der
// Positionsseite, mit den echten Zeitstempeln der Yahoo-Tageskerzen von EURUSD=X (00:00 London = 23:00 UTC des Vortags im Sommer).
class Fassung090KaufpreisWegTest {
    private fun ms(s: String) = Instant.parse(s).toEpochMilli()
    private fun kerze(stempel: String, kurs: Double) = Candle(ms(stempel), kurs, kurs, kurs, kurs)

    // Auszug aus pruef090/kauftag/eurusd10.json: Stempel (UTC) und Schluss
    private val verlauf = listOf(
        kerze("2025-07-15T23:00:00Z", 1.1607391834259033), // Handelstag Mi 16.07.
        kerze("2025-07-16T23:00:00Z", 1.1635754108428955), // Do 17.07.
        kerze("2025-07-17T23:00:00Z", 1.161548137664795),  // Fr 18.07.
        kerze("2025-07-20T23:00:00Z", 1.1630746126174927), // Mo 21.07.
        kerze("2025-07-21T23:00:00Z", 1.1694538593292236), // Di 22.07.
        kerze("2025-07-22T23:00:00Z", 1.1739156246185303), // Mi 23.07.
        kerze("2026-12-14T23:00:00Z", 1.0739),             // Di 15.12.
        kerze("2026-12-15T23:00:00Z", 1.0742),             // Mi 16.12. (heute, laufende Kerze)
    )
    private val winter = listOf(
        kerze("2025-01-06T00:00:00Z", 1.0305347442626953),
        kerze("2025-01-07T00:00:00Z", 1.0386372804641724),
        kerze("2025-01-08T00:00:00Z", 1.034554123878479),
    ) + verlauf

    private val jetzt = ms("2026-12-16T09:00:00Z")
    // Kaufdatum wie im Importbildschirm: Mittag Ortszeit (Zuerich, Sommer UTC+2)
    private val kauf = ms("2025-07-21T10:00:00Z")

    // Kurs der Notierung (nativePrice durch price) weicht wie in der Praxis ein wenig vom Dollarkurs der Anzeige ab
    private val dollarAnzeige = 1.0739
    private val dollarNotierung = 1.0742

    @Before fun vorbereiten() {
        I18n.lang = Lang.EN
        Fmt.stufe = 0
        Fmt.basis = "USD"
        Fmt.basisJeEuro = dollarAnzeige
        Fmt.usdJeEuro = dollarAnzeige
        KaufTagKurs.setzen("USD", winter)
        KaufTagKurs.anzeige = { Fmt.anzeigeWaehrung to Fmt.anzeigeJeEuro }
    }

    @After fun zurueck() {
        KaufTagKurs.leeren()
        Fmt.stufe = 0; Fmt.usdJeEuro = 0.0; Fmt.basis = "EUR"; Fmt.basisJeEuro = 0.0
        I18n.lang = Lang.DE
    }

    private fun buchen(eingabe: Double, zeit: Long, heute: Double, stueck: Double = 5.0) =
        Trading.importPosition(Trading.fresh(), "MSFT", "Microsoft", stueck, Fmt.kaufpreisAusEingabe(eingabe, zeit, heute), zeit, jetzt)
            .account.positions.single()

    @Test fun kerzeAmHandelstagGiltFuerDasKaufdatum() {
        // Montag 21.07.: Kerze mit Stempel 20.07. 23:00 UTC, nicht die vom Dienstag
        assertEquals(1.1630746126174927, KaufTagKurs.kursFuerKauf("USD", kauf, dollarAnzeige), 1e-12)
        // Dienstag 22.07. bekommt die Kerze mit Stempel 21.07. 23:00
        assertEquals(1.1694538593292236, KaufTagKurs.kursFuerKauf("USD", ms("2025-07-22T10:00:00Z"), dollarAnzeige), 1e-12)
        // Samstag und Sonntag: Schluss vom Freitag 18.07. (Stempel 17.07. 23:00)
        assertEquals(1.161548137664795, KaufTagKurs.kursFuerKauf("USD", ms("2025-07-19T10:00:00Z"), dollarAnzeige), 1e-12)
        assertEquals(1.161548137664795, KaufTagKurs.kursFuerKauf("USD", ms("2025-07-20T10:00:00Z"), dollarAnzeige), 1e-12)
    }

    @Test fun winterstempelBeiNullUhrBleibenAmGleichenTag() {
        assertEquals(1.0386372804641724, KaufTagKurs.kursFuerKauf("USD", ms("2025-01-07T10:00:00Z"), dollarAnzeige), 1e-12)
        assertEquals(1.0305347442626953, KaufTagKurs.kursFuerKauf("USD", ms("2025-01-06T10:00:00Z"), dollarAnzeige), 1e-12)
        assertEquals(1.0305347442626953, KaufTagKurs.kursFuerKauf("USD", ms("2025-01-05T10:00:00Z"), dollarAnzeige), 1e-12) // Sonntag: vor Reihe
    }

    @Test fun handelstagDerKerze() {
        assertEquals(java.time.LocalDate.of(2025, 7, 21).toEpochDay(), KaufTagKurs.handelstag(ms("2025-07-20T23:00:00Z")))
        assertEquals(java.time.LocalDate.of(2025, 1, 7).toEpochDay(), KaufTagKurs.handelstag(ms("2025-01-07T00:00:00Z")))
        // Boersen mit Tageskerzen im UTC-Tagesverlauf (US, 13:30 UTC) bleiben am Tag
        assertEquals(java.time.LocalDate.of(2025, 7, 21).toEpochDay(), KaufTagKurs.handelstag(ms("2025-07-21T13:30:00Z")))
    }

    @Test fun msftMitNotierungswaehrungZeigtGenauDieEingabe() {
        // Anzeige USD, MSFT notiert in USD: das Positionsdetail rechnet mit dem Kurs der Notierung
        val nativ = KaufTagKurs.nativKurs("USD", "USD", dollarNotierung)
        assertEquals(dollarNotierung, nativ!!, 0.0)
        val p = buchen(510.05, kauf, nativ)
        val vp = ValuedPosition(p, price = 400.0, prevPrice = 400.0)
        val kf = KursFormat(null, null, 0.0, 0.0, dollarNotierung, "USD")
        assertEquals(dollarNotierung, kf.nativKurs!!, 0.0)
        // Durchschnittskurs wie das Positionsdetail ihn zeigt (kaufFaktor mit dem Kurs der Notierung)
        val avg = p.avgPrice * KaufTagKurs.faktor(p, "USD", kf.nativKurs!!) * kf.nativKurs!!
        assertEquals(510.05, avg, 1e-9)
        assertTrue(kf.preis(p.avgPrice * KaufTagKurs.faktor(p, "USD", kf.nativKurs!!)).contains("510.05"))
        // Buchung in Euro = Eingabe durch Kurs vom Handelstag
        assertEquals(510.05 / 1.1630746126174927, p.avgPrice, 1e-9)
        // Kaufwert der Depotliste (Fmt.money mit dem Kurs der Anzeige) = Stueck mal Eingabe
        assertEquals(5 * 510.05, Fmt.anzeige(vp.invested), 1e-6)
        assertEquals("$2,550.25", Fmt.money(vp.invested))
    }

    @Test fun andereWaehrungAlsNotierungZeigtGenauDieEingabe() {
        // Anzeige USD, Aktie notiert nicht in USD (kein Kurs der Notierung): Kurs der Anzeige
        assertNull(KaufTagKurs.nativKurs("USD", "EUR", 1.0))
        assertNull(KaufTagKurs.nativKurs("EUR", "EUR", 1.0))
        val p = buchen(233.0, kauf, dollarAnzeige, 10.0)
        val vp = ValuedPosition(p, price = 200.0, prevPrice = 200.0)
        assertEquals(233.0, p.avgPrice * KaufTagKurs.faktor(p, "USD", dollarAnzeige) * dollarAnzeige, 1e-9)
        assertEquals(2330.0, Fmt.anzeige(vp.invested), 1e-6)
    }

    @Test fun kaufHeuteZeigtGenauDieEingabeMitNotierungskurs() {
        val heute = ms("2026-12-16T08:00:00Z")
        val p = buchen(428.05, heute, dollarNotierung)
        assertEquals(428.05, p.avgPrice * KaufTagKurs.faktor(p, "USD", dollarNotierung) * dollarNotierung, 1e-9)
    }

    @Test fun vorschlagUndZeileSindDieselbeZahl() {
        // Schlusskurs in Euro (Tagesverlauf mit Kurs von heute umgerechnet): 509.90 Dollar
        val euro = 509.90 / dollarNotierung
        // Notierung in der Anzeigewaehrung: der echte Schlusskurs in Dollar, dem Preisfeld und der Zeile gemeinsam
        val nativ = Fmt.kaufpreisZurEingabe(euro, kauf, dollarNotierung, nativ = true)
        assertEquals(509.90, nativ, 1e-9)
        // Gebucht und angezeigt: wieder 509,90
        val p = buchen(nativ, kauf, dollarNotierung)
        assertEquals(509.90, p.avgPrice * KaufTagKurs.faktor(p, "USD", dollarNotierung) * dollarNotierung, 1e-9)
        // Euro-Aktie in Dollar-Anzeige: Euro-Preis mal Kurs vom Handelstag, Buchung gibt den Euro-Preis zurueck
        val z = Fmt.kaufpreisZurEingabe(233.0, kauf, dollarAnzeige, nativ = false)
        assertEquals(233.0 * 1.1630746126174927, z, 1e-9)
        assertEquals(233.0, Fmt.kaufpreisAusEingabe(z, kauf, dollarAnzeige), 1e-9)
    }

    @Test fun euroAnzeigeBleibt() {
        Fmt.basis = "EUR"; Fmt.basisJeEuro = 1.0; Fmt.stufe = 0
        // Anzeigewaehrung ist jetzt Euro (Stufe 0 = gewaehlte Waehrung)
        assertEquals(147.0, Fmt.kaufpreisAusEingabe(147.0, kauf), 0.0)
    }
}
