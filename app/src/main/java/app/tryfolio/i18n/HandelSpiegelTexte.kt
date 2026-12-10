package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Hinweis im Handelsabschnitt des Laenderblatts, wenn die Zahlen aus den Importen der Partnerlaender stammen.
internal object HandelSpiegelTexte {

    private const val DE = "Gespiegelt aus Partnerdaten. Das Land meldet selbst nichts. Die Abnehmer zeigen den Anteil an den Importen aller meldenden Länder aus diesem Land. Die Güter stammen aus den Importen der acht größten Abnehmer."
    private const val EN = "Mirrored from partner data. The country reports nothing itself. Buyers show the share of the imports of all reporting countries from this country. Goods come from the imports of the eight largest buyers."

    fun text(deutsch: Boolean): String = if (deutsch) DE else EN

    fun hinweis(): String = text(I18n.lang == Lang.DE)
}
