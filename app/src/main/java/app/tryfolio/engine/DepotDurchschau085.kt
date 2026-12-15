package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.market.Symbols
import kotlin.math.abs

// Echte Gesamt-Durchschau (Depot-X-Ray) ueber alle Einzelaktien und alle ETFs mit Vollbestand
// (Anbieter-API oder US-Zwilling). Fasst direkte Aktienbestaende und indirekte ETF-Anteile je Aktie
// zusammen, erkennt Mehrfach-Ueberschneidungen und misst reale Klumpenrisiken sowie Laender- und Branchenanteile.
object DepotDurchschau085 {

    data class QuelleAnteil(
        val quelleSymbol: String,
        val quelleName: String,
        val direkt: Boolean,
        val anteilDepotPct: Double,
        val betragEur: Double,
    )

    // TITEL: einzelnes Wertpapier (direkt oder ueber ETFs), ETF_GANZ: ETF ohne Vollbestand (als Ganzes gezaehlt),
    // REST: Teil eines aufgeloesten ETFs, den die Bestandsliste nicht einzeln nennt (zum Beispiel nur die Top 10 bekannt)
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

    // istSonstige: Anteil ohne Zuordnung (der Name ist dann leer, die Oberflaeche schreibt "Sonstige")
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

    // Stamm-Information zu einer Aktie/ISIN fuer Name, Symbol, Land und Branche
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

    private fun normalName(s: String): String =
        s.uppercase()
            .replace(Regex("\\b(INC|CORP|CORPORATION|LTD|LIMITED|PLC|AG|SE|NV|SA|CO|HOLDINGS?|GROUP|CLASS [A-Z]|CL [A-Z])\\b"), "")
            .replace(Regex("[^A-Z0-9]"), "")

    fun berechnen(
        positionen: List<ValuedPosition>,
        etfBestaende: Map<String, List<NportBestand.Position>>,
        stammNachSymbol: Map<String, Stamm> = emptyMap(),
        stammNachIsin: Map<String, Stamm> = emptyMap(),
        etfLaender: Map<String, Map<String, Double>> = emptyMap(),
        // Name eines ETF-Bestandteils (wie in der Bestandsliste) zum Symbol der App, wo die App ihn eindeutig kennt
        namenNachSymbol: Map<String, String> = emptyMap(),
        // ISIN je Symbol fuer direkt gehaltene Werte (Stammdaten der App), damit ein Bestandteil ohne bekanntes Symbol sie trotzdem trifft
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

        // Schluessel: das Symbol der App, wo es bekannt ist (Direktposition und ETF-Bestandteil bekommen so denselben), sonst eine
        // schon erfasste ISIN oder derselbe Name, zuletzt ISIN oder Name selbst
        val isinZuSchluessel = HashMap<String, String>()
        fun keyFuer(isin: String, symbol: String?, name: String): String {
            if (!symbol.isNullOrBlank()) return "SYM:${symbol.uppercase()}"
            val cleanIsin = isin.trim().uppercase()
            if (EtfAnbieterBestand.istIsin(cleanIsin)) isinZuSchluessel[cleanIsin]?.let { return it }
            val norm = normalName(name)
            if (norm.length >= 4) nameZuSchluessel[norm]?.let { return it }
            if (EtfAnbieterBestand.istIsin(cleanIsin)) return "ISIN:$cleanIsin"
            return "NAME:${norm.ifBlank { name.uppercase() }}"
        }

        fun registriere(key: String, name: String, isin: String, symbol: String?): Sammler {
            val s = sammler.getOrPut(key) { Sammler(key, name, isin, symbol) }
            if (s.symbol == null && !symbol.isNullOrBlank()) s.symbol = symbol
            if (s.isin.isBlank() && EtfAnbieterBestand.istIsin(isin)) s.isin = isin
            if (s.name.length < name.length && name.length <= 45) s.name = name
            val norm = normalName(name)
            if (norm.length >= 4) nameZuSchluessel.putIfAbsent(norm, key)
            val sauber = isin.trim().uppercase()
            if (EtfAnbieterBestand.istIsin(sauber)) isinZuSchluessel.putIfAbsent(sauber, key)
            return s
        }

        var etfGesamt = 0
        var etfAufgeloest = 0
        var aufgeloestEur = 0.0
        val nichtAufgeloest = ArrayList<String>()

        fun istEtf(vp: ValuedPosition): Boolean =
            vp.position.artOderNull == AssetType.ETF ||
                Symbols.typeOf(vp.position.symbol) == AssetType.ETF ||
                etfBestaende.containsKey(vp.position.symbol)

        // 1. Zuerst direkte Positionen (Einzelaktien, Krypto, Rohstoffe, Anleihen) erfassen,
        // damit ISIN/Name-Zuordnungen fuer spaetere ETF-Ueberschneidungen bereitstehen.
        for (vp in aktiv) {
            val sym = vp.position.symbol
            if (istEtf(vp)) continue
            val st = stammNachSymbol[sym]
            val isin = st?.isin?.takeIf { EtfAnbieterBestand.istIsin(it) } ?: isinNachSymbol[sym].orEmpty()
            val name = st?.name?.ifBlank { null } ?: vp.position.name
            val key = keyFuer(isin, sym, name)
            val s = registriere(key, name, isin, sym)
            s.direktEur += vp.value
            val anteilPct = vp.value / gesamt * 100.0
            s.quellen += QuelleAnteil(sym, name, direkt = true, anteilDepotPct = anteilPct, betragEur = vp.value)
            aufgeloestEur += vp.value
            st?.land?.takeIf { it.isNotBlank() }?.let { laenderSum[it] = (laenderSum[it] ?: 0.0) + vp.value }
            st?.branche?.takeIf { it.isNotBlank() }?.let { branchenSum[it] = (branchenSum[it] ?: 0.0) + vp.value }
        }

        // 2. ETFs aufloesen (wenn Vollbestand vorhanden), sonst als Ganzes zaehlen
        for (vp in aktiv) {
            val sym = vp.position.symbol
            if (!istEtf(vp)) continue
            etfGesamt++
            val bestand = etfBestaende[sym].orEmpty().filter { it.anteil.isFinite() && it.anteil > 0.0 }
            val sumGewicht = bestand.sumOf { it.anteil }
            if (bestand.size >= 2 && sumGewicht >= 20.0) {
                etfAufgeloest++
                // Auf 100 % normieren, wenn der Fonds z. B. 99,3 % Aktien + 0,7 % Cash haelt
                val normFaktor = if (sumGewicht > 100.0) 100.0 / sumGewicht else 1.0
                val erfasstAnteil = (sumGewicht * normFaktor / 100.0).coerceIn(0.0, 1.0)
                aufgeloestEur += vp.value * erfasstAnteil

                var landErfasst = 0.0
                for (h in bestand) {
                    val w = h.anteil * normFaktor / 100.0
                    val teilEur = vp.value * w
                    if (teilEur <= 0.0) continue
                    val isin = NportBestand.isinDer(h).trim().uppercase()
                    // Symbol ueber die ISIN, die bekannte Gattung oder den Namen; dort liegen auch Land und Branche
                    val symbol = stammNachIsin[isin]?.symbol ?: NportBestand.gattungsKuerzel(isin) ?: namenNachSymbol[h.name]
                    val st = stammNachIsin[isin] ?: symbol?.let { stammNachSymbol[it] }
                    val displayName = st?.name?.ifBlank { null } ?: h.name.trim()
                    val key = keyFuer(isin, symbol, displayName)
                    val s = registriere(key, displayName, isin, symbol)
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
                // Was die Bestandsliste nicht einzeln nennt (zum Beispiel nur die zehn groessten Werte): eigene Position "Rest"
                val restEur = vp.value * (1.0 - erfasstAnteil)
                if (restEur > vp.value * 0.01) {
                    val r = sammler.getOrPut("REST:$sym") { Sammler("REST:$sym", vp.position.name, "", null, Art.REST) }
                    r.etfEur += restEur
                    r.quellen += QuelleAnteil(sym, vp.position.name, direkt = false, anteilDepotPct = restEur / gesamt * 100.0, betragEur = restEur)
                }
                // Fallback auf Index-Laenderverteilung, wenn einzelne Bestandteile keinen Stamm-Eintrag hatten
                val restLand = (vp.value - landErfasst).coerceAtLeast(0.0)
                if (restLand > vp.value * 0.25) {
                    etfLaender[sym]?.forEach { (land, anteil) ->
                        if (anteil > 0.0) laenderSum[land] = (laenderSum[land] ?: 0.0) + restLand * anteil
                    }
                }
            } else {
                nichtAufgeloest += vp.position.name
                val st = stammNachSymbol[sym]
                val key = keyFuer(st?.isin.orEmpty(), sym, vp.position.name)
                val s = registriere(key, vp.position.name, st?.isin.orEmpty(), sym)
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

        // Kennzahlen zur Konzentration zaehlen nur einzelne Wertpapiere: ein ETF ohne Vollbestand oder der Rest eines ETFs ist
        // ein ganzer Korb und waere als eine Position ein falsches Klumpenrisiko
        val einzeln = liste.filter { it.art == Art.TITEL }
        val top5 = einzeln.take(5).sumOf { it.gesamtPct }
        val top10 = einzeln.take(10).sumOf { it.gesamtPct }
        // Herfindahl-Hirschman-Inverse: effektive Anzahl gleichgewichteter Positionen
        val hhi = einzeln.sumOf { (it.gesamtPct / 100.0).let { w -> w * w } }
        val effektiv = if (hhi > 1e-9) 1.0 / hhi else 0.0
        val warnung = einzeln.firstOrNull { it.gesamtPct >= 10.0 && it.etfPct > 0.0 && it.direktPct > 0.0 }
            ?: einzeln.firstOrNull { it.gesamtPct >= 15.0 && (etfAufgeloest > 0 || einzeln.size >= 3) }

        // Anteile am ganzen Depot, der Rest ohne Zuordnung steht als "Sonstige" (sonst wuerden die Zeilen auf 100 % hochgerechnet)
        fun gruppen(summen: Map<String, Double>): List<GruppeAnteil> {
            val zugeordnet = summen.values.sum()
            val genannt = summen.entries
                .map { GruppeAnteil(it.key, it.value / gesamt * 100.0) }
                .filter { abs(it.anteilPct) >= 0.2 }
                .sortedByDescending { it.anteilPct }
            val rest = (gesamt - zugeordnet) / gesamt * 100.0
            return if (rest >= 0.2) genannt + GruppeAnteil("", rest, istSonstige = true) else genannt
        }
        val laender = gruppen(laenderSum)
        val branchen = gruppen(branchenSum)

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
