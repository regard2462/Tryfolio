package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Largest institutional holders of a stock (since 5.93) from the quoteSummary (modules institutionOwnership,
// fundOwnership and majorHoldersBreakdown). Institutions report quarterly (Form 13F in the USA) up to 45 days
// after the end of the quarter, funds according to their country's rules; the figures are therefore older than the price. Pure reading
// of the answer, so that the structure is easy to test.
object Halter {

    // A holder: share of capital in percent, share count, value of the position, report date in ms and
    // change of the share count compared with the previous quarter in percent (null if not stated).
    data class Eintrag(
        val name: String, val anteil: Double, val stueck: Double, val wert: Double,
        val stichtag: Long, val aenderung: Double?,
    )

    // Total share of insiders and institutions in percent and number of reporting institutions.
    data class Uebersicht(val insider: Double, val institutionen: Double, val anzahl: Int)

    // Institutions and funds (5.96) in separate lists, limited to ten names each; often short for non-US stocks.
    // ausMeldungen: the holders come from the filings under 13D and 13G (Yahoo named none)
    data class Daten(val uebersicht: Uebersicht?, val halter: List<Eintrag>, val fonds: List<Eintrag> = emptyList(), val ausMeldungen: Boolean = false) {
        val stand: Long get() = (halter + fonds).maxOfOrNull { it.stichtag } ?: 0L
    }

    // [0.81] Holders from the filings under 13D and 13G (structure result of the SEC fetches) if Yahoo delivers no holders. Only
    // filers with a document from the SEC count (not Wikidata), share of capital, otherwise of the share class; the reference date is the
    // filing date. One entry per name, largest share first, at most ten. null without a hit.
    fun holdersFromFilings(roh: app.tryfolio.engine.Struktur.Ergebnis): Daten? {
        // Duplicate filings under another spelling (The Vanguard Group, VANGUARD GROUP INC) count once, the latest one
        val e = app.tryfolio.engine.StrukturRegeln.cleaned(roh)
        val v = app.tryfolio.engine.StrukturRegeln.distributionOf(e.gattungen)
        val liste = e.halter.mapNotNull { h ->
            if (h.art == app.tryfolio.engine.Struktur.Art.STREUBESITZ || h.art == app.tryfolio.engine.Struktur.Art.INSTITUTIONEN || h.art == app.tryfolio.engine.Struktur.Art.GRUPPE) return@mapNotNull null
            val b = e.belege.getOrNull(h.beleg) ?: return@mapNotNull null
            if (!b.name.contains("13G") && !b.name.contains("13D")) return@mapNotNull null
            val anteil = app.tryfolio.engine.StrukturRegeln.holderShares(h, v).first ?: h.klasse ?: return@mapNotNull null
            if (anteil <= 0.0) return@mapNotNull null
            Eintrag(h.name, anteil, 0.0, 0.0, (MassiveKurse.dayFromIso(b.stand.take(10)) ?: 0L) * 86_400_000L, null)
        }
        val ohneDoppelte = liste.groupBy { it.name.lowercase() }.map { (_, l) -> l.maxByOrNull { it.stichtag }!! }
            .sortedByDescending { it.anteil }.take(10)
        return ohneDoppelte.takeIf { it.isNotEmpty() }?.let { Daten(null, it, emptyList(), true) }
    }

    // Reads the quoteSummary answer; null without a result, without usable information or for broken JSON.
    fun parse(body: String): Daten? {
        val r = runCatching { rootOf(body) }.getOrNull() ?: return null
        val halter = listEntries(r, "institutionOwnership")
        val fonds = listEntries(r, "fundOwnership")
        val mhb = r["majorHoldersBreakdown"] as? JsonObject
        val insider = raw(mhb, "insidersPercentHeld")?.times(100)
        val institutionen = raw(mhb, "institutionsPercentHeld")?.times(100)
        val uebersicht = if ((insider ?: 0.0) == 0.0 && (institutionen ?: 0.0) == 0.0) null
        else Uebersicht(insider ?: 0.0, institutionen ?: 0.0, raw(mhb, "institutionsCount")?.toInt() ?: 0)
        if (uebersicht == null && halter.isEmpty() && fonds.isEmpty()) return null
        return Daten(uebersicht, halter, fonds)
    }

    // First result of the quoteSummary as an object; null for broken JSON or without a result.
    private fun rootOf(body: String): JsonObject? {
        val ganz = Json.parseToJsonElement(body) as? JsonObject ?: return null
        val summary = ganz["quoteSummary"] as? JsonObject ?: return null
        val result = summary["result"] as? JsonArray ?: return null
        return result.firstOrNull() as? JsonObject
    }

    // The holders of a module with name and holdings, largest position first (on a tie the more valuable one),
    // limited to ten. An entry without a name or without any information is dropped; names reported several times count with
    // the newest filing, on a tie with more shares.
    private fun listEntries(r: JsonObject, modul: String): List<Eintrag> {
        val besitz = r[modul] as? JsonObject
        val feld = besitz?.get("ownershipList") as? JsonArray
        val alle = feld.orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val name = (o["organization"] as? JsonPrimitive)?.content?.takeIf { it != "null" }?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            val anteil = raw(o, "pctHeld")?.times(100) ?: 0.0
            val stueck = raw(o, "position") ?: 0.0
            val wert = raw(o, "value") ?: 0.0
            if (anteil <= 0 && stueck <= 0 && wert <= 0) return@mapNotNull null
            Eintrag(
                name, anteil, stueck, wert,
                (raw(o, "reportDate") ?: 0.0).toLong() * 1000, raw(o, "pctChange")?.times(100),
            )
        }
        return alle
            .groupBy { it.name.lowercase() }
            .map { (_, meldungen) -> meldungen.maxWith(compareBy({ it.stichtag }, { it.stueck })) }
            .sortedWith(compareByDescending<Eintrag> { it.stueck }.thenByDescending { it.wert })
            .take(10)
    }

    // A number of the quoteSummary: as {"raw": wert} or directly as a primitive. The text "null" does not count.
    private fun raw(o: JsonObject?, key: String): Double? = when (val v = o?.get(key)) {
        is JsonObject -> (v["raw"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        is JsonPrimitive -> v.content.takeIf { it != "null" }?.toDoubleOrNull()
        else -> null
    }
}
