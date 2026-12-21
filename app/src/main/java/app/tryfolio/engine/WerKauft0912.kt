package app.tryfolio.engine

import app.tryfolio.market.Handelnde
import app.tryfolio.market.Investoren

// "Wer kauft gerade" [0.88, Nr. 19], part 2: besides insiders and 13D filers (SecErst.kaeufer) the app's superinvestors (13F,
// new and additional purchases in the last reported quarter) and the politicians with purchases in the last 90 days (House, Senate,
// administration). Pure computation on the entries of "Wer handelt den Wert" (market/Handelnde.kt), without network.
object WerKauft0912 {

    const val TAGE = 90
    private const val TAG_MS = 86_400_000L

    // neu: the investor reported the security for the first time in the last quarter (otherwise increased). anteil: share of the reported portfolio.
    class Fonds(val name: String, val firma: String, val neu: Boolean, val stichtag: String, val anteil: Double, val wert: Double)

    // summe: estimated sum of the purchases in dollars (middle of the ranges), letzte: day of the latest purchase (ms)
    class Politiker(val name: String, val gruppe: Handelnde.Gruppe, val kaeufe: Int, val summe: Double, val letzte: Long)

    class Zusatz(val fonds: List<Fonds>, val politiker: List<Politiker>) {
        val leer: Boolean get() = fonds.isEmpty() && politiker.isEmpty()

        // Reference date of the newest filing among the investors (ISO), empty without investors
        val stichtag: String get() = fonds.maxOfOrNull { it.stichtag }.orEmpty()
    }

    // Day on which the transaction counts: filing day, otherwise the day of the transaction (like Konvergenz)
    private fun tagDesKaufs(g: app.tryfolio.market.Kongress.Geschaeft): Long = g.gemeldet.takeIf { it > 0 } ?: g.datum

    fun zusammenfassen(eintraege: List<Handelnde.Eintrag>, jetzt: Long, tage: Int = TAGE): Zusatz {
        val grenze = jetzt - tage * TAG_MS
        val fonds = eintraege.filter {
            it.gruppe == Handelnde.Gruppe.INVESTOR && (it.wandel == Investoren.Wandel.NEU || it.wandel == Investoren.Wandel.ERHOEHT)
        }.map { Fonds(it.name, it.firma, it.wandel == Investoren.Wandel.NEU, it.stichtag, it.anteil, it.wert) }
            .sortedWith(compareByDescending<Fonds> { it.neu }.thenByDescending { it.wert })
        val politiker = eintraege.filter { it.gruppe != Handelnde.Gruppe.INVESTOR }.mapNotNull { e ->
            val k = e.geschaefte.filter { it.kauf && tagDesKaufs(it) >= grenze }
            if (k.isEmpty()) null else Politiker(e.name, e.gruppe, k.size, k.sumOf { it.mitte }, k.maxOf { tagDesKaufs(it) })
        }.sortedWith(compareByDescending<Politiker> { it.summe }.thenByDescending { it.letzte })
        return Zusatz(fonds, politiker)
    }
}
