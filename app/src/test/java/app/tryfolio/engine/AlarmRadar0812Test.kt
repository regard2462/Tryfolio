package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.PriceAlert
import app.tryfolio.data.Quote
import app.tryfolio.i18n.AlarmRadar0812Texte
import app.tryfolio.market.IpoKalender
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Alarms and notifications (0.88): unusual move, hit estimate, cooldown, quiet time, radar, actions,
// reminders, session of the US exchange. All figures are computed by hand, the calculation is in the test.
class AlarmRadar0812Test {

    // Closing prices from daily changes (fraction), starting at 100
    private fun closes(returns: List<Double>): List<Double> {
        val l = ArrayList<Double>()
        var c = 100.0
        l += c
        for (r in returns) { c *= 1 + r; l += c }
        return l
    }

    private fun wechsel(n: Int, start: Double = 0.02) = List(n) { if (it % 2 == 0) start else -start }

    // ---------------------------------------------------------------- Sigma

    @Test fun streuungVonZwanzigWechselTagenIstDieSchwelle() {
        // 10 times +2 %, 10 times -2 %: mean 0, mean squared deviation 0.0004, root 0.02
        val s = SigmaAlarm.streuung(closes(wechsel(20)))
        assertEquals(0.02, s!!, 1e-9)
    }

    @Test fun zuWenigVerlaufGibtKeineStreuung() {
        assertNull(SigmaAlarm.streuung(closes(wechsel(19))))
        // A security without any movement has no volatility to measure
        assertNull(SigmaAlarm.streuung(List(40) { 50.0 }))
    }

    @Test fun streuungGleichDerRechnungDesChartErklaerers() {
        val r = wechsel(30, 0.01) + listOf(0.03, -0.01)
        val c = closes(r)
        val tage = LongArray(c.size) { it.toLong() }
        // The chart explainer computes at index n-1 with the 60 days before; here it is all 31 before
        val sprung = ChartEreignisse.sprunge(tage, c.toDoubleArray(), faktor = 0.0, mindest = 0.0).last { it.index == c.size - 1 }
        val schwankung = SigmaAlarm.streuung(c.dropLast(1))!!
        assertEquals(sprung.vielfaches, Math.abs(r.last()) / schwankung, 1e-9)
    }

    @Test fun beideSchwellenMuessenErreichtSein() {
        // Balanced: 3 percent and 2-fold; with volatility 0.02 the second is 4 percent
        assertTrue(SigmaAlarm.ausgeloest(5.0, 0.02, 3.0, 2.0))
        assertTrue(SigmaAlarm.ausgeloest(-5.0, 0.02, 3.0, 2.0))
        // 3.5 percent are 1.75-fold: too little
        assertFalse(SigmaAlarm.ausgeloest(3.5, 0.02, 3.0, 2.0))
        // 2.9 percent below the percentage threshold, although 2.9 / 100 / 0.01 = 2.9-fold
        assertFalse(SigmaAlarm.ausgeloest(2.9, 0.01, 3.0, 2.0))
        assertFalse(SigmaAlarm.ausgeloest(9.0, null, 3.0, 2.0))
        assertEquals(2.5, SigmaAlarm.vielfaches(5.0, 0.02), 1e-9)
    }

    @Test fun stufenKennenIhreZahlen() {
        assertEquals(SigmaAlarm.Stufe.AUSGEWOGEN, SigmaAlarm.Stufe.von(3.0, 2.0))
        assertEquals(SigmaAlarm.Stufe.RUHIG, SigmaAlarm.Stufe.von(5.0, 2.5))
        assertEquals(SigmaAlarm.Stufe.AKTIV, SigmaAlarm.Stufe.von(2.0, 1.5))
        assertNull(SigmaAlarm.Stufe.von(4.0, 2.0))
    }

    @Test fun trefferschaetzungZaehltTageMitBeidenSchwellen() {
        // 30 alternating days, one day with +10 %, five alternating days: 36 daily changes
        val c = closes(wechsel(30) + listOf(0.10) + wechsel(5, -0.02))
        // With sigma a day needs 20 changes before it: days 21 to 36 count (16). The day with +10 % is at 31,
        // before it 30 alternating days (volatility 0.02): 10 % >= 5 % and 0.10 >= 2 * 0.02. The alternating days have only 2 %.
        val mit = SigmaAlarm.treffer(c, 5.0, 2.0)
        assertEquals(1, mit.anzahl)
        assertEquals(16, mit.tage)
        // Without sigma all 36 days count: 2 percent are above 1.5, the big day counts too
        val tagesbewegung = SigmaAlarm.treffer(c, 1.5, null)
        assertEquals(36, tagesbewegung.anzahl)
        assertEquals(36, tagesbewegung.tage)
        // At 5 percent only the big day remains
        assertEquals(1, SigmaAlarm.treffer(c, 5.0, null).anzahl)
        // Only the last 10 days: the big day (31) is within, 36 - 10 + 1 = 27 to 36
        val letzte = SigmaAlarm.treffer(c, 5.0, null, tage = 10)
        assertEquals(10, letzte.tage)
        assertEquals(1, letzte.anzahl)
    }

    @Test fun wiederholungBrauchtNeuenTagOderAbkuehlzeitUndWeiterenLauf() {
        val min = 60_000L
        // New trading day: always
        assertTrue(SigmaAlarm.wiederholungFaellig(0, 0L, 5L, 6L, 1_000L, 5.0, 5.0, 5.0))
        // The same day without cooldown: never
        assertFalse(SigmaAlarm.wiederholungFaellig(0, 0L, 6L, 6L, 1_000L * min, 5.0, 9.0, 5.0))
        // With 60 minutes: not yet after 30 minutes
        assertFalse(SigmaAlarm.wiederholungFaellig(60, 0L, 6L, 6L, 30 * min, 5.0, 9.0, 5.0))
        // after 61 minutes, move 5.4 instead of 5.0: increase 0.4 below half the threshold 2.5
        assertFalse(SigmaAlarm.wiederholungFaellig(60, 0L, 6L, 6L, 61 * min, 5.0, 5.4, 5.0))
        // 7.6 instead of 5.0: increase 2.6 from 2.5 on, also in the opposite direction (-0.2 against 5.0 is 5.2)
        assertTrue(SigmaAlarm.wiederholungFaellig(60, 0L, 6L, 6L, 61 * min, 5.0, 7.6, 5.0))
        assertTrue(SigmaAlarm.wiederholungFaellig(60, 0L, 6L, 6L, 61 * min, 5.0, -0.2, 5.0))
        // Without a remembered value the cooldown suffices
        assertTrue(SigmaAlarm.wiederholungFaellig(60, 0L, 6L, 6L, 61 * min, null, 5.0, 5.0))
    }

    // ---------------------------------------------------------------- Alarm type SIGMA

    private fun daten(aenderung: Double, streuung: Double?, heute: Long = 100L, aktuell: Boolean = true, jetzt: Long = 5_000_000L) = Alarmarten.Daten(
        kurs = 50.0, volumen = 0.0, schnitt50 = null, normalVolumen = null, exTag = null, insider = emptyList(), heute = heute, land = "US",
        aktuell = aktuell, jetzt = jetzt, streuung = streuung, aenderungPct = aenderung,
    )

    private val sigma = PriceAlert("s", "AAPL", "Apple", 0.0, above = true, art = Alarmarten.SIGMA, tagesProzent = 3.0, sigma = 2.0)

    @Test fun sigmaAlarmMeldetEinmalJeTagMitVielfachem() {
        val e = Alarmarten.pruefen(sigma, daten(5.0, 0.02))
        assertTrue(e.gemeldet)
        assertEquals("ALERT_SIGMA", e.tag)
        // 5 percent / 100 / 0.02 = 2.5
        assertEquals("2.5", e.text)
        assertEquals(5.0, e.extra, 1e-9)
        assertEquals(100L, e.neu.gemeldetAm)
        // Not again on the same day, again on the next
        assertFalse(Alarmarten.pruefen(e.neu, daten(6.0, 0.02, jetzt = 6_000_000L)).gemeldet)
        assertTrue(Alarmarten.pruefen(e.neu, daten(6.0, 0.02, heute = 101L)).gemeldet)
    }

    @Test fun sigmaAlarmSchweigtOhneGrundlage() {
        assertFalse(Alarmarten.pruefen(sigma, daten(3.5, 0.02)).gemeldet)
        assertFalse(Alarmarten.pruefen(sigma, daten(5.0, null)).gemeldet)
        assertFalse(Alarmarten.pruefen(sigma, daten(5.0, 0.02, aktuell = false)).gemeldet)
    }

    @Test fun glockeKenntSigmaAlsKursart() {
        val moeglich = Wertglocke.moeglich(AssetType.STOCK, us = true, dividende = null)
        assertTrue(Alarmarten.SIGMA in moeglich.first { it.gruppe == Wertglocke.Gruppe.KURS }.arten)
        assertEquals(Wertglocke.Gruppe.KURS, Wertglocke.gruppeVon(Alarmarten.SIGMA))
        assertTrue(Alarmarten.SIGMA in Alarmarten.ALLE)
    }

    // ---------------------------------------------------------------- Daily move with cooldown, pause, postpone

    private val jetzt0 = java.time.ZonedDateTime.of(2026, 10, 21, 14, 0, 0, 0, MarketHours.zone).toInstant().toEpochMilli()
    private val minute = 60_000L

    private fun kurs(preis: Double, zeit: Long) =
        mapOf("SAP.DE" to Quote("SAP.DE", "SAP", price = preis, prevClose = 100.0, updatedAt = zeit, marketTime = zeit - 60_000L))

    private val bewegung = PriceAlert("b", "SAP.DE", "SAP", 0.0, above = true, createdAt = jetzt0 - 86_400_000L, tagesProzent = 5.0, abkuehlMin = 60)

    @Test fun bewegungMitAbkuehlzeitMeldetNurBeiWeiterLauf() {
        val (a1, t1) = Trading.checkAlerts(Account(alerts = listOf(bewegung)), kurs(105.5, jetzt0), jetzt0)
        assertEquals(1, t1.size)
        assertEquals(jetzt0, a1.alerts.single().letzteMeldung)
        // After 30 minutes, although 11 percent: cooldown
        val z2 = jetzt0 + 30 * minute
        assertTrue(Trading.checkAlerts(a1, kurs(111.0, z2), z2).second.isEmpty())
        // After 90 minutes at 106 percent: increase 0.5 below 2.5
        val z3 = jetzt0 + 90 * minute
        assertTrue(Trading.checkAlerts(a1, kurs(106.0, z3), z3).second.isEmpty())
        // At 108.5: increase 3.0 from 2.5 on
        val (_, t4) = Trading.checkAlerts(a1, kurs(108.5, z3), z3)
        assertEquals(1, t4.size)
    }

    @Test fun pausierterAlarmUndZurueckgestellterWertMeldenNicht() {
        val pausiert = Account(alerts = listOf(bewegung.copy(pausiert = true)))
        val (nach, t) = Trading.checkAlerts(pausiert, kurs(110.0, jetzt0), jetzt0)
        assertTrue(t.isEmpty())
        assertEquals(1, nach.alerts.size)
        val einst = AlarmEinstellung().zurueckgestellt("SAP.DE", jetzt0, 120)
        val acc = Account(alerts = listOf(bewegung))
        assertTrue(Trading.checkAlerts(acc, kurs(110.0, jetzt0), jetzt0, einst).second.isEmpty())
        // 121 minutes later the pause is over
        val spaeter = jetzt0 + 121 * minute
        assertEquals(1, Trading.checkAlerts(acc, kurs(110.0, spaeter), spaeter, einst).second.size)
    }

    // ---------------------------------------------------------------- Setting

    @Test fun einstellungUeberstehtDasSpeichern() {
        val e = AlarmEinstellung(
            radarAn = true, radarStufe = SigmaAlarm.Stufe.AKTIV, radarBuendel = false, ruheAn = true, ruheVon = 23 * 60, ruheBis = 6 * 60 + 30,
            erinnerungMin = 8 * 60, ipoErinnerung = true, makroErinnerung = true, kursStart = true, kursStopp = true, kursErweitert = false,
            ruhend = mapOf("^GSPC" to 1234L, "AAPL" to AlarmEinstellung.STUMM), erinnert = listOf("ipo|x|1", "makro|FED|2026-12-09"),
        )
        assertEquals(e, AlarmEinstellung.lesen(e.kodieren()))
        assertEquals(AlarmEinstellung(), AlarmEinstellung.lesen(""))
        // Broken values fall back to the default
        assertEquals(AlarmEinstellung().erinnerungMin, AlarmEinstellung.lesen("uhr=99999;stufe=7").erinnerungMin)
        assertEquals(AlarmEinstellung().radarStufe, AlarmEinstellung.lesen("stufe=7").radarStufe)
    }

    @Test fun ruhezeitUeberMitternacht() {
        val e = AlarmEinstellung(ruheAn = true, ruheVon = 22 * 60, ruheBis = 7 * 60)
        assertTrue(e.inRuhe(23 * 60 + 30))
        assertTrue(e.inRuhe(0))
        assertTrue(e.inRuhe(6 * 60 + 59))
        assertFalse(e.inRuhe(7 * 60))
        assertFalse(e.inRuhe(12 * 60))
        assertTrue(e.inRuhe(22 * 60))
        // During the day: 13 to 15 o'clock
        val tag = AlarmEinstellung(ruheAn = true, ruheVon = 13 * 60, ruheBis = 15 * 60)
        assertTrue(tag.inRuhe(14 * 60))
        assertFalse(tag.inRuhe(15 * 60))
        assertFalse(tag.inRuhe(12 * 60 + 59))
        // Off or equal times: never
        assertFalse(e.copy(ruheAn = false).inRuhe(23 * 60))
        assertFalse(e.copy(ruheBis = 22 * 60).inRuhe(23 * 60))
    }

    @Test fun zurueckstellenStummUndWiederAn() {
        val e = AlarmEinstellung().zurueckgestellt("A", 1_000L, 120)
        assertTrue(e.ruht("A", 1_000L + 119 * minute))
        assertFalse(e.ruht("A", 1_000L + 120 * minute + 1))
        assertFalse(e.ruht("B", 1_000L))
        val stumm = e.stummGestellt("B", 2_000L)
        assertTrue(stumm.stumm("B"))
        assertTrue(stumm.ruht("B", Long.MAX_VALUE - 1))
        assertFalse(stumm.wiederAn("B").ruht("B", 2_000L))
        // Expired pauses are dropped at the next set
        val spaeter = stumm.zurueckgestellt("C", 1_000L + 500 * minute, 10)
        assertNull(spaeter.ruhend["A"])
    }

    @Test fun gemerkteErinnerungenBleibenBegrenzt() {
        var e = AlarmEinstellung()
        for (i in 1..70) e = e.gemeldet("k$i")
        assertEquals(AlarmEinstellung.MAX_ERINNERT, e.erinnert.size)
        assertEquals("k70", e.erinnert.last())
        assertEquals("k11", e.erinnert.first())
        assertEquals(e.erinnert.size, e.gemeldet("k70").erinnert.size)
    }

    // ---------------------------------------------------------------- Radar

    @Test fun radarFiltertZuerstNachProzentUndBegrenztDieAbrufe() {
        val k = (1..20).map { AlarmRadar.Kandidat("S$it", "N$it", it * 0.5, 10.0) } + AlarmRadar.Kandidat("NEG", "Neg", -9.0, 10.0)
        val vor = AlarmRadar.vorfilter(k, SigmaAlarm.Stufe.AUSGEWOGEN)
        // 3 percent and more: S6 to S20 (15) and NEG (16); the twelve strongest, the absolute value counts
        assertEquals(AlarmRadar.MAX_ABRUFE, vor.size)
        // The absolute value counts: S20 (10), S19 (9.5), then S18 (9) and NEG (-9) in input order
        assertEquals(listOf("S20", "S19", "S18", "NEG"), vor.take(4).map { it.symbol })
        assertTrue(vor.all { Math.abs(it.aenderungPct) >= 3.0 })
    }

    @Test fun radarTrefferBrauchtAuchDasVielfache() {
        val k = AlarmRadar.Kandidat("X", "X", 4.0, 12.0)
        // Balanced: 4 percent with volatility 0.015 is 2.67-fold: yes
        val t = AlarmRadar.treffer(k, 0.015, SigmaAlarm.Stufe.AUSGEWOGEN)
        assertEquals(4.0 / 100.0 / 0.015, t!!.vielfaches, 1e-9)
        // With volatility 0.025 only 1.6-fold: no
        assertNull(AlarmRadar.treffer(k, 0.025, SigmaAlarm.Stufe.AUSGEWOGEN))
        // Active (2 percent, 1.5-fold) takes that too
        assertNotNull(AlarmRadar.treffer(k, 0.025, SigmaAlarm.Stufe.AKTIV))
        assertFalse(AlarmRadar.buendeln(1, true))
        assertTrue(AlarmRadar.buendeln(2, true))
        assertFalse(AlarmRadar.buendeln(5, false))
    }

    // ---------------------------------------------------------------- Actions

    @Test fun aktionenJeArtDerMeldung() {
        assertEquals(emptyList<AlarmAktionen.Aktion>(), AlarmAktionen.aktionen(AlarmAktionen.artZuTag("ALERT_NEWS")))
        assertEquals(listOf(AlarmAktionen.Aktion.SCHARF, AlarmAktionen.Aktion.STUMM), AlarmAktionen.aktionen(AlarmAktionen.artZuTag("ALERT_ABOVE")))
        assertEquals(listOf(AlarmAktionen.Aktion.ZURUECK, AlarmAktionen.Aktion.STUMM), AlarmAktionen.aktionen(AlarmAktionen.artZuTag("ALERT_RADAR")))
        assertEquals(
            listOf(AlarmAktionen.Aktion.ZURUECK, AlarmAktionen.Aktion.STUMM, AlarmAktionen.Aktion.PAUSE),
            AlarmAktionen.aktionen(AlarmAktionen.artZuTag("ALERT_SIGMA")),
        )
        assertEquals(Wertglocke.BEWEGUNG, AlarmAktionen.artZuTag("ALERT_MOVE"))
    }

    @Test fun markeWirdUmFuenfProzentVersetzt() {
        assertEquals(210.0, AlarmAktionen.neueMarke(200.0, true), 1e-9)
        assertEquals(190.0, AlarmAktionen.neueMarke(200.0, false), 1e-9)
    }

    @Test fun pausierenBetrifftNurDieArtDesWerts() {
        val a = PriceAlert("1", "AAPL", "Apple", 0.0, true, tagesProzent = 5.0)
        val b = PriceAlert("2", "AAPL", "Apple", 0.0, true, art = Alarmarten.SIGMA)
        val c = PriceAlert("3", "MSFT", "Microsoft", 0.0, true, art = Alarmarten.SIGMA)
        val neu = AlarmAktionen.pausieren(listOf(a, b, c), "AAPL", Alarmarten.SIGMA, true)
        assertEquals(listOf(false, true, false), neu.map { it.pausiert })
        assertEquals(listOf(false, false, false), AlarmAktionen.pausieren(neu, "AAPL", Alarmarten.SIGMA, false).map { it.pausiert })
        assertTrue(AlarmAktionen.schweigt(b.copy(pausiert = true), AlarmEinstellung(), 0L))
        assertFalse(AlarmAktionen.schweigt(b, AlarmEinstellung(), 0L))
        assertTrue(AlarmAktionen.zeitkritisch(AlarmAktionen.zeitkritischSetzen(listOf(a, c), "AAPL", true), "AAPL"))
        assertFalse(AlarmAktionen.zeitkritisch(AlarmAktionen.zeitkritischSetzen(listOf(a, c), "AAPL", true), "MSFT"))
    }

    // ---------------------------------------------------------------- Reminders

    @Test fun erinnerungUhrzeitIstWaehlbar() {
        val termin = LocalDate.of(2027, 2, 3).toEpochDay()
        val erwartet = LocalDate.of(2027, 2, 2).atTime(8, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(erwartet, Alarmarten.erinnerungsZeit(termin, 1, ZoneOffset.UTC, 8 * 60 + 30))
        // Default stays 9:00
        assertEquals(LocalDate.of(2027, 2, 2).atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), Alarmarten.erinnerungsZeit(termin, 1, ZoneOffset.UTC))
        assertFalse(Alarmarten.erinnerungFaellig(termin, 1, termin - 1, erwartet - 1, ZoneOffset.UTC, 8 * 60 + 30))
        assertTrue(Alarmarten.erinnerungFaellig(termin, 1, termin - 1, erwartet, ZoneOffset.UTC, 8 * 60 + 30))
    }

    private fun ipo(name: String, status: IpoKalender.Status = IpoKalender.Status.PREIS, tag: Long = 100L, volumen: Double? = 150e6, symbol: String? = "ABC") =
        IpoKalender.Angebot(name.lowercase(), symbol, name, "NASDAQ", "14.00", null, volumen, tag, status)

    @Test fun ipoErinnerungNurFuerGrosseBoersengaengeAmTag() {
        val an = AlarmEinstellung(ipoErinnerung = true, erinnerungMin = 9 * 60)
        val liste = listOf(
            ipo("Gross Corp"), ipo("Klein Corp", volumen = 50e6), ipo("Gestern Corp", tag = 99L), ipo("Mantel Acquisition Corp"),
            ipo("Angekuendigt Corp", status = IpoKalender.Status.ANGEKUENDIGT), ipo("Ohne Kuerzel", symbol = null),
        )
        assertEquals(listOf("Gross Corp"), TerminErinnerungen.ipos(liste, 100L, 9 * 60, an).map { it.angebot.name })
        // Before the time, switched off or already notified: nothing
        assertTrue(TerminErinnerungen.ipos(liste, 100L, 9 * 60 - 1, an).isEmpty())
        assertTrue(TerminErinnerungen.ipos(liste, 100L, 9 * 60, an.copy(ipoErinnerung = false)).isEmpty())
        val schluessel = TerminErinnerungen.ipos(liste, 100L, 9 * 60, an).single().schluessel
        assertTrue(TerminErinnerungen.ipos(liste, 100L, 9 * 60, an.gemeldet(schluessel)).isEmpty())
    }

    @Test fun makroErinnerungAmTagBisZumTermin() {
        val an = AlarmEinstellung(makroErinnerung = true, erinnerungMin = 9 * 60)
        val tag = LocalDate.of(2026, 12, 9)
        // Fed on 9.12.2026 at 14:00 New York time (winter time, 19:00 UTC)
        val frueh = Instant.parse("2026-12-09T08:00:00Z").toEpochMilli()
        val treffer = TerminErinnerungen.makro(KalenderTermine.MAKRO, tag, frueh, 9 * 60, an)
        assertEquals(listOf(TradeCalendar.MakroArt.FED), treffer.map { it.art })
        assertEquals(Instant.parse("2026-12-09T19:00:00Z").toEpochMilli(), treffer.single().zeitpunkt)
        assertEquals("makro|FED|2026-12-09", treffer.single().schluessel)
        // After the event no more reminder
        assertTrue(TerminErinnerungen.makro(KalenderTermine.MAKRO, tag, Instant.parse("2026-12-09T20:00:00Z").toEpochMilli(), 9 * 60, an).isEmpty())
        assertTrue(TerminErinnerungen.makro(KalenderTermine.MAKRO, tag, frueh, 9 * 60, an.copy(makroErinnerung = false)).isEmpty())
    }

    // ---------------------------------------------------------------- Session of the US exchange

    private fun lage(iso: String) = UsSitzung.lage(Instant.parse(iso))

    @Test fun sitzungenImWinter() {
        // Tuesday 8.12.2026, New York UTC-5
        assertEquals(UsSitzung.Art.VORBOERSE, lage("2026-12-08T11:35:00Z").art)
        val vor = lage("2026-12-08T11:35:00Z")
        // 6:35 to 9:30 is 2 h 55 min
        assertEquals(175L, UsSitzung.minuten(Instant.parse("2026-12-08T11:35:00Z"), vor.eroeffnung!!))
        assertEquals("2 h 55 min", UsSitzung.dauerText(175))
        val reg = lage("2026-12-08T14:35:30Z")
        assertEquals(UsSitzung.Art.REGULAER, reg.art)
        assertNull(reg.eroeffnung)
        assertEquals(Instant.parse("2026-12-08T21:00:00Z"), reg.schluss)
        assertEquals(UsSitzung.Art.NACHBOERSE, lage("2026-12-08T22:00:00Z").art)
        // 21:00 New York: night, trading takes place on Wednesday
        assertEquals(UsSitzung.Art.OVERNIGHT, lage("2026-12-09T02:00:00Z").art)
        // 3:00 New York on Wednesday: still night
        assertEquals(UsSitzung.Art.OVERNIGHT, lage("2026-12-09T08:00:00Z").art)
    }

    @Test fun sitzungImSommerUndAmWochenende() {
        // July: UTC-4, 13:35 UTC is 9:35
        assertEquals(UsSitzung.Art.REGULAER, lage("2026-07-01T13:35:00Z").art)
        assertEquals(UsSitzung.Art.VORBOERSE, lage("2026-07-01T13:25:00Z").art)
        // Friday 11.12. in the evening: weekend follows, no night
        assertEquals(UsSitzung.Art.GESCHLOSSEN, lage("2026-12-12T02:00:00Z").art)
        val samstag = lage("2026-12-12T17:00:00Z")
        assertEquals(UsSitzung.Art.GESCHLOSSEN, samstag.art)
        assertEquals(Instant.parse("2026-12-14T14:30:00Z"), samstag.eroeffnung)
        // Sunday 20:00 New York (14.12. 01:00 UTC): the night before Monday begins
        assertEquals(UsSitzung.Art.OVERNIGHT, lage("2026-12-14T01:00:00Z").art)
        assertEquals(UsSitzung.Art.GESCHLOSSEN, lage("2026-12-13T20:00:00Z").art)
    }

    @Test fun feiertagUndVerkuerzterTag() {
        // Thanksgiving 26.11.2026: closed, the opening is on Friday at 9:30 (14:30 UTC)
        val feiertag = lage("2026-11-26T15:00:00Z")
        assertEquals(UsSitzung.Art.GESCHLOSSEN, feiertag.art)
        assertEquals(Instant.parse("2026-11-27T14:30:00Z"), feiertag.eroeffnung)
        // Friday afterwards closes at 13:00 (18:00 UTC), then after-hours
        assertEquals(UsSitzung.Art.REGULAER, lage("2026-11-27T17:30:00Z").art)
        assertEquals(UsSitzung.Art.NACHBOERSE, lage("2026-11-27T18:30:00Z").art)
        assertEquals(Instant.parse("2026-11-27T18:00:00Z"), lage("2026-11-27T17:30:00Z").schluss)
    }

    @Test fun dauerKurzform() {
        assertEquals("35 min", UsSitzung.dauerText(35))
        assertEquals("2 h", UsSitzung.dauerText(120))
        assertEquals("2 h 10 min", UsSitzung.dauerText(130))
        assertEquals("1 d", UsSitzung.dauerText(1440))
        assertEquals("1 d 1 h", UsSitzung.dauerText(1500))
        assertEquals("0 min", UsSitzung.dauerText(-5))
        // Rounding up: 61 seconds are 2 minutes
        val a = Instant.parse("2026-12-08T11:00:00Z")
        assertEquals(2L, UsSitzung.minuten(a, a.plusSeconds(61)))
        assertEquals(0L, UsSitzung.minuten(a, a))
    }

    @Test fun kursmitteilungAutoStartUndStopp() {
        fun sichtbar(iso: String, start: Boolean, stopp: Boolean, erw: Boolean) = UsSitzung.sichtbar(Instant.parse(iso), start, stopp, erw)
        // 9:00 New York (14:00 UTC) on Tuesday
        assertTrue(sichtbar("2026-12-08T14:00:00Z", false, false, false))
        assertFalse(sichtbar("2026-12-08T14:00:00Z", true, true, false))
        assertTrue(sichtbar("2026-12-08T14:00:00Z", true, true, true))
        assertFalse(sichtbar("2026-12-08T14:00:00Z", true, false, false))
        assertTrue(sichtbar("2026-12-08T22:00:00Z", true, false, false))
        // 17:00 New York: after the close
        assertFalse(sichtbar("2026-12-08T22:00:00Z", true, true, false))
        assertTrue(sichtbar("2026-12-08T22:00:00Z", true, true, true))
        assertFalse(sichtbar("2026-12-08T22:00:00Z", false, true, false))
        assertTrue(sichtbar("2026-12-08T14:00:00Z", false, true, false))
        // Saturday: never with auto-start
        assertFalse(sichtbar("2026-12-12T16:00:00Z", true, false, true))
        assertTrue(sichtbar("2026-12-12T16:00:00Z", false, true, true))
    }

    // ---------------------------------------------------------------- Texts

    @Test fun buchungstexteInBeidenSprachen() {
        assertEquals(
            "+5,0 % heute, 2,5-fach der üblichen Schwankung. Kurs 10,00 €",
            AlarmRadar0812Texte.buchung(true, "ALERT_SIGMA", "+5,0 %", "2.5", "10,00 €"),
        )
        assertEquals(
            "Radar: +5.0% today, 2.5x the usual daily swing. Price 10.00 €",
            AlarmRadar0812Texte.buchung(false, "ALERT_RADAR", "+5.0%", "2.5", "10.00 €"),
        )
        assertEquals("Börsengang heute, Preis 14.00 Dollar", AlarmRadar0812Texte.buchung(true, "ALERT_IPO", "", "14.00", ""))
        assertEquals("Heute um 20:00 Uhr", AlarmRadar0812Texte.buchung(true, "ALERT_MAKRO", "", "20:00", ""))
        assertEquals("Today", AlarmRadar0812Texte.buchung(false, "ALERT_MAKRO", "", "", ""))
        assertNull(AlarmRadar0812Texte.buchung(true, "ALERT_NEWS", "", "", ""))
        assertEquals(AlarmRadar0812Texte.schluessel(true), AlarmRadar0812Texte.schluessel(false))
    }

    @Test fun leseHintergruendeHabenLesbarenKontrast() {
        for (a in LeseHintergrund.Art.values().filter { it != LeseHintergrund.Art.STANDARD }) {
            assertTrue(a.name + " Schrift", Erscheinung.kontrast(a.grund, a.text) >= 7.0)
            assertTrue(a.name + " zweite Schrift", Erscheinung.kontrast(a.grund, a.text2) >= 4.5)
        }
        assertEquals(LeseHintergrund.Art.PAPIER, LeseHintergrund.lesen("papier"))
        assertEquals(LeseHintergrund.Art.STANDARD, LeseHintergrund.lesen("unbekannt"))
        assertTrue(LeseHintergrund.dunkel(LeseHintergrund.Art.SCHWARZ))
        assertFalse(LeseHintergrund.dunkel(LeseHintergrund.Art.WEISS))
    }
}
