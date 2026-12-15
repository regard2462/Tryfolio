package app.tryfolio.engine

// [0.80] Schrift eines Namens. Namen aus Registern kommen in der Schrift des Landes (Hebraeisch, Kyrillisch, Chinesisch,
// Japanisch, Arabisch ...); die App zeigt Firmen und Personen lateinisch. Lateinisch sind die Buchstaben bis U+024F
// (Basis, Latin-1, Erweiterungen A und B), die Erweiterungen C bis E und die Vollbreiten-Buchstaben. Reine Rechnung ohne
// Plattformaufrufe.
object Schrift {
    fun lateinisch(c: Char): Boolean = c.code <= 0x024F || c.code in 0x1E00..0x1EFF || c.code in 0x2C60..0x2C7F ||
        c.code in 0xA720..0xA7FF || c.code in 0xFF21..0xFF3A || c.code in 0xFF41..0xFF5A

    // Kein Buchstabe ausserhalb der lateinischen Schrift (Ziffern und Satzzeichen zaehlen nicht)
    fun istLateinisch(s: String): Boolean = s.none { it.isLetter() && !lateinisch(it) }

    // Mindestens ein Buchstabe einer anderen Schrift
    fun hatFremdschrift(s: String): Boolean = !istLateinisch(s)
}
