package app.tryfolio.engine

// [0.86] Namen, die aus einer Kleinschreibung oder einem Web-Pfad zu Anfangsbuchstaben gemacht wurden, tragen "Iii" statt "III".
// Nur die Schreibweise mit grossem ersten und kleinen weiteren Buchstaben wird zu Grossbuchstaben ("Partners Iii Fund" wird
// "Partners III Fund"). Gilt fuer jeden Namen, der durch NamenText laeuft (Fonds, Firmen, Absender).
object RoemischeZiffern {
    private val WORT = Regex("(?<![\\p{L}\\d])(Ii|Iii|Iv|Vii|Viii)(?![\\p{L}\\d])")

    fun korrigieren(name: String): String = if (name.length < 2) name else WORT.replace(name) { it.value.uppercase() }
}
