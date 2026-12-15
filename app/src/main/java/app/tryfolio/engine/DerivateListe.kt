package app.tryfolio.engine

import kotlin.math.abs

// Sortierung der Optionsscheine (0.81): Standard ist die Naehe zum Kurs. Ein Schein am Geld hat ein Delta von etwa 0,5
// (Calls) oder -0,5 (Puts); je weiter das Delta davon entfernt ist, desto weiter liegt der Schein tief im Geld (nahe 1)
// oder weit aus dem Geld (nahe 0, praktisch wertlos).
object DerivateListe {
    const val GELD_DELTA = 0.5

    fun abstandAmGeld(delta: Double): Double = abs(abs(delta) - GELD_DELTA)

    // Abstand des Basispreises zum Kurs in Prozent des Kurses (0 = am Geld).
    fun abstandBasis(basis: Double, spot: Double): Double = if (spot > 0.0 && basis.isFinite()) abs(basis / spot - 1.0) * 100.0 else Double.MAX_VALUE

    // „Nahe am Kurs“: nach dem Abstand des Basispreises zum Kurs, bei gleichem Abstand die kuerzere Laufzeit zuerst. Das
    // Delta taugt dafuer nicht: ein lange laufender Schein weit ausserhalb des Geldes hat bei hoher Schwankung auch 0,5.
    fun <T> amKurs(liste: List<Pair<T, Double>>, spot: Double, basis: (T) -> Double, verfall: (T) -> Long): List<Pair<T, Double>> =
        liste.sortedWith(compareBy({ abstandBasis(basis(it.first), spot) }, { verfall(it.first) }))

    // „Nahe am Kurs“ heisst hoechstens so weit weg: Basispreis in Prozent des Kurses ueber oder unter dem Kurs. Weiter weg
    // steht ein Schein nicht unter dieser Ueberschrift (er ist ueber die Sortierung nach Delta zu finden).
    const val NAHE_MAX_PROZENT = 20.0

    fun istNahe(basis: Double, spot: Double): Boolean = abstandBasis(basis, spot) <= NAHE_MAX_PROZENT

    // Nur Scheine innerhalb der Mindestnaehe, nach Abstand sortiert; ohne einen solchen Schein die ganze Liste nach
    // Abstand (die Ueberschrift sagt das dann, siehe nurNachAbstand).
    fun <T> nahe(liste: List<Pair<T, Double>>, spot: Double, basis: (T) -> Double, verfall: (T) -> Long): List<Pair<T, Double>> {
        val alle = amKurs(liste, spot, basis, verfall)
        return alle.filter { istNahe(basis(it.first), spot) }.ifEmpty { alle }
    }

    fun <T> nurNachAbstand(liste: List<Pair<T, Double>>, spot: Double, basis: (T) -> Double): Boolean =
        liste.isNotEmpty() && liste.none { istNahe(basis(it.first), spot) }

    // Paare aus Produkt und Delta, der Schein mit dem Delta am naechsten an 0,5 zuerst.
    fun <T> amGeld(liste: List<Pair<T, Double>>): List<Pair<T, Double>> = liste.sortedBy { abstandAmGeld(it.second) }
}
