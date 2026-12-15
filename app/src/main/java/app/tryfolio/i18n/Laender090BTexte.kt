package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte des Laenderblatts aus der Logikrunde 0.90 (Teil B). Keine Gedankenstriche, keine Semikolons, zweisprachig DE/EN.
internal object Laender090BTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "feiertage.fest" to "Nur Feiertage mit festem Datum. Bewegliche Feiertage, die vom Mond- oder Landeskalender abhängen, fehlen.",
        "feiertage.amtlich.IN" to "Ab 2027 die amtliche Liste der Zentralregierung (Personalministerium, 16.07.2026), davor nur Feiertage mit festem Datum. Mondabhängige Feste können sich um einen Tag verschieben.",
        "waehrung.jahr.tabelle" to "Veränderung des Werts der Landeswährung gegenüber {0}, Jahresschnitt {1} gegen den des Vorjahres. Quelle ist die Weltbank, dieselbe Zahl steht in der Tabelle unter Währung und Kaufkraft. Neuere Jahresschnitte liegen nicht vor.\n\nPositiv heißt: Die Währung hat zugelegt.",
        "feiertage.amtlich.MM" to "Ab 2027 die amtliche Liste der Regierung (Staatsanzeiger), davor nur Feiertage mit festem Datum. Opferfest und Diwali sind dort noch ohne Datum.",
    )

    private val EN = mapOf(
        "feiertage.fest" to "Only holidays with a fixed date. Movable holidays that depend on the lunar or national calendar are missing.",
        "feiertage.amtlich.IN" to "From 2027 the official list of the central government (Ministry of Personnel, 16 July 2026), before that only holidays with a fixed date. Moon-dependent festivals can shift by one day.",
        "waehrung.jahr.tabelle" to "Change in the value of the national currency against {0}, annual average {1} against the year before. The source is the World Bank, and the same figure appears in the table under Currency and purchasing power. Newer annual averages are not available.\n\nPositive means the currency has gained.",
        "feiertage.amtlich.MM" to "From 2027 the official list of the government (State Gazette), before that only holidays with a fixed date. Eid al-Adha and Deepavali have no date there yet.",
    )
}
