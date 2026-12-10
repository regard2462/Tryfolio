package app.tryfolio.engine

import app.tryfolio.market.AchtK
import java.time.LocalDate

// [0.88 Welle 2] Ansteckung ueber Verflechtungen: Hat ein verflochtenes Unternehmen (Lieferant, Kunde, Beteiligung, Mutter,
// Finanzierung) ein schweres Warnzeichen gemeldet, steht bei der Firma ein Hinweis mit Grund und Verknuepfung. Reine Rechnung.
//
// Welche Verbindungen zaehlen: aktive Kanten zu Firmen mit Boersenkuerzel. Wettbewerber, Mandate und Staatsgeld zaehlen nicht (ein
// Konkurrent in Not ist kein Risiko der Firma). Ein Halter, der die Firma haelt, zaehlt nur mit mindestens 20 Prozent: Fonds mit
// kleinen Anteilen verbinden fast jede Aktie mit fast jeder anderen.
// Welches Warnzeichen zaehlt: ein schweres der 8-K-Meldungen (Korrektur der Abschluesse, Delisting-Hinweis, Insolvenz, Abmeldung) in
// den letzten 12 Monaten, ohne Boersenwechsel und Entwarnung (AchtK.schwer und AchtK.zaehlt).
object Ansteckung {
    const val TAGE = 365
    const val MAX_GEPRUEFT = 4
    const val MIN_ANTEIL_HALTER = 20.0

    enum class Bezug { ZULIEFERER, KUNDE, BETEILIGUNG, GROSSAKTIONAER, MUTTER, TOCHTER, FINANZIERUNG }

    class Partner(val id: String, val name: String, val symbol: String, val cik: String?, val bezug: Bezug, val gewicht: Double)

    // tag: Tage seit 1970; art: Schluessel fuer S.achtArt
    class Warnung(val tag: Long, val art: String)

    class Treffer(val partner: Partner, val warnungen: List<Warnung>) {
        val juengster: Long get() = warnungen.maxOf { it.tag }
    }

    // Partner einer Firma mit Boersenkuerzel, das gewichtigste Band je Partner, gewichtigste zuerst
    fun partner(g: Netz.Graph, id: String, heute: String): List<Partner> {
        val eigen = g.knoten[id]?.symbol?.let { Netz.symbolSchluessel(it) }
        val aus = ArrayList<Partner>()
        for (k in g.kanten(id)) {
            if (!k.aktiv(heute)) continue
            val pid = k.andere(id)
            if (pid == id) continue
            val n = g.knoten[pid] ?: continue
            val symbol = n.symbol ?: continue
            if (n.typ != Netz.Typ.FIRMA || Netz.symbolSchluessel(symbol) == eigen) continue
            val bezug = bezug(k, id, pid) ?: continue
            aus += Partner(pid, n.name, symbol, n.cik, bezug, g.gewicht(k))
        }
        return aus.sortedByDescending { it.gewicht }.distinctBy { it.id }
    }

    private fun bezug(k: Netz.Kante, id: String, pid: String): Bezug? = when (k.art) {
        Netz.Art.LIEFERT, Netz.Art.KAUFT, Netz.Art.RECHENZENTRUM -> if (k.lieferant == pid) Bezug.ZULIEFERER else Bezug.KUNDE
        Netz.Art.LIZENZ -> if (k.von == pid) Bezug.ZULIEFERER else Bezug.KUNDE
        Netz.Art.HAELT_ANTEIL ->
            if (k.von == id) Bezug.BETEILIGUNG
            else if (k.umfang?.einheit == Netz.Einheit.PCT && k.umfang.wert >= MIN_ANTEIL_HALTER) Bezug.GROSSAKTIONAER
            else null
        Netz.Art.TOCHTER -> if (k.von == pid) Bezug.MUTTER else Bezug.TOCHTER
        Netz.Art.FINANZIERT, Netz.Art.OPTIONSSCHEIN, Netz.Art.GARANTIE -> Bezug.FINANZIERUNG
        else -> null
    }

    // Partner, deren Meldungen zu pruefen sind: die gewichtigsten (hoechstens MAX_GEPRUEFT) mit Boersenkuerzel, die noch nicht bekannt sind
    // zaehlen mit. bekannt: Kuerzel, zu denen schon ein Stand vorliegt (zaehlen nicht gegen die Grenze).
    fun zuPruefen(partner: List<Partner>, bekannt: Set<String>, max: Int = MAX_GEPRUEFT): List<Partner> {
        val offen = partner.filter { it.symbol !in bekannt }
        return offen.take(max)
    }

    // Schwere Warnzeichen einer Firma aus ihren 8-K-Meldungen; tag unlesbar: ohne Eintrag
    fun warnungen(w: List<AchtK.Warnzeichen>): List<Warnung> = w.filter { AchtK.schwer(it) && AchtK.zaehlt(it) }.mapNotNull { z ->
        val t = runCatching { LocalDate.parse(z.tag.take(10)).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        Warnung(t, z.detail?.unterart?.name ?: z.art.name)
    }

    // Partner mit mindestens einem Warnzeichen in den letzten tage Tagen; juengstes zuerst. warnungen: je Kuerzel des Partners.
    fun treffer(partner: List<Partner>, warnungen: Map<String, List<Warnung>>, heute: Long, tage: Int = TAGE): List<Treffer> =
        partner.mapNotNull { p ->
            val l = warnungen[p.symbol].orEmpty().filter { it.tag in (heute - tage)..heute }.sortedByDescending { it.tag }
            if (l.isEmpty()) null else Treffer(p, l)
        }.sortedByDescending { it.juengster }
}
