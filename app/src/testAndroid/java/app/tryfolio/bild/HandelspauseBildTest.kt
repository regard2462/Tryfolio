package app.tryfolio.bild

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.engine.TagesAchse
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.PriceChart
import app.tryfolio.ui.PriceChartRand
import app.tryfolio.ui.TAGES_MINDEST_ANTEIL
import app.tryfolio.ui.dayAxis
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.sin

/*
 * Tageschart 1T einer Boerse mit Mittagspause (erfundene Kurse im Zweiminutentakt, Sitzungen 9:00 bis 11:30 und 12:30 bis 15:30 Ortszeit
 * Tokio). ohnePause zeigt die Achse mit der Pausenzeit als freier Flaeche (Linie unterbrochen), mitPause die zusammengezogene Achse mit
 * durchgehender Linie.
 */
class HandelspauseBildTest : BildTestBasis() {
    private val zone = ZoneId.of("Asia/Tokyo")
    private val tag = LocalDate.of(2026, 11, 4)
    private fun zeit(h: Int, m: Int): Long = tag.atTime(LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()

    private fun reihe(): List<Candle> {
        val l = ArrayList<Candle>()
        var i = 0
        for ((von, bis) in listOf(zeit(9, 0) to zeit(11, 30), zeit(12, 30) to zeit(15, 30))) {
            var t = von
            while (t <= bis) {
                val p = 1500.0 + 0.2 * i + 14 * sin(i / 14.0) + 5 * sin(i / 3.3)
                l.add(Candle(t, p, p, p, p)); t += 2 * 60_000L; i++
            }
        }
        return l
    }

    @Composable
    private fun Chart(achse: TagesAchse?, kerzen: List<Candle>) {
        androidx.compose.foundation.layout.Column {
            PriceChart(
                candles = kerzen, modifier = Modifier.fillMaxWidth().height(210.dp), baseline = kerzen.first().close, domain = achse,
                preisText = { Fmt.num(it, 2) }, padOben = 8.dp, mindestAnteil = TAGES_MINDEST_ANTEIL,
            )
            PriceChartRand(kerzen, domain = achse)
        }
    }

    @Test
    fun ohnePause() {
        val k = reihe()
        val a = dayAxis(Range.D1, zeit(9, 0), zeit(15, 30), k, zeit(18, 0), null)
        aufnehmen("chart_1t_pause_ohne", Varianten.ohneSchrift) { Chart(a, k) }
    }

    @Test
    fun mitPause() {
        val k = reihe()
        val a = dayAxis(Range.D1, zeit(9, 0), zeit(15, 30), k, zeit(18, 0), "9064.T")
        aufnehmen("chart_1t_pause_mit", Varianten.ohneSchrift) { Chart(a, k) }
    }
}
