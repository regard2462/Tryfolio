package app.tryfolio.plattform

import app.tryfolio.market.StromAnbindung

// No live stream on iOS (the OkHttp shims know no WebSockets): prices continue to come via the HTTP queries.
object LiveStromPlattform {
    fun streamConnector(): StromAnbindung? = null
}
