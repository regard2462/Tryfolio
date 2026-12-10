package app.tryfolio.engine

import kotlin.math.abs

// Vorher-Nachher-Vorschau im Orderblatt (09.12.2026): Gewicht der Position, Dividendenrendite des Depots, Branche und Land
// mit ETF-Durchschau. Reine Rechnung ohne Oberflaeche; die Zeilen stehen im Schritt Uebersicht unter "Guthaben danach".
object OrderVorschau0912 {

    // Ab diesem Anteil am Depot gilt eine Position als Klumpen (wie in der Durchschau)
    const val KLUMPEN_PCT = 15.0

    // Zuwachs eines Klumpens in Prozentpunkten, ab dem er neu genannt wird
    const val KLUMPEN_ZUWACHS_PP = 1.0

    data class VorNach(val vorher: Double, val nachher: Double) {
        val aenderung: Double get() = nachher - vorher
    }

    // Anteil der Position am Depot (Wertpapiere plus Guthaben). Die Gebuehr verlaesst das Depot, der Gegenwert wechselt nur
    // zwischen Guthaben und Position. Beim Verkauf faellt die Steuer erst bei der Ausfuehrung an und steht hier nicht.
    fun gewicht(depot: Double, position: Double, betrag: Double, kauf: Boolean, gebuehr: Double = 1.0): VorNach? {
        if (!depot.isFinite() || depot <= 0.0 || !betrag.isFinite() || betrag <= 0.0) return null
        val pos = position.coerceAtLeast(0.0)
        val nachDepot = depot - gebuehr
        if (nachDepot <= 0.0) return null
        val nachPos = if (kauf) pos + betrag else (pos - betrag).coerceAtLeast(0.0)
        return VorNach(pos / depot * 100.0, nachPos / nachDepot * 100.0)
    }

    // rendite in Prozent; null = unbekannt (zaehlt weder im Zaehler noch im Nenner)
    data class Posten(val key: String, val wert: Double, val rendite: Double?)

    // Dividendenrendite der Wertpapiere, gewichtet nach Wert. renditeWert: Rendite des gehandelten Werts in Prozent. Es gibt nur
    // ein Ergebnis, wenn der Wert Dividende zahlt; ohne bekannte Rendite anderer Positionen zaehlen nur die bekannten.
    fun depotRendite(posten: List<Posten>, key: String, renditeWert: Double, betrag: Double, kauf: Boolean): VorNach? {
        if (!renditeWert.isFinite() || renditeWert <= 0.0 || !betrag.isFinite() || betrag <= 0.0) return null
        val bekannt = posten.filter { it.rendite != null && it.wert > 0.0 && it.wert.isFinite() && it.key != key }
        val eigen = posten.filter { it.key == key && it.wert > 0.0 }.sumOf { it.wert }
        val restWert = bekannt.sumOf { it.wert }
        val restErtrag = bekannt.sumOf { it.wert * (it.rendite ?: 0.0) }
        fun rendite(positionWert: Double): Double? {
            val nenner = restWert + positionWert
            return if (nenner <= 0.0) null else (restErtrag + positionWert * renditeWert) / nenner
        }
        val vorher = rendite(eigen) ?: 0.0
        val nach = rendite(if (kauf) eigen + betrag else (eigen - betrag).coerceAtLeast(0.0)) ?: 0.0
        return VorNach(vorher, nach)
    }

    data class Gruppe(val name: String, val vorher: Double, val nachher: Double)

    // Klumpen (Position mit ETF-Anteilen) nach der Order: name und Anteil an den Wertpapieren in Prozent
    data class Klumpen(val name: String, val pct: Double)

    // eigene: Gruppe des gehandelten Werts (die mit der groessten Aenderung), groesste: groesste Gruppe nach der Order, wenn es
    // eine andere ist und sie sich aendert. Anteile am ganzen Depot (Wertpapiere plus Guthaben), wie "Anteil am Depot".
    data class Aufteilung(val eigene: Gruppe?, val groesste: Gruppe?)

    data class Durchschau(
        val branche: Aufteilung,
        val land: Aufteilung,
        val klumpen: Klumpen?,
        // true = mindestens ein ETF im Depot ohne geladene Bestandsliste: nur Direktpositionen und bekannte Bestaende gezaehlt
        val ohneEtfBestand: Boolean,
    )

    // Auf eine Nachkommastelle gleich: die Zeile bliebe unveraendert und entfaellt
    fun gleich(a: Double, b: Double, stellen: Int = 1): Boolean {
        val f = Math.pow(10.0, stellen.toDouble())
        return Math.round(a * f) == Math.round(b * f)
    }

    // Anteile einer Gruppenliste (in Prozent der Wertpapiere der Durchschau) auf die Basis des ganzen Depots umrechnen
    private fun umgerechnet(liste: List<DepotDurchschau085.GruppeAnteil>, wertpapiere: Double, basis: Double): List<DepotDurchschau085.GruppeAnteil> =
        if (basis <= 0.0) emptyList() else liste.map { it.copy(anteilPct = it.anteilPct / 100.0 * wertpapiere / basis * 100.0) }

    fun aufteilung(vorher: List<DepotDurchschau085.GruppeAnteil>, nachher: List<DepotDurchschau085.GruppeAnteil>): Aufteilung {
        val v = vorher.filter { !it.istSonstige && it.name.isNotBlank() }.associate { it.name to it.anteilPct }
        val n = nachher.filter { !it.istSonstige && it.name.isNotBlank() }
        val nMap = n.associate { it.name to it.anteilPct }
        val namen = (v.keys + nMap.keys).toList()
        fun gruppe(name: String) = Gruppe(name, v[name] ?: 0.0, nMap[name] ?: 0.0)
        val eigeneName = namen.maxByOrNull { abs((nMap[it] ?: 0.0) - (v[it] ?: 0.0)) }
        val eigene = eigeneName?.let { gruppe(it) }?.takeIf { !gleich(it.vorher, it.nachher) }
        val groessteName = n.maxByOrNull { it.anteilPct }?.name
        val groesste = groessteName?.takeIf { it != eigene?.name }?.let { gruppe(it) }?.takeIf { !gleich(it.vorher, it.nachher) }
        return Aufteilung(eigene, groesste)
    }

    // depotVorher, depotNachher: Wertpapiere plus Guthaben vor und nach der Order (nach der Gebuehr)
    fun durchschau(vorher: DepotDurchschau085.Ergebnis, nachher: DepotDurchschau085.Ergebnis, depotVorher: Double, depotNachher: Double): Durchschau {
        val k = nachher.klumpenWarnung
        val vk = vorher.klumpenWarnung
        val neu = k != null && (vk == null || vk.schluessel != k.schluessel || k.gesamtPct - vk.gesamtPct >= KLUMPEN_ZUWACHS_PP)
        fun auf(f: (DepotDurchschau085.Ergebnis) -> List<DepotDurchschau085.GruppeAnteil>) =
            aufteilung(umgerechnet(f(vorher), vorher.wertGesamtEur, depotVorher), umgerechnet(f(nachher), nachher.wertGesamtEur, depotNachher))
        return Durchschau(
            branche = auf { it.branchen },
            land = auf { it.laender },
            klumpen = if (neu) Klumpen(k!!.name, k.gesamtPct) else null,
            ohneEtfBestand = nachher.etfGesamt > nachher.etfAufgeloest,
        )
    }
}
