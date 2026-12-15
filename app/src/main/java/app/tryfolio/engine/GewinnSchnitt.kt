package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.ln

// KGV auf den Durchschnittsgewinn (0.77): Kurs geteilt durch den mittleren Gewinn je Aktie der letzten bis zu fuenf
// Geschaeftsjahre. Ein einzelnes Rekord- oder Verlustjahr verzerrt das normale KGV, vor allem bei Zyklikern; der Schnitt
// glaettet das. Splits werden je Jahr an der Aktienzahl erkannt: Yahoo rechnet den Gewinn je Aktie meist selbst um, wo
// nicht, kommt der Splitfaktor dazu.
object GewinnSchnitt {
    const val MAX_JAHRE = 5
    const val MIN_JAHRE = 3

    // Ab dieser Abweichung des letzten Jahresgewinns vom Schnitt (Prozent) steht ein Hinweis. Bei +50 % liegt das KGV auf
    // den Schnitt um die Haelfte ueber dem normalen KGV.
    const val SCHWELLE = 50.0

    // Kleinere Splitverhaeltnisse gehen in der Streuung der Aktienzahl unter und werden nicht erkannt
    private const val SPLIT_MIN = 1.35

    // Abstand zweier Geschaeftsjahre in Tagen, ab dem die Reihe als unterbrochen gilt (52 und 53 Wochen eingerechnet)
    private const val LUECKE_TAGE = 400L

    private const val TAG_MS = 86_400_000L

    enum class Lage { GLEICH, UEBER, UNTER }

    class Ergebnis(
        val kgv: Double,
        val schnitt: Double,
        val jahre: Int,
        val letztesJahr: Int,
        val letzter: Double,
        // Letzter Jahresgewinn gegen den Schnitt in Prozent
        val abweichung: Double,
        val lage: Lage,
        // Jedes Jahr der Reihe lag ueber dem Vorjahr: stetiges Wachstum, keine Spitze nach einem Rueckgang
        val stetig: Boolean = false,
        // Ein Jahr der Reihe lag im Verlust: der Schnitt ist dann nach unten gezogen, der letzte Gewinn keine Spitze, sondern die Erholung
        val verlustjahr: Boolean = false,
    )

    class Gewinn(val tag: Long, val jahr: Int, val wert: Double)

    // KGV auf den Schnittgewinn, wo der letzte Jahresgewinn eine Spitze ist (weit ueber dem Schnitt, und die Gewinne
    // schwanken: zyklische Branche oder ein Rueckgang in der Reihe); sonst null. Die Bewertungszeile der Seite, das
    // Bewertungsblatt und der Fair-Value-Rechner rechnen alle mit diesem KGV, damit sie dieselbe Zahl nennen.
    // [0.81, Runde 7b] Nach einem Verlustjahr zieht der Schnitt den Gewinn nach unten, der letzte Gewinn ist dann die Erholung und keine
    // Spitze: das KGV aus dem Schnitt liesse die Bewertung rot werden, obwohl das KGV der letzten zwoelf Monate niedrig ist. Bei
    // Zyklikern bleibt der Schnitt ueber den Zyklus, auch mit Verlustjahr.
    fun spitzenKgv(e: Ergebnis?, zyklisch: Boolean): Double? =
        e?.takeIf { it.lage == Lage.UEBER && (zyklisch || (!it.stetig && !it.verlustjahr)) && it.kgv > 0 && it.kgv.isFinite() }?.kgv

    // Gewinn je Aktie eines Geschaeftsjahrs; ohne die Angabe Nettogewinn durch Aktien im Umlauf
    fun gewinnJeAktie(j: Qualitaet.Jahr): Double? {
        j.gewinnJeAktie?.takeIf { it.isFinite() }?.let { return it }
        val n = j.nettogewinn ?: return null
        val a = j.aktien?.takeIf { it > 0 } ?: return null
        return (n / a).takeIf { it.isFinite() }
    }

    // Gewinn je Aktie eines Geschaeftsjahrs in heutigen Aktien: prueft fuer gewinnJeAktie separat gegen nettogewinn / (aktien * f)
    // vs. nettogewinn / aktien, ob die Quelle das EPS bereits splitbereinigt hat (verhindert Doppelbereinigung).
    fun epsBereinigt(j: Qualitaet.Jahr, splitFaktor: Double): Double? {
        val f = if (splitFaktor.isFinite() && splitFaktor > 0.0) splitFaktor else 1.0
        val a = (j.aktien ?: j.aktienAusgegeben)?.takeIf { it > 0 && it.isFinite() }
        val n = j.nettogewinn?.takeIf { it.isFinite() }
        val eps = j.gewinnJeAktie?.takeIf { it.isFinite() }
        if (eps != null) {
            if (f == 1.0) return eps
            if (n != null && n != 0.0 && a != null && eps != 0.0) {
                val bereinigt = n / (a * f)
                val unbereinigt = n / a
                if (bereinigt.isFinite() && unbereinigt.isFinite() && bereinigt != 0.0 && unbereinigt != 0.0) {
                    val schonBereinigt = abs(ln(abs(eps / bereinigt))) < abs(ln(abs(eps / unbereinigt)))
                    return if (schonBereinigt) eps else (eps / f).takeIf { it.isFinite() }
                }
            }
            return (eps / f).takeIf { it.isFinite() }
        }
        if (n == null || a == null) return null
        return (n / (a * f)).takeIf { it.isFinite() }
    }

    // Gewinn je Aktie je Jahr in heutigen Aktien. aktienJetzt: Aktien im Umlauf heute (0 oder null, wenn unbekannt; dann gilt
    // die Zahl des letzten Jahres).
    fun reihe(jahre: List<Qualitaet.Jahr>, splits: List<Splits.Split>, aktienJetzt: Double?): List<Gewinn> {
        val mitGewinn = jahre.sortedBy { it.ende }.mapNotNull { j ->
            val tag = Historie078.datum(j.ende) ?: return@mapNotNull null
            val g = gewinnJeAktie(j) ?: return@mapNotNull null
            Triple(j, tag, g)
        }
        val bezug = aktienJetzt?.takeIf { it > 0 } ?: mitGewinn.lastOrNull()?.first?.let { it.aktien ?: it.aktienAusgegeben }?.takeIf { it > 0 }
        return mitGewinn.map { (j, tag, g) ->
            val f = splitFaktor(j, splits, bezug)
            val wert = epsBereinigt(j, f) ?: g
            Gewinn(tag, j.ende.take(4).toIntOrNull() ?: 0, wert)
        }
    }

    // Ob die Aktienzahl eines der letzten Jahre so weit von der heutigen abweicht, dass ein Split dahinterstecken kann. Nur
    // dann braucht die Rechnung die Splitliste.
    fun splitVerdacht(jahre: List<Qualitaet.Jahr>, aktienJetzt: Double?): Boolean {
        val bezug = aktienJetzt?.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien?.takeIf { it > 0 } ?: return false
        return jahre.takeLast(MAX_JAHRE + 1).any { j ->
            val a = j.aktien?.takeIf { it > 0 } ?: return@any false
            maxOf(a, bezug) / minOf(a, bezug) >= SPLIT_MIN
        }
    }

    // [Gemini-Pruefung] Aktienzahl eines Jahres in heutigen Aktien: Die Tageskurse sind rueckwirkend auf Splits umgerechnet, die Aktienzahl der
    // Abschluesse oft nicht. Liegt ein Split nach dem Stichtag und kommt die Zahl mit dem Faktor der heutigen naeher, gilt sie mal Faktor.
    fun aktienHeute(j: Qualitaet.Jahr, splits: List<Splits.Split>, aktienJetzt: Double?): Double? {
        val a = j.aktien?.takeIf { it > 0 && it.isFinite() } ?: return null
        return a * splitFaktor(j, splits, aktienJetzt)
    }

    // Faktor, mit dem die Aktienzahl eines Jahres auf heutige Aktien kommt (1,0, wenn die Zahl schon bereinigt ist oder kein
    // Split nach dem Stichtag liegt). Der Gewinn je Aktie des Jahres wird durch denselben Faktor geteilt.
    fun splitFaktor(j: Qualitaet.Jahr, splits: List<Splits.Split>, aktienJetzt: Double?): Double {
        val a = (j.aktien ?: j.aktienAusgegeben)?.takeIf { it > 0 && it.isFinite() } ?: return 1.0
        val bezug = aktienJetzt?.takeIf { it > 0 } ?: return 1.0
        val tag = Historie078.datum(j.ende) ?: return 1.0
        val r = splits.filter { it.t / TAG_MS > tag && it.verhaeltnis > 0 }.fold(1.0) { f, s -> f * s.verhaeltnis }
        val unbereinigt = r.isFinite() && (r >= SPLIT_MIN || r <= 1 / SPLIT_MIN) && abs(ln(bezug / (a * r))) < abs(ln(bezug / a))
        return if (unbereinigt) r else 1.0
    }

    // Verdacht auf einen Split, den die Splitliste nicht aufloest. [0.90] Ein Split zeigt sich als Sprung der Aktienzahl von einem Jahr zum naechsten (ab SPLIT_MIN)
    // und liegt in der Splitliste; eine Kapitalerhoehung waechst Jahr fuer Jahr und ist kein Split (Realty Income: 660 auf 934 Millionen Aktien in sechs
    // Jahren, Faktor 1,41 ueber alles, hoechstens 1,2 je Jahr). Darum zaehlt der groesste Sprung zwischen zwei Jahren nach Abzug der bekannten Splits,
    // einschliesslich des Sprungs vom letzten Abschluss zur Aktienzahl von heute.
    fun splitUngeklaert(jahre: List<Qualitaet.Jahr>, splits: List<Splits.Split>, aktienJetzt: Double?): Boolean {
        if (!splitVerdacht(jahre, aktienJetzt)) return false
        val bezug = aktienJetzt?.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien?.takeIf { it > 0 } ?: return false
        val serie = jahre.takeLast(MAX_JAHRE + 1).sortedBy { it.ende }.mapNotNull { aktienHeute(it, splits, bezug) } + bezug
        return serie.zipWithNext().any { (x, y) -> maxOf(x, y) / minOf(x, y) >= SPLIT_MIN }
    }

    // Letzte zusammenhaengende Jahre (hoechstens MAX_JAHRE), aelteste zuerst
    private fun letzte(r: List<Gewinn>): List<Gewinn> {
        val aus = ArrayList<Gewinn>()
        for (g in r.asReversed()) {
            if (aus.isNotEmpty() && aus.last().tag - g.tag > LUECKE_TAGE) break
            aus += g
            if (aus.size == MAX_JAHRE) break
        }
        return aus.asReversed()
    }

    // kurs in der Berichtswaehrung der Gewinne. null mit weniger als MIN_JAHRE Jahren, bei nicht positivem Schnitt oder
    // unbrauchbarem Kurs.
    fun berechne(jahre: List<Qualitaet.Jahr>, splits: List<Splits.Split>, aktienJetzt: Double?, kurs: Double): Ergebnis? {
        if (!kurs.isFinite() || kurs <= 0) return null
        val r = letzte(reihe(jahre, splits, aktienJetzt))
        if (r.size < MIN_JAHRE) return null
        val schnitt = r.sumOf { it.wert } / r.size
        if (!schnitt.isFinite() || schnitt <= 0) return null
        val kgv = kurs / schnitt
        if (!kgv.isFinite() || kgv >= 1000) return null
        val l = r.last()
        val abw = (l.wert / schnitt - 1.0) * 100.0
        val lage = when {
            l.wert <= 0 -> Lage.GLEICH
            abw >= SCHWELLE -> Lage.UEBER
            abw <= -SCHWELLE -> Lage.UNTER
            else -> Lage.GLEICH
        }
        return Ergebnis(kgv, schnitt, r.size, l.jahr, l.wert, abw, lage, r.zipWithNext().all { (a, b) -> b.wert > a.wert }, r.any { it.wert < 0 })
    }
}
