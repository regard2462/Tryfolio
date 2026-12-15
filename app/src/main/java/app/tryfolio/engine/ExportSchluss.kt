package app.tryfolio.engine

import app.tryfolio.data.Candle

// [0.83] Kursreihe des Exports: Schlusskurse bis zum letzten abgeschlossenen Handelstag, dahinter (wenn der Handel noch laeuft oder der
// Handelstag nicht abgeschlossen ist) der aktuelle Kurs als eigener Punkt. Der aktuelle Kurs ist kein Schlusskurs: er zaehlt nicht in
// "hoechster" und "tiefster Schlusskurs" und nicht als Hoch fuer den Abstand zum Jahreshoch.
object ExportSchluss {
    private const val TAG_MS = 86_400_000L

    // So lange gilt ein Kurs hoechstens als laufend: aelter kann er nicht der Stand eines noch nicht abgeschlossenen Handelstags sein
    private const val LAUFEND_MS = 18 * 3_600_000L

    // kerzen: alle Punkte der Reihe (der letzte ist der aktuelle Kurs, wenn letzterAktuell gilt)
    class Reihe(val kerzen: List<Candle>, val letzterAktuell: Boolean) {
        // Nur Schlusskurse: ohne den aktuellen Kurs
        val schluss: List<Candle> get() = if (letzterAktuell && kerzen.size > 1) kerzen.dropLast(1) else kerzen
    }

    // k: Tageskerzen (aelteste zuerst), kurs: aktueller Kurs in Handelswaehrung, ms: Boersenzeit des Kurses, zustand: Sitzungszustand der
    // Quelle (REGULAR, PRE, POST, CLOSED ...; leer = unbekannt), jetzt: Zeitpunkt des Exports.
    // Handelstag abgeschlossen (Schlusskurs): die Boerse meldet CLOSED oder POSTPOST, oder der Kurs ist aelter als 18 Stunden.
    // Nachboerse (POST): die regulaere Sitzung ist vorbei, ihr Schluss bleibt, der Nachboersenkurs kommt als aktueller Punkt dahinter.
    fun reihe(k: List<Candle>, kurs: Double?, ms: Long, zustand: String, jetzt: Long): Reihe {
        val letzte = k.lastOrNull() ?: return Reihe(k, false)
        if (kurs == null || !(kurs > 0.0) || ms <= 0L) return Reihe(k, false)
        val tagNeu = ms.floorDiv(TAG_MS)
        val tagLetzte = letzte.t.floorDiv(TAG_MS)
        if (tagNeu < tagLetzte) return Reihe(k, false)
        val z = zustand.uppercase()
        val veraltet = jetzt - ms > LAUFEND_MS
        val geschlossen = z == "CLOSED" || z == "POSTPOST" || veraltet
        val gleicherTag = tagNeu == tagLetzte
        if (kurs == letzte.close) return Reihe(k, gleicherTag && !geschlossen)
        if (gleicherTag && z == "POST" && !veraltet) return Reihe(k + letzte.copy(t = ms, close = kurs), true)
        val kerzen = if (gleicherTag) k.dropLast(1) + letzte.copy(close = kurs) else k + letzte.copy(t = ms, close = kurs)
        return Reihe(kerzen, !geschlossen)
    }

    // Hoechster und tiefster Schlusskurs mit Index in der Liste der Schlusskurse; null ohne Kurse
    class Spanne(val hoch: Double, val iHoch: Int, val tief: Double, val iTief: Int)

    fun spanne(schluss: List<Double>): Spanne? {
        if (schluss.isEmpty()) return null
        val hoch = schluss.max()
        val tief = schluss.min()
        return Spanne(hoch, schluss.indexOf(hoch), tief, schluss.indexOf(tief))
    }

    // Abstand des aktuellen Kurses zum hoechsten Schlusskurs als Anteil (negativ = darunter); null ohne Kurse
    fun abstandZumHoch(schluss: List<Double>, aktuell: Double): Double? {
        val hoch = schluss.maxOrNull()?.takeIf { it > 0.0 } ?: return null
        return if (aktuell > 0.0) aktuell / hoch - 1.0 else null
    }
}
