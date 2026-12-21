package app.tryfolio.engine

import app.tryfolio.data.Transaction

// Sankey diagrams (5.94) modeled on SankeyMATIC (ISC license, only as a model, own code): nodes in
// columns, height by amount, bands between them as wide as the flow. Here the layout and the data for
// portfolio, sales and income statement of a stock; drawing happens in ui/SankeyDiagramm.kt.
object Sankey {

    enum class Art { NEUTRAL, PLUS, MINUS }

    data class Knoten(val id: String, val spalte: Int, val art: Art = Art.NEUTRAL)
    data class Fluss(val von: String, val nach: String, val wert: Double)

    data class Diagramm(val knoten: List<Knoten>, val fluesse: List<Fluss>) {
        val leer: Boolean get() = fluesse.none { it.wert > 0 }
    }

    // Position of a node: top, height and amount; a band with upper and lower edge at both ends.
    data class Platz(val knoten: Knoten, val x: Float, val y: Float, val h: Float, val wert: Double)
    data class Band(val fluss: Fluss, val von: Platz, val nach: Platz, val y0: Float, val y1: Float, val z0: Float, val z1: Float)
    data class Lage(val plaetze: List<Platz>, val baender: List<Band>)

    // Layout in breite by hoehe: columns evenly distributed, nodes per column stacked in the given order,
    // centered, with luecke in between. One scale for all columns so that equal amounts are equally
    // tall. Empty without a positive flow.
    // spaltenX: distance of the columns from the left (per column in the order of the columns); without it evenly.
    fun arrange(d: Diagramm, breite: Float, hoehe: Float, knotenBreite: Float, luecke: Float, spaltenX: List<Float>? = null): Lage {
        val fluesse = d.fluesse.filter { it.wert > 0 && it.wert.isFinite() }
        if (fluesse.isEmpty()) return Lage(emptyList(), emptyList())
        val ein = HashMap<String, Double>()
        val aus = HashMap<String, Double>()
        for (f in fluesse) { aus[f.von] = (aus[f.von] ?: 0.0) + f.wert; ein[f.nach] = (ein[f.nach] ?: 0.0) + f.wert }
        val knoten = d.knoten.filter { (ein[it.id] ?: 0.0) > 0 || (aus[it.id] ?: 0.0) > 0 }
        val wert = knoten.associate { it.id to maxOf(ein[it.id] ?: 0.0, aus[it.id] ?: 0.0) }
        val spalten = knoten.groupBy { it.spalte }.toSortedMap()
        val n = spalten.size
        val massstab = spalten.values.minOf { s ->
            val frei = hoehe - luecke * (s.size - 1)
            if (frei <= 0) 0.0 else frei / s.sumOf { wert.getValue(it.id) }
        }.toFloat()
        val plaetze = LinkedHashMap<String, Platz>()
        spalten.entries.forEachIndexed { i, (_, s) ->
            val x = spaltenX?.getOrNull(i) ?: if (n <= 1) 0f else i * (breite - knotenBreite) / (n - 1)
            val belegt = s.sumOf { wert.getValue(it.id) }.toFloat() * massstab + luecke * (s.size - 1)
            var y = (hoehe - belegt) / 2
            for (k in s) {
                val h = wert.getValue(k.id).toFloat() * massstab
                plaetze[k.id] = Platz(k, x, y, h, wert.getValue(k.id))
                y += h + luecke
            }
        }
        // Bands: stacked at the source node by the position of the target, at the target by the position of the source
        val obenAus = HashMap<String, Float>()
        val obenEin = HashMap<String, Float>()
        val roh = fluesse.mapNotNull { f -> val a = plaetze[f.von]; val b = plaetze[f.nach]; if (a == null || b == null) null else Triple(f, a, b) }
        val ausZuerst = roh.sortedWith(compareBy({ it.second.knoten.id }, { it.third.y }))
        val anfang = HashMap<Fluss, Pair<Float, Float>>()
        for ((f, a, _) in ausZuerst) {
            val y0 = obenAus[a.knoten.id] ?: a.y
            val dicke = f.wert.toFloat() * massstab
            anfang[f] = y0 to y0 + dicke
            obenAus[a.knoten.id] = y0 + dicke
        }
        val baender = roh.sortedWith(compareBy({ it.third.knoten.id }, { it.second.y })).map { (f, a, b) ->
            val z0 = obenEin[b.knoten.id] ?: b.y
            val dicke = f.wert.toFloat() * massstab
            obenEin[b.knoten.id] = z0 + dicke
            val (y0, y1) = anfang.getValue(f)
            Band(f, a, b, y0, y1, z0, z0 + dicke)
        }
        return Lage(plaetze.values.toList(), baender)
    }

    // ------------------------------------------------------------ Portfolio

    // IDs of the nodes in the portfolio diagram; the display translates them.
    const val ANFANG = "anfang"
    const val EINLAGEN = "einlagen"
    const val KURSGEWINNE = "kursgewinne"
    const val DIVIDENDEN = "dividenden"
    const val ZINSEN = "zinsen"
    const val DEPOT = "depot"
    const val ENDE = "ende"
    const val ENTNAHMEN = "entnahmen"
    const val KURSVERLUSTE = "kursverluste"
    const val GEBUEHREN = "gebuehren"
    const val STEUERN = "steuern"
    const val ERSTATTUNGEN = "erstattungen"
    const val KORREKTUREN = "korrekturen"

    // Money flow in the period from the capital balance: on the left starting value, deposits, price gains, dividends and interest,
    // on the right ending value, withdrawals, price losses, fees and taxes. Refunded taxes and fees are on the left,
    // reversed dividends and interest on the right, so both sides stay the same size.
    fun portfolioOf(b: Performanceanalyse.Bilanz): Diagramm {
        val links = listOf(
            ANFANG to b.anfang, EINLAGEN to b.einlagen, KURSGEWINNE to maxOf(b.kursgewinne, 0.0), DIVIDENDEN to maxOf(b.dividenden, 0.0),
            ZINSEN to maxOf(b.zinsen, 0.0), ERSTATTUNGEN to maxOf(-b.steuern, 0.0) + maxOf(-b.gebuehren, 0.0),
        )
        val rechts = listOf(
            ENDE to b.ende, ENTNAHMEN to b.entnahmen, KURSVERLUSTE to maxOf(-b.kursgewinne, 0.0), KORREKTUREN to maxOf(-b.dividenden, 0.0) + maxOf(-b.zinsen, 0.0),
            GEBUEHREN to maxOf(b.gebuehren, 0.0), STEUERN to maxOf(b.steuern, 0.0),
        )
        val knoten = links.map { (k, _) -> Knoten(k, 0, if (k == KURSGEWINNE || k == DIVIDENDEN || k == ZINSEN || k == ERSTATTUNGEN) Art.PLUS else Art.NEUTRAL) } +
            Knoten(DEPOT, 1) +
            rechts.map { (k, _) -> Knoten(k, 2, if (k == ENDE || k == ENTNAHMEN) Art.NEUTRAL else Art.MINUS) }
        val fluesse = links.map { (k, v) -> Fluss(k, DEPOT, v) } + rechts.map { (k, v) -> Fluss(DEPOT, k, v) }
        return Diagramm(knoten, fluesse)
    }

    // ------------------------------------------------------------ Sales

    const val ERGEBNIS = "ergebnis"
    const val NETTO_PLUS = "netto+"
    const val NETTO_MINUS = "netto-"
    const val WEITERE_PLUS = "weitere+"
    const val WEITERE_MINUS = "weitere-"

    // Realized results per security in the period (von exclusive, bis inclusive): on the left the securities with
    // a gain, on the right those with a loss, the result in between; the balance evens out the sides. Per side the
    // largest (at most je), the rest as „weitere“ (others). Nodes of securities are named like their symbol.
    fun salesOf(txs: List<Transaction>, von: Long, bis: Long, je: Int = 6): Diagramm {
        val proWert = txs.filter { it.ts > von && it.ts <= bis && it.schliesst && it.symbol.isNotBlank() }
            .groupBy { it.symbol }.mapValues { (_, l) -> l.sumOf { VerkaufTagKurs.realizedVolatility(it) } }.filterValues { it != 0.0 && it.isFinite() }
        if (proWert.isEmpty()) return Diagramm(emptyList(), emptyList())
        fun partOf(l: List<Pair<String, Double>>, weitere: String): List<Pair<String, Double>> =
            if (l.size <= je) l else l.take(je - 1) + (weitere to l.drop(je - 1).sumOf { it.second })
        val gewinne = partOf(proWert.filterValues { it > 0 }.toList().sortedByDescending { it.second }, WEITERE_PLUS)
        val verluste = partOf(proWert.filterValues { it < 0 }.map { it.key to -it.value }.sortedByDescending { it.second }, WEITERE_MINUS)
        val saldo = gewinne.sumOf { it.second } - verluste.sumOf { it.second }
        val knoten = gewinne.map { Knoten(it.first, 0, Art.PLUS) } +
            (if (saldo < 0) listOf(Knoten(NETTO_MINUS, 0, Art.MINUS)) else emptyList()) +
            Knoten(ERGEBNIS, 1) +
            verluste.map { Knoten(it.first + "\u0000", 2, Art.MINUS) } +
            (if (saldo > 0) listOf(Knoten(NETTO_PLUS, 2, Art.PLUS)) else emptyList())
        val fluesse = gewinne.map { Fluss(it.first, ERGEBNIS, it.second) } +
            (if (saldo < 0) listOf(Fluss(NETTO_MINUS, ERGEBNIS, -saldo)) else emptyList()) +
            verluste.map { Fluss(ERGEBNIS, it.first + "\u0000", it.second) } +
            (if (saldo > 0) listOf(Fluss(ERGEBNIS, NETTO_PLUS, saldo)) else emptyList())
        return Diagramm(knoten, fluesse)
    }

    // Symbol of a security node (on the right with an end marker so that a security with gain and loss does not collide).
    fun symbolFor(id: String): String = id.trimEnd('\u0000')

    // ------------------------------------------------------------ Income statement of a stock

    // Fields of ws/fundamentals-timeseries for the income statement.
    val GUV_FELDER = listOf(
        "annualTotalRevenue", "annualOperatingRevenue", "annualCostOfRevenue", "annualGrossProfit", "annualResearchAndDevelopment",
        "annualSellingGeneralAndAdministration", "annualOperatingExpense", "annualOperatingIncome", "annualTaxProvision",
        "annualNetIncome",
    )

    const val UMSATZ = "umsatz"
    const val HERSTELLKOSTEN = "herstellkosten"
    const val BRUTTO = "brutto"
    const val FORSCHUNG = "forschung"
    const val VERWALTUNG = "verwaltung"
    const val SONSTIGE_KOSTEN = "sonstige"
    const val BETRIEB = "betrieb"
    const val BETRIEBSVERLUST = "betriebsverlust"
    const val STEUER = "steuer"
    const val ZINSEN_SONSTIGES = "zinsenSonstiges"
    const val FINANZERTRAG = "finanzertrag"
    const val NETTO = "netto"

    // A fiscal year of the income statement, amounts in the reporting currency.
    data class Guv(
        val ende: String, val waehrung: String, val umsatz: Double?, val herstellkosten: Double?, val brutto: Double?, val forschung: Double?,
        val verwaltung: Double?, val betriebskosten: Double?, val betrieb: Double?, val steuer: Double?, val netto: Double?,
    )

    // Latest fiscal year with revenue from the response (structure as in Qualitaet.lesen).
    fun parseIncomeStatement(text: String): Guv? = runCatching {
        val wurzel = kotlinx.serialization.json.Json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject ?: return null
        val ergebnis = ((wurzel["timeseries"] as? kotlinx.serialization.json.JsonObject)?.get("result") as? kotlinx.serialization.json.JsonArray).orEmpty()
        val werte = HashMap<String, HashMap<String, Double>>()
        val waehrung = HashMap<String, String>()
        for (e in ergebnis) {
            val o = e as? kotlinx.serialization.json.JsonObject ?: continue
            val typ = ((o["meta"] as? kotlinx.serialization.json.JsonObject)?.get("type") as? kotlinx.serialization.json.JsonArray)
                ?.firstOrNull()?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: continue
            for (p in (o[typ] as? kotlinx.serialization.json.JsonArray).orEmpty()) {
                val po = p as? kotlinx.serialization.json.JsonObject ?: continue
                val datum = (po["asOfDate"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: continue
                val roh = ((po["reportedValue"] as? kotlinx.serialization.json.JsonObject)?.get("raw") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                werte.getOrPut(datum) { HashMap() }[typ] = roh
                (po["currencyCode"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }?.let { waehrung[datum] = it }
            }
        }
        // [08.12.] For some securities (Apple, Nvidia) Yahoo leaves total revenue empty and fills operating revenue
        fun revenueFrom(m: Map<String, Double>): Double? = m["annualTotalRevenue"] ?: m["annualOperatingRevenue"]
        val d = werte.keys.filter { (revenueFrom(werte.getValue(it)) ?: 0.0) > 0 }.maxOrNull() ?: return null
        val f = werte.getValue(d)
        Guv(
            d, waehrung[d].orEmpty(), revenueFrom(f), f["annualCostOfRevenue"], f["annualGrossProfit"], f["annualResearchAndDevelopment"],
            f["annualSellingGeneralAndAdministration"], f["annualOperatingExpense"], f["annualOperatingIncome"], f["annualTaxProvision"], f["annualNetIncome"],
        )
    }.getOrNull()

    // From revenue to net income: revenue splits into cost of goods sold and gross profit, gross profit into research,
    // selling and administration, other operating expenses and operating income, operating income into taxes, interest and
    // other items and net income. If after taxes more remains than operating income provides (interest and other
    // income), the surplus is added as an inflow of its own, so that taxes and net income keep their real values.
    // Missing items result as the remainder; a loss ends the chain at that point.
    fun incomeStatementFlow(g: Guv): Diagramm {
        val umsatz = g.umsatz?.takeIf { it > 0 } ?: return Diagramm(emptyList(), emptyList())
        val brutto = (g.brutto ?: g.herstellkosten?.let { umsatz - it })?.coerceIn(0.0, umsatz) ?: umsatz
        val herstell = umsatz - brutto
        // Without cost of goods sold and without operating income (insurers, banks) only a block revenue equals gross profit would remain: no chart
        if (herstell <= 0.0 && (g.betrieb == null || g.betrieb <= 0.0)) return Diagramm(emptyList(), emptyList())
        val knoten = mutableListOf(Knoten(UMSATZ, 0), Knoten(HERSTELLKOSTEN, 1, Art.MINUS), Knoten(BRUTTO, 1, Art.PLUS))
        val fluesse = mutableListOf(Fluss(UMSATZ, HERSTELLKOSTEN, herstell), Fluss(UMSATZ, BRUTTO, brutto))
        val betrieb = g.betrieb ?: return Diagramm(knoten, fluesse)
        val fe = (g.forschung ?: 0.0).coerceAtLeast(0.0)
        val vv = (g.verwaltung ?: 0.0).coerceAtLeast(0.0)
        if (betrieb > 0) {
            val sonst = (brutto - betrieb - fe - vv).coerceAtLeast(0.0)
            knoten += listOf(Knoten(FORSCHUNG, 2, Art.MINUS), Knoten(VERWALTUNG, 2, Art.MINUS), Knoten(SONSTIGE_KOSTEN, 2, Art.MINUS), Knoten(BETRIEB, 2, Art.PLUS))
            fluesse += listOf(Fluss(BRUTTO, FORSCHUNG, fe), Fluss(BRUTTO, VERWALTUNG, vv), Fluss(BRUTTO, SONSTIGE_KOSTEN, sonst), Fluss(BRUTTO, BETRIEB, minOf(betrieb, brutto)))
            val netto = g.netto
            if (netto != null && netto > 0) {
                val steuer = (g.steuer ?: 0.0).coerceAtLeast(0.0)
                val rest = betrieb - netto - steuer
                if (rest >= 0) {
                    knoten += listOf(Knoten(STEUER, 3, Art.MINUS), Knoten(ZINSEN_SONSTIGES, 3, Art.MINUS), Knoten(NETTO, 3, Art.PLUS))
                    fluesse += listOf(Fluss(BETRIEB, STEUER, steuer), Fluss(BETRIEB, ZINSEN_SONSTIGES, rest), Fluss(BETRIEB, NETTO, netto))
                } else {
                    // Operating income covers the taxes first, the inflow the rest
                    val ausBetrieb = minOf(steuer, betrieb)
                    knoten += listOf(Knoten(FINANZERTRAG, 2, Art.PLUS), Knoten(STEUER, 3, Art.MINUS), Knoten(NETTO, 3, Art.PLUS))
                    fluesse += listOf(
                        Fluss(BETRIEB, STEUER, ausBetrieb), Fluss(BETRIEB, NETTO, betrieb - ausBetrieb),
                        Fluss(FINANZERTRAG, STEUER, steuer - ausBetrieb), Fluss(FINANZERTRAG, NETTO, netto - (betrieb - ausBetrieb)),
                    )
                }
            }
        } else {
            // Operating loss: costs exceed gross profit, the loss is added as an inflow of its own
            knoten.add(0, Knoten(BETRIEBSVERLUST, 1, Art.MINUS))
            knoten += listOf(Knoten(FORSCHUNG, 2, Art.MINUS), Knoten(VERWALTUNG, 2, Art.MINUS), Knoten(SONSTIGE_KOSTEN, 2, Art.MINUS))
            val kosten = brutto - betrieb
            val sonst = (kosten - fe - vv).coerceAtLeast(0.0)
            // Loss and gross profit feed the costs proportionally
            val anteil = if (kosten > 0) brutto / kosten else 0.0
            for ((k, v) in listOf(FORSCHUNG to fe, VERWALTUNG to vv, SONSTIGE_KOSTEN to sonst)) {
                fluesse += Fluss(BRUTTO, k, v * anteil)
                fluesse += Fluss(BETRIEBSVERLUST, k, v * (1 - anteil))
            }
        }
        return Diagramm(knoten, fluesse)
    }
}
