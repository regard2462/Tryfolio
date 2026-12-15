package app.tryfolio.plattform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.tryfolio.market.NetzRueckkehr

// Meldet dem Kursabruf, wenn das System wieder ein Netz mit Internet hat (nach Flugmodus, Funkloch, WLAN-Wechsel).
// Die Meldung allein loest nur etwas aus, wenn vorher ein Ausfall bekannt war (NetzRueckkehr): im Normalbetrieb entstehen keine Abrufe.
internal object NetzBeobachter {
    private var laeuft = false

    @Synchronized fun starten(kontext: Context) {
        if (laeuft) return
        val cm = kontext.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val ruf = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                // Ein anderes Netz kann schon da sein: nur wenn keines mehr aktiv ist, gilt der Ausfall
                if (cm.activeNetwork == null) NetzRueckkehr.verloren()
            }

            override fun onUnavailable() { NetzRueckkehr.verloren() }

            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) NetzRueckkehr.melden()
            }
        }
        laeuft = runCatching { cm.registerDefaultNetworkCallback(ruf) }.isSuccess
    }
}
