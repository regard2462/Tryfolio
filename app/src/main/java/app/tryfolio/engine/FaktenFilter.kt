package app.tryfolio.engine

// [0.90] Extract from the SEC companyfacts (one file per company, 3 to 8 MB): only the named concepts remain, each with all units and
// entries unchanged, in the same form {"facts":{"us-gaap":{"Begriff":{...}},"dei":{...}}}. The readers of the file (capital use, dilution,
// deviation, SEC fallback) read the extract like the whole file, but instead of a tree with several hundred MB of objects they get one of a few
// hundred KB. The extract is built without a tree: one pass over the text, skipped concepts cost nothing but the time.
// Pure calculation, Kotlin only (no java.*), so that it also works on iOS and desktop.
object FaktenFilter {

    // null for a text that is not an object with "facts" (broken or truncated response)
    fun filtern(text: String, begriffe: Set<String>): String? = try {
        Leser(text, begriffe).auszug()
    } catch (e: IllegalStateException) {
        null
    }

    private class Leser(val s: String, val begriffe: Set<String>) {
        var p = 0

        fun fehler(): Nothing = throw IllegalStateException("kein gueltiges JSON bei $p")

        fun leer() {
            while (p < s.length && s[p].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) p++
        }

        fun erwarte(c: Char) {
            leer()
            if (p >= s.length || s[p] != c) fehler()
            p++
        }

        // content of a string without quotes, escapes unchanged (companyfacts keys are simple names)
        fun text(): String {
            leer()
            if (p >= s.length || s[p] != '"') fehler()
            val von = ++p
            while (true) {
                val q = s.indexOf('"', p)
                if (q < 0) fehler()
                var n = 0
                var i = q - 1
                while (i >= von && s[i] == '\\') { n++; i-- }
                p = q + 1
                if (n % 2 == 0) return s.substring(von, q)
            }
        }

        // skips over a value; returns start and end (exclusive)
        fun ueberspringen(): IntRange {
            leer()
            val von = p
            if (p >= s.length) fehler()
            when (s[p]) {
                '"' -> text()
                '{', '[' -> {
                    var tiefe = 0
                    while (true) {
                        if (p >= s.length) fehler()
                        when (s[p]) {
                            '"' -> { text(); continue }
                            '{', '[' -> tiefe++
                            '}', ']' -> { tiefe--; if (tiefe == 0) { p++; break } }
                        }
                        p++
                    }
                }
                else -> while (p < s.length && s[p] != ',' && s[p] != '}' && s[p] != ']') p++
            }
            return von until p
        }

        fun auszug(): String {
            val aus = StringBuilder("{\"facts\":{")
            var gefunden = false
            erwarte('{')
            leer()
            if (p < s.length && s[p] == '}') fehler()
            while (true) {
                val k = text()
                erwarte(':')
                if (k == "facts") {
                    gefunden = true
                    namensraeume(aus)
                } else ueberspringen()
                leer()
                if (p >= s.length) fehler()
                if (s[p] == ',') { p++; continue }
                if (s[p] == '}') break
                fehler()
            }
            if (!gefunden) fehler()
            return aus.append("}}").toString()
        }

        fun namensraeume(aus: StringBuilder) {
            erwarte('{')
            leer()
            var erster = true
            if (p < s.length && s[p] == '}') { p++; return }
            while (true) {
                val ns = text()
                erwarte(':')
                if (!erster) aus.append(',')
                erster = false
                aus.append('"').append(ns).append("\":{")
                begriffeLesen(aus)
                aus.append('}')
                leer()
                if (p >= s.length) fehler()
                if (s[p] == ',') { p++; continue }
                if (s[p] == '}') { p++; return }
                fehler()
            }
        }

        fun begriffeLesen(aus: StringBuilder) {
            erwarte('{')
            leer()
            if (p < s.length && s[p] == '}') { p++; return }
            var erster = true
            while (true) {
                val name = text()
                erwarte(':')
                val w = ueberspringen()
                if (name in begriffe) {
                    if (!erster) aus.append(',')
                    erster = false
                    aus.append('"').append(name).append("\":").appendRange(s, w.first, w.last + 1)
                }
                leer()
                if (p >= s.length) fehler()
                if (s[p] == ',') { p++; continue }
                if (s[p] == '}') { p++; return }
                fehler()
            }
        }
    }
}
