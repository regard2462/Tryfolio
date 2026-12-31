package app.tryfolio.data

import app.tryfolio.i18n.S
import app.tryfolio.ui.Fmt
import kotlin.math.abs
import kotlin.math.ceil

// Category widgets (0.73): for every category of the app a widget designed for the home screen: few,
// large pieces of information instead of the app page. This object knows neither Android nor the network: kinds and targets, the cropping
// of the card to the size of the widget and the construction of the cards from values already available.
object WidgetKarten {
    // Kinds of the new widgets, at the same time keys in WidgetDaten.karten.
    const val AUSBLICK = "ausblick"
    const val BEWEGUNGEN = "bewegungen"
    const val TRENDS = "trends"
    const val DURCHBRUECHE = "durchbrueche"
    const val AKTIENFINDER = "aktienfinder"
    const val COPYTRADING = "copytrading"
    const val PROGNOSE = "prognose"
    const val ORDERS = "orders"
    const val ANALYTICS = "analytics"
    const val WISSEN = "wissen"

    // Since 0.77: widgets for subpages and tools (situation, early warning signs, market phase, bubble risk, dates and the
    // portfolio tools).
    const val LAGE = "lage"
    const val FRUEHWARNUNG = "fruehwarnung"
    const val MARKTPHASE = "marktphase"
    const val BLASEN = "blasen"
    const val TERMINE = "termine"
    const val PERFORMANCE = "performance"
    const val DEPOTCHECK = "depotcheck"
    const val STREUUNG = "streuung"
    const val UMSCHICHTEN = "umschichten"
    const val CRASHTEST = "crashtest"

    // Kinds of existing widgets that already show a category (names as in the Widgets object of the platform).
    const val WERTE = "werte"
    const val NEWS = "news"
    const val MAERKTE = "maerkte"
    const val HEATMAP = "heatmap"
    const val GLOBUS = "globus"
    const val STIMMUNG = "stimmung"
    const val DEPOT = "depot"
    const val DIVIDENDEN = "dividenden"

    // Since 0.78: widgets for sections of the markets, copytrading, the tools and the security page.
    const val THEMEN = "themen"
    const val INDEXBEWEGER = "indexbeweger"
    const val SEKTOREN = "sektoren"
    const val KONGRESSFLOW = "kongressflow"
    const val STILLHALTER = "stillhalter"
    const val SIGNALE = "signale"
    const val VOLATILITAET = "volatilitaet"

    // Since 0.77: widgets for the 13F overall picture and the analysts' house ranking.
    const val MEISTGEKAUFT = "meistgekauft"
    const val HAEUSER = "haeuser"

    val ARTEN_AD8 = listOf(MEISTGEKAUFT, HAEUSER)

    // Since 0.77: widgets for convergence, rare insider purchases, insider simulator, suggested portfolio, industries (per industry),
    // warning signs (per security) and presidential documents.
    const val KONVERGENZ = "konvergenz"
    const val INSIDERSELTEN = "insiderselten"
    const val INSIDERSIM = "insidersim"
    const val VORSCHLAG = "vorschlag"
    const val BRANCHE = "branche"
    const val WARNZEICHEN = "warnzeichen"
    const val PRAESIDIAL = "praesidial"

    val ARTEN_ABSCHNITTE = listOf(KONVERGENZ, INSIDERSELTEN, INSIDERSIM, VORSCHLAG, BRANCHE, WARNZEICHEN, PRAESIDIAL)

    val ARTEN_078 = listOf(THEMEN, INDEXBEWEGER, SEKTOREN, KONGRESSFLOW, STILLHALTER, SIGNALE, VOLATILITAET)

    val NEUE_ARTEN = listOf(LAGE, FRUEHWARNUNG, MARKTPHASE, BLASEN, TERMINE, PERFORMANCE, DEPOTCHECK, STREUUNG, UMSCHICHTEN, CRASHTEST)

    // Cards that are calculated from the account and are not stored anywhere on the device.
    val KONTO_ARTEN = setOf(ORDERS, ANALYTICS, DEPOTCHECK, STREUUNG, UMSCHICHTEN, PERFORMANCE, CRASHTEST)

    val ARTEN = listOf(AUSBLICK, BEWEGUNGEN, TRENDS, DURCHBRUECHE, AKTIENFINDER, COPYTRADING, PROGNOSE, ORDERS, ANALYTICS, WISSEN) + NEUE_ARTEN + ARTEN_078 + ARTEN_AD8 + ARTEN_ABSCHNITTE

    // All categories that can be created as a widget, in the order of the overview: unique, graphical widgets
    // first (gauge, map, tiles, curves, bars), tables and lists last. Breakthroughs come right after sentiment.
    val ANLEGBAR = listOf(
        STIMMUNG, DURCHBRUECHE, FRUEHWARNUNG, GLOBUS, HEATMAP, BLASEN, MARKTPHASE, CRASHTEST, AUSBLICK, KONVERGENZ, VOLATILITAET, TRENDS, STREUUNG,
        PERFORMANCE, DEPOTCHECK, UMSCHICHTEN, SEKTOREN, KONGRESSFLOW, THEMEN, PROGNOSE, DEPOT, SIGNALE, STILLHALTER, INDEXBEWEGER,
        ANALYTICS, BRANCHE, MEISTGEKAUFT, HAEUSER, WARNZEICHEN, LAGE, WISSEN, DIVIDENDEN, AKTIENFINDER, VORSCHLAG, INSIDERSIM,
        BEWEGUNGEN, WERTE, MAERKTE, COPYTRADING, ORDERS, TERMINE, INSIDERSELTEN, PRAESIDIAL, NEWS,
    )

    // Page that a tap on the widget opens.
    fun targetOf(art: String): String = when (art) {
        AUSBLICK -> "maerkte/ausblick"
        BEWEGUNGEN -> "maerkte/bewegungen"
        TRENDS, DURCHBRUECHE -> "maerkte/trends"
        AKTIENFINDER -> "aktienfinder"
        COPYTRADING -> "copytrading"
        PROGNOSE -> "pm"
        ORDERS -> "orders"
        ANALYTICS -> WidgetZiel.ANALYTICS
        WISSEN -> "knowledge"
        DEPOT -> "depotverlauf"
        DIVIDENDEN -> WidgetZiel.ANALYTICS
        LAGE -> "lagebild"
        FRUEHWARNUNG, MARKTPHASE -> WidgetZiel.STIMMUNG
        BLASEN -> "maerkte/ausblick/blasen"
        TERMINE -> "discover/dividends"
        PERFORMANCE, DEPOTCHECK, STREUUNG, UMSCHICHTEN, CRASHTEST -> WidgetZiel.ANALYTICS
        THEMEN, SEKTOREN -> "maerkte/trends"
        INDEXBEWEGER -> WidgetZiel.heatmapFor("MARKT", 0)
        KONGRESSFLOW -> WidgetZiel.KONGRESS_FLOW
        STILLHALTER -> WidgetZiel.DERIVATE
        // Without a calculated card (no security) the tap leads to the search, to find a security
        SIGNALE, VOLATILITAET -> "search"
        MEISTGEKAUFT -> "copytrading"
        HAEUSER -> WidgetZiel.HAEUSER
        KONVERGENZ -> WidgetZiel.KONVERGENZ
        INSIDERSIM -> WidgetZiel.WIRKT_DAS
        INSIDERSELTEN -> WidgetZiel.COPY_INSIDER
        PRAESIDIAL -> WidgetZiel.COPY_REGIERUNG
        VORSCHLAG, BRANCHE -> "aktienfinder"
        WARNZEICHEN -> "search"
        else -> ""
    }

    // Title of the category in the app (tile or tab).
    fun titleOf(art: String): String = when (art) {
        WERTE -> S.watchlist
        NEWS -> S.news
        MAERKTE -> S.maerkteTitel
        HEATMAP -> S.heatmap
        GLOBUS -> S.globusTitel
        STIMMUNG -> S.widgetStimmung
        DEPOT -> S.portfolio
        DIVIDENDEN -> S.widgetDividenden
        AUSBLICK -> S.maerkteAusblick
        BEWEGUNGEN -> S.maerkteBewegungen
        TRENDS -> S.trendsTitel
        DURCHBRUECHE -> S.dbTitel
        AKTIENFINDER -> S.afTitel
        COPYTRADING -> S.copyTitle
        PROGNOSE -> S.pmTitle
        ORDERS -> S.orders
        ANALYTICS -> S.analytics
        WISSEN -> S.knowledge
        LAGE -> S.lbTitel
        FRUEHWARNUNG -> S.fwTitel
        MARKTPHASE -> S.mpTitel
        BLASEN -> S.widgetBlasenTitel
        TERMINE -> S.widgetTermineTitel
        PERFORMANCE -> S.ptTitle("PERFORMANCE")
        DEPOTCHECK -> S.ptTitle("CHECK")
        STREUUNG -> S.ptTitle("DIVERSIFICATION")
        UMSCHICHTEN -> S.ptTitle("REBALANCE")
        CRASHTEST -> S.ptTitle("CRASH")
        THEMEN -> S.korbTitel
        INDEXBEWEGER -> S.indexBeitragTitel
        SEKTOREN -> S.stTitel
        KONGRESSFLOW -> S.flTitel
        STILLHALTER -> S.ptTitle("STILLHALTER")
        SIGNALE -> S.sigTitel
        VOLATILITAET -> S.opVola
        MEISTGEKAUFT -> S.g13Gekauft
        HAEUSER -> S.hrTitel
        KONVERGENZ -> S.konTitel
        INSIDERSELTEN -> S.skTitel
        INSIDERSIM -> S.wdClusterTitel
        VORSCHLAG -> S.vsdTitel
        BRANCHE -> S.afAnsichtBranchen
        WARNZEICHEN -> S.widgetWarnTitel
        PRAESIDIAL -> S.pdTitel
        else -> art
    }

    // ------------------------------------------------------------ Cropping to the size

    // What a widget shows at its size: title, the rows, whether the small lines below them are shown, whether the status line
    // is shown, and the note if there is no row.
    class Zuschnitt(
        val titel: Boolean, val zeilen: List<WidgetZeile>, val mitUnter: Boolean, val stand: Boolean, val hinweis: String,
        // Since 0.77: main statement visible, height of the graphic in dp (0: none)
        val haupt: Boolean = false, val grafikHoehe: Int = 0,
        // Since 0.77 (W1): occupied and available height in dp (without margin), for the question of whether the default size is filled
        val genutzt: Float = 0f, val verfuegbar: Float = 0f,
    )

    // Space at the margin, height of title and status line and of one line of text in dp; font sizes as in the layout.
    private const val RAND = 28f
    private const val TITEL_H = 20f
    private const val STAND_H = 18f
    private const val ZEILE_H = 17f
    private const val ZEILE_ABSTAND = 6f
    private const val UNTER_H = 14f
    private const val SCHRIFT = 13f
    private const val SCHRIFT_UNTER = 11f
    private const val SCHRIFT_TITEL = 11f
    private const val SCHRIFT_HAUPT = 26f
    private const val HAUPT_H = 32f
    private const val MAX_ZEILEN = 8
    private const val MAX_TEXTZEILEN = 3
    // Bar below a row (since 0.78): 5 dp height and 3 dp spacing
    private const val BALKEN_H = 8f
    // Spacing above and below around a headline in the news widget (6 dp and 2 dp)
    private const val NACHRICHT_RAND = 8f

    // Width of a text in dp at sp font size, estimated by the kind of characters; rather slightly too large.
    fun textWidth(t: String, sp: Float, fett: Boolean = false): Float {
        var b = 0f
        for (c in t) b += when {
            c == ' ' -> 0.30f
            c in "iljtf.,:;|!'" -> 0.30f
            c in "mwMW" -> 0.88f
            c.isUpperCase() -> 0.68f
            c.isDigit() -> 0.58f
            else -> 0.54f
        }
        return b * sp * if (fett) 1.08f else 1f
    }

    // Lines a text needs at a width of platz dp (wrapping at spaces, words that are too long break in the middle).
    fun textLineCount(t: String, platz: Float, sp: Float): Int {
        if (t.isBlank()) return 1
        if (platz <= 0f) return Int.MAX_VALUE
        var zeilen = 1
        var rest = platz
        val leer = textWidth(" ", sp)
        for (wort in t.split(' ').filter { it.isNotEmpty() }) {
            val w = textWidth(wort, sp)
            if (w > platz) {
                // a word wider than the line wraps in the middle of the word
                val volle = ceil(w / platz).toInt()
                zeilen += if (rest == platz) volle - 1 else volle
                rest = platz - (w - (volle - 1) * platz)
                continue
            }
            if (w <= rest) rest -= w + leer
            else { zeilen++; rest = platz - w - leer }
        }
        return zeilen
    }

    private fun longestWordWidth(t: String, sp: Float): Float = t.split(' ').maxOfOrNull { textWidth(it, sp) } ?: 0f

    // The device's font size (fontScale) makes every text wider: the space shrinks accordingly.
    private fun scaledTextLineCount(t: String, platz: Float, skala: Float): Int = textLineCount(t, platz / skala, SCHRIFT)

    private class Passend(val zeile: WidgetZeile, val hoehe: Float)

    // Does the row fit into the width innen? First with the value to the right of the text (the text may wrap to up to three lines,
    // no word breaks in the middle), otherwise with the value in the small line below. Otherwise null: the row is left out
    // instead of being cut off.
    private fun fitRow(z: WidgetZeile, innen: Float, skala: Float, mitUnter: Boolean): Passend? {
        val p = fitSingleRow(z, innen, skala, mitUnter)
        if (p != null || z.ersatz.isBlank() || z.ersatz == z.text) return p
        return fitSingleRow(z.copy(text = z.ersatz, ersatz = ""), innen, skala, mitUnter)
    }

    private fun fitSingleRow(z: WidgetZeile, innen: Float, skala: Float, mitUnter: Boolean): Passend? {
        fun heightOf(n: Int, unter: Boolean) = (n * ZEILE_H + ZEILE_ABSTAND + (if (unter) UNTER_H else 0f) + (if (z.balken.isNotEmpty()) BALKEN_H else 0f)) * skala
        fun subtitleFits(t: String) = textWidth(t, SCHRIFT_UNTER) * skala <= innen
        val wert = if (z.wert.isBlank()) 0f else textWidth(z.wert, SCHRIFT, fett = true) * skala + 8f
        val platz = innen - wert
        if (z.klemmen > 0) {
            // The value stays next to the text; the text shows at most klemmen lines
            if (platz < 60f) return null
            val unterOk = z.unter.isNotBlank() && subtitleFits(z.unter)
            return Passend(if (z.unter.isNotBlank() && !unterOk) z.copy(unter = "") else z, heightOf(minOf(z.klemmen, scaledTextLineCount(z.text, platz, skala)), mitUnter && unterOk))
        }
        val maxText = if (z.einzeilig) 1 else MAX_TEXTZEILEN
        val n = scaledTextLineCount(z.text, platz, skala)
        if (platz > 0f && longestWordWidth(z.text, SCHRIFT) * skala <= platz && n <= maxText) {
            // A single-line row shows its small line only if it fits in completely
            val unterOk = z.unter.isNotBlank() && subtitleFits(z.unter)
            return Passend(if (z.einzeilig && z.unter.isNotBlank() && !unterOk) z.copy(unter = "") else z, heightOf(n, mitUnter && unterOk))
        }
        if (z.wert.isBlank()) return null
        val stapel = listOf(z.wert, z.unter).filter { it.isNotBlank() }.joinToString("  ")
        if (!subtitleFits(stapel)) return null
        val n2 = scaledTextLineCount(z.text, innen, skala)
        if (longestWordWidth(z.text, SCHRIFT) * skala > innen || n2 > maxText) return null
        return Passend(z.copy(wert = "", unter = stapel, unterHoch = z.hoch, gestapelt = true), heightOf(n2, true))
    }

    // For a card with a sorted list (ausgewogen): as many rows as fit, half each from the start and from the end of the
    // list, so that even a small widget shows the strongest and the weakest entry. The order stays.
    private fun balancedSelection(zeilen: List<WidgetZeile>, frei: Float, innen: Float, skala: Float, mitUnter: Boolean): Pair<List<WidgetZeile>, Float> {
        for (n in minOf(zeilen.size, MAX_ZEILEN) downTo 1) {
            val wahl = zeilen.take((n + 1) / 2) + zeilen.takeLast(n / 2)
            var rest = frei
            val aus = ArrayList<WidgetZeile>()
            var passt = true
            for (z in wahl) {
                val p = fitRow(z, innen, skala, mitUnter)
                if (p == null || p.hoehe > rest) { passt = false; break }
                rest -= p.hoehe
                aus += p.zeile
            }
            if (passt) return aus to rest
        }
        return emptyList<WidgetZeile>() to frei
    }

    // Title and rows of the card for a widget of breite by hoehe dp. skala is the font scale of the device. Whatever does not
    // fit in completely is left out instead of being cut off; the most important row is always first. leer is the note
    // if the card does not yet have its own.
    fun trimCard(karte: WidgetKarte?, breite: Int, hoehe: Int, skala: Float = 1f, leer: String = ""): Zuschnitt {
        val s = skala.coerceIn(0.8f, 2f)
        if (karte == null) return Zuschnitt(false, emptyList(), false, false, leer)
        val innen = (breite - RAND).coerceAtLeast(40f)
        val verfuegbar = (hoehe - RAND).coerceAtLeast(0f)
        var frei = hoehe - RAND
        val stand = hoehe >= 96 && karte.stand.isNotBlank() && textWidth(karte.stand, 10f) * s <= innen
        if (stand) frei -= STAND_H * s
        val titel = karte.titel.isNotBlank() && textWidth(karte.titel, SCHRIFT_TITEL, fett = true) * s <= innen
        if (titel) frei -= TITEL_H * s
        // Main statement: wraps at spaces (at most two lines), no word breaks in the middle
        var haupt = false
        if (karte.haupt.isNotBlank()) {
            val n = textLineCount(karte.haupt, innen / (s * 1.08f), SCHRIFT_HAUPT)
            val h = (n * HAUPT_H + if (karte.hauptUnter.isNotBlank()) UNTER_H + 2f else 0f) * s
            val wort = longestWordWidth(karte.haupt, SCHRIFT_HAUPT) * 1.08f * s <= innen
            val unterPasst = karte.hauptUnter.isBlank() || textWidth(karte.hauptUnter, SCHRIFT_UNTER) * s <= innen
            if (n <= 2 && wort && unterPasst && h <= frei) { haupt = true; frei -= h }
        }
        // Graphic: only with a main statement and if one more row (if there are rows) still fits after it
        var grafikHoehe = 0
        val g = karte.grafik
        if (g != null && (haupt || karte.haupt.isBlank())) {
            val natuerlich = when (g.art) {
                WidgetGrafik.TACHO -> (innen / 2f).coerceIn(34f, 96f)
                WidgetGrafik.AMPELN -> 16f
                WidgetGrafik.BALKEN -> 12f
                else -> 36f
            } + 6f
            val naechste = if (karte.zeilen.isEmpty()) 0f else ZEILE_H + ZEILE_ABSTAND
            if (natuerlich * s + naechste * s <= frei) { grafikHoehe = (natuerlich - 6f).toInt(); frei -= natuerlich * s }
        }
        if (karte.zeilen.isEmpty()) {
            val hinweis = karte.hinweis.ifBlank { leer }.takeIf { !haupt } ?: ""
            // The note takes up about one line of text
            return Zuschnitt(titel, emptyList(), false, stand, hinweis, haupt, grafikHoehe, verfuegbar - frei + if (hinweis.isBlank()) 0f else ZEILE_H * s, verfuegbar)
        }

        fun fittingOnes(mitUnter: Boolean): Pair<List<WidgetZeile>, Float> {
            if (karte.ausgewogen) return balancedSelection(karte.zeilen, frei, innen, s, mitUnter)
            val aus = ArrayList<WidgetZeile>()
            var rest = frei
            for (z in karte.zeilen) {
                if (aus.size >= MAX_ZEILEN) break
                val p = fitRow(z, innen, s, mitUnter) ?: continue
                if (p.hoehe > rest) break
                rest -= p.hoehe
                aus += p.zeile
            }
            return aus to rest
        }
        val (mit, restMit) = fittingOnes(true)
        val (ohne, restOhne) = fittingOnes(false)
        val hatUnter = karte.zeilen.any { it.unter.isNotBlank() }
        // The small lines only as long as at least two rows (or all) have room with them
        val mitUnter = hatUnter && mit.size >= minOf(karte.zeilen.size, 2)
        val gewaehlt = if (mitUnter) mit else ohne
        val rest = if (mitUnter) restMit else restOhne
        if (gewaehlt.isEmpty()) {
            val hinweis = if (haupt) "" else karte.hinweis.ifBlank { leer }
            return Zuschnitt(titel, emptyList(), false, stand, hinweis, haupt, grafikHoehe, verfuegbar - frei + if (hinweis.isBlank()) 0f else ZEILE_H * s, verfuegbar)
        }
        return Zuschnitt(titel, gewaehlt, mitUnter, stand, "", haupt, grafikHoehe, verfuegbar - rest, verfuegbar)
    }

    // How many headlines fit completely into a widget of size breite by hoehe dp (at least one): title up to two
    // lines, the source line below. An item that only partly fits does not count.
    fun newsRowCount(titel: List<String>, breite: Int, hoehe: Int, skala: Float = 1f): Int {
        val s = skala.coerceIn(0.8f, 2f)
        val innen = (breite - RAND).coerceAtLeast(40f)
        var frei = hoehe - RAND - STAND_H * s
        var n = 0
        for (t in titel) {
            val zeilen = minOf(2, textLineCount(t, innen / s, SCHRIFT))
            val h = (NACHRICHT_RAND + zeilen * ZEILE_H + UNTER_H) * s
            if (h > frei) break
            frei -= h
            n++
        }
        return maxOf(n, minOf(1, titel.size))
    }
}

// Construction of the cards from values the app already has. All texts ready in the language of the app.
object WidgetKartenBau {
    private fun directionOf(v: Double): Boolean? = if (v > 0.0) true else if (v < 0.0) false else null

    // Outlook: direction for stocks over weeks and months as one word (verdict as a number like Ausblickgesamt.Urteil: 0
    // up, 1 sideways, 2 down, 3 mixed, 4 open), plus the weightiest reasons (name, speaks in favor).
    fun outlookCard(wochen: Int, monate: Int, gruende: List<Pair<String, Boolean>>, stand: String, am: Long): WidgetKarte {
        fun colorFor(u: Int): Boolean? = when (u) { 0 -> true; 2 -> false; else -> null }
        val zeilen = listOf(
            WidgetZeile(S.agWochen, S.agWord(wochen), colorFor(wochen), einzeilig = true),
            WidgetZeile(S.agMonate, S.agWord(monate), colorFor(monate), einzeilig = true),
        ) + gruende.take(4).map { (name, dafuer) ->
            WidgetZeile(name, if (dafuer) S.widgetGrundDafuer else S.widgetGrundDagegen, dafuer, einzeilig = true)
        }
        return WidgetKarte(S.maerkteAusblick + "  " + S.agMarket(0), zeilen, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.AUSBLICK), am = am)
    }

    class Bewegung(val symbol: String, val name: String, val prozent: Double)

    // Movements: biggest winners and losers of the day alternating, so that even a small widget shows both sides.
    fun moversCard(gewinner: List<Bewegung>, verlierer: List<Bewegung>, stand: String, am: Long): WidgetKarte {
        val zeilen = ArrayList<WidgetZeile>()
        for (i in 0 until maxOf(gewinner.size, verlierer.size).coerceAtMost(3)) {
            for (b in listOfNotNull(gewinner.getOrNull(i), verlierer.getOrNull(i))) {
                zeilen += WidgetZeile(b.name, Fmt.signedPct(b.prozent), directionOf(b.prozent), ziel = WidgetZiel.instrumentLink(b.symbol))
            }
        }
        return WidgetKarte(
            S.maerkteBewegungen, zeilen, hinweis = if (zeilen.isEmpty()) S.widgetKeineDaten else "", stand = stand,
            ziel = WidgetKarten.targetOf(WidgetKarten.BEWEGUNGEN), am = am,
        )
    }

    // Security with mentions of the last 24 hours and the mentions before that (null if unknown).
    class Trendwert(val symbol: String, val name: String, val erwaehnungen: Int, val vorher: Int?)

    // Trends: the most discussed securities with the direction of mentions compared with the 24 hours before.
    fun trendsCard(werte: List<Trendwert>, stand: String, am: Long): WidgetKarte {
        val zeilen = werte.take(6).map { w ->
            val delta = w.vorher?.takeIf { it > 0 }?.let { (w.erwaehnungen.toDouble() / it - 1) * 100 }
            WidgetZeile(
                w.name, delta?.let { Fmt.signedPct(it, 0) } ?: S.copyNew, delta?.let { directionOf(it) },
                unter = S.trMentions(w.erwaehnungen), ziel = WidgetZiel.instrumentLink(w.symbol),
            )
        }
        return WidgetKarte(
            S.trendsTitel, zeilen, hinweis = if (zeilen.isEmpty()) S.widgetKeineDaten else "", stand = stand,
            ziel = WidgetKarten.targetOf(WidgetKarten.TRENDS), am = am,
        )
    }

    // Headline with topic and ready-made age, or an expected milestone with marker (year or status).
    class Durchbruch(val titel: String, val thema: String, val zusatz: String)

    // Breakthroughs: the latest breakthroughs with topic, otherwise the next expected milestones.
    fun breakthroughsOf(neu0: List<Durchbruch>, erwartet0: List<Durchbruch>, stand: String, am: Long): WidgetKarte {
        // The same item under two topics appears only once (round 8b, 938)
        val neu = app.tryfolio.engine.Runde8bLogik.makeUnique(neu0) { it.titel }
        val erwartet = app.tryfolio.engine.Runde8bLogik.makeUnique(erwartet0) { it.titel }
        val zeilen = if (neu.isNotEmpty()) neu.take(6).map { WidgetZeile(it.titel, unter = listOf(it.thema, it.zusatz).filter { t -> t.isNotBlank() }.joinToString("  "), klemmen = 2) }
        else erwartet.take(6).map { WidgetZeile(it.titel, unter = listOf(S.dbErwartet, it.zusatz, it.thema).filter { t -> t.isNotBlank() }.joinToString("  "), klemmen = 2) }
        return WidgetKarte(
            S.dbTitel, zeilen, hinweis = S.widgetDurchbruchLeer, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.DURCHBRUECHE), am = am,
        )
    }

    class Fund(val symbol: String, val name: String, val punkte: Double)

    // Stock finder: the top-rated securities of the selected market with a score of 0 to 100. The market is shown before the status.
    fun stockFinderCard(markt: String, werte: List<Fund>, stand: String, am: Long): WidgetKarte {
        val zeilen = werte.take(6).map { w ->
            WidgetZeile(w.name, Fmt.num(w.punkte, 0), if (w.punkte >= 60) true else if (w.punkte <= 40) false else null, ziel = WidgetZiel.instrumentLink(w.symbol))
        }
        return WidgetKarte(
            S.afTitel, zeilen, hinweis = S.widgetFinderLeer, stand = listOf(markt, stand).filter { it.isNotBlank() }.joinToString("  "),
            ziel = WidgetKarten.targetOf(WidgetKarten.AKTIENFINDER), am = am,
        )
    }

    // Last transaction of a followed person: kauf true purchase, false sale, null exchange or unknown.
    class Handel(val person: String, val text: String, val kauf: Boolean?, val datum: String, val sortiert: Long = 0L)

    // Place in the ranking: lead over the S&P 500 as points (0.05 = 5 points) and number of purchases.
    class Platz(val name: String, val vorsprung: Double, val kaeufe: Int)

    // Copytrading: latest transactions of the followed persons, otherwise the ranking of representatives and senators.
    fun copytrading(handel: List<Handel>, rangliste: List<Platz>, stand: String, am: Long): WidgetKarte {
        val ziel = WidgetKarten.targetOf(WidgetKarten.COPYTRADING)
        if (handel.isNotEmpty()) return WidgetKarte(
            S.copyTitle, handel.sortedByDescending { it.sortiert }.take(6).map { WidgetZeile(it.person, it.text, it.kauf, unter = it.datum) },
            stand = stand, ziel = ziel, am = am,
        )
        val zeilen = rangliste.take(5).map { r ->
            val punkte = (if (r.vorsprung >= 0) "+" else "−") + Fmt.num(abs(r.vorsprung) * 100, 1)
            WidgetZeile(r.name, S.rgPoints(punkte), directionOf(r.vorsprung), unter = S.rgFromBuys(r.kaeufe))
        }
        return WidgetKarte(
            S.copyTitle, zeilen, hinweis = S.widgetCopyLeer, stand = listOf(S.rgTitel, stand).filter { it.isNotBlank() }.joinToString("  "),
            ziel = ziel, am = am,
        )
    }

    // Bet: title, probability of the leading side (0 to 1), change in percentage points, name of the outcome.
    class Wette(val titel: String, val chance: Double, val aenderung: Double?, val ausgang: String, val ziel: String = "")

    // Prediction markets: the most important bets with probability; below it the change in 24 hours.
    fun forecastOf(wetten: List<Wette>, stand: String, am: Long, titel: String = S.pmTitle): WidgetKarte {
        val zeilen = wetten.take(5).map { w ->
            val d = w.aenderung?.takeIf { abs(it) >= 0.5 }
            val aenderung = d?.let { (if (it > 0) "+" else "−") + Fmt.num(abs(it), 0) + " " + S.fwPunkte }
            WidgetZeile(
                w.titel, percentOf(w.chance), unter = listOfNotNull(w.ausgang.takeIf { it.isNotBlank() }, aenderung).joinToString("  "),
                unterHoch = if (w.ausgang.isBlank() && d != null) d > 0 else null, ziel = w.ziel,
            )
        }
        return WidgetKarte(
            titel, zeilen, hinweis = S.pmUnreachable, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.PROGNOSE), am = am,
        )
    }

    // Probability as in the app: below 1 percent and above 99 percent with a sign.
    fun percentOf(p: Double): String = when {
        p < 0.005 -> "< 1" + if (Fmt.decimalSep == ',') " %" else "%"
        p > 0.995 -> "> 99" + if (Fmt.decimalSep == ',') " %" else "%"
        else -> Fmt.pct(p * 100, 0)
    }

    class Auftrag(val name: String, val symbol: String, val text: String, val wert: String)
    class Plan(val name: String, val betrag: String, val naechster: Long, val datum: String)

    // Orders: open orders (buy or sell, quantity, limit) and savings plans with the next date, plans sorted by
    // date; orders before the plans.
    fun orders(auftraege: List<Auftrag>, plaene: List<Plan>, stand: String, am: Long, variante: String = ""): WidgetKarte {
        val nurOrders = variante == WidgetVorgabe.ORDERS_ORDERS
        val nurPlaene = variante == WidgetVorgabe.ORDERS_PLAENE
        val o = if (nurPlaene) emptyList() else auftraege.take(if (nurOrders) 5 else 3).map { WidgetZeile(it.name, it.wert, unter = it.text, ziel = WidgetZiel.instrumentLink(it.symbol)) }
        val p = if (nurOrders) emptyList() else plaene.sortedBy { if (it.naechster > 0) it.naechster else Long.MAX_VALUE }.take(if (nurPlaene) 5 else 3)
            .map { WidgetZeile(it.name, it.betrag, unter = if (it.datum.isBlank()) "" else S.nextExecution + " " + it.datum) }
        val titel = if (nurPlaene) S.savingsPlans else S.orders
        val ziel = if (nurPlaene) "plans" else WidgetKarten.targetOf(WidgetKarten.ORDERS)
        return WidgetKarte(
            titel, o + p, hinweis = if (nurPlaene) S.widgetPlaeneLeer else if (nurOrders) S.noOpenOrders else S.widgetOrdersLeer, stand = stand, ziel = ziel, am = am,
        )
    }

    // Analytics: return since purchase, largest drop from the high and largest position with share of the portfolio. Null where
    // there is no value (yet).
    fun analytics(rendite: Double?, rueckgang: Double?, groessteName: String?, groessterAnteil: Double?, stand: String, am: Long): WidgetKarte {
        val zeilen = listOfNotNull(
            rendite?.let { WidgetZeile(S.widgetRendite, Fmt.signedPct(it, 1), directionOf(it)) },
            // The value comes from Portfolio Performance (time span Max), the tap leads there
            rueckgang?.let { WidgetZeile(S.widgetRueckgang, Fmt.signedPct(-abs(it), 1), if (abs(it) > 0.0) false else null, ziel = WidgetZiel.PERFORMANCE) },
            if (groessteName != null && groessterAnteil != null) WidgetZeile(groessteName, Fmt.pct(groessterAnteil, 0), unter = S.largestPosition) else null,
        )
        return WidgetKarte(
            S.analytics, zeilen, hinweis = S.widgetKeinePositionen, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.ANALYTICS), am = am,
        )
    }

    class WissenLektion(val id: String, val titel: String, val minuten: Int)
    class WissenModul(val nr: Int, val titel: String, val lektionen: List<WissenLektion>)

    // Financial knowledge: the next lesson of the started module (that of the last completed lesson; without progress
    // the first) and the two after it. If the module is finished, it continues in the next one.
    fun knowledgeProgressCard(module: List<WissenModul>, fertig: Set<String>, zuletzt: String?, am: Long): WidgetKarte {
        val ziel = WidgetKarten.targetOf(WidgetKarten.WISSEN)
        val alle = module.sumOf { it.lektionen.size }
        val erledigt = module.sumOf { m -> m.lektionen.count { it.id in fertig } }
        val start = module.indexOfFirst { m -> m.lektionen.any { it.id == zuletzt } }.takeIf { it >= 0 } ?: 0
        // Starting from the started module, the first one in which a lesson is still open
        val index = (start until module.size).firstOrNull { i -> module[i].lektionen.any { it.id !in fertig } }
            ?: module.indices.firstOrNull { i -> module[i].lektionen.any { it.id !in fertig } }
        if (index == null) return WidgetKarte(S.knowledge, hinweis = S.widgetWissenFertig, stand = if (erledigt > 0) S.widgetKnowledgeProgress(erledigt, alle) else "", ziel = ziel, am = am)
        val modul = module[index]
        val offen = modul.lektionen.filter { it.id !in fertig }
        // Continue after the last completed lesson if it is in this module
        val nach = modul.lektionen.indexOfFirst { it.id == zuletzt }
        val reihe = (if (nach >= 0) offen.filter { l -> modul.lektionen.indexOf(l) > nach } + offen.filter { l -> modul.lektionen.indexOf(l) < nach } else offen)
        val zeilen = reihe.take(3).mapIndexed { i, l ->
            WidgetZeile(l.titel, S.widgetKnowledgeMinutes(l.minuten), unter = if (i == 0) S.widgetKnowledgeModule(modul.nr, modul.titel) else "")
        }
        return WidgetKarte(S.knowledge, zeilen, stand = if (erledigt > 0) S.widgetKnowledgeProgress(erledigt, alle) else "", ziel = ziel, am = am)
    }

    // ------------------------------------------------------------ Since 0.77

    private fun toneOf(ampel: Int): Int = when (ampel) { 0 -> WidgetGrafik.GRUEN; 1 -> WidgetGrafik.GELB; else -> WidgetGrafik.ROT }

    // Sign of the bubble detector: name, value in the unit of the page, red or yellow.
    class Anzeichen(val name: String, val wert: String, val rot: Boolean)

    // Bubble risk: the level large (0 low, 1 elevated, 2 high), below it how many signs are red, a gauge in three
    // levels with the pointer at anteil (0 to 1, share of the possible points) and the three strongest signs with value.
    // grenzeErhoeht and grenzeHoch are the shares at which the level changes.
    fun bubbleSituation(
        stufe: Int, rot: Int, gesamt: Int, anteil: Double, staerkste: List<Anzeichen>, grenzeErhoeht: Double, grenzeHoch: Double,
        stand: String, am: Long,
    ): WidgetKarte {
        val s = stufe.coerceIn(0, 2)
        val farbe = listOf(WidgetGrafik.GRUEN, WidgetGrafik.GELB, WidgetGrafik.ROT)
        return WidgetKarte(
            S.widgetBlasenTitel,
            staerkste.take(5).map { WidgetZeile(it.name, it.wert, if (it.rot) false else null, einzeilig = true) },
            hinweis = S.widgetKeineDaten, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.BLASEN), am = am,
            haupt = S.widgetBubbleStage(s), hauptTon = farbe[s], hauptUnter = S.widgetBubbleRed(rot, gesamt),
            grafik = WidgetGrafik(
                WidgetGrafik.TACHO, listOf(grenzeErhoeht, grenzeHoch - grenzeErhoeht, 1.0 - grenzeHoch), farbe, anteil.coerceIn(0.0, 1.0),
            ),
        )
    }

    // Early warning sign: name, value, traffic light (0 green, 1 yellow, 2 red).
    class Warnzeichen(val name: String, val wert: String, val ampel: Int)

    // Early warning signs: a row of traffic light dots, the number of red and yellow ones large, below it the red and yellow ones with value.
    fun earlyWarning(zeichen: List<Warnzeichen>, stand: String, am: Long): WidgetKarte {
        val rot = zeichen.count { it.ampel == 2 }
        val gelb = zeichen.count { it.ampel == 1 }
        // All signs, the red ones first, then the yellow and the green ones, as far as space allows
        val geordnet = zeichen.sortedByDescending { it.ampel }
        return WidgetKarte(
            S.fwTitel,
            geordnet.map { WidgetZeile(it.name, it.wert, when (it.ampel) { 2 -> false; 0 -> true; else -> null }, einzeilig = true, gelb = it.ampel == 1) },
            hinweis = S.widgetKeineDaten, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.FRUEHWARNUNG), am = am,
            haupt = S.widgetEarlyWarningMain(rot, gelb, zeichen.size), hauptTon = if (rot > 0) WidgetGrafik.ROT else if (gelb > 0) WidgetGrafik.GELB else WidgetGrafik.GRUEN,
            grafik = if (zeichen.isEmpty()) null else WidgetGrafik(WidgetGrafik.AMPELN, ton = geordnet.map { toneOf(it.ampel) }),
        )
    }

    // Phase of a market: name, kind (BULLE, BAER), whether correction in a bull market, distance to the high in percent.
    class Phase(val name: String, val art: String, val korrektur: Boolean, val vomHoch: Double, val vomTief: Double? = null)

    private fun phaseTone(p: Phase): Int = if (p.art == "BAER") WidgetGrafik.ROT else if (p.korrektur) WidgetGrafik.GELB else WidgetGrafik.GRUEN

    // A bear market applies until the index is 20 % above its low; so next to the distance to the high is that to the low (round 8b, 934).
    private fun phaseSubtitle(p: Phase): String {
        val phase = S.widgetPhase(p.art, p.korrektur)
        val t = p.vomTief
        return if (p.art == "BAER" && t != null && t.isFinite()) phase + "  " + app.tryfolio.i18n.Runde8bTexte.t("mp.vomTief", Fmt.signedPct(t, 1)) else phase
    }

    // Market phase: phase of the first market large with distance to the high, a row of dots for all markets, one row per market.
    fun marketPhase(phasen: List<Phase>, stand: String, am: Long): WidgetKarte {
        val erste = phasen.firstOrNull()
        return WidgetKarte(
            S.mpTitel,
            phasen.map { WidgetZeile(it.name, Fmt.signedPct(it.vomHoch, 1), directionOf(it.vomHoch), unter = phaseSubtitle(it), einzeilig = true) },
            hinweis = S.widgetKeineDaten, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.MARKTPHASE), am = am,
            haupt = erste?.let { S.widgetPhase(it.art, it.korrektur) }.orEmpty(), hauptTon = erste?.let { phaseTone(it) } ?: WidgetGrafik.NEUTRAL,
            hauptUnter = erste?.let { it.name + "  " + Fmt.signedPct(it.vomHoch, 1) }.orEmpty(),
            grafik = if (phasen.size < 2) null else WidgetGrafik(WidgetGrafik.AMPELN, ton = phasen.map { phaseTone(it) }),
        )
    }

    // Statement of the situation: topic, name of the metric, value as text, whether it is notable.
    class Ereignis(val thema: String, val name: String, val wert: String, val auffaellig: Boolean)

    // Situation: the three most important events (notable ones first) with value; red where the metric is notable.
    fun situationOf(ereignisse: List<Ereignis>, stand: String, am: Long): WidgetKarte {
        val l = ereignisse.sortedByDescending { it.auffaellig }.take(8)
        val auff = ereignisse.count { it.auffaellig }
        return WidgetKarte(
            S.lbTitel, l.map { WidgetZeile(it.name, it.wert, if (it.auffaellig) false else null, unter = it.thema, einzeilig = true) },
            hinweis = S.widgetKeineDaten, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.LAGE), am = am,
            haupt = if (ereignisse.isEmpty()) "" else S.widgetSituationFlagged(auff), hauptTon = if (auff > 0) WidgetGrafik.ROT else WidgetGrafik.GRUEN,
        )
    }

    // Date: name, date fully formatted, addition (amount, quarter, country), whether from portfolio or watchlist, day since 1970.
    class Termin(val name: String, val datum: String, val zusatz: String, val eigen: Boolean, val tag: Long)

    // Dates: the next five, own and watched securities first on the same day and marked green. art is the
    // variant (dividenden, wirtschaft, quartale, ipo).
    fun eventsOf(artRoh: String, termine: List<Termin>, stand: String, am: Long): WidgetKarte {
        val art = WidgetVorgabe.eventBaseVariant(artRoh)
        val titel = when (art) {
            WidgetVorgabe.TERMIN_WIRTSCHAFT -> S.nkWiTitel
            WidgetVorgabe.TERMIN_QUARTALE -> S.qzTitel
            WidgetVorgabe.TERMIN_IPO -> S.ipos
            else -> S.nkDivTitel
        }
        val ziel = when (art) {
            WidgetVorgabe.TERMIN_WIRTSCHAFT -> "discover/economy"
            WidgetVorgabe.TERMIN_QUARTALE -> "discover/earnings"
            WidgetVorgabe.TERMIN_IPO -> "discover/ipos"
            else -> "discover/dividends"
        }
        val l = termine.sortedWith(compareBy<Termin> { it.tag }.thenByDescending { it.eigen }).take(8)
        return WidgetKarte(
            titel, l.map { WidgetZeile(it.name, it.datum, if (it.eigen) true else null, unter = it.zusatz, einzeilig = true) },
            hinweis = S.widgetTermineLeer, stand = stand, ziel = ziel, am = am,
        )
    }

    // Performance: return since the start of the year large with a curve, below it one year, internal rate of return and largest drop (all as
    // percent, null where there is no value).
    fun performance(ytd: Double?, jahr: Double?, izf: Double?, rueckgang: Double?, kurve: List<Double>, am: Long): WidgetKarte {
        val zeilen = listOfNotNull(
            jahr?.let { WidgetZeile(S.widgetEinJahr, Fmt.signedPct(it, 1), directionOf(it)) },
            izf?.let { WidgetZeile(S.widgetZinsfuss, Fmt.signedPct(it, 1), directionOf(it)) },
            rueckgang?.let { WidgetZeile(S.widgetRueckgang, Fmt.signedPct(-abs(it), 1), if (abs(it) > 0.0) false else null) },
        )
        return WidgetKarte(
            S.ptTitle("PERFORMANCE"), zeilen, hinweis = S.widgetKeineDaten, ziel = WidgetKarten.targetOf(WidgetKarten.PERFORMANCE), am = am,
            haupt = ytd?.let { Fmt.signedPct(it, 1) }.orEmpty(),
            hauptTon = ytd?.let { if (it > 0) WidgetGrafik.GRUEN else if (it < 0) WidgetGrafik.ROT else WidgetGrafik.NEUTRAL } ?: WidgetGrafik.NEUTRAL,
            hauptUnter = if (ytd == null) "" else S.widgetZeitJahr,
            grafik = if (kurve.size < 2) null else WidgetGrafik(
                WidgetGrafik.KURVE, kurve, listOf(if (kurve.last() >= kurve.first()) WidgetGrafik.GRUEN else WidgetGrafik.ROT),
            ),
        )
    }

    // Finding of the portfolio check: title, level (0 good, 1 caution, 2 critical, 3 note).
    class Befund(val titel: String, val stufe: Int)

    // Portfolio check: how many rules are in the green range, a row of traffic light dots, below it the worst findings.
    fun portfolioCheckCard(befunde: List<Befund>, am: Long): WidgetKarte {
        val bewertet = befunde.filter { it.stufe < 3 }
        val gut = bewertet.count { it.stufe == 0 }
        val schlecht = bewertet.filter { it.stufe > 0 }.sortedByDescending { it.stufe }
        val anteil = if (bewertet.isEmpty()) 1.0 else gut.toDouble() / bewertet.size
        return WidgetKarte(
            S.ptTitle("CHECK"),
            // First the rules with a finding, then those in the green range, as far as space allows
            (schlecht.map { WidgetZeile(it.titel, if (it.stufe == 2) S.widgetStufeKritisch else S.widgetStufeAchtung, false, einzeilig = true) } +
                bewertet.filter { it.stufe == 0 }.map { WidgetZeile(it.titel, S.widgetStufeGut, true, einzeilig = true) }).take(8),
            hinweis = S.widgetKeinePositionen, ziel = WidgetKarten.targetOf(WidgetKarten.DEPOTCHECK), am = am,
            haupt = if (bewertet.isEmpty()) "" else S.lbOfTotal(gut.toString(), bewertet.size.toString()),
            hauptTon = if (anteil >= 0.75) WidgetGrafik.GRUEN else if (anteil >= 0.5) WidgetGrafik.GELB else WidgetGrafik.ROT,
            hauptUnter = if (bewertet.isEmpty()) "" else S.widgetCheckGruen,
            grafik = if (bewertet.isEmpty()) null else WidgetGrafik(WidgetGrafik.AMPELN, ton = bewertet.map { when (it.stufe) { 0 -> WidgetGrafik.GRUEN; 1 -> WidgetGrafik.GELB; else -> WidgetGrafik.ROT } }),
        )
    }

    // Share of an asset class in the portfolio (0 to 1).
    class Anteil(val name: String, val anteil: Double)

    // Diversification: share of the largest position large, a bar by asset classes and the classes below.
    fun dispersionOf(groessteName: String?, groessterAnteil: Double?, klassen: List<Anteil>, am: Long): WidgetKarte {
        val l = klassen.filter { it.anteil > 0.0 }.sortedByDescending { it.anteil }
        return WidgetKarte(
            S.ptTitle("DIVERSIFICATION"), l.take(8).map { WidgetZeile(it.name, Fmt.pct(it.anteil * 100, 0), einzeilig = true) },
            hinweis = S.widgetKeinePositionen, ziel = WidgetKarten.targetOf(WidgetKarten.STREUUNG), am = am,
            haupt = groessterAnteil?.let { Fmt.pct(it * 100, 0) }.orEmpty(),
            hauptTon = groessterAnteil?.let { if (it >= 0.35) WidgetGrafik.ROT else if (it >= 0.2) WidgetGrafik.GELB else WidgetGrafik.GRUEN } ?: WidgetGrafik.NEUTRAL,
            hauptUnter = if (groessteName == null) "" else S.largestPosition + "  " + groessteName,
            grafik = if (l.isEmpty()) null else WidgetGrafik(WidgetGrafik.BALKEN, l.map { it.anteil }, l.indices.map { 4 + it % 6 }),
        )
    }

    // Category in rebalancing: name, actual and target share in percent (0 to 100).
    class Abweichung(val name: String, val ist: Double, val ziel: Double)

    // Rebalancing: largest deviation from the target weights large, below it per category the deviation in trade direction
    // (too little = plus and green, too much = minus and red) with actual and target.
    fun rebalanceCard(kategorien: List<Abweichung>, am: Long): WidgetKarte {
        val l = kategorien.sortedByDescending { abs(it.ist - it.ziel) }
        val max = l.firstOrNull()?.let { abs(it.ist - it.ziel) }
        return WidgetKarte(
            S.ptTitle("REBALANCE"),
            l.take(8).map {
                val d = it.ziel - it.ist
                WidgetZeile(
                    it.name, (if (d > 0.05) "+" else if (d < -0.05) "−" else "") + Fmt.num(abs(d), 1) + " " + S.fwPunkte, if (d > 0.05) true else if (d < -0.05) false else null,
                    unter = Fmt.pct(it.ist, 1) + " → " + Fmt.pct(it.ziel, 1), einzeilig = true,
                )
            },
            hinweis = S.widgetKeinePositionen, ziel = WidgetKarten.targetOf(WidgetKarten.UMSCHICHTEN), am = am,
            haupt = max?.let { Fmt.num(it, 1) + " " + S.fwPunkte }.orEmpty(),
            hauptTon = max?.let { if (it < 2.0) WidgetGrafik.GRUEN else if (it < 5.0) WidgetGrafik.GELB else WidgetGrafik.ROT } ?: WidgetGrafik.NEUTRAL,
            hauptUnter = if (max == null) "" else S.widgetGroessteAbweichung,
        )
    }

    // Crisis: name, change of the portfolio in this crisis as a share (-0.3 = minus 30 percent).
    class Krise(val name: String, val aenderung: Double)

    // Crash test: the worst case in percent large, below it the other crises.
    fun crashTestCard(krisen: List<Krise>, am: Long): WidgetKarte {
        val l = krisen.sortedBy { it.aenderung }
        val schlimm = l.firstOrNull()
        return WidgetKarte(
            S.ptTitle("CRASH"), l.drop(1).take(7).map { WidgetZeile(it.name, Fmt.signedPct(it.aenderung * 100, 0), directionOf(it.aenderung), einzeilig = true) },
            hinweis = S.widgetKeineDaten, ziel = WidgetKarten.targetOf(WidgetKarten.CRASHTEST), am = am,
            haupt = schlimm?.let { Fmt.signedPct(it.aenderung * 100, 0) }.orEmpty(),
            hauptTon = schlimm?.let { if (it.aenderung <= -0.3) WidgetGrafik.ROT else if (it.aenderung <= -0.15) WidgetGrafik.GELB else WidgetGrafik.GRUEN } ?: WidgetGrafik.NEUTRAL,
            hauptUnter = schlimm?.name.orEmpty(),
        )
    }


    // ------------------------------------------------------------ Since 0.78

    // Symbol without exchange suffix and without the characters of indices, short enough for the title line.
    private fun tickerOf(symbol: String): String = symbol.substringBefore('.').removePrefix("^").ifBlank { symbol }

    // Title with addition: the symbol, for a purely numeric symbol the name; without a name only the title is shown.
    private fun titleWithSymbol(titel: String, symbol: String, name: String): String {
        val z = if (app.tryfolio.engine.HeatmapBeschriftung.isDigitsOnly(symbol)) name.trim() else tickerOf(symbol)
        return if (z.isEmpty()) titel else "$titel  $z"
    }

    private fun toneOf(v: Double): Int = if (v > 0) WidgetGrafik.GRUEN else if (v < 0) WidgetGrafik.ROT else WidgetGrafik.NEUTRAL

    // Bars from the center: the decline on the left (red), the rise on the right (green), both in proportion to max.
    private fun centeredBars(v: Double, max: Double): List<Double> {
        if (max <= 0.0) return listOf(0.0, 0.0)
        val a = (abs(v) / max).coerceIn(0.0, 1.0)
        return if (v < 0) listOf(a, 0.0) else listOf(0.0, a)
    }

    // Basket of the theme baskets: name, median of the change in percent, number of rising and of all securities.
    class Korb(val name: String, val median: Double, val steigend: Int, val anzahl: Int)

    // Theme baskets: how many baskets are up large, below it the baskets sorted by median, each with a bar for
    // the share of rising securities. A small widget shows the strongest and the weakest basket.
    fun topicsOf(koerbe: List<Korb>, stand: String, am: Long): WidgetKarte {
        val l = koerbe.filter { it.anzahl > 0 }.sortedByDescending { it.median }
        val plus = l.count { it.median > 0 }
        return WidgetKarte(
            S.korbTitel,
            l.map { k ->
                WidgetZeile(
                    k.name, Fmt.signedPct(k.median, 1), directionOf(k.median), unter = S.basketRising(k.steigend, k.anzahl),
                    balken = listOf(k.steigend.toDouble() / k.anzahl), einzeilig = true,
                )
            },
            hinweis = S.widgetKeineDaten, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.THEMEN), am = am, ausgewogen = true,
            haupt = if (l.isEmpty()) "" else S.lbOfTotal(plus.toString(), l.size.toString()),
            hauptTon = if (plus * 2 > l.size) WidgetGrafik.GRUEN else if (plus * 2 < l.size) WidgetGrafik.ROT else WidgetGrafik.NEUTRAL,
            hauptUnter = if (l.isEmpty()) "" else S.widgetKoerbePlus,
        )
    }

    // Security with its share in the movement of the index in percentage points (weight times change).
    class Treiber(val kuerzel: String, val symbol: String, val punkte: Double, val ersatz: String = "")

    // Moves the index: the total movement large, below it the drivers upwards and downwards alternating (the biggest
    // upward driver first) as bars from the center. quelle is the index of the heatmap, name its title.
    fun indexMoversCard(name: String, quelle: String, gesamt: Double, hoch: List<Treiber>, runter: List<Treiber>, stand: String, am: Long): WidgetKarte {
        val max = (hoch + runter).maxOfOrNull { abs(it.punkte) } ?: 0.0
        val zeilen = ArrayList<WidgetZeile>()
        for (i in 0 until maxOf(hoch.size, runter.size).coerceAtMost(4)) {
            for (t in listOfNotNull(hoch.getOrNull(i), runter.getOrNull(i))) {
                zeilen += WidgetZeile(t.kuerzel, Fmt.signedPoints(t.punkte, 2), directionOf(t.punkte), ziel = WidgetZiel.instrumentLink(t.symbol), balken = centeredBars(t.punkte, max), einzeilig = true, ersatz = t.ersatz)
            }
        }
        return WidgetKarte(
            S.indexBeitragTitel, zeilen, hinweis = S.widgetKeineDaten, stand = stand, ziel = WidgetZiel.heatmapFor(quelle, 0), am = am,
            haupt = if (zeilen.isEmpty()) "" else Fmt.signedPct(gesamt, 2), hauptTon = toneOf(gesamt), hauptUnter = if (zeilen.isEmpty()) "" else name,
        )
    }

    // Industry (sector ETF): name and change of the day in percent.
    class Sektor(val name: String, val tag: Double)

    // Sectors: how many industries are up large, below it all industries sorted by daily change, each with a bar
    // from the center. A small widget shows the strongest and the weakest.
    fun sectorsCard(l: List<Sektor>, stand: String, am: Long): WidgetKarte {
        val s = l.sortedByDescending { it.tag }
        val max = s.maxOfOrNull { abs(it.tag) } ?: 0.0
        val plus = s.count { it.tag > 0 }
        return WidgetKarte(
            S.stTitel, s.map { WidgetZeile(it.name, Fmt.signedPct(it.tag, 1), directionOf(it.tag), balken = centeredBars(it.tag, max), einzeilig = true) },
            hinweis = S.widgetKeineDaten, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.SEKTOREN), am = am, ausgewogen = true,
            haupt = if (s.isEmpty()) "" else S.lbOfTotal(plus.toString(), s.size.toString()),
            hauptTon = if (plus * 2 > s.size) WidgetGrafik.GRUEN else if (plus * 2 < s.size) WidgetGrafik.ROT else WidgetGrafik.NEUTRAL,
            hauptUnter = if (s.isEmpty()) "" else S.widgetSektorenPlus,
        )
    }

    // Buy and sell side of a sector in Congress: totals (dollars, middle of the ranges) and number of transactions.
    class FlussSektor(val name: String, val kauf: Double, val verkauf: Double, val kaeufe: Int, val verkaeufe: Int)

    private fun signOf(v: Double, text: String): String = (if (v < 0) "−" else if (v > 0) "+" else "") + text

    // Congress flow: the balance of purchases and sales large, below it the sectors with the largest total, each with a
    // bar from the center (sales on the left, purchases on the right, in proportion to the largest side) and the balance as value.
    fun congressFlowCard(sektoren: List<FlussSektor>, stand: String, am: Long): WidgetKarte {
        val l = sektoren.sortedByDescending { it.kauf + it.verkauf }.take(6)
        val max = sektoren.maxOfOrNull { maxOf(it.kauf, it.verkauf) } ?: 0.0
        val saldo = sektoren.sumOf { it.kauf - it.verkauf }
        return WidgetKarte(
            S.flTitel,
            l.map { f ->
                val netto = f.kauf - f.verkauf
                WidgetZeile(
                    f.name, signOf(netto, Fmt.compactDollar(abs(netto))), directionOf(netto), unter = S.widgetFlowCount(f.kaeufe, f.verkaeufe), einzeilig = true,
                    balken = if (max <= 0.0) emptyList() else listOf((f.verkauf / max).coerceIn(0.0, 1.0), (f.kauf / max).coerceIn(0.0, 1.0)),
                )
            },
            hinweis = S.widgetFlussLeer, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.KONGRESSFLOW), am = am,
            haupt = if (l.isEmpty()) "" else signOf(saldo, Fmt.compactDollar(abs(saldo))), hauptTon = toneOf(saldo),
            hauptUnter = if (l.isEmpty()) "" else S.widgetFlussNetto,
        )
    }

    // A security from the writer tool: name, symbol, call or put, strike price, premium and expiry fully formatted,
    // annual return as a share (0.2 = 20 percent).
    // Strike and premium in USD, expiry in ms; formatting happens when the card is built, so that it follows a language change
    class Stillhalt(val name: String, val symbol: String, val call: Boolean, val strike: Double, val praemie: Double, val verfall: Long, val rendite: Double)

    // Writer: the three securities with the highest annual return, per security the better of put and call. The best return large,
    // the rows with bars in proportion to the best.
    fun optionWritersCard(werte: List<Stillhalt>, stand: String, am: Long): WidgetKarte {
        val l = werte.groupBy { it.symbol }.map { (_, v) -> v.maxBy { it.rendite } }.sortedByDescending { it.rendite }.take(4)
        val max = l.firstOrNull()?.rendite ?: 0.0
        return WidgetKarte(
            S.ptTitle("STILLHALTER"),
            l.map { w ->
                WidgetZeile(
                    w.name + " " + (if (w.call) S.slCall else S.slPut) + " " + Fmt.price(w.strike, "$"), Fmt.pct(w.rendite * 100, 1),
                    einzeilig = true, ersatz = w.symbol.substringBefore('.') + " " + (if (w.call) S.slCall else S.slPut) + " " + Fmt.price(w.strike, "$"),
                    unter = S.slPraemie + " " + Fmt.price(w.praemie, "$") + "  " + Fmt.dayMonthNum(w.verfall), ziel = WidgetZiel.instrumentLink(w.symbol),
                    balken = if (max <= 0.0) emptyList() else listOf((w.rendite / max).coerceIn(0.0, 1.0)),
                )
            },
            hinweis = S.widgetStillhalterLeer, stand = stand, ziel = WidgetKarten.targetOf(WidgetKarten.STILLHALTER), am = am,
            haupt = if (l.isEmpty()) "" else Fmt.pct(max * 100, 1), hauptUnter = if (l.isEmpty()) "" else S.slRenditeJahr,
        )
    }

    // Row of the signals box: name and value fully formatted, the sell and the buy side as magnitudes (amount or
    // number, only in relation to each other).
    class Signal(val name: String, val wert: String, val verkauf: Double, val kauf: Double)

    // Signals of a security: the rows of the box on the security page, each with a bar from the center (sell side on the left,
    // buy side on the right, the larger side full). No rating, no color in the value.
    fun signalsOf(symbol: String, zeilen: List<Signal>, stand: String, am: Long, name: String = ""): WidgetKarte = WidgetKarte(
        titleWithSymbol(S.sigTitel, symbol, name),
        zeilen.take(4).map { z ->
            val m = maxOf(z.kauf, z.verkauf)
            // The value is in the small line below the name: it is too long for the line of the name
            WidgetZeile(z.name, unter = z.wert, balken = if (m <= 0.0) emptyList() else listOf(z.verkauf / m, z.kauf / m))
        },
        hinweis = S.widgetSignaleLeer, stand = stand, ziel = WidgetZiel.instrumentLink(symbol), am = am,
    )

    // Volatility of a security: the ratio of IV30 to realized volatility large, below it IV30 and realized as bars
    // in proportion to the larger one and, as soon as available, the IV rank (share 0 to 1).
    fun volatilityCard(symbol: String, iv30: Double?, rv30: Double?, verhaeltnis: Double?, rang: Double?, stand: String, am: Long, name: String = ""): WidgetKarte {
        val max = maxOf(iv30 ?: 0.0, rv30 ?: 0.0)
        fun barFor(v: Double) = if (max <= 0.0) emptyList() else listOf((v / max).coerceIn(0.0, 1.0))
        val zeilen = listOfNotNull(
            iv30?.let { WidgetZeile(S.opIv30, Fmt.pct(it * 100, 1), balken = barFor(it), einzeilig = true) },
            rv30?.let { WidgetZeile(S.opRv30, Fmt.pct(it * 100, 1), balken = barFor(it), einzeilig = true) },
            rang?.let { WidgetZeile(S.opIvRang, Fmt.pct(it * 100, 0), balken = listOf(it.coerceIn(0.0, 1.0)), einzeilig = true) },
        )
        return WidgetKarte(
            titleWithSymbol(S.opVola, symbol, name), zeilen, hinweis = S.widgetVolaLeer, stand = stand, ziel = WidgetZiel.instrumentLink(symbol), am = am,
            haupt = verhaeltnis?.let { Fmt.num(it, 2) }.orEmpty(), hauptUnter = if (verhaeltnis == null) "" else S.opIvZuRv,
        )
    }

    // ------------------------------------------------------------ Since 0.77

    // Security of the list "Alle Fonds im Quartal": label already chosen (short, without spaces), number of net buyers
    // and inflow in dollars.
    class Gekauft(val bezeichnung: String, val netto: Int, val zufluss: Double)

    // Most bought: the securities with the most net buyers, each with number, inflow below and a bar in proportion
    // to the strongest security. Quarter and "Netto-Kaeufer" are in the status line.
    fun mostBoughtCard(werte: List<Gekauft>, quartal: String, am: Long): WidgetKarte {
        val l = werte.filter { it.netto > 0 }.take(8)
        val max = l.maxOfOrNull { it.netto } ?: 0
        return WidgetKarte(
            S.g13Gekauft,
            l.map { w ->
                WidgetZeile(
                    // On the right the number of funds; the small line names the unit and the inflow without repeating the number
                    w.bezeichnung, Fmt.num(w.netto.toDouble(), 0), true, unter = S.widgetFunds("").trim() + "  " + S.widgetInflow(Fmt.compactDollar(w.zufluss)),
                    balken = if (max <= 0) emptyList() else listOf(w.netto.toDouble() / max), einzeilig = true,
                )
            },
            hinweis = S.widgetGekauftLeer, stand = if (l.isEmpty()) "" else S.widgetBoughtAsOf(quartal),
            ziel = WidgetKarten.targetOf(WidgetKarten.MEISTGEKAUFT), am = am,
        )
    }

    // House of the ranking: name, hit rate (0 to 1) and number of ratings.
    class Haus(val name: String, val quote: Double, val urteile: Int)

    // House ranking: the three houses with the highest hit rate, each with share, number of ratings below and bar.
    fun firmsCard(l: List<Haus>, am: Long): WidgetKarte {
        val drei = l.take(6)
        return WidgetKarte(
            S.hrTitel,
            drei.map { h ->
                WidgetZeile(
                    h.name, Fmt.pct(h.quote * 100, 0), unter = S.hrRatings(Fmt.num(h.urteile.toDouble(), 0)),
                    balken = listOf(h.quote.coerceIn(0.0, 1.0)), einzeilig = true,
                )
            },
            hinweis = S.hrKeine, stand = if (drei.isEmpty()) "" else S.widgetTrefferanteil, ziel = WidgetKarten.targetOf(WidgetKarten.HAEUSER),
            am = am,
        )
    }
}
