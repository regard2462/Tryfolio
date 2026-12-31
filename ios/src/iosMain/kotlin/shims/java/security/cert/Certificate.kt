package java.security.cert

/** Certificate with public key; on iOS the shared code gets to see no certificates. */
abstract class Certificate(val type: String) {
    abstract val publicKey: java.security.PublicKey
    abstract val encoded: ByteArray
}

open class CertificateException(message: String? = null) : java.security.GeneralSecurityException(message)
