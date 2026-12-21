package java.net

/** Timeout when connecting or reading. */
open class SocketTimeoutException(message: String? = null) : java.io.InterruptedIOException(message)

/** Connection error (aborted, reset). */
open class SocketException(message: String? = null) : java.io.IOException(message)

/** Connection to the server refused or not possible. */
open class ConnectException(message: String? = null) : SocketException(message)

/** Server name cannot be resolved, or no network. */
open class UnknownHostException(message: String? = null) : java.io.IOException(message)
