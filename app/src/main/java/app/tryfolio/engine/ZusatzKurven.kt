package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

// Zinskurven von Schweden und Brasilien (0.88), angezeigt in den Marktkurven neben den anderen Laendern.
// Schweden: Riksbank, Rendite schwedischer Staatsanleihen (2, 5, 7 und 10 Jahre), offene Schnittstelle ohne Schluessel.
// Die Bedingungen der Riksbank erlauben die freie Nutzung und verlangen die Nennung "Source: Sveriges Riksbank".
// Brasilien: Tesouro Nacional (Tesouro Transparente), Kaufsaetze der Prefixado-Titel des Tesouro Direto, Lizenz ODbL
// (Quellenangabe, Weitergabe abgeleiteter Datenbanken unter gleicher Lizenz). Die App zeigt die Kurve nur an.
object ZusatzKurven {

    private const val TAG = 86_400_000L

    // ---- Schweden

    const val RIKSBANK_SEITE = "https://www.riksbank.se/en-gb/statistics/interest-rates-and-exchange-rates/"
    private const val RIKSBANK_API = "https://api.riksbank.se/swea/v1/Observations"

    // Reihen der Riksbank mit ihrer Laufzeit in Jahren
    val RIKSBANK_REIHEN = mapOf("SEGVB2YC" to 2, "SEGVB5YC" to 5, "SEGVB7YC" to 7, "SEGVB10YC" to 10)

    fun riksbankAdresse(reihe: String, von: java.time.LocalDate, bis: java.time.LocalDate) = "$RIKSBANK_API/$reihe/$von/$bis"

    // Antwort einer Reihe: [{"date":"2026-11-30","value":2.974}, ...]; Tag (seit 1970) und Rendite in Prozent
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

    // Kurven je Tag aus den Reihen (Reihe zu Tag und Rendite), aelteste zuerst; nur Tage mit mindestens zwei Laufzeiten
    fun riksbankKurven(reihen: Map<String, Map<Long, Double>>): List<Marktkurven.Kurve> {
        val tage = reihen.values.flatMap { it.keys }.toSortedSet()
        return tage.mapNotNull { t ->
            val p = RIKSBANK_REIHEN.mapNotNull { (id, j) -> reihen[id]?.get(t)?.let { Marktkurven.Punkt(Marktkurven.jahre(j), it) } }.sortedBy { it.tage }
            if (p.size >= 2) Marktkurven.Kurve(t, p) else null
        }
    }

    // ---- Brasilien

    const val TESOURO_SEITE = "https://www.tesourotransparente.gov.br/ckan/dataset/taxas-dos-titulos-ofertados-pelo-tesouro-direto"
    const val TESOURO_ADRESSE =
        "https://www.tesourotransparente.gov.br/ckan/dataset/df56aa42-484a-4a59-8184-7676580c81e3/resource/796d2059-14e9-44e3-80c9-2d9e30b405c1/download/precotaxatesourodireto.csv"

    // Volle Jahre, auf die die Kurve gerechnet wird, sofern sie zwischen der kuerzesten und laengsten Faelligkeit liegen
    val BRASILIEN_JAHRE = listOf(1, 2, 3, 5, 7, 10)

    private val NOMINAL = setOf("Tesouro Prefixado", "Tesouro Prefixado com Juros Semestrais")

    private fun tag(d: String): Long? {
        val m = Regex("""^(\d{2})/(\d{2})/(\d{4})$""").matchEntire(d) ?: return null
        return runCatching { java.time.LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()).toEpochDay() }.getOrNull()
    }

    // Eine Kurve aus den Titeln eines Tages: Laufzeit in Tagen und Kaufsatz; auf volle Jahre linear gerechnet, nur innerhalb der
    // vorhandenen Faelligkeiten; null bei weniger als zwei Punkten.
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

    // Kurven je Tag aus den Zeilen der CSV (Kopf "Tipo Titulo;Data Vencimento;Data Base;Taxa Compra Manha;...", Dezimalkomma). Die Datei
    // steht nach Datum absteigend; gelesen wird, bis ein Tag vor ab (Tag seit 1970) kommt. Aelteste Kurve zuerst.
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
            // Titel ohne Zinszahlung (Prefixado) gehen vor, sie stehen vor den Titeln mit Zinszahlung nur zufaellig
            if (rest > 0 && (f[0] == "Tesouro Prefixado" || rest !in titel)) titel[rest] = satz
        }
        schliessen()
        return aus.sortedBy { it.tag }
    }
}
