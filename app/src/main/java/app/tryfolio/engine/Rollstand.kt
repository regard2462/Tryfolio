package app.tryfolio.engine

// [0.78] Scroll position of a page or sheet that is rebuilt after a page opened from it. The content only grows
// gradually during the rebuild (sections load); without support the scroll area cuts the remembered position to the
// provisional height, and the page jumps. As long as the position is held, the content therefore gets a minimum height.
object Rollstand {
    // This long the minimum height supports the remembered position, after that the real height applies.
    const val STUETZE_MS = 1_200L

    // This long the position is set once more if the content only becomes long enough later.
    const val NACHHOLEN_MS = 8_000L

    // Height with which the content is laid out: the real one, but while held at least ziel plus viewport,
    // so that the position ziel remains reachable. sicht: height of the viewport, if it is still unknown (0), ersatz.
    fun heightOf(inhalt: Int, ziel: Int, sicht: Int, ersatz: Int, halten: Boolean): Int {
        if (!halten || ziel <= 0) return inhalt
        return maxOf(inhalt, ziel + (if (sicht > 0) sicht else ersatz))
    }

    // The real content carries the position: the support can go without anything moving.
    fun isContentTallEnough(inhalt: Int, ziel: Int, sicht: Int): Boolean = ziel <= 0 || (sicht > 0 && inhalt >= ziel + sicht)

    // The support ends as soon as the content carries or the person scrolls themselves.
    fun shouldPadEnd(inhalt: Int, ziel: Int, sicht: Int, rolltSelbst: Boolean): Boolean = rolltSelbst || isContentTallEnough(inhalt, ziel, sicht)

    // After the support: set the position once more if the content carries by now, the person has not scrolled and the
    // page is not already there.
    fun shouldRestoreScroll(inhalt: Int, ziel: Int, sicht: Int, stand: Int, gerollt: Boolean): Boolean =
        ziel > 0 && !gerollt && stand < ziel && isContentTallEnough(inhalt, ziel, sicht)

    // List with individual entries: the remembered entry is reachable as soon as the list has it (and one more).
    fun isEntryReachable(index: Int, anzahl: Int): Boolean = index >= 0 && anzahl > index + 1

    // Set a list's position once more: entry reachable, not scrolled by the user, and the list is elsewhere.
    fun shouldRestoreList(zielIndex: Int, zielVersatz: Int, index: Int, versatz: Int, anzahl: Int, gerollt: Boolean): Boolean =
        (zielIndex > 0 || zielVersatz > 0) && !gerollt && isEntryReachable(zielIndex, anzahl) && (index != zielIndex || versatz != zielVersatz)
}
