package app.tryfolio.engine

import app.tryfolio.market.Zweitnotiz
import kotlin.math.abs

// Recognise the same company under several symbols (5.94), e.g. SK Hynix in Seoul and as SKHY on the Nasdaq, Novo
// Nordisk in Copenhagen and as an ADR in New York, or Alphabet's share classes A and C. The same name alone is not
// enough, so that different companies with the same name stay separate: in addition, the known country of domicile
// must match or the price in euros must be almost the same.
object GleicheFirma {

    // land: country of domicile according to the catalogue, null if unknown; kursEur: last price in euros, null or 0 without a price.
    data class Eintrag(val symbol: String, val name: String, val land: String?, val kursEur: Double?)

    // Maximum deviation of the euro prices for two listings without a known country to count as the same stock.
    const val KURS_TOLERANZ = 0.03

    private val HINTERLEGUNG = Regex(
        "(?i)[-–,]?\\s*\\b(sponsored\\s+|unsponsored\\s+)?(adrs?|ads|american\\s+depositary\\s+(shares?|receipts?)|global\\s+depositary\\s+receipts?|gdrs?)\\b.*$",
    )
    private val GATTUNG = Regex("(?i)\\b(class|klasse|serie|series)\\s+[a-c]\\b|\\b(ordinary|common)\\s+shares?\\b|\\b(vz|st|pref)\\.?$")

    // Core of the name: without depositary receipt suffix, share class in parentheses or as a word, and legal form.
    fun stemOf(name: String): String {
        var s = name.replace(HINTERLEGUNG, " ").replace(GATTUNG, " ")
        s = Zweitnotiz.searchTerm(s).lowercase()
        return s.replace(app.tryfolio.engine.Muster.re("[^\\p{L}\\p{N}&]+"), " ").trim()
    }

    fun isSameAs(a: Eintrag, b: Eintrag): Boolean {
        if (a.symbol == b.symbol) return true
        val sa = stemOf(a.name)
        if (sa.length < 2 || sa != stemOf(b.name)) return false
        if (a.land != null && b.land != null) return a.land == b.land
        val ka = a.kursEur?.takeIf { it > 0 } ?: return false
        val kb = b.kursEur?.takeIf { it > 0 } ?: return false
        return abs(ka / kb - 1) <= KURS_TOLERANZ
    }

    // Groups of the same company as indices into the list, in the order of first occurrence. Comparison happens only
    // within the same name stems, so that even the whole catalogue is fast.
    fun groupsOf(liste: List<Eintrag>): List<List<Int>> {
        val eltern = IntArray(liste.size) { it }
        fun rootOf(i: Int): Int {
            var x = i
            while (eltern[x] != x) { eltern[x] = eltern[eltern[x]]; x = eltern[x] }
            return x
        }
        liste.indices.groupBy { stemOf(liste[it].name) }.values.forEach { idx ->
            for (i in idx.indices) for (j in i + 1 until idx.size) {
                if (isSameAs(liste[idx[i]], liste[idx[j]])) {
                    val a = rootOf(idx[i]); val b = rootOf(idx[j])
                    if (a != b) eltern[maxOf(a, b)] = minOf(a, b)
                }
            }
        }
        return liste.indices.groupBy { rootOf(it) }.values.toList()
    }

    // Home listing: for companies outside the USA a symbol with an exchange suffix, otherwise one without.
    fun isHomeListing(e: Eintrag): Boolean = if (e.land == null || e.land == "US") '.' !in e.symbol else '.' in e.symbol

    // [0.78] A listing for company lists and heatmaps. schluessel: symbol of the price source or another
    // unique key (companies without a symbol: "#Name"); kennung: symbol on the home exchange according to the source (Moscow
    // Exchange), isin: if known; boersenwert in euros and kursEur: null or 0 if not stated.
    data class Notierung(
        val schluessel: String, val name: String, val land: String?, val boersenwert: Double? = null,
        val kursEur: Double? = null, val kennung: String = "", val isin: String = "",
    )

    // A company with all its listings (indices into the input). haupt: the primary listing (home exchange, otherwise the
    // largest), it provides name, tap target and daily change; boersenwert: value of the company in euros, null if not stated.
    data class Firma(val haupt: Int, val mitglieder: List<Int>, val boersenwert: Double?)

    // Maximum deviation of the market caps for short name and full name to count as the same company. Depositary receipts
    // run up to about a fifth ahead of the home price (TSMC in New York).
    const val WERT_TOLERANZ = 0.25

    // Part of the ISIN that identifies the issuer: in the USA and Canada the six characters after the country (CUSIP), otherwise the
    // first nine characters (then the first word of the name counts as well). Null without a valid ISIN.
    fun isinStem(isin: String): String? {
        val s = isin.trim().uppercase()
        if (s.length != 12 || !s[0].isLetter() || !s[1].isLetter()) return null
        return if (s.startsWith("US") || s.startsWith("CA")) s.substring(0, 8) else s.substring(0, 9)
    }

    // Common and preferred stock on the Moscow Exchange: four letters and the same with an appended P (SBER, SBERP).
    fun isPreferredShareId(a: String, b: String): Boolean {
        if (a.length == b.length) return false
        val (kurz, lang) = if (a.length < b.length) a to b else b to a
        return kurz.length == 4 && lang.length == 5 && lang == kurz + "P" && kurz.all { it in 'A'..'Z' }
    }

    // Prepared data of a listing so that large lists are fast
    private class Kern(val n: Notierung) {
        val stamm = stemOf(n.name)
        val worte = stamm.split(' ').filter { it.isNotBlank() && it != "&" }
        // Short name: a single word of two to six capital letters or digits (TSMC, UMC)
        val kurz: String? = n.name.trim().takeIf { t -> t.length in 2..6 && t.all { it in 'A'..'Z' || it in '0'..'9' } && t.any { it in 'A'..'Z' } }
        val initialen = if (worte.size >= 2) worte.joinToString("") { it.take(1) }.uppercase() else ""
        val kuerzel = HeatmapBeschriftung.tickerOf(n.schluessel).takeIf { !n.schluessel.startsWith("#") && !HeatmapBeschriftung.isDigitsOnly(n.schluessel) }.orEmpty().uppercase()
        val isin = isinStem(n.isin)
        val wert = n.boersenwert?.takeIf { it.isFinite() && it > 0 }
        val eintrag = Eintrag(n.schluessel, n.name, n.land, n.kursEur)
    }

    // Short name k and full name l of the same company: the initials of the full name begin the short name
    // (TSMC, Taiwan Semiconductor), or the symbol of the other listing does (TSM). Only sufficient together with the same
    // country and almost the same market cap.
    private fun isShortForm(k: Kern, l: Kern): Boolean {
        val kurz = k.kurz ?: return false
        if (l.kurz != null || l.worte.size < 2) return false
        if (l.initialen.length >= 2 && kurz.startsWith(l.initialen)) return true
        return l.kuerzel.length >= 3 && kurz.startsWith(l.kuerzel)
    }

    private fun isSameGroup(a: Kern, b: Kern): Boolean {
        if (a.n.schluessel == b.n.schluessel) return true
        if (a.stamm.length >= 2 && a.stamm == b.stamm) {
            if (a.n.land != null && b.n.land != null) return a.n.land == b.n.land
            val ka = a.n.kursEur?.takeIf { it > 0 }
            val kb = b.n.kursEur?.takeIf { it > 0 }
            if (ka != null && kb != null && abs(ka / kb - 1) <= KURS_TOLERANZ) return true
        }
        // Everything else only within the same known country
        if (a.n.land == null || a.n.land != b.n.land) return false
        if (a.isin != null && a.isin == b.isin) {
            if (a.isin.length == 8) return true
            if (a.worte.isNotEmpty() && a.worte.first() == b.worte.firstOrNull()) return true
        }
        if (a.n.kennung.isNotBlank() && b.n.kennung.isNotBlank() && isPreferredShareId(a.n.kennung, b.n.kennung)) return true
        val wa = a.wert ?: return false
        val wb = b.wert ?: return false
        if (maxOf(wa, wb) / minOf(wa, wb) - 1 > WERT_TOLERANZ) return false
        return isShortForm(a, b) || isShortForm(b, a)
    }

    // Same company: same name stem in the same country (or almost the same euro price), same issuer according to ISIN,
    // common and preferred stock according to the exchange's identifier, or short name and full name with almost the same market cap.
    // A longer name alone (Gazprom, Gazprom Neft) is a different company.
    fun isTheSameCompany(a: Notierung, b: Notierung): Boolean = isSameGroup(Kern(a), Kern(b))

    // Merge listings into companies, in the order of first occurrence. Applies to every country and every list.
    fun mergeEntries(liste: List<Notierung>): List<Firma> {
        val kerne = liste.map { Kern(it) }
        val eltern = IntArray(liste.size) { it }
        fun rootOf(i: Int): Int {
            var x = i
            while (eltern[x] != x) { eltern[x] = eltern[eltern[x]]; x = eltern[x] }
            return x
        }
        fun verify(idx: List<Int>) {
            for (i in idx.indices) for (j in i + 1 until idx.size) {
                val a = rootOf(idx[i]); val b = rootOf(idx[j])
                if (a != b && isSameGroup(kerne[idx[i]], kerne[idx[j]])) eltern[maxOf(a, b)] = minOf(a, b)
            }
        }
        // Same name stem, same ISIN stem, same identifier without P: each compared only within the group
        liste.indices.groupBy { kerne[it].stamm }.values.forEach { if (it.size > 1) verify(it) }
        liste.indices.filter { kerne[it].isin != null }.groupBy { kerne[it].isin }.values.forEach { if (it.size > 1) verify(it) }
        liste.indices.filter { kerne[it].n.kennung.length in 4..5 }.groupBy { kerne[it].n.kennung.take(4) + "|" + kerne[it].n.land }.values.forEach { if (it.size > 1) verify(it) }
        // Short names against the remaining listings of the same country
        liste.indices.filter { kerne[it].n.land != null }.groupBy { kerne[it].n.land }.values.forEach { land ->
            val kurze = land.filter { kerne[it].kurz != null && kerne[it].wert != null }
            if (kurze.isEmpty()) return@forEach
            for (k in kurze) for (l in land) {
                if (k == l) continue
                val a = rootOf(k); val b = rootOf(l)
                if (a != b && isSameGroup(kerne[k], kerne[l])) eltern[maxOf(a, b)] = minOf(a, b)
            }
        }
        return liste.indices.groupBy { rootOf(it) }.values.map { g ->
            if (g.size == 1) return@map Firma(g[0], g, kerne[g[0]].wert)
            // Primary listing: home exchange (companies without a symbol count as such), among these the one with the largest value
            val daheim = g.filter { kerne[it].n.schluessel.startsWith("#") || isHomeListing(kerne[it].eintrag) }.ifEmpty { g }
            val haupt = daheim.maxWith(compareBy<Int> { kerne[it].wert ?: 0.0 }.thenBy { -it })
            Firma(haupt, g, kerne[haupt].wert ?: g.mapNotNull { kerne[it].wert }.maxOrNull())
        }
    }
}
