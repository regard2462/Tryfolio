package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EigeneImporte

// Historical option chains from CSV or Parquet (Databento, Cboe DataShop, ORATS). Columns are assigned by the schema
// assets/import/schema-optionen.json. One contract is per line (Cboe, Databento with contract symbol) or call and put in one
// line (ORATS). The contract symbol per OCC ("AAPL  261218C00200000") yields underlying, expiry, type and strike. Per underlying
// an archive is created that new imports overwrite per day, expiry, strike and type. The security page shows it under options.
object ImportOptionen {
    const val FORMAT = "optionen"
    const val MAX_KONTRAKTE = 400_000
    private const val TAG_MS = 86_400_000L

    // tag and verfall in days since 1970, iv as a fraction (0.32 = 32 %), 0 or NaN means not stated
    class Kontrakt(
        val tag: Long, val verfall: Long, val strike: Double, val call: Boolean,
        val bid: Double, val ask: Double, val letzter: Double, val volumen: Long, val offen: Long, val iv: Double,
    ) {
        fun keyOf() = "$tag|$verfall|$strike|$call"
    }

    // Contracts per underlying, plus the price of the underlying per day where the file states it
    class Archiv(val symbol: String, val kontrakte: List<Kontrakt>, val kurse: Map<Long, Double>) {
        val tage: List<Long> by lazy { kontrakte.map { it.tag }.distinct().sortedDescending() }
        fun chainOf(tag: Long): List<Kontrakt> = kontrakte.filter { it.tag == tag }
    }

    class Gelesen(val archive: Map<String, Archiv>, val uebersprungen: Int)

    private val OCC = Regex("""^(?:O:)?([A-Za-z0-9.]{1,6})\s*(\d{6})([CPcp])(\d{8})$""")

    // ------------------------------------------------------------ Helpers

    // Days since 1970 from date, timestamp or epoch in s, ms, us, ns
    internal fun dayFromDate(roh: String): Long? {
        val s = roh.trim()
        if (s.isEmpty()) return null
        if (s.all { it.isDigit() }) {
            val n = s.toLongOrNull() ?: return null
            return when {
                s.length == 8 -> KursDatei.epochDaysFromText(s, false)
                s.length >= 18 -> Math.floorDiv(n, 86_400_000_000_000L)
                s.length >= 15 -> Math.floorDiv(n, 86_400_000_000L)
                s.length >= 12 -> Math.floorDiv(n, TAG_MS)
                s.length >= 9 -> Math.floorDiv(n, 86_400L)
                else -> null
            }
        }
        return ImportKern.dayOf(s, false)
    }

    private fun kindFrom(s: String): Boolean? = when (s.trim().lowercase()) {
        "c", "call", "calls", "1" -> true
        "p", "put", "puts", "0", "-1" -> false
        else -> null
    }

    private fun priceFor(roh: String, dk: Boolean): Double = ImportKern.numberFrom(roh, dk)?.takeIf { it.isFinite() && it >= 0 } ?: 0.0

    // Strike, expiry and type from an OCC symbol
    internal fun parseOcc(s: String): Triple<String, Long, Pair<Boolean, Double>>? {
        val m = OCC.find(s.trim()) ?: return null
        val d = m.groupValues[2]
        val tag = KursDatei.daysSince1970(2000 + d.substring(0, 2).toInt(), d.substring(2, 4).toInt(), d.substring(4, 6).toInt()) ?: return null
        return Triple(m.groupValues[1].uppercase(), tag, (m.groupValues[3].uppercase() == "C") to (m.groupValues[4].toLong() / 1000.0))
    }

    // ------------------------------------------------------------ Reading

    class Vorschau(val zuordnung: ImportKern.Zuordnung, val tabelle: ImportKern.Tabelle)

    fun previewOf(t: ImportKern.Tabelle, z: ImportKern.Zuordnung? = null): Vorschau? {
        val zu = z ?: ImportKern.assignSymbols(t, ImportKern.importSchema(FORMAT)) ?: return null
        val hat = zu.hasEntry("kontrakt") || (zu.hasEntry("strike") && zu.hasEntry("verfall"))
        return if (hat) Vorschau(zu, t) else null
    }

    // standard: underlying if the file does not name one
    fun readFrom(v: Vorschau, standard: String): ImportKern.Ergebnis<Gelesen> {
        val z = v.zuordnung
        val dk = ImportKern.usesDecimalComma(v.tabelle, z, listOf("strike", "bid", "ask", "last", "iv"))
        val fehler = ArrayList<ImportKern.Fehler>()
        val kontrakte = HashMap<String, LinkedHashMap<String, Kontrakt>>()
        val kurse = HashMap<String, HashMap<Long, Double>>()
        var zuViele = 0
        var n = 0
        val breit = z.hasEntry("cbid") || z.hasEntry("pbid") || z.hasEntry("cask") || z.hasEntry("pask")
        val zeilen = ImportKern.dataRows(v.tabelle, z)
        for (r in zeilen) {
            if (r.felder.count { it.isNotBlank() } < 3) continue
            val tag = dayFromDate(z.valueFor(r, "datum"))
            if (tag == null) { fehler += ImportKern.Fehler(r.nr, "datum", z.valueFor(r, "datum")); continue }
            var basis = ImportKern.identifierOf(z.valueFor(r, "underlying"), 12).substringBefore('.')
            var verfall = z.valueFor(r, "verfall").let { if (it.isBlank()) null else dayFromDate(it) }
            var strike = ImportKern.numberFrom(z.valueFor(r, "strike"), dk)
            var call = kindFrom(z.valueFor(r, "art"))
            z.valueFor(r, "kontrakt").takeIf { it.isNotBlank() }?.let { k ->
                parseOcc(k)?.let { (b, vf, ca) ->
                    if (basis.isEmpty()) basis = b.substringBefore('.')
                    if (verfall == null) verfall = vf
                    if (call == null && !breit) call = ca.first
                    if (strike == null) strike = ca.second
                }
            }
            if (basis.isEmpty()) basis = ImportKern.identifierOf(standard, 12).substringBefore('.')
            if (basis.isEmpty()) { fehler += ImportKern.Fehler(r.nr, "feld", "underlying"); continue }
            if (verfall == null) { fehler += ImportKern.Fehler(r.nr, "datum", z.valueFor(r, "verfall")); continue }
            if (strike == null || strike <= 0) { fehler += ImportKern.Fehler(r.nr, "zahl", z.valueFor(r, "strike")); continue }
            // Strike in thousandths (Databento, integer in 1e-9): convert back
            if (strike > 1e7) strike /= 1e9
            if (!breit && call == null) { fehler += ImportKern.Fehler(r.nr, "feld", "art"); continue }
            val karte = kontrakte.getOrPut(basis) { LinkedHashMap() }
            fun parseIv(roh: String): Double { val x = ImportKern.numberFrom(roh, dk) ?: 0.0; return if (x > 5.0) x / 100.0 else x }
            fun rescaled(x: Double) = if (x > 1e7) x / 1e9 else x
            if (z.hasEntry("spot")) ImportKern.numberFrom(z.valueFor(r, "spot"), dk)?.takeIf { it > 0 }?.let { kurse.getOrPut(basis) { HashMap() }[tag] = it }
            val seiten = if (breit) listOf(true, false) else listOf(call!!)
            for (c in seiten) {
                val k = if (breit) {
                    val p = if (c) "c" else "p"
                    Kontrakt(
                        tag, verfall, strike, c, rescaled(priceFor(z.valueFor(r, p + "bid"), dk)), rescaled(priceFor(z.valueFor(r, p + "ask"), dk)), 0.0,
                        priceFor(z.valueFor(r, p + "vol"), dk).toLong(), priceFor(z.valueFor(r, p + "oi"), dk).toLong(), parseIv(z.valueFor(r, p + "iv")),
                    )
                } else {
                    Kontrakt(
                        tag, verfall, strike, c, rescaled(priceFor(z.valueFor(r, "bid"), dk)), rescaled(priceFor(z.valueFor(r, "ask"), dk)), rescaled(priceFor(z.valueFor(r, "last"), dk)),
                        priceFor(z.valueFor(r, "volumen"), dk).toLong(), priceFor(z.valueFor(r, "offen"), dk).toLong(), parseIv(z.valueFor(r, "iv")),
                    )
                }
                if (n >= MAX_KONTRAKTE) { zuViele++; continue }
                karte[k.keyOf()] = k
                n++
            }
        }
        val archive = kontrakte.mapValues { (s, m) -> Archiv(s, m.values.toList(), kurse[s].orEmpty()) }
        return ImportKern.Ergebnis(Gelesen(archive, zuViele), fehler, zeilen.size)
    }

    // ------------------------------------------------------------ Storage form

    private fun z(d: Double): String = if (d == 0.0 || d.isNaN()) "" else d.toString()

    fun encodeText(a: Archiv): String {
        val b = StringBuilder("v1;").append(a.symbol).append('\n')
        for ((t, k) in a.kurse) b.append("s;").append(t).append(';').append(k).append('\n')
        for (k in a.kontrakte) b.append("k;").append(k.tag).append(';').append(k.verfall).append(';').append(k.strike).append(';').append(if (k.call) 'c' else 'p')
            .append(';').append(z(k.bid)).append(';').append(z(k.ask)).append(';').append(z(k.letzter)).append(';').append(k.volumen).append(';').append(k.offen).append(';').append(z(k.iv)).append('\n')
        return b.toString()
    }

    fun decodeText(text: String): Archiv? {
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

    // Archive of an underlying (also without exchange suffix); remembered until the next import or deletion
    fun optionArchive(symbol: String): Archiv? {
        val s = ImportKern.identifierOf(symbol).substringBefore('.')
        val st = EigeneImporte.stand.value
        merk?.takeIf { it.first == (st to s) }?.let { return it.second }
        val e = EigeneImporte.entriesOfKind(EigeneImporte.Art.OPTIONEN).firstOrNull { it.kennung == s }
        val a = e?.let { EigeneImporte.readFrom(it.art, it.id) }?.let { decodeText(it) }
        merk = (st to s) to a
        return a
    }

    fun hasEntry(symbol: String): Boolean {
        val s = ImportKern.identifierOf(symbol).substringBefore('.')
        return EigeneImporte.entriesOfKind(EigeneImporte.Art.OPTIONEN).any { it.kennung == s }
    }

    // Lay new contracts over an existing archive: per day, expiry, strike and type the new one applies
    internal fun joinTogether(alt: Archiv?, neu: Archiv): Archiv {
        if (alt == null) return neu
        val m = LinkedHashMap<String, Kontrakt>()
        for (k in alt.kontrakte) m[k.keyOf()] = k
        // Field by field: a new value replaces the old one only if it is there (an export without open interest deletes none)
        for (k in neu.kontrakte) {
            val o = m[k.keyOf()]
            m[k.keyOf()] = if (o == null) k else Kontrakt(
                k.tag, k.verfall, k.strike, k.call, if (k.bid > 0) k.bid else o.bid, if (k.ask > 0) k.ask else o.ask,
                if (k.letzter > 0) k.letzter else o.letzter, if (k.volumen > 0) k.volumen else o.volumen, if (k.offen > 0) k.offen else o.offen,
                if (k.iv > 0) k.iv else o.iv,
            )
        }
        return Archiv(neu.symbol, m.values.toList(), alt.kurse + neu.kurse)
    }

    fun saveArchive(a: Archiv): Boolean {
        val s = a.symbol
        val alt = optionArchive(s)
        val z = joinTogether(alt, a)
        val tage = z.kontrakte.map { it.tag }
        val zeitraum = if (tage.isEmpty()) "" else ImportKern.dayText(tage.min()) + " " + ImportTexte.t("anl.bis") + " " + ImportKern.dayText(tage.max())
        return EigeneImporte.persist(EigeneImporte.Art.OPTIONEN, id(s), s, s, z.kontrakte.size, zeitraum, encodeText(z))
    }

    // ------------------------------------------------------------ Analysis for the display

    // Ratio of open interest of puts to calls; null without open interest
    fun putCall(ks: List<Kontrakt>): Double? {
        val c = ks.filter { it.call }.sumOf { it.offen }
        val p = ks.filterNot { it.call }.sumOf { it.offen }
        return if (c > 0) p.toDouble() / c else null
    }

    // Mean of the implied volatility of call and put at the strike close to the price in the first expiry with data
    fun atTheMoneyIv(ks: List<Kontrakt>, kurs: Double): Double? {
        if (kurs <= 0) return null
        val mitIv = ks.filter { it.iv > 0 }
        val vf = mitIv.minOfOrNull { it.verfall } ?: return null
        val inVf = mitIv.filter { it.verfall == vf }
        val strike = inVf.minByOrNull { Math.abs(it.strike - kurs) }?.strike ?: return null
        val x = inVf.filter { it.strike == strike }
        return x.map { it.iv }.average()
    }

    // ------------------------------------------------------------ Session

    fun sessionOf(dateiname: String, daten: ByteArray): ImportFormate.Sitzung? {
        val t = try {
            if (ImportParquet.isParquet(daten)) {
                val p = ImportParquet.readFrom(daten)
                ImportKern.Tabelle(listOf(ImportKern.Zeile(1, p.kopf)) + p.zeilen.mapIndexed { i, r -> ImportKern.Zeile(i + 2, r) }, ',', p.zuViele)
            } else ImportKern.tableOf(daten)
        } catch (e: ParquetFehler) {
            ImportFormate.fehlerGrund = "pq." + e.art to e.detail
            return null
        }
        val schema = ImportKern.importSchema(FORMAT)
        val v0 = previewOf(t) ?: return null
        val vorgabe = ImportKern.tickerFromFileName(dateiname, ersatz = false)
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.OPTIONEN
            var v = v0
            var symbol = vorgabe
            override fun columnOf(feld: String, spalte: Int?) { v = previewOf(t, v.zuordnung.mit(feld, spalte)) ?: v }
            override fun parameter(id: String, wert: String) { symbol = ImportKern.identifierOf(wert, 12) }
            override fun modelOf(): ImportFormate.Modell {
                val e = readFrom(v, symbol)
                val g = e.daten
                val summe = ArrayList<String>()
                val gesamt = g.archive.values.sumOf { it.kontrakte.size }
                summe += ImportTexte.t("opt.kontrakte", gesamt.toString())
                val tage = g.archive.values.flatMap { a -> a.kontrakte.map { it.tag } }
                if (tage.isNotEmpty()) summe += ImportTexte.t("opt.tage", tage.distinct().size.toString(), ImportKern.dayText(tage.min()), ImportKern.dayText(tage.max()))
                if (g.archive.isNotEmpty()) summe += ImportTexte.t("opt.basiswerte", g.archive.keys.sorted().take(8).joinToString(", "))
                if (g.uebersprungen > 0) summe += ImportTexte.t("opt.zuViele", g.uebersprungen.toString())
                if (t.zuViele) summe += ImportTexte.t("opt.dateiZuLang")
                val felder = listOf("datum", "underlying", "kontrakt", "verfall", "strike", "art", "bid", "ask", "iv", "offen").filter { v.zuordnung.hasEntry(it) }
                return ImportFormate.modelWithTable(
                    FORMAT, v.zuordnung, t, schema,
                    listOf(ImportFormate.Param("symbol", symbol, false)),
                    summe, e.fehler, gesamt > 0, felder, ausblenden = setOf("cbid", "cask", "cvol", "coi", "civ", "pbid", "pask", "pvol", "poi", "piv"),
                )
            }
            override fun persist(): Int {
                val g = readFrom(v, symbol).daten
                var n = 0
                for (a in g.archive.values) if (a.kontrakte.isNotEmpty() && saveArchive(a)) n += a.kontrakte.size
                return n
            }
        }
    }
}
