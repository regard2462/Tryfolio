package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset

// Makro-Regime (0.86): Wachstum und Inflation, jeweils die Richtung ueber sechs Monate, ergeben vier Felder.
//   Wachstum steigt, Inflation faellt:  AUFSCHWUNG
//   Wachstum steigt, Inflation steigt:  UEBERHITZUNG
//   Wachstum faellt, Inflation steigt:  STAGFLATION
//   Wachstum faellt, Inflation faellt:  ABSCHWUNG
// Wachstum: OECD-Fruehindikator (CLI, Monatswerte, Langzeitmittel 100), derselbe wie bei der Konjunkturphase.
// Inflation: Jahresrate der Verbraucherpreise aus dem Monatsindex (Preisindex heute gegen vor zwoelf Monaten); ihre Richtung ist der
// Vergleich mit der Jahresrate vor sechs Monaten. Gleiche Werte zaehlen als steigend, wie bei der Konjunkturphase.
// Zuordnung zu Branchen: allein aus den Kursen der Branchen-ETFs der Branchenphase. Je Monat gilt das Regime vom Ende des Vormonats;
// betrachtet wird die Monatsrendite jeder Branche abzueglich des Durchschnitts aller Branchen der Region. Der Mittelwert dieser
// Ueberrendite je Regime zeigt, welche Branchen in solchen Monaten vorn und hinten lagen. Das ist eine Rueckschau, keine Prognose.
// Reine Rechnung ohne Netz.
object Makroregime {
    enum class Regime { AUFSCHWUNG, UEBERHITZUNG, STAGFLATION, ABSCHWUNG }

    const val RICHTUNG_MONATE = 6

    // Neuester Monat der Lage darf hoechstens so alt sein
    const val MAX_ALTER_MONATE = 4

    // Mindestzahl Monate eines Regimes je Branche, Mindestzahl Branchen mit Rendite in einem Monat, Zahl der Nennungen je Seite
    const val MIN_MONATE = 12
    const val MIN_BRANCHEN = 5
    const val SPITZE = 3

    fun regime(wachstumSteigt: Boolean, inflationSteigt: Boolean): Regime = when {
        wachstumSteigt && !inflationSteigt -> Regime.AUFSCHWUNG
        wachstumSteigt && inflationSteigt -> Regime.UEBERHITZUNG
        !wachstumSteigt && inflationSteigt -> Regime.STAGFLATION
        else -> Regime.ABSCHWUNG
    }

    // ------------------------------------------------------------ Reihen

    fun monat(text: String): YearMonth? = runCatching { YearMonth.parse(text.take(7)) }.getOrNull()

    // Monatsreihe aus (Text "JJJJ-MM", Wert); ungueltige Monate und Werte fallen weg
    fun reihe(punkte: List<Pair<String, Double>>): Map<YearMonth, Double> {
        val aus = HashMap<YearMonth, Double>()
        for ((m, w) in punkte) {
            val ym = monat(m) ?: continue
            if (w.isFinite()) aus[ym] = w
        }
        return aus
    }

    // Mittel mehrerer Laender je Monat, nur Monate, in denen mindestens so viele Laender einen Wert haben
    fun mittel(reihen: List<Map<YearMonth, Double>>, mindestens: Int = 1): Map<YearMonth, Double> {
        val alle = reihen.flatMap { it.keys }.toSet()
        val aus = HashMap<YearMonth, Double>()
        for (m in alle) {
            val w = reihen.mapNotNull { it[m] }
            if (w.size >= mindestens) aus[m] = w.average()
        }
        return aus
    }

    // DBnomics-Antwort des OECD-Fruehindikators: Monatsreihe je Land (alpha-3) ueber die ganze Geschichte, nur die gewuenschten Laender
    fun cliReihen(text: String, laender: Set<String>): Map<String, Map<YearMonth, Double>> {
        val docs = runCatching { Json.parseToJsonElement(text).jsonObject["series"]?.jsonObject?.get("docs")?.jsonArray }.getOrNull() ?: return emptyMap()
        val aus = LinkedHashMap<String, Map<YearMonth, Double>>()
        for (e in docs) {
            val o = e as? JsonObject ?: continue
            val code = (o["dimensions"] as? JsonObject)?.get("REF_AREA")?.jsonPrimitive?.content ?: continue
            if (code !in laender) continue
            val perioden = o["period"] as? JsonArray ?: continue
            val werte = o["value"] as? JsonArray ?: continue
            val punkte = perioden.indices.mapNotNull { i ->
                val m = (perioden[i] as? JsonPrimitive)?.content ?: return@mapNotNull null
                val w = (werte.getOrNull(i) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                m to w
            }
            val r = reihe(punkte)
            if (r.isNotEmpty()) aus[code] = r
        }
        return aus
    }

    // ------------------------------------------------------------ Richtung und Lage

    // Jahresrate der Preise in Prozent: Index im Monat gegen denselben Monat des Vorjahres
    fun inflationJahr(index: Map<YearMonth, Double>, m: YearMonth): Double? {
        val jetzt = index[m] ?: return null
        val vor = index[m.minusMonths(12)]?.takeIf { it > 0 } ?: return null
        return (jetzt / vor - 1) * 100
    }

    // Wachstum im Monat gegen vor sechs Monaten: true steigt (gleich zaehlt als steigend); null, wenn ein Wert fehlt
    fun wachstumSteigt(cli: Map<YearMonth, Double>, m: YearMonth): Boolean? {
        val jetzt = cli[m] ?: return null
        val vor = cli[m.minusMonths(RICHTUNG_MONATE.toLong())] ?: return null
        return jetzt >= vor
    }

    fun inflationSteigt(index: Map<YearMonth, Double>, m: YearMonth): Boolean? {
        val jetzt = inflationJahr(index, m) ?: return null
        val vor = inflationJahr(index, m.minusMonths(RICHTUNG_MONATE.toLong())) ?: return null
        return jetzt >= vor
    }

    fun regimeIn(cli: Map<YearMonth, Double>, index: Map<YearMonth, Double>, m: YearMonth): Regime? {
        val w = wachstumSteigt(cli, m) ?: return null
        val i = inflationSteigt(index, m) ?: return null
        return regime(w, i)
    }

    class Lage(val regime: Regime, val monat: YearMonth, val wachstumSteigt: Boolean, val inflationSteigt: Boolean, val inflation: Double)

    // Lage im neuesten Monat, fuer den beide Reihen alle Werte haben; null, wenn dieser Monat laenger als MAX_ALTER_MONATE zurueckliegt
    fun lage(cli: Map<YearMonth, Double>, index: Map<YearMonth, Double>, jetzt: YearMonth): Lage? {
        val spaetester = minOf(cli.keys.maxOrNull() ?: return null, index.keys.maxOrNull() ?: return null)
        var m = spaetester
        repeat(3) {
            val w = wachstumSteigt(cli, m)
            val i = inflationSteigt(index, m)
            val rate = inflationJahr(index, m)
            if (w != null && i != null && rate != null) {
                if (m < jetzt.minusMonths(MAX_ALTER_MONATE.toLong())) return null
                return Lage(regime(w, i), m, w, i, rate)
            }
            m = m.minusMonths(1)
        }
        return null
    }

    // Regime jedes Monats zwischen von und bis, in denen beide Reihen reichen
    fun verlauf(cli: Map<YearMonth, Double>, index: Map<YearMonth, Double>, von: YearMonth, bis: YearMonth): Map<YearMonth, Regime> {
        val aus = LinkedHashMap<YearMonth, Regime>()
        var m = von
        while (m <= bis) {
            regimeIn(cli, index, m)?.let { aus[m] = it }
            m = m.plusMonths(1)
        }
        return aus
    }

    // ------------------------------------------------------------ Branchen

    class Wert(val symbol: String, val ueberrendite: Double, val monate: Int)

    // vorn: hoechste mittlere Monats-Ueberrendite in Monaten dieses Regimes, hinten: niedrigste; monate: Zahl der Regime-Monate im Verlauf;
    // seit: erster Monat der Auswertung
    class Zuordnung(val regime: Regime, val monate: Int, val seit: YearMonth, val vorn: List<Wert>, val hinten: List<Wert>)

    private fun monatVon(ms: Long): YearMonth = YearMonth.from(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC))

    // Monatsrenditen in Prozent aus Tagesschlusskursen: Schluss des Monats gegen Schluss des Vormonats, nur aufeinanderfolgende Monate
    fun monatsrenditen(kurse: List<Pair<Long, Double>>): Map<YearMonth, Double> {
        val ende = java.util.TreeMap<YearMonth, Double>()
        for ((t, k) in kurse.sortedBy { it.first }) if (k > 0 && k.isFinite()) ende[monatVon(t)] = k
        val aus = HashMap<YearMonth, Double>()
        for ((m, k) in ende) {
            val vor = ende[m.minusMonths(1)] ?: continue
            aus[m] = (k / vor - 1) * 100
        }
        return aus
    }

    // Zuordnung fuer ein Regime. kurse: Schlusskurse je Branchen-ETF der Region (Symbol). null, wenn zu wenige Monate oder Branchen vorliegen.
    fun zuordnung(regime: Regime, verlauf: Map<YearMonth, Regime>, kurse: Map<String, List<Pair<Long, Double>>>): Zuordnung? {
        val renditen = kurse.mapValues { monatsrenditen(it.value) }.filterValues { it.isNotEmpty() }
        if (renditen.size < MIN_BRANCHEN) return null
        val monate = renditen.values.flatMap { it.keys }.toSortedSet()
        val summe = HashMap<String, Double>()
        val zahl = HashMap<String, Int>()
        val genutzt = ArrayList<YearMonth>()
        for (m in monate) {
            if (verlauf[m.minusMonths(1)] != regime) continue
            val r = renditen.mapNotNull { (s, x) -> x[m]?.let { s to it } }
            if (r.size < MIN_BRANCHEN) continue
            val schnitt = r.sumOf { it.second } / r.size
            genutzt += m
            for ((s, x) in r) { summe[s] = (summe[s] ?: 0.0) + (x - schnitt); zahl[s] = (zahl[s] ?: 0) + 1 }
        }
        if (genutzt.size < MIN_MONATE) return null
        val werte = zahl.filterValues { it >= MIN_MONATE }.map { (s, n) -> Wert(s, summe.getValue(s) / n, n) }
        if (werte.size < 2) return null
        val sortiert = werte.sortedByDescending { it.ueberrendite }
        val k = minOf(SPITZE, sortiert.size / 2)
        return Zuordnung(regime, genutzt.size, genutzt.first(), sortiert.take(k), sortiert.takeLast(k).reversed())
    }
}
