package app.tryfolio.engine

// [0.81] Kennzahlen fuer Listen (Depotfinder, Aktienfinder) kommen aus der Sammelabfrage von Yahoo. Fehlen dort Kernzahlen, fuellt
// dieselbe Luecken-Fuellung wie auf der Wertpapierseite (Profil mit Rechnung aus den SEC-Abschluessen) die leeren Felder; vorhandene
// Werte bleiben. Reine Rechnung.
object KennzahlLuecken {
    // Felder der Sammelabfrage, die die Fuellung ersetzen kann
    val KERN_FELDER = listOf("trailingPE", "priceToBook", "epsTrailingTwelveMonths")

    // Hoechstens so viele Werte je Liste werden nachgefragt
    const val HOECHSTENS = 20

    // Fehlen mindestens zwei der drei Kernfelder (oder der ganze Wert), lohnt die Nachfrage
    fun luecke(vorhanden: Map<String, Double>?): Boolean = (vorhanden?.let { m -> KERN_FELDER.count { it in m } } ?: 0) < 2

    // Vorhandene Felder plus die leeren aus dem Profil: KGV, KBV und Gewinn je Aktie; Dividendenrendite des Profils ist in Prozent
    fun ergaenzt(vorhanden: Map<String, Double>?, kgv: Double, kbv: Double, eps: Double, dividendeProzent: Double): Map<String, Double> {
        val m = (vorhanden ?: emptyMap()).toMutableMap()
        if ("trailingPE" !in m && kgv.isFinite() && kgv > 0) m["trailingPE"] = kgv
        if ("priceToBook" !in m && kbv.isFinite() && kbv > 0) m["priceToBook"] = kbv
        if ("epsTrailingTwelveMonths" !in m && eps.isFinite() && eps != 0.0) m["epsTrailingTwelveMonths"] = eps
        if ("trailingAnnualDividendYield" !in m && dividendeProzent.isFinite() && dividendeProzent > 0) m["trailingAnnualDividendYield"] = dividendeProzent / 100.0
        return m
    }
}
