package app.tryfolio.werkzeuge

import app.tryfolio.engine.Halbjahr
import app.tryfolio.engine.Kursmuster
import java.io.File
import java.time.LocalDate

// Builds assets/indikatoren/kursmuster.json (presidential cycle and seasonal patterns) from the daily series that
// tools/warnrueckblick/holen.py puts into a folder (y_gspc.csv, y_gdaxi.csv, lines „JJJJ-MM-TT,Wert“).
// Calculation in engine/Kursmuster.kt; the file carries only the results, no prices.
// Invocation: gradlew :desktop:kursmuster -Pdaten=<folder> [-Pziel=<file>] [-Phalbjahr=<file>]
// The same series produce assets/indikatoren/halbjahr.json (winter against summer half-year, engine/Halbjahr.kt).

private fun dailySeries(ordner: File, name: String): Pair<LongArray, DoubleArray> {
    val z = File(ordner, "$name.csv").readLines().mapNotNull { l ->
        val p = l.split(',')
        if (p.size < 2) return@mapNotNull null
        val d = runCatching { LocalDate.parse(p[0]).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        val w = p[1].toDoubleOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        d to w
    }.sortedBy { it.first }.distinctBy { it.first }
    return z.map { it.first }.toLongArray() to z.map { it.second }.toDoubleArray()
}

fun main(args: Array<String>) {
    val ordner = File(args[0])
    val ziel = File(args[1])
    val (spTage, spKurs) = dailySeries(ordner, "y_gspc")
    val (daxTage, daxKurs) = dailySeries(ordner, "y_gdaxi")
    val indizes = listOfNotNull(
        Kursmuster.calculateIt("sp500", spTage, spKurs, mitZyklus = true),
        Kursmuster.calculateIt("dax", daxTage, daxKurs, mitZyklus = false),
    )
    require(indizes.size == 2) { "Reihen zu kurz" }
    // As of: last full month of the shorter evaluation
    val stand = indizes.minOf { it.monatBis }
    ziel.writeText(Kursmuster.writeOut(Kursmuster.Datei(stand, indizes)))
    for (i in indizes) {
        println("${i.id}: Jahre ${i.vonJahr} bis ${i.bisJahr}, Monate ${i.monatVon} bis ${i.monatBis}")
        if (i.zyklus.isNotEmpty()) println("  Zyklus " + i.zyklus.joinToString { "${it.mittel} (${it.positiv}/${it.anzahl})" })
        println("  Monate " + i.monate.joinToString { "${it.mittel} (${it.positiv}/${it.anzahl})" })
    }
    val halb = listOfNotNull(Halbjahr.calculateIt("sp500", spTage, spKurs), Halbjahr.calculateIt("dax", daxTage, daxKurs))
    require(halb.size == 2) { "Reihen zu kurz fuer die Halbjahre" }
    args.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { File(it).writeText(Halbjahr.writeOut(Halbjahr.Datei(stand, halb))) }
    for (h in halb) println("${h.id}: Halbjahre ${h.vonJahr} bis ${h.bisJahr}, Winter ${h.winter.mittel}, Sommer ${h.sommer.mittel}, vorn ${h.winterVorn}/${h.jahre}, Regel ${h.regelJahr}, Halten ${h.haltenJahr}")
}
