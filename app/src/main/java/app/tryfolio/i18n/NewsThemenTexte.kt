package app.tryfolio.i18n

import app.tryfolio.engine.NewsThemen.Thema

// Texte der Themen-Marken in den Nachrichten (0.81), Deutsch und Englisch. Ein Name je Thema: Marke an der Meldung,
// Filterblatt und Pille tragen denselben Namen (name ist nur ein anderer Zugang zu marke).
internal object NewsThemenTexte {

    fun marke(deutsch: Boolean, t: Thema): String = (if (deutsch) MARKE_DE else MARKE_EN).getValue(t)

    fun name(deutsch: Boolean, t: Thema): String = marke(deutsch, t)

    fun filter(deutsch: Boolean): String = if (deutsch) "Themen" else "Topics"

    fun alle(deutsch: Boolean): String = if (deutsch) "Alle Themen" else "All topics"

    // Themenbündel der Quellen: Name und die Quellen darin (Eigennamen, in beiden Sprachen gleich)
    fun buendel(deutsch: Boolean): String = if (deutsch) "Chips und KI" else "Chips and AI"

    const val buendelQuellen = "IEEE Spectrum, BBC, CNBC, The Guardian"

    private val MARKE_DE = mapOf(
        Thema.QUARTALSZAHLEN to "Quartalszahlen",
        Thema.UEBERNAHMEN to "Übernahmen",
        Thema.ZINSEN to "Zinsen",
        Thema.REGULIERUNG to "Regulierung",
        Thema.CHIPS_KI to "Chips und KI",
        Thema.FINANZIERUNG to "Finanzierung",
        Thema.ROHSTOFFE to "Rohstoffe",
        Thema.KRYPTO to "Krypto",
        Thema.KRIEG to "Krieg",
        Thema.BANKEN to "Banken",
        Thema.ANALYSEN to "Analysen",
    )

    private val MARKE_EN = mapOf(
        Thema.QUARTALSZAHLEN to "Earnings",
        Thema.UEBERNAHMEN to "Deals",
        Thema.ZINSEN to "Rates",
        Thema.REGULIERUNG to "Regulation",
        Thema.CHIPS_KI to "Chips and AI",
        Thema.FINANZIERUNG to "Funding",
        Thema.ROHSTOFFE to "Commodities",
        Thema.KRYPTO to "Crypto",
        Thema.KRIEG to "War",
        Thema.BANKEN to "Banks",
        Thema.ANALYSEN to "Analysis",
    )
}
