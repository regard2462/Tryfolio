package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits

// [0.73] Geordnete Liste von Quellen fuer dieselben Werte: Jede Quelle wiederholt ihre Abrufe selbst (MoexQuelle: drei
// Versuche); liefert sie danach nichts, kommt die naechste an die Reihe. Eine leere Antwort gilt als Ausfall. Der zuletzt
// gueltige Stand bleibt in der Quelle selbst erhalten (Quote.marketTime nennt seine Zeit), die Kette zeichnet nur auf, welche
// Quelle zuletzt geantwortet hat. Neue Quellen fuer dasselbe Praefix kommen einfach hinter die vorhandenen.
// [0.81] schluessel: Quellenschluessel je Stufe (engine/Quellenrang), art: Datenart fuer den Stand "zuletzt geantwortet" der Seite
// Datenquellen. Ohne Angabe (Tests, Praefixquellen) wird nichts eingetragen.
class KursQuellenKette(
    private val quellen: List<KursQuelle>,
    private val schluessel: List<List<String>> = emptyList(),
    private val art: app.tryfolio.engine.Quellenrang.Datenart? = null,
) : KursQuelle {
    init {
        require(quellen.isNotEmpty()) { "Eine Kette braucht mindestens eine Quelle" }
        require(quellen.map { it.praefix }.distinct().size == 1) { "Alle Quellen einer Kette tragen dasselbe Praefix" }
    }

    override val praefix: String = quellen.first().praefix
    override val waehrung: String = quellen.first().waehrung

    // Index der Quelle, die zuletzt geantwortet hat (0 = erste)
    @Volatile var zuletztAntwortete: Int = 0
        private set

    // Schluessel der Quelle, die zuletzt geantwortet hat; null, solange keine geantwortet hat oder die Kette keine Schluessel kennt
    @Volatile var zuletztSchluessel: String? = null
        private set

    // Schluessel der Stufen in der Reihenfolge der Kette
    val stufen: List<List<String>> get() = schluessel

    // gefunden: der Schluessel der Stufe, die geliefert hat (null bei einer Stufe mit mehreren Anbietern); so merkt sich der Abruf von
    // Kerzen je Kuerzel die tatsaechliche Quelle (Runde 9b, Bildexport des Charts)
    private suspend fun <T> erste(
        daten: app.tryfolio.engine.Quellenrang.Datenart?, leer: (T) -> Boolean, gefunden: ((String?) -> Unit)? = null, abruf: suspend (KursQuelle) -> T,
    ): T? {
        quellen.forEachIndexed { i, q ->
            // Ein Abbruch (Seite verlassen) fragt die naechste Quelle nicht mehr
            val r = try { abruf(q) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } ?: return@forEachIndexed
            if (!leer(r)) {
                zuletztAntwortete = i
                val ks = schluessel.getOrNull(i)
                // Mehrere Schluessel in einer Stufe (Kraken, Binance): die Stufe selbst traegt den Anbieter ein
                if (ks != null && ks.size == 1) { zuletztSchluessel = ks[0]; (daten ?: art)?.let { a -> app.tryfolio.engine.Quellenstand.geantwortet(a, ks[0]) } }
                if (ks != null) gefunden?.invoke(ks.singleOrNull())
                return r
            }
        }
        return null
    }

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> =
        erste<Map<String, Quote>>(app.tryfolio.engine.Quellenrang.Datenart.KURS, { it.isEmpty() }) { it.kurse(kennungen) }.orEmpty()

    // Kerzen mit Minuten oder Stunden gelten als Intraday, alles andere als Tageskerzen
    private fun kerzenArt(interval: String) =
        if (interval.endsWith("m") || interval.endsWith("h")) app.tryfolio.engine.Quellenrang.Datenart.HISTORIE_INTRADAY else app.tryfolio.engine.Quellenrang.Datenart.HISTORIE_TAGE

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series =
        erste<Series>(kerzenArt(interval), { it.candles.isEmpty() }, { k -> app.tryfolio.engine.Runde9bLogik.verlaufQuelleMerken(kennung, kerzenArt(interval), k) }) { it.kerzen(kennung, range, interval) } ?: Series(emptyList())

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series =
        erste<Series>(kerzenArt(interval), { it.candles.isEmpty() }, { k -> app.tryfolio.engine.Runde9bLogik.verlaufQuelleMerken(kennung, kerzenArt(interval), k) }) { it.kerzenZwischen(kennung, vonMs, bisMs, interval) } ?: Series(emptyList())

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> =
        erste<List<MarketApi.DividendEvent>>(app.tryfolio.engine.Quellenrang.Datenart.DIVIDENDEN, { it.isEmpty() }) { it.dividenden(kennung) }.orEmpty()

    override suspend fun splits(kennung: String): List<Splits.Split> =
        erste<List<Splits.Split>>(app.tryfolio.engine.Quellenrang.Datenart.SPLITS, { it.isEmpty() }) { it.splits(kennung) }.orEmpty()

    // Treffer aller Quellen, doppelte Kuerzel einmal
    override suspend fun suche(text: String): List<MarketApi.SearchHit> =
        quellen.flatMap { q -> runCatching { q.suche(text) }.getOrDefault(emptyList()) }.distinctBy { it.symbol }

    override val antwortetNicht: Boolean get() = quellen.all { it.antwortetNicht }

    override suspend fun wechselkurse(): Map<String, Double> =
        erste<Map<String, Double>>(app.tryfolio.engine.Quellenrang.Datenart.KURS, { it.isEmpty() }) { it.wechselkurse() }.orEmpty()
}


// [0.81] Schalter vor jeder Quelle der Kette: eine abgeschaltete Quelle (Nutzer oder Quellenbuendel) wird uebersprungen, ohne
// zu fragen. kanonisch: Die Quelle bekommt das kanonische Symbol (Frankfurter Alias .F wird zu .DE), Antworten laufen unter dem
// angefragten Symbol zurueck. Zu den Stufen gehoert mehr als ein Schluessel, wenn eine Quelle mehrere Anbieter fuehrt.
class Schaltbar(private val schluessel: List<String>, private val innen: KursQuelle, private val kanonisch: Boolean = true) : KursQuelle {
    override val praefix: String = innen.praefix
    override val waehrung: String = innen.waehrung
    override val antwortetNicht: Boolean get() = innen.antwortetNicht

    private fun an() = schluessel.any { app.tryfolio.engine.Quellenwahl.erlaubt(it) }
    private fun k(s: String) = if (kanonisch) Symbolabbild.kanonisch(s) else s

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
        if (!an()) return emptyMap()
        val abbild = kennungen.associateWith { k(it) }
        if (abbild.all { (a, b) -> a == b }) return innen.kurse(kennungen)
        val r = innen.kurse(abbild.values.distinct())
        return abbild.mapNotNull { (a, b) -> r[b]?.let { q -> a to (if (a == b) q else q.copy(symbol = a)) } }.toMap()
    }

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series =
        if (an()) innen.kerzen(k(kennung), range, interval) else Series(emptyList())

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series =
        if (an()) innen.kerzenZwischen(k(kennung), vonMs, bisMs, interval) else Series(emptyList())

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = if (an()) innen.dividenden(k(kennung)) else emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = if (an()) innen.splits(k(kennung)) else emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = if (an()) innen.suche(text) else emptyList()

    override suspend fun wechselkurse(): Map<String, Double> = if (an()) innen.wechselkurse() else emptyMap()
}
