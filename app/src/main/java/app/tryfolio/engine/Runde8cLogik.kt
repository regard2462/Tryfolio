package app.tryfolio.engine

import app.tryfolio.market.Catalog
import kotlin.math.abs

// Reine Rechnung der Korrekturen aus Runde 8c (Analytics, Werkzeuge, Aktienfinder).
object Runde8cLogik {

    // Hoechste glaubwuerdige Dividendenrendite in Prozent. Alles darueber stammt aus Dividenden in Landeswaehrung gegen den
    // Kurs eines Hinterlegungsscheins in Dollar (SK hynix 19.439 %, Vale 54 %) und gilt als unbekannt.
    const val MAX_DIVIDENDE = 40.0

    // Dividendenrendite in Prozent fuer den Aktienfinder: bevorzugt die fertige Rendite der Quelle (Prozent, wie auf der
    // Wertpapierseite), sonst die der letzten zwoelf Monate (Anteil). Unplausibel hohe Werte entfallen (null).
    fun dividendeProzent(trailingAnteil: Double?, renditeProzent: Double?): Double? {
        val fertig = renditeProzent?.takeIf { it.isFinite() && it >= 0.0 }
        val letzte = trailingAnteil?.takeIf { it.isFinite() && it >= 0.0 }?.times(100.0)
        val wert = fertig ?: letzte ?: return null
        return wert.takeIf { it <= MAX_DIVIDENDE }
    }

    // Eigenkapitalrendite in Prozent aus Gewinn und Buchwert je Aktie, solange das Profil fehlt. Bei Werten ausserhalb der USA
    // (Hinterlegungsscheine: Gewinn und Buchwert in anderer Waehrung als der Kurs) gilt ein Wert ueber 40 % als unbrauchbar.
    fun ekRenditeAusKennzahlen(gewinn: Double?, buchwert: Double?, land: String): Double? {
        if (gewinn == null || buchwert == null || !(buchwert > 0.0)) return null
        val r = gewinn / buchwert * 100.0
        if (!r.isFinite()) return null
        val ausland = land.isNotBlank() && land != "US"
        return if (ausland && abs(r) > 40.0) null else r
    }

    // Eine Firma mit Heimatkuerzel (Boersenzusatz) und US-Kuerzel kommt nur einmal in die Liste: die Heimatnotierung,
    // oder die andere, wenn nur sie Daten hat. Sonst zaehlt etwa SK hynix doppelt in Treffern und Vorschlagsdepot.
    fun einzelneFirmen(aktien: List<Catalog.Stock>, hatDaten: (String) -> Boolean): List<Catalog.Stock> {
        if (aktien.size < 2) return aktien
        val firmen = GleicheFirma.zusammenfuehren(aktien.map { GleicheFirma.Notierung(it.s, it.n, it.c.ifBlank { null }) })
        val weg = HashSet<String>()
        for (f in firmen) {
            if (f.mitglieder.size < 2) continue
            val m = f.mitglieder.map { aktien[it] }
            if (m.none { '.' in it.s } || m.none { '.' !in it.s }) continue
            val haupt = aktien[f.haupt]
            val reihe = listOf(haupt) + m.filter { it.s != haupt.s }
            val behalten = reihe.firstOrNull { hatDaten(it.s) } ?: haupt
            m.forEach { if (it.s != behalten.s) weg += it.s }
        }
        return if (weg.isEmpty()) aktien else aktien.filter { it.s !in weg }
    }

    // Werte einer Reihe an anzahl gleichmaessig verteilten Zeitpunkten zwischen von und bis; je Abschnitt zaehlt der tiefste
    // Wert (fuer Rueckgangsreihen: der tiefste Stand geht bei der Rasterung nicht verloren).
    fun rasterMin(reihe: List<Pair<Long, Double>>, von: Long, bis: Long, anzahl: Int): List<Double> {
        if (reihe.isEmpty() || anzahl < 2) return emptyList()
        var j = 0
        return (0 until anzahl).map { i ->
            val t = von + (bis - von) * i / (anzahl - 1)
            var m = reihe[j].second
            while (j + 1 < reihe.size && reihe[j + 1].first <= t) { j++; m = minOf(m, reihe[j].second) }
            m
        }
    }

    // Feste Euro-Betraege im Text des Strategietests (Start 10.000 Euro, 1 Euro je Order) durch Betraege in der Anzeigewaehrung
    // ersetzen; deutsche und englische Schreibweise. Tageskurse bleiben in Euro, die Anzeige rechnet um.
    fun euroBetraege(t: String, start: String, order: String): String =
        t.replace("10.000 €", start).replace("€10,000", start)
            .replace("1 € je Order", "$order je Order").replace("€1 per order", "$order per order")
            .replace("Tageskurse in Euro,", "Tageskurse in Euro, angezeigt in deiner Währung,")
            .replace("Daily prices in euros,", "Daily prices in euros, shown in your currency,")

    // Anzahl der Stellen, damit ein Betrag in Anzeigewaehrung nicht zu "3 $" gerundet wird (3,29 $).
    fun stellenFuerBetrag(angezeigt: Double): Int = if (abs(angezeigt - Math.round(angezeigt)) < 0.005) 0 else 2

    // Anzeige-Rundung einer Punktzahl, nach der auch die Mindestpunktzahl filtert (angezeigte 70 zaehlt als 70).
    fun punkteAngezeigt(punkte: Double): Double = Math.round(punkte).toDouble()
}
