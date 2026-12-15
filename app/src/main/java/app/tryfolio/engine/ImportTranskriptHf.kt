package app.tryfolio.engine

import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.coroutines.coroutineContext

// Import der Datei stock_earning_call_transcripts.parquet aus dem Datensatz defeatbeta/yahoo-finance-data (Hugging Face, ODC-By, Texte
// von Yahoo Finance, laut Yahoo nur zum persoenlichen Gebrauch). Die Datei ist mehrere Gigabyte gross und wird nie ganz gelesen: Der
// Fuss mit dem Schema kommt zuerst, dann je Zeilengruppe die kleinen Spalten (Symbol, Geschaeftsjahr, Quartal, Tag), daraus die Auswahl
// (die juengsten Quartale der Werte, die die App kennt), und zuletzt je Zeilengruppe mit Treffern nur die Spalten des Protokolls, und
// auch von diesen nur die Seiten, in denen gewaehlte Zeilen liegen. Die Ausgabe haelt das Format von market/TranskripteHf.kt: je Wert
// eine Datei <KUERZEL>.json.gz und stand.txt als Marke. Auswahl und Bereinigung folgen tools/transkripte/hf_bauen.py (Bezugsstueck zum
// Vergleich, Ausgabe ohne Zusammenfuegen der Werte aus Wertpapierlisten, die es nicht gibt).
object ImportTranskriptHf {
    const val QUARTALE = 2
    private const val MAX_FUSS = 64L * 1024 * 1024
    private const val MAX_CHUNK = 512L * 1024 * 1024

    // Eine Spalte der Datei mit ihrer Stellung im Schema: maxDef und maxRep sind die hoechsten Definitions- und Wiederholungsstufen
    class Blatt(val index: Int, val pfad: List<String>, val spalte: ImportParquet.Spalte, val maxDef: Int, val maxRep: Int)

    class Datei(val quelle: ParquetQuelle, val gruppen: List<Map<Int, Any?>>, val symbol: Blatt, val jahr: Blatt?, val quartal: Blatt?, val tag: Blatt,
        val nummer: Blatt, val sprecher: Blatt, val text: Blatt) {
        val zeilen: Long get() = gruppen.sumOf { (it[3] as? Long) ?: 0L }
    }

    class Ergebnis(val werte: Int, val transkripte: Int, val stand: String, val bytes: Long, val defekt: Int, val ohneTreffer: List<String>)

    private fun Map<Int, Any?>.mm(k: Int): Map<Int, Any?>? {
        @Suppress("UNCHECKED_CAST")
        return this[k] as? Map<Int, Any?>
    }

    private fun Map<Int, Any?>.ll(k: Int): List<Any?> = (this[k] as? List<*>).orEmpty()
    private fun Map<Int, Any?>.ii(k: Int, v: Long = 0L): Long = (this[k] as? Long) ?: v
    private fun Map<Int, Any?>.ss(k: Int): String = (this[k] as? ByteArray)?.decodeToString().orEmpty()

    // ------------------------------------------------------------ Erkennung

    // Liest den Fuss und prueft, ob die Datei die Spalten des Datensatzes hat. null: keine Parquet-Datei oder eine andere Datei.
    // ParquetFehler bei einer Parquet-Datei mit dem Schema des Datensatzes, die sich nicht lesen laesst.
    fun erkennen(q: ParquetQuelle): Datei? {
        if (q.laenge < 16) return null
        val kopf = q.lesen(0, 4)
        if (String(kopf, Charsets.ISO_8859_1) != "PAR1") return null
        val ende = q.lesen(q.laenge - 8, 8)
        if (String(ende, 4, 4, Charsets.ISO_8859_1) != "PAR1") return null
        val fl = ImportParquet.le32(ende, 0).toLong() and 0xFFFFFFFFL
        if (fl <= 0 || fl > MAX_FUSS || fl > q.laenge - 12) return null
        val fuss = q.lesen(q.laenge - 8 - fl, fl.toInt())
        val meta = runCatching { ImportParquet.Thrift(fuss, 0).struct() }.getOrNull() ?: return null
        val blaetter = runCatching { blaetter(meta.ll(2).map { @Suppress("UNCHECKED_CAST") (it as Map<Int, Any?>) }) }.getOrNull() ?: return null
        fun flach(n: String) = blaetter.firstOrNull { it.pfad.size == 1 && it.pfad[0] == n }
        fun tief(n: String) = blaetter.firstOrNull { it.pfad.size > 1 && it.pfad[0] == "transcripts" && it.pfad.last() == n }
        val symbol = flach("symbol") ?: return null
        val tag = flach("report_date") ?: return null
        val nummer = tief("paragraph_number") ?: return null
        val sprecher = tief("speaker") ?: return null
        val text = tief("content") ?: return null
        val gruppen = meta.ll(4).map { @Suppress("UNCHECKED_CAST") (it as Map<Int, Any?>) }
        if (gruppen.isEmpty()) return null
        for (g in gruppen) if (g.ll(1).size != blaetter.size) throw ParquetFehler("format", "spaltenzahl")
        return Datei(q, gruppen, symbol, flach("fiscal_year"), flach("fiscal_quarter"), tag, nummer, sprecher, text)
    }

    // Blaetter des Schemas mit Definitions- und Wiederholungsstufen (optional und wiederholt zaehlen als Stufe, wiederholt auch als Wiederholung)
    private fun blaetter(schema: List<Map<Int, Any?>>): List<Blatt> {
        val aus = ArrayList<Blatt>()
        var idx = 1
        fun gehe(n: Int, pfad: List<String>, def: Int, rep: Int) {
            repeat(n) {
                if (idx >= schema.size) throw ParquetFehler("format", "schema")
                val e = schema[idx++]
                val art = e.ii(3, 0)
                val d = def + if (art != 0L) 1 else 0
                val r = rep + if (art == 2L) 1 else 0
                val name = e.ss(4)
                val kinder = e.ii(5).toInt()
                if (kinder > 0) gehe(kinder, pfad + name, d, r)
                else aus.add(Blatt(aus.size, pfad + name, ImportParquet.Spalte(name, e.ii(1).toInt(), art == 1L, e.ii(2).toInt(), "", 0), d, r))
            }
        }
        if (schema.isEmpty()) throw ParquetFehler("format", "schema")
        gehe(schema[0].ii(5).toInt(), emptyList(), 0, 0)
        return aus
    }

    // ------------------------------------------------------------ Auswahl

    private class Zeile(val gruppe: Int, val nr: Int, val symbol: String, val jahr: Int?, val quartal: Int?, val tag: String)

    // Dateiname zum Kuerzel: Grossbuchstaben und Ziffern
    internal fun schluessel(s: String): String = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    private fun kandidaten(s: String): List<String> = listOf(s, s.replace('.', '-'), s.replace('-', '.'), schluessel(s))

    // Werte, die die App kennt: S&P 500 und Nasdaq 100 heute (Eintraege mit nur einem Beitrittstag), dazu die US-Aktien des Katalogs
    fun universum(asset: (String) -> ByteArray = { app.tryfolio.plattform.Plattform.asset(it) }): Set<String> {
        val u = HashSet<String>()
        for (name in listOf("indizes/sp500_mitglieder.json", "indizes/ndx100_mitglieder.json")) runCatching {
            val a = ImportKern.json.parseToJsonElement(asset(name).decodeToString()).jsonObject["a"] as? JsonArray ?: return@runCatching
            for (e in a) {
                val l = e.jsonArray
                if (l.size == 2) l[0].jsonPrimitive.content.takeIf { it.isNotEmpty() }?.let { u.add(it) }
            }
        }
        runCatching {
            val a = ImportKern.json.parseToJsonElement(asset("katalog.json").decodeToString()).jsonObject["aktien"] as? JsonArray ?: return@runCatching
            for (e in a) {
                val o = e.jsonObject
                if ((o["c"] as? JsonPrimitive)?.content == "US") (o["s"] as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }?.let { u.add(it) }
            }
        }
        return u
    }

    // Spaltenblock einer Zeilengruppe (Woerterbuch und Seiten) lesen, der Versatz ist ein Long
    private fun block(d: Datei, g: Int, b: Blatt): Pair<ByteArray, Map<Int, Any?>> {
        val cm = meta(d, g, b)
        val start = blockStart(cm)
        val laenge = cm.ii(7)
        if (laenge <= 0 || laenge > MAX_CHUNK || start < 0 || start + laenge > d.quelle.laenge) throw ParquetFehler("format", "spaltenblock")
        return d.quelle.lesen(start, laenge.toInt()) to cm
    }

    private fun blockStart(cm: Map<Int, Any?>): Long = if (cm.ii(11) > 0) cm.ii(11) else cm.ii(9)

    private fun meta(d: Datei, g: Int, b: Blatt): Map<Int, Any?> {
        @Suppress("UNCHECKED_CAST")
        return (d.gruppen[g].ll(1)[b.index] as Map<Int, Any?>).mm(3) ?: throw ParquetFehler("format", "spaltenmeta")
    }

    // Kleine Spalten aller Zeilengruppen: nur Zeilen, die zu einem Kandidaten gehoeren (erlaubt null: alle); ein fehlender Tag bleibt leer
    private fun zeilenLesen(d: Datei, erlaubt: Set<String>?, fortschritt: (Long, Long) -> Unit): List<Zeile> {
        val klein = listOfNotNull(d.symbol, d.jahr, d.quartal, d.tag)
        val aus = ArrayList<Zeile>()
        for (g in d.gruppen.indices) {
            val n = d.gruppen[g].ii(3).toInt()
            val metas = klein.map { meta(d, g, it) }
            val von = metas.minOf { blockStart(it) }
            val bis = metas.maxOf { blockStart(it) + it.ii(7) }
            if (bis - von <= 0 || bis - von > MAX_CHUNK || von < 0 || bis > d.quelle.laenge) throw ParquetFehler("format", "kleine spalten")
            val b = d.quelle.lesen(von, (bis - von).toInt())
            fun spalte(bl: Blatt?): List<Any?>? {
                if (bl == null) return null
                val cm = metas[klein.indexOf(bl)]
                return ImportParquet.spalteLesen(b, bl.spalte, cm, n, (blockStart(cm) - von).toInt())
            }
            val sy = spalte(d.symbol)!!
            val ja = spalte(d.jahr)
            val qu = spalte(d.quartal)
            val ta = spalte(d.tag)!!
            for (r in 0 until n) {
                val s = (sy.getOrNull(r) as? ByteArray)?.decodeToString() ?: continue
                if (erlaubt != null && s !in erlaubt) continue
                val t = (ta.getOrNull(r) as? ByteArray)?.decodeToString().orEmpty()
                aus.add(Zeile(g, r, s, ja?.getOrNull(r) as? Int, qu?.getOrNull(r) as? Int, t))
            }
            if (g % 64 == 0) fortschritt(g.toLong(), d.gruppen.size.toLong())
        }
        return aus
    }

    // ------------------------------------------------------------ Verschachtelte Spalte

    private class Stufen(val rep: IntArray, val def: IntArray, val wert: Array<Any?>)

    // Eine Spalte der Liste in einer Zeilengruppe. Der Eintrag je Stelle (Slot) ist ein Stufenpaar, ein Wert gehoert zu den Stellen mit voller
    // Definitionsstufe. gebraucht null: alle Seiten lesen. Sonst werden Seiten ohne gebrauchte Stelle nicht entpackt (Stufen und Werte dort leer).
    private fun blattLesen(chunk: ByteArray, bl: Blatt, cm: Map<Int, Any?>, gebraucht: BooleanArray?): Stufen {
        val codec = cm.ii(4).toInt()
        val stellen = cm.ii(5).toInt()
        val rep = IntArray(stellen)
        val def = IntArray(stellen)
        val wert = arrayOfNulls<Any?>(stellen)
        var pos = 0
        var stelle = 0
        var dictRoh: ByteArray? = null
        var dictN = 0
        var dictUnkomp = 0
        var dict: List<Any?>? = null
        val c = bl.spalte
        while (stelle < stellen) {
            if (pos >= chunk.size) throw ParquetFehler("format", "seitenende")
            val t = ImportParquet.Thrift(chunk, pos)
            val h = t.struct()
            val von = t.p
            val typ = h.ii(1).toInt()
            val unkomp = h.ii(2).toInt()
            val komp = h.ii(3).toInt()
            if (komp < 0 || von + komp > chunk.size) throw ParquetFehler("format", "seite")
            pos = von + komp
            when (typ) {
                2 -> {
                    val dh = h.mm(7) ?: throw ParquetFehler("format", "woerterbuch")
                    dictRoh = chunk.copyOfRange(von, pos); dictN = dh.ii(1).toInt(); dictUnkomp = unkomp; dict = null
                }
                0, 3 -> {
                    val v2 = typ == 3
                    val dh = h.mm(if (v2) 8 else 5) ?: throw ParquetFehler("format", "seite")
                    val nv = dh.ii(1).toInt()
                    if (nv < 0 || stelle + nv > stellen) throw ParquetFehler("format", "seitenzahl")
                    var noetig = gebraucht == null
                    if (!noetig) for (i in stelle until stelle + nv) if (gebraucht!![i]) { noetig = true; break }
                    if (noetig) {
                        val roh = chunk.copyOfRange(von, pos)
                        val inhalt: ByteArray
                        val reps: IntArray
                        val defs: IntArray
                        var p = 0
                        if (!v2) {
                            inhalt = ImportParquet.entpacken(codec, roh, unkomp)
                            if (bl.maxRep > 0) {
                                val l = ImportParquet.le32(inhalt, p)
                                reps = ImportParquet.rleHybrid(ImportParquet.Bytes(inhalt, p + 4, p + 4 + l), ImportParquet.bitsFuer(bl.maxRep), nv); p += 4 + l
                            } else reps = IntArray(nv)
                            if (bl.maxDef > 0) {
                                val l = ImportParquet.le32(inhalt, p)
                                defs = ImportParquet.rleHybrid(ImportParquet.Bytes(inhalt, p + 4, p + 4 + l), ImportParquet.bitsFuer(bl.maxDef), nv); p += 4 + l
                            } else defs = IntArray(nv)
                        } else {
                            val defLen = dh.ii(5).toInt()
                            val repLen = dh.ii(6).toInt()
                            val komprimiert = (dh[7] as? Boolean) ?: true
                            reps = if (bl.maxRep > 0) ImportParquet.rleHybrid(ImportParquet.Bytes(roh, 0, repLen), ImportParquet.bitsFuer(bl.maxRep), nv) else IntArray(nv)
                            defs = if (bl.maxDef > 0) ImportParquet.rleHybrid(ImportParquet.Bytes(roh, repLen, repLen + defLen), ImportParquet.bitsFuer(bl.maxDef), nv) else IntArray(nv)
                            val rest = roh.copyOfRange(repLen + defLen, roh.size)
                            inhalt = if (komprimiert && codec != 0) ImportParquet.entpacken(codec, rest, unkomp - repLen - defLen) else rest
                        }
                        var voll = 0
                        for (x in defs) if (x == bl.maxDef) voll++
                        val kod = dh.ii(if (v2) 4 else 2).toInt()
                        if (dict == null && dictRoh != null) {
                            val inh = ImportParquet.entpacken(codec, dictRoh, dictUnkomp)
                            dict = ImportParquet.plain(c.typ, c.laenge, inh, 0, inh.size, dictN)
                        }
                        val w = ImportParquet.werte(kod, c, inhalt, p, inhalt.size, voll, dict)
                        var k = 0
                        for (i in 0 until nv) {
                            rep[stelle + i] = reps[i]
                            def[stelle + i] = defs[i]
                            if (defs[i] == bl.maxDef) {
                                if (gebraucht == null || gebraucht[stelle + i]) wert[stelle + i] = w.getOrNull(k)
                                k++
                            }
                        }
                    }
                    stelle += nv
                }
                else -> {}
            }
        }
        return Stufen(rep, def, wert)
    }

    // ------------------------------------------------------------ Bereinigung wie hf_bauen.py

    // Ersatzzeichen U+FFFD zwischen zwei lateinischen Buchstaben wird zum Apostroph, sonst entfaellt es; zaehlt die Zeichen
    internal fun bereinigen(t: String): Pair<String, Int> {
        var n = 0
        val b = StringBuilder(t.length)
        for (i in t.indices) {
            val ch = t[i]
            if (ch != '�') { b.append(ch); continue }
            n++
            val vor = t.getOrNull(i - 1)
            val nach = t.getOrNull(i + 1)
            if (vor != null && nach != null && vor.isAscii() && nach.isAscii()) b.append('\'')
        }
        return b.toString().trim() to n
    }

    private fun Char.isAscii() = this in 'A'..'Z' || this in 'a'..'z'

    private class Absatz(val sprecher: String, val text: String, val rolle: String)

    private class Roh(val nummer: Int?, val sprecher: ByteArray?, val text: ByteArray?)

    private fun absaetze(roh: List<Roh>, defekt: IntArray): List<Absatz> {
        val aus = ArrayList<Absatz>()
        for (p in roh.sortedBy { it.nummer ?: Int.MAX_VALUE }) {
            var sp = (p.sprecher?.decodeToString() ?: "").trim()
            val (text, n) = bereinigen(p.text?.decodeToString() ?: "")
            defekt[0] += n
            if (text.isEmpty()) continue
            if (p.nummer == 1 && '(' in sp && ')' !in sp) continue
            var rolle = ""
            val komma = sp.indexOf(',')
            if (komma >= 0) {
                val a = sp.substring(0, komma)
                val b = sp.substring(komma + 1)
                if (a.trim().length in 1..40 && a.none { it.isDigit() } && b.trim().length in 1..90) { sp = a.trim(); rolle = b.trim() }
            }
            aus.add(Absatz(sp, text, rolle))
        }
        return aus
    }

    // ------------------------------------------------------------ Ausgabe

    private fun jsonText(s: String, b: StringBuilder) {
        b.append('"')
        for (ch in s) when {
            ch == '"' -> b.append("\\\"")
            ch == '\\' -> b.append("\\\\")
            ch == '\n' -> b.append("\\n")
            ch == '\r' -> b.append("\\r")
            ch == '\t' -> b.append("\\t")
            ch == '\b' -> b.append("\\b")
            ch == '\u000C' -> b.append("\\f")
            ch < ' ' -> b.append("\\u").append("%04x".format(ch.code))
            else -> b.append(ch)
        }
        b.append('"')
    }

    private fun gzip(b: ByteArray): ByteArray {
        val aus = ByteArrayOutputStream(b.size / 3 + 64)
        GZIPOutputStream(aus).use { it.write(b) }
        return aus.toByteArray()
    }

    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }

    // Eintrag eines Quartals als JSON, gleich hf_bauen.py: {"d":Tag,"j":Jahr,"q":Quartal,"p":[[Sprecher,Text,Rolle],...]}
    private fun eintrag(z: Zeile, ap: List<Absatz>): ByteArray {
        val b = StringBuilder(ap.sumOf { it.text.length + it.sprecher.length + it.rolle.length + 16 } + 64)
        b.append("{\"d\":"); jsonText(z.tag, b)
        b.append(",\"j\":").append(z.jahr?.toString() ?: "null")
        b.append(",\"q\":").append(z.quartal?.toString() ?: "null")
        b.append(",\"p\":[")
        for ((i, a) in ap.withIndex()) {
            if (i > 0) b.append(',')
            b.append('['); jsonText(a.sprecher, b); b.append(','); jsonText(a.text, b)
            if (a.rolle.isNotEmpty()) { b.append(','); jsonText(a.rolle, b) }
            b.append(']')
        }
        b.append("]}")
        return b.toString().encodeToByteArray()
    }

    private class Teil(val tag: String, val daten: ByteArray)

    // ------------------------------------------------------------ Lauf

    // Liest die Datei Gruppe fuer Gruppe und schreibt die Dateien nach ziel (leerer oder neuer Ordner). heute: letzter erlaubter Konferenztag.
    // erlaubt: die Werte der App (universum()); null waehlt hoechstens maxWerte Werte mit den neuesten Konferenzen. fortschritt(gelesen, gesamt)
    // in Bytes der Datei. Bricht ab, wenn die Coroutine abgebrochen wird; dann liegen halbfertige Dateien in ziel (der Aufrufer raeumt auf).
    suspend fun importieren(
        d: Datei, ziel: File, heute: String, erlaubt: Set<String>?, quartale: Int = QUARTALE, maxWerte: Int = 600,
        fortschritt: (gelesen: Long, gesamt: Long) -> Unit = { _, _ -> },
    ): Ergebnis {
        val gesamt = d.quelle.laenge
        fortschritt(0, gesamt)
        val kand = erlaubt?.flatMapTo(HashSet()) { kandidaten(it) }
        val zeilen = zeilenLesen(d, kand) { g, n -> fortschritt(gesamt * g / n / 20, gesamt) }
        coroutineContext.ensureActive()
        val nach = HashMap<String, MutableList<Zeile>>()
        for (z in zeilen) nach.getOrPut(z.symbol) { ArrayList() }.add(z)
        // Je Wert die juengsten Konferenztage (ein Eintrag je Tag, bei gleichem Tag der erste der Datei)
        fun juengste(l: List<Zeile>): List<Zeile> {
            val tage = HashSet<String>()
            val aus = ArrayList<Zeile>()
            for (r in l.filter { it.tag.isNotEmpty() && it.tag <= heute }.sortedByDescending { it.tag }) {
                if (!tage.add(r.tag)) continue
                aus.add(r)
                if (aus.size >= MAX_TAGE) break
            }
            return aus
        }
        val ziele = LinkedHashMap<String, List<Zeile>>()
        val fehlt = ArrayList<String>()
        if (erlaubt != null) {
            for (s in erlaubt.sorted()) {
                val l = kandidaten(s).firstNotNullOfOrNull { nach[it] }
                if (l == null) { fehlt.add(s); continue }
                val j = juengste(l)
                if (j.isNotEmpty()) ziele[s] = j
            }
        } else {
            val sortiert = nach.entries.map { it.key to juengste(it.value) }.filter { it.second.isNotEmpty() }.sortedWith(compareByDescending<Pair<String, List<Zeile>>> { it.second[0].tag }.thenBy { it.first })
            for ((s, j) in sortiert.take(maxWerte)) ziele[s] = j
        }
        // Zeile (Gruppe, Nummer) -> Wert; bei zwei Werten mit denselben Zeilen (BRK.B und BRK-B) gilt der letzte, wie in hf_bauen.py
        val gesucht = LinkedHashMap<Long, Pair<String, Zeile>>()
        for ((s, rs) in ziele) for (r in rs) gesucht[r.gruppe.toLong() * 10_000_000L + r.nr] = s to r
        val nachGruppe = HashMap<Int, MutableList<Pair<String, Zeile>>>()
        for ((_, e) in gesucht) nachGruppe.getOrPut(e.second.gruppe) { ArrayList() }.add(e)

        val teile = LinkedHashMap<String, MutableList<Teil>>()
        val defekt = IntArray(1)
        val gruppen = nachGruppe.keys.sorted()
        for (g in gruppen) {
            coroutineContext.ensureActive()
            val gewaehlt = nachGruppe[g]!!
            val n = d.gruppen[g].ii(3).toInt()
            val (bn, cmn) = block(d, g, d.nummer)
            val num = blattLesen(bn, d.nummer, cmn, null)
            if (num.rep.size != num.def.size) throw ParquetFehler("format", "stufen")
            // Zeilenanfaenge: Stellen mit Wiederholungsstufe 0
            val anfang = IntArray(n + 1)
            var zeile = 0
            for (i in num.rep.indices) if (num.rep[i] == 0) { if (zeile >= n) throw ParquetFehler("format", "zeilenzahl"); anfang[zeile++] = i }
            if (zeile != n) throw ParquetFehler("format", "zeilenzahl")
            anfang[n] = num.rep.size
            val gebraucht = BooleanArray(num.rep.size)
            for ((_, z) in gewaehlt) for (i in anfang[z.nr] until anfang[z.nr + 1]) gebraucht[i] = true
            val (bs, cms) = block(d, g, d.sprecher)
            val sp = blattLesen(bs, d.sprecher, cms, gebraucht)
            val (bt, cmt) = block(d, g, d.text)
            val tx = blattLesen(bt, d.text, cmt, gebraucht)
            val elementDef = if (d.nummer.spalte.optional) d.nummer.maxDef - 1 else d.nummer.maxDef
            for ((s, z) in gewaehlt) {
                val roh = ArrayList<Roh>()
                for (i in anfang[z.nr] until anfang[z.nr + 1]) {
                    if (num.def[i] < elementDef) continue
                    roh.add(Roh(num.wert[i] as? Int, sp.wert[i] as? ByteArray, tx.wert[i] as? ByteArray))
                }
                val ap = absaetze(roh, defekt)
                if (ap.isNotEmpty()) teile.getOrPut(s) { ArrayList() }.add(Teil(z.tag, gzip(eintrag(z, ap))))
            }
            val ende = if (g + 1 < d.gruppen.size) blockStart(meta(d, g + 1, d.symbol)) else gesamt
            fortschritt(maxOf(ende, gesamt / 20).coerceAtMost(gesamt), gesamt)
        }

        // Schreiben: je Wert die juengsten Quartale, neueste zuerst; der zweite Wert mit gleichem Dateinamen entfaellt
        ziel.mkdirs()
        var bytes = 0L
        var anzahlT = 0
        var stand = ""
        val benutzt = HashSet<String>()
        for (s in teile.keys.sorted()) {
            coroutineContext.ensureActive()
            val k = schluessel(s)
            if (k.isEmpty() || !benutzt.add(k)) continue
            val es = teile[s]!!.sortedByDescending { it.tag }.take(quartale)
            val roh = ByteArrayOutputStream()
            val kopf = StringBuilder("{\"s\":"); jsonText(s, kopf); kopf.append(",\"t\":[")
            roh.write(kopf.toString().encodeToByteArray())
            for ((i, e) in es.withIndex()) { if (i > 0) roh.write(','.code); roh.write(gunzip(e.daten)) }
            roh.write("]}".encodeToByteArray())
            val z = gzip(roh.toByteArray())
            File(ziel, "$k.json.gz").writeBytes(z)
            bytes += z.size
            anzahlT += es.size
            if (es[0].tag > stand) stand = es[0].tag
        }
        if (benutzt.isEmpty()) throw ParquetFehler("leer", "keine Transkripte")
        File(ziel, "stand.txt").writeText(stand)
        fortschritt(gesamt, gesamt)
        return Ergebnis(benutzt.size, anzahlT, stand, bytes, defekt[0], fehlt)
    }

    // Hoechstzahl der Konferenztage je Wert, die die Auswahl behaelt (hf_bauen.py: MAX)
    private const val MAX_TAGE = 4
}
