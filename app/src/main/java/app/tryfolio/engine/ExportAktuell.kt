package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import app.tryfolio.market.Ausblick
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecBericht

// Pure computations for the block "Was zuletzt passiert ist" in the report (quarterly figures with change against the same quarter of the previous year,
// outlook against expectation, price reaction since the release, the most important news of the last 30 days) and for the sentence on
// customer concentration. Every statement has source and date; what cannot be computed is omitted.
object ExportAktuell {
    private const val TAG_MS = 86_400_000L

    private fun t(de: Boolean, key: String, vararg w: String) = ExportTexte.text(de, key, w.toList())

    // JJJJ-MM-TT as day since 1970; null for an unreadable date
    internal fun epochDayFromIso(s: String): Long? {
        if (s.length < 10 || s[4] != '-' || s[7] != '-') return null
        val y = s.substring(0, 4).toIntOrNull() ?: return null
        val m = s.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val d = s.substring(8, 10).toIntOrNull()?.takeIf { it in 1..31 } ?: return null
        val yy = if (m <= 2) y - 1 else y
        val era = yy.floorDiv(400)
        val yoe = yy - era * 400
        val mp = (m + 9) % 12
        val doy = (153 * mp + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }

    // ------------------------------------------------------------ Quarter

    private val QUARTAL_NR = Regex("^(\\d)Q(\\d{4})$")
    private val QUARTAL_ISO = Regex("^(\\d{4})-(\\d{2})")

    // Count value of a quarter (year times 4 plus quarter); null if the label is unreadable
    private fun keyOf(label: String): Int? {
        QUARTAL_NR.find(label.trim())?.let { m -> return m.groupValues[2].toInt() * 4 + m.groupValues[1].toInt() - 1 }
        QUARTAL_ISO.find(label.trim())?.let { m -> val mo = m.groupValues[2].toInt(); if (mo in 1..12) return m.groupValues[1].toInt() * 4 + (mo - 1) / 3 }
        return null
    }

    // Most recent quarter of the list (by label, otherwise the last); null without revenue and profit
    internal fun latestQuarter(q: List<MarketApi.FinPeriod>): MarketApi.FinPeriod? {
        val brauchbar = q.filter { it.revenue > 0.0 || it.earnings != 0.0 }
        return brauchbar.mapNotNull { p -> keyOf(p.label)?.let { it to p } }.maxByOrNull { it.first }?.second ?: brauchbar.lastOrNull()
    }

    // "3Q2025" as "3. Quartal 2025" ("Q3 2025"), "2025-09-30" as "Quartal bis 30.09.2025"; anything else stays as is
    internal fun quarterName(label: String, de: Boolean): String {
        QUARTAL_NR.find(label.trim())?.let { return t(de, "akt.quartalNr", it.groupValues[1], it.groupValues[2]) }
        if (QUARTAL_ISO.containsMatchIn(label.trim()) && label.trim().length >= 10) return t(de, "akt.quartalBis", ExportFormat.iso(label.trim(), de))
        return label.trim()
    }

    // ------------------------------------------------------------ Outlook against expectation

    private val BETRAG = Regex("(?i)\\$\\s?(\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|\\d+(?:\\.\\d+)?)(?:\\s?(billion|million|bn|m)\\b)?")
    private val UMSATZWORT = Regex("(?i)\\b(revenue|net sales|total sales)\\b")
    private val JAHRESWORT = Regex("(?i)\\b(full[- ]year|annual|for (?:the )?(?:fiscal )?year|fy ?\\d{2,4})\\b")
    private val GESCHAEFTSJAHR = Regex("(?i)\\bfiscal (?:year )?20\\d\\d\\b")
    private val QUARTALWORT = Regex("(?i)\\bquarter\\b")
    private val SPANNE = Regex("(?i)^\\s*(?:to|and|through|-)\\s*$")

    // Revenue from the company's outlook sentence ("Revenue is expected to be $130.0 billion ...") in dollars; null without such a sentence. Sentences on the whole
    // year do not count (the comparison is for the next quarter), for a range the midpoint applies, more than two amounts are not unambiguous.
    internal fun outlookRevenue(saetze: List<String>): Double? {
        for (s in saetze) {
            if (!UMSATZWORT.containsMatchIn(s)) continue
            if (JAHRESWORT.containsMatchIn(s) || (GESCHAEFTSJAHR.containsMatchIn(s) && !QUARTALWORT.containsMatchIn(s))) continue
            val ms = BETRAG.findAll(s).toList()
            // The unit of the first amount may be missing if the following one names it ("$128 to $132 billion")
            fun valueFor(i: Int): Double? {
                val zahl = ms[i].groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
                val einheit = ms.drop(i).firstNotNullOfOrNull { it.groupValues[2].takeIf { u -> u.isNotEmpty() } } ?: return null
                return zahl * (if (einheit.lowercase() in setOf("billion", "bn")) 1e9 else 1e6)
            }
            when (ms.size) {
                1 -> valueFor(0)?.let { return it }
                2 -> if (SPANNE.matches(s.substring(ms[0].range.last + 1, ms[1].range.first))) {
                    val a = valueFor(0)
                    val b = valueFor(1)
                    if (a != null && b != null) return (a + b) / 2.0
                }
            }
        }
        return null
    }

    // ------------------------------------------------------------ Price reaction

    class Reaktion(val aenderung: Double, val refTag: Long, val refKurs: Double, val letzterTag: Long, val letzt: Double)

    // Price since the release: the reference is the last closing price before the release date (so a release before the market opens counts in, for one after
    // the close the move on the release day). Without a price day from the release date on there is no reaction.
    internal fun priceSince(kurve: List<Double>, zeit: List<Long>, meldung: String, zone: java.time.ZoneId = java.time.ZoneOffset.UTC): Reaktion? {
        if (kurve.size < 2 || zeit.size != kurve.size) return null
        val tag = epochDayFromIso(meldung) ?: return null
        val tage = zeit.map { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
        val i = tage.indexOfLast { it < tag }.takeIf { it >= 0 } ?: return null
        val letzt = kurve.size - 1
        if (i >= letzt || tage[letzt] < tag) return null
        val ref = kurve[i]
        val jetzt = kurve[letzt]
        if (!(ref > 0.0) || !(jetzt > 0.0)) return null
        return Reaktion(jetzt / ref - 1.0, tage[i], ref, tage[letzt], jetzt)
    }

    // ------------------------------------------------------------ News

    // The most important news of the last 30 days: first those with the highest weight of the topics of the Waage (downgrade, investigation, figures ...),
    // then the newer ones; the display is newest first
    internal fun mostImportant(liste: List<ExportHilfen.Meldung>, jetztMs: Long, max: Int = 2): List<ExportHilfen.Meldung> {
        val ab = jetztMs - 30L * TAG_MS
        fun weightOf(m: ExportHilfen.Meldung): Double = BullBear.topicsOf(m.titel).maxOfOrNull { it.gewicht } ?: 0.0
        return liste.filter { it.ms in ab..(jetztMs + TAG_MS) }
            .sortedWith(compareByDescending<ExportHilfen.Meldung> { weightOf(it) }.thenByDescending { it.ms })
            .take(max).sortedByDescending { it.ms }
    }

    // ------------------------------------------------------------ The block

    class Eingabe(
        val quartal: MarketApi.FinPeriod?,
        // Change against the same quarter of the previous year in percent per the provider (null if not stated)
        val umsatzWachstum: Double?,
        val gewinnWachstum: Double?,
        val waehrung: String,
        val ausblick: Ausblick.Fund?,
        // Mean revenue expectation of analysts for the next quarter in dollars (null if none), only if the provider reports dollars
        val erwartung: Double?,
        val kurs: List<Double>,
        val kursZeit: List<Long>,
        val kursWaehrung: String,
        val nachrichten: List<ExportHilfen.Meldung>,
        val jetztMs: Long,
        // Fetch date of the provider's figures as text
        val abruf: String,
        // Time zone for price and news data (default: UTC)
        val zeitZone: java.time.ZoneId = java.time.ZoneOffset.UTC,
    )

    fun calculate(e: Eingabe, de: Boolean): ExportDaten.Aktuell? {
        val zeilen = ArrayList<Pair<String, String>>()
        val absaetze = ArrayList<String>()
        fun percentOf(v: Double) = ExportFormat.smartPercent(v, de, true)
        fun amountFor(v: Double) = ExportFormat.compacted(v, de) + (if (e.waehrung.isBlank()) "" else " " + e.waehrung)
        val qRoh = e.quartal?.takeIf { it.revenue > 0.0 || it.earnings != 0.0 }
        // The amounts of a quarter lying more than QuartalFrische.MAX_TAGE back (provider's chart) are not shown, with a note.
        // The change against the same quarter of the previous year comes from other fields of the provider and is already limited
        // to the provider's quarter in the profile.
        val veraltet = qRoh != null && QuartalFrische.isOutdated(qRoh, e.jetztMs)
        val q = qRoh.takeUnless { veraltet }
        val uw = e.umsatzWachstum?.takeIf { it.isFinite() }
        val gw = e.gewinnWachstum?.takeIf { it.isFinite() }
        if (veraltet && qRoh != null) absaetze += t(de, "akt.veraltet", quarterName(qRoh.label, de))
        if (q != null) {
            val name = quarterName(q.label, de)
            if (q.revenue > 0.0) zeilen += t(de, "akt.umsatz", name) to amountFor(q.revenue) + (uw?.let { ", " + t(de, "akt.aenderung", percentOf(it)) } ?: "")
            if (q.earnings != 0.0) zeilen += t(de, "akt.gewinn", name) to amountFor(q.earnings) + (gw?.let { ", " + t(de, "akt.aenderung", percentOf(it)) } ?: "")
        } else {
            uw?.let { zeilen += t(de, "akt.umsatzNur") to t(de, "akt.aenderung", percentOf(it)) }
            gw?.let { zeilen += t(de, "akt.gewinnNur") to t(de, "akt.aenderung", percentOf(it)) }
        }
        val fund = e.ausblick
        var meldungGenutzt = false
        if (fund != null && fund.saetze.isNotEmpty()) {
            val u = outlookRevenue(fund.saetze)
            val erw = e.erwartung?.takeIf { it > 0.0 }
            // If outlook and expectation differ by more than half, they do not belong to the same period or unit: no row
            if (u != null && erw != null && u / erw in 0.5..1.5) {
                absaetze += t(de, "akt.ausblick", ExportFormat.compacted(u, de) + " USD", ExportFormat.compacted(erw, de) + " USD", percentOf((u / erw - 1.0) * 100.0))
                meldungGenutzt = true
            }
        }
        if (fund != null) {
            priceSince(e.kurs, e.kursZeit, fund.datum, e.zeitZone)?.let { r ->
                val w = if (e.kursWaehrung.isBlank()) "" else " " + e.kursWaehrung
                absaetze += t(
                    de, "akt.kurs", ExportFormat.iso(fund.datum, de), ExportFormat.smartShare(r.aenderung, de, true),
                    ExportFormat.priceFor(r.refKurs, de) + w, ExportFormat.dayOf(r.refTag, de), ExportFormat.priceFor(r.letzt, de) + w, ExportFormat.dayOf(r.letzterTag, de),
                )
                meldungGenutzt = true
            }
        }
        val news = mostImportant(e.nachrichten, e.jetztMs).map { ExportDaten.Nachricht(it.titel, it.quelle, ExportFormat.dateOf(it.ms, de, e.zeitZone)) }
        if (zeilen.isEmpty() && absaetze.isEmpty() && news.isEmpty()) return null
        val quellen = ArrayList<String>()
        if (zeilen.isNotEmpty()) quellen += t(de, "akt.quelleZahlen", e.abruf)
        if (meldungGenutzt && fund != null) quellen += t(de, "akt.quelleMeldung", ExportFormat.iso(fund.datum, de))
        if (news.isNotEmpty()) quellen += t(de, "akt.quelleNews")
        return ExportDaten.Aktuell(zeilen, absaetze, news, quellen.joinToString(" "))
    }

    // ------------------------------------------------------------ Customer concentration

    // A sentence on the major customers from the XBRL evaluation of the annual report; null if not stated (then no placeholder). "mehr als 10 %" only appears
    // if all named shares are above that. In the reports customers are often named only by letters.
    fun customerSentence(u: SecBericht.Auswertung, de: Boolean): String? {
        val kunden = u.kunden.filter { (it.k == 1 || it.k == 2) && it.w > 0.0 && it.w <= 1.0 }.sortedByDescending { it.w }.take(5)
        if (kunden.isEmpty()) return null
        val teile = kunden.joinToString(", ") { p ->
            (if (p.k == 1) t(de, "ub.kunde", p.nr) else t(de, "ub.gruppe", p.nr)) + " " + ExportFormat.shareOf(p.w, if (p.w < 0.1) 1 else 0, de)
        }
        val jahr = u.jahr.toString()
        val ueber10 = kunden.all { it.w >= 0.1 }
        var satz = if (ueber10) t(de, "kund.satz10", jahr, t(de, if (kunden.size == 1) "kund.kunde1" else "kund.kundenN", kunden.size.toString()), teile) else t(de, "kund.satz", jahr, teile)
        if (kunden.size >= 2 && kunden.all { it.k == 1 }) satz += " " + t(de, "kund.summe", ExportFormat.shareOf(kunden.sumOf { it.w }, 0, de))
        return satz
    }
}
