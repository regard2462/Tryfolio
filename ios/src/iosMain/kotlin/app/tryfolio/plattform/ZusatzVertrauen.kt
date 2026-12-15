package app.tryfolio.plattform

import okhttp3.OkHttpClient

// Auf iOS prueft das System die Zertifikate; im Code bleibt es beim Standard.
internal object ZusatzVertrauen {
    fun anwenden(b: OkHttpClient.Builder): OkHttpClient.Builder = b
}
