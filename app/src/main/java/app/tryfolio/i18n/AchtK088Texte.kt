package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts on the warning signs from the SEC forms (0.88): late reports (NT), deregistration and delisting (Form 15 and 25),
// capital increases (S-3, 424B5, Item 3.02, S-8), further 8-K items (1.05, 2.05, 5.03), reverse split, plus comment letters,
// solicitations to shareholders and the bear point on dilution. One key per text, placeholders {0}, {1}; the test compares both languages.
internal object AchtK088Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun keyOf(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    fun kindFor(deutsch: Boolean, key: String): String? = text(deutsch, "art.$key") ?: Welle1SecTexte.text(deutsch, "art.$key")

    fun eightKExplanation(deutsch: Boolean, key: String): String? = text(deutsch, "erkl.$key") ?: Welle1SecTexte.text(deutsch, "erkl.$key")

    // Scale of the security page: text and explanation of the point on dilution (w: increase of the share count, number of filings)
    fun metricOf(deutsch: Boolean, key: String, w: List<String>): String? = when (key) {
        "VERWAESSERUNG" -> text(deutsch, when (w.getOrNull(1)) { null, "0" -> "kz.VERWAESSERUNG"; "1" -> "kz.VERWAESSERUNG.mit1"; else -> "kz.VERWAESSERUNG.mit" }, w.getOrElse(0) { "" }, w.getOrElse(1) { "" })
        // [0912] Points 23 to 27 and dilution through contracts
        else -> BullBear0912Texte.metricOf(deutsch, key, w)
    }

    fun reasonText(deutsch: Boolean, key: String): String? = if (key == "VERWAESSERUNG") text(deutsch, "warum.VERWAESSERUNG") else BullBear0912Texte.reasonText(deutsch, key)

    private fun reportOf(deutsch: Boolean, form: String): String =
        text(deutsch, "det.bericht." + form.removePrefix("NT ").uppercase()) ?: text(deutsch, "det.bericht.10-K").orEmpty()

    // Second line of a warning sign from the forms; null without a value
    fun eightKDetail(deutsch: Boolean, art: String, form: String, anzahl: Int, nachgereicht: Boolean, ernst: Boolean, umkehr: Int): String? = when (art) {
        "VERSPAETET" -> reportOf(deutsch, form) + ": " + text(deutsch, if (nachgereicht) "det.status.nach" else if (ernst) "det.status.offen" else "det.status.frist")
        "ABMELDUNG" -> text(deutsch, if (form.startsWith("15")) "det.abm.15" else "det.abm.25")
        "SHELF" -> text(deutsch, if (form.uppercase().endsWith("ASR")) "det.shelf.asr" else "det.shelf", form.uppercase())
        "AKTIENANGEBOT" -> text(deutsch, if (anzahl == 1) "det.angebot.1" else "det.angebot.n", anzahl.toString())
        "PRIVATPLATZIERUNG" -> text(deutsch, if (anzahl == 1) "det.privat.1" else "det.privat.n", anzahl.toString())
        "MITARBEITERAKTIEN" -> text(deutsch, if (anzahl == 1) "det.mitarb.1" else "det.mitarb.n", anzahl.toString())
        "REVERSE_SPLIT" -> if (umkehr > 1) text(deutsch, "det.reverse", umkehr.toString()) else null
        else -> null
    }

    private val DE = mapOf(
        "art.CYBER" to "Cybervorfall gemeldet",
        "art.RESTRUKTURIERUNG" to "Restrukturierung angekündigt",
        "art.SATZUNG" to "Satzungsänderung",
        "art.REVERSE_SPLIT" to "Reverse Split (Aktien zusammengelegt)",
        "art.PRIVATPLATZIERUNG" to "Neue Aktien ohne Börsenangebot ausgegeben",
        "art.VERSPAETET" to "Bericht verspätet eingereicht",
        "art.ABMELDUNG" to "Abmeldung oder Delisting",
        "art.SHELF" to "Kapitalerhöhung angemeldet",
        "art.AKTIENANGEBOT" to "Neue Wertpapiere angeboten",
        "art.MITARBEITERAKTIEN" to "Aktien für Mitarbeiterprogramme angemeldet",
        "erkl.CYBER" to "Die Firma meldet einen Cyberangriff mit wesentlichen Folgen. Sie muss das innerhalb von vier Geschäftstagen tun, nachdem sie die Tragweite kennt.",
        "erkl.RESTRUKTURIERUNG" to "Die Firma baut um, etwa mit Stellenabbau oder Standortschließungen. Das kostet zuerst Geld und soll später Kosten senken.",
        "erkl.SATZUNG" to "Die Firma ändert ihre Satzung oder Geschäftsordnung. Meist Routine, zählt nicht mit.",
        "erkl.REVERSE_SPLIT" to "Mehrere alte Aktien werden zu einer neuen zusammengelegt. Der Kurs steigt rechnerisch, der Wert der Firma bleibt gleich. Firmen tun das oft, um eine Mindestkursregel der Börse wieder zu erfüllen.",
        "erkl.PRIVATPLATZIERUNG" to "Die Firma gibt neue Aktien oder Wandelrechte direkt an einzelne Investoren aus. Die Anteile der bisherigen Aktionäre schrumpfen. Angegeben ist die Zahl der Meldungen in zwölf Monaten.",
        "erkl.VERSPAETET" to "Die Firma hat ihren Quartals- oder Jahresbericht nicht fristgerecht eingereicht und mehr Zeit beantragt (Form NT, 5 Tage beim Quartal, 15 Tage beim Jahr). Wird der Bericht nachgereicht, ist das oft harmlos. Fehlt er danach, deutet das auf Probleme mit Abschluss oder Prüfer hin.",
        "erkl.ABMELDUNG" to "Die Börse oder die Firma meldet das Ende der Börsennotierung (Form 25) oder die Abmeldung von der Berichtspflicht bei der SEC (Form 15). Bei Übernahmen ist das normal und zählt dann nicht mit. Gezeigt wird es nur, wenn eine Notierungsmeldung dazu passt oder die Firma danach nicht mehr berichtet. Form 25 kann auch nur Anleihen oder Optionsscheine betreffen.",
        "erkl.SHELF" to "Die Firma hat bei der SEC einen Rahmen für künftige Kapitalerhöhungen angemeldet (Shelf, bis zu drei Jahre gültig). Er erlaubt neue Aktien oder Anleihen, auch wenn noch nichts ausgegeben ist. Bei großen Firmen (S-3ASR) ist das Routine und zählt nicht mit.",
        "erkl.AKTIENANGEBOT" to "Die Firma nutzt ihren Shelf für ein Angebot (Prospektergänzung 424B5). Das können neue Aktien oder Anleihen sein. Bei neuen Aktien sinkt der Anteil der bisherigen Aktionäre. Bei großen Firmen mit wenigen Angeboten ist es meist eine Anleihe und zählt nicht mit.",
        "erkl.MITARBEITERAKTIEN" to "Die Firma meldet Aktien für Mitarbeiterprogramme an (Form S-8). Das ist bei den meisten Firmen Routine und zählt nicht mit.",
        "det.bericht.10-K" to "Jahresbericht (10-K)",
        "det.bericht.10-Q" to "Quartalsbericht (10-Q)",
        "det.bericht.20-F" to "Jahresbericht (20-F)",
        "det.status.nach" to "nachgereicht",
        "det.status.offen" to "bisher nicht eingereicht",
        "det.status.frist" to "Nachfrist läuft",
        "det.abm.15" to "Form 15: Abmeldung von der Berichtspflicht",
        "det.abm.25" to "Form 25: Ende der Börsennotierung",
        "det.shelf" to "Form {0}, Rahmen für bis zu drei Jahre",
        "det.shelf.asr" to "Form {0}, automatisch wirksam (große Firma)",
        "det.angebot.1" to "1 Prospektergänzung (424B5) in 12 Monaten",
        "det.angebot.n" to "{0} Prospektergänzungen (424B5) in 12 Monaten",
        "det.privat.1" to "1 Meldung (Item 3.02) in 12 Monaten",
        "det.privat.n" to "{0} Meldungen (Item 3.02) in 12 Monaten",
        "det.mitarb.1" to "1 Meldung (Form S-8) in 12 Monaten",
        "det.mitarb.n" to "{0} Meldungen (Form S-8) in 12 Monaten",
        "det.reverse" to "Zusammenlegung 1 zu {0}",
        "kz.VERWAESSERUNG" to "Aktienzahl um {0} gestiegen (verwässert, Jahresvergleich)",
        "kz.VERWAESSERUNG.mit" to "Aktienzahl um {0} gestiegen (verwässert, Jahresvergleich), dazu {1} Meldungen zu neuen Wertpapieren bei der SEC in 12 Monaten",
        "kz.VERWAESSERUNG.mit1" to "Aktienzahl um {0} gestiegen (verwässert, Jahresvergleich), dazu 1 Meldung zu neuen Wertpapieren bei der SEC in 12 Monaten",
        "warum.VERWAESSERUNG" to "Neue Aktien verkleinern den Anteil der bisherigen Aktionäre. Verglichen wird die verwässerte Aktienzahl des letzten Geschäftsjahrs mit dem Vorjahr, aus den Berichten bei der SEC, Aktienteilungen herausgerechnet. Der Punkt gilt ab 5 %, mit angemeldeten Kapitalmaßnahmen der letzten zwölf Monate ab 3 %.",
        "brief.label" to "Schriftwechsel mit der SEC",
        "brief.hint.1" to "Brief in 24 Monaten, zuletzt {1}",
        "brief.hint.n" to "Briefe in 24 Monaten, zuletzt {1}",
        "brief.info" to "Die SEC prüft Berichte und fragt per Brief nach, meist zur Bilanzierung. Die Briefe sind rund 20 Werktage nach Abschluss der Prüfung öffentlich. Eine Anzahl allein sagt wenig. Wichtig ist der Zusammenhang mit Korrekturen oder einem Prüferwechsel.",
        "px.label" to "Aufrufe an Aktionäre (PX14A6G)",
        "px.hint" to "in 12 Monaten, zuletzt {1}",
    )

    private val EN = mapOf(
        "art.CYBER" to "Cyber incident reported",
        "art.RESTRUKTURIERUNG" to "Restructuring announced",
        "art.SATZUNG" to "Change to charter or bylaws",
        "art.REVERSE_SPLIT" to "Reverse stock split",
        "art.PRIVATPLATZIERUNG" to "New shares issued without public offering",
        "art.VERSPAETET" to "Report filed late",
        "art.ABMELDUNG" to "Deregistration or delisting",
        "art.SHELF" to "Capital raise registered",
        "art.AKTIENANGEBOT" to "New securities offered",
        "art.MITARBEITERAKTIEN" to "Shares registered for employee plans",
        "erkl.CYBER" to "The company reports a cyberattack with material effects. It must do so within four business days of learning how serious it is.",
        "erkl.RESTRUKTURIERUNG" to "The company is reorganizing, for example with job cuts or site closures. That costs money first and is meant to cut costs later.",
        "erkl.SATZUNG" to "The company changes its charter or bylaws. Usually routine, does not count.",
        "erkl.REVERSE_SPLIT" to "Several old shares are merged into one new share. The price rises on paper, the value of the company stays the same. Companies often do this to meet a minimum price rule of the exchange again.",
        "erkl.PRIVATPLATZIERUNG" to "The company issues new shares or convertible rights directly to a few investors. The stake of existing shareholders shrinks. The number shown is the count of filings in twelve months.",
        "erkl.VERSPAETET" to "The company did not file its quarterly or annual report on time and asked for more time (Form NT, 5 days for a quarter, 15 days for a year). If the report follows, it is often harmless. If it is still missing, that points to problems with the accounts or the auditor.",
        "erkl.ABMELDUNG" to "The exchange or the company reports the end of the listing (Form 25) or the end of the reporting duty at the SEC (Form 15). In a takeover that is normal and does not count. It is shown only if a listing notice matches or the company stops reporting afterwards. Form 25 can also concern only bonds or warrants.",
        "erkl.SHELF" to "The company has registered a framework for future capital raises with the SEC (shelf, valid for up to three years). It allows new shares or bonds even if nothing has been issued yet. For large companies (S-3ASR) it is routine and does not count.",
        "erkl.AKTIENANGEBOT" to "The company uses its shelf for an offering (prospectus supplement 424B5). That can be new shares or bonds. With new shares, the stake of existing shareholders falls. For large companies with few offerings it is usually a bond and does not count.",
        "erkl.MITARBEITERAKTIEN" to "The company registers shares for employee plans (Form S-8). For most companies that is routine and does not count.",
        "det.bericht.10-K" to "Annual report (10-K)",
        "det.bericht.10-Q" to "Quarterly report (10-Q)",
        "det.bericht.20-F" to "Annual report (20-F)",
        "det.status.nach" to "filed later",
        "det.status.offen" to "still not filed",
        "det.status.frist" to "grace period running",
        "det.abm.15" to "Form 15: deregistration from reporting",
        "det.abm.25" to "Form 25: end of the listing",
        "det.shelf" to "Form {0}, framework for up to three years",
        "det.shelf.asr" to "Form {0}, effective automatically (large company)",
        "det.angebot.1" to "1 prospectus supplement (424B5) in 12 months",
        "det.angebot.n" to "{0} prospectus supplements (424B5) in 12 months",
        "det.privat.1" to "1 filing (Item 3.02) in 12 months",
        "det.privat.n" to "{0} filings (Item 3.02) in 12 months",
        "det.mitarb.1" to "1 filing (Form S-8) in 12 months",
        "det.mitarb.n" to "{0} filings (Form S-8) in 12 months",
        "det.reverse" to "Consolidation 1 for {0}",
        "kz.VERWAESSERUNG" to "Share count up {0} (diluted, year over year)",
        "kz.VERWAESSERUNG.mit" to "Share count up {0} (diluted, year over year), plus {1} filings on new securities at the SEC in 12 months",
        "kz.VERWAESSERUNG.mit1" to "Share count up {0} (diluted, year over year), plus 1 filing on new securities at the SEC in 12 months",
        "warum.VERWAESSERUNG" to "New shares shrink the stake of existing shareholders. The diluted share count of the last fiscal year is compared with the year before, from the reports at the SEC, with stock splits adjusted. The point applies from 5 %, or from 3 % with capital measures registered in the last twelve months.",
        "brief.label" to "Correspondence with the SEC",
        "brief.hint.1" to "letter in 24 months, latest {1}",
        "brief.hint.n" to "letters in 24 months, latest {1}",
        "brief.info" to "The SEC reviews reports and asks questions by letter, mostly about accounting. The letters become public about 20 business days after the review ends. A count alone says little. What matters is a link to restatements or an auditor change.",
        "px.label" to "Calls to shareholders (PX14A6G)",
        "px.hint" to "in 12 months, latest {1}",
    )
}
