package app.tryfolio.engine

// Hintergruende der Textansicht von Artikeln: Standard (folgt dem Design der App), Weiss, Papier, Grau und Schwarz. Farben als
// ARGB; der Test rechnet die Kontraste von Schrift und Hintergrund nach (mindestens 4,5 zu 1, bei der zweiten Schrift 4,5).
object LeseHintergrund {
    enum class Art(val kennung: String, val grund: Int, val text: Int, val text2: Int) {
        STANDARD("", 0, 0, 0),
        WEISS("weiss", 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF4A4D52.toInt()),
        PAPIER("papier", 0xFFF4ECD8.toInt(), 0xFF3B2F22.toInt(), 0xFF5E4F3A.toInt()),
        GRAU("grau", 0xFF3A3B3E.toInt(), 0xFFF0F0F0.toInt(), 0xFFC4C6CA.toInt()),
        SCHWARZ("schwarz", 0xFF000000.toInt(), 0xFFE8E8E8.toInt(), 0xFFB5B8BD.toInt()),
    }

    fun lesen(kennung: String): Art = Art.values().firstOrNull { it.kennung == kennung } ?: Art.STANDARD

    // Ob der Hintergrund dunkel ist (fuer Rahmen der Auswahl)
    fun dunkel(a: Art): Boolean = a != Art.STANDARD && Erscheinung.leuchtdichte(a.grund) < 0.18
}

// Verbindung zwischen der Textansicht und den Einstellungen: AppState haelt wahl aktuell und setzt speichern.
object LeseHintergrundHaken {
    @Volatile var wahl: LeseHintergrund.Art = LeseHintergrund.Art.STANDARD
    @Volatile var speichern: (LeseHintergrund.Art) -> Unit = {}
}
