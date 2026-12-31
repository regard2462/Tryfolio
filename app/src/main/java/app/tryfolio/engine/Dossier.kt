package app.tryfolio.engine

import app.tryfolio.i18n.Welle3Texte

// [0.88 Welle 3] "Dossier kopieren" in the export menu of the security page: short overview as plain text for the clipboard. The text comes from
// the same data (ExportDaten) as the short overview as PDF: price, metrics, valuation, analysts, insiders, pros and cons, holders,
// news and the sources with license. Empty sections are missing. Without network, the caller chooses the language.
object Dossier {
    private const val MAX_INSIDER = 5
    private const val MAX_PUNKTE = 4
    private const val MAX_HALTER = 5
    private const val MAX_NEWS = 5
    private const val MAX_LISTE = 6

    fun text(d: ExportDaten, de: Boolean): String {
        fun t(k: String, vararg w: String) = Welle3Texte.text(de, k, *w)
        val z = ArrayList<String>()
        fun emptyOne() { if (z.isNotEmpty() && z.last().isNotEmpty()) z += "" }
        fun headerOf(k: String) { emptyOne(); z += t(k) + ":" }
        fun zeile(k: String, v: String?) { if (!v.isNullOrBlank()) z += "- " + t(k) + ": " + v }
        fun moneyText(v: Double, w: String = d.waehrung) = ExportFormat.compacted(v, de) + (if (w.isBlank()) "" else " $w")
        fun numberFrom(v: Double?, nk: Int = 1) = v?.takeIf { it.isFinite() }?.let { ExportFormat.numberFrom(it, nk, de) }

        z += d.name + " (" + d.symbol + ")"
        listOf(d.sektor.ifBlank { d.branche }, d.land).filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotEmpty() }?.let { z += it }
        d.kurs?.let { k ->
            val aend = d.aenderung?.let { " (" + ExportFormat.percentOf(it, 2, de, true) + ")" }.orEmpty()
            z += t("do.kurs") + ": " + ExportFormat.priceFor(k, de) + (if (d.waehrung.isBlank()) "" else " " + d.waehrung) + aend
        }
        if (d.stand.isNotBlank()) z += t("do.stand", d.stand)

        val m = d.multiplikatoren
        if (m != null && !m.leer) {
            headerOf("do.kennzahlen")
            zeile("do.kgv", numberFrom(m.kgv)); zeile("do.kgvErw", numberFrom(m.kgvErwartet)); zeile("do.kbv", numberFrom(m.kbv)); zeile("do.kuv", numberFrom(m.kuv))
            zeile("do.evEbitda", numberFrom(m.evEbitda)); zeile("do.gewinnJeAktie", numberFrom(m.gewinnJeAktie, 2))
            m.boersenwert?.let { zeile("do.boersenwert", moneyText(it)) }
            m.unternehmenswert?.let { zeile("do.unternehmenswert", moneyText(it)) }
        }
        if (d.kennzahlen.isNotEmpty()) {
            headerOf("do.kennzahlen")
            d.kennzahlen.forEach { (k, v) -> if (v.isNotBlank()) z += "- $k: $v" }
        }
        d.balkenListen.forEach { b ->
            if (b.zeilen.isEmpty()) return@forEach
            z += ""
            z += b.titel + ":"
            b.zeilen.take(MAX_LISTE).forEach { (n, a) -> z += "- $n: " + ExportFormat.shareOf(a, 1, de) }
        }
        d.jahre.lastOrNull()?.let { j ->
            val w = d.jahreWaehrung.ifBlank { j.waehrung }
            if (j.umsatz != null || j.nettogewinn != null || j.bilanzsumme != null) {
                emptyOne()
                z += t("do.jahr", j.ende.take(10)) + ":"
                j.umsatz?.let { zeile("do.umsatz", moneyText(it, w)) }
                j.nettogewinn?.let { zeile("do.nettogewinn", moneyText(it, w)) }
                j.bilanzsumme?.let { zeile("do.bilanzsumme", moneyText(it, w)) }
            }
        }
        d.piotroski?.takeIf { it.geprueft > 0 }?.let { zeile("do.piotroski", "${it.score} / ${it.geprueft}") }
        d.altman?.let { zeile("do.altman", ExportFormat.numberFrom(it.z, 2, de)) }

        d.urteil?.let { u ->
            headerOf("do.bewertung")
            z += "- " + t(
                "do.urteil", u.einstufung, u.kursziel?.let { ExportFormat.priceFor(it, de) + " " + u.waehrung.ifBlank { d.waehrung } } ?: "–",
                u.sicherheitsmarge?.let { ExportFormat.shareOf(it, 0, de, true) } ?: "–",
            )
            if (u.einordnung.isNotBlank()) z += "- " + u.einordnung
            if (u.warnung.isNotBlank()) z += "- " + u.warnung
        }
        if (d.modelle.isNotEmpty()) {
            if (d.urteil == null) headerOf("do.bewertung")
            d.modelle.take(MAX_LISTE).forEach { z += "- " + it.modell + ": " + it.wert + (if (it.abstand.isBlank()) "" else " (" + it.abstand + ")") }
        }
        d.analysten?.takeIf { it.anzahl > 0 }?.let { a ->
            headerOf("do.analysten")
            z += "- " + t("do.analystenZeile", a.anzahl.toString(), a.note?.let { ExportFormat.numberFrom(it, 1, de) } ?: "–")
            if (a.zielTief != null && a.zielHoch != null) {
                val w = a.waehrung.ifBlank { d.waehrung }
                z += "- " + t("do.ziele", ExportFormat.priceFor(a.zielTief, de), ExportFormat.priceFor(a.zielHoch, de), a.zielMittel?.let { ExportFormat.priceFor(it, de) + " " + w } ?: "–")
            }
        }
        if (d.insider.isNotEmpty()) {
            headerOf("do.insider")
            d.insider.take(MAX_INSIDER).forEach { i ->
                val betrag = i.wert?.let { " " + moneyText(it, i.waehrung) }.orEmpty()
                z += "- " + i.datum + ", " + i.person + (if (i.rolle.isBlank()) "" else " (" + i.rolle + ")") + ", " + t(if (i.kauf) "do.kauf" else "do.verkauf") + betrag
            }
        }
        d.waage?.takeIf { it.punkte.isNotEmpty() }?.let { w ->
            headerOf("do.waage")
            w.punkte.filter { it.dafuer }.sortedByDescending { it.gewicht }.take(MAX_PUNKTE).forEach { z += "- " + t("do.dafuer") + ": " + it.text }
            w.punkte.filter { !it.dafuer }.sortedByDescending { it.gewicht }.take(MAX_PUNKTE).forEach { z += "- " + t("do.dagegen") + ": " + it.text }
        }
        if (d.halter.isNotEmpty()) {
            headerOf("do.halter")
            d.halter.take(MAX_HALTER).forEach { z += "- " + it.name + ": " + ExportFormat.percentOf(it.anteil, 2, de) }
        }
        if (d.nachrichten.isNotEmpty()) {
            headerOf("do.news")
            d.nachrichten.take(MAX_NEWS).forEach { z += "- " + it.datum + ", " + it.quelle + ": " + it.titel }
        }
        if (d.quellen.isNotEmpty()) {
            headerOf("do.quellen")
            z += d.quellen.joinToString(", ") { if (it.second.isBlank()) it.first else it.first + " (" + it.second + ")" }
        }
        t("do.fuss").takeIf { it.isNotBlank() }?.let { emptyOne(); z += it }
        return z.joinToString("\n")
    }
}
