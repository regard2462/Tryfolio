package app.tryfolio.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

// Early detection „Radar“ (5.92): combines signals that often appear before a security gets wide attention.
// Each source delivers signals (security, type, day, strength 0 to 1); the radar weights them by type and age, rewards
// different types on the same security and dampens securities that are already being talked about. Pure calculation, the fetches
// are in RadarQuellen.
object Radar {

    // Weight and half-life in days per type: insider and major shareholder filings have an effect for longer than a day
    // with high trading volume.
    enum class Art(val gewicht: Double, val halbwert: Double) {
        ERWAEHNUNGEN(1.0, 3.0),
        WIKIPEDIA(0.8, 5.0),
        INSIDER_GRUPPE(1.6, 21.0),
        INSIDER_KAUF(1.0, 21.0),
        KONGRESS(1.2, 30.0),
        REGIERUNG(1.2, 30.0),
        GROSSAKTIONAER(1.4, 30.0),
        OPTIONEN(1.2, 3.0),
        VOLUMEN(1.0, 2.0),
        PROGNOSE(0.8, 7.0),
    }

    // tag: days since 1970. zahl and zahl2 carry the values for the text (such as persons and amount), text a name.
    data class Signal(
        val symbol: String,
        val art: Art,
        val tag: Long,
        val staerke: Double,
        val zahl: Double = 0.0,
        val zahl2: Double = 0.0,
        val text: String = "",
    )

    data class Treffer(
        val symbol: String,
        // Strongest first
        val signale: List<Signal>,
        // 0 to 100
        val punkte: Double,
        val neuester: Long,
        val arten: Int,
        // Already widely talked about (dampened)
        val bekannt: Boolean,
    )

    // Signals older than this no longer count.
    const val MAX_ALTER = 90L

    // Influence of a signal by age: half after halbwert days.
    fun novelty(alter: Long, halbwert: Double): Double = 0.5.pow(max(0L, alter) / halbwert)

    fun valueFor(s: Signal, heute: Long): Double = s.art.gewicht * s.staerke.coerceIn(0.0, 1.0) * novelty(heute - s.tag, s.art.halbwert)

    // Per security: per type the strongest signal in full, further ones of the same type at one third; several types together
    // count 30 % more per additional type. Well-known securities (bekannt) count 60 %. Points 0 to 100 via 1 - e^(-x/2).
    fun assess(signale: List<Signal>, heute: Long, bekannt: Set<String> = emptySet()): List<Treffer> =
        signale.filter { heute - it.tag in -1..MAX_ALTER && it.staerke > 0 }.groupBy { it.symbol }.map { (symbol, l) ->
            val jeArt = l.groupBy { it.art }.mapValues { (_, a) ->
                val w = a.map { valueFor(it, heute) }.sortedDescending()
                w.first() + w.drop(1).sum() / 3.0
            }
            val roh = jeArt.values.sum() * (1.0 + 0.3 * (jeArt.size - 1))
            val gedaempft = if (symbol in bekannt) roh * 0.6 else roh
            Treffer(
                symbol, l.sortedByDescending { valueFor(it, heute) }, 100.0 * (1.0 - exp(-gedaempft / 2.0)),
                l.maxOf { it.tag }, jeArt.size, symbol in bekannt,
            )
        }.sortedWith(compareByDescending<Treffer> { it.punkte }.thenByDescending { it.neuester }.thenBy { it.symbol })

    // Mentions on Reddit: strength from the increase over the previous day (from 50 % more, at least 15 mentions);
    // with a history (oldest first, last entry today) the average of the week before counts. null without an increase.
    fun mentionScore(heute: Int, gestern: Int?, verlauf: List<Int> = emptyList()): Double? {
        if (heute < 15) return null
        val vorher = verlauf.dropLast(1).takeLast(7).filter { it > 0 }.takeIf { it.size >= 3 }?.average() ?: gestern?.toDouble() ?: return null
        val faktor = (heute + 5.0) / (vorher + 5.0)
        if (faktor < 1.5) return null
        return (ln(faktor) / ln(6.0)).coerceIn(0.15, 1.0)
    }

    // Wikipedia page views: from 50 % more than in the four weeks before, full at +300 %.
    fun wikipediaOf(veraenderung: Double): Double? = if (veraenderung < 50.0) null else (veraenderung / 300.0).coerceIn(0.15, 1.0)

    // Relative volume (RelativesVolumen): from 2.5 times, full at 8 times.
    fun volumeScore(heute: Double, schnitt: Double): Double? {
        val r = RelativesVolumen.valueFor(heute, schnitt) ?: return null
        return if (r < 2.5) null else ((r - 2.0) / 6.0).coerceIn(0.1, 1.0)
    }

    // Purchase by a person from the company (amount in euros, role as in InsiderTrend).
    data class InsiderKauf(val person: String, val rolle: InsiderTrend.Rolle, val betrag: Double, val tag: Long)

    // Insider signals of a security: three or more different buyers within 30 days give a group signal (strength
    // from the number of buyers and the sum), otherwise single large purchases by top or senior management from 100,000 euros count.
    fun insider(symbol: String, kaeufe: List<InsiderKauf>): List<Signal> {
        if (kaeufe.isEmpty()) return emptyList()
        val sortiert = kaeufe.sortedBy { it.tag }
        var bestes: Signal? = null
        for (i in sortiert.indices) {
            val fenster = sortiert.filter { it.tag >= sortiert[i].tag && it.tag <= sortiert[i].tag + 30 }
            val personen = fenster.map { it.person.trim().lowercase() }.toSet()
            if (personen.size < 3) continue
            val summe = fenster.sumOf { it.betrag }
            val staerke = (0.4 + 0.1 * (personen.size - 3) + 0.15 * max(0.0, log10(max(summe, 1.0)) - 5.0)).coerceIn(0.4, 1.0)
            val s = Signal(symbol, Art.INSIDER_GRUPPE, fenster.maxOf { it.tag }, staerke, personen.size.toDouble(), summe)
            if (bestes == null || s.staerke > bestes.staerke || (s.staerke == bestes.staerke && s.tag > bestes.tag)) bestes = s
        }
        if (bestes != null) return listOf(bestes)
        return sortiert.filter { it.betrag >= 100_000 && (it.rolle == InsiderTrend.Rolle.SPITZE || it.rolle == InsiderTrend.Rolle.FUEHRUNG) }
            .map { k -> Signal(symbol, Art.INSIDER_KAUF, k.tag, (0.3 + 0.2 * (log10(k.betrag) - 5.0)).coerceIn(0.3, 0.9), 1.0, k.betrag, k.person) }
            .sortedByDescending { it.tag }.take(2)
    }

    // Purchases by members of Congress or the government (amount as the middle of the reported range in dollars, tag =
    // filing day): one signal per security with the number of persons and the sum, dated to the latest filing.
    fun politicsSignal(symbol: String, art: Art, kaeufe: List<Triple<String, Double, Long>>): Signal? {
        if (kaeufe.isEmpty()) return null
        val personen = kaeufe.map { it.first }.toSet()
        val summe = kaeufe.sumOf { it.second }
        val staerke = (0.35 + 0.15 * (personen.size - 1) + 0.12 * max(0.0, log10(max(summe, 1.0)) - 4.0)).coerceIn(0.35, 1.0)
        return Signal(symbol, art, kaeufe.maxOf { it.third }, staerke, personen.size.toDouble(), summe, personen.singleOrNull().orEmpty())
    }

    // New stake above 5 % with the intention of exerting influence (Schedule 13D); share in percent, if known.
    fun majorHolderSignal(symbol: String, tag: Long, anteil: Double?, name: String): Signal =
        Signal(symbol, Art.GROSSAKTIONAER, tag, (0.6 + (anteil ?: 5.0) / 50.0).coerceIn(0.6, 1.0), anteil ?: 0.0, 0.0, name)

    // Unusual call buying from the option chain (Optionsanalyse): premium in dollars, volume against open contracts.
    fun optionsOf(symbol: String, tag: Long, auffaellig: List<Optionsanalyse.Auffaellig>): Signal? {
        val calls = auffaellig.filter { it.kontrakt.call && it.seite == Optionsanalyse.Seite.KAUF }
        if (calls.isEmpty()) return null
        val praemie = calls.sumOf { it.praemie }
        val staerke = (0.3 + 0.2 * (log10(max(praemie, 1.0)) - 5.0) + 0.05 * calls.maxOf { it.verhaeltnis }.coerceAtMost(6.0)).coerceIn(0.3, 1.0)
        return Signal(symbol, Art.OPTIONEN, tag, staerke, calls.size.toDouble(), praemie)
    }

    // Large bet on a prediction market whose title names the security (stake in dollars).
    fun forecastOf(symbol: String, tag: Long, betrag: Double, titel: String): Signal? {
        if (betrag < 10_000) return null
        return Signal(symbol, Art.PROGNOSE, tag, (0.3 + 0.25 * (log10(betrag) - 4.0)).coerceIn(0.3, 0.9), betrag, 0.0, titel)
    }

    // Does the title name the company? Whole word, case-insensitive; the name without legal form must
    // have at least four characters so that short names do not show up inside other words.
    fun mentions(titel: String, name: String): Boolean {
        val n = name.lowercase().replace(Regex("\\b(inc|corp|corporation|plc|ag|se|sa|nv|co|ltd|holdings?|group|the|class [a-c])\\b\\.?"), " ")
            .replace(app.tryfolio.engine.Muster.re("[^\\p{L}\\p{N} ]"), " ").trim().replace(Regex("\\s+"), " ")
        if (n.length < 4) return false
        return Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(n) + "($|[^\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(titel)
    }

    // Types that measure attention (not insiders, politics etc.).
    val GESPRAECH = setOf(Art.ERWAEHNUNGEN, Art.WIKIPEDIA)

    // Being talked about: a signal of type mentions or Wikipedia, or already widely known.
    fun isBeingDiscussed(t: Treffer): Boolean = t.bekannt || t.signale.any { it.art in GESPRAECH }

    // Filter hits by types (null = all) and symbols (null = all); order is preserved.
    fun filterItems(treffer: List<Treffer>, arten: Set<Art>?, nur: Set<String>?): List<Treffer> =
        treffer.filter { t -> (arten == null || t.signale.any { it.art in arten }) && (nur == null || t.symbol in nur) }
}
