package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.engine.KursDatei
import app.tryfolio.plattform.SichereDatei
import java.io.File

// [0.86] Aufzeichnung der Tagesschlusskurse: Die App merkt sich für Werte im Depot und in der Merkliste die Schlusskurse, die sie
// selbst geladen hat, damit der Verlauf nach einem Ausfall der Quellen erhalten bleibt. Je Wert eine kleine Textdatei im Ordner
// "kursspur" (Tag und Schlusskurs je Zeile), neue Tage kommen bei jedem Laden eines Tagesverlaufs dazu.
//
// Regeln:
//  - Nur abgeschlossene Tage (vor dem heutigen UTC-Tag), nie ein laufender Tageskurs.
//  - Nur Kurse aus den Quellen der Kette. Was aus der eigenen Kursdatei, aus den Spotpreisen der EIA oder aus der Aufzeichnung
//    selbst stammt, wird nicht zurückgeschrieben. Werte mit eigener Kursdatei und Werte weiterer Börsen (Präfix) bleiben außen vor.
//  - Nie Kurse erfinden: keine Interpolation, Lücken bleiben Lücken. Beim Ergänzen gilt die Maßstabsprüfung der eigenen Kursdateien
//    (nach einem Split passt eine ältere Reihe nicht an, dann kommt nichts dazu).
//  - Grenzen: höchstens MAX_SYMBOLE Werte und MAX_TAGE Tage je Wert (die ältesten fallen zuerst weg). Wer nicht mehr im Depot und
//    in der Merkliste steht, wird nach 90 Tagen aufgeräumt (aufraeumen).
object Kursspur {
    const val ORDNER = "kursspur"
    const val MAX_SYMBOLE = 300
    const val MAX_TAGE = 1_830
    const val BEHALTEN_TAGE = 90

    private const val TAG = 86_400_000L

    // Quellen der Kette, deren Kurse nicht aufgezeichnet werden: die eigene Kursdatei und die Spotpreise der EIA (ein anderer Preis
    // als der Terminkontrakt des Kürzels)
    private val NICHT_AUFZEICHNEN = setOf(app.tryfolio.engine.Quellenrang.Q.EIGENE, app.tryfolio.engine.Quellenrang.Q.EIA, app.tryfolio.engine.Quellenrang.Q.PINKSHEET)

    private val sperre = Any()
    @Volatile private var ordner: File? = null
    private val zwischen = HashMap<String, List<Candle>>()

    // Welche Werte aufgezeichnet werden (Depot und Merkliste); die App setzt es beim Start. Standard: keine.
    @Volatile var erlaubt: (String) -> Boolean = { false }

    // Nur für Tests: Grenze der Werte und Zahl der Schreibvorgänge
    @Volatile internal var maxSymbole = MAX_SYMBOLE
    @Volatile internal var schreibungen = 0

    fun einrichten(dir: File?) {
        synchronized(sperre) { ordner = dir; zwischen.clear() }
    }

    // Nach dem Leeren in der Speicherverwaltung den Zwischenspeicher verwerfen
    fun neuLaden() {
        synchronized(sperre) { zwischen.clear() }
        Intradayspur.neuLaden()
    }

    private fun datei(dir: File, symbol: String) =
        File(dir, "spur-" + symbol.map { it.code.toString(16).padStart(2, '0') }.joinToString("") + ".txt")

    private fun symbolVon(f: File): String? {
        val hex = f.name.removePrefix("spur-").removeSuffix(".txt")
        if (hex.length % 2 != 0 || hex.isEmpty()) return null
        return runCatching { hex.chunked(2).map { it.toInt(16).toChar() }.joinToString("") }.getOrNull()
    }

    private fun dateien(dir: File): List<File> = dir.listFiles { f -> f.name.startsWith("spur-") && f.name.endsWith(".txt") }?.toList().orEmpty()

    private fun lesen(f: File): List<Candle> = runCatching {
        SichereDatei(f).lesen().decodeToString().split('\n').drop(1).mapNotNull { z ->
            val p = z.trim().split(';')
            if (p.size < 2) return@mapNotNull null
            val d = p[0].toLongOrNull() ?: return@mapNotNull null
            val c = p[1].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            Candle(d * TAG, c, c, c, c)
        }
    }.getOrDefault(emptyList())

    private fun schreiben(f: File, symbol: String, k: List<Candle>) {
        val b = StringBuilder("v1;").append(symbol).append('\n')
        for (c in k) b.append(Math.floorDiv(c.t, TAG)).append(';').append(c.close).append('\n')
        SichereDatei(f).schreiben(b.toString().encodeToByteArray())
        schreibungen++
    }

    // ------------------------------------------------------------ Reine Regeln

    // Neue Tageskurse zur gespeicherten Reihe: nur abgeschlossene Tage (vor heuteTag, Tage seit 1970) mit Schlusskurs über null.
    // Je Tag gilt der neue Kurs. Passt der Maßstab der alten Reihe nicht mehr (Aktiensplit), werden die älteren Tage mit dem
    // gemeinsamen Verhältnis umgerechnet. Sind die Verhältnisse uneinheitlich, bleibt nur die neue Reihe (alte Kurse werden nicht
    // geraten). Ohne gemeinsame Tage bleibt die alte Reihe, wie sie ist. Ergebnis aufsteigend, höchstens maxTage Tage.
    fun zusammen(alt: List<Candle>, neu: List<Candle>, heuteTag: Long, maxTage: Int = MAX_TAGE): List<Candle> {
        val frisch = LinkedHashMap<Long, Double>()
        for (c in neu.sortedBy { it.t }) {
            val d = Math.floorDiv(c.t, TAG)
            if (d >= heuteTag || !(c.close > 0) || !c.close.isFinite()) continue
            frisch[d] = c.close
        }
        val gespeichert = LinkedHashMap<Long, Double>()
        for (c in alt) gespeichert[Math.floorDiv(c.t, TAG)] = c.close
        if (frisch.isEmpty()) return gespeichert.entries.sortedBy { it.key }.takeLast(maxTage).map { Candle(it.key * TAG, it.value, it.value, it.value, it.value) }
        val verhaeltnis = frisch.mapNotNull { (d, c) -> gespeichert[d]?.let { it / c } }.sorted()
        var faktor = 1.0
        var alteBehalten = true
        if (verhaeltnis.isNotEmpty()) {
            val med = verhaeltnis[verhaeltnis.size / 2]
            val eng = verhaeltnis.all { kotlin.math.abs(it / med - 1.0) < 0.02 }
            when {
                // Gleicher Maßstab (Rundung und kleine Abweichungen der Quellen)
                kotlin.math.abs(med - 1.0) < 0.05 && eng -> faktor = 1.0
                // Einheitliches anderes Verhältnis bei mindestens drei gemeinsamen Tagen: Split, alte Tage umrechnen
                eng && verhaeltnis.size >= 3 -> faktor = 1.0 / med
                // Sonst widersprechen sich die Reihen: nur die neue bleibt
                else -> alteBehalten = false
            }
        }
        val aus = LinkedHashMap<Long, Double>()
        if (alteBehalten) for ((d, c) in gespeichert) aus[d] = if (faktor == 1.0) c else c * faktor
        for ((d, c) in frisch) aus[d] = c
        return aus.entries.sortedBy { it.key }.takeLast(maxTage).map { Candle(it.key * TAG, it.value, it.value, it.value, it.value) }
    }

    // ------------------------------------------------------------ Aufzeichnen und Lesen

    private fun gespeichertLesen(dir: File, symbol: String): List<Candle> {
        zwischen[symbol]?.let { return it }
        val k = lesen(datei(dir, symbol))
        if (zwischen.size >= 12) zwischen.clear()
        zwischen[symbol] = k
        return k
    }

    // Zeichnet die Tageskerzen eines Werts auf. quelle: Schlüssel der Quelle, die geantwortet hat (null: unbekannt, wird
    // aufgezeichnet). Leere Reihen, fremde Werte und Quellen ohne Aufzeichnung ändern nichts. Rückgabe: Zahl der neuen oder
    // geänderten Tage.
    fun aufzeichnen(symbol: String, kerzen: List<Candle>, interval: String, quelle: String?, jetzt: Long = System.currentTimeMillis()): Int {
        if (interval != "1d" || kerzen.isEmpty() || !erlaubt(symbol)) return 0
        if (KursQuellen.istExtern(symbol) || EigeneKurse.hat(symbol)) return 0
        if (quelle != null && quelle in NICHT_AUFZEICHNEN) return 0
        // Die EIA liefert Spotpreise für Kürzel, die Yahoo als Terminkontrakt führt: nur die Hauptquelle selbst zählt
        if (EiaSpotKurse.reihe(symbol) != null && quelle != app.tryfolio.engine.Quellenrang.Q.YAHOO) return 0
        synchronized(sperre) {
            val dir = ordner ?: return 0
            val alt = gespeichertLesen(dir, symbol)
            val neu = zusammen(alt, kerzen, Math.floorDiv(jetzt, TAG))
            val geaendert = neu.size != alt.size || neu.indices.any { neu[it].t != alt[it].t || kotlin.math.abs(neu[it].close - alt[it].close) > 1e-9 * alt[it].close }
            if (!geaendert) return 0
            if (!datei(dir, symbol).exists()) begrenzen(dir)
            if (runCatching { schreiben(datei(dir, symbol), symbol, neu) }.isFailure) return 0
            zwischen[symbol] = neu
            val vorher = alt.associate { Math.floorDiv(it.t, TAG) to it.close }
            return neu.count { c -> vorher[Math.floorDiv(c.t, TAG)]?.let { kotlin.math.abs(it - c.close) > 1e-9 * it } != false }
        }
    }

    // Höchstens maxSymbole Werte: Vor einem neuen Wert fällt der am längsten nicht geänderte weg
    private fun begrenzen(dir: File) {
        val d = dateien(dir)
        if (d.size < maxSymbole) return
        for (f in d.sortedBy { it.lastModified() }.take(d.size - maxSymbole + 1)) {
            runCatching { f.delete() }
            symbolVon(f)?.let { zwischen.remove(it) }
        }
    }

    fun hat(symbol: String): Boolean = synchronized(sperre) { ordner?.let { datei(it, symbol).exists() } == true }

    // Gespeicherte Schlusskurse eines Werts, älteste zuerst; leer ohne Aufzeichnung
    fun reihe(symbol: String): List<Candle> = synchronized(sperre) {
        val dir = ordner ?: return emptyList()
        if (!datei(dir, symbol).exists()) return emptyList()
        gespeichertLesen(dir, symbol)
    }

    // Lücken einer Kursreihe mit aufgezeichneten Schlusskursen füllen (Tage, Wochen, Monate wie bei den eigenen Kursdateien), im
    // Fenster von abMs bis bisMs. Ohne Aufzeichnung, bei fremden Werten oder nicht passendem Maßstab bleibt die Reihe, wie sie ist.
    fun ergaenzt(symbol: String, s: Series, abMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE || KursQuellen.istExtern(symbol) || !erlaubt(symbol)) return s
        val spur = reihe(symbol).takeIf { it.isNotEmpty() } ?: return s
        val neu = KursDatei.ergaenzenMitAbstand(s.candles, spur, abMs, bisMs, interval)
        return if (neu === s.candles) s else s.copy(candles = neu)
    }

    // Wie ergaenzt, mit dem Fenster eines Zeitraums der Wertpapierseite
    fun ergaenzt(symbol: String, s: Series, range: String, interval: String, jetzt: Long = System.currentTimeMillis()): Series {
        val ab = when (range) {
            "max" -> 0L
            "ytd" -> (KursDatei.tageSeit1970(KursDatei.datumAusTagen(Math.floorDiv(jetzt, TAG)).first, 1, 1) ?: 0L) * TAG
            else -> jetzt - Kursarchiv.tage(range) * TAG
        }
        return ergaenzt(symbol, s, ab, jetzt, interval)
    }

    // ------------------------------------------------------------ Aufräumen

    // Löscht Aufzeichnungen von Werten, die weder im Depot noch in der Merkliste stehen und seit BEHALTEN_TAGE Tagen nicht mehr
    // geändert wurden. Rückgabe: Zahl der gelöschten Werte.
    fun aufraeumen(behalten: Set<String>, jetzt: Long = System.currentTimeMillis()): Int = synchronized(sperre) {
        val dir = ordner ?: return 0
        var n = 0
        for (f in dateien(dir)) {
            val s = symbolVon(f) ?: continue
            if (s in behalten || jetzt - f.lastModified() < BEHALTEN_TAGE * TAG) continue
            if (runCatching { f.delete() }.getOrDefault(false)) { zwischen.remove(s); n++ }
        }
        n
    }
}
