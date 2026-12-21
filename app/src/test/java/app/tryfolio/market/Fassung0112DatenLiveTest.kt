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

    private fun werktag(zurueck: Int): LocalDate {
        var t = LocalDate.now(ny).minusDays(zurueck.toLong())
        while (t.dayOfWeek == DayOfWeek.SATURDAY || t.dayOfWeek == DayOfWeek.SUNDAY) t = t.minusDays(1)
        return t
    }

    @Test fun kalender() {
        assumeTrue(aktiv("kalender"))
        val nq = NasdaqAbruf({ api.anfrage(it, NasdaqKalender.KOPF) }, abstandMs = 2_100L)
        val heute = LocalDate.now(ny)
        probe("kalender", "Nasdaq IPO-Kalender (Monat)") {
            val l = nq.holen(NasdaqKalender.ipoAdresse(heute), { _ -> 0L }, NasdaqKalender::ipoLesen) ?: return@probe null
            "${l.size} Angebote"
        }
        probe("kalender", "Nasdaq Quartalszahlen (letzter Werktag)") {
            val t = werktag(1)
            val l = nq.holen(NasdaqKalender.zahlenAdresse(t), { _ -> 0L }) { NasdaqKalender.zahlenLesen(it, t) } ?: return@probe null
            if (l.isEmpty()) throw Unplausibel("leer am $t")
            "$t: ${l.size} Termine"
        }
        probe("kalender", "Nasdaq Dividenden-Kalender (letzter Werktag)") {
            val t = werktag(1)
            val l = nq.holen(NasdaqKalender.dividendenAdresse(t), { _ -> 0L }, NasdaqKalender::dividendenLesen) ?: return@probe null
            if (l.isEmpty()) throw Unplausibel("leer am $t")
            "$t: ${l.size} Dividenden"
        }
        probe("kalender", "Nasdaq Splits") {
            val l = nq.holen(NasdaqKalender.splitsAdresse(heute), { _ -> 0L }, NasdaqKalender::splitsLesen) ?: return@probe null
            "${l.size} Splits"
        }
        probe("kalender", "Nasdaq Wirtschaftstermine") {
            val t = werktag(0)
            val l = nq.holen(NasdaqKalender.wirtschaftAdresse(t), { _ -> 0L }) { NasdaqKalender.wirtschaftLesen(it, t) } ?: return@probe null
            "$t: ${l.size} Termine"
        }
        for (z in listOf(3, 6, 10)) {
            probe("kalender", "Nasdaq Wirtschaftstermine ($z Werktage zurueck)") {
                val t = werktag(z)
                val l = nq.holen(NasdaqKalender.wirtschaftAdresse(t), { _ -> 0L }) { NasdaqKalender.wirtschaftLesen(it, t) } ?: return@probe null
                if (l.isEmpty()) throw Unplausibel("leer am $t")
                "$t: ${l.size} Termine"
            }
        }
        probe("kalender", "Nasdaq Gewinnueberraschung AAPL") {
            val l = nq.holen(NasdaqKalender.ueberraschungAdresse("AAPL"), { _ -> 0L }, NasdaqKalender::ueberraschungLesen) ?: return@probe null
            if (l.isEmpty()) throw Unplausibel("leer")
            "${l.size} Quartale"
        }
        probe("kalender", "Nasdaq Optionskette AAPL (Ersatz hinter Yahoo)") {
            val j = System.currentTimeMillis() / 1000
            val m = nq.holen(NasdaqKette.adresse("AAPL", false, j, j + 400L * 86_400L), { _ -> 0L }, NasdaqKette::lesen) ?: return@probe null
            if (m.isEmpty()) throw Unplausibel("leere Kette")
            "${m.size} Kontrakte"
        }
        probe("kalender", "Nasdaq Optionskette SPY (ETF)") {
            val j = System.currentTimeMillis() / 1000
            val m = nq.holen(NasdaqKette.adresse("SPY", true, j, j + 400L * 86_400L), { _ -> 0L }, NasdaqKette::lesen) ?: return@probe null
            if (m.isEmpty()) throw Unplausibel("leere Kette")
            "${m.size} Kontrakte"
        }
        nichtPruefbar("kalender", "Finnhub Kalender, Alpha Vantage Termine", "brauchen den eigenen Schluessel der Person")
    }

    @Test fun etf() {
        assumeTrue(aktiv("etf"))
        val anb = EtfAnbieterAbruf(api)
        fun bestand(isin: String, name: String, erwartet: String) =
            probe("etf", "$erwartet $isin", 240) {
                val b = anb.bestand(isin, name) ?: return@probe null
                "ok ${b.toString().take(110)}"
            }
        bestand("IE00B4L5Y983", "iShares Core MSCI World UCITS ETF USD (Acc)", "iShares")
        bestand("IE00B44Z5B48", "SPDR MSCI ACWI UCITS ETF", "SPDR")
        bestand("IE0032077012", "Invesco EQQQ NASDAQ-100 UCITS ETF", "Invesco")
        bestand("IE000BI8OT95", "Amundi Core MSCI World UCITS ETF Acc", "Amundi")
        probe("etf", "SEC N-PORT SPY (Ersatz fuer US-ETFs und Anbieter-Ausfall)", 300) {
            val r = api.nport.bestand("SPY", "SPDR S&P 500 ETF Trust") ?: return@probe null
            "ok ${r.toString().take(110)}"
        }
        probe("etf", "SEC N-PORT VOO", 300) {
            val r = api.nport.bestand("VOO", "Vanguard S&P 500 ETF") ?: return@probe null
            "ok ${r.toString().take(110)}"
        }
        probe("etf", "SEC N-PORT IVV", 300) {
            val r = api.nport.bestand("IVV", "iShares Core S&P 500 ETF") ?: return@probe null
            "ok ${r.toString().take(110)}"
        }
        probe("etf", "SEC N-PORT QQQ", 300) {
            val r = api.nport.bestand("QQQ", "Invesco QQQ Trust") ?: return@probe null
            "ok ${r.toString().take(110)}"
        }
        probe("etf", "iShares-Karte erzwungen 503 -> kein Bestand (Ersatz N-PORT erst im Aufrufer)", 120) {
            mitErzwungen(setOf("ishares.com")) {
                val b = kotlinx.coroutines.runBlocking { EtfAnbieterAbruf(api).bestand("IE00B4L5Y983", "iShares Core MSCI World UCITS ETF USD (Acc)") }
                if (b == null) "wie erwartet kein Bestand beim Anbieter" else "unerwartet Bestand"
            }
        }
    }

    @Test fun rss() {
        assumeTrue(aktiv("rss"))
        val alle = Rss.eingebaut(true).filter { it.art == Rss.Art.RSS }
        println("RSS|Feeds mit Art RSS: ${alle.size} von ${Rss.eingebaut(true).size}")
        for (q in alle) {
            probe("rss", "${q.schluessel} ${q.name} ${Browserkennung.hostVon(q.adresse)}", 60) {
                val kopf = (if (q.browserKennung) mapOf("User-Agent" to MarketApi.BROWSER_UA) else emptyMap()) + q.kopf
                val b = api.feedBytes(q.adresse, kopf) ?: return@probe null
                val l = Rss.lesen(Rss.text(b), q.name, q.kategorie, herausgeberAusLink = q.sammelt, schluessel = q.schluessel, basis = q.adresse, google = q.google, volltext = q.volltext)
                if (l.isEmpty()) throw Unplausibel("0 Eintraege")
                val neu = l.maxOf { it.zeit }
                val tage = if (neu > 0) (System.currentTimeMillis() - neu) / 86_400_000L else -1
                if (tage > 45) throw Veraltet("${l.size} Eintraege, neuester vor $tage Tagen")
                "${l.size} Eintraege, neuester ${zeit(neu)}"
            }
        }
    }

    // Short sale registers of the countries (main fetch per country, no fallback path in the code)
    @Test fun leerverkauf() {
        assumeTrue(aktiv("leerverkauf"))
        val heute = LocalDate.now(java.time.ZoneOffset.UTC)
        probe("leerverkauf", "FR AMF Liste auf data.gouv.fr (ganze Datei, bis 40 MB)", 300) {
            val b = api.datei(Leerpositionen.ADRESSE, 40_000_000) ?: return@probe null
            val m = Leerpositionen.auswerten(b.decodeToString(), heute)
            if (m.isEmpty()) throw Unplausibel("keine Titel gelesen (${b.size} Bytes)")
            "${m.size} Titel, ${b.size / 1000} KB"
        }
        probe("leerverkauf", "NO Finanstilsynet SSR export-json", 120) {
            val b = api.datei(Leerpositionen.NO_AKTUELL, 8_000_000) ?: return@probe null
            val m = Leerpositionen.norwegen(b.decodeToString(), heute)
            if (m.isEmpty()) throw Unplausibel("keine Titel gelesen (${b.size} Bytes)")
            "${m.size} Titel"
        }
        probe("leerverkauf", "SE Finansinspektionen Blankningsregister (ODS)", 120) {
            val b = api.datei(Leerpositionen.FI_AKTUELL, 10_000_000) ?: return@probe null
            val m = Leerpositionen.fiAktuell(b)
            if (m.isEmpty()) throw Unplausibel("keine Titel gelesen (${b.size} Bytes)")
            "${m.size} Titel"
        }
        nichtPruefbar("leerverkauf", "DE Bundesanzeiger, GB FCA (Summenlisten)", "Leerpositionen.bundesanzeiger und fcaAuswerten haben keinen Abruf im Code der App (nur beigelegte Staende), nicht live prueflich")
    }

    // Company modules with runtime fetch (SEC data, registers, recalls, government contracts, auditors)
    @Test fun firmen() {
        assumeTrue(aktiv("firmen"))
        val heute = LocalDate.now(java.time.ZoneOffset.UTC)
        val kennung = SecInsider.kennung(Browserkennung.secKontakt) ?: throw IllegalStateException("keine SEC-Kennung")
        einhaengen(FirmaSec, VerguetungAbruf, AchtKAbruf, PcaobAbruf, FdicApi)
        // The SEC modules only run with tryfolio.live=firmensec (the SEC rejected the daily index with 403; not repeated)
        if (aktiv("firmensec")) {
        probe("firmen", "SEC companyfacts: Kapitalverwendung Apple (CIK 320193)", 120) {
            val e = KapitalAbruf.laden("320193", kennung) ?: return@probe null
            "ok ${e.toString().take(100)}"
        }
        probe("firmen", "SEC companyconcept: Verguetung Apple", 120) {
            val e = VerguetungAbruf.laden("320193", kennung) ?: return@probe null
            "ok ${e.toString().take(100)}"
        }
        probe("firmen", "SEC companyconcept: Verguetung Microsoft (CIK 789019)", 120) {
            val e = VerguetungAbruf.laden("789019", kennung) ?: return@probe null
            "ok ${e.toString().take(100)}"
        }
        probe("firmen", "SEC 8-K Warnzeichen Apple (Kuerzelliste, submissions)", 180) {
            val e = AchtKAbruf.laden("AAPL", kennung, null, heute) ?: return@probe null
            "${e.warnzeichen.size} Warnzeichen, ${e.vorgaenge.size} Vorgaenge"
        }
        } else Browserkennung.secKontakt = ""
        probe("firmen", "PCAOB FirmFilings.zip (Wirtschaftspruefer)", 300) {
            val i = PcaobAbruf.laden(null, heute) ?: return@probe null
            "${i.werte.size} Eintraege, Stand ${i.stand}"
        }
        probe("firmen", "FDIC Bankkennzahlen JPMorgan Chase", 120) { FdicApi.ladeKennzahlen("JPMorgan Chase")?.let { "ok ${it.toString().take(100)}" } }
        probe("firmen", "FDIC Bankpleiten 5 Jahre", 120) { FdicApi.ladePleiten()?.let { "${it.size} Pleiten" } }
        val reg = RegisterAbruf(api)
        probe("firmen", "NHTSA Rueckrufe Ford (api.nhtsa.gov)", 240) { reg.fahrzeuge("Ford Motor")?.let { "ok ${it.toString().take(100)}" } }
        probe("firmen", "CPSC Produktrueckrufe Apple", 120) { reg.produkte("Apple")?.let { "${it.size} Rueckrufe" } }
        probe("firmen", "CPSC Produktrueckrufe Peloton", 120) { reg.produkte("Peloton")?.takeIf { it.isNotEmpty() }?.let { "${it.size} Rueckrufe" } }
        probe("firmen", "ClinicalTrials.gov Studien Pfizer", 120) { reg.studien("Pfizer")?.let { "ok ${it.toString().take(100)}" } }
        probe("firmen", "Staatsauftraege Lockheed Martin (USAspending, TED, Contracts Finder)", 300) {
            val e = StaatsgeldAbruf.laden(api, "LMT", listOf("Lockheed Martin"), heute) ?: return@probe null
            "${e.posten.size} Posten, unvollstaendig=${e.unvollstaendig}"
        }
        probe("firmen", "GLEIF Rechtstraeger Apple (US0378331005)", 120) {
            val a = api.anfrage(Gleif.leiSuche("US0378331005"), mapOf("Accept" to "application/vnd.api+json"), max = 500_000)
            if (!a.ok) return@probe null
            val n = Regex("\"lei\"").findAll(a.text.orEmpty()).count()
            if (n == 0) throw Unplausibel("kein Treffer")
            "$n Treffer"
        }
    }

    // Leading indices of the countries that Yahoo does not carry: one direct fetch per exchange (BoersenDirekt.QUELLEN, like IndexLader/AppState)
    @Test fun globus() {
        assumeTrue(aktiv("globus"))
        Browserkennung.secKontakt = ""
        val heute = LocalDate.now()
        println("GLOBUS|${BoersenDirekt.QUELLEN.size} Direktquellen")
        for (q in BoersenDirekt.QUELLEN) {
            probe("globus", "${q.id} ${q.laender.joinToString("/")} ${q.index}", 80) {
                val text = api.anfrage(
                    q.url, mapOf("Accept" to "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8"),
                    formular = q.formular, max = q.max, json = q.json,
                ).takeIf { it.ok }?.text ?: return@probe null
                val st = runCatching { q.parse(text) }.getOrNull() ?: throw Unplausibel("Parser lieferte nichts (${text.length} Zeichen)")
                if (!st.prozent.isFinite() || kotlin.math.abs(st.prozent) > IndexLader.MAX_PROZENT) throw Unplausibel("Prozent ${st.prozent}")
                val d = st.datum
                if (d != null && java.time.temporal.ChronoUnit.DAYS.between(d, heute) > 7) throw Veraltet("${st.prozent}% Stand ${st.wert} vom $d")
                "${st.prozent}% Stand ${st.wert} Datum ${d ?: "ohne"}"
            }
        }
    }
}
