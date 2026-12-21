package app.tryfolio.plattform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.tryfolio.market.NetzRueckkehr

// Tells the price fetch when the system has a network with internet again (after airplane mode, dead spot, WLAN change).
// The notification alone only triggers something if an outage was known before (NetzRueckkehr): in normal operation no fetches arise.
internal object NetzBeobachter {
    private var laeuft = false

    @Synchronized fun startUp(kontext: Context) {
        if (laeuft) return
        val cm = kontext.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val ruf = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                // Another network may already be there: only when none is active any more does the outage apply
                if (cm.activeNetwork == null) NetzRueckkehr.markLost()
            }

            override fun onUnavailable() { NetzRueckkehr.markLost() }

            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) NetzRueckkehr.reportIt()
            }
        }
        laeuft = runCatching { cm.registerDefaultNetworkCallback(ruf) }.isSuccess
    }
}
