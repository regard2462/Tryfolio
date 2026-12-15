package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Rueckwaertssuche [0.77]: in welchen ETFs des Katalogs eine Aktie steckt, mit ihrem Gewicht im ETF. Grundlage sind die
// groessten Positionen je ETF, die die App selbst abruft (market/EtfRueckwaertsAbruf) und die eigenen Bestaende aus dem Import.
object EtfRueckwaerts {

    // Ein ETF mit dem Gewicht der Aktie darin (Prozent).
    class Treffer(val etf: String, val name: String, val gewicht: Double, val eigen: Boolean = false)

    // stand: Tag der Datei (JJJJ-MM-TT), tiefe: Zahl der Positionen je ETF, die die Quelle liefert.
    class Daten(val stand: String, val tiefe: Int, internal val nachAktie: Map<String, List<Treffer>>, internal val eigene: Set<String> = emptySet()) {
        val anzahlAktien: Int get() = nachAktie.size
    }

    // Ein ETF mit seinen groessten Positionen (Kuerzel und Gewicht in Prozent).
    class Bestand(val etf: String, val name: String, val positionen: List<Pair<String, Double>>)

    // Daten aus den Bestaenden der ETFs; null ohne Position. US-Klassen mit Bindestrich oder Punkt finden sich ueber finden().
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

    // Etwas anderes als ein gueltiges Buendel liefert null.
    fun lesen(text: String): Daten? = runCatching {
        val wurzel = Json.parseToJsonElement(text).jsonObject
        val stand = (wurzel["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.tag(it) != null } ?: return null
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

    // ETFs der Aktie, das groesste Gewicht zuerst; US-Klassen wie BRK-B stehen bei Yahoo mit Bindestrich, bei anderen
    // Quellen mit Punkt. Eigene Bestaende (Import, B36) stehen zusaetzlich unter dem Kuerzel ohne Boersenendung ("SAP" fuer
    // "SAP.DE") und unter dem Namen der Firma ohne Rechtsform; name leer: Name aus dem Katalog.
    fun finden(d: Daten, symbol: String, name: String = ""): List<Treffer> {
        val s = symbol.uppercase()
        val erste = d.nachAktie[s] ?: d.nachAktie[s.replace('.', '-')] ?: d.nachAktie[s.replace('-', '.')] ?: emptyList()
        if (d.eigene.isEmpty()) return erste
        val mehr = ArrayList<Treffer>()
        if ('.' in s) d.nachAktie[EIGEN + s.substringBefore('.')]?.let { mehr += it }
        val n = name.ifBlank { app.tryfolio.market.Symbols.find(symbol)?.name.orEmpty() }
        if (n.isNotBlank()) d.nachAktie[NAME + nameSchluessel(n)]?.let { mehr += it }
        if (mehr.isEmpty()) return erste
        // Ein ETF zaehlt einmal, ein eigener Bestand geht vor
        val eigen = (mehr + erste.filter { it.etf in d.eigene }).associateBy { it.etf }
        return (erste.filter { it.etf !in eigen } + eigen.values).sortedByDescending { it.gewicht }
    }

    private const val EIGEN = "~"
    private const val NAME = "#"

    internal fun nameSchluessel(name: String): String = ImportKern.norm(NportBestand.kurzname(name))

    // Eigene Bestaende aus dem Import vor die mitgelieferte Datei stellen: ein ETF mit gleichem Kuerzel ersetzt den der Datei.
    fun zusammen(basis: Daten?, eigene: List<ImportEtf.Bestand>): Daten? {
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
            if (p.name.isNotBlank()) keys += NAME + nameSchluessel(p.name)
            for (k in keys.distinct()) neu.getOrPut(k) { ArrayList() }.add(t)
        }
        for ((k, l) in neu) aus[k] = ((aus[k].orEmpty()) + l).sortedByDescending { it.gewicht }
        return Daten(basis?.stand ?: eigene.maxOfOrNull { it.stand }.orEmpty(), basis?.tiefe ?: 0, aus, codes)
    }

    @Volatile private var merk: Pair<Pair<Int, Int>, Daten?>? = null

    // Geladene Positionen mit den eigenen Bestaenden davor, gemerkt bis zur naechsten Aenderung
    fun aktuell(): Daten? {
        val st = app.tryfolio.market.EigeneImporte.stand.value to app.tryfolio.market.EtfRueckwaertsAbruf.version.value
        merk?.takeIf { it.first == st }?.let { return it.second }
        val basis = app.tryfolio.market.EtfRueckwaertsAbruf.daten()
        val eigene = app.tryfolio.market.EigeneImporte.eintraegeDer(app.tryfolio.market.EigeneImporte.Art.ETF).mapNotNull { e ->
            app.tryfolio.market.EigeneImporte.lesen(e.art, e.id)?.let { ImportEtf.dekodieren(it) }
        }
        return zusammen(basis, eigene).also { merk = st to it }
    }
}
