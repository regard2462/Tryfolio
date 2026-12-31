package app.tryfolio.data

import app.tryfolio.i18n.S
import app.tryfolio.ui.Fmt

// Cards of the widgets for the sections of 0.77 (convergence, rare insider purchases, insider simulator, suggested portfolio, industry,
// warning signs, presidential documents). Like WidgetKartenBau: no network, only construction from finished values. Names are on one line;
// if the name does not fit, the symbol is shown (WidgetZeile.ersatz), if that does not fit either, the row is left out.
object WidgetKartenBauAbschnitte {

    private fun directionOf(v: Double): Boolean? = if (v > 0.0) true else if (v < 0.0) false else null

    private fun toneOf(v: Double): Int = if (v > 0) WidgetGrafik.GRUEN else if (v < 0) WidgetGrafik.ROT else WidgetGrafik.NEUTRAL

    private fun tickerOf(symbol: String): String = symbol.trim().substringBefore('.').removePrefix("^").ifBlank { symbol.trim() }

    // ------------------------------------------------------------ Convergence

    // Security that at least two of three groups are buying: number of insiders, of members of Congress and of net buyers among the
    // funds (0: the group is not buying).
    class Konv(val name: String, val symbol: String, val insider: Int, val kongress: Int, val fonds: Int) {
        val gruppen: Int get() = listOf(insider, kongress, fonds).count { it > 0 }
    }

    // Convergence: as many securities as fit in the height (up to eight), the list is already sorted by number of groups. Below the
    // name the numbers per buying group as on the page ("Insider 11 · Kongress 2 · Fonds 5"). The number of groups is on the right
    // only if the list also contains securities with two groups. bis is the last date of the window in ms (0: unknown).
    fun convergenceCard(l: List<Konv>, bis: Long, am: Long): WidgetKarte {
        val mitZwei = l.any { it.gruppen < 3 }
        val zeilen = l.take(8).map { k ->
            WidgetZeile(
                k.name, if (mitZwei) k.gruppen.toString() + "/3" else "",
                unter = listOfNotNull(
                    (S.kvInsider + " " + Fmt.num(k.insider.toDouble(), 0)).takeIf { k.insider > 0 },
                    (S.kvKongress + " " + Fmt.num(k.kongress.toDouble(), 0)).takeIf { k.kongress > 0 },
                    (S.kvFonds + " " + Fmt.num(k.fonds.toDouble(), 0)).takeIf { k.fonds > 0 },
                ).joinToString("  "),
                einzeilig = true, ersatz = tickerOf(k.symbol),
            )
        }
        return WidgetKarte(
            S.konTitel, zeilen, hinweis = S.kvLeer,
            stand = if (zeilen.isEmpty() || bis <= 0L) "" else S.widgetConvergenceAsOf(Fmt.dayMonthNum(bis)),
            ziel = WidgetKarten.targetOf(WidgetKarten.KONVERGENZ), am = am,
        )
    }

    // ------------------------------------------------------------ Rare insider purchases

    // Rare purchase: art as in InsiderSeltenheit.Art (0 week, 1 largest, 2 first), tag of the purchase in ms, monate of the gap,
    // zahl of buyers and faktor (fully formatted) relative to the largest purchase so far, as in the app's statement.
    class Selten(
        val name: String, val symbol: String, val art: Int, val tag: Long, val betrag: Double, val monate: Int, val seitBeginn: Boolean, val zahl: Int, val faktor: String, val jahr: Int = 0,
    )

    // Rare purchases: the most recent, as many as fit in the height (up to eight). The amount is always on the right in the line of the
    // name, a name that is too long is cut off; below it the same short statement as in the app. bis is the end of the data
    // in ms (0: unknown).
    fun rareInsidersCard(l: List<Selten>, bis: Long, am: Long): WidgetKarte {
        val zeilen = l.sortedByDescending { it.tag }.take(8).map { s ->
            WidgetZeile(s.name, Fmt.compactDollar(s.betrag), unter = S.skStatement(s.art, s.monate, s.seitBeginn, s.zahl, s.faktor, s.jahr), klemmen = 1)
        }
        return WidgetKarte(
            S.skTitel, zeilen, hinweis = S.widgetSeltenLeer,
            stand = if (zeilen.isEmpty() || bis <= 0L) "" else S.widgetRareAsOf(Fmt.dayMonthNum(bis)),
            ziel = WidgetKarten.targetOf(WidgetKarten.INSIDERSELTEN), am = am,
        )
    }

    // ------------------------------------------------------------ Insider simulator

    // Result of the backtest with the standard rules: returns as a share (0.05 = 5 %), hit rate 0 to 1.
    class Sim(
        val rendite: Double, val index: Double, val treffer: Double, val halten: Int, val cluster: Int, val jahr: String,
        val median: Double = 0.0, val schlechtester: Double = 0.0, val schlechtesterWert: String = "",
    )

    // Insider simulator: the average return of the cluster purchases large (neutral), below it the holding period, then what the page
    // "Wirkt das?" shows: the S&P 500 over the same period, the lead over it in percentage points (green or red), the share of
    // clusters that beat it, the number of cases with a start, the median and the worst cluster.
    fun insiderSimCard(s: Sim?, am: Long): WidgetKarte {
        if (s == null) return WidgetKarte(S.wdClusterTitel, hinweis = S.widgetSimLeer, ziel = WidgetKarten.targetOf(WidgetKarten.INSIDERSIM), am = am)
        val vorsprung = (s.rendite - s.index) * 100
        val vorzeichen = if (vorsprung < 0) "−" else if (vorsprung > 0) "+" else ""
        return WidgetKarte(
            S.wdClusterTitel,
            listOf(
                WidgetZeile("S&P 500", Fmt.signedPct(s.index * 100, 1), einzeilig = true),
                WidgetZeile(S.widgetSimVorsprung, S.widgetPoints(vorzeichen + Fmt.num(kotlin.math.abs(vorsprung), 1)), directionOf(vorsprung), einzeilig = true),
                WidgetZeile(S.widgetTrefferanteil, Fmt.pct(s.treffer * 100, 0), balken = listOf(s.treffer.coerceIn(0.0, 1.0)), einzeilig = true),
                WidgetZeile(S.widgetSimFaelle, Fmt.num(s.cluster.toDouble(), 0), unter = S.widgetSimSince(s.jahr), einzeilig = true),
                WidgetZeile(S.wdClusterMedian, Fmt.signedPct(s.median * 100, 1), einzeilig = true),
                WidgetZeile(S.widgetSimSchlechtester, Fmt.signedPct(s.schlechtester * 100, 0), directionOf(s.schlechtester), unter = s.schlechtesterWert, einzeilig = true),
            ),
            hinweis = S.widgetSimLeer, stand = S.widgetSimAsOf(Fmt.num(s.cluster.toDouble(), 0), s.jahr),
            ziel = WidgetKarten.targetOf(WidgetKarten.INSIDERSIM), am = am,
            haupt = Fmt.signedPct(s.rendite * 100, 1), hauptTon = WidgetGrafik.NEUTRAL, hauptUnter = S.wdClusterReturn(s.halten),
        )
    }

    // ------------------------------------------------------------ Suggested portfolio

    // Position of the portfolio: weight as a share (0.08 = 8 %) and sector already named.
    class Position(val name: String, val symbol: String, val gewicht: Double, val sektor: String = "")

    // Suggested portfolio: the largest positions, as many as fit in the height (up to eight), per row name and weight, the sector small
    // below; no bar (the weights are close to each other). Status line: number of securities and of sectors. geladen: the
    // stock finder has data (otherwise a note says that it is not loaded).
    fun suggestionFor(l: List<Position>, anzahl: Int, sektoren: Int, geladen: Boolean, am: Long): WidgetKarte {
        val oben = l.sortedByDescending { it.gewicht }.take(8)
        return WidgetKarte(
            S.vsdTitel,
            oben.map { p -> WidgetZeile(p.name, Fmt.pct(p.gewicht * 100, 1), unter = p.sektor, einzeilig = true, ersatz = tickerOf(p.symbol)) },
            hinweis = if (geladen) S.widgetVorschlagLeer else S.widgetFinderUngeladen,
            stand = if (oben.isEmpty()) "" else S.vsdSecurities(anzahl) + "  " + S.vsdSectors(sektoren),
            ziel = WidgetKarten.targetOf(WidgetKarten.VORSCHLAG), am = am,
        )
    }

    // ------------------------------------------------------------ Industry

    // Stock of an industry with its total score (0 to 100).
    class BrancheWert(val name: String, val symbol: String, val punkte: Double)

    // Industry: the five best stocks of the industry with scores and bars; the title is the name of the industry.
    fun sectorOf(titel: String, l: List<BrancheWert>, anzahl: Int, geladen: Boolean, am: Long): WidgetKarte {
        val oben = l.sortedByDescending { it.punkte }.take(8)
        return WidgetKarte(
            titel,
            oben.map { w ->
                WidgetZeile(
                    w.name, Fmt.num(w.punkte, 0), balken = listOf((w.punkte / 100.0).coerceIn(0.0, 1.0)), einzeilig = true, ersatz = tickerOf(w.symbol),
                )
            },
            hinweis = if (geladen) S.widgetBrancheLeer else S.widgetFinderUngeladen, stand = if (oben.isEmpty()) "" else S.fbrSecurities(anzahl),
            ziel = WidgetKarten.targetOf(WidgetKarten.BRANCHE), am = am,
        )
    }

    // ------------------------------------------------------------ Warning signs

    // Warning sign from an 8-K: label ready, day of the filing in ms, severe (restatement, delisting, insolvency).
    class Warn(val titel: String, val tag: Long, val schwer: Boolean)

    // Warning signs of a security: the number of the last 24 months large (yellow, red for a severe sign), below it the most recent
    // with date. Without warning signs there is a calm row.
    fun warningFlagsCard(symbol: String, l: List<Warn>, stand: String, am: Long): WidgetKarte {
        val titel = S.widgetWarnTitel + "  " + tickerOf(symbol)
        val ziel = WidgetZiel.instrumentLink(symbol)
        if (l.isEmpty()) return WidgetKarte(titel, hinweis = S.widgetWarnKeine, stand = stand, ziel = ziel, am = am)
        val neu = l.maxBy { it.tag }
        return WidgetKarte(
            titel, listOf(WidgetZeile(neu.titel, Fmt.date(neu.tag), if (neu.schwer) false else null)), stand = stand, ziel = ziel, am = am,
            haupt = Fmt.num(l.size.toDouble(), 0), hauptTon = if (l.any { it.schwer }) WidgetGrafik.ROT else WidgetGrafik.GELB, hauptUnter = S.widgetWarnUnter,
        )
    }

    // Card with a note instead of the number (no contact under Zugaenge, not a US security, filings not retrievable).
    fun warningFlagsNoteCard(symbol: String, hinweis: String, am: Long): WidgetKarte =
        WidgetKarte(S.widgetWarnTitel + "  " + tickerOf(symbol), hinweis = hinweis, ziel = WidgetZiel.instrumentLink(symbol), am = am)

    // ------------------------------------------------------------ Presidential documents

    // Document: title, label of the kind (Executive Order, Proclamation, Memorandum) and day in ms.
    class Dok(val titel: String, val art: String, val tag: Long)

    // Presidential documents: the most recent, as many as fit in the height (up to eight). The title spans up to two lines,
    // below it in small type date and kind ("05.11. · Proklamation").
    fun presidentialCard(l: List<Dok>, stand: String, am: Long): WidgetKarte {
        val drei = l.sortedByDescending { it.tag }.take(8)
        return WidgetKarte(
            S.pdTitel,
            drei.map { d -> WidgetZeile(d.titel, unter = listOfNotNull(Fmt.dayMonthNum(d.tag).takeIf { d.tag > 0L }, d.art).joinToString("  "), klemmen = 2) },
            hinweis = S.widgetPraesidialLeer, stand = if (drei.isEmpty()) "" else stand,
            ziel = WidgetKarten.targetOf(WidgetKarten.PRAESIDIAL), am = am,
        )
    }
}
