package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Reine Offline-Unit-Tests fuer das F9-2-Quellenpaket (kein Netz):
// mempool.space, SEC EDGAR Form N-PX, Eurostat JSON-stat 2.0, Ember Energy CSV und FAO Food Price Index CSV.
class Fassung084QuellenF9Test {

    // ------------------------------------------------------------ 1. mempool.space

    @Test
    fun mempoolGebuehrenMempoolUndMiningParsen() {
        val feesJson = """
            {
              "fastestFee": 24,
              "halfHourFee": 18,
              "hourFee": 12,
              "economyFee": 8,
              "minimumFee": 3
            }
        """.trimIndent()
        val fees = MempoolSpaceApi.parseGebuehren(feesJson)
        assertNotNull(fees)
        assertEquals(24, fees!!.fastestFee)
        assertEquals(18, fees.halfHourFee)
        assertEquals(12, fees.hourFee)
        assertEquals(8, fees.economyFee)
        assertEquals(3, fees.minimumFee)

        val mempoolJson = """
            {
              "count": 84215,
              "vsize": 67400000,
              "total_fee": 145000000
            }
        """.trimIndent()
        val mp = MempoolSpaceApi.parseMempool(mempoolJson)
        assertNotNull(mp)
        assertEquals(84215, mp!!.count)
        assertEquals(67.4, mp.vsizeMb, 0.01)
        assertEquals(1.45, mp.totalFeeBtc, 0.001)

        val miningJson = """
            {
              "hashrates": [
                {"timestamp": 1731888000, "avgHashrate": 720500000000000000000},
                {"timestamp": 1732492800, "avgHashrate": 755200000000000000000}
              ],
              "difficulty": [
                {"time": 1731888000, "difficulty": 101646843764191.5, "height": 870000}
              ],
              "currentHashrate": 768400000000000000000,
              "currentDifficulty": 102289406046123.4
            }
        """.trimIndent()
        val mining = MempoolSpaceApi.parseMining(miningJson)
        assertNotNull(mining)
        assertEquals(768.4, mining!!.hashrateEhs!!, 0.1)
        assertEquals(102.29, mining.difficultyTrillion!!, 0.02)
        assertEquals(1732492800000L, mining.zeitpunktMs)

        assertTrue(MempoolSpaceApi.istBitcoin("BTC-USD"))
        assertTrue(MempoolSpaceApi.istBitcoin("BTC"))
        assertFalse(MempoolSpaceApi.istBitcoin("ETH-USD"))
        assertNull(MempoolSpaceApi.parseGebuehren("kein json"))
        assertNull(MempoolSpaceApi.parseMempool("{}"))
    }

    @Test
    fun mempoolMiningFallbackAufVerlaufsArrays() {
        val miningFallbackJson = """
            {
              "hashrates": [
                {"timestamp": 1732000000, "avgHashrate": 640000000000000000000}
              ],
              "difficulty": [
                {"time": 1732000000, "difficulty": 95670000000000.0, "height": 869000}
              ]
            }
        """.trimIndent()
        val mining = MempoolSpaceApi.parseMining(miningFallbackJson)
        assertNotNull(mining)
        assertEquals(640.0, mining!!.hashrateEhs!!, 0.01)
        assertEquals(95.67, mining.difficultyTrillion!!, 0.01)
    }

    // ------------------------------------------------------------ 2. SEC EDGAR Form N-PX

    @Test
    fun secFormNpxAusSubmissionsJson() {
        val submissionsJson = """
            {
              "cik": "0000036405",
              "name": "VANGUARD INDEX FUNDS",
              "filings": {
                "recent": {
                  "accessionNumber": [
                    "0001104659-25-081234",
                    "0001104659-25-050001",
                    "0001104659-24-090111",
                    "0001104659-24-040002"
                  ],
                  "filingDate": [
                    "2025-08-28",
                    "2025-05-15",
                    "2024-08-29",
                    "2024-04-10"
                  ],
                  "reportDate": [
                    "2025-06-30",
                    "2025-03-31",
                    "2024-06-30",
                    "2024-03-31"
                  ],
                  "form": [
                    "N-PX",
                    "N-CSR",
                    "N-PX/A",
                    "144"
                  ],
                  "primaryDocument": [
                    "xslFormN-PX_X01/primary_doc.xml",
                    "ncsr.htm",
                    "npx_amendment.xml",
                    "xslF144X01/primary_doc.xml"
                  ]
                }
              }
            }
        """.trimIndent()

        val npx = SecFormen.npxAusSubmissions(submissionsJson)
        assertNotNull(npx)
        assertEquals("36405", npx!!.cik)
        assertEquals(2, npx.anzahl)
        assertEquals("2025-08-28", npx.letztesDatum)
        assertEquals(
            "https://www.sec.gov/Archives/edgar/data/36405/000110465925081234/primary_doc.xml",
            npx.letzterLink,
        )
        assertEquals(2, npx.eintraege.size)
        assertEquals("N-PX", npx.eintraege[0].form)
        assertEquals("2025-06-30", npx.eintraege[0].berichtsDatum)
        assertEquals("N-PX/A", npx.eintraege[1].form)
        assertEquals(
            "https://www.sec.gov/Archives/edgar/data/36405/000110465924090111/npx_amendment.xml",
            npx.eintraege[1].link,
        )

        // Ohne N-PX-Meldungen wird sauber null geliefert
        val ohneNpx = """{"cik":"0000320193","filings":{"recent":{"accessionNumber":["0000320193-25-000010"],"filingDate":["2025-11-01"],"form":["10-K"],"primaryDocument":["aapl.htm"]}}}"""
        assertNull(SecFormen.npxAusSubmissions(ohneNpx))
    }

    // ------------------------------------------------------------ 3. Eurostat JSON-stat 2.0

    @Test
    fun eurostatJsonStatHvpiUndArbeitslosigkeit() {
        val hvpiJsonStat = """
            {
              "version": "2.0",
              "class": "dataset",
              "id": ["freq", "unit", "coicop", "geo", "time"],
              "size": [1, 1, 2, 2, 3],
              "dimension": {
                "freq": {"category": {"index": {"M": 0}}},
                "unit": {"category": {"index": {"RCH_A": 0}}},
                "coicop": {"category": {"index": {"CP00": 0, "FOOD": 1}}},
                "geo": {"category": {"index": {"EA20": 0, "DE": 1}}},
                "time": {"category": {"index": {"2025-08": 0, "2025-09": 1, "2025-10": 2}}}
              },
              "value": {
                "0": 2.2, "1": 2.0, "2": 2.1,
                "3": 2.4, "4": 2.3, "5": 2.5,
                "6": 3.1, "7": 3.0, "8": 2.9,
                "9": 3.5, "10": 3.4, "11": 3.3
              }
            }
        """.trimIndent()

        val ea = EurostatApi.parseHvpi(hvpiJsonStat, "EA20")
        assertNotNull(ea)
        assertEquals(3, ea!!.punkte.size)
        assertEquals("2025-10", ea.aktuell?.periode)
        assertEquals(2.1, ea.aktuell!!.wert, 0.001)
        assertEquals(2.0, ea.vormonat!!.wert, 0.001)

        val de = EurostatApi.parseHvpi(hvpiJsonStat, "DE")
        assertNotNull(de)
        assertEquals(2.5, de!!.aktuell!!.wert, 0.001)

        // value als Array + category.index als Array testen (Arbeitslosigkeit une_rt_m)
        val uneJsonStat = """
            {
              "version": "2.0",
              "id": ["s_adj", "age", "unit", "sex", "geo", "time"],
              "size": [1, 1, 1, 1, 1, 3],
              "dimension": {
                "s_adj": {"category": {"index": ["SA"]}},
                "age": {"category": {"index": ["TOTAL"]}},
                "unit": {"category": {"index": ["PC_ACT"]}},
                "sex": {"category": {"index": ["T"]}},
                "geo": {"category": {"index": ["EA20"]}},
                "time": {"category": {"index": ["2025-07", "2025-08", "2025-09"]}}
              },
              "value": [6.4, 6.3, 6.2]
            }
        """.trimIndent()

        val une = EurostatApi.parseArbeitslosigkeit(uneJsonStat, "EA20")
        assertNotNull(une)
        assertEquals("2025-09", une!!.aktuell?.periode)
        assertEquals(6.2, une.aktuell!!.wert, 0.001)

        assertEquals("EL", EurostatApi.eurostatGeo("GR"))
        assertEquals("DE", EurostatApi.eurostatGeo("de"))
        assertNull(EurostatApi.eurostatGeo("US"))
    }

    // ------------------------------------------------------------ 4. Ember Energy CSV

    @Test
    fun emberEnergyCsvStrommixUndCo2Intensitaet() {
        val emberCsv = """
            Area,Country code,Year,Area type,Continent,Ember region,EU,OECD,G20,G7,ASEAN,Category,Subcategory,Variable,Unit,Value,YoY absolute change,YoY % change
            Germany,DEU,2023,Country,Europe,Europe,1,1,1,1,0,Electricity generation,Fuel,Solar,%,12.1,,
            Germany,DEU,2024,Country,Europe,Europe,1,1,1,1,0,Electricity generation,Fuel,Solar,%,14.8,,
            Germany,DEU,2024,Country,Europe,Europe,1,1,1,1,0,Electricity generation,Fuel,Wind,%,31.5,,
            Germany,DEU,2024,Country,Europe,Europe,1,1,1,1,0,Electricity generation,Fuel,Nuclear,%,0.0,,
            Germany,DEU,2024,Country,Europe,Europe,1,1,1,1,0,Electricity generation,Fuel,Coal,%,21.2,,
            Germany,DEU,2024,Country,Europe,Europe,1,1,1,1,0,Electricity generation,Fuel,Gas,%,16.1,,
            Germany,DEU,2024,Country,Europe,Europe,1,1,1,1,0,Power sector emissions,CO2 intensity,CO2 intensity,gCO2/kWh,334.0,,
            World,,2024,Region,,,,,,,,Electricity generation,Fuel,Solar,%,6.9,,
            World,,2024,Region,,,,,,,,Electricity generation,Fuel,Wind,%,8.1,,
            World,,2024,Region,,,,,,,,Power sector emissions,CO2 intensity,CO2 intensity,gCO2/kWh,473.0,,
        """.trimIndent()

        val de = EmberFaoApi.parseEmberCsv(emberCsv, "DE")
        assertNotNull(de)
        assertEquals("Germany", de!!.land)
        assertEquals("DEU", de.iso3)
        assertEquals(2024, de.jahr)
        assertEquals(14.8, de.solarPct!!, 0.01)
        assertEquals(31.5, de.windPct!!, 0.01)
        assertEquals(0.0, de.kernkraftPct!!, 0.01)
        assertEquals(21.2, de.kohlePct!!, 0.01)
        assertEquals(16.1, de.gasPct!!, 0.01)
        assertEquals(334.0, de.co2Intensitaet!!, 0.1)

        val welt = EmberFaoApi.parseEmberCsv(emberCsv, "World")
        assertNotNull(welt)
        assertEquals(6.9, welt!!.solarPct!!, 0.01)
        assertEquals(473.0, welt.co2Intensitaet!!, 0.1)
    }

    // ------------------------------------------------------------ 5. FAO Food Price Index CSV

    @Test
    fun faoFoodPriceIndexCsvUndVorjahresvergleich() {
        val faoCsv = """
            FAO Food Price Index,,,,,,
            2014-2016=100,,,,,,
            Date,Food Price Index,Meat,Dairy,Cereals,Oils,Sugar
            2024-09,124.0,119.6,136.3,113.5,142.4,125.7
            2025-08,128.5,122.1,148.0,109.2,155.4,112.0
            2025-09,130.2,123.4,149.6,110.8,158.1,110.5
            ,,,,,,
        """.trimIndent()

        val stand = EmberFaoApi.parseFaoStand(faoCsv)
        assertNotNull(stand)
        assertEquals("2025-09", stand!!.aktuell.monat)
        assertEquals(130.2, stand.aktuell.gesamt, 0.01)
        assertEquals(123.4, stand.aktuell.fleisch!!, 0.01)
        assertEquals(149.6, stand.aktuell.milch!!, 0.01)
        assertEquals(110.8, stand.aktuell.getreide!!, 0.01)
        assertEquals(158.1, stand.aktuell.oele!!, 0.01)
        assertEquals(110.5, stand.aktuell.zucker!!, 0.01)
        assertEquals("2024-09", stand.vorjahr?.monat)
        assertEquals(5.0, stand.vorjahrAenderungPct!!, 0.01)
    }
}
