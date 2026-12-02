package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Kachel „KI-Foren“ in der Stimmung. Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object KiForenTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der gewaehlten Sprache
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "kachel" to "KI-Foren",
        "anbieter" to "Reddit",
        "ton.zuversichtlich" to "Eher zuversichtlich",
        "ton.gemischt" to "Gemischt",
        "ton.besorgt" to "Eher besorgt",
        "ton.offen" to "Ton offen",
        "zahl" to "{0} %",
        "mehr" to "Ton in Reddit-Beiträgen der KI-Foren, die börsennotierte KI-Werte oder Börsenbegriffe nennen. Gezählt werden Wörter der Zuversicht gegen Wörter der Sorge, 0 heißt besorgt, 100 zuversichtlich. Grobe Wortliste ohne Modell. Der Wert sagt keinen Kurs voraus.",
        "basis" to "Basis: {0} Beiträge mit klarem Ton in 7 T",
        "wenig" to "Zu wenige Beiträge mit klarem Ton ({0} in 7 T, nötig {1})",
        "aktiv.titel" to "Aktivität",
        "aktiv.info" to "Beiträge der letzten 24 Stunden gegen den Schnitt je 24 Stunden aus den bis zu 13 Tagen davor. In sehr aktiven Foren reicht der Abruf nicht weit zurück, dann steht „mind.“ oder kein Vergleich.",
        "aktiv.gesamt" to "Alle Foren",
        "z.b24" to "{0} Beiträge in 24 h",
        "z.b24.mind" to "mind. {0} Beiträge in 24 h",
        "z.b7" to "{0} in 7 T",
        "z.b7.mind" to "mind. {0} in 7 T",
        "nenn.titel" to "Meistgenannte Werte",
        "nenn.h24" to "24 h",
        "nenn.t7" to "7 T",
        "nenn.hinweis" to "Gezählt werden Beiträge mit dem Namen oder Kürzel im Titel oder Text, je Beitrag und Wert einmal. Kein Urteil über den Wert.",
        "fehlt" to "Nicht abgerufen: {0}",
        "quelle" to "Reddit, über den eigenen Zugang oder das Archiv Arctic Shift",
        "hinweis" to "KI-Foren braucht den eigenen Reddit-Zugang oder erreichbare Archivdaten.",
        "hinweis.zugaenge" to "Zugänge",
    )

    private val EN = mapOf(
        "kachel" to "AI forums",
        "anbieter" to "Reddit",
        "ton.zuversichtlich" to "Leaning confident",
        "ton.gemischt" to "Mixed",
        "ton.besorgt" to "Leaning worried",
        "ton.offen" to "Tone open",
        "zahl" to "{0} %",
        "mehr" to "Tone of Reddit posts in the AI forums that mention listed AI companies or market terms. Counts words of confidence against words of worry, 0 means worried, 100 confident. Rough word list, no model. The value does not predict prices.",
        "basis" to "Basis: {0} posts with a clear tone in 7 d",
        "wenig" to "Too few posts with a clear tone ({0} in 7 d, {1} needed)",
        "aktiv.titel" to "Activity",
        "aktiv.info" to "Posts of the last 24 hours against the average per 24 hours over up to 13 days before. In very active forums the fetch does not reach far back, then it reads \"at least\" or has no comparison.",
        "aktiv.gesamt" to "All forums",
        "z.b24" to "{0} posts in 24 h",
        "z.b24.mind" to "at least {0} posts in 24 h",
        "z.b7" to "{0} in 7 d",
        "z.b7.mind" to "at least {0} in 7 d",
        "nenn.titel" to "Most mentioned companies",
        "nenn.h24" to "24 h",
        "nenn.t7" to "7 d",
        "nenn.hinweis" to "Counts posts with the name or ticker in the title or text, once per post and company. No verdict on the company.",
        "fehlt" to "Not fetched: {0}",
        "quelle" to "Reddit, through your own access or the Arctic Shift archive",
        "hinweis" to "AI forums needs your own Reddit access or reachable archive data.",
        "hinweis.zugaenge" to "Access",
    )
}
