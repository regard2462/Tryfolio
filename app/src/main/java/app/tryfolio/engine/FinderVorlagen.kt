package app.tryfolio.engine

import java.time.Instant
import java.time.ZoneOffset

// Presets and hard limits in the stock finder (5.94). Each limit
// checks a field against lower and upper bound (both inclusive). The fields come from three stages: the
// bulk fetch for the whole market, the individual fetch (profile) and the daily closing prices of one year. If a value is missing
// from a stage not yet loaded for the stock, the stock counts as unchecked instead of eliminated; this way
// the UI loads the second and third stage only for securities that have already passed the first.
// Limits in euros (price, market value) correspond to the dollar limits of the presets without conversion.
object FinderVorlagen {

    // BILANZ (0.78): annual financial statements; the finder loads them for the whole market on its own
    enum class Stufe { SAMMEL, EINZEL, KERZEN, BILANZ }

    enum class Einheit { PROZENT, FAKTOR, EURO, STUECK, TAGE, PUNKTE, JA }

    enum class Feld(val stufe: Stufe, val einheit: Einheit) {
        BOERSENWERT(Stufe.SAMMEL, Einheit.EURO), KURS(Stufe.SAMMEL, Einheit.EURO),
        KGV(Stufe.SAMMEL, Einheit.FAKTOR), KGV_ERWARTET(Stufe.SAMMEL, Einheit.FAKTOR), KBV(Stufe.SAMMEL, Einheit.FAKTOR),
        DIVIDENDE(Stufe.SAMMEL, Einheit.PROZENT), NOTE(Stufe.SAMMEL, Einheit.PUNKTE),
        JAHR(Stufe.SAMMEL, Einheit.PROZENT), LINIE200(Stufe.SAMMEL, Einheit.PROZENT), LINIE50(Stufe.SAMMEL, Einheit.PROZENT),
        // 50-day line against 200-day line in percent
        SMA50_200(Stufe.SAMMEL, Einheit.PROZENT),
        TAG(Stufe.SAMMEL, Einheit.PROZENT),
        // open against the previous day's close
        LUECKE(Stufe.SAMMEL, Einheit.PROZENT),
        VOLUMEN(Stufe.SAMMEL, Einheit.STUECK), VOLUMEN_SCHNITT(Stufe.SAMMEL, Einheit.STUECK),
        // today's volume divided by the average of the last ten trading days (RelativesVolumen), from the bulk fetch
        REL_VOLUMEN(Stufe.SAMMEL, Einheit.FAKTOR),
        // distance to the 52-week high (0 or negative) and to the 52-week low (0 or positive)
        HOCH52(Stufe.SAMMEL, Einheit.PROZENT), TIEF52(Stufe.SAMMEL, Einheit.PROZENT),
        // days until the next earnings date
        ZAHLEN_TAGE(Stufe.SAMMEL, Einheit.TAGE),
        PEG(Stufe.EINZEL, Einheit.FAKTOR), ROE(Stufe.EINZEL, Einheit.PROZENT), ROA(Stufe.EINZEL, Einheit.PROZENT),
        VERSCHULDUNG(Stufe.EINZEL, Einheit.FAKTOR), LEER(Stufe.EINZEL, Einheit.PROZENT), BRUTTOMARGE(Stufe.EINZEL, Einheit.PROZENT),
        // profit and revenue of the last quarter against the same quarter of the previous year, expected earnings growth in the current and
        // in the following fiscal year and per year over five years (from P/E divided by PEG where Yahoo does not give it)
        GEWINN_QUARTAL(Stufe.EINZEL, Einheit.PROZENT), UMSATZ_QUARTAL(Stufe.EINZEL, Einheit.PROZENT),
        GEWINN_JAHR(Stufe.EINZEL, Einheit.PROZENT), GEWINN_FOLGEJAHR(Stufe.EINZEL, Einheit.PROZENT), GEWINN_FUENF(Stufe.EINZEL, Einheit.PROZENT),
        INSTITUTIONEN(Stufe.EINZEL, Einheit.PROZENT), BETA(Stufe.EINZEL, Einheit.FAKTOR),
        LIQUIDITAET(Stufe.EINZEL, Einheit.FAKTOR), LIQUIDITAET_SCHNELL(Stufe.EINZEL, Einheit.FAKTOR), AUSSCHUETTUNG(Stufe.EINZEL, Einheit.PROZENT),
        RSI(Stufe.KERZEN, Einheit.PUNKTE), LINIE20(Stufe.KERZEN, Einheit.PROZENT), WOCHE(Stufe.KERZEN, Einheit.PROZENT),
        JAHRESANFANG(Stufe.KERZEN, Einheit.PROZENT),
        // distance of the closing price from the highest close of the last 20 or 50 trading days (0 = new high)
        HOCH20(Stufe.KERZEN, Einheit.PROZENT), HOCH50(Stufe.KERZEN, Einheit.PROZENT),
        // 1 if the 20-day line has crossed above the 50-day line in the last five trading days
        KREUZUNG(Stufe.KERZEN, Einheit.JA),
        // [0.72] scale of the metrics from BullBear, -100 to +100
        WAAGE(Stufe.EINZEL, Einheit.PUNKTE),
        // [0.76] from the profile: cash minus debt, free cash flow and buybacks of the last twelve months, each in
        // percent of market value. RUECKKAUF_BETRAG is the buyback in euros (fetch), the yield is computed from it.
        NETTOKASSE(Stufe.EINZEL, Einheit.PROZENT), FCF_RENDITE(Stufe.EINZEL, Einheit.PROZENT),
        RUECKKAUF_RENDITE(Stufe.EINZEL, Einheit.PROZENT), RUECKKAUF_BETRAG(Stufe.EINZEL, Einheit.EURO),
        // [0.78] insider trend of the last 180 days from the filings on the device, -100 to +100
        INSIDER(Stufe.SAMMEL, Einheit.PUNKTE),
        // [0.88 wave 2] change in shares sold short against the previous month in percent (Yahoo, US securities only), negative: falling
        LEER_TREND(Stufe.EINZEL, Einheit.PROZENT),
        // [0.78] from the annual financial statements (FinderRaster.balanceSheetValues): revenue of the last fiscal year in euros, P/E on
        // the mean earnings of three years and its product with the P/B, current assets minus all liabilities in
        // percent of market value, EBIT divided by enterprise value and by net working capital plus property, plant and equipment,
        // market value divided by revenue, by operating and by free cash flow, net income divided by revenue
        UMSATZ(Stufe.BILANZ, Einheit.EURO), KGV_SCHNITT3(Stufe.BILANZ, Einheit.FAKTOR), GRAHAM_PRODUKT(Stufe.BILANZ, Einheit.FAKTOR),
        NETTO_UMLAUF(Stufe.BILANZ, Einheit.PROZENT), GEWINNRENDITE(Stufe.BILANZ, Einheit.PROZENT), KAPITALRENDITE(Stufe.BILANZ, Einheit.PROZENT),
        KUV(Stufe.BILANZ, Einheit.FAKTOR), KCF(Stufe.BILANZ, Einheit.FAKTOR), KFCF(Stufe.BILANZ, Einheit.FAKTOR), MARGE(Stufe.BILANZ, Einheit.PROZENT),
        // [0.90] from the annual financial statements (Scores090.balanceSheetValues): gross profit divided by total assets, enterprise value divided by EBITDA,
        // dividends plus buybacks in percent of market value, mean dividend in percent of market value (Bazin),
        // revenue growth per year over the available years
        GP_BILANZ(Stufe.BILANZ, Einheit.PROZENT), EV_EBITDA(Stufe.BILANZ, Einheit.FAKTOR), SHAREHOLDER_YIELD(Stufe.BILANZ, Einheit.PROZENT),
        BAZIN_RENDITE(Stufe.BILANZ, Einheit.PROZENT), UMSATZ_WACHSTUM(Stufe.BILANZ, Einheit.PROZENT),
    }

    // [0.78] anteil: additionally only the cheapest part of the market (0 to 1, the lowest values, with oben the
    // highest). spitze: only the n lowest (with oben highest) of the securities that meet everything else. wahl: counts
    // together with the other limits with wahl as „mindestens n von m“ (at least n of m) (Vorlage.mindestens). Evaluation in FinderRaster.pruefen.
    data class Grenze(
        val feld: Feld, val min: Double? = null, val max: Double? = null,
        val anteil: Double? = null, val spitze: Int = 0, val oben: Boolean = false, val wahl: Boolean = false,
    ) {
        fun fitsTo(v: Double): Boolean = (min == null || v >= min) && (max == null || v <= max)
    }

    private const val TAG_MS = 86_400_000L

    // value of a field; null if it is missing.
    fun valueFor(d: Aktienfinder.Daten, f: Feld, jetzt: Long = System.currentTimeMillis()): Double? = when (f) {
        Feld.BOERSENWERT -> d.boersenwert
        Feld.KGV -> d.kgv
        Feld.KGV_ERWARTET -> d.kgvErwartet
        Feld.KBV -> d.kbv
        Feld.DIVIDENDE -> d.dividende ?: if (d.kgv != null || d.boersenwert != null) 0.0 else null
        Feld.NOTE -> d.note
        Feld.JAHR -> d.jahr
        Feld.LINIE200 -> d.linie200
        Feld.ZAHLEN_TAGE -> d.zahlenTermin?.let { (it - jetzt).toDouble() / TAG_MS }
        Feld.WAAGE -> BullBear.scaleFromFinderData(d, jetzt)?.wert?.toDouble()
        Feld.NETTOKASSE -> percentOfMarketCap(d, ((d.kasse ?: 0.0) - (d.schulden ?: 0.0)).takeIf { d.kasse != null || d.schulden != null })
        Feld.FCF_RENDITE -> percentOfMarketCap(d, d.freierCashflow)
        Feld.RUECKKAUF_RENDITE -> percentOfMarketCap(d, d.werte[Feld.RUECKKAUF_BETRAG])
        Feld.INSIDER -> d.insider?.toDouble()
        Feld.GRAHAM_PRODUKT -> {
            val k = d.werte[Feld.KGV_SCHNITT3]
            val b = d.kbv
            if (k != null && b != null && b > 0) k * b else null
        }
        Feld.PEG -> d.peg
        Feld.ROE -> d.eigenkapitalRendite
        Feld.VERSCHULDUNG -> d.verschuldung
        Feld.LEER -> d.leer
        Feld.GEWINN_FUENF -> d.werte[Feld.GEWINN_FUENF] ?: run {
            val k = d.kgv
            val p = d.peg
            if (k != null && p != null && k > 0 && p > 0) k / p else null
        }
        else -> d.werte[f]
    }

    // fields of ws/fundamentals-timeseries for the buyback (annual value and the last twelve months).
    val RUECKKAUF_FELDER = listOf("trailingRepurchaseOfCapitalStock", "annualRepurchaseOfCapitalStock")

    // buyback of own shares in the reporting currency, positive: the latest value of the last twelve months, otherwise the
    // latest fiscal year. null if Yahoo lists no buyback or the value is not positive.
    fun parseBuybackAmount(text: String): Double? {
        val wurzel = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject }.getOrNull() ?: return null
        val ergebnis = ((wurzel["timeseries"] as? kotlinx.serialization.json.JsonObject)?.get("result") as? kotlinx.serialization.json.JsonArray).orEmpty()
        var laufend: Pair<String, Double>? = null
        var jahr: Pair<String, Double>? = null
        for (e in ergebnis) {
            val o = e as? kotlinx.serialization.json.JsonObject ?: continue
            val typ = ((o["meta"] as? kotlinx.serialization.json.JsonObject)?.get("type") as? kotlinx.serialization.json.JsonArray)
                ?.firstOrNull()?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: continue
            for (p in (o[typ] as? kotlinx.serialization.json.JsonArray).orEmpty()) {
                val po = p as? kotlinx.serialization.json.JsonObject ?: continue
                val datum = (po["asOfDate"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: continue
                val roh = ((po["reportedValue"] as? kotlinx.serialization.json.JsonObject)?.get("raw") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                if (typ.startsWith("trailing")) { if (laufend == null || datum > laufend.first) laufend = datum to roh }
                else if (jahr == null || datum > jahr.first) jahr = datum to roh
            }
        }
        // Yahoo lists payments in the cash flow as negative
        val v = (laufend ?: jahr)?.second ?: return null
        return (-v).takeIf { it > 0 }
    }

    // amount in euros in percent of market value; null without amount or market value.
    private fun percentOfMarketCap(d: Aktienfinder.Daten, betrag: Double?): Double? {
        val b = d.boersenwert ?: return null
        return if (betrag != null && b > 0 && betrag.isFinite()) betrag / b * 100.0 else null
    }

    // whether the stage of a field is already loaded for this stock.
    fun isStageLoaded(d: Aktienfinder.Daten, s: Stufe): Boolean = when (s) {
        Stufe.SAMMEL -> d.mitSammel
        Stufe.EINZEL -> d.mitDetails
        Stufe.KERZEN -> d.mitKerzen
        // banks and insurers have no annual financial statements in the finder: there is nothing to load there
        Stufe.BILANZ -> d.mitAbschluss || !Aktienfinder.withFinancials(d.branche)
    }

    enum class Pruefung { JA, NEIN, OFFEN }

    // JA if all limits are met; NEIN as soon as one is not met or a value is missing although its stage is loaded; otherwise OFFEN.
    fun verify(d: Aktienfinder.Daten, grenzen: List<Grenze>, jetzt: Long = System.currentTimeMillis()): Pruefung {
        var offen = false
        for (g in grenzen) {
            val v = valueFor(d, g.feld, jetzt)
            if (v == null) {
                // without a reported short position a pure upper limit counts as met: outside the US the
                // registers report only positions from 0.5 %, no report means little short selling
                if (g.feld == Feld.LEER && g.min == null && isStageLoaded(d, g.feld.stufe)) continue
                if (isStageLoaded(d, g.feld.stufe)) return Pruefung.NEIN
                offen = true
            } else if (!g.fitsTo(v)) return Pruefung.NEIN
        }
        return if (offen) Pruefung.OFFEN else Pruefung.JA
    }

    // which later stages a selection needs (limits and sort field).
    fun levelsOf(grenzen: List<Grenze>, sortierfeld: Feld? = null): Set<Stufe> =
        (grenzen.map { it.feld.stufe } + listOfNotNull(sortierfeld?.stufe)).toSet() - Stufe.SAMMEL

    // fields of the third stage from daily closing prices (time in ms, ascending); empty with fewer than 60 prices.
    fun candleMetrics(zeiten: List<Long>, schluss: List<Double>): Map<Feld, Double> {
        val n = minOf(zeiten.size, schluss.size)
        if (n < 60) return emptyMap()
        val c = schluss.take(n)
        val t = zeiten.take(n)
        val letzter = c.last()
        if (!(letzter > 0)) return emptyMap()
        val aus = HashMap<Feld, Double>()
        Indikatoren.rsi(c).last()?.let { aus[Feld.RSI] = it }
        val sma20 = Indikatoren.sma(c, 20)
        val sma50 = Indikatoren.sma(c, 50)
        sma20.last()?.takeIf { it > 0 }?.let { aus[Feld.LINIE20] = (letzter / it - 1) * 100 }
        c[n - 6].takeIf { it > 0 }?.let { aus[Feld.WOCHE] = (letzter / it - 1) * 100 }
        // last close of the previous year as basis for the year-to-date return
        val jahr = Instant.ofEpochMilli(t.last()).atZone(ZoneOffset.UTC).year
        val anfang = java.time.LocalDate.of(jahr, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val basis = t.indexOfLast { it < anfang }
        if (basis >= 0 && c[basis] > 0) aus[Feld.JAHRESANFANG] = (letzter / c[basis] - 1) * 100
        aus[Feld.HOCH20] = (letzter / c.takeLast(20).max() - 1) * 100
        aus[Feld.HOCH50] = (letzter / c.takeLast(50).max() - 1) * 100
        val kreuz = (n - 5 until n).any { i ->
            val a0 = sma20[i - 1]; val b0 = sma50[i - 1]; val a1 = sma20[i]; val b1 = sma50[i]
            a0 != null && b0 != null && a1 != null && b1 != null && a0 <= b0 && a1 > b1
        }
        val obenAuf = sma20.last()?.let { a -> sma50.last()?.let { b -> a > b } } == true
        aus[Feld.KREUZUNG] = if (kreuz && obenAuf) 1.0 else 0.0
        return aus
    }

    // a preset: preset number, limits, sorting (null = total score), US securities only, and whether
    // conditions are missing or approximated (text in the UI).
    data class Vorlage(
        val id: String, val nummer: Int, val grenzen: List<Grenze>,
        val sortierung: Feld? = null, val aufsteigend: Boolean = false,
        val nurUs: Boolean = false, val unvollstaendig: Boolean = false,
        // [0.78] at least this many of the limits with wahl must be met; catalog industries that do not take part; fields of the
        // rank sum by which the preset orders (smallest sum first, takes precedence over sorting by a field)
        val mindestens: Int = 0, val ohneBranchen: Set<String> = emptySet(), val rang: List<FinderRaster.Rangfeld> = emptyList(),
    )

    private fun g(f: Feld, min: Double? = null, max: Double? = null) = Grenze(f, min, max)
    private const val MIO = 1e6
    private const val MRD = 1e9

    // 22 presets, since 0.76 plus 8 more (numbers 24 to 31), since 0.78 nine selection grids (32 to 40) and three setups (41 to 43); number 20 equals 10 „Ausbruch“ and appears only once.
    // Also since 5.94 the gap scanner as 22 and 23: open at least 3 % above or below the previous day's close.
    val VORLAGEN: List<Vorlage> = listOf(
        Vorlage("LEERVERKAUFT", 1, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.VOLUMEN_SCHNITT, 500_000.0), g(Feld.VOLUMEN, 500_000.0),
            g(Feld.KURS, 3.0), g(Feld.REL_VOLUMEN, 1.0), g(Feld.LEER, 20.0),
        ), Feld.LEER, nurUs = true, unvollstaendig = true),
        Vorlage("SQUEEZE", 2, listOf(
            g(Feld.VOLUMEN_SCHNITT, 100_000.0), g(Feld.INSTITUTIONEN, max = 50.0), g(Feld.KURS, 2.0), g(Feld.LEER, 15.0),
        ), Feld.LEER, nurUs = true),
        Vorlage("ZAHLENLUECKE", 3, listOf(
            g(Feld.ZAHLEN_TAGE, 0.0, 2.0), g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.VOLUMEN, 50_000.0),
            g(Feld.LEER, max = 25.0), g(Feld.LUECKE, 2.0),
        ), Feld.LUECKE, unvollstaendig = true),
        Vorlage("INSOLVENZ", 4, listOf(g(Feld.KBV, 0.001, 0.999), g(Feld.LEER, 30.0)), Feld.LEER, nurUs = true),
        Vorlage("WOCHENTIEF", 5, listOf(
            g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.LINIE200, 0.0), g(Feld.SMA50_200, 0.0), g(Feld.WOCHE, max = -0.01),
        ), Feld.WOCHE, aufsteigend = true, unvollstaendig = true),
        Vorlage("LINIENSPRUNG", 6, listOf(
            g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.VOLUMEN, 2 * MIO), g(Feld.REL_VOLUMEN, 1.0),
            g(Feld.LINIE20, 0.0), g(Feld.LINIE50, max = 0.0),
        ), Feld.WOCHE),
        Vorlage("UMKEHR", 7, listOf(
            g(Feld.KURS, 5.0), g(Feld.REL_VOLUMEN, 2.0), g(Feld.TAG, 0.01), g(Feld.RSI, max = 30.0),
        ), Feld.RSI, aufsteigend = true),
        Vorlage("UEBERVERKAUFT_ZAHLEN", 8, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.ZAHLEN_TAGE, 0.0, 31.0), g(Feld.GEWINN_QUARTAL, 15.0), g(Feld.BRUTTOMARGE, 20.0),
            g(Feld.VOLUMEN_SCHNITT, 750_000.0), g(Feld.VOLUMEN, 1 * MIO), g(Feld.JAHR, 10.0), g(Feld.RSI, max = 50.0),
        ), Feld.JAHRESANFANG, aufsteigend = true, unvollstaendig = true),
        Vorlage("HOECHSTSTAENDE", 9, listOf(
            g(Feld.NOTE, max = 2.0), g(Feld.KURS, max = 7.0), g(Feld.TAG, 0.01),
            g(Feld.HOCH20, 0.0), g(Feld.HOCH50, 0.0), g(Feld.HOCH52, -1.0),
        ), Feld.WOCHE, unvollstaendig = true),
        Vorlage("AUSBRUCH", 10, listOf(
            g(Feld.VERSCHULDUNG, max = 1.0), g(Feld.ROE, 20.0), g(Feld.VOLUMEN_SCHNITT, 100_000.0),
            g(Feld.HOCH50, 0.0), g(Feld.LINIE20, 0.0), g(Feld.LINIE50, 0.0), g(Feld.LINIE200, 0.0),
        ), Feld.WOCHE, unvollstaendig = true),
        Vorlage("KREUZUNG", 11, listOf(
            g(Feld.KGV, 0.01), g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.REL_VOLUMEN, 1.0),
            g(Feld.LEER, max = 5.0), g(Feld.BETA, 1.0), g(Feld.KREUZUNG, 1.0),
        )),
        Vorlage("GEWINNWACHSTUM", 12, listOf(
            g(Feld.GEWINN_QUARTAL, 25.0), g(Feld.GEWINN_JAHR, 25.0), g(Feld.GEWINN_FOLGEJAHR, 25.0), g(Feld.UMSATZ_QUARTAL, 25.0),
            g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.RSI, 50.0), g(Feld.LINIE200, 0.0),
        ), Feld.JAHRESANFANG),
        Vorlage("UMSATZWACHSTUM", 13, listOf(
            g(Feld.VERSCHULDUNG, max = 0.5), g(Feld.ROE, 15.0), g(Feld.UMSATZ_QUARTAL, 20.0), g(Feld.VOLUMEN_SCHNITT, 200_000.0),
            g(Feld.INSTITUTIONEN, 60.0), g(Feld.KURS, 5.0), g(Feld.LEER, max = 5.0),
        ), unvollstaendig = true),
        Vorlage("REL_VOLUMEN", 14, listOf(
            g(Feld.LIQUIDITAET, 1.0), g(Feld.GEWINN_QUARTAL, 15.0), g(Feld.LIQUIDITAET_SCHNELL, 1.0), g(Feld.UMSATZ_QUARTAL, 15.0),
            g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.KURS, 5.0), g(Feld.REL_VOLUMEN, 1.5), g(Feld.LINIE20, 0.0), g(Feld.SMA50_200, 0.0),
        ), Feld.REL_VOLUMEN),
        Vorlage("STETIG", 15, listOf(
            g(Feld.GEWINN_QUARTAL, 20.0), g(Feld.GEWINN_JAHR, 25.0), g(Feld.GEWINN_FOLGEJAHR, 15.0), g(Feld.GEWINN_FUENF, 0.01),
            g(Feld.ROE, 15.0), g(Feld.INSTITUTIONEN, 10.0), g(Feld.KURS, 15.0), g(Feld.TIEF52, 90.0), g(Feld.RSI, 50.0),
        ), Feld.JAHRESANFANG, unvollstaendig = true),
        Vorlage("HALTEN", 16, listOf(
            g(Feld.BOERSENWERT, 50 * MIO), g(Feld.LIQUIDITAET, 1.5), g(Feld.GEWINN_FUENF, 10.0), g(Feld.PEG, max = 1.0),
            g(Feld.ROE, 15.0), g(Feld.BETA, max = 1.5), g(Feld.LINIE20, 0.0),
        ), Feld.KGV_ERWARTET, aufsteigend = true),
        Vorlage("DIVIDENDENWACHSTUM", 17, listOf(
            g(Feld.BOERSENWERT, 10 * MRD), g(Feld.DIVIDENDE, 0.01), g(Feld.GEWINN_FOLGEJAHR, 5.0), g(Feld.GEWINN_FUENF, 5.0),
            g(Feld.AUSSCHUETTUNG, max = 50.0), g(Feld.KGV, max = 20.0), g(Feld.PEG, max = 1.0),
        ), Feld.KGV, aufsteigend = true),
        Vorlage("NIEDRIGES_KGV", 18, listOf(
            g(Feld.BOERSENWERT, max = 2 * MRD), g(Feld.KBV, 0.001, 1.0), g(Feld.KGV, max = 15.0), g(Feld.PEG, max = 1.0),
            g(Feld.ROA, 0.01), g(Feld.ROE, 0.01), g(Feld.KURS, 5.0),
        ), Feld.KGV, aufsteigend = true),
        Vorlage("CANSLIM", 19, listOf(
            g(Feld.GEWINN_QUARTAL, 25.0), g(Feld.HOCH52, -10.0), g(Feld.VOLUMEN_SCHNITT, 100_000.0), g(Feld.REL_VOLUMEN, 1.0),
            g(Feld.JAHR, 10.0), g(Feld.INSTITUTIONEN, 10.0), g(Feld.LINIE200, 0.0),
        ), unvollstaendig = true),
        Vorlage("NEBENWERTE_WACHSTUM", 21, listOf(
            g(Feld.BOERSENWERT, 300 * MIO, 2 * MRD), g(Feld.GEWINN_QUARTAL, 20.0), g(Feld.GEWINN_JAHR, 20.0),
            g(Feld.UMSATZ_QUARTAL, 20.0), g(Feld.VOLUMEN, 200_000.0),
        ), unvollstaendig = true),
        Vorlage("LUECKE_AUF", 22, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.VOLUMEN_SCHNITT, 200_000.0), g(Feld.KURS, 2.0), g(Feld.LUECKE, 3.0),
        ), Feld.LUECKE),
        Vorlage("LUECKE_AB", 23, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.VOLUMEN_SCHNITT, 200_000.0), g(Feld.KURS, 2.0), g(Feld.LUECKE, max = -3.0),
        ), Feld.LUECKE, aufsteigend = true),
        // [0.76] further presets after the quality and value lists of stocknear (only the idea, the limits are our own).
        Vorlage("NETTOKASSE", 24, listOf(g(Feld.BOERSENWERT, 300 * MIO), g(Feld.NETTOKASSE, 10.0)), Feld.NETTOKASSE),
        Vorlage("RUECKKAEUFE", 25, listOf(g(Feld.BOERSENWERT, 1 * MRD), g(Feld.RUECKKAUF_RENDITE, 2.0)), Feld.RUECKKAUF_RENDITE),
        Vorlage("FCF_RENDITE", 26, listOf(g(Feld.BOERSENWERT, 1 * MRD), g(Feld.FCF_RENDITE, 5.0)), Feld.FCF_RENDITE),
        Vorlage("KGV_ROE", 27, listOf(g(Feld.BOERSENWERT, 300 * MIO), g(Feld.KGV, 0.01), g(Feld.KGV, max = 15.0), g(Feld.ROE, 15.0)), Feld.KGV, aufsteigend = true),
        Vorlage("SOLIDE_DIVIDENDE", 28, listOf(
            g(Feld.BOERSENWERT, 2 * MRD), g(Feld.DIVIDENDE, 3.0), g(Feld.AUSSCHUETTUNG, max = 60.0), g(Feld.VERSCHULDUNG, max = 2.0),
        ), Feld.DIVIDENDE),
        Vorlage("RSI_UEBERKAUFT", 29, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.RSI, 70.0),
        ), Feld.RSI),
        Vorlage("RSI_UEBERVERKAUFT", 30, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.RSI, max = 30.0),
        ), Feld.RSI, aufsteigend = true),
        Vorlage("MEISTGESHORTET", 31, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.LEER, 10.0),
        ), Feld.LEER, nurUs = true),
        // [0.78] selection grids of well-known investors. Rules in our own words; where the grid only says „niedrig“ (low), the
        // limit is the cheapest part of the chosen market.
        Vorlage("GRAHAM", 32, listOf(
            g(Feld.KGV_SCHNITT3, max = 15.0), g(Feld.KBV, 0.001, 1.5), g(Feld.GRAHAM_PRODUKT, max = 22.5), g(Feld.UMSATZ, 1 * MRD),
        ), Feld.GRAHAM_PRODUKT, aufsteigend = true, unvollstaendig = true),
        Vorlage("NETNETS", 33, listOf(g(Feld.NETTO_UMLAUF, 100.0)), Feld.NETTO_UMLAUF, unvollstaendig = true),
        Vorlage("ZAUBERFORMEL", 34, listOf(g(Feld.GEWINNRENDITE, 0.01), g(Feld.KAPITALRENDITE, 0.01)),
            ohneBranchen = setOf("BANKEN", "VERSICHERUNG", "VERSORGER"),
            rang = listOf(FinderRaster.Rangfeld(Feld.GEWINNRENDITE), FinderRaster.Rangfeld(Feld.KAPITALRENDITE)), unvollstaendig = true),
        Vorlage("GALLEA", 35, listOf(
            g(Feld.INSIDER, 0.01), g(Feld.HOCH52, max = -50.0), g(Feld.BOERSENWERT, 150 * MIO),
            Grenze(Feld.KGV, max = 12.0, wahl = true), Grenze(Feld.KFCF, max = 10.0, wahl = true),
            Grenze(Feld.KUV, max = 1.0, wahl = true), Grenze(Feld.KBV, 0.001, 1.0, wahl = true),
        ), Feld.INSIDER, mindestens = 2, unvollstaendig = true),
        Vorlage("NEFF", 36, listOf(
            Grenze(Feld.KGV, 0.01, anteil = 0.4), g(Feld.GEWINN_FUENF, 7.0), g(Feld.DIVIDENDE, 2.0),
        ), Feld.KGV, aufsteigend = true, unvollstaendig = true),
        Vorlage("FISHER", 37, listOf(
            g(Feld.KUV, max = 1.5), g(Feld.MARGE, 5.0), g(Feld.GEWINN_FUENF, 15.0), g(Feld.FCF_RENDITE, 0.01),
        ), Feld.KUV, aufsteigend = true, unvollstaendig = true),
        Vorlage("DREMAN", 38, listOf(
            g(Feld.KGV, 8.0, 14.0), Grenze(Feld.KBV, 0.001, anteil = 0.4), Grenze(Feld.KCF, anteil = 0.4),
        ), Feld.KGV, aufsteigend = true, unvollstaendig = true),
        Vorlage("OSHAUGHNESSY", 39, listOf(g(Feld.BOERSENWERT, 1 * MRD), Grenze(Feld.KUV, anteil = 0.3)), Feld.KUV, aufsteigend = true, unvollstaendig = true),
        Vorlage("DIVIDENDEN_HUNDE", 40, listOf(
            Grenze(Feld.DIVIDENDE, 0.01, spitze = 10, oben = true), Grenze(Feld.KURS, spitze = 5),
        ), Feld.KURS, aufsteigend = true),
        // [0.78] setups from trend and price strength. The pullback requires an RSI up to 35; the weak week in an
        // uptrend already exists as WOCHENTIEF.
        Vorlage("RUECKSETZER", 41, listOf(
            g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.LINIE200, 0.0), g(Feld.SMA50_200, 0.0), g(Feld.RSI, max = 35.0),
        ), Feld.RSI, aufsteigend = true),
        Vorlage("NAH_AM_HOCH", 42, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.VOLUMEN_SCHNITT, 400_000.0), g(Feld.HOCH52, -5.0),
        ), Feld.JAHR),
        Vorlage("STAERKSTE_12_MONATE", 43, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.VOLUMEN_SCHNITT, 400_000.0), Grenze(Feld.JAHR, anteil = 0.1, oben = true),
        ), Feld.JAHR),
        // [0.90] grids after Greenblatt's earnings yield and O'Shaughnessy's Value Composite, Lakonishok/Shleifer/Vishny and Bazin.
        // All without banks and insurers (the finder loads no annual financial statements for them). The app sets the limits.
        Vorlage("EBIT_EV", 46, listOf(Grenze(Feld.GEWINNRENDITE, 0.01, anteil = 0.1, oben = true)), Feld.GEWINNRENDITE,
            ohneBranchen = setOf("BANKEN", "VERSICHERUNG"), unvollstaendig = true),
        Vorlage("VALUE_COMPOSITE", 47, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.KGV, 0.01), g(Feld.KBV, 0.001), g(Feld.KUV, 0.001), g(Feld.EV_EBITDA, 0.01), g(Feld.KCF, 0.001),
            g(Feld.SHAREHOLDER_YIELD, 0.0),
        ), ohneBranchen = setOf("BANKEN", "VERSICHERUNG"), unvollstaendig = true,
            rang = listOf(
                FinderRaster.Rangfeld(Feld.KGV, false), FinderRaster.Rangfeld(Feld.KBV, false), FinderRaster.Rangfeld(Feld.KUV, false),
                FinderRaster.Rangfeld(Feld.EV_EBITDA, false), FinderRaster.Rangfeld(Feld.KCF, false), FinderRaster.Rangfeld(Feld.SHAREHOLDER_YIELD, true),
            )),
        Vorlage("LAKONISHOK", 48, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), Grenze(Feld.KCF, 0.001, anteil = 0.3), Grenze(Feld.UMSATZ_WACHSTUM, anteil = 0.5),
        ), Feld.KCF, aufsteigend = true, ohneBranchen = setOf("BANKEN", "VERSICHERUNG"), unvollstaendig = true),
        Vorlage("BAZIN", 49, listOf(g(Feld.BOERSENWERT, 300 * MIO), g(Feld.BAZIN_RENDITE, 6.0)), Feld.BAZIN_RENDITE,
            ohneBranchen = setOf("BANKEN", "VERSICHERUNG"), unvollstaendig = true),
        // [0.88 wave 2] signal clustering as a cross filter over sources the finder has: insiders (device), short sales (individual fetch),
        // buyback (individual fetch) and analyst grade (bulk fetch). 8-K, 13D, share offerings and going concern exist only per stock.
        Vorlage("SIGNALE_DAFUER", 44, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), Grenze(Feld.INSIDER, 30.0, wahl = true), Grenze(Feld.LEER_TREND, max = -5.0, wahl = true),
            Grenze(Feld.RUECKKAUF_RENDITE, 1.0, wahl = true), Grenze(Feld.NOTE, max = 2.0, wahl = true),
        ), Feld.INSIDER, mindestens = 3, nurUs = true, unvollstaendig = true),
        Vorlage("SIGNALE_DAGEGEN", 45, listOf(
            g(Feld.BOERSENWERT, 300 * MIO), g(Feld.INSIDER, max = -30.0), g(Feld.LEER, 10.0), g(Feld.NOTE, 3.0),
        ), Feld.INSIDER, aufsteigend = true, nurUs = true, unvollstaendig = true),
    )

    fun templateOf(id: String?): Vorlage? = VORLAGEN.firstOrNull { it.id == id }
}
