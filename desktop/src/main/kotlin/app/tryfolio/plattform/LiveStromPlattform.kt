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

// Anbindung des Live-Stroms (Finnhub) ueber OkHttp, wie auf Android (app/src/android); das Gegenstueck fuer
// iOS liefert keine Anbindung. Die Adresse enthaelt den Schluessel: nichts davon ausgeben oder merken.
object LiveStromPlattform {
    // Der Client der Netzteile (Netz.client) mit Teilen von Verbindungen und Sperre, ohne Lesegrenze und mit Ping
    private val client: OkHttpClient by lazy {
        Netz.client.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS)
            // Yahoo-Strom: gewoehnliche Browserkennung, sonst nichts Persoenliches
            .addInterceptor { chain ->
                val a = chain.request()
                chain.proceed(if (a.url.host == "streamer.finance.yahoo.com") a.newBuilder().header("User-Agent", app.tryfolio.market.Browserkennung.windows()).build() else a)
            }
            .build()
    }

    fun anbindung(): StromAnbindung? = Anbindung

    private object Anbindung : StromAnbindung {
        override fun oeffnen(adresse: String, hoerer: StromHoerer): StromVerbindung {
            val ws = client.newWebSocket(Request.Builder().url(adresse).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = hoerer.offen()
                override fun onMessage(webSocket: WebSocket, text: String) = hoerer.text(text)
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = hoerer.zu(null, null)
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = hoerer.zu(response?.code, t.message)
            })
            return object : StromVerbindung {
                override fun senden(text: String): Boolean = ws.send(text)
                override fun schliessen() { ws.close(1000, null) }
            }
        }
    }
}
