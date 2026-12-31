package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.engine.PortfolioBacktest as pb
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.pow
import kotlin.math.sqrt

// Copy trading: well-known investors with their holdings reports (SEC Form 13F) and investment strategies
// as model portfolios of ETFs. The members of the US House of Representatives are in Kongress.
// 13F: managers with more than 100 million dollars in US stocks report their holdings quarterly, at the latest 45 days
// after the end of the quarter. The reports show only US exchange-listed securities (no cash, no short sales, no
// foreign stocks); options are stated with the value of the underlying shares. The app ships the last two
// quarters (assets/copytrading/investoren.json, from the filings with the SEC) and checks whether the SEC has a
// newer filing; the SEC hands out the holdings lists themselves only to fetchers with contact details, which the app
// does not send along.
object Investoren {

    @Serializable
    data class Position(
        val name: String,
        val kuerzel: String? = null,
        val cusip: String,
        val wert: Double,
        val stueck: Double,
        // stock, call, put, bond
        val art: String = "aktie",
        // Since 0.88 (wave 1): appears only in an amendment 13F-HR/A of type NEW HOLDINGS, was missing in the first filing.
        val nachgemeldet: Boolean = false,
    )

    @Serializable
    data class Quartal(val stichtag: String, val eingereicht: String, val summe: Double, val positionen: List<Position>)

    @Serializable
    data class Investor(
        val id: String,
        val name: String,
        val firma: String,
        val cik: String,
        val stilDe: String,
        val stilEn: String,
        val quartale: List<Quartal>,
    ) {
        val aktuell: Quartal? get() = quartale.firstOrNull()
        val vorher: Quartal? get() = quartale.getOrNull(1)
    }

    @Serializable
    data class Datei(val stand: String, val investoren: List<Investor>)

    private val json = Json { ignoreUnknownKeys = true }

    fun readFrom(text: String): List<Investor> = runCatching { json.decodeFromString<Datei>(text).investoren }.getOrDefault(emptyList())

    enum class Wandel { NEU, ERHOEHT, VERRINGERT, GLEICH, VERKAUFT }

    // nennwert: option whose value (nominal value of the underlying shares) is not included in the total value of the filing; it has
    // no share of the portfolio (anteil 0), otherwise shares over 100 % would result.
    data class Zeile(val position: Position, val anteil: Double, val wandel: Wandel, val stueckVorher: Double, val nennwert: Boolean = false)

    // The 13F names at most this many positions per quarter; the app shows no more (largest first).
    const val KAPPUNG = 300

    // The list is cut off at the limit: the card says „the 300 largest“.
    fun isTruncated(q: Quartal): Boolean = q.positionen.size >= KAPPUNG

    // Date of the last filing (ISO) if it is more than 150 days old (one quarter plus filing deadline); otherwise null.
    fun outdatedSince(inv: Investor, jetzt: Long): String? {
        val q = inv.aktuell ?: return null
        val t = referenceEpochDay(q.eingereicht)
        return if (t > 0 && jetzt - t > 150L * 86_400_000L) q.eingereicht else null
    }

    // Options are included in the total value only if the sum of all positions does not exceed it.
    private fun includesOptionsInTotal(q: Quartal, summe: Double): Boolean = q.positionen.sumOf { it.wert } <= summe * 1.001

    // Positions of the current quarter with share of the total value and the change compared with the previous quarter
    // (by number of shares, same CUSIP and type); after them, what was still there in the previous quarter and is now missing.
    // faktor (ticker, after, up to): ratio of the splits between the reference dates; the share count of the previous quarter is stated
    // in the denomination of the current one.
    fun linesFor(inv: Investor, faktor: (String, Long, Long) -> Double = app.tryfolio.engine.SplitFaktoren::factorBetween): List<Zeile> {
        val q = inv.aktuell ?: return emptyList()
        val von = referenceEpochDay(inv.vorher?.stichtag)
        val bis = referenceEpochDay(q.stichtag)
        fun f(p: Position) = if (p.art == "aktie" && !p.kuerzel.isNullOrBlank()) faktor(p.kuerzel, von, bis).takeIf { it > 0 && it.isFinite() } ?: 1.0 else 1.0
        val alt = inv.vorher?.positionen?.associateBy { it.cusip + it.art }.orEmpty()
        val summe = q.summe.takeIf { it > 0 } ?: q.positionen.sumOf { it.wert }
        val optionenDrin = includesOptionsInTotal(q, summe)
        val jetzt = q.positionen.map { p ->
            val a = alt[p.cusip + p.art]
            val vorher = (a?.stueck ?: 0.0) * f(p)
            val w = when {
                inv.vorher == null -> Wandel.GLEICH
                a == null -> Wandel.NEU
                p.stueck > vorher * 1.005 -> Wandel.ERHOEHT
                p.stueck < vorher * 0.995 -> Wandel.VERRINGERT
                else -> Wandel.GLEICH
            }
            val nennwert = !optionenDrin && (p.art == "call" || p.art == "put")
            Zeile(p, if (nennwert) 0.0 else p.wert / summe, w, vorher, nennwert)
        }.sortedWith(compareByDescending<Zeile> { it.anteil }.thenByDescending { it.position.wert })
        val neu = q.positionen.map { it.cusip + it.art }.toSet()
        val weg = inv.vorher?.positionen.orEmpty().filter { it.cusip + it.art !in neu }
            .sortedByDescending { it.wert }.map { Zeile(it, 0.0, Wandel.VERKAUFT, it.stueck) }
        return jetzt + weg
    }

    private fun referenceEpochDay(iso: String?): Long = runCatching { java.time.LocalDate.parse(iso!!.trim()).toEpochDay() * 86_400_000L }.getOrDefault(0L)

    // Weights for replicating: stocks with a ticker, largest first, at most anzahl; sum 1.
    // A second share class of the same company counts with the first one when replicating (Alphabet C with Alphabet A): one buy, one ticker.
    private val ERSTE_GATTUNG = mapOf("GOOG" to "GOOGL", "BRK-A" to "BRK-B", "BRK.A" to "BRK-B", "BRK.B" to "BRK-B", "NWS" to "NWSA", "FOX" to "FOXA", "UA" to "UAA")

    fun weightsOf(inv: Investor, anzahl: Int): List<Pair<String, Double>> {
        val q = inv.aktuell ?: return emptyList()
        val aktien = tradableStocks(q).take(anzahl)
        val s = aktien.sumOf { it.second }
        return if (s <= 0) emptyList() else aktien.map { it.first to it.second / s }
    }

    // Stocks with a ticker (one row per company), largest first, with value in dollars.
    private fun tradableStocks(q: Quartal): List<Pair<String, Double>> =
        q.positionen.filter { it.art == "aktie" && !it.kuerzel.isNullOrBlank() }
            .groupBy { ERSTE_GATTUNG[it.kuerzel!!] ?: it.kuerzel!! }.map { (k, l) -> k to l.sumOf { it.wert } }
            .sortedByDescending { it.second }

    // Stocks without a ticker (mostly funds such as iShares Trust) that would be among the largest anzahl securities when
    // replicating but are not tradable: position and share of the total value, largest first.
    fun untradablePositions(inv: Investor, anzahl: Int): List<Pair<Position, Double>> {
        val q = inv.aktuell ?: return emptyList()
        val ein = tradableStocks(q).take(anzahl)
        val grenze = if (ein.size >= anzahl) ein.last().second else 0.0
        val summe = q.summe.takeIf { it > 0 } ?: q.positionen.sumOf { it.wert }
        if (summe <= 0) return emptyList()
        return q.positionen.filter { it.art == "aktie" && it.kuerzel.isNullOrBlank() && it.wert > grenze }
            .sortedByDescending { it.wert }.map { it to it.wert / summe }
    }

    // Latest 13F-HR in the SEC's list of filings (data.sec.gov/submissions): reference date and filing date.
    fun latestNportFiling(submissionsJson: String): Pair<String, String>? = runCatching {
        val o = json.parseToJsonElement(submissionsJson) as kotlinx.serialization.json.JsonObject
        val r = (o["filings"] as kotlinx.serialization.json.JsonObject)["recent"] as kotlinx.serialization.json.JsonObject
        fun listOfItems(n: String) = (r[n] as kotlinx.serialization.json.JsonArray).map { (it as kotlinx.serialization.json.JsonPrimitive).content }
        val form = listOfItems("form")
        val stichtag = listOfItems("reportDate")
        val tag = listOfItems("filingDate")
        form.indices.filter { form[it] == "13F-HR" }.maxByOrNull { stichtag[it] }?.let { stichtag[it] to tag[it] }
    }.getOrNull()

    fun secUrl(cik: String) = "https://data.sec.gov/submissions/CIK${cik.padStart(10, '0')}.json"
}

// Investment strategies as model portfolios of ETFs from the catalog (Xetra, euro). The app computes the metrics from the
// daily closing prices from Yahoo with annual rebalancing to the weights, without costs
// and taxes. They describe the past and say nothing about the future.
object Strategien {

    enum class Risiko { DEFENSIV, AUSGEWOGEN, OFFENSIV }

    data class Strategie(
        val id: String,
        val nameDe: String,
        val nameEn: String,
        val textDe: String,
        val textEn: String,
        val risiko: Risiko,
        val anteile: List<Pair<String, Double>>,
    )

    // Smallest monthly amount at which every share gets at least one euro (the app does not set up smaller savings plans).
    fun minimumAmount(anteile: List<Pair<String, Double>>): Double {
        val klein = anteile.minOfOrNull { it.second }?.takeIf { it > 0 } ?: return 0.0
        var cent = 1L
        while (Math.round(cent / 100.0 * klein * 100) / 100.0 < 1.0) cent++
        return cent / 100.0
    }

    val alle: List<Strategie> = listOf(
        Strategie(
            "dauer", "Permanent Portfolio", "Permanent Portfolio",
            "Nach Harry Browne (1981): je ein Viertel Aktien, lange Staatsanleihen, Gold und Geldmarkt. Jeder Teil soll in einer anderen Wirtschaftslage tragen: Aufschwung, Deflation, Inflation, Rezession. Hier mit langen US-Staatsanleihen wie im Original.",
            "After Harry Browne (1981): one quarter each in shares, long-term government bonds, gold and money market. Each part is meant to hold up in a different economic climate: growth, deflation, inflation, recession. Here with long-term US Treasuries as in the original.",
            Risiko.DEFENSIV, listOf("EUNL.DE" to 0.25, "IS04.DE" to 0.25, "4GLD.DE" to 0.25, "XEON.DE" to 0.25),
        ),
        Strategie(
            "allwetter", "All-Weather (vereinfacht)", "All Weather (simplified)",
            "Vereinfachte, öffentlich beschriebene Fassung des Ansatzes von Ray Dalio: 30 % Aktien, 40 % lange und 15 % mittlere Anleihen, je 7,5 % Gold und Rohstoffe. Gewichtet wird nach der Schwankung der Teile, der Wert spielt keine Rolle.",
            "Simplified, publicly described version of Ray Dalio's approach: 30% shares, 40% long-term and 15% intermediate bonds, 7.5% each in gold and commodities. Weights follow the parts' swings, whatever their value.",
            Risiko.DEFENSIV, listOf("EUNL.DE" to 0.30, "IS04.DE" to 0.40, "IUSM.DE" to 0.15, "4GLD.DE" to 0.075, "SXRS.DE" to 0.075),
        ),
        Strategie(
            "rente", "Defensiv 30/70", "Defensive 30/70",
            "Für kurze Anlagedauer oder die Entnahme im Ruhestand: 30 % weltweite Aktien, 40 % Euro-Staatsanleihen, 20 % Euro-Unternehmensanleihen und 10 % Geldmarkt. Schwankt deutlich weniger als ein reines Aktienportfolio, bringt aber auch weniger.",
            "For a short horizon or withdrawals in retirement: 30% global shares, 40% euro government bonds, 20% euro corporate bonds and 10% money market. Fluctuates far less than an all-equity portfolio, but also earns less.",
            Risiko.DEFENSIV, listOf("EUNL.DE" to 0.30, "XGLE.DE" to 0.40, "D5BG.DE" to 0.20, "XEON.DE" to 0.10),
        ),
        Strategie(
            "minvol", "Schwankungsarme Aktien", "Minimum volatility shares",
            "Weltweite Aktien, bei denen der Index die Werte so auswählt, dass das Portfolio möglichst wenig schwankt. Fällt in Krisen meist weniger als der breite Markt und steigt in starken Jahren oft weniger.",
            "Global shares selected by the index so that the portfolio fluctuates as little as possible. Usually falls less than the broad market in crises and often rises less in strong years.",
            Risiko.DEFENSIV, listOf("IQQ0.DE" to 1.0),
        ),
        Strategie(
            "klassisch", "Klassisch 60/40", "Classic 60/40",
            "Der Klassiker: 60 % weltweite Aktien, 40 % Euro-Staatsanleihen. Die Anleihen dämpfen Rückgänge der Aktien. In Jahren mit steigenden Zinsen (2022) fielen aber beide.",
            "The classic: 60% global shares, 40% euro government bonds. The bonds cushion falls in shares. In 2022, a year of rising rates, both fell.",
            Risiko.AUSGEWOGEN, listOf("EUNL.DE" to 0.60, "XGLE.DE" to 0.40),
        ),
        Strategie(
            "butterfly", "Golden Butterfly", "Golden Butterfly",
            "Fünf gleiche Teile: Aktien, Nebenwerte, lange und kurze Staatsanleihen, Gold. Eine Abwandlung des Permanent Portfolio mit mehr Aktien.",
            "Five equal parts: shares, small caps, long and short government bonds, gold. A variant of the Permanent Portfolio with more shares.",
            Risiko.AUSGEWOGEN, listOf("EUNL.DE" to 0.20, "ZPRS.DE" to 0.20, "IS04.DE" to 0.20, "IUSU.DE" to 0.20, "4GLD.DE" to 0.20),
        ),
        Strategie(
            "dreifonds", "Drei-Fonds-Portfolio", "Three-fund portfolio",
            "Drei breite Bausteine: Aktien der Industrieländer, Aktien der Schwellenländer und Staatsanleihen. Hier 50 %, 20 % und 30 %. Der Anleihenanteil bestimmt, wie stark das Portfolio schwankt.",
            "Three broad building blocks: developed market shares, emerging market shares and government bonds. Here 50%, 20% and 30%. The bond share sets how much the portfolio fluctuates.",
            Risiko.AUSGEWOGEN, listOf("EUNL.DE" to 0.50, "XMME.DE" to 0.20, "XGLE.DE" to 0.30),
        ),
        Strategie(
            "dividende", "Dividendenstrategie", "Dividend strategy",
            "Unternehmen mit hohen oder seit Jahren steigenden Ausschüttungen: weltweite Dividenden-Aristokraten, hohe Dividendenrendite weltweit und Europa. Mehr Banken, Versorger und Konsumwerte, weniger Technologie als der Weltmarkt.",
            "Companies with high or steadily rising payouts: global dividend aristocrats, global high dividend yield and Europe. More banks, utilities and consumer staples, less technology than the world market.",
            Risiko.AUSGEWOGEN, listOf("ZPRG.DE" to 0.40, "VGWD.DE" to 0.40, "SPYW.DE" to 0.20),
        ),
        Strategie(
            "welt", "Ein ETF für die Welt", "One ETF for the world",
            "Alles in einem ETF auf den MSCI ACWI: rund 2.500 Unternehmen aus Industrie- und Schwellenländern nach ihrem Börsenwert. Der einfachste Weg, breit gestreut am Aktienmarkt teilzunehmen.",
            "Everything in one ETF on the MSCI ACWI: around 2,500 companies from developed and emerging markets by market value. The simplest way to take part in the stock market with broad diversification.",
            Risiko.OFFENSIV, listOf("IUSQ.DE" to 1.0),
        ),
        Strategie(
            "siebzigdreissig", "Industrie- und Schwellenländer 70/30", "Developed and emerging 70/30",
            "70 % Industrieländer, 30 % Schwellenländer. Gewichtet die Schwellenländer höher als ihr Börsenwert im Weltindex.",
            "70% developed markets, 30% emerging markets. Weights emerging markets higher than their market value in the world index.",
            Risiko.OFFENSIV, listOf("EUNL.DE" to 0.70, "XMME.DE" to 0.30),
        ),
        Strategie(
            "faktoren", "Faktor-Mix", "Factor mix",
            "Vier Aktienfaktoren zu gleichen Teilen: Qualität, Value (günstig bewertet), Momentum (Kurstrend) und geringe Schwankung. Sie laufen zu verschiedenen Zeiten gut und gleichen sich aus.",
            "Four equity factors in equal parts: quality, value (cheaply priced), momentum (price trend) and minimum volatility. They do well at different times and offset each other.",
            Risiko.OFFENSIV, listOf("IS3Q.DE" to 0.25, "IS3S.DE" to 0.25, "IS3R.DE" to 0.25, "IQQ0.DE" to 0.25),
        ),
        Strategie(
            "breit", "Welt mit Schwellenländern und Nebenwerten", "World with emerging markets and small caps",
            "70 % Industrieländer, 20 % Schwellenländer, 10 % kleine Unternehmen. Mehr Gewicht auf Märkte und Größen, die im Weltindex wenig zählen.",
            "70% developed markets, 20% emerging markets, 10% small companies. More weight on markets and sizes that count for little in the world index.",
            Risiko.OFFENSIV, listOf("EUNL.DE" to 0.70, "XMME.DE" to 0.20, "ZPRS.DE" to 0.10),
        ),
    )

    fun findMatch(id: String): Strategie? = alle.firstOrNull { it.id == id }

    // Metrics of a model portfolio over the common price history of all ETFs (at most jahre years).
    data class Kennzahlen(
        val von: Long,
        val bis: Long,
        val renditePa: Double,
        val gesamt: Double,
        val schwankungPa: Double,
        val maxVerlust: Double,
        // Return per calendar year (full years and the current one).
        val jahre: List<Pair<Int, Double>>,
        // Value development starting at 1.0, one point per week.
        val verlauf: List<Pair<Long, Double>>,
    )

    // Value development with annual rebalancing to the weights (engine/PortfolioBacktest), without costs; on days without
    // a price of an ETF its last price applies. Starts on the first day on which all ETFs have prices.
    fun metricsFor(reihen: Map<String, List<Candle>>, anteile: List<Pair<String, Double>>, jetzt: Long, jahre: Int = 10): Kennzahlen? {
        if (anteile.any { reihen[it.first].isNullOrEmpty() }) return null
        val index = pb.calculateIt(
            pb.Eingabe(
                kurse = anteile.map { (s, _) -> reihen.getValue(s).map { it.t to it.close } },
                gewichte = anteile.map { it.second },
                regel = pb.Regel(pb.Takt.JAEHRLICH),
                von = jetzt - jahre * 365L * pb.TAG,
            ),
        )?.index ?: return null
        if (index.size < 60) return null
        var hoch = 1.0
        var maxVerlust = 0.0
        val renditen = ArrayList<Double>()
        val verlauf = ArrayList<Pair<Long, Double>>()
        val jahresStart = HashMap<Int, Double>()
        val jahresEnde = HashMap<Int, Double>()
        for ((n, punkt) in index.withIndex()) {
            val (t, wert) = punkt
            val davor = if (n == 0) wert else index[n - 1].second
            if (n > 0) renditen += wert / davor - 1
            hoch = maxOf(hoch, wert)
            maxVerlust = minOf(maxVerlust, wert / hoch - 1)
            val jahr = pb.dateOf(t / pb.TAG).first
            jahresStart.putIfAbsent(jahr, davor)
            jahresEnde[jahr] = wert
            if (n % 5 == 0 || n == index.lastIndex) verlauf += t to wert
        }
        val wert = index.last().second
        val jahreZahl = (index.last().first - index.first().first) / pb.TAG / 365.25
        val mittel = renditen.average()
        val sd = sqrt(renditen.sumOf { (it - mittel) * (it - mittel) } / (renditen.size - 1).coerceAtLeast(1))
        return Kennzahlen(
            von = index.first().first,
            bis = index.last().first,
            renditePa = if (jahreZahl > 0.5) wert.pow(1 / jahreZahl) - 1 else wert - 1,
            gesamt = wert - 1,
            schwankungPa = sd * sqrt(252.0),
            maxVerlust = maxVerlust,
            jahre = jahresEnde.keys.sorted().map { y -> y to jahresEnde.getValue(y) / jahresStart.getValue(y) - 1 },
            verlauf = verlauf,
        )
    }

    // Ranking of the model portfolios (0.78): metrics per period with annual rebalancing, without costs.

    enum class Spalte { RENDITE, SCHWANKUNG, RUECKGANG, SHARPE }

    // Periods of the ranking in years.
    val RANG_JAHRE = listOf(1, 3, 5, 10)

    // If the common price history starts at most this many days after the period, it counts as covered.
    const val RANG_TOLERANZ_TAGE = 45L

    // All values as a fraction (0.05 = 5 %), rueckgang negative; null without a metric.
    data class Rang(val id: String, val rendite: Double?, val schwankung: Double?, val rueckgang: Double?, val sharpe: Double?) {
        fun valueFor(s: Spalte): Double? = when (s) {
            Spalte.RENDITE -> rendite
            Spalte.SCHWANKUNG -> schwankung
            Spalte.RUECKGANG -> rueckgang
            Spalte.SHARPE -> sharpe
        }
    }

    // Metrics of a model portfolio over the last jahre years; null if prices are missing or the common
    // price history does not cover the period. zins: risk-free rate per year as a fraction for the Sharpe ratio.
    fun rankOf(s: Strategie, reihen: Map<String, List<Candle>>, jetzt: Long, jahre: Int, zins: Double): Rang? {
        if (s.anteile.any { reihen[it.first].isNullOrEmpty() }) return null
        val kurse = s.anteile.map { (sym, _) -> reihen.getValue(sym).map { it.t to it.close } }
        val von = jetzt - (jahre * 365.25 * pb.TAG).toLong()
        val beginn = pb.periodFor(kurse)?.first ?: return null
        if (beginn > von + RANG_TOLERANZ_TAGE * pb.TAG) return null
        val e = pb.calculateIt(pb.Eingabe(kurse, s.anteile.map { it.second }, pb.Regel(pb.Takt.JAEHRLICH), von = von)) ?: return null
        val k = pb.metricsFor(e, zins)
        return Rang(s.id, k.zeitgewichtet ?: k.gesamt, k.schwankung, k.rueckgang?.tiefe, k.sharpe)
    }

    // All model portfolios of a period; without metrics the portfolio appears with empty values.
    fun rankingOf(reihen: Map<String, List<Candle>>, jetzt: Long, jahre: Int, zins: Double): List<Rang> =
        alle.map { rankOf(it, reihen, jetzt, jahre, zins) ?: Rang(it.id, null, null, null, null) }

    // Sorted by one column. besteZuerst: highest return and Sharpe, smallest volatility, smallest drawdown
    // on top; otherwise reversed. Portfolios without a value are always at the end.
    fun sortiert(liste: List<Rang>, spalte: Spalte, besteZuerst: Boolean = true): List<Rang> {
        val (mit, ohne) = liste.partition { it.valueFor(spalte) != null }
        val aufsteigendIstBesser = spalte == Spalte.SCHWANKUNG
        val auf = mit.sortedBy { it.valueFor(spalte)!! }
        return (if (aufsteigendIstBesser == besteZuerst) auf else auf.reversed()) + ohne
    }
}
