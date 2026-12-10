package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Liste der US-Firmen je Branche von Damodaran (NYU Stern, freie Nutzung): welt/damodaran-firmen.json
// (tools/daten/damodaran_firmen.py). Sie gehoert zu den Branchenwerten in Damodaran.kt und nennt dieselben Firmen, die dort
// gezaehlt werden. Fuer die Karte KGV gegen die Branche: Blatt mit den Firmen der Branche der Aktie.
object DamodaranFirmen {

    const val DATEI = "welt/damodaran-firmen.json"

    // boerse und kuerzel getrennt nach dem ersten Doppelpunkt der Quelle ("NasdaqGS:AMZN"); fehlt der Doppelpunkt, ist boerse leer
    class Firma(val name: String, val boerse: String, val kuerzel: String) {
        // Kuerzel der App (Yahoo-Schreibweise) oder null, wenn die Firma nicht an einer US-Boerse gelistet ist
        val symbol: String? get() = symbolFuer(boerse, kuerzel)
    }

    // jahr: Jahresende, auf das sich die Liste bezieht (wie Damodaran.Datei.jahre.last())
    class Datei(val stand: String, val ausgabe: String, val jahr: Int, val branchen: Map<String, List<Firma>>)

    fun lesen(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.tag(it) != null } ?: return null
        val ausgabe = (w["ausgabe"] as? JsonPrimitive)?.content.orEmpty()
        val jahr = (w["jahr"] as? JsonPrimitive)?.intOrNull ?: return null
        val b = LinkedHashMap<String, List<Firma>>()
        (w["b"] as? JsonObject)?.forEach { (name, v) ->
            val liste = v as? JsonArray ?: return null
            b[name] = liste.map { e ->
                val z = e as? JsonArray ?: return null
                if (z.size != 2) return null
                val n = (z[0] as? JsonPrimitive)?.content ?: return null
                val code = (z[1] as? JsonPrimitive)?.content ?: return null
                val i = code.indexOf(':')
                if (i < 0) Firma(n, "", code) else Firma(n, code.substring(0, i), code.substring(i + 1))
            }
        }
        if (b.isEmpty()) null else Datei(stand, ausgabe, jahr, b)
    }.getOrNull()

    fun firmen(d: Datei, branche: String): List<Firma> = d.branchen[branche].orEmpty()

    private val US_BOERSEN = setOf("NYSE", "NYSEAM", "NasdaqGS", "NasdaqGM", "NasdaqCM")

    // Kuerzel an den grossen US-Boersen und am OTC-Markt wie in der App ("MOG.A" wird "MOG-A"). Andere Boersen, Kuerzel mit
    // Zusatz am OTC-Markt ("FLYY.Q") und Firmen ohne Kuerzel haben keine sichere Entsprechung und bleiben ohne Verweis.
    fun symbolFuer(boerse: String, kuerzel: String): String? {
        val k = kuerzel.trim()
        if (k.isEmpty() || k == "-") return null
        return when {
            boerse in US_BOERSEN -> k.replace('.', '-')
            boerse == "OTCPK" -> if ('.' in k) null else k
            else -> null
        }
    }

    // Stelle der angezeigten Aktie in der Liste, -1 ohne Treffer. Erst nach dem Kuerzel; ruft die Seite dieselbe Firma ueber eine
    // andere Boerse auf (Kuerzel mit Endung), gilt der Name ohne Rechtsform und Satzzeichen.
    fun position(firmen: List<Firma>, symbol: String, name: String = ""): Int {
        val s = symbol.trim()
        if (s.isNotEmpty()) {
            val i = firmen.indexOfFirst { it.symbol.equals(s, ignoreCase = true) }
            if (i >= 0) return i
        }
        val n = nameNormal(name)
        if (n.length < 4) return -1
        val treffer = firmen.withIndex().filter { nameNormal(it.value.name) == n }
        return if (treffer.size == 1) treffer[0].index else -1
    }

    private val RECHTSFORM = setOf("inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "sa", "nv", "ag", "se", "the")

    // Kleinschrift, nur Buchstaben und Ziffern, ohne Rechtsform: "Beispiel Handel, Inc." wird "beispielhandel"
    internal fun nameNormal(name: String): String {
        val worte = ArrayList<String>()
        val wort = StringBuilder()
        for (c in name.lowercase() + ' ') {
            if (c.isLetterOrDigit()) {
                wort.append(c)
            } else if (wort.isNotEmpty()) {
                worte += wort.toString()
                wort.clear()
            }
        }
        return worte.filter { it !in RECHTSFORM }.joinToString("")
    }

    // Zahl der Karte (aus Damodaran.Branche.firmen) gegen die Laenge der Liste; weichen sie ab, nennt der Hinweis beide Staende
    class Abgleich(val karteZahl: Int, val karteJahr: Int, val listeZahl: Int, val listeJahr: Int) {
        val gleich: Boolean get() = karteZahl == listeZahl
    }

    fun abgleich(karteZahl: Int, karteJahr: Int, firmen: List<Firma>, listeJahr: Int) = Abgleich(karteZahl, karteJahr, firmen.size, listeJahr)
}
