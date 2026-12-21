package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import app.tryfolio.data.Lang
import app.tryfolio.engine.Faktornoten
import app.tryfolio.engine.Faktornoten.Baustein
import app.tryfolio.engine.Faktornoten.Ebene
import app.tryfolio.engine.Faktornoten.Grund
import app.tryfolio.engine.Faktornoten.Hinweis
import app.tryfolio.engine.Faktornoten.Kz
import app.tryfolio.engine.Faktornoten.Note
import app.tryfolio.ui.FactorGradesContent
import org.junit.Test

/*
 * Sheet of the factor grades (FaktornotenBlatt.kt) with fixed, made-up results: five factor grades, one of them without a grade,
 * and four dividend grades with a warning of a possible dividend trap. Two grades are expanded.
 * Reference image for German light and dark at font scale 1.0 and for German light at font scale 2.0, the other variants are checked.
 */
class FaktornotenBildTest : BildTestBasis() {

    private fun kz(k: Kz, wert: Double, p: Double, n: Int) = Faktornoten.KzWert(k, wert, p, n)

    private fun overallOf(): Faktornoten.Gesamt {
        val software = Faktornoten.Gruppe(Ebene.BRANCHE, "SOFTWARE", 31)
        val tech = Faktornoten.Gruppe(Ebene.SEKTOR, "TECHNOLOGIE", 42)
        val markt = Faktornoten.Gruppe(Ebene.MARKT, "", 1204)
        val nahrung = Faktornoten.Gruppe(Ebene.BRANCHE, "NAHRUNG", 18)
        fun e(b: Baustein, n: Note, p: Double, g: Faktornoten.Gruppe, k: List<Faktornoten.KzWert> = emptyList(), h: Hinweis? = null) =
            Faktornoten.Ergebnis(b, n, p, g, k, k.size.coerceAtLeast(3), 6, null, h)
        val faktoren = listOf(
            e(
                Baustein.BEWERTUNG, Note.B_PLUS, 71.0, software,
                listOf(
                    kz(Kz.GEWINNRENDITE, 4.2, 66.0, 31), kz(Kz.FCF_RENDITE, 3.1, 70.0, 28),
                    kz(Kz.EBITDA_RENDITE, 1.0 / 14.0, 55.0, 29), kz(Kz.UMSATZ_RENDITE, 0.1, 82.0, 31),
                ),
            ),
            e(Baustein.WACHSTUM, Note.A, 88.0, tech),
            e(Baustein.RENTABILITAET, Note.A_PLUS, 95.0, software),
            e(
                Baustein.MOMENTUM, Note.C, 35.0, markt,
                listOf(kz(Kz.RENDITE_12M, 3.4, 41.0, 1190), kz(Kz.LINIE200, -2.1, 33.0, 1204), kz(Kz.HOCH52, -18.5, 29.0, 1198)),
            ),
            Faktornoten.Ergebnis(Baustein.REVISIONEN, null, null, null, emptyList(), 1, 3, Grund.ZU_WENIG_KENNZAHLEN),
        )
        val dividende = Faktornoten.Dividende(
            listOf(
                e(Baustein.DIV_SICHERHEIT, Note.D_PLUS, 20.0, nahrung),
                e(Baustein.DIV_WACHSTUM, Note.A_MINUS, 78.0, nahrung),
                e(
                    Baustein.DIV_RENDITE, Note.C_MINUS, 30.0, nahrung,
                    listOf(kz(Kz.AKTIONAERSRENDITE, 8.4, 30.0, 18)), Hinweis.FALLE,
                ),
                e(Baustein.DIV_BESTAENDIGKEIT, Note.B, 60.0, nahrung),
            ),
            falle = true,
        )
        return Faktornoten.Gesamt(faktoren, dividende)
    }

    private val varianten = listOf(
        Variante(Lang.DE, false, 1.0f), Variante(Lang.DE, true, 1.0f), Variante(Lang.EN, false, 1.0f),
        Variante(Lang.DE, false, 2.0f), Variante(Lang.EN, true, 2.0f),
    )
    private val mitBild = setOf(varianten[0], varianten[1], varianten[3])

    @Test
    fun factorGradesScene() {
        val g = overallOf()
        val befunde = ArrayList<String>()
        capture(
            "faktornoten", varianten, befunde = befunde, bildFuer = { it in mitBild }, mitUrteilen = true,
        ) { Column { FactorGradesContent(g, laedt = false, startOffen = setOf(Baustein.BEWERTUNG, Baustein.DIV_RENDITE), jetzt = 1_764_590_400_000L) } }
        finishAccessibilityRun("BildFaktornoten", listOf("faktornoten"), befunde)
    }
}
