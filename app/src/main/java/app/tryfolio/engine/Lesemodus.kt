package app.tryfolio.engine

import app.tryfolio.market.Rss

// Lesemodus der Nachrichtenansicht (5.95): welcher Knopf steht ueber der Originalseite bzw. bei der Textansicht.
object Lesemodus {
    enum class Knopf { NUR_TEXT, ORIGINAL, LAEDT, KEINER }

    // true: die App liest den Text einer Seite selbst mit. Das gilt nur fuer die Positivliste Rss.automatischLesen (amtliche
    // Stellen, Notenbanken, Wikipedia). Alle anderen Seiten, auch unbekannte und eigene Feeds, lesen erst auf Tipp aus der
    // geladenen Seite; Rss.keinLesemodus und Rss.nurSchlagzeile (SPIEGEL, FAZ und Schwestertitel) gar nicht.
    fun automatisch(link: String, quelle: String = ""): Boolean =
        !Rss.keinLesemodus(link, quelle) && !Rss.nurSchlagzeile(link, quelle) && !Rss.ohneLesemodus(link, quelle)

    // webAnsicht: Plattform zeigt Seiten in der App; adresse: Link beginnt mit http; original: Seite ist zu sehen;
    // geladen: Plattform meldet das Ladeende; text: Absaetze liegen vor; automatisch: die App liest selbst mit
    // (nicht bei Rss.ohneLesemodus, also nur fuer die Positivliste); laedt: automatisches Lesen laeuft; liest: Auslese auf Tipp laeuft;
    // gelesen: Auslese auf Tipp ist fertig; erlaubt: die Quelle erlaubt das Auslesen.
    fun knopf(webAnsicht: Boolean, adresse: Boolean, original: Boolean, geladen: Boolean, text: Boolean,
              automatisch: Boolean, laedt: Boolean, liest: Boolean, gelesen: Boolean, erlaubt: Boolean = true): Knopf {
        if (!webAnsicht || !adresse) return Knopf.KEINER
        // Ohne Erlaubnis kein Auslesen und kein Nur-Text-Knopf; in der Textansicht nur der Rueckweg zum Original
        if (!erlaubt) return if (original) Knopf.KEINER else Knopf.ORIGINAL
        if (original) {
            if (liest) return Knopf.LAEDT
            if (text || geladen) return Knopf.NUR_TEXT
            if (laedt && automatisch) return Knopf.LAEDT
            return Knopf.KEINER
        }
        return if (text || gelesen || !laedt) Knopf.ORIGINAL else Knopf.KEINER
    }

    // Auf den Tipp „Nur Text anzeigen“: true liest aus der geladenen Seite, false zeigt den vorhandenen Text.
    fun ausSeiteLesen(text: Boolean, geladen: Boolean): Boolean = !text && geladen

    // Gibt eine ausgelesene Seite den Text der Einwilligungsseite von Google wieder? Dann ist es kein Artikel und wird nie als
    // solcher gezeigt (Runde 13, 2561). Ein starkes Merkmal genuegt, schwache zaehlen ab zwei.
    private val EINWILLIGUNG_STARK = listOf("bevor sie zu google weitergehen", "before you continue to google", "consent.google.", "avant d'accéder à google", "antes de continuar a google", "prima di continuare su google")
    private val EINWILLIGUNG_SCHWACH = listOf(
        "zielgruppeninteraktion", "audience engagement", "personalisierte werbung", "personalized ads", "personalised ads", "personalisierte inhalte",
        "alle akzeptieren", "accept all", "alle ablehnen", "reject all", "cookies und andere daten", "cookies and other data",
    )

    fun einwilligung(absaetze: List<String>): Boolean {
        if (absaetze.isEmpty()) return false
        val t = absaetze.take(12).joinToString(" ").lowercase()
        if (EINWILLIGUNG_STARK.any { it in t }) return true
        return EINWILLIGUNG_SCHWACH.count { it in t } >= 2
    }

    // Zwischenseiten von Google News und der Einwilligung von Google sind nicht die Seite der Zeitung.
    fun zwischenseite(adresse: String?): Boolean {
        if (adresse == null) return false
        val mitHost = adresse.substringAfter("://", "")
        if (mitHost.isEmpty()) return false
        val host = mitHost.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').lowercase()
        return host == "news.google.com" || host == "consent.google.com"
    }
}
