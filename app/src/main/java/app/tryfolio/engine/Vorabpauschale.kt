package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min

// Advance lump-sum tax (Vorabpauschale) under § 18 InvStG for one's own portfolio (pure calculation, all inputs are passed in).
// Per unit of a fund: base return = price at the start of the year times base interest rate times 0.7. It is at most the surplus of price at
// the end of the year minus price at the start of the year plus distributions of the year. The Vorabpauschale is the base return minus the
// distributions, never below zero. Whoever buys only during the year gets one twelfth less for each full calendar month before the
// purchase month (§ 18 Abs. 2). After the partial exemption (§ 20 InvStG) what remains is the tax base, which as other income
// first uses up the loss pot and the saver's allowance of the following year (inflow on the first working day of the following year, § 18 Abs. 3).
object Vorabpauschale {

    const val FAKTOR = 0.70

    val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

    // Purchase lots of a position that are still in the portfolio. Without lots the whole position counts as one purchase at the time openedAt.
    // Sum of the lots above the holding (after sales): scaled down to the holding.
    fun itemOf(lots: List<Lot>, stueck: Double, openedAt: Long, jahr: Int, zone: ZoneId = ZONE): List<Posten> {
        if (stueck <= 0.0) return emptyList()
        val roh = if (lots.isEmpty()) listOf(Lot(stueck, 0.0, openedAt)) else lots.filter { it.qty > 0.0 }
        val summe = roh.sumOf { it.qty }
        if (summe <= 0.0) return emptyList()
        val f = if (summe > stueck) stueck / summe else 1.0
        return roh.map { l ->
            val tag = Instant.ofEpochMilli(l.ts).atZone(zone).toLocalDate()
            Posten(l.qty * f, if (tag.year == jahr) tag.monthValue else 0)
        }
    }

    // Ratio of the price at the start of the year to the last price of the series (same currency, so foreign currency cancels out).
    // Start of the year: open of the first candle from the beginning of the year, if there is none yet, the last close before. null without data.
    fun yearStartRatio(kerzen: List<Candle>, jahrBeginn: Long): Double? {
        val k = kerzen.filter { it.close > 0.0 }.sortedBy { it.t }
        val letzt = k.lastOrNull()?.close ?: return null
        val start = k.firstOrNull { it.t >= jahrBeginn }?.let { if (it.open > 0.0) it.open else it.close }
            ?: k.lastOrNull { it.t < jahrBeginn }?.close ?: return null
        return start / letzt
    }

    fun yearStartMillis(jahr: Int, zone: ZoneId = ZONE): Long = LocalDate.of(jahr, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()

    // Distributions of the year of a position per unit (gross: amount plus withheld tax)
    fun distributionPerShare(buchungen: List<Transaction>, schluessel: String, stueck: Double, jahr: Int, zone: ZoneId = ZONE): Double {
        if (stueck <= 0.0) return 0.0
        // Divided by the unit count of the distribution itself: units sold or bought afterwards do not change the amount per unit
        val summe = buchungen.filter {
            it.type == TxType.DIVIDEND && it.posKey == schluessel && Instant.ofEpochMilli(it.ts).atZone(zone).year == jahr
        }.sumOf { (it.amount + it.tax) / (if (it.qty > 0.0) it.qty else stueck) }
        return max(0.0, summe)
    }

    // A purchase lot that is still in the portfolio. monat: purchase month 1 to 12 if the purchase is in the year of the calculation, otherwise 0.
    class Posten(val stueck: Double, val monat: Int = 0)

    // Share of the Vorabpauschale that applies to a lot: twelve minus full months before the purchase month, divided by twelve.
    fun monthFraction(monat: Int): Double = if (monat !in 1..12) 1.0 else (13 - monat) / 12.0

    // A fund. All amounts in euros; per unit are the values per share for a full year.
    data class Fonds(
        val schluessel: String,
        val name: String,
        val stueck: Double,
        val kursAnfang: Double,
        val kursJetzt: Double,
        val wertAnfang: Double,
        val ausschuettung: Double,
        val basisertragJeStueck: Double,
        val deckelJeStueck: Double,
        val vorabJeStueck: Double,
        // Sum over all lots with time share, before partial exemption
        val vorab: Double,
        val teilfreistellung: Double,
        val gedeckelt: Boolean,
        val unterjaehrig: Boolean,
    ) {
        val steuerpflichtig: Double get() = vorab * (1.0 - teilfreistellung)
    }

    // Calculates one fund. kursAnfang: redemption price at the start of the year, kursJetzt: today's price (approximately end of year),
    // ausschuettung: distributions of the year per unit, basiszins in percent.
    fun fundsOf(
        schluessel: String, name: String, posten: List<Posten>, kursAnfang: Double, kursJetzt: Double, ausschuettung: Double,
        basiszins: Double, teilfreistellung: Double,
    ): Fonds {
        val stueck = posten.sumOf { max(0.0, it.stueck) }
        val a = max(0.0, ausschuettung)
        val basis = max(0.0, kursAnfang) * max(0.0, basiszins) / 100.0 * FAKTOR
        val deckel = kursJetzt - kursAnfang + a
        val basisertrag = max(0.0, min(basis, deckel))
        val je = max(0.0, basisertrag - a)
        val summe = posten.sumOf { max(0.0, it.stueck) * je * monthFraction(it.monat) }
        return Fonds(
            schluessel, name, stueck, kursAnfang, kursJetzt, stueck * kursAnfang, a, basisertrag, deckel, je, summe, teilfreistellung.coerceIn(0.0, 1.0),
            gedeckelt = deckel < basis, unterjaehrig = posten.any { it.monat in 1..12 },
        )
    }

    data class Ergebnis(
        val fonds: List<Fonds>,
        val vorab: Double,
        val steuerpflichtig: Double,
        val verlusttopf: Double,
        val freibetrag: Double,
        val nachAbzug: Double,
        val steuer: Double,
        val kasse: Double,
    ) {
        val reicht: Boolean get() = kasse + 1e-9 >= steuer
    }

    // Sum over all funds. satz: flat withholding tax including solidarity surcharge as a fraction (0.26375). verlusttopf: loss carry-forward of the
    // other income, freibetrag: saver's allowance of the following year (unused).
    fun overallOf(fonds: List<Fonds>, satz: Double, verlusttopf: Double, freibetrag: Double, kasse: Double): Ergebnis {
        val vorab = fonds.sumOf { it.vorab }
        val pflicht = fonds.sumOf { it.steuerpflichtig }
        val nachTopf = max(0.0, pflicht - max(0.0, verlusttopf))
        val nach = max(0.0, nachTopf - max(0.0, freibetrag))
        return Ergebnis(fonds, vorab, pflicht, verlusttopf, freibetrag, nach, nach * satz, kasse)
    }
}
