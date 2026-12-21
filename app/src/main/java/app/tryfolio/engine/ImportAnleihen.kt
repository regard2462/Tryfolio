package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlin.math.abs
import kotlin.math.pow

// Corporate bonds from a CSV (ISIN, coupon, maturity, price, rating). The yield to maturity
// is computed by the same present value formula as Anleihen.preis (government bonds of the app), inverted: the price (clean price in percent
// of par) together with accrued interest gives the full price that the yield produces with act/act in the current period.
// Coupon and price are in percent. Without a column Frequenz, USD, GBP, CAD, AUD and JPY pay semi-annually, every other currency annually.
object ImportAnleihen {
    const val FORMAT = "anleihen"

    class Anleihe(
        val isin: String, val name: String, val kupon: Double, val faelligkeit: Long, val kurs: Double,
        val rating: String, val waehrung: String, val frequenz: Int,
    )

    class Stand(
        // Yield to maturity in percent
        val rendite: Double,
        // Coupon divided by price in percent
        val laufend: Double,
        // accrued interest in percent of par
        val stueckzinsen: Double,
        val restTage: Int,
        // modified duration in years
        val duration: Double,
        val naechsterKupon: Long?,
        // Convexity in years squared (0.88)
        val konvexitaet: Double = 0.0,
    )

    private val HALBJAEHRLICH = setOf("USD", "GBP", "CAD", "AUD", "JPY")

    // ------------------------------------------------------------ Computation

    private fun daysInMonth(j: Int, m: Int): Int = when (m) {
        2 -> if (j % 4 == 0 && (j % 100 != 0 || j % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    // Day shifted by months, the day stays, at month end the last day of the month
    internal fun addMonthsToDay(tag: Long, monate: Int): Long {
        val (j, m, d) = KursDatei.dateFromDays(tag)
        val gesamt = j * 12 + (m - 1) + monate
        val j2 = Math.floorDiv(gesamt, 12)
        val m2 = Math.floorMod(gesamt, 12) + 1
        return KursDatei.daysSince1970(j2, m2, minOf(d, daysInMonth(j2, m2))) ?: tag
    }

    private class Plan(val naechster: Long, val vorher: Long, val offen: Int)

    // Coupon dates backwards from maturity; null if nothing is left to pay after the reference date
    private fun planOf(a: Anleihe, tag: Long): Plan? {
        if (a.faelligkeit <= tag) return null
        val schritt = 12 / a.frequenz.coerceIn(1, 12)
        var k = 0
        var termin = a.faelligkeit
        var davor = addMonthsToDay(a.faelligkeit, -schritt)
        // Number of dates after the reference date
        while (davor > tag && k < 2000) { k++; termin = davor; davor = addMonthsToDay(a.faelligkeit, -schritt * (k + 1)) }
        return Plan(termin, davor, k + 1)
    }

    // Full price (price plus accrued interest) and accrued interest in percent for a yield in percent. Formula as in Anleihen.preis.
    fun priceFor(a: Anleihe, tag: Long, rendite: Double): Pair<Double, Double>? {
        val p = planOf(a, tag) ?: return null
        val f = a.frequenz.coerceIn(1, 12)
        val periode = (p.naechster - p.vorher).toDouble()
        val w = if (periode > 0) (p.naechster - tag).toDouble() / periode else 1.0
        val c = a.kupon / f
        val yp = rendite / 100.0 / f
        var pv = 0.0
        for (j in 0 until p.offen) pv += c / (1.0 + yp).pow(w + j)
        pv += 100.0 / (1.0 + yp).pow(w + p.offen - 1)
        val auf = c * (1.0 - w)
        return (pv - auf) to auf
    }

    // Yield to maturity in percent from the price; null for an expired bond or an unsolvable price
    fun yieldOf(a: Anleihe, tag: Long): Double? {
        if (planOf(a, tag) == null || a.kurs <= 0.0) return null
        var lo = -0.5 * a.frequenz * 100.0
        var hi = 200.0
        val flo = (priceFor(a, tag, lo)?.first ?: return null) - a.kurs
        val fhi = (priceFor(a, tag, hi)?.first ?: return null) - a.kurs
        if (flo < 0 || fhi > 0) return null
        repeat(100) {
            val mid = (lo + hi) / 2
            val v = (priceFor(a, tag, mid)?.first ?: return null) - a.kurs
            if (v > 0) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    fun stateOf(a: Anleihe, tag: Long): Stand? {
        val y = yieldOf(a, tag) ?: return null
        val p = planOf(a, tag) ?: return null
        val (p0, auf) = priceFor(a, tag, y)!!
        val hoch = priceFor(a, tag, y + 0.01)!!.first
        // Modified duration: relative price change per 0.0001 yield (one basis point)
        val dur = if (p0 > 0) -((hoch - p0) / p0) / 0.0001 else 0.0
        val konvex = Anleihen.convexity({ r -> priceFor(a, tag, r)?.let { it.first + it.second } ?: 0.0 }, y)
        return Stand(y, if (a.kurs > 0) a.kupon / a.kurs * 100.0 else 0.0, auf, (a.faelligkeit - tag).toInt(), dur, p.naechster, konvex)
    }

    // ------------------------------------------------------------ Reading

    class Vorschau(val zuordnung: ImportKern.Zuordnung, val tabelle: ImportKern.Tabelle)

    fun previewOf(t: ImportKern.Tabelle, z: ImportKern.Zuordnung? = null): Vorschau? {
        val zu = z ?: ImportKern.assignSymbols(t, ImportKern.importSchema(FORMAT)) ?: return null
        return Vorschau(zu, t)
    }

    // heute: reference date in days since 1970; expired bonds are an error of the line
    fun readFrom(v: Vorschau, heute: Long): ImportKern.Ergebnis<List<Anleihe>> {
        val z = v.zuordnung
        val dk = ImportKern.usesDecimalComma(v.tabelle, z, listOf("kupon", "kurs"))
        val tagZuerst = KursDatei.detectDayFirst(ImportKern.dataRows(v.tabelle, z).mapNotNull { z.spalten["faelligkeit"]?.let { i -> it.felder.getOrNull(i) } })
        val fehler = ArrayList<ImportKern.Fehler>()
        val aus = LinkedHashMap<String, Anleihe>()
        val zeilen = ImportKern.dataRows(v.tabelle, z)
        for (r in zeilen) {
            if (r.felder.count { it.isNotBlank() } < 3) continue
            val isin = ImportKern.identifierOf(z.valueFor(r, "isin"), 12)
            if (!ImportKern.isValidIsin(isin)) { fehler += ImportKern.Fehler(r.nr, "isin", z.valueFor(r, "isin")); continue }
            val kupon = ImportKern.numberFrom(z.valueFor(r, "kupon"), dk)?.takeIf { it in 0.0..100.0 }
            if (kupon == null) { fehler += ImportKern.Fehler(r.nr, "zahl", z.valueFor(r, "kupon")); continue }
            val kurs = ImportKern.numberFrom(z.valueFor(r, "kurs"), dk)?.takeIf { it > 0.0 && it < 1000.0 }
            if (kurs == null) { fehler += ImportKern.Fehler(r.nr, "zahl", z.valueFor(r, "kurs")); continue }
            val tag = ImportKern.dayOf(z.valueFor(r, "faelligkeit"), tagZuerst)
            if (tag == null) { fehler += ImportKern.Fehler(r.nr, "datum", z.valueFor(r, "faelligkeit")); continue }
            if (tag <= heute) { fehler += ImportKern.Fehler(r.nr, "faellig", ImportKern.dayText(tag)); continue }
            val waehrung = z.valueFor(r, "waehrung").uppercase().take(3).ifBlank { "EUR" }
            val freq = z.valueFor(r, "frequenz").let { f ->
                f.toIntOrNull()?.takeIf { it in listOf(1, 2, 4, 12) } ?: when (f.lowercase()) {
                    "annual", "yearly", "jaehrlich", "jährlich", "a" -> 1
                    "semi", "semiannual", "semi-annual", "halbjaehrlich", "halbjährlich", "s" -> 2
                    "quarterly", "vierteljaehrlich", "vierteljährlich", "q" -> 4
                    "monthly", "monatlich", "m" -> 12
                    else -> if (waehrung in HALBJAEHRLICH) 2 else 1
                }
            }
            aus[isin] = Anleihe(isin, z.valueFor(r, "name").ifBlank { isin }, kupon, tag, kurs, z.valueFor(r, "rating"), waehrung, freq)
        }
        return ImportKern.Ergebnis(aus.values.toList(), fehler, zeilen.size)
    }

    // ------------------------------------------------------------ Storage form

    fun encodeText(l: List<Anleihe>): String = buildJsonArray {
        for (a in l) add(buildJsonArray {
            add(JsonPrimitive(a.isin)); add(JsonPrimitive(a.name)); add(JsonPrimitive(a.kupon)); add(JsonPrimitive(a.faelligkeit))
            add(JsonPrimitive(a.kurs)); add(JsonPrimitive(a.rating)); add(JsonPrimitive(a.waehrung)); add(JsonPrimitive(a.frequenz))
        })
    }.toString()

    fun decodeText(text: String): List<Anleihe> = runCatching {
        ImportKern.json.parseToJsonElement(text).jsonArray.map { e ->
            val a = e.jsonArray
            fun s(i: Int) = (a[i] as JsonPrimitive).content
            fun d(i: Int) = (a[i] as JsonPrimitive).doubleOrNull ?: 0.0
            Anleihe(s(0), s(1), d(2), d(3).toLong(), d(4), s(5), s(6), d(7).toInt())
        }
    }.getOrDefault(emptyList())

    // All stored bonds of all imports, per ISIN the most recently stored list
    fun allOf(): List<Anleihe> {
        val m = LinkedHashMap<String, Anleihe>()
        for (e in app.tryfolio.market.EigeneImporte.entriesOfKind(app.tryfolio.market.EigeneImporte.Art.ANLEIHEN)) {
            app.tryfolio.market.EigeneImporte.readFrom(e.art, e.id)?.let { decodeText(it) }?.forEach { m[it.isin] = it }
        }
        return m.values.toList()
    }

    fun findHits(isin: String): Anleihe? = allOf().firstOrNull { it.isin == isin }

    const val PRAEFIX = "EBOND:"

    // ------------------------------------------------------------ Session

    fun sessionOf(dateiname: String, daten: ByteArray, heute: () -> Long = { Math.floorDiv(System.currentTimeMillis(), 86_400_000L) }): ImportFormate.Sitzung? {
        val t = ImportKern.tableOf(daten)
        val schema = ImportKern.importSchema(FORMAT)
        val v0 = previewOf(t) ?: return null
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.ANLEIHEN
            var v = v0
            override fun columnOf(feld: String, spalte: Int?) { v = previewOf(t, v.zuordnung.mit(feld, spalte)) ?: v }
            override fun parameter(id: String, wert: String) {}
            override fun modelOf(): ImportFormate.Modell {
                val e = readFrom(v, heute())
                val l = e.daten
                val summe = ArrayList<String>()
                summe += ImportTexte.t("anl.anzahl", l.size.toString())
                val ys = l.mapNotNull { yieldOf(it, heute()) }
                if (ys.isNotEmpty()) summe += ImportTexte.t("anl.rendite", ImportTexte.numberFrom(ys.min(), 2), ImportTexte.numberFrom(ys.max(), 2))
                return ImportFormate.modelWithTable(
                    FORMAT, v.zuordnung, t, schema, emptyList(), summe, e.fehler, l.isNotEmpty() && v.zuordnung.hasEntry("isin"),
                    listOf("isin", "name", "kupon", "faelligkeit", "kurs", "rating").filter { v.zuordnung.hasEntry(it) },
                )
            }
            override fun persist(): Int {
                val l = readFrom(v, heute()).daten
                if (l.isEmpty()) return 0
                val id = "anleihen-" + ImportKern.norm(ImportFormate.fileNameFor(dateiname).substringBeforeLast('.')).take(40).ifBlank { "liste" }
                val name = ImportFormate.fileNameFor(dateiname).substringBeforeLast('.')
                val ok = app.tryfolio.market.EigeneImporte.persist(
                    app.tryfolio.market.EigeneImporte.Art.ANLEIHEN, id, name, "", l.size,
                    ImportKern.dayText(l.minOf { it.faelligkeit }) + " " + ImportTexte.t("anl.bis") + " " + ImportKern.dayText(l.maxOf { it.faelligkeit }), encodeText(l),
                )
                return if (ok) l.size else 0
            }
        }
    }
}
