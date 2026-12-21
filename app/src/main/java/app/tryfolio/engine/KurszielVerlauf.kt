package app.tryfolio.engine

import app.tryfolio.engine.Analystenbilanz.Urteil
import java.time.LocalDate
import java.time.ZoneOffset

// [0812, points 10 and 14] Mean price target of the houses at fixed reference dates and the ratings per house. Per house the
// most recent price target counts that was at most twelve months old on the reference date. Houses with different spellings (JP Morgan,
// JPMorgan) are merged via HausListe. Pure calculation on the ratings Yahoo delivers (only as far as the data reaches).
object KurszielVerlauf {

    // One reference date: monateZurueck 0 = today, mittel in the currency of the targets, anzahl = houses with a target
    data class Stand(val monateZurueck: Int, val mittel: Double, val anzahl: Int)

    val VERSATZ: List<Int> = listOf(0, 3, 6, 12)
    const val MIN_HAEUSER = 2
    private const val ALTER_TAGE = 365L
    private const val TAG_MS = 86_400_000L

    // Key of a house: entry of the list, otherwise the cleaned name
    fun houseKeys(name: String): String = HausListe.findMatch(name)?.name ?: AnalystenHalter.coreOf(name).ifBlank { name.trim().lowercase() }

    // Display name of a house: entry of the list, otherwise the source's name
    fun researchHouseName(name: String): String = HausListe.findMatch(name)?.name ?: name.trim()

    private fun periodEndMs(tag: LocalDate): Long = tag.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    // Reference date: today at 0, otherwise the end of the month that lies this many months back.
    private fun referenceDay(heute: LocalDate, m: Int): LocalDate =
        if (m == 0) heute else heute.minusMonths(m.toLong()).let { it.withDayOfMonth(it.lengthOfMonth()) }

    fun cumulativeLevels(urteile: List<Urteil>, heute: LocalDate, versatz: List<Int> = VERSATZ): List<Stand> {
        val mitZiel = urteile.filter { it.ziel > 0 && it.zeit > 0 }
        if (mitZiel.isEmpty()) return emptyList()
        val jeHaus = mitZiel.groupBy { houseKeys(it.haus) }
        return versatz.mapNotNull { m ->
            val ende = periodEndMs(referenceDay(heute, m))
            val ziele = jeHaus.values.mapNotNull { l ->
                l.filter { it.zeit < ende && it.zeit >= ende - ALTER_TAGE * TAG_MS }.maxByOrNull { it.zeit }?.ziel
            }
            if (ziele.size < MIN_HAEUSER) null else Stand(m, ziele.average(), ziele.size)
        }
    }

    // Ratings per house, the house with the most recent rating first, per house the newest first.
    fun ratingsByFirm(urteile: List<Urteil>): List<Pair<String, List<Urteil>>> =
        urteile.filter { it.haus.isNotBlank() }.groupBy { houseKeys(it.haus) }.values
            .map { l -> researchHouseName(l.first().haus) to l.sortedByDescending { it.zeit } }
            .sortedByDescending { it.second.first().zeit }
}
