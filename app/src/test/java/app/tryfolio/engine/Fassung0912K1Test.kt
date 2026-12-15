package app.tryfolio.engine

import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import app.tryfolio.i18n.Welle1SecTexte
import app.tryfolio.market.AchtK
import app.tryfolio.market.AchtKAbruf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [0912 Agent K1] Verwaesserung an echten Wortlauten nachgeschaerft (Zahlen mit Punkt, Abkuerzungen mit Punkt, Betrag auf der Titelseite),
// Deckblatt-Haken zur Fehlerkorrektur im Inline-XBRL, Termine im Ereignisblatt des Charts. Die Texte sind selbst formuliert, keine Kopien.
class Fassung0912K1Test {

    // ------------------------------------------------------------ ATM

    // Aufbau einer Prospektergaenzung: Betrag auf der Titelseite, dann Programm in Anfuehrungszeichen, eine Zahl mit Punkt, Vertrag mit anderem Namen
    private val ergaenzung = "SUPPLEMENT NO. 4 DATED JUNE 2, 2027 To Prospectus dated March 1, 2027 Filed pursuant to Rule 424(b)(5) BEISPIEL HOLDINGS, INC. " +
        "Up to \$3,250,000 Common Stock This supplement relates to our “at the market offering” program and raises the amount of shares of common " +
        "stock, par value \$0.0001 per share, that we may sell from time to time through Muster Securities & Co., LLC (the “Agent”) under our At Market " +
        "Issuance Sales Agreement, dated March 1, 2027."

    @Test
    fun zahlMitPunktUnterbrichtDenSatzNicht() {
        val a = VerwaesserungText.atm(ergaenzung)
        assertNotNull(a)
        // Betrag steht auf der Titelseite, weit vor dem Vertrag
        assertEquals(3_250_000.0, a!!.betrag!!, 1.0)
    }

    @Test
    fun abkuerzungenMitPunktUnterbrechenNicht() {
        val t = "We entered into an at the market offering program through H.C. Muster & Co., LLC, as sales agent of our common stock, and a Sales Agreement with them dated March 2, 2027."
        assertNotNull(VerwaesserungText.atm(t))
    }

    @Test
    fun kreditrahmenAufDerTitelseiteIstKeinATMBetrag() {
        val t = "Item 1.01 Entry into a Material Definitive Agreement. Up to \$20,000,000 may be drawn under the revolving credit facility. The company also entered into an " +
            "at the market sales agreement with Muster Securities LLC to sell shares of its common stock from time to time."
        val a = VerwaesserungText.atm(t)
        assertNotNull(a)
        assertNull(a!!.betrag)
    }

    @Test
    fun einBlosesAtTheMarketOhneAktienGenuegtWeiterNicht() {
        assertNull(VerwaesserungText.atm("Orders are executed at the market price on the exchange."))
        assertNull(VerwaesserungText.atm("The bank trades its own bonds at the market. No sales agreement is involved."))
    }

    // ------------------------------------------------------------ Deckblatt-Haken

    private fun tag(name: String, format: String, inhalt: String) =
        "<ix:nonNumeric contextRef=\"c-1\" name=\"$name\" format=\"$format\" id=\"f-1\">$inhalt</ix:nonNumeric>"

    @Test
    fun hakenGesetzt() {
        val html = "<html>" + tag("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-true", "&#9746;") +
            tag("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", "ixt:fixed-true", "&#9746;") + "</html>"
        assertEquals(BerichtKorrektur.KORREKTUR or BerichtKorrektur.RUECKFORDERUNG, BerichtKorrektur.lesen(html))
    }

    @Test
    fun nurDieKorrekturGesetzt() {
        val html = tag("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:booleantrue", "x") + tag("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", "ixt:booleanfalse", "x")
        assertEquals(BerichtKorrektur.KORREKTUR, BerichtKorrektur.lesen(html))
    }

    @Test
    fun hakenNichtGesetztOderFehlend() {
        // Apple, Microsoft und Super Micro tragen den ersten Haken ungesetzt
        assertEquals(0, BerichtKorrektur.lesen(tag("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-false", "&#9744;")))
        assertEquals(0, BerichtKorrektur.lesen("<ix:nonNumeric name=\"dei:EntityRegistrantName\">Beispiel</ix:nonNumeric>"))
        assertEquals(0, BerichtKorrektur.lesen(""))
    }

    @Test
    fun haekchenFeldOhneFormatLiestDasZeichen() {
        assertEquals(BerichtKorrektur.KORREKTUR, BerichtKorrektur.lesen("<ix:nonNumeric name='dei:DocumentFinStmtErrorCorrectionFlag' format='ixt-sec:boolballotbox'>&#9746;</ix:nonNumeric>"))
        assertEquals(0, BerichtKorrektur.lesen("<ix:nonNumeric name='dei:DocumentFinStmtErrorCorrectionFlag' format='ixt-sec:boolballotbox'>&#9744;</ix:nonNumeric>"))
    }

    // ------------------------------------------------------------ Warnzeichen aus gelesenen Berichten

    private val liste = listOf(
        AchtK.Meldung("0001-26-000001", "10-K/A", "2026-10-02", emptySet(), "form10ka.htm"),
        AchtK.Meldung("0001-26-000002", "10-Q", "2026-08-01", emptySet(), "form10q.htm"),
        AchtK.Meldung("0001-26-000004", "10-K", "2026-03-01", emptySet(), "form10k.htm"),
        AchtK.Meldung("0001-26-000003", "8-K", "2026-07-01", setOf("5.02"), "form8k.htm"),
        AchtK.Meldung("0001-20-000009", "10-K", "2020-03-01", emptySet(), "alt.htm"),
    )

    @Test
    fun kandidatenSindDieUngelesenenJahresberichteDerLetztenZweiJahre() {
        val heute = LocalDate.of(2026, 12, 9)
        // 10-Q tragen die Haken nicht, 8-K und alte Berichte zaehlen nicht
        val k = AchtK.berichtKandidaten(liste, heute, emptySet(), 3)
        assertEquals(listOf("0001-26-000001", "0001-26-000004"), k.map { it.accession })
        val schon = setOf(AchtK.detailKey("0001-26-000001", AchtK.Art.BERICHT_KORREKTUR))
        assertEquals(listOf("0001-26-000004"), AchtK.berichtKandidaten(liste, heute, schon, 3).map { it.accession })
    }

    @Test
    fun einBerichtOhneHakenIstKeinWarnzeichen() {
        val heute = LocalDate.of(2026, 12, 9)
        val d = mapOf(AchtK.detailKey("0001-26-000001", AchtK.Art.BERICHT_KORREKTUR) to AchtK.Detail(form = "10-K/A", routine = true))
        assertTrue(AchtK.berichtKorrekturen(liste, heute, d).isEmpty())
    }

    @Test
    fun mehrereBerichteMitHakenSindEinWarnzeichen() {
        val heute = LocalDate.of(2026, 12, 9)
        val d = mapOf(
            AchtK.detailKey("0001-26-000001", AchtK.Art.BERICHT_KORREKTUR) to AchtK.Detail(form = "10-K/A", ernst = true),
            AchtK.detailKey("0001-26-000004", AchtK.Art.BERICHT_KORREKTUR) to AchtK.Detail(form = "10-K"),
        )
        val w = AchtK.berichtKorrekturen(liste, heute, d)
        assertEquals(1, w.size)
        assertEquals("0001-26-000001", w[0].accession)
        assertEquals(2, w[0].detail!!.anzahl)
        assertTrue(AchtK.zaehlt(w[0]))
        // mit Rueckforderungsanalyse schwer
        assertTrue(AchtK.schwer(w[0]))
        assertEquals(1, AchtK.anzahl(w))
        // dieselbe Liste geht auch durch die allgemeine Warnzeichenrechnung
        assertEquals(1, AchtK.warnzeichen(liste, heute, emptyMap(), d).count { it.art == AchtK.Art.BERICHT_KORREKTUR })
    }

    @Test
    fun ankuendigungPerAchtKZaehltNichtDoppelt() {
        val heute = LocalDate.of(2026, 12, 9)
        val mit = liste + AchtK.Meldung("0001-26-000007", "8-K", "2026-09-20", setOf("4.02"), "form8k402.htm")
        val d = mapOf(AchtK.detailKey("0001-26-000001", AchtK.Art.BERICHT_KORREKTUR) to AchtK.Detail(form = "10-K/A", ernst = true))
        val w = AchtK.berichtKorrekturen(mit, heute, d)
        // Zeile bleibt (zeigt die Rueckforderungsanalyse), zaehlt aber nicht, weil Item 4.02 dieselbe Neufassung schon meldet
        assertEquals(1, w.size)
        assertFalse(AchtK.zaehlt(w[0]))
        assertEquals(0, AchtK.anzahl(w))
        // eine 8-K 4.02 lange davor gehoert nicht dazu
        val alt = liste + AchtK.Meldung("0001-26-000008", "8-K", "2026-01-05", setOf("4.02"), "form8k402b.htm")
        assertTrue(AchtK.zaehlt(AchtK.berichtKorrekturen(alt, heute, d)[0]))
    }

    @Test
    fun deckblattWirdNurBisHinterDieHakenGelesen() {
        val filler = " ".repeat(200_000)
        val html = filler + tag("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-true", "x") +
            tag("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", "ixt:fixed-true", "x") + " ".repeat(2_000_000)
        val roh = AchtKAbruf.deckblattLesen(java.io.ByteArrayInputStream(html.toByteArray())).bytes
        assertTrue("Lesen endet kurz hinter den Haken, war " + roh.size, roh.size < 230_000)
        assertEquals(BerichtKorrektur.KORREKTUR or BerichtKorrektur.RUECKFORDERUNG, BerichtKorrektur.lesen(String(roh, Charsets.UTF_8)))
    }

    @Test
    fun hakenAnDerGrenzeZweierStueckeWerdenGefunden() {
        // Der Name liegt quer ueber der Grenze des ersten Lesestuecks (16 384 Byte)
        val html = " ".repeat(16_384 - 30) + tag("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-true", "x") + " ".repeat(100_000)
        val roh = AchtKAbruf.deckblattLesen(java.io.ByteArrayInputStream(html.toByteArray())).bytes
        assertEquals(BerichtKorrektur.KORREKTUR, BerichtKorrektur.lesen(String(roh, Charsets.UTF_8)))
        assertTrue(roh.size < 60_000)
    }

    @Test
    fun ohneHakenWirdBisZurGrenzeGelesen() {
        val d = AchtKAbruf.deckblattLesen(java.io.ByteArrayInputStream(ByteArray(BerichtKorrektur.LESE_BYTES + 500_000) { 32 }))
        assertTrue(d.abgeschnitten)
        assertFalse(BerichtKorrektur.getaggt(String(d.bytes, Charsets.UTF_8)))
        // Ende vor der Grenze ohne Haken: nicht abgeschnitten, der Bericht ist schlicht nicht getaggt
        assertFalse(AchtKAbruf.deckblattLesen(java.io.ByteArrayInputStream(ByteArray(300_000) { 32 })).abgeschnitten)
    }

    @Test
    fun hakenHinterMehrAlsZweiEinhalbMegabyteWerdenGelesenOhneDenBerichtZuHalten() {
        val html = " ".repeat(3_100_000) + tag("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-true", "x") +
            tag("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", "ixt:fixed-true", "x") + " ".repeat(3_000_000)
        val d = AchtKAbruf.deckblattLesen(java.io.ByteArrayInputStream(html.toByteArray()))
        assertFalse(d.abgeschnitten)
        assertTrue("Fenster klein, war " + d.bytes.size, d.bytes.size < 20_000)
        assertEquals(BerichtKorrektur.KORREKTUR or BerichtKorrektur.RUECKFORDERUNG, BerichtKorrektur.lesen(String(d.bytes, Charsets.UTF_8)))
    }

    @Test
    fun abgeschnittenesLesenOhneHakenIstKeinBefund() {
        assertFalse(BerichtKorrektur.getaggt("<html>nur der Anfang eines langen Berichts</html>"))
        assertTrue(BerichtKorrektur.getaggt(tag("dei:DocumentFinStmtErrorCorrectionFlag", "ixt:fixed-false", "&#9744;")))
    }

    @Test
    fun texteInBeidenSprachen() {
        for (de in listOf(true, false)) {
            assertFalse(Welle1SecTexte.text(de, "art.BERICHT_KORREKTUR").isNullOrBlank())
            assertFalse(Welle1SecTexte.text(de, "erkl.BERICHT_KORREKTUR").isNullOrBlank())
            assertTrue(Welle1SecTexte.berichtDetail(de, "10-k/a", true)!!.contains("10-K/A"))
            assertFalse(Welle1SecTexte.berichtDetail(de, "10-Q", false)!!.contains("{0}"))
        }
    }

    // ------------------------------------------------------------ Kommende Termine im Ereignisblatt

    @Test
    fun kuenftigeTermineGehoerenNichtZumKerzendatum() {
        val kerze = LocalDate.of(2026, 12, 8).toEpochDay()
        val zahlen = Ereignis(LocalDate.of(2027, 2, 24).toEpochDay(), Art.TERMIN, "Quartalszahlen, Termin")
        val heutigerTermin = Ereignis(kerze, Art.TERMIN, "Ex-Dividendentag, Termin")
        val news = Ereignis(kerze, Art.NEWS, "Schlagzeile")
        assertTrue(ChartEreignisseZusatz.kommend(zahlen, kerze))
        assertFalse(ChartEreignisseZusatz.kommend(heutigerTermin, kerze))
        assertFalse(ChartEreignisseZusatz.kommend(news, kerze))
        // ein Termin in der Zukunft anderer Art (z. B. eine Dividende) ist kein Termin dieser Art
        assertFalse(ChartEreignisseZusatz.kommend(Ereignis(kerze + 90, Art.DIVIDENDE, "x"), kerze))
    }
}
