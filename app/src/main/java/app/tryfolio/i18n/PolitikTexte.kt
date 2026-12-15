package app.tryfolio.i18n

// Texte zu Politischem System und Behoerden im Laenderblatt, 0.80. Ein Schluessel je Text, Platzhalter {0}, {1} fuer Werte.
internal object PolitikTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // Alle Schluessel einer Sprache (der Test vergleicht beide Sprachen)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "system.titel" to "Politisches System",
        "behoerden.titel" to "Behörden",
        "staatsform" to "Staatsform",
        "oberhaupt" to "Staatsoberhaupt",
        "chef" to "Regierungschef",
        "oberhauptChef" to "Staatsoberhaupt und Regierungschef",
        "seit" to "seit {0}",
        "parlament" to "Parlament",
        "kammer.u" to "Unterhaus",
        "kammer.o" to "Oberhaus",
        "sitze" to "{0} Sitze",
        "sitzeEinheit" to "Sitze",
        "gericht" to "Oberstes Gericht",
        "wahl" to "Nächste Wahl",
        "regierung" to "Regierung",
        "sonstige" to "Sonstige",
        "weitere" to "{0} weitere",
        "gr.staatsspitze" to "Staatsspitze",
        "gr.gewalten" to "Gesetzgebung und Rechtsprechung",
        "gr.exekutive" to "Regierung und Verwaltung",
        "gr.markt" to "Aufsicht und Märkte",
        "gr.unabhaengig" to "Unabhängige Stellen",
        "art.zb" to "Zentralbank",
        "art.fm" to "Finanzministerium",
        "art.wm" to "Wirtschaftsministerium",
        "art.fa" to "Finanzaufsicht",
        "art.wa" to "Wertpapieraufsicht",
        "art.bo" to "Börse",
        "art.wb" to "Wettbewerbsbehörde",
        "art.st" to "Steuerbehörde",
        "art.sa" to "Statistikamt",
        "art.rh" to "Rechnungshof",
        "leitung" to "Leitung: {0}",
        "leitzins" to "Leitzins {0}",
        "unabhaengig" to "unabhängig von der Regierung",
        "abhaengig" to "nicht unabhängig",
        "zentralbankUnabhaengig" to "Zentralbank unabhängig",
        "zentralbankAbhaengig" to "Zentralbank nicht unabhängig",
        "zentralbank" to "Zentralbank {0}",
        "aufsicht" to "Aufsicht {0}",
        "rel.PARL_REP" to "Die Regierung ist dem Parlament verantwortlich.",
        "rel.VERF_MON" to "Die Regierung ist dem Parlament verantwortlich, der Monarch repräsentiert.",
        "rel.PRAES" to "Staatsoberhaupt und Regierung in einem Amt, nicht vom Parlament abhängig.",
        "rel.HALBPRAES" to "Präsident vom Volk gewählt, Regierung dem Parlament verantwortlich.",
        "rel.ABS_MON" to "Der Monarch hat die höchste Gewalt.",
        "rel.EINPARTEI" to "Eine Partei führt Staat und Regierung.",
        "rel.THEOKRATIE" to "Die religiöse Führung hat die höchste Gewalt.",
        "rel.MILITAER" to "Das Militär führt die Regierung.",
        "rel.DIREKTORIUM" to "Ein Kollegium führt Staat und Regierung.",
        "info.system" to "Aufbau des Staates: wer führt, wer Gesetze beschließt und wer urteilt.\n\n" +
            "• Staatsform, Kammern, Sitze, Gericht und Wahltermin: CIA World Factbook. Der Factbook wird nicht mehr fortgeschrieben, die Sitzverteilung nennt deshalb das Datum ihrer Wahl.\n" +
            "• Amtsinhaber: Wikidata, sonst Factbook, nach Möglichkeit mit der Landesdatei der App abgeglichen.\n" +
            "• Sitzverteilung: Sitze je Partei in der Kammer mit den Daten. Nicht genannte Sitze stehen unter Sonstige.\n\n" +
            "Quellen: CIA World Factbook (gemeinfrei), Wikidata (CC0 1.0). Stand {0}.",
        "info.behoerden" to "Stellen, die für Anleger zählen: Zentralbank, Aufsicht über Banken und Wertpapiere, Börsen, Steuerbehörde und Statistikamt.\n\n" +
            "• Die Zentralbank setzt den Leitzins. Ob sie unabhängig ist, steht nur da, wo es geprüft ist.\n" +
            "• Die Aufsicht überwacht Banken, Börsen und Anbieter von Wertpapieren.\n" +
            "• Börsen: aktive Handelsplätze der ISO-10383-Liste, die wichtigsten zuerst.\n" +
            "• Namen in Landessprache und Englisch, soweit die Liste sie nennt. Ein Tipp öffnet die Webseite.\n\n" +
            "Quellen: Mitgliederlisten von BIS, NGFS, IOSCO, ISO 10383, UN Statistics Division, IOTA und CIAT. Stand {0}.",
        "bed.BIS" to "nicht kommerziell, mit Quellenangabe",
        "bed.NGFS" to "öffentliche Liste",
        "bed.IOSCO" to "nicht kommerziell",
        "bed.ISO 10383" to "frei nutzbar",
        "bed.UN Statistics Division" to "nicht kommerziell",
        "bed.IOTA" to "öffentliche Liste",
        "bed.CIAT" to "öffentliche Liste",
        "quelle.liste" to "{0}, Mitgliederliste ({1})",
        "quelle" to "Wikidata (CC0), Stand {0}",
        "quelle.factbook" to "CIA World Factbook (gemeinfrei), Stand {0}",
        "wahlStand" to "Sitzverteilung der Wahl vom {0}",
    )

    private val EN = mapOf(
        "system.titel" to "Political system",
        "behoerden.titel" to "Authorities",
        "staatsform" to "Form of state",
        "oberhaupt" to "Head of state",
        "chef" to "Head of government",
        "oberhauptChef" to "Head of state and government",
        "seit" to "since {0}",
        "parlament" to "Parliament",
        "kammer.u" to "Lower house",
        "kammer.o" to "Upper house",
        "sitze" to "{0} seats",
        "sitzeEinheit" to "seats",
        "gericht" to "Supreme court",
        "wahl" to "Next election",
        "regierung" to "Government",
        "sonstige" to "Others",
        "weitere" to "{0} more",
        "gr.staatsspitze" to "Head of state and government",
        "gr.gewalten" to "Legislature and judiciary",
        "gr.exekutive" to "Government and administration",
        "gr.markt" to "Supervision and markets",
        "gr.unabhaengig" to "Independent bodies",
        "art.zb" to "Central bank",
        "art.fm" to "Ministry of finance",
        "art.wm" to "Ministry of economy",
        "art.fa" to "Financial supervisor",
        "art.wa" to "Securities regulator",
        "art.bo" to "Stock exchange",
        "art.wb" to "Competition authority",
        "art.st" to "Tax authority",
        "art.sa" to "Statistics office",
        "art.rh" to "Audit office",
        "leitung" to "Head: {0}",
        "leitzins" to "Policy rate {0}",
        "unabhaengig" to "independent of the government",
        "abhaengig" to "not independent",
        "zentralbankUnabhaengig" to "Central bank independent",
        "zentralbankAbhaengig" to "Central bank not independent",
        "zentralbank" to "Central bank {0}",
        "aufsicht" to "Supervisor {0}",
        "rel.PARL_REP" to "The government answers to parliament.",
        "rel.VERF_MON" to "The government answers to parliament, the monarch is ceremonial.",
        "rel.PRAES" to "Head of state and government in one office, not dependent on parliament.",
        "rel.HALBPRAES" to "President elected by the people, government answers to parliament.",
        "rel.ABS_MON" to "The monarch holds supreme power.",
        "rel.EINPARTEI" to "One party leads state and government.",
        "rel.THEOKRATIE" to "The religious leadership holds supreme power.",
        "rel.MILITAER" to "The military leads the government.",
        "rel.DIREKTORIUM" to "A collegial body leads state and government.",
        "info.system" to "Structure of the state: who leads, who passes laws and who rules on them.\n\n" +
            "• Form of state, chambers, seats, court and election date: CIA World Factbook. The Factbook is no longer updated, so the seat distribution names the date of its election.\n" +
            "• Office holders: Wikidata, otherwise Factbook, checked against the app's country file where possible.\n" +
            "• Seat distribution: seats per party in the chamber with data. Seats not named appear under Others.\n\n" +
            "Sources: CIA World Factbook (public domain), Wikidata (CC0 1.0). As of {0}.",
        "info.behoerden" to "Bodies that matter to investors: central bank, banking and securities supervision, stock exchanges, tax authority and statistics office.\n\n" +
            "• The central bank sets the policy rate. Whether it is independent shows only where it has been checked.\n" +
            "• The supervisor oversees banks, exchanges and issuers of securities.\n" +
            "• Exchanges: active venues of the ISO 10383 list, the most important first.\n" +
            "• Names in the local language and English where the list has them. A tap opens the website.\n\n" +
            "Sources: member lists of BIS, NGFS, IOSCO, ISO 10383, UN Statistics Division, IOTA and CIAT. As of {0}.",
        "bed.BIS" to "non-commercial, with attribution",
        "bed.NGFS" to "public list",
        "bed.IOSCO" to "non-commercial",
        "bed.ISO 10383" to "free to use",
        "bed.UN Statistics Division" to "non-commercial",
        "bed.IOTA" to "public list",
        "bed.CIAT" to "public list",
        "quelle.liste" to "{0}, member list ({1})",
        "quelle" to "Wikidata (CC0), as of {0}",
        "quelle.factbook" to "CIA World Factbook (public domain), as of {0}",
        "wahlStand" to "Seat distribution of the election of {0}",
    )
}
