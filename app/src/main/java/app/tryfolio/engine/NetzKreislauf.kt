package app.tryfolio.engine

// Cycles in the network: paths of length 2 to 4 that lead back to the starting company via the payment direction of the edges, with
// at least one capital edge (stake, financing, warrant, guarantee) and one business edge (supply,
// purchase, cloud, license). Example: Nvidia takes a stake in OpenAI, OpenAI buys Nvidia systems.
object NetzKreislauf {

    // knoten: starting company first, without repetition at the end; schritte: per step all parallel edges
    class Kreislauf(val knoten: List<String>, val schritte: List<List<Netz.Kante>>) {
        val kanten: List<Netz.Kante> get() = schritte.flatten()
        val laenge: Int get() = knoten.size

        private fun asFixed(k: Netz.Kante) = k.status == Netz.Status.DEFINITIV && !k.bedingt

        private fun usd(k: Netz.Kante) = k.umfang?.takeIf { u -> u.einheit == Netz.Einheit.USD }?.wert ?: 0.0

        // Amount of a step in USD, separately: largest fixed edge and largest conditional edge (letter of intent, conditional,
        // maximum amount). Parallel edges of the same path do not count twice.
        private fun firmAmount(schritt: List<Netz.Kante>): Double = schritt.filter { asFixed(it) }.maxOfOrNull { usd(it) } ?: 0.0
        private fun conditionalAmount(schritt: List<Netz.Kante>): Double = schritt.filter { !asFixed(it) }.maxOfOrNull { usd(it) } ?: 0.0

        // Capacity in GW: the fixed, otherwise the conditional figure
        private fun performanceScore(schritt: List<Netz.Kante>): Double {
            fun gw(k: Netz.Kante) = k.umfang?.takeIf { u -> u.einheit == Netz.Einheit.GW }?.wert ?: 0.0
            val f = schritt.filter { asFixed(it) }.maxOfOrNull { gw(it) } ?: 0.0
            return if (f > 0.0) f else schritt.maxOfOrNull { gw(it) } ?: 0.0
        }

        val kapitalSchritte: List<List<Netz.Kante>> get() = schritte.filter { s -> s.any { it.art.kapital } }
        val handelSchritte: List<List<Netz.Kante>> get() = schritte.filter { s -> s.any { it.art.handel } }

        // Sum of the fixed capital flows and revenues in USD; plus the merely conditional ones (letter of intent, conditional, maximum amount)
        val kapitalUsd: Double get() = kapitalSchritte.sumOf { firmAmount(it) }
        val handelUsd: Double get() = handelSchritte.sumOf { firmAmount(it) }
        val kapitalBedingtUsd: Double get() = kapitalSchritte.sumOf { conditionalAmount(it) }
        val handelBedingtUsd: Double get() = handelSchritte.sumOf { conditionalAmount(it) }
        val handelGw: Double get() = handelSchritte.sumOf { performanceScore(it) }

        // Announced: at least one step has no fixed edge, the cycle rests only on letters of intent or conditions
        val angekuendigt: Boolean get() = schritte.any { s -> s.none { asFixed(it) } }
    }

    // Payment direction: payer -> recipient -> edges (only active business and capital edges, only between allowed nodes)
    private fun directionOf(g: Netz.Graph, heute: String, erlaubt: Set<String>?): Map<String, Map<String, List<Netz.Kante>>> {
        val m = HashMap<String, HashMap<String, MutableList<Netz.Kante>>>()
        for (k in g.kanten) {
            if (!(k.art.handel || k.art.kapital) || !k.activeOnes(heute)) continue
            if (erlaubt != null && (k.von !in erlaubt || k.nach !in erlaubt)) continue
            m.getOrPut(k.payer()) { HashMap() }.getOrPut(k.recipient()) { ArrayList() }.add(k)
        }
        return m
    }

    private fun validated(schritte: List<List<Netz.Kante>>): Boolean =
        schritte.any { s -> s.any { it.art.kapital } } && schritte.any { s -> s.any { it.art.handel } }

    // Cycles through start (length 2 to maxLaenge), at most "hoechstens" of them; sichtbar: only edges between these nodes.
    fun suche(
        g: Netz.Graph, start: String, heute: String, maxLaenge: Int = 4, hoechstens: Int = 400, sichtbar: Set<String>? = null,
    ): List<Kreislauf> {
        val r = directionOf(g, heute, sichtbar)
        val aus = ArrayList<Kreislauf>()
        val pfad = ArrayList<String>()
        pfad += start
        fun walkSchema(aktuell: String) {
            if (aus.size >= hoechstens) return
            for ((ziel, kanten) in r[aktuell].orEmpty()) {
                if (ziel == start) {
                    if (pfad.size >= 2) {
                        val knoten = ArrayList(pfad)
                        val schritte = ArrayList<List<Netz.Kante>>()
                        for (i in knoten.indices) {
                            val a = knoten[i]; val b = if (i + 1 < knoten.size) knoten[i + 1] else start
                            schritte += r[a]?.get(b).orEmpty()
                        }
                        if (validated(schritte)) aus += Kreislauf(knoten, schritte)
                    }
                } else if (ziel !in pfad && pfad.size < maxLaenge) {
                    pfad += ziel
                    walkSchema(ziel)
                    pfad.removeAt(pfad.size - 1)
                }
            }
        }
        walkSchema(start)
        return aus.sortedWith(compareBy({ it.laenge }, { -it.kapitalUsd }))
    }

    // All cycles between the visible nodes, each node sequence once (the same circle from different starting points counts once)
    fun allOf(g: Netz.Graph, sichtbar: Set<String>, heute: String, maxLaenge: Int = 4, hoechstens: Int = 400): List<Kreislauf> {
        val gesehen = HashSet<String>()
        val aus = ArrayList<Kreislauf>()
        for (id in sichtbar.sorted()) {
            for (k in suche(g, id, heute, maxLaenge, hoechstens, sichtbar)) {
                val schluessel = canonicalCycleKey(k.knoten)
                if (gesehen.add(schluessel)) aus += k
                if (aus.size >= hoechstens) return aus
            }
        }
        return aus
    }

    // Sequence, rotated to the smallest node (same circle, same key)
    private fun canonicalCycleKey(knoten: List<String>): String {
        val i = knoten.indices.minByOrNull { knoten[it] } ?: return ""
        return (knoten.drop(i) + knoten.take(i)).joinToString(">")
    }
}
