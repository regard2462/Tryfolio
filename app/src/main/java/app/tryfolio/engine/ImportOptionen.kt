package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EigeneImporte

// Historische Optionsketten aus CSV oder Parquet (Databento, Cboe DataShop, ORATS). Spalten ordnet das Schema
// assets/import/schema-optionen.json zu. Ein Kontrakt steht je Zeile (Cboe, Databento mit Kontraktsymbol) oder Call und Put in einer
// Zeile (ORATS). Das Kontraktsymbol nach OCC ("AAPL  261218C00200000") liefert Basiswert, Verfall, Art und Basispreis. Je Basiswert
// entsteht ein Archiv, das neue Importe je Tag, Verfall, Basispreis und Art ueberschreiben. Die Wertpapierseite zeigt es unter Optionen.
object ImportOptionen {
    const val FORMAT = "optionen"
    const val MAX_KONTRAKTE = 400_000
    private const val TAG_MS = 86_400_000L

    // tag und verfall in Tagen seit 1970, iv als Anteil (0,32 = 32 %), 0 oder NaN heisst keine Angabe
    class Kontrakt(
        val tag: Long, val verfall: Long, val strike: Double, val call: Boolean,
        val bid: Double, val ask: Double, val letzter: Double, val volumen: Long, val offen: Long, val iv: Double,
    ) {
        fun schluessel() = "$tag|$verfall|$strike|$call"
    }

    // Kontrakte je Basiswert, dazu der Kurs des Basiswerts je Tag, wo die Datei ihn nennt
    class Archiv(val symbol: String, val kontrakte: List<Kontrakt>, val kurse: Map<Long, Double>) {
        val tage: List<Long> by lazy { kontrakte.map { it.tag }.distinct().sortedDescending() }
        fun kette(tag: Long): List<Kontrakt> = kontrakte.filter { it.tag == tag }
    }

    class Gelesen(val archive: Map<String, Archiv>, val uebersprungen: Int)

    private val OCC = Regex("""^(?:O:)?([A-Za-z0-9.]{1,6})\s*(\d{6})([CPcp])(\d{8})$""")

    // ------------------------------------------------------------ Hilfen

    // Tage seit 1970 aus Datum, Zeitstempel oder Epoche in s, ms, us, ns
    internal fun datumTag(roh: String): Long? {
        val s = roh.trim()
        if (s.isEmpty()) return null
        if (s.all { it.isDigit() }) {
            val n = s.toLongOrNull() ?: return null
            return when {
                s.length == 8 -> KursDatei.datumTage(s, false)
                s.length >= 18 -> Math.floorDiv(n, 86_400_000_000_000L)
                s.length >= 15 -> Math.floorDiv(n, 86_400_000_000L)
                s.length >= 12 -> Math.floorDiv(n, TAG_MS)
                s.length >= 9 -> Math.floorDiv(n, 86_400L)
                else -> null
            }
        }
        return ImportKern.tag(s, false)
    }

    private fun artAus(s: String): Boolean? = when (s.trim().lowercase()) {
        "c", "call", "calls", "1" -> true
        "p", "put", "puts", "0", "-1" -> false
        else -> null
    }

    private fun preis(roh: String, dk: Boolean): Double = ImportKern.zahl(roh, dk)?.takeIf { it.isFinite() && it >= 0 } ?: 0.0

    // Basispreis, Verfall und Art aus einem OCC-Symbol
    internal fun occ(s: String): Triple<String, Long, Pair<Boolean, Double>>? {
        val m = OCC.find(s.trim()) ?: return null
        val d = m.groupValues[2]
        val tag = KursDatei.tageSeit1970(2000 + d.substring(0, 2).toInt(), d.substring(2, 4).toInt(), d.substring(4, 6).toInt()) ?: return null
        return Triple(m.groupValues[1].uppercase(), tag, (m.groupValues[3].uppercase() == "C") to (m.groupValues[4].toLong() / 1000.0))
    }

    // ------------------------------------------------------------ Lesen

    class Vorschau(val zuordnung: ImportKern.Zuordnung, val tabelle: ImportKern.Tabelle)

    fun vorschau(t: ImportKern.Tabelle, z: ImportKern.Zuordnung? = null): Vorschau? {
        val zu = z ?: ImportKern.zuordnen(t, ImportKern.schema(FORMAT)) ?: return null
        val hat = zu.hat("kontrakt") || (zu.hat("strike") && zu.hat("verfall"))
        return if (hat) Vorschau(zu, t) else null
    }

    // standard: Basiswert, wenn die Datei keinen nennt
    fun lesen(v: Vorschau, standard: String): ImportKern.Ergebnis<Gelesen> {
        val z = v.zuordnung
        val dk = ImportKern.dezimalKomma(v.tabelle, z, listOf("strike", "bid", "ask", "last", "iv"))
        val fehler = ArrayList<ImportKern.Fehler>()
        val kontrakte = HashMap<String, LinkedHashMap<String, Kontrakt>>()
        val kurse = HashMap<String, HashMap<Long, Double>>()
        var zuViele = 0
        var n = 0
        val breit = z.hat("cbid") || z.hat("pbid") || z.hat("cask") || z.hat("pask")
        val zeilen = ImportKern.datenzeilen(v.tabelle, z)
        for (r in zeilen) {
            if (r.felder.count { it.isNotBlank() } < 3) continue
            val tag = datumTag(z.wert(r, "datum"))
            if (tag == null) { fehler += ImportKern.Fehler(r.nr, "datum", z.wert(r, "datum")); continue }
            var basis = ImportKern.kennung(z.wert(r, "underlying"), 12).substringBefore('.')
            var verfall = z.wert(r, "verfall").let { if (it.isBlank()) null else datumTag(it) }
            var strike = ImportKern.zahl(z.wert(r, "strike"), dk)
            var call = artAus(z.wert(r, "art"))
            z.wert(r, "kontrakt").takeIf { it.isNotBlank() }?.let { k ->
                occ(k)?.let { (b, vf, ca) ->
                    if (basis.isEmpty()) basis = b.substringBefore('.')
                    if (verfall == null) verfall = vf
                    if (call == null && !breit) call = ca.first
                    if (strike == null) strike = ca.second
                }
            }
            if (basis.isEmpty()) basis = ImportKern.kennung(standard, 12).substringBefore('.')
            if (basis.isEmpty()) { fehler += ImportKern.Fehler(r.nr, "feld", "underlying"); continue }
            if (verfall == null) { fehler += ImportKern.Fehler(r.nr, "datum", z.wert(r, "verfall")); continue }
            if (strike == null || strike <= 0) { fehler += ImportKern.Fehler(r.nr, "zahl", z.wert(r, "strike")); continue }
            // Basispreis in Tausendsteln (Databento, ganze Zahl in 1e-9): zurueckrechnen
            if (strike > 1e7) strike /= 1e9
            if (!breit && call == null) { fehler += ImportKern.Fehler(r.nr, "feld", "art"); continue }
            val karte = kontrakte.getOrPut(basis) { LinkedHashMap() }
            fun ivWert(roh: String): Double { val x = ImportKern.zahl(roh, dk) ?: 0.0; return if (x > 5.0) x / 100.0 else x }
            fun skaliert(x: Double) = if (x > 1e7) x / 1e9 else x
            if (z.hat("spot")) ImportKern.zahl(z.wert(r, "spot"), dk)?.takeIf { it > 0 }?.let { kurse.getOrPut(basis) { HashMap() }[tag] = it }
            val seiten = if (breit) listOf(true, false) else listOf(call!!)
            for (c in seiten) {
                val k = if (breit) {
                    val p = if (c) "c" else "p"
                    Kontrakt(
                        tag, verfall, strike, c, skaliert(preis(z.wert(r, p + "bid"), dk)), skaliert(preis(z.wert(r, p + "ask"), dk)), 0.0,
                        preis(z.wert(r, p + "vol"), dk).toLong(), preis(z.wert(r, p + "oi"), dk).toLong(), ivWert(z.wert(r, p + "iv")),
                    )
                } else {
                    Kontrakt(
                        tag, verfall, strike, c, skaliert(preis(z.wert(r, "bid"), dk)), skaliert(preis(z.wert(r, "ask"), dk)), skaliert(preis(z.wert(r, "last"), dk)),
                        preis(z.wert(r, "volumen"), dk).toLong(), preis(z.wert(r, "offen"), dk).toLong(), ivWert(z.wert(r, "iv")),
                    )
                }
                if (n >= MAX_KONTRAKTE) { zuViele++; continue }
                karte[k.schluessel()] = k
                n++
            }
        }
        val archive = kontrakte.mapValues { (s, m) -> Archiv(s, m.values.toList(), kurse[s].orEmpty()) }
        return ImportKern.Ergebnis(Gelesen(archive, zuViele), fehler, zeilen.size)
    }

    // ------------------------------------------------------------ Speicherform

    private fun z(d: Double): String = if (d == 0.0 || d.isNaN()) "" else d.toString()

    fun kodieren(a: Archiv): String {
        val b = StringBuilder("v1;").append(a.symbol).append('\n')
        for ((t, k) in a.kurse) b.append("s;").append(t).append(';').append(k).append('\n')
        for (k in a.kontrakte) b.append("k;").append(k.tag).append(';').append(k.verfall).append(';').append(k.strike).append(';').append(if (k.call) 'c' else 'p')
            .append(';').append(z(k.bid)).append(';').append(z(k.ask)).append(';').append(z(k.letzter)).append(';').append(k.volumen).append(';').append(k.offen).append(';').append(z(k.iv)).append('\n')
        return b.toString()
    }

    fun dekodieren(text: String): Archiv? {
        val zl = text.split('\n')
        val kopf = zl.firstOrNull()?.split(';') ?: return null
        if (kopf.size < 2 || kopf[0] != "v1") return null
        val ks = ArrayList<Kontrakt>(zl.size)
        val kurse = HashMap<Long, Double>()
        for (i in 1 until zl.size) {
            val p = zl[i].split(';')
            if (p.size < 3) continue
            if (p[0] == "s") { kurse[p[1].toLongOrNull() ?: continue] = p[2].toDoubleOrNull() ?: continue }
            else if (p[0] == "k" && p.size >= 11) {
                ks += Kontrakt(
                    p[1].toLongOrNull() ?: continue, p[2].toLongOrNull() ?: continue, p[3].toDoubleOrNull() ?: continue, p[4] == "c",
                    p[5].toDoubleOrNull() ?: 0.0, p[6].toDoubleOrNull() ?: 0.0, p[7].toDoubleOrNull() ?: 0.0, p[8].toLongOrNull() ?: 0, p[9].toLongOrNull() ?: 0, p[10].toDoubleOrNull() ?: 0.0,
                )
            }
        }
        return Archiv(kopf[1], ks, kurse)
    }

    fun id(symbol: String) = "opt-$symbol"

    @Volatile private var merk: Pair<Pair<Int, String>, Archiv?>? = null

    // Archiv eines Basiswerts (auch ohne Boersenendung); gemerkt bis zum naechsten Import oder Loeschen
    fun archiv(symbol: String): Archiv? {
        val s = ImportKern.kennung(symbol).substringBefore('.')
        val st = EigeneImporte.stand.value
        merk?.takeIf { it.first == (st to s) }?.let { return it.second }
        val e = EigeneImporte.eintraegeDer(EigeneImporte.Art.OPTIONEN).firstOrNull { it.kennung == s }
        val a = e?.let { EigeneImporte.lesen(it.art, it.id) }?.let { dekodieren(it) }
        merk = (st to s) to a
        return a
    }

    fun hat(symbol: String): Boolean {
        val s = ImportKern.kennung(symbol).substringBefore('.')
        return EigeneImporte.eintraegeDer(EigeneImporte.Art.OPTIONEN).any { it.kennung == s }
    }

    // Neue Kontrakte ueber ein vorhandenes Archiv legen: je Tag, Verfall, Basispreis und Art gilt der neue
    internal fun zusammen(alt: Archiv?, neu: Archiv): Archiv {
        if (alt == null) return neu
        val m = LinkedHashMap<String, Kontrakt>()
        for (k in alt.kontrakte) m[k.schluessel()] = k
        // Feldweise: ein neuer Wert ersetzt den alten nur, wenn er da ist (ein Export ohne offene Kontrakte loescht keine)
        for (k in neu.kontrakte) {
            val o = m[k.schluessel()]
            m[k.schluessel()] = if (o == null) k else Kontrakt(
                k.tag, k.verfall, k.strike, k.call, if (k.bid > 0) k.bid else o.bid, if (k.ask > 0) k.ask else o.ask,
                if (k.letzter > 0) k.letzter else o.letzter, if (k.volumen > 0) k.volumen else o.volumen, if (k.offen > 0) k.offen else o.offen,
                if (k.iv > 0) k.iv else o.iv,
            )
        }
        return Archiv(neu.symbol, m.values.toList(), alt.kurse + neu.kurse)
    }

    fun speicherArchiv(a: Archiv): Boolean {
        val s = a.symbol
        val alt = archiv(s)
        val z = zusammen(alt, a)
        val tage = z.kontrakte.map { it.tag }
        val zeitraum = if (tage.isEmpty()) "" else ImportKern.tagText(tage.min()) + " " + ImportTexte.t("anl.bis") + " " + ImportKern.tagText(tage.max())
        return EigeneImporte.speichern(EigeneImporte.Art.OPTIONEN, id(s), s, s, z.kontrakte.size, zeitraum, kodieren(z))
    }

    // ------------------------------------------------------------ Auswertung fuer die Anzeige

    // Verhaeltnis der offenen Kontrakte von Puts zu Calls; null ohne offene Kontrakte
    fun putCall(ks: List<Kontrakt>): Double? {
        val c = ks.filter { it.call }.sumOf { it.offen }
        val p = ks.filterNot { it.call }.sumOf { it.offen }
        return if (c > 0) p.toDouble() / c else null
    }

    // Mittelwert der impliziten Volatilitaet von Call und Put beim Basispreis nahe am Kurs im ersten Verfall mit Angaben
    fun ivNahAmGeld(ks: List<Kontrakt>, kurs: Double): Double? {
        if (kurs <= 0) return null
        val mitIv = ks.filter { it.iv > 0 }
        val vf = mitIv.minOfOrNull { it.verfall } ?: return null
        val inVf = mitIv.filter { it.verfall == vf }
        val strike = inVf.minByOrNull { Math.abs(it.strike - kurs) }?.strike ?: return null
        val x = inVf.filter { it.strike == strike }
        return x.map { it.iv }.average()
    }

    // ------------------------------------------------------------ Sitzung

    fun sitzung(dateiname: String, daten: ByteArray): ImportFormate.Sitzung? {
        val t = try {
            if (ImportParquet.istParquet(daten)) {
                val p = ImportParquet.lesen(daten)
                ImportKern.Tabelle(listOf(ImportKern.Zeile(1, p.kopf)) + p.zeilen.mapIndexed { i, r -> ImportKern.Zeile(i + 2, r) }, ',', p.zuViele)
            } else ImportKern.tabelle(daten)
        } catch (e: ParquetFehler) {
            ImportFormate.fehlerGrund = "pq." + e.art to e.detail
            return null
        }
        val schema = ImportKern.schema(FORMAT)
        val v0 = vorschau(t) ?: return null
        val vorgabe = ImportKern.kuerzelAusName(dateiname, ersatz = false)
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.OPTIONEN
            var v = v0
            var symbol = vorgabe
            override fun spalte(feld: String, spalte: Int?) { v = vorschau(t, v.zuordnung.mit(feld, spalte)) ?: v }
            override fun parameter(id: String, wert: String) { symbol = ImportKern.kennung(wert, 12) }
            override fun modell(): ImportFormate.Modell {
                val e = lesen(v, symbol)
                val g = e.daten
                val summe = ArrayList<String>()
                val gesamt = g.archive.values.sumOf { it.kontrakte.size }
                summe += ImportTexte.t("opt.kontrakte", gesamt.toString())
                val tage = g.archive.values.flatMap { a -> a.kontrakte.map { it.tag } }
                if (tage.isNotEmpty()) summe += ImportTexte.t("opt.tage", tage.distinct().size.toString(), ImportKern.tagText(tage.min()), ImportKern.tagText(tage.max()))
                if (g.archive.isNotEmpty()) summe += ImportTexte.t("opt.basiswerte", g.archive.keys.sorted().take(8).joinToString(", "))
                if (g.uebersprungen > 0) summe += ImportTexte.t("opt.zuViele", g.uebersprungen.toString())
                if (t.zuViele) summe += ImportTexte.t("opt.dateiZuLang")
                val felder = listOf("datum", "underlying", "kontrakt", "verfall", "strike", "art", "bid", "ask", "iv", "offen").filter { v.zuordnung.hat(it) }
                return ImportFormate.modellMitTabelle(
                    FORMAT, v.zuordnung, t, schema,
                    listOf(ImportFormate.Param("symbol", symbol, false)),
                    summe, e.fehler, gesamt > 0, felder, ausblenden = setOf("cbid", "cask", "cvol", "coi", "civ", "pbid", "pask", "pvol", "poi", "piv"),
                )
            }
            override fun speichern(): Int {
                val g = lesen(v, symbol).daten
                var n = 0
                for (a in g.archive.values) if (a.kontrakte.isNotEmpty() && speicherArchiv(a)) n += a.kontrakte.size
                return n
            }
        }
    }
}
