package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Instrument
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.NetzTexte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Daten
import app.tryfolio.market.Edgar13f
import app.tryfolio.market.Gesamt13f
import app.tryfolio.market.NetzAuto
import app.tryfolio.market.Symbols

// Basisnetz fuer Aktien ohne oder mit zu wenigen direkten Verflechtungskanten (0.84, B22):
// Nutzt lokal vorhandene Strukturdaten (Branche/Sektor, Indexzugehoerigkeit, Wettbewerber/Peers aus dem Katalog,
// bekannte Grossaktionaere aus 13F und ETF-Bestaende), damit jede Aktie ein Verflechtungsnetz oeffnen kann.
// Nur wenn keinerlei Strukturdaten vorliegen, wird ein klarer Grund zurueckgegeben. Reines Rechnen, ohne Netzabruf.
object NetzBasis {

    const val PRAEFIX = "basis:"
    const val MIN_DIREKTE_KANTEN = 2

    private const val MAX_HALTER = 3
    private const val MAX_ETFS = 2
    private const val MAX_PEERS = 4
    private const val MAX_INDIZES = 2

    enum class Status { DIREKT, BASIS, KEINE_DATEN, NICHT_AKTIE }

    class Ergebnis(
        val graph: Netz.Graph,
        val status: Status,
        val grundKey: String? = null,
    ) {
        val hatNetz: Boolean get() = status == Status.DIREKT || status == Status.BASIS
        val istBasis: Boolean get() = status == Status.BASIS
    }

    val etfDaten: EtfRueckwaerts.Daten? get() = runCatching { EtfRueckwaerts.aktuell() }.getOrNull()

    fun istBasisKante(k: Netz.Kante): Boolean = k.id.startsWith(PRAEFIX)

    // Interne Quellen (Katalog, ETF-Daten) haben keine Webadresse und werden nicht als Link gezeigt
    fun istIntern(url: String): Boolean = url.startsWith("intern:")

    const val ROLLE_INDEX = "Index"
    const val ROLLE_BRANCHE = "Branche"

    // Index- und Branchenkanten des Basisnetzes sind Zugehoerigkeit, keine Beteiligung (der Sammelknoten haelt keinen Anteil)
    fun istZugehoerigkeit(k: Netz.Kante): Boolean = istBasisKante(k) && (k.rolle == ROLLE_INDEX || k.rolle == ROLLE_BRANCHE)

    private val ZWECK_TRUST = Regex("(?i)\\b(auto|lease|leasing|loan|receivables?|master|owner|note|notes|funding|securiti[sz]ation)\\b.*\\btrust\\b")
    private val ZWECK_JAHR = Regex("(?i)\\btrust\\s+(19|20)\\d{2}[-\\s]?[a-z0-9]+\\b")
    private val ZWECK_NUMMER = Regex("(?i)\\b(UK|Italy|Spain|Germany|France|Netherlands|Ireland|Belgium|Australia|Canada|Japan)\\s+\\d+\\s+(plc|S\\.?r\\.?l\\.?|B\\.?V\\.?|GmbH|DAC|Ltd|Limited)\\b")
    private val ZWECK_FORDERUNG = Regex("(?i)\\breceivables\\b")

    // Zweckgesellschaft fuer Anleihen (Verbriefung von Auto- und Leasingforderungen): "Auto Loan Extended Note Trust 2026-1",
    // "Koromo UK 2 plc". Sie stehen in der Liste der Beteiligungen nach den Firmen mit eigener Geschaeftstaetigkeit.
    fun istZweckgesellschaft(name: String): Boolean =
        ZWECK_TRUST.containsMatchIn(name) || ZWECK_JAHR.containsMatchIn(name) || ZWECK_NUMMER.containsMatchIn(name) || ZWECK_FORDERUNG.containsMatchIn(name)

    // Kanten ohne Zugehoerigkeit, fuer die Zahl der Beteiligungen
    fun ohneZugehoerigkeit(kanten: List<Netz.Kante>): List<Netz.Kante> = kanten.filterNot { istZugehoerigkeit(it) }

    private fun basisKante(
        id: String,
        von: String,
        nach: String,
        art: Netz.Art,
        umfang: Netz.Umfang?,
        quelle: Netz.Quelle,
        stand: String,
        rolle: String? = null,
        hinweisKey: String,
    ) = Netz.Kante(
        id = id,
        von = von,
        nach = nach,
        art = art,
        umfang = umfang,
        seit = null,
        bis = null,
        status = Netz.Status.DEFINITIV,
        guete = Netz.Guete.C,
        quelle = quelle,
        weitere = emptyList(),
        stand = stand,
        ablauf = null,
        hinweis = NetzTexte.text(true, hinweisKey),
        hinweisEn = NetzTexte.text(false, hinweisKey),
        bedingt = false,
        teil = null,
        schluessel = false,
        herkunft = Netz.Herkunft.GEMELDET,
        rolle = rolle,
        programm = null,
        programmEn = null,
    )

    // Prueft, ob eine Aktie genug direkte Kanten hat, oder ergaenzt ein Basisnetz aus Katalog, 13F und ETF-Daten.
    fun ergaenzen(
        firma: Netz.Knoten,
        graph: Netz.Graph,
        stand: String,
        art: AssetType = AssetType.STOCK,
        katalog: Catalog.Data = Catalog.get(),
        gesamt13f: Gesamt13f.Datei? = Gesamt13f.aktuell,
        etfRueckwaerts: EtfRueckwaerts.Daten? = etfDaten,
        symbole: List<Instrument> = Symbols.alle(),
    ): Ergebnis {
        if (art != AssetType.STOCK) return Ergebnis(graph, Status.NICHT_AKTIE, "basis.nicht.aktie")
        val g0 = if (graph.knoten[firma.id] == null) graph.mit(listOf(firma), emptyList()) else graph
        val direkt = g0.kanten(firma.id).filter { !istBasisKante(it) }
        if (direkt.size >= MIN_DIREKTE_KANTEN) return Ergebnis(g0, Status.DIREKT)

        val symbol = firma.symbol ?: firma.id
        val symKey = Netz.symbolSchluessel(symbol)
        val stock = katalog.aktien.firstOrNull { it.s == symbol || Netz.symbolSchluessel(it.s) == symKey }
        val inst = symbole.firstOrNull { it.symbol == symbol || Netz.symbolSchluessel(it.symbol) == symKey }

        val neueKnoten = ArrayList<Netz.Knoten>()
        val neueKanten = ArrayList<Netz.Kante>()
        fun knotenMerken(n: Netz.Knoten) {
            if (g0.knoten[n.id] == null && neueKnoten.none { it.id == n.id }) neueKnoten += n
        }

        val qKatalog = Netz.Quelle(NetzTexte.text(true, "basis.quelle.katalog"), "intern:katalog", false)
        val q13f = Netz.Quelle(NetzTexte.text(true, "basis.quelle.13f"), "https://www.sec.gov/data-research/sec-markets-data/form-13f-data-sets", true)
        val qEtf = Netz.Quelle(NetzTexte.text(true, "basis.quelle.etf"), "intern:etf-rueckwaerts", false)

        // 1. Bekannte Grossaktionaere aus 13F
        var halterZahl = 0
        Gesamt13f.fuer(gesamt13f, symbol)?.top?.take(MAX_HALTER)?.forEach { h ->
            val lesbar = Edgar13f.lesbar(h.name).trim()
            if (lesbar.isNotEmpty()) {
                val n = g0.knotenFuerHalter(lesbar) ?: Netz.Knoten("${PRAEFIX}halter:${NetzAuto.slug(lesbar)}", Netz.Typ.FONDS, lesbar)
                if (n.id != firma.id) {
                    // Der Halter steht schon mit einer Beteiligungskante im Netz (etwa 13G): keine zweite Kante zum selben Knoten
                    if (g0.kanten(firma.id).any { it.von == n.id && it.art == Netz.Art.HAELT_ANTEIL }) {
                        halterZahl++
                        return@forEach
                    }
                    knotenMerken(n)
                    val umfang = h.wert.takeIf { it > 0.0 }?.let { Netz.Umfang(it, Netz.Einheit.USD) }
                    neueKanten += basisKante("${PRAEFIX}h:${n.id}:${firma.id}", n.id, firma.id, Netz.Art.HAELT_ANTEIL, umfang, q13f, stand, hinweisKey = "basis.hinweis.halter")
                    halterZahl++
                }
            }
        }

        // 2. ETF-Bestaende (besonders hilfreich fuer europaeische und asiatische Aktien ohne US-13F)
        if (halterZahl < 2 && etfRueckwaerts != null) {
            EtfRueckwaerts.finden(etfRueckwaerts, symbol, firma.name).take(MAX_ETFS).forEach { t ->
                val n = g0.knotenFuerSymbol(t.etf) ?: Netz.Knoten("${PRAEFIX}etf:${t.etf}", Netz.Typ.FONDS, t.name, symbole = listOf(t.etf))
                if (n.id != firma.id) {
                    knotenMerken(n)
                    // t.gewicht ist das Gewicht der Aktie im ETF, nicht der Kapitalanteil des ETF an der Firma: kein Umfang
                    neueKanten += basisKante("${PRAEFIX}etf:${n.id}:${firma.id}", n.id, firma.id, Netz.Art.HAELT_ANTEIL, null, qEtf, stand, rolle = "ETF", hinweisKey = "basis.hinweis.etf")
                }
            }
        }

        // 3. Wettbewerber / Peers derselben Branche aus dem Katalog
        var peerZahl = 0
        if (stock != null && stock.i.isNotBlank()) {
            val indizes = stock.x.toSet()
            val peers = katalog.aktien
                .filter { it.i == stock.i && Netz.symbolSchluessel(it.s) != symKey }
                .sortedWith(
                    compareByDescending<Catalog.Stock> { p ->
                        val gemIndex = p.x.any { it in indizes }
                        val glLand = stock.c.isNotBlank() && p.c == stock.c
                        when {
                            gemIndex && glLand -> 3
                            gemIndex -> 2
                            glLand -> 1
                            else -> 0
                        }
                    }.thenByDescending { it.x.size }.thenBy { it.n },
                )
                .take(MAX_PEERS)
            for (p in peers) {
                val n = g0.knotenFuerSymbol(p.s) ?: Netz.Knoten(p.s, Netz.Typ.FIRMA, p.n, symbole = listOf(p.s))
                if (n.id == firma.id) continue
                knotenMerken(n)
                val a = if (firma.id < n.id) firma.id else n.id
                val b = if (firma.id < n.id) n.id else firma.id
                neueKanten += basisKante("${PRAEFIX}peer:$a:$b", a, b, Netz.Art.KONKURRIERT, null, qKatalog, stand, hinweisKey = "basis.hinweis.peer")
                peerZahl++
            }
        }

        // 4. Indexzugehoerigkeit aus dem Katalog
        val indexCodes = stock?.x.orEmpty().take(MAX_INDIZES)
        for (code in indexCodes) {
            val idxName = Catalog.indexName(code)
            val n = Netz.Knoten("${PRAEFIX}idx:$code", Netz.Typ.SAMMEL, idxName, idxName)
            knotenMerken(n)
            neueKanten += basisKante("${PRAEFIX}idx:$code:${firma.id}", n.id, firma.id, Netz.Art.HAELT_ANTEIL, null, qKatalog, stand, rolle = ROLLE_INDEX, hinweisKey = "basis.hinweis.index")
        }

        // 5. Branche/Sektor als Sammelknoten, wenn wenige Peers oder kein Index vorliegen
        if (stock != null && stock.i.isNotBlank() && (peerZahl < 2 || indexCodes.isEmpty())) {
            val n = Netz.Knoten("${PRAEFIX}branche:${stock.i}", Netz.Typ.SAMMEL, De.industryName(stock.i), En.industryName(stock.i))
            knotenMerken(n)
            neueKanten += basisKante("${PRAEFIX}br:${stock.i}:${firma.id}", n.id, firma.id, Netz.Art.HAELT_ANTEIL, null, qKatalog, stand, rolle = ROLLE_BRANCHE, hinweisKey = "basis.hinweis.branche")
        } else if (stock == null && inst != null && inst.sector.isNotBlank()) {
            val sec = inst.sector.trim()
            val n = Netz.Knoten("${PRAEFIX}branche:${NetzAuto.slug(sec)}", Netz.Typ.SAMMEL, sec, sec)
            knotenMerken(n)
            neueKanten += basisKante("${PRAEFIX}br:${NetzAuto.slug(sec)}:${firma.id}", n.id, firma.id, Netz.Art.HAELT_ANTEIL, null, qKatalog, stand, rolle = ROLLE_BRANCHE, hinweisKey = "basis.hinweis.branche")
        }

        val g1 = g0.mit(neueKnoten, neueKanten)
        return if (g1.kanten(firma.id).isEmpty()) Ergebnis(g1, Status.KEINE_DATEN, "basis.keine.daten")
        else Ergebnis(g1, Status.BASIS)
    }
}
