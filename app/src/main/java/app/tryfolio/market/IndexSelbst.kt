package app.tryfolio.market

import java.time.LocalDate
import app.tryfolio.engine.findAllSparingly

// [Globus Boersen 0.73] Leading indices from exchanges and services behind a bot check: the user opens the page visibly in the app's
// browser, solves any check themselves and takes over the loaded page; the app only reads what is displayed. Nothing
// is solved automatically or loaded in the background. Like any other, the value only counts while its price date is not older
// than four trading days; Yahoo and direct fetch take precedence.
object IndexSelbst {
    // namen: patterns for the index line in the page text; stooq: history table instead of line patterns
    class Quelle(val id: String, val land: String, val name: String, val index: String, val adresse: String, val namen: Regex? = null, val stooq: Boolean = false)

    val QUELLEN: List<Quelle> = listOf(
        Quelle("stooq-ar", "AR", "Stooq", "S&P Merval", "https://stooq.com/q/d/?s=%5Emrv", stooq = true),
        Quelle("adx", "AE", "Abu Dhabi Securities Exchange", "ADX General Index", "https://www.adx.ae/", Regex("FADGI|ADX General Index|\\bGeneral Index\\b", RegexOption.IGNORE_CASE)),
        Quelle("luse", "ZM", "Lusaka Securities Exchange", "LuSE All Share Index", "https://www.luse.co.zm/", Regex("LASI|All[- ]Share Index", RegexOption.IGNORE_CASE)),
        Quelle("bvrd", "DO", "Bolsa de Valores de la República Dominicana", "Índice BVRD", "https://www.bvrd.com.do/", Regex("IPBVRD|[ÍI]ndice BVRD|BVRD Index|[ÍI]ndice de Precios", RegexOption.IGNORE_CASE)),
        Quelle("ttse", "TT", "Trinidad and Tobago Stock Exchange", "TTSE Composite", "https://www.stockex.co.tt/", Regex("Composite (?:Price )?Index|Composite Total Return|\\bComposite\\b", RegexOption.IGNORE_CASE)),
        Quelle("ilboursa", "TN", "ilBoursa (Börse Tunis)", "TUNINDEX", "https://www.ilboursa.com/", Regex("TUNINDEX", RegexOption.IGNORE_CASE)),
    )

    fun forItem(land: String): Quelle? = QUELLEN.firstOrNull { it.land == land }

    // Number, then percent within 160 characters after the name; the first pair with percent wins
    fun zeile(html: String, namen: Regex): BoersenDirekt.Stand? {
        val t = BoersenDirekt.toPlainText(html)
        for (m in namen.findAllSparingly(t)) {
            val rest = t.substring(m.range.last + 1, minOf(t.length, m.range.last + 1 + 160))
            val z = Regex("(\\d{1,3}(?:[ ,.]\\d{3})+(?:[.,]\\d+)?|\\d+[.,]\\d+)").find(rest) ?: continue
            val p = Regex("([+\\-\\u2212]?\\d+(?:[.,]\\d+)?)\\s*%").find(rest.substring(z.range.last + 1)) ?: continue
            val wert = parseLocalizedNumber(z.value)
            val prozent = parseLocalizedNumber(p.groupValues[1]) ?: continue
            return BoersenDirekt.Stand(prozent, wert, dateWithin(t))
        }
        return null
    }

    // The last dot or comma is the decimal separator if it is not followed by exactly three digits or the other separator came before it
    internal fun parseLocalizedNumber(s: String): Double? {
        val t = s.replace('−', '-').replace(" ", "").replace(" ", "").trimStart('+')
        val punkt = t.lastIndexOf('.'); val komma = t.lastIndexOf(',')
        val n = when {
            punkt >= 0 && komma >= 0 -> if (punkt > komma) t.replace(",", "") else t.replace(".", "").replace(',', '.')
            komma >= 0 -> if (t.count { it == ',' } > 1 || t.length - komma - 1 == 3) t.replace(",", "") else t.replace(',', '.')
            punkt >= 0 -> if (t.count { it == '.' } > 1 || t.length - punkt - 1 == 3 && t.substringBefore('.').length in 1..3 && t.substringBefore('.') != "0") t.replace(".", "") else t
            else -> t
        }
        return n.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    // First date in the text (yyyy-mm-dd or dd.mm.yyyy), otherwise null
    private fun dateWithin(t: String): LocalDate? {
        Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(t)?.destructured?.let { (j, m, d) -> runCatching { LocalDate.of(j.toInt(), m.toInt(), d.toInt()) }.getOrNull()?.let { return it } }
        Regex("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})").find(t)?.destructured?.let { (d, m, j) -> runCatching { LocalDate.of(j.toInt(), m.toInt(), d.toInt()) }.getOrNull()?.let { return it } }
        return null
    }

    private val MON = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private fun parseTableDate(s: String): LocalDate? {
        dateWithin(s)?.let { return it }
        val m = Regex("(\\d{1,2})\\s+([A-Za-z]{3})[a-z]*\\.?\\s+(\\d{4})").find(s) ?: return null
        val mo = MON.indexOf(m.groupValues[2].lowercase()) + 1
        return if (mo > 0) runCatching { LocalDate.of(m.groupValues[3].toInt(), mo, m.groupValues[1].toInt()) }.getOrNull() else null
    }

    // History table (date, open, high, low, close ...): the change from the two most recent closing prices
    fun historyOf(html: String): BoersenDirekt.Stand? {
        val seite = html.replace(Regex("(?is)<(script|style|noscript)\\b.*?</\\1>"), " ")
        for (tab in Regex("(?is)<table\\b[^>]*>(.*?)</table>").findAllSparingly(seite)) {
            val zeilen = Regex("(?is)<tr\\b[^>]*>(.*?)</tr>").findAllSparingly(tab.groupValues[1]).map { r ->
                Regex("(?is)<t[dh]\\b[^>]*>(.*?)</t[dh]>").findAll(r.groupValues[1]).map { BoersenDirekt.toPlainText(it.groupValues[1]) }.toList()
            }.toList()
            val kopf = zeilen.indexOfFirst { z -> z.any { it.equals("Close", true) } && z.any { it.equals("Date", true) } }
            if (kopf < 0) continue
            val iD = zeilen[kopf].indexOfFirst { it.equals("Date", true) }
            val iC = zeilen[kopf].indexOfFirst { it.equals("Close", true) }
            val reihe = zeilen.drop(kopf + 1).mapNotNull { z ->
                val d = z.getOrNull(iD)?.let { parseTableDate(it) } ?: return@mapNotNull null
                val c = z.getOrNull(iC)?.let { parseLocalizedNumber(it) }?.takeIf { it > 0 } ?: return@mapNotNull null
                d to c
            }.sortedByDescending { it.first }
            if (reihe.size < 2) continue
            return BoersenDirekt.Stand((reihe[0].second / reihe[1].second - 1.0) * 100.0, reihe[0].second, reihe[0].first)
        }
        return null
    }

    fun readFrom(q: Quelle, html: String, jetzt: Long, heute: LocalDate): IndexStand.Wert? {
        val s = (if (q.stooq) historyOf(html) else q.namen?.let { zeile(html, it) }) ?: return null
        if (!s.prozent.isFinite() || kotlin.math.abs(s.prozent) > IndexLader.MAX_PROZENT) return null
        val d = s.datum?.takeIf { !it.isAfter(heute) } ?: heute
        return IndexStand.Wert(q.land, "selbst:" + q.id, s.prozent, s.wert, d, jetzt)
    }
}
