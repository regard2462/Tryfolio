package app.tryfolio.plattform

import okhttp3.OkHttpClient

// Android adds missing intermediate certificates of individual hosts via res/xml/network_security_config.xml; in the code it stays with the default.
internal object ZusatzVertrauen {
    fun anwenden(b: OkHttpClient.Builder): OkHttpClient.Builder = b
}
