package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Common core of all imports of own files: read a table (byte order mark, character set, delimiter, quotation marks),
// map columns via schema files (assets/import/schema-*.json), collect errors per line. Pure calculation without network and without file access.
// Numbers, date and encoding use the helpers of the price file (KursDatei.zahl, epochDaysFromText, dekodieren, felder).
object ImportKern {

    // Maximum number of rows a file may deliver; everything beyond is counted and not read
    const val MAX_ZEILEN = 3_000_000

    class Zeile(val nr: Int, val felder: List<String>)

    // trenner: detected delimiter of the file; zeilen without empty lines, nr is the line number in the file (from 1)
    class Tabelle(val zeilen: List<Zeile>, val trenner: Char, val zuViele: Boolean = false)

    // A line that could not be read, with a reason (text in short form, German and English via ImportTexte.fehler)
    class Fehler(val zeile: Int, val grund: String, val wert: String = "")

    // Result of a parser: data, errors per line, number of data lines read
    class Ergebnis<T>(val daten: T, val fehler: List<Fehler>, val zeilen: Int, val meldung: String = "")

    // ------------------------------------------------------------ Table

    fun tableOf(daten: ByteArray): Tabelle = tableOf(KursDatei.decodeText(daten))

    fun tableOf(text: String): Tabelle {
        val roh = text.removePrefix("\uFEFF").split('\n')
        val zeilen = ArrayList<Pair<Int, String>>(roh.size.coerceAtMost(1_000_000))
        var zuViele = false
        for ((i, z) in roh.withIndex()) {
            val s = z.trimEnd('\r')
            if (s.isBlank()) continue
            if (zeilen.size >= MAX_ZEILEN) { zuViele = true; break }
            zeilen.add((i + 1) to s)
        }
        val t = chooseSeparator(zeilen.map { it.second })
        return Tabelle(zeilen.map { Zeile(it.first, KursDatei.fieldsOf(it.second, t).map { f -> f.trim() }) }, t, zuViele)
    }

    private fun separatorCount(z: String, t: Char): Int {
        var innen = false
        var n = 0
        for (ch in z) if (ch == '"') innen = !innen else if (ch == t && !innen) n++
        return n
    }

    // Delimiter with the most uniform rows: per candidate the most frequent count and how many rows have it
    internal fun chooseSeparator(zeilen: List<String>): Char {
        val probe = zeilen.take(80)
        var beste = ','
        var besteZahl = -1
        var besteMenge = -1
        for (t in listOf(',', ';', '\t', '|')) {
            val zaehler = probe.map { separatorCount(it, t) }.filter { it > 0 }.groupingBy { it }.eachCount()
            val (menge, anzahl) = zaehler.maxByOrNull { it.value }?.let { it.value to it.key } ?: continue
            if (menge > besteZahl || (menge == besteZahl && anzahl > besteMenge)) { beste = t; besteZahl = menge; besteMenge = anzahl }
        }
        return beste
    }

    // Header label in lower case without punctuation, umlauts resolved
    fun norm(s: String): String {
        val b = StringBuilder()
        for (ch in s.lowercase()) when (ch) {
            'ä' -> b.append("ae"); 'ö' -> b.append("oe"); 'ü' -> b.append("ue"); 'ß' -> b.append("ss")
            in 'a'..'z', in '0'..'9' -> b.append(ch)
            else -> {}
        }
        return b.toString()
    }

    // ------------------------------------------------------------ Schema

    class Feld(val id: String, val aliasse: Set<String>, val pflicht: Boolean)

    // erkennung: normalised header names that must all be in the header line; zuordnung: field to normalised header name
    class Voreinstellung(val id: String, val name: String, val erkennung: Set<String>, val zuordnung: Map<String, String>, val vorspann: Set<String> = emptySet())

    class Schema(val format: String, val felder: List<Feld>, val voreinstellungen: List<Voreinstellung>) {
        fun fieldOf(id: String): Feld? = felder.firstOrNull { it.id == id }
    }

    // Reads the schema file of a format: {"format":..., "felder":[{"id","aliasse":[...],"pflicht":bool}], "voreinstellungen":[{"id","name","erkennung":[...],"zuordnung":{...}}]}
    fun parseSchema(text: String): Schema? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val felder = w["felder"]!!.jsonArray.map { e ->
            val o = e.jsonObject
            Feld(
                o["id"]!!.jsonPrimitive.content,
                o["aliasse"]!!.jsonArray.map { norm(it.jsonPrimitive.content) }.toSet(),
                (o["pflicht"] as? JsonPrimitive)?.content == "true",
            )
        }
        val vor = (w["voreinstellungen"] as? JsonArray).orEmpty().map { e ->
            val o = e.jsonObject
            Voreinstellung(
                o["id"]!!.jsonPrimitive.content, o["name"]!!.jsonPrimitive.content,
                o["erkennung"]!!.jsonArray.map { norm(it.jsonPrimitive.content) }.toSet(),
                (o["zuordnung"] as? JsonObject).orEmpty().mapValues { norm(it.value.jsonPrimitive.content) },
                (o["vorspann"] as? JsonArray).orEmpty().map { norm(it.jsonPrimitive.content) }.toSet(),
            )
        }
        Schema(w["format"]!!.jsonPrimitive.content, felder, vor)
    }.getOrNull()

    // Reader of the schema files: in the app the shipped assets, replaceable in tests
    @Volatile var schemaLeser: (String) -> String = { app.tryfolio.plattform.Plattform.asset(it).decodeToString() }

    fun importSchema(format: String): Schema =
        parseSchema(schemaLeser("import/schema-$format.json")) ?: error("Schema $format unlesbar")

    // ------------------------------------------------------------ Mapping

    // spalten: field to column index; kopf: index of the header line in Tabelle.zeilen; voreinstellung: detected provider or null
    class Zuordnung(val spalten: Map<String, Int>, val kopf: Int, val voreinstellung: Voreinstellung?, val kopfNamen: List<String>) {
        fun mit(feld: String, spalte: Int?): Zuordnung =
            Zuordnung(if (spalte == null || spalte < 0) spalten - feld else spalten + (feld to spalte), kopf, voreinstellung, kopfNamen)

        fun hasEntry(feld: String) = feld in spalten
        fun valueFor(z: Zeile, feld: String): String = spalten[feld]?.let { z.felder.getOrNull(it) }.orEmpty().trim()
    }

    // Search the header line (the first 60 lines) and map columns. The line with the most detected fields wins, all
    // mandatory fields must occur. A preset applies if all its detection names are in the header line; it fixes
    // the mapping, fields without an entry there follow the aliases. null: no matching header line.
    fun assignSymbols(t: Tabelle, s: Schema, nur: String? = null): Zuordnung? {
        var beste: Zuordnung? = null
        var besteZahl = 0
        for ((i, z) in t.zeilen.take(60).withIndex()) {
            val namen = z.felder.map { norm(it) }
            if (namen.count { it.isNotEmpty() } < 2) continue
            val vor = s.voreinstellungen.filter { nur == null || it.id == nur }.firstOrNull { v -> v.erkennung.all { it in namen } }
            val m = LinkedHashMap<String, Int>()
            for (f in s.felder) {
                val ziel = vor?.zuordnung?.get(f.id)
                val idx = if (ziel != null) namen.indexOf(ziel).takeIf { it >= 0 } ?: namen.indexOfFirst { it in f.aliasse } else namen.indexOfFirst { it in f.aliasse }
                if (idx >= 0 && idx !in m.values) m[f.id] = idx
            }
            if (s.felder.any { it.pflicht && it.id !in m }) continue
            if (m.size > besteZahl) { besteZahl = m.size; beste = Zuordnung(m, i, vor, z.felder) }
        }
        return beste
    }

    // Data lines below the header line
    fun dataRows(t: Tabelle, z: Zuordnung): List<Zeile> = t.zeilen.drop(z.kopf + 1)

    // Preamble above the header line as text per line (fund name, reference date etc.)
    fun preambleRows(t: Tabelle, z: Zuordnung): List<List<String>> = t.zeilen.take(z.kopf).map { it.felder }

    // Decimal comma if the delimiter is not a comma and numbers contain a comma; otherwise the logic of KursDatei.zahl
    fun usesDecimalComma(t: Tabelle, z: Zuordnung, felder: List<String>): Boolean =
        t.trenner != ',' && dataRows(t, z).take(60).any { r -> felder.any { f -> z.spalten[f]?.let { r.felder.getOrNull(it) }?.contains(',') == true } }

    fun numberFrom(roh: String, dezimalKomma: Boolean): Double? = KursDatei.numberFrom(roh, dezimalKomma)

    // Date in the usual spellings (see KursDatei.epochDaysFromText) as days since 1970
    fun dayOf(roh: String, tagZuerst: Boolean = true): Long? {
        val r = roh.trim()
        val iso = ZEITSTEMPEL.find(r)?.groupValues?.get(1)
        return KursDatei.epochDaysFromText(iso ?: r, tagZuerst)
    }

    // Date before a time of day: 2026-11-20T09:30, 2026-11-20 09:30, 20.11.2026 09:30
    private val ZEITSTEMPEL = Regex("""^(\d{4}-\d{2}-\d{2}|\d{1,2}[./]\d{1,2}[./]\d{2,4})[T ]\d{1,2}:\d{2}""")

    fun dayText(tage: Long): String = KursDatei.dateFromDays(tage).let { "%04d-%02d-%02d".format(it.first, it.second, it.third) }

    // Symbol from the file name: the first word of capital letters and digits (IVV_holdings.csv, AAPL-1min.csv), otherwise, if
    // ersatz is set, the first word in upper case (ishares_world.csv becomes ISHARES), otherwise empty
    fun tickerFromFileName(datei: String, ersatz: Boolean = true, max: Int = 12): String {
        val n = datei.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        val worte = n.split('_', '-', ' ', '.').filter { it.isNotEmpty() }
        worte.firstOrNull { w -> w.length in 1..max && w.all { it in 'A'..'Z' || it in '0'..'9' } && w.any { it in 'A'..'Z' } }?.let { return it }
        return if (ersatz) identifierOf(worte.firstOrNull().orEmpty(), max) else ""
    }

    // Characters that may remain in an identifier (symbol, ISIN)
    fun identifierOf(s: String, max: Int = 32): String = s.trim().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '^' || it == '=' || it == '-' || it == '_' }.take(max)

    // Valid ISIN: two letters, nine characters, check digit (Luhn over the digit sequence)
    fun isValidIsin(s: String): Boolean {
        if (s.length != 12 || !s[0].isLetter() || !s[1].isLetter() || !s[11].isDigit()) return false
        if (!s.take(11).all { it.isUpperCase() && it in 'A'..'Z' || it.isDigit() }) return false
        val ziffern = StringBuilder()
        for (c in s) if (c.isDigit()) ziffern.append(c) else ziffern.append(c - 'A' + 10)
        var summe = 0
        var zweite = false
        for (i in ziffern.length - 1 downTo 0) {
            var d = ziffern[i] - '0'
            if (zweite) { d *= 2; if (d > 9) d -= 9 }
            summe += d
            zweite = !zweite
        }
        return summe % 10 == 0
    }

    // JSON helpers for the stored payloads
    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }

    internal fun JsonObject.text(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
