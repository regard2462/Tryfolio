package app.tryfolio.market

import app.tryfolio.engine.NasdaqKette
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

// Calendar of Nasdaq, option chains, ETF holdings (providers and SEC N-PORT as fallback) and all built-in news feeds. Procedure and
// switches: KettenLiveBasis (tryfolio.live=kalender,etf,rss).
class Fassung0112DatenLiveTest : KettenLiveBasis() {

    private val ny = ZoneId.of("America/New_York")

    private fun nextUkWorkday(zurueck: Int): LocalDate {
        var t = LocalDate.now(ny).minusDays(zurueck.toLong())
        while (t.dayOfWeek == DayOfWeek.SATURDAY || t.dayOfWeek == DayOfWeek.SUNDAY) t = t.minusDays(1)
        return t
    }

    @Test fun fiscalToCalendarMonth() {
        assumeTrue(activeOnes("kalender"))
        val nq = NasdaqAbruf({ api.buildRequest(it, NasdaqKalender.KOPF) }, abstandMs = 2_100L)
        val heute = LocalDate.now(ny)
        liveProbe("kalender", "Nasdaq IPO-Kalender (Monat)") {
            val l = nq.fetchOrGet(NasdaqKalender.ipoCalendarUrl(heute), { _ -> 0L }, NasdaqKalender::parseIpoStudy) ?: return@liveProbe null
            "${l.size} Angebote"
        }
        liveProbe("kalender", "Nasdaq Quartalszahlen (letzter Werktag)") {
            val t = nextUkWorkday(1)
            val l = nq.fetchOrGet(NasdaqKalender.earningsCalendarUrl(t), { _ -> 0L }) { NasdaqKalender.parseEarningsCalendar(it, t) } ?: return@liveProbe null
            if (l.isEmpty()) throw Unplausibel("leer am $t")
            "$t: ${l.size} Termine"
        }
        liveProbe("kalender", "Nasdaq Dividenden-Kalender (letzter Werktag)") {
            val t = nextUkWorkday(1)
            val l = nq.fetchOrGet(NasdaqKalender.dividendsUrl(t), { _ -> 0L }, NasdaqKalender::parseDividendEvents) ?: return@liveProbe null
            if (l.isEmpty()) throw Unplausibel("leer am $t")
            "$t: ${l.size} Dividenden"
        }
        liveProbe("kalender", "Nasdaq Splits") {
            val l = nq.fetchOrGet(NasdaqKalender.splitsUrl(heute), { _ -> 0L }, NasdaqKalender::parseSplits) ?: return@liveProbe null
            "${l.size} Splits"
        }
        liveProbe("kalender", "Nasdaq Wirtschaftstermine") {
            val t = nextUkWorkday(0)
            val l = nq.fetchOrGet(NasdaqKalender.economicCalendarUrl(t), { _ -> 0L }) { NasdaqKalender.parseEconomicEvents(it, t) } ?: return@liveProbe null
            "$t: ${l.size} Termine"
        }
        for (z in listOf(3, 6, 10)) {
            liveProbe("kalender", "Nasdaq Wirtschaftstermine ($z Werktage zurueck)") {
                val t = nextUkWorkday(z)
                val l = nq.fetchOrGet(NasdaqKalender.economicCalendarUrl(t), { _ -> 0L }) { NasdaqKalender.parseEconomicEvents(it, t) } ?: return@liveProbe null
                if (l.isEmpty()) throw Unplausibel("leer am $t")
                "$t: ${l.size} Termine"
            }
        }
        liveProbe("kalender", "Nasdaq Gewinnueberraschung AAPL") {
            val l = nq.fetchOrGet(NasdaqKalender.surpriseUrl("AAPL"), { _ -> 0L }, NasdaqKalender::parseSurprises) ?: return@liveProbe null
            if (l.isEmpty()) throw Unplausibel("leer")
            "${l.size} Quartale"
        }
        liveProbe("kalender", "Nasdaq Optionskette AAPL (Ersatz hinter Yahoo)") {
            val j = System.currentTimeMillis() / 1000
            val m = nq.fetchOrGet(NasdaqKette.addressFrom("AAPL", false, j, j + 400L * 86_400L), { _ -> 0L }, NasdaqKette::readFrom) ?: return@liveProbe null
            if (m.isEmpty()) throw Unplausibel("leere Kette")
            "${m.size} Kontrakte"
        }
        liveProbe("kalender", "Nasdaq Optionskette SPY (ETF)") {
            val j = System.currentTimeMillis() / 1000
            val m = nq.fetchOrGet(NasdaqKette.addressFrom("SPY", true, j, j + 400L * 86_400L), { _ -> 0L }, NasdaqKette::readFrom) ?: return@liveProbe null
            if (m.isEmpty()) throw Unplausibel("leere Kette")
            "${m.size} Kontrakte"
        }
        notCheckable("kalender", "Finnhub Kalender, Alpha Vantage Termine", "brauchen den eigenen Schluessel der Person")
    }

    @Test fun etf() {
        assumeTrue(activeOnes("etf"))
        val anb = EtfAnbieterAbruf(api)
        fun holdingOf(isin: String, name: String, erwartet: String) =
            liveProbe("etf", "$erwartet $isin", 240) {
                val b = anb.holdingOf(isin, name) ?: return@liveProbe null
                "ok ${b.toString().take(110)}"
            }
        holdingOf("IE00B4L5Y983", "iShares Core MSCI World UCITS ETF USD (Acc)", "iShares")
        holdingOf("IE00B44Z5B48", "SPDR MSCI ACWI UCITS ETF", "SPDR")
        holdingOf("IE0032077012", "Invesco EQQQ NASDAQ-100 UCITS ETF", "Invesco")
        holdingOf("IE000BI8OT95", "Amundi Core MSCI World UCITS ETF Acc", "Amundi")
        liveProbe("etf", "SEC N-PORT SPY (Ersatz fuer US-ETFs und Anbieter-Ausfall)", 300) {
            val r = api.nport.holdingOf("SPY", "SPDR S&P 500 ETF Trust") ?: return@liveProbe null
            "ok ${r.toString().take(110)}"
        }
        liveProbe("etf", "SEC N-PORT VOO", 300) {
            val r = api.nport.holdingOf("VOO", "Vanguard S&P 500 ETF") ?: return@liveProbe null
            "ok ${r.toString().take(110)}"
        }
        liveProbe("etf", "SEC N-PORT IVV", 300) {
            val r = api.nport.holdingOf("IVV", "iShares Core S&P 500 ETF") ?: return@liveProbe null
            "ok ${r.toString().take(110)}"
        }
        liveProbe("etf", "SEC N-PORT QQQ", 300) {
            val r = api.nport.holdingOf("QQQ", "Invesco QQQ Trust") ?: return@liveProbe null
            "ok ${r.toString().take(110)}"
        }
        liveProbe("etf", "iShares-Karte erzwungen 503 -> kein Bestand (Ersatz N-PORT erst im Aufrufer)", 120) {
            withForced(setOf("ishares.com")) {
                val b = kotlinx.coroutines.runBlocking { EtfAnbieterAbruf(api).holdingOf("IE00B4L5Y983", "iShares Core MSCI World UCITS ETF USD (Acc)") }
                if (b == null) "wie erwartet kein Bestand beim Anbieter" else "unerwartet Bestand"
            }
        }
    }

    @Test fun rss() {
        assumeTrue(activeOnes("rss"))
        val alle = Rss.builtInSources(true).filter { it.art == Rss.Art.RSS }
        println("RSS|Feeds mit Art RSS: ${alle.size} von ${Rss.builtInSources(true).size}")
        for (q in alle) {
            liveProbe("rss", "${q.schluessel} ${q.name} ${Browserkennung.hostOf(q.adresse)}", 60) {
                val kopf = (if (q.browserKennung) mapOf("User-Agent" to MarketApi.BROWSER_UA) else emptyMap()) + q.kopf
                val b = api.feedBytes(q.adresse, kopf) ?: return@liveProbe null
                val l = Rss.readFrom(Rss.text(b), q.name, q.kategorie, herausgeberAusLink = q.sammelt, schluessel = q.schluessel, basis = q.adresse, google = q.google, volltext = q.volltext)
                if (l.isEmpty()) throw Unplausibel("0 Eintraege")
                val neu = l.maxOf { it.zeit }
                val tage = if (neu > 0) (System.currentTimeMillis() - neu) / 86_400_000L else -1
                if (tage > 45) throw Veraltet("${l.size} Eintraege, neuester vor $tage Tagen")
                "${l.size} Eintraege, neuester ${timeOf(neu)}"
            }
        }
    }

    // Short sale registers of the countries (main fetch per country, no fallback path in the code)
    @Test fun shortSaleData() {
        assumeTrue(activeOnes("leerverkauf"))
        val heute = LocalDate.now(java.time.ZoneOffset.UTC)
        liveProbe("leerverkauf", "FR AMF Liste auf data.gouv.fr (ganze Datei, bis 40 MB)", 300) {
            val b = api.fileOf(Leerpositionen.ADRESSE, 40_000_000) ?: return@liveProbe null
            val m = Leerpositionen.evaluate(b.decodeToString(), heute)
            if (m.isEmpty()) throw Unplausibel("keine Titel gelesen (${b.size} Bytes)")
            "${m.size} Titel, ${b.size / 1000} KB"
        }
        liveProbe("leerverkauf", "NO Finanstilsynet SSR export-json", 120) {
            val b = api.fileOf(Leerpositionen.NO_AKTUELL, 8_000_000) ?: return@liveProbe null
            val m = Leerpositionen.parseNorwayShorts(b.decodeToString(), heute)
            if (m.isEmpty()) throw Unplausibel("keine Titel gelesen (${b.size} Bytes)")
            "${m.size} Titel"
        }
        liveProbe("leerverkauf", "SE Finansinspektionen Blankningsregister (ODS)", 120) {
            val b = api.fileOf(Leerpositionen.FI_AKTUELL, 10_000_000) ?: return@liveProbe null
            val m = Leerpositionen.currentFinnishShorts(b)
            if (m.isEmpty()) throw Unplausibel("keine Titel gelesen (${b.size} Bytes)")
            "${m.size} Titel"
        }
        notCheckable("leerverkauf", "DE Bundesanzeiger, GB FCA (Summenlisten)", "Leerpositionen.parseBundesanzeiger und evaluateFca haben keinen Abruf im Code der App (nur beigelegte Staende), nicht live prueflich")
    }

    // Company modules with runtime fetch (SEC data, registers, recalls, government contracts, auditors)
    @Test fun companiesOf() {
        assumeTrue(activeOnes("firmen"))
        val heute = LocalDate.now(java.time.ZoneOffset.UTC)
        val kennung = SecInsider.identifierOf(Browserkennung.secKontakt) ?: throw IllegalStateException("keine SEC-Kennung")
        hookIn(FirmaSec, VerguetungAbruf, AchtKAbruf, PcaobAbruf, FdicApi)
        // The SEC modules only run with tryfolio.live=firmensec (the SEC rejected the daily index with 403; not repeated)
        if (activeOnes("firmensec")) {
        liveProbe("firmen", "SEC companyfacts: Kapitalverwendung Apple (CIK 320193)", 120) {
            val e = KapitalAbruf.loadFrom("320193", kennung) ?: return@liveProbe null
            "ok ${e.toString().take(100)}"
        }
        liveProbe("firmen", "SEC companyconcept: Verguetung Apple", 120) {
            val e = VerguetungAbruf.loadFrom("320193", kennung) ?: return@liveProbe null
            "ok ${e.toString().take(100)}"
        }
        liveProbe("firmen", "SEC companyconcept: Verguetung Microsoft (CIK 789019)", 120) {
            val e = VerguetungAbruf.loadFrom("789019", kennung) ?: return@liveProbe null
            "ok ${e.toString().take(100)}"
        }
        liveProbe("firmen", "SEC 8-K Warnzeichen Apple (Kuerzelliste, submissions)", 180) {
            val e = AchtKAbruf.loadFrom("AAPL", kennung, null, heute) ?: return@liveProbe null
            "${e.warnzeichen.size} Warnzeichen, ${e.vorgaenge.size} Vorgaenge"
        }
        } else Browserkennung.secKontakt = ""
        liveProbe("firmen", "PCAOB FirmFilings.zip (Wirtschaftspruefer)", 300) {
            val i = PcaobAbruf.loadFrom(null, heute) ?: return@liveProbe null
            "${i.werte.size} Eintraege, Stand ${i.stand}"
        }
        liveProbe("firmen", "FDIC Bankkennzahlen JPMorgan Chase", 120) { FdicApi.loadBankMetrics("JPMorgan Chase")?.let { "ok ${it.toString().take(100)}" } }
        liveProbe("firmen", "FDIC Bankpleiten 5 Jahre", 120) { FdicApi.loadBankFailures()?.let { "${it.size} Pleiten" } }
        val reg = RegisterAbruf(api)
        liveProbe("firmen", "NHTSA Rueckrufe Ford (api.nhtsa.gov)", 240) { reg.fetchVehicleRecalls("Ford Motor")?.let { "ok ${it.toString().take(100)}" } }
        liveProbe("firmen", "CPSC Produktrueckrufe Apple", 120) { reg.derivativeProducts("Apple")?.let { "${it.size} Rueckrufe" } }
        liveProbe("firmen", "CPSC Produktrueckrufe Peloton", 120) { reg.derivativeProducts("Peloton")?.takeIf { it.isNotEmpty() }?.let { "${it.size} Rueckrufe" } }
        liveProbe("firmen", "ClinicalTrials.gov Studien Pfizer", 120) { reg.fetchStudies("Pfizer")?.let { "ok ${it.toString().take(100)}" } }
        liveProbe("firmen", "Staatsauftraege Lockheed Martin (USAspending, TED, Contracts Finder)", 300) {
            val e = StaatsgeldAbruf.loadFrom(api, "LMT", listOf("Lockheed Martin"), heute) ?: return@liveProbe null
            "${e.posten.size} Posten, unvollstaendig=${e.unvollstaendig}"
        }
        liveProbe("firmen", "GLEIF Rechtstraeger Apple (US0378331005)", 120) {
            val a = api.buildRequest(Gleif.leiSearchUrl("US0378331005"), mapOf("Accept" to "application/vnd.api+json"), max = 500_000)
            if (!a.ok) return@liveProbe null
            val n = Regex("\"lei\"").findAll(a.text.orEmpty()).count()
            if (n == 0) throw Unplausibel("kein Treffer")
            "$n Treffer"
        }
    }

    // Leading indices of the countries that Yahoo does not carry: one direct fetch per exchange (BoersenDirekt.QUELLEN, like IndexLader/AppState)
    @Test fun globeViews() {
        assumeTrue(activeOnes("globus"))
        Browserkennung.secKontakt = ""
        val heute = LocalDate.now()
        println("GLOBUS|${BoersenDirekt.QUELLEN.size} Direktquellen")
        for (q in BoersenDirekt.QUELLEN) {
            liveProbe("globus", "${q.id} ${q.laender.joinToString("/")} ${q.index}", 80) {
                val text = api.buildRequest(
                    q.url, mapOf("Accept" to "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8"),
                    formular = q.formular, max = q.max, json = q.json,
                ).takeIf { it.ok }?.text ?: return@liveProbe null
                val st = runCatching { q.parse(text) }.getOrNull() ?: throw Unplausibel("Parser lieferte nichts (${text.length} Zeichen)")
                if (!st.prozent.isFinite() || kotlin.math.abs(st.prozent) > IndexLader.MAX_PROZENT) throw Unplausibel("Prozent ${st.prozent}")
                val d = st.datum
                if (d != null && java.time.temporal.ChronoUnit.DAYS.between(d, heute) > 7) throw Veraltet("${st.prozent}% Stand ${st.wert} vom $d")
                "${st.prozent}% Stand ${st.wert} Datum ${d ?: "ohne"}"
            }
        }
    }
}
