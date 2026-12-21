package app.tryfolio.engine

import app.tryfolio.market.Firmenname
import app.tryfolio.market.IpoKalender
import app.tryfolio.market.IpoKalender.Status
import java.time.LocalDate

// Overview of the IPOs (0.77): header figures, large offerings, placeholder amount of the prospectus, search text and
// name matching for the reports, months of the calendar fetch. Pure functions without UI.
object IpoUebersicht {

    // At most this many large offerings in the block; a report is searched for each of them (never more than eight).
    const val GROSSE_ANZAHL = 6

    // From this volume (dollars) on an upcoming or filed offering counts as large.
    const val GROSS_AB = 250_000_000.0

    // Period of the number „gestartet“ (started) in the header: the same as in the tab „Neu gelistet“ (newly listed, 872), so that both numbers agree.
    const val KOPF_TAGE = 75

    // Lists with more rows show the first ones and collapse the rest.
    const val ZEILEN_OFFEN = 8

    // The report stays stored this long (milliseconds).
    const val BERICHT_HALTBAR_MS = 60 * 60_000L

    private val RECHTSFORM = Regex(
        "(?i)[,\\s]+(pbc|llc|l\\.l\\.c\\.|lp|l\\.p\\.|inc\\.?|corp\\.?|corporation|ltd\\.?|limited|plc|b\\.v\\.|bv|gmbh)\\.?\\s*$",
    )

    // Company name without legal form („Acme, PBC“ becomes „Acme“), share class and listing suffix.
    fun companyCore(name: String): String {
        var s = Firmenname.cleaned(name)
        while (true) {
            val t = s.replace(RECHTSFORM, "").trim().trimEnd(',', ' ')
            if (t == s || t.isBlank()) break
            s = t
        }
        return s
    }

    // Search text of the headlines: company name in quotation marks plus IPO.
    fun nameSearchText(name: String): String = "\"" + companyCore(name) + "\" IPO"

    // The headline names the company: the core of the name is in the title as a whole word (at least three characters).
    fun doesNameMatch(titel: String, name: String): Boolean {
        val k = companyCore(name)
        if (k.length < 3) return false
        return Muster.re("(?<![\\p{L}\\p{N}])" + Regex.escape(k) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(titel)
    }

    // The most recent headline that names the company; null without a hit. Eintraege: title, link, time.
    // Headlines about date and price (first listing, start of trading, price range) take precedence as long as they are at most
    // TERMIN_TAGE older than the most recent one; otherwise the most recent wins. No date is read from them.
    fun newestRows(meldungen: List<LaenderZusatz.Meldung>, name: String): LaenderZusatz.Meldung? {
        val treffer = meldungen.filter { it.titel.isNotBlank() && it.link.startsWith("http") && doesNameMatch(it.titel, name) }
        val neueste = treffer.maxByOrNull { it.zeit } ?: return null
        return treffer.filter { mentionsDate(it.titel) && neueste.zeit - it.zeit <= TERMIN_TAGE * 86_400_000L }.maxByOrNull { it.zeit } ?: neueste
    }

    const val TERMIN_TAGE = 10

    private val TERMIN_WORT = Regex(
        "(?i)erstnotiz|handelsstart|b\u00f6rsenstart|b\u00f6rsendeb\u00fct|b\u00f6rsenpremiere|preisspanne|zeichnungsfrist|ausgabepreis|" +
            "price range|pricing|priced|prices ipo|sets terms|trading debut|market debut|first day of trading|set to list|to debut|roadshow",
    )

    // The headline is about date or price of the IPO.
    fun mentionsDate(titel: String): Boolean = TERMIN_WORT.containsMatchIn(titel)

    // Filed without a price: the source's amount is the placeholder of the prospectus (basis of the fee), not an
    // offering volume.
    fun placeholderFiling(a: IpoKalender.Angebot): Boolean = a.status == Status.EINGEREICHT && a.preis == null && a.volumen != null

    // Largest upcoming and filed offerings by volume without shell companies.
    fun largestOfferings(liste: List<IpoKalender.Angebot>, n: Int = GROSSE_ANZAHL): List<IpoKalender.Angebot> =
        liste.filter { !it.spac && (it.status == Status.ANGEKUENDIGT || it.status == Status.EINGEREICHT) && (it.volumen ?: 0.0) >= GROSS_AB }
            .sortedWith(compareByDescending<IpoKalender.Angebot> { it.volumen ?: 0.0 }.thenBy { it.name })
            .take(n)

    // Order of a list: shell companies last, otherwise large offerings first.
    fun largestFirst(liste: List<IpoKalender.Angebot>): List<IpoKalender.Angebot> =
        liste.sortedWith(compareBy<IpoKalender.Angebot> { it.spac }.thenByDescending { it.volumen ?: 0.0 }.thenBy { it.name })

    // Sum of the real volumes (without placeholders).
    fun totalVolume(liste: List<IpoKalender.Angebot>): Double =
        liste.filter { !placeholderFiling(it) }.sumOf { it.volumen ?: 0.0 }

    data class Kopf(val anstehend: Int, val eingereicht: Int, val gestartet: Int)

    // Figures in the header: upcoming, filed, started in the last 30 days (heute as day since 1970).
    fun headerOf(liste: List<IpoKalender.Angebot>, heute: Long): Kopf = Kopf(
        anstehend = liste.count { it.status == Status.ANGEKUENDIGT },
        eingereicht = liste.count { it.status == Status.EINGEREICHT },
        gestartet = liste.count { it.status == Status.PREIS && it.tag != null && it.tag >= heute - KOPF_TAGE },
    )

    // Months of the calendar fetch: the following month, the current one and the two before.
    fun fetchMonths(heute: LocalDate): List<LocalDate> = listOf(heute.plusMonths(1), heute, heute.minusMonths(1), heute.minusMonths(2))

    // Older months for the price history after the start: from the third previous month back to monate before today.
    fun reviewMonths(heute: LocalDate, monate: Int = IpoBlatt.RUECKBLICK_MONATE): List<LocalDate> = (3..monate).map { heute.minusMonths(it.toLong()) }
}
