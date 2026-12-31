package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Crypto Fear & Greed Index from alternative.me over the whole period (daily from 01.02.2018): archive from the data bundle
// (assets/indikatoren/krypto_fng.json, tools/historie/holen.py krypto), at the user's side the days after it are added. From that
// the history over all years and the classification „tiefster Stand seit …“.
object KryptoArchiv {

    const val DATEI = "indikatoren/krypto_fng.json"

    private const val TAG_MS = 86_400_000L

    // The app does not load more days afterwards; if the archive is older, there is no classification
    const val MAX_TAGE = 1500

    // Archive as (time in ms, value), oldest first. The file holds the first day (ab) and one value per day (null: missing).
    fun readFrom(text: String): List<Pair<Long, Double>> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val ab = java.time.LocalDate.parse(o["ab"]!!.jsonPrimitive.content).toEpochDay()
        o["w"]!!.jsonArray.mapIndexedNotNull { i, e -> e.jsonPrimitive.contentOrNull?.toDoubleOrNull()?.let { (ab + i) * TAG_MS to it } }
    }.getOrDefault(emptyList())

    val datei: List<Pair<Long, Double>> by lazy {
        runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrDefault(emptyList())
    }

    // This many days the query must cover so that it connects to the archive (at least 31 for the month comparison)
    fun fetchLimit(jetzt: Long, archiv: List<Pair<Long, Double>> = datei): Int {
        val ende = archiv.lastOrNull()?.first ?: return 31
        return ((jetzt - ende) / TAG_MS + 3).toInt().coerceIn(31, MAX_TAGE)
    }

    // Archive and loaded days as one series (one value per day, loaded ones apply); null if days are missing between the two
    // or there is no archive.
    fun seriesOf(archiv: List<Pair<Long, Double>>, geladen: List<Pair<Long, Double>>): List<Pair<Long, Double>>? {
        if (archiv.isEmpty()) return null
        if (geladen.isEmpty()) return archiv
        val neu = geladen.map { it.first / TAG_MS to it.second }.sortedBy { it.first }
        val ende = archiv.last().first / TAG_MS
        if (neu.first().first > ende + 1) return null
        val erster = neu.first().first
        return archiv.filter { it.first / TAG_MS < erster } + neu.distinctBy { it.first }.map { it.first * TAG_MS to it.second }
    }

    // „Hoechster (tiefster) Stand seit …“ over the whole series
    fun seit(reihe: List<Pair<Long, Double>>?): StandSeit.Ergebnis? = reihe?.let { StandSeit.verify(it, vollstaendig = true) }
}
