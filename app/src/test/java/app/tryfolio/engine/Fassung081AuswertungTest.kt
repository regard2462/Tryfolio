package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.i18n.AuswertungTexte
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Auswertungen in Analytics (0.81): Rueckgangsphase, Monats- und Geschaeftsextreme, Kosten je Jahr, Wiederanlage,
// Laenderregel des Depot-Checks, Texte.
class Fassung081AuswertungTest {

    private fun <T : Any> nn(x: T?): T { assertNotNull(x); return x!! }
    private val TAG = 86_400_000L
    private fun tag(n: Int) = n * TAG
    private fun ms(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    // ------------------------------------------------------------------------------------------ Rueckgangsphase

    @Test fun rueckgangMitBeginnTiefUndErholung() {
        val reihe = listOf(tag(0) to 100.0, tag(1) to 120.0, tag(2) to 90.0, tag(3) to 60.0, tag(4) to 100.0, tag(5) to 125.0)
        val p = nn(RueckgangPhase.groesster(reihe))
        assertEquals(tag(1), p.beginn)
        assertEquals(tag(3), p.tief)
        assertEquals(tag(5), p.erholt)
        assertEquals(-0.5, p.tiefe, 1e-9)
        assertEquals(2L, p.tageBisTief)
        assertEquals(4L, p.tageGesamt)
    }

    @Test fun rueckgangOhneErholungBleibtOffen() {
        val reihe = listOf(tag(0) to 100.0, tag(1) to 80.0, tag(2) to 90.0)
        val p = nn(RueckgangPhase.groesster(reihe))
        assertNull(p.erholt)
        assertEquals(2L, p.tageGesamt)
        assertEquals(-0.2, p.tiefe, 1e-9)
    }

    @Test fun ohneRueckgangKeinePhase() {
        assertNull(RueckgangPhase.groesster(listOf(tag(0) to 100.0, tag(1) to 101.0, tag(2) to 105.0)))
        assertNull(RueckgangPhase.groesster(listOf(tag(0) to 100.0)))
    }

    @Test fun diePhaseDerTiefstenSenkeGewinntNichtDieLetzte() {
        val reihe = listOf(tag(0) to 100.0, tag(1) to 70.0, tag(2) to 110.0, tag(3) to 100.0)
        val p = nn(RueckgangPhase.groesster(reihe))
        assertEquals(tag(0), p.beginn)
        assertEquals(tag(1), p.tief)
        assertEquals(tag(2), p.erholt)
    }

    // ------------------------------------------------------------------------------------------ Extreme

    @Test fun besterUndSchlechtesterMonat() {
        val m = mapOf(YearMonth.of(2025, 1) to 0.02, YearMonth.of(2025, 2) to -0.08, YearMonth.of(2025, 3) to 0.05)
        val e = nn(Monatsextreme.auswerten(m))
        assertEquals(YearMonth.of(2025, 3), e.bester.first)
        assertEquals(YearMonth.of(2025, 2), e.schlechtester.first)
        assertNull(Monatsextreme.auswerten(mapOf(YearMonth.of(2025, 1) to 0.02)))
    }

    @Test fun besteUndSchlechtesteGeschaefte() {
        fun g(id: String, euro: Double) = Geschaeftsauswertung.Geschaeft(id, 0L, id, euro, 10.0, Geschaeftsauswertung.Ausloeser.HAND)
        val e = nn(Geschaeftsextreme.auswerten(listOf(g("a", 50.0), g("b", -20.0), g("c", 120.0), g("d", -80.0))))
        assertEquals("c", e.bestes.id)
        assertEquals("d", e.schlechtestes.id)
        // Nur Gewinne oder nur Verluste: kein Paar
        assertNull(Geschaeftsextreme.auswerten(listOf(g("a", 50.0), g("b", 20.0))))
    }

    @Test fun gewinnVerlustVerhaeltnis() {
        val v = Risiko.Verkaeufe(10, 4, 0.4, 1.0, 150.0, -100.0, 0.0)
        assertEquals(1.5, Geschaeftsextreme.gewinnVerlustVerhaeltnis(v)!!, 1e-9)
        assertNull(Geschaeftsextreme.gewinnVerlustVerhaeltnis(Risiko.Verkaeufe(5, 5, 1.0, null, 10.0, null, 10.0)))
    }

    // ------------------------------------------------------------------------------------------ Kosten je Jahr

    private fun tx(id: String, ts: Long, type: TxType, amount: Double = 0.0, qty: Double = 0.0, price: Double = 0.0, symbol: String = "", via: String = "") =
        Transaction(id = id, ts = ts, type = type, title = symbol.ifBlank { id }, amount = amount, qty = qty, price = price, symbol = symbol, via = via)

    @Test fun ordergebuehrenSpreadUndFondskostenJeJahr() {
        val txs = listOf(
            tx("f1", ms(2024, 3, 1), TxType.FEE, amount = -1.5),
            tx("f2", ms(2025, 3, 1), TxType.FEE, amount = -2.0),
            tx("k1", ms(2024, 1, 1), TxType.BUY, qty = 10.0, price = 100.0, symbol = "ETF1"),
            // uebernommene Position: kein Spread
            tx("i1", ms(2024, 5, 1), TxType.BUY, qty = 10.0, price = 100.0, symbol = "AKT", via = "IMPORT"),
        )
        val e = Kostenverlauf.rechnen(txs, 20.0, 50.0, mapOf("ETF1" to 0.2), emptyMap(), ms(2025, 1, 1))
        val j24 = e.jahre.first { it.jahr == 2024 }
        assertEquals(1.5, j24.order, 1e-9)
        // 1000 Euro mal halber Spread von 20 Basispunkten
        assertEquals(1.0, j24.spread, 1e-9)
        // 1000 Euro mal 0,2 % ueber 366 Tage
        assertEquals(1000 * 0.002 * 366 / 365.25, j24.fonds, 1e-6)
        assertEquals(2.0, e.jahre.first { it.jahr == 2025 }.order, 1e-9)
        assertEquals(3.5, e.order, 1e-9)
    }

    @Test fun fondskostenTeilenSichAnDerJahresgrenze() {
        val txs = listOf(tx("k1", ms(2024, 7, 1), TxType.BUY, qty = 10.0, price = 100.0, symbol = "E"))
        val e = Kostenverlauf.rechnen(txs, 20.0, 50.0, mapOf("E" to 1.0), mapOf("E" to 1000.0), ms(2025, 7, 1))
        assertEquals(2, e.jahre.size)
        val summe = e.fonds
        assertEquals(1000 * 0.01 * 365 / 365.25, summe, 1e-6)
    }

    @Test fun verkaufBeendetDieFondskosten() {
        val txs = listOf(
            tx("k1", ms(2024, 1, 1), TxType.BUY, qty = 10.0, price = 100.0, symbol = "E"),
            tx("v1", ms(2024, 7, 1), TxType.SELL, qty = 10.0, price = 110.0, symbol = "E"),
        )
        val e = Kostenverlauf.rechnen(txs, 0.0, 0.0, mapOf("E" to 0.5), emptyMap(), ms(2026, 1, 1))
        assertEquals(1, e.jahre.size)
        assertTrue(e.fonds < 1000 * 0.005)
    }

    // ------------------------------------------------------------------------------------------ Wiederanlage

    private fun div(id: String, ts: Long, netto: Double, stueck: Double, via: String = "") =
        Transaction(id = id, ts = ts, type = TxType.DIVIDEND, title = "A", amount = netto, qty = stueck, price = netto / stueck, symbol = "A", via = via)

    private val flach = (0..300).map { tag(it) to 10.0 }

    @Test fun wiederanlageTragtZinseszinsAufDieZusaetzlichenStuecke() {
        val txs = listOf(div("d1", tag(100), 10.0, 100.0), div("d2", tag(200), 10.0, 100.0))
        val r = nn(Wiederanlage.rechnen(txs, setOf("A"), mapOf("A" to flach), mapOf("A" to 10.0), tag(300)))
        // Erste Dividende kauft ein Stueck, es bringt bei der zweiten 0,1 Euro dazu
        assertEquals(20.0, r.ohne, 1e-9)
        assertEquals(20.1, r.mit, 1e-9)
        assertEquals(0.1, r.unterschied, 1e-9)
        assertEquals(1, r.positionen)
        assertTrue(r.verlauf.size >= 3)
        assertEquals(0.1, r.verlauf.last().second, 1e-9)
    }

    @Test fun steigenderKursMachtDieWiederanlageWertvoller() {
        val txs = listOf(div("d1", tag(100), 10.0, 100.0))
        val r = nn(Wiederanlage.rechnen(txs, setOf("A"), mapOf("A" to flach), mapOf("A" to 20.0), tag(300)))
        assertEquals(10.0, r.unterschied, 1e-9)
        assertEquals(1.0, r.aufschlag!!, 1e-9)
    }

    @Test fun bereitsWiederangelegteGeteilteUndVerkaufteZaehlenNicht() {
        val real = listOf(div("d1", tag(100), 10.0, 100.0, via = Trading.WIEDERANLAGE))
        assertNull(Wiederanlage.rechnen(real, setOf("A"), mapOf("A" to flach), mapOf("A" to 10.0), tag(300)))
        val geteilt = listOf(div("d1", tag(100), 10.0, 100.0), tx("s1", tag(150), TxType.SPLIT, symbol = "A"))
        assertNull(Wiederanlage.rechnen(geteilt, setOf("A"), mapOf("A" to flach), mapOf("A" to 10.0), tag(300)))
        val verkauft = listOf(div("d1", tag(100), 10.0, 100.0))
        assertNull(Wiederanlage.rechnen(verkauft, emptySet(), mapOf("A" to flach), mapOf("A" to 10.0), tag(300)))
    }

    @Test fun kursAmNimmtDenLetztenBekanntenKurs() {
        val reihe = listOf(10L to 1.0, 20L to 2.0, 30L to 3.0)
        assertNull(Wiederanlage.kursAm(reihe, 5L))
        assertEquals(2.0, Wiederanlage.kursAm(reihe, 25L)!!, 0.0)
        assertEquals(3.0, Wiederanlage.kursAm(reihe, 99L)!!, 0.0)
    }

    // ------------------------------------------------------------------------------------------ Laenderregel

    @Test fun laenderStufenGrenzen() {
        assertEquals(DepotCheck.Stufe.GUT, DepotCheck.laenderStufe(2.0))
        assertEquals(DepotCheck.Stufe.GUT, DepotCheck.laenderStufe(2.2))
        assertEquals(DepotCheck.Stufe.ACHTUNG, DepotCheck.laenderStufe(1.99))
        assertEquals(DepotCheck.Stufe.ACHTUNG, DepotCheck.laenderStufe(1.3))
        assertEquals(DepotCheck.Stufe.KRITISCH, DepotCheck.laenderStufe(1.29))
    }

    private fun bilanz(vararg anteile: Pair<String, Double>) =
        DepotStreuung.bilanz(GlobusEbenen.Anteile(anteile.toMap(), 0.0, 1.0), emptyMap(), "DE")!!

    private val werte = listOf(DepotCheck.Wert("Fonds", 1000.0, DepotCheck.Art.ETF, "EUR", null, 0.0))

    @Test fun laenderRegelNurMitVerteilung() {
        val ohne = DepotCheck.pruefen(werte, 0.0, 0.0, 0.0, 0, 0, mitKonto = false)
        assertTrue(ohne.none { it.regel == DepotCheck.Regel.LAND })
        val mit = DepotCheck.pruefen(werte, 0.0, 0.0, 0.0, 0, 0, mitKonto = false, laender = bilanz("US" to 0.9, "DE" to 0.1))
        val b = mit.first { it.regel == DepotCheck.Regel.LAND }
        assertEquals(DepotCheck.Stufe.KRITISCH, b.stufe)
        assertEquals("US", b.name)
        assertEquals(0.9, b.anteil, 1e-9)
    }

    @Test fun weltIndexLiegtImGruenen() {
        val welt = bilanz("US" to 0.62, "JP" to 0.06, "GB" to 0.04, "FR" to 0.03, "CA" to 0.03, "DE" to 0.03, "CH" to 0.03, "AU" to 0.02, "ANDERE" to 0.14)
        val b = DepotCheck.pruefen(werte, 0.0, 0.0, 0.0, 0, 0, mitKonto = false, laender = welt).first { it.regel == DepotCheck.Regel.LAND }
        assertEquals(DepotCheck.Stufe.GUT, b.stufe)
        val gleich = bilanz("US" to 0.5, "DE" to 0.5)
        assertEquals(DepotCheck.Stufe.GUT, DepotCheck.pruefen(werte, 0.0, 0.0, 0.0, 0, 0, mitKonto = false, laender = gleich).first { it.regel == DepotCheck.Regel.LAND }.stufe)
        val eng = bilanz("US" to 0.6, "DE" to 0.4)
        assertEquals(DepotCheck.Stufe.ACHTUNG, DepotCheck.pruefen(werte, 0.0, 0.0, 0.0, 0, 0, mitKonto = false, laender = eng).first { it.regel == DepotCheck.Regel.LAND }.stufe)
    }

    @Test fun grenzenDerRegelnBleibenWieSie() {
        // Die angezeigten Grenzen sind dieselben Konstanten wie in der Rechnung
        val aktien = (1..4).map { DepotCheck.Wert("A$it", 100.0, DepotCheck.Art.AKTIE, "EUR", if (it <= 3) "Technik" else "Energie", 0.0) }
        val b = DepotCheck.pruefen(aktien, 0.0, 0.0, 0.0, 0, 0, mitKonto = false).first { it.regel == DepotCheck.Regel.BRANCHE }
        // 75 Prozent in einer Branche liegen ueber der kritischen Grenze
        assertTrue(b.anteil > DepotCheck.BRANCHE_KRITISCH)
        assertEquals(DepotCheck.Stufe.KRITISCH, b.stufe)
    }

    // ------------------------------------------------------------------------------------------ Texte

    @Test fun texteSindZweisprachigUndOhneVerbotenesZeichen() {
        assertEquals(AuswertungTexte.schluessel(true), AuswertungTexte.schluessel(false))
        listOf(true, false).forEach { de ->
            AuswertungTexte.schluessel(de).forEach { key ->
                val t = AuswertungTexte.text(de, key)
                assertTrue(key, t.isNotEmpty())
                assertFalse(key, t.contains("—") || t.contains(" – ") || t.contains(";") || t.contains("?"))
                if ('|' in t) t.split('|').forEach { assertTrue(key, it.isNotBlank()) }
            }
        }
        DepotCheck.Regel.entries.filter { it.name in listOf("GROESSTE", "ANZAHL", "BRANCHE", "WAEHRUNG", "HEBEL", "KRYPTO", "KOSTEN", "FONDSKOSTEN", "RESERVE", "LAND", "VERLUSTE") }
            .forEach { assertTrue(it.name, "g.${it.name}" in AuswertungTexte.schluessel(true)) }
        assertEquals("Mit und ohne Wiederanlage", AuswertungTexte.text(true, "wa.titel"))
        assertEquals("Grenze: Achtung über 2 %", AuswertungTexte.text(true, "g.WAEHRUNG", listOf("2 %")))
    }
}
