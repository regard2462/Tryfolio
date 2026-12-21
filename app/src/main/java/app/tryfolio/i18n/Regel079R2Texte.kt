package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the rule check 0.79, part 2 (derivatives, cards and sheets from Discover to holders). One key per text,
// placeholders {0}, {1} for values.
internal object Regel079R2Texte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // All keys of one language (the test compares both languages)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Option metrics of the derivatives page
        "opt.innerer" to "Was die Option beim sofortigen Ausüben wert wäre: Abstand zwischen Kurs und Basispreis, im Geld positiv, sonst null.",
        "opt.zeitwert" to "Der Teil des Preises über dem inneren Wert. Er schmilzt bis zur Fälligkeit auf null.",
        "opt.aufgeld" to "Aufpreis der Option gegenüber dem direkten Kauf des Basiswerts, in Prozent.",
        "opt.schwelle" to "Kurs des Basiswerts bei Fälligkeit, ab dem die Option den Kaufpreis wieder einspielt.",
        "opt.delta" to "So stark ändert sich der Optionspreis, wenn der Basiswert um 1 steigt. 0,5 heißt: halb so viel wie der Basiswert.",
        "opt.gamma" to "So stark ändert sich das Delta, wenn der Basiswert um 1 steigt.",
        "opt.vega" to "So viel ändert sich der Preis, wenn die erwartete Schwankung um 1 Prozentpunkt steigt.",
        "opt.theta" to "Wertverlust pro Tag allein durch die Zeit.",
        // Growth in the year and in the following year
        "rang.danach" to "danach",
        // 13F overview of a security
        "g13.neu" to "Neu",
        "g13.weg" to "Ausgestiegen",
        "g13.auf" to "Aufgestockt",
        "g13.ab" to "Abgebaut",
        // Change of sign of the profit, short in the change column
        "wechsel.aus" to "Aus Verlust",
        // Range from to
        "bis" to "bis",
        "wechsel.in" to "In Verlust",
    )

    private val EN = mapOf(
        "opt.innerer" to "What the option would be worth if exercised right now: gap between price and strike, positive in the money, otherwise zero.",
        "opt.zeitwert" to "The part of the price above the intrinsic value. It melts to zero by expiry.",
        "opt.aufgeld" to "Extra cost of the option compared with buying the underlying directly, in percent.",
        "opt.schwelle" to "Price of the underlying at expiry from which the option earns back its purchase price.",
        "opt.delta" to "How much the option price moves when the underlying rises by 1. 0.5 means half as much as the underlying.",
        "opt.gamma" to "How much the delta changes when the underlying rises by 1.",
        "opt.vega" to "How much the price changes when expected volatility rises by 1 percentage point.",
        "opt.theta" to "Value lost per day from the passing of time alone.",
        "rang.danach" to "then",
        "g13.neu" to "New",
        "g13.weg" to "Exited",
        "g13.auf" to "Increased",
        "g13.ab" to "Reduced",
        "wechsel.aus" to "From loss",
        "bis" to "to",
        "wechsel.in" to "Into loss",
    )
}

// Quick access in the current language
internal fun r2(key: String, vararg w: String): String = Regel079R2Texte.text(I18n.lang == Lang.DE, key, w.toList())
