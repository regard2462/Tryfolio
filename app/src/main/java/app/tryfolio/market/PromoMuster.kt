package app.tryfolio.market

// Zusaetzliche Muster gegen Werbung in Schlagzeilen (0.88), eigene Formulierungen nach Beobachtung der eigenen Feeds. Sie ergaenzen
// RAMSCH in Wichtig und gelten wie dieses: Die Schlagzeile ist nie wichtig und zaehlt zum Promo-Schalter, bleibt in „Alle“ sichtbar.
// Vier Gruppen: Verbraucherthemen (Rente, Kreditkarten), Renditeversprechen im Rueckblick, Listen und Kaufdruck. Leitmedien
// pruefen nur die Verbrauchergruppe, damit eine Agenturmeldung nicht wegen eines Reizworts verschwindet. Die Sport-, Pressemitteilungs-
// und Kurszielregeln in Wichtig bleiben davon unberuehrt.
object PromoMuster {
    enum class Gruppe { VERBRAUCHER, RENDITEVERSPRECHEN, LISTE, KAUFDRUCK }

    private val I = setOf(RegexOption.IGNORE_CASE)

    // Schlagzeilen fuer Privatkunden: Altersvorsorge, Sozialleistungen, Kreditkarten und Sparprodukte im Ratgeberton. Absichtlich eng:
    // Rentenmarkt, Rentenfonds, Medicare als Geschaeftsfeld eines Versicherers und Kreditkartenvergleiche in Vergleichsstreitigkeiten
    // treffen nicht.
    private val VERBRAUCHER = Regex(
        "(\\bsocial security (benefits?|checks?|payments?|cola|claiming|age)\\b|\\bwhen to (claim|take) social security|" +
            "\\bmedicare (open enrollment|part [a-d]\\b|premiums? for)|\\b401\\(k\\)|\\b401k\\b|\\broth (ira|conversion)|\\brequired minimum distributions?\\b|" +
            "\\bretire(ment)? (savings|income|age|plan)\\b|\\bhow much (you|americans) (need|should have)\\b|\\bcredit score\\b|" +
            "\\bcredit cards? (offer|bonus|rewards|perks)\\b|\\bbest (high-yield )?(savings accounts?|cds?|credit cards?)\\b|\\bstimulus check|\\btax refund\\b|" +
            "rentenbescheid|rentenanpassung|\\bso viel rente\\b|\\brente mit \\d|altersvorsorge|\\briester\\b|\\brürup\\b|mütterrente|grundrente|" +
            "\\bkreditkarten-?(vergleich|angebot|test)\\b|\\btagesgeld-?(vergleich|zinsen)\\b|\\bgirokonto-?vergleich\\b|\\bbürgergeld\\b|\\bsteuererstattung\\b)", I,
    )

    // „Was aus 1.000 Dollar geworden waere“: Rechenspiele mit erfundenen Anlagen.
    private val RENDITEVERSPRECHEN = Regex(
        "(\\bif you (had |would have |'d have |'d )?(invested|put|bought|owned)\\b|\\b(would|could) (have )?(be worth|turned?|grown?|become)\\b.{0,24}\\b(today|now|by \\d{4})|" +
            "\\b(wäre|wären)\\b.{0,40}\\bheute\\b.{0,12}\\bwert|\\bhätte(n)? (sie|man|du)\\b.{0,30}\\binvestiert|\\bturn \\\$?\\d[\\d,.]* into\\b)", I,
    )

    // Nummerierte Kauflisten und Hinweise auf Superinvestoren, deren Kaeufe man nachmachen soll.
    private val LISTE = Regex(
        "(^\\d{1,2} (\\w+[- ]){0,3}(stocks?|etfs?|funds?|aktien|fonds|shares)\\b|\\b(top|best|beste[rn]?) (\\d{1,2} )?(stocks|etfs|funds|aktien|fonds)\\b|" +
            "\\b(billionaire|milliardär)\\w*\\b.{0,40}\\b(buying|buys|bought|loading up|piling|kauft|kaufen|setzt auf)\\b|\\bwall street (legend|guru)\\b|" +
            "\\bmagnificent seven\\b.{0,30}\\b(alternatives?|instead)\\b)", I,
    )

    // Aufforderungen und Versprechen im Marktschreierton.
    private val KAUFDRUCK = Regex(
        "(\\bno-?brainer\\b|\\bonce-in-a-lifetime\\b|\\bset to (soar|explode|skyrocket)\\b|\\bcould (soar|skyrocket|explode|double|triple)\\b|\\bto the moon\\b|" +
            "\\bdon'?t miss\\b|\\blast chance\\b|\\bact now\\b|jetzt zuschlagen|verpassen sie nicht|\\bvervielfach\\w*|\\braketenstart\\b)", I,
    )

    // Herausgeber, bei denen nur die Verbrauchergruppe gilt (Namen und Rechner in Kleinbuchstaben, Teilzeichenfolge).
    private val LEITMEDIEN = listOf(
        "reuters", "bloomberg", "financial times", "ft.com", "wall street journal", "wsj.com", "associated press", "apnews", "handelsblatt",
        "nzz", "economist", "nytimes", "new york times", "faz.net", "frankfurter allgemeine", "tagesschau", "süddeutsche", "sueddeutsche",
        "bbc", "cnbc", "dpa", "agence france", "afp",
    )

    fun leitmedium(herausgeber: String): Boolean {
        val h = herausgeber.lowercase()
        return h.isNotBlank() && LEITMEDIEN.any { it in h }
    }

    // Gruppe, die auf die Schlagzeile passt, sonst null. herausgeber: Name oder Rechner der Quelle.
    fun treffer(titel: String, herausgeber: String = ""): Gruppe? {
        if (VERBRAUCHER.containsMatchIn(titel)) return Gruppe.VERBRAUCHER
        if (leitmedium(herausgeber)) return null
        if (RENDITEVERSPRECHEN.containsMatchIn(titel)) return Gruppe.RENDITEVERSPRECHEN
        if (LISTE.containsMatchIn(titel)) return Gruppe.LISTE
        if (KAUFDRUCK.containsMatchIn(titel)) return Gruppe.KAUFDRUCK
        return null
    }
}
