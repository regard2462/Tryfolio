package java.util

import platform.Foundation.NSUUID

/** Ersatz fuer java.util.UUID: zufaellige Kennungen ueber NSUUID, Schreibweise klein wie im JDK. */
class UUID private constructor(private val text: String) : Comparable<UUID> {
    override fun toString(): String = text
    override fun equals(other: Any?): Boolean = other is UUID && other.text == text
    override fun hashCode(): Int = text.hashCode()
    override fun compareTo(other: UUID): Int = text.compareTo(other.text)

    companion object {
        fun randomUUID(): UUID = UUID(NSUUID().UUIDString.lowercase())
        fun fromString(name: String): UUID {
            require(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}").matches(name)) { "Invalid UUID string: $name" }
            return UUID(name.lowercase())
        }
    }
}
