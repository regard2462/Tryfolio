package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 09.12.2026 (0.88): Risikofaktoren im Vergleich zum Vorjahr (Blatt mit den SEC-Meldungen). Ein Schluessel je Text,
// Platzhalter {0}, {1}; der Test vergleicht die Schluessel beider Sprachen.
internal object Risiko0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "rv.zeile" to "Risikofaktoren im Vergleich zum Vorjahr",
        "rv.unter" to "10-K, Item 1A: neue und gestrichene Risiken",
        "rv.zahl" to "{0} neu, {1} gestrichen",
        "rv.keine" to "Keine neuen oder gestrichenen Risiken",
        "rv.neu" to "Neu im aktuellen Bericht ({0})",
        "rv.gestrichen" to "Nicht mehr im aktuellen Bericht ({0})",
        "rv.gleich" to "{0} Risiken stehen in beiden Berichten, auch umformulierte",
        "rv.stand" to "Verglichen: 10-K vom {0} und vom {1}",
        "rv.mehr" to "Mehr",
        "rv.quelle" to "Quelle: SEC EDGAR, 10-K, Item 1A Risk Factors. Verglichen werden die Überschriftsätze der Risiken im englischen Wortlaut der Firma, zugeordnet nach ähnlichen Wörtern.",
        "rv.nichtVergleichbar" to "Kein Vergleich möglich. Die Gliederung der beiden Berichte ist zu verschieden",
        "rv.keinVorjahr" to "Kein 10-K des Vorjahres bei der SEC gefunden",
        "rv.kein10k" to "Die Firma reicht keinen 10-K ein",
        "rv.fehler" to "Keine Antwort der SEC",
        "rv.ohneKontakt" to "Kontaktadresse unter Zugänge eintragen, dann läuft der Vergleich",
    )

    private val EN = mapOf(
        "rv.zeile" to "Risk factors compared with last year",
        "rv.unter" to "10-K, Item 1A: new and removed risks",
        "rv.zahl" to "{0} new, {1} removed",
        "rv.keine" to "No new or removed risks",
        "rv.neu" to "New in the latest report ({0})",
        "rv.gestrichen" to "No longer in the latest report ({0})",
        "rv.gleich" to "{0} risks appear in both reports, reworded ones included",
        "rv.stand" to "Compared: 10-K filed {0} and {1}",
        "rv.mehr" to "More",
        "rv.quelle" to "Source: SEC EDGAR, 10-K, Item 1A Risk Factors. The headline sentences of the risks are compared in the company's own words, matched by similar words.",
        "rv.nichtVergleichbar" to "No comparison possible. The structure of the two reports is too different",
        "rv.keinVorjahr" to "No 10-K from the previous year found at the SEC",
        "rv.kein10k" to "The company does not file a 10-K",
        "rv.fehler" to "No answer from the SEC",
        "rv.ohneKontakt" to "Enter a contact address under Access keys and the comparison runs",
    )
}
