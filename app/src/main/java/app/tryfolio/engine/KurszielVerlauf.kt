package app.tryfolio.engine

import app.tryfolio.engine.Analystenbilanz.Urteil
import java.time.LocalDate
import java.time.ZoneOffset

// [0812, Punkte 10 und 14] Mittleres Kursziel der Haeuser zu festen Stichtagen und die Urteile je Haus. Je Haus zaehlt das
// juengste Kursziel, das zum Stichtag hoechstens zwoelf Monate alt war. Haeuser mit verschiedenen Schreibweisen (JP Morgan,
// JPMorgan) fallen ueber HausListe zusammen. Reine Rechnung auf den Urteilen, die Yahoo liefert (nur so weit, wie die Daten reichen).
object KurszielVerlauf {

    // Ein Stichtag: monateZurueck 0 = heute, mittel in der Waehrung der Ziele, anzahl = Haeuser mit Ziel
    data class Stand(val monateZurueck: Int, val mittel: Double, val anzahl: Int)

    val VERSATZ: List<Int> = listOf(0, 3, 6, 12)
    const val MIN_HAEUSER = 2
    private const val ALTER_TAGE = 365L
    private const val TAG_MS = 86_400_000L

    // Schluessel eines Hauses: Eintrag der Liste, sonst der bereinigte Name
    fun hausSchluessel(name: String): String = HausListe.finde(name)?.name ?: AnalystenHalter.kern(name).ifBlank { name.trim().lowercase() }

    // Anzeigename eines Hauses: Eintrag der Liste, sonst der Name der Quelle
    fun hausName(name: String): String = HausListe.finde(name)?.name ?: name.trim()

    private fun endeMs(tag: LocalDate): Long = tag.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    // Stichtag: heute bei 0, sonst das Ende des Monats, der so viele Monate zurueckliegt.
    private fun stichtag(heute: LocalDate, m: Int): LocalDate =
        if (m == 0) heute else heute.minusMonths(m.toLong()).let { it.withDayOfMonth(it.lengthOfMonth()) }

    fun staende(urteile: List<Urteil>, heute: LocalDate, versatz: List<Int> = VERSATZ): List<Stand> {
        val mitZiel = urteile.filter { it.ziel > 0 && it.zeit > 0 }
        if (mitZiel.isEmpty()) return emptyList()
        val jeHaus = mitZiel.groupBy { hausSchluessel(it.haus) }
        return versatz.mapNotNull { m ->
            val ende = endeMs(stichtag(heute, m))
            val ziele = jeHaus.values.mapNotNull { l ->
                l.filter { it.zeit < ende && it.zeit >= ende - ALTER_TAGE * TAG_MS }.maxByOrNull { it.zeit }?.ziel
            }
            if (ziele.size < MIN_HAEUSER) null else Stand(m, ziele.average(), ziele.size)
        }
    }

    // Urteile je Haus, das Haus mit dem juengsten Urteil zuerst, je Haus die neuesten zuerst.
    fun nachHaus(urteile: List<Urteil>): List<Pair<String, List<Urteil>>> =
        urteile.filter { it.haus.isNotBlank() }.groupBy { hausSchluessel(it.haus) }.values
            .map { l -> hausName(l.first().haus) to l.sortedByDescending { it.zeit } }
            .sortedByDescending { it.second.first().zeit }
}
