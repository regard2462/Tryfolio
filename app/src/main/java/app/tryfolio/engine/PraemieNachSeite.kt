package app.tryfolio.engine

// Gehandelte Praemie des Tages nach geschaetzter Seite (0.81). Je Kontrakt: Umsatz mal letzter Kurs mal Bezugsverhaeltnis.
// Die Seite kommt aus Optionsanalyse.seite (letzter Kurs am Brief heisst gekauft, am Geld verkauft, dazwischen oder ohne
// Geld und Brief unklar). Gekaufte Calls und gekaufte Puts tragen eine Richtung. Verkaufte Seiten bleiben eigene Posten:
// ein verkaufter Call ist oft gedeckt, Teil einer Kombination oder schliesst eine Position, ein verkaufter Put kann ebenso
// ein Schliessen sein. Es gibt deshalb bewusst keinen Nettowert ueber alle vier.
object PraemieNachSeite {

    // Aktien je Kontrakt bei Aktienoptionen
    const val BEZUG = 100.0

    // Mindestmenge fuer eine Aussage: Kontrakte wie beim Put/Call-Anteil (Optionsanalyse.MIN_UMSATZ) und gehandelte
    // Praemie ab 10.000 Dollar. Ohne die zweite Schwelle reichen hundert Kontrakte zu einem Cent, die kaum Geld bewegen.
    const val MIN_PRAEMIE = 10_000.0

    // stand: Zeitpunkt des juengsten Handels in ms, 0 wenn die Quelle ihn nicht nennt. kontrakte: Zahl der Kontrakte der
    // Kette mit Umsatz und Kurs, umsatz: deren Umsatz (Kontrakte am Tag).
    data class Ergebnis(
        val callsGekauft: Double,
        val putsGekauft: Double,
        val callsVerkauft: Double,
        val putsVerkauft: Double,
        val unklar: Double,
        val kontrakte: Int,
        val umsatz: Long,
        val stand: Long,
    ) {
        val gesamt: Double get() = callsGekauft + putsGekauft + callsVerkauft + putsVerkauft + unklar
        val einordenbar: Double get() = callsGekauft + putsGekauft + callsVerkauft + putsVerkauft
        val gekauft: Double get() = callsGekauft + putsGekauft

        // Anteil der Praemie, deren Seite sich schaetzen liess; null ohne Praemie
        val anteilEinordenbar: Double? get() = if (gesamt > 0) einordenbar / gesamt else null

        // Anteil der gekauften Calls an den gekauften Calls und Puts (0 bis 1); null, wenn nichts gekauft wurde
        val anteilCalls: Double? get() = if (gekauft > 0) callsGekauft / gekauft else null

        val genug: Boolean get() = genugHandel(umsatz, gesamt)
    }

    fun genugHandel(umsatz: Long, praemie: Double): Boolean = Optionsanalyse.genugHandel(umsatz) && praemie >= MIN_PRAEMIE

    // Praemie eines Kontrakts in Dollar: Umsatz des Tages mal letzter Kurs mal Bezugsverhaeltnis. Ohne letzten Kurs 0.
    fun praemie(k: Optionsanalyse.Kontrakt): Double = if (k.letzter > 0) k.umsatz * k.letzter * BEZUG else 0.0

    // Nur noch nicht verfallene Kontrakte vom Tag des juengsten Handels, dieselbe Auswahl wie beim Put/Call-Anteil.
    fun berechnen(kontrakte: List<Optionsanalyse.Kontrakt>, jetztS: Long = System.currentTimeMillis() / 1000): Ergebnis {
        val gueltig = kontrakte.filter { it.verfall > jetztS - TAG_S }
        val (heute, stand) = Optionsanalyse.amJuengstenTag(gueltig, { it.umsatz }, { it.handel * 1000L })
        val mitKurs = heute.filter { it.letzter > 0 }
        var cK = 0.0; var pK = 0.0; var cV = 0.0; var pV = 0.0; var unklar = 0.0
        for (k in mitKurs) {
            val p = praemie(k)
            when (Optionsanalyse.seite(k)) {
                Optionsanalyse.Seite.KAUF -> if (k.call) cK += p else pK += p
                Optionsanalyse.Seite.VERKAUF -> if (k.call) cV += p else pV += p
                Optionsanalyse.Seite.UNKLAR -> unklar += p
            }
        }
        return Ergebnis(cK, pK, cV, pV, unklar, mitKurs.size, mitKurs.sumOf { it.umsatz }, stand)
    }

    private const val TAG_S = 86_400L
}
