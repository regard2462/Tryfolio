package app.tryfolio.engine

import app.tryfolio.market.Browserkennung
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Check of all the app's exchanges for gaps in the day chart (1T) and in the five-day chart (1W). Runs only with the environment variable
// LUECKEN_LIVE=1 (otherwise skipped, no network). LUECKEN_AUSGABE names the output file (Markdown). One security per exchange, fetch like the app
// (Yahoo chart API, Chrome identification), two seconds pause, on 403, 429 or block page the fetch of this source ends.
class Fassung0112BoersenLueckenLive {
    private val proben = linkedMapOf(
        "US" to "AAPL", "CA" to "RY.TO", "MX" to "WALMEX.MX", "BR" to "PETR4.SA", "AR" to "YPFD.BA", "CL" to "SQM-B.SN", "CO" to "ECOPETROL.CL",
        "GB" to "SHEL.L", "IE" to "RYA.IR", "DE" to "SAP.DE", "FR" to "MC.PA", "NL" to "ASML.AS", "BE" to "UCB.BR", "PT" to "EDP.LS", "IT" to "ENI.MI",
        "ES" to "SAN.MC", "CH" to "NESN.SW", "AT" to "EBS.VI", "SE" to "VOLV-B.ST", "DK" to "NOVO-B.CO", "FI" to "NOKIA.HE", "NO" to "EQNR.OL",
        "PL" to "PKN.WA", "CZ" to "CEZ.PR", "HU" to "OTP.BD", "GR" to "OPAP.AT", "TR" to "THYAO.IS", "IL" to "TEVA.TA", "SA" to "2222.SR", "AE" to "EMAAR.AE",
        "EG" to "COMI.CA", "ZA" to "NPN.JO", "IN" to "RELIANCE.NS", "CN" to "600519.SS", "HK" to "0700.HK", "JP" to "9064.T", "KR" to "005930.KS",
        "TW" to "2330.TW", "SG" to "D05.SI", "MY" to "1155.KL", "TH" to "PTT.BK", "ID" to "BBCA.JK", "PH" to "SM.PS", "VN" to "VNM.VN", "AU" to "BHP.AX",
        "NZ" to "FPH.NZ", "RU" to "SBER.ME", "RO" to "TLV.RO", "HR" to "HPB.ZA", "EE" to "TKM1T.TL", "LV" to "GRD1R.RG", "LT" to "IGN1L.VS",
        "IS" to "MAREL.IC", "QA" to "QNBK.QA", "KW" to "NBK.KW",
    )

    // Substitute securities if the first security of an exchange is missing at the source
    private val ersatz = mapOf(
        "CL" to listOf("FALABELLA.SN", "COPEC.SN"), "GR" to listOf("ETE.AT", "EUROB.AT", "HTO.AT"), "PH" to listOf("BDO.PS", "ALI.PS", "TEL.PS"),
        "HR" to listOf("ZABA.ZA", "HT.ZA"), "LV" to listOf("OLF1R.RG"), "IS" to listOf("ARION.IC", "ICEAIR.IC", "BRIM.IC"), "EG" to listOf("EAST.CA", "ETEL.CA", "HRHO.CA"),
        "RU" to listOf("GAZP.ME", "LKOH.ME"),
    )

    private class Aussage(val land: String, var symbol: String, var fehler: String? = null, val zeilen: MutableList<String> = mutableListOf())

    private fun getOrFetch(url: String, ua: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", ua); c.connectTimeout = 15000; c.readTimeout = 20000
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.readBytes()?.toString(Charsets.UTF_8).orEmpty()
        return code to text
    }

    private class Reihe(val zone: ZoneId, val t: List<Long>, val meta: JsonObject)

    private fun readFrom(body: String): Reihe? {
        val r = Json.parseToJsonElement(body).jsonObject["chart"]?.jsonObject?.get("result")?.jsonArray?.firstOrNull()?.jsonObject ?: return null
        val meta = r["meta"]?.jsonObject ?: return null
        val zone = runCatching { ZoneId.of((meta["exchangeTimezoneName"] as JsonPrimitive).content) }.getOrNull() ?: return null
        val ts = r["timestamp"]?.jsonArray ?: return null
        val close = r["indicators"]?.jsonObject?.get("quote")?.jsonArray?.firstOrNull()?.jsonObject?.get("close")?.jsonArray ?: return null
        val t = ArrayList<Long>()
        for (i in ts.indices) {
            (close.getOrNull(i) as? JsonPrimitive)?.doubleOrNull ?: continue
            t += (ts[i] as JsonPrimitive).longOrNull!! * 1000L
        }
        return Reihe(zone, t, meta)
    }

    private fun clockText(t: Long, z: ZoneId) = Instant.ofEpochMilli(t).atZone(z).let { "%02d:%02d".format(it.hour, it.minute) }

    // Gaps of a series on a trading day: distance larger than three times the usual interval (at least 10 minutes)
    private fun probeGapDay(land: String, tag: LocalDate, zeiten: List<Long>, z: ZoneId, out: MutableList<String>, ausgabeTag: String) {
        val b = Boersenzeiten.NACH_LAND[land] ?: return
        val s = b.sitzungenAm(tag)
        if (zeiten.size < 5 || s.isEmpty()) return
        fun ms(h: java.time.LocalTime) = tag.atTime(h).atZone(b.zone).toInstant().toEpochMilli()
        val abst = zeiten.zipWithNext { a, c -> c - a }.sorted()
        val takt = abst[abst.size / 2]
        val grenze = maxOf(3 * takt, 10 * 60_000L)
        val pausen = (1 until s.size).map { ms(s[it - 1].second) to ms(s[it].first) }
        // Times outside the sessions (more than five minutes before opening or after close) indicate wrong times
        val vor = zeiten.count { it < ms(s.first().first) - 5 * 60_000L }
        val nach = zeiten.count { it > ms(s.last().second) + 5 * 60_000L }
        if (vor > 0) out += "$ausgabeTag: $vor Kurse vor Eroeffnung ${s.first().first} (erster ${clockText(zeiten.first(), z)})"
        if (nach > 0) out += "$ausgabeTag: $nach Kurse nach Schluss ${s.last().second} (letzter ${clockText(zeiten.last(), z)})"
        val inPause = zeiten.count { t -> pausen.any { t > it.first + 2 * 60_000L && t < it.second - 5 * 60_000L } }
        if (inPause > 0) out += "$ausgabeTag: $inPause Kurse in der Pause laut Boersenzeiten (Pause stimmt nicht)"
        for ((a, c) in zeiten.zipWithNext()) {
            if (c - a <= grenze) continue
            val pause = pausen.any { a <= it.first + 5 * 60_000L && c >= it.second - 20 * 60_000L }
            val ausserhalb = a >= ms(s.last().second) - 60_000L || c <= ms(s.first().first)
            val art = when {
                pause -> "Pause laut Boersenzeiten"
                ausserhalb -> "ausserhalb der Sitzung"
                else -> "Luecke in der Sitzung ohne Pause: fehlende Kurse der Quelle oder fehlende Pause"
            }
            out += "$ausgabeTag: ${clockText(a, z)} bis ${clockText(c, z)} (${(c - a) / 60_000L} min, Takt ${takt / 60_000L} min): $art"
        }
    }

    @Test fun allExchangeGaps() {
        assumeTrue(System.getenv("LUECKEN_LIVE") == "1")
        val ausgabe = System.getenv("LUECKEN_AUSGABE")
        val ua = Browserkennung.windows()
        val alle = ArrayList<Aussage>()
        var gestoppt: String? = null
        for ((land, symbol0) in proben) {
            var symbol = symbol0
            val a = Aussage(land, symbol)
            alle += a
            if (gestoppt != null) { a.fehler = "nicht abgerufen: $gestoppt"; continue }
            val b = Boersenzeiten.NACH_LAND[land]
            if (b == null) { a.fehler = "Land nicht in Boersenzeiten"; continue }
            for ((name, query) in listOf("1T" to "interval=2m&range=1d", "1W" to "interval=15m&range=5d")) {
                Thread.sleep(2100)
                val (code, body) = getOrFetch("https://query1.finance.yahoo.com/v8/finance/chart/$symbol?$query&includePrePost=false", ua)
                if (code == 403 || code == 429 || body.contains("captcha", true)) { gestoppt = "HTTP $code"; a.fehler = "Abruf beendet (HTTP $code)"; break }
                val r0 = if (code == 200) runCatching { readFrom(body) }.getOrNull() else null
                if ((r0 == null || r0.t.size < 5) && name == "1T" && ersatz[land]?.isNotEmpty() == true) {
                    // Look for a substitute
                    for (e in ersatz[land]!!) {
                        Thread.sleep(2100)
                        val (c2, b2) = getOrFetch("https://query1.finance.yahoo.com/v8/finance/chart/$e?$query&includePrePost=false", ua)
                        if (c2 == 403 || c2 == 429) { gestoppt = "HTTP $c2"; break }
                        val r2 = if (c2 == 200) runCatching { readFrom(b2) }.getOrNull() else null
                        if (r2 != null && r2.t.size >= 5) { a.zeilen += "Ersatzwert $e statt $symbol"; symbol = e; a.symbol = e; break }
                    }
                    if (gestoppt != null) { a.fehler = "Abruf beendet ($gestoppt)"; break }
                    Thread.sleep(2100)
                    val (c3, b3) = getOrFetch("https://query1.finance.yahoo.com/v8/finance/chart/$symbol?$query&includePrePost=false", ua)
                    val r3 = if (c3 == 200) runCatching { readFrom(b3) }.getOrNull() else null
                    if (r3 == null || r3.t.size < 5) { a.zeilen += "$name: kein Wert (HTTP $code)"; continue }
                    evaluate(land, b, name, r3, a)
                    continue
                }
                if (code != 200) { a.zeilen += "$name: HTTP $code, kein Wert"; continue }
                val r = r0
                if (r == null || r.t.size < 5) { a.zeilen += "$name: keine Kurse"; continue }
                evaluate(land, b, name, r, a)
            }
        }
        writeOut(alle, ausgabe)
    }

    private fun evaluate(land: String, b: Boersenzeiten.Handel, name: String, r: Reihe, a: Aussage) {
        run {
            run {
                val tage = r.t.groupBy { Instant.ofEpochMilli(it).atZone(r.zone).toLocalDate() }.toSortedMap()
                val fenster = (r.meta["currentTradingPeriod"] as? JsonObject)?.get("regular") as? JsonObject
                val von = (fenster?.get("start") as? JsonPrimitive)?.longOrNull
                val bis = (fenster?.get("end") as? JsonPrimitive)?.longOrNull
                if (name == "1T" && von != null && bis != null) {
                    val s = b.sitzungenAm(Instant.ofEpochSecond(von).atZone(r.zone).toLocalDate())
                    val o = s.firstOrNull()?.first; val c = s.lastOrNull()?.second
                    val yo = Instant.ofEpochSecond(von).atZone(r.zone).toLocalTime(); val yc = Instant.ofEpochSecond(bis).atZone(r.zone).toLocalTime()
                    if (o != null && c != null && (o != yo || c != yc)) a.zeilen += "Fenster der Quelle $yo bis $yc, Boersenzeiten $o bis $c (Zone ${r.zone}, Zone der App ${b.zone})"
                }
                for ((tag, z) in tage) probeGapDay(land, tag, z, r.zone, a.zeilen, "$name $tag")
                a.zeilen += "$name (${a.symbol}): ${r.t.size} Kurse an ${tage.size} Tag(en)"
            }
        }
    }

    private fun writeOut(alle: List<Aussage>, ausgabe: String?) {
        val sb = StringBuilder("# Luecken in Tages- und Fuenf-Tage-Charts je Boerse\n\n")
        for (a in alle) {
            sb.append("## ${a.land} ${a.symbol}\n")
            a.fehler?.let { sb.append("- $it\n") }
            for (z in a.zeilen) sb.append("- $z\n")
            sb.append('\n')
        }
        if (ausgabe != null) File(ausgabe).writeText(sb.toString()) else println(sb)
    }
}
