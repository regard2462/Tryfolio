package app.tryfolio.ui

import app.tryfolio.engine.ExportDaten
import app.tryfolio.engine.ExportFormat
import app.tryfolio.engine.Historie078

// Numbers of the card "Bewertung gegen die eigene Geschichte" for the report: the same calculation (Historie078.bandView) with the card's
// view on opening (whole series, nothing hidden), plus the shorter periods the card offers for selection.
// kapitelWert: the multiple in the valuation chapter, it is only there if it differs by more than a quarter from today's value (as on the card).
// Null if the card shows no value (today's value above the plausibility limit) or no weekly series is available.
internal fun bandExportData(q: SpannenQuelle, kapitelWert: Double?): ExportDaten.Historie? {
    val ansicht = Historie078.bandView(q.art, q.basen, q.kurse, q.faktor, q.kurs, q.heute, q.spanne)
    if (!ansicht.plausibel) return null
    val reihe = ansicht.verlauf?.raster?.takeIf { it.size >= 2 } ?: return null
    val s = ansicht.spanne
    val zeitraeume = ansicht.angebot.mapNotNull { j ->
        val a = Historie078.bandView(q.art, q.basen, q.kurse, q.faktor, q.kurs, q.heute, q.spanne, wunschJahre = j)
        if (a.jahre != j) null else ExportDaten.Zeitraum(j, a.spanne.median, a.spanne.unten, a.spanne.oben, a.rang)
    }
    val abweichend = kapitelWert?.takeIf { it > 0 && !ansicht.veraltet && kotlin.math.abs(s.heute / it - 1.0) > 0.25 }
    return ExportDaten.Historie(
        q.art.name, reihe.map { it.wert }, s.median, if (ansicht.veraltet) null else s.heute,
        ExportFormat.dayOf(reihe.first().tag, true).takeLast(4), ExportFormat.dayOf(reihe.last().tag, true).takeLast(4),
        s.unten, s.oben, ansicht.rang, s.n, zeitraeume, abweichend,
    )
}
