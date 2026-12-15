package app.tryfolio.engine

import app.tryfolio.data.Settings

// Werte der Einstellungen, die in keinen Fehlerbericht gehoeren (Zugaenge, Tokens, Adressen, Kontakt, Namen), und der Name der App
// im Bericht. Der Test FehlerberichtTest vergleicht die Liste mit den Feldern von Settings und wird rot, wenn ein neues Feld fehlt.
object FehlerberichtFassung {
    const val APP_NAME = "Tryfolio"

    fun geheimeWerte(s: Settings): List<String> = listOf(
        s.ownerName, s.taxId, s.keyGuardian, s.keyFinnhub, s.keyAlphaVantage, s.keyDeepl, s.keyFec, s.keyUspto, s.keyDol,
        s.keyAgsi, s.keyDart, s.keyEntsoe, s.keyMetaculus, s.polyAdresse, s.secKontakt, s.keyRedditId, s.keyRedditSecret,
        s.keyCourtListener, s.keyFinraId, s.keyFinraSecret, s.keyEodhd, s.keyFmp, s.keyMassive, s.keyTiingo, s.keyTwelveData,
        s.bskyHandle, s.bskyAppPasswort, s.erklaererAdresse, s.keyErklaerer, s.flexToken, s.flexAbfrage,
    )

    // Namen dieser Felder, damit der Test sie mit den Feldern von Settings vergleichen kann
    val FELDER: List<String> = listOf(
        "ownerName", "taxId", "keyGuardian", "keyFinnhub", "keyAlphaVantage", "keyDeepl", "keyFec", "keyUspto", "keyDol",
        "keyAgsi", "keyDart", "keyEntsoe", "keyMetaculus", "polyAdresse", "secKontakt", "keyRedditId", "keyRedditSecret",
        "keyCourtListener", "keyFinraId", "keyFinraSecret", "keyEodhd", "keyFmp", "keyMassive", "keyTiingo", "keyTwelveData",
        "bskyHandle", "bskyAppPasswort", "erklaererAdresse", "keyErklaerer", "flexToken", "flexAbfrage",
    )
}
