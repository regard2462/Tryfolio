package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Seite Datenstand (Profil, Erweitert) und der Hinweise zur Aktualisierung der Bestaende. Ein Schluessel je Text, Platzhalter {0};
// der Test vergleicht beide Sprachen.
internal object DatenstandTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Datenstand",
        "unter" to "Alter und Herkunft der gepflegten Daten",
        "stand" to "Stand {0}",
        "info.kurz" to "Was Stand und Herkunft bedeuten",
        "info" to "Stand ist das Datum der neuesten Daten der Gruppe.\n\n• mitgeliefert: stammt aus dieser App-Version, neue Stände kommen mit einer neuen Version\n• selbst geholt: direkt bei der Quelle abgerufen, etwa bei der SEC\n\nJetzt prüfen aktualisiert Investoren und Insider.",
        "dq.unter" to "Quellen ein und aus",
        "g.investoren" to "Investoren",
        "g.insider" to "Insider",
        "g.politik" to "Politik",
        "g.laender" to "Länder",
        "g.katalog" to "Katalog und Themen",
        "g.indikatoren" to "Indikatoren",
        "g.wissen" to "Finanzwissen-Werte",
        "g.welt" to "Rohstoffe und Energie",
        "g.firmen" to "Firmen",
        "g.weitere" to "Weitere",
        "h.MITGELIEFERT" to "mitgeliefert",
        "h.AKTUALISIERT" to "aktualisiert",
        "h.SELBST" to "selbst geholt",
        "geprueft" to "geprüft {0}",
        "nie" to "noch nicht geprüft",
        "pruefen" to "Jetzt prüfen",
        "prueft" to "Prüfung läuft",
        "inv.deckung" to "{0} von {1} mit {2}",
        "yahoo.luecke" to "Yahoo ohne Wert, auch mit Ersatz: {0} (Zahl der Aktien)",
        "kontakt" to "SEC-Abruf aus, Kontaktadresse unter Zugänge eintragen",
        "kontakt.kurz" to "Aktualisierung bei der SEC: Kontaktadresse unter Zugänge",
        "ins.bis" to "Meldungen bis {0}",
        "ins.luecke" to "Lücke bis {0}",
    )

    private val EN = mapOf(
        "titel" to "Data status",
        "unter" to "Age and origin of the maintained data",
        "stand" to "As of {0}",
        "info.kurz" to "What status and origin mean",
        "info" to "As of is the date of the group's newest data.\n\n• built in: comes with this app version, new data arrives with a new version\n• fetched by the app: retrieved directly from the source, for example the SEC\n\nCheck now updates investors and insiders.",
        "dq.unter" to "Turn sources on and off",
        "g.investoren" to "Investors",
        "g.insider" to "Insiders",
        "g.politik" to "Politics",
        "g.laender" to "Countries",
        "g.katalog" to "Catalog and themes",
        "g.indikatoren" to "Indicators",
        "g.wissen" to "Finance knowledge values",
        "g.welt" to "Commodities and energy",
        "g.firmen" to "Companies",
        "g.weitere" to "Other",
        "h.MITGELIEFERT" to "built in",
        "h.AKTUALISIERT" to "updated",
        "h.SELBST" to "fetched by the app",
        "geprueft" to "checked {0}",
        "nie" to "not checked yet",
        "pruefen" to "Check now",
        "prueft" to "Checking",
        "inv.deckung" to "{0} of {1} at {2}",
        "yahoo.luecke" to "Yahoo with no value, even with fallback: {0} (number of stocks)",
        "kontakt" to "SEC fetch off, enter a contact address under Access keys",
        "kontakt.kurz" to "Updating from the SEC: contact address under Access keys",
        "ins.bis" to "Filings up to {0}",
        "ins.luecke" to "Gap until {0}",
    )
}
