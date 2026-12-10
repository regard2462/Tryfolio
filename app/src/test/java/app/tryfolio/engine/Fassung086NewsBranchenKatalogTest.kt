package app.tryfolio.engine

import app.tryfolio.engine.NewsBranchen.Wert
import app.tryfolio.market.Catalog
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Fassung 0.86: Zuordnung der Nachrichten zu Branchen gegen den echten Katalog der App (Zeit und Trefferqualitaet). Die Schlagzeilen sind
// aus Namen des Katalogs und Stichwoertern zusammengesetzt, nicht aus echten Meldungen.
class Fassung086NewsBranchenKatalogTest {

    private fun katalog(): List<Catalog.Stock> {
        val f = listOf("src/main/assets/katalog.json", "../app/src/main/assets/katalog.json").map { File(it) }.first { it.exists() }
        return Json { ignoreUnknownKeys = true }.decodeFromString(Catalog.Data.serializer(), f.readText()).aktien
    }

    private val werte by lazy { NewsBranchen.werteAusKatalog(katalog().map { Wert(it.s, it.n, it.i) }) { null } }

    @Test fun genanntesUnternehmenFuehrtZurBranche() {
        val k = katalog()
        // Je Branchenschluessel die ersten Firmen mit eindeutigem Namen: der Titel nennt nur die Firma
        val erwartet = mapOf(
            "OEL_GAS" to "oel", "BANKEN" to "banken", "VERSICHERUNG" to "versicherungen", "VERSORGER" to "versorger", "IMMOBILIEN" to "immobilien",
            "PHARMA" to "pharma", "BIOTECH" to "biotech", "BERGBAU" to "metalle", "CHEMIE" to "chemie", "FAHRZEUGE" to "autos", "BAU" to "bau",
            "HALBLEITER" to "halbleiter", "SOFTWARE" to "software", "VERKEHR" to "verkehr", "EINZELHANDEL" to "einzelhandel",
        )
        var geprueft = 0
        var treffer = 0
        val fehl = ArrayList<String>()
        for ((code, id) in erwartet) {
            val namen = k.filter { it.i == code && ' ' !in it.n.trim() && it.n.length >= 6 && it.n.first().isUpperCase() && it.n.first().code < 128 }
                .filter { it.n.substringBefore(' ') !in setOf("Target", "Shell", "Block", "Orange", "Evolution", "Continental", "Progressive", "Disco", "Rational", "Waters", "Gemini", "Admiral", "Orion", "Lucid", "Chime", "Douglas", "Medios", "Dover", "Mosaic", "Coherent", "Frontline", "Informa", "Pearson", "Aberdeen") }
                .take(12)
            for (s in namen) {
                geprueft++
                if (id in NewsBranchen.themen(s.n + " meldet neue Zahlen für das Quartal", "", werte)) treffer++ else fehl += s.n + " -> " + id
            }
        }
        println("Katalog-Treffer: $treffer von $geprueft, daneben: $fehl")
        assertEquals("Trefferquote, daneben: $fehl", geprueft, treffer)
    }

    @Test fun alltagswoerterErzeugenKeineTreffer() {
        val titel = listOf(
            "Orange juice futures fall on a bigger harvest",
            "Continental drift explained in a new documentary",
            "Progressive lawmakers push a new bill",
            "Evolution of the species discussed at the conference",
            "Block party planned for Saturday",
            "Shell company pays a fine in court",
            "Waters recede after days of tension",
            "Gemini and Taurus lead the horoscope of the week",
            "Disco night returns to the old hall",
            "The price target for the sector was raised",
            "Rational thinking helps in negotiations",
            "Dover is the closest port to the continent",
            "Mosaic art show opens downtown",
            "Admiral praises the crew after the ceremony",
            "Orion constellation visible tonight",
        )
        val ungewollt = titel.map { it to NewsBranchen.themen(it, "", werte) }.filter { it.second.isNotEmpty() }
        // Erlaubt sind nur Themen, die ein Stichwort wirklich nennt: "port" steht hier nicht in der Liste, "juice" auch nicht
        assertTrue("Treffer ohne Grund: $ungewollt", ungewollt.isEmpty())
    }

    @Test fun zeitFuerEineGrosseListe() {
        val k = katalog()
        val titel = ArrayList<String>()
        for (i in 0 until 1200) {
            val s = k[(i * 7) % k.size]
            titel += when (i % 4) {
                0 -> s.n + " steigert den Umsatz im dritten Quartal"
                1 -> "Analysts see " + s.n + " shares rising after earnings"
                2 -> "Oil prices jump while banks and chipmakers wait for rate news number " + i
                else -> "Wetter am Wochenende wechselhaft, Meldung " + i
            }
        }
        val start = System.nanoTime()
        var summe = 0
        for (t in titel) summe += NewsBranchen.themen(t, "", werte).size
        val ms = (System.nanoTime() - start) / 1_000_000
        println("Zuordnung von ${titel.size} Schlagzeilen: $ms ms, Zuordnungen: $summe")
        assertTrue("Zeit $ms ms", ms < 30_000)
        assertEquals(true, summe > 0)
    }
}
