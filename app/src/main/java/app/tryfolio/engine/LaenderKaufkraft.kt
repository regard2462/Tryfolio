package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Currency and purchasing power [0.78]: price level and purchasing power parity per country from the IMF series the app loads anyway
// (GDP per head in dollars and adjusted for purchasing power). The ratio of the two is the price level against the USA: whoever produces
// 30,000 dollars per head and can thus buy as much as 60,000 dollars in the USA lives at half the prices.
object Preisniveau {
    const val USA = "USA"
    const val DEUTSCHLAND = "DEU"

    // Price level against the USA (1 = as in the USA); null without both values or if substitute values come from different years
    fun priceLevelVsUsa(d: Imf.Datensatz, a3: String, jahr: Int): Double? {
        val n = Imf.valueFor(d, Imf.BIP_KOPF, a3, jahr) ?: return null
        val k = Imf.valueFor(d, Imf.BIP_KOPF_KKP, a3, jahr) ?: return null
        if (Imf.originOf(d, Imf.BIP_KOPF, a3, jahr)?.jahr != Imf.originOf(d, Imf.BIP_KOPF_KKP, a3, jahr)?.jahr) return null
        return if (n > 0 && k > 0 && n.isFinite() && k.isFinite()) n / k else null
    }

    // Price level of the country in percent of the level in the base country (100 = equally expensive)
    fun priceLevel(d: Imf.Datensatz, land: String, basis: String, jahr: Int): Double? {
        val l = priceLevelVsUsa(d, land, jahr) ?: return null
        val b = priceLevelVsUsa(d, basis, jahr) ?: return null
        return l / b * 100.0
    }

    // Deviation of the exchange rate from purchasing power parity in percent: negative = currency buys more in the country than its rate says
    fun valuationOf(niveauProzent: Double): Double = niveauProzent - 100.0

    // History of the price level against the base country, only years with IMF values for both countries
    fun historyOf(d: Imf.Datensatz, land: String, basis: String, von: Int, bis: Int): List<Pair<Int, Double>> =
        (von..bis).mapNotNull { j ->
            fun n(a3: String): Double? {
                val x = d.werte[Imf.BIP_KOPF]?.get(a3)?.get(j) ?: return null
                val y = d.werte[Imf.BIP_KOPF_KKP]?.get(a3)?.get(j) ?: return null
                return if (x > 0 && y > 0) x / y else null
            }
            val l = n(land) ?: return@mapNotNull null
            val b = n(basis) ?: return@mapNotNull null
            j to l / b * 100.0
        }

    // What costs `betrag` in the base country costs this much in the country
    fun costThere(betrag: Double, niveauProzent: Double): Double = betrag * niveauProzent / 100.0

    // `betrag` from the base country goes as far in the country as this amount does at home
    fun equivalentAmount(betrag: Double, niveauProzent: Double): Double = betrag * 100.0 / niveauProzent

    // GDP per head in dollars: at the exchange rate and in prices of the base country (what the economic output per head would buy at home)
    class Einkommen(val nominal: Double, val kaufkraft: Double)

    fun incomeScore(d: Imf.Datensatz, land: String, basis: String, jahr: Int): Einkommen? {
        val n = Imf.valueFor(d, Imf.BIP_KOPF, land, jahr) ?: return null
        val niveau = priceLevel(d, land, basis, jahr) ?: return null
        return Einkommen(n, n * 100.0 / niveau)
    }

    // Base country: the user's country if the data set knows its price level, otherwise Germany
    fun basisOf(d: Imf.Datensatz, nutzerA3: String?, jahr: Int): String =
        nutzerA3?.takeIf { priceLevelVsUsa(d, it, jahr) != null } ?: DEUTSCHLAND
}

// Annual average exchange rate (local currency per US dollar) and real effective exchange rate (2010 = 100) per country and year from
// globus/waehrung.json (tools/daten/kaufkraft.py, World Bank). Strength here means: value of the currency measured in another.
object Waehrungsstaerke {
    const val DATEI = "globus/waehrung.json"

    class Land(val kurs: List<Double?>, val reer: List<Double?>)

    class Datei(val stand: String, val ab: Int, val bis: Int, val laender: Map<String, Land>)

    private fun seriesOf(e: Any?, n: Int): List<Double?>? {
        val a = e as? JsonArray ?: return List(n) { null }
        if (a.size != n) return null
        return a.map { if (it is JsonNull) null else (it as? JsonPrimitive)?.doubleOrNull?.takeIf { v -> v > 0 && v.isFinite() } }
    }

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val ab = (w["ab"] as? JsonPrimitive)?.intOrNull ?: return null
        val bis = (w["bis"] as? JsonPrimitive)?.intOrNull ?: return null
        val n = bis - ab + 1
        if (n < 2) return null
        val aus = LinkedHashMap<String, Land>()
        for ((k, v) in w["l"] as? JsonObject ?: return null) {
            val o = v as? JsonObject ?: return null
            aus[k] = Land(seriesOf(o["f"], n) ?: return null, seriesOf(o["r"], n) ?: return null)
        }
        if (aus.isEmpty()) null else Datei(stand, ab, bis, aus)
    }.getOrNull()

    fun priceQuoteOf(d: Datei, a3: String, jahr: Int): Double? = d.laender[a3]?.kurs?.getOrNull(jahr - d.ab)

    // Value of one unit of the currency of land, measured in the currency of gegen
    fun valueFor(d: Datei, land: String, gegen: String, jahr: Int): Double? {
        val l = priceQuoteOf(d, land, jahr) ?: return null
        val g = priceQuoteOf(d, gegen, jahr) ?: return null
        return g / l
    }

    // Last year in which both countries have a rate
    fun latestCommonYear(d: Datei, land: String, gegen: String): Int? = (d.bis downTo d.ab).firstOrNull { valueFor(d, land, gegen, it) != null }

    // No market produces an appreciation against the dollar of more than 150 % in a year: behind it is a new currency or
    // removed zeros. Nothing is calculated across such a break.
    const val BRUCH = 0.4

    private fun breakoutIndex(d: Datei, a3: String, von: Int, bis: Int): Boolean = (von + 1..bis).any { j ->
        val a = priceQuoteOf(d, a3, j - 1) ?: return@any true
        val b = priceQuoteOf(d, a3, j) ?: return@any true
        b / a < BRUCH
    }

    // Change of the value of the currency of land against that of gegen over `jahre` years up to `bis`, in percent
    fun nominalPercent(d: Datei, land: String, gegen: String, bis: Int, jahre: Int): Double? {
        val von = bis - jahre
        if (von < d.ab || breakoutIndex(d, land, von, bis) || breakoutIndex(d, gegen, von, bis)) return null
        val a = valueFor(d, land, gegen, von) ?: return null
        val b = valueFor(d, land, gegen, bis) ?: return null
        return (b / a - 1.0) * 100.0
    }

    // Real: nominal change times the ratio of price increases (inflation in the country against inflation in the comparison country,
    // per year in percent). If prices rise faster in the country, the currency appreciates in real terms even if its rate stands still.
    fun realValue(nominalProzent: Double, inflationLand: List<Double>, inflationGegen: List<Double>): Double {
        var f = 1.0 + nominalProzent / 100.0
        for (i in inflationLand) f *= 1.0 + i / 100.0
        for (i in inflationGegen) f /= 1.0 + i / 100.0
        return (f - 1.0) * 100.0
    }

    // Inflation of the years von+1 to bis from the IMF data set; null if a year is missing
    fun inflation(imf: Imf.Datensatz, a3: String, von: Int, bis: Int): List<Double>? {
        val r = imf.werte[Imf.INFLATION]?.get(a3) ?: return null
        return (von + 1..bis).map { r[it]?.takeIf { v -> v > -100.0 } ?: return null }
    }

    class Zeile(val jahre: Int, val nominal: Double, val real: Double?)

    val SPANNEN = listOf(1, 5, 10)

    fun linesFor(d: Datei, imf: Imf.Datensatz?, land: String, gegen: String): List<Zeile> {
        val bis = latestCommonYear(d, land, gegen) ?: return emptyList()
        return SPANNEN.mapNotNull { n ->
            val nom = nominalPercent(d, land, gegen, bis, n) ?: return@mapNotNull null
            val il = imf?.let { inflation(it, land, bis - n, bis) }
            val ig = imf?.let { inflation(it, gegen, bis - n, bis) }
            Zeile(n, nom, if (il != null && ig != null) realValue(nom, il, ig) else null)
        }
    }

    // Comparison country for the strength: the base country; if both share the currency, the USA, and for dollar countries Germany
    fun gegen(land: String, basis: String, waehrungLand: String?, waehrungBasis: String?): String = when {
        land != basis && (waehrungLand == null || waehrungLand != waehrungBasis) -> basis
        waehrungLand == "USD" || land == Preisniveau.USA -> Preisniveau.DEUTSCHLAND
        else -> Preisniveau.USA
    }

    // The annual average lay for `jahre` years in a band of at most +-TOLERANZ around its middle: the rate is pegged.
    const val TOLERANZ = 0.015

    fun asFixed(d: Datei, land: String, gegen: String, bis: Int, jahre: Int = 10): Boolean {
        val w = (bis - jahre..bis).map { valueFor(d, land, gegen, it) ?: return false }
        val lo = w.min(); val hi = w.max()
        return hi / lo - 1.0 <= 2 * TOLERANZ
    }

    // Peg, as far as it follows from the rates of the last ten years (no official classification): anchor USA or DEU (euro)
    fun labelAnchor(d: Datei, land: String): String? {
        val bis = latestCommonYear(d, land, Preisniveau.USA) ?: return null
        return listOf(Preisniveau.USA, Preisniveau.DEUTSCHLAND).firstOrNull { it != land && asFixed(d, land, it, bis) }
    }

    // Real effective exchange rate: last value, its year, the average of the ten years up to then and the deviation in percent
    class Reer(val wert: Double, val jahr: Int, val schnitt: Double, val abweichung: Double)

    fun reerSeries(d: Datei, land: String): List<Pair<Int, Double>> =
        d.laender[land]?.reer.orEmpty().mapIndexedNotNull { i, v -> v?.let { (d.ab + i) to it } }

    fun reerStats(d: Datei, land: String): Reer? {
        val v = reerSeries(d, land)
        val l = v.lastOrNull() ?: return null
        val fenster = v.filter { it.first > l.first - 10 }
        if (fenster.size < 8) return null
        val schnitt = fenster.sumOf { it.second } / fenster.size
        return Reer(l.second, l.first, schnitt, (l.second / schnitt - 1.0) * 100.0)
    }
}

// The Economist's Big Mac index from globus/bigmac.json: price of a Big Mac per country, converted into dollars, and the
// deviation from the price in the comparison country, raw and adjusted for GDP per head. A good 50 countries and the euro area.
object BigMac {
    const val DATEI = "globus/bigmac.json"
    const val EURORAUM = "EUZ"

    // Deviations in percent; rohDollar per reference date of the file
    class Land(
        val waehrung: String, val tag: String, val preis: Double, val dollarPreis: Double, val rohDollar: List<Double?>,
        val rohEuro: Double?, val bereinigtDollar: Double?, val bereinigtEuro: Double?,
    )

    class Datei(val stand: String, val tage: List<String>, val laender: Map<String, Land>)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val tage = (w["tage"] as? JsonArray)?.map { (it as JsonPrimitive).content.takeIf { t -> Alter.dayOf(t) != null } ?: return null } ?: return null
        val aus = LinkedHashMap<String, Land>()
        fun perMille(o: JsonObject, k: String): Double? = (o[k] as? JsonPrimitive)?.doubleOrNull?.div(10.0)
        for ((k, v) in w["l"] as? JsonObject ?: return null) {
            val o = v as? JsonObject ?: return null
            val t = (o["t"] as? JsonPrimitive)?.intOrNull?.takeIf { it in tage.indices } ?: return null
            val roh = (o["ur"] as? JsonArray)?.map { if (it is JsonNull) null else (it as JsonPrimitive).doubleOrNull?.div(10.0) } ?: return null
            if (roh.size != tage.size) return null
            aus[k] = Land(
                (o["w"] as? JsonPrimitive)?.content ?: return null, tage[t],
                (o["lp"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 } ?: return null,
                (o["dp"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 } ?: return null,
                roh, perMille(o, "er"), perMille(o, "ua"), perMille(o, "ea"),
            )
        }
        if (aus.isEmpty() || tage.isEmpty()) null else Datei(stand, tage, aus)
    }.getOrNull()

    // Entry of the country; countries with the euro appear in the source jointly as the euro area (second value: true)
    fun forItem(d: Datei, a3: String, waehrung: String?): Pair<Land, Boolean>? =
        d.laender[a3]?.let { it to false } ?: (if (waehrung == "EUR") d.laender[EURORAUM]?.let { it to true } else null)

    // Price in euros at the rate of the reference date: dollar price times euro price divided by dollar price in the euro area on the same reference date
    fun euroPrice(d: Datei, l: Land): Double? {
        val e = d.laender[EURORAUM]?.takeIf { it.tag == l.tag } ?: return null
        return l.dollarPreis * e.preis / e.dollarPreis
    }

    // Reference date "2026-07-01" as year with fraction (2026.5)
    fun fractionalYear(tag: String): Double = tag.substring(0, 4).toInt() + (tag.substring(5, 7).toInt() - 1) / 12.0

    // History of the raw deviation against the dollar in percent
    fun historyOf(d: Datei, l: Land): List<Pair<Double, Double>> =
        l.rohDollar.mapIndexedNotNull { i, v -> v?.let { fractionalYear(d.tage[i]) to it } }
}

// Country indices from globus/ranglisten.json: per index and country the most recent value with year, plus the history of the
// Human Development Index. The rank is counted here: place 1 has the best value.
object Ranglisten {
    const val DATEI = "globus/ranglisten.json"

    // hochGut: higher is better (for inequality the lower value counts as place 1). stellen: decimal places of the display.
    enum class Index(val kuerzel: String, val hochGut: Boolean, val stellen: Int) {
        HDI("hdi", true, 3), IHDI("ihdi", true, 3), GESCHLECHTER("gii", false, 3), GINI("gini", false, 1), LOGISTIK("lpi", true, 1),
        HUMANKAPITAL("hci", true, 2), INNOVATION("innov", true, 1), KORRUPTION("korr", true, 0),
    }

    // Further files in the same structure ("i" with per index and country [year, value] or [year, value, rank of the source]); if one is missing or unreadable, it does not count. The corruption values (Transparency International) come at runtime from the source (TiKorruptionAbruf) and are passed as a further text.
    val ZUSATZ = listOf("globus/ranglisten-wipo.json")

    // rang: rank published by the source (Transparency International), the app then shows it unchanged
    class Wert(val jahr: Int, val wert: Double, val rang: Int? = null)

    class Datei(val stand: String, val indizes: Map<Index, Map<String, Wert>>, val hdiAb: Int, val hdi: Map<String, List<Double?>>)

    fun readFrom(text: String, vararg zusatz: String?): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val i = w["i"] as? JsonObject ?: return null
        val aus = LinkedHashMap<Index, Map<String, Wert>>()
        fun parseValues(je: JsonObject): Map<String, Wert>? = runCatching {
            je.mapValues { (_, v) ->
                val a = v as JsonArray
                Wert(
                    (a[0] as JsonPrimitive).intOrNull!!, (a[1] as JsonPrimitive).doubleOrNull!!.takeIf { it.isFinite() }!!,
                    if (a.size > 2) (a[2] as JsonPrimitive).intOrNull!!.takeIf { it >= 1 }!! else null,
                )
            }
        }.getOrNull()
        // Additional files: a broken one discards only itself, never the main file
        val weitere = zusatz.mapNotNull { t -> t?.takeIf { it.isNotBlank() }?.let { runCatching { Json.parseToJsonElement(it).jsonObject["i"] as? JsonObject }.getOrNull() } }
        for (x in Index.entries) {
            val haupt = i[x.kuerzel] as? JsonObject
            val werte = if (haupt != null) parseValues(haupt) ?: return null
            else weitere.firstNotNullOfOrNull { z -> (z[x.kuerzel] as? JsonObject)?.let { parseValues(it) } } ?: continue
            if (werte.isNotEmpty()) aus[x] = werte
        }
        val hdi = (w["hdi"] as? JsonObject).orEmpty().mapValues { (_, v) ->
            (v as JsonArray).map { if (it is JsonNull) null else (it as JsonPrimitive).doubleOrNull?.div(1000.0) }
        }
        if (aus.isEmpty()) null else Datei(stand, aus, (w["hdiAb"] as? JsonPrimitive)?.intOrNull ?: 0, hdi)
    }.getOrNull()

    // Values lying more than this many years behind the index's most recent year no longer count
    const val MAX_ALTER = 10

    class Platz(val index: Index, val wert: Wert, val rang: Int, val von: Int)

    private fun validated(d: Datei, x: Index): Map<String, Wert> {
        val alle = d.indizes[x].orEmpty()
        val neu = alle.values.maxOfOrNull { it.jahr } ?: return emptyMap()
        return alle.filterValues { neu - it.jahr <= MAX_ALTER }
    }

    // Rank of the country: 1 plus the number of countries with a better value (equal values share the place). If the value carries the
    // rank of the source, that applies unchanged.
    fun placeFor(d: Datei, x: Index, a3: String): Platz? {
        val alle = validated(d, x)
        val w = alle[a3] ?: return null
        w.rang?.let { return Platz(x, w, it, alle.size) }
        val besser = alle.values.count { if (x.hochGut) it.wert > w.wert + 1e-12 else it.wert < w.wert - 1e-12 }
        return Platz(x, w, besser + 1, alle.size)
    }

    fun indexPlacements(d: Datei, a3: String): List<Platz> = Index.entries.mapNotNull { placeFor(d, it, a3) }

    // Value of an index for colouring the globe
    fun valueFor(d: Datei, x: Index, a3: String): Double? = validated(d, x)[a3]?.wert

    fun hdiSeries(d: Datei, a3: String): List<Pair<Int, Double>> =
        d.hdi[a3].orEmpty().mapIndexedNotNull { i, v -> v?.let { (d.hdiAb + i) to it } }

    // Distance to the best and worst value: share from 0 (last place) to 1 (first place) for the bar of the row
    fun situationOf(p: Platz): Float = if (p.von <= 1) 1f else 1f - (p.rang - 1).toFloat() / (p.von - 1).toFloat()

}
