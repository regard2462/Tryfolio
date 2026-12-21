package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// State money USA: add up all matching recipients, without double counting (self-worded excerpts).
class Fassung085StaatsgeldSummeTest {

    private val alphabet = FirmaName.keyOf(listOf("Alphabet Inc.", "Google"))

    private val antwort = """{"results":[
        {"id":"fa80-P-x-C","name":"GOOGLE PUBLIC SECTOR LLC","recipient_level":"C","amount":45103231.76},
        {"id":"fa80-P-x-P","name":"GOOGLE PUBLIC SECTOR LLC","recipient_level":"P","amount":44776431.76},
        {"id":"eddf-C","name":"GOOGLE LLC","recipient_level":"C","amount":9145832.64},
        {"id":"1291-R","name":"GOOGLE CONSTRUCTION SERVICES","recipient_level":"R","amount":0.0},
        {"id":"eddf-P","name":"GOOGLE LLC","recipient_level":"P","amount":0.0},
        {"id":"6d93-P","name":"ALPHABET INC.","recipient_level":"P","amount":5000000.0},
        {"id":"9bd6-R","name":"CHRISTIAN GOOGLE","recipient_level":"R","amount":0.0}]}"""

    @Test fun stemSeparatesTheLevel() {
        assertEquals("fa80-ab", Staatsgeld.usaRecipientStem("fa80-ab-P"))
        assertEquals("x", Staatsgeld.usaRecipientStem("x-C"))
    }

    @Test fun candidatesOneLevelPerRecipient() {
        val k = Staatsgeld.usaCandidates(Staatsgeld.parseUsaRecipients(antwort), alphabet)
        // Public Sector once (parent level), Google LLC via the subsidiary level (parent level has 0), Alphabet; amount 0 and foreign names are missing
        assertEquals(listOf("fa80-P-x-P", "eddf-C", "6d93-P").sorted(), k.map { it.id }.sorted())
        assertEquals("fa80-P-x-P", k.first().id)
    }

    @Test fun subsidiaryOfParentNotCountedExtra() {
        val k = Staatsgeld.usaCandidates(Staatsgeld.parseUsaRecipients(antwort), alphabet)
        val eltern = mapOf(
            "eddf-C" to listOf("36ce-P", "eddf-P", "6d93-P"),
            "fa80-P-x-P" to listOf("fa80-P-x-P", "36ce-P"),
        )
        val z = Staatsgeld.mergeUsaRecipients(k, eltern)
        // Google LLC belongs to Alphabet (candidate on parent level) and is dropped
        assertEquals(listOf("fa80-P-x-P", "6d93-P").sorted(), z.map { it.id }.sorted())
    }

    @Test fun googleLlcCountsWithoutAlphabetInList() {
        val ohne = Staatsgeld.parseUsaRecipients(antwort).filter { it.name != "ALPHABET INC." }
        val k = Staatsgeld.usaCandidates(ohne, alphabet)
        val eltern = mapOf("eddf-C" to listOf("36ce-P", "eddf-P", "6d93-P"))
        val z = Staatsgeld.mergeUsaRecipients(k, eltern)
        assertEquals(listOf("fa80-P-x-P", "eddf-C").sorted(), z.map { it.id }.sorted())
        assertEquals(44776431.76 + 9145832.64, z.sumOf { it.betrag }, 0.01)
    }

    @Test fun atMostThreeRecipients() {
        val liste = (1..8).map { Staatsgeld.Empfaenger("h$it-P", "ALPHABET INC.", "P", it * 100.0) }
        assertEquals(3, Staatsgeld.mergeUsaRecipients(Staatsgeld.usaCandidates(liste, alphabet), emptyMap()).size)
    }

    @Test fun parsesParents() {
        val t = """{"name":"GOOGLE LLC","parents":[{"parent_name":"MANDIANT, INC.","parent_id":"36ce-P"},{"parent_name":"ALPHABET INC.","parent_id":"6d93-P"}]}"""
        assertEquals(listOf("36ce-P", "6d93-P"), Staatsgeld.parseUsaParents(t))
        assertTrue(Staatsgeld.parseUsaParents("kein json").isEmpty())
    }

    @Test fun categoriesAndAwardsTogether() {
        val k = Staatsgeld.mergeUsaCategories(listOf(listOf("Dept A" to 10.0, "Dept B" to 5.0), listOf("Dept B" to 20.0)))
        assertEquals(listOf("Dept B" to 25.0, "Dept A" to 10.0), k)
        val a1 = Behoerden.Auftrag("1", "GOOGLE LLC", 5.0, "X", "2025-01-01", "", "int1")
        val a2 = Behoerden.Auftrag("2", "GOOGLE PUBLIC SECTOR LLC", 9.0, "Y", "2025-02-01", "", "int2")
        val z = Staatsgeld.mergeUsaContracts(listOf(listOf(a1), listOf(a2, a1)))
        assertEquals(listOf("2", "1"), z.map { it.id })
    }
}
