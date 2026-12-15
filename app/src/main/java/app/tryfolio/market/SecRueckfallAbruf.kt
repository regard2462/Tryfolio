package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Abrufe der Rueckfaelle hinter Yahoo (Rechenteil und Leser in SecRueckfall.kt). Alle Abrufe laufen ueber den Client der App:
// Er setzt fuer sec.gov die SEC-Kennung der App mit der eingetragenen Kontaktadresse (ohne Adresse kein Abruf), fuer die
// uebrigen Dienste die Browserkennung, und merkt Ablehnungen nach 403 und 429 (AbrufAblage): die
// Quelle antwortet dann bis zum Ende der Pause nicht. Antworten bleiben im Arbeitsspeicher, damit nichts doppelt geladen wird.
class SecRueckfallAbruf(private val api: MarketApi, private val uhr: () -> Long = System::currentTimeMillis) {
    companion object {
        const val TAG_MS = 86_400_000L
        const val HALTEN_MS = 12 * 3_600_000L
        // Datei der Kuerzelliste rund 0,5 MB, companyfacts je nach Firma bis zu mehreren MB
        private const val MAX_FAKTEN = 16_000_000
        private const val MAX_LISTE = 4_000_000
    }

    private val sperre = Mutex()
    private val faktenSperre = Mutex()
    private val nachrichtSperre = Mutex()
    private var liste: Pair<Long, List<SecRueckfall.Firma>>? = null
    private val fakten = HashMap<Long, Pair<Long, SecRueckfall.Fakten?>>()
    private val achtKStand = HashMap<Long, Pair<Long, List<SecRueckfall.AchtK>>>()
    private var coinTrend: Pair<Long, List<SecRueckfall.Coin>>? = null

    // Kuerzel der letzten Trendliste, die von CoinGecko stammen (fuer die Nennung an den Daten)
    @Volatile var coinTrendSymbole: Set<String> = emptySet()
    private var wikiTrend: Pair<Long, List<String>>? = null

    private suspend fun sec(adresse: String, max: Int, kopf: Map<String, String> = emptyMap()): String? {
        if (AbrufAblage.gesperrt("q:sec")) return null
        // Hoechstens fuenf Abrufe je Sekunde bei der SEC
        delay(200)
        return runCatching { api.anfrage(adresse, kopf, max = max) }.getOrElse { if (it is CancellationException) throw it else null }?.takeIf { it.ok }?.text
    }

    private suspend fun offen(adresse: String, max: Int = 2_000_000): String? =
        runCatching { api.anfrage(adresse, max = max) }.getOrElse { if (it is CancellationException) throw it else null }?.takeIf { it.ok }?.text

    // Kuerzelliste der SEC, einmal am Tag
    suspend fun firmen(): List<SecRueckfall.Firma> = sperre.withLock {
        val jetzt = uhr()
        liste?.takeIf { jetzt - it.first < TAG_MS }?.let { return@withLock it.second }
        val neu = sec(SecRueckfall.TICKER_ADRESSE, MAX_LISTE)?.let(SecRueckfall::firmen).orEmpty()
        if (neu.isNotEmpty()) liste = jetzt to neu
        neu.ifEmpty { liste?.second.orEmpty() }
    }

    // Kennzahlen aus den SEC-Abschluessen zu einem US-Kuerzel; null bei anderem Kuerzel, ohne Eintrag, ohne Abschluss oder ohne
    // Antwort. kurs: Kurs in US-Dollar.
    suspend fun rechnung(symbol: String, kurs: Double): SecRueckfall.Rechnung? {
        val firma = SecRueckfall.firmaZu(firmen(), symbol) ?: return null
        val jetzt = uhr()
        val f = faktenSperre.withLock {
            fakten[firma.cik]?.takeIf { jetzt - it.first < HALTEN_MS }?.second
                // [0.90] Eine Datei je Firma fuer alle Leser (FirmaFakten): Auszug statt der ganzen companyfacts
                ?: FirmaFakten.holen(firma.cik.toString(), jetzt) {
                    if (AbrufAblage.gesperrt("q:sec")) null else {
                        delay(200)
                        runCatching { api.anfrage(SecRueckfall.factsAdresse(firma.cik), max = MAX_FAKTEN) }.getOrElse { if (it is CancellationException) throw it else null }
                    }
                }.text?.let(SecRueckfall::fakten)?.also { fakten[firma.cik] = jetzt to it }
        } ?: return null
        return SecRueckfall.rechnen(f, kurs)
    }

    // Suche, wenn Yahoo nichts liefert: US-Firmen aus der Kuerzelliste, Krypto bei CoinGecko
    suspend fun suche(text: String): List<MarketApi.SearchHit> {
        val us = if (app.tryfolio.engine.Quellenwahl.erlaubt(app.tryfolio.engine.Quellenrang.Q.SEC)) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SecRueckfall.suche(firmen(), text) } else emptyList()
        val krypto: List<MarketApi.SearchHit> = if (AbrufAblage.gesperrt("q:coingecko") || !app.tryfolio.engine.Quellenwahl.erlaubt(app.tryfolio.engine.Quellenrang.Q.COINGECKO)) emptyList()
        else offen(SecRueckfall.COINGECKO_SUCHE + java.net.URLEncoder.encode(text.trim(), "UTF-8"))
            ?.let { SecRueckfall.coinTreffer(SecRueckfall.coinSuche(it)) }.orEmpty()
        return us + krypto
    }

    // Letzte 8-K-Einreichungen eines US-Werts als Nachrichten (Titel nach Sprache), neueste zuerst
    suspend fun achtK(symbol: String, deutsch: Boolean): List<MarketApi.NewsItem> {
        val firma = SecRueckfall.firmaZu(firmen(), symbol) ?: return emptyList()
        val jetzt = uhr()
        val l = nachrichtSperre.withLock {
            achtKStand[firma.cik]?.takeIf { jetzt - it.first < HALTEN_MS }?.second
                ?: sec(SecRueckfall.achtKAdresse(firma.cik), 1_500_000, mapOf("Accept" to "application/atom+xml, application/xml;q=0.9"))
                    ?.let { SecRueckfall.achtK(it) }?.also { achtKStand[firma.cik] = jetzt to it }
        }.orEmpty()
        return l.map { e ->
            MarketApi.NewsItem(
                SecRueckfallTexte.achtKTitel(deutsch, e.punkte), e.link, e.tag * TAG_MS + 12 * 3_600_000L, "", SecRueckfall.QUELLE_NAME,
            )
        }
    }

    // Kuerzel im Trend, wenn die Trendliste von Yahoo leer ist: Coins im Trend bei CoinGecko, dazu die meistgelesenen Firmenartikel
    // der Wikipedia (gestern, in der Sprache der Region), zugeordnet ueber die Kuerzelliste der SEC
    suspend fun trend(sprache: String): List<String> {
        val jetzt = uhr()
        val coins = nachrichtSperre.withLock {
            coinTrend?.takeIf { jetzt - it.first < HALTEN_MS / 4 }?.second
                ?: (if (AbrufAblage.gesperrt("q:coingecko")) null else offen(SecRueckfall.COINGECKO_TREND, 4_000_000))
                    ?.let(SecRueckfall::coinTrend)?.also { coinTrend = jetzt to it }
        }.orEmpty()
        val tag = Math.floorDiv(jetzt, TAG_MS) - 2
        val artikel = nachrichtSperre.withLock {
            wikiTrend?.takeIf { jetzt - it.first < HALTEN_MS }?.second
                ?: (if (AbrufAblage.gesperrt(MarketApi.WIKI_SPERRE)) null else offen(SecRueckfall.wikiTopAdresse(sprache, tag), 3_000_000))
                    ?.let(SecRueckfall::wikiTop)?.also { wikiTrend = jetzt to it }
        }.orEmpty()
        val aktien = if (artikel.isEmpty()) emptyList() else SecRueckfall.trendKuerzel(artikel, firmen())
        val krypto = coins.mapNotNull { SecRueckfall.coinSymbol(it) }.take(5)
        coinTrendSymbole = krypto.toSet()
        return (aktien + krypto).distinct()
    }
}

// Titel der 8-K-Nachrichten: "8-K-Meldung bei der SEC, Punkte 8.01 und 9.01"
object SecRueckfallTexte {
    // punkte: Text des Feeds ("items 8.01 and 9.01")
    fun achtKTitel(deutsch: Boolean, punkte: String): String {
        val nummern = Regex("\\d{1,2}\\.\\d{2}").findAll(punkte).map { it.value }.toList()
        val liste = when (nummern.size) {
            0 -> ""
            1 -> nummern[0]
            else -> nummern.dropLast(1).joinToString(", ") + (if (deutsch) " und " else " and ") + nummern.last()
        }
        return if (deutsch) "8-K-Meldung bei der SEC" + (if (liste.isEmpty()) "" else ", Punkte $liste")
        else "8-K filing with the SEC" + (if (liste.isEmpty()) "" else ", items $liste")
    }
}
