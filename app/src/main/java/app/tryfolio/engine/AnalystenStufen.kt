package app.tryfolio.engine

// New upgrades and downgrades of the last days per security (0.78), from the Yahoo ratings. Reaffirmations and neutral
// initiations do not count (Analystenbilanz.richtung).
object AnalystenStufen {
    const val TAGE = 7

    // aktion: up, down or init as at Yahoo; richtung +1 up, -1 down
    data class Eintrag(
        val symbol: String, val haus: String, val zeit: Long, val von: String, val nach: String,
        val aktion: String, val richtung: Int, val ziel: Double, val zielVorher: Double,
    )

    fun newEntries(symbol: String, urteile: List<Analystenbilanz.Urteil>, jetztMs: Long, tage: Int = TAGE): List<Eintrag> {
        val ab = jetztMs - tage * 86_400_000L
        return urteile.filter { it.zeit in ab..jetztMs }.mapNotNull { u ->
            val r = Analystenbilanz.directionOf(u) ?: return@mapNotNull null
            Eintrag(symbol, u.haus, u.zeit, u.von, u.nach, u.aktion.lowercase(), r, u.ziel, u.zielVorher)
        }
    }

    // Newest first; for equal time by symbol and house
    fun putInOrder(alle: List<Eintrag>): List<Eintrag> =
        alle.sortedWith(compareByDescending<Eintrag> { it.zeit }.thenBy { it.symbol }.thenBy { it.haus })

    fun highOf(alle: List<Eintrag>) = alle.count { it.richtung > 0 }
    fun downgradeCount(alle: List<Eintrag>) = alle.count { it.richtung < 0 }

    // Tool „Neue Analystenstufen“ (0.78): one group per company, time span and filtering selectable.

    // Selectable time spans in days. Yahoo delivers the whole history per security in the same fetch, so older ratings cost
    // no further fetch.
    val ZEITRAEUME = listOf(7, 30, 90, 365)
    const val ZEITRAUM_VORGABE = 30

    enum class Kreis { ALLE, DEPOT, WATCHLIST }

    // Maximum number of securities (and thus of fetches) per opening, of which at most EIGENE_MAX from portfolio and watchlist
    // and GEZIELT_MAX specifically searched ones.
    const val OBERGRENZE = 120
    const val EIGENE_MAX = 60
    const val GEZIELT_MAX = 20

    // After this many consecutive fetches without a response, loading ends (no retrying against a block).
    const val FEHLER_MAX = 5

    // Order of the fetches: specifically searched securities, then portfolio and watchlist, then the large securities; each only once.
    fun selectionOf(
        gezielt: List<String>, depot: List<String>, watchlist: List<String>, grosse: List<String>, obergrenze: Int = OBERGRENZE,
    ): List<String> =
        (gezielt.distinct().take(GEZIELT_MAX) + (depot + watchlist).distinct().take(EIGENE_MAX) + grosse).distinct().take(obergrenze.coerceAtLeast(0))

    // Ratings of a company in the time span, newest first. zielMittel: average of the most recent price targets per house in the
    // time span (0 = none), zielZahl: number of these houses.
    data class Gruppe(
        val symbol: String, val eintraege: List<Eintrag>, val hoch: Int, val runter: Int, val juengste: Long,
        val zielMittel: Double, val zielZahl: Int,
    )

    // Average of the most recent price targets per house and number of houses with a target.
    fun meanTarget(eintraege: List<Eintrag>): Pair<Double, Int> {
        val ziele = eintraege.filter { it.ziel > 0 }.groupBy { it.haus.trim() }.values.map { l -> l.maxByOrNull { it.zeit }!!.ziel }
        return if (ziele.isEmpty()) 0.0 to 0 else ziele.average() to ziele.size
    }

    fun groupFor(symbol: String, urteile: List<Analystenbilanz.Urteil>, jetztMs: Long, tage: Int): Gruppe {
        val e = putInOrder(newEntries(symbol, urteile, jetztMs, tage))
        val (mittel, zahl) = meanTarget(e)
        return Gruppe(symbol, e, highOf(e), downgradeCount(e), e.firstOrNull()?.zeit ?: 0L, mittel, zahl)
    }

    // Groups in the time span, the company with the most recent rating first. erlaubt restricts to portfolio or watchlist
    // (null = all). Companies without a rating in the time span are dropped; those from immer then come first without entries.
    fun bundle(
        urteile: Map<String, List<Analystenbilanz.Urteil>>, jetztMs: Long, tage: Int,
        erlaubt: Set<String>? = null, immer: List<String> = emptyList(),
        // The same stock on two trading venues (NVD.DE and NVIDIA) stays one row; known: symbols with names from the catalog take precedence
        gleich: (String, String) -> Boolean = { _, _ -> false }, bekannt: (String) -> Boolean = { true },
    ): List<Gruppe> {
        val alle = urteile.filterKeys { erlaubt == null || it in erlaubt }.map { (s, u) -> groupFor(s, u, jetztMs, tage) }
        val leer = immer.distinct().mapNotNull { s -> alle.firstOrNull { it.symbol == s && it.eintraege.isEmpty() } }
        val voll = alle.filter { it.eintraege.isNotEmpty() }.sortedWith(compareByDescending<Gruppe> { it.juengste }.thenBy { !bekannt(it.symbol) }.thenBy { it.symbol })
        val einzeln = ArrayList<Gruppe>()
        // Even without a known family: the same most recent rating, the same counts and the same average price target are the same data
        fun isSameGroup(a: Gruppe, b: Gruppe) = a.symbol != b.symbol && a.eintraege.size == b.eintraege.size &&
            (gleich(a.symbol, b.symbol) || (a.zielMittel > 0 && a.juengste == b.juengste && a.zielMittel == b.zielMittel && a.hoch == b.hoch && a.runter == b.runter))
        for (g in voll) if (einzeln.none { e -> isSameGroup(e, g) }) einzeln += g
        return leer + einzeln
    }

    // Upgrades and downgrades of all groups (head of the page).
    fun upDownCounts(gruppen: List<Gruppe>): Pair<Int, Int> = gruppen.sumOf { it.hoch } to gruppen.sumOf { it.runter }

    fun allowed(kreis: Kreis, depot: Collection<String>, watchlist: Collection<String>): Set<String>? = when (kreis) {
        Kreis.ALLE -> null
        Kreis.DEPOT -> depot.toSet()
        Kreis.WATCHLIST -> watchlist.toSet()
    }
}
