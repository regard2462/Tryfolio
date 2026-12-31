package app.tryfolio.engine

import app.tryfolio.market.Rss

// Reading mode of the news view (5.95): which button stands above the original page or in the text view.
object Lesemodus {
    enum class Knopf { NUR_TEXT, ORIGINAL, LAEDT, KEINER }

    // true: the app also reads the text of a page by itself. This applies only to the positive list Rss.isAutoReadable (official
    // bodies, central banks, Wikipedia). All other pages, including unknown and own feeds, read only on tap from the
    // loaded page; Rss.isReaderModeBlocked and Rss.isHeadlineOnly (SPIEGEL, FAZ and sister titles) not at all.
    fun autoReaderMode(link: String, quelle: String = ""): Boolean =
        !Rss.isReaderModeBlocked(link, quelle) && !Rss.isHeadlineOnly(link, quelle) && !Rss.lacksReaderMode(link, quelle)

    // webAnsicht: platform shows pages in the app; adresse: link starts with http; original: page is visible;
    // geladen: platform reports end of loading; text: paragraphs are available; automatisch: the app reads by itself
    // (not with Rss.lacksReaderMode, so only for the positive list); laedt: automatic reading is running; liest: extraction on tap is running;
    // gelesen: extraction on tap is finished; erlaubt: the source allows extraction.
    fun readerButtonState(webAnsicht: Boolean, adresse: Boolean, original: Boolean, geladen: Boolean, text: Boolean,
              automatisch: Boolean, laedt: Boolean, liest: Boolean, gelesen: Boolean, erlaubt: Boolean = true): Knopf {
        if (!webAnsicht || !adresse) return Knopf.KEINER
        // Without permission no extraction and no text-only button; in the text view only the way back to the original
        if (!erlaubt) return if (original) Knopf.KEINER else Knopf.ORIGINAL
        if (original) {
            if (liest) return Knopf.LAEDT
            if (text || geladen) return Knopf.NUR_TEXT
            if (laedt && automatisch) return Knopf.LAEDT
            return Knopf.KEINER
        }
        return if (text || gelesen || !laedt) Knopf.ORIGINAL else Knopf.KEINER
    }

    // On the tap „Nur Text anzeigen“: true reads from the loaded page, false shows the existing text.
    fun shouldReadFromPage(text: Boolean, geladen: Boolean): Boolean = !text && geladen

    // Does an extracted page return the text of Google's consent page? Then it is not an article and is never shown
    // as one (round 13, 2561). One strong feature is enough, weak ones count from two.
    private val EINWILLIGUNG_STARK = listOf("bevor sie zu google weitergehen", "before you continue to google", "consent.google.", "avant d'accéder à google", "antes de continuar a google", "prima di continuare su google")
    private val EINWILLIGUNG_SCHWACH = listOf(
        "zielgruppeninteraktion", "audience engagement", "personalisierte werbung", "personalized ads", "personalised ads", "personalisierte inhalte",
        "alle akzeptieren", "accept all", "alle ablehnen", "reject all", "cookies und andere daten", "cookies and other data",
    )

    fun isConsentWall(absaetze: List<String>): Boolean {
        if (absaetze.isEmpty()) return false
        val t = absaetze.take(12).joinToString(" ").lowercase()
        if (EINWILLIGUNG_STARK.any { it in t }) return true
        return EINWILLIGUNG_SCHWACH.count { it in t } >= 2
    }

    // Bot check (0.88): if a page shows a check against automated access instead of the article (Cloudflare, DataDome,
    // PerimeterX and similar), the extraction scripts report only this ID instead of text. The app recognises the check and says so.
    // It never solves it and never bypasses it; the person opens the page in the browser.
    const val BOT_MARKER = "#bot-pruefung#"

    fun isBotCheck(absaetze: List<String>): Boolean = absaetze.any { it == BOT_MARKER }

    private val BOT_TITEL = listOf(
        "just a moment", "attention required", "access denied", "are you a robot", "verify you are human", "security check",
        "pardon our interruption", "bot verification", "robot or human", "checking your browser", "human verification",
    )

    // For pages the app reads as text (calculators): title and text of the page. Only short pages with a waiting title count,
    // a long article with one of these words in the text does not.
    fun isBotPage(titel: String, text: String): Boolean {
        val t = titel.lowercase()
        return text.length < 1500 && BOT_TITEL.any { it in t }
    }

    // Interstitial pages of Google News and of Google's consent are not the newspaper's page.
    fun isInterstitial(adresse: String?): Boolean {
        if (adresse == null) return false
        val mitHost = adresse.substringAfter("://", "")
        if (mitHost.isEmpty()) return false
        val host = mitHost.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').lowercase()
        return host == "news.google.com" || host == "consent.google.com"
    }
}
