package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.market.Symbols
import kotlin.math.abs

// Real overall look-through (portfolio X-ray) across all single stocks and all ETFs with full holdings
// (provider API or US twin). Combines direct stock holdings and indirect ETF shares per stock,
// detects multiple overlaps and measures real concentration risks as well as country and industry shares.
object DepotDurchschau085 {

    data class QuelleAnteil(
        val quelleSymbol: String,
        val quelleName: String,
        val direkt: Boolean,
        val anteilDepotPct: Double,
        val betragEur: Double,
    )

    // TITEL: single security (direct or via ETFs), ETF_GANZ: ETF without full holdings (counted as a whole),
    // REST: part of a resolved ETF that the holdings list does not name individually (for example only the top 10 known)
    enum class Art { TITEL, ETF_GANZ, REST }

    data class GesamtPosition(
        val schluessel: String,
        val name: String,
        val isin: String,
        val symbol: String?,
        val direktPct: Double,
        val etfPct: Double,
        val gesamtPct: Double,
        val betragEur: Double,
        val quellen: List<QuelleAnteil>,
        val art: Art = Art.TITEL,
    ) {
        val ueberschneidung: Boolean get() = quellen.size >= 2
    }

    // istSonstige: share without assignment (the name is then empty, the UI writes "Sonstige")
    data class GruppeAnteil(
        val name: String,
        val anteilPct: Double,
        val istSonstige: Boolean = false,
    )

    data class Ergebnis(
        val wertGesamtEur: Double,
        val etfGesamt: Int,
        val etfAufgeloest: Int,
        val abdeckungPct: Double,
        val positionen: List<GesamtPosition>,
        val laender: List<GruppeAnteil>,
        val branchen: List<GruppeAnteil>,
        val top5Pct: Double,
        val top10Pct: Double,
        val effektiveTitelzahl: Double,
        val klumpenWarnung: GesamtPosition?,
        val nichtAufgeloesteEtfs: List<String>,
    )

    // Master data of a stock/ISIN for name, symbol, country and industry
    data class Stamm(
        val symbol: String,
        val name: String,
        val isin: String = "",
        val land: String = "",
        val branche: String = "",
    )

    private class Sammler(
        val schluessel: String,
        var name: String,
        var isin: String,
        var symbol: String?,
        var art: Art = Art.TITEL,
        var direktEur: Double = 0.0,
        var etfEur: Double = 0.0,
        val quellen: MutableList<QuelleAnteil> = ArrayList(),
    )

    private fun normalizedHoldingName(s: String): String =
        s.uppercase()
            .replace(Regex("\\b(INC|CORP|CORPORATION|LTD|LIMITED|PLC|AG|SE|NV|SA|CO|HOLDINGS?|GROUP|CLASS [A-Z]|CL [A-Z])\\b"), "")
            .replace(Regex("[^A-Z0-9]"), "")

    fun calculate(
        positionen: List<ValuedPosition>,
        etfBestaende: Map<String, List<NportBestand.Position>>,
        stammNachSymbol: Map<String, Stamm> = emptyMap(),
        stammNachIsin: Map<String, Stamm> = emptyMap(),
        etfLaender: Map<String, Map<String, Double>> = emptyMap(),
        // Name of an ETF constituent (as in the holdings list) to the symbol of the app, where the app knows it unambiguously
        namenNachSymbol: Map<String, String> = emptyMap(),
        // ISIN per symbol for directly held securities (master data of the app), so that a constituent without a known symbol still matches them
        isinNachSymbol: Map<String, String> = emptyMap(),
    ): Ergebnis {
        val aktiv = positionen.filter { it.position.derivative == null && it.value > 0.0 && it.value.isFinite() }
        val gesamt = aktiv.sumOf { it.value }
        if (aktiv.isEmpty() || gesamt <= 0.0) {
            return Ergebnis(0.0, 0, 0, 0.0, emptyList(), emptyList(), emptyList(), 0.0, 0.0, 0.0, null, emptyList())
        }

        val sammler = LinkedHashMap<String, Sammler>()
        val nameZuSchluessel = HashMap<String, String>()
        val laenderSum = HashMap<String, Double>()
        val branchenSum = HashMap<String, Double>()

        // Key: the app's symbol where known (direct position and ETF constituent thus get the same one), otherwise an
        // already recorded ISIN or the same name, finally ISIN or name itself
        val isinZuSchluessel = HashMap<String, String>()
        fun keyFor(isin: String, symbol: String?, name: String): String {
            if (!symbol.isNullOrBlank()) return "SYM:${symbol.uppercase()}"
            val cleanIsin = isin.trim().uppercase()
            if (EtfAnbieterBestand.looksLikeIsin(cleanIsin)) isinZuSchluessel[cleanIsin]?.let { return it }
            val norm = normalizedHoldingName(name)
            if (norm.length >= 4) nameZuSchluessel[norm]?.let { return it }
            if (EtfAnbieterBestand.looksLikeIsin(cleanIsin)) return "ISIN:$cleanIsin"
            return "NAME:${norm.ifBlank { name.uppercase() }}"
        }

        fun registerHolding(key: String, name: String, isin: String, symbol: String?): Sammler {
            val s = sammler.getOrPut(key) { Sammler(key, name, isin, symbol) }
            if (s.symbol == null && !symbol.isNullOrBlank()) s.symbol = symbol
            if (s.isin.isBlank() && EtfAnbieterBestand.looksLikeIsin(isin)) s.isin = isin
            if (s.name.length < name.length && name.length <= 45) s.name = name
            val norm = normalizedHoldingName(name)
            if (norm.length >= 4) nameZuSchluessel.putIfAbsent(norm, key)
            val sauber = isin.trim().uppercase()
            if (EtfAnbieterBestand.looksLikeIsin(sauber)) isinZuSchluessel.putIfAbsent(sauber, key)
            return s
        }

        var etfGesamt = 0
        var etfAufgeloest = 0
        var aufgeloestEur = 0.0
        val nichtAufgeloest = ArrayList<String>()

        fun isEtf(vp: ValuedPosition): Boolean =
            vp.position.artOderNull == AssetType.ETF ||
                Symbols.typeOf(vp.position.symbol) == AssetType.ETF ||
                etfBestaende.containsKey(vp.position.symbol)

        // 1. First record direct positions (single stocks, crypto, commodities, bonds),
        // so that ISIN/name mappings are available for later ETF overlaps.
        for (vp in aktiv) {
            val sym = vp.position.symbol
            if (isEtf(vp)) continue
            val st = stammNachSymbol[sym]
            val isin = st?.isin?.takeIf { EtfAnbieterBestand.looksLikeIsin(it) } ?: isinNachSymbol[sym].orEmpty()
            val name = st?.name?.ifBlank { null } ?: vp.position.name
            val key = keyFor(isin, sym, name)
            val s = registerHolding(key, name, isin, sym)
            s.direktEur += vp.value
            val anteilPct = vp.value / gesamt * 100.0
            s.quellen += QuelleAnteil(sym, name, direkt = true, anteilDepotPct = anteilPct, betragEur = vp.value)
            aufgeloestEur += vp.value
            st?.land?.takeIf { it.isNotBlank() }?.let { laenderSum[it] = (laenderSum[it] ?: 0.0) + vp.value }
            st?.branche?.takeIf { it.isNotBlank() }?.let { branchenSum[it] = (branchenSum[it] ?: 0.0) + vp.value }
        }

        // 2. Resolve ETFs (if full holdings are available), otherwise count as a whole
        for (vp in aktiv) {
            val sym = vp.position.symbol
            if (!isEtf(vp)) continue
            etfGesamt++
            val bestand = etfBestaende[sym].orEmpty().filter { it.anteil.isFinite() && it.anteil > 0.0 }
            val sumGewicht = bestand.sumOf { it.anteil }
            if (bestand.size >= 2 && sumGewicht >= 20.0) {
                etfAufgeloest++
                // Normalize to 100 % if the fund holds e.g. 99.3 % stocks + 0.7 % cash
                val normFaktor = if (sumGewicht > 100.0) 100.0 / sumGewicht else 1.0
                val erfasstAnteil = (sumGewicht * normFaktor / 100.0).coerceIn(0.0, 1.0)
                aufgeloestEur += vp.value * erfasstAnteil

                var landErfasst = 0.0
                for (h in bestand) {
                    val w = h.anteil * normFaktor / 100.0
                    val teilEur = vp.value * w
                    if (teilEur <= 0.0) continue
                    val isin = NportBestand.isinOfPosition(h).trim().uppercase()
                    // Symbol via the ISIN, the known share class or the name; country and industry are there too
                    val symbol = stammNachIsin[isin]?.symbol ?: NportBestand.shareClassSuffix(isin) ?: namenNachSymbol[h.name]
                    val st = stammNachIsin[isin] ?: symbol?.let { stammNachSymbol[it] }
                    val displayName = st?.name?.ifBlank { null } ?: h.name.trim()
                    val key = keyFor(isin, symbol, displayName)
                    val s = registerHolding(key, displayName, isin, symbol)
                    s.etfEur += teilEur
                    s.quellen += QuelleAnteil(sym, vp.position.name, direkt = false, anteilDepotPct = teilEur / gesamt * 100.0, betragEur = teilEur)
                    st?.land?.takeIf { it.isNotBlank() }?.let {
                        laenderSum[it] = (laenderSum[it] ?: 0.0) + teilEur
                        landErfasst += teilEur
                    }
                    st?.branche?.takeIf { it.isNotBlank() }?.let {
                        branchenSum[it] = (branchenSum[it] ?: 0.0) + teilEur
                    }
                }
                // What the holdings list does not name individually (for example only the ten largest securities): separate position "Rest"
                val restEur = vp.value * (1.0 - erfasstAnteil)
                if (restEur > vp.value * 0.01) {
                    val r = sammler.getOrPut("REST:$sym") { Sammler("REST:$sym", vp.position.name, "", null, Art.REST) }
                    r.etfEur += restEur
                    r.quellen += QuelleAnteil(sym, vp.position.name, direkt = false, anteilDepotPct = restEur / gesamt * 100.0, betragEur = restEur)
                }
                // Fallback to the index country allocation if individual constituents had no master entry
                val restLand = (vp.value - landErfasst).coerceAtLeast(0.0)
                if (restLand > vp.value * 0.25) {
                    etfLaender[sym]?.forEach { (land, anteil) ->
                        if (anteil > 0.0) laenderSum[land] = (laenderSum[land] ?: 0.0) + restLand * anteil
                    }
                }
            } else {
                nichtAufgeloest += vp.position.name
                val st = stammNachSymbol[sym]
                val key = keyFor(st?.isin.orEmpty(), sym, vp.position.name)
                val s = registerHolding(key, vp.position.name, st?.isin.orEmpty(), sym)
                s.art = Art.ETF_GANZ
                s.direktEur += vp.value
                s.quellen += QuelleAnteil(sym, vp.position.name, direkt = true, anteilDepotPct = vp.value / gesamt * 100.0, betragEur = vp.value)
                etfLaender[sym]?.forEach { (land, anteil) ->
                    if (anteil > 0.0) laenderSum[land] = (laenderSum[land] ?: 0.0) + vp.value * anteil
                }
            }
        }

        val liste = sammler.values.map { s ->
            val sumEur = s.direktEur + s.etfEur
            val gesamtPct = sumEur / gesamt * 100.0
            GesamtPosition(
                schluessel = s.schluessel,
                name = s.name,
                isin = s.isin,
                symbol = s.symbol,
                direktPct = s.direktEur / gesamt * 100.0,
                etfPct = s.etfEur / gesamt * 100.0,
                gesamtPct = gesamtPct,
                betragEur = sumEur,
                quellen = s.quellen.sortedByDescending { it.anteilDepotPct },
                art = s.art,
            )
        }.sortedByDescending { it.gesamtPct }

        // Concentration metrics count only single securities: an ETF without full holdings or the rest of an ETF is
        // a whole basket and would be a false concentration risk as one position
        val einzeln = liste.filter { it.art == Art.TITEL }
        val top5 = einzeln.take(5).sumOf { it.gesamtPct }
        val top10 = einzeln.take(10).sumOf { it.gesamtPct }
        // Herfindahl-Hirschman inverse: effective number of equally weighted positions
        val hhi = einzeln.sumOf { (it.gesamtPct / 100.0).let { w -> w * w } }
        val effektiv = if (hhi > 1e-9) 1.0 / hhi else 0.0
        val warnung = einzeln.firstOrNull { it.gesamtPct >= 10.0 && it.etfPct > 0.0 && it.direktPct > 0.0 }
            ?: einzeln.firstOrNull { it.gesamtPct >= 15.0 && (etfAufgeloest > 0 || einzeln.size >= 3) }

        // Shares of the whole portfolio, the rest without assignment appears as "Sonstige" (otherwise the rows would be scaled up to 100 %)
        fun groupsOf(summen: Map<String, Double>): List<GruppeAnteil> {
            val zugeordnet = summen.values.sum()
            val genannt = summen.entries
                .map { GruppeAnteil(it.key, it.value / gesamt * 100.0) }
                .filter { abs(it.anteilPct) >= 0.2 }
                .sortedByDescending { it.anteilPct }
            val rest = (gesamt - zugeordnet) / gesamt * 100.0
            return if (rest >= 0.2) genannt + GruppeAnteil("", rest, istSonstige = true) else genannt
        }
        val laender = groupsOf(laenderSum)
        val branchen = groupsOf(branchenSum)

        val abdeckung = (aufgeloestEur / gesamt * 100.0).coerceIn(0.0, 100.0)

        return Ergebnis(
            wertGesamtEur = gesamt,
            etfGesamt = etfGesamt,
            etfAufgeloest = etfAufgeloest,
            abdeckungPct = abdeckung,
            positionen = liste,
            laender = laender,
            branchen = branchen,
            top5Pct = top5,
            top10Pct = top10,
            effektiveTitelzahl = effektiv,
            klumpenWarnung = warnung,
            nichtAufgeloesteEtfs = nichtAufgeloest,
        )
    }
}
