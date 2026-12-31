package app.tryfolio.market

// Additional patterns against advertising in headlines (0.88), own wordings from observing own feeds. They supplement
// RAMSCH in Wichtig and apply like it: the headline is never important and counts toward the promo switch, stays visible in „Alle“.
// Four groups: consumer topics (pension, credit cards), return promises in hindsight, lists and buying pressure. Leading media
// check only the consumer group, so that an agency report does not disappear because of a trigger word. The sports, press release
// and price target rules in Wichtig remain unaffected by this.
object PromoMuster {
    enum class Gruppe { VERBRAUCHER, RENDITEVERSPRECHEN, LISTE, KAUFDRUCK }

    private val I = setOf(RegexOption.IGNORE_CASE)

    // Headlines for retail customers: retirement provision, social benefits, credit cards and savings products in advice tone. Deliberately narrow:
    // bond market, pension funds, Medicare as an insurer's line of business and credit card settlements in antitrust disputes
    // do not match.
    private val VERBRAUCHER = Regex(
        "(\\bsocial security (benefits?|checks?|payments?|cola|claiming|age)\\b|\\bwhen to (claim|take) social security|" +
            "\\bmedicare (open enrollment|part [a-d]\\b|premiums? for)|\\b401\\(k\\)|\\b401k\\b|\\broth (ira|conversion)|\\brequired minimum distributions?\\b|" +
            "\\bretire(ment)? (savings|income|age|plan)\\b|\\bhow much (you|americans) (need|should have)\\b|\\bcredit score\\b|" +
            "\\bcredit cards? (offer|bonus|rewards|perks)\\b|\\bbest (high-yield )?(savings accounts?|cds?|credit cards?)\\b|\\bstimulus check|\\btax refund\\b|" +
            "rentenbescheid|rentenanpassung|\\bso viel rente\\b|\\brente mit \\d|altersvorsorge|\\briester\\b|\\brürup\\b|mütterrente|grundrente|" +
            "\\bkreditkarten-?(vergleich|angebot|test)\\b|\\btagesgeld-?(vergleich|zinsen)\\b|\\bgirokonto-?vergleich\\b|\\bbürgergeld\\b|\\bsteuererstattung\\b)", I,
    )

    // „Was aus 1.000 Dollar geworden waere“ (what 1,000 dollars would have become): number games with invented investments.
    private val RENDITEVERSPRECHEN = Regex(
        "(\\bif you (had |would have |'d have |'d )?(invested|put|bought|owned)\\b|\\b(would|could) (have )?(be worth|turned?|grown?|become)\\b.{0,24}\\b(today|now|by \\d{4})|" +
            "\\b(wäre|wären)\\b.{0,40}\\bheute\\b.{0,12}\\bwert|\\bhätte(n)? (sie|man|du)\\b.{0,30}\\binvestiert|\\bturn \\\$?\\d[\\d,.]* into\\b)", I,
    )

    // Numbered buy lists and pointers to super investors whose purchases one should copy.
    private val LISTE = Regex(
        "(^\\d{1,2} (\\w+[- ]){0,3}(stocks?|etfs?|funds?|aktien|fonds|shares)\\b|\\b(top|best|beste[rn]?) (\\d{1,2} )?(stocks|etfs|funds|aktien|fonds)\\b|" +
            "\\b(billionaire|milliardär)\\w*\\b.{0,40}\\b(buying|buys|bought|loading up|piling|kauft|kaufen|setzt auf)\\b|\\bwall street (legend|guru)\\b|" +
            "\\bmagnificent seven\\b.{0,30}\\b(alternatives?|instead)\\b)", I,
    )

    // Calls to action and promises in a market-crier tone.
    private val KAUFDRUCK = Regex(
        "(\\bno-?brainer\\b|\\bonce-in-a-lifetime\\b|\\bset to (soar|explode|skyrocket)\\b|\\bcould (soar|skyrocket|explode|double|triple)\\b|\\bto the moon\\b|" +
            "\\bdon'?t miss\\b|\\blast chance\\b|\\bact now\\b|jetzt zuschlagen|verpassen sie nicht|\\bvervielfach\\w*|\\braketenstart\\b)", I,
    )

    // Publishers for which only the consumer group applies (names and hosts in lowercase, substring).
    private val LEITMEDIEN = listOf(
        "reuters", "bloomberg", "financial times", "ft.com", "wall street journal", "wsj.com", "associated press", "apnews", "handelsblatt",
        "nzz", "economist", "nytimes", "new york times", "faz.net", "frankfurter allgemeine", "tagesschau", "süddeutsche", "sueddeutsche",
        "bbc", "cnbc", "dpa", "agence france", "afp",
    )

    fun isLeadingMedium(herausgeber: String): Boolean {
        val h = herausgeber.lowercase()
        return h.isNotBlank() && LEITMEDIEN.any { it in h }
    }

    // Group that matches the headline, otherwise null. herausgeber: name or host of the source.
    fun matchFor(titel: String, herausgeber: String = ""): Gruppe? {
        if (VERBRAUCHER.containsMatchIn(titel)) return Gruppe.VERBRAUCHER
        if (isLeadingMedium(herausgeber)) return null
        if (RENDITEVERSPRECHEN.containsMatchIn(titel)) return Gruppe.RENDITEVERSPRECHEN
        if (LISTE.containsMatchIn(titel)) return Gruppe.LISTE
        if (KAUFDRUCK.containsMatchIn(titel)) return Gruppe.KAUFDRUCK
        return null
    }
}
