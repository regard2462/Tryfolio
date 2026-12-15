package app.tryfolio.engine

// Runde 17, Umsetzer X: Pruefungen und Regeln fuer die Exporte (Kurzuebersicht, Bericht) und die Modelleingaben. Reine Rechnung,
// ohne Netz testbar.
object Runde17x {

    // ------------------------------------------------------------ Plausibilitaet der Eingaben der Modelle

    // Ein Branchen-KGV ausserhalb dieser Grenzen (Durchschnitt einer Branche mit Verlustfirmen und Sondereffekten) taugt nicht als Vergleichswert
    const val BRANCHE_KGV_MIN = 3.0
    const val BRANCHE_KGV_MAX = 60.0

    fun brancheKgvOk(v: Double?): Double? = v?.takeIf { it.isFinite() && it in BRANCHE_KGV_MIN..BRANCHE_KGV_MAX }

    // Buchwert je Aktie mal Aktienzahl muss zum Eigenkapital passen (Faktor 2 wie bei Runde16); ohne Angaben gilt er als brauchbar
    fun buchwertOk(buchwertJeAktie: Double, aktien: Double?, eigenkapital: Double?): Boolean {
        if (!(buchwertJeAktie > 0.0) || aktien == null || !(aktien > 0.0) || eigenkapital == null || !(eigenkapital > 0.0)) return true
        val q = buchwertJeAktie * aktien / eigenkapital
        return q in (1.0 / Runde16.FAKTOR)..Runde16.FAKTOR
    }

    // Eigenkapital der juengsten Bilanz als Bilanzsumme minus Verbindlichkeiten; null, wenn eine Angabe fehlt
    fun eigenkapital(jahre: List<Qualitaet.Jahr>): Double? {
        val j = jahre.maxByOrNull { it.ende } ?: return null
        val summe = j.bilanzsumme ?: return null
        val schulden = j.verbindlichkeiten ?: return null
        return (summe - schulden).takeIf { it > 0.0 }
    }

    // ------------------------------------------------------------ Urteil

    // Streuung der Modellwerte: hoechster durch niedrigsten; ab diesem Faktor sind die Modelle uneinig
    const val STREUUNG_WARNUNG = 3.0

    fun streuung(werte: List<Double>): Double? {
        val w = werte.filter { it > 0.0 && it.isFinite() }
        if (w.size < 2) return null
        return w.max() / w.min()
    }

    // [0.90] Mass fuer "Uneinheitlich": ab QUARTIL_AB Werten das Verhaeltnis von oberem zu unterem Viertel (Q3/Q1, linear interpoliert),
    // damit ein einzelner Ausreisser das Urteil nicht kippt; bei zwei oder drei Werten bleibt hoechster durch niedrigsten.
    const val QUARTIL_AB = 4
    const val QUARTIL_UNEINHEITLICH = 3.0
    const val MAXMIN_UNEINHEITLICH = 5.0

    fun streuMass(werte: List<Double>): Double? {
        val w = werte.filter { it > 0.0 && it.isFinite() }.sorted()
        if (w.size < 2) return null
        if (w.size < QUARTIL_AB) return w.last() / w.first()
        fun q(p: Double): Double {
            val pos = (w.size - 1) * p
            val u = pos.toInt()
            val o = minOf(u + 1, w.size - 1)
            return w[u] + (w[o] - w[u]) * (pos - u)
        }
        return q(0.75) / q(0.25)
    }

    // Grenze fuer streuMass bei so vielen Werten: Q3/Q1 ueber 3, sonst Max/Min ueber 5
    fun schwelleUneinheitlich(anzahl: Int): Double = if (anzahl >= QUARTIL_AB) QUARTIL_UNEINHEITLICH else MAXMIN_UNEINHEITLICH

    // Lage des Kurses gegen alle Modellwerte: -1 unter allen, +1 ueber allen, 0 dazwischen (null ohne Kurs oder Werte)
    fun lage(kurs: Double?, werte: List<Double>): Int? {
        val k = kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val w = werte.filter { it > 0.0 && it.isFinite() }
        if (w.isEmpty()) return null
        return if (k > w.max()) 1 else if (k < w.min()) -1 else 0
    }

    fun tragfaehig(anzahlModelle: Int): Boolean = anzahlModelle >= Widerspruch.MIN_MODELLE_URTEIL

    // ------------------------------------------------------------ Waage

    // Waage aus den Gewichten: (dafuer minus dagegen) durch die Summe, in Prozent, gerundet wie BullBear.waage
    fun waageWert(dafuer: Double, dagegen: Double): Int? =
        if (dafuer + dagegen <= 0.0) null else Math.round((dafuer - dagegen) / (dafuer + dagegen) * 100).toInt()

    // ------------------------------------------------------------ Nachrichten

    private val INSIDER_NEWS = listOf(
        "insider kauft", "insider kaufen", "insider-kauf", "insiderkauf", "insider verkauft", "insider verkaufen", "insiderverkauf", "insider-verkauf",
        "insider buy", "insider purchase", "insider sell", "insider sold", "insider bought", "insider trading", "director buys", "director bought",
        "director sells", "director sold", "ceo buys", "ceo bought", "ceo sells", "ceo sold", "cfo buys", "cfo sells", "bought shares", "buys shares",
        "sells shares", "directors' dealings", "eigengeschäft", "eigengeschaeft",
    )

    // Titel einer Meldung, die ein Insidergeschaeft nennt
    fun nenntInsiderGeschaeft(titel: String): Boolean {
        val t = titel.lowercase()
        return INSIDER_NEWS.any { t.contains(it) }
    }

    // ------------------------------------------------------------ Namen von Positionen eines ETFs

    private val KLASSE = Regex("(?i)\\s+(class|series|klasse)\\s+[a-z0-9]{1,2}\\.?$")
    private val RECHTSFORM = Regex("(?i)\\s+(inc\\.?|corp\\.?|corporation|co\\.?|company|ltd\\.?|limited|plc|ag|se|sa|nv|n\\.v\\.|oyj|ab|asa|holdings?)$")

    // "Alphabet Inc Class A" ergibt "Alphabet", "Eli Lilly and Co" ergibt "Eli Lilly"
    fun firmenKurzname(name: String): String {
        var s = name.trim()
        s = KLASSE.replace(s, "")
        s = RECHTSFORM.replace(s, "")
        s = s.removeSuffix(" and").removeSuffix(" &").trim()
        s = RECHTSFORM.replace(s, "").trim()
        return s.ifBlank { name.trim() }
    }

    // Positionen mit gleichem Kurznamen (Aktienklassen derselben Firma) zusammenfassen, Reihenfolge nach Anteil
    fun positionenZusammen(liste: List<Pair<String, Double>>): List<Pair<String, Double>> {
        val summen = LinkedHashMap<String, Double>()
        for ((n, a) in liste) summen.merge(firmenKurzname(n), a) { x, y -> x + y }
        return summen.entries.map { it.key to it.value }.sortedByDescending { it.second }
    }

    // ------------------------------------------------------------ Halter mit gleichem Anteil (Zurechnung)

    // Halter mit demselben Anteil (Abweichung unter 0,05 Prozentpunkten) sind Zurechnungen einer Gruppe, nicht mehrere Grossaktionaere
    class HalterGruppe(val erster: String, val anzahl: Int, val anteil: Double, val datum: String, val stellen: List<Int>)

    fun halterGruppen(namen: List<Triple<String, Double, String>>): List<HalterGruppe> {
        val aus = ArrayList<HalterGruppe>()
        val benutzt = BooleanArray(namen.size)
        for (i in namen.indices) {
            if (benutzt[i]) continue
            val gleich = namen.indices.filter { !benutzt[it] && kotlin.math.abs(namen[it].second - namen[i].second) < 0.05 }
            gleich.forEach { benutzt[it] = true }
            aus += HalterGruppe(namen[i].first, gleich.size, namen[i].second, namen[i].third, gleich)
        }
        return aus
    }
}
