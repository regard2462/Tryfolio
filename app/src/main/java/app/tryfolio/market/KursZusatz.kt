package app.tryfolio.market

// Einhaengestelle fuer zusaetzliche Kursquellen: gibt zu einem Quellenschluessel aus engine/QuellenrangZusatz die
// Quelle fuer die Kette zurueck. Es sind keine eingehaengt.
object KursZusatz {
    fun quelle(schluessel: String, api: MarketApi): KursQuelle? = null
}
