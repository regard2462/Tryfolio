package app.tryfolio.engine

// [0.78] State of sheets as text so that it survives a page opened from the sheet: the sheet leaves
// the composition while the page lies on top, and reads its state back when it returns.
object Blattzustand {
    private const val TRENNER = "|"

    // One leg of the option calculator: type, quantity (negative = sold), strike.
    fun beinText(art: String, menge: Int, strike: Double): String = art + TRENNER + menge + TRENNER + strike

    // Counterpart of beinText; null on unreadable text.
    fun beinLesen(text: String): Triple<String, Int, Double>? {
        val teile = text.split(TRENNER)
        if (teile.size != 3 || teile[0].isBlank()) return null
        val menge = teile[1].toIntOrNull() ?: return null
        val strike = teile[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        return Triple(teile[0], menge, strike)
    }

    // A headline of the daily review: title, source, address, time. An empty list stands for „keine offen“ (none open).
    fun nachrichtFelder(n: Tagesrueckblick.Nachricht?): List<String> =
        if (n == null) emptyList() else listOf(n.titel, n.quelle, n.link, n.zeit.toString())

    fun nachrichtLesen(felder: List<String>): Tagesrueckblick.Nachricht? {
        if (felder.size != 4) return null
        val zeit = felder[3].toLongOrNull() ?: return null
        return Tagesrueckblick.Nachricht(felder[0], felder[1], felder[2], zeit)
    }
}
