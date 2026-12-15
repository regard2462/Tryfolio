package app.tryfolio.engine

import app.tryfolio.i18n.Welle3Texte

// [0.88 Welle 3] "Dossier kopieren" im Exportmenue der Wertpapierseite: Kurzueberblick als Klartext fuer die Zwischenablage. Der Text kommt aus
// denselben Daten (ExportDaten) wie die Kurzuebersicht als PDF: Kurs, Kennzahlen, Bewertung, Analysten, Insider, Fuer und Wider, Halter,
// Nachrichten und die Quellen mit Lizenz. Leere Abschnitte fehlen. Ohne Netz, die Sprache waehlt der Aufrufer.
object Dossier {
    private const val MAX_INSIDER = 5
    private const val MAX_PUNKTE = 4
    private const val MAX_HALTER = 5
    private const val MAX_NEWS = 5
    private const val MAX_LISTE = 6

    fun text(d: ExportDaten, de: Boolean): String {
        fun t(k: String, vararg w: String) = Welle3Texte.text(de, k, *w)
        val z = ArrayList<String>()
        fun leer() { if (z.isNotEmpty() && z.last().isNotEmpty()) z += "" }
        fun kopf(k: String) { leer(); z += t(k) + ":" }
        fun zeile(k: String, v: String?) { if (!v.isNullOrBlank()) z += "- " + t(k) + ": " + v }
        fun geld(v: Double, w: String = d.waehrung) = ExportFormat.kompakt(v, de) + (if (w.isBlank()) "" else " $w")
        fun zahl(v: Double?, nk: Int = 1) = v?.takeIf { it.isFinite() }?.let { ExportFormat.zahl(it, nk, de) }

        z += d.name + " (" + d.symbol + ")"
        listOf(d.sektor.ifBlank { d.branche }, d.land).filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotEmpty() }?.let { z += it }
        d.kurs?.let { k ->
            val aend = d.aenderung?.let { " (" + ExportFormat.prozent(it, 2, de, true) + ")" }.orEmpty()
            z += t("do.kurs") + ": " + ExportFormat.preis(k, de) + (if (d.waehrung.isBlank()) "" else " " + d.waehrung) + aend
        }
        if (d.stand.isNotBlank()) z += t("do.stand", d.stand)

        val m = d.multiplikatoren
        if (m != null && !m.leer) {
            kopf("do.kennzahlen")
            zeile("do.kgv", zahl(m.kgv)); zeile("do.kgvErw", zahl(m.kgvErwartet)); zeile("do.kbv", zahl(m.kbv)); zeile("do.kuv", zahl(m.kuv))
            zeile("do.evEbitda", zahl(m.evEbitda)); zeile("do.gewinnJeAktie", zahl(m.gewinnJeAktie, 2))
            m.boersenwert?.let { zeile("do.boersenwert", geld(it)) }
            m.unternehmenswert?.let { zeile("do.unternehmenswert", geld(it)) }
        }
        if (d.kennzahlen.isNotEmpty()) {
            kopf("do.kennzahlen")
            d.kennzahlen.forEach { (k, v) -> if (v.isNotBlank()) z += "- $k: $v" }
        }
        d.balkenListen.forEach { b ->
            if (b.zeilen.isEmpty()) return@forEach
            z += ""
            z += b.titel + ":"
            b.zeilen.take(MAX_LISTE).forEach { (n, a) -> z += "- $n: " + ExportFormat.anteil(a, 1, de) }
        }
        d.jahre.lastOrNull()?.let { j ->
            val w = d.jahreWaehrung.ifBlank { j.waehrung }
            if (j.umsatz != null || j.nettogewinn != null || j.bilanzsumme != null) {
                leer()
                z += t("do.jahr", j.ende.take(10)) + ":"
                j.umsatz?.let { zeile("do.umsatz", geld(it, w)) }
                j.nettogewinn?.let { zeile("do.nettogewinn", geld(it, w)) }
                j.bilanzsumme?.let { zeile("do.bilanzsumme", geld(it, w)) }
            }
        }
        d.piotroski?.takeIf { it.geprueft > 0 }?.let { zeile("do.piotroski", "${it.score} / ${it.geprueft}") }
        d.altman?.let { zeile("do.altman", ExportFormat.zahl(it.z, 2, de)) }

        d.urteil?.let { u ->
            kopf("do.bewertung")
            z += "- " + t(
                "do.urteil", u.einstufung, u.kursziel?.let { ExportFormat.preis(it, de) + " " + u.waehrung.ifBlank { d.waehrung } } ?: "–",
                u.sicherheitsmarge?.let { ExportFormat.anteil(it, 0, de, true) } ?: "–",
            )
            if (u.einordnung.isNotBlank()) z += "- " + u.einordnung
            if (u.warnung.isNotBlank()) z += "- " + u.warnung
        }
        if (d.modelle.isNotEmpty()) {
            if (d.urteil == null) kopf("do.bewertung")
            d.modelle.take(MAX_LISTE).forEach { z += "- " + it.modell + ": " + it.wert + (if (it.abstand.isBlank()) "" else " (" + it.abstand + ")") }
        }
        d.analysten?.takeIf { it.anzahl > 0 }?.let { a ->
            kopf("do.analysten")
            z += "- " + t("do.analystenZeile", a.anzahl.toString(), a.note?.let { ExportFormat.zahl(it, 1, de) } ?: "–")
            if (a.zielTief != null && a.zielHoch != null) {
                val w = a.waehrung.ifBlank { d.waehrung }
                z += "- " + t("do.ziele", ExportFormat.preis(a.zielTief, de), ExportFormat.preis(a.zielHoch, de), a.zielMittel?.let { ExportFormat.preis(it, de) + " " + w } ?: "–")
            }
        }
        if (d.insider.isNotEmpty()) {
            kopf("do.insider")
            d.insider.take(MAX_INSIDER).forEach { i ->
                val betrag = i.wert?.let { " " + geld(it, i.waehrung) }.orEmpty()
                z += "- " + i.datum + ", " + i.person + (if (i.rolle.isBlank()) "" else " (" + i.rolle + ")") + ", " + t(if (i.kauf) "do.kauf" else "do.verkauf") + betrag
            }
        }
        d.waage?.takeIf { it.punkte.isNotEmpty() }?.let { w ->
            kopf("do.waage")
            w.punkte.filter { it.dafuer }.sortedByDescending { it.gewicht }.take(MAX_PUNKTE).forEach { z += "- " + t("do.dafuer") + ": " + it.text }
            w.punkte.filter { !it.dafuer }.sortedByDescending { it.gewicht }.take(MAX_PUNKTE).forEach { z += "- " + t("do.dagegen") + ": " + it.text }
        }
        if (d.halter.isNotEmpty()) {
            kopf("do.halter")
            d.halter.take(MAX_HALTER).forEach { z += "- " + it.name + ": " + ExportFormat.prozent(it.anteil, 2, de) }
        }
        if (d.nachrichten.isNotEmpty()) {
            kopf("do.news")
            d.nachrichten.take(MAX_NEWS).forEach { z += "- " + it.datum + ", " + it.quelle + ": " + it.titel }
        }
        if (d.quellen.isNotEmpty()) {
            kopf("do.quellen")
            z += d.quellen.joinToString(", ") { if (it.second.isBlank()) it.first else it.first + " (" + it.second + ")" }
        }
        t("do.fuss").takeIf { it.isNotBlank() }?.let { leer(); z += it }
        return z.joinToString("\n")
    }
}
