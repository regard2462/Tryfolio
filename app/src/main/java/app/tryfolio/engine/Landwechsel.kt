package app.tryfolio.engine

// Change of country in the profile: if the main currency follows the previous country (euro for Germany), it moves with it to the
// currency of the new country, as during setup. A different currency chosen by the user stays.
object Landwechsel {
    fun currencyOf(altesLand: String, neuesLand: String, aktuelleWaehrung: String): String {
        val eigeneAlt = Regionen.countryOf(altesLand.ifBlank { Regionen.DE.code }).waehrung
        val eigeneNeu = Regionen.countryOf(neuesLand.ifBlank { Regionen.DE.code }).waehrung
        return if (aktuelleWaehrung == eigeneAlt && eigeneNeu in Regionen.WAEHRUNGEN) eigeneNeu else aktuelleWaehrung
    }
}
