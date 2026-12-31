package app.tryfolio.market

import app.tryfolio.data.Candle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.TreeMap

// Precomputed history of the President, computed at build time from all reported transactions (tools/praesident):
// annual filing 2025 (part 7, matched via names) and all single filings (278-T) with prices of all stocks and ETFs.
// Computation like Portfolioverlauf.kongress, from the reference date on the app only appends the prices of the holdings.
object Praesident {

    @Serializable
    data class Datei(
        val format: Int = 0,
        val stand: String = "",
        // Last day with reported transactions (YYYY-MM-DD).
        val stichtag: String = "",
        // Trading days as days since 1970 (UTC) and the index (start 100) for them.
        val tage: List<Long> = emptyList(),
        val werte: List<Double> = emptyList(),
        // Purchases and sales per day with the largest values (symbol and estimated amount in dollars).
        val marken: List<Marke> = emptyList(),
        // Holdings at the reference date: symbol and share of the value of the stocks and ETFs (sum 1).
        val bestand: List<Anteil> = emptyList(),
        // Share of bonds without price in the whole portfolio at the reference date (0 to 1), by the reported ranges.
        val anleihen: Double = 0.0,
        val zahlen: Zahlen = Zahlen(),
    )

    @Serializable
    data class Marke(val t: Long, val kauf: Boolean, val n: Int, val w: List<Anteil> = emptyList())

    @Serializable
    data class Anteil(val k: String, val g: Double)

    @Serializable
    data class Zahlen(
        val geschaefte: Int = 0,
        val jahresmeldung: Int = 0,
        val einzelmeldungen: Int = 0,
        // Of these in the history: stocks, ETFs and options (as underlying) with price.
        val eingerechnet: Int = 0,
        // Bonds, preferred shares, deposits: without daily price, as a separate block next to the history.
        val anleihen: Int = 0,
        // Stocks and funds whose name could not be matched to a symbol.
        val ohneKuerzel: Int = 0,
        // With symbol but without prices at Yahoo (e.g. no longer traded).
        val ohneKurs: Int = 0,
        // Sales without a prior purchase in the period.
        val ohneBestand: Int = 0,
        val werte: Int = 0,
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString<Datei>(text) }.getOrNull()
        ?.takeIf { it.format == 1 && it.tage.size >= 2 && it.tage.size == it.werte.size }

    fun seriesOf(d: Datei): Reihe = d.tage.indices.map { Portfolioverlauf.ms(d.tage[it]) to d.werte[it] }

    // The securities of the holdings that together make up at least deckung of the value (largest first), at most max.
    fun rollForwardSymbols(d: Datei, deckung: Double = 0.95, max: Int = 300): List<String> {
        var summe = 0.0
        val aus = ArrayList<String>()
        for (a in d.bestand.sortedByDescending { it.g }) {
            if (summe >= deckung || aus.size >= max) break
            aus += a.k
            summe += a.g
        }
        return aus
    }

    // Continue from the reference date until today: the holdings at the reference date are kept, the index changes with the
    // weighted price ratio (day to reference date). Securities without prices drop out, the rest count proportionally.
    // Delivers only the points after the reference date.
    fun rollForward(d: Datei, kurse: Map<String, List<Candle>>): Reihe {
        val stich = d.tage.last()
        val basis = d.werte.last()
        val start = HashMap<String, Double>()
        val karten = HashMap<String, TreeMap<Long, Double>>()
        for (a in d.bestand) {
            val m = kurse[a.k]?.let { Portfolioverlauf.cardOf(it) } ?: continue
            val s = Portfolioverlauf.priceOnDay(m, stich) ?: continue
            start[a.k] = s
            karten[a.k] = m
        }
        val mit = d.bestand.filter { it.k in start }
        val gesamt = mit.sumOf { it.g }
        if (gesamt <= 0.0) return emptyList()
        val tage = karten.values.flatMap { it.tailMap(stich, false).keys }.toSortedSet()
        return tage.map { t ->
            val summe = mit.sumOf { a -> a.g * (Portfolioverlauf.priceOnDay(karten.getValue(a.k), t) ?: start.getValue(a.k)) / start.getValue(a.k) }
            Portfolioverlauf.ms(t) to basis * summe / gesamt
        }
    }

    // Period for the price fetch that is sure to include the reference date (days since 1970). [0.75] Without a new file it
    // extends to today, even years after the reference date: up to 5 years in daily prices, up to 10 years in weekly, after that in
    // monthly prices (intervall), so that the responses stay small.
    fun periodFor(stichtag: Long, heute: Long): String {
        val tage = heute - stichtag
        return when {
            tage <= 80 -> "3mo"
            tage <= 170 -> "6mo"
            tage <= 350 -> "1y"
            tage <= 710 -> "2y"
            tage <= 1_800 -> "5y"
            tage <= 3_600 -> "10y"
            else -> "max"
        }
    }

    // Price interval for the period from zeitraum.
    fun intervalOf(stichtag: Long, heute: Long): String {
        val tage = heute - stichtag
        return when {
            tage <= 1_800 -> "1d"
            tage <= 3_600 -> "1wk"
            else -> "1mo"
        }
    }

    // Per marker the largest securities with their amount.
    fun tradeOf(d: Datei): List<Portfolioverlauf.Handel> = d.marken.flatMap { m ->
        m.w.map { a -> Portfolioverlauf.Handel(Portfolioverlauf.ms(m.t), a.k, a.k, m.kauf, a.g, ganz = false, option = false) }
    }
}
