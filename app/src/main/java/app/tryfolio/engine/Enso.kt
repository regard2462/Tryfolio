package app.tryfolio.engine

import kotlinx.serialization.Serializable

// ENSO (El Nino and La Nina) per NOAA's Climate Prediction Center: status from the monthly discussion
// (ensodisc.shtml) and the index RONI (relative Oceanic Nino Index, three-month mean of the sea temperature in the
// Nino 3.4 region against the average of all tropical oceans) from RONI.ascii.txt. Both cached for a week.
object Enso {
    const val ADRESSE_STATUS = "https://www.cpc.ncep.noaa.gov/products/analysis_monitoring/enso_advisory/ensodisc.shtml"
    const val ADRESSE_INDEX = "https://www.cpc.ncep.noaa.gov/data/indices/RONI.ascii.txt"
    const val GUELTIG_MS = 7 * 24 * 3_600_000L
    // NOAA: an event begins at a three-month index from +0.5 or below -0.5 degrees; from 1.5 strong, from 2.0 very strong
    const val SCHWELLE = 0.5
    const val STARK = 1.5
    const val SEHR_STARK = 2.0

    // Securities to tap below the section: coffee, cocoa, sugar, wheat, corn, agricultural traders and fertilizers (only if in the catalog)
    val WERTE = listOf("KC=F", "CC=F", "SB=F", "ZW=F", "ZC=F", "ADM", "BG", "MOS", "CF", "YAR.OL")

    // Typical price effect per phase on commodities (pattern of earlier events per NOAA, FAO and USDA): schluessel
    // for name and reason in the texts, richtung +1 price rather higher, -1 rather lower.
    class Wirkung(val schluessel: String, val richtung: Int)

    val WIRKUNG_NINO = listOf(
        Wirkung("palmoel", 1), Wirkung("zucker", 1), Wirkung("kakao", 1), Wirkung("kaffee", 1), Wirkung("reis", 1),
        Wirkung("weizen", 1), Wirkung("soja", -1), Wirkung("erdgas", -1),
    )
    val WIRKUNG_NINA = listOf(
        Wirkung("soja", 1), Wirkung("mais", 1), Wirkung("weizen", 1), Wirkung("erdgas", 1), Wirkung("kohle", 1),
    )

    // +1 El Nino (ongoing or possible), -1 La Nina, 0 neutral or unknown
    fun phase(zustand: String?): Int = when (zustand) {
        Zustand.EL_NINO_ADVISORY.name, Zustand.EL_NINO_WATCH.name -> 1
        Zustand.LA_NINA_ADVISORY.name, Zustand.LA_NINA_WATCH.name -> -1
        else -> 0
    }

    enum class Zustand { EL_NINO_ADVISORY, EL_NINO_WATCH, LA_NINA_ADVISORY, LA_NINA_WATCH, NEUTRAL, UNBEKANNT }

    @Serializable
    class Status(val abgerufen: Long, val zustand: String)

    // saison: three-month abbreviation like "ASO"; jahr: year of the middle month
    @Serializable
    class Punkt(val saison: String, val jahr: Int, val wert: Double)

    @Serializable
    // lang: all three-month values since 1970 (for measuring the historical reaction)
    class Index(val abgerufen: Long, val punkte: List<Punkt>, val lang: List<Punkt> = emptyList())

    private fun toPlainText(s: String): String =
        s.replace("&ntilde;", "n").replace("&Ntilde;", "N").replace("&nbsp;", " ").replace("&#37;", "%").replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ").trim()

    // Page of the discussion: line after „ENSO Alert System Status“ up to the summary
    fun parseEnsoStatus(html: String, jetzt: Long): Status? = runCatching {
        val i = html.indexOf("ENSO Alert System Status")
        if (i < 0) return null
        val kopf = toPlainText(html.substring(i, minOf(html.length, i + 700))).lowercase()
        val nach = kopf.substringAfter("status:", kopf).substringBefore("synopsis")
        val nino = "el nino" in nach
        val nina = "la nina" in nach
        val z = when {
            nino && "advisory" in nach -> Zustand.EL_NINO_ADVISORY
            nino && "watch" in nach -> Zustand.EL_NINO_WATCH
            nina && "advisory" in nach -> Zustand.LA_NINA_ADVISORY
            nina && "watch" in nach -> Zustand.LA_NINA_WATCH
            "neutral" in nach || "not active" in nach -> Zustand.NEUTRAL
            else -> return null
        }
        Status(jetzt, z.name)
    }.getOrNull()

    // RONI.ascii.txt: header line „SEAS   YR  ANOM“, then per line season, year, value; the last 24 three-month values
    fun parseEnsoIndex(text: String, jetzt: Long): Index? = runCatching {
        val alle = ArrayList<Punkt>()
        for (z in text.lineSequence()) {
            val t = z.trim().split(Regex("\\s+"))
            if (t.size < 3) continue
            val j = t[1].toIntOrNull() ?: continue
            val w = t[2].toDoubleOrNull() ?: continue
            if (t[0].length == 3) alle += Punkt(t[0], j, w)
        }
        if (alle.isEmpty()) null else Index(jetzt, alle.takeLast(24), alle.filter { it.jahr >= 1970 })
    }.getOrNull()

    // Strength of a value: 0 neutral, 1 weak, 2 moderate, 3 strong, 4 very strong; sign negative for La Nina
    fun strengthOf(w: Double): Int {
        val a = kotlin.math.abs(w)
        val s = when {
            a >= SEHR_STARK -> 4
            a >= STARK -> 3
            a >= 1.0 -> 2
            a >= SCHWELLE -> 1
            else -> 0
        }
        return if (w < 0) -s else s
    }
}
