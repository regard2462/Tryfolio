package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.sqrt

// Deutung einer Tagesbewegung im Rueckblick (0.88): wie ungewoehnlich sie ist (Vielfaches der ueblichen Tagesschwankung) und
// welcher Art die Nachricht ist, die sie vermutlich erklaert. Beides ist Rechnung aus vorhandenen Daten, keine Vorhersage.
object BewegungsDeutung {
    const val FENSTER = 60
    const val MIN_HISTORIE = 20

    // Ab diesem Vielfachen steht die Angabe im Rueckblick (darunter ist die Bewegung fuer den Wert gewoehnlich).
    const val ANZEIGE_AB = 1.5

    // Tagesveraenderungen als Anteil (0,01 = 1 %) aus Schlusskursen in zeitlicher Reihenfolge; Luecken und Nullen fallen heraus.
    fun veraenderungen(schluesse: List<Double>): List<Double> =
        (1 until schluesse.size).mapNotNull { i ->
            val a = schluesse[i - 1]
            val b = schluesse[i]
            if (a > 0.0 && b > 0.0 && a.isFinite() && b.isFinite()) b / a - 1.0 else null
        }

    // Vielfaches der ueblichen Tagesschwankung: |Bewegung| geteilt durch die Standardabweichung der letzten FENSTER Tagesveraenderungen
    // davor. Ohne MIN_HISTORIE Werte oder ohne Schwankung kein Ergebnis, damit nie eine Zahl aus zu wenig Daten steht.
    // prozent: Bewegung des Tages in Prozent; davor: Tagesveraenderungen vor dem Tag, aelteste zuerst.
    fun sigma(prozent: Double, davor: List<Double>): Double? {
        val fenster = davor.takeLast(FENSTER)
        if (fenster.size < MIN_HISTORIE || !prozent.isFinite()) return null
        val mittel = fenster.average()
        val streuung = sqrt(fenster.sumOf { (it - mittel) * (it - mittel) } / fenster.size)
        if (streuung <= 0.0) return null
        return abs(prozent / 100.0) / streuung
    }

    // Art der erklaerenden Nachricht
    enum class Art { ANALYST, AUSBLICK, ZAHLEN, UEBERNAHME, REGULIERUNG, KAPITAL, PRODUKT, AUFTRAG }

    private val I = RegexOption.IGNORE_CASE
    private val ANALYST = Regex("\\b(upgrad\\w*|downgrad\\w*|price target|analysts?|initiates coverage|raises? target|cuts? target)\\b|kursziel|hochgestuft|abgestuft|analyst|einstufung", I)
    private val AUSBLICK = Regex("\\b(guidance|outlook|forecasts?)\\b|\\b(raises?|lifts?|cuts?|lowers?|trims?|withdraws?)\\b.{0,30}\\b(targets?|view|expectations)\\b|prognose (angehoben|gesenkt|erhöht)|hebt .{0,20}prognose|senkt .{0,20}prognose|\\bausblick\\b", I)
    private val KAPITAL = Regex("\\b(share|stock) (offering|sale|buyback|repurchase)\\b|\\bbuybacks?\\b|\\bconvertible\\b|\\bdividend\\w*\\b|\\bstock split\\b|aktienrückkauf|kapitalerhöhung|dividende|aktiensplit|wandelanleihe", I)
    private val PRODUKT = Regex("\\b(launch(es|ed)?|unveils?|introduces?|rolls? out|announces new|debuts?)\\b|\\bnew (model|chip|product|device)\\b|präsentiert|stellt .{0,25}vor\\b|startet|vorgestellt|markteinführung", I)
    private val AUFTRAG = Regex("\\b(contracts?|orders?|partnerships?|partners? with|awarded|wins?|signs?)\\b.{0,40}|auftrag|partnerschaft|kooperation|rahmenvertrag", I)

    // Art aus dem Titel: zuerst Analystenurteile und Ausblick (sie enthalten oft Wortlaut von Zahlen), dann die Themen der
    // Nachrichtenseite (Zahlen, Uebernahme, Regulierung, Finanzierung), zuletzt Produkt und Auftrag. Ohne klare Art null.
    fun art(titel: String): Art? {
        if (ANALYST.containsMatchIn(titel)) return Art.ANALYST
        if (AUSBLICK.containsMatchIn(titel)) return Art.AUSBLICK
        for (t in NewsThemen.themen(titel)) {
            when (t) {
                NewsThemen.Thema.QUARTALSZAHLEN -> return Art.ZAHLEN
                NewsThemen.Thema.UEBERNAHMEN -> return Art.UEBERNAHME
                NewsThemen.Thema.REGULIERUNG -> return Art.REGULIERUNG
                NewsThemen.Thema.FINANZIERUNG -> return Art.KAPITAL
                else -> {}
            }
        }
        if (KAPITAL.containsMatchIn(titel)) return Art.KAPITAL
        if (PRODUKT.containsMatchIn(titel)) return Art.PRODUKT
        if (AUFTRAG.containsMatchIn(titel)) return Art.AUFTRAG
        return null
    }

    fun artAus(name: String?): Art? = name?.let { n -> Art.values().firstOrNull { it.name == n } }
}
