package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Balance sheet quality for the stock finder (5.92): annual financial statements of all securities of a market, stored on the device
// for 30 days, from them Piotroski F-score, Altman Z zone and balance sheet traffic light as on the security page. Pure calculation,
// fetch and file are in AktienfinderAbruf.kt.
object FinderBilanz {

    // annual financial statements change once a year: valid for 30 days. If Yahoo has none, it is asked again after 7 days.
    const val GUELTIG_MS = 30 * 86_400_000L
    const val LEER_MS = 7 * 86_400_000L

    // for Piotroski the last three years suffice (total assets at the start of the previous year), Altman needs only the last.
    // [0.77] Market power reads margins and returns from up to four years; stored entries with three remain valid.
    const val JAHRE = 4

    // a stored fetch: time and years (empty if Yahoo has none).
    @Serializable
    data class Eintrag(val t: Long, val j: List<Qualitaet.Jahr> = emptyList(), val f: Int = 0)

    // [0.78] version of the fetched fields: from 1 with property, plant and equipment, debt and cash (selection grid). Older entries
    // remain valid for F-score and Altman and are fetched later.
    const val FELDSTAND = 1

    // [0.90] version 2: the fetch requested inventories, other current assets, gross property, plant and equipment and marketing costs (Montier C,
    // Mohanram G). Older entries stay valid for everything else; the new scores are missing there until the next fetch.
    const val SCORE_STAND = 2

    fun currentOne(e: Eintrag, jetzt: Long): Boolean = validated(e, jetzt) && (e.j.isEmpty() || e.f >= FELDSTAND)

    @Serializable
    data class Datei(val eintraege: Map<String, Eintrag> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // valid as long as younger than 30 days (without years 7 days); a time in the future (misset clock) is not valid.
    fun validated(e: Eintrag, jetzt: Long): Boolean {
        val alter = jetzt - e.t
        return alter >= 0 && alter < if (e.j.isEmpty()) LEER_MS else GUELTIG_MS
    }

    fun entryFor(jahre: List<Qualitaet.Jahr>, jetzt: Long): Eintrag = Eintrag(jetzt, jahre.takeLast(JAHRE), SCORE_STAND)

    fun readFrom(text: String): Map<String, Eintrag> =
        runCatching { json.decodeFromString(Datei.serializer(), text).eintraege }.getOrDefault(emptyMap())

    // only valid entries go into the file so that it does not grow over time.
    fun writeOut(eintraege: Map<String, Eintrag>, jetzt: Long): String =
        json.encodeToString(Datei.serializer(), Datei(eintraege.filterValues { validated(it, jetzt) }))

    // result per security: F-score extrapolated to nine checks (null with fewer than six checkable ones), Altman zone
    // and the balance sheet traffic light with its reasons.
    data class Werte(val fScore: Double?, val zone: Qualitaet.Zone?, val bilanz: Bewertungsblick.Bilanz?, val altmanZ: Double? = null)

    // boersenwert in the reporting currency; without it only Altman is missing for manufacturers. fassung null: without Altman.
    fun valuesOf(jahre: List<Qualitaet.Jahr>, boersenwert: Double?, fassung: Qualitaet.Fassung? = Qualitaet.Fassung.HERSTELLER): Werte? {
        if (jahre.isEmpty()) return null
        val f = Qualitaet.piotroski(jahre)
        val fScore = f?.takeIf { Qualitaet.levelOf(it) != null }?.let { it.score * 9.0 / it.geprueft }
        val z = fassung?.let { Qualitaet.altman(jahre.last(), boersenwert, it) }
        val bilanz = Bewertungsblick.balanceOf(f, z)
        if (fScore == null && z == null) return null
        return Werte(fScore, z?.zone, bilanz, z?.z)
    }
}
