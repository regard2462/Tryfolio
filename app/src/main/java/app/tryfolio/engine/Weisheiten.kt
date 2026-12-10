package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// Boersenweisheiten (0.81): alte Regeln, an der langen Tagesreihe des S&P 500 (ab 1928) geprueft. Jede Karte traegt ein
// Urteil (stimmt, haengt ab, stimmt nicht), die Kennzahlen dazu und die Balken der Grafik. Gerechnet wird hier; die
// mitgelieferte Datei assets/indikatoren/weisheiten.json traegt nur die Ergebnisse (gebaut mit
// gradlew :desktop:weisheiten -Pdaten=<Ordner mit y_gspc.csv>). Die Diversifikation rechnet die App selbst aus den
// Jahresreihen der Boersengeschichte (diversifikation).
// Urteil bei Kalendermustern: Der Unterschied gilt als deutlich (stimmt), wenn er mehr als das Doppelte seiner statistischen
// Schwankung (Standardfehler) betraegt, als Tendenz (haengt ab) ab dem Einfachen. Darunter zeigen die Daten keinen Vorteil.
object Weisheiten {

    const val DATEI = "indikatoren/weisheiten.json"

    // OFFEN: mit offenen Daten nicht pruefbar (die Karte sagt, was fehlt)
    enum class Urteil { STIMMT, HAENGT_AB, STIMMT_NICHT, OFFEN }

    // RENDITE: Saeulen um die Nulllinie (gruen ueber, rot unter null), ANTEIL: waagerechte Balken von null bis zum groessten
    // Wert, PUNKTE: ein Punkt je Wert der Reihe, gruen ab null, sonst rot, KEINE: keine Grafik (nicht pruefbare Karten)
    enum class Art { RENDITE, ANTEIL, PUNKTE, KEINE }

    enum class Gruppe { RISIKO, HANDELN, KALENDER, ZYKLEN, MAKRO, STILE, KURIOS, FAUST }

    // Reihenfolge der Karten je Gruppe
    val GRUPPEN: List<Pair<Gruppe, List<String>>> = listOf(
        Gruppe.RISIKO to listOf("EINBAHN", "ZEITHEILT", "ZEIT", "DIVERS", "KRISE"),
        Gruppe.HANDELN to listOf("DIP", "MESSER", "KANONEN", "ATH", "TREND", "GOLDEN", "STOP", "GEWINNE", "HINHER", "VIXKAUF", "GERUECHT", "ZINSENTSCHEID"),
        Gruppe.KALENDER to listOf(
            "SELLMAY", "SEPTEMBER", "OKTOBER", "JANUAR", "BAROMETER", "ERSTERTAG", "FUENFTAGE", "SANTA", "MONATSWECHSEL", "MONTAG",
            "FREITAG13", "FEIERTAG", "HEXEN", "PRAESI", "MIDTERM",
        ),
        Gruppe.ZYKLEN to listOf("HAUSSE", "NAEHRT", "MEANREV", "TRENDENDE", "PESSIMISMUS", "REZVORWEG"),
        Gruppe.MAKRO to listOf("FED", "ZINSKURVE", "SHILLER"),
        Gruppe.STILE to listOf("KLEIN", "WERT", "MOMENTUM", "DOGS"),
        Gruppe.KURIOS to listOf("SUPERBOWL", "ROCKLAENGE"),
        Gruppe.FAUST to listOf(
            "F72", "FALTER", "F4PROZENT", "F6040", "FREBAL", "F5PROZENT", "NOTGROSCHEN", "KOSTEN30", "SPARPLAN", "STOP8", "RISIKO1",
            "VERLUST50", "RULE20", "PEG", "RULE40", "DIVZINS", "BUFFETT",
        ),
    )

    val IDS: List<String> = GRUPPEN.flatMap { it.second }

    // Karten, die die App beim Oeffnen aus den Jahresreihen der Boersengeschichte selbst rechnet (laufzeit, diversifikation);
    // sie stehen nicht in der Kartendatei
    val LAUFZEIT_IDS: List<String> = listOf("EINBAHN", "DIVERS", "FALTER", "F4PROZENT", "F6040", "FREBAL")

    // Nicht pruefbare Karten (Urteil OFFEN), ohne Zahlen
    val OFFEN_IDS: List<String> = listOf("GERUECHT", "ZINSENTSCHEID", "DOGS", "ROCKLAENGE", "PEG", "RULE40")

    // Zusaetzliche Reihen neben der Tagesreihe des S&P 500 (Dateien aus tools/daten/weisheiten_holen.py und warnrueckblick/holen.py);
    // Tage seit 1970. Fehlt eine Reihe, fallen die Karten weg, die sie brauchen.
    class Zeitreihe(val tage: LongArray, val werte: DoubleArray)

    class Extra(
        val vix: Zeitreihe? = null, val irx: Zeitreihe? = null, val tnx: Zeitreihe? = null, val w5000: Zeitreihe? = null,
        val bip: Zeitreihe? = null, val cape: Zeitreihe? = null, val shillerKurs: Zeitreihe? = null,
        val shillerDividende: Zeitreihe? = null, val shillerZins: Zeitreihe? = null, val shillerGewinn: Zeitreihe? = null,
        val cpi: Zeitreihe? = null, val smb: Zeitreihe? = null, val hml: Zeitreihe? = null, val mom: Zeitreihe? = null,
    )

    // Rezessionen der USA nach dem NBER (Business Cycle Dating Committee): Jahr und Monat des Hochs, Jahr und Monat des Tiefs
    val NBER: List<IntArray> = listOf(
        intArrayOf(1929, 8, 1933, 3), intArrayOf(1937, 5, 1938, 6), intArrayOf(1945, 2, 1945, 10), intArrayOf(1948, 11, 1949, 10),
        intArrayOf(1953, 7, 1954, 5), intArrayOf(1957, 8, 1958, 4), intArrayOf(1960, 4, 1961, 2), intArrayOf(1969, 12, 1970, 11),
        intArrayOf(1973, 11, 1975, 3), intArrayOf(1980, 1, 1980, 7), intArrayOf(1981, 7, 1982, 11), intArrayOf(1990, 7, 1991, 3),
        intArrayOf(2001, 3, 2001, 11), intArrayOf(2007, 12, 2009, 6), intArrayOf(2020, 2, 2020, 4),
    )

    // Sieger der Super Bowls I bis LIX: Jahr des Spiels und 1 fuer NFC oder einen Klub der NFL vor der Fusion von 1970, 0 fuer AFC oder AFL
    val SUPERBOWL: List<Pair<Int, Int>> = listOf(
        1967 to 1, 1968 to 1, 1969 to 0, 1970 to 0, 1971 to 1, 1972 to 1, 1973 to 0, 1974 to 0, 1975 to 1, 1976 to 1, 1977 to 0,
        1978 to 1, 1979 to 1, 1980 to 1, 1981 to 0, 1982 to 1, 1983 to 1, 1984 to 0, 1985 to 1, 1986 to 1, 1987 to 1, 1988 to 1,
        1989 to 1, 1990 to 1, 1991 to 1, 1992 to 1, 1993 to 1, 1994 to 1, 1995 to 1, 1996 to 1, 1997 to 1, 1998 to 0, 1999 to 0,
        2000 to 1, 2001 to 0, 2002 to 0, 2003 to 1, 2004 to 0, 2005 to 0, 2006 to 1, 2007 to 1, 2008 to 1, 2009 to 1, 2010 to 1,
        2011 to 1, 2012 to 1, 2013 to 0, 2014 to 1, 2015 to 0, 2016 to 0, 2017 to 0, 2018 to 1, 2019 to 0, 2020 to 0, 2021 to 1,
        2022 to 1, 2023 to 0, 2024 to 0, 2025 to 1,
    )

    // k: Endung des Textschluessels der Beschriftung (b0, b1 ...), w: Wert, f: Format des Werts (siehe Karte.f),
    // ton: Farbe bei ANTEIL (down, up, bezug, sonst neutral)
    @Serializable
    data class Balken(val k: String, val w: Double, val f: String = "s1", val ton: String = "")

    // z: Kennzahlen, die in die Texte der Karte eingesetzt werden, in der Reihenfolge der Platzhalter {0}, {1} ...;
    // f: Format je Kennzahl, durch Komma getrennt (n0 n1 Zahl, p0 p1 p2 Prozent, s0 s1 s2 Prozent mit Vorzeichen, y Jahr).
    // reihe: Werte der Punktegrafik, von, bis: Jahre der Auswertung.
    @Serializable
    data class Karte(
        val id: String, val urteil: Urteil, val art: Art, val z: List<Double>, val f: String,
        val balken: List<Balken> = emptyList(), val reihe: List<Double> = emptyList(), val von: Int = 0, val bis: Int = 0,
    )

    @Serializable
    data class Datei(val stand: String, val karten: List<Karte>)

    // Kosten je Hin- und Rueckweg in Prozent und Wechsel im Jahr der Rechnung zu "Hin und her macht Taschen leer" (Annahme)
    const val WECHSEL_KOSTEN = 0.25
    const val WECHSEL_ZAHL = 12

    // Ereignisse der Karte "Kanonen": Kriege und Krisen mit Beginn (Tag des Ereignisses)
    val KANONEN_TAGE: List<LocalDate> = listOf(
        LocalDate.of(1939, 9, 1), LocalDate.of(1941, 12, 7), LocalDate.of(1950, 6, 25), LocalDate.of(1962, 10, 16),
        LocalDate.of(1973, 10, 6), LocalDate.of(1990, 8, 2), LocalDate.of(1991, 1, 17), LocalDate.of(2001, 9, 11),
        LocalDate.of(2003, 3, 20), LocalDate.of(2022, 2, 24), LocalDate.of(2023, 10, 7),
    )

    // Hilfen

    private fun datum(tag: Long): LocalDate = LocalDate.ofEpochDay(tag)

    private fun runden(v: Double, stellen: Int = 3): Double {
        val f = 10.0.pow(stellen)
        return Math.round(v * f) / f
    }

    internal fun mittel(x: List<Double>): Double = if (x.isEmpty()) 0.0 else x.sum() / x.size

    // Standardabweichung der Stichprobe
    internal fun abweichung(x: List<Double>): Double {
        if (x.size < 2) return 0.0
        val m = mittel(x)
        return sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1))
    }

    // Anteil der Werte, die die Bedingung erfuellen, in Prozent
    private fun anteil(x: List<Double>, ok: (Double) -> Boolean): Double = if (x.isEmpty()) 0.0 else 100.0 * x.count(ok) / x.size

    // Abstand des Mittelwerts von einem festen Vergleichswert in Standardfehlern
    internal fun tEinzel(werte: List<Double>, vergleich: Double): Double {
        val s = abweichung(werte)
        return if (werte.size < 2 || s <= 0.0) 0.0 else (mittel(werte) - vergleich) / (s / sqrt(werte.size.toDouble()))
    }

    // Abstand zweier Mittelwerte in Standardfehlern (Welch)
    internal fun tZwei(a: List<Double>, b: List<Double>): Double {
        if (a.size < 2 || b.size < 2) return 0.0
        val se = sqrt(abweichung(a).pow(2) / a.size + abweichung(b).pow(2) / b.size)
        return if (se <= 0.0) 0.0 else (mittel(a) - mittel(b)) / se
    }

    // Ab zwei Standardfehlern deutlich, ab einem als Tendenz
    internal fun urteilVonT(t: Double): Urteil = if (t >= 2.0) Urteil.STIMMT else if (t >= 1.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT

    // Erster Index mit tage[i] >= tag
    internal fun ersterAb(tage: LongArray, tag: Long): Int {
        var lo = 0
        var hi = tage.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (tage[m] < tag) lo = m + 1 else hi = m
        }
        return lo
    }

    // Rendite in Prozent vom Tag i bis zum ersten Schluss `dazu` Tage spaeter; null, wenn die Reihe dort schon endet
    internal fun vorwaerts(tage: LongArray, kurs: DoubleArray, i: Int, dazu: Int): Double? {
        val j = ersterAb(tage, tage[i] + dazu)
        return if (j >= tage.size) null else (kurs[j] / kurs[i] - 1.0) * 100.0
    }

    // Hoechststand bis einschliesslich zum Tag
    internal fun spitzen(kurs: DoubleArray): DoubleArray {
        val s = DoubleArray(kurs.size)
        var m = 0.0
        for (i in kurs.indices) { if (kurs[i] > m) m = kurs[i]; s[i] = m }
        return s
    }

    // Groesster Rueckgang eines Verlaufs in Prozent (negativ)
    internal fun groessterRueckgang(werte: DoubleArray): Double {
        if (werte.isEmpty()) return 0.0
        var spitze = werte[0]
        var m = 0.0
        for (v in werte) {
            if (v > spitze) spitze = v
            val d = v / spitze - 1.0
            if (d < m) m = d
        }
        return m * 100.0
    }

    // Hausse und Baisse nach der 20-Prozent-Regel: Eine Baisse beginnt, wenn der Index 20 % unter seinem Hoch schliesst
    // (bestaetigt), und endet, wenn er 20 % ueber dem seither tiefsten Stand schliesst (wende). Index auf das Hoch (hoch) und
    // das Tief (tief) der Baisse; die Hausse laeuft vom Tief der Baisse davor (start) bis zum Hoch.
    internal class Baisse(val hoch: Int, val bestaetigt: Int, val tief: Int, val wende: Int)
    internal class Hausse(val start: Int, val hoch: Int)
    internal class Phasen(val baissen: List<Baisse>, val haussen: List<Hausse>)

    internal fun phasen(kurs: DoubleArray, schwelle: Double = 0.2): Phasen {
        val baissen = ArrayList<Baisse>()
        val haussen = ArrayList<Hausse>()
        if (kurs.size < 2) return Phasen(baissen, haussen)
        var hausse = true
        var ext = 0
        var start = 0
        var hoch = 0
        var best = 0
        for (i in 1 until kurs.size) {
            if (hausse) {
                if (kurs[i] > kurs[ext]) ext = i
                else if (kurs[i] <= kurs[ext] * (1.0 - schwelle)) {
                    haussen.add(Hausse(start, ext))
                    hoch = ext
                    best = i
                    hausse = false
                    ext = i
                }
            } else {
                if (kurs[i] < kurs[ext]) ext = i
                else if (kurs[i] >= kurs[ext] * (1.0 + schwelle)) {
                    baissen.add(Baisse(hoch, best, ext, i))
                    start = ext
                    hausse = true
                    ext = i
                }
            }
        }
        return Phasen(baissen, haussen)
    }

    // Rendite pro Jahr in Prozent
    private fun proJahr(ende: Double, anfang: Double, jahre: Double): Double = ((ende / anfang).pow(1.0 / jahre) - 1.0) * 100.0

    // Karten

    private fun karte(
        id: String, urteil: Urteil, art: Art, z: List<Double>, f: String, balken: List<Balken> = emptyList(),
        reihe: List<Double> = emptyList(), von: Int = 0, bis: Int = 0,
    ): Karte = Karte(id, urteil, art, z.map { runden(it) }, f, balken.map { it.copy(w = runden(it.w)) }, reihe.map { runden(it, 1) }, von, bis)

    // Karte Einbahnstrasse aus der Tagesreihe des Index (Tage seit 1970, Schlusskurse); die App rechnet sie beim Oeffnen selbst,
    // weil die Datei keine Jahresrenditen eines Index enthaelt
    fun einbahnLaufzeit(tage: LongArray, kurs: DoubleArray): Karte? {
        if (tage.size != kurs.size || kurs.size < 1000) return null
        return einbahn(tage, kurs, Kursmuster.jahresRenditen(Kursmuster.monatsEnden(tage, kurs)))
    }

    private fun einbahn(tage: LongArray, kurs: DoubleArray, jahre: List<Pair<Int, Double>>): Karte? {
        if (jahre.size < 20) return null
        // Tiefster Stand im Lauf des Jahres gegen den bis dahin hoechsten Schluss, beginnend mit dem Schluss des Vorjahres
        val tiefe = HashMap<Int, Double>()
        var jahr = Int.MIN_VALUE
        var spitze = 0.0
        for (i in tage.indices) {
            val y = datum(tage[i]).year
            if (y != jahr) { jahr = y; spitze = if (i > 0) kurs[i - 1] else kurs[i] }
            if (kurs[i] > spitze) spitze = kurs[i]
            val d = kurs[i] / spitze - 1.0
            if (d < (tiefe[y] ?: 0.0)) tiefe[y] = d
        }
        val renditen = jahre.map { it.second }
        val verlust = renditen.count { it < 0.0 }
        val mit10 = jahre.count { (tiefe[it.first] ?: 0.0) <= -0.10 }
        val teil = verlust.toDouble() / jahre.size
        val urteil = if (teil >= 0.2) Urteil.STIMMT else if (teil >= 0.1) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "EINBAHN", urteil, Art.PUNKTE, listOf(verlust.toDouble(), jahre.size.toDouble(), mit10.toDouble(), renditen.min(), renditen.max()),
            "n0,n0,n0,s0,s0", reihe = renditen.map { if (it < 0.0) minOf(it, -0.1) else it }, von = jahre.first().first, bis = jahre.last().first,
        )
    }

    private fun zeitHeilt(enden: List<Pair<Int, Double>>): Karte? {
        val v = enden.map { it.second }
        val horizonte = listOf(1, 5, 10, 20)
        if (v.size < 12 * 20 + 12) return null
        val anteile = horizonte.map { h ->
            val w = (0 until v.size - 12 * h).map { v[it + 12 * h] / v[it] - 1.0 }
            anteil(w) { it < 0.0 }
        }
        val urteil = if (anteile[2] <= anteile[0] / 2) Urteil.STIMMT else if (anteile[2] < anteile[0]) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "ZEITHEILT", urteil, Art.ANTEIL, anteile, "p0,p0,p0,p0",
            horizonte.indices.map { Balken("b$it", anteile[it], "p0", "down") }, von = enden.first().first / 12, bis = enden.last().first / 12,
        )
    }

    private fun zeit(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        if (n < 1000) return null
        val r = DoubleArray(n - 1) { kurs[it + 1] / kurs[it] - 1.0 }
        val jahre = (tage[n - 1] - tage[0]) / 365.25
        val ordnung = r.indices.sortedBy { r[it] }
        fun rendite(ohne: Set<Int>): Double {
            var f = 1.0
            for (i in r.indices) if (i !in ohne) f *= 1.0 + r[i]
            return (f.pow(1.0 / jahre) - 1.0) * 100.0
        }
        val beste10 = ordnung.takeLast(10)
        val halten = rendite(emptySet())
        val ohne10 = rendite(beste10.toSet())
        val ohne30 = rendite(ordnung.takeLast(30).toSet())
        val ohneSchlechte = rendite(ordnung.take(10).toSet())
        // Beste Tage am Vortag in einer Phase mehr als 20 % unter dem Hoechststand
        val sp = spitzen(kurs)
        val inBaisse = beste10.count { kurs[it] / sp[it] - 1.0 <= -0.2 }
        val urteil = if (halten - ohne10 >= 0.5) Urteil.STIMMT else Urteil.HAENGT_AB
        return karte(
            "ZEIT", urteil, Art.RENDITE, listOf(halten, ohne10, ohne30, ohneSchlechte, inBaisse.toDouble(), jahre), "s1,s1,s1,s1,n0,n0",
            listOf(Balken("b0", halten), Balken("b1", ohne10), Balken("b2", ohne30), Balken("b3", ohneSchlechte)),
            von = datum(tage[0]).year, bis = datum(tage[n - 1]).year,
        )
    }

    // Mittlere Rendite eines Kalendermonats gegen den Durchschnitt der uebrigen Monate; richtung 1: Monat soll staerker sein,
    // -1: schwaecher
    private fun monatKarte(id: String, monat: Int, richtung: Int, monate: List<Pair<Int, Double>>): Karte? {
        val dieser = monate.filter { it.first % 12 == monat }.map { it.second }
        val rest = monate.filter { it.first % 12 != monat }.map { it.second }
        if (dieser.size < 20 || rest.isEmpty()) return null
        val m = mittel(dieser)
        val rm = mittel(rest)
        val urteil = urteilVonT(richtung * tEinzel(dieser, rm))
        return karte(
            id, urteil, Art.RENDITE, listOf(m, anteil(dieser) { it > 0.0 }, dieser.size.toDouble(), rm), "s1,p0,n0,s1",
            listOf(Balken("b0", m), Balken("b1", rm)), von = monate.first().first / 12, bis = monate.last().first / 12,
        )
    }

    private fun barometer(enden: List<Pair<Int, Double>>): Karte? {
        val kurs = enden.toMap()
        val hoch = ArrayList<Double>()
        val tief = ArrayList<Double>()
        for ((m, dezember) in enden) {
            if (m % 12 != 11) continue
            val jan = kurs[m + 1] ?: continue
            val dez = kurs[m + 12] ?: continue
            val rest = (dez / jan - 1.0) * 100.0
            if (jan / dezember > 1.0) hoch.add(rest) else tief.add(rest)
        }
        if (hoch.size < 10 || tief.size < 10) return null
        val urteil = urteilVonT(tZwei(hoch, tief))
        return karte(
            "BAROMETER", urteil, Art.RENDITE,
            listOf(mittel(hoch), anteil(hoch) { it > 0.0 }, hoch.size.toDouble(), mittel(tief), anteil(tief) { it > 0.0 }, tief.size.toDouble()),
            "s1,p0,n0,s1,p0,n0", listOf(Balken("b0", mittel(hoch)), Balken("b1", mittel(tief))),
            von = enden.first().first / 12 + 1, bis = enden.last().first / 12,
        )
    }

    // Letzte fuenf Handelstage im Dezember und erste zwei im Januar gegen ein beliebiges Fenster von sieben Handelstagen
    private fun santa(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        if (n < 1000) return null
        val dez = HashMap<Int, MutableList<Int>>()
        val jan = HashMap<Int, MutableList<Int>>()
        for (i in tage.indices) {
            val d = datum(tage[i])
            if (d.monthValue == 12) dez.getOrPut(d.year) { ArrayList() }.add(i)
            else if (d.monthValue == 1) jan.getOrPut(d.year) { ArrayList() }.add(i)
        }
        val santa = ArrayList<Double>()
        for (y in dez.keys.sorted()) {
            val d = dez[y] ?: continue
            val j = jan[y + 1] ?: continue
            if (d.size < 6 || j.size < 2) continue
            santa.add((kurs[j[1]] / kurs[d[d.size - 6]] - 1.0) * 100.0)
        }
        if (santa.size < 20) return null
        val fenster = (0 until n - 7).map { (kurs[it + 7] / kurs[it] - 1.0) * 100.0 }
        val tm = mittel(fenster)
        val urteil = urteilVonT(tEinzel(santa, tm))
        return karte(
            "SANTA", urteil, Art.RENDITE,
            listOf(mittel(santa), anteil(santa) { it > 0.0 }, santa.size.toDouble(), tm, anteil(fenster) { it > 0.0 }), "s1,p0,n0,s1,p0",
            listOf(Balken("b0", mittel(santa)), Balken("b1", tm)), von = dez.keys.min(), bis = dez.keys.max() + 1,
        )
    }

    // Montag gegen die anderen Wochentage, bis 1989 und seit 1990 (ab 1953, seit die Boerse samstags schliesst)
    private fun montag(tage: LongArray, kurs: DoubleArray): Karte? {
        val frueh = ArrayList<Double>()
        val fruehRest = ArrayList<Double>()
        val spaet = ArrayList<Double>()
        val spaetRest = ArrayList<Double>()
        val start = LocalDate.of(1953, 1, 1).toEpochDay()
        for (i in 1 until kurs.size) {
            if (tage[i] < start) continue
            val d = datum(tage[i])
            val w = d.dayOfWeek.value
            if (w > 5) continue
            val r = (kurs[i] / kurs[i - 1] - 1.0) * 100.0
            val alt = d.year < 1990
            if (w == 1) (if (alt) frueh else spaet).add(r) else (if (alt) fruehRest else spaetRest).add(r)
        }
        if (frueh.size < 200 || spaet.size < 200) return null
        val tF = tEinzel(frueh, mittel(fruehRest))
        val tS = tEinzel(spaet, mittel(spaetRest))
        val urteil = if (tF <= -2.0 && tS <= -2.0) Urteil.STIMMT else if (tF > -1.0 && tS > -1.0) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return karte(
            "MONTAG", urteil, Art.RENDITE,
            listOf(mittel(frueh), mittel(fruehRest), mittel(spaet), mittel(spaetRest), frueh.size.toDouble(), spaet.size.toDouble()), "s2,s2,s2,s2,n0,n0",
            listOf(Balken("b0", mittel(frueh), "s2"), Balken("b1", mittel(fruehRest), "s2"), Balken("b2", mittel(spaet), "s2"), Balken("b3", mittel(spaetRest), "s2")),
            von = 1953, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    // Jahr 1 bis 4 nach einer US-Wahl; Jahr 3 (das Jahr vor der naechsten Wahl) gegen alle anderen
    private fun praesident(jahre: List<Pair<Int, Double>>): Karte? {
        if (jahre.size < 40) return null
        val je = (1..4).map { z -> jahre.filter { Kursmuster.zyklusJahr(it.first) == z }.map { it.second } }
        if (je.any { it.size < 5 }) return null
        val rest = je[0] + je[1] + je[3]
        val mittelwerte = je.map { mittel(it) }
        val urteil = if (mittelwerte[2] < mittelwerte.max()) Urteil.STIMMT_NICHT else urteilVonT(tZwei(je[2], rest))
        return karte(
            "PRAESI", urteil, Art.RENDITE,
            mittelwerte + listOf(je[2].count { it > 0.0 }.toDouble(), je[2].size.toDouble(), mittel(rest)), "s1,s1,s1,s1,n0,n0,s1",
            mittelwerte.indices.map { Balken("b$it", mittelwerte[it]) }, von = jahre.first().first, bis = jahre.last().first,
        )
    }

    // Mittel und Anteil der Zwoelfmonatsrenditen ueber alle Tage
    internal class Alle(val mittel: Double, val plus: Double)

    internal fun alleZwoelf(tage: LongArray, kurs: DoubleArray): Alle {
        val w = kurs.indices.mapNotNull { vorwaerts(tage, kurs, it, 365) }
        return Alle(mittel(w), anteil(w) { it > 0.0 })
    }

    // Ab Jahresbeginn auf einen Rueckgang von 10 % unter dem Hoechststand warten (hoechstens ein Jahr, das Geld liegt ohne Zins)
    // gegen sofort kaufen, jeweils bewertet fuenf Jahre nach dem Start
    private fun dip(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val n = kurs.size
        val sp = spitzen(kurs)
        val sofort = ArrayList<Double>()
        val warten = ArrayList<Double>()
        var kam = 0
        var gewinnt = 0
        var jahr = datum(tage[0]).year + 1
        while (true) {
            val i0 = ersterAb(tage, LocalDate.of(jahr, 1, 1).toEpochDay())
            if (i0 >= n) break
            val ende = ersterAb(tage, tage[i0] + 5 * 365)
            if (ende >= n) break
            val grenze = tage[i0] + 365
            var kauf = -1
            var i = i0
            while (i < n && tage[i] <= grenze) {
                if (kurs[i] <= 0.9 * sp[i]) { kauf = i; break }
                i++
            }
            if (kauf >= 0) kam++ else kauf = ersterAb(tage, grenze)
            val s = (kurs[ende] / kurs[i0] - 1.0) * 100.0
            val w = (kurs[ende] / kurs[kauf] - 1.0) * 100.0
            sofort.add(s)
            warten.add(w)
            if (w > s) gewinnt++
            jahr++
        }
        if (sofort.size < 20) return null
        // Zwoelf Monate nach dem ersten Schluss 10 % unter dem Hoechststand (neu scharf erst nach einem neuen Hoch)
        val nachRueckgang = ArrayList<Double>()
        var scharf = true
        for (i in 1 until n) {
            if (kurs[i] >= sp[i]) scharf = true
            else if (scharf && kurs[i] <= 0.9 * sp[i]) {
                scharf = false
                vorwaerts(tage, kurs, i, 365)?.let { nachRueckgang.add(it) }
            }
        }
        val anteilGewinnt = gewinnt.toDouble() / sofort.size
        val urteil = if (anteilGewinnt >= 0.6) Urteil.STIMMT else if (anteilGewinnt <= 0.4) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return karte(
            "DIP", urteil, Art.RENDITE,
            listOf(
                gewinnt.toDouble(), sofort.size.toDouble(), mittel(sofort), mittel(warten), kam.toDouble(), mittel(nachRueckgang),
                anteil(nachRueckgang) { it > 0.0 }, alle.mittel, nachRueckgang.size.toDouble(),
            ),
            "n0,n0,s1,s1,n0,s1,p0,s1,n0", listOf(Balken("b0", mittel(sofort)), Balken("b1", mittel(warten))),
            von = datum(tage[0]).year + 1, bis = datum(tage[n - 1]).year,
        )
    }

    // Kauf im Rueckgang von 20 % gegen Kauf nach der Trendwende (20 % ueber dem Tief), jeweils zwoelf Monate danach
    private fun messer(tage: LongArray, kurs: DoubleArray): Karte? {
        val baissen = phasen(kurs).baissen
        if (baissen.size < 5) return null
        val a = baissen.mapNotNull { vorwaerts(tage, kurs, it.bestaetigt, 365) }
        val b = baissen.mapNotNull { vorwaerts(tage, kurs, it.wende, 365) }
        if (a.size < 5 || b.size < 5) return null
        val weiter = mittel(baissen.map { (kurs[it.tief] / kurs[it.bestaetigt] - 1.0) * 100.0 })
        val ma = mittel(a)
        val mb = mittel(b)
        val urteil = if (mb - ma >= 3.0 && weiter <= -10.0) Urteil.STIMMT else if (ma >= mb) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return karte(
            "MESSER", urteil, Art.RENDITE, listOf(ma, anteil(a) { it > 0.0 }, mb, anteil(b) { it > 0.0 }, weiter, baissen.size.toDouble()), "s1,p0,s1,p0,s0,n0",
            listOf(Balken("b0", ma), Balken("b1", mb)), von = datum(tage[baissen.first().hoch]).year, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    // Einstieg am ersten Schluss ab dem Tag des Ereignisses; Rendite nach 1, 3, 6 und 12 Monaten
    private fun kanonen(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val tageDazu = listOf(30, 91, 182, 365)
        val einstiege = KANONEN_TAGE.map { ersterAb(tage, it.toEpochDay()) }.filter { it > 0 && it < kurs.size }
        val je = tageDazu.map { d -> einstiege.mapNotNull { vorwaerts(tage, kurs, it, d) } }
        if (je.any { it.size < 5 }) return null
        val m = je.map { mittel(it) }
        val plus12 = anteil(je[3]) { it > 0.0 }
        val urteil = if (plus12 >= 70.0 && m[3] > alle.mittel) Urteil.STIMMT else if (m[3] > 0.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "KANONEN", urteil, Art.RENDITE, m + listOf(plus12, je[3].size.toDouble(), alle.mittel, einstiege.size.toDouble()), "s1,s1,s1,s1,p0,n0,s1,n0",
            m.indices.map { Balken("b$it", m[it]) }, von = KANONEN_TAGE.first().year, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    // Zwoelf Monate nach einem Schluss auf Rekordhoch gegen zwoelf Monate nach einem beliebigen Tag
    private fun rekord(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val sp = spitzen(kurs)
        val nach = ArrayList<Double>()
        var tageHoch = 0
        for (i in 1 until kurs.size) {
            if (kurs[i] < sp[i]) continue
            tageHoch++
            vorwaerts(tage, kurs, i, 365)?.let { nach.add(it) }
        }
        if (nach.size < 100) return null
        val m = mittel(nach)
        val urteil = if (m >= alle.mittel - 1.0) Urteil.STIMMT_NICHT else if (m < alle.mittel - 3.0) Urteil.STIMMT else Urteil.HAENGT_AB
        return karte(
            "ATH", urteil, Art.RENDITE, listOf(m, anteil(nach) { it > 0.0 }, alle.mittel, alle.plus, tageHoch.toDouble()), "s1,p0,s1,p0,n0",
            listOf(Balken("b0", m), Balken("b1", alle.mittel)), von = datum(tage[0]).year, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    // Ergebnis einer Handelsregel gegen Halten ueber denselben Zeitraum: Rendite pro Jahr und groesster Rueckgang in Prozent,
    // Wechsel pro Jahr, erstes Jahr
    internal class Lauf(val rendite: Double, val rueckgang: Double, val wechsel: Double, val halten: Double, val haltenRueckgang: Double, val ab: Int)

    // Nur investiert, wenn der Schluss ueber dem Mittel der letzten `fenster` Schlusskurse liegt (Signal vom Vortag), sonst Geld ohne Zins
    internal fun trend(tage: LongArray, kurs: DoubleArray, fenster: Int = 200): Lauf? {
        val n = kurs.size
        if (n < fenster + 250) return null
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + kurs[i]
        val start = fenster - 1
        var drin = false
        var wechsel = 0
        var f = 1.0
        val verlauf = DoubleArray(n - start)
        verlauf[0] = 1.0
        for (i in start until n - 1) {
            val mittelwert = (summe[i + 1] - summe[i + 1 - fenster]) / fenster
            val signal = kurs[i] > mittelwert
            if (signal != drin) { wechsel++; drin = signal }
            if (drin) f *= kurs[i + 1] / kurs[i]
            verlauf[i - start + 1] = f
        }
        val jahre = (tage[n - 1] - tage[start]) / 365.25
        return Lauf(
            proJahr(f, 1.0, jahre), groessterRueckgang(verlauf), wechsel / jahre, proJahr(kurs[n - 1], kurs[start], jahre),
            groessterRueckgang(kurs.copyOfRange(start, n)), datum(tage[start]).year,
        )
    }

    // Verkauf, wenn der Schluss `abstand` unter dem hoechsten Schluss seit dem Einstieg liegt, Wiedereinstieg, wenn er `abstand`
    // ueber dem seither tiefsten Schluss liegt; dazwischen Geld ohne Zins
    internal fun stopp(tage: LongArray, kurs: DoubleArray, abstand: Double = 0.10): Lauf? {
        val n = kurs.size
        if (n < 500) return null
        var drin = true
        var spitze = kurs[0]
        var tief = 0.0
        var wechsel = 0
        var f = 1.0
        val verlauf = DoubleArray(n)
        verlauf[0] = 1.0
        for (i in 1 until n) {
            if (drin) {
                f *= kurs[i] / kurs[i - 1]
                if (kurs[i] > spitze) spitze = kurs[i]
                if (kurs[i] <= spitze * (1.0 - abstand)) { drin = false; tief = kurs[i]; wechsel++ }
            } else {
                if (kurs[i] < tief) tief = kurs[i]
                if (kurs[i] >= tief * (1.0 + abstand)) { drin = true; spitze = kurs[i]; wechsel++ }
            }
            verlauf[i] = f
        }
        val jahre = (tage[n - 1] - tage[0]) / 365.25
        return Lauf(proJahr(f, 1.0, jahre), groessterRueckgang(verlauf), wechsel / jahre, proJahr(kurs[n - 1], kurs[0], jahre), groessterRueckgang(kurs), datum(tage[0]).year)
    }

    // Urteil einer Handelsregel: stimmt, wenn sie mindestens so viel bringt wie Halten und den Rueckgang kleiner haelt,
    // haengt ab, wenn sie nur den Rueckgang deutlich (um ein Drittel) senkt
    internal fun urteilRegel(l: Lauf): Urteil = when {
        l.rendite >= l.halten && l.rueckgang > l.haltenRueckgang -> Urteil.STIMMT
        abs(l.rueckgang) <= 0.7 * abs(l.haltenRueckgang) -> Urteil.HAENGT_AB
        else -> Urteil.STIMMT_NICHT
    }

    private fun regelKarte(id: String, l: Lauf, bis: Int, wechselFormat: String = "n0"): Karte = karte(
        id, urteilRegel(l), Art.RENDITE, listOf(l.rendite, l.halten, l.rueckgang, l.haltenRueckgang, l.wechsel, l.ab.toDouble()), "s1,s1,s0,s0,$wechselFormat,y",
        listOf(Balken("b0", l.rendite), Balken("b1", l.halten)), von = l.ab, bis = bis,
    )

    // Rendite pro Jahr nach Kosten bei `wechsel` Hin- und Rueckwegen im Jahr
    fun nachKosten(rendite: Double, kostenProzent: Double, wechsel: Int): Double = ((1.0 + rendite / 100.0) * (1.0 - kostenProzent / 100.0).pow(wechsel) - 1.0) * 100.0

    private fun hinHer(tage: LongArray, kurs: DoubleArray): Karte {
        val n = kurs.size
        val rendite = proJahr(kurs[n - 1], kurs[0], (tage[n - 1] - tage[0]) / 365.25)
        val m = MarktSchlagen
        val rest = nachKosten(rendite, WECHSEL_KOSTEN, WECHSEL_ZAHL)
        val urteil = if (m.HAUSHALTE_VIEL.wert <= m.HAUSHALTE_MARKT.wert - 2.0) Urteil.STIMMT else Urteil.HAENGT_AB
        return karte(
            "HINHER", urteil, Art.ANTEIL,
            listOf(rendite, WECHSEL_KOSTEN, WECHSEL_ZAHL.toDouble(), rest, m.HAUSHALTE_MARKT.wert, m.HAUSHALTE_SCHNITT.wert, m.HAUSHALTE_VIEL.wert), "s1,p2,n0,s1,p1,p1,p1",
            listOf(Balken("b0", m.HAUSHALTE_MARKT.wert, "p1", "bezug"), Balken("b1", m.HAUSHALTE_SCHNITT.wert, "p1", "neutral"), Balken("b2", m.HAUSHALTE_VIEL.wert, "p1", "down")),
            von = datum(tage[0]).year, bis = datum(tage[n - 1]).year,
        )
    }

    private fun hausse(tage: LongArray, kurs: DoubleArray): Karte? {
        val p = phasen(kurs)
        // Die erste Hausse beginnt mit der Reihe, nicht an einem Tief
        val haussen = p.haussen.drop(1)
        if (haussen.size < 3 || p.baissen.size < 3) return null
        val hJahre = mittel(haussen.map { (tage[it.hoch] - tage[it.start]) / 365.25 })
        val hGewinn = mittel(haussen.map { (kurs[it.hoch] / kurs[it.start] - 1.0) * 100.0 })
        val bMonate = mittel(p.baissen.map { (tage[it.tief] - tage[it.hoch]) / 30.44 })
        val bVerlust = mittel(p.baissen.map { (kurs[it.tief] / kurs[it.hoch] - 1.0) * 100.0 })
        // Tempo je Monat in Log-Prozent
        val tempoHausse = ln(1.0 + hGewinn / 100.0) / (hJahre * 12.0)
        val tempoBaisse = abs(ln(1.0 + bVerlust / 100.0)) / bMonate
        val urteil = if (tempoBaisse >= 1.5 * tempoHausse) Urteil.STIMMT else if (tempoBaisse > tempoHausse) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "HAUSSE", urteil, Art.RENDITE, listOf(hJahre, hGewinn, bMonate, bVerlust, p.baissen.size.toDouble(), haussen.size.toDouble()), "n1,s0,n0,s0,n0,n0",
            listOf(Balken("b0", hGewinn, "s0"), Balken("b1", bVerlust, "s0")), von = datum(tage[0]).year, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    // Folgejahr nach einem Plusjahr gegen das nach einem Minusjahr
    private fun naehrt(jahre: List<Pair<Int, Double>>): Karte? {
        val hoch = ArrayList<Double>()
        val tief = ArrayList<Double>()
        for (i in 1 until jahre.size) {
            if (jahre[i].first != jahre[i - 1].first + 1) continue
            if (jahre[i - 1].second > 0.0) hoch.add(jahre[i].second) else tief.add(jahre[i].second)
        }
        if (hoch.size < 10 || tief.size < 10) return null
        val urteil = urteilVonT(tZwei(hoch, tief))
        return karte(
            "NAEHRT", urteil, Art.RENDITE,
            listOf(mittel(hoch), anteil(hoch) { it > 0.0 }, hoch.size.toDouble(), mittel(tief), anteil(tief) { it > 0.0 }, tief.size.toDouble()),
            "s1,p0,n0,s1,p0,n0", listOf(Balken("b0", mittel(hoch)), Balken("b1", mittel(tief))),
            von = jahre.first().first, bis = jahre.last().first,
        )
    }

    // ------------------------------------------------------------------------------------------------------------------
    // Weitere Weisheiten und Faustregeln (0.81), gleiche Definitionen wie tools/daten/weisheiten.py

    internal fun monatVon(tag: Long): Int {
        val d = datum(tag)
        return d.year * 12 + d.monthValue - 1
    }

    internal fun median(x: List<Double>): Double {
        if (x.isEmpty()) return 0.0
        val s = x.sorted()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    // t-Wert zweier Mittelwerte aus Zeitraeumen, die sich um das k-fache ueberlappen (wirksame Zahl: n / k)
    internal fun tZweiU(a: List<Double>, b: List<Double>, k: Int): Double = tZwei(a, b) / sqrt(k.toDouble())

    private fun letzteJeMonat(z: Zeitreihe): Map<Int, Double> {
        val m = LinkedHashMap<Int, Double>()
        for (i in z.tage.indices) m[monatVon(z.tage[i])] = z.werte[i]
        return m
    }

    private fun offen(id: String): Karte = Karte(id, Urteil.OFFEN, Art.KEINE, emptyList(), "")

    private fun plusAnteil(x: List<Double>): Double = anteil(x) { it > 0.0 }

    private fun monatswechsel(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        val mon = IntArray(n) { monatVon(tage[it]) }
        val innen = ArrayList<Double>()
        val aussen = ArrayList<Double>()
        var zaehl = 0
        var fenster = 0
        for (i in 0 until n) {
            zaehl = if (i == 0 || mon[i] != mon[i - 1]) 1 else zaehl + 1
            if (i == 0) continue
            val x = (kurs[i] / kurs[i - 1] - 1.0) * 100.0
            val letzter = i + 1 < n && mon[i + 1] != mon[i]
            if (letzter) fenster++
            (if (zaehl <= 3 || letzter) innen else aussen).add(x)
        }
        if (innen.size < 100 || aussen.size < 100) return null
        return karte(
            "MONATSWECHSEL", urteilVonT(tZwei(innen, aussen)), Art.RENDITE, listOf(mittel(innen), mittel(aussen), fenster.toDouble(), plusAnteil(innen), plusAnteil(aussen)),
            "s2,s2,n0,p0,p0", listOf(Balken("b0", mittel(innen), "s2"), Balken("b1", mittel(aussen), "s2")), von = datum(tage[1]).year, bis = datum(tage[n - 1]).year,
        )
    }

    // Tag vor einem Boersenfeiertag (genau ein Wochentag faellt aus) gegen alle anderen Tage ab 1953
    private fun feiertag(tage: LongArray, kurs: DoubleArray): Karte? {
        val start = LocalDate.of(1953, 1, 1).toEpochDay()
        val vor = ArrayList<Double>()
        val rest = ArrayList<Double>()
        for (i in 1 until kurs.size) {
            if (tage[i] < start) continue
            val d0 = datum(tage[i])
            if (d0.dayOfWeek.value > 5) continue
            var hol = false
            if (i + 1 < kurs.size) {
                var fehlend = 0
                for (x in 1 until (tage[i + 1] - tage[i]).toInt()) if (d0.plusDays(x.toLong()).dayOfWeek.value <= 5) fehlend++
                hol = fehlend == 1
            }
            (if (hol) vor else rest).add((kurs[i] / kurs[i - 1] - 1.0) * 100.0)
        }
        if (vor.size < 100) return null
        return karte(
            "FEIERTAG", urteilVonT(tZwei(vor, rest)), Art.RENDITE, listOf(mittel(vor), mittel(rest), vor.size.toDouble(), plusAnteil(vor), plusAnteil(rest)),
            "s2,s2,n0,p0,p0", listOf(Balken("b0", mittel(vor), "s2"), Balken("b1", mittel(rest), "s2")), von = 1953, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    private fun freitag13(tage: LongArray, kurs: DoubleArray): Karte? {
        val start = LocalDate.of(1953, 1, 1).toEpochDay()
        val f13 = ArrayList<Double>()
        val rest = ArrayList<Double>()
        for (i in 1 until kurs.size) {
            if (tage[i] < start) continue
            val d0 = datum(tage[i])
            if (d0.dayOfWeek.value != 5) continue
            (if (d0.dayOfMonth == 13) f13 else rest).add((kurs[i] / kurs[i - 1] - 1.0) * 100.0)
        }
        if (f13.size < 50) return null
        return karte(
            "FREITAG13", urteilVonT(-tZwei(f13, rest)), Art.RENDITE, listOf(mittel(f13), mittel(rest), f13.size.toDouble(), plusAnteil(f13), plusAnteil(rest)),
            "s2,s2,n0,p0,p0", listOf(Balken("b0", mittel(f13), "s2"), Balken("b1", mittel(rest), "s2")), von = 1953, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    // Zwischenwahljahr (Jahr 2 des Zyklus) gegen die uebrigen Jahre, dazu die zwoelf Monate von Ende Oktober des Zwischenwahljahrs an
    private fun midterm(jahre: List<Pair<Int, Double>>, enden: List<Pair<Int, Double>>, alle: Alle): Karte? {
        val je = listOf(2, 1, 3, 4).map { z -> jahre.filter { Kursmuster.zyklusJahr(it.first) == z }.map { it.second } }
        val mid = je[0]
        val rest = je[1] + je[2] + je[3]
        if (mid.size < 10) return null
        val kurs = enden.toMap()
        val nach = ArrayList<Double>()
        for ((y, _) in jahre) {
            if (Kursmuster.zyklusJahr(y) != 2) continue
            val a = kurs[y * 12 + 9]
            val b = kurs[y * 12 + 21]
            if (a != null && b != null) nach.add((b / a - 1.0) * 100.0)
        }
        if (nach.size < 10) return null
        val urteil = if (mittel(mid) >= mittel(rest)) Urteil.STIMMT_NICHT else urteilVonT(-tZwei(mid, rest))
        return karte(
            "MIDTERM", urteil, Art.RENDITE,
            listOf(mittel(mid), plusAnteil(mid), mid.size.toDouble(), mittel(rest), mittel(nach), plusAnteil(nach), nach.size.toDouble(), alle.mittel), "s1,p0,n0,s1,s1,p0,n0,s1",
            listOf(Balken("b0", mittel(mid)), Balken("b1", mittel(rest)), Balken("b2", mittel(nach)), Balken("b3", alle.mittel)), von = jahre.first().first, bis = jahre.last().first,
        )
    }

    // Rest des Jahres nach einem Plus bzw. Minus der ersten `n` Handelstage
    private fun ersteTage(tage: LongArray, kurs: DoubleArray, id: String, n: Int): Karte? {
        val erste = HashMap<Int, Int>()
        val letzte = HashMap<Int, Int>()
        for (i in tage.indices) {
            val y = datum(tage[i]).year
            if (y !in erste) erste[y] = i
            letzte[y] = i
        }
        val hoch = ArrayList<Double>()
        val tief = ArrayList<Double>()
        for (y in erste.keys.sorted()) {
            val f = erste.getValue(y)
            if (f == 0 || (y + 1) !in erste) continue
            val e = f + n - 1
            val ende = letzte.getValue(y)
            if (e >= ende) continue
            val sig = kurs[e] / kurs[f - 1] - 1.0
            val rest = (kurs[ende] / kurs[e] - 1.0) * 100.0
            (if (sig > 0.0) hoch else tief).add(rest)
        }
        if (hoch.size < 10 || tief.size < 10) return null
        return karte(
            id, urteilVonT(tZwei(hoch, tief)), Art.RENDITE, listOf(mittel(hoch), plusAnteil(hoch), hoch.size.toDouble(), mittel(tief), plusAnteil(tief), tief.size.toDouble()),
            "s1,p0,n0,s1,p0,n0", listOf(Balken("b0", mittel(hoch)), Balken("b1", mittel(tief))),
            von = erste.keys.min() + 1, bis = erste.keys.filter { (it + 1) in erste }.max(),
        )
    }

    private fun dritterFreitag(jahr: Int, monat: Int): LocalDate {
        val d1 = LocalDate.of(jahr, monat, 1)
        val bis = (((4 - (d1.dayOfWeek.value - 1)) % 7) + 7) % 7
        return d1.plusDays((bis + 14).toLong())
    }

    // Grosser Verfallstag (dritter Freitag im Maerz, Juni, September, Dezember) ab 1990: Betrag der Tagesrendite gegen die uebrigen Tage
    private fun hexen(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        val start = LocalDate.of(1990, 1, 1).toEpochDay()
        val menge = HashSet<Int>()
        for (jahr in 1990..datum(tage[n - 1]).year) for (monat in listOf(3, 6, 9, 12)) {
            val tag = dritterFreitag(jahr, monat).toEpochDay()
            if (tag > tage[n - 1]) continue
            val i = ersterAb(tage, tag)
            menge.add(if (i < n && tage[i] == tag) i else i - 1)
        }
        val hex = ArrayList<Double>()
        val rest = ArrayList<Double>()
        val hexS = ArrayList<Double>()
        for (i in 1 until n) {
            if (tage[i] < start) continue
            val x = (kurs[i] / kurs[i - 1] - 1.0) * 100.0
            if (i in menge) { hex.add(abs(x)); hexS.add(x) } else rest.add(abs(x))
        }
        if (hex.size < 40) return null
        return karte(
            "HEXEN", urteilVonT(tZwei(hex, rest)), Art.RENDITE, listOf(mittel(hex), mittel(rest), hex.size.toDouble(), mittel(hexS), plusAnteil(hexS)),
            "p2,p2,n0,s2,p0", listOf(Balken("b0", mittel(hex), "p2"), Balken("b1", mittel(rest), "p2")), von = 1990, bis = datum(tage[n - 1]).year,
        )
    }

    // Golden Cross (50-Tage-Linie schneidet die 200-Tage-Linie von unten) und Death Cross (von oben): zwoelf Monate danach
    private fun golden(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val n = kurs.size
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + kurs[i]
        fun sma(i: Int, w: Int) = (summe[i + 1] - summe[i + 1 - w]) / w
        val gold = ArrayList<Double>()
        val tod = ArrayList<Double>()
        for (i in 200 until n) {
            val vorher = sma(i - 1, 50) - sma(i - 1, 200)
            val jetzt = sma(i, 50) - sma(i, 200)
            if (vorher <= 0.0 && jetzt > 0.0) vorwaerts(tage, kurs, i, 365)?.let { gold.add(it) }
            else if (vorher >= 0.0 && jetzt < 0.0) vorwaerts(tage, kurs, i, 365)?.let { tod.add(it) }
        }
        if (gold.size < 8 || tod.size < 8) return null
        val mg = mittel(gold)
        val md = mittel(tod)
        val urteil = if (mg - md >= 3.0 && mg > alle.mittel) Urteil.STIMMT else if (mg <= md) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return karte(
            "GOLDEN", urteil, Art.RENDITE, listOf(mg, plusAnteil(gold), gold.size.toDouble(), md, plusAnteil(tod), tod.size.toDouble(), alle.mittel), "s1,p0,n0,s1,p0,n0,s1",
            listOf(Balken("b0", mg), Balken("b1", md), Balken("b2", alle.mittel)), von = datum(tage[199]).year, bis = datum(tage[n - 1]).year,
        )
    }

    // Gewinnmitnahme: nach 252 Handelstagen mit mindestens 25 % Plus 126 Handelstage ohne Anlage (kein Zins)
    internal fun gewinne(tage: LongArray, kurs: DoubleArray, fenster: Int = 252, schwelle: Double = 0.25, pause: Int = 126): Lauf? {
        val n = kurs.size
        if (n < fenster + 250) return null
        var f = 1.0
        val verlauf = ArrayList<Double>()
        verlauf.add(1.0)
        var zaehler = 0
        var wechsel = 0
        for (i in fenster until n - 1) {
            val aus: Boolean
            if (zaehler > 0) { zaehler--; aus = true }
            else if (kurs[i] / kurs[i - fenster] - 1.0 >= schwelle) { zaehler = pause - 1; wechsel++; aus = true }
            else aus = false
            if (!aus) f *= kurs[i + 1] / kurs[i]
            verlauf.add(f)
        }
        val jahre = (tage[n - 1] - tage[fenster]) / 365.25
        return Lauf(
            proJahr(f, 1.0, jahre), groessterRueckgang(verlauf.toDoubleArray()), wechsel / jahre, proJahr(kurs[n - 1], kurs[fenster], jahre),
            groessterRueckgang(kurs.copyOfRange(fenster, n)), datum(tage[fenster]).year,
        )
    }

    // Krise = Chance: Erholung nach Rueckgaengen von mindestens 20 % bis zum alten Hoch, dazu die Rendite ab dem Tief
    private fun krise(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        val baissen = phasen(kurs).baissen
        if (baissen.size < 5) return null
        val fall = ArrayList<Double>()
        val erh = ArrayList<Double>()
        val plus12 = ArrayList<Double>()
        val j5 = ArrayList<Double>()
        for (b in baissen) {
            fall.add((tage[b.tief] - tage[b.hoch]) / 30.44)
            for (x in b.tief + 1 until n) if (kurs[x] >= kurs[b.hoch]) { erh.add((tage[x] - tage[b.tief]) / 365.25); break }
            vorwaerts(tage, kurs, b.tief, 365)?.let { plus12.add(it) }
            vorwaerts(tage, kurs, b.tief, 5 * 365)?.let { j5.add(((1.0 + it / 100.0).pow(1.0 / 5.0) - 1.0) * 100.0) }
        }
        if (erh.size < 5 || plus12.size < 5 || j5.isEmpty()) return null
        val p12 = plusAnteil(plus12)
        val urteil = if (p12 >= 80.0) Urteil.STIMMT else if (p12 >= 60.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "KRISE", urteil, Art.ANTEIL, listOf(baissen.size.toDouble(), mittel(fall), mittel(erh), erh.max(), mittel(plus12), p12, mittel(j5)), "n0,n0,n1,n1,s0,p0,s1",
            listOf(Balken("b0", mittel(erh), "n1", "neutral"), Balken("b1", median(erh), "n1", "neutral"), Balken("b2", erh.max(), "n1", "down")),
            von = datum(tage[baissen.first().hoch]).year, bis = datum(tage[n - 1]).year,
        )
    }

    // Mean Reversion: Folgejahr nach einem Jahr mit mindestens 25 % Plus oder 15 % Minus
    private fun meanrev(jahre: List<Pair<Int, Double>>): Karte? {
        val hoch = ArrayList<Double>()
        val tief = ArrayList<Double>()
        val alle = ArrayList<Double>()
        for (i in 1 until jahre.size) {
            if (jahre[i].first != jahre[i - 1].first + 1) continue
            alle.add(jahre[i].second)
            if (jahre[i - 1].second >= 25.0) hoch.add(jahre[i].second)
            else if (jahre[i - 1].second <= -15.0) tief.add(jahre[i].second)
        }
        if (hoch.size < 5 || tief.size < 5) return null
        val unten = mittel(tief) >= mittel(alle) + 3.0
        val oben = mittel(hoch) <= mittel(alle) - 3.0
        val urteil = if (unten && oben) Urteil.STIMMT else if (unten || oben) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "MEANREV", urteil, Art.RENDITE,
            listOf(mittel(hoch), plusAnteil(hoch), hoch.size.toDouble(), mittel(tief), plusAnteil(tief), tief.size.toDouble(), mittel(alle), plusAnteil(alle)), "s1,p0,n0,s1,p0,n0,s1,p0",
            listOf(Balken("b0", mittel(hoch)), Balken("b1", mittel(tief)), Balken("b2", mittel(alle))), von = jahre.first().first, bis = jahre.last().first,
        )
    }

    // Ueberhitzung: erster Schluss mehr als 15 % ueber dem 200-Tage-Mittel (neu scharf unter 5 %), danach zwoelf Monate
    private fun trendende(tage: LongArray, kurs: DoubleArray, alle: Alle): Karte? {
        val n = kurs.size
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + kurs[i]
        var scharf = true
        val drei = ArrayList<Double>()
        val zwoelf = ArrayList<Double>()
        val rueck = ArrayList<Double>()
        for (i in 199 until n) {
            val ueber = kurs[i] / ((summe[i + 1] - summe[i - 199]) / 200.0) - 1.0
            if (ueber < 0.05) scharf = true
            else if (ueber >= 0.15 && scharf) {
                scharf = false
                val v12 = vorwaerts(tage, kurs, i, 365) ?: continue
                val e = ersterAb(tage, tage[i] + 365)
                zwoelf.add(v12)
                drei.add(vorwaerts(tage, kurs, i, 91) ?: 0.0)
                var tiefster = kurs[i]
                for (j in i..e) if (kurs[j] < tiefster) tiefster = kurs[j]
                rueck.add((tiefster / kurs[i] - 1.0) * 100.0)
            }
        }
        if (zwoelf.size < 8) return null
        val m12 = mittel(zwoelf)
        val urteil = if (m12 <= alle.mittel - 3.0) Urteil.STIMMT else if (m12 >= alle.mittel - 1.0) Urteil.STIMMT_NICHT else Urteil.HAENGT_AB
        return karte(
            "TRENDENDE", urteil, Art.RENDITE, listOf(zwoelf.size.toDouble(), mittel(drei), m12, plusAnteil(zwoelf), mittel(rueck), alle.mittel, 15.0), "n0,s1,s1,p0,s0,s1,n0",
            listOf(Balken("b0", m12), Balken("b1", alle.mittel)), von = datum(tage[199]).year, bis = datum(tage[n - 1]).year,
        )
    }

    // Bewertung (Shiller-KGV) an den Tiefs und Hochs der Baissen gegen alle Monate
    private fun pessimismus(tage: LongArray, kurs: DoubleArray, cape: Map<Int, Double>): Karte? {
        val baissen = phasen(kurs).baissen
        if (baissen.size < 5) return null
        val ersterM = monatVon(tage[0])
        val letzterM = monatVon(tage[kurs.size - 1])
        val alle = cape.filter { it.key in ersterM..letzterM }.values.toList()
        val tief = baissen.mapNotNull { cape[monatVon(tage[it.tief])] }
        val hoch = baissen.mapNotNull { cape[monatVon(tage[it.hoch])] }
        if (tief.size < 5 || hoch.size < 5 || alle.isEmpty()) return null
        val ma = mittel(alle)
        val mt = mittel(tief)
        val unter = anteil(tief) { it < ma }
        val urteil = if (mt <= 0.85 * ma && unter >= 70.0) Urteil.STIMMT else if (mt < ma) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "PESSIMISMUS", urteil, Art.ANTEIL, listOf(mt, mittel(hoch), ma, tief.size.toDouble(), unter), "n0,n0,n0,n0,p0",
            listOf(Balken("b0", mt, "n0", "up"), Balken("b1", ma, "n0", "neutral"), Balken("b2", mittel(hoch), "n0", "down")),
            von = datum(tage[0]).year, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    // Die Boerse dreht vor dem Ende der Rezession: Monate zwischen dem Tief des Index waehrend der Rezession und ihrem Ende
    private fun rezvorweg(tage: LongArray, kurs: DoubleArray): Karte? {
        val leads = ArrayList<Double>()
        val ups = ArrayList<Double>()
        val nach = ArrayList<Double>()
        for (q in NBER) {
            val a = ersterAb(tage, LocalDate.of(q[0], q[1], 1).toEpochDay())
            val ny = if (q[3] < 12) q[2] else q[2] + 1
            val nm = if (q[3] < 12) q[3] + 1 else 1
            val e = ersterAb(tage, LocalDate.of(ny, nm, 1).toEpochDay())
            if (e >= kurs.size || e - a < 2) continue
            val tief = (a until e).minByOrNull { kurs[it] }!!
            leads.add(((q[2] * 12 + q[3] - 1) - monatVon(tage[tief])).toDouble())
            ups.add((kurs[e - 1] / kurs[tief] - 1.0) * 100.0)
            vorwaerts(tage, kurs, e - 1, 365)?.let { nach.add(it) }
        }
        if (leads.size < 8 || nach.isEmpty()) return null
        val voraus = anteil(leads) { it >= 1.0 }
        val md = median(leads)
        val urteil = if (voraus >= 80.0 && md >= 3.0) Urteil.STIMMT else if (voraus >= 60.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "REZVORWEG", urteil, Art.PUNKTE, listOf(leads.size.toDouble(), mittel(leads), voraus, md, mittel(ups), mittel(nach)), "n0,n1,p0,n1,s0,s1",
            reihe = leads, von = NBER.first()[0], bis = NBER.last()[2],
        )
    }

    // S&P 500 zwoelf Monate nach jedem Monatsende (Monatsende gegen Monatsende), in der Reihenfolge der Monate
    private fun zukunft12(enden: List<Pair<Int, Double>>): Map<Int, Double> {
        val kurs = enden.toMap()
        val aus = LinkedHashMap<Int, Double>()
        for ((m, v) in enden) { val b = kurs[m + 12]; if (b != null) aus[m] = (b / v - 1.0) * 100.0 }
        return aus
    }

    // Invertierte Zinskurve (Rendite 10 Jahre unter dem Schatzwechsel mit drei Monaten, Monatsende): Rezession und Kurse
    private fun zinskurve(enden: List<Pair<Int, Double>>, irx: Zeitreihe, tnx: Zeitreihe): Karte? {
        val ir = letzteJeMonat(irx)
        val tn = letzteJeMonat(tnx)
        val f12 = zukunft12(enden)
        val inv = ArrayList<Double>()
        val sonst = ArrayList<Double>()
        val monateInv = ArrayList<Int>()
        for ((m, v) in f12) {
            val a = ir[m] ?: continue
            val b = tn[m] ?: continue
            if (b - a < 0.0) { inv.add(v); monateInv.add(m) } else sonst.add(v)
        }
        if (inv.size < 24 || sonst.size < 24) return null
        val episoden = ArrayList<Int>()
        var letzter = -100
        for (m in monateInv) { if (m - letzter > 6) episoden.add(m); letzter = m }
        val mit = episoden.count { em -> NBER.any { val p = it[0] * 12 + it[1] - 1; em < p && p <= em + 24 } }
        val ab = mittel(episoden.map { f12.getValue(it) })
        val t = -tZweiU(inv, sonst, 12)
        val rezOk = episoden.size >= 5 && mit.toDouble() / episoden.size >= 0.8
        val kurseOk = t >= 1.0
        val urteil = if (rezOk && kurseOk) Urteil.STIMMT else if (rezOk || kurseOk) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "ZINSKURVE", urteil, Art.RENDITE, listOf(episoden.size.toDouble(), mit.toDouble(), mittel(inv), plusAnteil(inv), mittel(sonst), inv.size.toDouble(), ab),
            "n0,n0,s1,p0,s1,n0,s1", listOf(Balken("b0", mittel(inv)), Balken("b1", mittel(sonst))), von = 1962, bis = enden.last().first / 12,
        )
    }

    // Nicht gegen die Fed handeln: zwoelf Monate nach sinkendem (mindestens 0,5 Punkte in sechs Monaten) gegen steigendes Zinsniveau
    private fun fed(enden: List<Pair<Int, Double>>, irx: Zeitreihe): Karte? {
        val ir = letzteJeMonat(irx)
        val f12 = zukunft12(enden)
        val senk = ArrayList<Double>()
        val erh = ArrayList<Double>()
        for ((m, v) in f12) {
            val a = ir[m] ?: continue
            val b = ir[m - 6] ?: continue
            val d = a - b
            if (d <= -0.5) senk.add(v) else if (d >= 0.5) erh.add(v)
        }
        if (senk.size < 24 || erh.size < 24) return null
        return karte(
            "FED", urteilVonT(tZweiU(senk, erh, 12)), Art.RENDITE, listOf(mittel(senk), plusAnteil(senk), senk.size.toDouble(), mittel(erh), plusAnteil(erh), erh.size.toDouble()),
            "s1,p0,n0,s1,p0,n0", listOf(Balken("b0", mittel(senk)), Balken("b1", mittel(erh))), von = 1960, bis = enden.last().first / 12,
        )
    }

    // Gesamtertragsreihe nach Shiller: Kurs plus ein Zwoelftel der Jahresdividende je Monat
    private fun gesamtIndex(kurs: Map<Int, Double>, div: Map<Int, Double>): Map<Int, Double> {
        val ms = kurs.keys.sorted()
        val aus = HashMap<Int, Double>()
        if (ms.isEmpty()) return aus
        aus[ms[0]] = 1.0
        for (i in 1 until ms.size) {
            val a = ms[i - 1]
            val b = ms[i]
            if (b != a + 1) continue
            val d = div[b] ?: continue
            aus[b] = aus.getValue(a) * (kurs.getValue(b) + d / 12.0) / kurs.getValue(a)
        }
        return aus
    }

    // Rendite pro Jahr der naechsten zehn Jahre ab dem Monat m in Prozent
    private fun vor120(tr: Map<Int, Double>, m: Int): Double? {
        val a = tr[m] ?: return null
        val b = tr[m + 120] ?: return null
        return ((b / a).pow(1.0 / 10.0) - 1.0) * 100.0
    }

    // Shiller-KGV in fuenf gleich grossen Gruppen und die Rendite der folgenden zehn Jahre
    private fun shiller(cape: Map<Int, Double>, tr: Map<Int, Double>): Karte? {
        val paare = ArrayList<Pair<Double, Double>>()
        for (m in cape.keys.sorted()) { val v = vor120(tr, m); if (v != null) paare.add(cape.getValue(m) to v) }
        if (paare.size < 600) return null
        val sortiert = paare.sortedBy { it.first }
        val n = sortiert.size
        val mw = (0 until 5).map { q -> mittel(sortiert.subList(n * q / 5, n * (q + 1) / 5).map { it.second }) }
        val urteil = if (mw[4] <= mw[0] - 4.0) Urteil.STIMMT else if (mw[4] < mw[0]) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "SHILLER", urteil, Art.RENDITE, mw + listOf(n.toDouble(), sortiert[n / 5].first, sortiert[n * 4 / 5].first), "s1,s1,s1,s1,s1,n0,n0,n0",
            mw.indices.map { Balken("b$it", mw[it]) }, von = cape.keys.min() / 12, bis = cape.keys.filter { vor120(tr, it) != null }.max() / 12 + 10,
        )
    }

    // Hoher VIX als Kaufgelegenheit: erster Schluss ab 30 (neu scharf unter 25), zwoelf Monate danach gegen jeden Tag seit 1990
    private fun vixkauf(tage: LongArray, kurs: DoubleArray, vix: Zeitreihe, alle12: Double): Karte? {
        var scharf = true
        val drei = ArrayList<Double>()
        val zwoelf = ArrayList<Double>()
        for (j in vix.tage.indices) {
            val w = vix.werte[j]
            val t = vix.tage[j]
            if (w < 25.0) scharf = true
            else if (w >= 30.0 && scharf) {
                scharf = false
                val i = ersterAb(tage, t)
                if (i >= kurs.size || tage[i] != t) continue
                val v12 = vorwaerts(tage, kurs, i, 365) ?: continue
                zwoelf.add(v12)
                drei.add(vorwaerts(tage, kurs, i, 91) ?: 0.0)
            }
        }
        if (zwoelf.size < 8) return null
        val m12 = mittel(zwoelf)
        val p12 = plusAnteil(zwoelf)
        val urteil = if (m12 >= alle12 + 3.0 && p12 >= 75.0) Urteil.STIMMT else if (m12 > alle12) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "VIXKAUF", urteil, Art.RENDITE, listOf(zwoelf.size.toDouble(), mittel(drei), m12, p12, alle12, zwoelf.min(), 30.0), "n0,s1,s1,p0,s1,s0,n0",
            listOf(Balken("b0", m12), Balken("b1", alle12)), von = datum(vix.tage[0]).year, bis = datum(tage[kurs.size - 1]).year,
        )
    }

    // Faktorpraemie nach Fama und French (Monatswerte in Prozent): pro Jahr (Monatsmittel mal zwoelf) gesamt, bis 1999 und seit 2000
    private fun faktorKarte(id: String, z: Zeitreihe): Karte? {
        val ms = IntArray(z.tage.size) { monatVon(z.tage[it]) }
        val alle = z.werte.toList()
        val frueh = alle.filterIndexed { i, _ -> ms[i] / 12 < 2000 }
        val spaet = alle.filterIndexed { i, _ -> ms[i] / 12 >= 2000 }
        if (frueh.size < 120 || spaet.size < 120) return null
        val jeJahr = java.util.TreeMap<Int, MutableList<Double>>()
        for (i in ms.indices) jeJahr.getOrPut(ms[i] / 12) { ArrayList() }.add(alle[i])
        val jahre = ArrayList<Double>()
        for ((_, w) in jeJahr) if (w.size == 12) {
            var f = 1.0
            for (x in w) f *= 1.0 + x / 100.0
            jahre.add((f - 1.0) * 100.0)
        }
        val ta = tEinzel(alle, 0.0)
        val ts = tEinzel(spaet, 0.0)
        val urteil = if (ta >= 2.0 && ts >= 1.0) Urteil.STIMMT else if (ta >= 1.0 || ts >= 1.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            id, urteil, Art.RENDITE, listOf(mittel(alle) * 12.0, mittel(frueh) * 12.0, mittel(spaet) * 12.0, plusAnteil(jahre), jahre.size.toDouble(), jahre.min()), "s1,s1,s1,p0,n0,s0",
            listOf(Balken("b0", mittel(alle) * 12.0), Balken("b1", mittel(frueh) * 12.0), Balken("b2", mittel(spaet) * 12.0)), von = ms.first() / 12, bis = ms.last() / 12,
        )
    }

    // Super-Bowl-Indikator: Kalenderjahr des S&P 500 nach dem Sieger (Scherz-Korrelation)
    private fun superbowl(jahre: List<Pair<Int, Double>>): Karte? {
        val ren = jahre.toMap()
        val nfc = SUPERBOWL.filter { it.second == 1 && it.first in ren }.map { ren.getValue(it.first) }
        val afc = SUPERBOWL.filter { it.second == 0 && it.first in ren }.map { ren.getValue(it.first) }
        if (nfc.size < 10 || afc.size < 10) return null
        val dabei = SUPERBOWL.filter { it.first in ren }
        val treffer = dabei.count { (ren.getValue(it.first) > 0.0) == (it.second == 1) }
        val n = nfc.size + afc.size
        val plusJahre = dabei.count { ren.getValue(it.first) > 0.0 }
        return karte(
            "SUPERBOWL", urteilVonT(tZwei(nfc, afc)), Art.RENDITE,
            listOf(mittel(nfc), plusAnteil(nfc), nfc.size.toDouble(), mittel(afc), plusAnteil(afc), afc.size.toDouble(), 100.0 * treffer / n, 100.0 * plusJahre / n), "s1,p0,n0,s1,p0,n0,p0,p0",
            listOf(Balken("b0", mittel(nfc)), Balken("b1", mittel(afc))), von = SUPERBOWL.first().first, bis = dabei.maxOf { it.first },
        )
    }

    // 72er-Regel: Verdopplungszeit exakt gegen 72 geteilt durch den Zins
    private fun f72(): Karte {
        fun exakt(r: Double) = ln(2.0) / ln(1.0 + r / 100.0)
        val fehler = (0 until 19).maxOf { i -> val r = 3.0 + 0.5 * i; abs((72.0 / r) / exakt(r) - 1.0) * 100.0 }
        return karte(
            "F72", if (fehler <= 3.0) Urteil.STIMMT else Urteil.HAENGT_AB, Art.ANTEIL, listOf(exakt(3.0), exakt(6.0), exakt(9.0), exakt(12.0), fehler), "n1,n1,n1,n1,p1",
            listOf(Balken("b0", exakt(3.0), "n1", "neutral"), Balken("b1", exakt(6.0), "n1", "neutral"), Balken("b2", exakt(9.0), "n1", "neutral"), Balken("b3", exakt(12.0), "n1", "neutral")),
        )
    }

    // Gewinn in Prozent, der nach einem Verlust von `a` Prozent noetig ist
    internal fun noetigerGewinn(a: Double): Double = a / (100.0 - a) * 100.0

    // Nie mehr als 5 Prozent in eine Aktie: Totalverlust und der Gewinn der uebrigen Positionen, der ihn ausgleicht
    private fun f5prozent(): Karte = karte(
        "F5PROZENT", Urteil.STIMMT, Art.ANTEIL, listOf(noetigerGewinn(5.0), noetigerGewinn(10.0), noetigerGewinn(25.0), noetigerGewinn(50.0)), "p1,p1,p1,p0",
        listOf(Balken("b0", noetigerGewinn(5.0), "p1", "neutral"), Balken("b1", noetigerGewinn(10.0), "p1", "neutral"), Balken("b2", noetigerGewinn(25.0), "p1", "down")),
    )

    // Notgroschen: wie oft lag der Index nach drei und nach zwoelf Monaten im Minus
    private fun notgroschen(enden: List<Pair<Int, Double>>): Karte? {
        val m = enden.map { it.first }
        val v = enden.map { it.second }
        fun fenster(h: Int) = (0 until v.size - h).filter { m[it + h] - m[it] == h }.map { (v[it + h] / v[it] - 1.0) * 100.0 }
        val w12 = fenster(12)
        val w3 = fenster(3)
        if (w12.size < 240) return null
        val n12 = anteil(w12) { it < 0.0 }
        val urteil = if (n12 >= 15.0) Urteil.STIMMT else if (n12 >= 8.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        val p20 = anteil(w12) { it <= -20.0 }
        val p3 = anteil(w3) { it < 0.0 }
        return karte(
            "NOTGROSCHEN", urteil, Art.ANTEIL, listOf(n12, p20, w12.min(), p3, w3.min()), "p0,p0,s0,p0,s0",
            listOf(Balken("b0", p3, "p0", "down"), Balken("b1", n12, "p0", "down"), Balken("b2", p20, "p0", "down")), von = m.first() / 12, bis = m.last() / 12,
        )
    }

    // Kosten von einem Prozent ueber 30 Jahre bei der Rendite des Index
    private fun kosten30(tage: LongArray, kurs: DoubleArray): Karte {
        val n = kurs.size
        val rend = proJahr(kurs[n - 1], kurs[0], (tage[n - 1] - tage[0]) / 365.25)
        fun ende(c: Double) = 1000.0 * (1.0 + (rend - c) / 100.0).pow(30.0)
        return karte(
            "KOSTEN30", Urteil.STIMMT, Art.ANTEIL, listOf(rend, ende(0.0), ende(0.2), ende(1.0), ende(2.0), (1.0 - ende(1.0) / ende(0.0)) * 100.0), "p1,n0,n0,n0,n0,p0",
            listOf(Balken("b0", ende(0.0), "n0", "neutral"), Balken("b1", ende(0.2), "n0", "neutral"), Balken("b2", ende(1.0), "n0", "down"), Balken("b3", ende(2.0), "n0", "down")),
            von = datum(tage[0]).year, bis = datum(tage[n - 1]).year,
        )
    }

    // Sparplan gegen Einmalanlage: zwoelf Monatsraten gegen alles sofort, jeweils bewertet 36 Monate nach dem Start
    private fun sparplan(enden: List<Pair<Int, Double>>): Karte? {
        val m = enden.map { it.first }
        val v = enden.map { it.second }
        val ein = ArrayList<Double>()
        val spar = ArrayList<Double>()
        for (s in 0 until v.size - 36) {
            if (m[s + 36] - m[s] != 36) continue
            val ende = v[s + 36]
            ein.add((ende / v[s] - 1.0) * 100.0)
            spar.add(((0 until 12).sumOf { ende / v[s + it] } / 12.0 - 1.0) * 100.0)
        }
        if (ein.size < 240) return null
        val vorn = (ein.indices.count { ein[it] > spar[it] }) * 100.0 / ein.size
        val urteil = if (vorn >= 60.0) Urteil.STIMMT_NICHT else if (vorn <= 40.0) Urteil.STIMMT else Urteil.HAENGT_AB
        return karte(
            "SPARPLAN", urteil, Art.RENDITE, listOf(vorn, mittel(ein), mittel(spar), ein.min(), spar.min(), ein.size.toDouble()), "p0,s1,s1,s0,s0,n0",
            listOf(Balken("b0", mittel(ein)), Balken("b1", mittel(spar))), von = m.first() / 12, bis = m.last() / 12,
        )
    }

    // Wahrscheinlichkeit, dass in n Versuchen mit der Verlustwahrscheinlichkeit q mindestens eine Serie von k Verlusten vorkommt
    internal fun serieWahrscheinlichkeit(n: Int, q: Double, k: Int): Double {
        var z = DoubleArray(k)
        z[0] = 1.0
        var ende = 0.0
        repeat(n) {
            val neu = DoubleArray(k)
            for (s in 0 until k) {
                val p = z[s]
                if (p == 0.0) continue
                neu[0] += p * (1.0 - q)
                if (s + 1 >= k) ende += p * q else neu[s + 1] += p * q
            }
            z = neu
        }
        return ende
    }

    // 1-Prozent-Regel: Restdepot nach zehn Verlusten in Folge, typische laengste Verlustserie bei 100 Trades und Trefferquote 50 %
    private fun risiko1(): Karte {
        fun rest(a: Double) = (1.0 - a / 100.0).pow(10.0) * 100.0
        val typ = (1 until 40).filter { serieWahrscheinlichkeit(100, 0.5, it) >= 0.5 }.max()
        return karte(
            "RISIKO1", Urteil.STIMMT, Art.ANTEIL, listOf(rest(1.0), rest(2.0), rest(5.0), typ.toDouble(), serieWahrscheinlichkeit(100, 0.5, 10) * 100.0), "p1,p1,p1,n0,p0",
            listOf(Balken("b0", rest(1.0), "p1", "up"), Balken("b1", rest(2.0), "p1", "neutral"), Balken("b2", rest(5.0), "p1", "down")),
        )
    }

    // Ein Verlust von 50 % braucht 100 % Gewinn; der groesste Rueckgang des Index und die Zeit bis zum alten Hoch
    private fun verlust50(tage: LongArray, kurs: DoubleArray): Karte? {
        val n = kurs.size
        var sp = kurs[0]
        var spi = 0
        var best = 0.0
        var bp = 0
        var bt = 0
        for (i in 0 until n) {
            if (kurs[i] > sp) { sp = kurs[i]; spi = i }
            val d = kurs[i] / sp - 1.0
            if (d < best) { best = d; bp = spi; bt = i }
        }
        val j = (bt + 1 until n).firstOrNull { kurs[it] >= kurs[bp] } ?: return null
        return karte(
            "VERLUST50", Urteil.STIMMT, Art.ANTEIL,
            listOf(noetigerGewinn(10.0), noetigerGewinn(25.0), noetigerGewinn(50.0), noetigerGewinn(75.0), best * 100.0, (tage[j] - tage[bp]) / 365.25, datum(tage[bp]).year.toDouble()),
            "p0,p0,p0,p0,s0,n0,y",
            listOf(
                Balken("b0", noetigerGewinn(10.0), "p0", "neutral"), Balken("b1", noetigerGewinn(25.0), "p0", "neutral"),
                Balken("b2", noetigerGewinn(50.0), "p0", "down"), Balken("b3", noetigerGewinn(75.0), "p0", "down"),
            ),
            von = datum(tage[0]).year, bis = datum(tage[n - 1]).year,
        )
    }

    // Rule of 20: KGV plus Inflation bis 20 gegen darueber, Rendite der folgenden zehn Jahre
    private fun rule20(tr: Map<Int, Double>, kurs: Map<Int, Double>, gewinn: Map<Int, Double>, cpi: Map<Int, Double>): Karte? {
        val unten = ArrayList<Double>()
        val oben = ArrayList<Double>()
        var letzter = 0
        for (m in kurs.keys.sorted()) {
            val v = vor120(tr, m) ?: continue
            val g = gewinn[m] ?: continue
            val c = cpi[m] ?: continue
            val c0 = cpi[m - 12] ?: continue
            if (g <= 0.0) continue
            val x = kurs.getValue(m) / g + (c / c0 - 1.0) * 100.0
            (if (x <= 20.0) unten else oben).add(v)
            letzter = m
        }
        if (unten.size < 120 || oben.size < 120) return null
        return karte(
            "RULE20", urteilVonT(tZweiU(unten, oben, 120)), Art.RENDITE, listOf(mittel(unten), mittel(oben), 100.0 * unten.size / (unten.size + oben.size), unten.size.toDouble(), oben.size.toDouble()),
            "s1,s1,p0,n0,n0", listOf(Balken("b0", mittel(unten)), Balken("b1", mittel(oben))), von = 1914, bis = letzter / 12 + 10,
        )
    }

    // Dividendenrendite ueber dem Zins zehnjaehriger Staatsanleihen: Rendite der folgenden zehn Jahre
    private fun divzins(tr: Map<Int, Double>, kurs: Map<Int, Double>, div: Map<Int, Double>, zins: Map<Int, Double>): Karte? {
        val mit = ArrayList<Double>()
        val ohne = ArrayList<Double>()
        var letzte = 0
        var gesamt = 0
        for (m in kurs.keys.sorted()) {
            val v = vor120(tr, m) ?: continue
            val d = div[m] ?: continue
            val z = zins[m] ?: continue
            gesamt++
            if (d / kurs.getValue(m) * 100.0 > z) { mit.add(v); letzte = m / 12 } else ohne.add(v)
        }
        if (mit.size < 120 || ohne.size < 120) return null
        var urteil = urteilVonT(tZweiU(mit, ohne, 120))
        val bis = kurs.keys.filter { vor120(tr, it) != null }.max() / 12 + 10
        if (urteil == Urteil.STIMMT && letzte < bis - 30) urteil = Urteil.HAENGT_AB
        return karte(
            "DIVZINS", urteil, Art.RENDITE, listOf(100.0 * mit.size / gesamt, letzte.toDouble(), mittel(mit), mittel(ohne), mit.size.toDouble(), ohne.size.toDouble()), "p0,y,s1,s1,n0,n0",
            listOf(Balken("b0", mittel(mit)), Balken("b1", mittel(ohne))), von = kurs.keys.min() / 12, bis = bis,
        )
    }

    // Buffett-Indikator: Marktwert (Wilshire 5000) durch BIP in drei Stufen, Rendite der folgenden fuenf Jahre
    private fun buffett(w5: Zeitreihe, bip: Zeitreihe): Karte? {
        val wm = letzteJeMonat(w5)
        val quartale = bip.tage.indices.map { monatVon(bip.tage[it]) to bip.werte[it] }.sortedWith(compareBy({ it.first }, { it.second }))
        val ms = wm.keys.sorted()
        val stufen = listOf(ArrayList<Double>(), ArrayList<Double>(), ArrayList<Double>())
        for (m in ms) {
            val spaeter = wm[m + 60] ?: continue
            var g: Double? = null
            for ((qm, v) in quartale) { if (qm <= m) g = v else break }
            if (g == null) continue
            val ratio = wm.getValue(m) * 1000.0 / g * 100.0
            val fwd = ((spaeter / wm.getValue(m)).pow(1.0 / 5.0) - 1.0) * 100.0
            stufen[if (ratio < 100.0) 0 else if (ratio <= 150.0) 1 else 2].add(fwd)
        }
        if (stufen.any { it.size < 12 }) return null
        val mw = stufen.map { mittel(it) }
        val t = tZweiU(stufen[0], stufen[2], 60)
        val urteil = if (mw[2] <= mw[0] - 3.0 && t >= 2.0) Urteil.STIMMT else if (mw[2] < mw[0]) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "BUFFETT", urteil, Art.RENDITE, mw + stufen.map { it.size.toDouble() }, "s1,s1,s1,n0,n0,n0",
            listOf(Balken("b0", mw[0]), Balken("b1", mw[1]), Balken("b2", mw[2])), von = ms.first() / 12, bis = ms.last() / 12,
        )
    }

    // Alle Karten aus der Tagesreihe (tage: Tage seit 1970, aufsteigend) in der Reihenfolge der Gruppen ohne die Diversifikation
    fun rechnen(tage: LongArray, kurs: DoubleArray, extra: Extra = Extra()): List<Karte> {
        require(tage.size == kurs.size) { "Tage und Kurse verschieden lang" }
        if (kurs.size < 1000) return emptyList()
        val enden = Kursmuster.monatsEnden(tage, kurs)
        val monate = Kursmuster.monatsRenditen(enden)
        val jahre = Kursmuster.jahresRenditen(enden)
        val alle = alleZwoelf(tage, kurs)
        val bis = datum(tage[kurs.size - 1]).year
        val halb = Halbjahr.rechnen("sp500", tage, kurs)
        val trendLauf = trend(tage, kurs)
        val stoppLauf = stopp(tage, kurs)
        val stopp8 = stopp(tage, kurs, 0.08)
        val gewinnLauf = gewinne(tage, kurs)
        val karten = ArrayList<Karte>()
        karten += listOfNotNull(
            zeitHeilt(enden),
            zeit(tage, kurs),
            dip(tage, kurs, alle),
            messer(tage, kurs),
            kanonen(tage, kurs, alle),
            rekord(tage, kurs, alle),
            trendLauf?.let { regelKarte("TREND", it, bis) },
            stoppLauf?.let { regelKarte("STOP", it, bis) },
            hinHer(tage, kurs),
            halb?.let { sellMay(it) },
            monatKarte("SEPTEMBER", 8, -1, monate),
            monatKarte("JANUAR", 0, 1, monate),
            barometer(enden),
            santa(tage, kurs),
            montag(tage, kurs),
            praesident(jahre),
            hausse(tage, kurs),
            naehrt(jahre),
            krise(tage, kurs),
            golden(tage, kurs, alle),
            gewinnLauf?.let { regelKarte("GEWINNE", it, bis, "n1") },
            monatKarte("OKTOBER", 9, -1, monate),
            ersteTage(tage, kurs, "ERSTERTAG", 1),
            ersteTage(tage, kurs, "FUENFTAGE", 5),
            monatswechsel(tage, kurs),
            freitag13(tage, kurs),
            feiertag(tage, kurs),
            hexen(tage, kurs),
            midterm(jahre, enden, alle),
            meanrev(jahre),
            trendende(tage, kurs, alle),
            superbowl(jahre),
            f72(),
            f5prozent(),
            notgroschen(enden),
            kosten30(tage, kurs),
            sparplan(enden),
            stopp8?.let { regelKarte("STOP8", it, bis) },
            risiko1(),
            verlust50(tage, kurs),
            rezvorweg(tage, kurs),
        )
        karten += OFFEN_IDS.map { offen(it) }
        if (extra.irx != null && extra.tnx != null) zinskurve(enden, extra.irx, extra.tnx)?.let { karten += it }
        if (extra.irx != null) fed(enden, extra.irx)?.let { karten += it }
        extra.vix?.let { v ->
            val i90 = ersterAb(tage, LocalDate.of(1990, 1, 2).toEpochDay())
            val w = (i90 until kurs.size).mapNotNull { vorwaerts(tage, kurs, it, 365) }
            vixkauf(tage, kurs, v, mittel(w))?.let { karten += it }
        }
        extra.cape?.let { c ->
            val km = letzteJeMonat(c)
            pessimismus(tage, kurs, km)?.let { karten += it }
            val sk = extra.shillerKurs
            val sd = extra.shillerDividende
            if (sk != null && sd != null) {
                val skm = letzteJeMonat(sk)
                val sdm = letzteJeMonat(sd)
                val tr = gesamtIndex(skm, sdm)
                shiller(km, tr)?.let { karten += it }
                if (extra.shillerGewinn != null && extra.cpi != null) {
                    rule20(tr, skm, letzteJeMonat(extra.shillerGewinn), letzteJeMonat(extra.cpi))?.let { karten += it }
                }
                if (extra.shillerZins != null) divzins(tr, skm, sdm, letzteJeMonat(extra.shillerZins))?.let { karten += it }
            }
        }
        if (extra.w5000 != null && extra.bip != null) buffett(extra.w5000, extra.bip)?.let { karten += it }
        extra.smb?.let { faktorKarte("KLEIN", it)?.let { k -> karten += k } }
        extra.hml?.let { faktorKarte("WERT", it)?.let { k -> karten += k } }
        extra.mom?.let { faktorKarte("MOMENTUM", it)?.let { k -> karten += k } }
        return IDS.mapNotNull { id -> karten.firstOrNull { it.id == id } }
    }

    // Sell in May: Halbjahre des S&P 500 aus der Halbjahresregel (engine/Halbjahr.kt)
    private fun sellMay(h: Halbjahr.Index): Karte {
        val urteil = if (h.regelJahr >= h.haltenJahr) Urteil.STIMMT else if (h.winter.mittel > h.sommer.mittel) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "SELLMAY", urteil, Art.RENDITE,
            listOf(h.winter.mittel, h.sommer.mittel, h.winterVorn.toDouble(), h.jahre.toDouble(), h.regelJahr, h.haltenJahr), "s1,s1,n0,n0,s1,s1",
            listOf(Balken("b0", h.winter.mittel), Balken("b1", h.sommer.mittel)), von = h.vonJahr, bis = h.bisJahr,
        )
    }

    // Diversifikation aus den realen Jahresreihen der Boersengeschichte: nur Aktien gegen 60 % Aktien und 40 % Anleihen
    // auf dem gemeinsamen Zeitraum; null, wenn eine der Reihen fehlt
    fun diversifikation(anlagen: Map<LangeReihen.Anlage, LangeReihen.Jahre>): Karte? {
        fun mix(name: String): LangeReihen.Ergebnis? {
            val v = LangeReihen.VORGABEN.firstOrNull { it.name == name } ?: return null
            return LangeReihen.mischung(anlagen, v.anteile(LangeReihen.Anlage.AKTIEN_USA).filter { it.value > 0.0 })
        }
        val a0 = mix("A100") ?: return null
        val b0 = mix("A60") ?: return null
        val zu = LangeVergleich.zuschneiden(listOf(a0, b0)) ?: return null
        val a = zu[0]
        val b = zu[1]
        val da = a.rueckgang?.tiefe ?: return null
        val db = b.rueckgang?.tiefe ?: return null
        val urteil = urteilDiversifikation(a.rendite, da, b.rendite, db)
        return karte(
            "DIVERS", urteil, Art.RENDITE, listOf(a.rendite, da, b.rendite, db, a.von.toDouble(), a.bis.toDouble()), "s1,s0,s1,s0,y,y",
            listOf(Balken("b0", da, "s0"), Balken("b1", db, "s0")), von = a.von, bis = a.bis,
        )
    }

    // Stimmt, wenn die Mischung den groessten Rueckgang um mindestens ein Fuenftel senkt und hoechstens zwei Punkte Rendite
    // pro Jahr kostet; stimmt nicht, wenn der Rueckgang nicht kleiner wird
    fun urteilDiversifikation(renditeAktien: Double, rueckgangAktien: Double, renditeMix: Double, rueckgangMix: Double): Urteil = when {
        abs(rueckgangMix) <= 0.8 * abs(rueckgangAktien) && renditeMix >= renditeAktien - 2.0 -> Urteil.STIMMT
        abs(rueckgangMix) >= abs(rueckgangAktien) -> Urteil.STIMMT_NICHT
        else -> Urteil.HAENGT_AB
    }

    // Reale Jahresrenditen von Aktien und Anleihen der USA auf dem laengsten lueckenlosen Block gemeinsamer Jahre
    internal class Gemeinsam(val von: Int, val aktien: DoubleArray, val anleihen: DoubleArray) {
        val bis: Int get() = von + aktien.size - 1
    }

    internal fun gemeinsam(anlagen: Map<LangeReihen.Anlage, LangeReihen.Jahre>): Gemeinsam? {
        val a = anlagen[LangeReihen.Anlage.AKTIEN_USA] ?: return null
        val b = anlagen[LangeReihen.Anlage.ANLEIHEN] ?: return null
        val von = max(a.von, b.von)
        val bis = min(a.von + a.renditen.size - 1, b.von + b.renditen.size - 1)
        val x = ArrayList<Double>()
        val y = ArrayList<Double>()
        var start = -1
        for (j in von..bis) {
            val ra = a.wert(j)
            val rb = b.wert(j)
            if (ra == null || rb == null) {
                if (start >= 0) break else continue
            }
            if (start < 0) start = j
            x.add(ra)
            y.add(rb)
        }
        if (x.size < 40) return null
        return Gemeinsam(start, x.toDoubleArray(), y.toDoubleArray())
    }

    // 60/40: Verlustjahre und schlechtestes Jahr gegen nur Aktien, dazu Jahre, in denen Aktien und Anleihen zugleich fielen
    private fun f6040(g: Gemeinsam): Karte {
        val n = g.aktien.size
        val mix = DoubleArray(n) { 0.6 * g.aktien[it] + 0.4 * g.anleihen[it] }
        val verlA = anteil(g.aktien.toList()) { it < 0.0 }
        val verlM = anteil(mix.toList()) { it < 0.0 }
        val schlA = g.aktien.min() * 100.0
        val schlM = mix.min() * 100.0
        val beide = (0 until n).count { g.aktien[it] < 0.0 && g.anleihen[it] < 0.0 }
        val urteil = if (verlM <= 0.75 * verlA && schlM >= schlA + 10.0) Urteil.STIMMT else if (verlM < verlA) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "F6040", urteil, Art.ANTEIL, listOf(verlA, verlM, schlA, schlM, beide.toDouble(), n.toDouble(), g.von.toDouble(), g.bis.toDouble()), "p0,p0,s0,s0,n0,n0,y,y",
            listOf(Balken("b0", verlA, "p0", "down"), Balken("b1", verlM, "p0", "neutral")), von = g.von, bis = g.bis,
        )
    }

    // Rebalancing: 60/40 jaehrlich, alle fuenf Jahre und nie zurueckgestellt (real)
    private fun frebal(g: Gemeinsam): Karte {
        val n = g.aktien.size
        fun lauf(jede: Int): Pair<DoubleArray, Double> {
            var a = 0.6
            var b = 0.4
            val v = DoubleArray(n + 1)
            v[0] = 1.0
            var summe = 0.0
            for (i in 0 until n) {
                summe += a / (a + b)
                a *= 1.0 + g.aktien[i]
                b *= 1.0 + g.anleihen[i]
                v[i + 1] = a + b
                if (jede > 0 && (i + 1) % jede == 0) { val s = a + b; a = 0.6 * s; b = 0.4 * s }
            }
            return v to summe / n
        }
        val jaehrlich = lauf(1)
        val fuenf = lauf(5)
        val nie = lauf(0)
        fun rend(v: DoubleArray) = proJahr(v[n], v[0], n.toDouble())
        val rj = rend(jaehrlich.first)
        val rn = rend(nie.first)
        val dj = groessterRueckgang(jaehrlich.first)
        val dn = groessterRueckgang(nie.first)
        val urteil = if (dj > dn && rj >= rn - 0.3) Urteil.STIMMT else if (dj > dn) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "FREBAL", urteil, Art.RENDITE, listOf(rj, rend(fuenf.first), rn, dj, dn, nie.second * 100.0, g.von.toDouble(), g.bis.toDouble()), "s1,s1,s1,s0,s0,p0,y,y",
            listOf(Balken("b0", rj), Balken("b1", rend(fuenf.first)), Balken("b2", rn)), von = g.von, bis = g.bis,
        )
    }

    private fun zehntel(x: List<Double>): Double = x.sorted()[(x.size - 1) / 10]

    // 100 minus Alter: Sparen von 25 bis 65 mit jaehrlich einer Einheit, Aktienanteil 100 minus Alter, gegen nur Aktien und 60/40 (real)
    private fun falter(g: Gemeinsam): Karte? {
        val laenge = 40
        val n = g.aktien.size
        if (n < laenge + 20) return null
        val glide = ArrayList<Double>()
        val akt = ArrayList<Double>()
        val mix = ArrayList<Double>()
        for (s in 0..n - laenge) {
            var wg = 0.0
            var wa = 0.0
            var wm = 0.0
            for (k in 0 until laenge) {
                val teil = (100 - (25 + k)) / 100.0
                val ra = g.aktien[s + k]
                val rb = g.anleihen[s + k]
                wg = (wg + 1.0) * (1.0 + teil * ra + (1.0 - teil) * rb)
                wa = (wa + 1.0) * (1.0 + ra)
                wm = (wm + 1.0) * (1.0 + 0.6 * ra + 0.4 * rb)
            }
            glide.add(wg / laenge)
            akt.add(wa / laenge)
            mix.add(wm / laenge)
        }
        val mg = median(glide)
        val ma = median(akt)
        val mm = median(mix)
        val pg = zehntel(glide)
        val pa = zehntel(akt)
        val pm = zehntel(mix)
        val vorn = glide.indices.count { glide[it] > akt[it] } * 100.0 / glide.size
        val urteil = if (pg > pa && mg >= 0.75 * ma) Urteil.STIMMT else if (pg > pa) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        return karte(
            "FALTER", urteil, Art.ANTEIL, listOf(mg, ma, mm, pg, pa, pm, vorn, glide.size.toDouble(), g.von.toDouble(), g.bis.toDouble()), "n1,n1,n1,n1,n1,n1,p0,n0,y,y",
            listOf(
                Balken("b0", mg, "n1", "neutral"), Balken("b1", ma, "n1", "neutral"), Balken("b2", mm, "n1", "neutral"),
                Balken("b3", pg, "n1", "down"), Balken("b4", pa, "n1", "down"), Balken("b5", pm, "n1", "down"),
            ),
            von = g.von, bis = g.bis,
        )
    }

    // 4-Prozent-Regel: Anteil der historischen 30-Jahres-Verlaeufe (USA, 60/40, real, ohne Kosten), in denen die Entnahme reicht,
    // gerechnet mit dem Entnahmeplan der App
    private fun f4prozent(jst: HistorieJst.Datei): Karte? {
        val r = Entnahmeplan.reihe(jst, "USA") ?: return null
        fun plan(rate: Double) = Entnahmeplan.Plan(100.0, rate, 30, 0.6, 0.0)
        fun reicht(rate: Double): Double? = Entnahmeplan.historisch(r, plan(rate))?.let { 100.0 * it.reicht / it.faelle }
        val a3 = reicht(3.0) ?: return null
        val a4 = reicht(4.0) ?: return null
        val a5 = reicht(5.0) ?: return null
        val a6 = reicht(6.0) ?: return null
        val e4 = Entnahmeplan.historisch(r, plan(4.0)) ?: return null
        val sicher = Entnahmeplan.hoechsteEntnahme(r, plan(4.0), 1.0) ?: return null
        val urteil = if (a4 >= 95.0) Urteil.STIMMT else if (a4 >= 80.0) Urteil.HAENGT_AB else Urteil.STIMMT_NICHT
        fun ton(v: Double) = if (v >= 95.0) "up" else if (v >= 80.0) "neutral" else "down"
        return karte(
            "F4PROZENT", urteil, Art.ANTEIL, listOf(a3, a4, a5, a6, sicher, e4.faelle.toDouble(), e4.p50[30]), "p0,p0,p0,p0,p1,n0,p0",
            listOf(Balken("b0", a3, "p0", ton(a3)), Balken("b1", a4, "p0", ton(a4)), Balken("b2", a5, "p0", ton(a5)), Balken("b3", a6, "p0", ton(a6))),
            von = e4.ersterStart, bis = e4.letzterStart + 29,
        )
    }

    // Karten, die die App aus den Jahresreihen der Boersengeschichte selbst rechnet (LAUFZEIT_IDS), in beliebiger Reihenfolge
    fun laufzeit(anlagen: Map<LangeReihen.Anlage, LangeReihen.Jahre>, jst: HistorieJst.Datei?): List<Karte> {
        val g = gemeinsam(anlagen)
        return listOfNotNull(diversifikation(anlagen), g?.let { falter(it) }, jst?.let { f4prozent(it) }, g?.let { f6040(it) }, g?.let { frebal(it) })
    }

    // Stand der Datei: letzter voller Monat der Reihe
    fun stand(tage: LongArray, kurs: DoubleArray): String {
        val letzter = Kursmuster.monatsEnden(tage, kurs).lastOrNull()?.first ?: return ""
        return "%04d-%02d".format(letzter / 12, letzter % 12 + 1)
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // Die Datei gilt nur, wenn jede Karte bekannt ist und Kennzahlen und Formate zusammenpassen
    fun lesen(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d ->
            d.karten.isNotEmpty() && d.karten.all { k ->
                k.id in IDS && (if (k.f.isEmpty()) 0 else k.f.split(",").size) == k.z.size &&
                    (k.art == Art.KEINE || k.art == Art.PUNKTE && k.reihe.isNotEmpty() || k.art != Art.PUNKTE && k.balken.isNotEmpty())
            }
        }

    fun schreiben(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    val datei: Datei? by lazy { runCatching { lesen(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }
}
