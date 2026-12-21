package app.tryfolio.engine

// Display of the company logos without UI: in colour as delivered or black and white. The UI
// (ui/Logo.kt) turns the type into colour filters.
object LogoDarstellung {

    enum class Art {
        // Logo unchanged
        ORIGINAL,
        // Logo with its own surface (or not yet examined) as greyscale
        GRAUSTUFEN,
        // Free-standing mark in a single colour, the text colour of the theme
        EINFARBIG,
    }

    // eigeneFlaeche and frei are the results of the logo analysis; if both are false, the logo has not been examined yet.
    fun kindFor(farbig: Boolean, eigeneFlaeche: Boolean, frei: Boolean): Art = when {
        farbig -> Art.ORIGINAL
        frei && !eigeneFlaeche -> Art.EINFARBIG
        else -> Art.GRAUSTUFEN
    }

    // A light surface behind a dark free-standing mark in the dark theme exists only in colour;
    // in single colour the mark is in the text colour and needs no surface.
    fun needsBackingForDarkMark(art: Art, dunkel: Boolean): Boolean = art == Art.ORIGINAL && dunkel

    // Corner radius as a share of the edge length: 0.5 is a circle, 0.22 the rounded square.
    fun cornerFraction(rund: Boolean): Float = if (rund) 0.5f else 0.22f

    // Size of the mark as a share of the edge length when it stands free or sits on a subtle surface.
    // In the circle more margin remains so that nothing is cut off at the edge.
    fun glyphFraction(rund: Boolean, aufFlaeche: Boolean): Float = when {
        aufFlaeche -> if (rund) 0.6f else 0.68f
        else -> if (rund) 0.72f else 0.92f
    }

    // Mark on the surface with keep background (display as in 0.78), round as well as square.
    const val ZEICHEN_AUF_FLAECHE = 0.68f

    // Logos with their own surface fill the shape completely.
    const val FLAECHE_VERGROESSERUNG = 1.14f

    // Dividing lines stay invisible when off, the space stays the same.
    fun isOutlineVisible(an: Boolean): Boolean = an

    // Some logo entries belong to an old symbol that now carries a different security (FB was Facebook, today
    // a buffer fund). The logo only appears if the name matches the entry. Without an entry for the symbol or without a name it stays.
    private val ALTE_KUERZEL = mapOf("FB" to listOf("meta", "facebook"))

    fun isLogoMatch(symbol: String, name: String): Boolean {
        val stamm = ALTE_KUERZEL[symbol.uppercase()] ?: return true
        if (name.isBlank() || name == symbol) return true
        val n = name.lowercase()
        return stamm.any { it in n }
    }
}
