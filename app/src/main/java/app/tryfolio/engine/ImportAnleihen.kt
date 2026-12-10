package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlin.math.abs
import kotlin.math.pow

// Unternehmensanleihen aus einer CSV (ISIN, Kupon, Faelligkeit, Kurs, Rating). Die Rendite bis zur Faelligkeit
// rechnet dieselbe Barwertformel wie Anleihen.preis (Staatsanleihen der App), umgekehrt: Aus dem Kurs (sauberer Preis in Prozent
// vom Nennwert) wird mit Stueckzinsen der volle Preis, den die Rendite mit act/act in der laufenden Periode ergibt.
// Kupon und Kurs gelten in Prozent. Ohne Spalte Frequenz zahlt USD, GBP, CAD, AUD und JPY halbjaehrlich, jede andere Waehrung jaehrlich.
object ImportAnleihen {
    const val FORMAT = "anleihen"

    class Anleihe(
        val isin: String, val name: String, val kupon: Double, val faelligkeit: Long, val kurs: Double,
        val rating: String, val waehrung: String, val frequenz: Int,
    )

    class Stand(
        // Rendite bis Faelligkeit in Prozent
        val rendite: Double,
        // Kupon durch Kurs in Prozent
        val laufend: Double,
        // aufgelaufene Zinsen in Prozent vom Nennwert
        val stueckzinsen: Double,
        val restTage: Int,
        // modifizierte Duration in Jahren
        val duration: Double,
        val naechsterKupon: Long?,
        // Konvexitaet in Jahren im Quadrat (0.88)
        val konvexitaet: Double = 0.0,
    )

    private val HALBJAEHRLICH = setOf("USD", "GBP", "CAD", "AUD", "JPY")

    // ------------------------------------------------------------ Rechnung

    private fun tageImMonat(j: Int, m: Int): Int = when (m) {
        2 -> if (j % 4 == 0 && (j % 100 != 0 || j % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    // Tag um Monate verschoben, der Tag bleibt, am Monatsende der letzte Tag des Monats
    internal fun plusMonate(tag: Long, monate: Int): Long {
        val (j, m, d) = KursDatei.datumAusTagen(tag)
        val gesamt = j * 12 + (m - 1) + monate
        val j2 = Math.floorDiv(gesamt, 12)
        val m2 = Math.floorMod(gesamt, 12) + 1
        return KursDatei.tageSeit1970(j2, m2, minOf(d, tageImMonat(j2, m2))) ?: tag
    }

    private class Plan(val naechster: Long, val vorher: Long, val offen: Int)

    // Kupontermine rueckwaerts von der Faelligkeit; null, wenn nach dem Stichtag nichts mehr zu zahlen ist
    private fun plan(a: Anleihe, tag: Long): Plan? {
        if (a.faelligkeit <= tag) return null
        val schritt = 12 / a.frequenz.coerceIn(1, 12)
        var k = 0
        var termin = a.faelligkeit
        var davor = plusMonate(a.faelligkeit, -schritt)
        // Zahl der Termine nach dem Stichtag
        while (davor > tag && k < 2000) { k++; termin = davor; davor = plusMonate(a.faelligkeit, -schritt * (k + 1)) }
        return Plan(termin, davor, k + 1)
    }

    // Voller Preis (Kurs plus Stueckzinsen) und Stueckzinsen in Prozent bei einer Rendite in Prozent. Formel wie Anleihen.preis.
    fun preis(a: Anleihe, tag: Long, rendite: Double): Pair<Double, Double>? {
        val p = plan(a, tag) ?: return null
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

    // Rendite bis Faelligkeit in Prozent aus dem Kurs; null bei abgelaufener Anleihe oder unloesbarem Kurs
    fun rendite(a: Anleihe, tag: Long): Double? {
        if (plan(a, tag) == null || a.kurs <= 0.0) return null
        var lo = -0.5 * a.frequenz * 100.0
        var hi = 200.0
        val flo = (preis(a, tag, lo)?.first ?: return null) - a.kurs
        val fhi = (preis(a, tag, hi)?.first ?: return null) - a.kurs
        if (flo < 0 || fhi > 0) return null
        repeat(100) {
            val mid = (lo + hi) / 2
            val v = (preis(a, tag, mid)?.first ?: return null) - a.kurs
            if (v > 0) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    fun stand(a: Anleihe, tag: Long): Stand? {
        val y = rendite(a, tag) ?: return null
        val p = plan(a, tag) ?: return null
        val (p0, auf) = preis(a, tag, y)!!
        val hoch = preis(a, tag, y + 0.01)!!.first
        // Modifizierte Duration: relative Preisaenderung je 0,0001 Rendite (ein Basispunkt)
        val dur = if (p0 > 0) -((hoch - p0) / p0) / 0.0001 else 0.0
        val konvex = Anleihen.konvexitaet({ r -> preis(a, tag, r)?.let { it.first + it.second } ?: 0.0 }, y)
        return Stand(y, if (a.kurs > 0) a.kupon / a.kurs * 100.0 else 0.0, auf, (a.faelligkeit - tag).toInt(), dur, p.naechster, konvex)
    }

    // ------------------------------------------------------------ Lesen

    class Vorschau(val zuordnung: ImportKern.Zuordnung, val tabelle: ImportKern.Tabelle)

    fun vorschau(t: ImportKern.Tabelle, z: ImportKern.Zuordnung? = null): Vorschau? {
        val zu = z ?: ImportKern.zuordnen(t, ImportKern.schema(FORMAT)) ?: return null
        return Vorschau(zu, t)
    }

    // heute: Stichtag in Tagen seit 1970; abgelaufene Anleihen sind ein Fehler der Zeile
    fun lesen(v: Vorschau, heute: Long): ImportKern.Ergebnis<List<Anleihe>> {
        val z = v.zuordnung
        val dk = ImportKern.dezimalKomma(v.tabelle, z, listOf("kupon", "kurs"))
        val tagZuerst = KursDatei.tagZuerstErkennen(ImportKern.datenzeilen(v.tabelle, z).mapNotNull { z.spalten["faelligkeit"]?.let { i -> it.felder.getOrNull(i) } })
        val fehler = ArrayList<ImportKern.Fehler>()
        val aus = LinkedHashMap<String, Anleihe>()
        val zeilen = ImportKern.datenzeilen(v.tabelle, z)
        for (r in zeilen) {
            if (r.felder.count { it.isNotBlank() } < 3) continue
            val isin = ImportKern.kennung(z.wert(r, "isin"), 12)
            if (!ImportKern.isinGueltig(isin)) { fehler += ImportKern.Fehler(r.nr, "isin", z.wert(r, "isin")); continue }
            val kupon = ImportKern.zahl(z.wert(r, "kupon"), dk)?.takeIf { it in 0.0..100.0 }
            if (kupon == null) { fehler += ImportKern.Fehler(r.nr, "zahl", z.wert(r, "kupon")); continue }
            val kurs = ImportKern.zahl(z.wert(r, "kurs"), dk)?.takeIf { it > 0.0 && it < 1000.0 }
            if (kurs == null) { fehler += ImportKern.Fehler(r.nr, "zahl", z.wert(r, "kurs")); continue }
            val tag = ImportKern.tag(z.wert(r, "faelligkeit"), tagZuerst)
            if (tag == null) { fehler += ImportKern.Fehler(r.nr, "datum", z.wert(r, "faelligkeit")); continue }
            if (tag <= heute) { fehler += ImportKern.Fehler(r.nr, "faellig", ImportKern.tagText(tag)); continue }
            val waehrung = z.wert(r, "waehrung").uppercase().take(3).ifBlank { "EUR" }
            val freq = z.wert(r, "frequenz").let { f ->
                f.toIntOrNull()?.takeIf { it in listOf(1, 2, 4, 12) } ?: when (f.lowercase()) {
                    "annual", "yearly", "jaehrlich", "jährlich", "a" -> 1
                    "semi", "semiannual", "semi-annual", "halbjaehrlich", "halbjährlich", "s" -> 2
                    "quarterly", "vierteljaehrlich", "vierteljährlich", "q" -> 4
                    "monthly", "monatlich", "m" -> 12
                    else -> if (waehrung in HALBJAEHRLICH) 2 else 1
                }
            }
            aus[isin] = Anleihe(isin, z.wert(r, "name").ifBlank { isin }, kupon, tag, kurs, z.wert(r, "rating"), waehrung, freq)
        }
        return ImportKern.Ergebnis(aus.values.toList(), fehler, zeilen.size)
    }

    // ------------------------------------------------------------ Speicherform

    fun kodieren(l: List<Anleihe>): String = buildJsonArray {
        for (a in l) add(buildJsonArray {
            add(JsonPrimitive(a.isin)); add(JsonPrimitive(a.name)); add(JsonPrimitive(a.kupon)); add(JsonPrimitive(a.faelligkeit))
            add(JsonPrimitive(a.kurs)); add(JsonPrimitive(a.rating)); add(JsonPrimitive(a.waehrung)); add(JsonPrimitive(a.frequenz))
        })
    }.toString()

    fun dekodieren(text: String): List<Anleihe> = runCatching {
        ImportKern.json.parseToJsonElement(text).jsonArray.map { e ->
            val a = e.jsonArray
            fun s(i: Int) = (a[i] as JsonPrimitive).content
            fun d(i: Int) = (a[i] as JsonPrimitive).doubleOrNull ?: 0.0
            Anleihe(s(0), s(1), d(2), d(3).toLong(), d(4), s(5), s(6), d(7).toInt())
        }
    }.getOrDefault(emptyList())

    // Alle gespeicherten Anleihen aller Importe, je ISIN die zuletzt gespeicherte Liste
    fun alle(): List<Anleihe> {
        val m = LinkedHashMap<String, Anleihe>()
        for (e in app.tryfolio.market.EigeneImporte.eintraegeDer(app.tryfolio.market.EigeneImporte.Art.ANLEIHEN)) {
            app.tryfolio.market.EigeneImporte.lesen(e.art, e.id)?.let { dekodieren(it) }?.forEach { m[it.isin] = it }
        }
        return m.values.toList()
    }

    fun finden(isin: String): Anleihe? = alle().firstOrNull { it.isin == isin }

    const val PRAEFIX = "EBOND:"

    // ------------------------------------------------------------ Sitzung

    fun sitzung(dateiname: String, daten: ByteArray, heute: () -> Long = { Math.floorDiv(System.currentTimeMillis(), 86_400_000L) }): ImportFormate.Sitzung? {
        val t = ImportKern.tabelle(daten)
        val schema = ImportKern.schema(FORMAT)
        val v0 = vorschau(t) ?: return null
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.ANLEIHEN
            var v = v0
            override fun spalte(feld: String, spalte: Int?) { v = vorschau(t, v.zuordnung.mit(feld, spalte)) ?: v }
            override fun parameter(id: String, wert: String) {}
            override fun modell(): ImportFormate.Modell {
                val e = lesen(v, heute())
                val l = e.daten
                val summe = ArrayList<String>()
                summe += ImportTexte.t("anl.anzahl", l.size.toString())
                val ys = l.mapNotNull { rendite(it, heute()) }
                if (ys.isNotEmpty()) summe += ImportTexte.t("anl.rendite", ImportTexte.zahl(ys.min(), 2), ImportTexte.zahl(ys.max(), 2))
                return ImportFormate.modellMitTabelle(
                    FORMAT, v.zuordnung, t, schema, emptyList(), summe, e.fehler, l.isNotEmpty() && v.zuordnung.hat("isin"),
                    listOf("isin", "name", "kupon", "faelligkeit", "kurs", "rating").filter { v.zuordnung.hat(it) },
                )
            }
            override fun speichern(): Int {
                val l = lesen(v, heute()).daten
                if (l.isEmpty()) return 0
                val id = "anleihen-" + ImportKern.norm(ImportFormate.dateiname(dateiname).substringBeforeLast('.')).take(40).ifBlank { "liste" }
                val name = ImportFormate.dateiname(dateiname).substringBeforeLast('.')
                val ok = app.tryfolio.market.EigeneImporte.speichern(
                    app.tryfolio.market.EigeneImporte.Art.ANLEIHEN, id, name, "", l.size,
                    ImportKern.tagText(l.minOf { it.faelligkeit }) + " " + ImportTexte.t("anl.bis") + " " + ImportKern.tagText(l.maxOf { it.faelligkeit }), kodieren(l),
                )
                return if (ok) l.size else 0
            }
        }
    }
}
