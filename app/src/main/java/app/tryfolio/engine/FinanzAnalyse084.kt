package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import kotlin.math.abs

// [0.84] Finanzanalyse-Erweiterungen: DuPont-Zerlegung der Eigenkapitalrendite (ROE),
// Common-Size- und Vorjahresrechnung fuer Abschluesse.
// Reine Rechnungen ohne Netzabruf und ohne Android-Abhaengigkeiten.
object FinanzAnalyse084 {

    // ------------------------------------------------------------ 1. DuPont-Zerlegung (ROE)

    data class DupontJahr(
        val jahr: String,
        val ende: String,
        val nettomargePct: Double,
        val kapitalumschlag: Double,
        val finanzhebel: Double,
        val roePct: Double,
    )

    // Zerlegt die Eigenkapitalrendite je Geschaeftsjahr (bis maxJahre, aeltestes zuerst):
    // Nettomarge = Gewinn / Umsatz (in %)
    // Kapitalumschlag = Umsatz / Bilanzsumme
    // Finanzhebel = Bilanzsumme / Eigenkapital
    // ROE = Nettomarge * Kapitalumschlag * Finanzhebel (in %)
    // Jahre mit fehlenden Werten, Umsatz <= 0, Bilanzsumme <= 0 oder Eigenkapital <= 0 werden uebersprungen.
    fun dupont(jahre: List<Qualitaet.Jahr>, maxJahre: Int = 5): List<DupontJahr> {
        if (jahre.isEmpty() || maxJahre <= 0) return emptyList()
        // Bilanzposten in der Einheit des Umsatzes (wie bei Piotroski und Altman), auch bei gemerkten Jahren
        return Qualitaet.einheitBereinigt(jahre)
            .sortedBy { it.ende }
            .mapNotNull { j ->
                val umsatz = j.umsatz?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
                val bilanzsumme = j.bilanzsumme?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
                val verbindlichkeiten = j.verbindlichkeiten?.takeIf { it.isFinite() } ?: return@mapNotNull null
                val eigenkapital = bilanzsumme - verbindlichkeiten
                if (!eigenkapital.isFinite() || eigenkapital <= 0.0) return@mapNotNull null
                val gewinn = j.nettogewinn?.takeIf { it.isFinite() } ?: return@mapNotNull null
                val marge = gewinn / umsatz * 100.0
                val umschlag = umsatz / bilanzsumme
                val hebel = bilanzsumme / eigenkapital
                val roe = marge * umschlag * hebel
                if (!marge.isFinite() || !umschlag.isFinite() || !hebel.isFinite() || !roe.isFinite()) return@mapNotNull null
                val jahrText = j.ende.trim().take(4).ifBlank { j.ende }
                DupontJahr(jahrText, j.ende, marge, umschlag, hebel, roe)
            }
            .takeLast(maxJahre)
    }

    // Rueckfall aus dem Firmenprofil, wenn keine Jahresabschluesse geladen sind.
    fun dupontAusProfil(p: MarketApi.Profile): List<DupontJahr> {
        val letzte = p.yearly.lastOrNull() ?: return emptyList()
        val umsatz = letzte.revenue.takeIf { it.isFinite() && it > 0.0 } ?: return emptyList()
        val gewinn = letzte.earnings.takeIf { it.isFinite() } ?: return emptyList()
        val bilanzsumme = p.totalAssets.takeIf { it.isFinite() && it > 0.0 } ?: return emptyList()
        val eigenkapital = p.equity.takeIf { it.isFinite() && it > 0.0 }
            ?: (bilanzsumme - p.totalLiabilities).takeIf { p.totalLiabilities.isFinite() && it.isFinite() && it > 0.0 }
            ?: return emptyList()
        val marge = gewinn / umsatz * 100.0
        val umschlag = umsatz / bilanzsumme
        val hebel = bilanzsumme / eigenkapital
        val roe = RoeEinheitlich.ausAbschluss(gewinn, eigenkapital) ?: (marge * umschlag * hebel)
        if (!marge.isFinite() || !umschlag.isFinite() || !hebel.isFinite() || !roe.isFinite()) return emptyList()
        val jahrText = letzte.label.trim().take(4).ifBlank { letzte.label }
        return listOf(DupontJahr(jahrText, letzte.label, marge, umschlag, hebel, roe))
    }

    // ------------------------------------------------------------ 2. Common-Size und YoY

    enum class AnsichtModus { ABSOLUT, COMMON_SIZE, YOY }

    // Anteil am Bezugswert in Prozent (z. B. % vom Umsatz oder % der Bilanzsumme).
    // Bei fehlendem oder nicht-positivem Bezugswert null.
    fun commonSizeProzent(wert: Double?, bezug: Double?): Double? {
        if (wert == null || bezug == null || !wert.isFinite() || !bezug.isFinite() || bezug <= 0.0) return null
        val erg = wert / bezug * 100.0
        return erg.takeIf { it.isFinite() }
    }

    // Veraenderung zum Vorjahr in Prozent. Bei nicht-positivem Vorjahreswert null, da sonst kein sinnvolles Vorzeichen entsteht.
    fun yoyProzent(aktuell: Double?, vorher: Double?): Double? {
        if (aktuell == null || vorher == null || !aktuell.isFinite() || !vorher.isFinite() || vorher <= 0.0) return null
        val erg = (aktuell - vorher) / vorher * 100.0
        return erg.takeIf { it.isFinite() }
    }

    // Vergleichsperiode fuer YoY: bei Jahren das Vorjahr, bei Quartalen nach Moeglichkeit dasselbe Quartal des Vorjahrs.
    fun vorjahrPeriode(periods: List<MarketApi.FinPeriod>, quarterly: Boolean): MarketApi.FinPeriod? {
        if (periods.size < 2) return null
        if (!quarterly) return periods[periods.lastIndex - 1]
        val latest = periods.last()
        val m = Regex("(\\d)Q(\\d{4})").matchEntire(latest.label.trim())
        if (m != null) {
            val ziel = "${m.groupValues[1]}Q${m.groupValues[2].toInt() - 1}"
            periods.firstOrNull { it.label.trim() == ziel }?.let { return it }
        }
        // Beschriftung ist ein Datum (Quartale aus der Gewinn- und Verlustrechnung): Quartal mit Ende rund ein Jahr vor dem letzten
        if (latest.endDate > 0L) {
            val tagMs = 86_400_000L
            val soll = latest.endDate - 365L * tagMs
            periods.filter { it !== latest && it.endDate > 0L && abs(it.endDate - soll) <= 20L * tagMs }
                .minByOrNull { abs(it.endDate - soll) }?.let { return it }
        }
        // Kein Vorjahresquartal in der Liste: nichts anzeigen, das Vorquartal waere eine falsche Veraenderung zum Vorjahr
        return null
    }
}
