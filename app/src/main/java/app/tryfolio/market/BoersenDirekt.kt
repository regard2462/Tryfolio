package app.tryfolio.market

import app.tryfolio.engine.BoersenfeedsMehr
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import app.tryfolio.engine.findAllSparingly

// [Globe exchanges 0.73] Benchmark indices that Yahoo does not carry, directly from the exchange (free and without registration, the addresses
// are the calls of their own websites). One source can serve several countries (BRVM: eight). Each parser delivers the
// daily change in percent and, as far as the answer provides it, the level and the date of the price. Without a readable answer
// the country stays neutral; age and merging are handled by IndexStand.
object BoersenDirekt {
    // datum null: the answer names no date, the fetch date applies
    data class Stand(val prozent: Double, val wert: Double? = null, val datum: LocalDate? = null)

    // formular: POST with form body, json: POST with JSON body (also empty); both null: GET
    class Quelle(
        val id: String, val laender: List<String>, val index: String, val url: String,
        val formular: List<Pair<String, String>>? = null, val json: String? = null,
        val max: Int = 600_000, val zeitMs: Long = 10_000L, val parse: (String) -> Stand?,
    )

    const val IMOEX_URL = "https://iss.moex.com/iss/engines/stock/markets/index/securities/IMOEX.json?iss.meta=off&iss.only=marketdata"
    const val PFTS_URL = "https://webdata.pfts.ua/sitedata/rest/en/result/lastvalues"
    private const val WIEN = "https://www.wienerborse.at/en/indices/index-values/overview/?ISIN="

    val QUELLEN: List<Quelle> = listOf(
        Quelle("moex", listOf("RU"), "IMOEX", IMOEX_URL, parse = ::moex),
        Quelle("pfts", listOf("UA"), "PFTS Index", PFTS_URL, parse = ::pfts),
        Quelle("brvm", listOf("BJ", "BF", "CI", "GW", "ML", "NE", "SN", "TG"), "BRVM Composite", "https://www.brvm.org/en/indices", parse = ::brvm),
        Quelle("psx", listOf("PK"), "KSE-100", "https://dps.psx.com.pk/", parse = ::psx),
        Quelle("dse-bd", listOf("BD"), "DSEX", "https://old.dsebd.org/", max = 1_000_000, parse = ::dsex),
        Quelle("cse-lk", listOf("LK"), "ASPI", "https://www.cse.lk/api/aspiData", formular = listOf("x" to "1"), parse = ::aspi),
        Quelle("nse-ke", listOf("KE"), "NSE All Share (NASI)", "https://www.nse.co.ke/", max = 1_000_000, parse = ::nasi),
        Quelle("bse-bg", listOf("BG"), "SOFIX", "https://www.bse-sofia.bg/en/", max = 2_500_000, parse = ::sofix),
        Quelle("zse-hr", listOf("HR"), "CROBEX", "https://zse.hr/json/WebHomeData", max = 400_000, parse = ::crobex),
        Quelle("ljse-si", listOf("SI"), "SBITOP", "https://www.ljse.si/json/WebHomeData", max = 400_000, parse = ::sbitop),
        Quelle("dse-tz", listOf("TZ"), "DSEI", "https://dse.co.tz/", max = 1_000_000, parse = ::dsei),
        Quelle("bsse-sk", listOf("SK"), "SAX", "https://www.bsse.sk/", max = 800_000, parse = ::sax),
        Quelle("kase", listOf("KZ"), "KASE Index", "https://kase.kz/en/", max = 1_000_000, parse = ::kase),
        Quelle("jse-jm", listOf("JM"), "JSE Main Index", "https://www.jamstockex.com/", max = 600_000, parse = ::jamaika),
        Quelle("bisx", listOf("BS"), "BISX All Share", "https://www.bisxbahamas.com/", max = 600_000, parse = ::bisx),
        Quelle("kse-kg", listOf("KG"), "KSE Index", "https://www.kse.kg/", max = 600_000, parse = ::kseKg),
        Quelle("mse-mk", listOf("MK"), "MBI10", "https://www.mse.mk/en/indicies/MBI10/values", max = 600_000, parse = ::mbi10),
        Quelle("bgdx", listOf("RS"), "BELEX15", "https://bgdx.rs/", max = 400_000, parse = ::belex15),
        Quelle("wien-ba", listOf("BA"), "BATX (Wiener Börse, EUR)", WIEN + "AT0000A0FSC7&ID_NOTATION=32133504", max = 800_000, parse = ::vienna),
        Quelle("wien-rs", listOf("RS"), "SRX (Wiener Börse, EUR)", WIEN + "AT0000A02WW9&ID_NOTATION=17120514", max = 800_000, parse = ::vienna),
        Quelle("ngx", listOf("NG"), "NGX All Share", "https://ngxgroup.com/wp-json/ngx-data-widgets/v1/home/indices-page?index=ASI", max = 1_500_000, zeitMs = 40_000L, parse = ::ngx),
        Quelle("sgbv", listOf("DZ"), "DZAIRINDEX", "https://www.sgbv.dz/", max = 1_500_000, parse = ::dzair),
        Quelle("gse-gh", listOf("GH"), "GSE-CI", "https://gse.com.gh/", max = 1_500_000, parse = ::gseGh),
        Quelle("bse-bw", listOf("BW"), "DCI", "https://apis.bse.co.bw/api/v1/index-chart", json = "", max = 800_000, parse = ::dciBw),
        Quelle("msm-mt", listOf("MT"), "MSE Equity Price Index", "https://www.borzamalta.com.mt/api/graph/MSE", max = 400_000, parse = ::malta),
        Quelle("latinex", listOf("PA"), "LTXSI", "https://www.latinexbolsa.com/chart/home/get/chart-W", max = 400_000, parse = ::latinex),
        Quelle("csx", listOf("KH"), "CSX Index", "https://csx.com.kh/api/v1/website/market-data/index/daily-closing-index/current-index", max = 100_000, parse = ::csx),
        Quelle("uzse", listOf("UZ"), "UPI", "https://uzse.uz/api/upi/upi/history", max = 800_000, zeitMs = 40_000L, parse = ::upi),
        Quelle("nepse", listOf("NP"), "NEPSE Index", "https://merolagani.com/Indices.aspx", max = 1_500_000, parse = ::nepse),
        Quelle("ysx", listOf("MM"), "MYANPIX", "https://ysx-mm.com/", max = 1_500_000, parse = ::myanpix),
        Quelle("bvg", listOf("EC"), "IRECU-BVG", "https://www.bolsadevaloresguayaquil.com/", max = 1_000_000, parse = ::guayaquil),
        Quelle("luse", listOf("ZM"), "LuSE All Share Index (LASI)", "https://luse.co.zm/trading/market-data/", max = 500_000, parse = ::luse),
    )

    // Country -> index (first source wins), for name and display
    fun countriesOf(): Map<String, Quelle> {
        val m = LinkedHashMap<String, Quelle>()
        for (q in QUELLEN) for (l in q.laender) m.putIfAbsent(l, q)
        return m
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---------------------------------------------------------------- Helpers

    // Number in Anglo-Saxon ("1,400.44") or European notation ("1.400,44"); spaces as thousands separators
    // are dropped, the Unicode minus counts as minus.
    internal fun numberFrom(roh: String, euro: Boolean = false): Double? {
        var t = roh.replace('−', '-').replace(" ", "").replace(" ", "").replace(" ", "").trim().trimStart('+')
        t = if (euro) t.replace(".", "").replace(',', '.') else t.replace(",", "")
        return t.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private fun changeOf(jetzt: Double, vorher: Double): Double? = if (vorher > 0.0 && jetzt > 0.0) (jetzt / vorher - 1.0) * 100.0 else null

    // Page text without scripts, comments and markup, whitespace collapsed
    internal fun toPlainText(html: String): String =
        BoersenfeedsMehr.entitiesOf(
            html.replace(Regex("(?is)<(script|style|noscript)\\b.*?</\\1>"), " ").replace(Regex("(?s)<!--.*?-->"), " ").replace(Regex("<[^>]*>"), " ").replace(Regex("&nbsp;?"), " "),
        ).replace(Regex("[\\s\\u00a0\\u202f]+"), " ").trim()

    private val MONATE = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private fun monthOf(s: String): Int? = MONATE.indexOf(s.take(3).lowercase()).takeIf { it >= 0 }?.plus(1)

    private fun dateOf(j: Int, m: Int, t: Int): LocalDate? = runCatching { LocalDate.of(j, m, t) }.getOrNull()

    private fun parseIsoDate(s: String?): LocalDate? = s?.trim()?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    // 09.11.2026
    private fun parseDottedDate(s: String?): LocalDate? =
        s?.let { Regex("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})").find(it) }?.destructured?.let { (t, m, j) -> dateOf(j.toInt(), m.toInt(), t.toInt()) }

    // 09/11/2026 (day first)
    private fun parseSlashDate(s: String?): LocalDate? =
        s?.let { Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})").find(it) }?.destructured?.let { (t, m, j) -> dateOf(j.toInt(), m.toInt(), t.toInt()) }

    private fun dateFromMillis(ms: Double?, stunden: Int = 0): LocalDate? =
        ms?.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it.toLong() + stunden * 3_600_000L).atZone(ZoneOffset.UTC).toLocalDate() }

    private fun rootOf(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.obj(k: String): JsonElement? = (this as? JsonObject)?.get(k)

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.content?.takeIf { it != "null" }

    private fun JsonElement?.numberFrom(): Double? = text()?.toDoubleOrNull()?.takeIf { it.isFinite() }

    // ---------------------------------------------------------------- Parsers

    // MOEX ISS: marketdata with column names and rows; LASTCHANGEPRC is the daily change in percent.
    fun moex(text: String): Stand? {
        val markt = rootOf(text).obj("marketdata") as? JsonObject ?: return null
        val spalten = (markt["columns"] as? JsonArray)?.map { it.text() } ?: return null
        val zeile = (markt["data"] as? JsonArray)?.firstOrNull() as? JsonArray ?: return null
        fun fieldOf(n: String) = spalten.indexOf(n).takeIf { it in zeile.indices }?.let { zeile[it] }
        val p = fieldOf("LASTCHANGEPRC").numberFrom() ?: return null
        return Stand(p, fieldOf("LASTVALUE").numberFrom() ?: fieldOf("CURRENTVALUE").numberFrom(), parseIsoDate(fieldOf("TRADEDATE").text() ?: fieldOf("SYSTIME").text()))
    }

    // PFTS Kyiv: list of market values, the row „PFTS Index“ with value and change in points is wanted.
    fun pfts(text: String): Stand? {
        val zeilen = runCatching { json.parseToJsonElement(text).jsonArray }.getOrNull() ?: return null
        for (z in zeilen) {
            val name = z.obj("caption").text() ?: continue
            if (!name.contains("PFTS Index", ignoreCase = true)) continue
            val wert = z.obj("value").numberFrom() ?: return null
            val vorher = wert - (z.obj("change").numberFrom() ?: 0.0)
            return Stand(changeOf(wert, vorher) ?: return null, wert, parseDottedDate(z.obj("tradedate").text()))
        }
        return null
    }

    // BRVM (eight countries of the West African Economic and Monetary Union): table row with previous day and close, comma as decimal separator.
    fun brvm(html: String): Stand? {
        val m = Regex("<td>\\s*BRVM - COMPOSITE\\s*</td>\\s*<td[^>]*>([\\d\\s.,]+)</td>\\s*<td[^>]*>([\\d\\s.,]+)</td>").find(html) ?: return null
        val vorher = numberFrom(m.groupValues[1], true) ?: return null
        val wert = numberFrom(m.groupValues[2], true) ?: return null
        val d = Regex("Last update:\\s*\\w+,\\s*(\\d{1,2})\\s+(\\w+),\\s*(\\d{4})").find(html)?.destructured?.let { (t, mo, j) -> monthOf(mo)?.let { dateOf(j.toInt(), it, t.toInt()) } }
        return Stand(changeOf(wert, vorher) ?: return null, wert, d)
    }

    // PSX Karachi: block KSE100 of the home page, percent in parentheses; timestamp of the daily data in the panel
    fun psx(html: String): Stand? {
        val m = Regex("topIndices__item__name\">KSE100</div>\\s*<div class=\"topIndices__item__val\">([\\d,.]+)</div>.*?topIndices__item__changep\">\\(([^)%]*)%\\)", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        val d = Regex("data-name=\"KSE100\"[^>]*data-date=\"(\\d{4}-\\d{2}-\\d{2})").find(html)?.groupValues?.get(1)?.let { parseIsoDate(it) }
        return Stand(numberFrom(m.groupValues[2]) ?: return null, numberFrom(m.groupValues[1]), d)
    }

    // DSE Dhaka: „DSEX Broad index 5,392.82 ▼ 9.86 · − 0.18 %“ in the page text
    // The main page dsebd.org redirects since December 2026 to a new page whose HTML contains no numbers; the old site
    // (old.dsebd.org) names the index as „Last update on Dec 01, 2026 at 2:40 PM DSE X Index 5614.05538 49.79645 0.89493%“ (points,
    // percent, without a sign for a rise).
    fun dsex(html: String): Stand? {
        val t = toPlainText(html)
        val neu = Regex("DSE\\s?X Index\\s+([\\d,.]+)\\s+([+\\-\\u2212]?)\\s*([\\d,.]+)\\s+([+\\-\\u2212]?)\\s*([\\d.]+)\\s*%").find(t)
        val m = Regex("DSEX Broad index ([\\d,.]+)\\s*([▲▼])?\\s*([\\d,.]+)?\\s*·?\\s*([+\\-\\u2212])?\\s*([\\d.]+)\\s*%").find(t)
        if (m == null && neu != null) {
            val p = numberFrom(neu.groupValues[5]) ?: return null
            val minus = neu.groupValues[2] in listOf("-", "−") || neu.groupValues[4] in listOf("-", "−")
            val d = Regex("Last update on ([A-Za-z]{3})[a-z]* (\\d{1,2}), (\\d{4})").find(t)?.destructured?.let { (mo, tag, j) -> monthOf(mo)?.let { dateOf(j.toInt(), it, tag.toInt()) } }
            return Stand(if (minus) -p else p, numberFrom(neu.groupValues[1]), d)
        }
        if (m == null) return null
        val minus = m.groupValues[2] == "▼" || m.groupValues[4].isNotEmpty() && m.groupValues[4] != "+"
        val p = numberFrom(m.groupValues[5]) ?: return null
        return Stand(if (minus) -p else p, numberFrom(m.groupValues[1]))
    }

    // CSE Colombo: POST, JSON with value, percentage and timestamp in milliseconds (Sri Lanka time)
    fun aspi(text: String): Stand? {
        val o = rootOf(text) ?: return null
        return Stand(o.obj("percentage").numberFrom() ?: return null, o.obj("value").numberFrom(), dateFromMillis(o.obj("timestamp").numberFrom(), 5))
    }

    // NSE Nairobi: value and change in points, percent derived from them
    fun nasi(html: String): Stand? {
        val m = Regex("<h3>\\s*NSE ALL SHARE INDEX\\s*</h3>.*?<p>\\s*([\\d,.]+)\\s*<span[^>]*>\\s*([+\\-\\u2212]?[\\d,.]+)\\s*</span>", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        val wert = numberFrom(m.groupValues[1]) ?: return null
        val punkte = numberFrom(m.groupValues[2]) ?: return null
        val d = Regex("As of (\\d{1,2})-([A-Za-z]{3})-(\\d{2})").find(html)?.destructured?.let { (t, mo, j) -> monthOf(mo)?.let { dateOf(2000 + j.toInt(), it, t.toInt()) } }
        return Stand(changeOf(wert, wert - punkte) ?: return null, wert, d)
    }

    // Sofia exchange: block of the SOFIX with value (space as thousands separator) and percent
    fun sofix(html: String): Stand? {
        val m = Regex("data-link=\"/indices/SOFIX\">SOFIX</div>\\s*<div class=\"top5_issue_size[^\"]*\">([\\d\\s.,]+)</div>.*?class=\"change[^\"]*\">\\s*([+\\-\\u2212]?[\\d.,]+)\\s*%", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        return Stand(numberFrom(m.groupValues[2]) ?: return null, numberFrom(m.groupValues[1]))
    }

    private fun zagrebLjubljana(text: String, passt: (JsonElement) -> Boolean): Stand? {
        val o = rootOf(text) ?: return null
        val liste = o.obj("indices") as? JsonArray ?: return null
        val z = liste.firstOrNull(passt) ?: return null
        return Stand(z.obj("change_prev_close_percentage").numberFrom() ?: return null, z.obj("last_value").numberFrom(), parseIsoDate(o.obj("timestamp").text()))
    }

    // Zagreb exchange: object with short_name CBX
    fun crobex(text: String): Stand? = zagrebLjubljana(text) { it.obj("short_name").text() == "CBX" }

    // Ljubljana exchange (same platform): object with name SBITOP
    fun sbitop(text: String): Stand? = zagrebLjubljana(text) { it.obj("name").text() == "SBITOP" }

    // DSE Dar es Salaam: „DSEI -0.03 % 4,375.13“ in the page text
    fun dsei(html: String): Stand? {
        val m = Regex("\\bDSEI\\s+([+\\-\\u2212]?[\\d.]+)\\s*%\\s+([\\d,.]+)").find(toPlainText(html)) ?: return null
        return Stand(numberFrom(m.groupValues[1]) ?: return null, numberFrom(m.groupValues[2]))
    }

    // Bratislava exchange: „SAX Index 321,08 0,00%“ (comma as decimal separator)
    fun sax(html: String): Stand? {
        val m = Regex("SAX Index\\s+([\\d ]+,\\d+)\\s*([+\\-\\u2212]?\\d+(?:,\\d+)?)\\s*%").find(toPlainText(html)) ?: return null
        return Stand(numberFrom(m.groupValues[2], true) ?: return null, numberFrom(m.groupValues[1], true))
    }

    // KASE Almaty: „KASE Index +0,73 % 7 872,77“
    fun kase(html: String): Stand? {
        val t = toPlainText(html)
        // Order differs per widget: percent before the value or value before the percent
        Regex("KASE Index\\s+([+\\-\\u2212]?\\d+(?:,\\d+)?)\\s*%\\s+([\\d ]+,\\d+)").find(t)?.let { m ->
            return Stand(numberFrom(m.groupValues[1], true) ?: return null, numberFrom(m.groupValues[2], true))
        }
        val m = Regex("KASE Index\\s+([\\d ]+,\\d+)\\s+([+\\-\\u2212]?\\d+(?:,\\d+)?)\\s*%").find(t) ?: return null
        return Stand(numberFrom(m.groupValues[2], true) ?: return null, numberFrom(m.groupValues[1], true))
    }

    // Jamaica Stock Exchange: „Main Index 10,461,421 Vol 385,479.64 -1,601.56“ (value and change in points)
    fun jamaika(html: String): Stand? {
        val m = Regex("Main Index\\s+[\\d,]+\\s*Vol\\s+([\\d,.]+)\\s+([+\\-\\u2212]?[\\d,.]+)").find(toPlainText(html)) ?: return null
        val wert = numberFrom(m.groupValues[1]) ?: return null
        val punkte = numberFrom(m.groupValues[2]) ?: return null
        return Stand(changeOf(wert, wert - punkte) ?: return null, wert)
    }

    // BISX Nassau: „All Share Index 3,365.59 ... Change: 0 / 0%“
    fun bisx(html: String): Stand? {
        val m = Regex("All Share Index\\s+([\\d,.]+).{0,200}?Change:\\s*[+\\-\\u2212]?[\\d,.]+\\s*/\\s*([+\\-\\u2212]?[\\d.,]+)\\s*%").find(toPlainText(html)) ?: return null
        return Stand(numberFrom(m.groupValues[2]) ?: return null, numberFrom(m.groupValues[1]))
    }

    // Bishkek exchange: „Значения на 09.11.2026 KSE 8408.35 % 0“; since December 2026 an arrow precedes the change
    // („8392.31 % ▼-0.06“, ▲ for a rise). A downward arrow makes a number without a sign negative.
    fun kseKg(html: String): Stand? {
        val m = Regex("Значения на (\\d{2}\\.\\d{2}\\.\\d{4})\\s+KSE\\s+([\\d.,]+)\\s*%\\s*([\\u25B2\\u25BC\\u25B4\\u25BE]?)\\s*([+\\-\\u2212]?[\\d.,]+)").find(toPlainText(html)) ?: return null
        var p = numberFrom(m.groupValues[4]) ?: return null
        if (m.groupValues[3] in listOf("▼", "▾") && p > 0) p = -p
        return Stand(p, numberFrom(m.groupValues[2]), parseDottedDate(m.groupValues[1]))
    }

    // Skopje exchange: header of the MBI10 page „MBI10 8,923.49 -0.14% 11/9/2026 1:54:15 PM“ (month/day/year)
    fun mbi10(html: String): Stand? {
        val m = Regex("MBI10\\s+([\\d,.]+)\\s+([+\\-\\u2212]?[\\d.]+)\\s*%\\s+(\\d{1,2})/(\\d{1,2})/(\\d{4})").find(toPlainText(html)) ?: return null
        return Stand(numberFrom(m.groupValues[2]) ?: return null, numberFrom(m.groupValues[1]), dateOf(m.groupValues[5].toInt(), m.groupValues[3].toInt(), m.groupValues[4].toInt()))
    }

    // Belgrade exchange (bgdx.rs): box of the BELEX15 with value (id v15, dot for thousands, comma as decimal separator), percent
    // with an arrow image and timestamp (dd.mm.yyyy. hh:mm:ss)
    fun belex15(html: String): Stand? {
        val wert = Regex("id=\"v15\">\\s*([\\d.,]+)\\s*<").find(html)?.groupValues?.get(1)?.let { numberFrom(it, true) } ?: return null
        val p = Regex("id=\"v15\".*?arr_(down|up)\\.gif'/>\\s*([+\\-\\u2212]?[\\d.,]+)\\s*%", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        var prozent = numberFrom(p.groupValues[2], true) ?: return null
        if (p.groupValues[1] == "down" && prozent > 0) prozent = -prozent
        val d = Regex("id=\"t15\">\\s*(\\d{2}\\.\\d{2}\\.\\d{4})").find(html)?.groupValues?.get(1)?.let { parseDottedDate(it) }
        return Stand(prozent, wert, d)
    }

    // Vienna exchange, country indices in euros (Bosnia BATX, Serbia SRX): „Last Close“ and „Daily Performance“
    fun vienna(html: String): Stand? {
        val wert = Regex("<th>\\s*Last Close\\s*</th>\\s*<td[^>]*>\\s*([\\d,.]+)\\s*</td>").find(html)?.groupValues?.get(1)?.let { numberFrom(it) }
        val p = Regex("<th>\\s*Daily Performance\\s*</th>\\s*<td[^>]*>\\s*(?:<span[^>]*>)?\\s*([+\\-\\u2212]?[\\d.,]+)\\s*%").find(html)?.groupValues?.get(1)?.let { numberFrom(it) } ?: return null
        return Stand(p, wert)
    }

    // NGX Lagos: the exchange's index page, primary.quote with price, change in percent and date
    fun ngx(text: String): Stand? {
        val q = rootOf(text).obj("primary").obj("quote")
        return Stand(q.obj("changePercentage").numberFrom() ?: return null, q.obj("currentPrice").numberFrom(), parseIsoDate(q.obj("currentDateTime").text()))
    }

    // SGBV Algiers: chart series „Dzair Indice“ of the home page as pairs of time and value; the last two give the change
    fun dzair(html: String): Stand? {
        val reihe = Regex("name\\s*:\\s*'Dzair Indice',\\s*data\\s*:\\s*(\\[\\[.*?\\]\\])", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1) ?: return null
        val paare = (runCatching { json.parseToJsonElement(reihe).jsonArray }.getOrNull() ?: return null).mapNotNull { p ->
            val a = p as? JsonArray ?: return@mapNotNull null
            val w = a.getOrNull(1).numberFrom() ?: return@mapNotNull null
            (a.getOrNull(0).numberFrom() ?: return@mapNotNull null) to w
        }
        if (paare.size < 2) return null
        val (zeit, wert) = paare.last()
        return Stand(changeOf(wert, paare[paare.size - 2].second) ?: return null, wert, dateFromMillis(zeit, 1))
    }

    // GSE Accra: table „PREVIOUS (dd/mm/yyyy)“ and „CURRENT (dd/mm/yyyy)“, third column GSE-CI
    fun gseGh(html: String): Stand? {
        fun zeile(was: String) = Regex("$was \\((\\d{2}/\\d{2}/\\d{4})\\)\\s*</td>\\s*<td[^>]*>\\s*([\\d,.]+)\\s*</td>").find(html)
        val jetzt = zeile("CURRENT") ?: return null
        val vorher = zeile("PREVIOUS") ?: return null
        val w = numberFrom(jetzt.groupValues[2]) ?: return null
        return Stand(changeOf(w, numberFrom(vorher.groupValues[2]) ?: return null) ?: return null, w, parseSlashDate(jetzt.groupValues[1]))
    }

    // BSE Gaborone: POST without body, message[0].indices.data[] with indexname DCI and history (price, date)
    fun dciBw(text: String): Stand? {
        val daten = rootOf(text).obj("message").let { (it as? JsonArray)?.firstOrNull() }.obj("indices").obj("data") as? JsonArray ?: return null
        val h = (daten.firstOrNull { it.obj("indexname").text() == "DCI" }.obj("history") as? JsonArray) ?: return null
        if (h.size < 2) return null
        val letzte = h.last(); val davor = h[h.size - 2]
        val w = letzte.obj("price").numberFrom() ?: return null
        return Stand(changeOf(w, davor.obj("price").numberFrom() ?: return null) ?: return null, w, parseIsoDate(letzte.obj("date").text()))
    }

    // Malta exchange: series items with x (time in ms) and y (value)
    fun malta(text: String): Stand? {
        val items = rootOf(text).obj("items") as? JsonArray ?: return null
        if (items.size < 2) return null
        val w = items.last().obj("y").numberFrom() ?: return null
        return Stand(changeOf(w, items[items.size - 2].obj("y").numberFrom() ?: return null) ?: return null, w, dateFromMillis(items.last().obj("x").numberFrom()))
    }

    // Latinex Panama: data is a JSON text with fecha (dd-mm-yyyy) and indice; last element against the second to last
    fun latinex(text: String): Stand? {
        val innen = rootOf(text).obj("data").text() ?: return null
        val liste = runCatching { json.parseToJsonElement(innen).jsonArray }.getOrNull() ?: return null
        if (liste.size < 2) return null
        val w = liste.last().obj("indice").numberFrom() ?: return null
        val d = liste.last().obj("fecha").text()?.let { Regex("(\\d{2})-(\\d{2})-(\\d{4})").find(it) }?.destructured?.let { (t, m, j) -> dateOf(j.toInt(), m.toInt(), t.toInt()) }
        return Stand(changeOf(w, liste[liste.size - 2].obj("indice").numberFrom() ?: return null) ?: return null, w, d)
    }

    // CSX Phnom Penh: data.value and changePercent, the sign is in changeUpDown
    fun csx(text: String): Stand? {
        val d = rootOf(text).obj("data")
        val p = d.obj("changePercent").numberFrom()?.let { kotlin.math.abs(it) } ?: return null
        val minus = d.obj("changeUpDown").text().equals("down", true)
        val datum = d.obj("date").text()?.let { Regex("(\\d{4})/(\\d{2})/(\\d{2})").find(it) }?.destructured?.let { (j, m, t) -> dateOf(j.toInt(), m.toInt(), t.toInt()) }
        return Stand(if (minus) -p else p, d.obj("value").numberFrom(), datum)
    }

    // UZSE Tashkent: q-price with value, chg with points and percent in parentheses, date in the header
    fun uci(html: String): Stand? {
        val m = Regex("class=\"q-price\">\\s*([\\d,.]+)\\s*</p>.*?<span class=\"chg\\s*(\\w*)\">\\s*[+\\-\\u2212]?[\\d,.]+\\s*\\(\\s*([+\\-\\u2212]?[\\d.,]+)\\s*%\\s*\\)", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        var p = numberFrom(m.groupValues[3]) ?: return null
        if (m.groupValues[2] == "down" && p > 0) p = -p
        val d = Regex("<span class=\"dt\">\\s*(\\d{2}\\.\\d{2}\\.\\d{4})").find(html)?.groupValues?.get(1)?.let { parseDottedDate(it) }
        return Stand(p, numberFrom(m.groupValues[1]), d)
    }

    // UZSE Tashkent since December 2026: the index is called UPI, the page loads the history itself as JSON
    // ([{"tradeDate":"2026-11-30","value":1991.14},...], oldest first). The daily change comes from the last two trading days.
    // The old HTML structure (UCI) stays readable as a fallback.
    fun upi(text: String): Stand? {
        val reihe = (rootOf(text) as? JsonArray)?.mapNotNull { p ->
            val wert = p.obj("value").numberFrom() ?: return@mapNotNull null
            (parseIsoDate(p.obj("tradeDate").text()) ?: return@mapNotNull null) to wert
        }?.sortedBy { it.first }
        if (reihe == null) return uci(text)
        if (reihe.size < 2) return null
        val (datum, wert) = reihe.last()
        return Stand(changeOf(wert, reihe[reihe.size - 2].second) ?: return null, wert, datum)
    }

    // Nepal (NEPSE via Merolagani): newest row of the index table with date (yyyy/mm/dd) and value; the change from the second row
    fun nepse(html: String): Stand? {
        val zeilen = Regex("<td[^>]*>\\s*(\\d{4}/\\d{2}/\\d{2})\\s*</td>\\s*<td[^>]*>\\s*([\\d,.]+)\\s*</td>\\s*<td[^>]*>\\s*([+\\-\\u2212]?[\\d,.]+)\\s*</td>\\s*<td[^>]*>\\s*([+\\-\\u2212]?[\\d.,]+)\\s*%").findAllSparingly(html).toList()
        val erste = zeilen.firstOrNull() ?: return null
        val w = numberFrom(erste.groupValues[2]) ?: return null
        val p = zeilen.getOrNull(1)?.let { changeOf(w, numberFrom(it.groupValues[2]) ?: return@let null) } ?: numberFrom(erste.groupValues[4]) ?: return null
        val d = Regex("(\\d{4})/(\\d{2})/(\\d{2})").find(erste.groupValues[1])?.destructured?.let { (j, m, t) -> dateOf(j.toInt(), m.toInt(), t.toInt()) }
        return Stand(p, w, d)
    }

    // YSX Yangon: value in the block of the MYANPIX, next to it points and an arrow image (up or down); „As of 1:00 pm, 9th Nov. 2026“
    fun myanpix(html: String): Stand? {
        // Arrow image and points are in the same cell as the value (no </td> in between). Before the points there may be an empty span
        // (structure since December 2026: green empty one, then red one with the number); otherwise the search reached into another row
        // of the page (row with img_upgreen and 200 points: -0,9 % turned into +29,85 %).
        val m = Regex("MYANPIX-1\\.jpg.*?<strong>\\s*([\\d,.]+)\\s*</strong>(?:(?!</td>).){0,800}?src=\"[^\"]*img_(up|down)\\w*\\.png\"[^>]*>\\s*(?:<span[^>]*>\\s*</span>\\s*)*<span[^>]*>\\s*([\\d,.]+)", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        val wert = numberFrom(m.groupValues[1]) ?: return null
        val punkte = numberFrom(m.groupValues[3]) ?: return null
        val hoch = m.groupValues[2] == "up"
        val vorher = if (hoch) wert - punkte else wert + punkte
        val d = Regex("As of [^,]*,\\s*(\\d{1,2})(?:st|nd|rd|th)?\\s+([A-Za-z]{3})[a-z]*\\.?\\s+(\\d{4})").find(html)?.destructured?.let { (t, mo, j) -> monthOf(mo)?.let { dateOf(j.toInt(), it, t.toInt()) } }
        return Stand(changeOf(wert, vorher) ?: return null, wert, d)
    }

    // LuSE Lusaka: market report „The LuSE All Share Index (LASI) closed at 24,613.67, 0.05% drop from the previous session“
    // (drop, fall, decline, down: negative, otherwise positive); fallback the header line „LASI Current Value 24613.67 Change -12.68“
    // (points). Date from „Market Data as of dd/mm/yyyy“, otherwise the fetch date applies. A check page contains neither: null.
    fun luse(html: String): Stand? {
        val t = toPlainText(html)
        val d = Regex("Market Data as of (\\d{1,2}/\\d{1,2}/\\d{4})").find(t)?.groupValues?.get(1)?.let { parseSlashDate(it) }
        Regex("LASI\\) closed at ([\\d,.]+),\\s*([\\d.]+)\\s*%\\s*([A-Za-z]+)").find(t)?.let { m ->
            val wert = numberFrom(m.groupValues[1])
            val p = numberFrom(m.groupValues[2])
            if (wert != null && p != null) {
                val minus = Regex("^(drop|fall|fell|declin|down|lower|lost)", RegexOption.IGNORE_CASE).containsMatchIn(m.groupValues[3])
                return Stand(if (minus) -p else p, wert, d)
            }
        }
        val m = Regex("LASI Current Value ([\\d,.]+) Change ([+\\-\\u2212]?[\\d,.]+)").find(t) ?: return null
        val wert = numberFrom(m.groupValues[1]) ?: return null
        val punkte = numberFrom(m.groupValues[2]) ?: return null
        return Stand(changeOf(wert, wert - punkte) ?: return null, wert, d)
    }

    // Guayaquil exchange: table with columns BVG INDEX, IRECU-BVG, IPECU-BVG; rows „CIERRE HOY“ and „CIERRE DÍA ANTERIOR“ (second column IRECU)
    fun guayaquil(html: String): Stand? {
        fun zeile(was: String) = Regex("<strong>\\s*$was\\s*</strong>\\s*</td>\\s*<td[^>]*>\\s*([\\d,.]+)\\s*</td>\\s*<td[^>]*>\\s*([\\d,.]+)\\s*</td>").find(html)
        val heute = zeile("CIERRE HOY") ?: return null
        val gestern = zeile("CIERRE D[IÍ]A ANTERIOR") ?: return null
        val w = numberFrom(heute.groupValues[2]) ?: return null
        return Stand(changeOf(w, numberFrom(gestern.groupValues[2]) ?: return null) ?: return null, w)
    }
}
