package app.tryfolio.engine

// Backgrounds of the text view of articles: standard (follows the app's theme), white, paper, grey and black. Colours as
// ARGB; the test recomputes the contrasts of text and background (at least 4.5 to 1, for the second text colour 4.5).
object LeseHintergrund {
    enum class Art(val kennung: String, val grund: Int, val text: Int, val text2: Int) {
        STANDARD("", 0, 0, 0),
        WEISS("weiss", 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF4A4D52.toInt()),
        PAPIER("papier", 0xFFF4ECD8.toInt(), 0xFF3B2F22.toInt(), 0xFF5E4F3A.toInt()),
        GRAU("grau", 0xFF3A3B3E.toInt(), 0xFFF0F0F0.toInt(), 0xFFC4C6CA.toInt()),
        SCHWARZ("schwarz", 0xFF000000.toInt(), 0xFFE8E8E8.toInt(), 0xFFB5B8BD.toInt()),
    }

    fun readFrom(kennung: String): Art = Art.values().firstOrNull { it.kennung == kennung } ?: Art.STANDARD

    // Whether the background is dark (for the frame of the selection)
    fun isDark(a: Art): Boolean = a != Art.STANDARD && Erscheinung.relativeLuminance(a.grund) < 0.18
}

// Link between the text view and the settings: AppState keeps wahl current and sets speichern.
object LeseHintergrundHaken {
    @Volatile var wahl: LeseHintergrund.Art = LeseHintergrund.Art.STANDARD
    @Volatile var speichern: (LeseHintergrund.Art) -> Unit = {}
}
