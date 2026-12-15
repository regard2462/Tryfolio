package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu Tryfolio 0.86: Ziehung aus der eigenen Historie im Vermoegensaufbau und Real-Ansicht im Kennzahlen-Vergleich.
// Ein Schluessel je Text, Platzhalter {0}, {1}, {2}.
internal object Historie0112Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "mc.annahme" to "Annahme",
        "mc.historie" to "Eigene Historie",
        "mc.kurz" to "Eigene Historie braucht 24 Monate Verlauf, vorhanden sind {0}.",
        "mc.fehlt" to "Eigene Historie braucht Wertpapiere im Depot.",
        "mc.rendite" to "Rendite pro Jahr der Historie",
        "mc.schwankung" to "Schwankung pro Jahr der Historie",
        "mc.zeitraum" to "{0} Monate, {1} bis {2}",
        "mc.note" to "Jeder Simulationsmonat zieht zufällig einen echten Monat des heutigen Bestands, mit Zurücklegen. Die Monate sind aus den Kursen zurückgerechnet, mit Dividenden und jährlicher Umschichtung. Historisch und hypothetisch, die Zukunft kann abweichen.",
        "kv.nominal" to "nominal",
        "kv.real" to "real",
        "kv.rueckgang" to "Größter Rückgang gesamt",
        "kv.roll.med" to "Rendite 10 Jahre, Median pro Jahr",
        "kv.roll.min" to "Rendite 10 Jahre, schlechteste pro Jahr",
        "kv.erkl.rueckgang" to "Größter Verlust vom Hoch zum Tief seit Beginn der Kursdaten, mit Dividenden. Real nach Abzug der Inflation.",
        "kv.erkl.roll" to "Rendite pro Jahr über jedes 10-Jahres-Fenster der Kursdaten, mit Dividenden. Median ist die mittlere, schlechteste das schwächste Fenster. Real nach Abzug der Inflation.",
        "kv.real.hinweis" to "Real: Dollar-Werte mit US-Verbraucherpreisen, Euro-Werte mit Euro-Verbraucherpreisen. Andere Währungen bleiben leer.",
    )

    private val EN = mapOf(
        "mc.annahme" to "Assumption",
        "mc.historie" to "Own history",
        "mc.kurz" to "Own history needs 24 months of data, {0} available.",
        "mc.fehlt" to "Own history needs securities in the depot.",
        "mc.rendite" to "Return per year of the history",
        "mc.schwankung" to "Volatility per year of the history",
        "mc.zeitraum" to "{0} months, {1} to {2}",
        "mc.note" to "Each simulated month draws a real month of today's holdings at random, with replacement. The months are rebuilt from prices, with dividends and yearly rebalancing. Historical and hypothetical, the future can differ.",
        "kv.nominal" to "nominal",
        "kv.real" to "real",
        "kv.rueckgang" to "Largest drop overall",
        "kv.roll.med" to "10-year return, median per year",
        "kv.roll.min" to "10-year return, worst per year",
        "kv.erkl.rueckgang" to "Largest loss from peak to trough since the price data begins, with dividends. Real after inflation.",
        "kv.erkl.roll" to "Return per year over every 10-year window of the price data, with dividends. Median is the middle window, worst the weakest one. Real after inflation.",
        "kv.real.hinweis" to "Real: dollar values use US consumer prices, euro values use euro area consumer prices. Other currencies stay empty.",
    )
}
