package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// All transaction reports of the House of Representatives since 2024 as a bundled state (copytrading/haus.json).
// desktop/src/test/.../HausSammlung reads the Clerk's annual indexes and PDFs for this with the same reader as
// the app. Paper reports are included only with their details on the person, their transactions are in papier.json.
// Basis for the strategy „Kongress kauft“ and the ranking; the app reads newer reports itself.
object HausDaten {

    @Serializable
    data class M(
        val id: String,
        val n: String,
        val v: String,
        val w: String,
        // Filing date YYYY-MM-DD.
        val d: String,
        val j: Int,
        val p: Boolean = false,
        val g: List<Papiermeldungen.G> = emptyList(),
    )

    @Serializable
    data class Datei(val format: Int, val stand: String = "", val meldungen: List<M> = emptyList())

    data class Stand(val stand: String, val meldungen: List<Kongress.Meldung>, val geschaefte: Map<String, List<Kongress.Geschaeft>>)

    private val json = Json { ignoreUnknownKeys = true }

    fun writeOut(d: Datei): String = Json.encodeToString(Datei.serializer(), d)

    fun g(x: Kongress.Geschaeft): Papiermeldungen.G = Papiermeldungen.G(
        x.inhaber, x.wert, x.kuerzel, x.typ, x.art.name, iso(x.datum), x.gemeldet.takeIf { it > 0 }?.let { iso(it) }, x.von, x.bis,
    )

    fun iso(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()

    // null for an unknown format. Transactions without a valid day or type are dropped.
    fun readFrom(text: String): Stand? {
        val d = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull() ?: return null
        if (d.format != 1) return null
        val meldungen = d.meldungen.mapNotNull { m ->
            val tag = Politik.dayOf(m.d).takeIf { it > 0 } ?: return@mapNotNull null
            Kongress.Meldung(m.id, m.n, m.v, "", m.w, tag, m.j)
        }
        val geschaefte = d.meldungen.filter { !it.p }.associate { m ->
            m.id to m.g.mapNotNull { g ->
                val art = runCatching { Kongress.Art.valueOf(g.a) }.getOrNull() ?: return@mapNotNull null
                val tag = Politik.dayOf(g.d).takeIf { it > 0 } ?: return@mapNotNull null
                Kongress.Geschaeft(g.i, g.w, g.k?.takeIf { it.isNotBlank() } ?: Politik.tickerFromFileName(g.w, g.t), g.t, art, tag, g.g?.let { Politik.dayOf(it) } ?: 0L, g.v, g.b)
            }
        }
        return Stand(d.stand, meldungen.sortedByDescending { it.datum }, geschaefte)
    }
}
