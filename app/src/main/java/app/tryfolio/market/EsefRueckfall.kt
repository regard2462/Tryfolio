package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.Reader
import java.time.LocalDate

// [0.88 Welle 3] ESEF-Abschluesse europaeischer Firmen aus filings.xbrl.org (XBRL International). Nutzungsbedingungen der Seite
// (https://filings.xbrl.org/docs/about): "At present, there are no restrictions on the ways that the data can be used." Die Schnittstelle
// (https://filings.xbrl.org/docs/api) ist kostenlos, der Betreiber kann sie aendern, begrenzen oder einstellen. Die App ruft nur, wenn Yahoo
// Umsatz, Gewinn, Eigenkapital oder Schulden leer laesst, mit mindestens zwei Sekunden Pause und bricht bei 403 oder 429 ab.
// Hier stehen nur Adressen, Leser und die Rechnung (ohne Netz); der Abruf steht in EsefAbruf.kt.
// Der Weg: ISIN, GLEIF (CC0) zur LEI, dann die Filings der LEI, dann die xBRL-JSON-Datei des juengsten Abschlusses.
object EsefRueckfall {
    const val BASIS = "https://filings.xbrl.org"
    const val QUELLE_NAME = "filings.xbrl.org"
    const val QUELLE_SEITE = "https://filings.xbrl.org/docs/about"
    const val PAUSE_MS = 2_000L
    const val SPERRE = "q:esef"

    // Frist, nach der ein gespeicherter Abschluss neu geholt wird, und die kuerzere Frist nach einem leeren Abruf
    const val GUELTIG_MS = 14L * 86_400_000L
    const val LEER_MS = 3L * 86_400_000L

    // Laender mit ESEF-Pflicht: EU, EWR und Vereinigtes Koenigreich
    private val EUROPA = setOf(
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IS", "IE", "IT", "LV", "LI", "LT", "LU", "MT", "NL", "NO",
        "PL", "PT", "RO", "SK", "SI", "ES", "SE", "GB",
    )

    fun europaIsin(isin: String): Boolean = isin.length == 12 && isin.take(2).uppercase() in EUROPA

    // Eines der vier Felder ist leer: nur dann lohnt der Abruf
    fun luecke(p: MarketApi.Profile): Boolean = p.revenue == 0.0 || p.netIncome == 0.0 || p.equity == 0.0 || p.totalDebt == 0.0

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    // Filings einer LEI, juengster Abschluss zuerst. Variante 1 filtert ueber das Kennzeichen der Meldung (beginnt mit der LEI), falls das Feld
    // der Firma in der Antwort nicht gefuehrt wird.
    fun filingsAdresse(lei: String, variante: Int = 0): String {
        val filter = if (variante == 0) """[{"name":"entity.identifier","op":"eq","val":"$lei"}]"""
        else """[{"name":"fxo_id","op":"startswith","val":"$lei-"}]"""
        return "$BASIS/api/filings?filter=${enc(filter)}&sort=${enc("-period_end")}&page%5Bsize%5D=3"
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    class Filing(val periodeEnde: String, val jsonUrl: String)

    // JSON:API-Antwort: Meldungen mit Periodenende und Adresse der xBRL-JSON-Datei; nur Adressen auf filings.xbrl.org, juengste zuerst
    fun filings(text: String): List<Filing> = runCatching {
        val daten = json.parseToJsonElement(text).jsonObject["data"] as? JsonArray ?: return emptyList()
        daten.mapNotNull { e ->
            val a = (e as? JsonObject)?.get("attributes") as? JsonObject ?: return@mapNotNull null
            val ende = a["period_end"]?.jsonPrimitive?.contentOrNull?.take(10)?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess } ?: return@mapNotNull null
            val roh = a["json_url"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val url = if (roh.startsWith("/")) BASIS + roh else roh
            if (!url.startsWith("$BASIS/")) return@mapNotNull null
            Filing(ende, url)
        }.sortedByDescending { it.periodeEnde }
    }.getOrDefault(emptyList())

    // Kennzahlen des juengsten Abschlusses in der Berichtswaehrung; null bei einem Feld = nicht getaggt
    @Serializable
    class Stand(
        val abgerufen: Long = 0L, val ende: String = "", val waehrung: String = "", val umsatz: Double? = null, val gewinn: Double? = null,
        val eigenkapital: Double? = null, val schulden: Double? = null, val leer: Boolean = false,
    ) {
        val nutzbar: Boolean get() = !leer && waehrung.isNotEmpty() && (umsatz != null || gewinn != null || eigenkapital != null || schulden != null)
    }

    fun lesen(text: String): Stand? = runCatching { json.decodeFromString(Stand.serializer(), text) }.getOrNull()
    fun schreiben(s: Stand): String = json.encodeToString(Stand.serializer(), s)
    fun leer(jetzt: Long) = Stand(abgerufen = jetzt, leer = true)

    // ---------------------------------------------------------------- xBRL-JSON lesen

    private val UMSATZ = listOf("ifrs-full:Revenue", "ifrs-full:RevenueFromContractsWithCustomers")
    private val GEWINN = listOf("ifrs-full:ProfitLossAttributableToOwnersOfParent", "ifrs-full:ProfitLoss")
    private val EIGENKAPITAL = listOf("ifrs-full:EquityAttributableToOwnersOfParent", "ifrs-full:Equity")
    private const val SCHULDEN_GESAMT = "ifrs-full:Borrowings"
    private const val SCHULDEN_KURZ = "ifrs-full:CurrentBorrowingsAndCurrentPortionOfNoncurrentBorrowings"
    private const val SCHULDEN_LANG = "ifrs-full:NoncurrentPortionOfNoncurrentBorrowings"
    private val GESUCHT: List<String> = UMSATZ + GEWINN + EIGENKAPITAL + listOf(SCHULDEN_GESAMT, SCHULDEN_KURZ, SCHULDEN_LANG)

    // Ein Wert: Begriff, Zahl, Einheit, Periode (Dauer von-bis oder Stichtag)
    private class Fakt(val begriff: String, val wert: Double, val einheit: String, val von: LocalDate?, val bis: LocalDate)

    // Hoechstzeichen einer Meldung: groessere Objekte (Texte) sind keine Zahlen der Bilanz
    private const val MAX_FAKT = 6_000

    // Liest die Fakten der Datei, ohne sie ganz in den Speicher zu nehmen: Der Leser sucht unter "facts" jedes Objekt der dritten Ebene
    // (Datei, facts, Fakt) und zerlegt nur die, die einen gesuchten Begriff nennen.
    private class Leser {
        val fakten = ArrayList<Fakt>()
        private var tiefe = 0
        private var inText = false
        private var maskiert = false
        private val wort = StringBuilder()
        private var letztes = ""
        private var oben = ""
        private var sammeln: StringBuilder? = null
        private var zuLang = false

        fun zeichen(c: Char) {
            val s = sammeln
            if (s != null) { if (s.length < MAX_FAKT) s.append(c) else zuLang = true }
            if (inText) {
                if (maskiert) { maskiert = false; if (tiefe == 1) wort.append(c) }
                else if (c == '\\') maskiert = true
                else if (c == '"') { inText = false; if (tiefe == 1) letztes = wort.toString() }
                else if (tiefe == 1) wort.append(c)
                return
            }
            when (c) {
                '"' -> { inText = true; wort.setLength(0) }
                '{', '[' -> {
                    tiefe++
                    if (tiefe == 2) oben = letztes
                    if (tiefe == 3 && c == '{' && oben == "facts") { sammeln = StringBuilder().append(c); zuLang = false }
                }
                '}', ']' -> {
                    val g = sammeln
                    if (tiefe == 3 && g != null) {
                        sammeln = null
                        val t = g.toString()
                        if (!zuLang && GESUCHT.any { it in t }) fakt(t)?.let { fakten += it }
                    }
                    tiefe--
                }
            }
        }
    }

    fun kennzahlen(quelle: Reader, jetzt: Long): Stand? {
        val l = Leser()
        val puffer = CharArray(8192)
        while (true) {
            val n = quelle.read(puffer)
            if (n < 0) break
            for (i in 0 until n) l.zeichen(puffer[i])
        }
        return rechnen(l.fakten, jetzt)
    }

    fun kennzahlen(text: String, jetzt: Long): Stand? {
        val l = Leser()
        for (c in text) l.zeichen(c)
        return rechnen(l.fakten, jetzt)
    }

    private fun tag(s: String): LocalDate? = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()

    private fun fakt(text: String): Fakt? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val d = o["dimensions"] as? JsonObject ?: return null
        // Nur Werte ohne weitere Achse (Segment, Land, Eigenkapitalbestandteil)
        if (d.keys.any { it !in setOf("concept", "entity", "period", "unit", "language") }) return null
        val begriff = d["concept"]?.jsonPrimitive?.contentOrNull ?: return null
        if (begriff !in GESUCHT) return null
        val einheit = d["unit"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("iso4217:") }?.removePrefix("iso4217:") ?: return null
        val wert = o["value"]?.jsonPrimitive?.contentOrNull?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val periode = d["period"]?.jsonPrimitive?.contentOrNull ?: return null
        val teile = periode.split('/')
        val bis = tag(teile.last()) ?: return null
        val von = if (teile.size == 2) tag(teile[0]) ?: return null else null
        Fakt(begriff, wert, einheit, von, bis)
    }.getOrNull()

    // Juengster Jahresabschluss: Dauerwerte mit 340 bis 380 Tagen (Ende = Tag nach dem Stichtag oder der Stichtag selbst), Bestandswerte am
    // juengsten Stichtag. Alle Werte einer Auswahl haben dieselbe Waehrung.
    private fun rechnen(fakten: List<Fakt>, jetzt: Long): Stand? {
        fun jahr(f: Fakt) = f.von != null && java.time.temporal.ChronoUnit.DAYS.between(f.von, f.bis) in 340..380
        val dauer = fakten.filter { jahr(it) && (it.begriff in UMSATZ || it.begriff in GEWINN) }
        val ende = dauer.maxOfOrNull { it.bis } ?: return null
        val waehrung = (dauer.filter { it.bis == ende && it.begriff in UMSATZ } + dauer.filter { it.bis == ende }).firstOrNull()?.einheit ?: return null
        fun fluss(liste: List<String>): Double? = liste.firstNotNullOfOrNull { b -> dauer.firstOrNull { it.begriff == b && it.bis == ende && it.einheit == waehrung }?.wert }
        // Stichtag: der juengste Bestandswert innerhalb von zwei Tagen um das Ende der Dauerwerte
        val bestand = fakten.filter { it.von == null && it.einheit == waehrung && kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(it.bis, ende)) <= 2 }
        val stichtag = bestand.maxOfOrNull { it.bis }
        fun stand(b: String): Double? = stichtag?.let { s -> bestand.firstOrNull { it.begriff == b && it.bis == s }?.wert }
        val schulden = stand(SCHULDEN_GESAMT) ?: run {
            val k = stand(SCHULDEN_KURZ)
            val l = stand(SCHULDEN_LANG)
            // Nur beide Teile zusammen: ein Teil allein waere eine zu kleine Schuldenzahl
            if (k == null || l == null) null else k + l
        }
        val s = Stand(
            abgerufen = jetzt, ende = ende.minusDays(if (ende.dayOfMonth == 1) 1 else 0).toString(), waehrung = waehrung,
            umsatz = fluss(UMSATZ), gewinn = fluss(GEWINN), eigenkapital = EIGENKAPITAL.firstNotNullOfOrNull { stand(it) }, schulden = schulden,
        )
        return s.takeIf { it.nutzbar }
    }

    // Nur leere Felder werden gefuellt; die Waehrung muss die der Berichte sein (oder leer). Jedes gefuellte Feld steht in esefFelder.
    fun ergaenzen(p: MarketApi.Profile, s: Stand?): MarketApi.Profile {
        if (s == null || !s.nutzbar) return p
        if (p.financialCurrency.isNotBlank() && !p.financialCurrency.equals(s.waehrung, ignoreCase = true)) return p
        var q = p
        val felder = LinkedHashSet<String>(p.esefFelder)
        if (q.revenue == 0.0 && s.umsatz != null && s.umsatz > 0) { q = q.copy(revenue = s.umsatz); felder += "umsatz" }
        if (q.netIncome == 0.0 && s.gewinn != null && s.gewinn != 0.0) { q = q.copy(netIncome = s.gewinn); felder += "gewinn" }
        if (q.equity == 0.0 && s.eigenkapital != null && s.eigenkapital != 0.0) { q = q.copy(equity = s.eigenkapital); felder += "eigenkapital" }
        if (q.totalDebt == 0.0 && s.schulden != null && s.schulden > 0) { q = q.copy(totalDebt = s.schulden); felder += "schulden" }
        if (felder.size == p.esefFelder.size) return p
        return q.copy(financialCurrency = q.financialCurrency.ifBlank { s.waehrung }, esefFelder = felder.toList())
    }
}
