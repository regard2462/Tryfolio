package app.tryfolio.engine

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min

// Rechnung hinter dem Reiter Rueckblick Top 20 im Aktienfinder: Depots fortschreiben (Stand des Datenendes aus der Datei, mit
// Kursreihen der App neu gerechnet), Raster Jahre mal Monate, Farbskala, Kernzahlen, Linien und Wertzeilen eines Stichtags, Vergleichsreihen auf den Kauftag normieren. Alles ohne
// Netz und ohne Oberflaeche, damit es getestet werden kann. Die Datei selbst liest FinderTop20.
object FinderTop20Ansicht {

    private const val TAG_MS = 86_400_000L

    // Verhaeltnis zum Kauf (1,0 gleich Kaufwert) heute: Depot nach Kosten, S&P 500 TR, MSCI World
    data class Heute(val depot: Double?, val spx: Double?, val msci: Double?) {
        val diff: Double? get() = if (depot == null || spx == null) null else depot - spx
    }

    // Kennungen, deren Kurs von heute gebraucht wird: alle Werte mit Endwert und die beiden Vergleichslinien
    fun symbole(d: FinderTop20.Datei): List<String> = (d.kopf.werte.keys + d.kopf.vergleich.values).toList()

    // Stand des Datenendes aus der Datei (die Datei enthaelt keine Kurse): Verhaeltnis zum Kauf aus den Renditen bis zum Datenende
    private fun gespeichert(s: FinderTop20.Stichtag) =
        Heute(s.r.getOrNull(0)?.plus(1.0), s.r.getOrNull(1)?.plus(1.0), s.r.getOrNull(2)?.plus(1.0))

    // Alle Stichtage: Stand des Datenendes aus der Datei; liegen Endwerte vor (nur im Speicher) und Kurse von heute, damit
    // fortgeschrieben (Kurs je Kennung in Handelswaehrung, also wie der Schlusskurs der Endwerte). Ohne Kurs des S&P 500 TR bleibt
    // alles beim Stand des Datenendes, damit Depot und Index nie verschieden alt sind.
    fun heute(d: FinderTop20.Datei, kurse: Map<String, Double>): Map<String, Heute> {
        val kosten = d.kopf.kostenKauf / 10_000.0
        val spxSym = d.kopf.vergleich["spx"]
        val msciSym = d.kopf.vergleich["msci"]
        val live = istLive(d, kurse)
        val k = if (live) kurse else emptyMap()
        return d.stichtage.associate { s ->
            val g = gespeichert(s)
            s.t to Heute(
                FinderTop20.depotHeute(s, d.kopf.werte, d.kopf.bis, k, kosten) ?: g.depot,
                FinderTop20.vergleichHeute(s.ks, d.kopf.vergleichEnde["spx"], spxSym?.let { k[it] }) ?: g.spx,
                FinderTop20.vergleichHeute(s.km, d.kopf.vergleichEnde["msci"], msciSym?.let { k[it] }) ?: g.msci,
            )
        }
    }

    // Wahr, wenn heute() mit den Kursen von heute rechnet (Endwerte und S&P-500-TR-Endwert in der Datei sowie Live-Kurs liegen vor).
    fun istLive(d: FinderTop20.Datei, kurse: Map<String, Double>): Boolean {
        val spxSym = d.kopf.vergleich["spx"] ?: return false
        return d.kopf.werte.isNotEmpty() && d.kopf.vergleichEnde["spx"] != null && (kurse[spxSym] ?: 0.0) > 0.0
    }

    // Enddatum der Renditen pro Jahr: heute (Tage seit 1970), wenn die Renditen mit Kursen von heute gerechnet sind und das nach
    // dem Datenende liegt, sonst das Datenende. Gerechnet wird in Jahren bis dahin, sonst steht eine Rendite bis heute
    // (mit Live-Kursen) auf der Haltedauer bis zum Datenende.
    fun wirksamesEnde(d: FinderTop20.Datei, kurse: Map<String, Double>, heuteTag: Long): String {
        val bisTag = LocalDate.parse(d.kopf.bis).toEpochDay()
        return if (istLive(d, kurse) && heuteTag > bisTag) LocalDate.ofEpochDay(heuteTag).toString() else d.kopf.bis
    }

    // ------------------------------------------------------------ Raster

    class Raster(val jahre: List<Int>, val zellen: Map<Pair<Int, Int>, FinderTop20.Stichtag>) {
        fun zelle(jahr: Int, monat: Int): FinderTop20.Stichtag? = zellen[jahr to monat]
    }

    // Stichtag in Zeile (Jahr) und Spalte (Monat 1 bis 12) nach dem Stichtag selbst (Monatsende)
    fun raster(st: List<FinderTop20.Stichtag>): Raster {
        val z = st.associateBy { LocalDate.parse(it.t).let { d -> d.year to d.monthValue } }
        val jahre = z.keys.map { it.first }.distinct().sorted()
        val voll = if (jahre.isEmpty()) emptyList() else (jahre.first()..jahre.last()).toList()
        return Raster(voll, z)
    }

    // ------------------------------------------------------------ Farbskala

    // Stufe von -1 (kraeftig rot) ueber 0 (neutral) bis +1 (kraeftig gruen) fuer die Differenz zum S&P 500 seit Kauf (Bruchteil,
    // 1,0 gleich 100 Punkte). Logarithmisch gestaucht, weil die Differenzen von -185 bis +1300 Punkte reichen und ein Wert wie
    // 50 Punkte sonst neben den grossen verschwindet. Ab 300 Punkten voll gesaettigt.
    fun stufeSeitKauf(diff: Double?): Double {
        if (diff == null || !diff.isFinite()) return 0.0
        val k = 8.0
        val voll = 3.0
        return Math.copySign(min(1.0, ln(1.0 + abs(diff) * k) / ln(1.0 + voll * k)), diff)
    }

    // Wie stufeSeitKauf fuer die Differenz pro Jahr (Bruchteil): voll gesaettigt bei 8 Punkten pro Jahr, leicht gewoelbt
    fun stufeProJahr(diff: Double?): Double {
        if (diff == null || !diff.isFinite()) return 0.0
        val x = min(1.0, abs(diff) / 0.08)
        return Math.copySign(Math.pow(x, 0.8), diff)
    }

    // ------------------------------------------------------------ Kennzahlen

    // Differenz pro Jahr (Bruchteil) eines Stichtags, erst ab einem Jahr Haltedauer
    fun differenzProJahr(s: FinderTop20.Stichtag, h: Heute, bis: String): Double? {
        val j = FinderTop20.jahre(s, bis)
        val a = FinderTop20.proJahr(h.depot?.minus(1.0), j) ?: return null
        val b = FinderTop20.proJahr(h.spx?.minus(1.0), j) ?: return null
        return a - b
    }

    data class Kern(val anzahl: Int, val schlagen: Int, val mittelProJahr: Double?, val anzahlProJahr: Int)

    // Anzahl Stichtage mit beiden Renditen, davon vor dem S&P 500, und mittlere Differenz pro Jahr (Stichtage ab einem Jahr)
    fun kern(st: List<FinderTop20.Stichtag>, heute: Map<String, Heute>, bis: String): Kern {
        val d = st.mapNotNull { s -> heute[s.t]?.diff }
        val pa = st.mapNotNull { s -> heute[s.t]?.let { differenzProJahr(s, it, bis) } }
        return Kern(d.size, d.count { it > 0 }, pa.takeIf { it.isNotEmpty() }?.average(), pa.size)
    }

    // ------------------------------------------------------------ Linien eines Stichtags

    // Mittag UTC des Tages, damit der Tag in jeder Zeitzone derselbe bleibt
    fun ms(tag: Long): Long = tag * TAG_MS + TAG_MS / 2

    // Linie 100 am Kauftag: Quartalspunkte aus der Datei (zehntel Punkte), dazu der Stand von heute, wenn er vorliegt
    fun linie(s: FinderTop20.Stichtag, bis: String, reihe: List<Int>, heute: Double?, jetztMs: Long): List<Pair<Long, Double>> {
        if (reihe.isEmpty()) return emptyList()
        val kauf = s.kaufTag
        val gi = FinderTop20.gitter(kauf, LocalDate.parse(bis).toEpochDay())
        val pkt = ArrayList<Pair<Long, Double>>()
        pkt += ms(kauf) to 100.0
        gi.zip(reihe).forEach { (g, v) -> pkt += ms(g) to v / 10.0 }
        if (heute != null && heute > 0 && jetztMs > pkt.last().first) pkt += jetztMs to heute * 100.0
        return pkt
    }

    // ------------------------------------------------------------ Wertzeilen eines Stichtags

    // Ein Wert der Liste: Gewicht heute (Drift aus 5 Prozent), Rendite seit Kauf und Differenz zum S&P 500 (Bruchteile). Alles
    // null, wenn der Wert am Kauftag keinen Kurs hatte (zaehlt nicht mit).
    data class WertZeile(val symbol: String, val gewicht: Double?, val rendite: Double?, val differenz: Double?, val punkte: Double)

    // Verhaeltnis je Wert heute zum Kauf (vor Kosten), in der Reihenfolge von s.k, null ohne Kurs am Kauftag.
    // Handhabung wie FinderTop20.depotHeute: ausgeschiedene Werte behalten ihren Endwert.
    fun verhaeltnisse(s: FinderTop20.Stichtag, werte: Map<String, FinderTop20.Ende>, bis: String, kurse: Map<String, Double>): List<Double?> =
        s.k.indices.map { i ->
            val a = s.ik.getOrNull(i) ?: return@map null
            val e = werte[s.k[i]] ?: return@map null
            if (a <= 0 || e.kurs <= 0) return@map null
            val handelbar = LocalDate.parse(e.tag).toEpochDay() >= LocalDate.parse(bis).toEpochDay() - FinderRueckblick.KURS_ALTER_TAGE
            val f = kurse[s.k[i]]?.takeIf { handelbar && it > 0 && it.isFinite() }?.let { it / e.kurs } ?: 1.0
            e.ix * f / a
        }

    fun wertZeilen(s: FinderTop20.Stichtag, werte: Map<String, FinderTop20.Ende>, bis: String, kurse: Map<String, Double>, spxVerhaeltnis: Double?): List<WertZeile> {
        val v = verhaeltnisse(s, werte, bis, kurse)
        val summe = v.filterNotNull().sum()
        return s.k.indices.map { i ->
            val x = v[i]
            WertZeile(
                s.k[i], x?.let { if (summe > 0) it / summe else null }, x?.minus(1.0),
                if (x == null || spxVerhaeltnis == null) null else x - spxVerhaeltnis, s.p.getOrElse(i) { 0 } / 10.0,
            )
        }
    }

    // ------------------------------------------------------------ Nachrechnung aus Kursreihen der App

    // Ergebnis der Nachrechnung eines Stichtags: Verhaeltnis zum Kauf bis zum Ende der Reihen und die Zeilen der 20 Werte;
    // ende: letzter Tag (Tage seit 1970) der Reihe des S&P 500 TR, sonst der spaeteste aller Reihen
    class Laufzeit(val heute: Heute, val zeilen: List<WertZeile>, val ende: Long)

    // Die Datei enthaelt keine Kurse. Aus den Gesamtrenditereihen der App (Kennung zu Reihe, Zeit in ms, aufsteigend) rechnet
    // das hier fuer einen Stichtag: je Wert das Verhaeltnis zum Kauf (letzter Punkt durch Punkt am Kauftag, hoechstens
    // KURS_ALTER_TAGE alt) fuer die Zeilen, und die Fortschreibung vom Datenende bis zum Ende der Reihen. Der Stand des Datenendes
    // bleibt der aus der Datei (Renditen bis zum Datenende, alle Werte einschliesslich der ausgeschiedenen); das Depot wird darauf
    // mit dem Anstieg der vorhandenen Reihen fortgeschrieben, gewichtet nach ihrem Wert am Datenende. Fehlt eine Reihe, fehlt
    // nur ihre Zeile. null, wenn keine Reihe vorliegt.
    fun laufzeit(d: FinderTop20.Datei, s: FinderTop20.Stichtag, reihen: Map<String, List<Pair<Long, Double>>?>): Laufzeit? {
        val kauf = s.kaufTag
        val bis = LocalDate.parse(d.kopf.bis).toEpochDay()
        // Punkt der Reihe am Tag oder davor, hoechstens KURS_ALTER_TAGE alt
        fun am(r: List<Pair<Long, Double>>, tag: Long): Double? {
            val i = r.indexOfLast { Math.floorDiv(it.first, TAG_MS) <= tag }
            if (i < 0 || tag - Math.floorDiv(r[i].first, TAG_MS) > FinderRueckblick.KURS_ALTER_TAGE) return null
            return r[i].second.takeIf { it > 0 && it.isFinite() }
        }
        class Lauf(val kauf: Double?, val bis: Double?, val ende: Double)
        fun lauf(r: List<Pair<Long, Double>>?): Lauf? {
            if (r == null || r.size < 2) return null
            val e = r.last().second.takeIf { it > 0 && it.isFinite() } ?: return null
            return Lauf(am(r, kauf), am(r, bis), e)
        }
        val werte = s.k.map { lauf(reihen[it]) }
        if (werte.all { it == null }) return null
        val verhaeltnis = werte.map { w -> w?.kauf?.let { w.ende / it } }
        val summe = verhaeltnis.filterNotNull().sum()
        // Fortschreibung vom Datenende: Summe der Verhaeltnisse zum Kauf am Ende durch die am Datenende (je Wert mit beiden Punkten)
        val mit = werte.filterNotNull().filter { it.kauf != null && it.bis != null }
        val zuwachsDepot = if (mit.isEmpty()) null else mit.sumOf { it.ende / it.kauf!! } / mit.sumOf { it.bis!! / it.kauf!! }
        val kosten = d.kopf.kostenKauf / 10_000.0
        val depot = s.r.getOrNull(0)?.let { (it + 1.0) * (zuwachsDepot ?: 1.0) }
            ?: verhaeltnis.filterNotNull().takeIf { it.isNotEmpty() }?.let { it.average() * (1.0 - kosten) }
        fun index(schluessel: String): Double? {
            val gespeichert = s.r.getOrNull(if (schluessel == "spx") 1 else 2)?.plus(1.0)
            val l = lauf(d.kopf.vergleich[schluessel]?.let { reihen[it] }) ?: return gespeichert
            val zuwachs = l.bis?.let { l.ende / it }
            return if (gespeichert != null) gespeichert * (zuwachs ?: 1.0) else l.kauf?.let { l.ende / it }
        }
        val spx = index("spx")
        val zeilen = s.k.indices.map { i ->
            val x = verhaeltnis[i]
            WertZeile(
                s.k[i], x?.let { if (summe > 0) it / summe else null }, x?.minus(1.0),
                if (x == null || spx == null) null else x - spx, s.p.getOrElse(i) { 0 } / 10.0,
            )
        }
        val letzter = (d.kopf.vergleich["spx"]?.let { reihen[it] }?.lastOrNull() ?: s.k.mapNotNull { reihen[it]?.lastOrNull() }.maxByOrNull { it.first })?.first
        return Laufzeit(Heute(depot, spx, index("msci")), zeilen, Math.floorDiv(letzter ?: 0L, TAG_MS))
    }

    // ------------------------------------------------------------ Vergleichsreihen

    // Yahoo-Kennung der Wechselkursreihe in US-Dollar je Einheit der Handelswaehrung, null bei US-Dollar. Pence (GBp, GBX)
    // laufen ueber das Pfund, die Reihe wird dann nur skaliert, was fuer Renditen ohne Folgen ist.
    fun dollarPaar(waehrung: String): String? {
        val w = waehrung.trim()
        if (w.equals("USD", ignoreCase = true) || w.isEmpty()) return null
        if (w == "GBp" || w == "GBX") return "GBPUSD=X"
        return w.uppercase() + "USD=X"
    }

    // Reihe in Fremdwaehrung in US-Dollar: jeder Punkt mal der letzte Wechselkurs bis zu diesem Tag (vor dem ersten
    // Kurs gilt der erste). Ohne Wechselkurse leer.
    fun inDollar(reihe: List<Pair<Long, Double>>, fx: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        if (fx.isEmpty()) return emptyList()
        var j = 0
        return reihe.map { (t, v) ->
            while (j + 1 < fx.size && fx[j + 1].first <= t) j++
            t to v * fx[j].second
        }
    }

    // Reihe auf 100 am Kauftag (letzter Punkt an diesem Tag oder davor, nach UTC-Tagen wie die Kerzen) bis zum Ende. null, wenn
    // sie erst deutlich nach dem Kauftag beginnt (toleranz Tage). Hoechstens maxPunkte Punkte, der letzte bleibt.
    fun normieren(reihe: List<Pair<Long, Double>>, kaufTag: Long, toleranzTage: Int = 7, maxPunkte: Int = 1200): List<Pair<Long, Double>>? {
        if (reihe.isEmpty()) return null
        val kaufMs = ms(kaufTag)
        var i = reihe.indexOfLast { Math.floorDiv(it.first, TAG_MS) <= kaufTag }
        if (i < 0) {
            if (Math.floorDiv(reihe.first().first, TAG_MS) - kaufTag > toleranzTage) return null
            i = 0
        }
        val basis = reihe[i].second
        if (basis <= 0 || !basis.isFinite()) return null
        val rest = reihe.subList(i + 1, reihe.size)
        if (rest.isEmpty()) return null
        val schritt = maxOf(1, rest.size / maxPunkte)
        val aus = ArrayList<Pair<Long, Double>>()
        aus += kaufMs to 100.0
        rest.forEachIndexed { n, p -> if (n % schritt == 0 || n == rest.size - 1) aus += p.first to p.second / basis * 100.0 }
        return aus
    }

    // Rendite (Bruchteil) einer normierten Reihe am Ende
    fun endRendite(norm: List<Pair<Long, Double>>?): Double? = norm?.lastOrNull()?.second?.let { it / 100.0 - 1.0 }
}
