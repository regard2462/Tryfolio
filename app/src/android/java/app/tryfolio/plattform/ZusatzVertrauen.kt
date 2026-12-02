package app.tryfolio.plattform

import okhttp3.OkHttpClient

// Android ergaenzt fehlende Zwischenzertifikate einzelner Hosts ueber res/xml/network_security_config.xml; im Code bleibt es beim Standard.
internal object ZusatzVertrauen {
    fun anwenden(b: OkHttpClient.Builder): OkHttpClient.Builder = b
}
