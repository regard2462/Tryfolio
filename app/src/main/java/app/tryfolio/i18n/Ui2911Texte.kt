package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Oberflächen-Nacharbeit vom 29.11.2026 (UI-16 bis UI-36). Ein Schlüssel je Text, Platzhalter {0}, {1}.
internal object Ui2911Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "af.sortWartet" to "Sortierung wartet auf Kennzahlen, bis dahin nach Punktzahl",
        "fbr.sortierung" to "Branchen nach dem Schnitt ihrer drei besten Werte, Werte nach Punktzahl",
        "af.grahamHinweis" to "Die Auswahl folgt Grahams Regeln für Preis, Substanz und Bilanz. Die Punktzahl der App bewertet breiter und kann den Wert trotzdem als hoch bewertet einstufen.",
        "wk.reaktionAm" to "Reaktion am {0}",
        "g.laufend" to "Laufendes Jahr",
        "land.skala" to "100 = sicher",
        "leg.strich" to "Gestrichelt: angekündigt",
        "leg.farbe" to "Farbe der Linie: Art der Verbindung, wie bei den Filtern darüber",
        "leg.stufe" to "Buchstabe an einer Verbindung: Stufe der Quelle ({0})",
        "leg.tochter" to "Tochter-Linien tragen keine Beschriftung. Art und Stufe zeigt das Antippen.",
        "leg.A" to "A Primärdokument",
        "leg.B" to "B Presse oder Auswertung",
        "leg.C" to "C automatisch gelesen",
    )

    private val EN = mapOf(
        "af.sortWartet" to "Sorting waits for key figures, by score until then",
        "fbr.sortierung" to "Industries by the average of their three best stocks, stocks by score",
        "af.grahamHinweis" to "The selection follows Graham's rules on price, assets and balance sheet. The app's score looks at more and can still rate the stock as highly valued.",
        "wk.reaktionAm" to "Reaction on {0}",
        "g.laufend" to "Current year",
        "land.skala" to "100 = safe",
        "leg.strich" to "Dashed: announced",
        "leg.farbe" to "Line color: type of connection, as with the filters above",
        "leg.stufe" to "Letter on a connection: quality of the source ({0})",
        "leg.tochter" to "Subsidiary lines carry no label. Tap one to see type and grade.",
        "leg.A" to "A primary document",
        "leg.B" to "B press or analysis",
        "leg.C" to "C read automatically",
    )
}
