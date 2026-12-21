package app.tryfolio.engine

import app.tryfolio.engine.Boersenfeeds.Notierung

// Tolerant reader for exchange pages that the person has opened themselves in the app's browser (self-fetch, globe country sheet):
// from the loaded DOM (outerHTML) it reads tables, recognizes the columns by their heading (name, ticker, market cap,
// price, share count) and computes market cap = column "Capitalization" or price times share count. If only a total value is on the page
// ("Market capitalization (FRW) 6,849,..."), it delivers that. The app solves no check of the page, it only reads what is displayed.
object SeitenLeser {
    // gesamt in waehrung (ISO code); the companies carry their currency themselves; firmen empty if there is no table with values
    data class Ergebnis(val firmen: List<Notierung>, val gesamt: Double?, val waehrung: String)

    private val NAME = Regex("name|company|issuer|security|securities|emitent|societe|valeur|instrument|description|эмитент|nom\\b")
    private val SYMBOL = Regex("symbol|ticker|code|mnemonic|isin|тикер|код")
    private val KAPITAL = Regex("capitali[sz]ation|market cap|market value|marktkapital|boersenwert|капитализ")
    private val KURS = Regex("price|closing|close|last|cours|dernier|цена|kurs")
    private val AKTIEN = Regex("(no\\.? of|number of|nb|nombre de)? ?(shares|titres)|issued|outstanding|listed (shares|securities)")
    private val NICHT_AKTIEN = Regex("volume|traded|trading|turnover|quantit|capitaux|change|variation|previous|prev")
    private val ISO = Regex("\\b(USD|EUR|GBP|UAH|ZWG|ZWL|AMD|EGP|BHD|QAR|TND|RWF|UZS|MNT|GEL|GHS|RSD|LBP|KZT)\\b")
    private val ALIAS = mapOf("FRW" to "RWF", "RF" to "RWF", "GH¢" to "GHS", "GHC" to "GHS", "₾" to "GEL", "€" to "EUR", "$" to "USD", "TL" to "TRY")

    private fun stripAccents(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(app.tryfolio.engine.Muster.re("\\p{M}+"), "").lowercase()

    private fun plainText(s: String): String = BoersenfeedsMehr.entitiesOf(s.replace(Regex("<[^>]*>"), " ")).replace(Regex("[\\s\\u00a0\\u202f]+"), " ").trim()

    // Number with thousands separators: with both dot and comma the last one counts as decimal separator; a single comma or a single dot before
    // exactly three digits is a thousands separator, otherwise a decimal separator. Parentheses and plus/minus are ignored.
    fun numberFrom(roh: String): Double? {
        val s = roh.replace(Regex("[^0-9.,]"), "")
        if (s.isEmpty() || s.none { it.isDigit() }) return null
        val punkt = s.lastIndexOf('.')
        val komma = s.lastIndexOf(',')
        val n = when {
            punkt >= 0 && komma >= 0 -> if (punkt > komma) s.replace(",", "") else s.replace(".", "").replace(',', '.')
            komma >= 0 -> if (s.count { it == ',' } > 1 || s.length - komma - 1 == 3) s.replace(",", "") else s.replace(',', '.')
            punkt >= 0 -> if (s.count { it == '.' } > 1 || (s.length - punkt - 1 == 3 && s.substringBefore('.').length in 1..3 && s.substringBefore('.') != "0")) s.replace(".", "") else s
            else -> s
        }
        return n.toDoubleOrNull()
    }

    private fun factorOf(text: String): Double {
        val t = stripAccents(text)
        return when {
            Regex("trillion|\\btn\\b|\\btrn\\b|\\bbio\\b").containsMatchIn(t) -> 1e12
            Regex("billion|milliard|mlrd|\\bbn\\b|\\bmrd\\b").containsMatchIn(t) -> 1e9
            Regex("million|\\bmn\\b|\\bmln\\b|\\bmio\\b|\\(m\\)|\\bm\\b").containsMatchIn(t) -> 1e6
            Regex("thousand|'000|\\(000\\)|тыс").containsMatchIn(t) -> 1e3
            else -> 1.0
        }
    }

    private fun currencyIn(text: String, standard: String): String {
        ISO.find(text.uppercase())?.let { return it.value }
        for ((k, v) in ALIAS) if (text.contains(k, ignoreCase = k.length > 1)) return v
        return standard
    }

    fun readFrom(html: String, land: String, standardWaehrung: String, praefix: String): Ergebnis {
        val seite = html.replace(Regex("(?is)<(script|style|noscript)\\b.*?</\\1>"), " ")
        val firmen = ArrayList<Notierung>()
        for (tabelle in Regex("(?is)<table\\b[^>]*>(.*?)</table>").findAllSparingly(seite)) {
            val zeilen = Regex("(?is)<tr\\b[^>]*>(.*?)</tr>").findAllSparingly(tabelle.groupValues[1]).map { r ->
                Regex("(?is)<t[dh]\\b[^>]*>(.*?)</t[dh]>").findAll(r.groupValues[1]).map { plainText(it.groupValues[1]) }.toList()
            }.toList()
            // Header row: among the first four rows the one with the most recognized columns
            var kopfIndex = -1
            var name = -1; var symbol = -1; var kap = -1; var kurs = -1; var aktien = -1
            for (i in 0 until minOf(4, zeilen.size)) {
                val h = zeilen[i].map { stripAccents(it) }
                if (h.size < 3) continue
                val kapI = h.indexOfFirst { KAPITAL.containsMatchIn(it) }
                val kursI = h.indexOfFirst { KURS.containsMatchIn(it) && !NICHT_AKTIEN.containsMatchIn(it) }
                val aktI = h.indexOfFirst { AKTIEN.containsMatchIn(it) && !NICHT_AKTIEN.containsMatchIn(it) }
                if (kapI < 0 && (kursI < 0 || aktI < 0)) continue
                val symI = h.indexOfFirst { SYMBOL.containsMatchIn(it) }
                val namI = h.indexOfFirst { NAME.containsMatchIn(it) && !KAPITAL.containsMatchIn(it) }
                if (namI < 0 && symI < 0) continue
                kopfIndex = i; kap = kapI; kurs = kursI; aktien = aktI; symbol = symI; name = namI
                break
            }
            if (kopfIndex < 0) continue
            val kopf = zeilen[kopfIndex]
            val waehrung = currencyIn(kopf.getOrElse(kap.takeIf { it >= 0 } ?: kurs) { "" } + " " + kopf.joinToString(" "), standardWaehrung)
            val skala = if (kap >= 0) factorOf(kopf[kap]) else factorOf(kopf.getOrElse(aktien) { "" })
            for (z in zeilen.drop(kopfIndex + 1)) {
                if (z.size <= maxOf(name, symbol, kap, kurs, aktien)) continue
                val n = (z.getOrNull(name) ?: "").ifBlank { z.getOrNull(symbol).orEmpty() }
                if (n.isBlank() || Regex("(?i)^(total|totals|sum|gesamt|summe)\\b").containsMatchIn(n)) continue
                val wert = if (kap >= 0) numberFrom(z[kap])?.times(skala)
                else if (kurs >= 0 && aktien >= 0) numberFrom(z[kurs])?.let { p -> numberFrom(z[aktien])?.let { a -> p * a * skala } } else null
                if (wert == null || wert <= 0 || !wert.isFinite()) continue
                val code = z.getOrNull(symbol)?.takeIf { it.isNotBlank() } ?: n
                firmen += Notierung(BoersenfeedsMehr.cleanCompanyName(n), "$praefix:$code", wert, waehrung, land, BoersenfeedsMehr.sectorFromName(n))
            }
        }
        val g = totalValue(seite, standardWaehrung)
        return Ergebnis(firmen, g?.first, g?.second ?: standardWaehrung)
    }

    // Total value from the page text: "Market capitalization (FRW) 6,849,561,071,247", "Total Stock Market Capitalization 478,389,254.30 ₾",
    // "Capitalisation boursiere (TND) 25 000". At least four digits or thousands separators, so that parts of dates do not count.
    fun totalValue(seite: String, standard: String): Pair<Double, String>? {
        val text = plainText(seite.replace(Regex("(?is)<(script|style|noscript)\\b.*?</\\1>"), " "))
        val rx = Regex("(?i)(?:total )?(?:stock )?(?:market capitali[sz]ation|capitalisation boursiere|capitalisation boursière|marktkapitalisierung)(?: ?\\(([^)]{1,6})\\))?[^0-9]{0,40}([0-9]{1,3}(?:[,. ][0-9]{3})+(?:[.,][0-9]+)?|[0-9]{4,}(?:[.,][0-9]+)?)\\s*(₾|€|\\$|[A-Za-z]{2,10})?")
        for (m in rx.findAllSparingly(text)) {
            val w = numberFrom(m.groupValues[2]) ?: continue
            val nachsatz = m.groupValues[3]
            val waehrung = currencyIn(m.groupValues[1] + " " + nachsatz, standard)
            val skala = if (nachsatz.isNotBlank()) factorOf(nachsatz) else 1.0
            if (w * skala > 0) return w * skala to waehrung
        }
        return null
    }

    // Cache: first line "Zeitpunkt;Gesamtwert;Waehrung", after that the listings as in the other feeds
    fun persist(zeit: Long, e: Ergebnis): String =
        "$zeit;${e.gesamt?.toLong() ?: 0};${e.waehrung}\n" + Boersenfeeds.persist(e.firmen)

    fun loadFrom(text: String): Pair<Long, Ergebnis>? {
        val kopf = text.substringBefore('\n').split(';')
        if (kopf.size < 3) return null
        val zeit = kopf[0].toLongOrNull() ?: return null
        val gesamt = kopf[1].toDoubleOrNull()?.takeIf { it > 0 }
        return zeit to Ergebnis(Boersenfeeds.loadFrom(text.substringAfter('\n', "")), gesamt, kopf[2])
    }
}
