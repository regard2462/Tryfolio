package app.tryfolio.market

import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.Stimmungsbarometer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate

// Macro, sentiment, forecast and early signals (main sources and fallback paths). Procedure and switches: KettenLiveBasis
// (tryfolio.live=makro). The objects that create their client themselves (private val api by lazy) get the test's client
// hooked in via reflection, so that pause and block apply to them too.
class Fassung0112MakroLiveTest : KettenLiveBasis() {

    private val kopf get() = mapOf("User-Agent" to MarketApi.BROWSER_UA)

    @Test fun macroOf() {
        assumeTrue(activeOnes("makro"))
        val heute = LocalDate.now(java.time.ZoneOffset.UTC)
        val ersatz = Ersatzabrufe(api)

        // ---- Valuation and credit (fallback fetches)
        liveProbe("makro", "Shiller-CAPE: Seite shillerdata.com, dann ie_data.xls", 180) {
            val c = ersatz.cape(true) ?: return@liveProbe null
            "CAPE ${c.wert} ${c.jahr}-${c.monat}, ${c.reihe.size} Monate"
        }
        liveProbe("makro", "FRED Margin-Kredite BOGZ1FL663067003Q") {
            val m = ersatz.margin() ?: return@liveProbe null
            "${m.milliarden} Mrd, Wachstum ${m.wachstum}%, Stand ${java.time.LocalDate.ofEpochDay(m.stand)}"
        }
        liveProbe("makro", "Fracht, Bahn, Halbleiter (FRED) und Lieferketten (NY Fed GSCPI)", 240) {
            val s = ersatz.signalsOf(true)
            if (s.size < 4) throw Unplausibel("nur ${s.keys}")
            s.values.joinToString("; ") { "${it.schluessel} ${it.wert} ${java.time.LocalDate.ofEpochDay(it.stand)}" }
        }
        liveProbe("makro", "Erwaehnungen: Hacker News (Algolia) und Mastodon, Apple") {
            val n = ersatz.networkOf("Apple Inc.") ?: return@liveProbe null
            "HN ${n.hn?.woche}, Mastodon ${n.mastodon.size} Tage"
        }

        // ---- Sentiment
        liveProbe("makro", "CNN Fear and Greed") {
            val b = api.buildRequest(Stimmungsbarometer.CNN, mapOf("User-Agent" to MarketApi.BROWSER_UA)).takeIf { it.ok }?.text?.let(Stimmungsbarometer::parseCnn)
            b?.let { "ok $it".take(120) }
        }
        liveProbe("makro", "AAII Umfrage") {
            val l = api.buildRequest(Fruehwarnung.AAII, mapOf("Accept" to "text/html")).takeIf { it.ok }?.text?.let { Fruehwarnung.parseAaiiSurvey(it, System.currentTimeMillis()) }.orEmpty()
            if (l.isEmpty()) null else "${l.size} Wochen"
        }
        liveProbe("makro", "alternative.me Krypto Angst und Gier") {
            api.buildRequest(Stimmungsbarometer.cryptoMoodUrl(31)).takeIf { it.ok }?.text?.let(Stimmungsbarometer::parseCryptoMood)?.let { "ok $it".take(120) }
        }
        liveProbe("makro", "Tradestie r/wallstreetbets") {
            val tag = Math.floorDiv(System.currentTimeMillis(), 86_400_000L)
            var l = emptyList<Stimmungsbarometer.WsbWert>()
            for (i in 0..2) {
                l = api.buildRequest(Stimmungsbarometer.wsbUrl(tag - i)).takeIf { it.ok }?.text?.let(Stimmungsbarometer::parseWsb).orEmpty()
                if (l.isNotEmpty()) break
            }
            if (l.isEmpty()) null else "${l.size} Werte"
        }
        val wa = WeitereAbrufe(api) { Abrufkontingent(null) }
        liveProbe("makro", "Cboe Put/Call (cdn.cboe.com)") { wa.putCall(true)?.let { "ok $it".take(120) } }
        liveProbe("makro", "Cboe VX-Terminkurve") { wa.vx(true)?.let { "ok $it".take(120) } }
        liveProbe("makro", "Cboe Put/Call Archiv 2006 bis 2019") { wa.putCallArchive()?.let { "ok" } }

        // ---- Interest rates, labour market, stress
        liveProbe("makro", "FRED Finanzstress STLFSI4 (Ersatz: keine, nur dieser Weg)") {
            val l = Fruehindikatoren.parseFredSeries(api.buildRequest(Fruehwarnung.stressUrl(heute.minusYears(2)), kopf + ("Accept" to "text/csv")).takeIf { it.ok }?.text.orEmpty())
            if (l.isEmpty()) null else "${l.size} Wochen, letzter ${java.time.LocalDate.ofEpochDay(l.last().first)} ${l.last().second}"
        }
        liveProbe("makro", "EZB Einlagesatz") { api.ecbDepositRate()?.let { "${it.ratePct}% seit ${it.since}" } }
        liveProbe("makro", "SNB Zinskurve") { SnbZinskurveApi.loadFrom(api, true)?.let { "ok $it".take(120) } }
        liveProbe("makro", "US-Liquiditaet (TGA, Auktionen, SOFR, RRP, TIC)", 240) { UsLiquiditaetApi.loadFrom(api, true)?.let { "ok".take(120) } }
        liveProbe("makro", "Schulden und Kreditluecke (Treasury, BIS)", 180) {
            val s = MakroKreditApi.loadDebt()
            val k = MakroKreditApi.loadCredit(listOf("US", "DE"))
            if (s.isEmpty() && k.isEmpty()) null else "Schulden ${s.size}, Kredit ${k.size}"
        }

        // ---- Prediction markets
        val pr = PrognoseRepository(api)
        liveProbe("makro", "Polymarket Liste") { pr.listOfItems(Prognose.Quelle.POLYMARKET, "", null, true)?.let { "${it.ereignisse.size} Ereignisse" } }
        liveProbe("makro", "Kalshi Liste") { pr.listOfItems(Prognose.Quelle.KALSHI, "", null, true)?.let { "${it.ereignisse.size} Ereignisse" } }
        liveProbe("makro", "Manifold Liste") { pr.listOfItems(Prognose.Quelle.MANIFOLD, "", null, true)?.let { "${it.ereignisse.size} Ereignisse" } }
        liveProbe("makro", "Polymarket grosse Wetten (data-api)") { pr.largeBets(Prognose.WettZeit.TAG, true)?.let { "${it.size} Wetten" } }

        // ---- Miscellaneous
        liveProbe("makro", "ApeWisdom") { api.apeWisdom().takeIf { it.isNotEmpty() }?.let { "${it.size}, erste ${it.first()}".take(100) } }
        liveProbe("makro", "Wikipedia Auszug Apple de") { api.wikiSummary("de", "Apple")?.take(60) }
        liveProbe("makro", "Wikipedia Seitenaufrufe Apple en") { api.wikiPageViews("en", "Apple_Inc.").takeIf { it.isNotEmpty() }?.let { "${it.size} Tage, letzter ${it.last()}" } }
        liveProbe("makro", "Wikidata/Wikipedia Firmenangaben SAP") { api.companyInfo("SAP.DE", "SAP SE")?.let { "ok" } }
        liveProbe("makro", "Mempool.space Bitcoin on-chain (Gebuehren, Mempool, Hashrate)") {
            hookIn(MempoolSpaceApi)
            MempoolSpaceApi.loadFrom()?.let { "ok $it".take(120) }
        }
        liveProbe("makro", "DefiLlama Hacks") {
            hookIn(GesundheitKryptoApi)
            GesundheitKryptoApi.loadHacks().takeIf { it.isNotEmpty() }?.let { "${it.size} Vorfaelle" }
        }
        liveProbe("makro", "Snapshot Abstimmungen aave.eth") { GesundheitKryptoApi.loadProposals("aave.eth", 5).takeIf { it.isNotEmpty() }?.let { "${it.size}" } }
        liveProbe("makro", "FDA Engpaesse Pfizer") { GesundheitKryptoApi.loadShortages("Pfizer").takeIf { it.isNotEmpty() }?.let { "${it.size}" } }
        liveProbe("makro", "CISA KEV, npm, PyPI, NVD, Peering (TechSicherheit)", 240) {
            hookIn(TechSicherheitApi)
            val kev = TechSicherheitApi.kevFor("Microsoft").size
            val npm = TechSicherheitApi.loadNpmDownloads("react")
            val pypi = TechSicherheitApi.loadPypiDownloads("requests")
            val nvd = TechSicherheitApi.nvdCount("openssl")
            val peer = TechSicherheitApi.dataCenterCount("DE")
            "KEV $kev, npm ${npm != null}, pypi ${pypi != null}, nvd $nvd, peering $peer".takeIf { kev > 0 && npm != null && pypi != null && nvd != null && peer != null }
        }
        liveProbe("makro", "NOAA Sonnenflares, NASA EONET, Raketenstarts (WeltraumLage)", 180) {
            hookIn(WeltraumLageApi)
            val f = WeltraumLageApi.loadFlares()
            val e = WeltraumLageApi.loadSpaceEvents()
            val s = WeltraumLageApi.loadLaunches()
            "Flares ${f.size}, Ereignisse ${e.size}, Starts ${s.size}".takeIf { e.isNotEmpty() && s.isNotEmpty() }
        }
        notCheckable("makro", "Finnhub, Alpha Vantage, Guardian, EODHD (Nachrichten)", "brauchen den eigenen Schluessel der Person")
        notCheckable("makro", "ENTSO-E Day-Ahead (Strom)", "braucht Token; ohne Token Energy-Charts und SMARD (siehe laender)")
        notCheckable("makro", "EU-Gasspeicher AGSI+", "braucht Schluessel")
        notCheckable("makro", "CourtListener Richter, Bluesky Erwaehnungen", "brauchen Token bzw. Konto der Person")
    }

    // Early signals: one group in the source bundle (fruehsignale), a 403 of one source pauses the whole group; hence separate from AAR
    @Test fun early() {
        assumeTrue(activeOnes("frueh"))
        val wa = WeitereAbrufe(api) { Abrufkontingent(null) }
        // ---- Early signals (EIA, TSA, Drought Monitor)
        liveProbe("frueh", "Fruehsignale EIA, Erstantraege, TSA, Drought Monitor", 300) {
            val s = FruehSignale(api).signalsOf(listOf(Fruehindikatoren.ROHOEL, Fruehindikatoren.BENZIN, Fruehindikatoren.DESTILLAT, Fruehindikatoren.CUSHING,
                Fruehindikatoren.SPR, Fruehindikatoren.GAS_US, Fruehindikatoren.ERSTANTRAEGE, Fruehindikatoren.FLUGGAESTE, Fruehindikatoren.DUERRE), "", true)
            "${s.size} von 9: ${s.keys}"
        }

        liveProbe("frueh", "Drewry World Container Index") { wa.fetchWci(true)?.let { "ok $it".take(120) } }
        liveProbe("frueh", "WSTS Halbleiter (Seite, dann Datei)") { wa.fetchSemiconductors(true)?.let { "ok $it".take(120) } }
    }

    // AAR rejected with 403 in the first run: this chain is not repeated (only with tryfolio.live=aar)
    @Test fun aar() {
        assumeTrue(activeOnes("aar"))
        val wa = WeitereAbrufe(api) { Abrufkontingent(null) }
        liveProbe("aar", "AAR Bahn Wochenzahlen (RSS)") { wa.fetchRailWeek(true)?.let { "ok $it".take(120) } }
        // 0.86: pause per host. After the rejection by AAR, EIA, TSA and Drought Monitor continue in the same state.
        liveProbe("aar", "Nach AAR im selben Zustand: EIA, TSA, Drought Monitor", 300) {
            val s = FruehSignale(api).signalsOf(listOf(Fruehindikatoren.ROHOEL, Fruehindikatoren.FLUGGAESTE, Fruehindikatoren.DUERRE), "", true)
            if (s.size < 3) throw Unplausibel("nur ${s.size} von 3: ${s.keys}")
            "${s.size} von 3: ${s.keys}, Pause aar.org: ${app.tryfolio.market.AbrufAblage.blockedUntil("q:fruehsignale@aar.org") > System.currentTimeMillis()}, Pause Gruppe: ${app.tryfolio.market.AbrufAblage.blockedUntil("q:fruehsignale") > System.currentTimeMillis()}"
        }
    }

    // Repetition of the two readers whose first check failed on the output of the probe (milliseconds instead of days)
    @Test fun macroCorrelation() {
        assumeTrue(activeOnes("makrokorr"))
        val heute = LocalDate.now(java.time.ZoneOffset.UTC)
        liveProbe("makrokorr", "US-Finanzministerium Renditekurve") {
            val l = Fruehwarnung.parseTreasuryCsv(api.buildRequest(Fruehwarnung.treasuryUrl(heute.year), kopf, max = 6_000_000).takeIf { it.ok }?.text.orEmpty())
            if (l.isEmpty()) null else "${l.size} Tage, letzter ${timeOf(l.last().first)} ${l.last().second}"
        }
        liveProbe("makrokorr", "US-Finanzministerium Renditekurve Vorjahr (Ersatz am Jahresanfang)") {
            val l = Fruehwarnung.parseTreasuryCsv(api.buildRequest(Fruehwarnung.treasuryUrl(heute.year - 1), kopf, max = 6_000_000).takeIf { it.ok }?.text.orEmpty())
            if (l.isEmpty()) null else "${l.size} Tage"
        }
        liveProbe("makrokorr", "BLS Arbeitslosenquote (api.bls.gov v1)") {
            val l = Fruehwarnung.parseBls(api.buildRequest(Fruehwarnung.BLS, kopf).takeIf { it.ok }?.text.orEmpty())
            if (l.isEmpty()) null else "${l.size} Monate, letzter ${timeOf(l.last().first)} ${l.last().second}"
        }
    }
}
