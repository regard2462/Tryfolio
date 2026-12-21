package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// List of US companies per industry by Damodaran (NYU Stern, free use): welt/damodaran-firmen.json
// (tools/daten/damodaran_firmen.py). It belongs to the industry values in Damodaran.kt and names the same companies that
// are counted there. For the card P/E against the industry: sheet with the companies of the stock's industry.
object DamodaranFirmen {

    const val DATEI = "welt/damodaran-firmen.json"

    // boerse and kuerzel split at the first colon of the source ("NasdaqGS:AMZN"); if the colon is missing, boerse is empty
    class Firma(val name: String, val boerse: String, val kuerzel: String) {
        // Ticker of the app (Yahoo spelling) or null if the company is not listed on a US exchange
        val symbol: String? get() = symbolForExchange(boerse, kuerzel)
    }

    // jahr: year end the list refers to (like Damodaran.Datei.jahre.last())
    class Datei(val stand: String, val ausgabe: String, val jahr: Int, val branchen: Map<String, List<Firma>>)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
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

    fun companiesOf(d: Datei, branche: String): List<Firma> = d.branchen[branche].orEmpty()

    private val US_BOERSEN = setOf("NYSE", "NYSEAM", "NasdaqGS", "NasdaqGM", "NasdaqCM")

    // Tickers on the major US exchanges and on the OTC market as in the app ("MOG.A" becomes "MOG-A"). Other exchanges, tickers with
    // a suffix on the OTC market ("FLYY.Q") and companies without a ticker have no reliable counterpart and stay without a link.
    fun symbolForExchange(boerse: String, kuerzel: String): String? {
        val k = kuerzel.trim()
        if (k.isEmpty() || k == "-") return null
        return when {
            boerse in US_BOERSEN -> k.replace('.', '-')
            boerse == "OTCPK" -> if ('.' in k) null else k
            else -> null
        }
    }

    // Position of the displayed stock in the list, -1 without a hit. First by ticker; if the page calls the same company through
    // another exchange (ticker with suffix), the name without legal form and punctuation applies.
    fun position(firmen: List<Firma>, symbol: String, name: String = ""): Int {
        val s = symbol.trim()
        if (s.isNotEmpty()) {
            val i = firmen.indexOfFirst { it.symbol.equals(s, ignoreCase = true) }
            if (i >= 0) return i
        }
        val n = normalizedName(name)
        if (n.length < 4) return -1
        val treffer = firmen.withIndex().filter { normalizedName(it.value.name) == n }
        return if (treffer.size == 1) treffer[0].index else -1
    }

    private val RECHTSFORM = setOf("inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "sa", "nv", "ag", "se", "the")

    // Lowercase, only letters and digits, without legal form: "Beispiel Handel, Inc." becomes "beispielhandel"
    internal fun normalizedName(name: String): String {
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

    // Number on the card (from Damodaran.Branche.firmen) against the length of the list; if they differ, the note names both states
    class Abgleich(val karteZahl: Int, val karteJahr: Int, val listeZahl: Int, val listeJahr: Int) {
        val gleich: Boolean get() = karteZahl == listeZahl
    }

    fun matchUp(karteZahl: Int, karteJahr: Int, firmen: List<Firma>, listeJahr: Int) = Abgleich(karteZahl, karteJahr, firmen.size, listeJahr)
}
