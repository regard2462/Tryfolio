package app.tryfolio.market

import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.Stimmungsbarometer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate

// Makro-, Stimmungs-, Prognose- und Frueh-Signale (Hauptquellen und Ersatzwege). Ablauf und Schalter: KettenLiveBasis
// (tryfolio.live=makro). Die Objekte, die ihren Client selbst anlegen (private val api by lazy), bekommen den Client des Tests
// per Reflektion eingehaengt, damit Pause und Sperre auch fuer sie gelten.
class Fassung0112MakroLiveTest : KettenLiveBasis() {

    private val kopf get() = mapOf("User-Agent" to MarketApi.BROWSER_UA)

    @Test fun makro() {
        assumeTrue(aktiv("makro"))
        val heute = LocalDate.now(java.time.ZoneOffset.UTC)
        val ersatz = Ersatzabrufe(api)

        // ---- Bewertung und Kredit (Ersatzabrufe)
        probe("makro", "Shiller-CAPE: Seite shillerdata.com, dann ie_data.xls", 180) {
            val c = ersatz.cape(true) ?: return@probe null
            "CAPE ${c.wert} ${c.jahr}-${c.monat}, ${c.reihe.size} Monate"
        }
        probe("makro", "FRED Margin-Kredite BOGZ1FL663067003Q") {
            val m = ersatz.margin() ?: return@probe null
            "${m.milliarden} Mrd, Wachstum ${m.wachstum}%, Stand ${java.time.LocalDate.ofEpochDay(m.stand)}"
        }
        probe("makro", "Fracht, Bahn, Halbleiter (FRED) und Lieferketten (NY Fed GSCPI)", 240) {
            val s = ersatz.signale(true)
            if (s.size < 4) throw Unplausibel("nur ${s.keys}")
            s.values.joinToString("; ") { "${it.schluessel} ${it.wert} ${java.time.LocalDate.ofEpochDay(it.stand)}" }
        }
        probe("makro", "Erwaehnungen: Hacker News (Algolia) und Mastodon, Apple") {
            val n = ersatz.netz("Apple Inc.") ?: return@probe null
            "HN ${n.hn?.woche}, Mastodon ${n.mastodon.size} Tage"
        }

        // ---- Stimmung
        probe("makro", "CNN Fear and Greed") {
            val b = api.anfrage(Stimmungsbarometer.CNN, mapOf("Referer" to Stimmungsbarometer.CNN_SEITE, "User-Agent" to MarketApi.BROWSER_UA)).takeIf { it.ok }?.text?.let(Stimmungsbarometer::cnnLesen)
            b?.let { "ok $it".take(120) }
        }
        probe("makro", "AAII Umfrage") {
            val l = api.anfrage(Fruehwarnung.AAII, mapOf("Accept" to "text/html")).takeIf { it.ok }?.text?.let { Fruehwarnung.aaiiLesen(it, System.currentTimeMillis()) }.orEmpty()
            if (l.isEmpty()) null else "${l.size} Wochen"
        }
        probe("makro", "alternative.me Krypto Angst und Gier") {
            api.anfrage(Stimmungsbarometer.kryptoAdresse(31)).takeIf { it.ok }?.text?.let(Stimmungsbarometer::kryptoLesen)?.let { "ok $it".take(120) }
        }
        probe("makro", "Tradestie r/wallstreetbets") {
            val tag = Math.floorDiv(System.currentTimeMillis(), 86_400_000L)
            var l = emptyList<Stimmungsbarometer.WsbWert>()
            for (i in 0..2) {
                l = api.anfrage(Stimmungsbarometer.wsbAdresse(tag - i)).takeIf { it.ok }?.text?.let(Stimmungsbarometer::wsbLesen).orEmpty()
                if (l.isNotEmpty()) break
            }
            if (l.isEmpty()) null else "${l.size} Werte"
        }
        val wa = WeitereAbrufe(api) { Abrufkontingent(null) }
        probe("makro", "Cboe Put/Call (cdn.cboe.com)") { wa.putCall(true)?.let { "ok $it".take(120) } }
        probe("makro", "Cboe VX-Terminkurve") { wa.vx(true)?.let { "ok $it".take(120) } }
        probe("makro", "Cboe Put/Call Archiv 2006 bis 2019") { wa.putCallArchiv()?.let { "ok" } }

        // ---- Zinsen, Arbeitsmarkt, Stress
        probe("makro", "FRED Finanzstress STLFSI4 (Ersatz: keine, nur dieser Weg)") {
            val l = Fruehindikatoren.fredLesen(api.anfrage(Fruehwarnung.stressAdresse(heute.minusYears(2)), kopf + ("Accept" to "text/csv")).takeIf { it.ok }?.text.orEmpty())
            if (l.isEmpty()) null else "${l.size} Wochen, letzter ${java.time.LocalDate.ofEpochDay(l.last().first)} ${l.last().second}"
        }
        probe("makro", "EZB Einlagesatz") { api.ecbDepositRate()?.let { "${it.ratePct}% seit ${it.since}" } }
        probe("makro", "SNB Zinskurve") { SnbZinskurveApi.laden(api, true)?.let { "ok $it".take(120) } }
        probe("makro", "US-Liquiditaet (TGA, Auktionen, SOFR, RRP, TIC)", 240) { UsLiquiditaetApi.laden(api, true)?.let { "ok".take(120) } }
        probe("makro", "Schulden und Kreditluecke (Treasury, BIS)", 180) {
            val s = MakroKreditApi.schuldenLaden()
            val k = MakroKreditApi.kreditLaden(listOf("US", "DE"))
            if (s.isEmpty() && k.isEmpty()) null else "Schulden ${s.size}, Kredit ${k.size}"
        }

        // ---- Prognosemaerkte
        val pr = PrognoseRepository(api)
        probe("makro", "Polymarket Liste") { pr.liste(Prognose.Quelle.POLYMARKET, "", null, true)?.let { "${it.ereignisse.size} Ereignisse" } }
        probe("makro", "Kalshi Liste") { pr.liste(Prognose.Quelle.KALSHI, "", null, true)?.let { "${it.ereignisse.size} Ereignisse" } }
        probe("makro", "Manifold Liste") { pr.liste(Prognose.Quelle.MANIFOLD, "", null, true)?.let { "${it.ereignisse.size} Ereignisse" } }
        probe("makro", "Polymarket grosse Wetten (data-api)") { pr.grosseWetten(Prognose.WettZeit.TAG, true)?.let { "${it.size} Wetten" } }

        // ---- Sonstiges
        probe("makro", "ApeWisdom") { api.apeWisdom().takeIf { it.isNotEmpty() }?.let { "${it.size}, erste ${it.first()}".take(100) } }
        probe("makro", "Wikipedia Auszug Apple de") { api.wikiSummary("de", "Apple")?.take(60) }
        probe("makro", "Wikipedia Seitenaufrufe Apple en") { api.wikiAufrufe("en", "Apple_Inc.").takeIf { it.isNotEmpty() }?.let { "${it.size} Tage, letzter ${it.last()}" } }
        probe("makro", "Wikidata/Wikipedia Firmenangaben SAP") { api.companyInfo("SAP.DE", "SAP SE")?.let { "ok" } }
        probe("makro", "Mempool.space Bitcoin on-chain (Gebuehren, Mempool, Hashrate)") {
            einhaengen(MempoolSpaceApi)
            MempoolSpaceApi.laden()?.let { "ok $it".take(120) }
        }
        probe("makro", "DefiLlama Hacks") {
            einhaengen(GesundheitKryptoApi)
            GesundheitKryptoApi.hacksLaden().takeIf { it.isNotEmpty() }?.let { "${it.size} Vorfaelle" }
        }
        probe("makro", "Snapshot Abstimmungen aave.eth") { GesundheitKryptoApi.abstimmungenLaden("aave.eth", 5).takeIf { it.isNotEmpty() }?.let { "${it.size}" } }
        probe("makro", "FDA Engpaesse Pfizer") { GesundheitKryptoApi.engpaesseLaden("Pfizer").takeIf { it.isNotEmpty() }?.let { "${it.size}" } }
        probe("makro", "CISA KEV, npm, PyPI, NVD, Peering (TechSicherheit)", 240) {
            einhaengen(TechSicherheitApi)
            val kev = TechSicherheitApi.kevFuer("Microsoft").size
            val npm = TechSicherheitApi.npmLaden("react")
            val pypi = TechSicherheitApi.pypiLaden("requests")
            val nvd = TechSicherheitApi.nvdAnzahl("openssl")
            val peer = TechSicherheitApi.rechenzentren("DE")
            "KEV $kev, npm ${npm != null}, pypi ${pypi != null}, nvd $nvd, peering $peer".takeIf { kev > 0 && npm != null && pypi != null && nvd != null && peer != null }
        }
        probe("makro", "NOAA Sonnenflares, NASA EONET, Raketenstarts (WeltraumLage)", 180) {
            einhaengen(WeltraumLageApi)
            val f = WeltraumLageApi.flaresLaden()
            val e = WeltraumLageApi.ereignisseLaden()
            val s = WeltraumLageApi.startsLaden()
            "Flares ${f.size}, Ereignisse ${e.size}, Starts ${s.size}".takeIf { e.isNotEmpty() && s.isNotEmpty() }
        }
        nichtPruefbar("makro", "Finnhub, Alpha Vantage, Guardian, EODHD (Nachrichten)", "brauchen den eigenen Schluessel der Person")
        nichtPruefbar("makro", "ENTSO-E Day-Ahead (Strom)", "braucht Token; ohne Token Energy-Charts und SMARD (siehe laender)")
        nichtPruefbar("makro", "EU-Gasspeicher AGSI+", "braucht Schluessel")
        nichtPruefbar("makro", "CourtListener Richter, Bluesky Erwaehnungen", "brauchen Token bzw. Konto der Person")
    }

    // Fruehe Signale: eine Gruppe im Quellenbuendel (fruehsignale), ein 403 einer Quelle pausiert die ganze Gruppe; darum getrennt von AAR
    @Test fun frueh() {
        assumeTrue(aktiv("frueh"))
        val wa = WeitereAbrufe(api) { Abrufkontingent(null) }
        // ---- Fruehe Signale (EIA, TSA, Drought Monitor)
        probe("frueh", "Fruehsignale EIA, Erstantraege, TSA, Drought Monitor", 300) {
            val s = FruehSignale(api).signale(listOf(Fruehindikatoren.ROHOEL, Fruehindikatoren.BENZIN, Fruehindikatoren.DESTILLAT, Fruehindikatoren.CUSHING,
                Fruehindikatoren.SPR, Fruehindikatoren.GAS_US, Fruehindikatoren.ERSTANTRAEGE, Fruehindikatoren.FLUGGAESTE, Fruehindikatoren.DUERRE), "", true)
            "${s.size} von 9: ${s.keys}"
        }

        probe("frueh", "Drewry World Container Index") { wa.wci(true)?.let { "ok $it".take(120) } }
        probe("frueh", "WSTS Halbleiter (Seite, dann Datei)") { wa.halbleiter(true)?.let { "ok $it".take(120) } }
    }

    // AAR hat im ersten Lauf mit 403 abgelehnt: diese Kette wird nicht wiederholt (nur mit tryfolio.live=aar)
    @Test fun aar() {
        assumeTrue(aktiv("aar"))
        val wa = WeitereAbrufe(api) { Abrufkontingent(null) }
        probe("aar", "AAR Bahn Wochenzahlen (RSS)") { wa.bahn(true)?.let { "ok $it".take(120) } }
        // 0.86: Pause je Host. Nach der Ablehnung durch AAR laufen EIA, TSA und Drought Monitor im selben Zustand weiter.
        probe("aar", "Nach AAR im selben Zustand: EIA, TSA, Drought Monitor", 300) {
            val s = FruehSignale(api).signale(listOf(Fruehindikatoren.ROHOEL, Fruehindikatoren.FLUGGAESTE, Fruehindikatoren.DUERRE), "", true)
            if (s.size < 3) throw Unplausibel("nur ${s.size} von 3: ${s.keys}")
            "${s.size} von 3: ${s.keys}, Pause aar.org: ${app.tryfolio.market.AbrufAblage.gesperrtBis("q:fruehsignale@aar.org") > System.currentTimeMillis()}, Pause Gruppe: ${app.tryfolio.market.AbrufAblage.gesperrtBis("q:fruehsignale") > System.currentTimeMillis()}"
        }
    }

    // Wiederholung der beiden Leser, deren erste Pruefung an der Ausgabe der Probe scheiterte (Millisekunden statt Tage)
    @Test fun makrokorr() {
        assumeTrue(aktiv("makrokorr"))
        val heute = LocalDate.now(java.time.ZoneOffset.UTC)
        probe("makrokorr", "US-Finanzministerium Renditekurve") {
            val l = Fruehwarnung.treasuryLesen(api.anfrage(Fruehwarnung.treasuryAdresse(heute.year), kopf, max = 6_000_000).takeIf { it.ok }?.text.orEmpty())
            if (l.isEmpty()) null else "${l.size} Tage, letzter ${zeit(l.last().first)} ${l.last().second}"
        }
        probe("makrokorr", "US-Finanzministerium Renditekurve Vorjahr (Ersatz am Jahresanfang)") {
            val l = Fruehwarnung.treasuryLesen(api.anfrage(Fruehwarnung.treasuryAdresse(heute.year - 1), kopf, max = 6_000_000).takeIf { it.ok }?.text.orEmpty())
            if (l.isEmpty()) null else "${l.size} Tage"
        }
        probe("makrokorr", "BLS Arbeitslosenquote (api.bls.gov v1)") {
            val l = Fruehwarnung.blsLesen(api.anfrage(Fruehwarnung.BLS, kopf).takeIf { it.ok }?.text.orEmpty())
            if (l.isEmpty()) null else "${l.size} Monate, letzter ${zeit(l.last().first)} ${l.last().second}"
        }
    }
}
