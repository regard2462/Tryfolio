package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// "Heute" im Depotkopf: Am selben Tag eingetragene (importierte) Positionen messen ihre Tagesbewegung vom Vortagesschluss, nicht
// vom angegebenen Einstand. Sonst stand im Kopf die ganze Bewegung seit dem Einstand (minus), obwohl jede Zeile plus zeigte.
class Fassung598TagesaenderungImportTest {
    private val zone: ZoneId = ZoneId.of("Europe/Berlin")
    private fun at(date: String, hour: Int = 12, minute: Int = 0): Long =
        LocalDate.parse(date).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    // Mittwoch, 4. Maerz 2026, 14 Uhr
    private val now = at("2026-03-04", 14)
    private fun quote(preis: Double, vortag: Double) = Quote("AAA", price = preis, prevClose = vortag, updatedAt = now)

    private fun importiert(einstand: Double): Account {
        // Kaufdatum heute, 12 Uhr (so setzt die Eingabemaske den Kauf eines heutigen Tages), Uebernahme um 14 Uhr
        val r = Trading.importPosition(Account(), "AAA", "A", 10.0, einstand, at("2026-03-04", 12), now)
        assertTrue(r.ok)
        return r.account
    }

    @Test fun importHeuteMisstVomVortagesschluss() {
        // Einstand 105, Vortagesschluss 100, jetzt 101: Heute +1 %, nicht -3,8 % seit dem Einstand
        val v = Trading.value(importiert(105.0), mapOf("AAA" to quote(101.0, 100.0)), now)
        val p = v.positions.single()
        assertEquals(10.0, p.dayChange, 1e-9)
        assertEquals(1.0, p.dayChangePct, 1e-9)
        assertEquals(10.0, v.dayChange, 1e-9)
        assertEquals(1.0, v.dayChangePct, 1e-9)
        // Das Ergebnis seit dem Einstand bleibt davon unberuehrt
        assertEquals(-40.0, p.profit, 1e-9)
    }

    @Test fun kopfUndZeilenZeigenDieselbeRichtungBeiMehrerenImporten() {
        val a = Trading.importPosition(Account(), "AAA", "A", 10.0, 110.0, at("2026-03-04", 12), now).account
        val b = Trading.importPosition(a, "BBB", "B", 5.0, 50.0, at("2026-03-04", 12), now).account
        val q = mapOf(
            "AAA" to quote(101.0, 100.0),
            "BBB" to Quote("BBB", price = 40.0, prevClose = 39.0, updatedAt = now),
        )
        val v = Trading.value(b, q, now)
        assertTrue(v.positions.all { it.dayChangePct > 0 })
        assertTrue(v.dayChange > 0)
        assertEquals(v.positions.sumOf { it.dayChange }, v.dayChange, 1e-9)
    }

    @Test fun heuteImAppGekauftZaehltWeiterAbKaufkurs() {
        val r = Trading.buy(Account(cash = 10_000.0), "AAA", "A", "AAA", 10.0, 100.5, now = now - 60_000L, fee = 0.0)
        assertTrue(r.ok)
        val v = Trading.value(r.account, mapOf("AAA" to quote(101.0, 100.0)), now)
        val p = v.positions.single()
        assertEquals(5.0, p.dayChange, 1e-9)
        // Die Zeile misst wie der Kopf: 0,5 von 100,5 und nicht 1 % des Kurses
        assertEquals(0.5 / 100.5 * 100.0, p.dayChangePct, 1e-9)
        assertEquals(p.dayChangePct, v.dayChangePct, 1e-9)
    }

    @Test fun kaufNachDemImportZaehltAbKaufkurs() {
        val a = importiert(105.0)
        val r = Trading.buy(a.copy(cash = 10_000.0), "AAA", "A", "AAA", 10.0, 100.5, now = now + 60_000L, fee = 0.0)
        assertTrue(r.ok)
        val v = Trading.value(r.account, mapOf("AAA" to quote(101.0, 100.0)), now + 120_000L)
        // 10 Stueck vom Vortagesschluss: +10, 10 Stueck ab 100,5: +5
        assertEquals(15.0, v.dayChange, 1e-9)
    }

    @Test fun aelterePositionUnveraendert() {
        val r = Trading.importPosition(Account(), "AAA", "A", 10.0, 90.0, at("2026-01-02"), now)
        val v = Trading.value(r.account, mapOf("AAA" to quote(105.0, 100.0)), now)
        assertEquals(50.0, v.dayChange, 1e-9)
        assertEquals(5.0, v.positions.single().dayChangePct, 1e-9)
    }
}
