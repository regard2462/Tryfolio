package app.tryfolio.engine

// Erweiterungspunkt fuer optionale Zusatzquellen in der Rangfolge. Standardmaessig leer; Tests koennen hier
// eigene Stufen und Quellen einhaengen, ohne Quellenrang.kt zu aendern.
object QuellenrangZusatz {

    // art und klassen: wo die Stufe gilt; hinter: Quelle, hinter der sie steht (null: vor der eigenen Kursdatei, sonst ans Ende)
    data class Einhang(
        val art: Quellenrang.Datenart, val klassen: Set<Quellenrang.Klasse>, val stufe: Quellenrang.Stufe, val hinter: String? = null,
    )

    // Nur fuer Tests: Zusatzstufen und Zusatzquellen setzen (null: keine)
    @Volatile internal var testEinhaenge: List<Einhang>? = null
    @Volatile internal var testQuellen: List<Quellenrang.Quelle>? = null

    fun einhaenge(): List<Einhang> = testEinhaenge ?: emptyList()

    // Beschreibung der Zusatzquellen (Name, Zugang, Hosts fuer den Abschalter)
    fun quellen(): List<Quellenrang.Quelle> = testQuellen ?: emptyList()
}
