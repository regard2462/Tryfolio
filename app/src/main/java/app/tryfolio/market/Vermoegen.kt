package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import app.tryfolio.engine.findAllSparingly

// Wealth estimate per member of Congress from the annual report (Financial Disclosure Report, Annual) to the Clerk of the
// House. Section A lists every asset with a value range, section D the liabilities. The sum
// of the ranges gives a range for net worth. Owner-occupied homes and government pensions do not have to
// be reported; the range is therefore a lower bound of actual wealth. Bundled under
// copytrading/vermoegen.json, built by HausSammlung.
object Vermoegen {

    data class Kopf(val docId: String, val nachname: String, val vorname: String, val wahlkreis: String, val jahr: Int, val eingereicht: String)

    @Serializable
    data class E(
        val id: String,
        val n: String,
        val v: String,
        val w: String,
        // Reporting year.
        val j: Int,
        // Assets from and to; whether a range is open at the top („Over $50,000,000“).
        val av: Long,
        val ab: Long,
        val ao: Boolean = false,
        // Liabilities from and to.
        val sv: Long = 0,
        val sb: Long = 0,
        val so: Boolean = false,
        // Number of assets.
        val z: Int = 0,
    ) {
        val person: String get() = "$n|$v|${w.take(2)}"
        val nettoVon: Long get() = av - sb
        val nettoBis: Long get() = ab - sv
    }

    @Serializable
    data class Datei(val format: Int, val stand: String = "", val personen: List<E> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    fun writeOut(d: Datei): String = Json.encodeToString(Datei.serializer(), d)

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()?.takeIf { it.format == 1 }

    private val TYP = Regex("\\[[A-Z0-9]{2}]")
    private val SPANNE = Regex("\\$\\s?([\\d,]+)\\s*-\\s*\\$\\s?([\\d,]+)")
    private val UEBER = Regex("(?:Spouse/DC\\s+)?Over\\s+\\$\\s?([\\d,]+)", RegexOption.IGNORE_CASE)
    private val KEINE = Regex("\\b(?:None|Undetermined)\\b")

    private fun numberFrom(s: String) = s.replace(",", "").toLongOrNull() ?: 0L

    private val HAENGEND = Regex("\\$\\s?([\\d,]+)\\s*-(?!\\s*\\$\\s?[\\d,]+)")
    private val BETRAG = Regex("\\$\\s?([\\d,]+)")
    private val NUR_MINUS = Regex("^\\s*-")

    // Table headers of the tables in sections A and D, without spaces.
    private val KOEPFE = listOf(
        "AssetOwnerValueofAssetIncomeType(s)IncomeTx.>$1,000?",
        "OwnerCreditorDateIncurredTypeAmountofLiability",
    )

    // With a page break in the middle of an item, the table header of the following page arrives in pieces of letters.
    // It is removed here before the sections are assembled: if a line matches the start of the header, append lines
    // as long as a start of the header results; remove only if the header is complete. Empty lines go along.
    private fun removeHeaderRemnants(zeilen: List<String>): List<String> {
        val weg = mutableSetOf<Int>()
        var i = 0
        while (i < zeilen.size) {
            val anfang = zeilen[i].replace(" ", "")
            val kopf = if (anfang.isEmpty()) null else KOEPFE.firstOrNull { it.startsWith(anfang) }
            if (kopf != null) {
                var stueck = anfang
                var j = i + 1
                while (stueck.length < kopf.length && j < zeilen.size) {
                    val n = zeilen[j].replace(" ", "")
                    if (!kopf.startsWith(stueck + n)) break
                    stueck += n
                    j++
                }
                if (stueck == kopf) for (k in i until j) weg += k
            }
            i++
        }
        return zeilen.filterIndexed { idx, _ -> idx !in weg }
    }

    // Section X begins with the lines „S“, „X“, „:“ and ends at the next section. The sections are searched
    // in order, each after the previous one: labels such as „D:“ (description) also occur in the middle of A.
    private fun comexSections(zeilen: List<String>): Map<Char, String> {
        val starts = LinkedHashMap<Char, Int>()
        var ab = 0
        for (b in 'A'..'I') {
            val s = (ab until zeilen.size - 2).firstOrNull { zeilen[it] == "S" && zeilen[it + 1] == b.toString() && zeilen[it + 2] == ":" } ?: continue
            starts[b] = s
            ab = s + 3
        }
        val liste = starts.entries.toList()
        return liste.mapIndexed { i, (b, s) ->
            val ende = liste.getOrNull(i + 1)?.value ?: zeilen.size
            b to zeilen.subList(s + 3, ende).joinToString(" ")
        }.toMap()
    }

    // Range after a position: the first value statement before the next type abbreviation. null if there is none. With a
    // dangling lower bound „$X -“ whose upper bound only appears after the table header of the following page, the
    // next standalone amount after it counts as the upper bound, otherwise the lower bound itself.
    private fun amountRangeFrom(text: String, ab: Int, bis: Int): Triple<Long, Long, Boolean>? {
        val teil = text.substring(ab, bis)
        val s = SPANNE.find(teil)
        val u = UEBER.find(teil)
        val k = KEINE.find(teil)
        val h = HAENGEND.find(teil)
        val erste = listOfNotNull(s?.range?.first, u?.range?.first, k?.range?.first, h?.range?.first).minOrNull() ?: return null
        return when (erste) {
            h?.range?.first -> { val v = numberFrom(h!!.groupValues[1]); Triple(v, (standaloneNumberAfter(teil, h.range.last + 1) ?: v), false) }
            s?.range?.first -> Triple(numberFrom(s!!.groupValues[1]), numberFrom(s.groupValues[2]), false)
            u?.range?.first -> { val v = numberFrom(u!!.groupValues[1]); Triple(v + 1, v + 1, true) }
            else -> Triple(0L, 0L, false)
        }
    }

    // Next standalone amount from a position: none from a complete range and none that is itself
    // followed by a „ -“.
    private fun standaloneNumberAfter(text: String, ab: Int): Long? {
        val spannen = SPANNE.findAllSparingly(text).toList()
        return BETRAG.findAllSparingly(text)
            .firstOrNull { b -> b.range.first >= ab && spannen.none { s -> b.range.first in s.range } && !hasDanglingMinus(text, b.range.last + 1) }
            ?.let { numberFrom(it.groupValues[1]) }
    }

    // Does the amount at this position indicate a lower bound that no upper bound follows?
    private fun hasDanglingMinus(text: String, stelle: Int): Boolean = NUR_MINUS.containsMatchIn(text.substring(stelle))

    fun evaluate(k: Kopf, zeilen: List<String>): E? {
        val teile = comexSections(removeHeaderRemnants(zeilen))
        val a = teile['A'] ?: return null
        var av = 0L
        var ab = 0L
        var ao = false
        var z = 0
        val typen = TYP.findAllSparingly(a).toList()
        typen.forEachIndexed { i, m ->
            val ende = typen.getOrNull(i + 1)?.range?.first ?: a.length
            val sp = amountRangeFrom(a, m.range.last + 1, ende) ?: return@forEachIndexed
            av += sp.first
            ab += sp.second
            ao = ao || sp.third
            z++
        }
        var sv = 0L
        var sb = 0L
        var so = false
        teile['D']?.let { d ->
            val spannen = SPANNE.findAllSparingly(d).associateBy { it.range.first }
            UEBER.findAllSparingly(d).forEach { m -> val v = numberFrom(m.groupValues[1]) + 1; sv += v; sb += v; so = true }
            // Complete ranges count, a dangling lower bound with the next standalone amount as
            // upper bound; that one then does not count again. Standalone amounts without a lower bound do not count.
            BETRAG.findAllSparingly(d).forEach { b ->
                spannen[b.range.first]?.let { m -> sv += numberFrom(m.groupValues[1]); sb += numberFrom(m.groupValues[2]); return@forEach }
                if (hasDanglingMinus(d, b.range.last + 1)) {
                    sv += numberFrom(b.groupValues[1])
                    sb += standaloneNumberAfter(d, b.range.last + 1) ?: numberFrom(b.groupValues[1])
                }
            }
        }
        return E(k.docId, k.nachname, k.vorname, k.wahlkreis, k.jahr, av, ab, ao, sv, sb, so, z)
    }
}
