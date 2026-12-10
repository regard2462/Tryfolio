package app.tryfolio.engine

import app.tryfolio.engine.RedditAuswertung.Beitrag
import app.tryfolio.engine.Stimmungsbarometer.Barometer

// KI-Foren: Stimmung in acht Reddit-Foren zu KI, gerechnet auf dem Geraet aus den neuesten Beitraegen (eigener Reddit-Zugang
// ueber die Schnittstelle von Reddit oder das Archiv Arctic Shift, market/KiForenAbruf.kt). Drei Messgroessen, alle mit Wortregeln ohne Modell:
// 1. Aktivitaet je Forum: Beitraege der letzten 24 Stunden gegen den Schnitt je 24 Stunden der bis zu 13 Tage davor.
// 2. Nennungen boersennotierter KI-Werte in Titel und Text (Name, Kuerzel, uebliche Schreibweisen).
// 3. Ton: Woerter der Zuversicht gegen Woerter der Sorge, nur in Beitraegen mit Boersenbezug. Grob, keine Empfehlung.
object KiForen {

    const val TAG = 86_400_000L

    // Foren, die geprueft und fuer oeffentlich befunden wurden (Archiv kennt sie alle, Probeabruf 17.11.2026).
    val SUBS = listOf("LocalLLaMA", "artificial", "AI_Agents", "MachineLearning", "ChatGPT", "singularity", "OpenAI", "NVDA_Stock")

    // In diesen Foren hat jeder Beitrag Boersenbezug.
    private val BOERSEN_SUBS = setOf("nvda_stock")

    // Wie weit der Abruf zurueckreichen soll: 24 Stunden plus 13 Tage Vergleich.
    const val TAGE = 14

    // Mindestzahl Beitraege mit klarem Ton fuer den Wert (sieben Tage) und fuer einen Punkt im Verlauf (ein Tag).
    const val MIN_RICHTUNG = 20
    const val MIN_TAG = 8

    // Zeitpunkt als ISO-Text (UTC), fuer den Parameter before der Abfrage; ohne java.time.
    fun iso(ms: Long): String {
        val s = ms.floorDiv(1000L)
        val tage = s.floorDiv(86_400L)
        val rest = (s - tage * 86_400L).toInt()
        val z = tage + 719_468L
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = (doy - (153L * mp + 2L) / 5L + 1L).toInt()
        val m = (if (mp < 10L) mp + 3L else mp - 9L).toInt()
        val y = (yoe + era * 400L + (if (m <= 2) 1L else 0L)).toInt()
        fun z2(n: Int) = n.toString().padStart(2, '0')
        return "${y.toString().padStart(4, '0')}-${z2(m)}-${z2(d)}T${z2(rest / 3600)}:${z2(rest % 3600 / 60)}:${z2(rest % 60)}Z"
    }

    // ---- Werte ----

    // sicher: Namen und Schreibweisen, die in jeder Schreibung den Wert meinen (Gross- und Kleinschreibung egal).
    // gross: Namen, die nur gross geschrieben zaehlen (sonst gewoehnliches Wort).
    // kontext: Namen, die nur mit Wertpapierwort dahinter zaehlen (Meta, Arm, Oracle, Apple).
    // folge: weitere Woerter hinter einem Kontextnamen, die ihn als Firma ausweisen.
    // kuerzel: Kuerzel in Grossbuchstaben ab drei Buchstaben. Mit Dollarzeichen zaehlt jedes Kuerzel (symbol, kuerzel, nurDollar).
    // nicht: Woerter direkt hinter einem Namen, die ihn ausschliessen (Amazon Regenwald). davor: Woerter direkt davor.
    class Wert(
        val symbol: String, val name: String,
        sicher: List<String> = emptyList(), gross: List<String> = emptyList(), kontext: List<String> = emptyList(),
        val folge: Set<String> = emptySet(), kuerzel: List<String> = emptyList(), nurDollar: List<String> = emptyList(),
        val nicht: Set<String> = emptySet(), val davor: Set<String> = emptySet(),
    ) {
        private fun wortMuster(l: List<String>, ohneGross: Boolean): Regex? =
            if (l.isEmpty()) null else Regex(
                "(?<![\\p{L}\\p{N}])(" + l.joinToString("|") { n -> n.split(" ").joinToString("\\s+") { Regex.escape(it) } } + ")(?![\\p{L}\\p{N}])",
                if (ohneGross) setOf(RegexOption.IGNORE_CASE) else emptySet(),
            )

        private val sicherRe = wortMuster(sicher, true)
        private val grossRe = wortMuster(gross, false)
        private val kontextRe = wortMuster(kontext, false)
        private val kuerzelRe = if (kuerzel.isEmpty()) null else Regex("(?<![A-Za-z0-9$])(" + kuerzel.joinToString("|") + ")(?![A-Za-z0-9])")
        private val dollarRe = Regex(
            "\\$(" + (listOf(symbol.substringBefore('.').substringBefore('-')) + kuerzel + nurDollar).distinct().joinToString("|") + ")(?![A-Za-z0-9])",
            RegexOption.IGNORE_CASE,
        )

        // Woerter direkt hinter dem Treffer (ein „'s“ davor zaehlt nicht) und direkt davor.
        private fun nach(text: String, m: MatchResult): List<String> {
            val ende = m.range.last + 1
            val roh = text.substring(ende, minOf(text.length, ende + 40))
            var w = WORT.findAll(roh).map { it.value.lowercase() }.take(3).toList()
            if (roh.startsWith("'") || roh.startsWith("’")) w = w.drop(1)
            return w
        }

        private fun vor(text: String, m: MatchResult): String? =
            WORT.findAll(text.substring(maxOf(0, m.range.first - 25), m.range.first)).lastOrNull()?.value?.lowercase()

        private fun frei(text: String, m: MatchResult): Boolean =
            nach(text, m).firstOrNull() !in nicht && vor(text, m) !in davor

        fun nennt(text: String): Boolean {
            if (dollarRe.containsMatchIn(text)) return true
            if (kuerzelRe?.containsMatchIn(text) == true) return true
            if (sicherRe?.containsMatchIn(text) == true) return true
            if (grossRe?.findAll(text)?.any { frei(text, it) } == true) return true
            return kontextRe?.findAll(text)?.any { m ->
                frei(text, m) && nach(text, m).take(2).any { it in KONTEXT_NACH || it in folge }
            } == true
        }
    }

    private val WORT = Regex("[\\p{L}\\p{N}]+")

    // Woerter hinter einem Kontextnamen, die ihn als Wertpapier ausweisen.
    private val KONTEXT_NACH = setOf(
        "stock", "stocks", "shares", "share", "earnings", "ticker", "capex", "revenue", "guidance", "valuation", "calls", "puts", "price",
    )

    val WERTE: List<Wert> = listOf(
        Wert("NVDA", "Nvidia", sicher = listOf("nvidia", "nvidea", "nvda"), kuerzel = listOf("NVDA")),
        Wert("AMD", "AMD", sicher = listOf("amd", "advanced micro devices")),
        Wert("TSM", "TSMC", sicher = listOf("tsmc", "taiwan semiconductor"), kuerzel = listOf("TSM")),
        Wert("AVGO", "Broadcom", sicher = listOf("broadcom", "avgo")),
        Wert("MSFT", "Microsoft", sicher = listOf("microsoft", "msft")),
        Wert("GOOGL", "Alphabet", sicher = listOf("googl"), gross = listOf("Google", "Alphabet"), kuerzel = listOf("GOOG", "GOOGL"), nicht = setOf("it", "that", "this")),
        Wert("META", "Meta", sicher = listOf("meta platforms"), kontext = listOf("Meta", "META"), folge = setOf("platforms"), nurDollar = listOf("META")),
        Wert("AMZN", "Amazon", sicher = listOf("amzn"), gross = listOf("Amazon"), nicht = setOf("rainforest", "river", "basin", "jungle", "forest", "warriors")),
        Wert("PLTR", "Palantir", sicher = listOf("palantir", "pltr")),
        Wert("SMCI", "Super Micro", sicher = listOf("super micro", "supermicro", "smci")),
        Wert("ASML", "ASML", sicher = listOf("asml")),
        Wert("ARM", "Arm", sicher = listOf("arm holdings"), kontext = listOf("Arm", "ARM"), folge = setOf("holdings"), nurDollar = listOf("ARM")),
        Wert("MU", "Micron", sicher = listOf("micron technology"), gross = listOf("Micron"), nurDollar = listOf("MU")),
        Wert("INTC", "Intel", sicher = listOf("intc"), gross = listOf("Intel"), kuerzel = listOf("INTC")),
        Wert("AAPL", "Apple", sicher = listOf("aapl"), kontext = listOf("Apple"), folge = setOf("inc"), kuerzel = listOf("AAPL")),
        Wert("TSLA", "Tesla", sicher = listOf("tsla"), gross = listOf("Tesla"),
            nicht = setOf("p4", "p40", "p100", "t4", "m10", "m40", "k80", "v100", "a100", "gpu", "gpus", "card", "cards", "coil", "coils"),
            davor = setOf("nikola", "nvidia")),
        Wert("ORCL", "Oracle", sicher = listOf("orcl"), kontext = listOf("Oracle"), folge = setOf("corp", "corporation", "cloud")),
        Wert("CRWV", "CoreWeave", sicher = listOf("coreweave", "crwv")),
        Wert("NBIS", "Nebius", sicher = listOf("nebius", "nbis")),
        Wert("QCOM", "Qualcomm", sicher = listOf("qualcomm", "qcom")),
        Wert("MRVL", "Marvell", sicher = listOf("marvell", "mrvl")),
        Wert("IBM", "IBM", sicher = listOf("ibm")),
        Wert("VRT", "Vertiv", sicher = listOf("vertiv")),
        Wert("SOUN", "SoundHound", sicher = listOf("soundhound", "soun")),
    )

    // Werte, die ein Text nennt (Titel und Text zusammen).
    fun erkennen(text: String): Set<String> = WERTE.filter { it.nennt(text) }.map { it.symbol }.toSet()

    // ---- Ton ----

    // Boersenbegriffe: ohne einen genannten Wert zaehlt ein Beitrag nur mit einem davon fuer den Ton.
    private val BOERSE_WOERTER = setOf(
        "stock", "stocks", "shares", "invest", "investor", "investors", "investing", "investment", "valuation", "earnings", "nasdaq",
        "ipo", "etf", "portfolio", "dividend", "wallstreet", "bubble", "overvalued", "undervalued",
    )
    private val BOERSE_PHRASEN = listOf("share price", "market cap", "wall street", "s&p 500", "price target")

    private val ZUVERSICHT = setOf(
        "bullish", "bull", "bulls", "rally", "rallies", "rallying", "soar", "soars", "soaring", "surge", "surges", "surging", "skyrocket",
        "skyrockets", "breakout", "undervalued", "upside", "outperform", "outperforms", "optimistic", "buy", "buying",
        "bought", "accumulate", "accumulating", "moon", "boom", "booming", "confident",
    )
    private val ZUVERSICHT_PHRASEN = listOf("all-time high", "all time high", "buy the dip", "to the moon", "higher highs", "🚀", "📈")
    private val SORGE = setOf(
        "bearish", "bear", "bears", "bubble", "crash", "crashes", "crashing", "plunge", "plunges", "plummet", "plummets", "selloff", "overvalued", "overhyped", "correction", "collapse", "collapses", "burst", "bursting",
        "sell", "selling", "sold", "worried", "worry", "worries", "fear", "fears", "downside", "decline", "declines", "miss", "missed",
        "panic", "recession", "slump",
    )
    private val SORGE_PHRASEN = listOf("sell-off", "sell off", "bear market", "ai bubble", "📉")

    private fun woerter(text: String): Set<String> = WORT.findAll(text.lowercase()).map { it.value }.toSet()

    // 1 eher zuversichtlich, -1 eher besorgt, 0 ohne klaren Ton oder ohne Boersenbezug.
    fun ton(b: Beitrag): Int {
        val text = b.titel + "\n" + b.text
        val klein = text.lowercase()
        val w = woerter(text)
        // Ein genannter Wert allein reicht nicht (Nvidia-Treiber, Grafikkarten): es braucht ein Boersenwort
        val boerse = b.sub.lowercase() in BOERSEN_SUBS || w.any { it in BOERSE_WOERTER } || BOERSE_PHRASEN.any { klein.contains(it) }
        if (!boerse) return 0
        val auf = w.count { it in ZUVERSICHT } + ZUVERSICHT_PHRASEN.count { klein.contains(it) }
        val ab = w.count { it in SORGE } + SORGE_PHRASEN.count { klein.contains(it) }
        return when {
            auf > ab -> 1
            ab > auf -> -1
            else -> 0
        }
    }

    // ---- Auswertung ----

    // Beitraege eines Forums aus dem Abruf; gekappt: der Abruf endete vor dem gewuenschten Zeitraum (Obergrenze der Seiten).
    class SubAbruf(val sub: String, val beitraege: List<Beitrag>, val gekappt: Boolean)

    // Zahlen eines Forums. schnitt: Beitraege je 24 Stunden aus den vollstaendig abgedeckten frueheren Tagen, null bei weniger
    // als zwei solchen Tagen. tag24Voll / tage7Voll: der Abruf deckt die 24 Stunden / sieben Tage ganz ab, sonst sind die Zahlen
    // Untergrenzen. aktivitaet: Abweichung der 24 Stunden vom Schnitt als Bruch (0,4 = 40 % mehr), null ohne Vergleich.
    class SubLage(
        val sub: String, val beitraege24: Int, val beitraege7: Int, val kommentare24: Int, val kommentare7: Int,
        val schnitt: Double?, val tag24Voll: Boolean, val tage7Voll: Boolean,
    ) {
        val aktivitaet: Double? get() = if (schnitt != null && schnitt > 0.0 && tag24Voll) beitraege24 / schnitt - 1.0 else null
    }

    class Nennung(val symbol: String, val name: String, val h24: Int, val t7: Int)

    // aktivitaet: alle Foren mit Vergleich zusammen, als Bruch; null ohne Vergleich.
    class Ergebnis(
        val barometer: Barometer?, val subs: List<SubLage>, val nennungen: List<Nennung>,
        val beitraege24: Int, val beitraege7: Int, val aktivitaet: Double?, val mitTon: Int, val tage7Voll: Boolean,
    )

    private fun tonStufe(wert: Double) = Stimmungsbarometer.stufe(wert)

    // Null ohne Beitraege.
    fun auswerten(abrufe: List<SubAbruf>, jetzt: Long): Ergebnis? {
        if (abrufe.all { it.beitraege.isEmpty() }) return null
        val subs = ArrayList<SubLage>()
        val h24 = HashMap<String, Int>()
        val t7 = HashMap<String, Int>()
        val gesehen = HashSet<String>()
        // Ton je Tag (0 = letzte 24 Stunden) ueber Foren, die diesen Tag ganz abdecken
        val auf = IntArray(TAGE)
        val ab = IntArray(TAGE)
        for (a in abrufe) {
            val liste = a.beitraege.distinctBy { it.id }
            val aelteste = liste.minOfOrNull { it.zeit.takeIf { z -> z > 0 } ?: Long.MAX_VALUE } ?: Long.MAX_VALUE
            // Tag i ist ganz abgedeckt, wenn der Abruf mindestens bis zu seinem Beginn reicht
            fun voll(i: Int) = !a.gekappt || aelteste <= jetzt - (i + 1) * TAG
            val n = IntArray(TAGE)
            val k = IntArray(TAGE)
            for (b in liste) {
                if (b.zeit <= 0) continue
                val i = ((jetzt - b.zeit).coerceAtLeast(0L) / TAG).toInt()
                if (i >= TAGE) continue
                n[i]++
                k[i] += b.kommentare.coerceAtLeast(0)
                // Nennungen zaehlen je Beitrag und Wert einmal, auch wenn ein Beitrag in zwei Foren steht
                if (i < 7 && gesehen.add(b.id)) {
                    for (s in erkennen(b.titel + "\n" + b.text)) {
                        t7[s] = (t7[s] ?: 0) + 1
                        if (i == 0) h24[s] = (h24[s] ?: 0) + 1
                    }
                }
                if (voll(i)) when (ton(b)) {
                    1 -> auf[i]++
                    -1 -> ab[i]++
                }
            }
            val fruehere = (1 until TAGE).filter { voll(it) }.map { n[it] }
            val schnitt = if (fruehere.size >= 2) fruehere.average() else null
            subs.add(SubLage(a.sub, n[0], n.take(7).sum(), k[0], k.take(7).sum(), schnitt, voll(0), voll(6)))
        }
        val mitVergleich = subs.filter { it.aktivitaet != null && it.schnitt != null }
        val aktivitaet = if (mitVergleich.isEmpty() || mitVergleich.sumOf { it.schnitt!! } <= 0.0) null
        else mitVergleich.sumOf { it.beitraege24 } / mitVergleich.sumOf { it.schnitt!! } - 1.0
        val nennungen = WERTE.mapNotNull { w -> t7[w.symbol]?.let { Nennung(w.symbol, w.name, h24[w.symbol] ?: 0, it) } }
            .sortedWith(compareByDescending<Nennung> { it.t7 }.thenByDescending { it.h24 }.thenBy { it.name })
        // Wert: Ton der letzten sieben Tage; Verlauf: ein Punkt je Tag mit genug Beitraegen
        val auf7 = auf.take(7).sum()
        val ab7 = ab.take(7).sum()
        val mitTon = auf7 + ab7
        val verlauf = (TAGE - 1 downTo 0).mapNotNull { i ->
            val s = auf[i] + ab[i]
            if (s < MIN_TAG) null else (jetzt - i * TAG) to 100.0 * auf[i] / s
        }.takeIf { it.size >= 3 }.orEmpty()
        val barometer = if (mitTon < MIN_RICHTUNG) null else (100.0 * auf7 / mitTon).let { Barometer(it, tonStufe(it), verlauf = verlauf, stand = jetzt) }
        return Ergebnis(
            barometer, subs, nennungen, subs.sumOf { it.beitraege24 }, subs.sumOf { it.beitraege7 }, aktivitaet, mitTon,
            subs.isNotEmpty() && subs.all { it.tage7Voll },
        )
    }
}
