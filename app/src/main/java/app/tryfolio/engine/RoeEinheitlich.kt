package app.tryfolio.engine

// [3011] Eine Berechnung der Eigenkapitalrendite (ROE) fuer die ganze App: Jahresgewinn des letzten Geschaeftsjahrs durch das
// Eigenkapital der letzten Jahresbilanz (in Prozent), dieselbe Rechnung wie die DuPont-Zerlegung (Nettomarge x Kapitalumschlag x
// Finanzhebel). Die Rendite der letzten zwoelf Monate der Datenquelle dient nur als Rueckfall, wenn kein Abschluss vorliegt oder das
// Eigenkapital nicht positiv ist. Reine Rechnung ohne Netz.
object RoeEinheitlich {

    // Prozent oder null ohne brauchbaren Abschluss.
    fun ausAbschluss(jahresgewinn: Double, eigenkapital: Double): Double? {
        if (!jahresgewinn.isFinite() || !eigenkapital.isFinite() || eigenkapital <= 0.0) return null
        if (jahresgewinn == 0.0) return null
        return (jahresgewinn / eigenkapital * 100.0).takeIf { it.isFinite() }
    }

    // Abschlusswert, sonst der Rueckfall der Quelle (Prozent, 0 heisst keine Angabe).
    // Weicht der Abschlusswert um mehr als das Zehnfache oder im Vorzeichen von der Rendite der Quelle ab, liegen Gewinn und
    // Eigenkapital vermutlich in verschiedenen Waehrungen (Hinterlegungsscheine): dann gilt die Rendite der Quelle.
    fun prozent(jahresgewinn: Double, eigenkapital: Double, rueckfallProzent: Double): Double {
        val a = ausAbschluss(jahresgewinn, eigenkapital) ?: return rueckfallProzent
        if (rueckfallProzent != 0.0 && rueckfallProzent.isFinite()) {
            val q = a / rueckfallProzent
            if (q < 0.1 || q > 10.0) return rueckfallProzent
        }
        return a
    }
}
