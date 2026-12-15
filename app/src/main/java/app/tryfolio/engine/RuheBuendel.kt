package app.tryfolio.engine

// Ruhezeit der Alarme: Meldungen in der Ruhezeit (ausser von Werten mit „zeitkritisch“) laufen leise ein (Kanal der Ruhezeit).
// Die Kennungen ihrer Buchungen merkt AlarmEinstellung.aufgeschoben; nach dem Ende der Ruhezeit fasst eine gemeinsame Mitteilung sie zusammen.
object RuheBuendel {
    // So viele Zeilen zeigt die gemeinsame Mitteilung, der Rest steht als Zahl da
    const val MAX_ZEILEN = 8

    // Ob eine Meldung jetzt leise einlaeuft und fuer die gemeinsame Mitteilung vorgemerkt wird
    fun leise(e: AlarmEinstellung, minute: Int, zeitkritisch: Boolean): Boolean = !zeitkritisch && e.inRuhe(minute)

    // Ob die gemeinsame Mitteilung jetzt faellig ist: es wartet etwas und die Ruhezeit ist vorbei (auch wenn sie ausgeschaltet wurde)
    fun faellig(e: AlarmEinstellung, minute: Int): Boolean = e.aufgeschoben.isNotEmpty() && !e.inRuhe(minute)

    // Eine Zeile je Meldung: Name und erste Zeile des Texts; steht der Name schon im Text, nur der Text
    fun zeile(name: String, text: String): String {
        val erste = text.lineSequence().map { it.trim().removePrefix("•").trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return when {
            erste.isEmpty() -> name
            name.isBlank() || erste.contains(name, ignoreCase = true) -> erste
            else -> "$name: $erste"
        }
    }

    // Text der gemeinsamen Mitteilung: die ersten Zeilen, bei mehr die Zahl der uebrigen (mehr liefert „und {n} weitere“)
    fun text(zeilen: List<String>, mehr: (Int) -> String): String {
        if (zeilen.size <= MAX_ZEILEN) return zeilen.joinToString("\n")
        return (zeilen.take(MAX_ZEILEN - 1) + mehr(zeilen.size - (MAX_ZEILEN - 1))).joinToString("\n")
    }
}
