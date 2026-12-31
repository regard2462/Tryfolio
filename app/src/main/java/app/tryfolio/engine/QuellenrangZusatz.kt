package app.tryfolio.engine

// Extension point for optional additional sources in the ranking. Empty by default; tests can hook in
// own levels and sources here without changing Quellenrang.kt.
object QuellenrangZusatz {

    // art and klassen: where the level applies; hinter: source behind which it stands (null: before the own price file, otherwise at the end)
    data class Einhang(
        val art: Quellenrang.Datenart, val klassen: Set<Quellenrang.Klasse>, val stufe: Quellenrang.Stufe, val hinter: String? = null,
    )

    // For tests only: set additional levels and additional sources (null: none)
    @Volatile internal var testEinhaenge: List<Einhang>? = null
    @Volatile internal var testQuellen: List<Quellenrang.Quelle>? = null

    fun sourceHooks(): List<Einhang> = testEinhaenge ?: emptyList()

    // Description of the additional sources (name, access, hosts for the kill switch)
    fun sourcesOf(): List<Quellenrang.Quelle> = testQuellen ?: emptyList()
}
