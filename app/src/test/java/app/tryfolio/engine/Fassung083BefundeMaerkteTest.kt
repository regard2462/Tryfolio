package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.GlobusGesamt.Art
import app.tryfolio.engine.GlobusGesamt.Bereich
import app.tryfolio.engine.Wirkungskette.Region
import app.tryfolio.engine.Wirkungskette.Urteil
import app.tryfolio.engine.Wirkungskette.ZeilenArt
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NasdaqKalender.Wirtschaftstermin
import app.tryfolio.market.YahooBranche
import app.tryfolio.ui.weltRaumFarbIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [0.83] Gezielte Pruefungen fuer die B3-Befunde 6 bis 12 (Maerkte, Branchen, Laender).
class Fassung083BefundeMaerkteTest {

    private val tag = LocalDate.of(2026, 11, 6)

    private fun termin(land: String, name: String, ist: String, erw: String, vor: String? = null) =
        Wirtschaftstermin(tag.toEpochDay(), 8 * 60 + 30, land, name, ist, erw, vor)

    private fun kerzen(tg: LocalDate, davor: Double, danach: Double): List<Candle> {
        val ms = tg.toEpochDay() * 86_400_000L + 14 * 3_600_000L
        return listOf(
            Candle(ms - 2 * 86_400_000L, davor, davor, davor, davor),
            Candle(ms - 86_400_000L, davor, davor, davor, davor),
            Candle(ms, danach, danach, danach, danach),
        )
    }

    private fun kurse(v: Map<String, Pair<Double, Double>>) = v.mapValues { (_, p) -> kerzen(tag, p.first, p.second) }

    // Befund 6a: Gemischte Euro-Meldungen (z. B. Frankreich + Deutschland) zeigen "Euro Zone" statt "France"
    @Test
    fun wirkungsketteAnzeigeLandBeiGemischtemEuroraum() {
        val gemischt = Wirkungskette.aussage(
            tag.toEpochDay(), Region.EURO,
            listOf(
                termin("France", "French GDP", "0.5%", "0.2%"),
                termin("Germany", "HCOB Germany Composite PMI", "52.0", "50.5"),
            ),
        )!!
        assertEquals("France", gemischt.kopf!!.land)
        assertEquals("Euro Zone", Wirkungskette.anzeigeLand(gemischt))

        val nurDe = Wirkungskette.aussage(
            tag.toEpochDay(), Region.EURO,
            listOf(termin("Germany", "HCOB Germany Composite PMI", "52.0", "50.5")),
        )!!
        assertEquals("Germany", Wirkungskette.anzeigeLand(nurDe))
    }

    // Befund 6b: Kein Urteil.PASST bei deutlichem absolutem Gegenlauf der Sektoren oder breiten Indizes
    @Test
    fun wirkungsketteKeinPasstBeiAbsolutemGegenlauf() {
        val stark = Wirkungskette.aussage(
            tag.toEpochDay(), Region.US,
            listOf(termin("United States", "Nonfarm Payrolls", "165K", "65K", "60K")),
        )!!
        // S&P 500 faellt -2,5 %, gestuetzte Sektoren fallen ebenfalls deutlich (-1,5 % / -1,6 %), sind aber relativ zum S&P 500 besser
        val k = kurse(
            mapOf(
                "^TNX" to (4.80 to 4.86),
                "DX-Y.NYB" to (101.0 to 101.4),
                "^GSPC" to (100.0 to 97.5),
                "^NDX" to (100.0 to 96.5),
                "^RUT" to (100.0 to 96.5),
                "XLK" to (100.0 to 96.5),
                "XLRE" to (100.0 to 96.8),
                "XLU" to (100.0 to 96.9),
                "XLF" to (100.0 to 98.5),
                "XLY" to (100.0 to 98.4),
                "XLI" to (100.0 to 98.4),
            ),
        )
        val r = Wirkungskette.reaktion(stark, k)
        assertEquals(Urteil.GEMISCHT, r.urteil)

        // Rein positive Kette (niedrige Inflation): breite Indizes fallen deutlich -> kein PASST
        val inflationNiedrig = Wirkungskette.aussage(
            tag.toEpochDay(), Region.US,
            listOf(termin("United States", "Core CPI", "0.1%", "0.3%", "0.3%")),
        )!!
        val kFall = kurse(
            mapOf(
                "^TNX" to (4.80 to 4.72),
                "DX-Y.NYB" to (101.0 to 100.5),
                "^GSPC" to (100.0 to 98.5),
                "^NDX" to (100.0 to 98.6),
                "^RUT" to (100.0 to 98.8),
            ),
        )
        assertEquals(Urteil.GEMISCHT, Wirkungskette.reaktion(inflationNiedrig, kFall).urteil)
    }

    // Befund 6c: ^RUT erscheint nicht doppelt als Index "Russell 2000" und Sektor "Small Caps"
    @Test
    fun wirkungsketteKeineRutDoppelung() {
        val stark = Wirkungskette.aussage(
            tag.toEpochDay(), Region.US,
            listOf(termin("United States", "Nonfarm Payrolls", "165K", "65K", "60K")),
        )!!
        val k = kurse(
            mapOf(
                "^GSPC" to (100.0 to 100.5),
                "^NDX" to (100.0 to 100.2),
                "^RUT" to (100.0 to 99.5),
            ),
        )
        val r = Wirkungskette.reaktion(stark, k)
        assertTrue(r.zeilen.any { it.art == ZeilenArt.SEKTOR && it.schluessel == "KLEINWERTE" })
        assertFalse(r.zeilen.any { it.art == ZeilenArt.INDEX && it.schluessel == "^RUT" })

        // Bei einer Kette ohne KLEINWERTE (z. B. SCHWACH) bleibt ^RUT als Index sichtbar
        val schwach = Wirkungskette.aussage(
            tag.toEpochDay(), Region.US,
            listOf(termin("United States", "Nonfarm Payrolls", "20K", "65K", "60K")),
        )!!
        val rSchwach = Wirkungskette.reaktion(schwach, k)
        assertFalse(rSchwach.zeilen.any { it.art == ZeilenArt.SEKTOR && it.schluessel == "KLEINWERTE" })
        assertTrue(rSchwach.zeilen.any { it.art == ZeilenArt.INDEX && it.schluessel == "^RUT" })
    }

    // Befund 8: Reddit-Ausschlussliste enthaelt DTE und AM
    @Test
    fun apeKeinWertEnthaeltDteUndAm() {
        val liste = MarketApi().APE_KEIN_WERT
        assertTrue("DTE" in liste)
        assertTrue("AM" in liste)
    }

    // Befund 10: Stabile Farbzuordnung nach Wirtschaftsraum-Code statt Listenindex
    @Test
    fun weltRaumFarbIndexIstStabil() {
        val usa = weltRaumFarbIndex("USA", fallback = 0)
        val ind = weltRaumFarbIndex("IND", fallback = 0)
        assertNotEquals(usa, ind)
        assertEquals(usa, weltRaumFarbIndex("USA", fallback = 4))
        assertEquals(ind, weltRaumFarbIndex("IND", fallback = 4))
        assertEquals(weltRaumFarbIndex("CHN", fallback = 9), weltRaumFarbIndex("CHN", fallback = 1))
    }

    // Befund 11: Doppelte Fondsklassen mit abgeschnittenem oder ausgeschriebenem Anteilsklassen-Anhang werden dedupliziert
    @Test
    fun yahooBrancheDedupliziertFondsklassen() {
        assertEquals("Fidelity Advisor OTC Fund", YahooBranche.fondsBasisName("Fidelity Advisor OTC Fund - Cla"))
        assertEquals("Fidelity Advisor OTC Fund", YahooBranche.fondsBasisName("Fidelity Advisor OTC Fund - Class I"))
        assertEquals("Vanguard Tech Index Fund", YahooBranche.fondsBasisName("Vanguard Tech Index Fund Admiral Shares"))

        val body = """{"data":{"name":"Technology","topCompanies":[{"symbol":"AAPL","name":"Apple Inc.","marketWeight":{"raw":0.20}}],
            "industries":[],"topETFs":[],"topMutualFunds":[
                {"symbol":"FOCPX","name":"Fidelity Advisor OTC Fund - Cla"},
                {"symbol":"FOCTX","name":"Fidelity Advisor OTC Fund - Cla"},
                {"symbol":"FOCIX","name":"Fidelity Advisor OTC Fund - Class I"},
                {"symbol":"FSPTX","name":"Fidelity Select Technology Portfolio"}
            ]}}"""
        val blatt = YahooBranche.lesen(body)!!
        assertEquals(listOf("Fidelity Advisor OTC Fund", "Fidelity Select Technology Portfolio"), blatt.fonds.map { it.name })
        assertEquals(listOf("FOCPX", "FSPTX"), blatt.fonds.map { it.symbol })
    }

    // Befund 12: Niedrige politische Stabilitaet (WGI PV < 50, z. B. USA = 34) senkt Sicherheit unter 100, solange sie nicht
    // schon in der Regierungsfuehrung steht (dort zaehlt PV mit, ab drei WGI-Werten)
    @Test
    fun globusGesamtSicherheitBeruecksichtigtPolitischeStabilitaet() {
        val d = Imf.Datensatz(0L, mapOf(Imf.BIP_KOPF_KKP to mapOf("USA" to mapOf(2026 to 85000.0))), 3)
        val zusatzUsa = GlobusGesamt.Zusatz(
            wgi = mapOf("PV" to 34.0),
            sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0),
        )
        val siUsa = GlobusGesamt.bereiche(d, "USA", 2026, zusatzUsa).first { it.bereich == Bereich.SICHERHEIT }
        assertEquals(92.0, siUsa.punkte, 1e-9)
        assertTrue(siUsa.zutaten.any { it.art == Art.WGI && it.kennung == "PV" })
        assertEquals(8, GlobusGesamt.abzugVon(siUsa.zutaten.first { it.art == Art.WGI }))

        // Oberhalb des Medians (z. B. PV = 60) bleibt Sicherheit bei 100 ohne Abzuege
        val zusatzStabil = GlobusGesamt.Zusatz(
            wgi = mapOf("PV" to 60.0, "GE" to 80.0, "RL" to 85.0),
            sicherheit = GlobusGesamt.Sicherheit(0, 0, 0, 0),
        )
        val siStabil = GlobusGesamt.bereiche(d, "USA", 2026, zusatzStabil).first { it.bereich == Bereich.SICHERHEIT }
        assertEquals(100.0, siStabil.punkte, 1e-9)
        assertEquals(listOf(Art.KEINE_ABZUEGE), siStabil.zutaten.map { it.art })
    }
}
