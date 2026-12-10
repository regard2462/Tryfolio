package app.tryfolio.engine

import app.tryfolio.data.Series
import java.time.Instant
import java.time.ZoneId

// Start des Tagescharts (1T): Was beim Oeffnen gezeichnet wird und wie eine neue Reihe die gezeigte ersetzt.
// Regel: Eine Reihe steht nur dann sofort da, wenn sie zum selben Platz und zum selben Tag gehoert wie die erwartete Antwort.
// Sonst bleibt der Platzhalter, bis die Antwort kommt. Danach wechselt der Chart nur, wenn sich wirklich etwas aendert.
object ChartStart {

    // Kennung der Plaetze, aus denen die Antwort des Tagescharts entsteht: Heimatplatz und deutsche Zweitnotiz.
    // Dieselbe Kennung steht auf der gespeicherten Reihe (Series.platz) und auf der erwarteten Antwort.
    fun platz(heimat: String, zweit: String?): String = heimat + "|" + (zweit ?: "")

    // Darf die gespeicherte Reihe sofort gezeichnet werden? Ausserhalb des Tagescharts immer. Im Tageschart muss die Kennung der
    // Plaetze mit der erwarteten Antwort uebereinstimmen (ohne Kennung, etwa aus einem alten Stand, nie) und der Tag muss der
    // laufende sein: frisch gespeichert, oder noch kein neuer Handelstag moeglich (ChartTag).
    fun zeigbar(serie: Series, frisch: Boolean, erwarteterPlatz: String, tageschart: Boolean, jetzt: Long, zone: ZoneId): Boolean {
        if (!tageschart) return true
        if (serie.platz.isEmpty() || serie.platz != erwarteterPlatz) return false
        return frisch || !ChartTag.neuerTagMoeglich(serie, jetzt, zone)
    }

    // Darf die Vorab-Reihe des Heimatplatzes (ohne Zweitnotiz) gezeichnet werden? Nur in einen leeren Chart und nur, solange der
    // Heimatplatz regulaer handelt: dann fuehrt er die endgueltige Reihe, die Zweitnotiz ergaenzt nur die Zeit davor und danach.
    // Ausserhalb der Sitzung (Vorboerse, nach dem Schluss) fuehrt oft die deutsche Notierung mit anderem Niveau und anderer Dichte,
    // die Vorab-Reihe wuerde beim Eintreffen ersetzt.
    fun vorabZeigen(gezeigt: Series, heimatHandeltRegulaer: Boolean): Boolean = gezeigt.candles.isEmpty() && heimatHandeltRegulaer

    // Ob der Heimatplatz regulaer handelt, aus dem Kurs: Sitzung offen und der Kurs stammt nicht von einer anderen Notierung.
    fun heimatHandelt(marktStatus: String, andererPlatz: String): Boolean =
        marktStatus.equals("REGULAR", ignoreCase = true) && andererPlatz.isBlank()

    enum class Wechsel {
        // Gleiche Reihe: nichts aendern
        KEINER,
        // Leerer Chart, Fortsetzung der gezeigten Reihe oder anderer Bereich: sofort ersetzen
        SOFORT,
        // Die gezeigte Reihe wird durch eine andere ersetzt (anderer Verlauf, andere Achse): ueberblenden
        SANFT,
    }

    // Wie ersetzt neu die gezeigte Reihe alt? Fortsetzung heisst: alle Kerzen von alt ausser der letzten (die noch waechst) stehen
    // unveraendert am Anfang von neu, bei gleicher Zeitachse.
    fun wechsel(alt: Series, neu: Series): Wechsel {
        if (alt.candles.isEmpty() || neu.candles.isEmpty()) return if (alt == neu) Wechsel.KEINER else Wechsel.SOFORT
        if (alt.candles == neu.candles && alt.dayStart == neu.dayStart && alt.dayEnd == neu.dayEnd) return Wechsel.KEINER
        val gleicheAchse = alt.dayStart == neu.dayStart && alt.dayEnd == neu.dayEnd
        val a = alt.candles
        val n = neu.candles
        val fortsetzung = gleicheAchse && n.size >= a.size - 1 && (0 until a.size - 1).all { a[it] == n[it] }
        return if (fortsetzung) Wechsel.SOFORT else Wechsel.SANFT
    }

    // Kopf der Seite (Kurs, Prozent, Stand), solange nur ein gemerkter Kurs da ist und der frische noch kommt.
    enum class KopfZeige {
        // Kurs mit Prozent und Stand (gemerkter Kurs von heute, oder frischer Kurs)
        ALLES,
        // Kurs und Stand ohne Tagesprozent: der gemerkte Kurs ist von einem anderen Tag, der Abruf ist gescheitert oder beendet
        OHNE_PROZENT,
        // Nichts, bis der Abruf antwortet: der gemerkte Kurs ist von einem anderen Tag und der frische Kurs kommt in Kuerze
        NICHTS,
    }

    // standZeit: Boersenzeit des gemerkten Kurses (sonst Zeit des Abrufs). Tagesprozent und Bezugskurs gehoeren zum Tag dieses Kurses,
    // also nie mit dem heutigen Kurs vermischen.
    fun kopf(standZeit: Long, jetzt: Long, zone: ZoneId, laedt: Boolean): KopfZeige {
        fun tag(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        if (standZeit > 0 && tag(standZeit) == tag(jetzt)) return KopfZeige.ALLES
        return if (laedt) KopfZeige.NICHTS else KopfZeige.OHNE_PROZENT
    }
}
