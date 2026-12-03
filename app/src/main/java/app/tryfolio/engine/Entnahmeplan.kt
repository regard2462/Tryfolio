package app.tryfolio.engine

import app.tryfolio.engine.HistorieJst.Art
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

// Entnahmeplan [0.78]: Ansparen bis zum Zielvermoegen und Entnahme ueber echte Renditefolgen. Alles real, also in heutiger
// Kaufkraft. Eine Reihe traegt je Periode die reale Rendite von Aktien und sicherer Anlage (Staatsanleihen) und die
// Inflation; heute ist eine Periode ein Jahr (HistorieJst), mit perJahr = 12 laufen Monatsreihen durch dieselbe Rechnung
// (dann beginnt in jedem Monat ein Verlauf). Entnommen wird zu Jahresbeginn, danach waechst der Rest mit der Mischung aus
// beiden Anlagen (jaehrlich auf den Aktienanteil zurueckgestellt) abzueglich Kosten.
object Entnahmeplan {

    const val WELT = HistorieRechner.WELT
    const val MAX_JAHRE = 60

    // Blockziehung: so viele Verlaeufe aus Bloecken von BLOCK_JAHRE Jahren, fester Startwert des Zufalls
    const val ZIEHUNGEN = 2_000
    const val MAX_ZIEHUNGEN = 5_000
    const val BLOCK_JAHRE = 5
    const val SAAT = 1871

    // Leitplanken nach Guyton und Klinger (2006): Die Entnahme sinkt um SCHRITT, wenn die Entnahmequote mehr als BAND ueber
    // der anfaenglichen liegt (nicht in den letzten OHNE_KUERZUNG Jahren), und steigt um SCHRITT, wenn sie mehr als BAND darunter liegt.
    const val BAND = 0.20
    const val SCHRITT = 0.10
    const val OHNE_KUERZUNG = 15

    // Zielvermoegen: die feste Entnahme haelt in diesem Anteil der Verlaeufe
    const val ZIEL_ANTEIL = 0.95
    val ZIELQUOTEN = listOf(0.70, 0.80, 0.90, 0.95, 0.99)
    val BOOTSTRAP_BLOECKE = listOf(1, 5, 10)
    const val BASISERTRAG_FAKTOR = 0.70
    const val FLEXIBEL_UNTEN = 0.75
    const val FLEXIBEL_OBEN = 1.0

    // Startwert des Aktienanteils: Depot folgt nur, wenn mindestens ein Fuenftel in Wertpapieren liegt, sonst 60 Prozent.
    // Ein Depot, das fast nur aus Guthaben besteht, zeigt sonst einen Anleihenplan als Voreinstellung.
    const val MIN_DEPOTANTEIL = 0.2
    const val START_AKTIENANTEIL = 60f

    // Fenster fuer das Ansparen in Jahren: das laengste, fuer das die Reihe genug Startpunkte hat
    val HORIZONTE = listOf(60, 50, 40, 30)

    // zeit: laufende Nummer der Periode (Jahr * perJahr + Platz im Jahr), aufsteigend; Luecken sind erlaubt.
    class Reihe(
        val kennung: String, val zeit: IntArray, val aktien: DoubleArray, val sicher: DoubleArray, val inflation: DoubleArray,
        val perJahr: Int = 1, val laender: Int = 1,
    ) {
        init { require(zeit.size == aktien.size && zeit.size == sicher.size && zeit.size == inflation.size && perJahr >= 1 && 12 % perJahr == 0) }
        fun jahr(i: Int): Int = zeit[i] / perJahr
        val erstes: Int get() = jahr(0)
        val letztes: Int get() = jahr(zeit.size - 1)
    }

    // Reihe eines Landes (A3 der Quelle) oder der Welt aus den Jahresrenditen: nur Jahre, in denen Aktien, Anleihen und
    // Inflation einen Wert haben. null unter HistorieRechner.MIN_JAHRE solchen Jahren.
    fun reihe(d: HistorieJst.Datei, kennung: String): Reihe? {
        fun basis(art: Art) = if (kennung == WELT) HistorieRechner.welt(d, art) else HistorieRechner.land(d, kennung, art)
        val a = basis(Art.AKTIEN) ?: return null
        val s = basis(Art.ANLEIHEN) ?: return null
        val i = basis(Art.INFLATION) ?: return null
        val sicher = s.jahre.indices.associate { s.jahre[it] to s.renditen[it] }
        val infl = i.jahre.indices.associate { i.jahre[it] to i.renditen[it] }
        val jahre = ArrayList<Int>()
        val ra = ArrayList<Double>(); val rs = ArrayList<Double>(); val ri = ArrayList<Double>()
        for (k in a.jahre.indices) {
            val j = a.jahre[k]
            val x = sicher[j] ?: continue
            val y = infl[j] ?: continue
            jahre += j; ra += a.renditen[k]; rs += x; ri += y
        }
        if (jahre.size < HistorieRechner.MIN_JAHRE) return null
        return Reihe(kennung, jahre.toIntArray(), ra.toDoubleArray(), rs.toDoubleArray(), ri.toDoubleArray(), 1, minOf(a.laender, s.laender, i.laender))
    }

    // Kennungen mit Reihe: USA zuerst, dann die Welt, dann die uebrigen Laender nach Kennung
    fun kennungen(d: HistorieJst.Datei): List<String> {
        val alle = (listOf("USA", WELT) + d.laender.keys.sorted()).distinct()
        return alle.filter { reihe(d, it) != null }
    }

    // Renditen und Inflation je Jahr eines Verlaufs
    class Folge(val aktien: DoubleArray, val sicher: DoubleArray, val inflation: DoubleArray) {
        val jahre: Int get() = aktien.size
        fun umgekehrt() = Folge(aktien.reversedArray(), sicher.reversedArray(), inflation.reversedArray())
    }

    // Plaetze, ab denen `jahre` Jahre ohne Luecke folgen
    fun starts(r: Reihe, jahre: Int): IntArray {
        val n = jahre * r.perJahr
        if (jahre < 1 || n > r.zeit.size) return IntArray(0)
        val aus = ArrayList<Int>()
        for (i in 0..r.zeit.size - n) if (r.zeit[i + n - 1] - r.zeit[i] == n - 1) aus += i
        return aus.toIntArray()
    }

    // Die Jahre ab Platz start, je Jahr aus perJahr Perioden verkettet
    fun folge(r: Reihe, start: Int, jahre: Int): Folge {
        fun jahr(q: DoubleArray, k: Int): Double {
            var w = 1.0
            for (i in 0 until r.perJahr) w *= 1.0 + q[start + k * r.perJahr + i]
            return w - 1.0
        }
        return Folge(DoubleArray(jahre) { jahr(r.aktien, it) }, DoubleArray(jahre) { jahr(r.sicher, it) }, DoubleArray(jahre) { jahr(r.inflation, it) })
    }

    // Wachstum der Mischung in einem Jahr nach Kosten
    private fun wachstum(aktie: Double, sicher: Double, anteil: Double, kosten: Double): Double =
        max(0.0, (anteil * (1.0 + aktie) + (1.0 - anteil) * (1.0 + sicher)) * (1.0 - kosten))

    // Reale Rendite der Mischung je Jahr ueber die ganze Reihe (geometrisches Mittel, Anteil), nach Kosten und Abschlag
    fun mittlereRendite(r: Reihe, aktienanteil: Double, kosten: Double, renditeAbschlag: Double = 0.0): Double {
        if (r.zeit.isEmpty()) return 0.0
        var summe = 0.0
        val abschlagPeriode = renditeAbschlag / r.perJahr
        for (i in r.zeit.indices) {
            val w = anteilig(r.aktien[i] - abschlagPeriode, r.sicher[i], aktienanteil)
            if (w <= 0.0) return -1.0
            summe += ln(w)
        }
        return kotlin.math.exp(summe / r.zeit.size * r.perJahr) * (1.0 - kosten) - 1.0
    }

    private fun anteilig(aktie: Double, sicher: Double, anteil: Double) = anteil * (1.0 + aktie) + (1.0 - anteil) * (1.0 + sicher)

    enum class Regel { FEST, PROZENT, LEITPLANKEN, RESTLAUFZEIT }

    // Simulationsverfahren: historische Startjahre, Block-Bootstrap oder parametrische Normalverteilung (ohne Fremddaten)
    enum class Verfahren { HISTORISCH, BOOTSTRAP, NORMALVERTEILUNG }

    // Parametrische Annahmen fuer die Lognormalverteilung (reale Jahresrenditen als Mittel, Streuung der Rendite, Korrelation Aktien/Sicher, Inflation)
    data class NormalParameter(
        val aktienRendite: Double = 0.055,
        val aktienStreuung: Double = 0.17,
        val sicherRendite: Double = 0.01,
        val sicherStreuung: Double = 0.07,
        val korrelation: Double = 0.10,
        val inflation: Double = 0.02,
    )

    // Parameter aus einer historischen Reihe schaetzen (arithmetisches Mittel, Stichprobenstreuung, Korrelation)
    fun normalParameterAusReihe(r: Reihe): NormalParameter {
        val n = r.zeit.size
        if (n < 2) return NormalParameter()
        val jahr = r.perJahr.toDouble()
        val mA = r.aktien.average() * jahr
        val mS = r.sicher.average() * jahr
        val mI = r.inflation.average() * jahr
        var varA = 0.0
        var varS = 0.0
        var cov = 0.0
        val maP = r.aktien.average()
        val msP = r.sicher.average()
        for (i in 0 until n) {
            val da = r.aktien[i] - maP
            val ds = r.sicher[i] - msP
            varA += da * da
            varS += ds * ds
            cov += da * ds
        }
        val sdA = sqrt(varA / (n - 1) * jahr)
        val sdS = sqrt(varS / (n - 1) * jahr)
        val korr = if (varA > 0.0 && varS > 0.0) (cov / sqrt(varA * varS)).coerceIn(-0.99, 0.99) else 0.0
        return NormalParameter(mA, sdA, mS, sdS, korr, mI)
    }

    // Zusaetzliche Einkuenfte im Ruhestand (gesetzliche Rente, Betriebsrente, Miete), real nach Steuer je Jahr ab `abAlter`
    data class Einkunft(
        val name: String = "",
        val betragJahr: Double,
        val abAlter: Int,
        val inflationsangepasst: Boolean = true,
    )

    // Deutsche Steuer auf den Gewinn im verkauften Teil. satz: Abgeltungsteuer mit Soli als Anteil; teilfreistellung:
    // steuerfreier Anteil der Gewinne aus Aktienfonds; pauschbetrag je Jahr in heutiger Kaufkraft; gewinnanteil: Anteil
    // des Vermoegens am Anfang, der Kursgewinn ist; kirchensteuer: 0, 0.08 oder 0.09; vorabpauschale mit basiszins.
    data class Steuer(
        val satz: Double,
        val teilfreistellung: Double,
        val pauschbetrag: Double,
        val gewinnanteil: Double,
        val kirchensteuer: Double = 0.0,
        val vorabpauschale: Boolean = false,
        val basiszins: Double = 0.0,
    ) {
        // Effektiver Satz inkl. Kirchensteuer nach § 32d Abs. 1 EStG; bei kirchensteuer == 0 unveraendert `satz`
        val gesamtSatz: Double
            get() = if (kirchensteuer <= 0.0) satz else {
                val est = 0.25 / (1.0 + 0.25 * kirchensteuer)
                est * (1.0 + 0.055 + kirchensteuer)
            }
    }

    // entnahme: Betrag im ersten Jahr nach Steuer. untergrenze und obergrenze begrenzen die schwankenden Regeln als Anteil
    // der entnahme (0 und unendlich: ohne Grenze). zins: reale Rendite, mit der RESTLAUFZEIT das Vermoegen verteilt.
    data class Plan(
        val vermoegen: Double, val entnahme: Double, val jahre: Int, val aktienanteil: Double, val kosten: Double,
        val regel: Regel = Regel.FEST, val untergrenze: Double = 0.0, val obergrenze: Double = Double.POSITIVE_INFINITY,
        val steuer: Steuer? = null, val zins: Double = 0.0,
        val einkuenfte: List<Einkunft> = emptyList(),
        val renditeAbschlag: Double = 0.0,
        val ausgabenRueckgang: Double = 0.0,
        val startAlter: Int = 65,
    )

    // Anteil des Vermoegens, den eine vorschuessige Rente ueber n Jahre beim Zins r im ersten Jahr auszahlt
    fun rentenAnteil(r: Double, n: Int): Double {
        if (n <= 1) return 1.0
        if (kotlin.math.abs(r) < 1e-9) return 1.0 / n
        return r / (1.0 - (1.0 + r).pow(-n)) / (1.0 + r)
    }

    class Verkauf(val brutto: Double, val steuer: Double, val netto: Double)

    // Verkauf fuer einen Nettobetrag aus einem Bestand mit Durchschnittseinstand: Vom Erloes ist der Anteil
    // (1 - einstand / wert) Gewinn, davon bleibt die Teilfreistellung steuerfrei, vom Rest geht `frei` (Pauschbetrag) ab.
    // Reicht der Bestand nicht, wird alles verkauft und netto ist kleiner als verlangt. Verluste bleiben ohne Wirkung.
    fun verkauf(netto: Double, wert: Double, einstand: Double, satz: Double, teilfreistellung: Double, frei: Double): Verkauf {
        if (netto <= 0.0 || wert <= 0.0) return Verkauf(0.0, 0.0, 0.0)
        val k = max(0.0, 1.0 - einstand / wert) * (1.0 - teilfreistellung)
        fun steuer(brutto: Double) = satz * max(0.0, brutto * k - frei)
        var brutto = if (netto * k <= frei) netto else (netto - satz * frei) / (1.0 - satz * k)
        if (brutto >= wert) brutto = wert
        val s = steuer(brutto)
        return Verkauf(brutto, s, brutto - s)
    }

    // Ein Verlauf. vermoegen: Stand zu Beginn jedes Jahres und am Ende (jahre + 1 Werte); entnahmen: Betrag nach Steuer je
    // Jahr; leerIm: erstes Jahr (ab 0), in dem das Geld fuer die Entnahme nicht reichte.
    class Lauf(val vermoegen: DoubleArray, val entnahmen: DoubleArray, val leerIm: Int?, val steuern: Double)

    fun lauf(p: Plan, f: Folge): Lauf {
        val n = min(p.jahre, f.jahre)
        val verm = DoubleArray(n + 1)
        val ent = DoubleArray(n)
        var v = max(0.0, p.vermoegen)
        var einstand = p.steuer?.let { v * (1.0 - it.gewinnanteil.coerceIn(0.0, 1.0)) } ?: v
        val tf = (p.steuer?.teilfreistellung ?: 0.0) * p.aktienanteil
        // [RM-27] Einkuenfte (Rente, Miete) im Jahr mit Alter a, bei kumulierter Inflation kum (nominale ohne Anpassung verlieren)
        fun einkommenBei(a: Int, kum: Double): Double {
            var e = 0.0
            for (ein in p.einkuenfte) {
                if (ein.betragJahr > 0.0 && a >= ein.abAlter) e += if (ein.inflationsangepasst) ein.betragJahr else ein.betragJahr / kum
            }
            return e
        }
        // Die Quote der Prozentregel gilt nur fuer die Entnahme aus dem Depot. Anfangs deckt sie den Teil der Ausgaben, den die
        // Einkuenfte bei Beginn nicht tragen; Einkuenfte kommen obendrauf und fliessen nicht in die Quote ein.
        val depotBasis0 = max(0.0, p.entnahme - einkommenBei(p.startAlter, 1.0))
        val quote0 = if (v > 0.0) (if (p.regel == Regel.PROZENT) depotBasis0 else p.entnahme) / v else 0.0
        var w = max(0.0, p.entnahme)
        val abschlag = p.renditeAbschlag.coerceAtLeast(0.0)
        val rueckgang = p.ausgabenRueckgang.coerceIn(0.0, 0.10)
        var kumInfl = 1.0
        var leer: Int? = null
        var steuern = 0.0
        verm[0] = v
        for (k in 0 until n) {
            val alter = p.startAlter + k
            val ausgabenFaktor = if (rueckgang > 0.0) (1.0 - rueckgang).pow(k) else 1.0
            var verbrauchterFrei = 0.0
            val st = p.steuer
            val effSatz = st?.gesamtSatz ?: 0.0
            val einkommen = einkommenBei(alter, kumInfl)
            if (leer == null) {
                when (p.regel) {
                    Regel.FEST -> w = max(0.0, p.entnahme) * ausgabenFaktor
                    Regel.PROZENT -> w = grenzen(quote0 * v, p, ausgabenFaktor, depotBasis0) + einkommen
                    Regel.RESTLAUFZEIT -> w = grenzen(v * rentenAnteil(p.zins, n - k), p, ausgabenFaktor)
                    Regel.LEITPLANKEN -> if (k > 0) {
                        if (rueckgang > 0.0) w *= 1.0 - rueckgang
                        if (v > 0.0) {
                            // Kein Inflationsausgleich nach einem Jahr mit nominalem Verlust, wenn die Quote ueber der anfaenglichen liegt
                            val infl = f.inflation[k - 1]
                            val nominal = wachstum(f.aktien[k - 1] - abschlag, f.sicher[k - 1], p.aktienanteil, p.kosten) * (1.0 + infl) - 1.0
                            if (nominal < 0.0 && infl > 0.0 && w / v > quote0) w /= 1.0 + infl
                            if (w / v > quote0 * (1.0 + BAND)) { if (k < n - OHNE_KUERZUNG) w *= 1.0 - SCHRITT }
                            else if (w / v < quote0 * (1.0 - BAND)) w *= 1.0 + SCHRITT
                        }
                    }
                }
                val bedarfDepot = max(0.0, w - einkommen)
                val verkauf = if (st == null) min(bedarfDepot, v).let { Verkauf(it, 0.0, it) } else verkauf(bedarfDepot, v, einstand, effSatz, tf, st.pauschbetrag)
                if (st != null && v > 0.0 && verkauf.brutto > 0.0) {
                    val gewinnImVerkauf = verkauf.brutto * max(0.0, 1.0 - einstand / v) * (1.0 - tf)
                    verbrauchterFrei = min(st.pauschbetrag, gewinnImVerkauf)
                }
                // Bei der Regel nach Restlaufzeit ist w selbst ein Teil des Vermoegens (im letzten Jahr alles): nach Steuer kommt
                // weniger an, das Geld ist aber nicht ausgegangen. Leer heisst dort: die Untergrenze wurde nicht erreicht.
                val sollGesamt = if (p.regel == Regel.RESTLAUFZEIT) p.untergrenze * p.entnahme * ausgabenFaktor else w
                val sollDepot = max(0.0, sollGesamt - einkommen)
                if (sollDepot > 0.0 && verkauf.netto < sollDepot - 1e-6) leer = k
                ent[k] = if (p.einkuenfte.isEmpty()) verkauf.netto else verkauf.netto + min(einkommen, w)
                steuern += verkauf.steuer
                if (v > 0.0) einstand *= 1.0 - verkauf.brutto / v
                v = max(0.0, v - verkauf.brutto)
                if (leer != null) { v = 0.0; einstand = 0.0 }
            } else if (p.einkuenfte.isNotEmpty() && einkommen > 0.0) {
                // Auch nach Aufbrauch des Depots fliessen laufende Einkuenfte (Renten) bis zum geplanten Bedarf weiter
                ent[k] = min(einkommen, max(0.0, p.entnahme) * ausgabenFaktor)
            }
            val vNachEntnahme = v
            v *= wachstum(f.aktien[k] - abschlag, f.sicher[k], p.aktienanteil, p.kosten)
            // Der Einstand ist ein fester Eurobetrag: in heutiger Kaufkraft schrumpft er mit der Inflation
            val inflFaktor = max(0.01, 1.0 + f.inflation[k])
            einstand /= inflFaktor
            if (st != null && st.vorabpauschale && st.basiszins > 0.0 && vNachEntnahme > 0.0 && v > 0.0) {
                val nominalGewinn = v - vNachEntnahme / inflFaktor
                if (nominalGewinn > 0.0) {
                    // Wert zu Jahresbeginn wie nominalGewinn in Euro des Jahresendes (durch inflFaktor), sonst steht der Basisertrag in anderer Einheit
                    val basisertrag = vNachEntnahme / inflFaktor * st.basiszins * BASISERTRAG_FAKTOR
                    val vorab = min(basisertrag, nominalGewinn)
                    val steuerpflichtig = vorab * (1.0 - tf)
                    val restFrei = max(0.0, st.pauschbetrag - verbrauchterFrei)
                    val vorabSteuer = effSatz * max(0.0, steuerpflichtig - restFrei)
                    if (vorabSteuer > 0.0) {
                        val bezahlt = min(v, vorabSteuer)
                        v -= bezahlt
                        steuern += bezahlt
                    }
                    // Vorabpauschale wird beim spaeteren Verkauf angerechnet
                    einstand += vorab
                }
            }
            kumInfl *= inflFaktor
            verm[k + 1] = v
        }
        return Lauf(verm, ent, leer, steuern)
    }

    private fun grenzen(w: Double, p: Plan, faktor: Double = 1.0, basis: Double = p.entnahme): Double {
        val unten = p.untergrenze * basis * faktor
        val oben = if (p.obergrenze.isFinite()) p.obergrenze * basis * faktor else Double.POSITIVE_INFINITY
        return max(0.0, if (oben < unten) unten else w.coerceIn(unten, oben))
    }

    private fun perzentil(sortiert: DoubleArray, q: Double): Double {
        if (sortiert.isEmpty()) return 0.0
        val pos = q * (sortiert.size - 1)
        val i = floor(pos).toInt().coerceIn(0, sortiert.size - 1)
        val j = min(i + 1, sortiert.size - 1)
        return sortiert[i] + (sortiert[j] - sortiert[i]) * (pos - i)
    }

    // Alle historischen Verlaeufe eines Plans. p10 bis p90: Vermoegen je Jahr; entMitte und entTief: mittlere und zehntschlechteste
    // Entnahme je Jahr; entMin: kleinste Entnahme ueberhaupt mit Startjahr und Jahr im Verlauf (ab 1); entMedian: mittlere
    // Entnahme ueber alle Jahre aller Verlaeufe. schlecht: der Start mit dem fruehesten Ende, sonst mit dem kleinsten Rest.
    class Ergebnis(
        val jahre: Int, val faelle: Int, val reicht: Int, val ersterStart: Int, val letzterStart: Int,
        val p10: DoubleArray, val p25: DoubleArray, val p50: DoubleArray, val p75: DoubleArray, val p90: DoubleArray,
        val entMitte: DoubleArray, val entTief: DoubleArray,
        val entMin: Double, val entMinStart: Int, val entMinJahr: Int, val entMedian: Double,
        val schlechtStart: Int, val schlechtPlatz: Int, val schlechtLeerIm: Int?, val schlechtEnde: Double,
        val steuerMitte: Double,
        val reichtJeJahr: DoubleArray = DoubleArray(0),
    ) {
        val anteil: Double get() = if (faelle > 0) reicht.toDouble() / faelle else 0.0
    }

    // Gemeinsame Auswertung ueber beliebige Folgen (historisch, Bootstrap oder Normalverteilung)
    fun auswerten(
        folgen: List<Folge>,
        p: Plan,
        startJahre: IntArray? = null,
        startPlaetze: IntArray? = null,
        check: () -> Unit = {},
    ): Ergebnis? {
        val y = p.jahre
        if (y < 1 || y > MAX_JAHRE || folgen.isEmpty()) return null
        val n = folgen.size
        val laeufe = Array(n) { check(); lauf(p, folgen[it]) }
        fun spalte(k: Int, feld: (Lauf) -> DoubleArray) = DoubleArray(n) { feld(laeufe[it])[k] }.also { it.sort() }
        val p10 = DoubleArray(y + 1); val p25 = DoubleArray(y + 1); val p50 = DoubleArray(y + 1)
        val p75 = DoubleArray(y + 1); val p90 = DoubleArray(y + 1)
        for (k in 0..y) {
            val sp = spalte(k) { it.vermoegen }
            p10[k] = perzentil(sp, 0.10); p25[k] = perzentil(sp, 0.25); p50[k] = perzentil(sp, 0.50)
            p75[k] = perzentil(sp, 0.75); p90[k] = perzentil(sp, 0.90)
        }
        val entMitte = DoubleArray(y); val entTief = DoubleArray(y)
        val reichtJeJahr = DoubleArray(y)
        for (k in 0 until y) {
            val sp = spalte(k) { it.entnahmen }
            entMitte[k] = perzentil(sp, 0.50); entTief[k] = perzentil(sp, 0.10)
            reichtJeJahr[k] = laeufe.count { it.leerIm == null || it.leerIm > k }.toDouble() / n
        }
        var minWert = Double.MAX_VALUE; var minLauf = 0; var minJahr = 0
        val alle = DoubleArray(n * y)
        for (i in 0 until n) for (k in 0 until y) {
            val e = laeufe[i].entnahmen[k]
            alle[i * y + k] = e
            if (e < minWert) { minWert = e; minLauf = i; minJahr = k }
        }
        alle.sort()
        val schlecht = (0 until n).minWithOrNull(compareBy<Int> { laeufe[it].leerIm ?: Int.MAX_VALUE }.thenBy { laeufe[it].vermoegen[y] })!!
        val steuern = DoubleArray(n) { laeufe[it].steuern }.also { it.sort() }
        fun jahrFuer(idx: Int) = startJahre?.getOrNull(idx) ?: (idx + 1)
        fun platzFuer(idx: Int) = startPlaetze?.getOrNull(idx) ?: idx
        return Ergebnis(
            y, n, laeufe.count { it.leerIm == null }, jahrFuer(0), jahrFuer(n - 1),
            p10, p25, p50, p75, p90, entMitte, entTief,
            minWert, jahrFuer(minLauf), minJahr + 1, perzentil(alle, 0.50),
            jahrFuer(schlecht), platzFuer(schlecht), laeufe[schlecht].leerIm, laeufe[schlecht].vermoegen[y],
            perzentil(steuern, 0.50), reichtJeJahr,
        )
    }

    fun historisch(r: Reihe, p: Plan, check: () -> Unit = {}): Ergebnis? {
        val y = p.jahre
        if (y < 1 || y > MAX_JAHRE) return null
        val s = starts(r, y)
        if (s.size < HistorieRechner.MIN_FAELLE) return null
        val f = s.map { folge(r, it, y) }
        val jahre = IntArray(s.size) { r.jahr(s[it]) }
        return auswerten(f, p, jahre, s, check)
    }

    // Block-Bootstrap-Folgen mit waehlbarer Blocklaenge (z. B. 1, 5 oder 10 Jahre) und festem Zufallswert
    fun bootstrapFolgen(r: Reihe, jahre: Int, verlaeufe: Int = ZIEHUNGEN, block: Int = BLOCK_JAHRE, saat: Int = SAAT): List<Folge> {
        if (jahre < 1 || jahre > MAX_JAHRE) return emptyList()
        val b = block.coerceIn(1, jahre)
        val s = starts(r, b)
        if (s.isEmpty()) return emptyList()
        val bloecke = s.map { folge(r, it, b) }
        val anzahl = verlaeufe.coerceIn(1, MAX_ZIEHUNGEN)
        val zufall = Random(saat)
        return List(anzahl) {
            val a = DoubleArray(jahre); val si = DoubleArray(jahre); val inf = DoubleArray(jahre)
            var k = 0
            while (k < jahre) {
                val bl = bloecke[zufall.nextInt(bloecke.size)]
                var i = 0
                while (i < b && k < jahre) { a[k] = bl.aktien[i]; si[k] = bl.sicher[i]; inf[k] = bl.inflation[i]; i++; k++ }
            }
            Folge(a, si, inf)
        }
    }

    fun bootstrap(r: Reihe, p: Plan, verlaeufe: Int = ZIEHUNGEN, block: Int = BLOCK_JAHRE, saat: Int = SAAT, check: () -> Unit = {}): Ergebnis? {
        val f = bootstrapFolgen(r, p.jahre, verlaeufe, block, saat)
        return if (f.isEmpty()) null else auswerten(f, p, check = check)
    }

    // [RM-10] Lognormale Jahresrendite mit vorgegebenem Mittel und vorgegebener Streuung der Rendite (Momentenanpassung):
    // 1 + r = exp(mu + s * z) mit s^2 = ln(1 + (streuung / (1 + mittel))^2) und mu = ln(1 + mittel) - s^2 / 2. Erwartung und
    // Streuung der Rendite bleiben genau die Eingaben, ein Verlust ist nie groesser als 100 %, ein kuenstlicher Boden entfaellt.
    internal fun logSigma(mittel: Double, streuung: Double): Double {
        val m = max(0.05, 1.0 + mittel)
        return sqrt(ln(1.0 + (max(0.0, streuung) / m).let { it * it }))
    }

    internal fun logMittel(mittel: Double, streuung: Double): Double {
        val s = logSigma(mittel, streuung)
        return ln(max(0.05, 1.0 + mittel)) - s * s / 2.0
    }

    // Parametrische Folgen aus korreliertem Zufall (Box-Muller), komplett ohne Fremddaten; die Renditen sind lognormal verteilt (RM-10)
    fun normalFolgen(jahre: Int, param: NormalParameter = NormalParameter(), verlaeufe: Int = ZIEHUNGEN, saat: Int = SAAT): List<Folge> {
        if (jahre < 1 || jahre > MAX_JAHRE) return emptyList()
        val anzahl = verlaeufe.coerceIn(1, MAX_ZIEHUNGEN)
        val zufall = Random(saat)
        val rho = param.korrelation.coerceIn(-0.99, 0.99)
        val rest = sqrt(max(0.0, 1.0 - rho * rho))
        fun normal(): Double {
            val u1 = max(1e-12, zufall.nextDouble())
            val u2 = zufall.nextDouble()
            return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
        }
        val sa = logSigma(param.aktienRendite, param.aktienStreuung)
        val ma = logMittel(param.aktienRendite, param.aktienStreuung)
        val ss = logSigma(param.sicherRendite, param.sicherStreuung)
        val ms = logMittel(param.sicherRendite, param.sicherStreuung)
        return List(anzahl) {
            val a = DoubleArray(jahre); val si = DoubleArray(jahre); val inf = DoubleArray(jahre)
            for (k in 0 until jahre) {
                val z1 = normal()
                val z2 = normal()
                val zs = rho * z1 + rest * z2
                a[k] = kotlin.math.exp(ma + sa * z1) - 1.0
                si[k] = kotlin.math.exp(ms + ss * zs) - 1.0
                inf[k] = max(-0.5, param.inflation)
            }
            Folge(a, si, inf)
        }
    }

    fun normalverteilung(p: Plan, param: NormalParameter = NormalParameter(), verlaeufe: Int = ZIEHUNGEN, saat: Int = SAAT, check: () -> Unit = {}): Ergebnis? {
        val f = normalFolgen(p.jahre, param, verlaeufe, saat)
        return if (f.isEmpty()) null else auswerten(f, p, check = check)
    }

    fun folgenFuer(
        verfahren: Verfahren,
        r: Reihe?,
        jahre: Int,
        block: Int = BLOCK_JAHRE,
        normalParam: NormalParameter = NormalParameter(),
        verlaeufe: Int = ZIEHUNGEN,
        saat: Int = SAAT,
    ): List<Folge> = when (verfahren) {
        Verfahren.HISTORISCH -> if (r == null) emptyList() else starts(r, jahre).let { s ->
            if (s.size < HistorieRechner.MIN_FAELLE) emptyList() else s.map { folge(r, it, jahre) }
        }
        Verfahren.BOOTSTRAP -> if (r == null) emptyList() else bootstrapFolgen(r, jahre, verlaeufe, block, saat)
        Verfahren.NORMALVERTEILUNG -> normalFolgen(jahre, normalParam, verlaeufe, saat)
    }

    private fun folgen(r: Reihe, jahre: Int): List<Folge> = starts(r, jahre).map { folge(r, it, jahre) }

    private fun anteilReicht(folgen: List<Folge>, p: Plan): Double =
        if (folgen.isEmpty()) 0.0 else folgen.count { lauf(p, it).leerIm == null }.toDouble() / folgen.size

    // Hoechste Entnahme im ersten Jahr ueber beliebige Folgen
    fun hoechsteEntnahme(folgen: List<Folge>, p: Plan, anteil: Double, check: () -> Unit = {}): Double? {
        if (folgen.isEmpty() || p.jahre < 1 || p.jahre > MAX_JAHRE) return null
        val einkuenfteSumme = p.einkuenfte.sumOf { it.betragJahr.takeIf { b -> b > 0.0 && b.isFinite() } ?: 0.0 }
        val basisVermoegen = max(0.0, p.vermoegen)
        if (basisVermoegen <= 0.0 && einkuenfteSumme <= 0.0) return 0.0
        val pruefPlan = if (basisVermoegen <= 0.0) p.copy(vermoegen = 0.0, regel = Regel.FEST) else p
        var lo = 0.0
        // Die Entnahme ist die Gesamtausgabe: Einkuenfte tragen sie mit, das Depot muss nur den Rest liefern. Die Obergrenze ist
        // daher Vermoegen plus Einkuenfte eines Jahres, nicht das Vermoegen allein.
        var hi = basisVermoegen + einkuenfteSumme
        repeat(34) {
            check()
            val mid = (lo + hi) / 2
            if (anteilReicht(folgen, pruefPlan.copy(entnahme = mid)) >= anteil) lo = mid else hi = mid
        }
        return lo
    }

    // Hoechste Entnahme im ersten Jahr, mit der das Geld in mindestens `anteil` der historischen Verlaeufe reicht.
    // null ohne genug Verlaeufe.
    fun hoechsteEntnahme(r: Reihe, p: Plan, anteil: Double, check: () -> Unit = {}): Double? {
        val f = folgen(r, p.jahre)
        if (f.size < HistorieRechner.MIN_FAELLE || p.jahre > MAX_JAHRE) return null
        return hoechsteEntnahme(f, p, anteil, check)
    }

    // Kleinstes Vermoegen ueber beliebige Folgen
    fun zielvermoegen(folgen: List<Folge>, p: Plan, anteil: Double = ZIEL_ANTEIL, check: () -> Unit = {}): Double? {
        if (folgen.isEmpty() || p.jahre < 1 || p.jahre > MAX_JAHRE) return null
        if (p.entnahme <= 0.0) return 0.0
        val fest = p.copy(regel = Regel.FEST)
        var lo = 0.0
        var hi = p.entnahme * 400.0
        if (anteilReicht(folgen, fest.copy(vermoegen = hi)) < anteil) return null
        repeat(40) {
            check()
            val mid = (lo + hi) / 2
            if (anteilReicht(folgen, fest.copy(vermoegen = mid)) >= anteil) hi = mid else lo = mid
        }
        return hi
    }

    // Kleinstes Vermoegen, mit dem die feste Entnahme in mindestens `anteil` der historischen Verlaeufe ueber p.jahre haelt.
    // p.vermoegen zaehlt nicht. null ohne genug Verlaeufe oder wenn auch das 400-Fache der Entnahme nicht reicht.
    fun zielvermoegen(r: Reihe, p: Plan, anteil: Double = ZIEL_ANTEIL, check: () -> Unit = {}): Double? {
        val f = folgen(r, p.jahre)
        if (f.size < HistorieRechner.MIN_FAELLE || p.jahre > MAX_JAHRE) return null
        return zielvermoegen(f, p, anteil, check)
    }

    // Vergleich starr (fester Betrag) gegen flexibel (75 bis 100 % des Bedarfs) bei gleicher Zielquote
    data class StarrGegenFlexibel(
        val starr: Double,
        val flexibel: Double,
        val unterschiedAnteil: Double,
        val flexibelMin: Double,
    )

    fun starrGegenFlexibel(folgen: List<Folge>, p: Plan, anteil: Double, check: () -> Unit = {}): StarrGegenFlexibel? {
        if (folgen.isEmpty() || p.vermoegen <= 0.0) return null
        val pStarr = p.copy(regel = Regel.FEST, untergrenze = 0.0, obergrenze = Double.POSITIVE_INFINITY)
        val pFlex = p.copy(regel = Regel.PROZENT, untergrenze = FLEXIBEL_UNTEN, obergrenze = FLEXIBEL_OBEN)
        val starr = hoechsteEntnahme(folgen, pStarr, anteil, check) ?: return null
        val flex = hoechsteEntnahme(folgen, pFlex, anteil, check) ?: return null
        val ergFlex = auswerten(folgen, pFlex.copy(entnahme = flex), check = check)
        val diff = if (starr > 0.0) (flex - starr) / starr else 0.0
        return StarrGegenFlexibel(starr, flex, diff, ergFlex?.entMin ?: (flex * FLEXIBEL_UNTEN))
    }

    fun starrGegenFlexibel(r: Reihe, p: Plan, anteil: Double, check: () -> Unit = {}): StarrGegenFlexibel? {
        val f = folgen(r, p.jahre)
        if (f.size < HistorieRechner.MIN_FAELLE || p.jahre > MAX_JAHRE) return null
        return starrGegenFlexibel(f, p, anteil, check)
    }

    // Strategievergleich nebeneinander fuer die fuenf Regeln bei identischen Annahmen
    data class StrategieEintrag(
        val kennung: String,
        val regel: Regel,
        val untergrenze: Double,
        val obergrenze: Double,
        val hoechsteEntnahme: Double,
        val niedrigsteEntnahme: Double,
        val restMitte: Double,
        val restSchlecht: Double,
    )

    fun strategieVergleich(folgen: List<Folge>, p: Plan, anteil: Double, check: () -> Unit = {}): List<StrategieEintrag> {
        if (folgen.isEmpty() || p.vermoegen <= 0.0 || p.jahre < 1 || p.jahre > MAX_JAHRE) return emptyList()
        data class Spez(val kennung: String, val regel: Regel, val unten: Double, val oben: Double, val sucheHoechste: Boolean)
        val liste = listOf(
            Spez("FEST", Regel.FEST, 0.0, Double.POSITIVE_INFINITY, true),
            Spez("PROZENT", Regel.PROZENT, 0.0, Double.POSITIVE_INFINITY, false),
            Spez("LEITPLANKEN", Regel.LEITPLANKEN, 0.0, Double.POSITIVE_INFINITY, true),
            Spez("RESTLAUFZEIT", Regel.RESTLAUFZEIT, 0.0, Double.POSITIVE_INFINITY, false),
            Spez("FLEXIBEL", Regel.PROZENT, FLEXIBEL_UNTEN, FLEXIBEL_OBEN, true),
        )
        return liste.mapNotNull { sp ->
            check()
            val basis = p.copy(regel = sp.regel, untergrenze = sp.unten, obergrenze = sp.oben)
            val startEnt = when {
                sp.sucheHoechste -> hoechsteEntnahme(folgen, basis, anteil, check) ?: return@mapNotNull null
                sp.regel == Regel.RESTLAUFZEIT -> p.vermoegen * rentenAnteil(p.zins, p.jahre)
                else -> p.entnahme
            }
            val erg = auswerten(folgen, basis.copy(entnahme = startEnt), check = check) ?: return@mapNotNull null
            StrategieEintrag(
                sp.kennung, sp.regel, sp.unten, sp.oben,
                startEnt, erg.entMin, erg.p50[p.jahre], erg.schlechtEnde,
            )
        }
    }

    fun strategieVergleich(r: Reihe, p: Plan, anteil: Double, check: () -> Unit = {}): List<StrategieEintrag> {
        val f = folgen(r, p.jahre)
        if (f.size < HistorieRechner.MIN_FAELLE || p.jahre > MAX_JAHRE) return emptyList()
        return strategieVergleich(f, p, anteil, check)
    }

    // Vergleich der drei Simulationsverfahren fuer denselben Plan
    data class VerfahrenVergleich(
        val historisch: Double?,
        val bootstrap: Double?,
        val normalverteilung: Double?,
    )

    fun verfahrenVergleich(
        r: Reihe?,
        p: Plan,
        block: Int = BLOCK_JAHRE,
        normalParam: NormalParameter = r?.let(::normalParameterAusReihe) ?: NormalParameter(),
        verlaeufe: Int = 500,
        saat: Int = SAAT,
        check: () -> Unit = {},
    ): VerfahrenVergleich {
        val h = r?.let { historisch(it, p, check)?.anteil }
        val b = r?.let { bootstrap(it, p, verlaeufe, block, saat, check)?.anteil }
        val n = normalverteilung(p, normalParam, verlaeufe, saat, check)?.anteil
        return VerfahrenVergleich(h, b, n)
    }

    // Blockziehung: Verlaeufe aus zufaellig gezogenen Bloecken echter Jahre (BLOCK_JAHRE am Stueck), mit festem Startwert
    // des Zufalls, damit dieselbe Eingabe dasselbe Ergebnis gibt.
    class Ziehung(val verlaeufe: Int, val reicht: Int, val block: Int) {
        val anteil: Double get() = if (verlaeufe > 0) reicht.toDouble() / verlaeufe else 0.0
    }

    fun ziehung(r: Reihe, p: Plan, verlaeufe: Int = ZIEHUNGEN, block: Int = BLOCK_JAHRE, saat: Int = SAAT, check: () -> Unit = {}): Ziehung? {
        val y = p.jahre
        if (y < 1 || y > MAX_JAHRE) return null
        val b = block.coerceIn(1, y)
        val s = starts(r, b)
        if (s.isEmpty()) return null
        val bloecke = s.map { folge(r, it, b) }
        val anzahl = verlaeufe.coerceIn(1, MAX_ZIEHUNGEN)
        val zufall = Random(saat)
        var reicht = 0
        val a = DoubleArray(y); val si = DoubleArray(y); val inf = DoubleArray(y)
        repeat(anzahl) {
            check()
            var k = 0
            while (k < y) {
                val bl = bloecke[zufall.nextInt(bloecke.size)]
                var i = 0
                while (i < b && k < y) { a[k] = bl.aktien[i]; si[k] = bl.sicher[i]; inf[k] = bl.inflation[i]; i++; k++ }
            }
            if (lauf(p, Folge(a, si, inf)).leerIm == null) reicht++
        }
        return Ziehung(anzahl, reicht, b)
    }

    // Ansparen bis zum Ziel: je Startpunkt ein Verlauf ueber hoechstens `horizont` Jahre. Die Sparrate fliesst am Monatsende
    // hinein und behaelt ihre Kaufkraft. dauer: Jahre bis zum Ziel je Verlauf, NaN wenn nicht erreicht. min, max und
    // median ueber die Verlaeufe; median ist null, wenn die Mehrheit das Ziel im Fenster nicht erreicht.
    // gewinnanteil: mittlerer Anteil der Kursgewinne am Vermoegen im Monat des Erreichens.
    class Ansparen(
        val ziel: Double, val horizont: Int, val faelle: Int, val erreicht: Int, val ersterStart: Int, val letzterStart: Int,
        val min: Double?, val max: Double?, val median: Double?, val schnellStart: Int?, val langsamStart: Int?,
        val gewinnanteil: Double?, val p10: DoubleArray, val p50: DoubleArray, val p90: DoubleArray,
    )

    fun ansparen(
        r: Reihe, start: Double, einstand: Double, monatlich: Double, ziel: Double, aktienanteil: Double, kosten: Double,
        check: () -> Unit = {}, renditeAbschlag: Double = 0.0,
    ): Ansparen? {
        val horizont = HORIZONTE.firstOrNull { starts(r, it).size >= HistorieRechner.MIN_FAELLE } ?: return null
        val s = starts(r, horizont)
        val n = s.size
        val teile = 12 / r.perJahr
        val dauer = DoubleArray(n) { Double.NaN }
        val gewinn = ArrayList<Double>()
        val jeJahr = Array(horizont + 1) { DoubleArray(n) }
        val kostenTeil = (1.0 - kosten).pow(1.0 / 12.0)
        val abschlagPeriode = renditeAbschlag.coerceAtLeast(0.0) / r.perJahr
        for (p in 0 until n) {
            check()
            var v = max(0.0, start)
            var b = min(v, max(0.0, einstand))
            jeJahr[0][p] = v
            if (v >= ziel) { dauer[p] = 0.0; gewinn += if (v > 0) 1.0 - b / v else 0.0 }
            var monat = 0
            for (i in 0 until horizont * r.perJahr) {
                val q = s[p] + i
                val g = max(0.0, anteilig(r.aktien[q] - abschlagPeriode, r.sicher[q], aktienanteil)).pow(1.0 / teile) * kostenTeil
                val infl = max(0.01, 1.0 + r.inflation[q]).pow(1.0 / teile)
                repeat(teile) {
                    monat++
                    v = v * g + monatlich
                    b = b / infl + monatlich
                    if (dauer[p].isNaN() && v >= ziel) { dauer[p] = monat / 12.0; gewinn += if (v > 0) max(0.0, 1.0 - b / v) else 0.0 }
                    if (monat % 12 == 0) jeJahr[monat / 12][p] = v
                }
            }
        }
        val mit = (0 until n).filter { !dauer[it].isNaN() }
        val sortiert = mit.map { dauer[it] }.sorted()
        val noetig = (n + 1) / 2
        val schnell = mit.minByOrNull { dauer[it] }
        val langsam = mit.maxByOrNull { dauer[it] }
        val p10 = DoubleArray(horizont + 1); val p50 = DoubleArray(horizont + 1); val p90 = DoubleArray(horizont + 1)
        for (k in 0..horizont) {
            val sp = jeJahr[k].sortedArray()
            p10[k] = perzentil(sp, 0.10); p50[k] = perzentil(sp, 0.50); p90[k] = perzentil(sp, 0.90)
        }
        return Ansparen(
            ziel, horizont, n, mit.size, r.jahr(s.first()), r.jahr(s.last()),
            sortiert.firstOrNull(), sortiert.lastOrNull(), if (sortiert.size >= noetig) sortiert[noetig - 1] else null,
            schnell?.let { r.jahr(s[it]) }, langsam?.let { r.jahr(s[it]) },
            if (gewinn.isEmpty()) null else gewinn.sorted()[gewinn.size / 2], p10, p50, p90,
        )
    }

    // Ziel und Weg zusammen: Das Zielvermoegen haengt mit Steuer vom Gewinnanteil beim Erreichen ab, der Gewinnanteil vom
    // Weg dorthin. Drei Durchgaenge reichen, danach aendert sich das Ziel kaum noch. p traegt Entnahme, Dauer, Aktienanteil,
    // Kosten und Steuer der Entnahmezeit; p.vermoegen zaehlt nicht.
    class Freiheit(val ziel: Double, val ansparen: Ansparen)

    fun freiheit(
        r: Reihe, start: Double, einstand: Double, monatlich: Double, p: Plan,
        anteil: Double = ZIEL_ANTEIL, check: () -> Unit = {},
    ): Freiheit? {
        var steuer = p.steuer
        var aus: Freiheit? = null
        val durchgaenge = if (steuer == null) 1 else 3
        repeat(durchgaenge) {
            val ziel = zielvermoegen(r, p.copy(steuer = steuer), anteil = anteil, check = check) ?: return aus
            val weg = ansparen(r, start, einstand, monatlich, ziel, p.aktienanteil, p.kosten, check, p.renditeAbschlag) ?: return aus
            aus = Freiheit(ziel, weg)
            steuer = steuer?.let { st -> st.copy(gewinnanteil = weg.gewinnanteil ?: st.gewinnanteil) }
        }
        return aus
    }

    // Zielvermoegen fuer die Anzeige: auf 1.000 Euro gerundet (ab 10.000), darunter auf 100; die Rechnung bleibt genau
    fun zielAnzeige(v: Double): Double {
        val schritt = if (kotlin.math.abs(v) >= 10_000.0) 1_000.0 else 100.0
        return kotlin.math.round(v / schritt) * schritt
    }

    // Jahre aufgerundet, fuer die Anzeige einer Dauer
    fun volleJahre(dauer: Double): Int = ceil(dauer - 1e-9).toInt().coerceAtLeast(0)

    class Quelle(val name: String, val url: String)

    // Arbeiten, aus denen die Entnahmeregeln stammen
    val QUELLEN = listOf(
        Quelle("William P. Bengen: Determining Withdrawal Rates Using Historical Data. Journal of Financial Planning (1994)", "https://www.financialplanningassociation.org/sites/default/files/2021-04/MAR04%20Determining%20Withdrawal%20Rates%20Using%20Historical%20Data.pdf"),
        Quelle("Philip L. Cooley, Carl M. Hubbard, Daniel T. Walz: Retirement Savings: Choosing a Withdrawal Rate That Is Sustainable. AAII Journal (1998)", "https://www.aaii.com/journal/article/retirement-savings-choosing-a-withdrawal-rate-that-is-sustainable"),
        Quelle("Jonathan T. Guyton, William J. Klinger: Decision Rules and Maximum Initial Withdrawal Rates. Journal of Financial Planning (2006)", "https://www.financialplanningassociation.org/sites/default/files/2021-11/2006%20-%20Guyton%20and%20Klinger%20-%20Decision%20Rules%20and%20SWR%20%281%29.PDF"),
    )
}
