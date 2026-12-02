package app.tryfolio.engine

import app.tryfolio.data.Quote

// Stand der Prozente in den Listen „Größte Bewegungen“ (0.86). Die Prozente sind dieselben wie in Merkliste und auf der
// Wertpapierseite (Quote.changePct). Diese Rechnung sagt nur, welchen Zeitraum sie meinen, damit die Liste ihn benennen kann,
// wenn er nicht der heutige Handelstag ist.
object BewegungenStand {
    enum class Art { HEUTE, VORBOERSLICH, LETZTE_SITZUNG }

    // zeit: Börsenzeit des jüngsten Kurses der letzten Sitzung, sonst 0
    class Stand(val art: Art, val zeit: Long)

    private const val TAG_MS = 86_400_000L
    private const val NEW_YORK_MS = 5 * 3_600_000L

    // Ein Kurs, der älter ist als diese Spanne, zählt in keiner Liste (Wochenende und Feiertage eingerechnet).
    const val MAX_ALTER_MS = 5 * TAG_MS

    fun frisch(q: Quote, jetzt: Long): Boolean = q.marketTime <= 0L || jetzt - q.marketTime <= MAX_ALTER_MS

    private fun zeit(q: Quote): Long = q.marketTime.takeIf { it > 0L } ?: q.updatedAt

    private fun tag(ms: Long): Long = (ms - NEW_YORK_MS).floorDiv(TAG_MS)

    fun art(q: Quote, jetzt: Long): Art {
        if (q.marketState.equals("PRE", true) && q.secondaryExchange.isEmpty()) return if (q.letzteSitzung) Art.LETZTE_SITZUNG else Art.VORBOERSLICH
        if (q.isOpen) return Art.HEUTE
        val z = zeit(q)
        return if (z <= 0L || tag(z) == tag(jetzt)) Art.HEUTE else Art.LETZTE_SITZUNG
    }

    // Stand der angezeigten Liste: Er gilt, wenn mehr als die Hälfte der Einträge ihn teilt, sonst gilt „heute“.
    fun stand(kurse: List<Quote>, jetzt: Long): Stand {
        if (kurse.isEmpty()) return Stand(Art.HEUTE, 0L)
        val arten = kurse.map { art(it, jetzt) }
        for (a in listOf(Art.VORBOERSLICH, Art.LETZTE_SITZUNG)) {
            if (arten.count { it == a } * 2 > arten.size) {
                val z = if (a == Art.LETZTE_SITZUNG) kurse.filterIndexed { i, _ -> arten[i] == a }.maxOf { zeit(it) } else 0L
                return Stand(a, z)
            }
        }
        return Stand(Art.HEUTE, 0L)
    }
}
