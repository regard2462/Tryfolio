package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.plattform.SichereDatei
import java.io.File

// [0.87] Aufzeichnung der Intraday-Kerzen (Chart 1T, 5T, 1M): Wie die Tagesschlusskurse (Kursspur) schreibt die App die Kerzen mit, die
// sie selbst geladen hat, damit der Verlauf bei einem Ausfall der Quelle oder bei Lücken in der Antwort erhalten bleibt. Je Wert und
// Abstand eine kleine Textdatei im Ordner der Kursspur (Namensanfang "intra-"), die Speicherverwaltung zählt sie zur Aufzeichnung.
//
// Regeln:
//  - Nur abgeschlossene Kerzen (Beginn plus Abstand liegt vor jetzt), nie die laufende. Nur Antworten mit vor- und nachbörslichem
//    Handel (die Charts der Wertpapierseite), nur Werte in Depot und Merkliste, nur Quellen der Kette (wie bei der Kursspur).
//  - Begrenzt: höchstens MAX_TAGE Handelstage (Tage mit Kerzen) und MAX_KERZEN Kerzen je Datei, höchstens MAX_DATEIEN Dateien
//    (die am längsten nicht geänderte fällt zuerst weg). Wer nicht mehr im Depot und in der Merkliste steht, wird nach BEHALTEN_TAGE
//    Tagen aufgeräumt.
//  - Nie Kurse erfinden: Gefüllt wird nur mit gespeicherten Kerzen zu Zeitpunkten, die in der frischen Antwort fehlen, innerhalb eines
//    Handelstags (kurze Lücke zwischen zwei frischen Kerzen) oder an einem ganzen fehlenden Tag zwischen frischen Tagen. Eine Kerze
//    am Rand der Antwort, über Nacht oder am Wochenende kommt nie dazu. Passt der Maßstab nicht (Aktiensplit), bleibt die Antwort, wie sie ist.
//  - Fehlt die frische Antwort ganz, ersetzen die gespeicherten Kerzen nur die Mehrtageszeiträume (5T, 1M) und nur, wenn die letzte Kerze
//    höchstens ALTER_MAX_TAGE Tage alt ist. Der Tageschart bleibt dem gespeicherten Stand der Seite überlassen (mit Datum).
object Intradayspur {
    const val MAX_TAGE = 10
    const val MAX_KERZEN = 6_000
    const val MAX_DATEIEN = 150
    const val BEHALTEN_TAGE = 30
    const val ALTER_MAX_TAGE = 3
    // Längste Lücke zwischen zwei frischen Kerzen, die als Lücke innerhalb eines Handelstags gilt (Nacht und Wochenende sind länger)
    const val LUECKE_MAX_MS = 6 * 3_600_000L
    // Mindestabstand zwischen zwei Schreibvorgängen je Datei (der Arbeitsspeicher ist sofort aktuell)
    const val SCHREIB_PAUSE_MS = 3 * 60_000L

    private const val TAG = 86_400_000L

    private val ABSTAENDE = mapOf("1m" to 60_000L, "2m" to 120_000L, "5m" to 300_000L, "15m" to 900_000L, "30m" to 1_800_000L, "60m" to 3_600_000L, "1h" to 3_600_000L)

    private val NICHT_AUFZEICHNEN = setOf(app.tryfolio.engine.Quellenrang.Q.EIGENE, app.tryfolio.engine.Quellenrang.Q.EIA, app.tryfolio.engine.Quellenrang.Q.PINKSHEET)

    private val sperre = Any()
    @Volatile private var ordner: File? = null
    private val zwischen = HashMap<String, List<Candle>>()
    private val letzteSchreibung = HashMap<String, Long>()
    private val offen = HashSet<String>()

    // Nur für Tests: Grenze der Dateien und Zahl der Schreibvorgänge; Pause 0 schreibt jedes Mal
    @Volatile internal var maxDateien = MAX_DATEIEN
    @Volatile internal var schreibungen = 0
    @Volatile internal var schreibPause = SCHREIB_PAUSE_MS

    fun einrichten(dir: File?) {
        synchronized(sperre) { ordner = dir; zwischen.clear(); letzteSchreibung.clear(); offen.clear() }
    }

    // Nach dem Leeren in der Speicherverwaltung den Zwischenspeicher verwerfen
    fun neuLaden() {
        synchronized(sperre) { zwischen.clear(); letzteSchreibung.clear(); offen.clear() }
    }

    fun abstandMs(interval: String): Long? = ABSTAENDE[interval]

    private fun schluessel(symbol: String, interval: String) = "$symbol|$interval"

    private fun datei(dir: File, symbol: String, interval: String) =
        File(dir, "intra-" + symbol.map { it.code.toString(16).padStart(2, '0') }.joinToString("") + "-" + interval + ".txt")

    private fun dateien(dir: File): List<File> = dir.listFiles { f -> f.name.startsWith("intra-") && f.name.endsWith(".txt") }?.toList().orEmpty()

    private fun symbolVon(f: File): Pair<String, String>? {
        val teile = f.name.removePrefix("intra-").removeSuffix(".txt").split('-')
        if (teile.size != 2 || teile[0].isEmpty() || teile[0].length % 2 != 0) return null
        val s = runCatching { teile[0].chunked(2).map { it.toInt(16).toChar() }.joinToString("") }.getOrNull() ?: return null
        return s to teile[1]
    }

    private fun lesen(f: File): List<Candle> = runCatching {
        SichereDatei(f).lesen().decodeToString().split('\n').drop(1).mapNotNull { z ->
            val p = z.trim().split(';')
            if (p.size < 6) return@mapNotNull null
            val t = p[0].toLongOrNull() ?: return@mapNotNull null
            val c = p[4].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            Candle(t * 1000L, p[1].toDoubleOrNull() ?: c, p[2].toDoubleOrNull() ?: c, p[3].toDoubleOrNull() ?: c, c, p[5].toDoubleOrNull() ?: 0.0)
        }
    }.getOrDefault(emptyList())

    private fun schreiben(f: File, symbol: String, interval: String, k: List<Candle>) {
        val b = StringBuilder("v1;").append(symbol).append(';').append(interval).append('\n')
        for (c in k) b.append(c.t / 1000L).append(';').append(c.open).append(';').append(c.high).append(';').append(c.low).append(';')
            .append(c.close).append(';').append(c.volume).append('\n')
        SichereDatei(f).schreiben(b.toString().encodeToByteArray())
        schreibungen++
    }

    // ------------------------------------------------------------ Reine Regeln

    private fun gueltig(c: Candle) = c.close.isFinite() && c.close > 0 && c.t > 0

    // Mittleres Verhältnis alt zu neu über gemeinsame Zeitpunkte; null ohne gemeinsame Zeitpunkte
    private fun verhaeltnis(alt: Map<Long, Candle>, neu: List<Candle>): Double? {
        val v = neu.mapNotNull { n -> alt[n.t]?.let { it.close / n.close } }.sorted()
        return if (v.isEmpty()) null else v[v.size / 2]
    }

    // Neue Kerzen zur gespeicherten Reihe: nur abgeschlossene Kerzen mit Schlusskurs über null; je Zeitpunkt gilt die neue. Passt der
    // Maßstab der alten Reihe nicht (Aktiensplit: gemeinsame Zeitpunkte um mehr als 5 % verschoben, ohne gemeinsame Zeitpunkte ein
    // Sprung über 25 % zwischen letzter alter und erster neuer Kerze), bleibt nur die neue Reihe. Ergebnis aufsteigend, höchstens
    // maxTage Tage mit Kerzen und maxKerzen Kerzen (die ältesten fallen zuerst weg).
    fun zusammen(alt: List<Candle>, neu: List<Candle>, abstandMs: Long, jetzt: Long, maxTage: Int = MAX_TAGE, maxKerzen: Int = MAX_KERZEN): List<Candle> {
        val frisch = neu.filter { gueltig(it) && it.t + abstandMs <= jetzt }.sortedBy { it.t }
            .map { Candle(it.t, it.open.takeIf { v -> v > 0 && v.isFinite() } ?: it.close, it.high.takeIf { v -> v > 0 && v.isFinite() } ?: it.close,
                it.low.takeIf { v -> v > 0 && v.isFinite() } ?: it.close, it.close, it.volume.takeIf { v -> v >= 0 && v.isFinite() } ?: 0.0) }
        val gespeichert = LinkedHashMap<Long, Candle>()
        for (c in alt) if (gueltig(c)) gespeichert[c.t] = c
        var behalten = gespeichert.isNotEmpty() && frisch.isNotEmpty()
        if (behalten) {
            val v = verhaeltnis(gespeichert, frisch)
            behalten = if (v != null) kotlin.math.abs(v - 1.0) < 0.05
            else {
                val letzteAlt = gespeichert.values.maxByOrNull { it.t }!!
                val ersteNeu = frisch.first()
                if (ersteNeu.t < letzteAlt.t) false else kotlin.math.abs(ersteNeu.close / letzteAlt.close - 1.0) < 0.25
            }
        }
        val aus = LinkedHashMap<Long, Candle>()
        if (behalten || frisch.isEmpty()) aus.putAll(gespeichert)
        for (c in frisch) aus[c.t] = c
        val sortiert = aus.values.sortedBy { it.t }
        val tage = sortiert.map { Math.floorDiv(it.t, TAG) }.distinct().takeLast(maxTage).toSet()
        return sortiert.filter { Math.floorDiv(it.t, TAG) in tage }.takeLast(maxKerzen)
    }

    // Lücken der frischen Antwort mit gespeicherten Kerzen füllen. Gefüllt wird nur, wenn der Zeitpunkt auf dem Raster der frischen Kerzen
    // liegt und entweder zwei frische Kerzen höchstens LUECKE_MAX_MS auseinanderliegen (Lücke innerhalb eines Handelstags) oder der ganze
    // UTC-Tag in der Antwort fehlt und zwischen zwei frischen Tagen liegt. Ohne gemeinsame Zeitpunkte oder bei anderem Maßstab bleibt die
    // Antwort. Ohne Änderung kommt dieselbe Liste zurück.
    fun fuellen(frisch: List<Candle>, archiv: List<Candle>, abstandMs: Long): List<Candle> {
        if (frisch.size < 2 || archiv.isEmpty() || abstandMs <= 0) return frisch
        val f = frisch.sortedBy { it.t }
        val ft = f.map { it.t }
        val von = ft.first()
        val bis = ft.last()
        val vorhanden = ft.toHashSet()
        val gemeinsam = archiv.associateBy { it.t }
        val v = verhaeltnis(gemeinsam, f) ?: return frisch
        if (kotlin.math.abs(v - 1.0) >= 0.05) return frisch
        val frischeTage = ft.map { Math.floorDiv(it, TAG) }.toHashSet()
        val raster = Math.floorMod(von, abstandMs)
        val dazu = ArrayList<Candle>()
        for (c in archiv) {
            if (c.t <= von || c.t >= bis || c.t in vorhanden || !gueltig(c)) continue
            if (Math.floorMod(c.t, abstandMs) != raster) continue
            // Nachbarn in der frischen Antwort (Suche nach der ersten Kerze hinter c)
            var lo = 0
            var hi = ft.size - 1
            while (lo < hi) { val m = (lo + hi) ushr 1; if (ft[m] > c.t) hi = m else lo = m + 1 }
            val danach = ft[lo]
            val davor = ft[lo - 1]
            val imTag = danach - davor <= LUECKE_MAX_MS
            val ganzerTag = Math.floorDiv(c.t, TAG) !in frischeTage
            if (imTag || ganzerTag) dazu.add(c)
        }
        if (dazu.isEmpty()) return frisch
        return (f + dazu).sortedBy { it.t }
    }

    // Fenster eines Zeitraums im Archiv, wenn die frische Antwort ganz fehlt: nur 5d (die letzten fünf Tage mit Kerzen) und 1mo (alles
    // aus dem letzten Monat); leer beim Tageschart, bei alten Kerzen (letzte älter als ALTER_MAX_TAGE Tage) oder ohne Archiv.
    fun ersatz(archiv: List<Candle>, yahooRange: String, jetzt: Long): List<Candle> {
        if (archiv.isEmpty() || yahooRange !in setOf("5d", "1mo")) return emptyList()
        val k = archiv.sortedBy { it.t }
        if (jetzt - k.last().t > ALTER_MAX_TAGE * TAG) return emptyList()
        return if (yahooRange == "5d") {
            val tage = k.map { Math.floorDiv(it.t, TAG) }.distinct().takeLast(5).toSet()
            k.filter { Math.floorDiv(it.t, TAG) in tage }
        } else k.filter { jetzt - it.t <= 31 * TAG }
    }

    // ------------------------------------------------------------ Aufzeichnen und Lesen

    private fun gespeichertLesen(dir: File, symbol: String, interval: String): List<Candle> {
        val s = schluessel(symbol, interval)
        zwischen[s]?.let { return it }
        val k = lesen(datei(dir, symbol, interval))
        if (zwischen.size >= 12) zwischen.clear()
        zwischen[s] = k
        return k
    }

    // Zeichnet die Kerzen eines Werts auf. quelle: Schlüssel der Quelle, die geantwortet hat (null: unbekannt, wird aufgezeichnet).
    // Fremde Werte, Quellen ohne Aufzeichnung und Tagesabstände ändern nichts. Rückgabe: Zahl der neuen oder geänderten Kerzen.
    fun aufzeichnen(symbol: String, kerzen: List<Candle>, interval: String, quelle: String?, jetzt: Long = System.currentTimeMillis()): Int {
        val abstand = ABSTAENDE[interval] ?: return 0
        if (kerzen.isEmpty() || !Kursspur.erlaubt(symbol) || KursQuellen.istExtern(symbol)) return 0
        if (quelle != null && quelle in NICHT_AUFZEICHNEN) return 0
        synchronized(sperre) {
            val dir = ordner ?: return 0
            val alt = gespeichertLesen(dir, symbol, interval)
            val neu = zusammen(alt, kerzen, abstand, jetzt)
            val vorher = alt.associateBy { it.t }
            val geaendert = neu.count { c -> vorher[c.t]?.let { kotlin.math.abs(it.close - c.close) > 1e-9 * it.close || it.high != c.high || it.low != c.low } != false }
            if (geaendert == 0 && neu.size == alt.size) return 0
            val f = datei(dir, symbol, interval)
            if (!f.exists()) begrenzen(dir)
            zwischen[schluessel(symbol, interval)] = neu
            val s = schluessel(symbol, interval)
            // Die erste Datei sofort, danach höchstens alle SCHREIB_PAUSE_MS (der Chart ruft den Tag jede Minute ab)
            if (!f.exists() || jetzt - (letzteSchreibung[s] ?: 0L) >= schreibPause) {
                if (runCatching { schreiben(f, symbol, interval, neu) }.isFailure) return 0
                letzteSchreibung[s] = jetzt
                offen.remove(s)
            } else offen.add(s)
            return geaendert
        }
    }

    // Schreibt zurückgehaltene Stände (beim Verlassen der App)
    fun sichern() {
        synchronized(sperre) {
            val dir = ordner ?: return
            for (s in offen.toList()) {
                val k = zwischen[s] ?: continue
                val (symbol, interval) = s.substringBeforeLast('|') to s.substringAfterLast('|')
                if (k.isNotEmpty() && runCatching { schreiben(datei(dir, symbol, interval), symbol, interval, k) }.isSuccess) offen.remove(s)
            }
        }
    }

    // Höchstens maxDateien Dateien: Vor einer neuen fällt die am längsten nicht geänderte weg
    private fun begrenzen(dir: File) {
        val d = dateien(dir)
        if (d.size < maxDateien) return
        for (f in d.sortedBy { it.lastModified() }.take(d.size - maxDateien + 1)) {
            runCatching { f.delete() }
            symbolVon(f)?.let { (s, i) -> zwischen.remove(schluessel(s, i)) }
        }
    }

    // Gespeicherte Kerzen eines Werts mit Abstand, älteste zuerst; leer ohne Aufzeichnung
    fun reihe(symbol: String, interval: String): List<Candle> = synchronized(sperre) {
        val dir = ordner ?: return emptyList()
        zwischen[schluessel(symbol, interval)] ?: run {
            if (!datei(dir, symbol, interval).exists()) return emptyList()
            gespeichertLesen(dir, symbol, interval)
        }
    }

    fun hat(symbol: String, interval: String): Boolean = reihe(symbol, interval).isNotEmpty()

    // Antwort der Kursabfrage mit der Aufzeichnung ergänzen (siehe fuellen und ersatz). Ohne Aufzeichnung, bei fremden Werten oder
    // anderem Abstand bleibt die Serie, wie sie ist.
    fun ergaenzt(symbol: String, s: Series, yahooRange: String, interval: String, jetzt: Long = System.currentTimeMillis()): Series {
        val abstand = ABSTAENDE[interval] ?: return s
        if (KursQuellen.istExtern(symbol) || !Kursspur.erlaubt(symbol)) return s
        val archiv = reihe(symbol, interval).takeIf { it.isNotEmpty() } ?: return s
        if (s.candles.isEmpty()) {
            val e = ersatz(archiv, yahooRange, jetzt)
            return if (e.isEmpty()) s else s.copy(candles = e)
        }
        val neu = fuellen(s.candles, archiv, abstand)
        return if (neu === s.candles) s else s.copy(candles = neu)
    }

    // ------------------------------------------------------------ Aufräumen

    // Löscht Aufzeichnungen von Werten, die weder im Depot noch in der Merkliste stehen und seit BEHALTEN_TAGE Tagen nicht mehr
    // geändert wurden. Rückgabe: Zahl der gelöschten Dateien.
    fun aufraeumen(behalten: Set<String>, jetzt: Long = System.currentTimeMillis()): Int = synchronized(sperre) {
        val dir = ordner ?: return 0
        var n = 0
        for (f in dateien(dir)) {
            val (s, i) = symbolVon(f) ?: continue
            if (s in behalten || jetzt - f.lastModified() < BEHALTEN_TAGE * TAG) continue
            if (runCatching { f.delete() }.getOrDefault(false)) { zwischen.remove(schluessel(s, i)); n++ }
        }
        n
    }
}
