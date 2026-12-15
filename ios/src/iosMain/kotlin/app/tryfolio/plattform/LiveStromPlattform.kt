package app.tryfolio.plattform

import app.tryfolio.market.StromAnbindung

// Kein Live-Strom auf iOS (die OkHttp-Shims kennen keine WebSockets): die Kurse kommen weiter ueber die HTTP-Abfragen.
object LiveStromPlattform {
    fun anbindung(): StromAnbindung? = null
}
