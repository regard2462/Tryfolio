package app.tryfolio.engine

import app.tryfolio.market.AchtK
import java.time.LocalDate

// [0.88 Welle 2] Signal-Haeufung: Zeigen in den letzten 30 Tagen mehrere unabhaengige Quellen in dieselbe Richtung, steht eine Marke
// in der Karte "Fuer und Wider". Reine Rechnung ohne Netz.
//
// Regeln (schlicht, damit sie nachvollziehbar bleiben):
// - Eine Quelle (Gruppe) zaehlt hoechstens einmal, egal wie viele Meldungen sie hat. Mehrere Insidergeschaefte sind ein Signal.
// - Die Richtung einer Quelle ist die der Mehrheit ihrer Meldungen im Fenster. Gleich viele in beide Richtungen: die Quelle sagt nichts.
// - Gezaehlt wird der Tag, an dem ein Signal oeffentlich war (Meldetag), nicht der Tag des Geschaefts.
// - Haeufung ab drei Quellen in einer Richtung, stark ab vier. Zeigt die Gegenseite gleich viele oder mehr Quellen, gibt es keine Marke.
// - Die Waage zaehlt dieselben Fakten mit eigenem Gewicht. Die Marke ist deshalb kein Punkt der Waage und fliesst nicht in sie ein.
object SignalHaeufung {
    const val FENSTER_TAGE = 30
    const val MIN_GRUPPEN = 3
    const val STARK_AB = 4

    // Frist der 13F-Meldung nach Quartalsende: Ein Fall "Haus gegen eigenen Bestand" ist erst dann oeffentlich
    const val MELDEFRIST_13F_TAGE = 45L

    // RUECKKAUF: Rueckkaeufe des letzten Abschlusses (Stand). KAPITAL: neue Aktien (Shelf, 424B5, Privatplatzierung). WARNZEICHEN zaehlt
    // schwere 8-K-Warnzeichen und verspaetete Berichte (NT 10-K, NT 10-Q).
    enum class Gruppe { INSIDER, WARNZEICHEN, ANALYSTEN, GROSSHALTER, LEERVERKAUF, HAUS_GEGENLAUF, RUECKKAUF, KAPITAL }

    // tag: Tag, an dem das Signal oeffentlich war (Tage seit 1970); richtung: +1 dafuer, -1 dagegen; anzahl: Meldungen
    data class Signal(val gruppe: Gruppe, val richtung: Int, val tag: Long, val anzahl: Int = 1)

    // Eine Quelle im Ergebnis: Richtung, Zahl der Meldungen in dieser Richtung, juengster Tag. aktuell: Stand statt Ereignis (Leerverkauf, Stufungen)
    data class Teil(val gruppe: Gruppe, val richtung: Int, val anzahl: Int, val juengster: Long, val aktuell: Boolean)

    enum class Stufe { HAEUFUNG, STARK }

    // teile: Quellen in der Richtung der Haeufung (juengste zuerst); gegen: Quellen der Gegenseite
    class Ergebnis(val richtung: Int, val stufe: Stufe, val teile: List<Teil>, val gegen: List<Teil>) {
        val quellen: Int get() = teile.size
    }

    // Quellen mit Stand statt Ereignis tragen immer den heutigen Tag
    private val STAND = setOf(Gruppe.ANALYSTEN, Gruppe.LEERVERKAUF, Gruppe.RUECKKAUF)

    // Je Quelle die Mehrheitsrichtung im Fenster (heute und die 29 Tage davor)
    fun teile(signale: List<Signal>, heute: Long, tage: Int = FENSTER_TAGE): List<Teil> {
        val ab = heute - tage + 1
        return signale.filter { it.tag in ab..heute && it.richtung != 0 && it.anzahl > 0 }.groupBy { it.gruppe }.mapNotNull { (g, l) ->
            val netto = l.sumOf { it.richtung.coerceIn(-1, 1) * it.anzahl }
            if (netto == 0) return@mapNotNull null
            val r = if (netto > 0) 1 else -1
            val mit = l.filter { it.richtung.coerceIn(-1, 1) == r }
            Teil(g, r, mit.sumOf { it.anzahl }, mit.maxOf { it.tag }, g in STAND)
        }.sortedWith(compareByDescending<Teil> { it.juengster }.thenBy { it.gruppe.ordinal })
    }

    fun rechnen(signale: List<Signal>, heute: Long, tage: Int = FENSTER_TAGE): Ergebnis? {
        val alle = teile(signale, heute, tage)
        val dafuer = alle.filter { it.richtung > 0 }
        val dagegen = alle.filter { it.richtung < 0 }
        val r = when {
            dafuer.size >= MIN_GRUPPEN && dafuer.size > dagegen.size -> 1
            dagegen.size >= MIN_GRUPPEN && dagegen.size > dafuer.size -> -1
            else -> return null
        }
        val eigene = if (r > 0) dafuer else dagegen
        return Ergebnis(r, if (eigene.size >= STARK_AB) Stufe.STARK else Stufe.HAEUFUNG, eigene, if (r > 0) dagegen else dafuer)
    }

    // Tag, ab dem ein Fall "Haus gegen eigenen Bestand" oeffentlich war: nicht vor der Einstufung und nicht vor Ablauf der Meldefrist
    // des Quartals (Quartalsende plus 45 Tage). Ohne lesbaren Stichtag zaehlt der Tag der Einstufung.
    fun gegenlaufTag(zeitMs: Long, stichtag: String): Long {
        val einstufung = Math.floorDiv(zeitMs, 86_400_000L)
        val ende = runCatching { LocalDate.parse(stichtag).toEpochDay() }.getOrNull() ?: return einstufung
        return maxOf(einstufung, ende + MELDEFRIST_13F_TAGE)
    }

    // Leerverkaeufe: Stufe wie Bewertungsblick.leerStufe (0 bis 3), trend wie Bewertungsblick.leerTrend. Sinken sie bei mindestens
    // einigen Wetten, zaehlt das dafuer. Sonst zaehlen viele Wetten (ab Stufe 2) dagegen. Stand, deshalb der heutige Tag.
    fun leerSignal(stufe: Int, fallend: Boolean, heute: Long): Signal? = when {
        stufe >= 1 && fallend -> Signal(Gruppe.LEERVERKAUF, 1, heute)
        stufe >= 2 -> Signal(Gruppe.LEERVERKAUF, -1, heute)
        else -> null
    }

    // Rueckkaeufe der letzten zwoelf Monate mindestens so gross wie dieser Anteil am Boersenwert (0,01 = 1 %): dafuer. Stand, deshalb heute.
    const val RUECKKAUF_MIN = 0.01

    fun rueckkaufSignal(rendite: Double, heute: Long): Signal? =
        if (rendite.isFinite() && rendite >= RUECKKAUF_MIN) Signal(Gruppe.RUECKKAUF, 1, heute) else null

    private val KAPITAL = setOf(AchtK.Art.SHELF, AchtK.Art.AKTIENANGEBOT, AchtK.Art.PRIVATPLATZIERUNG)

    // 8-K und verwandte Meldungen einer Firma: schwere Warnzeichen und verspaetete Berichte dagegen (Quelle WARNZEICHEN), neue Aktien dagegen
    // (Quelle KAPITAL). Tag der Meldung; Meldungen ohne lesbaren Tag fehlen. Boersenwechsel und Entwarnung zaehlen nicht (AchtK.zaehlt).
    fun achtkSignale(w: List<AchtK.Warnzeichen>): List<Signal> = w.filter { AchtK.zaehlt(it) }.mapNotNull { z ->
        val t = runCatching { LocalDate.parse(z.tag.take(10)).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        when {
            z.art in KAPITAL -> Signal(Gruppe.KAPITAL, -1, t)
            AchtK.schwer(z) || z.art == AchtK.Art.VERSPAETET -> Signal(Gruppe.WARNZEICHEN, -1, t)
            else -> null
        }
    }

    // Analystenwechsel der letzten 30 Tage (Signale.Stufen): mehr Hoch- als Abstufungen dafuer, umgekehrt dagegen, gleich viele nichts
    fun stufenSignal(hoch: Int, ab: Int, heute: Long): Signal? = when {
        hoch > ab -> Signal(Gruppe.ANALYSTEN, 1, heute, hoch - ab)
        ab > hoch -> Signal(Gruppe.ANALYSTEN, -1, heute, ab - hoch)
        else -> null
    }
}
