package app.tryfolio.engine

import kotlin.math.min

// ETF-Ueberschneidung (Holdings Overlap, 0.84): vergleicht die Bestaende zweier ETFs auf Basis von SEC N-PORT
// (NportBestand) oder Yahoo-Top-Positionen (Durchschau.Bestand). Zuordnung ueber ISIN, CUSIP, Kuerzel oder
// bereinigten Firmennamen. Reine Rechnung ohne Netz.
object EtfOverlap084 {

    // Einheitliche Position fuer den Vergleich; gewicht als Anteil am Fonds (0 bis 1).
    data class Position(
        val name: String,
        val gewicht: Double,
        val isin: String = "",
        val cusip: String = "",
        val symbol: String = "",
    )

    // Gemeinsame Position beider ETFs mit Einzelgewichten und Ueberlappung min(gewichtA, gewichtB).
    data class Treffer(
        val name: String,
        val symbol: String,
        val isin: String,
        val gewichtA: Double,
        val gewichtB: Double,
        val ueberlappung: Double,
    )

    // Gesamtergebnis des Zwei-ETF-Vergleichs.
    data class Ergebnis(
        val gewichteteUeberlappung: Double,
        val gemeinsamAnzahl: Int,
        val gesamtA: Int,
        val gesamtB: Int,
        val anteilInA: Double,
        val anteilInB: Double,
        val gemeinsam: List<Treffer>,
    )

    // Wandelt eine N-PORT-Meldung in Vergleichspositionen um. Aktien und Vorzugsaktien (EC/EP) haben Vorrang,
    // bei reinen Anleihe- oder Mischfonds werden alle positiven Positionen genutzt.
    fun ausNport(e: NportBestand.Ergebnis): List<Position> {
        val basis = NportBestand.aktien(e).ifEmpty {
            e.positionen.filter { it.anteil.isFinite() && it.anteil > 0.0 }.sortedByDescending { it.anteil }
        }
        val namen = NportBestand.anzeigeNamen(basis)
        return basis.mapIndexed { i, p ->
            val isin = NportBestand.isinDer(p)
            val symbol = (if (isin.isNotBlank()) NportBestand.gattungsKuerzel(isin) else null)
                ?: NportBestand.gattungNachName(p)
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

    // Wandelt einen Yahoo-Bestand (Durchschau.Bestand) in Vergleichspositionen um.
    fun ausBestand(b: Durchschau.Bestand): List<Position> =
        b.positionen.filter { it.anteil.isFinite() && it.anteil > 0.0 }.map { p ->
            Position(
                name = NportBestand.kurzname(p.name).ifBlank { p.symbol },
                gewicht = p.anteil,
                symbol = p.symbol,
            )
        }

    // Berechnet gewichtete Ueberschneidung sum(min(w1_i, w2_i)), Anzahl und Anteile gemeinsamer Positionen
    // sowie die nach Ueberlappung absteigend sortierte Liste aller gemeinsamen Werte.
    fun vergleichen(a: List<Position>, b: List<Position>): Ergebnis {
        val eintraegeA = buendeln(a)
        val eintraegeB = buendeln(b)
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
        fun frei(liste: List<Int>?): Int? = liste?.firstOrNull { !verbraucht[it] }

        val treffer = ArrayList<Treffer>()
        for (ea in eintraegeA) {
            val idxB = (if (ea.isin.isNotEmpty()) frei(nachIsin[ea.isin]) else null)
                ?: (if (ea.cusip.isNotEmpty()) frei(nachCusip[ea.cusip]) else null)
                ?: (if (ea.symbolNorm.isNotEmpty()) frei(nachSymbol[ea.symbolNorm]) else null)
                ?: (if (ea.nameNorm.isNotEmpty()) frei(nachName[ea.nameNorm]) else null)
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

    fun vergleichenNport(a: NportBestand.Ergebnis, b: NportBestand.Ergebnis): Ergebnis =
        vergleichen(ausNport(a), ausNport(b))

    private class Eintrag(
        val name: String,
        val gewicht: Double,
        val isin: String,
        val cusip: String,
        val symbol: String,
        val symbolNorm: String,
        val nameNorm: String,
    )

    private fun buendeln(liste: List<Position>): List<Eintrag> {
        val gruppen = LinkedHashMap<String, MutableList<Eintrag>>()
        for (p in liste) {
            if (!p.gewicht.isFinite() || p.gewicht <= 0.0) continue
            val cusip = normCusip(p.cusip)
            val isin = normIsin(p.isin).ifEmpty { NportBestand.isinAusCusip(cusip).orEmpty() }
            val sym = p.symbol.trim().uppercase()
            val symNorm = if (sym.isNotEmpty()) Durchschau.gleich(sym) else ""
            val anzeige = NportBestand.kurzname(p.name).ifBlank { p.name.trim() }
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
        val s = NportBestand.kurzname(name).lowercase().filter { it.isLetterOrDigit() }
        return if (s.length >= 3) s else ""
    }
}
