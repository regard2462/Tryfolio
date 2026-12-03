package app.tryfolio.engine

// Landwechsel im Profil: Folgt die Hauptwaehrung dem bisherigen Land (Euro bei Deutschland), geht sie mit auf die
// Waehrung des neuen Landes, wie bei der Einrichtung. Eine selbst gewaehlte andere Waehrung bleibt.
object Landwechsel {
    fun waehrung(altesLand: String, neuesLand: String, aktuelleWaehrung: String): String {
        val eigeneAlt = Regionen.land(altesLand.ifBlank { Regionen.DE.code }).waehrung
        val eigeneNeu = Regionen.land(neuesLand.ifBlank { Regionen.DE.code }).waehrung
        return if (aktuelleWaehrung == eigeneAlt && eigeneNeu in Regionen.WAEHRUNGEN) eigeneNeu else aktuelleWaehrung
    }
}
