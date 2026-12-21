package app.tryfolio.i18n

// Language note below a Wikipedia excerpt (0.88): if the German app shows an English excerpt because there is no German article,
// a grey line names the language. In the English app the note is left out.
internal object WikiSprache0812Texte {

    // Note text; null if none is needed (English app, German or unknown excerpt)
    fun hinweis(deutsch: Boolean, sprache: String?): String? = when {
        !deutsch -> null
        sprache.equals("en", ignoreCase = true) -> "Englische Wikipedia"
        else -> null
    }
}
