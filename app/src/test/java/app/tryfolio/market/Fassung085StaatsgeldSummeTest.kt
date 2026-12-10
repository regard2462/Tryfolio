package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Staatsgeld USA: alle passenden Empfaenger zusammenzaehlen, ohne Doppelzaehlung (selbst formulierte Auszuege).
class Fassung085StaatsgeldSummeTest {

    private val alphabet = FirmaName.schluessel(listOf("Alphabet Inc.", "Google"))

    private val antwort = """{"results":[
        {"id":"fa80-P-x-C","name":"GOOGLE PUBLIC SECTOR LLC","recipient_level":"C","amount":45103231.76},
        {"id":"fa80-P-x-P","name":"GOOGLE PUBLIC SECTOR LLC","recipient_level":"P","amount":44776431.76},
        {"id":"eddf-C","name":"GOOGLE LLC","recipient_level":"C","amount":9145832.64},
        {"id":"1291-R","name":"GOOGLE CONSTRUCTION SERVICES","recipient_level":"R","amount":0.0},
        {"id":"eddf-P","name":"GOOGLE LLC","recipient_level":"P","amount":0.0},
        {"id":"6d93-P","name":"ALPHABET INC.","recipient_level":"P","amount":5000000.0},
        {"id":"9bd6-R","name":"CHRISTIAN GOOGLE","recipient_level":"R","amount":0.0}]}"""

    @Test fun stammTrenntDieEbene() {
        assertEquals("fa80-ab", Staatsgeld.usaStamm("fa80-ab-P"))
        assertEquals("x", Staatsgeld.usaStamm("x-C"))
    }

    @Test fun kandidatenEineEbeneJeEmpfaenger() {
        val k = Staatsgeld.usaKandidaten(Staatsgeld.usaEmpfaengerLesen(antwort), alphabet)
        // Public Sector einmal (Mutter-Ebene), Google LLC ueber die Tochter-Ebene (Mutter-Ebene hat 0), Alphabet; Betrag 0 und fremde Namen fehlen
        assertEquals(listOf("fa80-P-x-P", "eddf-C", "6d93-P").sorted(), k.map { it.id }.sorted())
        assertEquals("fa80-P-x-P", k.first().id)
    }

    @Test fun tochterDerMutterZaehltNichtZusaetzlich() {
        val k = Staatsgeld.usaKandidaten(Staatsgeld.usaEmpfaengerLesen(antwort), alphabet)
        val eltern = mapOf(
            "eddf-C" to listOf("36ce-P", "eddf-P", "6d93-P"),
            "fa80-P-x-P" to listOf("fa80-P-x-P", "36ce-P"),
        )
        val z = Staatsgeld.usaEmpfaengerZusammen(k, eltern)
        // Google LLC gehoert zu Alphabet (Kandidat auf Mutter-Ebene) und entfaellt
        assertEquals(listOf("fa80-P-x-P", "6d93-P").sorted(), z.map { it.id }.sorted())
    }

    @Test fun ohneAlphabetInDerListeZaehltGoogleLlcMit() {
        val ohne = Staatsgeld.usaEmpfaengerLesen(antwort).filter { it.name != "ALPHABET INC." }
        val k = Staatsgeld.usaKandidaten(ohne, alphabet)
        val eltern = mapOf("eddf-C" to listOf("36ce-P", "eddf-P", "6d93-P"))
        val z = Staatsgeld.usaEmpfaengerZusammen(k, eltern)
        assertEquals(listOf("fa80-P-x-P", "eddf-C").sorted(), z.map { it.id }.sorted())
        assertEquals(44776431.76 + 9145832.64, z.sumOf { it.betrag }, 0.01)
    }

    @Test fun hoechstensDreiEmpfaenger() {
        val liste = (1..8).map { Staatsgeld.Empfaenger("h$it-P", "ALPHABET INC.", "P", it * 100.0) }
        assertEquals(3, Staatsgeld.usaEmpfaengerZusammen(Staatsgeld.usaKandidaten(liste, alphabet), emptyMap()).size)
    }

    @Test fun elternLesen() {
        val t = """{"name":"GOOGLE LLC","parents":[{"parent_name":"MANDIANT, INC.","parent_id":"36ce-P"},{"parent_name":"ALPHABET INC.","parent_id":"6d93-P"}]}"""
        assertEquals(listOf("36ce-P", "6d93-P"), Staatsgeld.usaElternLesen(t))
        assertTrue(Staatsgeld.usaElternLesen("kein json").isEmpty())
    }

    @Test fun kategorienUndAuftraegeZusammen() {
        val k = Staatsgeld.usaKategorienZusammen(listOf(listOf("Dept A" to 10.0, "Dept B" to 5.0), listOf("Dept B" to 20.0)))
        assertEquals(listOf("Dept B" to 25.0, "Dept A" to 10.0), k)
        val a1 = Behoerden.Auftrag("1", "GOOGLE LLC", 5.0, "X", "2025-01-01", "", "int1")
        val a2 = Behoerden.Auftrag("2", "GOOGLE PUBLIC SECTOR LLC", 9.0, "Y", "2025-02-01", "", "int2")
        val z = Staatsgeld.usaAuftraegeZusammen(listOf(listOf(a1), listOf(a2, a1)))
        assertEquals(listOf("2", "1"), z.map { it.id })
    }
}
