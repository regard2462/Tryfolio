package app.tryfolio.engine

import kotlin.math.max
import kotlin.math.min

// [0.82] Regeln fuer den Seitenumbruch des Berichts, rein gerechnet (ExportBericht.Bau wendet sie an):
// - Ein Absatz bis zu KURZ_ABSATZ Zeilen wird nie zwischen zwei Seiten getrennt, laengere nur mit mindestens MIN_ZEILEN Zeilen je Seite
//   (bevorzugt nach einem Satzende).
// - Eine kurze Liste (Aufzaehlungspunkte, Nachrichten) bleibt zusammen, eine lange wird mit mindestens MIN_ZEILEN Eintraegen je Seite getrennt.
// - Eine Tabelle bis TABELLE_ZUSAMMEN Punkte Hoehe bleibt auf einer Seite, eine groessere beginnt mit Kopfzeile und zwei Zeilen und wiederholt
//   die Kopfzeile auf jeder Folgeseite.
object SeitenRegeln {
    const val KURZ_ABSATZ = 8
    const val MIN_ZEILEN = 2
    const val LISTE_ZUSAMMEN = 170f
    const val TABELLE_ZUSAMMEN = 230f

    private val SATZENDE = charArrayOf('.', '!', '?', ':', '"', '”', ')')

    // Wie viele Zeilen eines Absatzes auf der laufenden Seite stehen (frei: so viele Zeilen haben dort noch Platz).
    // Rueckgabe: alle Zeilen, wenn sie passen; 0, wenn der ganze Absatz auf die naechste Seite zieht; sonst die Zahl der Zeilen vor dem Umbruch
    fun absatzTeilung(zeilen: List<String>, frei: Int): Int {
        val n = zeilen.size
        if (frei >= n) return n
        if (n <= KURZ_ABSATZ) return 0
        val k = min(frei, n - MIN_ZEILEN)
        if (k < MIN_ZEILEN) return 0
        // Satzende bevorzugen, wenn es hoechstens drei Zeilen vor dem Seitenende liegt
        for (i in k downTo max(MIN_ZEILEN, k - 3)) {
            val s = zeilen[i - 1].trimEnd()
            if (s.isNotEmpty() && s.last() in SATZENDE) return i
        }
        return k
    }

    // Wie viele Eintraege einer Liste (Hoehen in Punkten) auf der laufenden Seite stehen (frei: Platz in Punkten).
    // Rueckgabe: alle, wenn sie passen; 0, wenn die ganze Liste auf die naechste Seite zieht (sie ist hoechstens zusammen hoch); sonst die
    // Zahl vor dem Umbruch, so dass auf beiden Seiten mindestens mindest Eintraege stehen
    fun listeTeilung(hoehen: List<Float>, frei: Float, zusammen: Float = LISTE_ZUSAMMEN, mindest: Int = MIN_ZEILEN): Int {
        val n = hoehen.size
        val gesamt = hoehen.sum()
        if (gesamt <= frei) return n
        if (gesamt <= zusammen) return 0
        var k = 0
        var summe = 0f
        while (k < n && summe + hoehen[k] <= frei) { summe += hoehen[k]; k++ }
        k = min(k, n - mindest)
        return if (k < mindest) 0 else k
    }

    // Hoechste Hoehe von Ueberschrift samt Einleitung, die mit einer Tabelle auf die neue Seite zieht
    const val ANKER_MAX = 150f

    // Zieht die Ueberschrift samt Einleitung (Anker, ankerY bis y) mit der Tabelle auf die neue Seite? Ja, wenn es einen Anker gibt, er nicht schon
    // oben auf der Seite steht (oben = Seitenrand) und mit der Einleitung nicht hoeher als ANKER_MAX ist
    fun ankerZiehtMit(hatAnker: Boolean, ankerY: Float, y: Float, oben: Float): Boolean =
        hatAnker && ankerY > oben + 1f && y - ankerY <= ANKER_MAX

    // Platz, den eine Tabelle vor ihrer ersten Zeile braucht: ganz, wenn sie klein ist (gesamt = Zeilen ohne Kopf, 0 = unbekannt), sonst Kopf und zwei Zeilen
    fun tabellenStart(kopf: Float, zeilenGesamt: Float, zeile: Float): Float =
        if (zeilenGesamt > 0f && kopf + zeilenGesamt <= TABELLE_ZUSAMMEN) kopf + zeilenGesamt else kopf + MIN_ZEILEN * zeile
}
