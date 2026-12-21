package app.tryfolio.engine

import app.tryfolio.data.Settings

// values of the settings that do not belong in any error report (credentials, tokens, addresses, contact, names), and the app's name
// in the report. The test FehlerberichtTest compares the list with the fields of Settings and turns red when a new field is missing.
object FehlerberichtFassung {
    const val APP_NAME = "Tryfolio"

    fun geheimeWerte(s: Settings): List<String> = listOf(
        s.ownerName, s.taxId, s.keyGuardian, s.keyFinnhub, s.keyAlphaVantage, s.keyDeepl, s.keyFec, s.keyUspto, s.keyDol,
        s.keyAgsi, s.keyDart, s.keyEntsoe, s.keyMetaculus, s.polyAdresse, s.secKontakt, s.keyRedditId, s.keyRedditSecret,
        s.keyCourtListener, s.keyFinraId, s.keyFinraSecret, s.keyEodhd, s.keyFmp, s.keyMassive, s.keyTiingo, s.keyTwelveData,
        s.bskyHandle, s.bskyAppPasswort, s.erklaererAdresse, s.keyErklaerer, s.flexToken, s.flexAbfrage,
    )

    // names of these fields so that the test can compare them with the fields of Settings
    val FELDER: List<String> = listOf(
        "ownerName", "taxId", "keyGuardian", "keyFinnhub", "keyAlphaVantage", "keyDeepl", "keyFec", "keyUspto", "keyDol",
        "keyAgsi", "keyDart", "keyEntsoe", "keyMetaculus", "polyAdresse", "secKontakt", "keyRedditId", "keyRedditSecret",
        "keyCourtListener", "keyFinraId", "keyFinraSecret", "keyEodhd", "keyFmp", "keyMassive", "keyTiingo", "keyTwelveData",
        "bskyHandle", "bskyAppPasswort", "erklaererAdresse", "keyErklaerer", "flexToken", "flexAbfrage",
    )
}
