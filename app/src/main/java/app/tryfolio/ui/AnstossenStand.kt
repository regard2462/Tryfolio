package app.tryfolio.ui

import app.tryfolio.i18n.S
import java.time.LocalDate

// Collection point „Selbst anstoßen“: everything that is only there after the person has loaded or read it in themselves or
// fetched it in the browser. Here is only the logic of the states; the page is ConnectSourcesScreen.
object Anstossen {

    // Route of the page
    const val ROUTE = "anstossen"

    // Addresses of the sources that exist only in the browser (list „Nur zum Ansehen“ in the self-fetch, cards of the security page)
    const val LME_BERICHT = "https://www.lme.com/en/market-data/reports-and-data/warehouse-and-stocks-reports/stocks-summary"
    const val FBX = "https://www.freightos.com/enterprise/terminal/freightos-baltic-index-global-container-pricing-index/"
    const val BALTIC = "https://www.balticexchange.com/en/index.html"
    const val FINRA_MARGIN = "https://www.finra.org/rules-guidance/key-topics/margin-accounts/margin-statistics"

    enum class Gruppe { LADEN, DATEIEN, BROWSER }

    enum class Eintrag(val gruppe: Gruppe) {
        MELDUNGEN(Gruppe.LADEN), KONGRESS(Gruppe.LADEN), FINDER(Gruppe.LADEN), RADAR(Gruppe.LADEN), RUECKBLICK(Gruppe.LADEN),
        REGISTER(Gruppe.DATEIEN), LME_DATEI(Gruppe.DATEIEN), COMEX_DATEI(Gruppe.DATEIEN), DEPOT(Gruppe.DATEIEN), POSITION(Gruppe.DATEIEN),
        // The individual browser pages are in the self-fetch under „Nur zum Ansehen“
        SELBSTABRUF(Gruppe.BROWSER),
    }

    fun listEntries(g: Gruppe): List<Eintrag> = Eintrag.entries.filter { it.gruppe == g }

    // State of an entry; Keiner means: there is nothing to report, the row shows only the name.
    sealed interface Stand {
        data object Keiner : Stand
        data object Nie : Stand
        data object KeineDatei : Stand
        data object Alle : Stand
        data object Heute : Stand
        data object HeuteNie : Stand
        data class Laeuft(val prozent: Int?) : Stand
        data class Am(val ms: Long) : Stand
        data class Bis(val ms: Long) : Stand
        data class Monate(val n: Int) : Stand
        data class Offen(val n: Int) : Stand
    }

    // Text per state; datum formats a time in milliseconds.
    fun text(s: Stand, datum: (Long) -> String): String = when (s) {
        Stand.Keiner -> ""
        Stand.Nie -> S.anNie
        Stand.KeineDatei -> S.anKeineDatei
        Stand.Alle -> S.anAlle
        Stand.Heute -> S.anHeute
        Stand.HeuteNie -> S.anHeuteNie
        is Stand.Laeuft -> S.anRunning(s.prozent)
        is Stand.Am -> S.anOn(datum(s.ms))
        is Stand.Bis -> S.anUntil(datum(s.ms))
        is Stand.Monate -> S.anMonths(s.n)
        is Stand.Offen -> S.anOpen(s.n)
    }

    // Percent of a progress from 0 to 1; without a value or outside, null.
    fun percentOf(anteil: Float?): Int? = anteil?.takeIf { it in 0f..1f }?.let { (it * 100).toInt() }

    // Reports of the members of Congress: while reading is running, gelesen of gesamt counts; otherwise the number of still unread ones
    // (null as long as the index has never been loaded).
    fun messagesOf(laeuft: Boolean, gelesen: Int, gesamt: Int, offen: Int?): Stand = when {
        laeuft -> Stand.Laeuft(if (gesamt > 0) (gelesen.coerceIn(0, gesamt) * 100L / gesamt).toInt() else null)
        offen == null -> Stand.Nie
        offen <= 0 -> Stand.Alle
        else -> Stand.Offen(offen)
    }

    // Everything loaded as a whole: running (share), loaded at the time, or not yet loaded.
    fun isStageLoaded(anteil: Float?, am: Long?): Stand = when {
        anteil != null -> Stand.Laeuft(percentOf(anteil))
        am != null && am > 0 -> Stand.Am(am)
        else -> Stand.Nie
    }

    // Number of calendar months in which the read-in trading days (days since 1970) lie.
    fun monthsOf(tage: Collection<Long>): Int = tage.mapTo(HashSet()) { LocalDate.ofEpochDay(it).let { d -> d.year * 12 + d.monthValue } }.size

    fun lmeState(tage: Collection<Long>): Stand = monthsOf(tage).let { if (it == 0) Stand.KeineDatei else Stand.Monate(it) }

    // COMEX: last read-in day (days since 1970), null without a file.
    fun comexState(letzterTag: Long?): Stand = if (letzterTag == null) Stand.KeineDatei else Stand.Bis(letzterTag * 86_400_000L)

    fun lookBack(laeuft: Boolean, heuteErstellt: Boolean): Stand = when {
        laeuft -> Stand.Laeuft(null)
        heuteErstellt -> Stand.Heute
        else -> Stand.HeuteNie
    }
}
