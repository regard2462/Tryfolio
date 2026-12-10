package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Wechselkurse ohne Yahoo: die Referenzkurse der Europaeischen Zentralbank (Datenportal data-api.ecb.europa.eu, Reihe
// EXR, Einheiten je Euro, ohne Schluessel). Die EZB erlaubt die Wiederverwendung der Statistik mit Quellenangabe
// (https://www.ecb.europa.eu/services/disclaimer/html/index.en.html). Die Kurse werden hoechstens zweimal am Tag geladen
// und stehen auf dem Geraet, damit sie auch ohne Netz beim Start da sind. Wo die App ein Kuerzel wie EURUSD=X braucht und
// Yahoo nichts liefert, entsteht daraus ein Kurs; der Vortag steht in der Antwort mit, die Tagesaenderung stammt also aus
// zwei Fixings. Hier stehen Adresse, Leser und Schreiber als reine Funktionen, darunter die Quelle.
object EzbKurse {
    const val NAME = "ECB"
    const val ADRESSE = "https://data-api.ecb.europa.eu/service/data/EXR/D..EUR.SP00.A?lastNObservations=2&format=csvdata"
    const val SEITE = "https://www.ecb.europa.eu/stats/policy_and_exchange_rates/euro_reference_exchange_rates/html/index.en.html"

    private const val TAG = 86_400_000L

    // Das Fixing entsteht um 14:15 Uhr MEZ; als Zeit des Kurses gilt 13:15 Uhr UTC
    private const val FIXING_MS = 13 * 3_600_000L + 15 * 60_000L

    // Eine eingestellte Reihe (Argentinischer Peso, Bulgarischer Lew) steht noch mit altem Datum in der Antwort; sie
    // zaehlt nur, wenn ihr letzter Tag nicht mehr als diese Tage vor dem neuesten liegt.
    private const val MAX_ALTER_TAGE = 7L

    private val PAAR = Regex("([A-Z]{3})([A-Z]{3})=X")

    // Kurs einer Waehrung: Einheiten je Euro am Tag (Tage seit 1970), dazu der Wert des Fixings davor, wenn bekannt
    class Satz(val wert: Double, val tag: Long, val davor: Double?)

    // Alle Waehrungen eines Abrufs; Euro steht nicht darin (immer 1)
    class Staende(val saetze: Map<String, Satz>) {
        val neuesterTag: Long get() = saetze.values.maxOfOrNull { it.tag } ?: 0L
        fun je(waehrung: String): Satz? = if (waehrung == "EUR") Satz(1.0, neuesterTag, 1.0) else saetze[waehrung]
    }

    // Felder einer CSV-Zeile; Felder in Anfuehrungszeichen duerfen Kommas enthalten ("" ist ein Anfuehrungszeichen)
    internal fun felder(zeile: String): List<String> {
        val aus = ArrayList<String>()
        val f = StringBuilder()
        var innen = false
        var i = 0
        while (i < zeile.length) {
            val c = zeile[i]
            when {
                innen && c == '"' && zeile.getOrNull(i + 1) == '"' -> { f.append('"'); i++ }
                c == '"' -> innen = !innen
                c == ',' && !innen -> { aus += f.toString(); f.setLength(0) }
                else -> f.append(c)
            }
            i++
        }
        aus += f.toString()
        return aus
    }

    // Tage seit 1970 aus JJJJ-MM-TT; null bei anderer Form (Monats- oder Jahreswerte)
    private fun tagAus(s: String): Long? = MassiveKurse.tagAus(s.trim())

    // CSV der Reihe EXR (Kopf mit CURRENCY, CURRENCY_DENOM, TIME_PERIOD, OBS_VALUE) in Staende: je Waehrung die letzten
    // zwei Fixings. null ohne passenden Kopf oder ohne einen einzigen Kurs.
    fun csvLesen(text: String): Staende? {
        val zeilen = text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.iterator()
        if (!zeilen.hasNext()) return null
        val kopf = felder(zeilen.next()).map { it.trim() }
        val iWaehrung = kopf.indexOf("CURRENCY")
        val iNenner = kopf.indexOf("CURRENCY_DENOM")
        val iTag = kopf.indexOf("TIME_PERIOD")
        val iWert = kopf.indexOf("OBS_VALUE")
        if (iWaehrung < 0 || iTag < 0 || iWert < 0) return null
        val reihen = HashMap<String, MutableList<Pair<Long, Double>>>()
        for (z in zeilen) {
            val f = felder(z)
            val w = f.getOrNull(iWaehrung)?.trim()?.takeIf { it.length == 3 && it.all { c -> c in 'A'..'Z' } && it != "EUR" } ?: continue
            if (iNenner >= 0 && f.getOrNull(iNenner)?.trim() != "EUR") continue
            val tag = f.getOrNull(iTag)?.let(::tagAus) ?: continue
            val v = f.getOrNull(iWert)?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: continue
            reihen.getOrPut(w) { ArrayList() } += tag to v
        }
        val sortiert = reihen.mapValues { (_, l) -> l.sortedBy { it.first } }.filterValues { it.isNotEmpty() }
        val neuester = sortiert.values.maxOfOrNull { it.last().first } ?: return null
        val saetze = HashMap<String, Satz>()
        for ((w, l) in sortiert) {
            val (tag, wert) = l.last()
            if (neuester - tag > MAX_ALTER_TAGE) continue
            val davor = l.getOrNull(l.size - 2)?.takeIf { it.first < tag }?.second
            saetze[w] = Satz(wert, tag, davor)
        }
        return if (saetze.isEmpty()) null else Staende(saetze)
    }

    // Einzeilige Form fuer den gespeicherten Stand: WAEHRUNG:WERT:TAG:DAVOR (DAVOR leer, wenn unbekannt), durch Kommas getrennt
    fun kodieren(s: Staende): String =
        s.saetze.entries.sortedBy { it.key }.joinToString(",") { (w, x) -> "$w:${x.wert}:${x.tag}:${x.davor ?: ""}" }

    fun dekodieren(text: String): Staende? {
        val saetze = HashMap<String, Satz>()
        for (teil in text.split(',')) {
            val f = teil.split(':')
            if (f.size != 4) continue
            val w = f[0].takeIf { it.length == 3 && it.all { c -> c in 'A'..'Z' } } ?: continue
            val wert = f[1].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: continue
            val tag = f[2].toLongOrNull() ?: continue
            saetze[w] = Satz(wert, tag, f[3].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() })
        }
        return if (saetze.isEmpty()) null else Staende(saetze)
    }

    // Kuerzel der Form EURUSD=X; Basis und Gegenwaehrung, sonst null
    fun paar(symbol: String): Pair<String, String>? = PAAR.matchEntire(symbol)?.let { it.groupValues[1] to it.groupValues[2] }

    // Preis von eins Basis in der Gegenwaehrung an einem Fixing (Kreuzkurs ueber den Euro); null, wenn eine Waehrung fehlt
    private fun kurs(basis: Satz?, gegen: Satz?, davor: Boolean): Double? {
        val b = (if (davor) basis?.davor else basis?.wert) ?: return null
        val g = (if (davor) gegen?.davor else gegen?.wert) ?: return null
        return (g / b).takeIf { it > 0 && it.isFinite() }
    }

    // Kurs zum Kuerzel (EURUSD=X: Dollar je Euro); null fuer andere Kuerzel oder fehlende Waehrungen. Ist der Vortag
    // unbekannt, gilt der Kurs selbst als Vortag (keine Tagesaenderung).
    fun quote(symbol: String, s: Staende, jetzt: Long): Quote? {
        val (basis, gegen) = paar(symbol) ?: return null
        if (basis == gegen) return null
        val b = s.je(basis)
        val g = s.je(gegen)
        val preis = kurs(b, g, davor = false) ?: return null
        val vor = kurs(b, g, davor = true)
        val tag = maxOf(b?.tag ?: 0L, g?.tag ?: 0L)
        return Quote(
            symbol = symbol, name = symbol.removeSuffix("=X"), price = preis, prevClose = vor ?: preis, open = preis, dayHigh = preis,
            dayLow = preis, nativeCurrency = gegen, nativePrice = preis, exchange = NAME, marketState = "CLOSED", updatedAt = jetzt,
            regularPrice = preis, marketTime = tag * TAG + FIXING_MS,
        )
    }
}

// Die Quelle selbst: antwortet nur fuer Kuerzel wie EURUSD=X (und Kreuzkurse wie USDJPY=X), sonst leer. Die Kurse kommen aus
// einem Abruf der ganzen Tabelle, der hoechstens alle zwoelf Stunden wiederholt wird; ein Fehlschlag wird eine halbe Stunde
// nicht wiederholt und der letzte Stand (Speicher oder Geraet) bleibt gueltig. lesen und schreiben legen den Stand auf dem
// Geraet ab (Zeit des Abrufs und einzeiliger Text). Kerzen, Dividenden, Splits und Suche gibt es nicht.
class EzbQuelle(
    private val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    private val lesen: () -> StandSpeicher.Eintrag? = { null },
    private val schreiben: (String) -> Unit = {},
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    private companion object {
        const val ERNEUERN_MS = 12 * 3_600_000L
        const val FEHLER_PAUSE_MS = 30 * 60_000L
        // Der Tageskurs wird fuer den Handel alle drei Minuten neu bestaetigt (kleine Datei), solange Netz da ist
        const val BESTAETIGEN_MS = 3 * 60_000L
    }

    private val sperre = Mutex()
    private var staende: EzbKurse.Staende? = null
    private var geladenAm = 0L
    // Zeit des letzten erfolgreichen Abrufs in dieser Sitzung; 0 = nur der gemerkte Stand vom Geraet. Ein Kurs gilt fuer den
    // Handel nur so lange, wie dieser Abruf zurueckliegt (Runde12.HANDEL_MAX_ALTER_MS), nie nach der Uhr des Zugriffs.
    @Volatile private var bestaetigtAm = 0L
    private var gelesen = false
    @Volatile private var pauseBis = 0L

    // Netz zurueck: die Pause nach einem misslungenen Abruf (30 Minuten) war vom Ausfall, nicht von der Quelle
    fun netzPauseAufheben() { pauseBis = 0L }

    // Die Tabelle: aus dem Speicher, sonst vom Geraet, bei Bedarf neu geladen; null, wenn es keinen Stand gibt
    private suspend fun tabelle(bestaetigen: Boolean = false): EzbKurse.Staende? = sperre.withLock {
        if (!gelesen) {
            gelesen = true
            runCatching { lesen() }.getOrNull()?.let { e -> EzbKurse.dekodieren(e.wert)?.let { staende = it; geladenAm = e.t } }
        }
        val jetzt = uhr()
        val faellig = staende == null || jetzt - geladenAm >= ERNEUERN_MS || (bestaetigen && jetzt - bestaetigtAm >= BESTAETIGEN_MS)
        if (jetzt >= pauseBis && faellig) {
            val a = try { abruf(EzbKurse.ADRESSE, mapOf("Accept" to "text/csv")) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            val neu = if (a != null && a.ok) a.text?.let(EzbKurse::csvLesen) else null
            if (neu != null) {
                staende = neu; geladenAm = jetzt; bestaetigtAm = jetzt
                runCatching { schreiben(EzbKurse.kodieren(neu)) }
            } else pauseBis = jetzt + FEHLER_PAUSE_MS
        }
        staende
    }

    // Einheiten der Waehrung je Euro aus der Tabelle, etwa USD (null ohne Stand oder Waehrung)
    suspend fun jeEuro(waehrung: String): Double? = tabelle()?.je(waehrung)?.wert

    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
        val gesucht = kennungen.filter { EzbKurse.paar(it) != null }
        if (gesucht.isEmpty()) return emptyMap()
        val t = tabelle(bestaetigen = true) ?: return emptyMap()
        // Abrufzeit statt Zeit des Zugriffs: Ein Kurs aus dem gemerkten Stand ohne Abruf in dieser Sitzung ist alt und nicht handelbar
        val zeit = if (bestaetigtAm > 0) bestaetigtAm else geladenAm
        return gesucht.mapNotNull { k -> EzbKurse.quote(k, t, zeit)?.let { k to it } }.toMap()
    }

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series = Series(emptyList())

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series = Series(emptyList())

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    // Einheiten je Euro aller Waehrungen der Tabelle
    override suspend fun wechselkurse(): Map<String, Double> = tabelle()?.saetze?.mapValues { it.value.wert }.orEmpty()
}
