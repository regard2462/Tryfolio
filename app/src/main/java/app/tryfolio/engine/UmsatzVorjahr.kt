package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.QuartalsXbrl
import java.time.LocalDate

// Umsatz des letzten Quartals gegen dasselbe Quartal des Vorjahrs in Prozent (08.12.2026). Yahoo nennt nur die letzten vier Quartale,
// das Vorjahresquartal fehlt dann. Dann hilft der jüngste Quartalsbericht (10-Q) der SEC: Er enthält den Umsatz des Quartals und
// den des Vorjahresquartals (QuartalsXbrl). Er gilt nur, wenn er zum letzten Quartal der Liste passt (gleiches Ende oder gleicher Umsatz),
// sonst bliebe eine Zahl aus einem anderen Quartal stehen. Reine Rechnung.
object UmsatzVorjahr {

    private const val TAG_MS = 86_400_000L

    // Quartalsende des Berichts und der Liste höchstens so viele Tage auseinander (Fiskaljahre enden auf Wochentage, 52 und 53 Wochen)
    private const val ENDE_TAGE = 10

    // Umsatz des Berichts weicht höchstens so viel vom Umsatz des Quartals der Liste ab (andere Rundung, andere Zählweise)
    private const val UMSATZ_ABWEICHUNG = 0.03

    // jahre: Jahresumsätze (Yahoo), für das vierte Quartal gebraucht: Jahresumsatz minus Umsatz der ersten neun Monate aus dem 10-Q des dritten Quartals.
    fun prozent(quartale: List<MarketApi.FinPeriod>, sec: QuartalsXbrl.Auswertung?, jahre: List<MarketApi.FinPeriod> = emptyList()): Double? {
        if (quartale.isEmpty()) return null
        val letzte = quartale.last()
        if (quartale.size >= 2) {
            FinanzAnalyse084.yoyProzent(letzte.revenue, FinanzAnalyse084.vorjahrPeriode(quartale, true)?.revenue)?.let { return it }
        }
        val s = sec ?: return null
        val jetzt = s.umsatz?.takeIf { it > 0.0 } ?: return null
        val vorher = s.umsatzVorjahr?.takeIf { it > 0.0 } ?: return null
        if (passt(letzte, s, jetzt)) return FinanzAnalyse084.yoyProzent(jetzt, vorher)
        return viertesQuartal(letzte, s, jahre)
    }

    // Das letzte Quartal ist das vierte des Geschäftsjahrs (steht nur im 10-K, nicht in einem 10-Q): Jahresumsatz minus die ersten neun Monate,
    // für dieses und das Vorjahr. Es gilt nur, wenn die Rechnung das Quartal der Liste trifft (höchstens 3 % Abweichung im Umsatz).
    internal fun viertesQuartal(letzte: MarketApi.FinPeriod, s: QuartalsXbrl.Auswertung, jahre: List<MarketApi.FinPeriod>): Double? {
        if (s.periode != "Q3") return null
        val ytd = s.umsatzYtd?.takeIf { it > 0.0 } ?: return null
        val ytdAlt = s.umsatzYtdVorjahr?.takeIf { it > 0.0 } ?: return null
        val jahr = s.jahr.takeIf { it > 0 } ?: runCatching { LocalDate.parse(s.stichtag).year }.getOrNull() ?: return null
        fun jahresumsatz(j: Int) = jahre.firstOrNull { it.label.trim().take(4) == j.toString() }?.revenue?.takeIf { it > 0.0 }
        val neu = (jahresumsatz(jahr) ?: return null) - ytd
        val alt = (jahresumsatz(jahr - 1) ?: return null) - ytdAlt
        if (!(neu > 0.0 && alt > 0.0)) return null
        if (!(letzte.revenue > 0.0) || Math.abs(letzte.revenue / neu - 1.0) > UMSATZ_ABWEICHUNG) return null
        // Das Quartal der Liste muss auf das Quartal des Berichts folgen (nach Datum oder nach der Beschriftung)
        val ende = runCatching { LocalDate.parse(s.stichtag).toEpochDay() }.getOrNull() ?: return null
        if (letzte.endDate > 0L) {
            val abstand = letzte.endDate / TAG_MS - ende
            if (abstand !in 60..120) return null
        } else if (letzte.label.trim() != kalenderQuartal(ende + QUARTAL_TAGE)) return null
        return FinanzAnalyse084.yoyProzent(neu, alt)
    }

    // Yahoo beschriftet Quartale ohne Datum nach dem Kalenderquartal ihres Endes („3Q2026“ für ein Quartal bis September 2026)
    internal fun kalenderQuartal(tag: Long): String {
        val d = LocalDate.ofEpochDay(tag)
        return "${(d.monthValue - 1) / 3 + 1}Q${d.year}"
    }

    // Ein Quartal später, als Abstand der Quartalsenden (rund 13 Wochen)
    private const val QUARTAL_TAGE = 90L

    internal fun passt(letzte: MarketApi.FinPeriod, s: QuartalsXbrl.Auswertung, umsatzBericht: Double): Boolean {
        val ende = runCatching { LocalDate.parse(s.stichtag).toEpochDay() }.getOrNull() ?: return false
        if (letzte.endDate > 0L) return Math.abs(letzte.endDate / TAG_MS - ende) <= ENDE_TAGE
        // Ohne Datum (Yahoo-Quartale haben nur die Beschriftung): gleiches Kalenderquartal und gleicher Umsatz
        return letzte.label.trim() == kalenderQuartal(ende) && letzte.revenue > 0.0 && Math.abs(letzte.revenue / umsatzBericht - 1.0) <= UMSATZ_ABWEICHUNG
    }
}
