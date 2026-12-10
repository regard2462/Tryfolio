package app.tryfolio.engine

import app.tryfolio.engine.Fruehindikator.Phase

// Zyklen (0.88): je Zyklus eine feste, nachvollziehbare Regel, die aus einer Reihe Phasen schneidet. Aus denselben Phasen
// kommen die laufende Phase, ihre Dauer, der Schnitt der bisherigen Phasen gleicher Art und die Einordnung. Reine Rechnung
// auf Monatszahlen (Jahr mal 12 plus Monat minus 1, wie RezessionNyFed.monat), ohne Abruf.
//
// Zwei Regeln schneiden Phasen:
//  1. Wendepunkte (Zickzack): Ein Hoch gilt erst, wenn die Reihe danach um die Schwelle gefallen ist, ein Tief erst nach einem
//     Anstieg um die Schwelle. Dazwischen steigt oder faellt die Reihe. Bei gleichen Werten zaehlt der letzte Monat. Die
//     Schwelle steht je Zyklus fest (absolut in Punkten oder als Anteil).
//  2. Marken: Die Phasen stehen schon fest (NBER-Datierung der US-Konjunktur, Phase des OECD-Fruehindikators).
// Ein Wendepunkt wird erst bestaetigt, wenn die Reihe um die Schwelle abgewichen ist. Die laufende Phase beginnt am Monat des
// letzten bestaetigten Wendepunkts.
object Zyklen {

    enum class Einheit { MONATE, JAHRE }

    // art: Schluessel der Phase. von: Monat, in dem sie begann. bis: Monat, in dem die naechste begann, null = laeuft.
    // rand: Der Beginn liegt am Anfang der Reihe, die Phase kann schon laenger laufen (zaehlt nicht fuer den Schnitt).
    data class Lauf(val art: String, val von: Int, val bis: Int?, val rand: Boolean = false)

    // Wendepunkt: Monat, Hoch oder Tief, Wert, am Rand der Reihe
    data class Marke(val monat: Int, val hoch: Boolean, val wert: Double, val rand: Boolean = false)

    fun monat(jahr: Int, monat: Int) = jahr * 12 + monat - 1
    fun jahr(m: Int) = m.floorDiv(12)
    fun monatImJahr(m: Int) = m.mod(12) + 1

    // Monatszahl eines Tages seit 1970
    fun monatVonTag(tag: Long): Int = java.time.LocalDate.ofEpochDay(tag).let { monat(it.year, it.monthValue) }

    // Reihe aus (Tag seit 1970, Wert) auf einen Wert je Monat (der letzte Wert des Monats), aelteste zuerst
    fun monatlich(tage: List<Pair<Long, Double>>): List<Pair<Int, Double>> =
        tage.sortedBy { it.first }.map { monatVonTag(it.first) to it.second }.groupBy { it.first }.map { (m, l) -> m to l.last().second }.sortedBy { it.first }

    // ------------------------------------------------------------ Wendepunkte

    // relativ: Schwelle als Anteil (0,25 = 25 %), nur fuer Reihen ueber null; sonst Abstand in Einheiten der Reihe.
    fun wende(reihe: List<Pair<Int, Double>>, schwelle: Double, relativ: Boolean): List<Marke> {
        if (reihe.size < 2) return emptyList()
        fun steigt(tief: Double, v: Double) = if (relativ) tief > 0 && v >= tief * (1 + schwelle) - 1e-12 else v - tief >= schwelle - 1e-9
        fun faellt(hoch: Double, v: Double) = if (relativ) v > 0 && hoch >= v * (1 + schwelle) - 1e-12 else hoch - v >= schwelle - 1e-9
        val aus = ArrayList<Marke>()
        var richtung = 0
        var hochI = 0
        var tiefI = 0
        fun marke(i: Int, hoch: Boolean) {
            aus += Marke(reihe[i].first, hoch, reihe[i].second, rand = i == 0)
        }
        for (i in 1 until reihe.size) {
            val v = reihe[i].second
            when (richtung) {
                0 -> {
                    if (v >= reihe[hochI].second) hochI = i
                    if (v <= reihe[tiefI].second) tiefI = i
                    if (steigt(reihe[tiefI].second, v)) {
                        marke(tiefI, false); richtung = 1; hochI = i
                    } else if (faellt(reihe[hochI].second, v)) {
                        marke(hochI, true); richtung = -1; tiefI = i
                    }
                }
                1 -> {
                    if (v >= reihe[hochI].second) hochI = i
                    else if (faellt(reihe[hochI].second, v)) { marke(hochI, true); richtung = -1; tiefI = i }
                }
                else -> {
                    if (v <= reihe[tiefI].second) tiefI = i
                    else if (steigt(reihe[tiefI].second, v)) { marke(tiefI, false); richtung = 1; hochI = i }
                }
            }
        }
        return aus
    }

    // Phasen zwischen den Wendepunkten: nach einem Tief steigt die Reihe, nach einem Hoch faellt sie. Vor dem ersten
    // Wendepunkt gibt es keine Phase (der Beginn ist unbekannt). Die letzte Phase laeuft.
    fun laeufeAusWenden(w: List<Marke>, steigend: String, fallend: String): List<Lauf> =
        w.mapIndexed { i, m -> Lauf(if (m.hoch) fallend else steigend, m.monat, w.getOrNull(i + 1)?.monat, m.rand) }

    // Phasen eines Zyklus aus dem Zickzack einer Reihe
    fun laeufeZickzack(reihe: List<Pair<Int, Double>>, schwelle: Double, relativ: Boolean, steigend: String, fallend: String): List<Lauf> =
        laeufeAusWenden(wende(reihe, schwelle, relativ), steigend, fallend)

    // Phasen aus Marken, die schon feststehen: Folge (Monat, Art), jede Art gilt ab ihrem Monat bis zur naechsten
    fun laeufeAusMarken(marken: List<Pair<Int, String>>, ersterRand: Boolean = false): List<Lauf> =
        marken.mapIndexed { i, (m, art) -> Lauf(art, m, marken.getOrNull(i + 1)?.first, rand = ersterRand && i == 0) }

    // US-Konjunktur nach dem NBER: Rezessionen als (Jahr, Monat des Hochs, Jahr, Monat des Tiefs); mit nur zwei Zahlen
    // (Jahr, Monat des Hochs) ist die Rezession noch nicht beendet. Ab dem Tief nach dem Zweiten Weltkrieg: Expansion vom
    // Tief zum naechsten Hoch, Rezession vom Hoch zum Tief. nach: erster Monat, der zaehlt.
    fun laeufeNber(rezessionen: List<IntArray>, nach: Int = monat(1945, 10)): List<Lauf> {
        val marken = rezessionen.sortedBy { it[0] * 12 + it[1] }.flatMap { r ->
            if (r.size >= 4) listOf(monat(r[0], r[1]) to REZESSION, monat(r[2], r[3]) to EXPANSION) else listOf(monat(r[0], r[1]) to REZESSION)
        }.filter { it.first >= nach }
        return laeufeAusMarken(marken)
    }

    const val EXPANSION = "expansion"
    const val REZESSION = "rezession"

    // Phase des OECD-Fruehindikators je Monat (Regel von Fruehindikator.phase: ueber oder unter 100, Richtung gegen den
    // Vormonat): jeder Wechsel der Phase beginnt einen Lauf. Der erste Lauf beginnt am Rand der Reihe.
    fun laeufeCli(reihe: List<Pair<Int, Double>>): List<Lauf> {
        val aus = ArrayList<Lauf>()
        for (i in 1 until reihe.size) {
            val p = Fruehindikator.phase(reihe[i].second, reihe[i - 1].second).name
            val letzter = aus.lastOrNull()
            if (letzter == null || letzter.art != p) {
                if (letzter != null) aus[aus.size - 1] = letzter.copy(bis = reihe[i].first)
                aus += Lauf(p, reihe[i].first, null, rand = letzter == null)
            }
        }
        return aus
    }

    // ------------------------------------------------------------ Auswertung

    // dauer: Monate seit Beginn der laufenden Phase bis jetzt. dauern: Dauern der abgeschlossenen Phasen gleicher Art (ohne
    // die am Rand der Reihe), n = ihre Zahl, von und bis: Jahr der ersten und letzten gezaehlten Phase. kuerzer: wie viele von
    // ihnen kuerzer waren als die laufende, gleich: wie viele gleich lang.
    data class Auswertung(
        val aktuell: Lauf, val dauer: Int, val dauern: List<Int>, val median: Double?, val mittel: Double?,
        val von: Int?, val bis: Int?, val kuerzer: Int, val gleich: Int,
    ) {
        val n: Int get() = dauern.size
    }

    fun median(w: List<Int>): Double? {
        if (w.isEmpty()) return null
        val s = w.sorted()
        return if (s.size % 2 == 1) s[s.size / 2].toDouble() else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    // jetzt: Monat des letzten Werts der Reihe. null ohne laufende Phase.
    fun auswerten(laeufe: List<Lauf>, jetzt: Int): Auswertung? {
        val aktuell = laeufe.lastOrNull()?.takeIf { it.bis == null } ?: return null
        val fertig = laeufe.filter { it.bis != null && !it.rand && it.art == aktuell.art }
        val dauern = fertig.map { it.bis!! - it.von }
        val dauer = (jetzt - aktuell.von).coerceAtLeast(0)
        return Auswertung(
            aktuell, dauer, dauern, median(dauern), dauern.takeIf { it.isNotEmpty() }?.average(),
            fertig.firstOrNull()?.let { jahr(it.von) }, fertig.lastOrNull()?.let { jahr(it.bis!!) },
            dauern.count { it < dauer }, dauern.count { it == dauer },
        )
    }

    // Anzeige: ganze Jahre bei Jahresreihen, sonst Monate
    fun inEinheit(monate: Double, einheit: Einheit): Double = if (einheit == Einheit.JAHRE) monate / 12.0 else monate

    // Mindestzahl abgeschlossener Phasen fuer Schnitt und Einordnung
    const val MIN_N = 3

    // ------------------------------------------------------------ Anzeichen

    // Ein Anzeichen: wert (null ohne Daten), ob die Regel auf einen Wechsel der laufenden Phase deutet (null: fuer diese Phase
    // gibt es keine Regel oder keine Daten), Monat des Werts
    data class Anzeichen(val id: String, val wert: Double?, val deutet: Boolean?, val monat: Int? = null)

    // Wert einer Reihe m Monate vor dem letzten Monat (der letzte Wert bis dahin), null ohne
    fun wertVor(reihe: List<Pair<Int, Double>>, m: Int): Double? {
        val ziel = (reihe.lastOrNull()?.first ?: return null) - m
        return reihe.lastOrNull { it.first <= ziel }?.second
    }

    // Aenderung in Punkten gegen m Monate davor
    fun aenderung(reihe: List<Pair<Int, Double>>, m: Int): Double? {
        val jetzt = reihe.lastOrNull()?.second ?: return null
        return wertVor(reihe, m)?.let { jetzt - it }
    }

    // Aenderung in Prozent gegen m Monate davor (nur bei Werten ueber null)
    fun aenderungProzent(reihe: List<Pair<Int, Double>>, m: Int): Double? {
        val jetzt = reihe.lastOrNull()?.second ?: return null
        val vor = wertVor(reihe, m) ?: return null
        return if (vor > 0 && jetzt > 0) (jetzt / vor - 1.0) * 100.0 else null
    }

    // Jahresrate je Monat in Prozent (Wert gegen den Wert zwoelf Monate davor, nur bei Werten ueber null), aelteste zuerst
    fun jahresreihe(reihe: List<Pair<Int, Double>>): List<Pair<Int, Double>> {
        val m = reihe.associate { it.first to it.second }
        return reihe.mapNotNull { (k, v) -> m[k - 12]?.takeIf { it > 0 && v > 0 }?.let { k to (v / it - 1.0) * 100.0 } }
    }

    // Jahresrate eines Index in Prozent am Monat k (Index gegen zwoelf Monate davor), null ohne beide Werte
    fun jahresrate(reihe: List<Pair<Int, Double>>, k: Int): Double? {
        val m = reihe.associate { it.first to it.second }
        val jetzt = m[k] ?: return null
        val vor = m[k - 12] ?: return null
        return if (vor > 0) (jetzt / vor - 1.0) * 100.0 else null
    }

    // ------------------------------------------------------------ Branchen und Aktien

    // Aktie aus dem Katalog: Symbol, Land, Branchenschluessel
    data class Wert(val symbol: String, val name: String, val land: String, val branche: String)

    // Betroffene Werte: zuerst die eigenen (Depot und Beobachtungsliste) in den Branchen oder unter den Beispielen, dann
    // bekannte Beispiele, die der Katalog kennt und die nicht schon eigene sind. land: nur Werte dieses Landes (alpha-2).
    class Betroffen(val eigene: List<Wert>, val beispiele: List<Wert>)

    fun betroffen(
        katalog: List<Wert>, eigeneSymbole: Set<String>, branchen: Set<String>, beispiele: List<String>, land: String? = null,
        max: Int = 5,
    ): Betroffen {
        val passt = { w: Wert -> (w.branche in branchen || w.symbol in beispiele) && (land == null || w.land == land) }
        val eigene = katalog.filter { it.symbol in eigeneSymbole && passt(it) }.distinctBy { it.symbol }
        val nach = beispiele.withIndex().associate { it.value to it.index }
        val bekannt = if (beispiele.isEmpty()) {
            katalog.filter { it.branche in branchen && (land == null || it.land == land) }
        } else {
            katalog.filter { it.symbol in nach && (land == null || it.land == land) }.sortedBy { nach[it.symbol] }
        }
        val frei = bekannt.filter { it.symbol !in eigeneSymbole }.distinctBy { it.symbol }.take(max)
        return Betroffen(eigene, frei)
    }

    // Ein Phase des Fruehindikators als Schluessel
    fun cliArt(p: Phase): String = p.name
}
