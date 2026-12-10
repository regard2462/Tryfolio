package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Rohoel und Erdgas je Land und Monat: Foerderung und Lager am Monatsende aus der JODI World Database (Joint Organisations
// Data Initiative). Das Geraet laedt sie bei der Quelle und speichert sie als Datei dieser Schnittstelle (market/JodiAbruf.kt).
// Oel: Foerderung in Tausend Barrel am Tag, Lager in Tausend Barrel; Erdgas: Foerderung und Lager in Milliarden Kubikmetern je
// Monat bzw. am Monatsende.
object JodiWelt {

    const val OEL_SEITE = "https://www.jodidata.org/oil/"
    const val GAS_SEITE = "https://www.jodidata.org/gas/"

    // f: Foerderung, l: Lager am Monatsende; Luecken als null; eine Zahl je Monat von ab bis ist
    @Serializable
    class Land(val c: String, val en: String, val de: String = "", val f: List<Double?> = emptyList(), val l: List<Double?> = emptyList()) {
        fun name(deutsch: Boolean) = if (deutsch && de.isNotEmpty()) de else en
    }

    @Serializable
    class Block(val laender: List<Land> = emptyList())

    @Serializable
    class Datei(val stand: String, val quelle: String = "", val ab: String, val ist: String, val oel: Block? = null, val gas: Block? = null) {
        val abMonat: Int get() = OelWelt.monat(ab) ?: 0
        val istMonat: Int get() = OelWelt.monat(ist) ?: 0
        val monate: Int get() = istMonat - abMonat + 1
    }

    private val json = Json { ignoreUnknownKeys = true }

    // Datei lesen; null, wenn sie nicht passt (Monate fehlen, Reihen anders lang als die Monate)
    fun lesen(text: String): Datei? = runCatching {
        val d = json.decodeFromString(Datei.serializer(), text)
        if (Alter.tag(d.stand) == null) return null
        val ab = OelWelt.monat(d.ab) ?: return null
        val ist = OelWelt.monat(d.ist) ?: return null
        val n = ist - ab + 1
        if (n < 1) return null
        listOfNotNull(d.oel, d.gas).forEach { b ->
            if (b.laender.any { it.c.isEmpty() || it.f.size != n || (it.l.isNotEmpty() && it.l.size != n) }) return null
        }
        d
    }.getOrNull()

    fun schreiben(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    fun hat(b: Block?, lager: Boolean): Boolean = b != null && b.laender.any { l -> (if (lager) l.l else l.f).any { it != null } }

    class Eintrag(val land: Land, val wert: Double, val vorjahr: Double?, val anteil: Double) {
        val aenderung: Double? get() = vorjahr?.takeIf { it > 0 }?.let { (wert / it - 1) * 100 }
    }

    // Rangfolge im juengsten Monat, in dem mindestens "mindestens" Laender einen Wert haben (oder alle, wenn es weniger gibt).
    // monat: Monat als Zahl (Jahr * 12 + Monat - 1); summe: Summe aller Laender in diesem Monat.
    class Rang(val monat: Int, val summe: Double, val eintraege: List<Eintrag>) {
        fun spitze(n: Int): Double = eintraege.take(n).sumOf { it.anteil }

        // Laender nach den ersten n: Kopfzahl (alle Eintraege) = n + weitere(n).size, die Zeile "Weitere" nennt nur diese
        fun weitere(n: Int): List<Eintrag> = eintraege.drop(n)
    }

    fun rang(d: Datei, b: Block, lager: Boolean, mindestens: Int = 15): Rang? {
        fun reihe(l: Land) = if (lager) l.l else l.f
        val i = (d.monate - 1 downTo 0).firstOrNull { k -> b.laender.count { reihe(it).getOrNull(k) != null } >= minOf(mindestens, b.laender.size).coerceAtLeast(1) } ?: return null
        val summe = b.laender.sumOf { reihe(it).getOrNull(i) ?: 0.0 }
        if (summe <= 0) return null
        val liste = b.laender.mapNotNull { l ->
            val w = reihe(l).getOrNull(i)?.takeIf { it > 0 } ?: return@mapNotNull null
            Eintrag(l, w, reihe(l).getOrNull(i - 12), w / summe * 100)
        }.sortedByDescending { it.wert }
        return Rang(d.abMonat + i, summe, liste)
    }

    // Summe der Laender gegen den Wert zwoelf Monate davor: nur Laender, die in beiden Monaten melden, damit ein neu
    // meldendes Land die Aenderung nicht verzerrt. Ergebnis: (Summe jetzt, Summe vor einem Jahr, Aenderung in Prozent).
    class Summe(val jetzt: Double, val vorjahr: Double, val laender: Int) {
        val aenderung: Double get() = (jetzt / vorjahr - 1) * 100
    }

    fun summeGegenVorjahr(d: Datei, b: Block, lager: Boolean, monat: Int): Summe? {
        val i = monat - d.abMonat
        if (i < 12) return null
        var jetzt = 0.0
        var davor = 0.0
        var n = 0
        b.laender.forEach { l ->
            val r = if (lager) l.l else l.f
            val a = r.getOrNull(i) ?: return@forEach
            val v = r.getOrNull(i - 12) ?: return@forEach
            jetzt += a; davor += v; n++
        }
        return if (n > 0 && davor > 0) Summe(jetzt, davor, n) else null
    }
}
