package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.sqrt

// Ereignisse im Kurschart (zuschaltbar, standardmaessig aus): Quartalszahlen, 8-K, Insider, 13D/13G, Analysten, Dividenden und
// Splits als kleine Marker am Tag, dazu der Sprung-Erklaerer, der bei einer ungewoehnlichen Tagesbewegung die Ereignisse
// desselben Tages plus minus einen Handelstag nennt. Reine Rechnung auf Tagen seit 1970 und Handelstagen der Kerzen, ohne Abruf.
object ChartEreignisse {

    // Reihenfolge = Rang als moegliche Ursache einer Kursbewegung (vorn zuerst). anlass false: wird nie als Ursache genannt
    // (Dividende und Split bewegen den bereinigten Kurs nicht, ein Insidergeschaeft folgt meist erst der Bewegung).
    enum class Art(val anlass: Boolean) {
        ZAHLEN(true), WARNZEICHEN(true), UEBERNAHME(true), GROSSHALTER(true), ANALYST_RUNTER(true), ANALYST_HOCH(true),
        INSIDER_VERKAUF(true), INSIDER_KAUF(true), DIVIDENDE(false), SPLIT(false),
        // [0.88, Nr. 13] Wichtige Schlagzeile, Beitrag des Praesidenten, der die Firma nennt, und Termine (Zahlen, Hauptversammlung,
        // Dividende; auch kuenftige, die am letzten Handelstag stehen). Hinten angefuegt: die Reihenfolge ist der Rang.
        NEWS(true), TRUMP(false), TERMIN(false),
    }

    // Kuenftige Termine liegen hinter der letzten Kerze und haetten keinen Platz im Chart; sie stehen am letzten Handelstag (das Blatt
    // nennt das Datum), hoechstens so viele Tage voraus.
    const val TERMIN_VORAUS_TAGE = 400L

    // tag: Tag des Ereignisses (Tage seit 1970), bekannt: Tag, an dem es oeffentlich wurde (Meldetag, nie vor tag).
    // Der Marker steht am Tag, die Zuordnung zu einer Bewegung gilt ab dem Meldetag.
    data class Ereignis(
        val tag: Long, val art: Art, val titel: String, val zusatz: String = "", val quelle: String = "", val link: String? = null,
        val bekannt: Long = tag,
    ) {
        val wirksam: Long get() = maxOf(tag, bekannt)
    }

    // Ein Marker im Chart: Kerzenindizes und Ereignisse, die zu einem Zeichen zusammenfallen.
    class Gruppe(val x: Float, val indizes: List<Int>, val ereignisse: List<Ereignis>) {
        // Wichtigste Art der Gruppe fuer Form und Farbe des Zeichens
        val art: Art get() = ereignisse.minByOrNull { it.art.ordinal }?.art ?: Art.DIVIDENDE
        val mehrere: Boolean get() = ereignisse.size > 1
    }

    // Erste Kerze, deren Handelstag nicht vor tag liegt: ein Ereignis am Wochenende oder Feiertag steht am naechsten Handelstag.
    // -1, wenn der Tag vor der ersten oder nach der letzten Kerze liegt. kerzenTage aufsteigend (bei Minutenkerzen mit Wiederholung).
    fun handelsIndex(tag: Long, kerzenTage: LongArray): Int {
        if (kerzenTage.isEmpty() || tag < kerzenTage.first() || tag > kerzenTage.last()) return -1
        var lo = 0
        var hi = kerzenTage.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (kerzenTage[mid] >= tag) hi = mid else lo = mid + 1
        }
        return lo
    }

    // Ereignisse je Kerzenindex; Ereignisse ausserhalb des gezeigten Zeitraums fallen weg, gleiche Tage stehen zusammen.
    fun nachIndex(ereignisse: List<Ereignis>, kerzenTage: LongArray): Map<Int, List<Ereignis>> =
        ereignisse.mapNotNull { e -> markerIndex(e, kerzenTage).takeIf { it >= 0 }?.let { it to e } }
            .groupBy({ it.first }, { it.second }).toList().sortedBy { it.first }.toMap()

    // Platz eines Ereignisses: sein Handelstag; ein kuenftiger Termin steht an der letzten Kerze
    fun markerIndex(e: Ereignis, kerzenTage: LongArray): Int {
        val i = handelsIndex(e.tag, kerzenTage)
        if (i >= 0 || e.art != Art.TERMIN || kerzenTage.isEmpty()) return i
        val letzte = kerzenTage.last()
        return if (e.tag > letzte && e.tag - letzte <= TERMIN_VORAUS_TAGE) kerzenTage.size - 1 else -1
    }

    // Marker zusammenfassen: liegen zwei Tage weniger als minAbstand (Pixel) auseinander, gehoeren sie zu einem Zeichen. So
    // bleiben in langen Zeitraeumen hoechstens breite / minAbstand Marker, in kurzen steht jeder Tag allein.
    fun buendeln(proIndex: Map<Int, List<Ereignis>>, xVon: (Int) -> Float, minAbstand: Float): List<Gruppe> {
        val aus = ArrayList<Gruppe>()
        var indizes = ArrayList<Int>()
        var start = 0f
        fun abschliessen() {
            if (indizes.isEmpty()) return
            aus += Gruppe(indizes.map(xVon).average().toFloat(), indizes.toList(), indizes.flatMap { proIndex[it].orEmpty() })
            indizes = ArrayList()
        }
        for (i in proIndex.keys.sorted()) {
            val x = xVon(i)
            if (indizes.isNotEmpty() && x - start >= minAbstand) abschliessen()
            if (indizes.isEmpty()) start = x
            indizes += i
        }
        abschliessen()
        return aus
    }

    // Zeichen der Spur, das einem Tipp bei x am naechsten liegt, hoechstens reichweite (Pixel) entfernt; sonst null (der Tipp gilt dem Chart).
    fun naechsteGruppe(gruppen: List<Gruppe>, x: Float, reichweite: Float): Gruppe? =
        gruppen.minByOrNull { abs(it.x - x) }?.takeIf { abs(it.x - x) <= reichweite }

    // Ungewoehnliche Tagesbewegung: Kerze index mit Veraenderung zum Vortag (Anteil, 0,05 = 5 %) und Vielfachem der ueblichen
    // Schwankung (Standardabweichung der Tagesveraenderungen der bis zu fenster Tage davor).
    class Sprung(val index: Int, val aenderung: Double, val vielfaches: Double)

    const val SPRUNG_FAKTOR = 2.5
    const val FENSTER = 60
    const val MIN_HISTORIE = 20
    const val MIN_BEWEGUNG = 0.01

    // Ueblichen Tagesschwankung: Standardabweichung (ueber alle Werte, nicht Stichprobe) der Tagesveraenderungen als Anteil.
    // Gleiche Rechnung fuer den Sprung-Erklaerer und den Alarm auf ungewoehnliche Bewegung (SigmaAlarm).
    fun streuung(veraenderungen: List<Double>): Double {
        if (veraenderungen.isEmpty()) return 0.0
        val mittel = veraenderungen.average()
        return sqrt(veraenderungen.sumOf { (it - mittel) * (it - mittel) } / veraenderungen.size)
    }

    // Nur Tageskerzen (jeder Tag einmal, Abstand im Mittel hoechstens fuenf Tage): bei Minuten- und Wochenkerzen gibt es keine
    // Tagesschwankung. Ohne mindestens minHistorie Tagesveraenderungen vor dem Tag wird nichts gemeldet. Die Bewegung muss
    // ausserdem mindestens mindest (Anteil) betragen, damit ein ruhiger Wert nicht schon bei einem halben Prozent auffaellt.
    fun sprunge(
        kerzenTage: LongArray, schluss: DoubleArray, faktor: Double = SPRUNG_FAKTOR, fenster: Int = FENSTER,
        minHistorie: Int = MIN_HISTORIE, mindest: Double = MIN_BEWEGUNG,
    ): List<Sprung> {
        val n = minOf(kerzenTage.size, schluss.size)
        if (n < minHistorie + 2) return emptyList()
        for (i in 1 until n) if (kerzenTage[i] <= kerzenTage[i - 1]) return emptyList()
        if ((kerzenTage[n - 1] - kerzenTage[0]).toDouble() / (n - 1) > 5.0) return emptyList()
        val r = DoubleArray(n) { i -> if (i == 0 || schluss[i - 1] <= 0.0 || schluss[i] <= 0.0) Double.NaN else schluss[i] / schluss[i - 1] - 1.0 }
        val aus = ArrayList<Sprung>()
        for (i in 1 until n) {
            if (r[i].isNaN() || abs(r[i]) < mindest) continue
            val von = maxOf(1, i - fenster)
            val davor = (von until i).map { r[it] }.filter { !it.isNaN() }
            if (davor.size < minHistorie) continue
            val streuung = streuung(davor)
            if (streuung <= 0.0) continue
            val v = abs(r[i]) / streuung
            if (v > faktor) aus += Sprung(i, r[i], v)
        }
        return aus
    }

    // Ereignisse, die zu einem Sprung passen: Meldetag am Sprungtag oder einen Handelstag davor oder danach (ein Wochenende
    // zaehlt nicht mit, ein Ereignis am Samstag steht am Montag). Reihenfolge: gleicher Tag, dann der Vortag (nachboerslich
    // gemeldet), dann der Folgetag; innerhalb eines Tages nach Rang der Art. Leer, wenn nichts passt: dann wird nichts behauptet.
    fun anlass(sprung: Sprung, kerzenTage: LongArray, ereignisse: List<Ereignis>): List<Ereignis> =
        ereignisse.filter { it.art.anlass }.mapNotNull { e ->
            val h = handelsIndex(e.wirksam, kerzenTage)
            if (h < 0) null else (h - sprung.index).takeIf { abs(it) <= 1 }?.let { it to e }
        }.sortedWith(compareBy({ rang(it.first) }, { it.second.art.ordinal }, { it.second.tag })).map { it.second }.distinctBy { it.art to it.titel }

    private fun rang(abstand: Int) = when (abstand) { 0 -> 0; -1 -> 1; else -> 2 }

    // Anlass je Kerzenindex fuer alle Spruenge des Zeitraums; Spruenge ohne passendes Ereignis fehlen.
    fun anlaesse(kerzenTage: LongArray, schluss: DoubleArray, ereignisse: List<Ereignis>): Map<Int, Pair<Sprung, List<Ereignis>>> =
        if (ereignisse.none { it.art.anlass }) emptyMap()
        else sprunge(kerzenTage, schluss).mapNotNull { s -> anlass(s, kerzenTage, ereignisse).takeIf { it.isNotEmpty() }?.let { s.index to (s to it) } }.toMap()
}
