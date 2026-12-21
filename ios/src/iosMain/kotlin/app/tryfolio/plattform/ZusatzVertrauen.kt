package app.tryfolio.plattform

import okhttp3.OkHttpClient

// On iOS the system checks the certificates; in the code the default stays.
internal object ZusatzVertrauen {
    fun anwenden(b: OkHttpClient.Builder): OkHttpClient.Builder = b
}
