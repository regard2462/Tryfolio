package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

// Yield curves of Sweden and Brazil (0.88), shown in the market curves next to the other countries.
// Sweden: Riksbank, yield of Swedish government bonds (2, 5, 7 and 10 years), open interface without a key.
// The Riksbank's terms permit free use and require the attribution "Source: Sveriges Riksbank".
// Brazil: Tesouro Nacional (Tesouro Transparente), buy rates of the Prefixado securities of Tesouro Direto, license ODbL
// (attribution, redistribution of derived databases under the same license). The app only displays the curve.
object ZusatzKurven {

    private const val TAG = 86_400_000L

    // ---- Sweden

    const val RIKSBANK_SEITE = "https://www.riksbank.se/en-gb/statistics/interest-rates-and-exchange-rates/"
    private const val RIKSBANK_API = "https://api.riksbank.se/swea/v1/Observations"

    // Series of the Riksbank with their term in years
    val RIKSBANK_REIHEN = mapOf("SEGVB2YC" to 2, "SEGVB5YC" to 5, "SEGVB7YC" to 7, "SEGVB10YC" to 10)

    fun riksbankAdresse(reihe: String, von: java.time.LocalDate, bis: java.time.LocalDate) = "$RIKSBANK_API/$reihe/$von/$bis"

    // Response of a series: [{"date":"2026-11-30","value":2.974}, ...]; day (since 1970) and yield in percent
    fun riksbankLesen(text: String): Map<Long, Double> = runCatching {
        (Json.parseToJsonElement(text) as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val d = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(o["date"]?.jsonPrimitive?.contentOrNull.orEmpty()) ?: return@mapNotNull null
            val w = o["value"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val tag = runCatching { java.time.LocalDate.of(d.groupValues[1].toInt(), d.groupValues[2].toInt(), d.groupValues[3].toInt()).toEpochDay() }.getOrNull()
                ?: return@mapNotNull null
            tag to w
        }.toMap()
    }.getOrDefault(emptyMap())

    // Curves per day from the series (series to day and yield), oldest first; only days with at least two terms
    fun riksbankKurven(reihen: Map<String, Map<Long, Double>>): List<Marktkurven.Kurve> {
        val tage = reihen.values.flatMap { it.keys }.toSortedSet()
        return tage.mapNotNull { t ->
            val p = RIKSBANK_REIHEN.mapNotNull { (id, j) -> reihen[id]?.get(t)?.let { Marktkurven.Punkt(Marktkurven.jahre(j), it) } }.sortedBy { it.tage }
            if (p.size >= 2) Marktkurven.Kurve(t, p) else null
        }
    }

    // ---- Brazil

    const val TESOURO_SEITE = "https://www.tesourotransparente.gov.br/ckan/dataset/taxas-dos-titulos-ofertados-pelo-tesouro-direto"
    const val TESOURO_ADRESSE =
        "https://www.tesourotransparente.gov.br/ckan/dataset/df56aa42-484a-4a59-8184-7676580c81e3/resource/796d2059-14e9-44e3-80c9-2d9e30b405c1/download/precotaxatesourodireto.csv"

    // Full years onto which the curve is computed, provided they lie between the shortest and longest maturity
    val BRASILIEN_JAHRE = listOf(1, 2, 3, 5, 7, 10)

    private val NOMINAL = setOf("Tesouro Prefixado", "Tesouro Prefixado com Juros Semestrais")

    private fun tag(d: String): Long? {
        val m = Regex("""^(\d{2})/(\d{2})/(\d{4})$""").matchEntire(d) ?: return null
        return runCatching { java.time.LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()).toEpochDay() }.getOrNull()
    }

    // A curve from the securities of one day: term in days and buy rate; computed linearly onto full years, only within the
    // available maturities; null with fewer than two points.
    fun brasilienKurve(tag: Long, titel: Map<Int, Double>): Marktkurven.Kurve? {
        val p = titel.entries.sortedBy { it.key }
        if (p.size < 2) return null
        val punkte = BRASILIEN_JAHRE.mapNotNull { j ->
            val t = Marktkurven.jahre(j)
            if (t < p.first().key || t > p.last().key) return@mapNotNull null
            val hi = p.indexOfFirst { it.key >= t }
            val b = p[hi]
            if (b.key == t || hi == 0) return@mapNotNull Marktkurven.Punkt(t, b.value)
            val a = p[hi - 1]
            Marktkurven.Punkt(t, a.value + (b.value - a.value) * (t - a.key).toDouble() / (b.key - a.key))
        }
        return if (punkte.size >= 2) Marktkurven.Kurve(tag, punkte) else null
    }

    // Curves per day from the rows of the CSV (header "Tipo Titulo;Data Vencimento;Data Base;Taxa Compra Manha;...", decimal comma). The file
    // is sorted by date descending; it is read until a day before ab (day since 1970) comes. Oldest curve first.
    fun brasilienKurven(zeilen: Sequence<String>, ab: Long): List<Marktkurven.Kurve> {
        val aus = ArrayList<Marktkurven.Kurve>()
        var aktuell = -1L
        var titel = HashMap<Int, Double>()
        fun schliessen() { if (aktuell >= 0) brasilienKurve(aktuell, titel)?.let { aus += it }; titel = HashMap() }
        for (z in zeilen) {
            val f = z.split(';')
            if (f.size < 5 || f[0] !in NOMINAL) continue
            val basis = tag(f[2].trim()) ?: continue
            if (basis < ab) break
            val faellig = tag(f[1].trim()) ?: continue
            val satz = f[3].trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            if (basis != aktuell) { schliessen(); aktuell = basis }
            val rest = (faellig - basis).toInt()
            // Securities without interest payments (Prefixado) take precedence, they come before the securities with interest payments only by chance
            if (rest > 0 && (f[0] == "Tesouro Prefixado" || rest !in titel)) titel[rest] = satz
        }
        schliessen()
        return aus.sortedBy { it.tag }
    }
}
