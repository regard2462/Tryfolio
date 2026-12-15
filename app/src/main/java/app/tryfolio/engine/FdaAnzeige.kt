package app.tryfolio.engine

import app.tryfolio.market.Fda
import java.time.LocalDate

// Aufbereitung der FDA-Daten fuer die Anzeige (0.80): lesbare Markennamen, Kurznamen und Kurzgruende der Rueckrufe,
// Zusammenfassen gleicher Zulassungen und Rueckrufe, Monatsachse der Zeitleiste. Ohne Oberflaeche, damit testbar.
object FdaAnzeige {

    // ------------------------------------------------------------ Namen

    private val MARKEN_SCHREIBUNG = mapOf(
        "FLEXTOUCH" to "FlexTouch", "FLEXPEN" to "FlexPen", "KWIKPEN" to "KwikPen", "SOLOSTAR" to "SoloStar", "FLEXPRO" to "FlexPro",
        "PREFILLED" to "Prefilled", "AUTOINJECTOR" to "AutoInjector", "SENSOREADY" to "SensoReady", "TAIHO" to "Taiho",
    )

    // Grossgeschriebene Marken der FDA in normale Schreibweise: „AWIQLI FLEXTOUCH“ wird „Awiqli FlexTouch“. Kurze Woerter
    // (XR, ER) bleiben gross; Namen mit Kleinbuchstaben bleiben unveraendert.
    fun markenName(marke: String): String {
        val roh = marke.replace(Regex("\\s+"), " ").trim()
        if (roh.isEmpty() || roh.any { it.isLowerCase() }) return roh
        return roh.split(' ').joinToString(" ") { wort ->
            MARKEN_SCHREIBUNG[wort] ?: wort.split('-').joinToString("-") { teil ->
                if (teil.length <= 2 || teil.any { it.isDigit() }) teil else teil.lowercase().replaceFirstChar { it.uppercase() }
            }
        }
    }

    // Wirkstoff klein geschrieben, nur der Anfang gross: „SEMAGLUTIDE“ wird „Semaglutide“.
    fun wirkstoffName(wirkstoff: String): String =
        wirkstoff.replace(Regex("\\s+"), " ").trim().lowercase().replaceFirstChar { it.uppercase() }

    // Kuerzt an einer Wortgrenze auf hoechstens max Zeichen, ohne Auslassungszeichen. Endet der Rest auf ein Fuellwort oder
    // Satzzeichen, faellt auch das weg.
    fun kuerzen(text: String, max: Int): String {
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

    // ------------------------------------------------------------ Rueckrufe

    private val STAERKE = Regex(
        "\\d[\\d.,]*\\s?(?:mg|mcg|µg|ug|g|ml|l|iu|units?|u|%|mmol|meq)(?![A-Za-z])" +
            "(?:\\s?/\\s?[\\d.,]*\\s?(?:ml|l|mg|g|dose|actuation|spray|vial|pen)(?![A-Za-z]))?",
        RegexOption.IGNORE_CASE,
    )

    private val FORMEN = setOf(
        "injection", "injectable", "tablets", "tablet", "capsules", "capsule", "solution", "suspension", "cream", "ointment", "gel",
        "patch", "spray", "powder", "kit", "oral", "usp", "for", "and", "pens", "pen", "syringe", "syringes", "vial", "vials",
    )

    private fun glatt(s: String) = s.replace(Regex("\\s+"), " ").trim()

    // Stärke aus der Produktbeschreibung („1 mg/0.5 mL“), sonst null.
    fun staerke(beschreibung: String): String? = STAERKE.find(glatt(beschreibung))?.value?.trim()

    // Kurzer Produktname: Text bis zum ersten Komma, ohne Klammerzusatz (Wirkstoff), ohne Darreichungsform am Ende und ohne
    // Staerke; hoechstens 40 Zeichen, an einer Wortgrenze.
    // Bei Medizinprodukten (geraet) entfaellt die Staerke: Typenbezeichnungen wie „780G“ sind keine Dosierung.
    fun produktName(beschreibung: String, geraet: Boolean = false): String {
        val roh = glatt(beschreibung)
        var name = roh.substringBefore(',').replace(Regex("\\s*\\([^)]*\\)"), "").trim()
        val st = if (geraet) null else STAERKE.find(roh)
        if (st != null) {
            val start = name.indexOf(st.value.trim())
            if (start > 0) name = name.substring(0, start).trim()
        }
        val worte = name.split(' ').filter { it.isNotBlank() }.toMutableList()
        while (worte.size > 1 && worte.last().trimEnd('.').lowercase() in FORMEN) worte.removeAt(worte.lastIndex)
        name = markenName(worte.joinToString(" "))
        if (name.isBlank()) name = roh
        return kuerzen(name, 40)
    }

    // Kurzgrund: der Original-Grund bis zum ersten Doppelpunkt, sonst der erste Satz; an einer Wortgrenze auf 70 Zeichen.
    fun grundKurz(grund: String): String {
        val roh = glatt(grund)
        val vorDoppelpunkt = roh.substringBefore(':').trim()
        val erste = if (roh.contains(':') && vorDoppelpunkt.length >= 4) vorDoppelpunkt
        else roh.split(Regex("\\.\\s+(?=[A-Z])")).first()
        return kuerzen(erste, 70)
    }

    // Eine Zeile der Rueckrufliste: ein oder mehrere Rueckrufe mit gleichem Produkt, Grund, Datum und gleicher Klasse.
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

    // Gleiche Produkte mit gleichem Grund am selben Tag (Wegovy 1 mg und 0,5 mg) werden eine Zeile. Sortiert nach Klasse
    // (I zuerst, unbekannt zuletzt), dann neueste zuerst.
    fun rueckrufZeilen(liste: List<Fda.Rueckruf>): List<RueckrufZeile> {
        class Schluessel(val name: String, val grund: String, val tag: String, val klasse: Int, val geraet: Boolean)
        val gruppen = LinkedHashMap<String, MutableList<Pair<Fda.Rueckruf, Schluessel>>>()
        for (r in liste) {
            val k = Schluessel(produktName(r.produkt, r.geraet), grundKurz(r.grund), r.tag, r.klasse, r.geraet)
            val id = listOf(k.name.lowercase(), k.grund.lowercase(), k.tag, k.klasse, k.geraet).joinToString("|")
            gruppen.getOrPut(id) { ArrayList() }.add(r to k)
        }
        return gruppen.values.map { g ->
            val (erster, k) = g.first()
            val staerken = if (g.first().first.geraet) emptyList() else g.mapNotNull { staerke(it.first.produkt) }.distinct()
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

    // ------------------------------------------------------------ Zulassungen

    // Eine Zeile je Marke: neuestes Datum, alle Arten, Zahl der Zulassungen.
    class ZulassungsZeile(
        val marke: String,
        val wirkstoff: String,
        val arten: List<Fda.Art>,
        val vorrang: Boolean,
        val anzahl: Int,
        val tag: String,
        val tage: List<String>,
    )

    fun zulassungsZeilen(liste: List<Fda.Zulassung>): List<ZulassungsZeile> {
        val gruppen = LinkedHashMap<String, MutableList<Fda.Zulassung>>()
        for (z in liste) {
            val name = markenName(z.marke).ifBlank { wirkstoffName(z.wirkstoff) }.ifBlank { z.nummer }
            gruppen.getOrPut(name.lowercase()) { ArrayList() }.add(z)
        }
        return gruppen.values.map { g ->
            val erste = g.first()
            val name = markenName(erste.marke).ifBlank { wirkstoffName(erste.wirkstoff) }.ifBlank { erste.nummer }
            val wirkstoff = wirkstoffName(g.firstOrNull { it.wirkstoff.isNotBlank() }?.wirkstoff.orEmpty())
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

    // ------------------------------------------------------------ Monatsachse

    // Zwoelf Kalendermonate, der letzte ist der Monat von bis.
    class Achse(val von: LocalDate, val tage: Int) {
        fun monat(i: Int): LocalDate = von.plusMonths(i.toLong())
    }

    fun achse(bis: LocalDate): Achse {
        val von = bis.withDayOfMonth(1).minusMonths(11)
        val ende = bis.withDayOfMonth(1).plusMonths(1)
        return Achse(von, (ende.toEpochDay() - von.toEpochDay()).toInt())
    }

    // Lage eines Datums (JJJJ-MM-TT) auf der Achse von 0 bis 1 (Mitte des Tages); null, wenn unlesbar oder ausserhalb.
    fun position(tagIso: String, a: Achse): Float? {
        val t = runCatching { LocalDate.parse(tagIso.trim().take(10)) }.getOrNull() ?: return null
        val d = t.toEpochDay() - a.von.toEpochDay()
        if (d < 0 || d >= a.tage) return null
        return ((d + 0.5) / a.tage).toFloat()
    }
}
