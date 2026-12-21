package app.tryfolio.engine

import app.tryfolio.market.Daten

// [Grosses Ganzes 0.73] Sole access point for the maintained files of the influence directory (assets/welt).
// The files come through the shared access to maintained files (Daten): the newer of the built-in file and the
// verified state from the signed data bundle.
object WeltDaten {
    const val EINFLUSS = "welt/einfluss.json"
    const val ROHSTOFFE = "welt/rohstoffe.json"
    const val ANLAGEN = "welt/anlagen.json"

    // Text of the file; null if it is missing or unreadable
    fun text(name: String): String? = runCatching { Daten.text(name) }.getOrNull()
}
