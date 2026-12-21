package java.security

/** Key with bytes in the usual encoding (for public keys SubjectPublicKeyInfo). */
interface Key {
    val algorithm: String
    val format: String?
    val encoded: ByteArray
}

interface PublicKey : Key

open class InvalidKeyException(message: String? = null) : GeneralSecurityException(message)

open class InvalidAlgorithmParameterException(message: String? = null) : GeneralSecurityException(message)
