package app.tryfolio.i18n

import app.tryfolio.engine.WichtigThemen.Kat

// Texts of the tab „Wichtigste“ (labels of the categories, line with further headlines), German and English.
internal object WichtigTexte {

    fun categoryOf(deutsch: Boolean, k: Kat): String = if (deutsch) when (k) {
        Kat.POLITIK -> "Politik"
        Kat.KRIEG -> "Krieg"
        Kat.ZENTRALBANKEN -> "Notenbanken"
        Kat.KONJUNKTUR -> "Konjunktur"
        Kat.MAERKTE -> "Märkte"
        Kat.UNTERNEHMEN -> "Unternehmen"
        Kat.ROHSTOFFE -> "Rohstoffe"
        Kat.KRYPTO -> "Krypto"
    } else when (k) {
        Kat.POLITIK -> "Politics"
        Kat.KRIEG -> "War"
        Kat.ZENTRALBANKEN -> "Central banks"
        Kat.KONJUNKTUR -> "Economy"
        Kat.MAERKTE -> "Markets"
        Kat.UNTERNEHMEN -> "Companies"
        Kat.ROHSTOFFE -> "Commodities"
        Kat.KRYPTO -> "Crypto"
    }

    // Summary of the Durchbrueche subcategory: items and topics
    fun breakthroughsOf(deutsch: Boolean, meldungen: Int, themen: Int): String =
        if (deutsch) "$meldungen neu in " + (if (themen == 1) "1 Thema" else "$themen Themen")
        else "$meldungen new in " + (if (themen == 1) "1 topic" else "$themen topics")

    fun onTopicText(deutsch: Boolean): String = if (deutsch) "Zum Thema" else "Open topic"
}
