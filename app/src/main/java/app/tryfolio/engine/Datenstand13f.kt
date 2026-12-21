package app.tryfolio.engine

import app.tryfolio.market.Investoren
import java.time.LocalDate

// [0.81] Maintenance of the investor holdings (13F) on the device, pure computation without network: when an investor is outdated (filing
// deadline of the quarter passed, state older), whom the app queries when (followed and opened ones immediately, the others staggered, each investor
// at most once per day) and which state applies (the more recent; on a tie the signed bundle).
object Datenstand13f {

    // Filing deadline of a 13F: 45 days after quarter end.
    const val MELDEFRIST_TAGE = 45L

    // At most two requests per second to the SEC.
    const val MIN_ABSTAND_MS = 500L

    // Pause between two investors in the background
    const val PAUSE_ANLEGER_MS = 2_000L

    // At most this often per investor: followed and opened ones once a day, the others every three days (whoever has filed nothing
    // after the deadline is not asked daily).
    const val ABSTAND_GEFOLGT_TAGE = 1L
    const val ABSTAND_SONST_TAGE = 3L

    // Most recent quarter end whose filing deadline has passed (on the day itself it counts as passed, like Runde10c.dueQuarters).
    fun dueReferenceDate(jetzt: Long): LocalDate {
        val heute = LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L))
        var ende = LocalDate.of(heute.year, 12, 31)
        while (ende.plusDays(MELDEFRIST_TAGE) > heute) ende = ende.minusMonths(3).let { LocalDate.of(it.year, it.monthValue, 1).plusMonths(1).minusDays(1) }
        return ende
    }

    // Is an investor's state older than the due quarter? Without a state: yes.
    fun isOutdated(stichtag: String?, faellig: LocalDate): Boolean {
        val tag = runCatching { LocalDate.parse(stichtag!!.trim()) }.getOrNull() ?: return true
        return tag < faellig
    }

    data class Fonds(val id: String, val stichtag: String?)

    // sofort: opened investor and followed ones; spaeter: the others, oldest state first (staggered in the background)
    class Plan(val sofort: List<String>, val spaeter: List<String>) {
        val alle: List<String> get() = sofort + spaeter
    }

    // Who is queried now. geprueft: per investor the day (YYYY-MM-DD) of the last query. erzwingen (button „Jetzt pruefen“):
    // the waiting time for investors not followed is dropped; an investor is still queried at most once a day.
    fun planOf(
        fonds: List<Fonds>, gefolgt: Set<String>, geoeffnet: String?, geprueft: Map<String, String>, heute: LocalDate, faellig: LocalDate,
        erzwingen: Boolean = false,
    ): Plan {
        fun mayPostNotifications(f: Fonds): Boolean {
            if (f.id in app.tryfolio.market.Edgar13f.GESCHUETZT) return false
            if (!isOutdated(f.stichtag, faellig)) return false
            val zuletzt = runCatching { LocalDate.parse(geprueft[f.id]!!) }.getOrNull() ?: return true
            val abstand = heute.toEpochDay() - zuletzt.toEpochDay()
            if (erzwingen) return abstand >= ABSTAND_GEFOLGT_TAGE
            return abstand >= if (f.id in gefolgt || f.id == geoeffnet) ABSTAND_GEFOLGT_TAGE else ABSTAND_SONST_TAGE
        }
        val kandidaten = fonds.filter { mayPostNotifications(it) }
        val vorn = kandidaten.filter { it.id == geoeffnet || it.id in gefolgt }
            .sortedWith(compareByDescending<Fonds> { it.id == geoeffnet }.thenBy { it.stichtag.orEmpty() }.thenBy { it.id })
        val rest = kandidaten.filter { it !in vorn }.sortedWith(compareBy<Fonds> { it.stichtag.orEmpty() }.thenBy { it.id })
        return Plan(vorn.map { it.id }, rest.map { it.id })
    }

    // Which state applies: the one with the more recent reporting date; on a tie the signed bundle. Names, company, style and identifiers
    // always come from the bundle.
    fun newerInvestor(buendel: Investoren.Investor, selbst: Investoren.Investor?): Investoren.Investor {
        if (selbst == null) return buendel
        val b = buendel.aktuell?.stichtag.orEmpty()
        val s = selbst.aktuell?.stichtag.orEmpty()
        return if (s > b) buendel.copy(quartale = selbst.quartale) else buendel
    }

    // List for the app: per investor of the bundle the more recent state.
    fun joinTogether(buendel: List<Investoren.Investor>, selbst: Map<String, Investoren.Investor>): List<Investoren.Investor> =
        if (selbst.isEmpty()) buendel else buendel.map { newerInvestor(it, selbst[it.id]) }

    // Self-fetched states that the bundle has meanwhile caught up with are dropped.
    fun tidyUp(buendel: List<Investoren.Investor>, selbst: Map<String, Investoren.Investor>): Map<String, Investoren.Investor> {
        val ids = buendel.associateBy { it.id }
        return selbst.filter { (id, s) ->
            val b = ids[id] ?: return@filter false
            s.aktuell?.stichtag.orEmpty() > b.aktuell?.stichtag.orEmpty()
        }
    }

    // Spacing between requests: naechster returns how long to wait before the next request and reserves it.
    class Takt(private val abstandMs: Long = MIN_ABSTAND_MS) {
        private var frei = 0L

        @Synchronized
        fun nextOne(jetzt: Long): Long {
            val start = maxOf(jetzt, frei)
            frei = start + abstandMs
            return start - jetzt
        }
    }

    // Lines of the file pflege13f.txt: header line "lauf=<ms>", then "<id>=<JJJJ-MM-TT>" per investor.
    data class Merk(val lauf: Long, val geprueft: Map<String, String>)

    fun parseNotes(text: String?): Merk {
        var lauf = 0L
        val je = LinkedHashMap<String, String>()
        text.orEmpty().lines().forEach { z ->
            val i = z.indexOf('=')
            if (i <= 0) return@forEach
            val k = z.substring(0, i).trim()
            val v = z.substring(i + 1).trim()
            if (k == "lauf") lauf = v.toLongOrNull() ?: 0L else if (v.length == 10) je[k] = v
        }
        return Merk(lauf, je)
    }

    fun notesText(m: Merk): String = "lauf=${m.lauf}\n" + m.geprueft.entries.joinToString("") { "${it.key}=${it.value}\n" }
}
