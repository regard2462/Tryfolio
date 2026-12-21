package app.tryfolio.engine

import app.tryfolio.ui.tendencyOf
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sin

// Version 5.92: tendency under „Im Preis?“. Market higher than usual means rather short, lower rather long; for
// interest rates the other way round for bonds; dated signals show their direction only as long as only a part has run.
class Fassung592TendenzTest {
    private val schaetzung = Eingepreist.estimateFromPoints(
        (0 until 600).map { i ->
            val x = 10 * sin(i / 9.0)
            Eingepreist.Punkt(LocalDate.of(2010, 1, 1).toEpochDay() + 7L * i, x, -x + 2 * (sin(i * 12.9898 + 78.233) * 43758.5453 % 1.0))
        },
        saison = false, vorzeichen = -1,
    )!!
    private val heute = LocalDate.of(2026, 10, 1).toEpochDay()

    @Test fun overvaluedMarketIsShort() {
        val e = Eingepreist.classify(schaetzung, 0.0, 50.0, heute)
        assertEquals(Eingepreist.Urteil.HOEHER, e.urteil)
        assertEquals(-1, tendencyOf(e))
        assertEquals(1, tendencyOf(e, Fruehindikatoren.Mass.ZINS))
    }

    @Test fun undervaluedMarketIsLong() {
        val e = Eingepreist.classify(schaetzung, 0.0, -50.0, heute)
        assertEquals(1, tendencyOf(e))
        assertEquals(-1, tendencyOf(e, Fruehindikatoren.Mass.ZINS))
    }

    @Test fun matchingWithoutDirection() {
        assertEquals(0, tendencyOf(Eingepreist.classify(schaetzung, 0.0, 0.0, heute)))
    }

    @Test fun signalsWithDate() {
        fun g(lauf: Eingepreist.Lauf, r: Int) = Eingepreist.Gelaufen(0.0, 10, null, 0, lauf, null, r)
        assertEquals(1, tendencyOf(g(Eingepreist.Lauf.WENIG, 1)))
        assertEquals(-1, tendencyOf(g(Eingepreist.Lauf.TEIL, -1)))
        assertEquals(0, tendencyOf(g(Eingepreist.Lauf.GROSSTEIL, 1)))
        assertEquals(0, tendencyOf(g(Eingepreist.Lauf.GEGEN, 1)))
        assertEquals(0, tendencyOf(g(Eingepreist.Lauf.OHNE_VORSPRUNG, -1)))
    }
}
