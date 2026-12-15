package app.tryfolio.ui

import app.tryfolio.engine.ExportDaten
import app.tryfolio.engine.ExportFormat
import app.tryfolio.engine.Historie078

// Zahlen der Karte "Bewertung gegen die eigene Geschichte" fuer den Bericht: dieselbe Rechnung (Historie078.bandAnsicht) mit der Ansicht
// der Karte beim Oeffnen (ganze Reihe, nichts ausgeblendet), dazu die kuerzeren Zeitraeume, die die Karte zur Wahl anbietet.
// kapitelWert: das Vielfache im Kapitel Bewertung, es steht nur da, wenn es um mehr als ein Viertel vom heutigen Wert abweicht (wie auf der Karte).
// Null, wenn die Karte keinen Wert zeigt (heutiger Wert ueber der Plausibilitaetsgrenze) oder keine Wochenreihe vorliegt.
internal fun bandDaten(q: SpannenQuelle, kapitelWert: Double?): ExportDaten.Historie? {
    val ansicht = Historie078.bandAnsicht(q.art, q.basen, q.kurse, q.faktor, q.kurs, q.heute, q.spanne)
    if (!ansicht.plausibel) return null
    val reihe = ansicht.verlauf?.raster?.takeIf { it.size >= 2 } ?: return null
    val s = ansicht.spanne
    val zeitraeume = ansicht.angebot.mapNotNull { j ->
        val a = Historie078.bandAnsicht(q.art, q.basen, q.kurse, q.faktor, q.kurs, q.heute, q.spanne, wunschJahre = j)
        if (a.jahre != j) null else ExportDaten.Zeitraum(j, a.spanne.median, a.spanne.unten, a.spanne.oben, a.rang)
    }
    val abweichend = kapitelWert?.takeIf { it > 0 && !ansicht.veraltet && kotlin.math.abs(s.heute / it - 1.0) > 0.25 }
    return ExportDaten.Historie(
        q.art.name, reihe.map { it.wert }, s.median, if (ansicht.veraltet) null else s.heute,
        ExportFormat.tag(reihe.first().tag, true).takeLast(4), ExportFormat.tag(reihe.last().tag, true).takeLast(4),
        s.unten, s.oben, ansicht.rang, s.n, zeitraeume, abweichend,
    )
}
