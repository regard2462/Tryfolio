package app.tryfolio.engine

// Round 10, part c: behavior without network and remainder of the retests. Pure calculation, testable without network.
object Runde10c {

    private val MONAT_ENDE = Regex("""\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\s+\d{2}\b""")
    private val KLAMMER_ENDE = Regex("""\s*\([A-Z0-9.=^-]{1,12}\)\s*$""")
    private val RECHTSFORM_ENDE = Regex(""",?\s+(Inc\.?|Incorporated|Corporation|Corp\.?|Co\.|Ltd\.?|Limited|plc)\s*$""", RegexOption.IGNORE_CASE)

    // Name of a row from the price source's trending list in everyday form (2540f): the ticker in parentheses, the delivery month of a
    // futures contract ("Gold Dec 26"), the legal form and "The" at the start are dropped.
    fun yahooShortName(name: String): String {
        var n = name.trim()
        n = n.replace(KLAMMER_ENDE, "").replace(MONAT_ENDE, "").trim()
        n = n.replace(RECHTSFORM_ENDE, "").trim().trimEnd(',')
        if (n.startsWith("The ", ignoreCase = true) && n.length > 8) n = n.substring(4)
        return n.ifBlank { name.trim() }
    }

    // Distribution yield in percent from the payments of the last twelve months and the price in the payment currency
    // (2540b: sector ETFs without a yield in the price response otherwise show "k. A." (n/a) although they distribute).
    fun yieldFromPayments(summe12Monate: Double, kurs: Double): Double? =
        if (summe12Monate.isFinite() && kurs.isFinite() && summe12Monate > 0 && kurs > 0) summe12Monate / kurs * 100.0 else null

    // Dividend yield in percent for the list (1605): the source's ready-made yield and that of the last twelve months must
    // fit together. If they differ by more than a third, the list shows the smaller value: that way
    // no stock slides to the top of the sorting because of a wrong source figure (Michelin, SK hynix). Otherwise as
    // Runde8cLogik.dividendeProzent.
    fun consistentDividendShare(trailingAnteil: Double?, renditeProzent: Double?): Double? {
        val fertig = renditeProzent?.takeIf { it.isFinite() && it >= 0.0 }
        val letzte = trailingAnteil?.takeIf { it.isFinite() && it >= 0.0 }?.times(100.0)
        val wert = when {
            fertig != null && letzte != null && fertig > 0.0 && letzte > 0.0 && maxOf(fertig, letzte) > minOf(fertig, letzte) * 1.5 -> minOf(fertig, letzte)
            else -> fertig ?: letzte ?: return null
        }
        return wert.takeIf { it <= Runde8cLogik.MAX_DIVIDENDE }
    }

    // Price-to-book ratio outside the USA (1211): P/B = P/E times return on equity applies. If the source's figure differs
    // by more than double from it (depositary receipt: price in dollars against book value in local currency), the value
    // from P/E and return applies. If one of the three figures is missing or it is a US security, the source's figure stays.
    fun consistentPb(kbv: Double, kgv: Double, ekRenditeProzent: Double, land: String): Double {
        if (land.isBlank() || land == "US" || land == "United States") return kbv
        if (!(kbv > 0.0) || !(kgv > 0.0) || !(ekRenditeProzent > 0.0)) return kbv
        if (!kbv.isFinite() || !kgv.isFinite() || !ekRenditeProzent.isFinite()) return kbv
        val gerechnet = kgv * ekRenditeProzent / 100.0
        return if (kbv > gerechnet * 2.0 || kbv < gerechnet / 2.0) gerechnet else kbv
    }

    // Latest quarter whose filing deadline (45 days after quarter end) has passed, and the number of reference dates in stichtage (ISO)
    // that lie before it (2520). Null if all filings are already that current or no information is there.
    fun dueQuarters(stichtage: List<String?>, jetzt: Long): Pair<String, Int>? {
        // The maintenance of the data sets uses the same rule (Datenstand13f.dueReferenceDate)
        val ende = Datenstand13f.dueReferenceDate(jetzt)
        val tage = stichtage.mapNotNull { s -> runCatching { java.time.LocalDate.parse(s!!.trim()) }.getOrNull() }
        val davor = tage.count { it < ende }
        if (davor == 0) return null
        return ("Q" + ((ende.monthValue - 1) / 3 + 1) + " " + ende.year) to davor
    }

    // Does the price response have a yield (percent or fraction)?
    fun hasDividendYield(k: Map<String, Double>?): Boolean =
        (k?.get("yield") ?: 0.0) > 0 || (k?.get("trailingAnnualDividendYield") ?: 0.0) > 0

    // Oldest fetch time of the remembered prices that go into a value, as long as there is no fresh price for the symbol;
    // null if all prices are fresh (2545: portfolio value on the start page without state).
    fun oldestAsOf(symbole: List<String>, frisch: (String) -> Boolean, alt: (String) -> Long?): Long? =
        symbole.filter { !frisch(it) }.mapNotNull { alt(it)?.takeIf { t -> t > 0 } }.minOrNull()

    // Connection watchdog (2546): without network every fetch runs into its time limit one by one, and pages with a hundred fetches
    // appear frozen for minutes. The watchdog recognizes the outage by the fact that since the last response three fetches
    // to at least three different hosts have failed. Then further fetches fail immediately; every five seconds
    // one may pass as a probe. A single dead host never triggers this, because other hosts respond in between.
    // Operator of a host for the watchdog: the last two name parts (query1.finance.yahoo.com and fc.yahoo.com
    // both belong to yahoo.com), with endings like co.uk three. Without a name list, so that it runs the same everywhere.
    fun hostOperator(host: String): String {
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

        // Reporters: outage detected, response after an outage (network back). Run outside the lock.
        @Volatile var beiAusfall: (() -> Unit)? = null
        @Volatile var beiRueckkehr: (() -> Unit)? = null

        fun answerFor(jetzt: Long) {
            val war = synchronized(this) {
                val w = withoutNetwork(jetzt)
                letzteAntwort = jetzt
                fehler.clear()
                probeLaeuft = false
                w
            }
            if (war) beiRueckkehr?.invoke()
        }

        fun recordFailure(jetzt: Long, host: String) {
            val neu = synchronized(this) {
                val vorher = withoutNetwork(jetzt)
                fehler.removeAll { jetzt - it.first > fensterMs }
                fehler.add(jetzt to host)
                probeLaeuft = false
                !vorher && withoutNetwork(jetzt)
            }
            if (neu) beiAusfall?.invoke()
        }

        // After a "network back" report: error state and probe lock cleared, the next fetch goes through immediately
        @Synchronized fun resetState(jetzt: Long) {
            letzteAntwort = jetzt
            fehler.clear()
            probeLaeuft = false
            probeAm = 0L
        }

        // Suspicion of a missing network: enough failures at different hosts without a response in between
        @Synchronized fun withoutNetwork(jetzt: Long): Boolean {
            fehler.removeAll { jetzt - it.first > fensterMs }
            return fehler.size >= fehlerBis && fehler.map { it.second }.distinct().size >= hostsBis
        }

        // true: the fetch fails immediately. Every probeMs one fetch may pass as a probe; while it runs, the others fail.
        @Synchronized fun shouldBlock(jetzt: Long): Boolean {
            if (!withoutNetwork(jetzt)) return false
            val letzter = fehler.maxOf { it.first }
            if (!probeLaeuft && jetzt - maxOf(letzter, probeAm) >= probeMs) {
                probeAm = jetzt
                probeLaeuft = true
                return false
            }
            return true
        }

        // A probe that did not come back (cancelled) does not block forever
        @Synchronized fun endProbe() { probeLaeuft = false }
    }
}
