package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 10, Teil a (Wertpapierseite, erweiterter Chart, Rohstoffe, Copytrading, News). Ein Schlüssel
// je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Runde10aTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "pr.namenLaden" to "Abrufen ({0} MB)",
        "entl.stelle" to "1 Stelle",
        "tax.erstattung" to "Steuererstattung",
        "tax.erstattung.hint" to "Der Verlust wird mit Gewinnen dieses Jahres verrechnet, gezahlte Steuer kommt zurück.",
        "tax.rechenweg" to "Steuer = Gewinn mal Satz, der Gewinn nach Haltedauer gewichtet, vorher verrechnet mit Verlusten und Freibetrag.",
        "sg.aenderung" to "{0} zu den 12 Monaten davor",
        "sg.zuletzt" to "Zuletzt {0}: {1}",
        "ind.adx" to "ADX", "ind.plusDi" to "+DI", "ind.minusDi" to "−DI",
        "ind.aroonAuf" to "Auf", "ind.aroonAb" to "Ab",
        "ind.macd" to "MACD", "ind.signal" to "Signallinie",
        "ind.stochK" to "%K", "ind.stochD" to "%D",
        "ind.tenkan" to "Tenkan", "ind.kijun" to "Kijun", "ind.spanA" to "Senkou A", "ind.spanB" to "Senkou B",
        "zeichnen.zwei" to "Tippe zwei Punkte im Chart an",
        "zeichnen.zweiter" to "Tippe den zweiten Punkt an",
        "zeichnen.eins" to "Tippe eine Stelle im Chart an",
        "marke.hoch" to "Steigt", "marke.runter" to "Fällt", "marke.stern" to "Stern", "marke.flagge" to "Flagge", "marke.ring" to "Ring",
        "plz.veraltet" to "veraltet",
        "ch.eigene" to "Eigene Geschäfte",
        "ky.angst" to "Angst", "ky.gier" to "Gier",
        "ky.weniger" to "Nur {0} von {1} Kryptowerten steigen heute",
        "ky.weniger.woche" to "Nur {0} von {1} Kryptowerten steigen diese Woche",
        "sim.titel" to "Insider-Simulator: Regeln selbst wählen",
        "rh.erklaert" to "Behauptung: Der DAX folgt einem Zyklus von 16 Wochen und steigt vor allem in den Wochen 13 bis 15. Hier steht, was das gebracht hätte.",
        "news.aktuell" to "Aktualisiert um {0}",
        "news.leerFilter" to "Keine Schlagzeilen mit diesem Filter",
        "truth.beitrag" to "Beitrag von Donald Trump auf Truth Social",
        "news.durchLaedt" to "Durchbrüche werden geladen",
        "rb.staerker" to "Keine eigene Nachricht gefunden, bewegte sich deutlich stärker als der Markt ({0} {1})",
    )

    private val EN = mapOf(
        "pr.namenLaden" to "Fetch ({0} MB)",
        "entl.stelle" to "1 job",
        "tax.erstattung" to "Tax refund",
        "tax.erstattung.hint" to "The loss is offset against gains of this year, tax already paid comes back.",
        "tax.rechenweg" to "Tax = gain times rate, the gain weighted by holding period and first offset against losses and allowance.",
        "sg.aenderung" to "{0} vs the 12 months before",
        "sg.zuletzt" to "Last in {0}: {1}",
        "ind.adx" to "ADX", "ind.plusDi" to "+DI", "ind.minusDi" to "−DI",
        "ind.aroonAuf" to "Up", "ind.aroonAb" to "Down",
        "ind.macd" to "MACD", "ind.signal" to "Signal line",
        "ind.stochK" to "%K", "ind.stochD" to "%D",
        "ind.tenkan" to "Tenkan", "ind.kijun" to "Kijun", "ind.spanA" to "Senkou A", "ind.spanB" to "Senkou B",
        "zeichnen.zwei" to "Tap two points on the chart",
        "zeichnen.zweiter" to "Tap the second point",
        "zeichnen.eins" to "Tap a spot on the chart",
        "marke.hoch" to "Rising", "marke.runter" to "Falling", "marke.stern" to "Star", "marke.flagge" to "Flag", "marke.ring" to "Ring",
        "plz.veraltet" to "outdated",
        "ch.eigene" to "My trades",
        "ky.angst" to "Fear", "ky.gier" to "Greed",
        "ky.weniger" to "Only {0} of {1} cryptocurrencies are up today",
        "ky.weniger.woche" to "Only {0} of {1} cryptocurrencies are up this week",
        "sim.titel" to "Insider simulator: choose the rules",
        "rh.erklaert" to "Claim: The DAX follows a cycle of 16 weeks and rises mostly in weeks 13 to 15. This shows what that would have brought.",
        "news.aktuell" to "Updated at {0}",
        "news.leerFilter" to "No headlines match this filter",
        "truth.beitrag" to "Post by Donald Trump on Truth Social",
        "news.durchLaedt" to "Loading breakthroughs",
        "rb.staerker" to "No news of its own found, moved much more than the market ({0} {1})",
    )
}
