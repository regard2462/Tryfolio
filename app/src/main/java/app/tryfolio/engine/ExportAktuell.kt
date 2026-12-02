package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import app.tryfolio.market.Ausblick
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecBericht

// Reine Rechnungen fuer den Block "Was zuletzt passiert ist" im Bericht (Quartalszahlen mit Veraenderung zum Vorjahresquartal,
// Ausblick gegen Erwartung, Kursreaktion seit der Meldung, die wichtigsten Nachrichten der letzten 30 Tage) und fuer den Satz zur
// Kundenkonzentration. Jede Angabe hat Quelle und Datum; was sich nicht rechnen laesst, entfaellt.
object ExportAktuell {
    private const val TAG_MS = 86_400_000L

    private fun t(de: Boolean, key: String, vararg w: String) = ExportTexte.text(de, key, w.toList())

    // JJJJ-MM-TT als Tag seit 1970; null bei unlesbarem Datum
    internal fun tagAusIso(s: String): Long? {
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

    // ------------------------------------------------------------ Quartal

    private val QUARTAL_NR = Regex("^(\\d)Q(\\d{4})$")
    private val QUARTAL_ISO = Regex("^(\\d{4})-(\\d{2})")

    // Zaehlwert eines Quartals (Jahr mal 4 plus Quartal); null, wenn die Bezeichnung unlesbar ist
    private fun schluessel(label: String): Int? {
        QUARTAL_NR.find(label.trim())?.let { m -> return m.groupValues[2].toInt() * 4 + m.groupValues[1].toInt() - 1 }
        QUARTAL_ISO.find(label.trim())?.let { m -> val mo = m.groupValues[2].toInt(); if (mo in 1..12) return m.groupValues[1].toInt() * 4 + (mo - 1) / 3 }
        return null
    }

    // Juengstes Quartal der Liste (nach Bezeichnung, sonst das letzte); null ohne Umsatz und Gewinn
    internal fun juengstesQuartal(q: List<MarketApi.FinPeriod>): MarketApi.FinPeriod? {
        val brauchbar = q.filter { it.revenue > 0.0 || it.earnings != 0.0 }
        return brauchbar.mapNotNull { p -> schluessel(p.label)?.let { it to p } }.maxByOrNull { it.first }?.second ?: brauchbar.lastOrNull()
    }

    // "3Q2025" als "3. Quartal 2025" ("Q3 2025"), "2025-09-30" als "Quartal bis 30.09.2025"; anderes bleibt stehen
    internal fun quartalName(label: String, de: Boolean): String {
        QUARTAL_NR.find(label.trim())?.let { return t(de, "akt.quartalNr", it.groupValues[1], it.groupValues[2]) }
        if (QUARTAL_ISO.containsMatchIn(label.trim()) && label.trim().length >= 10) return t(de, "akt.quartalBis", ExportFormat.iso(label.trim(), de))
        return label.trim()
    }

    // ------------------------------------------------------------ Ausblick gegen Erwartung

    private val BETRAG = Regex("(?i)\\$\\s?(\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|\\d+(?:\\.\\d+)?)(?:\\s?(billion|million|bn|m)\\b)?")
    private val UMSATZWORT = Regex("(?i)\\b(revenue|net sales|total sales)\\b")
    private val JAHRESWORT = Regex("(?i)\\b(full[- ]year|annual|for (?:the )?(?:fiscal )?year|fy ?\\d{2,4})\\b")
    private val GESCHAEFTSJAHR = Regex("(?i)\\bfiscal (?:year )?20\\d\\d\\b")
    private val QUARTALWORT = Regex("(?i)\\bquarter\\b")
    private val SPANNE = Regex("(?i)^\\s*(?:to|and|through|-)\\s*$")

    // Umsatz aus dem Ausblicksatz der Firma ("Revenue is expected to be $130.0 billion ...") in Dollar; null ohne solchen Satz. Saetze zum ganzen
    // Jahr zaehlen nicht (der Vergleich gilt dem naechsten Quartal), bei einer Spanne gilt die Mitte, mehr als zwei Betraege sind nicht eindeutig.
    internal fun ausblickUmsatz(saetze: List<String>): Double? {
        for (s in saetze) {
            if (!UMSATZWORT.containsMatchIn(s)) continue
            if (JAHRESWORT.containsMatchIn(s) || (GESCHAEFTSJAHR.containsMatchIn(s) && !QUARTALWORT.containsMatchIn(s))) continue
            val ms = BETRAG.findAll(s).toList()
            // Die Einheit des ersten Betrags darf fehlen, wenn der folgende sie nennt ("$128 to $132 billion")
            fun wert(i: Int): Double? {
                val zahl = ms[i].groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
                val einheit = ms.drop(i).firstNotNullOfOrNull { it.groupValues[2].takeIf { u -> u.isNotEmpty() } } ?: return null
                return zahl * (if (einheit.lowercase() in setOf("billion", "bn")) 1e9 else 1e6)
            }
            when (ms.size) {
                1 -> wert(0)?.let { return it }
                2 -> if (SPANNE.matches(s.substring(ms[0].range.last + 1, ms[1].range.first))) {
                    val a = wert(0)
                    val b = wert(1)
                    if (a != null && b != null) return (a + b) / 2.0
                }
            }
        }
        return null
    }

    // ------------------------------------------------------------ Kursreaktion

    class Reaktion(val aenderung: Double, val refTag: Long, val refKurs: Double, val letzterTag: Long, val letzt: Double)

    // Kurs seit der Meldung: Bezug ist der letzte Schlusskurs vor dem Meldedatum (so zaehlt eine Meldung vor Boersenbeginn mit, bei einer nach
    // Boersenschluss die Bewegung am Meldetag). Ohne einen Kurstag ab dem Meldedatum gibt es keine Reaktion.
    internal fun kursSeit(kurve: List<Double>, zeit: List<Long>, meldung: String, zone: java.time.ZoneId = java.time.ZoneOffset.UTC): Reaktion? {
        if (kurve.size < 2 || zeit.size != kurve.size) return null
        val tag = tagAusIso(meldung) ?: return null
        val tage = zeit.map { java.time.Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
        val i = tage.indexOfLast { it < tag }.takeIf { it >= 0 } ?: return null
        val letzt = kurve.size - 1
        if (i >= letzt || tage[letzt] < tag) return null
        val ref = kurve[i]
        val jetzt = kurve[letzt]
        if (!(ref > 0.0) || !(jetzt > 0.0)) return null
        return Reaktion(jetzt / ref - 1.0, tage[i], ref, tage[letzt], jetzt)
    }

    // ------------------------------------------------------------ Nachrichten

    // Die wichtigsten Meldungen der letzten 30 Tage: erst die mit dem hoechsten Gewicht der Themen der Waage (Abstufung, Ermittlung, Zahlen ...),
    // dann die neueren; die Anzeige steht neueste zuerst
    internal fun wichtigste(liste: List<ExportHilfen.Meldung>, jetztMs: Long, max: Int = 2): List<ExportHilfen.Meldung> {
        val ab = jetztMs - 30L * TAG_MS
        fun gewicht(m: ExportHilfen.Meldung): Double = BullBear.themen(m.titel).maxOfOrNull { it.gewicht } ?: 0.0
        return liste.filter { it.ms in ab..(jetztMs + TAG_MS) }
            .sortedWith(compareByDescending<ExportHilfen.Meldung> { gewicht(it) }.thenByDescending { it.ms })
            .take(max).sortedByDescending { it.ms }
    }

    // ------------------------------------------------------------ Der Block

    class Eingabe(
        val quartal: MarketApi.FinPeriod?,
        // Veraenderung zum Vorjahresquartal in Prozent laut Anbieter (null ohne Angabe)
        val umsatzWachstum: Double?,
        val gewinnWachstum: Double?,
        val waehrung: String,
        val ausblick: Ausblick.Fund?,
        // Mittlere Umsatzerwartung der Analysten fuer das naechste Quartal in Dollar (null ohne), nur wenn der Anbieter Dollar meldet
        val erwartung: Double?,
        val kurs: List<Double>,
        val kursZeit: List<Long>,
        val kursWaehrung: String,
        val nachrichten: List<ExportHilfen.Meldung>,
        val jetztMs: Long,
        // Abrufdatum der Zahlen des Anbieters als Text
        val abruf: String,
        // Zeitzone fuer Kurs- und Nachrichtendaten (Standard: UTC)
        val zeitZone: java.time.ZoneId = java.time.ZoneOffset.UTC,
    )

    fun berechnen(e: Eingabe, de: Boolean): ExportDaten.Aktuell? {
        val zeilen = ArrayList<Pair<String, String>>()
        val absaetze = ArrayList<String>()
        fun prozent(v: Double) = ExportFormat.prozentKlug(v, de, true)
        fun betrag(v: Double) = ExportFormat.kompakt(v, de) + (if (e.waehrung.isBlank()) "" else " " + e.waehrung)
        val qRoh = e.quartal?.takeIf { it.revenue > 0.0 || it.earnings != 0.0 }
        // Die Beträge eines Quartals, das mehr als QuartalFrische.MAX_TAGE zurueckliegt (Grafik des Anbieters), stehen nicht da, mit Hinweis.
        // Die Veraenderung zum Vorjahresquartal kommt aus anderen Feldern des Anbieters und ist schon im Profil auf das Quartal des Anbieters begrenzt.
        val veraltet = qRoh != null && QuartalFrische.veraltet(qRoh, e.jetztMs)
        val q = qRoh.takeUnless { veraltet }
        val uw = e.umsatzWachstum?.takeIf { it.isFinite() }
        val gw = e.gewinnWachstum?.takeIf { it.isFinite() }
        if (veraltet && qRoh != null) absaetze += t(de, "akt.veraltet", quartalName(qRoh.label, de))
        if (q != null) {
            val name = quartalName(q.label, de)
            if (q.revenue > 0.0) zeilen += t(de, "akt.umsatz", name) to betrag(q.revenue) + (uw?.let { ", " + t(de, "akt.aenderung", prozent(it)) } ?: "")
            if (q.earnings != 0.0) zeilen += t(de, "akt.gewinn", name) to betrag(q.earnings) + (gw?.let { ", " + t(de, "akt.aenderung", prozent(it)) } ?: "")
        } else {
            uw?.let { zeilen += t(de, "akt.umsatzNur") to t(de, "akt.aenderung", prozent(it)) }
            gw?.let { zeilen += t(de, "akt.gewinnNur") to t(de, "akt.aenderung", prozent(it)) }
        }
        val fund = e.ausblick
        var meldungGenutzt = false
        if (fund != null && fund.saetze.isNotEmpty()) {
            val u = ausblickUmsatz(fund.saetze)
            val erw = e.erwartung?.takeIf { it > 0.0 }
            // Weichen Ausblick und Erwartung um mehr als die Haelfte ab, gehoeren sie nicht zum selben Zeitraum oder zur selben Einheit: keine Zeile
            if (u != null && erw != null && u / erw in 0.5..1.5) {
                absaetze += t(de, "akt.ausblick", ExportFormat.kompakt(u, de) + " USD", ExportFormat.kompakt(erw, de) + " USD", prozent((u / erw - 1.0) * 100.0))
                meldungGenutzt = true
            }
        }
        if (fund != null) {
            kursSeit(e.kurs, e.kursZeit, fund.datum, e.zeitZone)?.let { r ->
                val w = if (e.kursWaehrung.isBlank()) "" else " " + e.kursWaehrung
                absaetze += t(
                    de, "akt.kurs", ExportFormat.iso(fund.datum, de), ExportFormat.anteilKlug(r.aenderung, de, true),
                    ExportFormat.preis(r.refKurs, de) + w, ExportFormat.tag(r.refTag, de), ExportFormat.preis(r.letzt, de) + w, ExportFormat.tag(r.letzterTag, de),
                )
                meldungGenutzt = true
            }
        }
        val news = wichtigste(e.nachrichten, e.jetztMs).map { ExportDaten.Nachricht(it.titel, it.quelle, ExportFormat.datum(it.ms, de, e.zeitZone)) }
        if (zeilen.isEmpty() && absaetze.isEmpty() && news.isEmpty()) return null
        val quellen = ArrayList<String>()
        if (zeilen.isNotEmpty()) quellen += t(de, "akt.quelleZahlen", e.abruf)
        if (meldungGenutzt && fund != null) quellen += t(de, "akt.quelleMeldung", ExportFormat.iso(fund.datum, de))
        if (news.isNotEmpty()) quellen += t(de, "akt.quelleNews")
        return ExportDaten.Aktuell(zeilen, absaetze, news, quellen.joinToString(" "))
    }

    // ------------------------------------------------------------ Kundenkonzentration

    // Ein Satz zu den Grosskunden aus der XBRL-Auswertung des Jahresberichts; null ohne Angabe (dann kein Platzhalter). "mehr als 10 %" steht nur,
    // wenn alle genannten Anteile darueber liegen. Kunden sind in den Berichten oft nur mit Buchstaben benannt.
    fun kundenSatz(u: SecBericht.Auswertung, de: Boolean): String? {
        val kunden = u.kunden.filter { (it.k == 1 || it.k == 2) && it.w > 0.0 && it.w <= 1.0 }.sortedByDescending { it.w }.take(5)
        if (kunden.isEmpty()) return null
        val teile = kunden.joinToString(", ") { p ->
            (if (p.k == 1) t(de, "ub.kunde", p.nr) else t(de, "ub.gruppe", p.nr)) + " " + ExportFormat.anteil(p.w, if (p.w < 0.1) 1 else 0, de)
        }
        val jahr = u.jahr.toString()
        val ueber10 = kunden.all { it.w >= 0.1 }
        var satz = if (ueber10) t(de, "kund.satz10", jahr, t(de, if (kunden.size == 1) "kund.kunde1" else "kund.kundenN", kunden.size.toString()), teile) else t(de, "kund.satz", jahr, teile)
        if (kunden.size >= 2 && kunden.all { it.k == 1 }) satz += " " + t(de, "kund.summe", ExportFormat.anteil(kunden.sumOf { it.w }, 0, de))
        return satz
    }
}
