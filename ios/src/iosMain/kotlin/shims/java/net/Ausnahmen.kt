package java.net

/** Zeitueberschreitung beim Verbinden oder Lesen. */
open class SocketTimeoutException(message: String? = null) : java.io.InterruptedIOException(message)

/** Fehler der Verbindung (abgebrochen, zurueckgesetzt). */
open class SocketException(message: String? = null) : java.io.IOException(message)

/** Verbindung zum Server abgelehnt oder nicht moeglich. */
open class ConnectException(message: String? = null) : SocketException(message)

/** Name des Servers nicht aufloesbar, oder kein Netz. */
open class UnknownHostException(message: String? = null) : java.io.IOException(message)
