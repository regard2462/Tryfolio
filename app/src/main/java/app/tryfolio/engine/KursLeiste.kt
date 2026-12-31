package app.tryfolio.engine

// Ongoing price notification (0.88, Android only): up to three assets that stand in the notification bar. This file
// contains the platform-free side: selection of the assets and the lines. The notification itself is built by KursLeiste (Android).
object KursLeiste {
    const val MAX = 3

    // Selection as text in storage: symbols separated by commas
    fun readFrom(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX)

    fun writeOut(symbole: List<String>): String = symbole.distinct().take(MAX).joinToString(",")

    // A tap toggles the asset; if the selection is full, the new asset replaces the oldest
    fun toggleIt(symbole: List<String>, symbol: String): List<String> = when {
        symbol in symbole -> symbole - symbol
        symbole.size >= MAX -> symbole.drop(symbole.size - MAX + 1) + symbol
        else -> symbole + symbol
    }

    // abzeichen: session of the price (pre-market, after-hours, overnight with change), empty in the regular session
    class Zeile(val name: String, val kurs: String, val aenderung: String, val steigt: Boolean, val abzeichen: String = "")

    // Line per asset: "name price change" and the badge; assets without a price are dropped
    fun text(z: Zeile): String = z.name + " " + z.kurs + " " + z.aenderung + if (z.abzeichen.isEmpty()) "" else "  " + z.abzeichen

    fun linesFor(werte: List<Zeile>): List<String> = werte.map { text(it) }

    // Short text of the collapsed notification: all lines one after another, separated by a vertical bar
    fun shortForm(werte: List<Zeile>): String = werte.joinToString(" | ") { text(it) }
}
