package app.tryfolio.engine

import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import app.tryfolio.market.TruthNews

// [0.88, no. 13] Further markers in the chart: important headlines, posts by the president that name the company, and dates.
// Pure selection on already loaded data, without network and without times from the device clock: the caller supplies the day in New York
// (days since 1970) and the hour there. Collected in ui/EreignisSpurZusatz.kt.
object ChartEreignisseZusatz {

    // A news item after the close (from 16:00 New York) only takes effect on the next trading day (like BewegungsGrund).
    const val NACH_SCHLUSS = 16

    // At most this many headlines and posts as markers, newest first; more makes the track unreadable.
    const val MAX_NEWS = 40
    const val MAX_TRUMP = 30

    class Meldung(val tag: Long, val stunde: Int, val titel: String, val quelle: String, val link: String?, val punkte: Int)

    private fun knownFor(tag: Long, stunde: Int): Long = tag + if (stunde >= NACH_SCHLUSS) 1L else 0L

    // Headlines from the threshold (Wichtig.SCHWELLE), per day only the one with the most points (same points: the newer one). The title
    // of the marker is the type (short), the headline is below it as an addition.
    fun messagesFor(l: List<Meldung>, schwelle: Int, titel: String, max: Int = MAX_NEWS): List<Ereignis> =
        l.filter { it.punkte >= schwelle && it.titel.isNotBlank() }
            .groupBy { it.tag }.values
            .map { tag -> tag.maxWithOrNull(compareBy<Meldung> { it.punkte }.thenBy { it.stunde })!! }
            .sortedByDescending { it.tag }.take(max)
            .map { Ereignis(it.tag, Art.NEWS, titel, it.titel, it.quelle, it.link, bekannt = knownFor(it.tag, it.stunde)) }

    // A future date (after the day of the selected candle): the sheet shows it under "Kommende Termine" (upcoming dates) and not
    // under the events of the candle date.
    fun isComingUp(e: Ereignis, kerzenTag: Long): Boolean = e.art == Art.TERMIN && e.tag > kerzenTag

    class Beitrag(val tag: Long, val stunde: Int, val text: String, val link: String?)

    // The symbol without exchange suffix (SAP.DE becomes SAP, BRK-B stays), only 1 to 5 letters; otherwise null.
    fun tickerForPosts(symbol: String): String? =
        symbol.trim().uppercase().substringBefore('.').takeIf { Regex("[A-Z]{1,5}(-[A-Z])?").matches(it) }

    // Whether a post names the company: its name (only names known to TruthNews.companiesOf(): stocks of the large US indices) or its
    // symbol with a dollar sign. Market reference and exclusions (election endorsements, persons of the same name) are defined by TruthNews.themen.
    fun mentionsCompany(text: String, name: String?, kuerzel: String?, firmen: List<String>): Boolean {
        val n = name?.trim()?.takeIf { it in firmen }
        val themen = TruthNews.topicsOf(text, if (n != null) listOf(n) else emptyList())
        return (n != null && "firma:$n" in themen) || (kuerzel != null && "firma:$kuerzel" in themen)
    }

    // Posts that name the company; per day the newest, at most max. zusatz: first sentence of the post.
    fun trumpPosts(l: List<Beitrag>, titel: String, quelle: String, nennt: (String) -> Boolean, max: Int = MAX_TRUMP): List<Ereignis> =
        l.filter { it.text.isNotBlank() && nennt(it.text) }
            .groupBy { it.tag }.values.map { tag -> tag.maxByOrNull { it.stunde }!! }
            .sortedByDescending { it.tag }.take(max)
            .map { Ereignis(it.tag, Art.TRUMP, titel, TruthNews.deriveHeadline(it.text), quelle, it.link, bekannt = knownFor(it.tag, it.stunde)) }
}
