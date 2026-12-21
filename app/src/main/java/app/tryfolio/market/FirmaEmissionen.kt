package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

// Direct greenhouse gas emissions per company from two bundled files: firmen/emissionen.json (Greenhouse Gas Reporting Program
// of the US environmental agency EPA, tools/daten/emissionen.py) and firmen/emissionen-eu.json (verified emissions of the EU Emissions Trading System
// from the Union Registry of the European Commission, tools/daten/emissionen_eu.py). Only installations subject to reporting are included, not a
// total footprint. Assignment via the ticker in the catalog (field y, set by the generator after the name of the operator or the
// parent company) or via the company name, only on an unambiguous match. Pure reading and computing, without network.
object FirmaEmissionen {

    const val DATEI = "firmen/emissionen.json"
    const val DATEI_EU = "firmen/emissionen-eu.json"

    // gebiet: "US" or "EU" (for EU installations the field staat holds the country); fruehere: tonnes of the years before the last, newest first
    class Standort(
        val name: String,
        val staat: String,
        val ort: String,
        val tonnen: Double,
        val anteil: Int,
        val gebiet: String = "US",
        val fruehere: List<Double> = emptyList(),
    )

    class Firma(val name: String, val tonnen: List<Double>, val anlagen: List<Int>, val standorte: List<Standort>)

    // firmen: key "y:KUERZEL" or company name written together
    class Datei(val stand: String, val jahr0: Int, val firmen: Map<String, Firma>, val gebiet: String = "US")

    class Teil(val datei: Datei, val firma: Firma)

    private fun JsonObject.text(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    private fun JsonObject.wholeNumber(k: String): Int = (this[k] as? JsonPrimitive)?.intOrNull ?: 0

    private fun addedCompanies(a: Firma, b: Firma) = Firma(
        a.name, a.tonnen.zip(b.tonnen) { x, y -> x + y }, a.anlagen.zip(b.anlagen) { x, y -> x + y },
        (a.standorte + b.standorte).sortedByDescending { maxOf(it.tonnen, it.fruehere.maxOrNull() ?: 0.0) }.take(6),
    )

    // Reads the file; null for broken JSON or without companies. Identical keys (ExxonMobil, Exxon Mobil) and identical tickers
    // are added up.
    fun readFrom(text: String): Datei? = runCatching {
        val o = Json.parseToJsonElement(text) as? JsonObject ?: return null
        if (o.wholeNumber("format") != 1) return null
        val jahre = o.wholeNumber("jahre").takeIf { it > 0 } ?: return null
        val gebiet = o.text("gebiet").ifEmpty { "US" }
        val aus = LinkedHashMap<String, Firma>()
        for (e in o["firmen"] as? JsonArray ?: return null) {
            val f = e as? JsonObject ?: continue
            val name = f.text("n")
            val kuerzel = (f["y"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf { c -> c.isNotEmpty() } }
            val schluessel = if (kuerzel.isEmpty()) listOf(FirmaName.keyOf(name)) else kuerzel.map { "y:$it" }
            val t = (f["e"] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull ?: 0.0 }
            if (t.size != jahre) continue
            val z = (f["z"] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.intOrNull ?: 0 }.let { if (it.size == jahre) it else List(jahre) { 0 } }
            val s = (f["s"] as? JsonArray).orEmpty().mapNotNull { x ->
                val a = x as? JsonArray ?: return@mapNotNull null
                fun str(i: Int) = (a.getOrNull(i) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
                fun num(i: Int) = (a.getOrNull(i) as? JsonPrimitive)?.doubleOrNull ?: 0.0
                if (gebiet == "US") Standort(str(0), str(1), str(2), num(3), num(4).toInt())
                else Standort(str(0), str(1), str(2), num(3), 100, gebiet, listOf(num(4), num(5)))
            }
            val neu = Firma(name, t, z, s)
            for (k in schluessel) {
                if (k.isEmpty()) continue
                val alt = aus[k]
                aus[k] = if (alt == null) neu else addedCompanies(alt, neu)
            }
        }
        if (aus.isEmpty()) null else Datei(o.text("stand"), o.wholeNumber("jahr0"), aus, gebiet)
    }.getOrNull()

    // Built-in or verified later-loaded files, read once per process.
    val aktuell: Datei? by lazy { runCatching { readFrom(Daten.text(DATEI)) }.getOrNull() }
    val europa: Datei? by lazy { runCatching { readFrom(Daten.text(DATEI_EU)) }.getOrNull() }

    // The company if the ticker is assigned in the catalog or one of its names matches exactly that of a parent company;
    // otherwise null.
    fun forItem(d: Datei?, namen: List<String>, symbol: String? = null): Firma? {
        d ?: return null
        if (symbol != null) d.firmen["y:$symbol"]?.let { return it }
        val treffer = FirmaName.keyOf(namen).mapNotNull { d.firmen[it] }.distinct()
        return treffer.singleOrNull()
    }

    // Matches in all files (USA, EU)
    fun partsOf(symbol: String, namen: List<String>, dateien: List<Datei?> = listOf(aktuell, europa)): List<Teil> =
        dateien.mapNotNull { d -> if (d == null) null else forItem(d, namen, symbol)?.let { f -> Teil(d, f) } }

    // Years of the series from the first one with emissions, at most the last ten
    class Stand(
        val jahr: Int,
        val tonnen: Double,
        // Change against the previous year in percent; null without a previous year
        val aenderung: Double?,
        val reihe: List<Pair<Int, Double>>,
        val anlagen: Int,
        val standorte: List<Standort>,
        // Areas with emissions in the year: "US", "EU"
        val gebiete: List<String> = listOf("US"),
    )

    // State of a single file; null if the company reported nothing in the last year.
    fun evaluate(d: Datei, f: Firma): Stand? = evaluate(listOf(Teil(d, f)))

    // State from all files of the company. The calculation uses the last year that all files have, so that the USA and the EU reach
    // equally far (the EPA data arrives with more delay than the EU data). Sites show the tonnes of that year, sites without
    // a figure for that year are dropped. Null if the company reported nothing in that year.
    fun evaluate(teile: List<Teil>): Stand? {
        if (teile.isEmpty()) return null
        val letzt = teile.minOf { it.datei.jahr0 + it.firma.tonnen.lastIndex }
        fun valueFor(t: Teil, jahr: Int) = t.firma.tonnen.getOrNull(jahr - t.datei.jahr0) ?: 0.0
        fun totalOf(jahr: Int) = teile.sumOf { valueFor(it, jahr) }
        val t = totalOf(letzt).takeIf { it > 0 } ?: return null
        // Previous year only if all files cover it (otherwise an area is missing in the sum)
        val vor = if (teile.all { letzt - 1 >= it.datei.jahr0 }) totalOf(letzt - 1).takeIf { it > 0 } else null
        val erstes = maxOf(
            teile.minOf { tl -> tl.datei.jahr0 + tl.firma.tonnen.indexOfFirst { it > 0 }.let { i -> if (i < 0) Int.MAX_VALUE / 2 else i } },
            teile.maxOf { it.datei.jahr0 },
            letzt - 9,
        )
        val reihe = (erstes..letzt).map { it to totalOf(it) }
        val standorte = teile.flatMap { tl ->
            val abstand = tl.datei.jahr0 + tl.firma.tonnen.lastIndex - letzt
            tl.firma.standorte.mapNotNull { s ->
                val ton = if (abstand == 0) s.tonnen else s.fruehere.getOrNull(abstand - 1)
                if (ton != null && ton > 0) Standort(s.name, s.staat, s.ort, ton, s.anteil, s.gebiet) else null
            }
        }.sortedByDescending { it.tonnen }.take(6)
        val anlagen = teile.sumOf { tl -> tl.firma.anlagen.getOrElse(letzt - tl.datei.jahr0) { 0 } }
        val gebiete = teile.filter { valueFor(it, letzt) > 0 }.map { it.datei.gebiet }.distinct().sortedBy { if (it == "US") 0 else 1 }
        return Stand(letzt, t, vor?.let { (t / it - 1) * 100 }, reihe, anlagen, standorte, gebiete)
    }
}
