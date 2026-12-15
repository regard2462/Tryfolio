package app.tryfolio.market

import app.tryfolio.engine.NportBestand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Abruf der vollstaendigen Bestandsliste eines US-Fonds bei der SEC (Rechenteil in engine/NportBestand.kt): Fondsliste, Feed der
// Serie, Meldung, dazu die Suche ueber den Namen. Alle Abrufe laufen ueber den Client der App: Er setzt fuer sec.gov die
// SEC-Kennung der App mit der eingetragenen Kontaktadresse (ohne Adresse kein Abruf) und merkt Ablehnungen nach 403 und 429
// (AbrufAblage). Je Fonds drei bis acht Abrufe, hoechstens fuenf je Sekunde; Ergebnisse bleiben
// im Arbeitsspeicher.
class NportAbruf(private val api: MarketApi, private val uhr: () -> Long = System::currentTimeMillis) {
    companion object {
        const val TAG_MS = 86_400_000L
        // Die Fondsliste hat rund 1,2 MB, eine Meldung grosser Fonds bis zu mehreren MB
        private const val MAX_LISTE = 6_000_000
        private const val MAX_MELDUNG = 24_000_000
        private const val MAX_FEED = 1_000_000
        private const val MAX_SUCHE = 2_000_000
    }

    private val sperre = Mutex()
    private var serien: Pair<Long, Map<String, NportBestand.Serie>>? = null
    private val bestaende = HashMap<String, Pair<Long, NportBestand.Ergebnis?>>()

    private suspend fun sec(adresse: String, max: Int): String? {
        if (AbrufAblage.gesperrt("q:sec")) return null
        delay(200)
        return runCatching { api.anfrage(adresse, mapOf("Accept" to "application/xml, application/json, text/xml;q=0.9, */*;q=0.5"), max = max) }
            .getOrElse { if (it is CancellationException) throw it else null }?.takeIf { it.ok }?.text
    }

    // Meldung aus dem Hauptdokument einer Einreichung (cik, Nummer mit Bindestrichen)
    private suspend fun dokument(cik: String, nummer: String): NportBestand.Ergebnis? =
        sec(NportBestand.dokumentAdresse(cik, nummer), MAX_MELDUNG)?.let(NportBestand::lesen)

    // Fonds ueber den Namen: Die Volltextsuche der SEC findet die Meldungen der Serie auch dort, wo die Fondsliste das Kuerzel nicht
    // fuehrt (Serien kleiner Anbieter in einem gemeinsamen Trust). Die juengste Meldung zaehlt nur, wenn der Name der Serie zum Namen
    // des Fonds passt; hoechstens drei Dokumente werden geprueft, zwei Suchen (ganzer Name, dann ohne ETF am Ende).
    private suspend fun ueberName(name: String): NportBestand.Ergebnis? {
        for (suche in NportBestand.suchnamen(name)) {
            val treffer = sec(NportBestand.volltextAdresse(suche), MAX_SUCHE)?.let(NportBestand::fundstellen).orEmpty()
            if (treffer.isEmpty()) continue
            for (f in treffer.take(3)) {
                val e = dokument(f.cik, f.nummer) ?: continue
                if (NportBestand.namePasst(name, e.fonds)) return e
            }
            return null
        }
        return null
    }

    // Vollstaendiger Bestand zu einem Kuerzel; null bei Kuerzel ohne US-Fonds, ohne Meldung oder ohne Antwort. Zuerst die Fondsliste
    // der SEC (Kuerzel zur Serie, Feed der Serie), fehlt das Kuerzel dort oder die Meldung, die Suche ueber den Namen des Fonds. Ein
    // Fehlschlag wird 30 Minuten gemerkt, ein Erfolg einen Tag.
    // Alles, auch das Lesen der Antworten (Fondsliste mit 1,2 MB, Meldung mit mehreren MB), laeuft auf Default: die Abfrage
    // kam aus der Oberflaeche, und die Antworten wurden auf dem Hauptfaden zerlegt.
    suspend fun bestand(symbol: String, name: String = ""): NportBestand.Ergebnis? = withContext(Dispatchers.Default) { sperre.withLock {
        val jetzt = uhr()
        val schluessel = symbol + "|" + name
        bestaende[schluessel]?.takeIf { jetzt - it.first < if (it.second == null) 1_800_000L else TAG_MS }?.let { return@withLock it.second }
        if (!NportBestand.usKuerzel(symbol)) { bestaende[schluessel] = jetzt to null; return@withLock null }
        val liste = serien?.takeIf { jetzt - it.first < TAG_MS }?.second
            ?: sec(NportBestand.LISTE_ADRESSE, MAX_LISTE)?.let(NportBestand::serien)?.takeIf { it.isNotEmpty() }?.also { serien = jetzt to it }
        val serie = liste?.let { NportBestand.serieZu(it, symbol) }
        var ergebnis = serie?.let { s ->
            sec(NportBestand.feedAdresse(s.serieId), MAX_FEED)?.let(NportBestand::neuesteMeldung)?.let { m -> dokument(s.cik, m.nummer) }
        }
        if (ergebnis == null && name.isNotBlank() && !AbrufAblage.gesperrt("q:sec")) ergebnis = ueberName(name)
        bestaende[schluessel] = jetzt to ergebnis
        ergebnis
    } }
}
