package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Largest companies of a country (globe country sheet, 0.69). Listed companies: candidates from the catalogue and from
// assets/globus/firmen.json (Wikidata, CC0, with Yahoo symbols), the order follows from the market capitalisation from the price fetch.
// Unlisted companies: assets/globus/firmen-privat.json, checked by hand.
object LaenderFirmen {
    // symbol empty: Yahoo does not know the company, then boerse (name of the exchange) is set and there is neither a tap target nor market cap
    // wert, waehrung, jahr: market capitalisation from Wikidata (amount in local currency by ISO code, year of the figure); kennung: symbol at the
    // home exchange for its interface (Moscow Exchange)
    data class Kandidat(
        val symbol: String, val name: String, val branche: String, val staat: Boolean, val boerse: String = "",
        val wert: Double = 0.0, val waehrung: String = "", val jahr: Int = 0, val kennung: String = "",
    ) {
        // Key in the price list: the Yahoo symbol, otherwise the name with a hash sign
        val schluessel: String get() = symbol.ifBlank { "#$name" }
    }

    // geprueft: checked by hand (not listed); otherwise a suggestion from Wikidata (large company without an exchange listing in Wikidata)
    data class Privat(val name: String, val branche: String, val staat: Boolean, val geprueft: Boolean = true)

    // Market capitalisation in euros and daily change in percent of a candidate (null: Yahoo does not know the symbol or no value).
    // jahr: null = current, otherwise year of the figure (Wikidata)
    // kgv: price-earnings ratio from the price query, null without a figure
    data class Kurs(val boersenwert: Double, val aenderung: Double?, val jahr: Int? = null, val kgv: Double? = null)

    data class Zeile(val kandidat: Kandidat, val boersenwert: Double?, val aenderung: Double?, val jahr: Int? = null, val kgv: Double? = null)

    data class Anteil(val branche: String, val anteil: Double)

    const val ZEILEN = 10
    const val BRANCHEN = 5
    const val MIN_FIRMEN_BRANCHEN = 5

    private val json = Json { ignoreUnknownKeys = true }

    // firmen.json: {"stand":..,"l":{"IN":[["RELIANCE.NS","Reliance Industries","OEL_GAS",0], ...]}}
    fun companyBundle(text: String): Map<String, List<Kandidat>> = runCatching {
        json.parseToJsonElement(text).jsonObject["l"]!!.jsonObject.mapValues { (_, v) ->
            v.jsonArray.mapNotNull { e ->
                val a = e as? JsonArray ?: return@mapNotNull null
                val s = a.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val n = a.getOrNull(1)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val w = a.getOrNull(5) as? JsonArray
                Kandidat(
                    s, n, a.getOrNull(2)?.jsonPrimitive?.contentOrNull.orEmpty(), a.getOrNull(3)?.jsonPrimitive?.contentOrNull == "1",
                    a.getOrNull(4)?.jsonPrimitive?.contentOrNull.orEmpty(),
                    w?.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: 0.0, w?.getOrNull(1)?.jsonPrimitive?.contentOrNull.orEmpty(),
                    w?.getOrNull(2)?.jsonPrimitive?.intOrNull ?: 0, a.getOrNull(6)?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }
    }.getOrDefault(emptyMap())

    // State-owned companies among the listed ones: list of symbols in the field "s" of firmen.json (also applies to catalogue stocks).
    fun stateOwnedSymbols(text: String): Set<String> = runCatching {
        json.parseToJsonElement(text).jsonObject["s"]!!.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }.toSet()
    }.getOrDefault(emptySet())

    // firmen-privat.json: {"stand":..,"l":{"DE":[["Schwarz Gruppe","EINZELHANDEL",0,1], ...]}}, order = rank, last field 1 = checked, 0 = suggestion
    fun privateCompanies(text: String): Map<String, List<Privat>> = runCatching {
        json.parseToJsonElement(text).jsonObject["l"]!!.jsonObject.mapValues { (_, v) ->
            v.jsonArray.mapNotNull { e ->
                val a = e as? JsonArray ?: return@mapNotNull null
                val n = a.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                Privat(n, a.getOrNull(1)?.jsonPrimitive?.contentOrNull.orEmpty(), a.getOrNull(2)?.jsonPrimitive?.contentOrNull == "1", a.getOrNull(3)?.jsonPrimitive?.contentOrNull != "0")
            }
        }
    }.getOrDefault(emptyMap())

    // Candidates of a country: first the catalogue stocks (with catalogue industry), then the companies of the bundle that the catalogue does not know.
    fun candidatesFor(a2: String, buendel: List<Kandidat>, katalog: List<app.tryfolio.market.Catalog.Stock>, staat: Set<String> = emptySet()): List<Kandidat> {
        val aus = ArrayList<Kandidat>()
        val schon = HashSet<String>()
        for (k in katalog) if (k.c == a2 && schon.add(k.s)) aus += Kandidat(k.s, k.n, k.i, k.s in staat)
        for (b in buendel) if (schon.add(b.symbol.ifBlank { "#" + b.name })) aus += b.copy(staat = b.staat || b.symbol in staat)
        return aus
    }

    // [0.78] Listings of a country merged into companies (GleicheFirma.zusammenfuehren): home exchange and
    // depositary receipt, ordinary and preference share, short name and full name count once. isin: ISIN per symbol, as far as known.
    private fun companiesOf(a2: String, mit: List<Kandidat>, kurse: Map<String, Kurs>, isin: Map<String, String>): List<GleicheFirma.Firma> =
        GleicheFirma.mergeEntries(mit.map {
            GleicheFirma.Notierung(it.schluessel, it.name, a2, kurse.getValue(it.schluessel).boersenwert, null, it.kennung, isin[it.symbol].orEmpty())
        })

    // The largest companies by market capitalisation. Several listings of the same company count once: the primary listing remains
    // (home exchange, otherwise the larger one) with its market cap and daily change. Without any price the
    // order of the candidates (bundle) remains, then without values.
    fun rankingOf(a2: String, kandidaten: List<Kandidat>, kurse: Map<String, Kurs>, n: Int = ZEILEN, isin: Map<String, String> = emptyMap()): List<Zeile> {
        val mit = kandidaten.filter { (kurse[it.schluessel]?.boersenwert ?: 0.0) > 0.0 }
        if (mit.isEmpty()) return kandidaten.take(n).map { Zeile(it, null, null) }
        val sortiert = mit.sortedByDescending { kurse.getValue(it.schluessel).boersenwert }
        val mitWert = companiesOf(a2, sortiert, kurse, isin).sortedByDescending { it.boersenwert ?: 0.0 }.take(n).map { f ->
            val k = kurse.getValue(sortiert[f.haupt].schluessel)
            Zeile(sortiert[f.haupt], f.boersenwert ?: k.boersenwert, k.aenderung, k.jahr, k.kgv)
        }
        // Rest of the rows with companies without symbol and without value (order of the bundle)
        val ohne = kandidaten.filter { it.symbol.isBlank() && it.schluessel !in kurse }.take(n - mitWert.size).map { Zeile(it, null, null) }
        return mitWert + ohne
    }

    // Share of each industry in the market capitalisation of the listed companies of the country, the largest BRANCHEN. null if fewer than
    // MIN_FIRMEN_BRANCHEN companies have a market cap. Companies without an industry count towards the total but do not appear
    // as an industry of their own.
    fun sectorsOf(a2: String, kandidaten: List<Kandidat>, kurse: Map<String, Kurs>, isin: Map<String, String> = emptyMap()): List<Anteil>? {
        val mit = kandidaten.filter { (kurse[it.schluessel]?.boersenwert ?: 0.0) > 0.0 }
        val einzeln = companiesOf(a2, mit, kurse, isin).map { mit[it.haupt] }
        if (einzeln.size < MIN_FIRMEN_BRANCHEN) return null
        val summe = einzeln.sumOf { kurse.getValue(it.schluessel).boersenwert }
        if (summe <= 0.0) return null
        return einzeln.filter { it.branche.isNotBlank() }.groupBy { it.branche }
            .map { (b, l) -> Anteil(b, l.sumOf { kurse.getValue(it.schluessel).boersenwert } / summe) }
            .sortedByDescending { it.anteil }.take(BRANCHEN)
    }
}
