package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

// Rolling (0.78): if the chain lacks the expiry dates of the new term, exactly the needed ones are loaded.
class Fassung078RollTermineTest {
    private val tag = 86_400L
    private val jetzt = 20_000 * tag

    @Test fun ersterUndLetzterImFensterUndCallTermin() {
        // Expiries in 1, 4, 15, 36, 50, 64, 85 and 120 days; only the first three are loaded, the put expires in 15 days
        val termine = listOf(1, 4, 15, 36, 50, 64, 85, 120).map { jetzt + it * tag }
        val vorhanden = termine.take(3).toSet()
        val f = RollHelfer.fehlendeTermine(termine, vorhanden, (jetzt + 15 * tag) / tag, jetzt)
        // 50 and 85 days for the new put, 50 days is also closest to the term of the call
        assertEquals(listOf(jetzt + 50 * tag, jetzt + 85 * tag), f)
    }

    @Test fun optionenVerkaufenLaedtDenPassendenTermin() {
        // Expiries up to 13 days are loaded; for a 30-day term the expiry in 36 days fits
        val termine = listOf(1, 4, 6, 8, 11, 13, 36, 64).map { jetzt + it * tag }
        val vorhanden = termine.take(6).toSet()
        assertEquals(jetzt + 36 * tag, StillhalterListe.fehlenderTermin(termine, vorhanden, 30, jetzt))
        assertEquals(jetzt + 64 * tag, StillhalterListe.fehlenderTermin(termine, vorhanden, 60, jetzt))
        assertEquals(null, StillhalterListe.fehlenderTermin(termine, termine.toSet(), 30, jetzt))
        // No expiry within reach of the term
        assertEquals(null, StillhalterListe.fehlenderTermin(termine.take(6), vorhanden, 45, jetzt))
    }

    @Test fun nichtsWennSchonGeladenOderKeinTermin() {
        val termine = listOf(15, 50, 85).map { jetzt + it * tag }
        assertEquals(emptyList<Long>(), RollHelfer.fehlendeTermine(termine, termine.toSet(), (jetzt + 15 * tag) / tag, jetzt))
        assertEquals(emptyList<Long>(), RollHelfer.fehlendeTermine(emptyList(), emptySet(), (jetzt + 15 * tag) / tag, jetzt))
        // Only one expiry for the call (30 days), none in the window of the new put
        assertEquals(listOf(jetzt + 30 * tag), RollHelfer.fehlendeTermine(listOf(jetzt + 30 * tag), emptySet(), (jetzt + 15 * tag) / tag, jetzt))
    }
}
