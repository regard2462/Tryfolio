package java.io

/** Fetch aborted or without a response in the allowed time (superclass of java.net.SocketTimeoutException). */
open class InterruptedIOException(message: String? = null) : IOException(message)
