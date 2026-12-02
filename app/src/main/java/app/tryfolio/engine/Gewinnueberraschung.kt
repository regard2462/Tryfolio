package app.tryfolio.engine

import kotlin.math.abs

// Gemeldeter Gewinn je Aktie gegen den erwarteten (0.78): eine Formel, eine Schwelle und eine Reihe fuer alle Stellen,
// die Geschaeftszahlen einordnen (Ereignisse, Bewegung zu den Zahlen, Finanzen, Chancen und Risiken, Quartalsueberblick).
object Gewinnueberraschung {

    // Bis zu dieser Abweichung in Prozent gilt eine Zahl als wie erwartet.
    const val SCHWELLE = 2.0

    enum class Urteil { UEBERTROFFEN, WIE_ERWARTET, VERFEHLT }

    // Abweichung in Prozent der Erwartung, bezogen auf ihren Betrag (von -0,10 auf -0,05 sind +50 %); null ohne beide
    // Werte oder bei Erwartung 0.
    fun abweichung(ist: Double?, erwartet: Double?): Double? {
        if (ist == null || erwartet == null || erwartet == 0.0 || !erwartet.isFinite() || !ist.isFinite()) return null
        return (ist - erwartet) / abs(erwartet) * 100.0
    }

    // Ist und Erwartung stehen in derselben Einheit (876): ein Faktor über drei bei mehr als einem Dollar Unterschied weist auf
    // verschiedene Einheiten hin (Aktie gegen Hinterlegungsschein, Landeswährung gegen Dollar), dann steht kein Vergleich da.
    fun vergleichbar(ist: Double?, erwartet: Double?): Boolean {
        if (ist == null || erwartet == null || !ist.isFinite() || !erwartet.isFinite()) return true
        if (abs(ist - erwartet) <= 1.0) return true
        if (ist == 0.0 || erwartet == 0.0 || (ist > 0) != (erwartet > 0)) return true
        val faktor = abs(ist / erwartet)
        return faktor <= 3.0 && faktor >= 1.0 / 3.0
    }

    // Bis zu dieser Abweichung in Prozent sagt die Prozentzahl noch etwas; darueber liegt die Erwartung nahe null.
    const val MAX_PROZENT = 500.0

    // Eine Prozentzahl sagt etwas, wenn Ist und Erwartung dasselbe Vorzeichen haben und die Erwartung nicht nahe null liegt.
    // Sonst steht der Unterschied in der Waehrung da (von -0,002 auf -0,21 sind -9.700 %, von 0,30 auf -0,05 sind -117 %).
    fun prozentSinnvoll(ist: Double?, erwartet: Double?): Boolean {
        val a = abweichung(ist, erwartet) ?: return false
        if (ist == null || erwartet == null) return false
        if (ist != 0.0 && (ist > 0) != (erwartet > 0)) return false
        return abs(a) <= MAX_PROZENT
    }

    fun urteil(abweichung: Double): Urteil = when {
        abweichung > SCHWELLE -> Urteil.UEBERTROFFEN
        abweichung < -SCHWELLE -> Urteil.VERFEHLT
        else -> Urteil.WIE_ERWARTET
    }

    fun urteil(ist: Double?, erwartet: Double?): Urteil? = abweichung(ist, erwartet)?.let(::urteil)

    // Ein gemeldetes Quartal: ende als "yyyy-MM-dd"; fehlende Werte sind null, nie 0.
    data class Quartal(val ende: String, val ist: Double?, val erwartet: Double?) {
        val abweichung: Double? get() = abweichung(ist, erwartet)
    }

    // Quartale mit beiden Werten, wie sie Tabellen und Zaehlungen brauchen.
    fun vollstaendig(q: List<Quartal>): List<Quartal> = q.filter { it.ist != null && it.erwartet != null }

    // uebertroffen und verfehlt zaehlen erst jenseits der Schwelle; gezaehlt: Quartale mit brauchbarer Erwartung.
    data class Bilanz(val uebertroffen: Int, val verfehlt: Int, val gezaehlt: Int)

    // paare: gemeldet und erwartet je Quartal, aelteste zuerst; gewertet werden die letzten anzahl.
    fun bilanz(paare: List<Pair<Double, Double>>, anzahl: Int = 4): Bilanz {
        val urteile = paare.takeLast(anzahl).mapNotNull { urteil(it.first, it.second) }
        return Bilanz(urteile.count { it == Urteil.UEBERTROFFEN }, urteile.count { it == Urteil.VERFEHLT }, urteile.size)
    }
}

// Termine der Geschaeftszahlen auf der Wertpapierseite (0.78).
object Zahlentermine {

    private const val TAG_MS = 86_400_000L

    // Ein Termin steht unter den anstehenden, solange er nicht laenger als einen Tag vorbei ist (wie Ex-Tag und Zahltag).
    fun anstehend(termin: Long, jetzt: Long): Boolean = termin > jetzt - TAG_MS

    // Tag der Veroeffentlichung zu einem Quartalsende (beides Tage seit 1970): der erste bekannte Termin, der bis zu
    // 120 Tage nach dem Quartalsende liegt; null, wenn keiner passt.
    fun veroeffentlicht(quartalsende: Long, termine: List<Long>): Long? =
        termine.filter { it - quartalsende in 1..120 }.minOrNull()

    // Bis zu so vielen Tagen nach dem Quartalsende zaehlt ein vergangener Termin als die Veroeffentlichung dieses Quartals;
    // das davor liegende Quartal endete bei jedem Rhythmus (drei Monate plus Frist) deutlich frueher.
    private const val FRIST_TAGE = 95L

    // Anstehend ist ein Termin wie bei anstehend(termin, jetzt), ausser er ist schon vorbei und die Zahlen liegen vor:
    // ein gemeldeter Tag der Veroeffentlichung (meldetage) oder ein Quartal, das kurz vor dem Termin endete (quartalsenden).
    // Alle Tage als Tage seit 1970 (terminTag ist der Tag des Termins).
    fun anstehend(termin: Long, jetzt: Long, terminTag: Long, meldetage: List<Long>, quartalsenden: List<Long>): Boolean {
        if (!anstehend(termin, jetzt)) return false
        if (termin > jetzt) return true
        return terminTag !in meldetage && quartalsenden.none { terminTag - it in 1..FRIST_TAGE }
    }

    // Quartalsenden, die sich einen Tag der Veroeffentlichung mit einem spaeteren Quartal teilen: dort gehoert der Tag zum
    // Quartal, das am naechsten davor endete (zwei Zahlen am selben Tag sind ein Termin, nicht zwei).
    fun verdraengt(quartalsenden: List<Long>, termine: List<Long>): Set<Long> =
        quartalsenden.distinct().mapNotNull { e -> veroeffentlicht(e, termine)?.let { it to e } }
            .groupBy({ it.first }, { it.second })
            .values.flatMap { g -> val bester = g.max(); g.filter { it != bester } }.toSet()
}
