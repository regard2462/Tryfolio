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

// Europaeische (und weitere) Fundamentaldaten ueber Financial Modeling Prep oder EODHD, mit dem eigenen Schluessel der
// Person, oder als Import eines CSV- oder JSON-Exports. Die Adapter stehen deklarativ in assets/import/adapter-*.json (Adresse,
// Parameter, Pfade der Felder), derselbe Feldvorrat liest auch die Exportdateien. Das Ergebnis ergaenzt das Profil des Werts
// (Finanzen, Kennzahlen), eigene Daten haben Vorrang vor der Kursquelle. Der Schluessel liegt nur im Tresor des Geraets, steht nur
// in der Adresse des einen Anbieters und in keiner Meldung.
object ImportFundamental {
    const val FORMAT = "fundamental"
    private const val TAG_MS = 86_400_000L

    val FELDER = listOf("umsatz", "brutto", "betrieb", "gewinn", "ebitda", "eps", "aktiva", "schulden", "eigenkapital", "kasse", "cfbetrieb", "fcf")

    // ende in Tagen seit 1970, jahr: Geschaeftsjahr (sonst Quartal), w: Wert je Feld in der Berichtswaehrung
    class Periode(val ende: Long, val jahr: Boolean, val w: Map<String, Double>)

    class Fund(val symbol: String, val waehrung: String, val quelle: String, val perioden: List<Periode>)

    // ------------------------------------------------------------ Adapter

    class Ausgabe(val jahr: Boolean, val wert: String, val wurzel: String)

    class Endpunkt(val art: String, val url: String, val ausgaben: List<Ausgabe>, val liste: Boolean, val wurzel: String, val datum: String, val waehrung: String, val felder: Map<String, String>)

    class Adapter(val id: String, val name: String, val authName: String, val basis: String, val symbolArt: String, val endpunkte: List<Endpunkt>)

    val ADAPTER = listOf("fmp", "eodhd")

    @Volatile var adapterLeser: (String) -> String = { app.tryfolio.plattform.Plattform.asset(it).decodeToString() }

    fun adapter(id: String): Adapter {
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

    // Alle Namen eines Felds in allen Adaptern (FMP und EODHD benennen es verschieden)
    private fun feldNamen(): Map<String, List<String>> {
        val m = HashMap<String, MutableList<String>>()
        for (id in ADAPTER) for (ep in adapter(id).endpunkte) for ((k, v) in ep.felder) m.getOrPut(k) { ArrayList() }.add(v)
        return m
    }

    private fun JsonElement?.zahl(): Double? = (this as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun navigieren(root: JsonElement, pfad: String): JsonElement? {
        var e: JsonElement? = root
        if (pfad.isEmpty()) return e
        for (teil in pfad.split('.')) e = (e as? JsonObject)?.get(teil)
        return e
    }

    // Ein Objekt der Antwort: Berichtstag und die Felder aus dem Feldvorrat; null ohne Datum oder ohne jeden Wert
    private fun periodeAus(o: JsonObject, schluessel: String?, felder: Map<String, List<String>>, jahr: Boolean): Pair<Periode, String>? {
        val d = listOf("date", "fiscalDateEnding", "endDate", "datum").firstNotNullOfOrNull { (o[it] as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() && s != "null" } } ?: schluessel
        val tag = d?.let { ImportKern.tag(it, false) } ?: return null
        val w = LinkedHashMap<String, Double>()
        for ((k, namen) in felder) for (n in namen) { o[n].zahl()?.let { w[k] = it; break } }
        if (w.isEmpty()) return null
        val waehrung = listOf("reportedCurrency", "currency_symbol", "currency").firstNotNullOfOrNull { (o[it] as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.length == 3 } }.orEmpty()
        return Periode(tag, jahr, w) to waehrung
    }

    // Abstand der Berichtstage: ab 270 Tagen im Schnitt ein Geschaeftsjahr
    private fun jahrAusAbstand(tage: List<Long>): Boolean {
        val s = tage.sorted()
        if (s.size < 2) return false
        val abst = (1 until s.size).map { s[it] - s[it - 1] }.sorted()
        return abst[abst.size / 2] >= 270
    }

    class Gelesen(val perioden: List<Periode>, val waehrung: String, val quelle: String)

    // JSON aus einer Exportdatei oder einer Antwort: Liste (FMP), Financials (EODHD gesamt), yearly und quarterly (EODHD gefiltert)
    fun ausJson(text: String): Gelesen? {
        val root = runCatching { ImportKern.json.parseToJsonElement(text) }.getOrNull() ?: return null
        val felder = feldNamen()
        val roh = ArrayList<Periode>()
        var waehrung = ""
        var quelle = ""
        fun sammeln(p: Pair<Periode, String>?, liste: MutableList<Periode>) { if (p != null) { liste += p.first; if (waehrung.isEmpty()) waehrung = p.second } }
        fun karte(o: JsonObject) {
            for ((art, istJahr) in listOf("yearly" to true, "quarterly" to false)) {
                val d = o[art] as? JsonObject ?: continue
                for ((k, v) in d) (v as? JsonObject)?.let { sammeln(periodeAus(it, k, felder, istJahr), roh) }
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
                    val p = periodeAus(o, null, felder, jahr ?: false) ?: continue
                    if (waehrung.isEmpty()) waehrung = p.second
                    items += p.first to jahr
                }
                // Ohne Angabe je Zeile entscheidet der Abstand der Berichtstage
                val istJahr = jahrAusAbstand(items.filter { it.second == null }.map { it.first.ende })
                for ((p, j) in items) roh += if (j == null) Periode(p.ende, istJahr, p.w) else p
            }
            root is JsonObject && root["Financials"] is JsonObject -> {
                quelle = "EODHD"
                for (art in listOf("Income_Statement", "Balance_Sheet", "Cash_Flow")) (root["Financials"] as JsonObject)[art]?.let { (it as? JsonObject)?.let(::karte) }
            }
            root is JsonObject && (root["yearly"] != null || root["quarterly"] != null) -> { quelle = "EODHD"; karte(root) }
            root is JsonObject && root["Income_Statement"] is JsonObject -> {
                quelle = "EODHD"
                for (art in listOf("Income_Statement", "Balance_Sheet", "Cash_Flow")) (root[art] as? JsonObject)?.let(::karte)
            }
            else -> return null
        }
        val z = zusammenfuehren(roh)
        return if (z.isEmpty()) null else Gelesen(z, waehrung, quelle)
    }

    // Gleiche Berichtsperiode aus mehreren Teilen (Gewinn, Bilanz, Cashflow) zu einer vereinen
    fun zusammenfuehren(l: List<Periode>): List<Periode> {
        val m = LinkedHashMap<Pair<Boolean, Long>, MutableMap<String, Double>>()
        for (p in l) m.getOrPut(p.jahr to p.ende) { LinkedHashMap() }.putAll(p.w)
        return m.map { (k, w) -> Periode(k.second, k.first, w) }.sortedBy { it.ende }
    }

    // ------------------------------------------------------------ CSV

    class Vorschau(val zuordnung: ImportKern.Zuordnung, val tabelle: ImportKern.Tabelle)

    fun vorschau(t: ImportKern.Tabelle, z: ImportKern.Zuordnung? = null): Vorschau? {
        val zu = z ?: ImportKern.zuordnen(t, ImportKern.schema(FORMAT)) ?: return null
        return if (FELDER.any { zu.hat(it) }) Vorschau(zu, t) else null
    }

    fun lesenCsv(v: Vorschau): ImportKern.Ergebnis<Gelesen> {
        val z = v.zuordnung
        val dk = ImportKern.dezimalKomma(v.tabelle, z, FELDER)
        val zeilen = ImportKern.datenzeilen(v.tabelle, z)
        val tagZuerst = KursDatei.tagZuerstErkennen(zeilen.mapNotNull { r -> z.spalten["datum"]?.let { r.felder.getOrNull(it) } })
        val fehler = ArrayList<ImportKern.Fehler>()
        val roh = ArrayList<Pair<Long, Pair<String, Map<String, Double>>>>()
        for (r in zeilen) {
            if (r.felder.count { it.isNotBlank() } < 2) continue
            val tag = ImportKern.tag(z.wert(r, "datum"), tagZuerst)
            if (tag == null) { fehler += ImportKern.Fehler(r.nr, "datum", z.wert(r, "datum")); continue }
            val w = LinkedHashMap<String, Double>()
            var kaputt = false
            for (f in FELDER) if (z.hat(f)) {
                val s = z.wert(r, f)
                if (s.isBlank()) continue
                val x = ImportKern.zahl(s, dk)
                if (x == null) { fehler += ImportKern.Fehler(r.nr, "zahl", s); kaputt = true; break }
                w[f] = x
            }
            if (kaputt) continue
            if (w.isEmpty()) { fehler += ImportKern.Fehler(r.nr, "feld", "umsatz"); continue }
            roh += tag to (z.wert(r, "periode") to w)
        }
        val ohneKennung = roh.all { it.second.first.isEmpty() }
        val istJahr = ohneKennung && jahrAusAbstand(roh.map { it.first })
        val perioden = roh.map { (tag, pw) ->
            val k = pw.first.lowercase()
            val jahr = if (ohneKennung) istJahr else k in setOf("fy", "annual", "yearly", "year", "jahr", "a", "y")
            Periode(tag, jahr, pw.second)
        }
        return ImportKern.Ergebnis(Gelesen(zusammenfuehren(perioden), "", z.voreinstellung?.name.orEmpty()), fehler, zeilen.size)
    }

    // ------------------------------------------------------------ Abruf mit eigenem Schluessel

    class Antwort(val code: Int, val text: String?)

    fun interface Transport { suspend fun hole(url: String): Antwort }

    sealed interface Abruf {
        class Ok(val fund: Fund) : Abruf
        // art: schluessel, limit, netz, antwort, symbol, leer
        class Fehler(val art: String) : Abruf
    }

    // Adresse eines Endpunkts mit dem Schluessel; die Textform des Aufrufs zeigt ihn nie
    fun adresse(a: Adapter, ep: Endpunkt, aus: Ausgabe, symbol: String, schluessel: String): String {
        val u = ep.url.replace("{basis}", a.basis).replace("{symbol}", enc(symbol)).replace("{periode}", aus.wert)
        return u + (if ('?' in u) "&" else "?") + a.authName + "=" + enc(schluessel)
    }

    private fun enc(s: String): String = buildString { for (b in s.encodeToByteArray()) { val c = (b.toInt() and 0xFF).toChar(); if (c.isLetterOrDigit() && c.code < 128 || c in "-._~") append(c) else append('%').append("%02X".format(b.toInt() and 0xFF)) } }

    fun anbieterSymbol(a: Adapter, symbol: String): String? = if (a.symbolArt == "eodhd") NachrichtenApis.eodhdTicker(symbol) else symbol

    suspend fun abrufen(a: Adapter, symbol: String, schluessel: String, hole: Transport): Abruf {
        if (schluessel.isBlank()) return Abruf.Fehler("schluessel")
        val s = anbieterSymbol(a, symbol) ?: return Abruf.Fehler("symbol")
        val roh = ArrayList<Periode>()
        var waehrung = ""
        val geholt = HashMap<String, JsonElement?>()
        for (ep in a.endpunkte) for (aus in ep.ausgaben) {
            val url = adresse(a, ep, aus, s, schluessel)
            // Gleiche Adresse (ohne Schluessel) nur einmal holen: EODHD liefert Jahre und Quartale in einer Antwort
            val ohneSchluessel = url.substringBefore(a.authName + "=")
            if (ohneSchluessel !in geholt) {
                val r = hole.hole(url)
                when {
                    r.code == 401 || r.code == 403 -> return Abruf.Fehler("schluessel")
                    r.code == 429 -> return Abruf.Fehler("limit")
                    r.code == 0 -> return Abruf.Fehler("netz")
                    r.code !in 200..299 || r.text == null -> return Abruf.Fehler("antwort")
                }
                geholt[ohneSchluessel] = runCatching { ImportKern.json.parseToJsonElement(r.text!!) }.getOrNull()
            }
            val root = geholt[ohneSchluessel] ?: return Abruf.Fehler("antwort")
            val ziel = navigieren(root, if (ep.liste) ep.wurzel else aus.wurzel)
            val felder = ep.felder.mapValues { listOf(it.value) }
            val objs: List<Pair<String?, JsonObject>> = when {
                ep.liste -> (ziel as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> null to o } }
                else -> (ziel as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonObject)?.let { o -> k to o } }.orEmpty()
            }
            for ((k, o) in objs) {
                val p = periodeAus(o, k, felder, aus.jahr) ?: continue
                roh += p.first
                if (waehrung.isEmpty()) waehrung = p.second
            }
        }
        val z = zusammenfuehren(roh)
        if (z.isEmpty()) return Abruf.Fehler("leer")
        return Abruf.Ok(Fund(symbol.uppercase(), waehrung, a.name, z))
    }

    // ------------------------------------------------------------ Speicherform

    fun kodieren(f: Fund): String {
        val b = StringBuilder("v1;").append(f.symbol).append(';').append(f.waehrung).append(';').append(f.quelle.replace(';', ' ')).append('\n')
        for (p in f.perioden) {
            b.append("p;").append(p.ende).append(';').append(if (p.jahr) "j" else "q")
            for ((k, v) in p.w) b.append(';').append(k).append('=').append(v)
            b.append('\n')
        }
        return b.toString()
    }

    fun dekodieren(text: String): Fund? {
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

    fun speicherFund(f: Fund): Boolean {
        val alt = laden(f.symbol)
        val z = if (alt == null) f else Fund(f.symbol, f.waehrung.ifEmpty { alt.waehrung }, f.quelle, zusammenfuehren(alt.perioden + f.perioden))
        val tage = z.perioden.map { it.ende }
        val zeitraum = ImportKern.tagText(tage.min()) + " " + ImportTexte.t("anl.bis") + " " + ImportKern.tagText(tage.max())
        return EigeneImporte.speichern(EigeneImporte.Art.FUNDAMENTAL, id(z.symbol), z.symbol, z.symbol, z.perioden.size, zeitraum, kodieren(z))
    }

    @Volatile private var merk: Pair<Pair<Int, String>, Fund?>? = null

    fun laden(symbol: String): Fund? {
        val s = symbol.uppercase()
        val st = EigeneImporte.stand.value
        merk?.takeIf { it.first == (st to s) }?.let { return it.second }
        val e = EigeneImporte.eintraegeDer(EigeneImporte.Art.FUNDAMENTAL).firstOrNull { it.kennung == s }
        val f = e?.let { EigeneImporte.lesen(it.art, it.id) }?.let { dekodieren(it) }
        merk = (st to s) to f
        return f
    }

    fun hat(symbol: String): Boolean = EigeneImporte.eintraegeDer(EigeneImporte.Art.FUNDAMENTAL).any { it.kennung == symbol.uppercase() }

    // ------------------------------------------------------------ Wirkung auf das Profil

    private fun ms(tag: Long) = tag * TAG_MS + TAG_MS / 2

    // Die letzten Berichte, die zusammen zwoelf Monate ergeben: vier Quartale, bei Halbjahresberichten zwei. null, wenn dazwischen
    // etwas fehlt oder die Abstaende nicht passen (dann gilt das letzte Geschaeftsjahr).
    internal fun zwoelfMonate(berichte: List<Periode>): List<Periode>? {
        fun spanne(n: Int) = berichte.takeLast(n).takeIf { it.size == n }?.let { it.last().ende - it.first().ende }
        val halb = spanne(2)
        return when {
            spanne(4).let { it != null && it in 240L..310L } -> berichte.takeLast(4)
            halb != null && halb in 160L..205L -> berichte.takeLast(2)
            else -> null
        }
    }

    // Das Profil mit den eigenen Zahlen: Jahres- und Quartalsreihen, Umsatz, Gewinn, EBITDA, Gewinn je Aktie und Bilanzposten.
    // Ohne Profil der Kursquelle entsteht ein Profil nur aus diesen Zahlen. Ohne eigene Daten bleibt p, wie es ist.
    fun anwenden(symbol: String, p: MarketApi.Profile?): MarketApi.Profile? {
        val f = laden(symbol) ?: return p
        val jahre = f.perioden.filter { it.jahr }.sortedBy { it.ende }
        val quartale = f.perioden.filter { !it.jahr }.sortedBy { it.ende }
        if (jahre.isEmpty() && quartale.isEmpty()) return p
        fun fin(x: Periode, label: String) = MarketApi.FinPeriod(label, ms(x.ende), x.w["umsatz"] ?: 0.0, x.w["gewinn"] ?: 0.0, x.w["brutto"] ?: 0.0, x.w["betrieb"] ?: 0.0)
        val y = jahre.filter { it.w.containsKey("umsatz") || it.w.containsKey("gewinn") }.map { fin(it, ImportKern.tagText(it.ende).take(4)) }
        val q = quartale.filter { it.w.containsKey("umsatz") || it.w.containsKey("gewinn") }.map { fin(it, ImportKern.tagText(it.ende)) }
        // Letzte vier Quartale als laufende zwoelf Monate, sonst das letzte Geschaeftsjahr
        val ttm = zwoelfMonate(quartale)
        fun summe(k: String): Double? = ttm?.let { l -> if (l.all { it.w.containsKey(k) }) l.sumOf { it.w[k]!! } else null } ?: jahre.lastOrNull()?.w?.get(k)
        fun letzter(k: String): Double? = f.perioden.sortedBy { it.ende }.lastOrNull { it.w.containsKey(k) }?.w?.get(k)
        val basis = p ?: MarketApi.Profile()
        return basis.copy(
            financialCurrency = f.waehrung.ifEmpty { basis.financialCurrency },
            yearly = if (y.isNotEmpty()) y.takeLast(12) else basis.yearly,
            quarterly = if (q.isNotEmpty()) q.takeLast(16) else basis.quarterly,
            revenue = summe("umsatz") ?: basis.revenue,
            netIncome = summe("gewinn") ?: basis.netIncome,
            ebitda = summe("ebitda") ?: basis.ebitda,
            eps = summe("eps") ?: basis.eps,
            totalAssets = letzter("aktiva") ?: basis.totalAssets,
            totalDebt = letzter("schulden") ?: basis.totalDebt,
            equity = letzter("eigenkapital") ?: basis.equity,
            totalCash = letzter("kasse") ?: basis.totalCash,
            operatingCashflow = summe("cfbetrieb") ?: basis.operatingCashflow,
            freeCashflow = summe("fcf") ?: basis.freeCashflow,
        )
    }

    // ------------------------------------------------------------ Sitzung

    fun sitzung(dateiname: String, daten: ByteArray): ImportFormate.Sitzung? {
        val kopf = String(daten, 0, minOf(daten.size, 64), Charsets.ISO_8859_1).trimStart('\uFEFF', 'ï', '»', '¿', ' ', '\n', '\r', '\t')
        val json = kopf.startsWith("{") || kopf.startsWith("[")
        val vorgabe = ImportKern.kuerzelAusName(dateiname, ersatz = false, max = 16)
        var jsonGelesen: Gelesen? = null
        var t: ImportKern.Tabelle? = null
        var v0: Vorschau? = null
        if (json) jsonGelesen = ausJson(KursDatei.dekodieren(daten)) ?: return null
        else { t = ImportKern.tabelle(daten); v0 = vorschau(t) ?: return null }
        val schema = if (json) null else ImportKern.schema(FORMAT)
        return object : ImportFormate.Sitzung {
            override val format = ImportFormate.FUNDAMENTAL
            var v = v0
            var symbol = vorgabe
            var waehrung = jsonGelesen?.waehrung.orEmpty().ifEmpty { KursDatei.waehrung(vorgabe).let { if (it == "GBp") "GBP" else it } }
            override fun spalte(feld: String, spalte: Int?) { val tt = t ?: return; v = vorschau(tt, v!!.zuordnung.mit(feld, spalte)) ?: v }
            override fun parameter(id: String, wert: String) {
                if (id == "symbol") symbol = ImportKern.kennung(wert, 16) else waehrung = wert.trim().uppercase().take(3)
            }
            private fun inhalt(): ImportKern.Ergebnis<Gelesen> = if (json) ImportKern.Ergebnis(jsonGelesen!!, emptyList(), jsonGelesen!!.perioden.size) else lesenCsv(v!!)
            override fun modell(): ImportFormate.Modell {
                val e = inhalt()
                val g = e.daten
                val summe = ArrayList<String>()
                summe += ImportTexte.t("fund.perioden", g.perioden.count { it.jahr }.toString(), g.perioden.count { !it.jahr }.toString())
                if (g.perioden.isNotEmpty()) summe += ImportTexte.t("intra.zeitraum", ImportKern.tagText(g.perioden.first().ende), ImportKern.tagText(g.perioden.last().ende))
                val felder = g.perioden.flatMap { it.w.keys }.distinct()
                if (felder.isNotEmpty()) summe += ImportTexte.t("fund.felder", felder.joinToString(", ") { ImportTexte.t("feld.$it") })
                val params = listOf(ImportFormate.Param("symbol", symbol, true), ImportFormate.Param("waehrung", waehrung, false))
                val ok = symbol.isNotEmpty() && g.perioden.isNotEmpty()
                return if (json) ImportFormate.Modell(FORMAT, g.quelle, emptyList(), emptyList(), params, emptyList(), emptyList(), summe, emptyList(), 0, ok)
                else ImportFormate.modellMitTabelle(FORMAT, v!!.zuordnung, t!!, schema!!, params, summe, e.fehler, ok, listOf("datum", "periode") + FELDER.filter { v!!.zuordnung.hat(it) })
            }
            override fun speichern(): Int {
                val g = inhalt().daten
                if (g.perioden.isEmpty() || symbol.isEmpty()) return 0
                val f = Fund(symbol, waehrung.ifBlank { g.waehrung }, g.quelle.ifBlank { "Datei" }, g.perioden)
                return if (speicherFund(f)) g.perioden.size else 0
            }
        }
    }
}
