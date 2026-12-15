package app.tryfolio.ui

// Reihenfolge der Karten im Hintergrund-Abschnitt (0.81 / 0.84 B20):
// Feste, deterministische Reihenfolge aller Hintergrund-Abschnitte. Spaete Abschnitte duerfen niemals
// vor fruehere rutschen oder die Reihenfolge durcheinanderbringen, unabhaengig von der Ladereihenfolge.
internal enum class KartenZustand { OFFEN, GELADEN, LEER }

internal enum class SlotZustand { LAEDT, BEREIT, LEER }

internal data class HintergrundSlot(val id: String, val zustand: SlotZustand)

internal object HintergrundReihenfolge {
    // Kanonische, feste Reihenfolge aller Abschnitts-IDs im Bereich Hintergrund.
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

    // Ordnet beliebige Abschnitts-IDs strikt nach HINTERGRUND_REIHENFOLGE (unabhaengig von der Eingabereihenfolge).
    fun ordneIds(ids: Iterable<String>): List<String> =
        ids.distinct().sortedWith(compareBy<String>({ rang(it) }, { it }))

    // Ordnet bereits geladene Modelle strikt nach HINTERGRUND_REIHENFOLGE (unabhaengig von der Ladereihenfolge).
    fun <T> ordneModelle(modelle: Map<String, T>): List<Pair<String, T>> =
        ordneIds(modelle.keys).mapNotNull { id -> modelle[id]?.let { id to it } }

    // Feste Slot-Liste in kanonischer Reihenfolge: noch ladende Abschnitte behalten ihren festen Platz (LAEDT),
    // fertige mit Daten sind BEREIT, fertige ohne Daten sind LEER.
    fun slots(aktiveIds: Iterable<String>, geladen: Set<String>, fertig: Set<String>): List<HintergrundSlot> =
        ordneIds(aktiveIds).map { id ->
            val zustand = when {
                id in geladen -> SlotZustand.BEREIT
                id in fertig -> SlotZustand.LEER
                else -> SlotZustand.LAEDT
            }
            HintergrundSlot(id, zustand)
        }

    // Sichtbare Slots (ohne leer abgeschlossene) in streng fester Reihenfolge.
    fun sichtbareSlots(aktiveIds: Iterable<String>, geladen: Set<String>, fertig: Set<String>): List<HintergrundSlot> =
        slots(aktiveIds, geladen, fertig).filter { it.zustand != SlotZustand.LEER }

    // Je Karte: darf sie schon gezeigt werden? Wahr, wenn keine Karte davor noch offen ist.
    fun freigegeben(z: List<KartenZustand>): List<Boolean> {
        var offenDavor = false
        return z.map { s ->
            val frei = !offenDavor
            if (s == KartenZustand.OFFEN) offenDavor = true
            frei
        }
    }

    // Die Indizes der sichtbaren Karten in fester Reihenfolge (Praefix-Freigabe, leere Karten zeigen nichts).
    fun sichtbar(z: List<KartenZustand>): List<Int> {
        val frei = freigegeben(z)
        return z.indices.filter { frei[it] && z[it] == KartenZustand.GELADEN }
    }
}
