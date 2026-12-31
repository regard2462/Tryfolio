package app.tryfolio.engine

import app.tryfolio.market.Fda
import java.time.LocalDate

// preparation of the FDA data for display (0.80): readable brand names, short names and short reasons of recalls,
// merging identical approvals and recalls, month axis of the timeline. Without UI, so that it is testable.
object FdaAnzeige {

    // ------------------------------------------------------------ Names

    private val MARKEN_SCHREIBUNG = mapOf(
        "FLEXTOUCH" to "FlexTouch", "FLEXPEN" to "FlexPen", "KWIKPEN" to "KwikPen", "SOLOSTAR" to "SoloStar", "FLEXPRO" to "FlexPro",
        "PREFILLED" to "Prefilled", "AUTOINJECTOR" to "AutoInjector", "SENSOREADY" to "SensoReady", "TAIHO" to "Taiho",
    )

    // capitalized FDA brands into normal spelling: „AWIQLI FLEXTOUCH“ becomes „Awiqli FlexTouch“. Short words
    // (XR, ER) stay capitalized; names with lowercase letters stay unchanged.
    fun brandName(marke: String): String {
        val roh = marke.replace(Regex("\\s+"), " ").trim()
        if (roh.isEmpty() || roh.any { it.isLowerCase() }) return roh
        return roh.split(' ').joinToString(" ") { wort ->
            MARKEN_SCHREIBUNG[wort] ?: wort.split('-').joinToString("-") { teil ->
                if (teil.length <= 2 || teil.any { it.isDigit() }) teil else teil.lowercase().replaceFirstChar { it.uppercase() }
            }
        }
    }

    // active ingredient in lowercase, only the first letter capital: „SEMAGLUTIDE“ becomes „Semaglutide“.
    fun ingredientName(wirkstoff: String): String =
        wirkstoff.replace(Regex("\\s+"), " ").trim().lowercase().replaceFirstChar { it.uppercase() }

    // shortens at a word boundary to at most max characters, without ellipsis. If the remainder ends on a filler word or
    // punctuation mark, that is dropped too.
    fun trimDown(text: String, max: Int): String {
        val t = text.replace(Regex("\\s+"), " ").trim()
        if (t.length <= max) return t.trimEnd('.', ',', ';', ':', '-')
        var s = t.substring(0, max + 1).substringBeforeLast(' ', t.substring(0, max))
        val fuell = setOf("and", "or", "of", "the", "to", "for", "with", "in", "a", "an", "on", "by", "from", "due", "der", "die", "das", "des", "den", "dem", "und", "oder", "von", "mit", "im", "zu", "zur", "zum", "für", "bei")
        while (true) {
            s = s.trimEnd('.', ',', ';', ':', '-', '(', ' ')
            val letzt = s.substringAfterLast(' ', "")
            if (letzt.isNotEmpty() && letzt.lowercase() in fuell) s = s.substring(0, s.length - letzt.length) else break
        }
        return s
    }

    // ------------------------------------------------------------ Recalls

    private val STAERKE = Regex(
        "\\d[\\d.,]*\\s?(?:mg|mcg|µg|ug|g|ml|l|iu|units?|u|%|mmol|meq)(?![A-Za-z])" +
            "(?:\\s?/\\s?[\\d.,]*\\s?(?:ml|l|mg|g|dose|actuation|spray|vial|pen)(?![A-Za-z]))?",
        RegexOption.IGNORE_CASE,
    )

    private val FORMEN = setOf(
        "injection", "injectable", "tablets", "tablet", "capsules", "capsule", "solution", "suspension", "cream", "ointment", "gel",
        "patch", "spray", "powder", "kit", "oral", "usp", "for", "and", "pens", "pen", "syringe", "syringes", "vial", "vials",
    )

    private fun smoothed(s: String) = s.replace(Regex("\\s+"), " ").trim()

    // strength from the product description („1 mg/0.5 mL“), otherwise null.
    fun strengthOf(beschreibung: String): String? = STAERKE.find(smoothed(beschreibung))?.value?.trim()

    // short product name: text up to the first comma, without parenthesized addition (active ingredient), without dosage form at the end and without
    // strength; at most 40 characters, at a word boundary.
    // For medical devices (geraet) the strength is not removed: model names such as „780G“ are not a dosage.
    fun fdaProductName(beschreibung: String, geraet: Boolean = false): String {
        val roh = smoothed(beschreibung)
        var name = roh.substringBefore(',').replace(Regex("\\s*\\([^)]*\\)"), "").trim()
        val st = if (geraet) null else STAERKE.find(roh)
        if (st != null) {
            val start = name.indexOf(st.value.trim())
            if (start > 0) name = name.substring(0, start).trim()
        }
        val worte = name.split(' ').filter { it.isNotBlank() }.toMutableList()
        while (worte.size > 1 && worte.last().trimEnd('.').lowercase() in FORMEN) worte.removeAt(worte.lastIndex)
        name = brandName(worte.joinToString(" "))
        if (name.isBlank()) name = roh
        return trimDown(name, 40)
    }

    // short reason: the original reason up to the first colon, otherwise the first sentence; to 70 characters at a word boundary.
    fun shortRecallReason(grund: String): String {
        val roh = smoothed(grund)
        val vorDoppelpunkt = roh.substringBefore(':').trim()
        val erste = if (roh.contains(':') && vorDoppelpunkt.length >= 4) vorDoppelpunkt
        else roh.split(Regex("\\.\\s+(?=[A-Z])")).first()
        return trimDown(erste, 70)
    }

    // one row of the recall list: one or more recalls with the same product, reason, date and same class.
    class RueckrufZeile(
        val name: String,
        val staerke: String?,
        val packungen: Int,
        val grund: String,
        val klasse: Int,
        val geraet: Boolean,
        val laufend: Boolean,
        val tag: String,
        val beschreibungen: List<String>,
        val gruende: List<String>,
        val schluessel: String,
    )

    // identical products with identical reason on the same day (Wegovy 1 mg and 0.5 mg) become one row. Sorted by class
    // (I first, unknown last), then newest first.
    fun recallRows(liste: List<Fda.Rueckruf>): List<RueckrufZeile> {
        class Schluessel(val name: String, val grund: String, val tag: String, val klasse: Int, val geraet: Boolean)
        val gruppen = LinkedHashMap<String, MutableList<Pair<Fda.Rueckruf, Schluessel>>>()
        for (r in liste) {
            val k = Schluessel(fdaProductName(r.produkt, r.geraet), shortRecallReason(r.grund), r.tag, r.klasse, r.geraet)
            val id = listOf(k.name.lowercase(), k.grund.lowercase(), k.tag, k.klasse, k.geraet).joinToString("|")
            gruppen.getOrPut(id) { ArrayList() }.add(r to k)
        }
        return gruppen.values.map { g ->
            val (erster, k) = g.first()
            val staerken = if (g.first().first.geraet) emptyList() else g.mapNotNull { strengthOf(it.first.produkt) }.distinct()
            RueckrufZeile(
                name = k.name,
                staerke = if (g.size == 1) staerken.firstOrNull() else null,
                packungen = g.size,
                grund = k.grund,
                klasse = k.klasse,
                geraet = k.geraet,
                laufend = g.any { it.first.laufend },
                tag = k.tag,
                beschreibungen = g.map { it.first.produkt }.distinct(),
                gruende = g.map { it.first.grund }.distinct(),
                schluessel = erster.nummer,
            )
        }.sortedWith(compareBy<RueckrufZeile> { if (it.klasse == 0) 9 else it.klasse }.thenByDescending { it.tag })
    }

    // ------------------------------------------------------------ Approvals

    // one row per brand: newest date, all types, number of approvals.
    class ZulassungsZeile(
        val marke: String,
        val wirkstoff: String,
        val arten: List<Fda.Art>,
        val vorrang: Boolean,
        val anzahl: Int,
        val tag: String,
        val tage: List<String>,
    )

    fun approvalRows(liste: List<Fda.Zulassung>): List<ZulassungsZeile> {
        val gruppen = LinkedHashMap<String, MutableList<Fda.Zulassung>>()
        for (z in liste) {
            val name = brandName(z.marke).ifBlank { ingredientName(z.wirkstoff) }.ifBlank { z.nummer }
            gruppen.getOrPut(name.lowercase()) { ArrayList() }.add(z)
        }
        return gruppen.values.map { g ->
            val erste = g.first()
            val name = brandName(erste.marke).ifBlank { ingredientName(erste.wirkstoff) }.ifBlank { erste.nummer }
            val wirkstoff = ingredientName(g.firstOrNull { it.wirkstoff.isNotBlank() }?.wirkstoff.orEmpty())
            ZulassungsZeile(
                marke = name,
                wirkstoff = if (wirkstoff.equals(name, ignoreCase = true)) "" else wirkstoff,
                arten = g.map { it.art }.distinct().sorted(),
                vorrang = g.any { it.vorrang },
                anzahl = g.size,
                tag = g.maxOf { it.tag },
                tage = g.map { it.tag },
            )
        }.sortedByDescending { it.tag }
    }

    // ------------------------------------------------------------ Month axis

    // twelve calendar months, the last is the month of bis.
    class Achse(val von: LocalDate, val tage: Int) {
        fun monthOf(i: Int): LocalDate = von.plusMonths(i.toLong())
    }

    fun axisFor(bis: LocalDate): Achse {
        val von = bis.withDayOfMonth(1).minusMonths(11)
        val ende = bis.withDayOfMonth(1).plusMonths(1)
        return Achse(von, (ende.toEpochDay() - von.toEpochDay()).toInt())
    }

    // position of a date (YYYY-MM-DD) on the axis from 0 to 1 (middle of the day); null if unreadable or outside.
    fun position(tagIso: String, a: Achse): Float? {
        val t = runCatching { LocalDate.parse(tagIso.trim().take(10)) }.getOrNull() ?: return null
        val d = t.toEpochDay() - a.von.toEpochDay()
        if (d < 0 || d >= a.tage) return null
        return ((d + 0.5) / a.tage).toFloat()
    }
}
