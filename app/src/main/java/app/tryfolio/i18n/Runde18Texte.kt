package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Runde 18: Erklaerungen der Kennzahlen von ETFs und Kryptowerten, die von den Aktien-Erklaerungen abweichen (3716, 3717).
// Ein Schluessel je Text, Platzhalter {0}, {1}.
object Runde18Texte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "ter" to "Die jährlichen Kosten des Fonds in Prozent des Fondsvermögens.\n\n• 0,2 % heißt: Von 10.000 angelegt gehen etwa 20 im Jahr ab.\n• Sie sind schon im Fondskurs verrechnet, du zahlst sie nicht extra.",
        "etfDividende" to "Die Ausschüttungen der letzten zwölf Monate im Verhältnis zum Kurs. 2 % heißt: Auf 100 im Fonds kamen etwa 2 als Ausschüttung.\n\nEin Strich heißt: Der Fonds schüttet nichts aus. Er legt die Erträge selbst wieder an (thesaurierend), das steckt im Kurs.",
        "kryptoWert" to "Was alle umlaufenden Einheiten zusammen wert sind: Kurs mal Zahl der Einheiten im Umlauf.",
        "kryptoUmsatz" to "Der Umsatz der letzten 24 Stunden in der Währung des Kurses.",
        "kryptoPlatz" to "Der Handelsplatz oder Anbieter, von dem der angezeigte Kurs stammt.",
        "aktienGattung" to "Nur eine Aktiengattung gezählt",
    )

    private val EN = mapOf(
        "ter" to "The fund's yearly costs as a percentage of its assets.\n\n• 0.2% means: about 20 a year are deducted from 10,000 invested.\n• They are already included in the fund price, you do not pay them separately.",
        "etfDividende" to "Distributions of the last twelve months relative to the price. 2% means: for every 100 in the fund you received about 2 as distributions.\n\nA dash means the fund pays nothing out. It reinvests the income itself (accumulating), which is reflected in the price.",
        "kryptoWert" to "What all circulating units are worth together: price times the number of units in circulation.",
        "kryptoUmsatz" to "Turnover of the last 24 hours in the currency of the price.",
        "kryptoPlatz" to "The trading venue or provider the displayed price comes from.",
        "aktienGattung" to "Only one share class counted",
    )
}
