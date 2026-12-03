package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Gemeinsamer Kern aller Importe eigener Dateien: Tabelle lesen (Byte-Order-Marke, Zeichensatz, Trenner, Anfuehrungszeichen),
// Spalten ueber Schema-Dateien (assets/import/schema-*.json) zuordnen, Fehler je Zeile sammeln. Reine Rechnung ohne Netz und ohne Dateizugriff.
// Zahlen, Datum und Kodierung nutzen die Helfer der Kursdatei (KursDatei.zahl, datumTage, dekodieren, felder).
object ImportKern {

    // Hoechste Zahl Zeilen, die eine Datei liefern darf; alles darueber wird gezaehlt und nicht gelesen
    const val MAX_ZEILEN = 3_000_000

    class Zeile(val nr: Int, val felder: List<String>)

    // trenner: erkanntes Trennzeichen der Datei; zeilen ohne leere Zeilen, nr ist die Zeilennummer in der Datei (ab 1)
    class Tabelle(val zeilen: List<Zeile>, val trenner: Char, val zuViele: Boolean = false)

    // Eine Zeile, die sich nicht lesen liess, mit Grund (Text in Kurzform, Deutsch und Englisch ueber ImportTexte.fehler)
    class Fehler(val zeile: Int, val grund: String, val wert: String = "")

    // Ergebnis eines Parsers: Daten, Fehler je Zeile, Zahl der gelesenen Datenzeilen
    class Ergebnis<T>(val daten: T, val fehler: List<Fehler>, val zeilen: Int, val meldung: String = "")

    // ------------------------------------------------------------ Tabelle

    fun tabelle(daten: ByteArray): Tabelle = tabelle(KursDatei.dekodieren(daten))

    fun tabelle(text: String): Tabelle {
        val roh = text.removePrefix("\uFEFF").split('\n')
        val zeilen = ArrayList<Pair<Int, String>>(roh.size.coerceAtMost(1_000_000))
        var zuViele = false
        for ((i, z) in roh.withIndex()) {
            val s = z.trimEnd('\r')
            if (s.isBlank()) continue
            if (zeilen.size >= MAX_ZEILEN) { zuViele = true; break }
            zeilen.add((i + 1) to s)
        }
        val t = trennerWaehlen(zeilen.map { it.second })
        return Tabelle(zeilen.map { Zeile(it.first, KursDatei.felder(it.second, t).map { f -> f.trim() }) }, t, zuViele)
    }

    private fun anzahlTrenner(z: String, t: Char): Int {
        var innen = false
        var n = 0
        for (ch in z) if (ch == '"') innen = !innen else if (ch == t && !innen) n++
        return n
    }

    // Trenner mit den gleichmaessigsten Zeilen: je Kandidat die haeufigste Zahl und wie viele Zeilen sie haben
    internal fun trennerWaehlen(zeilen: List<String>): Char {
        val probe = zeilen.take(80)
        var beste = ','
        var besteZahl = -1
        var besteMenge = -1
        for (t in listOf(',', ';', '\t', '|')) {
            val zaehler = probe.map { anzahlTrenner(it, t) }.filter { it > 0 }.groupingBy { it }.eachCount()
            val (menge, anzahl) = zaehler.maxByOrNull { it.value }?.let { it.value to it.key } ?: continue
            if (menge > besteZahl || (menge == besteZahl && anzahl > besteMenge)) { beste = t; besteZahl = menge; besteMenge = anzahl }
        }
        return beste
    }

    // Kopfbezeichnung in Kleinbuchstaben ohne Satzzeichen, Umlaute aufgeloest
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

    // erkennung: normierte Kopfnamen, die alle in der Kopfzeile stehen muessen; zuordnung: Feld zu normiertem Kopfnamen
    class Voreinstellung(val id: String, val name: String, val erkennung: Set<String>, val zuordnung: Map<String, String>, val vorspann: Set<String> = emptySet())

    class Schema(val format: String, val felder: List<Feld>, val voreinstellungen: List<Voreinstellung>) {
        fun feld(id: String): Feld? = felder.firstOrNull { it.id == id }
    }

    // Liest die Schema-Datei eines Formats: {"format":..., "felder":[{"id","aliasse":[...],"pflicht":bool}], "voreinstellungen":[{"id","name","erkennung":[...],"zuordnung":{...}}]}
    fun schemaLesen(text: String): Schema? = runCatching {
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

    // Leser der Schema-Dateien: in der App die mitgelieferten Assets, im Test ersetzbar
    @Volatile var schemaLeser: (String) -> String = { app.tryfolio.plattform.Plattform.asset(it).decodeToString() }

    fun schema(format: String): Schema =
        schemaLesen(schemaLeser("import/schema-$format.json")) ?: error("Schema $format unlesbar")

    // ------------------------------------------------------------ Zuordnung

    // spalten: Feld zu Spaltenindex; kopf: Index der Kopfzeile in Tabelle.zeilen; voreinstellung: erkannter Anbieter oder null
    class Zuordnung(val spalten: Map<String, Int>, val kopf: Int, val voreinstellung: Voreinstellung?, val kopfNamen: List<String>) {
        fun mit(feld: String, spalte: Int?): Zuordnung =
            Zuordnung(if (spalte == null || spalte < 0) spalten - feld else spalten + (feld to spalte), kopf, voreinstellung, kopfNamen)

        fun hat(feld: String) = feld in spalten
        fun wert(z: Zeile, feld: String): String = spalten[feld]?.let { z.felder.getOrNull(it) }.orEmpty().trim()
    }

    // Kopfzeile suchen (die ersten 60 Zeilen) und Spalten zuordnen. Die Zeile mit den meisten erkannten Feldern gewinnt, alle
    // Pflichtfelder muessen vorkommen. Eine Voreinstellung gilt, wenn ihre Erkennungsnamen alle in der Kopfzeile stehen; sie legt
    // die Zuordnung fest, Felder ohne Eintrag dort folgen den Aliassen. null: keine passende Kopfzeile.
    fun zuordnen(t: Tabelle, s: Schema, nur: String? = null): Zuordnung? {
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

    // Datenzeilen unter der Kopfzeile
    fun datenzeilen(t: Tabelle, z: Zuordnung): List<Zeile> = t.zeilen.drop(z.kopf + 1)

    // Vorspann ueber der Kopfzeile als Text je Zeile (Fondsname, Stichtag usw.)
    fun vorspann(t: Tabelle, z: Zuordnung): List<List<String>> = t.zeilen.take(z.kopf).map { it.felder }

    // Dezimalkomma, wenn der Trenner kein Komma ist und Zahlen ein Komma enthalten; sonst die Logik von KursDatei.zahl
    fun dezimalKomma(t: Tabelle, z: Zuordnung, felder: List<String>): Boolean =
        t.trenner != ',' && datenzeilen(t, z).take(60).any { r -> felder.any { f -> z.spalten[f]?.let { r.felder.getOrNull(it) }?.contains(',') == true } }

    fun zahl(roh: String, dezimalKomma: Boolean): Double? = KursDatei.zahl(roh, dezimalKomma)

    // Datum in den ueblichen Schreibweisen (siehe KursDatei.datumTage) als Tage seit 1970
    fun tag(roh: String, tagZuerst: Boolean = true): Long? {
        val r = roh.trim()
        val iso = ZEITSTEMPEL.find(r)?.groupValues?.get(1)
        return KursDatei.datumTage(iso ?: r, tagZuerst)
    }

    // Datum vor einer Uhrzeit: 2026-11-20T09:30, 2026-11-20 09:30, 20.11.2026 09:30
    private val ZEITSTEMPEL = Regex("""^(\d{4}-\d{2}-\d{2}|\d{1,2}[./]\d{1,2}[./]\d{2,4})[T ]\d{1,2}:\d{2}""")

    fun tagText(tage: Long): String = KursDatei.datumAusTagen(tage).let { "%04d-%02d-%02d".format(it.first, it.second, it.third) }

    // Kuerzel aus dem Dateinamen: das erste Wort aus Grossbuchstaben und Ziffern (IVV_holdings.csv, AAPL-1min.csv), sonst, wenn
    // ersatz gesetzt ist, das erste Wort in Grossschrift (ishares_world.csv wird ISHARES), sonst leer
    fun kuerzelAusName(datei: String, ersatz: Boolean = true, max: Int = 12): String {
        val n = datei.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        val worte = n.split('_', '-', ' ', '.').filter { it.isNotEmpty() }
        worte.firstOrNull { w -> w.length in 1..max && w.all { it in 'A'..'Z' || it in '0'..'9' } && w.any { it in 'A'..'Z' } }?.let { return it }
        return if (ersatz) kennung(worte.firstOrNull().orEmpty(), max) else ""
    }

    // Zeichen, die in einer Kennung (Kuerzel, ISIN) bleiben duerfen
    fun kennung(s: String, max: Int = 32): String = s.trim().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '^' || it == '=' || it == '-' || it == '_' }.take(max)

    // Gueltige ISIN: zwei Buchstaben, neun Zeichen, Pruefziffer (Luhn ueber die Ziffernfolge)
    fun isinGueltig(s: String): Boolean {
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

    // JSON-Hilfen fuer die gespeicherten Nutzlasten
    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }

    internal fun JsonObject.text(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
