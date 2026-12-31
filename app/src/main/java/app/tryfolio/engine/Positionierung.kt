package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Positioning in the futures markets (since 5.8): Commitments of Traders of the U.S. Commodity Futures Trading Commission
// (CFTC), weekly, public domain, without login. Shown is the net position of large speculators (non-commercials)
// in percent of open interest and where it stands compared with the last three years (COT index 0 to 100).
// Since 0.78 with the whole archive from 1986 (assets/indikatoren/cot_archiv.json, tools/historie/holen.py cot) and all
// markets the app otherwise shows (indices, bonds, currencies, metals, energy, agriculture, Bitcoin): rank in the whole
// history and „so stark netto long wie seit …“ (as strongly net long as since …). For the user only the weeks after the archive are added.
object Positionierung {
    // Key and CFTC code of the contract (order of display; the same list is in tools/historie/holen.py).
    val MAERKTE = listOf(
        "sp500" to "13874A", "nasdaq" to "209742", "gold" to "088691", "oel" to "067651",
        "euro" to "099741", "anleihen" to "043602", "bitcoin" to "133741",
        "anleihen2" to "042601", "anleihen30" to "020601",
        "yen" to "097741", "pfund" to "096742", "franken" to "092741", "kanada" to "090741", "australien" to "232741",
        "silber" to "084691", "platin" to "076651", "palladium" to "075651", "kupfer" to "085692",
        "gas" to "023651", "weizen" to "001602", "mais" to "002602", "kaffee" to "083731", "kakao" to "073732", "zucker" to "080732",
    )

    // The first markets are open, the others collapsed
    const val OFFEN = 7

    const val ARCHIV = "indikatoren/cot_archiv.json"
    const val SEITE = "https://www.cftc.gov/MarketReports/CommitmentsofTraders/index.htm"

    // Weeks for the comparison with three years (index 0 to 100 as before)
    const val DREI_JAHRE = 160

    // Without new weeks from the network the archive applies only this long (days after its last week)
    const val ARCHIV_GUELTIG_TAGE = 60

    const val QUELLE = "U.S. Commodity Futures Trading Commission, Commitments of Traders (publicreporting.cftc.gov)"

    private const val TAG_MS = 86_400_000L

    // All weeks after the day seit (YYYY-MM-DD) for several markets in one query, oldest first
    fun urlSince(codes: List<String>, seit: java.time.LocalDate): String =
        "https://publicreporting.cftc.gov/resource/6dca-aqww.json?%24where=cftc_contract_market_code%20in(" +
            codes.joinToString(",") { "%27$it%27" } + ")%20AND%20report_date_as_yyyy_mm_dd%20%3E%20%27$seit%27" +
            "&%24order=report_date_as_yyyy_mm_dd%20ASC&%24limit=5000" +
            "&%24select=cftc_contract_market_code,report_date_as_yyyy_mm_dd,open_interest_all,noncomm_positions_long_all,noncomm_positions_short_all"

    // Response of urlSince per CFTC code, oldest first
    fun parseMultiplePdfs(text: String): Map<String, List<Woche>> = runCatching {
        Json.parseToJsonElement(text).jsonArray.mapNotNull { e ->
            val code = e.jsonObject["cftc_contract_market_code"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
            val w = readFrom("[$e]").singleOrNull() ?: return@mapNotNull null
            code to w
        }.groupBy({ it.first }, { it.second }).mapValues { (_, l) -> l.distinctBy { it.tag }.sortedBy { it.tag } }
    }.getOrDefault(emptyMap())

    // Archive: per key (time in ms, net in percent of open interest), oldest first. The file holds per market
    // the first day (ab), exceptions from the weekly interval ([position, days since the previous value], otherwise 7 days) and the share in per mille.
    fun parseArchive(text: String): Map<String, List<Pair<Long, Double>>> = runCatching {
        val m = (Json.parseToJsonElement(text).jsonObject["maerkte"] ?: return emptyMap()).jsonObject
        m.mapNotNull { (k, v) ->
            val o = v.jsonObject
            val ab = o["ab"]?.jsonPrimitive?.contentOrNull?.let { runCatching { java.time.LocalDate.parse(it).toEpochDay() }.getOrNull() } ?: return@mapNotNull null
            val a = o["a"]?.jsonArray?.map { it.jsonPrimitive.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null } ?: return@mapNotNull null
            val ausnahmen = o["x"]?.jsonArray.orEmpty().mapNotNull { p ->
                val paar = p.jsonArray
                val i = paar.getOrNull(0)?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
                val d = paar.getOrNull(1)?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
                i to d
            }.toMap()
            var tag = ab
            val reihe = a.mapIndexed { i, w ->
                if (i > 0) tag += ausnahmen[i] ?: 7
                tag * TAG_MS to w / 10.0
            }
            if (reihe.isEmpty()) null else k to reihe
        }.toMap()
    }.getOrDefault(emptyMap())

    // Shipped archive, read once
    val archiv: Map<String, List<Pair<Long, Double>>> by lazy {
        runCatching { parseArchive(app.tryfolio.market.Daten.text(ARCHIV)) }.getOrDefault(emptyMap())
    }

    // Archive and new weeks together; null if there is too little or the archive without new weeks is too old.
    fun longPositioning(schluessel: String, alt: List<Pair<Long, Double>>, neu: List<Woche>, jetzt: Long): Lage? {
        val ende = alt.lastOrNull()?.first ?: Long.MIN_VALUE
        val reihe = alt + neu.filter { it.tag > ende && it.offen > 0 }.map { it.tag to it.anteil }
        if (reihe.size < 10) return null
        if (neu.isEmpty() && jetzt - reihe.last().first > ARCHIV_GUELTIG_TAGE * TAG_MS) return null
        val drei = reihe.takeLast(DREI_JAHRE)
        val werte = drei.map { it.second }
        val jetztWert = werte.last()
        val min = werte.min()
        val max = werte.max()
        val index = if (max > min) Math.round((jetztWert - min) / (max - min) * 100).toInt() else 50
        // Whole archive: complete if it comes from the file (otherwise only an excerpt)
        val voll = alt.isNotEmpty()
        return Lage(
            schluessel, jetztWert, werte[werte.size - 2], index, drei, reihe.last().first,
            rang = if (voll) StandSeit.rankOf(reihe) else null, ab = reihe.first().first,
            seit = StandSeit.verify(reihe, vollstaendig = voll), lang = if (voll) reihe else emptyList(),
        )
    }

    fun addressFrom(code: String): String =
        "https://publicreporting.cftc.gov/resource/6dca-aqww.json?cftc_contract_market_code=$code" +
            "&%24order=report_date_as_yyyy_mm_dd%20DESC&%24limit=160" +
            "&%24select=report_date_as_yyyy_mm_dd,open_interest_all,noncomm_positions_long_all,noncomm_positions_short_all"

    data class Woche(val tag: Long, val offen: Double, val lang: Double, val kurz: Double) {
        // Net position of the speculators in percent of open interest.
        val anteil: Double get() = if (offen > 0) (lang - kurz) / offen * 100 else 0.0
    }

    // Weeks from the response, oldest first.
    fun readFrom(text: String): List<Woche> = runCatching {
        Json.parseToJsonElement(text).jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            fun z(k: String) = o[k]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            val tag = o["report_date_as_yyyy_mm_dd"]?.jsonPrimitive?.contentOrNull?.take(10)
                ?.let { runCatching { java.time.LocalDate.parse(it).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull() }
                ?: return@mapNotNull null
            Woche(tag, z("open_interest_all") ?: return@mapNotNull null, z("noncomm_positions_long_all") ?: 0.0, z("noncomm_positions_short_all") ?: 0.0)
        }.sortedBy { it.tag }
    }.getOrDefault(emptyList())

    data class Lage(
        val schluessel: String,
        val anteil: Double,
        val vorwoche: Double,
        // 0: as pessimistic as never in three years, 100: as optimistic as never.
        val index: Int,
        val verlauf: List<Pair<Long, Double>>,
        val stand: Long,
        // Since 0.78 from the archive: share of all weeks since ab (percent) that were at most this high, „so stark wie seit …“ (as strong as since …)
        // and the whole series for the history (empty without archive)
        val rang: Int? = null,
        val ab: Long = 0L,
        val seit: StandSeit.Ergebnis? = null,
        val lang: List<Pair<Long, Double>> = emptyList(),
    )

    fun situationOf(schluessel: String, wochen: List<Woche>): Lage? {
        if (wochen.size < 10) return null
        val werte = wochen.map { it.anteil }
        val jetzt = werte.last()
        val min = werte.min()
        val max = werte.max()
        val index = if (max > min) Math.round((jetzt - min) / (max - min) * 100).toInt() else 50
        return Lage(schluessel, jetzt, werte[werte.size - 2], index, wochen.map { it.tag to it.anteil }, wochen.last().tag)
    }
}
