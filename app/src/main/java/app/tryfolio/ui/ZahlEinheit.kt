package app.tryfolio.ui

// Number and unit stay together when wrapping: the space between a digit and the following unit
// („14 %“, „5 Jahre“, „2 Mrd.“, „3 x“) becomes a non-breaking space (U+00A0). Everything else stays unchanged,
// also words like „bis“ and signs. The text length does not change.
internal object ZahlEinheit {
    private val EINHEIT = Regex(
        "(?<=[0-9]) (?=(?:%|‰|[\$€£¥]|CHF|Fr\\.|[x×]|Mio\\.|Mrd\\.|Bio\\.|Tsd\\.|bps?|bn|" +
            "Jahr(?:e|en|es)?|Tag(?:e|en)?|Monat(?:e|en)?|Woche(?:n)?|years?|days?|months?|weeks?)(?![\\p{L}\\p{N}]))",
    )

    fun asFixed(text: String): String =
        if (text.indexOf(' ') < 0) text else text.replace(EINHEIT, " ")
}
