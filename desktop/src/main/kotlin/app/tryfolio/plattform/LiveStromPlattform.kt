package app.tryfolio.plattform

import app.tryfolio.market.StromAnbindung
import app.tryfolio.market.StromHoerer
import app.tryfolio.market.StromVerbindung
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

// Connection of the live stream (Finnhub) via OkHttp, as on Android (app/src/android); the counterpart for
// iOS provides no connection. The address contains the key: do not output or remember any of it.
object LiveStromPlattform {
    // The client of the network parts (Netz.client) with sharing of connections and lock, without a read limit and with ping
    private val client: OkHttpClient by lazy {
        Netz.client.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS)
            // Yahoo stream: ordinary browser identifier, nothing else personal
            .addInterceptor { chain ->
                val a = chain.request()
                chain.proceed(if (a.url.host == "streamer.finance.yahoo.com") a.newBuilder().header("User-Agent", app.tryfolio.market.Browserkennung.windows()).build() else a)
            }
            .build()
    }

    fun streamConnector(): StromAnbindung? = Anbindung

    private object Anbindung : StromAnbindung {
        override fun openResource(adresse: String, hoerer: StromHoerer): StromVerbindung {
            val ws = client.newWebSocket(Request.Builder().url(adresse).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = hoerer.openOnes()
                override fun onMessage(webSocket: WebSocket, text: String) = hoerer.text(text)
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = hoerer.zu(null, null)
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = hoerer.zu(response?.code, t.message)
            })
            return object : StromVerbindung {
                override fun sendOut(text: String): Boolean = ws.send(text)
                override fun closeIt() { ws.close(1000, null) }
            }
        }
    }
}
