package app.tryfolio.engine

import app.tryfolio.engine.NewsThemen.Thema
import app.tryfolio.engine.WichtigThemen.Kat

// Themenfilter der Nachrichten (0.88): die Pillen ueber der Liste. Je Thema der Liste eine Pille, die haeufigsten vorn,
// das gewaehlte Thema immer sichtbar (auch wenn die Liste dazu gerade keine Meldung hat). Im Reiter "Wichtigste" kommen die
// Kategorien der Themen hinzu (WichtigThemen.Kat). Reine Rechnung.
object NewsFilterPillen {

    // Themen mit mindestens einer Meldung, nach Anzahl absteigend, bei Gleichstand in der Reihenfolge der Themen
    fun themen(zaehlung: Map<Thema, Int>, gewaehlt: Thema?): List<Thema> {
        val sortiert = Thema.entries.filter { (zaehlung[it] ?: 0) > 0 }
            .sortedWith(compareByDescending<Thema> { zaehlung[it] ?: 0 }.thenBy { it.ordinal })
        return if (gewaehlt != null && gewaehlt !in sortiert) listOf(gewaehlt) + sortiert else sortiert
    }

    // Wie oft jedes Thema in den Meldungen vorkommt (eine Meldung zaehlt fuer jede ihrer Marken)
    fun zaehlen(marken: List<List<Thema>>): Map<Thema, Int> {
        val m = HashMap<Thema, Int>()
        for (l in marken) for (t in l) m[t] = (m[t] ?: 0) + 1
        return m
    }

    // Kategorien mit mindestens einem Thema, in der Reihenfolge der Kategorien; die gewaehlte bleibt sichtbar
    fun kategorien(vorhanden: Collection<Kat>, gewaehlt: Kat?): List<Kat> {
        val l = Kat.entries.filter { it in vorhanden }
        return if (gewaehlt != null && gewaehlt !in l) listOf(gewaehlt) + l else l
    }

    // Nur die Themen der Kategorie; null = alle
    fun nachKategorie(liste: List<WichtigThemen.Thema>, kat: Kat?): List<WichtigThemen.Thema> =
        if (kat == null) liste else liste.filter { it.kat == kat }

    fun katVon(name: String?): Kat? = name?.let { n -> Kat.entries.firstOrNull { it.name == n } }
}
