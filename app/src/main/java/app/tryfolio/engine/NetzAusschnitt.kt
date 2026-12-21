package app.tryfolio.engine

// Visible section of the network: start (company with neighbors, radius 1), then expandable at will, undoable step by
// step. The section holds only node IDs; the edges follow from the network and the filter.
class NetzAusschnitt private constructor(val start: String, val sichtbar: Set<String>, val schritte: List<Schritt>) {

    // knoten: expanded node, neu: nodes added in the process
    class Schritt(val knoten: String, val neu: List<String>)

    companion object {
        // At most this many neighbors are added per expansion; more follow on the next tap
        const val MAX_NEU = 12

        val ALLE: Set<Netz.Gruppe> = Netz.Gruppe.entries.toSet()

        fun start(g: Netz.Graph, id: String, filter: Set<Netz.Gruppe> = ALLE, heute: String, maxNeu: Int = MAX_NEU): NetzAusschnitt {
            val nachbarn = neighborsOf(g, id, filter, heute).take(maxNeu)
            return NetzAusschnitt(id, linkedSetOf(id).also { it.addAll(nachbarn) }, emptyList())
        }

        // Section from several nodes (such as the entry "KI-Kreislaeufe"); start stays the node in the center
        fun eventFromList(start: String, ids: Collection<String>): NetzAusschnitt = NetzAusschnitt(start, LinkedHashSet(listOf(start) + ids), emptyList())

        // Neighbors of a node via active edges in the filter, most important first (amount in USD, quality, name)
        fun neighborsOf(g: Netz.Graph, id: String, filter: Set<Netz.Gruppe>, heute: String): List<String> {
            val gewicht = HashMap<String, Double>()
            for (k in g.edgesOf(id)) {
                if (k.art.gruppe !in filter || !k.activeOnes(heute)) continue
                val a = k.oppositeEnd(id)
                gewicht[a] = maxOf(gewicht[a] ?: 0.0, g.weightOf(k))
            }
            return gewicht.keys.sortedWith(compareBy({ -(gewicht[it] ?: 0.0) }, { g.knoten[it]?.name ?: it }))
        }
    }

    // Neighbors of a node not yet visible
    fun rest(g: Netz.Graph, id: String, filter: Set<Netz.Gruppe>, heute: String): List<String> =
        neighborsOf(g, id, filter, heute).filter { it !in sichtbar }

    // Expands by the most important not yet visible neighbors; without new neighbors the section stays the same (this).
    fun expandGraph(g: Netz.Graph, id: String, filter: Set<Netz.Gruppe>, heute: String, maxNeu: Int = MAX_NEU): NetzAusschnitt {
        if (id !in sichtbar) return this
        val neu = rest(g, id, filter, heute).take(maxNeu)
        if (neu.isEmpty()) return this
        return NetzAusschnitt(start, LinkedHashSet(sichtbar).also { it.addAll(neu) }, schritte + Schritt(id, neu))
    }

    // Undoes the last expansion; null if there is nothing to undo (start)
    fun navigateBack(): NetzAusschnitt? {
        val letzter = schritte.lastOrNull() ?: return null
        return NetzAusschnitt(start, LinkedHashSet(sichtbar).also { it.removeAll(letzter.neu.toSet()) }, schritte.dropLast(1))
    }

    fun containsAny(id: String): Boolean = id in sichtbar

    // Without nodes the network no longer knows (such as aggregate nodes of the base network after real edges have arrived);
    // steps without remaining new nodes are dropped. Same section (this) if nothing is missing.
    fun withoutMissingNodes(g: Netz.Graph): NetzAusschnitt {
        if (sichtbar.all { it in g.knoten }) return this
        val ids = LinkedHashSet(sichtbar.filter { it in g.knoten })
        val st = schritte.map { Schritt(it.knoten, it.neu.filter { n -> n in g.knoten }) }.filter { it.neu.isNotEmpty() }
        return NetzAusschnitt(start, ids, st)
    }
}
