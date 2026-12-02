package app.tryfolio.engine

// Runde 10, Teil c: Verhalten ohne Netz und Rest der Nachtests. Reine Rechnung, ohne Netz testbar.
object Runde10c {

    private val MONAT_ENDE = Regex("""\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\s+\d{2}\b""")
    private val KLAMMER_ENDE = Regex("""\s*\([A-Z0-9.=^-]{1,12}\)\s*$""")
    private val RECHTSFORM_ENDE = Regex(""",?\s+(Inc\.?|Incorporated|Corporation|Corp\.?|Co\.|Ltd\.?|Limited|plc)\s*$""", RegexOption.IGNORE_CASE)

    // Name einer Zeile aus der Trendliste der Kursquelle in Alltagsform (2540f): Das Kuerzel in Klammern, der Liefermonat eines
    // Terminkontrakts ("Gold Dec 26") und Rechtsform und "The" am Anfang entfallen.
    fun yahooKurzname(name: String): String {
        var n = name.trim()
        n = n.replace(KLAMMER_ENDE, "").replace(MONAT_ENDE, "").trim()
        n = n.replace(RECHTSFORM_ENDE, "").trim().trimEnd(',')
        if (n.startsWith("The ", ignoreCase = true) && n.length > 8) n = n.substring(4)
        return n.ifBlank { name.trim() }
    }

    // Ausschuettungsrendite in Prozent aus den Zahlungen der letzten zwölf Monate und dem Kurs in der Zahlungswaehrung
    // (2540b: Branchen-ETFs ohne Rendite in der Kursantwort stehen sonst mit "k. A." da, obwohl sie ausschuetten).
    fun renditeAusZahlungen(summe12Monate: Double, kurs: Double): Double? =
        if (summe12Monate.isFinite() && kurs.isFinite() && summe12Monate > 0 && kurs > 0) summe12Monate / kurs * 100.0 else null

    // Dividendenrendite in Prozent fuer die Liste (1605): Die fertige Rendite der Quelle und die der letzten zwoelf Monate muessen
    // zusammenpassen. Weichen sie um mehr als ein Drittel voneinander ab, steht in der Liste der kleinere Wert: so rutscht
    // keine Aktie wegen einer falschen Quellenzahl an die Spitze der Sortierung (Michelin, SK hynix). Sonst wie
    // Runde8cLogik.dividendeProzent.
    fun dividendeStimmig(trailingAnteil: Double?, renditeProzent: Double?): Double? {
        val fertig = renditeProzent?.takeIf { it.isFinite() && it >= 0.0 }
        val letzte = trailingAnteil?.takeIf { it.isFinite() && it >= 0.0 }?.times(100.0)
        val wert = when {
            fertig != null && letzte != null && fertig > 0.0 && letzte > 0.0 && maxOf(fertig, letzte) > minOf(fertig, letzte) * 1.5 -> minOf(fertig, letzte)
            else -> fertig ?: letzte ?: return null
        }
        return wert.takeIf { it <= Runde8cLogik.MAX_DIVIDENDE }
    }

    // Kurs-Buchwert-Verhaeltnis ausserhalb der USA (1211): Es gilt KBV = KGV mal Eigenkapitalrendite. Weicht die Zahl der Quelle
    // um mehr als das Doppelte davon ab (Hinterlegungsschein: Kurs in Dollar gegen Buchwert in Landeswaehrung), gilt der Wert
    // aus KGV und Rendite. Fehlt eine der drei Zahlen oder ist es ein US-Wert, bleibt die Zahl der Quelle.
    fun kbvStimmig(kbv: Double, kgv: Double, ekRenditeProzent: Double, land: String): Double {
        if (land.isBlank() || land == "US" || land == "United States") return kbv
        if (!(kbv > 0.0) || !(kgv > 0.0) || !(ekRenditeProzent > 0.0)) return kbv
        if (!kbv.isFinite() || !kgv.isFinite() || !ekRenditeProzent.isFinite()) return kbv
        val gerechnet = kgv * ekRenditeProzent / 100.0
        return if (kbv > gerechnet * 2.0 || kbv < gerechnet / 2.0) gerechnet else kbv
    }

    // Juengstes Quartal, dessen Meldefrist (45 Tage nach Quartalsende) vorbei ist, und die Zahl der Stichtage in stichtage (ISO),
    // die davor liegen (2520). Null, wenn alle Meldungen schon so aktuell sind oder keine Angabe da ist.
    fun faelligeQuartale(stichtage: List<String?>, jetzt: Long): Pair<String, Int>? {
        // Dieselbe Regel nutzt die Pflege der Bestaende (Datenstand13f.faelligerStichtag)
        val ende = Datenstand13f.faelligerStichtag(jetzt)
        val tage = stichtage.mapNotNull { s -> runCatching { java.time.LocalDate.parse(s!!.trim()) }.getOrNull() }
        val davor = tage.count { it < ende }
        if (davor == 0) return null
        return ("Q" + ((ende.monthValue - 1) / 3 + 1) + " " + ende.year) to davor
    }

    // Hat die Kursantwort eine Rendite (Prozent oder Anteil)?
    fun hatRendite(k: Map<String, Double>?): Boolean =
        (k?.get("yield") ?: 0.0) > 0 || (k?.get("trailingAnnualDividendYield") ?: 0.0) > 0

    // Aeltester Abrufzeitpunkt der gemerkten Kurse, die in einen Wert eingehen, solange fuer das Symbol kein frischer Kurs da ist;
    // null, wenn alle Kurse frisch sind (2545: Depotwert auf der Startseite ohne Stand).
    fun aeltesterStand(symbole: List<String>, frisch: (String) -> Boolean, alt: (String) -> Long?): Long? =
        symbole.filter { !frisch(it) }.mapNotNull { alt(it)?.takeIf { t -> t > 0 } }.minOrNull()

    // Verbindungswaechter (2546): Ohne Netz laeuft jeder Abruf einzeln in seine Zeitgrenze, und Seiten mit hundert Abrufen
    // wirken minutenlang eingefroren. Der Waechter erkennt den Ausfall daran, dass seit der letzten Antwort drei Abrufe
    // an mindestens drei verschiedenen Hosts scheiterten. Dann scheitern weitere Abrufe sofort; alle fuenf Sekunden darf
    // einer als Probe durch. Ein einzelner toter Host loest das nie aus, denn andere Hosts antworten dazwischen.
    // Betreiber eines Hosts fuer den Waechter: die letzten zwei Namensteile (query1.finance.yahoo.com und fc.yahoo.com
    // gehoeren beide zu yahoo.com), bei Endungen wie co.uk drei. Ohne Namensliste, damit es ueberall gleich laeuft.
    fun betreiber(host: String): String {
        val teile = host.lowercase().trimEnd('.').split('.').filter { it.isNotEmpty() }
        if (teile.size <= 2 || teile.all { it.all { c -> c.isDigit() } }) return host.lowercase()
        val zweite = setOf("co", "com", "org", "net", "gov", "ac", "edu")
        val n = if (teile.last().length == 2 && teile[teile.size - 2] in zweite) 3 else 2
        return teile.takeLast(n).joinToString(".")
    }

    class Waechter(
        private val fehlerBis: Int = 3,
        private val hostsBis: Int = 3,
        private val probeMs: Long = 5_000L,
        private val fensterMs: Long = 60_000L,
    ) {
        private val fehler = ArrayList<Pair<Long, String>>()
        private var probeAm = 0L
        private var probeLaeuft = false
        private var letzteAntwort = 0L

        // Melder: Ausfall erkannt, Antwort nach einem Ausfall (Netz zurueck). Laufen ausserhalb der Sperre.
        @Volatile var beiAusfall: (() -> Unit)? = null
        @Volatile var beiRueckkehr: (() -> Unit)? = null

        fun antwort(jetzt: Long) {
            val war = synchronized(this) {
                val w = ohneNetz(jetzt)
                letzteAntwort = jetzt
                fehler.clear()
                probeLaeuft = false
                w
            }
            if (war) beiRueckkehr?.invoke()
        }

        fun fehlgeschlagen(jetzt: Long, host: String) {
            val neu = synchronized(this) {
                val vorher = ohneNetz(jetzt)
                fehler.removeAll { jetzt - it.first > fensterMs }
                fehler.add(jetzt to host)
                probeLaeuft = false
                !vorher && ohneNetz(jetzt)
            }
            if (neu) beiAusfall?.invoke()
        }

        // Nach einer Meldung "Netz zurueck": Fehlerstand und Probensperre weg, der naechste Abruf geht sofort durch
        @Synchronized fun zuruecksetzen(jetzt: Long) {
            letzteAntwort = jetzt
            fehler.clear()
            probeLaeuft = false
            probeAm = 0L
        }

        // Verdacht auf fehlendes Netz: genug Fehlschlaege an verschiedenen Hosts ohne Antwort dazwischen
        @Synchronized fun ohneNetz(jetzt: Long): Boolean {
            fehler.removeAll { jetzt - it.first > fensterMs }
            return fehler.size >= fehlerBis && fehler.map { it.second }.distinct().size >= hostsBis
        }

        // true: der Abruf scheitert sofort. Alle probeMs darf ein Abruf als Probe durch; solange er laeuft, scheitern die anderen.
        @Synchronized fun sperren(jetzt: Long): Boolean {
            if (!ohneNetz(jetzt)) return false
            val letzter = fehler.maxOf { it.first }
            if (!probeLaeuft && jetzt - maxOf(letzter, probeAm) >= probeMs) {
                probeAm = jetzt
                probeLaeuft = true
                return false
            }
            return true
        }

        // Eine Probe, die nicht zurueckkam (abgebrochen), blockiert nicht ewig
        @Synchronized fun probeBeendet() { probeLaeuft = false }
    }
}
