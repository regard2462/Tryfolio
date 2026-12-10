package app.tryfolio.engine

import app.tryfolio.engine.Einflussverzeichnis.Bestand
import app.tryfolio.engine.Einflussverzeichnis.Wertbild

// [0.88 Welle 2] Depot-Durchschau im Wirkungsnetz: Einzelwerte, die ueber ETFs im Depot stecken, zaehlen mit ihrem Gewicht zum
// Bestand des Netzes, damit es das wirkliche Exposure zeigt. Reine Rechnung.
//
// Fehler der ersten Fassung (0.73): Eine direkt gehaltene Aktie mit Boersenendung (SAP.DE) und dieselbe Firma im ETF (SAP) standen
// als zwei Positionen im Bestand, die Firma zaehlte doppelt. Jetzt gilt ein Schluessel je Firma (Kuerzel ohne Boersenendung und
// ohne Zweitnotierung); der Anteil ueber ETFs kommt zum direkten Gewicht dazu.
object WirkungsDurchschau {

    // Anteil einer Firma am ganzen Depot, der ueber ETFs steckt (0,03 = 3 %)
    class EtfAnteil(val symbol: String, val name: String, val ueberEtf: Double)

    // direkt: direkt gehaltene Aktien (Gewicht = direkter Anteil am Depot). schluessel: gleiche Firma, gleicher Schluessel.
    // wertbild: Katalogangaben (Branche, Land) fuer Firmen, die nur ueber ETFs im Depot stecken.
    fun zusammenfuehren(
        direkt: List<Bestand>, durch: List<EtfAnteil>,
        schluessel: (String) -> String = Durchschau::gleich, wertbild: (String, String?) -> Wertbild,
    ): List<Bestand> {
        val aus = LinkedHashMap<String, Bestand>()
        // Haelt das Depot dieselbe Firma in zwei Notierungen, zaehlt die groessere Position als Traeger des ETF-Anteils
        val traeger = HashMap<String, String>()
        for (b in direkt) {
            val s = b.wert.symbol
            aus[s] = b
            val k = schluessel(s)
            val alt = traeger[k]?.let { aus[it] }
            if (alt == null || b.gewicht > alt.gewicht) traeger[k] = s
        }
        for (d in durch) {
            if (d.ueberEtf <= 0.0 || !d.ueberEtf.isFinite()) continue
            val k = schluessel(d.symbol)
            val s = traeger[k]
            if (s != null) {
                val b = aus.getValue(s)
                aus[s] = Bestand(b.wert, b.name, b.gewicht + d.ueberEtf, b.ueberEtf + d.ueberEtf)
            } else {
                // Nur ueber ETFs im Depot: ein Eintrag je Firma, weitere ETF-Zeilen derselben Firma addieren sich darauf
                aus[d.symbol] = Bestand(wertbild(d.symbol, d.name), d.name, d.ueberEtf, d.ueberEtf)
                traeger[k] = d.symbol
            }
        }
        return aus.values.toList()
    }

    // Anteile ueber ETFs aus der Durchschau mit zehn groessten Positionen (Durchschau.wirkung)
    fun ausDurchschau(w: List<Durchschau.Wirkung>): List<EtfAnteil> = w.filter { it.ueberEtfs > 0.0 }.map { EtfAnteil(it.symbol, it.name, it.ueberEtfs) }

    // Anteile aus der Gesamt-Durchschau mit vollen Bestandslisten (DepotDurchschau085): nur einzelne Wertpapiere mit Kuerzel
    fun ausGesamt(e: DepotDurchschau085.Ergebnis): List<EtfAnteil> =
        e.positionen.filter { it.art == DepotDurchschau085.Art.TITEL && !it.symbol.isNullOrBlank() && it.etfPct > 0.0 }
            .map { EtfAnteil(it.symbol!!, it.name, it.etfPct / 100.0) }

    // Anteil der ETF-Durchschau am Depot-Gewicht aller Bestaende (fuer die Zeile der Uebersicht)
    fun etfAnteil(b: List<Bestand>): Double = b.sumOf { it.ueberEtf }
}
