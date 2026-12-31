package app.tryfolio.engine

import app.tryfolio.engine.Ansteckung.Bezug
import app.tryfolio.market.AchtK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Contagion through interconnections (0.88 wave 2): which links count, which warning signs count, a period of 12 months.
class Fassung088W2AnsteckungTest {
    private val stand = "2026-11-26"
    private val heuteIso = "2026-12-08"
    private val heute = LocalDate.parse(heuteIso).toEpochDay()
    private val quelle = Netz.Quelle("SEC", "https://www.sec.gov/x", true)

    private fun companyFor(id: String, symbol: String?) = Netz.Knoten(id, Netz.Typ.FIRMA, "Firma $id", symbole = listOfNotNull(symbol))

    private fun edgeOf(
        id: String, von: String, nach: String, art: Netz.Art, umfang: Netz.Umfang? = null, status: Netz.Status = Netz.Status.DEFINITIV,
    ) = Netz.Kante(
        id = id, von = von, nach = nach, art = art, umfang = umfang, seit = null, bis = null, status = status, guete = Netz.Guete.B,
        quelle = quelle, weitere = emptyList(), stand = stand, ablauf = null, hinweis = null, hinweisEn = null, bedingt = false,
        teil = null, schluessel = false,
    )

    private val ich = companyFor("ICH", "ICH")
    private val lief = companyFor("LIEF", "LIEF")
    private val kunde = companyFor("KUNDE", "KND")
    private val konkurrent = companyFor("KONK", "KONK")
    private val fonds = companyFor("FONDS", "BLK")
    private val grossHalter = companyFor("GROSS", "GRS")
    private val ohneKuerzel = companyFor("PRIV", null)
    private val person = Netz.Knoten("P1", Netz.Typ.PERSON, "Person", symbole = listOf("PERS"))

    private val g = Netz.Graph(
        listOf(ich, lief, kunde, konkurrent, fonds, grossHalter, ohneKuerzel, person).associateBy { it.id },
        listOf(
            edgeOf("k1", "LIEF", "ICH", Netz.Art.LIEFERT, Netz.Umfang(500e6, Netz.Einheit.USD)),
            edgeOf("k2", "ICH", "KUNDE", Netz.Art.LIEFERT),
            edgeOf("k3", "ICH", "KONK", Netz.Art.KONKURRIERT),
            edgeOf("k4", "FONDS", "ICH", Netz.Art.HAELT_ANTEIL, Netz.Umfang(7.0, Netz.Einheit.PCT)),
            edgeOf("k5", "GROSS", "ICH", Netz.Art.HAELT_ANTEIL, Netz.Umfang(25.0, Netz.Einheit.PCT)),
            edgeOf("k6", "ICH", "PRIV", Netz.Art.LIEFERT),
            edgeOf("k7", "P1", "ICH", Netz.Art.MANDAT),
        ),
    )

    @Test fun onlyLinksWithContagionPath() {
        val p = Ansteckung.contagionPartners(g, "ICH", heuteIso)
        val nachId = p.associate { it.id to it.bezug }
        assertEquals(Bezug.ZULIEFERER, nachId["LIEF"])
        assertEquals(Bezug.KUNDE, nachId["KUNDE"])
        assertEquals(Bezug.GROSSAKTIONAER, nachId["GROSS"])
        // Competitor, fund with 7 percent, company without ticker and person do not count
        assertEquals(setOf("LIEF", "KUNDE", "GROSS"), nachId.keys)
    }

    @Test fun heaviestLinkFirst() {
        val p = Ansteckung.contagionPartners(g, "ICH", heuteIso)
        assertEquals("LIEF", p.first().id)
    }

    @Test fun stakeParentAndEndedEdge() {
        val a = companyFor("A", "AAA")
        val b = companyFor("B", "BBB")
        val c = companyFor("C", "CCC")
        val g2 = Netz.Graph(
            listOf(ich, a, b, c).associateBy { it.id },
            listOf(
                edgeOf("x1", "ICH", "A", Netz.Art.HAELT_ANTEIL),
                edgeOf("x2", "B", "ICH", Netz.Art.TOCHTER),
                edgeOf("x3", "ICH", "C", Netz.Art.FINANZIERT, status = Netz.Status.BEENDET),
            ),
        )
        val nachId = Ansteckung.contagionPartners(g2, "ICH", heuteIso).associate { it.id to it.bezug }
        assertEquals(Bezug.BETEILIGUNG, nachId["A"])
        assertEquals(Bezug.MUTTER, nachId["B"])
        assertTrue("C" !in nachId)
    }

    private fun w(vorTagen: Int, art: String = "INSOLVENZ") = Ansteckung.Warnung(heute - vorTagen, art)

    @Test fun warningSignsWithinTwelveMonths() {
        val p = Ansteckung.contagionPartners(g, "ICH", heuteIso)
        val t = Ansteckung.matchFor(
            p, mapOf("LIEF" to listOf(w(400), w(30, "KORREKTUR")), "KND" to listOf(w(400)), "GRS" to emptyList()), heute,
        )
        // KND only with a warning sign more than 365 days ago: no match. LIEF with the more recent one.
        assertEquals(listOf("LIEF"), t.map { it.partner.id })
        assertEquals(listOf("KORREKTUR"), t.single().warnungen.map { it.art })
        assertEquals(heute - 30, t.single().juengster)
    }

    @Test fun latestWarningSignFirst() {
        val p = Ansteckung.contagionPartners(g, "ICH", heuteIso)
        val t = Ansteckung.matchFor(p, mapOf("LIEF" to listOf(w(200)), "KND" to listOf(w(5))), heute)
        assertEquals(listOf("KUNDE", "LIEF"), t.map { it.partner.id })
    }

    @Test fun onlySevereOnesCountAsWarning() {
        val schwer = AchtK.Warnzeichen(AchtK.Art.INSOLVENZ, "2026-11-01", AchtK.Rolle.KEINE, "0001", "a.htm")
        val leicht = AchtK.Warnzeichen(AchtK.Art.PRUEFER, "2026-11-02", AchtK.Rolle.KEINE, "0002", "b.htm")
        val wechsel = AchtK.Warnzeichen(AchtK.Art.DELISTING, "2026-11-03", AchtK.Rolle.KEINE, "0003", "c.htm", AchtK.Detail(unterart = AchtK.Unterart.WECHSEL))
        val r = Ansteckung.contagionWarnings(listOf(schwer, leicht, wechsel))
        assertEquals(listOf("INSOLVENZ"), r.map { it.art })
        assertEquals(LocalDate.parse("2026-11-01").toEpochDay(), r.single().tag)
    }

    @Test fun checkLimitedToFourAndSkipsKnown() {
        val partner = (1..8).map { Ansteckung.Partner("P$it", "P$it", "S$it", null, Bezug.ZULIEFERER, (100 - it).toDouble()) }
        assertEquals(listOf("S1", "S2", "S3", "S4"), Ansteckung.toBeChecked(partner, emptySet()).map { it.symbol })
        assertEquals(listOf("S2", "S3", "S4", "S5"), Ansteckung.toBeChecked(partner, setOf("S1")).map { it.symbol })
    }
}
