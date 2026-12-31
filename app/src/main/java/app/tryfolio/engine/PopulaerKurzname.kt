package app.tryfolio.engine

// Short names for the cells of „Beliebt“: every version is a whole name, nothing is cut off.
object PopulaerKurzname {
    // General end words without which the name remains the same („Micron Technology“ becomes „Micron“).
    private val ALLGEMEIN = setOf(
        "technology", "technologies", "computer", "computers", "platforms", "systems", "holdings", "holding",
        "group", "company", "corporation", "incorporated", "inc", "corp", "international", "industries",
    )

    // Versions of a name, longest first: the passed versions (full name, without legal form) and then
    // the last one without general end words. A one-word name stays as it is.
    fun candidatesFor(fassungen: List<String>): List<String> {
        val aus = LinkedHashSet<String>()
        fassungen.map { it.trim() }.filter { it.isNotEmpty() }.forEach { aus += it }
        var n = aus.lastOrNull().orEmpty()
        while (true) {
            val teile = n.split(' ').filter { it.isNotEmpty() }
            if (teile.size < 2 || teile.last().trimEnd('.', ',').lowercase() !in ALLGEMEIN) break
            n = teile.dropLast(1).joinToString(" ").trimEnd(',')
            if (n.length < 3) break
            aus += n
        }
        return aus.toList()
    }

    // The longest version that fits; null if none fits.
    fun pickFrom(kandidaten: List<String>, passt: (String) -> Boolean): String? = kandidaten.firstOrNull(passt)

    // Grid only if every security has a fitting version; otherwise „Beliebt“ is shown as a list with one row per security.
    fun showAsGrid(namen: List<List<String>>, passt: (String) -> Boolean): Boolean =
        namen.isNotEmpty() && namen.all { pickFrom(it, passt) != null }
}
