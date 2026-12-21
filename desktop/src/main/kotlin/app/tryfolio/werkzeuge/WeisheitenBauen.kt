package app.tryfolio.werkzeuge

import app.tryfolio.engine.Weisheiten
import app.tryfolio.engine.Weisheiten.Zeitreihe
import java.io.File
import java.time.LocalDate

// Builds assets/indikatoren/weisheiten.json (stock market adages and rules of thumb with verdict) from the daily series of the S&P 500 and further
// series. The folder is filled by tools/warnrueckblick/holen.py (y_gspc, y_vix, y_irx, y_tnx, y_w5000, shiller_*, bea_bip, lines
// „JJJJ-MM-TT,Wert“) and tools/daten/weisheiten_holen.py (ff_smb, ff_hml, ff_mom, cpi). Calculation in engine/Weisheiten.kt; the file
// carries only the results, no prices. As a check, the tool also computes the cards that the app itself makes from the
// annual series of market history (assets/globus/jst.json, assets/indikatoren/lange_reihen.json), and outputs them.
// Invocation: gradlew :desktop:weisheiten -Pdaten=<folder> [-Pziel=<file>]

private fun seriesOf(datei: File, nurPositiv: Boolean = true): Zeitreihe? {
    if (!datei.exists()) return null
    val z = datei.readLines().mapNotNull { l ->
        val p = l.split(',')
        if (p.size < 2) return@mapNotNull null
        val d = runCatching { LocalDate.parse(p[0]).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        val w = p[1].toDoubleOrNull()?.takeIf { !nurPositiv || it > 0 } ?: return@mapNotNull null
        d to w
    }.sortedBy { it.first }.distinctBy { it.first }
    return Zeitreihe(z.map { it.first }.toLongArray(), z.map { it.second }.toDoubleArray())
}

private fun zeile(k: Weisheiten.Karte) = "${k.id} ${k.urteil} ${k.von}-${k.bis} z=${k.z} balken=${k.balken.joinToString { "${it.k}:${it.w}" }} reihe=${k.reihe.take(20)}"

fun main(args: Array<String>) {
    val ordner = File(args[0])
    val sp = seriesOf(File(ordner, "y_gspc.csv")) ?: error("y_gspc.csv fehlt")
    val extra = Weisheiten.Extra(
        vix = seriesOf(File(ordner, "y_vix.csv")), irx = seriesOf(File(ordner, "y_irx.csv")), tnx = seriesOf(File(ordner, "y_tnx.csv")),
        w5000 = seriesOf(File(ordner, "y_w5000.csv")), bip = seriesOf(File(ordner, "bea_bip.csv")), cape = seriesOf(File(ordner, "shiller_cape.csv")),
        shillerKurs = seriesOf(File(ordner, "shiller_kurs.csv")), shillerDividende = seriesOf(File(ordner, "shiller_dividende.csv")),
        shillerZins = seriesOf(File(ordner, "shiller_zins.csv")), shillerGewinn = seriesOf(File(ordner, "shiller_gewinn.csv")),
        cpi = seriesOf(File(ordner, "cpi.csv")), smb = seriesOf(File(ordner, "ff_smb.csv"), false), hml = seriesOf(File(ordner, "ff_hml.csv"), false),
        mom = seriesOf(File(ordner, "ff_mom.csv"), false),
    )
    val karten = Weisheiten.calculateIt(sp.tage, sp.werte, extra)
    val erwartet = Weisheiten.IDS.filter { it !in Weisheiten.LAUFZEIT_IDS }
    require(karten.size >= 50) { "Zu wenige Karten: ${karten.size}" }
    val datei = Weisheiten.Datei(Weisheiten.stateOf(sp.tage, sp.werte), karten)
    File(args[1]).writeText(Weisheiten.writeOut(datei))
    for (k in karten) println(zeile(k))
    println("Ohne Karte (Laufzeit in der App: ${Weisheiten.LAUFZEIT_IDS}): ${erwartet.filter { id -> karten.none { it.id == id } }}")
}
