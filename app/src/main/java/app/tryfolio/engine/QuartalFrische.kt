package app.tryfolio.engine

import app.tryfolio.market.MarketApi

// Wie alt ein Quartal beim Datenanbieter ist. Quartalsdaten, die mehr als MAX_TAGE Tage zurueckliegen (ASR Nederland: "4. Quartal 2017"),
// zaehlen nicht als "im Quartal": weder im Block "Was zuletzt passiert ist" noch in Waage, Kennzahlen und Vergleich. Zentral im Profil
// (MarketApi) werden dann die Veraenderungen zum Vorjahresquartal auf 0 (= unbekannt) gesetzt.
object QuartalFrische {
    // Quartal plus Meldefrist plus Puffer
    const val MAX_TAGE = 200L

    private const val TAG_MS = 86_400_000L
    private val NR = Regex("^(\\d)Q(\\d{4})$")

    // Letzter Tag des Quartals als Tag seit 1970. endeMs: Ende laut Anbieter (0 = unbekannt), sonst die Bezeichnung
    // ("3Q2025" als Kalenderquartal, "2025-09-30" oder "2025-09" als Datum); null, wenn sie unlesbar ist
    internal fun endeTag(label: String, endeMs: Long = 0L): Long? {
        if (endeMs > 0L) return endeMs.floorDiv(TAG_MS)
        val s = label.trim()
        fun vorErstem(jahr: Int, monat: Int): Long? {
            val ny = if (monat == 12) jahr + 1 else jahr
            val nm = if (monat == 12) 1 else monat + 1
            return ExportAktuell.tagAusIso(ny.toString() + "-" + nm.toString().padStart(2, '0') + "-01")?.minus(1L)
        }
        NR.find(s)?.let { m ->
            val q = m.groupValues[1].toInt()
            if (q in 1..4) return vorErstem(m.groupValues[2].toInt(), q * 3)
            return null
        }
        if (s.length >= 10) ExportAktuell.tagAusIso(s)?.let { return it }
        if (s.length == 7 && s[4] == '-') {
            val y = s.substring(0, 4).toIntOrNull() ?: return null
            val mo = s.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
            return vorErstem(y, mo)
        }
        return null
    }

    // Alter in Tagen; null, wenn das Quartal sein Ende nicht nennt
    fun alterTage(label: String, endeMs: Long, jetztMs: Long): Long? =
        endeTag(label, endeMs)?.let { jetztMs.floorDiv(TAG_MS) - it }

    fun veraltet(q: MarketApi.FinPeriod?, jetztMs: Long): Boolean =
        q != null && (alterTage(q.label, q.endDate, jetztMs) ?: return false) > MAX_TAGE

    // Ende des juengsten Quartals laut Anbieter (ms, 0 = unbekannt) liegt mehr als MAX_TAGE zurueck
    fun veraltetMs(endeMs: Long, jetztMs: Long): Boolean = endeMs > 0L && jetztMs.floorDiv(TAG_MS) - endeMs.floorDiv(TAG_MS) > MAX_TAGE

    // Das juengste Quartal der Reihe ist zu alt; eine leere oder unlesbare Reihe gilt nicht als veraltet (kein Beleg)
    fun veraltetReihe(quartale: List<MarketApi.FinPeriod>, jetztMs: Long): Boolean =
        veraltet(ExportAktuell.juengstesQuartal(quartale), jetztMs)
}
