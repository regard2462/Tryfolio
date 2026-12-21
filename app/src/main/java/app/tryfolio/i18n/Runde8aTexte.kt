package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the corrections from round 8, part a (trading, orders, profile, access credentials, appearance). One key per text,
// placeholders {0}, {1}, {2}; the test compares both languages.
internal object Runde8aTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "sv.frage" to "Suchverlauf löschen?",
        "sv.text" to "Alle Einträge werden entfernt.",
        "mv.gross" to "Längere Zeiträume gelten für die 200 größten Werte.",
        "fl.derivate" to "Derivate hängen an einem Basiswert. Die Zeilen sind Basiswerte, Calls, Puts, Knock-outs und Faktoren stehen auf ihrer Seite.",
        "wt.monat" to "Monat",
        "wt.jahr" to "Vorjahr",
        "ch.ziel" to "Ziel",
        "st.text" to "{0}: {1}. Die Order wird nicht mehr ausgeführt.",
        "st.ziel" to "Das verknüpfte Ziel bei {0} bleibt offen.",
        "st.stopp" to "Der verknüpfte Stopp bei {0} bleibt offen.",
        "st.beide" to "Beide stornieren",
        "pl.proJahr" to "Eingezahlt pro Jahr",
        "pl.zehn" to "Eingezahlt in 10 Jahren",
        "pl.loeschen" to "{0}: {1}, {2}. Der Plan wird gelöscht.",
        "wl.dazu" to "Zu {0} hinzugefügt",
        "wl.weg" to "Von {0} entfernt",
        "sz.grenze" to "Zwischen 0 und 100 Prozent",
        "zs.grenze" to "Zwischen 0 und 20 Prozent",
        "rg.wissen" to "Finanzwissen für {0} angepasst ({1} Lektionen)",
        "dk.kauf" to "Kauf",
        "dk.verkauf" to "Verkauf",
        "mq.leer" to "Ohne gewählte Quelle kommt keine Meldung.",
        "mq.alle" to "Alle Quellen wählen",
        "mt.copy" to "Meldung, wenn eine Person mit Glocke ein neues Geschäft meldet, etwa Abgeordnete, Senatoren, Regierung, Investoren oder Insider.",
        "rb.markt" to "{0} am Markt",
        "zg.tiingo" to "Kostenloser Schlüssel, nur für den persönlichen Gebrauch, keine Weitergabe der Daten\n50 Abrufe je Stunde und 1.000 am Tag. Die App hält sich daran",
        "zg.twelve" to "Kostenloser Basis-Tarif, keine Weitergabe der Daten\n8 Abrufe je Minute und 800 am Tag. Die App hält sich daran",
        "an.alle" to "Alle Meldungen sind schon gelesen",
        "an.fehler" to "{0}: Laden hat nicht geklappt, Netz oder Quelle prüfen",
        "an.fertig" to "{0} geladen",
        "sa.stooq-ar" to "Argentinien: Stooq",
        "sa.adx" to "Abu Dhabi: ADX",
        "sa.luse" to "Sambia: LuSE",
        "sa.bvrd" to "Dominikanische Republik: BVRD",
        "sa.ttse" to "Trinidad und Tobago: TTSE",
        "sa.ilboursa" to "Tunesien: ilBoursa",
        "kz.UNREACHABLE" to "Die Quelle hat nicht geantwortet. Der nächste Abruf versucht es erneut.",
        "kz.FX_MISSING" to "Ein Wechselkurs fehlt, einige Kurse sind nicht umgerechnet.",
        "kz.sonst" to "Der letzte Abruf ist fehlgeschlagen.",
        "kz.fertig" to "Kurse aktualisiert",
        "kz.fehler" to "Aktualisieren hat nicht geklappt",
    )

    private val EN = mapOf(
        "sv.frage" to "Clear search history?",
        "sv.text" to "All entries will be removed.",
        "mv.gross" to "Longer periods cover the 200 largest stocks.",
        "fl.derivate" to "Derivatives are tied to an underlying. The rows are underlyings, calls, puts, knock-outs and factors sit on their page.",
        "wt.monat" to "Month",
        "wt.jahr" to "Year on year",
        "ch.ziel" to "Target",
        "st.text" to "{0}: {1}. The order will no longer be executed.",
        "st.ziel" to "The linked target at {0} stays open.",
        "st.stopp" to "The linked stop at {0} stays open.",
        "st.beide" to "Cancel both",
        "pl.proJahr" to "Paid in per year",
        "pl.zehn" to "Paid in over 10 years",
        "pl.loeschen" to "{0}: {1}, {2}. The plan will be deleted.",
        "wl.dazu" to "Added to {0}",
        "wl.weg" to "Removed from {0}",
        "sz.grenze" to "Between 0 and 100 percent",
        "zs.grenze" to "Between 0 and 20 percent",
        "rg.wissen" to "Finance course adapted for {0} ({1} lessons)",
        "dk.kauf" to "Purchase",
        "dk.verkauf" to "Sale",
        "mq.leer" to "Without a chosen source no alert comes.",
        "mq.alle" to "Choose all sources",
        "mt.copy" to "Alert when a person with a bell reports a new trade, such as representatives, senators, government, investors or insiders.",
        "rb.markt" to "{0} in the market",
        "zg.tiingo" to "Free key, for personal use only, no sharing of the data\n50 requests per hour and 1,000 per day. The app stays within them",
        "zg.twelve" to "Free basic plan, no sharing of the data\n8 requests per minute and 800 per day. The app stays within them",
        "an.alle" to "All notices are already read",
        "an.fehler" to "{0}: loading failed, check network or source",
        "an.fertig" to "{0} loaded",
        "sa.stooq-ar" to "Argentina: Stooq",
        "sa.adx" to "Abu Dhabi: ADX",
        "sa.luse" to "Zambia: LuSE",
        "sa.bvrd" to "Dominican Republic: BVRD",
        "sa.ttse" to "Trinidad and Tobago: TTSE",
        "sa.ilboursa" to "Tunisia: ilBoursa",
        "kz.UNREACHABLE" to "The source did not respond. The next request tries again.",
        "kz.FX_MISSING" to "An exchange rate is missing, some prices are not converted.",
        "kz.sonst" to "The last request failed.",
        "kz.fertig" to "Prices updated",
        "kz.fehler" to "Update failed",
    )
}
