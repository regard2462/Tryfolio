package app.tryfolio.ui

// Zahl und Einheit bleiben beim Umbrechen zusammen: Das Leerzeichen zwischen einer Ziffer und der folgenden Einheit
// („14 %“, „5 Jahre“, „2 Mrd.“, „3 x“) wird zum geschuetzten Leerzeichen (U+00A0). Alles andere bleibt unveraendert,
// auch Woerter wie „bis“ und Vorzeichen. Die Textlaenge aendert sich nicht.
internal object ZahlEinheit {
    private val EINHEIT = Regex(
        "(?<=[0-9]) (?=(?:%|‰|[\$€£¥]|CHF|Fr\\.|[x×]|Mio\\.|Mrd\\.|Bio\\.|Tsd\\.|bps?|bn|" +
            "Jahr(?:e|en|es)?|Tag(?:e|en)?|Monat(?:e|en)?|Woche(?:n)?|years?|days?|months?|weeks?)(?![\\p{L}\\p{N}]))",
    )

    fun fest(text: String): String =
        if (text.indexOf(' ') < 0) text else text.replace(EINHEIT, " ")
}
