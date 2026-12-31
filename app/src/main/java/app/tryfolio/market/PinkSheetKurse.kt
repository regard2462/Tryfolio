package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.GdpNowAtlanta
import app.tryfolio.engine.Splits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Monthly averages of commodity prices from the World Bank's Pink Sheet ("World Bank Commodity Price Data (The Pink Sheet)"), Excel file
// with prices in US dollars from 1960. Fallback for the monthly history of metals and agricultural commodities when Yahoo delivers nothing.
// License: Creative Commons Attribution 4.0 (standard license for World Bank datasets, see datacatalog.worldbank.org/public-licenses),
// attribution "World Bank, Commodity Price Data (The Pink Sheet)", conversion of the unit marked (see NOTICE).
// These are monthly averages of a reference price and not prices of the futures contract: the source delivers only monthly candles
// (Open, High, Low and Close equal the monthly average, time is the first of the month), never a live price.
object PinkSheetKurse {
    const val NAME = "Weltbank Pink Sheet"
    const val SEITE = "https://www.worldbank.org/en/research/commodity-markets"
    const val BLATT = "Monthly Prices"

    private const val TAG = 86_400_000L

    // spalte: heading in the sheet (without asterisks), faktor: conversion from dollars per World Bank unit to the unit of the symbol
    class Spalte(val titel: String, val faktor: Double)

    private const val LB_JE_MT = 2204.62262
    private const val KG_JE_LB = 0.45359237

    // Mapping by unit: gold, silver, platinum in dollars per troy ounce like the contract; copper from dollars per tonne to dollars per
    // pound; coffee and sugar from dollars per kilogram to US cents per pound; cocoa from dollars per kilogram to dollars per tonne; corn and
    // wheat from dollars per tonne to US cents per bushel (25.4012 and 27.2155 kilograms). Crude oil and natural gas come from the EIA (daily values),
    // the sheet does not carry palladium.
    private val ZUORDNUNG: Map<String, Spalte> = mapOf(
        "GC=F" to Spalte("Gold", 1.0),
        "SI=F" to Spalte("Silver", 1.0),
        "PL=F" to Spalte("Platinum", 1.0),
        "HG=F" to Spalte("Copper", 1.0 / LB_JE_MT),
        "KC=F" to Spalte("Coffee, Arabica", 100.0 * KG_JE_LB),
        "SB=F" to Spalte("Sugar, world", 100.0 * KG_JE_LB),
        "CC=F" to Spalte("Cocoa", 1000.0),
        "ZC=F" to Spalte("Maize", 25.4012 / 10.0),
        "ZW=F" to Spalte("Wheat, US SRW", 27.2155 / 10.0),
    )

    fun columnOf(symbol: String): Spalte? = ZUORDNUNG[symbol.trim().uppercase()]

    // Address of the monthly file from the World Bank page (the path contains a different ID per edition); null if not found
    fun fileUrlFromPage(seite: String): String? =
        Regex("https://thedocs\\.worldbank\\.org/[^\"'\\s<>]*CMO-Historical-Data-Monthly\\.xlsx").find(seite)?.value

    private val MONAT = Regex("^(\\d{4})M(\\d{2})$")

    private fun titleOf(t: String) = t.replace("*", "").trim()

    // Monthly averages per heading (only the mapped ones) from the sheet "Monthly Prices": column A "JJJJMmm", header row with the
    // names, missing values as characters instead of a number. Result per heading (day of the first of the month since 1970, value), ascending.
    // null if the file does not have the expected structure.
    fun readFrom(xlsx: ByteArray): Map<String, List<Pair<Long, Double>>>? = runCatching {
        val kopf = GdpNowAtlanta.listEntries(xlsx, setOf("xl/workbook.xml", "xl/_rels/workbook.xml.rels"))
        val pfade = GdpNowAtlanta.sheetPaths(kopf["xl/workbook.xml"] ?: return null, kopf["xl/_rels/workbook.xml.rels"] ?: return null)
        val pfad = pfade[BLATT] ?: return null
        val teile = GdpNowAtlanta.listEntries(xlsx, setOf("xl/sharedStrings.xml", pfad))
        val zeilen = GdpNowAtlanta.linesFor(teile[pfad] ?: return null, GdpNowAtlanta.textsOf(teile["xl/sharedStrings.xml"] ?: return null))
        evaluate(zeilen)
    }.getOrNull()

    internal fun evaluate(zeilen: List<Map<Int, String>>): Map<String, List<Pair<Long, Double>>>? {
        val gesucht = ZUORDNUNG.values.map { it.titel }.toSet()
        // The header row is the first row without a cell in column A that contains at least two of the sought headings
        val kopf = zeilen.firstOrNull { z -> !z.containsKey(0) && z.values.count { titleOf(it) in gesucht } >= 2 } ?: return null
        val spalten = kopf.entries.filter { titleOf(it.value) in gesucht }.associate { it.key to titleOf(it.value) }
        val aus = HashMap<String, MutableList<Pair<Long, Double>>>()
        for (z in zeilen) {
            val m = MONAT.find(z[0].orEmpty().trim()) ?: continue
            val j = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            if (mo !in 1..12) continue
            val tag = java.time.LocalDate.of(j, mo, 1).toEpochDay()
            for ((sp, name) in spalten) z[sp]?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }?.let { aus.getOrPut(name) { ArrayList() } += tag to it }
        }
        if (aus.isEmpty()) return null
        return aus.mapValues { (_, l) -> l.sortedBy { it.first } }
    }

    // Monthly candles of a symbol in the unit of the symbol
    fun candlesFor(symbol: String, reihen: Map<String, List<Pair<Long, Double>>>): List<Candle> {
        val s = columnOf(symbol) ?: return emptyList()
        return reihen[s.titel].orEmpty().map { (t, p) -> (p * s.faktor).let { Candle(t * TAG, it, it, it, it) } }
    }
}

// The source: answers only with monthly candles (interval "1mo") for the symbols of the mapping. There is no quote, no daily or weekly candles.
// The World Bank page delivers the address of the file, the file is fetched at most once a day (after a failure only
// after half an hour again) and stays in memory.
class PinkSheetQuelle(
    private val seite: suspend (String) -> String?,
    private val datei: suspend (String) -> ByteArray?,
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    private class Stand(val am: Long, val reihen: Map<String, List<Pair<Long, Double>>>)

    @Volatile private var stand: Stand? = null
    private val sperre = Mutex()

    private suspend fun seriesList(): Map<String, List<Pair<Long, Double>>> {
        fun freshOne(s: Stand?) = s != null && uhr() - s.am < (if (s.reihen.isEmpty()) FEHLER_MS else FRISCH_MS)
        stand?.takeIf(::freshOne)?.let { return it.reihen }
        return sperre.withLock {
            stand?.takeIf(::freshOne)?.let { return@withLock it.reihen }
            val r = runCatching {
                val adresse = seite(PinkSheetKurse.SEITE)?.let(PinkSheetKurse::fileUrlFromPage) ?: return@runCatching emptyMap()
                val bytes = datei(adresse) ?: return@runCatching emptyMap()
                withContext(Dispatchers.Default) { PinkSheetKurse.readFrom(bytes) }.orEmpty()
            }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else emptyMap() }
            stand = Stand(uhr(), r)
            r
        }
    }

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> = emptyMap()

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        if (interval != "1mo" || PinkSheetKurse.columnOf(kennung) == null) return Series(emptyList())
        val k = PinkSheetKurse.candlesFor(kennung, seriesList()).takeIf { it.isNotEmpty() } ?: return Series(emptyList())
        val ab = if (range == "max") 0L else k.last().t - Kursarchiv.daysOf(range) * 86_400_000L
        return Series(k.filter { it.t >= ab })
    }

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval != "1mo" || PinkSheetKurse.columnOf(kennung) == null) return Series(emptyList())
        return Series(PinkSheetKurse.candlesFor(kennung, seriesList()).filter { it.t in vonMs..bisMs })
    }

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun exchangeRates(): Map<String, Double> = emptyMap()

    private companion object {
        const val FRISCH_MS = 24 * 3_600_000L
        const val FEHLER_MS = 30 * 60_000L
    }
}
