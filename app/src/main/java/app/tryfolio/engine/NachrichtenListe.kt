package app.tryfolio.engine

import app.tryfolio.engine.NachrichtArt.Art
import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig
import java.time.LocalDate

// News list (0.77): tab „Depot“ and older headlines for earnings, analyst, takeover and capital measure.
object NachrichtenListe {
    const val ARCHIV_TAGE = 30

    // Types for which older headlines are loaded additionally
    val ARCHIV_ARTEN: Set<Art> = setOf(Art.ZAHLEN, Art.ANALYST, Art.UEBERNAHME, Art.KAPITAL)

    private val STICHWORTE_DE = mapOf(
        Art.ZAHLEN to "Quartalszahlen OR Geschäftszahlen OR Jahreszahlen OR Gewinnwarnung OR \"hebt Prognose\" OR \"senkt Prognose\"",
        Art.ANALYST to "Kursziel OR hochgestuft OR abgestuft OR Kaufempfehlung OR Analyst",
        Art.UEBERNAHME to "Übernahme OR Fusion OR Übernahmeangebot OR übernimmt",
        Art.KAPITAL to "Aktienrückkauf OR Kapitalerhöhung OR Aktiensplit OR Dividendenerhöhung OR Wandelanleihe",
    )

    private val STICHWORTE_EN = mapOf(
        Art.ZAHLEN to "earnings OR \"quarterly results\" OR \"beats estimates\" OR \"misses estimates\" OR \"profit warning\" OR \"raises guidance\" OR \"cuts guidance\"",
        Art.ANALYST to "upgrade OR downgrade OR \"price target\" OR \"initiates coverage\" OR outperform OR underperform",
        Art.UEBERNAHME to "acquires OR acquisition OR takeover OR merger OR buyout OR \"agrees to buy\"",
        Art.KAPITAL to "buyback OR \"stock split\" OR \"share offering\" OR \"capital increase\" OR \"dividend hike\" OR \"special dividend\"",
    )

    // Sections in days before today: one search only returns about a hundred hits, four sections cover the 30 days.
    private val ABSCHNITTE = listOf(0 to 7, 7 to 14, 14 to 22, 22 to ARCHIV_TAGE)

    // URLs of the Google News search per section, newest first; empty for types without additional loading.
    fun archiveUrls(art: Art, deutsch: Boolean, heute: LocalDate): List<String> {
        val worte = (if (deutsch) STICHWORTE_DE else STICHWORTE_EN)[art] ?: return emptyList()
        val grund = "($worte) " + if (deutsch) "Aktie" else "stock"
        return ABSCHNITTE.map { (von, bis) ->
            val zeit = if (von == 0) "when:${bis}d" else "after:${heute.minusDays(bis.toLong())} before:${heute.minusDays(von.toLong())}"
            Rss.googleNewsSearchUrl("$grund $zeit", deutsch)
        }
    }

    // Saved hits as headlines: only those of the selected type and the last 30 days, without duplicates.
    fun archiveEntries(meldungen: List<LaenderZusatz.Meldung>, art: Art, jetzt: Long): List<Rss.Eintrag> {
        val roh = meldungen.filter { it.zeit > 0 && art in NachrichtArt.kindsOf(it.titel) }.map {
            Rss.Eintrag(
                titel = it.titel, link = it.link, zeit = it.zeit, herausgeber = it.quelle, quelle = "Google News",
                kategorien = setOf(Rss.Kategorie.UNTERNEHMEN),
            )
        }
        return Rss.joinTogether(listOf(roh), jetzt, ARCHIV_TAGE)
    }

    fun toCountryNews(e: Rss.Eintrag) = LaenderZusatz.Meldung(e.titel, e.link, e.zeit, e.herausgeber)

    // The title names a security from the portfolio (terms from Wichtig.portfolioSearchTerms).
    fun affectsPortfolio(titel: String, begriffe: List<String>): Boolean = begriffe.any { Wichtig.isWordMatch(titel, it) }

    // Headlines on the securities of a watchlist: like the portfolio, only with the names and tickers of the list.
    fun listForSymbols(alle: List<Rss.Eintrag>, jeWert: List<Rss.Eintrag>, symbole: List<String>, namen: List<String>, jetzt: Long, tage: Int = ARCHIV_TAGE): List<Rss.Eintrag> =
        portfolioNewsList(alle, jeWert, Wichtig.portfolioSearchTerms(namen, symbole), jetzt, tage)

    // The securities of the list that the headline names (order of the list), for the colored tickers on the row.
    fun mentionedHoldings(titel: String, symbole: List<String>, namen: List<String>): List<String> =
        symbole.filterIndexed { k, s -> affectsPortfolio(titel, Wichtig.portfolioSearchTerms(listOf(namen.getOrElse(k) { "" }), listOf(s))) }

    // Headlines on the portfolio: those of the list that name a portfolio security, plus the news per security; newest first.
    fun portfolioNewsList(alle: List<Rss.Eintrag>, jeWert: List<Rss.Eintrag>, begriffe: List<String>, jetzt: Long, tage: Int = ARCHIV_TAGE): List<Rss.Eintrag> =
        Rss.joinTogether(listOf(alle.filter { affectsPortfolio(it.titel, begriffe) }, jeWert), jetzt, tage)
}
