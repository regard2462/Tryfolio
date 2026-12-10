package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Paket 3 (tryfolio_erweiterung_paket3), reine Offline-Tests. Die Beispielantworten sind verkuerzte Abrufe vom 26.11.2026
// (Aufbau und Feldnamen wie geliefert), dazu eigene Randfaelle.
class Fassung084Paket3Test {

    // ------------------------------------------------------------ Nachrichtenquellen

    private val neu = NachrichtenZusatz.PAKET3

    @Test
    fun paket3FeedsSindVollstaendigEingetragenUndAusgeschaltet() {
        for (deutsch in listOf(true, false)) {
            val liste = Rss.eingebaut(deutsch).filter { it.schluessel in neu }
            assertEquals(neu.toSet(), liste.map { it.schluessel }.toSet())
            for (q in liste) {
                assertTrue(q.schluessel, q.name.isNotBlank() && q.kurz.isNotBlank())
                assertTrue(q.adresse, q.adresse.startsWith("https://") && Rss.adresseGueltig(q.adresse))
                assertEquals(q.schluessel, Rss.Art.RSS, q.art)
                assertTrue(q.schluessel, q.anbieter == Rss.Anbieter.PRESSE || q.anbieter == Rss.Anbieter.BEHOERDEN)
                assertEquals(q.schluessel, q.schluessel, q.unter)
                assertTrue(q.schluessel, q.sprache == "en" || q.sprache == "de")
            }
        }
        val aus = Rss.ausgeschaltet("")
        assertTrue(neu.all { it in aus })
        // Eine bestehende Auswahl waechst nicht still
        assertTrue(neu.all { it in Rss.ausgeschaltet("bbc,ezb") })
        // Einschalten gilt nur fuer die gewaehlte Quelle
        val an = Rss.schalten("", "loadstar", true)
        assertFalse("loadstar" in Rss.ausgeschaltet(an))
        assertTrue("cleantechnica" in Rss.ausgeschaltet(an))
    }

    @Test
    fun keineDoppeltenSchluesselOderAdressenUndEzbBisBleibenEinmal() {
        val alle = Rss.eingebaut(true)
        // Die eigenen Feeds tragen weder einen Schluessel noch eine Adresse, die eine andere Quelle schon hat
        for (q in alle.filter { it.schluessel in neu }) {
            assertEquals(q.schluessel, 1, alle.count { it.schluessel == q.schluessel })
            assertEquals(q.adresse, 1, alle.count { it.adresse == q.adresse })
        }
        // EZB-Pressemitteilungen und BIZ-Reden gibt es schon: kein zweiter Eintrag aus dem Paket
        assertEquals(1, alle.count { it.adresse == "https://www.ecb.europa.eu/rss/press.html" })
        assertEquals(1, alle.count { it.adresse == "https://www.bis.org/doclist/cbspeeches.rss" })
        // Die CNBC-Asien-Adresse des Pakets (19833572) liefert 404, die Kennung 19832390 ist der Asien-Feed
        assertTrue(alle.none { it.adresse.contains("19833572") })
        assertTrue(alle.any { it.adresse.contains("19832390") })
        // Der Feedburner-Feed von Carbon Brief liefert inzwischen fremde Werbung, der eigene Feed der Seite ist der richtige
        assertTrue(alle.none { it.adresse.contains("feedburner.com/carbonbrief") })
        assertEquals("https://www.carbonbrief.org/feed/", alle.first { it.schluessel == "carbon-brief" }.adresse)
    }

    @Test
    fun bezahlschrankenQuellenOeffnenZuerstDieSeite() {
        for (h in listOf("theloadstar.com", "cash.ch")) assertTrue(h, Rss.ohneLesemodus("https://$h/artikel/1"))
    }

    // ------------------------------------------------------------ Debt to the Penny

    @Test
    fun schuldenstandWirdGeparstUndAufsteigendSortiert() {
        val text = """
            {"data":[
              {"record_date":"2026-11-24","debt_held_public_amt":"32953125686852.62","intragov_hold_amt":"7840180017944.08","tot_pub_debt_out_amt":"40793305704796.70"},
              {"record_date":"2026-11-23","debt_held_public_amt":"32902453860814.01","intragov_hold_amt":"7824900469105.52","tot_pub_debt_out_amt":"40727354329919.53"},
              {"record_date":"2026-11-22","tot_pub_debt_out_amt":"null"}
            ],"meta":{"count":3}}
        """.trimIndent()
        val l = MakroKreditApi.parseSchulden(text)
        assertEquals(listOf("2026-11-23", "2026-11-24"), l.map { it.datum })
        assertEquals(40_793.3057, l.last().gesamtMrd, 0.001)
        assertEquals(32_953.1257, l.last().oeffentlichMrd!!, 0.001)
        assertTrue(MakroKreditApi.parseSchulden("kein json").isEmpty())
        assertTrue(MakroKreditApi.parseSchulden("{}").isEmpty())
    }

    // ------------------------------------------------------------ BIS Kredit-zu-BIP

    // Aufbau wie von stats.bis.org geliefert: data.structure (Einzahl), CG_DTYPE mit den Arten B (Trend), C (Luecke), A (Quote).
    private val bisBeispiel = """
        {"meta":{"id":"x"},"data":{
          "dataSets":[{"series":{
            "0:0:0:0:0":{"observations":{"0":["151.7983",0,0,null],"1":["150.9985",0,0,null]}},
            "0:0:0:0:1":{"observations":{"0":["-11.586",0,0,null],"1":["-11.3204",0,0,null]}},
            "0:0:0:0:2":{"observations":{"0":["140.2123",0,0,null],"1":["139.6781",0,0,null]}},
            "0:1:0:0:0":{"observations":{"0":["139.2924",0,0,null],"1":["139.0112",0,0,null]}},
            "0:1:0:0:1":{"observations":{"0":["-4.348",0,0,null],"1":["-4.5",0,0,null]}},
            "0:1:0:0:2":{"observations":{"0":["134.94436",0,0,null],"1":["134.5112",0,0,null]}}
          }}],
          "structure":{"dimensions":{
            "series":[
              {"id":"FREQ","values":[{"id":"Q"}]},
              {"id":"BORROWERS_CTY","values":[{"id":"US"},{"id":"DE"}]},
              {"id":"TC_BORROWERS","values":[{"id":"P"}]},
              {"id":"TC_LENDERS","values":[{"id":"A"}]},
              {"id":"CG_DTYPE","values":[{"id":"B"},{"id":"C"},{"id":"A"}]}
            ],
            "observation":[{"id":"TIME_PERIOD","values":[{"id":"2025-Q4"},{"id":"2026-Q1"}]}]
          }}
        }}
    """.trimIndent()

    @Test
    fun kreditLueckeFuehrtQuoteTrendUndLueckeJeLandUndQuartalZusammen() {
        val l = MakroKreditApi.parseKreditluecke(bisBeispiel)
        // Zwei Laender mal zwei Quartale, nicht sechs Punkte mit doppelter Kennung
        assertEquals(4, l.size)
        assertEquals(listOf("DE" to "2025-Q4", "DE" to "2026-Q1", "US" to "2025-Q4", "US" to "2026-Q1"), l.map { it.land to it.periode })
        val us = l.first { it.land == "US" && it.periode == "2026-Q1" }
        assertEquals(139.6781, us.quotePct!!, 1e-9)
        assertEquals(150.9985, us.trendPct!!, 1e-9)
        assertEquals(-11.3204, us.lueckePct!!, 1e-9)
        // Luecke = Quote minus Trend
        assertEquals(us.quotePct!! - us.trendPct!!, us.lueckePct!!, 0.01)
        val jung = MakroKreditApi.juengsteJeLand(l)
        assertEquals(2, jung.size)
        assertTrue(jung.all { it.periode == "2026-Q1" })
        // absteigend nach Luecke: DE (-4,5) vor US (-11,3)
        assertEquals(listOf("DE", "US"), jung.map { it.land })
        assertFalse(MakroKreditApi.warnung(us))
    }

    @Test
    fun kreditLueckeWarntErstAbZehnPunkten() {
        val p = MakroKreditApi.KreditPunkt("CN", "2026-Q1", 220.0, 200.0, 20.0)
        assertTrue(MakroKreditApi.warnung(p))
        assertFalse(MakroKreditApi.warnung(p.copy(lueckePct = 9.9)))
        assertFalse(MakroKreditApi.warnung(p.copy(lueckePct = null)))
    }

    @Test
    fun kreditLueckeKommtMitLeerenOderFremdenAntwortenZurecht() {
        assertTrue(MakroKreditApi.parseKreditluecke("").isEmpty())
        assertTrue(MakroKreditApi.parseKreditluecke("{}").isEmpty())
        assertTrue(MakroKreditApi.parseKreditluecke("{\"data\":{\"structure\":{\"dimensions\":{\"series\":[],\"observation\":[]}}}}").isEmpty())
        // Aeltere Form mit „structures“ (Liste) wird ebenfalls gelesen
        val liste = """
            {"data":{"dataSets":[{"series":{"0:0:0:0:0":{"observations":{"0":["1.5",0,0,null]}}}}],
             "structures":[{"dimensions":{"series":[{"id":"FREQ","values":[{"id":"Q"}]},{"id":"BORROWERS_CTY","values":[{"id":"FR"}]},
              {"id":"TC_BORROWERS","values":[{"id":"P"}]},{"id":"TC_LENDERS","values":[{"id":"A"}]},{"id":"CG_DTYPE","values":[{"id":"C"}]}],
              "observation":[{"id":"TIME_PERIOD","values":[{"id":"2026-Q1"}]}]}}]}}
        """.trimIndent()
        val fr = MakroKreditApi.parseKreditluecke(liste)
        assertEquals(1, fr.size)
        assertEquals(1.5, fr[0].lueckePct!!, 1e-9)
        assertNull(fr[0].quotePct)
    }

    @Test
    fun kreditAdresseNimmtNurZweiBuchstabenCodes() {
        val u = MakroKreditApi.kreditAdresse(listOf("de", "US", "x", "../..", "DE"))
        assertTrue(u, u.contains("/Q.DE+US.P.A.A+B+C?"))
        assertTrue(u.endsWith("&format=sdmx-json"))
        assertTrue(u.contains("lastNObservations=4"))
    }

    // ------------------------------------------------------------ NOAA, EONET, Launch Library

    @Test
    fun sonnenflaresWerdenGelesenUndNachStaerkeEingeordnet() {
        val text = """
            [{"time_tag":"2026-11-19T22:46:00Z","begin_time":"2026-11-19T22:46:00Z","begin_class":"B4.7","max_time":"2026-11-19T22:55:00Z","max_class":"B7.0","max_xrlong":7.003628184065747e-07,"end_time":"2026-11-19T23:11:00Z","satellite":18},
             {"begin_time":"2026-11-21T04:00:00Z","max_time":"2026-11-21T04:20:00Z","max_class":"M5.2","max_xrlong":5.2e-05,"satellite":18},
             {"begin_time":"2026-11-20T06:06:00Z","max_class":"C1.3","satellite":18},
             {"time_tag":"x"}]
        """.trimIndent()
        val l = WeltraumLageApi.parseFlares(text)
        assertEquals(3, l.size)
        assertEquals(listOf("B7.0", "C1.3", "M5.2"), l.map { it.klasse })
        assertEquals("2026-11-20T06:06:00Z", l[1].maxZeit)
        assertEquals(5.2e-05, l[2].fluss!!, 1e-12)
        assertTrue(WeltraumLageApi.merklich(l[2]))
        assertFalse(WeltraumLageApi.merklich(l[0]))
        assertTrue(WeltraumLageApi.staerke("X1.0") > WeltraumLageApi.staerke("M9.9"))
        assertTrue(WeltraumLageApi.staerke("M5.2") > WeltraumLageApi.staerke("M1.0"))
        assertEquals(-1.0, WeltraumLageApi.staerke("?"), 0.0)
    }

    @Test
    fun naturereignisseVertragenPunkteUndFlaechen() {
        // Ein Punkt ([lon, lat]) und ein Polygon (verschachtelt): die Paketfassung verlor mit dem Polygon die ganze Liste
        val text = """
            {"title":"EONET Events","events":[
              {"id":"EONET_26661","title":"Wildfire Little Ridge, Highland, Virginia","categories":[{"id":"wildfires","title":"Wildfires"}],
               "geometry":[{"magnitudeValue":900.0,"magnitudeUnit":"acres","date":"2026-11-25T00:00:00Z","type":"Point","coordinates":[-79.58,38.27]}]},
              {"id":"EONET_9","title":"Iceberg A23a","categories":[{"id":"seaLakeIce","title":"Sea and Lake Ice"}],
               "geometry":[{"date":"2026-11-20T00:00:00Z","type":"Polygon","coordinates":[[[-50.1,-60.2],[-50.0,-60.2],[-50.0,-60.1],[-50.1,-60.2]]]}]},
              {"id":"EONET_10","title":"Ohne Geometrie","categories":[],"geometry":[]},
              {"title":"ohne Kennung"}
            ]}
        """.trimIndent()
        val l = WeltraumLageApi.parseEreignisse(text)
        assertEquals(3, l.size)
        assertEquals("Wildfires", l[0].kategorie)
        assertEquals(38.27, l[0].breite!!, 1e-9)
        assertEquals(-79.58, l[0].laenge!!, 1e-9)
        assertEquals(-60.2, l[1].breite!!, 1e-9)
        assertEquals(-50.1, l[1].laenge!!, 1e-9)
        assertNull(l[2].breite)
        assertTrue(WeltraumLageApi.parseEreignisse("[]").isEmpty())
    }

    @Test
    fun raketenstartsWerdenNachZeitSortiert() {
        val text = """
            {"count":474,"results":[
              {"id":"b00f","name":"Long March 2D | Yaogan 49 Group 01","status":{"id":3,"abbrev":"Success"},"net":"2026-11-26T09:38:00Z",
               "launch_service_provider":{"id":88,"name":"China Aerospace Science and Technology Corporation"},
               "pad":{"id":66,"location":{"name":"Jiuquan Satellite Launch Center, People's Republic of China"}}},
              {"id":"a111","name":"Falcon 9 | Starlink","status":{"abbrev":"Go"},"net":"2026-11-25T01:00:00Z",
               "launch_service_provider":{"name":"SpaceX"},"pad":{"location":{"name":"Cape Canaveral, FL, USA"}}},
              {"name":"ohne Kennung"}
            ]}
        """.trimIndent()
        val l = WeltraumLageApi.parseStarts(text)
        assertEquals(listOf("a111", "b00f"), l.map { it.id })
        assertEquals("SpaceX", l[0].anbieter)
        assertEquals("Go", l[0].status)
        assertEquals("Cape Canaveral, FL, USA", l[0].ort)
    }

    // ------------------------------------------------------------ CISA, NVD, npm, PyPI, PeeringDB

    private val kev = """
        {"title":"CISA Catalog of Known Exploited Vulnerabilities","count":1805,"vulnerabilities":[
          {"cveID":"CVE-2026-103406","vendorProject":"Hewlett Packard Enterprise (HPE)","product":"Juniper Session Smart Router","vulnerabilityName":"HPE Juniper OS Command Injection Vulnerability","dateAdded":"2026-11-25"},
          {"cveID":"CVE-2026-1","vendorProject":"Cisco","product":"IOS XE","vulnerabilityName":"Cisco IOS XE Web UI","dateAdded":"2026-11-10"},
          {"cveID":"CVE-2026-2","vendorProject":"Microsoft","product":"Windows","vulnerabilityName":"Windows Privilege Escalation","dateAdded":"2026-11-20"},
          {"cveID":"CVE-2026-3","vendorProject":"Cisco","product":"ASA","vulnerabilityName":"Cisco ASA","dateAdded":"2026-11-10"}
        ]}
    """.trimIndent()

    @Test
    fun cisaKatalogFiltertNachHerstellerOderProdukt() {
        val cisco = TechSicherheitApi.filterKev(kev, "cisco")
        assertEquals(listOf("CVE-2026-1", "CVE-2026-3"), cisco.map { it.cve })
        assertEquals(listOf("CVE-2026-103406"), TechSicherheitApi.filterKev(kev, "juniper").map { it.cve })
        assertEquals(listOf("CVE-2026-2"), TechSicherheitApi.filterKev(kev, "WINDOWS").map { it.cve })
        // Zu kurze Suche trifft nicht alles
        assertTrue(TechSicherheitApi.filterKev(kev, "co").isEmpty())
        assertTrue(TechSicherheitApi.filterKev("kein json", "cisco").isEmpty())
        assertEquals(1805, TechSicherheitApi.anzahlKev(kev))
    }

    @Test
    fun nvdNpmPypiUndPeeringdbWerdenGelesen() {
        assertEquals(7038, TechSicherheitApi.parseNvdAnzahl("""{"resultsPerPage":1,"startIndex":0,"totalResults":7038,"format":"NVD_CVE","vulnerabilities":[]}"""))
        val npm = TechSicherheitApi.parseNpm("""{"downloads":1124330522,"start":"2026-10-27","end":"2026-11-25","package":"react"}""")!!
        assertEquals(1_124_330_522L, npm.letzte30Tage)
        assertEquals("react", npm.paket)
        val py = TechSicherheitApi.parsePypi("""{"data":{"last_day":1909114,"last_month":57435803,"last_week":12507013},"package":"torch","type":"recent_downloads"}""")!!
        assertEquals(57_435_803L, py.letzte30Tage)
        assertEquals("PyPI", py.oekosystem)
        assertEquals(3, TechSicherheitApi.parsePeeringAnzahl("""{"data":[{"id":58},{"id":59},{"id":60}],"meta":{}}"""))
        assertNull(TechSicherheitApi.parseNpm("""{"error":"package not found"}"""))
        assertNull(TechSicherheitApi.parsePypi("nichts"))
        assertNull(TechSicherheitApi.parseNvdAnzahl("{}"))
    }

    @Test
    fun paketnamenGelangenNieAlsPfadInDieAdresse() {
        assertEquals("https://api.npmjs.org/downloads/point/last-month/react", TechSicherheitApi.npmAdresse("React"))
        assertEquals("https://api.npmjs.org/downloads/point/last-month/@aws-sdk%2Fclient-s3", TechSicherheitApi.npmAdresse("@aws-sdk/client-s3"))
        assertNull(TechSicherheitApi.npmAdresse("../../etc/passwd"))
        assertNull(TechSicherheitApi.npmAdresse("a b"))
        assertNull(TechSicherheitApi.pypiAdresse("@aws-sdk/client-s3"))
        assertEquals("https://pypistats.org/api/packages/torch/recent", TechSicherheitApi.pypiAdresse("Torch"))
        assertNull(TechSicherheitApi.peeringAdresse("DEU"))
        assertEquals("https://www.peeringdb.com/api/fac?country=DE&fields=id", TechSicherheitApi.peeringAdresse("de"))
        assertNull(TechSicherheitApi.nvdAdresse("ab"))
        assertTrue(TechSicherheitApi.nvdAdresse("cisco ios")!!.endsWith("keywordSearch=cisco+ios&resultsPerPage=1"))
    }

    // ------------------------------------------------------------ openFDA, DefiLlama, Snapshot

    @Test
    fun engpaesseWerdenGelesenDatenUmgestelltUndNachFirmaGefiltert() {
        val text = """
            {"meta":{"results":{"skip":0,"limit":3,"total":241}},"results":[
              {"generic_name":"Diltiazem Hydrochloride Injection","status":"To Be Discontinued","company_name":"Hospira, Inc., a Pfizer Company","update_date":"01/05/2026","shortage_reason":null},
              {"generic_name":"Sufentanil Citrate Injection","status":"Current","company_name":"Hospira, Inc., a Pfizer Company","update_date":"11/09/2026","shortage_reason":"Other"},
              {"generic_name":"Aspirin","status":"Resolved","company_name":"Bayer HealthCare LLC","update_date":"13/45/2026"},
              {"status":"Current","company_name":"x"}
            ]}
        """.trimIndent()
        val l = GesundheitKryptoApi.parseEngpaesse(text)
        assertEquals(3, l.size)
        assertEquals("2026-11-09", l[1].datum)
        assertEquals("Other", l[1].grund)
        assertNull(l[0].grund)
        assertTrue(l[1].laufend)
        assertFalse(l[0].laufend)
        assertNull(l[2].datum)
        val pfizer = GesundheitKryptoApi.nurFirma(l, "Pfizer Inc.")
        assertEquals(2, pfizer.size)
        assertTrue(pfizer.all { it.firma.contains("Pfizer") })
        assertEquals(listOf("Aspirin"), GesundheitKryptoApi.nurFirma(l, "Bayer AG").map { it.wirkstoff })
    }

    @Test
    fun engpassAdresseSuchtImFeldCompanyName() {
        val u = GesundheitKryptoApi.engpassAdresse("Pfizer \"Inc\"")!!
        assertTrue(u, u.startsWith("https://api.fda.gov/drug/shortages.json?search=company_name%3A%22Pfizer"))
        assertFalse(u.contains("\"") || u.contains(" "))
        assertNull(GesundheitKryptoApi.engpassAdresse(" a "))
    }

    @Test
    fun kryptoHacksWerdenGelesen() {
        val text = """
            [{"date":1647475200,"name":"ApeCoin","classification":"Governance","technique":"Flashloan","amount":820000,"chain":["Ethereum"],"bridgeHack":false},
             {"date":1641081600,"name":"DefiChain","classification":"Token","amount":null,"chain":["DefiChain"],"bridgeHack":true},
             {"date":1647475200,"name":"Zweiter am selben Tag","amount":5000000,"chain":"Solana"},
             {"name":"ohne Datum"}]
        """.trimIndent()
        val l = GesundheitKryptoApi.parseHacks(text)
        assertEquals(3, l.size)
        assertEquals("2022-03-17", l[0].datum)
        assertEquals("2022-01-02", l.last().datum)
        assertNull(l.last().schadenUsd)
        assertTrue(l.last().bruecke)
        assertEquals(listOf("Solana"), l.first { it.name.startsWith("Zweiter") }.ketten)
        assertEquals("Zweiter am selben Tag", GesundheitKryptoApi.juengsteVorfaelle(l, 1).first().name)
        assertEquals(5_820_000.0, GesundheitKryptoApi.schadenSeit(l, "2022-03-01"), 0.0)
        assertTrue(GesundheitKryptoApi.parseHacks("{\"x\":1}").isEmpty())
    }

    @Test
    fun snapshotAnfrageTraegtDenRaumNurAlsVariable() {
        val body = GesundheitKryptoApi.snapshotAnfrage("aavedao.eth", 5)!!
        assertTrue(body, body.contains("\"variables\""))
        assertTrue(body, body.contains("\"raum\":\"aavedao.eth\""))
        assertTrue(body, body.contains("\"n\":5"))
        assertFalse(body.contains("space_in: [\"aavedao"))
        // Anfuehrungszeichen und Klammern im Raumnamen werden abgelehnt, nicht entschaerft
        assertNull(GesundheitKryptoApi.snapshotAnfrage("a\"]) { x }"))
        assertNull(GesundheitKryptoApi.snapshotAnfrage("ab"))
        val antwort = """
            {"data":{"proposals":[
              {"id":"0xf17a","title":"[ARFC] Expand Coinbase Tokenized Equities on Base","state":"active","votes":44,"space":{"id":"aavedao.eth"}},
              {"id":"0xd80b","title":"zweite","state":"closed","votes":null,"space":{"id":"aavedao.eth"}},
              {"title":"ohne id"}
            ]}}
        """.trimIndent()
        val l = GesundheitKryptoApi.parseAbstimmungen(antwort)
        assertEquals(2, l.size)
        assertEquals(44, l[0].stimmen)
        assertEquals(0, l[1].stimmen)
        assertEquals("aavedao.eth", l[0].raum)
        assertNotNull(l.firstOrNull { it.status == "active" })
        assertTrue(GesundheitKryptoApi.parseAbstimmungen("""{"data":{"proposals":[]}}""").isEmpty())
    }
}
