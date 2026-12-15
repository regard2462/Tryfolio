package app.tryfolio

import app.tryfolio.engine.Branchenphase
import app.tryfolio.engine.Fruehindikator
import app.tryfolio.engine.Kaufkraft
import app.tryfolio.engine.Makroregime
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.YearMonth
import java.time.ZoneOffset

// Makro-Regime (0.86) fuer die Zeile bei der Branchenphase. Regionen mit Wachstums- und Inflationsreihe: USA (Fruehindikator USA und
// US-Verbraucherpreise) und Europa (Mittel der Fruehindikatoren von Deutschland, Frankreich, Italien und Spanien und
// Verbraucherpreise des Euroraums). Fuer die uebrigen Regionen gibt es keine Inflationsreihe, dort steht keine Zeile.
// Die Verbraucherpreise kommen aus den vorhandenen Abrufen der App (die US-Reihe ohne Speicherung). Der Fruehindikator mit
// Geschichte kommt einmal am Tag vom selben Spiegel wie die Konjunkturphase; er bleibt nur im Speicher.
object RegimeRegionen {
    class Region(val schluessel: String, val cli: List<String>)

    val ALLE = listOf(Region("usa", listOf("USA")), Region("europa", listOf("DEU", "FRA", "ITA", "ESP")))
}

private val regimeNetz by lazy { MarketApi() }
private val regimeSperre = Mutex()
private const val TAG_MS = 24 * 3_600_000L

// Fruehindikator je Land mit ganzer Geschichte, einen Tag im Speicher
private object CliSpeicher {
    @Volatile var stand: Pair<Long, Map<String, Map<YearMonth, Double>>>? = null
}

private suspend fun cliGeschichte(): Map<String, Map<YearMonth, Double>> = regimeSperre.withLock {
    val jetzt = System.currentTimeMillis()
    CliSpeicher.stand?.takeIf { jetzt - it.first < TAG_MS }?.let { return@withLock it.second }
    val codes = RegimeRegionen.ALLE.flatMap { it.cli }.toSet()
    val text = runCatching { regimeNetz.anfrage(Fruehindikator.DBNOMICS_ADRESSE, max = 6_000_000).takeIf { it.ok }?.text }
        .onFailure { if (it is CancellationException) throw it }.getOrNull()
    val neu = text?.let { t -> withContext(Dispatchers.Default) { Makroregime.cliReihen(t, codes) } }.orEmpty()
    if (neu.isNotEmpty()) CliSpeicher.stand = jetzt to neu
    neu.ifEmpty { CliSpeicher.stand?.second.orEmpty() }
}

private fun Map<String, Map<YearMonth, Double>>.fuer(r: RegimeRegionen.Region): Map<YearMonth, Double> =
    Makroregime.mittel(r.cli.mapNotNull { this[it] }, mindestens = if (r.cli.size > 1) 2 else 1)

private suspend fun AppState.preisIndex(region: String): Map<YearMonth, Double> {
    val l = if (region == "usa") verbraucherpreiseUsa() else verbraucherpreiseEuro()
    return Makroregime.reihe(l.map { it.m to it.w })
}

// Lage je Region (Schluessel wie Branchenphase.Region.schluessel); Regionen ohne beide Reihen fehlen
suspend fun AppState.makroregimeLage(): Map<String, Makroregime.Lage> {
    val cli = cliGeschichte()
    if (cli.isEmpty()) return emptyMap()
    val jetzt = YearMonth.now(ZoneOffset.UTC)
    val aus = LinkedHashMap<String, Makroregime.Lage>()
    for (r in RegimeRegionen.ALLE) {
        val index = runCatching { preisIndex(r.schluessel) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyMap())
        Makroregime.lage(cli.fuer(r), index, jetzt)?.let { aus[r.schluessel] = it }
    }
    return aus
}

// Zuordnung der Branchen der Region zum Regime: Kurse der Branchen-ETFs (zehn Jahre, Rueckfall fuenf) wie bei der Branchenphase
suspend fun AppState.makroregimeBranchen(region: String, regime: Makroregime.Regime): Makroregime.Zuordnung? {
    val r = RegimeRegionen.ALLE.firstOrNull { it.schluessel == region } ?: return null
    val liste = Branchenphase.REGIONEN.firstOrNull { it.schluessel == region }?.liste ?: return null
    val cli = cliGeschichte().fuer(r)
    val index = runCatching { preisIndex(region) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyMap())
    if (cli.isEmpty() || index.isEmpty()) return null
    val symbole = liste.map { it.symbol }
    val kurse = runCatching { market.schlusskurse(symbole, "10y") }.getOrDefault(emptyMap())
        .takeIf { it.size >= symbole.size / 2 } ?: runCatching { market.schlusskurse(symbole, "5y") }.getOrDefault(emptyMap())
    val reihen = kurse.mapValues { (_, l) -> Branchenphase.bereinigt(l.map { it.t to it.close }) }
    val jetzt = YearMonth.now(ZoneOffset.UTC)
    return withContext(Dispatchers.Default) {
        val verlauf = Makroregime.verlauf(cli, index, jetzt.minusYears(11), jetzt)
        Makroregime.zuordnung(regime, verlauf, reihen)
    }
}
