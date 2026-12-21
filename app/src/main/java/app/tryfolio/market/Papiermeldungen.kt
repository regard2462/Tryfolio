package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Paper filings of the House of Representatives: scanned filings without a text layer. tools/kongress-papier reads them
// by OCR at build time, the result is under copytrading/papier.json. Per filing (DocID) the transactions
// as for electronic filings and the number of rows that could not be read reliably.
object Papiermeldungen {

    @Serializable
    data class G(val i: String = "", val w: String, val k: String? = null, val t: String = "OT", val a: String, val d: String, val g: String? = null, val v: Long, val b: Long? = null)

    @Serializable
    data class Meldung(val seiten: Int = 0, val unlesbar: Int = 0, val grund: String? = null, val geschaefte: List<G> = emptyList())

    @Serializable
    data class Datei(val format: Int, val stand: String = "", val meldungen: Map<String, Meldung> = emptyMap())

    data class Stand(val stand: String, val meldungen: Map<String, Pair<List<Kongress.Geschaeft>, Int>>) {
        fun tradesOf(docId: String): List<Kongress.Geschaeft>? = meldungen[docId]?.first
        fun unreadableCount(docId: String): Int = meldungen[docId]?.second ?: 0
        fun containsAny(docId: String): Boolean = docId in meldungen
    }

    private val json = Json { ignoreUnknownKeys = true }

    // null for an unknown format. Transactions without a valid day or type are dropped.
    fun readFrom(text: String): Stand? {
        val d = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull() ?: return null
        if (d.format != 1) return null
        return Stand(d.stand, d.meldungen.mapValues { (_, m) ->
            m.geschaefte.mapNotNull { g ->
                val art = runCatching { Kongress.Art.valueOf(g.a) }.getOrNull() ?: return@mapNotNull null
                val tag = Politik.dayOf(g.d).takeIf { it > 0 } ?: return@mapNotNull null
                Kongress.Geschaeft(g.i, g.w, g.k?.takeIf { it.isNotBlank() } ?: Politik.tickerFromFileName(g.w, g.t), g.t, art, tag, g.g?.let { Politik.dayOf(it) } ?: 0L, g.v, g.b)
            } to m.unlesbar
        })
    }
}
