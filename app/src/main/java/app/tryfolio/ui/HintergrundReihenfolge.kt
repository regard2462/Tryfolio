package app.tryfolio.ui

// Order of the cards in the background section (0.81 / 0.84 B20):
// fixed, deterministic order of all background sections. Late sections must never
// slip ahead of earlier ones or mix up the order, regardless of the loading order.
internal enum class KartenZustand { OFFEN, GELADEN, LEER }

internal enum class SlotZustand { LAEDT, BEREIT, LEER }

internal data class HintergrundSlot(val id: String, val zustand: SlotZustand)

internal object HintergrundReihenfolge {
    // Canonical, fixed order of all section IDs in the Background area.
    val HINTERGRUND_REIHENFOLGE: List<String> = listOf(
        "trends",
        "kyf", "kyk", "kybtc",
        "handelnde", "ukreg",
        "bafin-eigen", "bafin-einstieg", "bafin-verkauft",
        "eu", "eu-einstieg", "eu-verkauft",
        "sec-eigen", "sec-einstieg", "sec-verkauft", "sec-best",
        "insider-impreis",
        "f144", "fnpx", "vg",
        "halter", "bafin-gross", "f13", "etfrw", "sr",
        "struktur", "konzern",
        "fda-kopf", "fda-zul", "fda-rueck", "fda-fuss",
        "beh", "lobby",
        "achtk-warn", "achtk-deal",
        "bs-link",
        "stu-kopf", "stu-bald", "stu-fertig",
        "fz-kopf", "fz-rueck", "fz-unter",
        "pr-liste",
    )

    private val rangMap: Map<String, Int> = HINTERGRUND_REIHENFOLGE.withIndex().associate { (i, id) -> id to i }

    fun rang(id: String): Int = rangMap[id] ?: HINTERGRUND_REIHENFOLGE.size

    // Orders arbitrary section IDs strictly by HINTERGRUND_REIHENFOLGE (independent of the input order).
    fun ordneIds(ids: Iterable<String>): List<String> =
        ids.distinct().sortedWith(compareBy<String>({ rang(it) }, { it }))

    // Orders already loaded models strictly by HINTERGRUND_REIHENFOLGE (independent of the loading order).
    fun <T> ordneModelle(modelle: Map<String, T>): List<Pair<String, T>> =
        ordneIds(modelle.keys).mapNotNull { id -> modelle[id]?.let { id to it } }

    // Fixed slot list in canonical order: sections still loading keep their fixed place (LAEDT),
    // finished ones with data are BEREIT, finished ones without data are LEER.
    fun slots(aktiveIds: Iterable<String>, geladen: Set<String>, fertig: Set<String>): List<HintergrundSlot> =
        ordneIds(aktiveIds).map { id ->
            val zustand = when {
                id in geladen -> SlotZustand.BEREIT
                id in fertig -> SlotZustand.LEER
                else -> SlotZustand.LAEDT
            }
            HintergrundSlot(id, zustand)
        }

    // Visible slots (without those finished empty) in strictly fixed order.
    fun sichtbareSlots(aktiveIds: Iterable<String>, geladen: Set<String>, fertig: Set<String>): List<HintergrundSlot> =
        slots(aktiveIds, geladen, fertig).filter { it.zustand != SlotZustand.LEER }

    // Per card: may it be shown already? True if no card before it is still open.
    fun freigegeben(z: List<KartenZustand>): List<Boolean> {
        var offenDavor = false
        return z.map { s ->
            val frei = !offenDavor
            if (s == KartenZustand.OFFEN) offenDavor = true
            frei
        }
    }

    // The indices of the visible cards in fixed order (prefix release, empty cards show nothing).
    fun sichtbar(z: List<KartenZustand>): List<Int> {
        val frei = freigegeben(z)
        return z.indices.filter { frei[it] && z[it] == KartenZustand.GELADEN }
    }
}
