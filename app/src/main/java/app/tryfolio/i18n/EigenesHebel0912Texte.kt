package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 09.12.2026: eigenes Hebelprodukt per ISIN (Blatt auf der Derivateseite, Zeilen auf der Produktseite).
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object EigenesHebel0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Eigenes Produkt per ISIN",
        "zeile" to "Eigenes Produkt per ISIN",
        "zeile.sub" to "Stammdaten aus dem Basisinformationsblatt",
        "isin" to "ISIN",
        "art" to "Art",
        "art.KO_CALL" to "Knock-out Call",
        "art.KO_PUT" to "Knock-out Put",
        "art.SCHEIN_CALL" to "Optionsschein Call",
        "art.SCHEIN_PUT" to "Optionsschein Put",
        "art.FAKTOR_LONG" to "Faktor Long",
        "art.FAKTOR_SHORT" to "Faktor Short",
        "emittent" to "Emittent",
        "basiswert" to "Basiswert",
        "basispreis" to "Basispreis in {0}",
        "schwelle" to "Knock-out-Schwelle in {0}",
        "schwelle.hint" to "Leer bei Turbos, die Schwelle gleicht dem Basispreis",
        "bezug" to "Bezugsverhältnis",
        "bezug.hint" to "0,1 heißt: 10 Zertifikate für eine Einheit des Basiswerts",
        "faktor" to "Faktor",
        "laufzeit" to "Laufzeit",
        "endlos" to "Endlos",
        "verfall" to "Verfall (TT.MM.JJJJ)",
        "kaufkurs" to "Kaufkurs in Euro (optional)",
        "berechnet" to "berechnet, kein Emittentenkurs",
        "kurs" to "Berechneter Kurs",
        "abweichung" to "Abstand zum Kaufkurs",
        "ko.schon" to "Die Schwelle ist erreicht, das Produkt gilt als ausgeknockt.",
        "weiter" to "Produkt öffnen",
        "f.ISIN" to "Die ISIN ist ungültig (12 Zeichen mit Prüfziffer).",
        "f.BASISWERT" to "Der Basiswert fehlt.",
        "f.KURS" to "Der Kurs des Basiswerts fehlt noch.",
        "f.BASISPREIS" to "Der Basispreis fehlt.",
        "f.SCHWELLE" to "Die Schwelle passt nicht zur Richtung (Call: nicht unter dem Basispreis, Put: nicht darüber).",
        "f.BEZUG" to "Das Bezugsverhältnis fehlt.",
        "f.FAKTOR" to "Der Faktor liegt zwischen 1 und 100.",
        "f.LAUFZEIT" to "Der Verfall fehlt oder liegt in der Vergangenheit.",
        "f.KAUFKURS" to "Der Kaufkurs ist ungültig.",
        "emittent.zeile" to "Emittent",
        "kurs.zeile" to "Kurs",
        "isin.eigen" to "ISIN des Emittenten, aus dem Basisinformationsblatt eingegeben",
    )

    private val EN = mapOf(
        "titel" to "Own product by ISIN",
        "zeile" to "Own product by ISIN",
        "zeile.sub" to "Terms from the key information document",
        "isin" to "ISIN",
        "art" to "Type",
        "art.KO_CALL" to "Knock-out call",
        "art.KO_PUT" to "Knock-out put",
        "art.SCHEIN_CALL" to "Warrant call",
        "art.SCHEIN_PUT" to "Warrant put",
        "art.FAKTOR_LONG" to "Factor long",
        "art.FAKTOR_SHORT" to "Factor short",
        "emittent" to "Issuer",
        "basiswert" to "Underlying",
        "basispreis" to "Strike in {0}",
        "schwelle" to "Knock-out barrier in {0}",
        "schwelle.hint" to "Leave empty for turbos, the barrier equals the strike",
        "bezug" to "Multiplier",
        "bezug.hint" to "0.1 means 10 certificates per unit of the underlying",
        "faktor" to "Factor",
        "laufzeit" to "Term",
        "endlos" to "Open end",
        "verfall" to "Expiry (DD.MM.YYYY)",
        "kaufkurs" to "Purchase price in euro (optional)",
        "berechnet" to "calculated, not an issuer quote",
        "kurs" to "Calculated price",
        "abweichung" to "Gap to purchase price",
        "ko.schon" to "The barrier is reached, the product counts as knocked out.",
        "weiter" to "Open product",
        "f.ISIN" to "The ISIN is invalid (12 characters with check digit).",
        "f.BASISWERT" to "The underlying is missing.",
        "f.KURS" to "The price of the underlying is not available yet.",
        "f.BASISPREIS" to "The strike is missing.",
        "f.SCHWELLE" to "The barrier does not fit the direction (call: not below the strike, put: not above).",
        "f.BEZUG" to "The multiplier is missing.",
        "f.FAKTOR" to "The factor lies between 1 and 100.",
        "f.LAUFZEIT" to "The expiry is missing or in the past.",
        "f.KAUFKURS" to "The purchase price is invalid.",
        "emittent.zeile" to "Issuer",
        "kurs.zeile" to "Price",
        "isin.eigen" to "Issuer ISIN, entered from the key information document",
    )
}
