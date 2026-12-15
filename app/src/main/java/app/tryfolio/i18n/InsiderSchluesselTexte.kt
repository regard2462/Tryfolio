package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Zugaenge fuer Insidermeldungen mit eigenem Schluessel. Ein Schluessel je Text.
object InsiderSchluesselTexte {

    fun text(deutsch: Boolean, key: String): String = (if (deutsch) DE else EN)[key].orEmpty()

    // In der Sprache der App.
    fun t(key: String): String = text(I18n.lang == Lang.DE, key)

    // Alle Schluessel einer Sprache (der Test vergleicht beide Sprachen)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "dart.name" to "OpenDART (Südkorea)",
        "dart.zweck" to "Insidermeldungen koreanischer Aktien: Veränderung der Stückzahl von Führungskräften und Hauptaktionären.",
        "dart.punkte" to "Kostenloser Schlüssel der Finanzaufsicht, 40 Zeichen\n" +
            "Kauf oder Verkauf nach dem Vorzeichen der Veränderung, ohne Preis\n" +
            "Ohne Schlüssel steht auf der Seite der Aktie ein Link",
    )

    private val EN = mapOf(
        "dart.name" to "OpenDART (South Korea)",
        "dart.zweck" to "Insider reports for Korean stocks: change in the share count of executives and major shareholders.",
        "dart.punkte" to "Free key from the financial regulator, 40 characters\n" +
            "Buy or sell by the sign of the change, without a price\n" +
            "Without a key the stock page shows a link",
    )
}
