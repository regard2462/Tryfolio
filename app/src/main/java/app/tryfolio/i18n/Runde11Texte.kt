package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Runde 11 (abgeschaltete Quellen sichtbar, Einstiegskurse nach Splits). Ein Schluessel je Text, Platzhalter {0};
// der Test vergleicht beide Sprachen.
internal object Runde11Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Namen mit "und" verbinden: "A", "A und B", "A, B und C"
    fun liste(namen: List<String>, deutsch: Boolean): String = when (namen.size) {
        0 -> ""
        1 -> namen[0]
        else -> namen.dropLast(1).joinToString(", ") + (if (deutsch) " und " else " and ") + namen.last()
    }

    private val DE = mapOf(
        "aus.eine" to "{0} ist abgeschaltet.",
        "aus.mehr" to "{0} sind abgeschaltet.",
        "aus.link" to "Alle Datenquellen",
        "reihe.aus" to "{0} abgeschaltet",
        "nv.kopf" to "Kurs nicht vergleichbar, Aktiensplit",
        "nv.zeile" to "Kurs nicht vergleichbar, Aktiensplit",
        "nv.kopfOhne" to "Kurs nicht vergleichbar",
        "nv.zeileOhne" to "Kurs nicht vergleichbar",
        "nv.anzahl" to "{0} Werte",
        "nv.anzahlEins" to "1 Wert",
        "pd.fehler" to "Präsidialdokumente nicht geladen.",
        "kal.nasdaq" to "Die Termine kommen von Nasdaq. Ohne Freigabe fehlen sie.",
    )

    private val EN = mapOf(
        "aus.eine" to "{0} is switched off.",
        "aus.mehr" to "{0} are switched off.",
        "aus.link" to "All data sources",
        "reihe.aus" to "{0} switched off",
        "nv.kopf" to "Price not comparable, stock split",
        "nv.zeile" to "Price not comparable, stock split",
        "nv.kopfOhne" to "Price not comparable",
        "nv.zeileOhne" to "Price not comparable",
        "nv.anzahl" to "{0} stocks",
        "nv.anzahlEins" to "1 stock",
        "pd.fehler" to "Presidential documents not loaded.",
        "kal.nasdaq" to "These dates come from Nasdaq. Without your approval they are missing.",
    )
}
