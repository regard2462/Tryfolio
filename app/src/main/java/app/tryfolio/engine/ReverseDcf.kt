package app.tryfolio.engine

import kotlin.math.pow

// Umgekehrte Bewertung (Reverse DCF): Statt aus einer Wachstumsannahme einen fairen Wert zu rechnen (Analysis.fairValue),
// sucht sie das jaehrliche Gewinnwachstum, das im heutigen Kurs steckt. Annahme wie beim fairen Wert: Der Gewinn je
// Aktie waechst jahre Jahre lang gleichmaessig, danach wird die Aktie zum Ziel-KGV bewertet, und der Kaeufer will
// pro Jahr die Rendite rendite (Prozent) erzielen. Zaehlt nur das KGV: Kurs und Gewinn kuerzen sich heraus.
object ReverseDcf {

    // Suchbereich der Bisektion: -50 % bis +150 % pro Jahr.
    const val MIN_WACHSTUM = -50.0
    const val MAX_WACHSTUM = 150.0

    // Ergebnis: Wachstum in Prozent pro Jahr; ausserhalb gibt an, dass die Loesung am Rand des Suchbereichs liegt.
    data class Ergebnis(val wachstum: Double, val ausserhalb: Boolean)

    // [RM-5] Anteil des Gewinns, der als Dividende fliesst (0 bis 1): Dividendenrendite in Prozent mal KGV; 0 ohne Dividende.
    fun ausschuettung(kgv: Double, dividendenrendite: Double): Double =
        if (dividendenrendite > 0.0 && dividendenrendite.isFinite() && kgv > 0.0 && kgv.isFinite()) (dividendenrendite / 100.0 * kgv).coerceIn(0.0, 1.0) else 0.0

    // Wert heute, wenn der Gewinn je Aktie (1) mit wachstum Prozent waechst: Kurs in jahre Jahren, abgezinst, dazu die
    // abgezinsten Dividenden der Jahre (ausschuettung mal Gewinn des jeweiligen Jahres, [RM-5]).
    fun wertHeute(wachstum: Double, jahre: Int, zielKgv: Double, rendite: Double, ausschuettung: Double = 0.0): Double {
        val g = 1.0 + wachstum / 100.0
        val r = 1.0 + rendite / 100.0
        var wert = g.pow(jahre) * zielKgv / r.pow(jahre)
        if (ausschuettung > 0.0) for (t in 1..jahre) wert += ausschuettung * g.pow(t) / r.pow(t)
        return wert
    }

    // Im Kurs steckendes Wachstum fuer ein heutiges KGV kgv. null bei negativem oder fehlendem Gewinn (KGV nicht
    // positiv) und bei ungueltigen Annahmen.
    // [RM-5] dividendenrendite in Prozent (0 ohne Dividende): Die Dividenden der zehn Jahre senken das noetige Wachstum.
    fun wachstum(kgv: Double, rendite: Double, zielKgv: Double, jahre: Int = 10, dividendenrendite: Double = 0.0): Ergebnis? {
        if (!(kgv > 0) || !kgv.isFinite() || !(zielKgv > 0) || jahre <= 0 || rendite <= -100.0) return null
        val aus = ausschuettung(kgv, dividendenrendite)
        var lo = MIN_WACHSTUM
        var hi = MAX_WACHSTUM
        if (wertHeute(lo, jahre, zielKgv, rendite, aus) >= kgv) return Ergebnis(lo, true)
        if (wertHeute(hi, jahre, zielKgv, rendite, aus) <= kgv) return Ergebnis(hi, true)
        repeat(100) {
            val mid = (lo + hi) / 2
            if (wertHeute(mid, jahre, zielKgv, rendite, aus) < kgv) lo = mid else hi = mid
        }
        return Ergebnis((lo + hi) / 2, false)
    }

    // Startwert des Fair-Value-Rechners: das im Kurs steckende Wachstum, auf ganze Prozent gerundet und in den Bereich
    // des Reglers (0 bis 25) gelegt. Mit diesem Wachstum liegt der faire Wert beim Kurs; null ohne Ergebnis.
    fun startWachstum(kgv: Double, zielKgv: Double, rendite: Double = 8.0, jahre: Int = 10): Int? =
        wachstum(kgv, rendite, zielKgv, jahre)?.wachstum?.let { Math.round(it).toInt().coerceIn(0, 25) }

    // Wie startWachstum, aber ungerundet: Der faire Wert liegt dann genau beim Kurs (gerundet wich er um mehrere Prozent ab).
    // Mit der Dividendenrendite, weil der Rechner die Dividenden der Jahre mitzaehlt.
    fun startWachstumExakt(kgv: Double, zielKgv: Double, rendite: Double = 8.0, jahre: Int = 10, dividendenrendite: Double = 0.0): Double? =
        wachstum(kgv, rendite, zielKgv, jahre, dividendenrendite)?.wachstum?.coerceIn(0.0, 25.0)

    // Durchschnittliches Wachstum pro Jahr (Prozent) aus einer Reihe von Jahresgewinnen, aelteste zuerst. null, wenn
    // Anfang oder Ende nicht positiv sind oder weniger als zwei Jahre vorliegen.
    fun bisher(gewinne: List<Double>): Double? {
        if (gewinne.size < 2) return null
        val a = gewinne.first()
        val b = gewinne.last()
        if (!(a > 0) || !(b > 0)) return null
        return ((b / a).pow(1.0 / (gewinne.size - 1)) - 1.0) * 100.0
    }

    // [RM-2] Tage seit einem festen Nullpunkt aus "JJJJ-MM-TT" (Naeherung, nur fuer Abstaende); null bei anderer Schreibweise.
    private fun tage(datum: String): Double? {
        if (datum.length < 10) return null
        val j = datum.substring(0, 4).toIntOrNull() ?: return null
        val m = datum.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val t = datum.substring(8, 10).toIntOrNull() ?: return null
        val vor = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        return j * 365.25 + vor[m - 1] + t
    }

    // [RM-2] Wachstum pro Jahr in Prozent aus Jahreswerten mit Stichtag (Paare Stichtag und Wert, aelteste zuerst): der
    // Exponent ist der wirkliche Abstand in Jahren zwischen erstem und letztem Stichtag, nicht die Zahl der Eintraege minus eins.
    // Fehlt ein Zwischenjahr, bleibt das Wachstum so richtig. null bei nicht positivem Anfang oder Ende, einem Abstand unter
    // einem halben Jahr oder unlesbarem Stichtag.
    fun bisherMitStichtag(werte: List<Pair<String, Double>>): Double? {
        if (werte.size < 2) return null
        val a = werte.first()
        val b = werte.last()
        if (!(a.second > 0) || !(b.second > 0)) return null
        // Ohne lesbaren Stichtag zaehlt die Zahl der Eintraege wie bei bisher()
        val von = tage(a.first)
        val bis = tage(b.first)
        if (von == null || bis == null) return bisher(werte.map { it.second })
        val jahre = (bis - von) / 365.25
        if (!(jahre >= 0.5)) return null
        return ((b.second / a.second).pow(1.0 / jahre) - 1.0) * 100.0
    }

    // Mittleres KGV einer Branche aus den KGVs ihrer Werte (nur 3 bis 100, mindestens fuenf Werte); sonst null.
    fun branchenKgv(kgvs: List<Double>): Double? {
        val s = kgvs.filter { it in 3.0..100.0 }.sorted()
        if (s.size < 5) return null
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}
