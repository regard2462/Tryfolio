package app.tryfolio.engine

// [0.76] The building blocks behind the country risk (LandRisiko.punkte): starting value and deductions in points, so that the card
// can show what the number consists of. The sum of the building blocks yields the points as long as they do not hit 0 or 100.
object LandRisikoBausteine {
    // key: BASIS, SANKTIONEN_EU, SANKTIONEN_US, REGISTER, KONFLIKT, KRIEG, REISE, STRUKTUR; wert: points (deductions negative)
    class Baustein(val key: String, val wert: Double)

    fun splitApart(f: LandRisiko.Fakten): List<Baustein> {
        if (LandRisiko.pointsOf(f) == null) return emptyList()
        val aus = ArrayList<Baustein>()
        var basis = f.wgi ?: 50.0
        if ((f.konflikt ?: 0) > 0 && f.wgi != null && f.stabilitaet != null) basis = (f.wgi * 6.0 - f.stabilitaet) / 5.0
        aus += Baustein("BASIS", basis)
        LandRisiko.politicalDeductions(f).forEach { aus += Baustein(it.first, -it.second) }
        if (f.strukturen > 0) aus += Baustein("STRUKTUR", -3.0 * f.strukturen.coerceIn(0, 3))
        return aus
    }
}
