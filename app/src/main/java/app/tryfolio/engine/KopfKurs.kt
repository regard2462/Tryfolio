package app.tryfolio.engine

import app.tryfolio.data.Quote
import kotlin.math.abs

// Kurs im Kopf des Erweiterten Charts: derselbe wie auf der Wertpapierseite. Die letzte Tageskerze ist der Schluss des
// Heimatplatzes und kann vom juengsten Kurs abweichen (nachboerslich, vorboerslich, juengere deutsche Zweitnotiz).
object KopfKurs {

    class Wahl(val preis: Double, val zeit: Long)

    // Der Kurs, wenn er brauchbar und nicht aelter als die letzte Kerze ist und nicht als Fehlkurs auffaellt (mehr als 25 %
    // vom Schluss entfernt); sonst null, dann gilt die Kerze.
    fun waehle(quote: Quote?, letzteKerzeZeit: Long, letzterSchluss: Double): Wahl? {
        val q = quote ?: return null
        val preis = q.price
        if (!preis.isFinite() || preis <= 0) return null
        val zeit = if (q.marketTime > 0) q.marketTime else q.updatedAt
        if (zeit < letzteKerzeZeit) return null
        if (letzterSchluss > 0 && abs(preis / letzterSchluss - 1) > 0.25) return null
        return Wahl(preis, zeit)
    }
}
