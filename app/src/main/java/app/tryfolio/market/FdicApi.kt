package app.tryfolio.market

import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Muster
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.text.Normalizer
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// US-Banken-Qualitaetskennzahlen und Bankpleiten aus der oeffentlichen FDIC BankFind Suite API (US-Bundesbehoerde,
// Public Domain, kein API-Schluessel). Alle Abrufe laufen ueber den bestehenden MarketApi-Client (saubere Timeouts,
// keine Nutzerdaten, RAM-Cache, bei Fehler leise null).
object FdicApi {

    const val QUELLE_NAME = "FDIC BankFind (Public Domain)"
    const val QUELLE_URL = "https://banks.data.fdic.gov/"
    private const val BASIS = "https://api.fdic.gov/banks"
    private const val CACHE_MS = 6L * 3_600_000L

    private val api by lazy { MarketApi() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class Institut(
        val cert: String,
        val name: String,
        val ort: String,
        val staat: String,
        val bilanzsummeTsd: Double?,
    )

    // Quartalskennzahlen einer US-Bank (Betraege der FDIC in Tausend USD, Quoten in Prozent).
    data class Kennzahlen(
        val cert: String,
        val name: String,
        val ort: String,
        val staat: String,
        val berichtQuartal: String,
        val nimPct: Double?,
        val nplPct: Double?,
        val nettoAbschreibungenTsd: Double?,
        val abschreibungsQuotePct: Double?,
        val tier1LeveragePct: Double?,
        val bilanzsummeTsd: Double?,
        val roaPct: Double?,
    )

    data class Pleite(
        val name: String,
        val cert: String,
        val ort: String,
        val staat: String,
        val datum: String,
        val bilanzsummeTsd: Double?,
        val kostenTsd: Double?,
        val uebernehmer: String,
    )

    private class CacheEintrag<T>(val wert: T, val zeit: Long)

    private val bankCache = ConcurrentHashMap<String, CacheEintrag<Kennzahlen?>>()
    @Volatile
    private var pleitenCache: CacheEintrag<List<Pleite>>? = null

    private val ENDUNGEN = setOf(
        "INC", "INCORPORATED", "CORP", "CORPORATION", "CO", "COMPANY", "LTD", "LIMITED", "LLC", "LP", "LLP",
        "PLC", "AG", "SA", "SE", "NV", "HOLDINGS", "HOLDING", "GROUP", "BANCORP", "BANCSHARES", "BANCORPORATION",
        "FINANCIAL", "SERVICES", "NATIONAL", "ASSOCIATION", "NA", "FSB", "TRUST", "COMPANY", "THE", "DELAWARE",
        "USA", "US", "AND", "OF", "BANK", "BANKING",
    )

    // Bekannte Konzernnamen -> Suchname der wichtigsten FDIC-versicherten US-Banktochter
    private val ALIAS = mapOf(
        "JPMORGAN CHASE" to "JPMORGAN CHASE BANK",
        "JP MORGAN CHASE" to "JPMORGAN CHASE BANK",
        "BANK AMERICA" to "BANK OF AMERICA",
        "BANK OF AMERICA" to "BANK OF AMERICA",
        "CITIGROUP" to "CITIBANK",
        "WELLS FARGO" to "WELLS FARGO BANK",
        "GOLDMAN SACHS" to "GOLDMAN SACHS BANK USA",
        "MORGAN STANLEY" to "MORGAN STANLEY BANK",
        "U S BANCORP" to "U S BANK",
        "US BANCORP" to "U S BANK",
        "PNC" to "PNC BANK",
        "TRUIST" to "TRUIST BANK",
        "CAPITAL ONE" to "CAPITAL ONE",
        "CHARLES SCHWAB" to "CHARLES SCHWAB BANK",
        "STATE STREET" to "STATE STREET BANK",
        "BANK OF NEW YORK MELLON" to "BANK OF NEW YORK MELLON",
        "BNY MELLON" to "BANK OF NEW YORK MELLON",
        "FIFTH THIRD" to "FIFTH THIRD BANK",
        "CITIZENS" to "CITIZENS BANK",
        "KEYCORP" to "KEYBANK",
        "REGIONS" to "REGIONS BANK",
        "HUNTINGTON" to "HUNTINGTON NATIONAL BANK",
        "M AND T" to "MANUFACTURERS AND TRADERS TRUST",
        "ALLY" to "ALLY BANK",
        "DISCOVER" to "DISCOVER BANK",
        "SYNCHRONY" to "SYNCHRONY BANK",
        "NORTHERN TRUST" to "NORTHERN TRUST COMPANY",
        "FIRST CITIZENS" to "FIRST CITIZENS BANK",
        "EAST WEST" to "EAST WEST BANK",
        "ZIONS" to "ZIONS BANCORPORATION",
        "COMERICA" to "COMERICA BANK",
        "WEBSTER" to "WEBSTER BANK",
        "WESTERN ALLIANCE" to "WESTERN ALLIANCE BANK",
    )

    // Nur US-Aktien mit Bank-Gattung oder Banken-Branche abfragen.
    fun istUsBank(symbol: String, land: String, waehrung: String, sektor: String, branche: String): Boolean {
        val bankGattung = Bewertungsmodelle.gattung(sektor, branche) == Bewertungsmodelle.Gattung.BANK
        val bankBranche = branche.contains("bank", ignoreCase = true)
        if (!bankGattung && !bankBranche) return false
        val l = land.trim().lowercase()
        val usLand = l == "united states" || l == "usa" || l == "us" || l == "u.s." || l == "vereinigte staaten"
        if (l.isNotEmpty()) return usLand
        val sym = symbol.trim().uppercase()
        val fremdBoerse = sym.contains('.') && !sym.endsWith(".US") && !sym.matches(Regex("^[A-Z]+\\.[AB]$"))
        return waehrung.equals("USD", ignoreCase = true) && !fremdBoerse
    }

    // Normalisiert einen Firmen- oder Banknamen auf einen vergleichbaren Kern in Grossbuchstaben.
    fun normalisiereName(name: String): String {
        var s = Normalizer.normalize(name, Normalizer.Form.NFKD)
            .replace(Muster.re("\\p{M}"), "")
            .uppercase()
            .replace("&", " AND ")
        s = s.replace(Regex("[^A-Z0-9 ]"), " ")
        val worte = s.split(' ').filter { it.isNotBlank() }.toMutableList()
        if (worte.size > 1 && worte.first() == "THE") worte.removeAt(0)
        while (worte.size > 1 && worte.last() in ENDUNGEN) worte.removeAt(worte.lastIndex)
        return worte.joinToString(" ")
    }

    // Suchbegriff fuer /api/institutions (beruecksichtigt bekannte Konzern-Tochter-Zuordnungen).
    fun suchname(firma: String): String {
        val norm = normalisiereName(firma)
        val kurz2 = norm.split(' ').take(2).joinToString(" ")
        return ALIAS[norm] ?: ALIAS[kurz2] ?: norm
    }

    fun institutionsAdresse(suchbegriff: String): String {
        val sauber = suchbegriff.trim().replace("\"", "")
        val feldSuche = when {
            sauber.startsWith("NAME:", ignoreCase = true) -> sauber
            sauber.contains(' ') -> "NAME:\"$sauber\""
            else -> "NAME:$sauber"
        }
        val q = URLEncoder.encode(feldSuche, "UTF-8")
        return "$BASIS/institutions?search=$q&filters=ACTIVE:1&fields=CERT,NAME,CITY,STALP,ASSET,REPDTE,ACTIVE&sort_by=ASSET&sort_order=DESC&limit=25"
    }

    fun financialsAdresse(cert: String): String {
        val c = URLEncoder.encode(cert.trim(), "UTF-8")
        return "$BASIS/financials?filters=CERT:$c&fields=CERT,REPDTE,NIMY,NCLNLS,LNLSNET,NPERFV,NTLNLS,IDT1CER,RBC1AAJ,ASSET,ROA&sort_by=REPDTE&sort_order=DESC&limit=4"
    }

    fun failuresAdresse(abDatum: LocalDate): String {
        val f = URLEncoder.encode("FAILDATE:[$abDatum TO 2099-12-31]", "UTF-8")
        return "$BASIS/failures?filters=$f&fields=NAME,CERT,CITY,ST,FAILDATE,COST,QBFASSET,ACQINST&sort_by=FAILDATE&sort_order=DESC&limit=30"
    }

    // Waehlt unter den FDIC-Treffern die passendste aktive Hauptbank (hoechste Bilanzsumme bei Namensuebereinstimmung).
    fun bestesInstitut(firma: String, treffer: List<Institut>): Institut? {
        if (treffer.isEmpty()) return null
        val ziel = normalisiereName(suchname(firma))
        val urZiel = normalisiereName(firma)
        if (ziel.isBlank() && urZiel.isBlank()) return null
        val ziele = setOf(ziel, urZiel).filter { it.isNotBlank() }

        fun punktzahl(inst: Institut): Int {
            val n = normalisiereName(inst.name)
            if (n.isBlank()) return 0
            if (n in ziele) return 100
            for (z in ziele) {
                if (n.startsWith("$z ") || z.startsWith("$n ")) return 80
                val zWorte = z.split(' ').filter { it.length >= 3 }
                if (zWorte.isNotEmpty() && zWorte.all { w -> " $n ".contains(" $w ") }) return 65
            }
            return 0
        }

        return treffer
            .map { it to punktzahl(it) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Institut, Int>> { it.second }.thenByDescending { it.first.bilanzsummeTsd ?: -1.0 })
            .firstOrNull()?.first
    }

    // Wandelt FDIC-Berichtsdatum (YYYYMMDD, z. B. 20260930) in Quartalsangabe (Q3 2026) um.
    fun quartalText(repdte: String): String {
        val clean = repdte.trim().replace("-", "")
        if (clean.length < 6) return repdte.trim()
        val jahr = clean.substring(0, 4)
        val monat = clean.substring(4, 6).toIntOrNull() ?: return repdte.trim()
        val q = ((monat - 1) / 3) + 1
        return if (q in 1..4) "Q$q $jahr" else repdte.trim()
    }

    fun institutionsLesen(text: String): List<Institut> {
        val daten = dataArray(text)
        return daten.mapNotNull { el ->
            val d = (el as? JsonObject)?.get("data") as? JsonObject ?: return@mapNotNull null
            val cert = d.str("CERT")
            val name = d.str("NAME")
            if (cert.isBlank() || name.isBlank()) return@mapNotNull null
            Institut(
                cert = cert,
                name = name,
                ort = d.str("CITY"),
                staat = d.str("STALP"),
                bilanzsummeTsd = d.dbl("ASSET"),
            )
        }
    }

    fun financialsLesen(text: String, institut: Institut): Kennzahlen? {
        val daten = dataArray(text)
        for (el in daten) {
            val d = (el as? JsonObject)?.get("data") as? JsonObject ?: continue
            val nim = d.dbl("NIMY")
            val nclnls = d.dbl("NCLNLS")
            val lnlsnet = d.dbl("LNLSNET")
            val npl = d.dbl("NPERFV") ?: if (nclnls != null && lnlsnet != null && lnlsnet > 0.0) (nclnls / lnlsnet) * 100.0 else null
            val ntlnls = d.dbl("NTLNLS")
            val abschreibungQuote = if (ntlnls != null && lnlsnet != null && lnlsnet > 0.0) (ntlnls / lnlsnet) * 100.0 else null
            val tier1 = d.dbl("IDT1CER") ?: d.dbl("RBC1AAJ")
            val asset = d.dbl("ASSET") ?: institut.bilanzsummeTsd
            val roa = d.dbl("ROA")
            val repdte = d.str("REPDTE")
            if (nim == null && npl == null && ntlnls == null && tier1 == null && asset == null) continue
            return Kennzahlen(
                cert = institut.cert,
                name = institut.name,
                ort = institut.ort,
                staat = institut.staat,
                berichtQuartal = quartalText(repdte),
                nimPct = nim,
                nplPct = npl,
                nettoAbschreibungenTsd = ntlnls,
                abschreibungsQuotePct = abschreibungQuote,
                tier1LeveragePct = tier1,
                bilanzsummeTsd = asset,
                roaPct = roa,
            )
        }
        return null
    }

    fun failuresLesen(text: String, abDatum: LocalDate): List<Pleite> {
        val daten = dataArray(text)
        return daten.mapNotNull { el ->
            val d = (el as? JsonObject)?.get("data") as? JsonObject ?: return@mapNotNull null
            val name = d.str("NAME")
            val failDate = d.str("FAILDATE")
            if (name.isBlank() || failDate.isBlank()) return@mapNotNull null
            val parsed = parseDatum(failDate)
            if (parsed != null && parsed.isBefore(abDatum)) return@mapNotNull null
            Pleite(
                name = name,
                cert = d.str("CERT"),
                ort = d.str("CITY"),
                staat = d.str("ST"),
                datum = parsed?.toString() ?: failDate,
                bilanzsummeTsd = d.dbl("QBFASSET"),
                kostenTsd = d.dbl("COST"),
                uebernehmer = d.str("ACQINST"),
            )
        }
    }

    suspend fun ladeKennzahlen(firma: String): Kennzahlen? {
        val key = normalisiereName(firma)
        if (key.isBlank()) return null
        val jetzt = System.currentTimeMillis()
        bankCache[key]?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }

        // Ein Abbruch (Seite verlassen, schnelles Wischen) ist kein Ergebnis: weiterreichen und nichts merken,
        // sonst bliebe die Karte sechs Stunden leer.
        val ergebnis = try {
            val suche = suchname(firma)
            if (suche.isBlank()) return null
            val instAntwort = api.anfrage(institutionsAdresse(suche))
            if (!instAntwort.ok || instAntwort.text.isNullOrBlank()) null
            else {
                val treffer = institutionsLesen(instAntwort.text)
                val bank = bestesInstitut(firma, treffer)
                if (bank == null) null
                else {
                    val finAntwort = api.anfrage(financialsAdresse(bank.cert))
                    if (!finAntwort.ok || finAntwort.text.isNullOrBlank()) null else financialsLesen(finAntwort.text, bank)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        bankCache[key] = CacheEintrag(ergebnis, jetzt)
        return ergebnis
    }

    suspend fun ladePleiten(jahre: Long = 5L): List<Pleite> {
        val jetzt = System.currentTimeMillis()
        pleitenCache?.takeIf { jetzt - it.zeit < CACHE_MS }?.let { return it.wert }

        val ab = LocalDate.now().minusYears(jahre)
        val ergebnis = runCatching {
            val antwort = api.anfrage(failuresAdresse(ab))
            if (!antwort.ok || antwort.text.isNullOrBlank()) return@runCatching emptyList()
            failuresLesen(antwort.text, ab)
        }.getOrDefault(emptyList())

        if (ergebnis.isNotEmpty()) {
            pleitenCache = CacheEintrag(ergebnis, jetzt)
        }
        return ergebnis
    }

    private fun dataArray(text: String): JsonArray =
        runCatching { json.parseToJsonElement(text).jsonObject["data"]?.jsonArray }.getOrNull() ?: JsonArray(emptyList())

    private fun JsonObject.str(key: String): String =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty().trim()

    private fun JsonObject.dbl(key: String): Double? =
        this[key]?.let { runCatching { it.jsonPrimitive.doubleOrNull ?: it.jsonPrimitive.contentOrNull?.toDoubleOrNull() }.getOrNull() }
            ?.takeIf { it.isFinite() }

    private fun parseDatum(raw: String): LocalDate? {
        val s = raw.trim()
        runCatching { return LocalDate.parse(s.take(10)) }
        val m = Regex("^(\\d{1,2})/(\\d{1,2})/(\\d{4})$").matchEntire(s) ?: return null
        return runCatching {
            LocalDate.of(m.groupValues[3].toInt(), m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }.getOrNull()
    }
}
