package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Wechselkurse ohne Yahoo, zweite Stufe hinter den Referenzkursen der EZB (EzbQuelle): Frankfurter (api.frankfurter.dev, v1,
// quelloffen, ohne Schluessel) liefert dieselben Tageskurse der EZB als Tabelle und als Zeitreihe seit 1999, Einheiten je
// Euro. Die Tabelle gibt es fuer Kurse und Wechselkurse, die Zeitreihe fuer die Kerzen (Tageskurse, Woche und Monat daraus).
// Wie bei der EZB steht der Kurs als Tageskurs da: Markt geschlossen, Zeit des Fixings. Hier stehen Adressen und Leser als
// reine Funktionen, darunter die Quelle.
object FrankfurterKurse {
    const val NAME = "Frankfurter"
    const val SEITE = "https://frankfurter.dev"
    const val BASIS = "https://api.frankfurter.dev/v1"

    private const val TAG = 86_400_000L

    // Wie bei EzbKurse: das Fixing entsteht um 14:15 Uhr MEZ, als Zeit des Kurses gilt 13:15 Uhr UTC
    private const val FIXING_MS = 13 * 3_600_000L + 15 * 60_000L

    // Tage der Tabelle (genug fuer Feiertage und Wochenenden) und Tage je Abruf einer Zeitreihe; laengere Zeitraeume
    // werden in Abschnitte geteilt, damit die Antwort sicher Tageswerte enthaelt
    const val TABELLE_TAGE = 12L
    const val ABSCHNITT_TAGE = 730L
    const val MAX_ABSCHNITTE = 6

    val ABSTAENDE = setOf("1d", "1wk", "1mo")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Tag seit 1970 als JJJJ-MM-TT
    fun tagText(tag: Long): String {
        val d = java.time.LocalDate.ofEpochDay(tag)
        return "${d.year.toString().padStart(4, '0')}-${d.monthValue.toString().padStart(2, '0')}-${d.dayOfMonth.toString().padStart(2, '0')}"
    }

    // Tabelle aller Waehrungen ab vonTag bis zum neuesten Tag
    fun tabelleAdresse(vonTag: Long): String = "$BASIS/${tagText(vonTag)}..?base=EUR"

    // Zeitreihe zwischen zwei Tagen fuer die Waehrungen der Liste (ohne Euro)
    fun reiheAdresse(vonTag: Long, bisTag: Long, waehrungen: List<String>): String =
        "$BASIS/${tagText(vonTag)}..${tagText(bisTag)}?base=EUR&symbols=${waehrungen.joinToString(",")}"

    // Waehrungen eines Kuerzels EURUSD=X ohne den Euro (bei EURUSD nur USD, bei USDJPY beide); leer fuer andere Kuerzel
    fun waehrungen(symbol: String): List<String> {
        val (b, g) = EzbKurse.paar(symbol) ?: return emptyList()
        if (b == g) return emptyList()
        return listOf(b, g).filter { it != "EUR" }
    }

    // Einheiten je Euro je Tag (Tage seit 1970). Antwort mit Zeitreihe (rates je Datum) oder einem einzelnen Tag (date und
    // rates); null bei anderer Form, leer ohne Tage.
    fun lesen(text: String): Map<Long, Map<String, Double>>? {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val rates = o["rates"] as? JsonObject ?: return null
        fun satz(x: JsonObject): Map<String, Double> = x.mapNotNull { (k, v) ->
            val z = (v as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }
            if (k.length == 3 && z != null) k to z else null
        }.toMap()
        val aus = HashMap<Long, Map<String, Double>>()
        val einzeln = (o["date"] as? JsonPrimitive)?.content?.let(MassiveKurse::tagAus)
        if (einzeln != null && rates.values.all { it is JsonPrimitive }) {
            satz(rates).takeIf { it.isNotEmpty() }?.let { aus[einzeln] = it }
            return aus
        }
        for ((k, v) in rates) {
            val tag = MassiveKurse.tagAus(k) ?: continue
            val s = satz(v as? JsonObject ?: continue)
            if (s.isNotEmpty()) aus[tag] = s
        }
        return aus
    }

    // Preis von eins Basis in der Gegenwaehrung an einem Tag (Kreuzkurs ueber den Euro, EUR ist 1); null, wenn eine fehlt
    fun kurs(basis: String, gegen: String, tag: Map<String, Double>): Double? {
        val b = if (basis == "EUR") 1.0 else tag[basis] ?: return null
        val g = if (gegen == "EUR") 1.0 else tag[gegen] ?: return null
        return (g / b).takeIf { it > 0 && it.isFinite() }
    }

    // Kurs zum Kuerzel aus den beiden juengsten Tagen der Tabelle, an denen beide Waehrungen stehen; der Vortag ist der
    // Tag davor. null fuer andere Kuerzel oder fehlende Waehrungen.
    fun quote(symbol: String, tabelle: Map<Long, Map<String, Double>>, jetzt: Long): Quote? {
        val (basis, gegen) = EzbKurse.paar(symbol) ?: return null
        if (basis == gegen) return null
        val tage = tabelle.keys.sortedDescending().mapNotNull { t -> kurs(basis, gegen, tabelle.getValue(t))?.let { t to it } }
        val (tag, preis) = tage.firstOrNull() ?: return null
        val vor = tage.getOrNull(1)?.second ?: preis
        return Quote(
            symbol = symbol, name = symbol.removeSuffix("=X"), price = preis, prevClose = vor, open = preis, dayHigh = preis,
            dayLow = preis, nativeCurrency = gegen, nativePrice = preis, exchange = NAME, marketState = "CLOSED", updatedAt = jetzt,
            regularPrice = preis, marketTime = tag * TAG + FIXING_MS,
        )
    }

    // Einheiten je Euro am neuesten Tag der Tabelle
    fun wechselkurse(tabelle: Map<Long, Map<String, Double>>): Map<String, Double> =
        tabelle.maxByOrNull { it.key }?.value.orEmpty()

    // Tageskerzen eines Kuerzels, aelteste zuerst; Hoch, Tief und Eroeffnung gleich dem Fixing
    fun kerzen(symbol: String, reihe: Map<Long, Map<String, Double>>): List<Candle> {
        val (basis, gegen) = EzbKurse.paar(symbol) ?: return emptyList()
        if (basis == gegen) return emptyList()
        return reihe.keys.sorted().mapNotNull { t ->
            kurs(basis, gegen, reihe.getValue(t))?.let { Candle(t * TAG, it, it, it, it) }
        }
    }

    // Abschnitte (von, bis in Tagen seit 1970), die einen Zeitraum abdecken, aelteste zuerst; leer bei umgekehrtem Zeitraum
    fun abschnitte(vonTag: Long, bisTag: Long): List<Pair<Long, Long>> {
        if (bisTag < vonTag) return emptyList()
        val aus = ArrayList<Pair<Long, Long>>()
        var v = vonTag
        while (v <= bisTag) {
            val b = minOf(bisTag, v + ABSCHNITT_TAGE - 1)
            aus += v to b
            v = b + 1
        }
        return aus
    }
}

// Die Quelle: antwortet nur fuer Kuerzel wie EURUSD=X (und Kreuzkurse), sonst leer. Tabelle und Zeitreihen bleiben sechs
// Stunden im Speicher (RueckfallKern); Mindestabstand und Kontingent ueber Abrufkontingent.FRANKFURTER. Nach 403, 418, 429
// oder 451 fragt die Quelle in dieser Sitzung nicht mehr. Kerzen nur als Tageskerzen und daraus Woche und Monat; Tage,
// die laenger als sechs Abschnitte zu je zwei Jahren zurueckliegen, gibt es nicht. Dividenden, Splits und Suche gibt es nicht.
class FrankfurterQuelle(
    abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    kontingent: () -> Abrufkontingent? = { null },
    uhr: () -> Long = System::currentTimeMillis,
) : RueckfallKern<Map<Long, Map<String, Double>>>(abruf, { "frei" }, kontingent, uhr, Abrufkontingent.FRANKFURTER), KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    @Volatile var gesperrt = false
        private set

    override fun kopf(schluessel: String): Map<String, String> = emptyMap()

    override fun status(a: MarketApi.Antwort): Int {
        if (KryptoFreiKurse.sperrend(a.code)) gesperrt = true
        return a.code
    }

    // Zeit des Abrufs, aus dem die Tabelle stammt: ein Kurs aus dem Zwischenspeicher traegt sie als Abrufzeit
    @Volatile private var tabelleAbruf = 0L

    private suspend fun tabelle(): Map<Long, Map<String, Double>>? {
        if (gesperrt) return null
        val heute = Math.floorDiv(uhr(), TAG)
        return daten("tabelle|$heute") { s ->
            if (gesperrt) return@daten null
            val e = holen(FrankfurterKurse.tabelleAdresse(heute - FrankfurterKurse.TABELLE_TAGE), s)
            (if (e.fest) emptyMap() else e.text?.let(FrankfurterKurse::lesen))?.also { if (it.isNotEmpty()) tabelleAbruf = uhr() }
        }?.takeIf { it.isNotEmpty() }
    }

    // Zeitreihe der Waehrungen eines Kuerzels zwischen zwei Tagen, in Abschnitten; null bei einem Fehlschlag
    private suspend fun reihe(symbol: String, vonTag: Long, bisTag: Long): Map<Long, Map<String, Double>>? {
        val w = FrankfurterKurse.waehrungen(symbol).takeIf { it.isNotEmpty() } ?: return null
        val teile = FrankfurterKurse.abschnitte(vonTag, bisTag)
        if (teile.isEmpty() || teile.size > FrankfurterKurse.MAX_ABSCHNITTE || gesperrt) return null
        val alle = HashMap<Long, Map<String, Double>>()
        for ((v, b) in teile) {
            val teil = daten("reihe|${w.joinToString(",")}|$v|$b") { s ->
                if (gesperrt) return@daten null
                val e = holen(FrankfurterKurse.reiheAdresse(v, b, w), s)
                if (e.fest) emptyMap() else e.text?.let(FrankfurterKurse::lesen)
            } ?: return null
            alle += teil
        }
        return alle
    }

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
        val gesucht = kennungen.filter { EzbKurse.paar(it) != null }
        if (gesucht.isEmpty()) return emptyMap()
        val t = tabelle() ?: return emptyMap()
        val zeit = tabelleAbruf.takeIf { it > 0 } ?: uhr()
        return gesucht.mapNotNull { k -> FrankfurterKurse.quote(k, t, zeit)?.let { k to it } }.toMap()
    }

    private suspend fun tageskerzen(kennung: String, vonTag: Long, bisTag: Long, interval: String): Series {
        if (interval !in FrankfurterKurse.ABSTAENDE || EzbKurse.paar(kennung) == null) return Series(emptyList())
        val r = reihe(kennung, vonTag, bisTag) ?: return Series(emptyList())
        return Series(MassiveKurse.verdichten(FrankfurterKurse.kerzen(kennung, r), interval))
    }

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series {
        val tage = KryptoFreiKurse.zeitraumTage(range) ?: return Series(emptyList())
        val heute = Math.floorDiv(uhr(), TAG)
        return tageskerzen(kennung, heute - tage, heute, interval)
    }

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        val heute = Math.floorDiv(uhr(), TAG)
        return tageskerzen(kennung, Math.floorDiv(vonMs, TAG), minOf(Math.floorDiv(bisMs, TAG), heute), interval)
    }

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun wechselkurse(): Map<String, Double> = tabelle()?.let(FrankfurterKurse::wechselkurse).orEmpty()
}
