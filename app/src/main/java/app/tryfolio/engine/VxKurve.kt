package app.tryfolio.engine

import java.time.LocalDate

// VX futures curve (since 5.95): settlement prices of the VIX futures of the Cboe Futures Exchange from the daily
// settlement CSV. Monthly contracts (VX/MonatscodeJahr) form the curve; the ratio of the first two with
// more than seven days remaining shows the mood of the futures market: above 1 backwardation (acute fear),
// from 0.95 flat, otherwise contango (the normal case, calm market). Only the last trading day, only in memory.
object VxKurve {

    const val SEITE = "https://www.cboe.com/us/futures/market_statistics/settlement/"

    fun addressFrom(tag: LocalDate): String = SEITE + "csv?dt=$tag"

    // A contract with expiry and settlement price; monat true for a monthly contract (VX/X6), false for instance for
    // weekly contracts (VX44/X6).
    data class Kontrakt(val symbol: String, val verfall: LocalDate, val preis: Double, val monat: Boolean)

    // Settlements of one day, sorted by expiry.
    data class Stand(val tag: LocalDate, val kontrakte: List<Kontrakt>)

    // Monthly contracts such as VX/X6 and VX/Z6; weekly contracts start with a number.
    private val MONAT = Regex("VX/[A-Z][0-9]+")

    // CSV of the settlement prices; the columns are found via the header row (order, quotes
    // and carriage return do not matter). Only rows with product VX, price above 0 and expiry on or after the day; without
    // such a row null (holiday, file still empty).
    fun readFrom(csv: String, tag: LocalDate): Stand? {
        val zeilen = csv.trimStart('\uFEFF').lines()
        for ((i, z) in zeilen.withIndex()) {
            val kopf = fieldsOf(z).map { it.trim().trim('"').lowercase() }
            val iProdukt = kopf.indexOf("product")
            val iSymbol = kopf.indexOf("symbol")
            val iVerfall = kopf.indexOf("expiration date")
            val iPreis = kopf.indexOf("price")
            if (iProdukt < 0 || iSymbol < 0 || iVerfall < 0 || iPreis < 0) continue
            val kontrakte = zeilen.drop(i + 1).mapNotNull { zeile ->
                val f = fieldsOf(zeile)
                if (f.getOrNull(iProdukt)?.trim() != "VX") return@mapNotNull null
                val symbol = f.getOrNull(iSymbol)?.trim().orEmpty()
                val verfall = runCatching { LocalDate.parse(f.getOrNull(iVerfall)?.trim().orEmpty()) }.getOrNull()
                    ?: return@mapNotNull null
                val preis = f.getOrNull(iPreis)?.trim()?.toDoubleOrNull() ?: return@mapNotNull null
                if (preis <= 0.0 || verfall < tag) return@mapNotNull null
                Kontrakt(symbol, verfall, preis, MONAT.matches(symbol))
            }.sortedBy { it.verfall }
            return if (kontrakte.isEmpty()) null else Stand(tag, kontrakte)
        }
        return null
    }

    // Curve from the monthly contracts: term in days against the settlement price.
    fun curveFor(s: Stand): Marktkurven.Kurve = Marktkurven.Kurve(
        s.tag.toEpochDay(),
        s.kontrakte.filter { it.monat }
            .map { Marktkurven.Punkt((it.verfall.toEpochDay() - s.tag.toEpochDay()).toInt(), it.preis) })

    // Ratio of the first to the second monthly contract with more than seven days remaining; null if there are
    // fewer than two such contracts.
    fun ratioOf(s: Stand): Double? {
        val monate = s.kontrakte.filter { it.monat && it.verfall.toEpochDay() - s.tag.toEpochDay() > 7 }.take(2)
        if (monate.size < 2) return null
        return monate[0].preis / monate[1].preis
    }

    // Shape of the futures market with the same thresholds as Marktkurven.vixForm (there for VIX against VIX3M, here
    // for the contract ratio): above 1 the curve falls (backwardation, fear), from 0.95 it is flat,
    // otherwise it rises (contango, the normal case).
    fun displayForm(q: Double): Marktkurven.VixForm = when {
        q > 1.0 -> Marktkurven.VixForm.BACKWARDATION
        q >= 0.95 -> Marktkurven.VixForm.FLACH
        else -> Marktkurven.VixForm.CONTANGO
    }

    // A CSV line into fields; quotes and doubled quotes within them are respected,
    // carriage return is dropped.
    private fun fieldsOf(zeile: String): List<String> {
        val aus = ArrayList<String>()
        val sb = StringBuilder()
        var inAnf = false
        var i = 0
        while (i < zeile.length) {
            val c = zeile[i]
            if (inAnf) {
                when {
                    c == '"' && i + 1 < zeile.length && zeile[i + 1] == '"' -> { sb.append('"'); i++ }
                    c == '"' -> inAnf = false
                    c != '\r' -> sb.append(c)
                }
            } else when (c) {
                '"' -> inAnf = true
                ',' -> { aus.add(sb.toString()); sb.clear() }
                '\r' -> {}
                else -> sb.append(c)
            }
            i++
        }
        aus.add(sb.toString())
        return aus
    }
}
