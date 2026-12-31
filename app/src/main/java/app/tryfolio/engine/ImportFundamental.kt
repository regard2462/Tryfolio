package app.tryfolio.engine

import app.tryfolio.i18n.ImportTexte
import app.tryfolio.market.EigeneImporte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NachrichtenApis
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// European (and further) fundamental data via Financial Modeling Prep or EODHD, with the person's own
// key, or as an import of a CSV or JSON export. The adapters are declared in assets/import/adapter-*.json (address,
// parameters, paths of the fields), the same set of fields also reads the export files. The result complements the security's profile
// (financials, metrics), own data take precedence over the price source. The key lies only in the device's vault, appears only
// in the address of the one provider and in no message.
object ImportFundamental {
    const val FORMAT = "fundamental"
    private const val TAG_MS = 86_400_000L

    val FELDER = listOf("umsatz", "brutto", "betrieb", "gewinn", "ebitda", "eps", "aktiva", "schulden", "eigenkapital", "kasse", "cfbetrieb", "fcf")

    // ende in days since 1970, jahr: fiscal year (otherwise quarter), w: value per field in the reporting currency
    class Periode(val ende: Long, val jahr: Boolean, val w: Map<String, Double>)

    class Fund(val symbol: String, val waehrung: String, val quelle: String, val perioden: List<Periode>)

    // ------------------------------------------------------------ Adapters

    class Ausgabe(val jahr: Boolean, val wert: String, val wurzel: String)

    class Endpunkt(val art: String, val url: String, val ausgaben: List<Ausgabe>, val liste: Boolean, val wurzel: String, val datum: String, val waehrung: String, val felder: Map<String, String>)

    class Adapter(val id: String, val name: String, val authName: String, val basis: String, val symbolArt: String, val endpunkte: List<Endpunkt>)

    val ADAPTER = listOf("fmp", "eodhd")

    @Volatile var adapterLeser: (String) -> String = { app.tryfolio.plattform.Plattform.asset(it).decodeToString() }

    fun fundamentalAdapter(id: String): Adapter {
        val w = ImportKern.json.parseToJsonElement(adapterLeser("import/adapter-$id.json")).jsonObject
        val eps = w["endpunkte"]!!.jsonArray.map { e ->
            val o = e.jsonObject
            Endpunkt(
                o.str("art"), o.str("url"),
                o["ausgaben"]!!.jsonArray.map { a -> val ao = a.jsonObject; Ausgabe(ao.str("periode") == "jahr", ao.str("wert"), ao.str("wurzel")) },
                o.str("form") == "liste", o.str("wurzel"), o.str("datum"), o.str("waehrung"),
                o["felder"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content },
            )
        }
        return Adapter(id, w.str("name"), w["auth"]!!.jsonObject.str("name"), w.str("basis"), w.str("symbol"), eps)
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

    // All names of a field in all adapters (FMP and EODHD name it differently)
    private fun fieldNames(): Map<String, List<String>> {
        val m = HashMap<String, MutableList<String>>()
        for (id in ADAPTER) for (ep in fundamentalAdapter(id).endpunkte) for ((k, v) in ep.felder) m.getOrPut(k) { ArrayList() }.add(v)
        return m
    }

    private fun JsonElement?.numberFrom(): Double? = (this as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun navigateJson(root: JsonElement, pfad: String): JsonElement? {
        var e: JsonElement? = root
        if (pfad.isEmpty()) return e
        for (teil in pfad.split('.')) e = (e as? JsonObject)?.get(teil)
        return e
    }

    // One object of the response: report day and the fields from the set of fields; null without a date or without any value
    private fun periodFrom(o: JsonObject, schluessel: String?, felder: Map<String, List<String>>, jahr: Boolean): Pair<Periode, String>? {
        val d = listOf("date", "fiscalDateEnding", "endDate", "datum").firstNotNullOfOrNull { (o[it] as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() && s != "null" } } ?: schluessel
        val tag = d?.let { ImportKern.dayOf(it, false) } ?: return null
        val w = LinkedHashMap<String, Double>()
        for ((k, namen) in felder) for (n in namen) { o[n].numberFrom()?.let { w[k] = it; break } }
        if (w.isEmpty()) return null
        val waehrung = listOf("reportedCurrency", "currency_symbol", "currency").firstNotNullOfOrNull { (o[it] as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.length == 3 } }.orEmpty()
        return Periode(tag, jahr, w) to waehrung
    }

    // Spacing of the report days: from 270 days on average a fiscal year
    private fun isYearBySpacing(tage: List<Long>): Boolean {
        val s = tage.sorted()
        if (s.size < 2) return false
        val abst = (1 until s.size).map { s[it] - s[it - 1] }.sorted()
        return abst[abst.size / 2] >= 270
    }

    class Gelesen(val perioden: List<Periode>, val waehrung: String, val quelle: String)

    // JSON from an export file or a response: list (FMP), Financials (EODHD complete), yearly and quarterly (EODHD filtered)
    fun fundamentalsFromJson(text: String): Gelesen? {
        val root = runCatching { ImportKern.json.parseToJsonElement(text) }.getOrNull() ?: return null
        val felder = fieldNames()
        val roh = ArrayList<Periode>()
        var waehrung = ""
        var quelle = ""
        fun collectAll(p: Pair<Periode, String>?, liste: MutableList<Periode>) { if (p != null) { liste += p.first; if (waehrung.isEmpty()) waehrung = p.second } }
        fun cardOf(o: JsonObject) {
            for ((art, istJahr) in listOf("yearly" to true, "quarterly" to false)) {
                val d = o[art] as? JsonObject ?: continue
                for ((k, v) in d) (v as? JsonObject)?.let { collectAll(periodFrom(it, k, felder, istJahr), roh) }
            }
        }
        when {
            root is JsonArray -> {
                quelle = "FMP"
                val items = ArrayList<Pair<Periode, Boolean?>>()
                for (e in root) {
                    val o = e as? JsonObject ?: continue
                    val k = (o["period"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val jahr: Boolean? = if (k.isEmpty()) null else k.equals("FY", true) || k.equals("annual", true) || k.equals("year", true)
                    val p = periodFrom(o, null, felder, jahr ?: false) ?: continue
                    if (waehrung.isEmpty()) waehrung = p.second
                    items += p.first to jahr
                }
                // Without a statement per line the spacing of the report days decides
                val istJahr = isYearBySpacing(items.filter { it.second == null }.map { it.first.ende })
                for ((p, j) in items) roh += if (j == null) Periode(p.ende, istJahr, p.w) else p
            }
            root is JsonObject && root["Financials"] is JsonObject -> {
                quelle = "EODHD"
                for (art in listOf("Income_Statement", "Balance_Sheet", "Cash_Flow")) (root["Financials"] as JsonObject)[art]?.let { (it as? JsonObject)?.let(::cardOf) }
            }
            root is JsonObject && (root["yearly"] != null || root["quarterly"] != null) -> { quelle = "EODHD"; cardOf(root) }
            root is JsonObject && root["Income_Statement"] is JsonObject -> {
                quelle = "EODHD"
                for (art in listOf("Income_Statement", "Balance_Sheet", "Cash_Flow")) (root[art] as? JsonObject)?.let(::cardOf)
            }
            else -> return null
        }
        val z = mergeEntries(roh)
        return if (z.isEmpty()) null else Gelesen(z, waehrung, quelle)
    }

    // Unite the same reporting period from several parts (income, balance sheet, cash flow) into one
    fun mergeEntries(l: List<Periode>): List<Periode> {
        val m = LinkedHashMap<Pair<Boolean, Long>, MutableMap<String, Double>>()
        for (p in l) m.getOrPut(p.jahr to p.ende) { LinkedHashMap() }.putAll(p.w)
        return m.map { (k, w) -> Periode(k.second, k.first, w) }.sortedBy { it.ende }
    }

    // ------------------------------------------------------------ CSV

    class Vorschau(val zuordnung: ImportKern.Zuordnung, val tabelle: ImportKern.Tabelle)

    fun previewOf(t: ImportKern.Tabelle, z: ImportKern.Zuordnung? = null): Vorschau? {
        val zu = z ?: ImportKern.assignSymbols(t, ImportKern.importSchema(FORMAT)) ?: return null
        return if (FELDER.any { zu.hasEntry(it) }) Vorschau(zu, t) else null
    }

    fun parseFundamentalCsv(v: Vorschau): ImportKern.Ergebnis<Gelesen> {
        val z = v.zuordnung
        val dk = ImportKern.usesDecimalComma(v.tabelle, z, FELDER)
        val zeilen = ImportKern.dataRows(v.tabelle, z)
        val tagZuerst = KursDatei.detectDayFirst(zeilen.mapNotNull { r -> z.spalten["datum"]?.let { r.felder.getOrNull(it) } })
        val fehler = ArrayList<ImportKern.Fehler>()
        val roh = ArrayList<Pair<Long, Pair<String, Map<String, Double>>>>()
        for (r in zeilen) {
            if (r.felder.count { it.isNotBlank() } < 2) continue
            val tag = ImportKern.dayOf(z.valueFor(r, "datum"), tagZuerst)
            if (tag == null) { fehler += ImportKern.Fehler(r.nr, "datum", z.valueFor(r, "datum")); continue }
            val w = LinkedHashMap<String, Double>()
            var kaputt = false
            for (f in FELDER) if (z.hasEntry(f)) {
                val s = z.valueFor(r, f)
                if (s.isBlank()) continue
                val x = ImportKern.numberFrom(s, dk)
                if (x == null) { fehler += ImportKern.Fehler(r.nr, "zahl", s); kaputt = true; break }
                w[f] = x
            }
            if (kaputt) continue
            if (w.isEmpty()) { fehler += ImportKern.Fehler(r.nr, "feld", "umsatz"); continue }
            roh += tag to (z.valueFor(r, "periode") to w)
        }
        val ohneKennung = roh.all { it.second.first.isEmpty() }
        val istJahr = ohneKennung && isYearBySpacing(roh.map { it.first })
        val perioden = roh.map { (tag, pw) ->
            val k = pw.first.lowercase()
            val jahr = if (ohneKennung) istJahr else k in setOf("fy", "annual", "yearly", "year", "jahr", "a", "y")
            Periode(tag, jahr, pw.second)
        }
        return ImportKern.Ergebnis(Gelesen(mergeEntries(perioden), "", z.voreinstellung?.name.orEmpty()), fehler, zeilen.size)
    }

    // ------------------------------------------------------------ Fetch with own key

    class Antwort(val code: Int, val text: String?)

    fun interface Transport { suspend fun getOrFetch(url: String): Antwort }

    sealed interface Abruf {
        class Ok(val fund: Fund) : Abruf
        // art: schluessel, limit, netz, antwort, symbol, leer
        class Fehler(val art: String) : Abruf
    }

    // Address of an endpoint with the key; the text form of the call never shows it
    fun addressFrom(a: Adapter, ep: Endpunkt, aus: Ausgabe, symbol: String, schluessel: String): String {
        val u = ep.url.replace("{basis}", a.basis).replace("{symbol}", enc(symbol)).replace("{periode}", aus.wert)
        return u + (if ('?' in u) "&" else "?") + a.authName + "=" + enc(schluessel)
    }

    private fun enc(s: String): String = buildString { for (b in s.encodeToByteArray()) { val c = (b.toInt() and 0xFF).toChar(); if (c.isLetterOrDigit() && c.code < 128 || c in "-._~") append(c) else append('%').append("%02X".format(b.toInt() and 0xFF)) } }

    fun providerSymbol(a: Adapter, symbol: String): String? = if (a.symbolArt == "eodhd") NachrichtenApis.eodhdTicker(symbol) else symbol

    suspend fun fetchData(a: Adapter, symbol: String, schluessel: String, hole: Transport): Abruf {
        if (schluessel.isBlank()) return Abruf.Fehler("schluessel")
        val s = providerSymbol(a, symbol) ?: return Abruf.Fehler("symbol")
        val roh = ArrayList<Periode>()
        var waehrung = ""
        val geholt = HashMap<String, JsonElement?>()
        for (ep in a.endpunkte) for (aus in ep.ausgaben) {
            val url = addressFrom(a, ep, aus, s, schluessel)
            // Fetch the same address (without key) only once: EODHD delivers years and quarters in one response
            val ohneSchluessel = url.substringBefore(a.authName + "=")
            if (ohneSchluessel !in geholt) {
                val r = hole.getOrFetch(url)
                when {
                    r.code == 401 || r.code == 403 -> return Abruf.Fehler("schluessel")
                    r.code == 429 -> return Abruf.Fehler("limit")
                    r.code == 0 -> return Abruf.Fehler("netz")
                    r.code !in 200..299 || r.text == null -> return Abruf.Fehler("antwort")
                }
                geholt[ohneSchluessel] = runCatching { ImportKern.json.parseToJsonElement(r.text!!) }.getOrNull()
            }
            val root = geholt[ohneSchluessel] ?: return Abruf.Fehler("antwort")
            val ziel = navigateJson(root, if (ep.liste) ep.wurzel else aus.wurzel)
            val felder = ep.felder.mapValues { listOf(it.value) }
            val objs: List<Pair<String?, JsonObject>> = when {
                ep.liste -> (ziel as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> null to o } }
                else -> (ziel as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonObject)?.let { o -> k to o } }.orEmpty()
            }
            for ((k, o) in objs) {
                val p = periodFrom(o, k, felder, aus.jahr) ?: continue
                roh += p.first
                if (waehrung.isEmpty()) waehrung = p.second
            }
        }
        val z = mergeEntries(roh)
        if (z.isEmpty()) return Abruf.Fehler("leer")
        return Abruf.Ok(Fund(symbol.uppercase(), waehrung, a.name, z))
    }

    // ------------------------------------------------------------ Storage form

    fun encodeText(f: Fund): String {
        val b = StringBuilder("v1;").append(f.symbol).append(';').append(f.waehrung).append(';').append(f.quelle.replace(';', ' ')).append('\n')
        for (p in f.perioden) {
            b.append("p;").append(p.ende).append(';').append(if (p.jahr) "j" else "q")
            for ((k, v) in p.w) b.append(';').append(k).append('=').append(v)
            b.append('\n')
        }
        return b.toString()
    }

    fun decodeText(text: String): Fund? {
        val zl = text.split('\n')
        val k = zl.firstOrNull()?.split(';') ?: return null
        if (k.size < 4 || k[0] != "v1") return null
        val ps = ArrayList<Periode>()
        for (i in 1 until zl.size) {
            val p = zl[i].split(';')
            if (p.size < 4 || p[0] != "p") continue
            val w = LinkedHashMap<String, Double>()
            for (j in 3 until p.size) { val kv = p[j].split('='); if (kv.size == 2) kv[1].toDoubleOrNull()?.let { w[kv[0]] = it } }
            ps += Periode(p[1].toLongOrNull() ?: continue, p[2] == "j", w)
        }
        return Fund(k[1], k[2], k[3], ps)
    }

    fun id(symbol: String) = "fund-$symbol"

    fun saveFinding(f: Fund): Boolean {
        val alt = loadFrom(f.symbol)
        val z = if (alt == null) f else Fund(f.symbol, f.waehrung.ifEmpty { alt.waehrung }, f.quelle, mergeEntries(alt.perioden + f.perioden))
        val tage = z.perioden.map { it.ende }
        val zeitraum = ImportKern.dayText(tage.min()) + " " + ImportTexte.t("anl.bis") + " " + ImportKern.dayText(tage.max())
        return EigeneImporte.persist(EigeneImporte.Art.FUNDAMENTAL, id(z.symbol), z.symbol, z.symbol, z.perioden.size, zeitraum, encodeText(z))
    }

    @Volatile private var merk: Pair<Pair<Int, String>, Fund?>? = null

    fun loadFrom(symbol: String): Fund? {
        val s = symbol.uppercase()
        val st = EigeneImporte.stand.value
        merk?.takeIf { it.first == (st to s) }?.let { return it.second }
        val e = EigeneImporte.entriesOfKind(EigeneImporte.Art.FUNDAMENTAL).firstOrNull { it.kennung == s }
        val f = e?.let { EigeneImporte.readFrom(it.art, it.id) }?.let { decodeText(it) }
        merk = (st to s) to f
        return f
    }

    fun hasEntry(symbol: String): Boolean = EigeneImporte.entriesOfKind(EigeneImporte.Art.FUNDAMENTAL).any { it.kennung == symbol.uppercase() }

    // ------------------------------------------------------------ Effect on the profile

    private fun ms(tag: Long) = tag * TAG_MS + TAG_MS / 2

    // The latest reports that together make twelve months: four quarters, for half-year reports two. null if something is missing
    // in between or the spacings do not fit (then the last fiscal year applies).
    internal fun trailingTwelveMonths(berichte: List<Periode>): List<Periode>? {
        fun spreadOf(n: Int) = berichte.takeLast(n).takeIf { it.size == n }?.let { it.last().ende - it.first().ende }
        val halb = spreadOf(2)
        return when {
            spreadOf(4).let { it != null && it in 240L..310L } -> berichte.takeLast(4)
            halb != null && halb in 160L..205L -> berichte.takeLast(2)
            else -> null
        }
    }

    // The profile with the own figures: annual and quarterly series, revenue, earnings, EBITDA, EPS and balance sheet items.
    // Without a profile of the price source a profile is created from these figures only. Without own data p stays as it is.
    fun applyTo(symbol: String, p: MarketApi.Profile?): MarketApi.Profile? {
        val f = loadFrom(symbol) ?: return p
        val jahre = f.perioden.filter { it.jahr }.sortedBy { it.ende }
        val quartale = f.perioden.filter { !it.jahr }.sortedBy { it.ende }
        if (jahre.isEmpty() && quartale.isEmpty()) return p
        fun toFinPeriod(x: Periode, label: String) = MarketApi.FinPeriod(label, ms(x.ende), x.w["umsatz"] ?: 0.0, x.w["gewinn"] ?: 0.0, x.w["brutto"] ?: 0.0, x.w["betrieb"] ?: 0.0)
        val y = jahre.filter { it.w.containsKey("umsatz") || it.w.containsKey("gewinn") }.map { toFinPeriod(it, ImportKern.dayText(it.ende).take(4)) }
        val q = quartale.filter { it.w.containsKey("umsatz") || it.w.containsKey("gewinn") }.map { toFinPeriod(it, ImportKern.dayText(it.ende)) }
        // Last four quarters as trailing twelve months, otherwise the last fiscal year
        val ttm = trailingTwelveMonths(quartale)
        fun totalOf(k: String): Double? = ttm?.let { l -> if (l.all { it.w.containsKey(k) }) l.sumOf { it.w[k]!! } else null } ?: jahre.lastOrNull()?.w?.get(k)
        fun lastValueOf(k: String): Double? = f.perioden.sortedBy { it.ende }.lastOrNull { it.w.containsKey(k) }?.w?.get(k)
        val basis = p ?: MarketApi.Profile()
        return basis.copy(
            financialCurrency = f.waehrung.ifEmpty { basis.financialCurrency },
            yearly = if (y.isNotEmpty()) y.takeLast(12) else basis.yearly,
            quarterly = if (q.isNotEmpty()) q.takeLast(16) else basis.quarterly,
            revenue = totalOf("umsatz") ?: basis.revenue,
            netIncome = totalOf("gewinn") ?: basis.netIncome,
            ebitda = totalOf("ebitda") ?: basis.ebitda,
            eps = totalOf("eps") ?: basis.eps,
            totalAssets = lastValueOf("aktiva") ?: basis.totalAssets,
            totalDebt = lastValueOf("schulden") ?: basis.totalDebt,
            equity = lastValueOf("eigenkapital") ?: basis.equity,
            totalCash = lastValueOf("kasse") ?: basis.totalCash,
            operatingCashflow = totalOf("cfbetrieb") ?: basis.operatingCashflow,
            freeCashflow = totalOf("fcf") ?: basis.freeCashflow,
        )
    }

    // ------------------------------------------------------------ Session

    fun sessionOf(dateiname: String, daten: ByteArray): ImportFormate.Sitzung? {
        val kopf = String(daten, 0, minOf(daten.size, 64), Charsets.ISO_8859_1).trimStart('\uFEFF', 'ï', '»', '¿', ' ', '\n', '\r', '\t')
        val json = kopf.startsWith("{") || kopf.startsWith("[")
        val vorgabe = ImportKern.tickerFromFileName(dateiname, ersatz = false, max = 16)
        var jsonGelesen: Gelesen? = null
        var t: ImportKern.Tabelle? = null
        var v0: Vorschau? = null
        if (json) jsonGelesen = fundamentalsFromJson(KursDatei.decodeText(daten)) ?: return null
        else { t = ImportKern.tableOf(daten); v0 = previewOf(t) ?: return null }
        val schema = if (json) null else ImportKern.importSchema(FORMAT)
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.FUNDAMENTAL
            var v = v0
            var symbol = vorgabe
            var waehrung = jsonGelesen?.waehrung.orEmpty().ifEmpty { KursDatei.currencyOf(vorgabe).let { if (it == "GBp") "GBP" else it } }
            override fun columnOf(feld: String, spalte: Int?) { val tt = t ?: return; v = previewOf(tt, v!!.zuordnung.mit(feld, spalte)) ?: v }
            override fun parameter(id: String, wert: String) {
                if (id == "symbol") symbol = ImportKern.identifierOf(wert, 16) else waehrung = wert.trim().uppercase().take(3)
            }
            private fun contentOf(): ImportKern.Ergebnis<Gelesen> = if (json) ImportKern.Ergebnis(jsonGelesen!!, emptyList(), jsonGelesen!!.perioden.size) else parseFundamentalCsv(v!!)
            override fun modelOf(): ImportFormate.Modell {
                val e = contentOf()
                val g = e.daten
                val summe = ArrayList<String>()
                summe += ImportTexte.t("fund.perioden", g.perioden.count { it.jahr }.toString(), g.perioden.count { !it.jahr }.toString())
                if (g.perioden.isNotEmpty()) summe += ImportTexte.t("intra.zeitraum", ImportKern.dayText(g.perioden.first().ende), ImportKern.dayText(g.perioden.last().ende))
                val felder = g.perioden.flatMap { it.w.keys }.distinct()
                if (felder.isNotEmpty()) summe += ImportTexte.t("fund.felder", felder.joinToString(", ") { ImportTexte.t("feld.$it") })
                val params = listOf(ImportFormate.Param("symbol", symbol, true), ImportFormate.Param("waehrung", waehrung, false))
                val ok = symbol.isNotEmpty() && g.perioden.isNotEmpty()
                return if (json) ImportFormate.Modell(FORMAT, g.quelle, emptyList(), emptyList(), params, emptyList(), emptyList(), summe, emptyList(), 0, ok)
                else ImportFormate.modelWithTable(FORMAT, v!!.zuordnung, t!!, schema!!, params, summe, e.fehler, ok, listOf("datum", "periode") + FELDER.filter { v!!.zuordnung.hasEntry(it) })
            }
            override fun persist(): Int {
                val g = contentOf().daten
                if (g.perioden.isEmpty() || symbol.isEmpty()) return 0
                val f = Fund(symbol, waehrung.ifBlank { g.waehrung }, g.quelle.ifBlank { "Datei" }, g.perioden)
                return if (saveFinding(f)) g.perioden.size else 0
            }
        }
    }
}
