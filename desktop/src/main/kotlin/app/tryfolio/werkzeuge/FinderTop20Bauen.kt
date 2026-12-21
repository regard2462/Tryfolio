package app.tryfolio.werkzeuge

import app.tryfolio.data.Candle
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.FinderRueckblick
import app.tryfolio.engine.FinderRueckblickMessung
import app.tryfolio.engine.FinderTop20
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

// Look back at the top 20 per month (tool, not part of the app): for every month end since 2012 up to the last
// completed month the top 20 by the real engine (four testable areas, see FinderRueckblick.IM_TEST),
// plus the total return to date (dividends reinvested, bought on the trading day after the reference date, equally weighted)
// against S&P 500 Total Return, MSCI World (URTH) and the average of the measured stocks. Writes
// assets/indikatoren/finder_top20.json (format and calculation: engine/FinderTop20.kt).
// Invocation: gradlew :desktop:finderTop20 [-Pcache=<folder>] [-Pfacts=<companyfacts.zip>]
// Frozen: reference dates already in the target file keep list, points, phase and coverage. Only
// return and series are recomputed. The cache (prices, dividends, financial statements, verdicts) is kept permanently outside
// build, price series are only extended. Fetches one after another with a pause, on 403 or 429 the run aborts.
// Sources: Yahoo (prices, dividends, verdicts), member list fja05680/sp500 (MIT), Wikipedia, SEC companyfacts (only from
// a locally stored file).

private const val PAUSE_NEU_MS = 2000L
private const val SPX_TR = "^SP500TR"
private const val SPX_ETF = "SPY"

fun main(args: Array<String>) {
    val ziel = File(args.getOrNull(0)?.ifBlank { null } ?: error("Ziel fehlt"))
    val ordner = File(args.getOrNull(1)?.ifBlank { null } ?: error("Zwischenspeicher fehlt")).apply { mkdirs() }
    val fakten = args.getOrNull(2)?.ifBlank { null }?.let { File(it) }?.takeIf { it.isFile }
    val katalog = File(args.getOrNull(3) ?: error("Katalog fehlt"))
    val secDatei = args.getOrNull(4)?.let { File(it) }
    val liste = FinderRueckblick.mitgliederLesen(File(args.getOrNull(5) ?: error("Mitgliederliste fehlt")).readText())
        ?: error("Mitgliederliste unlesbar")
    val api = MarketApi()
    val heute = LocalDate.now(ZoneOffset.UTC).toEpochDay()
    val kat = Json.parseToJsonElement(katalog.readText()).jsonObject["aktien"]!!.jsonArray.map { it.jsonObject }
        .filter { it["c"]?.jsonPrimitive?.content == "US" }
        .associate { o -> o["s"]!!.jsonPrimitive.content to (o["n"]!!.jsonPrimitive.content to o["i"]!!.jsonPrimitive.content) }
    val alt = if (ziel.isFile) FinderTop20.lesen(ziel.readText()) else null
    System.err.println("Zieldatei: ${alt?.stichtage?.size ?: 0} eingefrorene Stichtage")

    runBlocking {
        suspend fun wiki(titel: String, datei: String): String {
            val f = File(ordner, "wiki/$datei")
            if (f.isFile && f.length() > 10_000) return f.readText()
            val a = api.anfrage("https://en.wikipedia.org/api/rest_v1/page/html/$titel", kopf = mapOf("Accept" to "text/html"), max = 8_000_000)
            delay(PAUSE_NEU_MS)
            val text = a.text?.takeIf { a.ok } ?: error("Wikipedia antwortet nicht (${a.code})")
            f.parentFile.mkdirs()
            f.writeText(text)
            return text
        }
        val heutige = lesenMitglieder(wiki("List_of_S%26P_500_companies", "sp500.html"), kat)
        val (aenderungen, frueher) = lesenAenderungen(wiki("Historical_components_of_the_S%26P_500", "historie.html"))
        val yahoo = FinderRueckblick.yahooJeAbschnitt(liste, aenderungen)

        // Comparisons
        val spx = kurseAktuell(api, ordner, SPX, heute)
        val msci = kurseAktuell(api, ordner, MSCI, heute)
        var trName = SPX_TR
        var spxTr = kurseAktuell(api, ordner, SPX_TR, heute)
        if (spxTr.size < 1000) { trName = SPX_ETF; spxTr = kurseAktuell(api, ordner, SPX_ETF, heute) }
        val divSpx = if (trName == SPX_TR) emptyList() else dividenden(api, ordner, trName, heute)
        val spxGesamt = gesamtReihe(spxTr, divSpx)
        val msciGesamt = gesamtReihe(msci, dividenden(api, ordner, MSCI, heute))
        val bis = minOf(FinderRueckblick.tag(spx.last().t), FinderRueckblick.tag(spxGesamt.last().t), FinderRueckblick.tag(msciGesamt.last().t))
        System.err.println("Datenende ${FinderRueckblick.datum(bis)}, S&P 500 Gesamtrendite aus $trName (${spxGesamt.size} Tage), URTH ${msciGesamt.size} Tage")

        // Reference dates: last trading day of each completed month since January 2012, with a trading day after it
        val ersterMonat = LocalDate.ofEpochDay(heute).withDayOfMonth(1)
        val tage = spx.map { FinderRueckblick.tag(it.t) }.distinct()
        val stichtage = tage.filter { it >= LocalDate.parse(START).toEpochDay() && LocalDate.ofEpochDay(it).withDayOfMonth(1) < ersterMonat }
            .groupBy { LocalDate.ofEpochDay(it).withDayOfMonth(1) }.values.map { it.max() }.sorted()
            .mapNotNull { t -> tage.firstOrNull { it > t && it <= bis }?.let { k -> t to k } }
        System.err.println("${stichtage.size} Stichtage (${FinderRueckblick.datum(stichtage.first().first)} bis ${FinderRueckblick.datum(stichtage.last().first)})")
        val ersterStichtag = liste.abschnitte.mapNotNull { a -> stichtage.firstOrNull { a.imIndex(it.first) }?.let { a to it.first } }.toMap()
        val alle = ersterStichtag.keys.map { yahoo.getValue(it) }.toSortedSet()
        System.err.println("${ersterStichtag.size} Abschnitte mit ${alle.size} Kuerzeln waren in der Zeit Mitglied")

        // Per stock prices (only extended), splits, verdicts, annual values
        val namen = heutige.associateBy { it.symbol }
        val eingaben = HashMap<String, FinderRueckblick.Eingaben>()
        val ohneKurse = ArrayList<String>()
        var umbenannt = 0
        for ((n, s) in alle.withIndex()) {
            val k = kurseAktuell(api, ordner, s, heute)
            if (k.size < 60) { ohneKurse += s; continue }
            if (ersterStichtag.none { (a, e) -> yahoo[a] == s && FinderRueckblick.kurseFuer(k, e) }) { umbenannt++; continue }
            val sp = splits(api, ordner, s)
            val ur = urteileAktuell(api, ordner, s, heute)
            val ab = if (FinderRueckblick.tag(k.last().t) >= LocalDate.parse("2023-01-01").toEpochDay()) yahooAbschluesse(api, ordner, s) else emptyList()
            val frueherName = frueher[s] ?: ersterStichtag.keys.firstNotNullOfOrNull { a -> if (yahoo[a] == s) frueher[FinderRueckblick.yahooKuerzel(a.kuerzel)] else null }
            val (name, branche) = kat[s] ?: ((namen[s]?.name ?: frueherName ?: s) to (namen[s]?.branche ?: ""))
            eingaben[s] = FinderRueckblick.Eingaben(s, name, branche.ifBlank { "?$s" }, k, ab, ur, sp)
            if (n % 50 == 0) System.err.println("${n + 1}/${alle.size} $s")
        }
        System.err.println("Mit Kursen: ${eingaben.size}, ohne Kurse bei Yahoo: ${ohneKurse.size}, Kuerzel heute anders belegt: $umbenannt")

        // Financial statements: from the local companyfacts.zip (then into the cache), otherwise from the cache
        if (fakten != null) {
            val cik = HashMap<Long, String>()
            heutige.forEach { m -> if (m.cik != null && m.symbol in eingaben) cik[m.cik] = m.symbol }
            secDatei?.takeIf { it.isFile }?.let { d ->
                runCatching {
                    Json.parseToJsonElement(d.readText()).jsonObject["geschaefte"]!!.jsonArray.forEach { g ->
                        val o = g.jsonObject
                        val k = o["k"]?.jsonPrimitive?.content?.let { FinderRueckblick.yahooKuerzel(it) } ?: return@forEach
                        val c = o["c"]?.jsonPrimitive?.content?.toLongOrNull() ?: return@forEach
                        if (k in eingaben && c !in cik) cik[c] = k
                    }
                }
            }
            val vergeben = cik.values.toHashSet()
            val nachName = eingaben.values.filter { it.symbol !in vergeben }
            val gelesen = FinderRueckblick.ausZip(fakten, { c, n -> cik[c] ?: nachName.firstOrNull { Gleichwerte.namenGleich(n, it.name) }?.symbol }, { eingaben[it]?.splits.orEmpty() })
            gelesen.forEach { (s, l) -> eingaben[s] = eingaben.getValue(s).copy(abschluesse = l); abschluesseSpeichern(ordner, s, l) }
            System.err.println("companyfacts: ${gelesen.size} Werte mit Abschluessen (in den Zwischenspeicher geschrieben)")
        } else {
            var n = 0
            eingaben.keys.toList().forEach { s -> abschluesseLesen(ordner, s)?.let { eingaben[s] = eingaben.getValue(s).copy(abschluesse = it); n++ } }
            System.err.println("Abschluesse aus dem Zwischenspeicher: $n Werte")
        }

        // Dividends for all stocks with a price
        var nd = 0
        for ((i, s) in eingaben.keys.sorted().withIndex()) {
            dividenden(api, ordner, s, heute)
            if (++nd % 100 == 0) System.err.println("Dividenden $nd/${eingaben.size}")
        }

        // Rate: new reference dates completely, frozen ones only if their average rate is missing from the cache
        val bewertetDatei = File(ordner, "bewertet.tsv")
        val bewertetAlt = if (bewertetDatei.isFile) bewertetDatei.readLines().mapNotNull { z -> z.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1].split(' ').filter { s -> s.isNotBlank() } } }.toMap() else emptyMap()
        val eingefroren = alt?.stichtage?.associateBy { it.t }.orEmpty()
        val gewichte = FinderRueckblick.testGewichte()
        val messbar = { a: FinderRueckblick.Abschnitt ->
            val s = yahoo.getValue(a)
            val e = ersterStichtag[a]
            s in eingaben && e != null && FinderRueckblick.kurseFuer(eingaben.getValue(s).kurse, e)
        }
        class Bew(val st: FinderTop20.Stichtag, val bewertet: List<String>)
        val zuRechnen = stichtage.filter { (t, _) -> FinderRueckblick.datum(t) !in eingefroren || FinderRueckblick.datum(t) !in bewertetAlt }
        System.err.println("Zu bewerten: ${zuRechnen.size} Stichtage")
        val bew = zuRechnen.parallelStream().map { (t, kauf) ->
            val (soll, mitglieder) = FinderRueckblick.zumStichtag(liste, yahoo, messbar, t)
            val daten = mitglieder.mapNotNull { s -> eingaben[s]?.let { FinderRueckblick.datenZum(it, t, spx) } }
            val bewertet = Aktienfinder.bewerten(daten, gewichte)
            val sortiert = bewertet.map { it to Aktienfinder.gesamt(it.bereiche, gewichte) }
                .sortedWith(compareByDescending<Pair<Aktienfinder.Ergebnis, Double>> { it.second }.thenBy { it.first.symbol }).take(FinderTop20.TOP)
            val bisMs = (t + 1) * FinderRueckblick.TAG_MS
            val mitUrteil = bewertet.count { e -> eingaben.getValue(e.symbol).urteile.any { bisMs - it.zeit in 0..(FinderRueckblick.ABDECKUNG_TAGE * FinderRueckblick.TAG_MS) } }
            val ana = if (bewertet.isEmpty()) 0.0 else mitUrteil.toDouble() / bewertet.size
            val dat = FinderRueckblick.IM_TEST.map { b -> if (bewertet.isEmpty()) 0 else Math.round(bewertet.count { it.bereiche[b] != null } * 100.0 / bewertet.size).toInt() }
            val st = FinderTop20.Stichtag(
                t = FinderRueckblick.datum(t), kauf = FinderRueckblick.datum(kauf), ph = FinderTop20.phase(ana), soll = soll, gem = mitglieder.size, bew = bewertet.size,
                ana = Math.round(ana * 100).toInt(), dat = dat, k = sortiert.map { it.first.symbol },
                p = sortiert.map { Math.round(it.second * 10).toInt() },
                b = sortiert.flatMap { (e, _) -> FinderRueckblick.IM_TEST.map { b -> e.bereiche[b]?.let { v -> Math.round(v).toInt() } ?: -1 } },
            )
            Bew(st, bewertet.map { it.symbol })
        }.toList().sortedBy { it.st.t }
        // Report the deviation of a frozen list from the recomputed one (the frozen one applies)
        bew.forEach { b -> eingefroren[b.st.t]?.let { e -> if (e.k != b.st.k) System.err.println("HINWEIS ${b.st.t}: eingefrorene Liste weicht von der Neurechnung ab, es gilt die eingefrorene") } }
        val bewertetNeu = HashMap(bewertetAlt)
        bew.forEach { bewertetNeu[it.st.t] = it.bewertet }
        bewertetDatei.writeText(bewertetNeu.toSortedMap().entries.joinToString("\n") { (t, l) -> "$t\t${l.joinToString(" ")}" } + "\n")
        val frisch = bew.associateBy { it.st.t }

        // Total return series
        val gesamt = HashMap<String, List<Candle>>()
        fun reihe(s: String): List<Candle>? = eingaben[s]?.let { e -> gesamt.getOrPut(s) { gesamtReihe(e.kurse, dividendenLesen(ordner, s)) } }
        val kosten = FinderRueckblickMessung.SPREAD_BPS / 20_000.0
        val aus = stichtage.map { (t, _) ->
            val td = FinderRueckblick.datum(t)
            val basis = eingefroren[td] ?: frisch.getValue(td).st
            val satz = bewertetNeu.getValue(td)
            FinderTop20.leistung(basis, bis, basis.k.map { reihe(it) }, spxGesamt, msciGesamt, satz.mapNotNull { reihe(it) }, kosten)
        }
        val zusammen = FinderTop20.zusammenfuehren(alt?.stichtage.orEmpty(), aus)
        // End values of all stocks in a list
        val wert = zusammen.flatMap { it.k }.toSortedSet().associateWith { s ->
            val g = reihe(s)!!
            val roh = eingaben.getValue(s).kurse
            FinderTop20.Ende(FinderTop20.sig(g.last().close), FinderTop20.sig(roh.last().close), FinderRueckblick.datum(FinderRueckblick.tag(g.last().t)))
        }
        fun ende(r: List<Candle>, roh: List<Candle>) = FinderTop20.Ende(FinderTop20.sig(r.last().close), FinderTop20.sig(roh.last().close), FinderRueckblick.datum(FinderRueckblick.tag(r.last().t)))
        val kopf = FinderTop20.Kopf(
            stand = LocalDate.ofEpochDay(heute).toString(), bis = FinderRueckblick.datum(bis), mitgliederStand = liste.stand,
            gewichte = FinderRueckblick.aktuelleGewichte(), bereiche = FinderRueckblick.IM_TEST.map { it.name },
            vergleich = mapOf("spx" to trName, "msci" to MSCI), vergleichEnde = mapOf("spx" to ende(spxGesamt, spxTr), "msci" to ende(msciGesamt, msci)),
            kostenKauf = FinderRueckblickMessung.SPREAD_BPS / 2.0,
            phasen = mapOf("B" to FinderTop20.PHASE_B_AB, "C" to FinderTop20.PHASE_C_AB), werte = wert,
        )
        ziel.parentFile?.mkdirs()
        // The file contains no prices: end values and index values on the purchase day only in memory
        ziel.writeText(FinderTop20.schreiben(FinderTop20.ohneKurse(FinderTop20.Datei(kopf, zusammen))))
        System.err.println("Geschrieben: ${ziel.length() / 1024} KB, ${zusammen.size} Stichtage, ${wert.size} Werte")
        val z = FinderTop20.zusammenfassen(zusammen, kopf.bis)
        System.err.println("Depot schlaegt S&P 500 TR an ${z.schlagen} von ${z.anzahl} Stichtagen, mittlere Differenz ${z.mittel}, Median ${z.median}")
        File(ordner, "ohne_kurse.txt").writeText(ohneKurse.joinToString("\n"))
    }
}

// Total return series like StrategieLabor.ertragsreihe (reinvestment on the ex-date at the closing price, Analysis.thesaurierend), but with
// the upper limit at the whole price instead of half: genuine special dividends (such as 12 dollars at a price of 22 dollars) count,
// events from the whole price upwards are treated as data errors. Applies to US stocks, which have no pence errors.
private fun gesamtReihe(kerzen: List<Candle>, ausschuettungen: List<MarketApi.DividendEvent>): List<Candle> {
    if (kerzen.isEmpty() || ausschuettungen.isEmpty()) return kerzen
    val brauchbar = ausschuettungen.filter { e ->
        val kurs = app.tryfolio.engine.Analysis.closeFrom(kerzen, e.exDate)?.close
        kurs != null && e.amount.isFinite() && e.amount > 0 && e.amount < kurs
    }
    return app.tryfolio.engine.Analysis.thesaurierend(kerzen, brauchbar)
}

// ------------------------------------------------------------ Cache with catch-up

private fun speichern(f: File, text: String) {
    f.parentFile.mkdirs()
    val t = File(f.parentFile, f.name + ".tmp")
    t.writeText(text)
    if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
}

private fun kurseLesen(f: File): List<Candle> = f.readLines().mapNotNull { z ->
    val p = z.split(';')
    val t = p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
    val c = p.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
    Candle(t, c, c, c, c)
}.sortedBy { it.t }

private fun kurseText(k: List<Candle>) = k.joinToString("\n") { "${it.t};${it.close}" }

// Daily prices: new ones from Yahoo, existing ones only extended (never replaced, unless a split has shifted the basis). It never
// appends the current day. Stocks without a candle for 45 days count as dropped out and remain untouched.
private suspend fun kurseAktuell(api: MarketApi, ordner: File, s: String, heute: Long): List<Candle> {
    val f = File(ordner, "kurse/${dateiname(s)}.csv")
    val jetzt = System.currentTimeMillis() / 1000
    // Directly from the chart endpoint (daily candles, close), one fetch per call; network errors and error codes return empty
    suspend fun holen(von: Long): List<Candle> {
        val a = api.anfrage("$Q1/v8/finance/chart/${java.net.URLEncoder.encode(s, "UTF-8")}?interval=1d&period1=$von&period2=$jetzt")
        abbruchBeiSperre(a.code)
        if (!a.ok) return emptyList()
        val r = runCatching { (Json.parseToJsonElement(a.text!!).jsonObject["chart"]!!.jsonObject["result"] as JsonArray).first().jsonObject }.getOrNull() ?: return emptyList()
        val ts = (r["timestamp"] as? JsonArray)?.map { it.jsonPrimitive.content.toLong() } ?: return emptyList()
        val cl = ((r["indicators"]?.jsonObject?.get("quote") as? JsonArray)?.firstOrNull()?.jsonObject?.get("close") as? JsonArray) ?: return emptyList()
        return ts.indices.mapNotNull { i ->
            val c = (cl.getOrNull(i) as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            Candle(ts[i] * 1000L, c, c, c, c)
        }.filter { FinderRueckblick.tag(it.t) < heute }
    }
    if (!f.isFile) {
        val k = holen(0L)
        delay(PAUSE_NEU_MS)
        if (k.isEmpty()) {
            // Record empty only if Yahoo does not know the ticker (404), not on a network error
            val a = api.anfrage("$Q1/v8/finance/chart/${java.net.URLEncoder.encode(s, "UTF-8")}?interval=1mo&range=1mo")
            delay(PAUSE_NEU_MS)
            abbruchBeiSperre(a.code)
            if (a.code != 404 && a.code != 200) return emptyList()
        }
        speichern(f, kurseText(k))
        return k
    }
    val alt = kurseLesen(f)
    if (alt.isEmpty()) {
        // Empty file: the old run also wrote it on network errors. Check once, the result is in _geprueft.tsv.
        val marke = File(ordner, "kurse/_geprueft.tsv")
        val bekannt = if (marke.isFile) marke.readLines().map { it.substringBefore('\t') }.toHashSet() else hashSetOf()
        if (s in bekannt) return alt
        val k = holen(0L)
        delay(PAUSE_NEU_MS)
        var code = 200
        if (k.isEmpty()) {
            val a = api.anfrage("$Q1/v8/finance/chart/${java.net.URLEncoder.encode(s, "UTF-8")}?interval=1mo&range=1mo")
            delay(PAUSE_NEU_MS)
            abbruchBeiSperre(a.code)
            code = a.code
            if (code != 404 && code != 200) return alt
        }
        marke.parentFile.mkdirs()
        marke.appendText("$s\t$code\t${k.size}\n")
        if (k.isNotEmpty()) speichern(f, kurseText(k))
        return k
    }
    val letzter = FinderRueckblick.tag(alt.last().t)
    if (letzter >= heute - 1 || letzter < heute - 45) return alt
    val neu = holen(alt.last().t / 1000 - 5 * 86_400L)
    delay(PAUSE_NEU_MS)
    if (neu.isEmpty()) return alt
    val gleich = neu.firstOrNull { FinderRueckblick.tag(it.t) == letzter }
    if (gleich != null && Math.abs(gleich.close / alt.last().close - 1.0) > 0.005) {
        System.err.println("Split oder Korrektur bei $s, Reihe neu geholt")
        val voll = holen(0L)
        delay(PAUSE_NEU_MS)
        if (voll.size < alt.size * 0.9) return alt
        speichern(f, kurseText(voll))
        return voll
    }
    val plus = neu.filter { it.t > alt.last().t }
    if (plus.isEmpty()) return alt
    val aus = alt + plus
    speichern(f, kurseText(aus))
    return aus
}

// Dividends (ex-date in ms; amount per share, adjusted for splits like the prices) from the chart endpoint, monthly candles
// keep the response small. Plus Yahoo's adjusted monthly closing prices (adjmonat) for the cross-check. For a
// file older than 20 days only newer ex-dates are added.
private suspend fun dividenden(api: MarketApi, ordner: File, s: String, heute: Long): List<MarketApi.DividendEvent> {
    val f = File(ordner, "dividenden/${dateiname(s)}.csv")
    val vorhanden = if (f.isFile) dividendenLesen(ordner, s) else null
    val frisch = f.isFile && (System.currentTimeMillis() - f.lastModified()) < 20L * 86_400_000L
    if (vorhanden != null && (frisch || FinderRueckblick.tag(kurseLesenOderLeer(ordner, s).lastOrNull()?.t ?: 0L) < heute - 45)) return vorhanden
    val bis = System.currentTimeMillis() / 1000
    var a: MarketApi.Antwort? = null
    for (versuch in 1..3) {
        a = api.anfrage("$Q1/v8/finance/chart/${java.net.URLEncoder.encode(s, "UTF-8")}?interval=1mo&period1=0&period2=$bis&events=div")
        delay(PAUSE_NEU_MS)
        abbruchBeiSperre(a.code)
        if (a.ok || a.code == 404) break
        delay(5_000L * versuch)
    }
    val antwort = a!!
    if (!antwort.ok) {
        if (antwort.code == 404) { if (vorhanden == null) speichern(f, ""); return vorhanden.orEmpty() }
        error("Dividenden von $s nicht abrufbar (Code ${antwort.code}), Abbruch, ein zweiter Lauf macht weiter")
    }
    val r = runCatching { (Json.parseToJsonElement(antwort.text!!).jsonObject["chart"]!!.jsonObject["result"] as JsonArray).first().jsonObject }.getOrNull()
    val neu = ((r?.get("events") as? JsonObject)?.get("dividends") as? JsonObject)?.values.orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val t = (o["date"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
        val b = (o["amount"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
        MarketApi.DividendEvent(t.toLong() * 1000L, b)
    }.sortedBy { it.exDate }
    // Append only: older events of the file stay, from the response only newer ones count
    val letzte = vorhanden?.lastOrNull()?.exDate ?: Long.MIN_VALUE
    val aus = vorhanden.orEmpty() + neu.filter { it.exDate > letzte }
    speichern(f, aus.joinToString("\n") { "${it.exDate};${it.amount}" })
    // Adjusted monthly closes for the cross-check (only at the first fetch)
    if (vorhanden == null) runCatching {
        val ts = (r!!["timestamp"] as JsonArray).map { it.jsonPrimitive.content.toLong() }
        val adj = ((r["indicators"]!!.jsonObject["adjclose"] as JsonArray).first().jsonObject["adjclose"] as JsonArray).map { it.jsonPrimitive.content.toDoubleOrNull() }
        val cl = ((r["indicators"]!!.jsonObject["quote"] as JsonArray).first().jsonObject["close"] as JsonArray).map { it.jsonPrimitive.content.toDoubleOrNull() }
        speichern(File(ordner, "adjmonat/${dateiname(s)}.csv"), ts.indices.filter { adj.getOrNull(it) != null && cl.getOrNull(it) != null }.joinToString("\n") { "${ts[it]};${adj[it]};${cl[it]}" })
    }
    return aus
}

private fun kurseLesenOderLeer(ordner: File, s: String): List<Candle> {
    val f = File(ordner, "kurse/${dateiname(s)}.csv")
    return if (f.isFile) kurseLesen(f) else emptyList()
}

private fun dividendenLesen(ordner: File, s: String): List<MarketApi.DividendEvent> {
    val f = File(ordner, "dividenden/${dateiname(s)}.csv")
    if (!f.isFile) return emptyList()
    return f.readLines().mapNotNull { z ->
        val p = z.split(';')
        MarketApi.DividendEvent(p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null, p.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null)
    }.sortedBy { it.exDate }
}

// Verdicts: the old cache stays, for a file more than 25 days old it is supplemented from Yahoo (union).
private suspend fun urteileAktuell(api: MarketApi, ordner: File, s: String, heute: Long): List<app.tryfolio.engine.Analystenbilanz.Urteil> =
    urteile(api, ordner, s)

// Financial statements in the cache: ende;FELD;bekannt;wert
private fun abschluesseSpeichern(ordner: File, s: String, l: List<FinderRueckblick.Abschluss>) {
    speichern(File(ordner, "abschluesse/${dateiname(s)}.tsv"), l.joinToString("\n") { a ->
        a.felder.entries.joinToString("\n") { (f, w) -> "${a.ende};${f.name};${w.bekannt};${w.wert}" }.ifEmpty { "${a.ende};-;0;0" }
    })
}

private fun abschluesseLesen(ordner: File, s: String): List<FinderRueckblick.Abschluss>? {
    val f = File(ordner, "abschluesse/${dateiname(s)}.tsv")
    if (!f.isFile) return null
    val je = LinkedHashMap<String, HashMap<FinderRueckblick.Feld, FinderRueckblick.Wert>>()
    f.readLines().forEach { z ->
        val p = z.split(';')
        if (p.size < 4) return@forEach
        val m = je.getOrPut(p[0]) { HashMap() }
        val feld = FinderRueckblick.Feld.entries.firstOrNull { it.name == p[1] } ?: return@forEach
        m[feld] = FinderRueckblick.Wert(p[2].toLongOrNull() ?: return@forEach, p[3].toDoubleOrNull() ?: return@forEach)
    }
    return je.map { (e, m) -> FinderRueckblick.Abschluss(e, m) }.takeIf { it.isNotEmpty() }
}
