package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs

// Waehrungsstaerke der 8 Hauptwaehrungen (Majors: USD, EUR, JPY, GBP, CHF, CAD, AUD, NZD) aus taeglichen Yahoo-FX-Kursen
// sowie 2-Jahres-Zinsdifferenz aus vorhandenen Staatsanleihe-Zinskurven gegen die 3M-FX-Bewegung (0.84).
object WaehrungsStaerke084 {

    private const val TAG_MS = 86_400_000L

    enum class Zeitraum(val tage: Int) {
        WOCHE_1(7),
        MONAT_1(30),
        MONAT_3(90),
        JAHR_1(365),
    }

    // Definition eines USD-bezogenen FX-Paars. usdJeEinheit=true bedeutet Kurs = USD je 1 Einheit der Waehrung (z. B. EURUSD=X).
    data class FxPaar(
        val symbol: String,
        val waehrung: String,
        val usdJeEinheit: Boolean,
        val basis: String,
        val gegen: String,
    )

    val MAJORS = listOf("USD", "EUR", "JPY", "GBP", "CHF", "CAD", "AUD", "NZD")

    val PAARE = listOf(
        FxPaar("EURUSD=X", "EUR", usdJeEinheit = true, basis = "EUR", gegen = "USD"),
        FxPaar("USDJPY=X", "JPY", usdJeEinheit = false, basis = "USD", gegen = "JPY"),
        FxPaar("GBPUSD=X", "GBP", usdJeEinheit = true, basis = "GBP", gegen = "USD"),
        FxPaar("USDCHF=X", "CHF", usdJeEinheit = false, basis = "USD", gegen = "CHF"),
        FxPaar("USDCAD=X", "CAD", usdJeEinheit = false, basis = "USD", gegen = "CAD"),
        FxPaar("AUDUSD=X", "AUD", usdJeEinheit = true, basis = "AUD", gegen = "USD"),
        FxPaar("NZDUSD=X", "NZD", usdJeEinheit = true, basis = "NZD", gegen = "USD"),
    )

    val SYMBOLE: List<String> = PAARE.map { it.symbol }

    data class Staerke(
        val waehrung: String,
        val prozent: Double,
    )

    data class ZinsDifferenz(
        val paarLabel: String,
        val symbol: String,
        val basis: String,
        val gegen: String,
        val zinsBasis: Double,
        val zinsGegen: Double,
        val differenzPp: Double,
        val fx3mPct: Double?,
        val laufzeitJahre: Int,
        val gleichlauf: Boolean?,
    )

    // Gleichgewichtete relative Staerke jeder der 8 Hauptwaehrungen ueber den gewaehlten Zeitraum (in Prozent), absteigend sortiert.
    // Fuer jede Waehrung c wird zunaechst ihre Veraenderung gegen USD bestimmt (r_c), dann gegen jede andere Waehrung o als
    // (1 + r_c) / (1 + r_o) - 1 und ueber die anderen 7 Waehrungen gemittelt.
    fun berechneStaerke(reihen: Map<String, List<Candle>>, zeitraum: Zeitraum): List<Staerke> {
        val gegenUsd = LinkedHashMap<String, Double>()
        gegenUsd["USD"] = 0.0
        for (p in PAARE) {
            val kerzen = reihen[p.symbol].orEmpty().filter { it.close.isFinite() && it.close > 0.0 }.sortedBy { it.t }
            val aenderung = aenderungFuerTage(kerzen, zeitraum.tage) ?: continue
            // Bei EURUSD=X ist der Kurs bereits USD je EUR; bei USDJPY=X ist 1/Kurs USD je JPY.
            val faktorUsd = if (p.usdJeEinheit) 1.0 + aenderung else 1.0 / (1.0 + aenderung)
            if (faktorUsd.isFinite() && faktorUsd > 0.0) {
                gegenUsd[p.waehrung] = faktorUsd - 1.0
            }
        }
        if (gegenUsd.size < 2) return emptyList()

        val aktiv = MAJORS.filter { it in gegenUsd }
        return aktiv.map { w ->
            val fW = 1.0 + gegenUsd.getValue(w)
            var summe = 0.0
            var anzahl = 0
            for (andere in aktiv) {
                if (andere == w) continue
                val fA = 1.0 + gegenUsd.getValue(andere)
                if (fA > 0.0) {
                    summe += (fW / fA) - 1.0
                    anzahl++
                }
            }
            val pct = if (anzahl > 0) (summe / anzahl) * 100.0 else 0.0
            Staerke(w, pct)
        }.sortedByDescending { it.prozent }
    }

    // 2-Jahres-Zinsdifferenz (Basis minus Gegenwaehrung in Prozentpunkten) gegen die 3-Monats-Bewegung des FX-Paares
    // fuer Hauptpaare mit verfuegbaren Staatsanleiherenditen (USA, Eurozone, UK, Kanada, Japan).
    fun berechneZinsDifferenzen(
        zinskurven: Marktkurven.Zinskurven?,
        reihen: Map<String, List<Candle>>,
    ): List<ZinsDifferenz> {
        if (zinskurven == null) return emptyList()
        val zinsUsa = renditeNahe2J(zinskurven.usa?.heute)
        val zinsEur = renditeNahe2J(zinskurven.euro?.heute) ?: renditeNahe2J(zinskurven.deutschland?.heute)
        val zinsGbp = renditeNahe2J(zinskurven.laender["GB"]?.heute)
        val zinsCad = renditeNahe2J(zinskurven.laender["CA"]?.heute)
        val zinsJpy = renditeNahe2J(zinskurven.laender["JP"]?.heute)

        val renditen = mapOf(
            "USD" to zinsUsa,
            "EUR" to zinsEur,
            "GBP" to zinsGbp,
            "CAD" to zinsCad,
            "JPY" to zinsJpy,
        )

        val zielPaare = listOf("EURUSD=X", "USDJPY=X", "GBPUSD=X", "USDCAD=X")
        return zielPaare.mapNotNull { sym ->
            val p = PAARE.firstOrNull { it.symbol == sym } ?: return@mapNotNull null
            val b = renditen[p.basis] ?: return@mapNotNull null
            val g = renditen[p.gegen] ?: return@mapNotNull null
            val diff = b.first - g.first
            val kerzen = reihen[sym].orEmpty().filter { it.close.isFinite() && it.close > 0.0 }.sortedBy { it.t }
            val fx3m = aenderungFuerTage(kerzen, Zeitraum.MONAT_3.tage)?.times(100.0)
            val laufzeit = maxOf(b.second, g.second)
            val gleich = if (fx3m != null && abs(diff) >= 0.05 && abs(fx3m) >= 0.1) (diff > 0.0) == (fx3m > 0.0) else null
            ZinsDifferenz(
                paarLabel = "${p.basis}/${p.gegen}",
                symbol = sym,
                basis = p.basis,
                gegen = p.gegen,
                zinsBasis = b.first,
                zinsGegen = g.first,
                differenzPp = diff,
                fx3mPct = fx3m,
                laufzeitJahre = laufzeit,
                gleichlauf = gleich,
            )
        }
    }

    // Sucht 2J-Rendite (730 Tage); falls eine Notenbank (z. B. BoE) erst ab 5J meldet, wird der kuerzeste Punkt bis 5J genutzt
    // und die tatsaechliche Laufzeit in Jahren zurueckgegeben.
    private fun renditeNahe2J(kurve: Marktkurven.Kurve?): Pair<Double, Int>? {
        if (kurve == null || kurve.punkte.isEmpty()) return null
        val zweiJ = Marktkurven.jahre(2)
        kurve.wert(zweiJ)?.takeIf { it.isFinite() }?.let { return it to 2 }
        val nahe = kurve.punkte
            .filter { it.wert.isFinite() && it.tage in 365..Marktkurven.jahre(5) }
            .minByOrNull { abs(it.tage - zweiJ) } ?: return null
        val jahre = (nahe.tage / 365.0).toInt().coerceAtLeast(1)
        return nahe.wert to jahre
    }

    // Prozentuale Aenderung als Dezimalwert (0.02 = +2 %) zwischen dem juengsten Schluss und dem letzten Schluss auf oder vor
    // `tage` Kalendertagen davor (Toleranz fuer Wochenenden/Feiertage: 14 Tage).
    internal fun aenderungFuerTage(sortiert: List<Candle>, tage: Int): Double? {
        if (sortiert.size < 2) return null
        val aktuell = sortiert.last()
        val zielZeit = aktuell.t - tage * TAG_MS
        val basis = sortiert.lastOrNull { it.t <= zielZeit }
            ?.takeIf { zielZeit - it.t <= 14L * TAG_MS }
            ?: sortiert.firstOrNull { it.t >= zielZeit - 5L * TAG_MS && it.t < aktuell.t }
            ?: return null
        if (basis.close <= 0.0) return null
        return (aktuell.close / basis.close) - 1.0
    }
}
