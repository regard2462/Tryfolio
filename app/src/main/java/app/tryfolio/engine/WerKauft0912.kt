package app.tryfolio.engine

import app.tryfolio.market.Handelnde
import app.tryfolio.market.Investoren

// "Wer kauft gerade" [0.88, Nr. 19], Teil 2: neben Insidern und 13D-Meldern (SecErst.kaeufer) die Superinvestoren der App (13F,
// Neu- und Zukaeufe im letzten gemeldeten Quartal) und die Politiker mit Kaeufen in den letzten 90 Tagen (Haus, Senat,
// Regierung). Reine Rechnung auf den Eintraegen von "Wer handelt den Wert" (market/Handelnde.kt), ohne Netz.
object WerKauft0912 {

    const val TAGE = 90
    private const val TAG_MS = 86_400_000L

    // neu: der Investor hat den Wert im letzten Quartal erstmals gemeldet (sonst aufgestockt). anteil: Anteil am gemeldeten Depot.
    class Fonds(val name: String, val firma: String, val neu: Boolean, val stichtag: String, val anteil: Double, val wert: Double)

    // summe: geschaetzte Summe der Kaeufe in Dollar (Mitte der Spannen), letzte: Tag des juengsten Kaufs (ms)
    class Politiker(val name: String, val gruppe: Handelnde.Gruppe, val kaeufe: Int, val summe: Double, val letzte: Long)

    class Zusatz(val fonds: List<Fonds>, val politiker: List<Politiker>) {
        val leer: Boolean get() = fonds.isEmpty() && politiker.isEmpty()

        // Stichtag der neuesten Meldung unter den Investoren (ISO), leer ohne Investoren
        val stichtag: String get() = fonds.maxOfOrNull { it.stichtag }.orEmpty()
    }

    // Tag, an dem das Geschaeft zaehlt: Meldetag, sonst Tag des Geschaefts (wie Konvergenz)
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
