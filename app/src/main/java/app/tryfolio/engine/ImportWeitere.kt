package app.tryfolio.engine

// Distributes the formats other than the ETF holdings to their sessions
object ImportWeitere {
    fun sessionOf(format: String, name: String, daten: ByteArray): ImportFormate.Sitzung? = when (format) {
        ImportFormate.ANLEIHEN -> ImportAnleihen.sessionOf(name, daten)
        ImportFormate.TRANSKRIPT -> ImportTranskript.sessionOf(name, daten)
        ImportFormate.FUNDAMENTAL -> ImportFundamental.sessionOf(name, daten)
        ImportFormate.OPTIONEN -> ImportOptionen.sessionOf(name, daten)
        ImportFormate.INTRADAY -> ImportIntraday.sessionOf(name, daten)
        else -> null
    }
}
