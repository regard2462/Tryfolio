package app.tryfolio.market

import app.tryfolio.engine.Runde11
import java.util.concurrent.CopyOnWriteArrayList

// Meldung "das Netz ist wieder da". Android meldet es ueber den Netzwerk-Rueckruf des Systems (plattform/NetzBeobachter),
// auf Desktop und iOS und als Zweitweg auch auf Android meldet es der Verbindungswaechter, wenn nach einem Ausfall wieder eine
// Antwort kommt. Die Hoerer (MarketRepository) erneuern Verbindungen, setzen Fehlerzustaende zurueck, die nur vom Ausfall kamen
// (nicht die Pausen nach 429), und stossen einen Abruf an. Ohne vorherigen Ausfall passiert nichts, es entstehen keine Abrufe.
object NetzRueckkehr {
    private val hoerer = CopyOnWriteArrayList<() -> Unit>()
    private val regel = Runde11.Rueckkehr()
    @Volatile private var fehlerstand: () -> Boolean = { false }

    fun hoeren(h: () -> Unit, fehler: () -> Boolean = { false }) {
        hoerer.add(h)
        fehlerstand = fehler
    }

    fun nichtMehrHoeren(h: () -> Unit) { hoerer.remove(h) }

    // Das Netz ist weg (Rueckruf des Systems oder Waechter)
    fun verloren() = regel.verloren()

    // Das Netz ist (wieder) da
    fun melden() {
        if (!regel.melden(System.currentTimeMillis(), runCatching { fehlerstand() }.getOrDefault(false))) return
        for (h in hoerer) runCatching { h() }
    }
}
