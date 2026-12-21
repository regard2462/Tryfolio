package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the last corrections from the user test (0.81, leftovers from rounds 3 and 4). One key per text, placeholders {0}, {1};
// the test compares both languages.
internal object Rest081Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Line below the price: where the price comes from when the market is closed
        "kurs.vor" to "vorbörslicher Kurs",
        "kurs.nach" to "nachbörslicher Kurs",
        // Knock-out list: the subscription ratio explains the jumping prices
        "ko.bezug" to "Bezug {0}",
        "ko.bezug.erkl" to "Bezug: Teil des Basiswerts je Stück. Er ändert sich mit dem Hebel und erklärt die Sprünge im Preis.",
        // Knock-out page: barrier and strike price
        "ko.info.schwelle" to "Berührt der Kurs die Schwelle, endet das Produkt sofort. Der Titel nennt diese Schwelle.",
        "ko.info.basis" to "Der Preis, ab dem das Produkt nichts mehr wert wäre. Er liegt knapp unter der Schwelle (Long) oder knapp darüber (Short).",
        // History of derivatives
        "d.berechnet" to "Verlauf berechnet aus dem Basiswert, nicht gehandelt",
        // Orders: type of the product
        "d.ko" to "Knock-out",
        "d.os" to "Optionsschein",
        "d.fz" to "Faktor-Zertifikat",
        "d.basis" to "Basiswert {0}",
        "zeit.boerse" to "Ortszeit der Börse",
        // Purchase and sale overview
        "fee.hint" to "Feste Pauschale je Order, hier {0} des Gegenwerts",
        "venue.hint" to "Die Order geht an den Handelsplatz mit dem besten Kurs",
        // Position: the fee is not included in the result
        "pos.gebuehr" to "Gebühr beim Kauf, nicht im Ergebnis",
        // Finances line: profit negative
        "fin.verlust" to "Weiter Verlust im Geschäftsjahr",
        // Efficient frontier
        "g.ohne" to "Ohne Kurse über den ganzen Zeitraum: {0}",
        // Rotation
        "rot.pp" to "Pkt. heißt Prozentpunkte: der Unterschied der Rendite pro Jahr.",
        "rot.alle" to "Mit {0} Werten bleibt jeder im Depot. Der Unterschied zum Halten kommt aus dem monatlichen Angleichen der Gewichte.",
        // Export
        "ex.kurz" to "Kurs, Bilanzwaage, Bewertung, Analysten, Insider",
        "ex.bericht" to "Kurzübersicht und alle Kapitel mit Daten",
        // Sentiment
        "st.vix" to "Die Zahl in der Kachel ist der VIX-Stand. Der Zeiger zeigt den Rang im letzten Jahr.",
        "st.wsb" to "Der Zeiger steht in der Mitte, solange ein Kursausschlag das Thema ist und die Richtung der Kommentare offen bleibt.",
        "st.leer" to "Keine Daten",
        "st.leer.mehr" to "Die Quelle hat nicht geantwortet oder ist unter Datenquellen abgeschaltet. Neuer Versuch nach spätestens 30 Minuten.",
        "st.aus" to "Quelle aus",
        "st.aus.mehr" to "{0} ist unter Datenquellen abgeschaltet. Nach dem Einschalten kommen die Daten beim nächsten Öffnen.",
        "st.index" to "Eigener Index aus Marktbreite, Schwankung, Finanzstress und Aktien gegen Staatsanleihen, solange CNN nicht antwortet.",
        // Who trades the security
        "wh.kauft1" to "1 Person kauft",
        "wh.kauft" to "{0} Personen kaufen",
        // Stock finder
        "af.haelt" to "Reihenfolge bleibt beim Laden stehen",
    )

    private val EN = mapOf(
        "kurs.vor" to "pre-market price",
        "kurs.nach" to "after-hours price",
        "ko.bezug" to "Ratio {0}",
        "ko.bezug.erkl" to "Ratio: part of the underlying per unit. It changes with the leverage and explains the jumps in price.",
        "ko.info.schwelle" to "If the price touches the barrier, the product ends at once. The title shows this barrier.",
        "ko.info.basis" to "The price at which the product would be worth nothing. It lies just below the barrier (long) or just above it (short).",
        "d.berechnet" to "History calculated from the underlying, not traded",
        "d.ko" to "Knock-out",
        "d.os" to "Warrant",
        "d.fz" to "Factor certificate",
        "d.basis" to "Underlying {0}",
        "zeit.boerse" to "exchange local time",
        "fee.hint" to "Flat fee per order, here {0} of the order value",
        "venue.hint" to "The order goes to the venue with the best price",
        "pos.gebuehr" to "Fee at purchase, not in the result",
        "fin.verlust" to "Still a loss in the fiscal year",
        "g.ohne" to "Without prices over the whole period: {0}",
        "rot.pp" to "pts means percentage points: the difference in return per year.",
        "rot.alle" to "With {0} securities every one stays in the portfolio. The difference from holding comes from monthly rebalancing to equal weights.",
        "ex.kurz" to "Price, balance sheet scale, valuation, analysts, insiders",
        "ex.bericht" to "Summary and all chapters with data",
        "st.vix" to "The number in the tile is the VIX level. The needle shows the rank over the last year.",
        "st.wsb" to "The needle sits in the middle while a price move is the topic and the direction of the comments stays open.",
        "st.leer" to "No data",
        "st.leer.mehr" to "The source did not answer or is switched off under data sources. Next try within 30 minutes at the latest.",
        "st.aus" to "Source off",
        "st.aus.mehr" to "{0} is switched off under data sources. Once switched on, the data appear the next time you open this page.",
        "st.index" to "Own index from market breadth, volatility, financial stress and stocks against government bonds while CNN does not answer.",
        "wh.kauft1" to "1 person buys",
        "wh.kauft" to "{0} people buy",
        "af.haelt" to "Order stays fixed while loading",
    )
}
