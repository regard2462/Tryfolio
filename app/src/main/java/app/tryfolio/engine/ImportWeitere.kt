package app.tryfolio.engine

// Distributes the formats other than the ETF holdings to their sessions
object ImportWeitere {
    fun sitzung(format: String, name: String, daten: ByteArray): ImportFormate.Sitzung? = when (format) {
        ImportFormate.ANLEIHEN -> ImportAnleihen.sitzung(name, daten)
        ImportFormate.TRANSKRIPT -> ImportTranskript.sitzung(name, daten)
        ImportFormate.FUNDAMENTAL -> ImportFundamental.sitzung(name, daten)
        ImportFormate.OPTIONEN -> ImportOptionen.sitzung(name, daten)
        ImportFormate.INTRADAY -> ImportIntraday.sitzung(name, daten)
        else -> null
    }
}
