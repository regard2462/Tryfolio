package app.tryfolio.plattform

import app.tryfolio.data.TresorLesen
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleWhenUnlockedThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecRandomDefault
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

// On iOS without encryption of the app lock (AES-256-GCM, PBKDF2); the app shows the note that the lock
// only works in the apps for Android and desktop. Untested AES-GCM shall not make any portfolios unreadable.
object Krypto {
    val verfuegbar: Boolean = false

    // Randomness from the system's random number generator.
    fun randomValue(n: Int): ByteArray = ByteArray(n).also { b ->
        if (n > 0) b.usePinned { check(SecRandomCopyBytes(kSecRandomDefault, n.toULong(), it.addressOf(0)) == 0) { "no random" } }
    }

    fun deriveFrom(geheimnis: String, salz: ByteArray, runden: Int): ByteArray = throw UnsupportedOperationException("app lock is not available on iOS yet")

    fun encrypt(schluessel: ByteArray, klar: ByteArray): ByteArray = throw UnsupportedOperationException("app lock is not available on iOS yet")

    fun decrypt(schluessel: ByteArray, daten: ByteArray): ByteArray? = null
}

// [Security 0.71] Secrets are in the iOS keychain: encrypted by the system, readable only with the
// device unlocked, not handed over to iCloud or other devices (ThisDeviceOnly) and not in backups
// of the folder. Same calls as the vault on Android and desktop. Every access is wrapped: a runtime error
// or a status code other than "not found" yields TresorLesen.Fehler, and the settings keep their plaintext.
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
object Tresor {
    val verfuegbar: Boolean = true

    const val schutz: String = "keychain"

    private const val DIENST = "app.tryfolio.tresor"

    // Dictionary for a keychain query; all objects created ourselves are released with closeIt().
    private class Frage(name: String) {
        val dict: CFMutableDictionaryRef? = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)

        init {
            setValueOf(kSecClass, kSecClassGenericPassword)
            text(kSecAttrService, DIENST)
            text(kSecAttrAccount, name)
        }

        // Constants from Security.framework and CoreFoundation belong to the system
        fun setValueOf(schluessel: CFTypeRef?, wert: CFTypeRef?) = CFDictionaryAddValue(dict, schluessel, wert)

        // The dictionary holds its own reference; ours is given up again immediately.
        private fun crisisOwnReturn(schluessel: CFTypeRef?, objekt: Any?) {
            val ref = CFBridgingRetain(objekt)
            try {
                CFDictionaryAddValue(dict, schluessel, ref)
            } finally {
                CFRelease(ref)
            }
        }

        fun text(schluessel: CFTypeRef?, wert: String) = crisisOwnReturn(schluessel, NSString.create(string = wert))

        fun daten(schluessel: CFTypeRef?, wert: NSData) = crisisOwnReturn(schluessel, wert)

        fun closeIt() = CFRelease(dict)
    }

    private inline fun <T> withKeychainQuery(name: String, aktion: (Frage) -> T): T {
        val frage = Frage(name)
        try {
            return aktion(frage)
        } finally {
            frage.closeIt()
        }
    }

    @Synchronized
    fun readFrom(name: String): TresorLesen = runCatching {
        withKeychainQuery(name) { frage ->
            frage.setValueOf(kSecReturnData, kCFBooleanTrue)
            frage.setValueOf(kSecMatchLimit, kSecMatchLimitOne)
            memScoped {
                val ergebnis = alloc<CFTypeRefVar>()
                ergebnis.value = null
                val status = SecItemCopyMatching(frage.dict, ergebnis.ptr)
                when (status) {
                    errSecSuccess -> {
                        // Copy rule: the result belongs to us and is handed over to Kotlin and released here
                        val daten = CFBridgingRelease(ergebnis.value) as? NSData
                        val text = daten?.let { NSString.create(data = it, encoding = NSUTF8StringEncoding)?.toString() }
                        if (text != null) TresorLesen.Wert(text) else TresorLesen.Fehler
                    }
                    errSecItemNotFound -> TresorLesen.Leer
                    else -> TresorLesen.Fehler
                }
            }
        }
    }.getOrDefault(TresorLesen.Fehler)

    // null deletes the entry. Throws if it does not succeed.
    @Synchronized
    fun writeOut(name: String, wert: String?) {
        if (wert == null) {
            val status = withKeychainQuery(name) { SecItemDelete(it.dict) }
            check(status == errSecSuccess || status == errSecItemNotFound) { "keychain delete failed ($status)" }
            return
        }
        val daten = checkNotNull(NSString.create(string = wert).dataUsingEncoding(NSUTF8StringEncoding)) { "utf8 failed" }
        val update = withKeychainQuery(name) { frage ->
            val werte = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
            val ref = CFBridgingRetain(daten)
            try {
                CFDictionaryAddValue(werte, kSecValueData, ref)
                SecItemUpdate(frage.dict, werte)
            } finally {
                CFRelease(ref)
                CFRelease(werte)
            }
        }
        if (update == errSecSuccess) return
        check(update == errSecItemNotFound) { "keychain update failed ($update)" }
        val status = withKeychainQuery(name) { frage ->
            frage.daten(kSecValueData, daten)
            frage.setValueOf(kSecAttrAccessible, kSecAttrAccessibleWhenUnlockedThisDeviceOnly)
            SecItemAdd(frage.dict, null)
        }
        check(status == errSecSuccess) { "keychain add failed ($status)" }
    }
}
