package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Bestand
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// [Grosses Ganzes 0.73] Notification "Betrifft dein Depot": an event from the influence directory (a bottleneck with a decline
// against the previous year, an area of tension with significantly more reports) that hits securities in the portfolio. At most one a day,
// each event at most once in 30 days, and only with a documented connection: the security must be named in the list of the
// entity (not only affected through its industry) and be in the portfolio.
object WeltMeldung {
    const val SPANNUNG_MIN = 2.0
    const val SPERRE_TAGE = 30L
    const val MAX_NAMEN = 3

    // staerke: comparison number of the events (1 = just noticeable); wert: deviation in percent or factor
    class Ereignis(val groesse: String, val typ: Einflussverzeichnis.Typ, val wert: Double, val staerke: Double)

    class Meldung(val ereignis: Ereignis, val namen: List<String>, val rest: Int)

    // tag: day of the last notification; ids: day of the last notification per event
    @Serializable
    class Gemerkt(@SerialName("tag") val tag: Long = 0L, @SerialName("ids") val ids: Map<String, Long> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }
    fun writeOut(g: Gemerkt): String = json.encodeToString(Gemerkt.serializer(), g)
    fun readFrom(text: String): Gemerkt? = runCatching { json.decodeFromString(Gemerkt.serializer(), text) }.getOrNull()

    // Notable events, strongest first
    fun eventList(u: Engpaesse.Uebersicht?, spannungen: Map<String, Spannungen.Wert>): List<Ereignis> {
        val aus = ArrayList<Ereignis>()
        if (u != null) for ((stelle, lage) in Engpaesse.sortiert(u)) {
            val abw = lage.abw ?: continue
            if (abw <= Engpaesse.STOERUNG_PROZENT && (lage.vn ?: 0.0) >= Engpaesse.MIND_VORJAHR) {
                aus += Ereignis("engpass:" + stelle.id, Einflussverzeichnis.Typ.ENGPASS, abw, abw / Engpaesse.STOERUNG_PROZENT)
            }
        }
        for ((id, w) in spannungen) if (w.faktor >= SPANNUNG_MIN) {
            aus += Ereignis("spannung:$id", Einflussverzeichnis.Typ.SPANNUNG, w.faktor, w.faktor / SPANNUNG_MIN)
        }
        return aus.sortedByDescending { it.staerke }
    }

    // The alert of the day or null (already notified today, event notified too recently, no named security in the portfolio)
    fun pickFrom(i: Einflussverzeichnis.Index, ereignisse: List<Ereignis>, depot: List<Bestand>, gemerkt: Gemerkt, heute: Long): Meldung? {
        if (gemerkt.tag == heute) return null
        for (e in ereignisse) {
            val zuletzt = gemerkt.ids[e.groesse]
            if (zuletzt != null && heute - zuletzt < SPERRE_TAGE) continue
            val treffer = Einflussverzeichnis.affectsPortfolio(i, e.groesse, depot.filter { it.gewicht > 0 }, heute)
                .filter { it.kante.ziel.art == Einflussverzeichnis.ZielArt.WERT }
            if (treffer.isEmpty()) continue
            return Meldung(e, treffer.take(MAX_NAMEN).map { it.bestand.name }, (treffer.size - MAX_NAMEN).coerceAtLeast(0))
        }
        return null
    }

    // [0.75] Assessments through which bottlenecks and areas of tension now reach named securities in the portfolio only as expired
    // (count, latest expiry in days since 1970). No notification comes for them anymore; the settings say so.
    fun isHiddenByAge(i: Einflussverzeichnis.Index, depot: List<Bestand>, heute: Long): Pair<Int, Long>? =
        Einflussverzeichnis.isExpired(i, depot.filter { it.gewicht > 0 }.map { it.wert }, heute) { k ->
            k.ziel.art == Einflussverzeichnis.ZielArt.WERT &&
                i.groessen[k.groesse]?.typ.let { it == Einflussverzeichnis.Typ.ENGPASS || it == Einflussverzeichnis.Typ.SPANNUNG }
        }

    // State after an alert; old entries (older than the lock) drop out
    fun rememberIt(g: Gemerkt, m: Meldung, heute: Long): Gemerkt =
        Gemerkt(heute, g.ids.filterValues { heute - it < SPERRE_TAGE } + (m.ereignis.groesse to heute))
}
