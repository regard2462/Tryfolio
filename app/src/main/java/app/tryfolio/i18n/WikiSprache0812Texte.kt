package app.tryfolio.i18n

// Sprachhinweis unter einem Wikipedia-Auszug (0.88): Steht in der deutschen App ein englischer Auszug, weil es keinen deutschen Artikel gibt,
// nennt eine graue Zeile die Sprache. In der englischen App bleibt der Hinweis weg.
internal object WikiSprache0812Texte {

    // Hinweistext; null, wenn keiner noetig ist (englische App, deutscher oder unbekannter Auszug)
    fun hinweis(deutsch: Boolean, sprache: String?): String? = when {
        !deutsch -> null
        sprache.equals("en", ignoreCase = true) -> "Englische Wikipedia"
        else -> null
    }
}
