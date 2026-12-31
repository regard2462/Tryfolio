package app.tryfolio.werkzeuge

import app.tryfolio.engine.WarnRueckblick
import app.tryfolio.engine.WarnRueckblick.Reihe
import app.tryfolio.engine.ZeichenRueckblick
import java.io.File
import java.time.LocalDate

// Builds assets/indikatoren/zeichen_rueckblick.json (bottom signals at the major lows of the S&P 500, measures of the
// bubble detector at the highs before crashes) from the raw series that tools/warnrueckblick/holen.py puts into a
// folder (lines „JJJJ-MM-TT,Wert“). Calculation in engine/ZeichenRueckblick.kt; the file carries only the values at the
// highs and lows and the count of the phases, no series.
// Invocation: gradlew :desktop:zeichenRueckblick -Pdaten=<folder> [-Pziel=<file>]

private fun seriesOf(ordner: File, name: String, verzug: Int = 0, maxAlter: Int = 10): Reihe? {
    val f = File(ordner, "$name.csv")
    if (!f.exists()) { System.err.println("fehlt: $name"); return null }
    val z = f.readLines().mapNotNull { l ->
        val p = l.split(',')
        if (p.size < 2) return@mapNotNull null
        val d = runCatching { LocalDate.parse(p[0]).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        val w = p[1].toDoubleOrNull() ?: return@mapNotNull null
        d to w
    }.sortedBy { it.first }.distinctBy { it.first }
    return Reihe(z.map { it.first }.toLongArray(), z.map { it.second }.toDoubleArray(), verzug, maxAlter)
}

fun main(args: Array<String>) {
    val ordner = File(args[0])
    val ziel = File(args[1])
    val gspc = seriesOf(ordner, "y_gspc")!!
    val wilshire = seriesOf(ordner, "y_w5000")
    // The same series, lags and maximum ages as in the warning signs review (WarnzeichenRueckblickBauen.kt)
    val reihen = listOf(
        WarnRueckblick.R_SP to gspc,
        WarnRueckblick.R_VIX to seriesOf(ordner, "y_vix"),
        WarnRueckblick.R_ZINS10 to seriesOf(ordner, "y_tnx"),
        WarnRueckblick.R_CAPE to seriesOf(ordner, "shiller_cape", WarnRueckblick.VERZUG_CAPE, 70),
        WarnRueckblick.R_GEWINN to seriesOf(ordner, "shiller_gewinn", WarnRueckblick.VERZUG_GEWINN, 200),
        WarnRueckblick.R_MARGIN to seriesOf(ordner, "z1_margin", WarnRueckblick.VERZUG_Z1, 120),
        WarnRueckblick.R_AKTIEN_WERT to seriesOf(ordner, "z1_aktien", WarnRueckblick.VERZUG_Z1, 120)?.let { WarnRueckblick.splicedSeries(it, wilshire) },
        WarnRueckblick.R_WILSHIRE to wilshire,
        WarnRueckblick.R_BIP to seriesOf(ordner, "bea_bip", WarnRueckblick.VERZUG_BIP, 120),
        ZeichenRueckblick.R_ZINS_LANG to seriesOf(ordner, "shiller_zins", ZeichenRueckblick.VERZUG_ZINS_LANG, 70),
        ZeichenRueckblick.R_SPY to seriesOf(ordner, "y_spy"),
        ZeichenRueckblick.R_RSP to seriesOf(ordner, "y_rsp"),
        ZeichenRueckblick.R_IPO to seriesOf(ordner, "y_ipo"),
    ).mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
    val d = ZeichenRueckblick.calculateIt(gspc.tage, gspc.werte, WarnRueckblick.Quellen(reihen), LocalDate.ofEpochDay(gspc.tage.last()).toString())
    ziel.parentFile?.mkdirs()
    ziel.writeText(ZeichenRueckblick.writeOut(d))
    val aus = StringBuilder()
    fun dayOf(t: Int) = LocalDate.ofEpochDay(t.toLong()).toString()
    aus.appendLine("geschrieben: ${ziel.name} (${ziel.length()} Bytes), Stand ${d.stand}")
    aus.appendLine("== ${d.boeden.size} Boeden")
    for (b in d.boeden) {
        val (e, n) = ZeichenRueckblick.tallyOf(b)
        aus.appendLine("  ${dayOf(b.hoch)} -> ${dayOf(b.tief)} -${b.rueckgang}% danach ${b.danach} | $e von $n | " + b.werte.joinToString(" ") { "${it.id}=${it.wert}${it.zusatz?.let { z -> "/$z" } ?: ""}:${ZeichenRueckblick.situationOf(it)}" })
    }
    aus.appendLine("== Phasen")
    for (a in d.alarme) aus.appendLine("  ${a.id} ab ${dayOf(a.ab)} phasen ${a.phasen} mitBoden ${a.mitBoden} fehl ${a.fehlalarme} offen ${a.offen} | Boeden ${a.erfuellt}/${a.boeden} | Zeit ${a.zeit}")
    aus.appendLine("== offen ab ${ZeichenRueckblick.findTurnpoints(gspc.werte).offenAb?.let { LocalDate.ofEpochDay(gspc.tage[it]) }}")
    aus.appendLine("== ${d.blasen.size} Hochs")
    for (h in d.blasen) {
        val (r, n) = ZeichenRueckblick.tallyOf(h)
        aus.appendLine("  ${dayOf(h.hoch)} -> ${dayOf(h.tief)} -${h.rueckgang}% | $r von $n | " + h.werte.joinToString(" ") { "${it.id}=${it.wert}${it.zusatz?.let { z -> "/$z" } ?: ""}:${ZeichenRueckblick.trafficLightOf(it)}" })
    }
    print(aus)
    args.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { File(it).writeText(aus.toString()) }
}
