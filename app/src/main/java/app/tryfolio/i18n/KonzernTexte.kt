package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte des Abschnitts "Konzern und Leitung" auf der Wertpapierseite. Ein Schluessel je Text, Platzhalter {0}, {1} fuer Werte.
internal object KonzernTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der Sprache der App
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    // Alle Schluessel einer Sprache (der Test vergleicht beide Sprachen)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Konzern und Leitung",
        "kern.zwei" to "Zweistufig",
        "kern.zweiMeist" to "Meist zweistufig",
        "kern.ein" to "Einstufig",
        "kern.einMeist" to "Meist einstufig",
        "kern.toechter1" to "1 Tochterunternehmen",
        "kern.toechterOhneLand" to "{0} Tochterunternehmen",
        "kern.toechterLand1" to "{0} Tochterunternehmen in 1 Land",
        "kern.toechterLaender" to "{0} Tochterunternehmen in {1} Ländern",
        "kern.ceo" to "CEO {0}",
        "kern.vorsitz" to "Vorsitz {0}",
        "org.mutter" to "Konzernmutter",
        "org.firma" to "Firma",
        "org.hv" to "Hauptversammlung",
        "org.aufsichtsrat" to "Aufsichtsrat",
        "org.vorstand" to "Vorstand",
        "org.board" to "Verwaltungsrat",
        "org.officers" to "Geschäftsleitung",
        "org.hv.zwei" to "Wählt den Aufsichtsrat · beschließt Dividende und Kapital",
        "org.hv.ein" to "Wählt den Verwaltungsrat · stimmt über Vergütung und Anträge ab",
        "org.aufsichtsrat.unter" to "Gewählt von der Hauptversammlung · bestellt den Vorstand",
        "org.vorstand.unter" to "Bestellt vom Aufsichtsrat · führt die Geschäfte",
        "org.board.unter" to "Gewählt von der Hauptversammlung · bestellt den CEO",
        "org.officers.unter" to "Bestellt vom Verwaltungsrat · führen die Geschäfte",
        "org.weitere" to "Weitere {0}",
        "org.keine" to "Quellen nennen keine Mitglieder",
        "org.nurEiner" to "Quellen nennen keine weiteren Mitglieder",
        "rolle.CEO" to "Vorstandsvorsitzender (CEO)",
        "rolle.CFO" to "Finanzvorstand (CFO)",
        "rolle.CFO.vorstand" to "Finanzvorstand",
        "rolle.VORSITZ" to "Vorsitz",
        "rolle.MITGLIED" to "Mitglied",
        "rolle.LEITUNG" to "Leitung",
        "rolle.seit" to "seit {0}",
        "land.unbekannt" to "Land unbekannt",
        "tochter.anteil" to "Anteil {0}",
        "seg.kopf" to "Segmente, Anteil am Umsatz",
        "tochter.kopf" to "Tochterunternehmen nach Land",
        "leer" to "Keine Angaben zu Konzern und Leitung gefunden",
        "leerOhneSec" to "Die SEC wird ohne Kontaktadresse unter Zugängen nicht abgefragt",
        "geprueft" to "Geprüft: {0}",
        "q.GLEIF" to "GLEIF",
        "q.WIKIDATA" to "Wikidata",
        "q.SEC" to "SEC",
        "q.BAFIN" to "BaFin",
        "quelle.gleif" to "GLEIF (CC0)",
        "quelle.wikidata" to "Wikidata (CC0)",
        "quelle.sec" to "SEC EDGAR (gemeinfrei)",
        "quelle.bafin" to "BaFin, Eigengeschäfte von Führungspersonen",
        "info" to "Die Organe richten sich nach dem Sitz der Firma. Namen stammen aus Wikidata und, bei US-Werten, aus den Meldungen der SEC (Form 4). Sie sind nicht vollständig. Tochterunternehmen kommen aus GLEIF (globales Firmenregister), Anlage 21 der SEC und Wikidata. Gleiche Firmen zählen einmal. Segmente und Umsatzanteile stammen aus dem Jahresbericht. Börsennotierte Tochterunternehmen öffnen ihre Wertpapierseite. Einstufig: ein Verwaltungsrat führt und kontrolliert. Zweistufig: der Vorstand führt, der Aufsichtsrat kontrolliert.",
    )

    private val EN = mapOf(
        "titel" to "Group and leadership",
        "kern.zwei" to "Two-tier",
        "kern.zweiMeist" to "Mostly two-tier",
        "kern.ein" to "One-tier",
        "kern.einMeist" to "Mostly one-tier",
        "kern.toechter1" to "1 subsidiary",
        "kern.toechterOhneLand" to "{0} subsidiaries",
        "kern.toechterLand1" to "{0} subsidiaries in 1 country",
        "kern.toechterLaender" to "{0} subsidiaries in {1} countries",
        "kern.ceo" to "CEO {0}",
        "kern.vorsitz" to "Chair {0}",
        "org.mutter" to "Parent company",
        "org.firma" to "Company",
        "org.hv" to "Shareholder meeting",
        "org.aufsichtsrat" to "Supervisory board",
        "org.vorstand" to "Management board",
        "org.board" to "Board",
        "org.officers" to "Executive officers",
        "org.hv.zwei" to "Elects the supervisory board · decides on dividend and capital",
        "org.hv.ein" to "Elects the board · votes on pay and proposals",
        "org.aufsichtsrat.unter" to "Elected by the shareholder meeting · appoints the management board",
        "org.vorstand.unter" to "Appointed by the supervisory board · runs the business",
        "org.board.unter" to "Elected by the shareholder meeting · appoints the CEO",
        "org.officers.unter" to "Appointed by the board · run the business",
        "org.weitere" to "{0} more",
        "org.keine" to "Sources name no members",
        "org.nurEiner" to "Sources name no further members",
        "rolle.CEO" to "CEO",
        "rolle.CFO" to "CFO",
        "rolle.CFO.vorstand" to "CFO",
        "rolle.VORSITZ" to "Chair",
        "rolle.MITGLIED" to "Member",
        "rolle.LEITUNG" to "Director",
        "rolle.seit" to "since {0}",
        "land.unbekannt" to "Country unknown",
        "tochter.anteil" to "Stake {0}",
        "seg.kopf" to "Segments, share of revenue",
        "tochter.kopf" to "Subsidiaries by country",
        "leer" to "No group or leadership data found",
        "leerOhneSec" to "The SEC is not queried without a contact address under Access",
        "geprueft" to "Checked: {0}",
        "q.GLEIF" to "GLEIF",
        "q.WIKIDATA" to "Wikidata",
        "q.SEC" to "SEC",
        "q.BAFIN" to "BaFin",
        "quelle.gleif" to "GLEIF (CC0)",
        "quelle.wikidata" to "Wikidata (CC0)",
        "quelle.sec" to "SEC EDGAR (public domain)",
        "quelle.bafin" to "BaFin, own-account transactions of executives",
        "info" to "The bodies follow the company's seat. Names come from Wikidata and, for US stocks, from SEC filings (Form 4). They are not complete. Subsidiaries come from GLEIF (global company register), SEC Exhibit 21 and Wikidata. The same company counts once. Segments and revenue shares come from the annual report. Listed subsidiaries open their security page. One-tier: one board runs and oversees. Two-tier: the management board runs, the supervisory board oversees.",
    )
}
