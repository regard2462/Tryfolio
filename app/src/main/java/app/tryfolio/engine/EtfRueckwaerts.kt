package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Reverse search [0.77]: which ETFs of the catalog a stock is in, with its weight in the ETF. The basis is the
// largest positions per ETF, which the app fetches itself (market/EtfRueckwaertsAbruf), and one's own holdings from the import.
object EtfRueckwaerts {

    // An ETF with the weight of the stock in it (percent).
    class Treffer(val etf: String, val name: String, val gewicht: Double, val eigen: Boolean = false)

    // stand: day of the file (JJJJ-MM-TT), tiefe: number of positions per ETF that the source delivers.
    class Daten(val stand: String, val tiefe: Int, internal val nachAktie: Map<String, List<Treffer>>, internal val eigene: Set<String> = emptySet()) {
        val anzahlAktien: Int get() = nachAktie.size
    }

    // An ETF with its largest positions (ticker and weight in percent).
    class Bestand(val etf: String, val name: String, val positionen: List<Pair<String, Double>>)

    // Data from the holdings of the ETFs; null without a position. US classes with hyphen or dot are found via findHits().
    fun aus(etfs: List<Bestand>, stand: String): Daten? {
        val aktien = HashMap<String, MutableList<Treffer>>()
        var tiefe = 0
        for (b in etfs) {
            tiefe = maxOf(tiefe, b.positionen.size)
            for ((s, g) in b.positionen) if (g > 0 && s.isNotBlank()) aktien.getOrPut(s.uppercase()) { ArrayList() } += Treffer(b.etf, b.name, g)
        }
        if (aktien.isEmpty()) return null
        return Daten(stand, tiefe, aktien.mapValues { (_, l) -> l.sortedByDescending { it.gewicht } })
    }

    // Anything other than a valid bundle gives null.
    fun readFrom(text: String): Daten? = runCatching {
        val wurzel = Json.parseToJsonElement(text).jsonObject
        val stand = (wurzel["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val tiefe = (wurzel["tiefe"] as? JsonPrimitive)?.intOrNull ?: 0
        val etfs = (wurzel["etfs"] as? JsonArray)?.map { e ->
            val a = e as JsonArray
            (a[0] as JsonPrimitive).content to (a[1] as JsonPrimitive).content
        } ?: return null
        val aktien = wurzel["aktien"] as? JsonObject ?: return null
        val aus = HashMap<String, List<Treffer>>(aktien.size * 2)
        for ((k, v) in aktien) {
            val l = (v as JsonArray).mapNotNull { p ->
                val a = p as JsonArray
                val i = (a[0] as JsonPrimitive).intOrNull ?: return@mapNotNull null
                val g = (a[1] as JsonPrimitive).doubleOrNull ?: return@mapNotNull null
                val e = etfs.getOrNull(i) ?: return@mapNotNull null
                if (g > 0) Treffer(e.first, e.second, g) else null
            }.sortedByDescending { it.gewicht }
            if (l.isNotEmpty()) aus[k.uppercase()] = l
        }
        if (aus.isEmpty()) null else Daten(stand, tiefe, aus)
    }.getOrNull()

    // ETFs of the stock, the largest weight first; US classes such as BRK-B are with a hyphen at Yahoo, with a dot at other
    // sources. Own holdings (import, B36) are additionally under the ticker without exchange suffix ("SAP" for
    // "SAP.DE") and under the company's name without legal form; name empty: name from the catalog.
    fun findHits(d: Daten, symbol: String, name: String = ""): List<Treffer> {
        val s = symbol.uppercase()
        val erste = d.nachAktie[s] ?: d.nachAktie[s.replace('.', '-')] ?: d.nachAktie[s.replace('-', '.')] ?: emptyList()
        if (d.eigene.isEmpty()) return erste
        val mehr = ArrayList<Treffer>()
        if ('.' in s) d.nachAktie[EIGEN + s.substringBefore('.')]?.let { mehr += it }
        val n = name.ifBlank { app.tryfolio.market.Symbols.find(symbol)?.name.orEmpty() }
        if (n.isNotBlank()) d.nachAktie[NAME + nameKey(n)]?.let { mehr += it }
        if (mehr.isEmpty()) return erste
        // An ETF counts once, an own holding takes precedence
        val eigen = (mehr + erste.filter { it.etf in d.eigene }).associateBy { it.etf }
        return (erste.filter { it.etf !in eigen } + eigen.values).sortedByDescending { it.gewicht }
    }

    private const val EIGEN = "~"
    private const val NAME = "#"

    internal fun nameKey(name: String): String = ImportKern.norm(NportBestand.shortSecurityName(name))

    // Put own holdings from the import before the shipped file: an ETF with the same ticker replaces that of the file.
    fun joinTogether(basis: Daten?, eigene: List<ImportEtf.Bestand>): Daten? {
        if (eigene.isEmpty()) return basis
        val codes = eigene.map { it.etf }.toSet()
        val aus = HashMap<String, List<Treffer>>()
        basis?.nachAktie?.forEach { (k, l) -> l.filter { it.etf !in codes }.takeIf { it.isNotEmpty() }?.let { aus[k] = it } }
        val neu = HashMap<String, MutableList<Treffer>>()
        for (b in eigene) for (p in b.positionen) {
            if (p.gewicht <= 0) continue
            val t = Treffer(b.etf, b.name, p.gewicht, eigen = true)
            val keys = ArrayList<String>()
            if (p.ticker.isNotBlank()) { keys += p.ticker.uppercase(); keys += EIGEN + p.ticker.uppercase().substringBefore('.') }
            if (p.name.isNotBlank()) keys += NAME + nameKey(p.name)
            for (k in keys.distinct()) neu.getOrPut(k) { ArrayList() }.add(t)
        }
        for ((k, l) in neu) aus[k] = ((aus[k].orEmpty()) + l).sortedByDescending { it.gewicht }
        return Daten(basis?.stand ?: eigene.maxOfOrNull { it.stand }.orEmpty(), basis?.tiefe ?: 0, aus, codes)
    }

    @Volatile private var merk: Pair<Pair<Int, Int>, Daten?>? = null

    // Loaded positions with the own holdings in front, remembered until the next change
    fun currentOne(): Daten? {
        val st = app.tryfolio.market.EigeneImporte.stand.value to app.tryfolio.market.EtfRueckwaertsAbruf.version.value
        merk?.takeIf { it.first == st }?.let { return it.second }
        val basis = app.tryfolio.market.EtfRueckwaertsAbruf.daten()
        val eigene = app.tryfolio.market.EigeneImporte.entriesOfKind(app.tryfolio.market.EigeneImporte.Art.ETF).mapNotNull { e ->
            app.tryfolio.market.EigeneImporte.readFrom(e.art, e.id)?.let { ImportEtf.decodeText(it) }
        }
        return joinTogether(basis, eigene).also { merk = st to it }
    }
}
