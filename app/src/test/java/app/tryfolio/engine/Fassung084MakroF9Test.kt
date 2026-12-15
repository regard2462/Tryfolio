package app.tryfolio.engine

import app.tryfolio.i18n.AnleihenTexte
import app.tryfolio.i18n.UsLiquiditaetTexte
import app.tryfolio.market.SnbZinskurveApi
import app.tryfolio.market.UsLiquiditaetApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Reine Offline-Unit-Tests fuer das F9-1 Makro-Liquiditaets- und Staatsanleihe-Paket (kein Netzwerk).
class Fassung084MakroF9Test {

    @Test
    fun fiscalDataTgaLiestClosingBalanceUndVeraenderung() {
        val json = """
            {"data":[
                {"record_date":"2026-11-20","account_type":"Treasury General Account (TGA) Opening Balance","close_today_bal":"null","open_today_bal":"891223"},
                {"record_date":"2026-11-20","account_type":"Total TGA Deposits (Table II)","close_today_bal":"null","open_today_bal":"21981"},
                {"record_date":"2026-11-20","account_type":"Treasury General Account (TGA) Closing Balance","close_today_bal":"null","open_today_bal":"880764"},
                {"record_date":"2026-11-19","account_type":"Treasury General Account (TGA) Closing Balance","close_today_bal":"891223","open_today_bal":"895000"}
            ]}
        """.trimIndent()
        val stand = UsLiquiditaetApi.tgaLesen(json)
        assertNotNull(stand)
        assertEquals("2026-11-20", stand!!.datum)
        assertEquals(880.764, stand.bestandMrd, 1e-6)
        assertEquals(-10.459, stand.aenderungMrd!!, 1e-6)

        assertNull(UsLiquiditaetApi.tgaLesen("{\"data\":[]}"))
        assertNull(UsLiquiditaetApi.tgaLesen("ungueltig"))
    }

    @Test
    fun fiscalDataAuktionenFiltertNullUndBevorzugtNotesUndBonds() {
        val json = """
            {"data":[
                {"issue_date":"2026-10-30","security_type":"Note","security_term":"5-Year","bid_to_cover_ratio":"null","high_yield":"null","offering_amt":"26000000000"},
                {"issue_date":"2026-10-20","security_type":"Bill","security_term":"13-Week","bid_to_cover_ratio":"2.680000","high_yield":"null","high_investment_rate":"4.185000","offering_amt":"95000000000"},
                {"issue_date":"2026-10-15","security_type":"Note","security_term":"9-Year 10-Month","bid_to_cover_ratio":"2.770000","high_yield":"5.3000","high_investment_rate":"null","offering_amt":"39000000000"},
                {"issue_date":"2026-10-15","security_type":"Bond","security_term":"30-Year","bid_to_cover_ratio":"2.450000","high_yield":"5.4800","high_investment_rate":"null","offering_amt":"22000000000"}
            ]}
        """.trimIndent()
        val liste = UsLiquiditaetApi.auktionenLesen(json)
        assertEquals(2, liste.size)
        assertEquals("Note", liste[0].typ)
        assertEquals("9-Year 10-Month", liste[0].laufzeit)
        assertEquals(2.77, liste[0].bidToCover, 1e-6)
        assertEquals(5.30, liste[0].renditeProzent, 1e-6)
        assertEquals(39.0, liste[0].volumenMrd!!, 1e-6)
        assertEquals("Bond", liste[1].typ)

        // Fallback auf Bills, wenn keine Notes oder Bonds vorliegen
        val nurBills = """
            {"data":[
                {"issue_date":"2026-10-20","security_type":"Bill","security_term":"13-Week","bid_to_cover_ratio":"2.68","high_yield":"null","high_investment_rate":"4.185","offering_amt":"95000000000"}
            ]}
        """.trimIndent()
        val billListe = UsLiquiditaetApi.auktionenLesen(nurBills)
        assertEquals(1, billListe.size)
        assertEquals(4.185, billListe[0].renditeProzent, 1e-6)
        assertTrue(UsLiquiditaetApi.auktionenLesen("kein json").isEmpty())
    }

    @Test
    fun nyFedSofrRrpUndKombinierteLiquiditaetskennzahl() {
        val sofrJson = """
            { "refRates": [ { "effectiveDate": "2026-11-23", "type": "SOFR", "percentRate": 3.92, "volumeInBillions": 3173 } ] }
        """.trimIndent()
        val rrpJson = """
            { "repo": { "operations": [
                { "operationId": "RP 112326 27", "operationDate": "2026-11-23", "operationType": "Reverse Repo", "totalAmtAccepted": 350000000 },
                { "operationId": "RP 112026 26", "operationDate": "2026-11-20", "operationType": "Reverse Repo", "totalAmtAccepted": 401000000 }
            ] } }
        """.trimIndent()

        val sofr = UsLiquiditaetApi.sofrLesen(sofrJson)!!
        assertEquals("2026-11-23", sofr.datum)
        assertEquals(3.92, sofr.satzProzent, 1e-6)
        assertEquals(3173.0, sofr.volumenMrd!!, 1e-6)

        val rrp = UsLiquiditaetApi.rrpLesen(rrpJson)!!
        assertEquals("2026-11-23", rrp.datum)
        assertEquals(0.35, rrp.volumenMrd, 1e-6)
        assertEquals(-0.051, rrp.aenderungMrd!!, 1e-6)

        val tga = UsLiquiditaetApi.TgaStand("2026-11-20", 880.764, -12.5)
        val gesamt = UsLiquiditaetApi.Stand(tga = tga, rrp = rrp, sofr = sofr)
        assertTrue(gesamt.hatDaten)
        assertEquals(881.114, gesamt.gebundeneLiquiditaetMrd!!, 1e-6)
        assertEquals(-12.551, gesamt.gebundeneAenderungMrd!!, 1e-6)
        assertEquals(UsLiquiditaetApi.LiquiditaetsLage.ENTSPANNEND, gesamt.lage)

        val entziehend = UsLiquiditaetApi.Stand(
            tga = UsLiquiditaetApi.TgaStand("2026-11-20", 900.0, 15.0),
            rrp = UsLiquiditaetApi.RrpStand("2026-11-23", 10.0, 2.0),
        )
        assertEquals(UsLiquiditaetApi.LiquiditaetsLage.ENTZIEHEND, entziehend.lage)

        assertNull(UsLiquiditaetApi.sofrLesen("{}"))
        assertNull(UsLiquiditaetApi.rrpLesen("{}"))
    }

    @Test
    fun treasuryTicMajorForeignHoldersLiestTopLaenderOhneSummenzeilen() {
        val txt = """
                                             MAJOR FOREIGN HOLDERS OF TREASURY SECURITIES
                                                       (in billions of dollars)

                                  Jan     Dec     Nov     Oct     Sep     Aug     Jul     Jun     May     Apr     Mar     Feb     Jan
Country                           2026    2025    2025    2025    2025    2025    2025    2025    2025    2025    2025    2025    2025
                                ------  ------  ------  ------  ------  ------  ------  ------  ------  ------  ------  ------  ------

Japan                           1104.4  1076.3  1082.3  1064.4  1116.4  1196.0  1230.7  1232.7  1219.9  1215.0  1229.0  1303.0  1299.9
China, Mainland                  859.4   867.1   870.2   877.9   901.7   938.6   939.2   938.8   951.8   976.0  1013.2  1028.7  1033.8
United Kingdom                   668.3   654.5   645.8   641.3   664.8   646.5   636.6   617.3   636.5   614.3   636.5   627.0   610.7
Switzerland                      290.5   269.7   266.5   258.4   273.3   290.6   283.1   291.5   287.1   268.0   270.7   278.0   295.4
All Other                        420.0   410.0   405.0   400.0   395.0   390.0   385.0   380.0   375.0   370.0   365.0   360.0   355.0
Grand Total                     7402.5  7314.6  7272.8  7134.4  7296.9  7509.0  7501.0  7430.8  7421.2  7455.3  7610.7  7712.7  7662.3
        """.trimIndent()

        val tic = UsLiquiditaetApi.ticLesen(txt)
        assertNotNull(tic)
        assertEquals("Jan 2026", tic!!.standLabel)
        assertEquals(4, tic.top.size)
        assertEquals("Japan", tic.top[0].land)
        assertEquals(1104.4, tic.top[0].bestandMrd, 1e-6)
        assertEquals(28.1, tic.top[0].aenderungMonatMrd!!, 1e-6)
        assertEquals(-195.5, tic.top[0].aenderungJahrMrd!!, 1e-6)
        assertEquals("China, Mainland", tic.top[1].land)
        assertEquals(-7.7, tic.top[1].aenderungMonatMrd!!, 1e-6)
        assertTrue(tic.top.none { it.land.contains("Total") || it.land.contains("Other") })
        assertNull(UsLiquiditaetApi.ticLesen("ohne tabelle"))
    }

    @Test
    fun snbRendoblimSchweizerZinskurveUndAnleihenIntegration() {
        val csv = """
            "CubeId";"rendoblim"
            "PublishingDate";"2026-10-01 14:29"

            "Date";"D0";"Value"
            "2025-10";"1J";"0.400"
            "2025-10";"10J";"0.650"
            "2026-09";"1J";"-0.020"
            "2026-09";"2J";"0.010"
            "2026-09";"10J";"0.410"
            "2026-10";"1J";"-0.096"
            "2026-10";"2J";"-0.083"
            "2026-10";"3J";"-0.043"
            "2026-10";"4J";"0.013"
            "2026-10";"5J";"0.078"
            "2026-10";"7J";"0.209"
            "2026-10";"10J";"0.378"
            "2026-10";"20J";"0.601"
            "2026-10";"30J";"0.564"
        """.trimIndent()

        val kurven = SnbZinskurveApi.kurvenLesen(csv)
        assertEquals(3, kurven.size)
        val vergleich = SnbZinskurveApi.vergleichLesen(csv)!!
        assertEquals(LocalDate.of(2026, 10, 1).toEpochDay(), vergleich.heute.tag)
        assertEquals(9, vergleich.heute.punkte.size)
        assertEquals(-0.096, vergleich.heute.wert(365)!!, 1e-9)
        assertEquals(0.378, vergleich.heute.wert(3650)!!, 1e-9)
        assertEquals(0.564, vergleich.heute.wert(30 * 365)!!, 1e-9)
        assertNotNull(vergleich.monat)
        assertEquals(LocalDate.of(2026, 9, 1).toEpochDay(), vergleich.monat!!.tag)
        assertNotNull(vergleich.jahr)
        assertEquals(LocalDate.of(2025, 10, 1).toEpochDay(), vergleich.jahr!!.tag)

        // Integration in Marktkurven & Anleihen
        assertTrue("CH" in Marktkurven.TAEGLICH)
        assertEquals(Marktkurven.ALTER_MONAT, Marktkurven.maxAlter("CH", true))
        val heute = LocalDate.of(2026, 11, 20)
        val z = Marktkurven.Zinskurven(laender = mapOf("CH" to vergleich))
        assertNotNull(Anleihen.kurve(z, Anleihen.Aussteller.CH, heute.toEpochDay()))
        val angebot = Anleihen.angebot(z, heute)
        assertEquals(listOf(1, 2, 3, 4, 5, 7, 10, 20, 30), angebot.map { it.anleihe.laufzeit })
        val ch10 = angebot.first { it.anleihe.laufzeit == 10 }.anleihe
        val quote = Anleihen.quote(ch10, heute, z, mapOf("CHF" to 0.94), 0L)
        assertNotNull(quote)
        assertEquals("CHF", quote!!.nativeCurrency)
        assertTrue(AnleihenTexte.kurve(true, Anleihen.Aussteller.CH).contains("Schweizerische"))
        assertTrue(AnleihenTexte.kurve(false, Anleihen.Aussteller.CH).contains("Swiss National Bank"))
        assertTrue(UsLiquiditaetTexte.text(true, "titel").isNotEmpty())
        assertTrue(UsLiquiditaetTexte.text(false, "titel").isNotEmpty())
        assertTrue(SnbZinskurveApi.kurvenLesen("<html>fehler</html>").isEmpty())
    }

    @Test
    fun snbRendeiduebdTageswerteNurBundesobligationen() {
        val csv = """
            "CubeId";"rendeiduebd"
            "PublishingDate";"2026-11-02 14:30"

            "Date";"D0";"D1";"Value"
            "2025-10-30";"CHF";"1J";"-0.100"
            "2025-10-30";"CHF";"10J";"0.200"
            "2026-09-30";"CHF";"1J";"0.100"
            "2026-09-30";"CHF";"10J";"0.480"
            "2026-10-30";"CHF";"1J";"0.128"
            "2026-10-30";"CHF";"2J";"0.238"
            "2026-10-30";"CHF";"10J";"0.505"
            "2026-10-30";"CHF";"20J";"0.558"
            "2026-10-30";"CHF";"30J";"0.508"
            "2026-10-30";"CHF";"25J";
            "2026-10-30";"EUR";"10J";"2.900"
            "2026-10-30";"GBA";"10J";"1.121"
        """.trimIndent()

        val vergleich = SnbZinskurveApi.vergleichLesen(csv)!!
        assertEquals(LocalDate.of(2026, 10, 30).toEpochDay(), vergleich.heute.tag)
        assertEquals(5, vergleich.heute.punkte.size)
        assertEquals(0.505, vergleich.heute.wert(3650)!!, 1e-9)
        assertEquals(LocalDate.of(2026, 9, 30).toEpochDay(), vergleich.monat!!.tag)
        assertEquals(LocalDate.of(2025, 10, 30).toEpochDay(), vergleich.jahr!!.tag)
        val adresse = SnbZinskurveApi.adresse(LocalDate.of(2026, 11, 27))
        assertTrue(adresse.contains("/rendeiduebd/") && adresse.contains("fromDate=2025-10-23") && adresse.contains("dimSel=D0(CHF)"))
    }

    @Test
    fun ticTable5TabgetrenntUndEurostatNeueHvpiReihe() {
        val t = "\t"
        val werte = (0 until 13).joinToString(t) { "%.1f".format(java.util.Locale.ROOT, 1000.0 - it) }
        val txt = listOf(
            "Table 5: Major Foreign Holders of Treasury Securities$t$t",
            "Billions of dollars$t$t",
            "",
            "Country${t}2026-09${t}2026-08${t}2026-07${t}2026-06${t}2026-05${t}2026-04${t}2026-03${t}2026-02${t}2026-01${t}2025-12${t}2025-11${t}2025-10${t}2025-09",
            "Japan$t$werte",
            "United Kingdom${t}985.8${t}994.5",
            "Grand Total${t}9000.0${t}8900.0",
            "Japan${t}1.0",
        ).joinToString("\r\n")
        val tic = UsLiquiditaetApi.ticLesen(txt)!!
        assertEquals("Sep 2026", tic.standLabel)
        assertEquals(listOf("Japan", "United Kingdom"), tic.top.map { it.land })
        assertEquals(1.0, tic.top[0].aenderungMonatMrd!!, 1e-9)
        assertEquals(12.0, tic.top[0].aenderungJahrMrd!!, 1e-9)
        assertEquals(-8.7, tic.top[1].aenderungMonatMrd!!, 1e-9)

        assertTrue(app.tryfolio.market.EurostatApi.hvpiAdresse("CZ").contains("prc_hicp_minr?geo=CZ&coicop18=TOTAL&unit=RCH_A"))
        val js = """{"version":"2.0","class":"dataset","value":{"0":2.2,"1":2.1},"id":["freq","unit","coicop18","geo","time"],"size":[1,1,1,1,2],
            "dimension":{"freq":{"category":{"index":{"M":0}}},"unit":{"category":{"index":{"RCH_A":0}}},"coicop18":{"category":{"index":{"TOTAL":0}}},
            "geo":{"category":{"index":{"CZ":0}}},"time":{"category":{"index":{"2026-09":0,"2026-10":1}}}}}"""
        val cz = app.tryfolio.market.EurostatApi.parseHvpi(js, "CZ")!!
        assertEquals("2026-10", cz.aktuell!!.periode)
        assertEquals(2.1, cz.aktuell!!.wert, 1e-9)
    }
}
