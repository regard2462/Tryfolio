package app.tryfolio.engine

import kotlin.math.min

// ETF overlap (Holdings Overlap, 0.84): compares the holdings of two ETFs on the basis of SEC N-PORT
// (NportBestand) or Yahoo top positions (Durchschau.Bestand). Matching via ISIN, CUSIP, ticker or
// cleaned company name. Pure computation without network.
object EtfOverlap084 {

    // Uniform position for the comparison; gewicht as a share of the fund (0 to 1).
    data class Position(
        val name: String,
        val gewicht: Double,
        val isin: String = "",
        val cusip: String = "",
        val symbol: String = "",
    )

    // Common position of both ETFs with individual weights and overlap min(gewichtA, gewichtB).
    data class Treffer(
        val name: String,
        val symbol: String,
        val isin: String,
        val gewichtA: Double,
        val gewichtB: Double,
        val ueberlappung: Double,
    )

    // Overall result of the two-ETF comparison.
    data class Ergebnis(
        val gewichteteUeberlappung: Double,
        val gemeinsamAnzahl: Int,
        val gesamtA: Int,
        val gesamtB: Int,
        val anteilInA: Double,
        val anteilInB: Double,
        val gemeinsam: List<Treffer>,
    )

    // Converts an N-PORT filing into comparison positions. Stocks and preferred stocks (EC/EP) take precedence,
    // for pure bond or mixed funds all positive positions are used.
    fun positionsFromNport(e: NportBestand.Ergebnis): List<Position> {
        val basis = NportBestand.stocksOf(e).ifEmpty {
            e.positionen.filter { it.anteil.isFinite() && it.anteil > 0.0 }.sortedByDescending { it.anteil }
        }
        val namen = NportBestand.displayNames(basis)
        return basis.mapIndexed { i, p ->
            val isin = NportBestand.isinOfPosition(p)
            val symbol = (if (isin.isNotBlank()) NportBestand.shareClassSuffix(isin) else null)
                ?: NportBestand.shareClassByName(p)
                ?: ""
            Position(
                name = namen[i],
                gewicht = p.anteil / 100.0,
                isin = isin,
                cusip = p.cusip,
                symbol = symbol,
            )
        }
    }

    // Converts a Yahoo holding (Durchschau.Bestand) into comparison positions.
    fun positionsFromHoldings(b: Durchschau.Bestand): List<Position> =
        b.positionen.filter { it.anteil.isFinite() && it.anteil > 0.0 }.map { p ->
            Position(
                name = NportBestand.shortSecurityName(p.name).ifBlank { p.symbol },
                gewicht = p.anteil,
                symbol = p.symbol,
            )
        }

    // Computes the weighted overlap sum(min(w1_i, w2_i)), number and shares of common positions
    // as well as the list of all common securities sorted by overlap descending.
    fun compareWith(a: List<Position>, b: List<Position>): Ergebnis {
        val eintraegeA = bundle(a)
        val eintraegeB = bundle(b)
        if (eintraegeA.isEmpty() || eintraegeB.isEmpty()) {
            return Ergebnis(0.0, 0, eintraegeA.size, eintraegeB.size, 0.0, 0.0, emptyList())
        }

        val nachIsin = HashMap<String, MutableList<Int>>()
        val nachCusip = HashMap<String, MutableList<Int>>()
        val nachSymbol = HashMap<String, MutableList<Int>>()
        val nachName = HashMap<String, MutableList<Int>>()

        eintraegeB.forEachIndexed { idx, e ->
            if (e.isin.isNotEmpty()) nachIsin.getOrPut(e.isin) { mutableListOf() }.add(idx)
            if (e.cusip.isNotEmpty()) nachCusip.getOrPut(e.cusip) { mutableListOf() }.add(idx)
            if (e.symbolNorm.isNotEmpty()) nachSymbol.getOrPut(e.symbolNorm) { mutableListOf() }.add(idx)
            if (e.nameNorm.isNotEmpty()) nachName.getOrPut(e.nameNorm) { mutableListOf() }.add(idx)
        }

        val verbraucht = BooleanArray(eintraegeB.size)
        fun freeOnes(liste: List<Int>?): Int? = liste?.firstOrNull { !verbraucht[it] }

        val treffer = ArrayList<Treffer>()
        for (ea in eintraegeA) {
            val idxB = (if (ea.isin.isNotEmpty()) freeOnes(nachIsin[ea.isin]) else null)
                ?: (if (ea.cusip.isNotEmpty()) freeOnes(nachCusip[ea.cusip]) else null)
                ?: (if (ea.symbolNorm.isNotEmpty()) freeOnes(nachSymbol[ea.symbolNorm]) else null)
                ?: (if (ea.nameNorm.isNotEmpty()) freeOnes(nachName[ea.nameNorm]) else null)
                ?: continue
            verbraucht[idxB] = true
            val eb = eintraegeB[idxB]
            val ueb = min(ea.gewicht, eb.gewicht)
            treffer.add(
                Treffer(
                    name = ea.name.ifBlank { eb.name },
                    symbol = ea.symbol.ifBlank { eb.symbol },
                    isin = ea.isin.ifBlank { eb.isin },
                    gewichtA = ea.gewicht,
                    gewichtB = eb.gewicht,
                    ueberlappung = ueb,
                ),
            )
        }

        val sortiert = treffer.sortedWith(
            compareByDescending<Treffer> { it.ueberlappung }
                .thenByDescending { it.gewichtA + it.gewichtB }
                .thenBy { it.name.lowercase() },
        )
        val gewichtete = sortiert.sumOf { it.ueberlappung }.coerceIn(0.0, 1.0)
        val nA = eintraegeA.size
        val nB = eintraegeB.size
        return Ergebnis(
            gewichteteUeberlappung = gewichtete,
            gemeinsamAnzahl = sortiert.size,
            gesamtA = nA,
            gesamtB = nB,
            anteilInA = sortiert.size.toDouble() / nA,
            anteilInB = sortiert.size.toDouble() / nB,
            gemeinsam = sortiert,
        )
    }

    fun compareNport(a: NportBestand.Ergebnis, b: NportBestand.Ergebnis): Ergebnis =
        compareWith(positionsFromNport(a), positionsFromNport(b))

    private class Eintrag(
        val name: String,
        val gewicht: Double,
        val isin: String,
        val cusip: String,
        val symbol: String,
        val symbolNorm: String,
        val nameNorm: String,
    )

    private fun bundle(liste: List<Position>): List<Eintrag> {
        val gruppen = LinkedHashMap<String, MutableList<Eintrag>>()
        for (p in liste) {
            if (!p.gewicht.isFinite() || p.gewicht <= 0.0) continue
            val cusip = normCusip(p.cusip)
            val isin = normIsin(p.isin).ifEmpty { NportBestand.isinFromCusip(cusip).orEmpty() }
            val sym = p.symbol.trim().uppercase()
            val symNorm = if (sym.isNotEmpty()) Durchschau.isSameAs(sym) else ""
            val anzeige = NportBestand.shortSecurityName(p.name).ifBlank { p.name.trim() }
            val nameNorm = normName(anzeige)
            val schluessel = when {
                isin.isNotEmpty() -> "I:$isin"
                cusip.isNotEmpty() -> "C:$cusip"
                symNorm.isNotEmpty() -> "S:$symNorm"
                nameNorm.isNotEmpty() -> "N:$nameNorm"
                else -> continue
            }
            gruppen.getOrPut(schluessel) { mutableListOf() }.add(
                Eintrag(anzeige, p.gewicht, isin, cusip, sym, symNorm, nameNorm),
            )
        }
        return gruppen.values.map { g ->
            val erste = g.maxBy { it.gewicht }
            Eintrag(
                name = erste.name.ifBlank { g.firstOrNull { it.name.isNotBlank() }?.name.orEmpty() },
                gewicht = g.sumOf { it.gewicht },
                isin = erste.isin.ifBlank { g.firstOrNull { it.isin.isNotEmpty() }?.isin.orEmpty() },
                cusip = erste.cusip.ifBlank { g.firstOrNull { it.cusip.isNotEmpty() }?.cusip.orEmpty() },
                symbol = erste.symbol.ifBlank { g.firstOrNull { it.symbol.isNotEmpty() }?.symbol.orEmpty() },
                symbolNorm = erste.symbolNorm.ifBlank { g.firstOrNull { it.symbolNorm.isNotEmpty() }?.symbolNorm.orEmpty() },
                nameNorm = erste.nameNorm.ifBlank { g.firstOrNull { it.nameNorm.isNotEmpty() }?.nameNorm.orEmpty() },
            )
        }.sortedByDescending { it.gewicht }
    }

    private fun normIsin(raw: String): String {
        val s = raw.trim().uppercase()
        return if (s.length == 12 && s.all { it.isLetterOrDigit() }) s else ""
    }

    private fun normCusip(raw: String): String {
        val s = raw.trim().uppercase()
        return if (s.length == 9 && !s.all { it == '0' } && s.all { it.isLetterOrDigit() }) s else ""
    }

    private fun normName(name: String): String {
        val s = NportBestand.shortSecurityName(name).lowercase().filter { it.isLetterOrDigit() }
        return if (s.length >= 3) s else ""
    }
}
