package app.tryfolio.engine

import app.tryfolio.data.DepotRegeln
import app.tryfolio.data.These
import java.time.Instant
import java.time.ZoneId

// Investment thesis and own portfolio rules (since 5.91). The thesis records why a security was bought, when one
// wants to get out and when one checks the reason again. The rules warn when buying but forbid nothing.
object Anlagethese {

    // Inputs from the order form. obergrenze in percent (0 = none), pruefAm 0 = no date.
    data class Eingabe(val grund: String, val ausstieg: String, val obergrenze: Double, val pruefAm: Long)

    // Suggestion for the review date: today in monate months, same time of day.
    fun suggestionFor(now: Long, monate: Int = 3): Long =
        Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).plusMonths(monate.toLong()).toInstant().toEpochMilli()

    // Review date reached: the security page then shows the question „Grund noch gueltig?“.
    fun openOnes(t: These, now: Long): Boolean = t.pruefAm in 1..now

    // Securities whose review date has not been reminded yet. Only held securities; after a sale the
    // thesis stays, but there is no more reminder.
    fun dueOnes(thesen: Map<String, These>, gehalten: Set<String>, now: Long): List<String> =
        thesen.filter { (s, t) -> s in gehalten && openOnes(t, now) && t.gemeldetAm < t.pruefAm }.keys.sorted()

    // „Ja, gilt noch“: new date in three months.
    fun confirmNow(t: These, now: Long): These = t.copy(pruefAm = suggestionFor(now), gemeldetAm = 0L)

    enum class Verstoss { POSITION, HEBEL, BARGELD, THESE }

    // ist and grenze in percent; name: affected position in the portfolio check.
    data class Befund(val verstoss: Verstoss, val ist: Double, val grenze: Double, val name: String = "")

    // Warnings for a purchase. depot: securities plus cash before the purchase, position: previous value of the
    // position, betrag: value of the purchase. The fee leaves the portfolio, the value only moves from
    // cash into the position. obergrenze: limit from the thesis in percent (0 = none).
    fun checkPurchase(
        regeln: DepotRegeln, obergrenze: Double, depot: Double, bargeld: Double, position: Double, betrag: Double,
        hebel: Boolean, gebuehr: Double = 1.0,
    ): List<Befund> {
        if (!betrag.isFinite() || betrag <= 0) return emptyList()
        val nachher = depot - gebuehr
        if (nachher <= 0) return emptyList()
        val anteil = (position + betrag) / nachher * 100
        val rest = (bargeld - betrag - gebuehr) / nachher * 100
        val aus = ArrayList<Befund>()
        if (regeln.maxPosition > 0 && anteil > regeln.maxPosition + 1e-9) aus += Befund(Verstoss.POSITION, anteil, regeln.maxPosition)
        if (obergrenze > 0 && anteil > obergrenze + 1e-9) aus += Befund(Verstoss.THESE, anteil, obergrenze)
        if (regeln.keineHebel && hebel) aus += Befund(Verstoss.HEBEL, 0.0, 0.0)
        if (regeln.minBargeld > 0 && rest < regeln.minBargeld - 1e-9) aus += Befund(Verstoss.BARGELD, rest.coerceAtLeast(0.0), regeln.minBargeld)
        return aus
    }

    // A position in the portfolio for the check: name, value and whether it is a leveraged product.
    data class Posten(val name: String, val wert: Double, val hebel: Boolean)

    // Rule violations of the current portfolio, for example for the portfolio check.
    fun checkPortfolio(regeln: DepotRegeln, posten: List<Posten>, bargeld: Double): List<Befund> {
        val depot = posten.sumOf { it.wert } + bargeld
        if (depot <= 0) return emptyList()
        val aus = ArrayList<Befund>()
        if (regeln.maxPosition > 0) {
            posten.filter { it.wert / depot * 100 > regeln.maxPosition + 1e-9 }.sortedByDescending { it.wert }
                .forEach { aus += Befund(Verstoss.POSITION, it.wert / depot * 100, regeln.maxPosition, it.name) }
        }
        if (regeln.keineHebel) {
            val h = posten.filter { it.hebel && it.wert > 0 }
            if (h.isNotEmpty()) aus += Befund(Verstoss.HEBEL, h.sumOf { it.wert } / depot * 100, 0.0, h.joinToString(", ") { it.name })
        }
        if (regeln.minBargeld > 0 && bargeld / depot * 100 < regeln.minBargeld - 1e-9) {
            aus += Befund(Verstoss.BARGELD, (bargeld / depot * 100).coerceAtLeast(0.0), regeln.minBargeld)
        }
        return aus
    }
}
