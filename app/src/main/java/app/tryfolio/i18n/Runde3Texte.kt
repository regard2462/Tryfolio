package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen nach der dritten Testrunde (0.81). Ein Schlüssel je Text, Platzhalter {0}, {1}; der Test
// vergleicht beide Sprachen.
internal object Runde3Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "hm.tag" to "1T: heute gegen den Vortagesschluss, vor Börsenöffnung die letzte Handelssitzung",
        "af.vorlaeufig" to "Vorläufig: Der Vorschlag ändert sich, bis alle Bilanzdaten geladen sind.",
        "hq.andere" to "Kennzahlenseite: {0}, gerechnet aus Daten der Quelle statt aus den Abschlüssen",
        "su.derivate" to "Calls, Puts, Knock-outs und Faktoren stehen auf der Seite jedes Basiswerts unter Optionen. Such zuerst den Wert.",
        "dv.faktor" to "Alle Faktor-Zertifikate sind gestern bei {0} gestartet. Heute weicht der Preis um die Tagesbewegung der Aktie mal Faktor davon ab.",
        "dv.faktorTotal" to "Hohes Risiko: Fällt die Aktie an einem Tag um {0} geteilt durch den Faktor oder mehr, bleiben dem Zertifikat nur {1} seines Werts.",
    )

    private val EN = mapOf(
        "hm.tag" to "1D: today against the previous close, before the open the last trading session",
        "af.vorlaeufig" to "Preliminary: the proposal changes until all balance sheet data has loaded.",
        "hq.andere" to "Key figures page: {0}, calculated from the data provider instead of the filings",
        "su.derivate" to "Calls, puts, knock-outs and factors sit on the page of each underlying under Options. Search the underlying first.",
        "dv.faktor" to "All factor certificates started at {0} on the previous day. Today the price differs from that by the stock's move today times the factor.",
        "dv.faktorTotal" to "High risk: if the stock falls in one day by {0} divided by the factor or more, the certificate keeps only {1} of its value.",
    )
}
