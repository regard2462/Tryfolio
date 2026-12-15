package app.tryfolio.engine

// Runde 16, 1802: Zweite Plausibilitaetspruefung der Je-Aktie-Zahlen, unabhaengig von Schaetzungen. Gewinn je Aktie mal Aktienzahl
// muss zum gemeldeten Nettogewinn passen, Buchwert je Aktie mal Aktienzahl zum Eigenkapital. Weicht eine der beiden Summen um mehr
// als den Faktor 2 ab, sind die Je-Aktie-Werte der Quelle unbrauchbar (Aktiensplit nicht beruecksichtigt, andere Einheit). Reine
// Rechnung, ohne Netz testbar.
object Runde16 {
    const val FAKTOR = 2.0

    class Ergebnis(
        val unbrauchbar: Boolean,
        // Aktienzahl, mit der geprueft wurde (Boersenwert durch Kurs, sonst gemeldete Aktienzahl); null ohne Pruefung
        val aktien: Double?,
        // KGV und KBV aus den Gesamtgroessen (Boersenwert durch Nettogewinn bzw. Eigenkapital); null, wenn nicht rechenbar
        val kgv: Double?,
        val kbv: Double?,
    )

    private val KEINE = Ergebnis(false, null, null, null)

    private fun pos(x: Double?): Boolean = x != null && x.isFinite() && x > 0.0

    private fun passt(a: Double, b: Double): Boolean = a / b in (1.0 / FAKTOR)..FAKTOR

    // Kurs in der Hauptwaehrung: Pence (GBp, GBX) und Cent (ZAc) auf Pfund bzw. Rand umrechnen, damit Kurs und Boersenwert zusammenpassen
    fun hauptwaehrung(w: String): String = when (w) { "GBp", "GBX" -> "GBP"; "ZAc", "ZAC" -> "ZAR"; "ILA" -> "ILS"; else -> w }

    fun kursInHauptwaehrung(kurs: Double, waehrung: String?): Double = when (waehrung) {
        "GBp", "GBX", "ZAc", "ZAC", "ILA" -> kurs / 100.0
        else -> kurs
    }

    // eps, buchwert: je Aktie; nettogewinn: Gewinn der letzten zwoelf Monate (sonst letztes Geschaeftsjahr); eigenkapital: letzte Bilanz.
    // Alle Betraege in der Berichtswaehrung. waehrungGleich: Handels- und Berichtswaehrung sind dieselbe (sonst keine Pruefung, etwa
    // bei Hinterlegungsscheinen). Verlust und negatives Eigenkapital werden nicht geprueft.
    fun pruefen(
        eps: Double, buchwert: Double, kurs: Double, boersenwert: Double, aktien: Double,
        nettogewinn: Double, eigenkapital: Double, waehrungGleich: Boolean,
        // KGV und KBV aus den Gesamtgroessen nur, wenn der Boersenwert aus dem laufenden Kursabruf stammt, den die Seite
        // ebenfalls zeigt; ein gemerkter oder fehlender Boersenwert liefert kein KGV (Michelin: 3,15 aus falschem Boersenwert)
        kgvRechnen: Boolean = true,
    ): Ergebnis {
        if (!waehrungGleich) return KEINE
        val implizit = if (pos(kurs) && pos(boersenwert)) boersenwert / kurs else null
        val s = implizit ?: aktien.takeIf { pos(it) } ?: return KEINE
        val epsFalsch = pos(eps) && pos(nettogewinn) && !passt(eps * s, nettogewinn)
        val buchFalsch = pos(buchwert) && pos(eigenkapital) && !passt(buchwert * s, eigenkapital)
        if (!epsFalsch && !buchFalsch) return Ergebnis(false, s, null, null)
        // Der Boersenwert ist brauchbar, wenn er zur gemeldeten Aktienzahl passt (oder keine vorliegt)
        val boersenwertOk = kgvRechnen && pos(boersenwert) && (!pos(aktien) || implizit == null || passt(implizit, aktien))
        val kgv = if (boersenwertOk && pos(nettogewinn)) boersenwert / nettogewinn else null
        val kbv = if (boersenwertOk && pos(eigenkapital)) boersenwert / eigenkapital else null
        return Ergebnis(true, s, kgv, kbv)
    }

    // Die Ausschuettung (Dividende je Aktie mal Aktienzahl) ist durch die Gesamtgroessen belegt, wenn sie den Nettogewinn nicht uebersteigt
    fun ausschuettungBelegt(dividendeJeAktie: Double, aktien: Double?, nettogewinn: Double): Boolean =
        pos(aktien) && pos(nettogewinn) && dividendeJeAktie.isFinite() && dividendeJeAktie * aktien!! <= nettogewinn
}
