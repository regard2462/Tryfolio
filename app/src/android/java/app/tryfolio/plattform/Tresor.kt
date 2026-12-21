package app.tryfolio.plattform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.tryfolio.data.TresorLesen
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

// Secrets such as stored keys: AES-GCM with a key in the Android Keystore that does not leave the
// device. The files are in the app's private folder, which is not backed up (allowBackup=false).
// Counterpart for Windows and Linux: Tresor.kt in the desktop module.
//
// The key is deliberately not bound to unlocking the device (no setUnlockedDeviceRequired): price fetches
// with API keys run via WorkManager even with a locked screen. An already existing key keeps
// its properties; if reading fails there, lesen() reports an error and nothing is changed.
object Tresor {
    val verfuegbar: Boolean = true

    // Kind of protection, for the note in the app.
    const val schutz: String = "keystore"

    private const val ALIAS = "tryfolio_tresor"
    private val ordner: File get() = File(Plattform.kontext.filesDir, "tresor").apply { mkdirs() }

    // The key is loaded once per process.
    @Volatile
    private var schluesselCache: SecretKey? = null

    // Generates a new key only if there are no encrypted files yet. If the key is missing
    // despite existing files (e.g. after a system restore), an error is reported instead of replacing it.
    @Synchronized
    private fun schluessel(): SecretKey {
        schluesselCache?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val vorhanden = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (vorhanden != null) return vorhanden.also { schluesselCache = it }
        check(!ks.containsAlias(ALIAS)) { "keystore entry unusable" }
        check(ordner.listFiles { f -> f.name.endsWith(".bin") }.isNullOrEmpty()) { "keystore key missing, encrypted entries exist" }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return g.generateKey().also { schluesselCache = it }
    }

    private fun datei(name: String) = File(ordner, name.filter { it.isLetterOrDigit() || it == '_' || it == '-' } + ".bin")

    @Synchronized
    fun lesen(name: String): TresorLesen = runCatching {
        val f = datei(name)
        if (!f.exists()) return TresorLesen.Leer
        val b = SichereDatei(f).lesen()
        val g = TresorFormat.entschluesseln(schluessel(), name, b)
        // Old entry without AAD: rewrite with AAD immediately; if that fails, the old file stays readable
        if (g.ohneAad) runCatching { SichereDatei(f).schreiben(TresorFormat.verschluesseln(schluessel(), name, g.wert)) }
        TresorLesen.Wert(g.wert)
    }.getOrDefault(TresorLesen.Fehler)

    // null deletes the entry. Throws if it does not succeed.
    @Synchronized
    fun schreiben(name: String, wert: String?) {
        val f = datei(name)
        if (wert == null) {
            check(!f.exists() || f.delete()) { "delete failed" }
            return
        }
        SichereDatei(f).schreiben(TresorFormat.verschluesseln(schluessel(), name, wert))
    }
}
