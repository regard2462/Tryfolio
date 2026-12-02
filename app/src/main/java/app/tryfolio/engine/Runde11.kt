package app.tryfolio.engine

// Runde 11: Erholung nach einem Netzausfall, abgeschaltete Quellen sichtbar, Einstiegskurse nach Splits. Reine Rechnung, ohne Netz testbar.
object Runde11 {

    // ------------------------------------------------------------ Wechselkurse (2548, 2549)

    // Mindestabstand zwischen zwei Abrufen der Wechselkurse, solange der Kurs einer gebrauchten Waehrung fehlt (Dauerbetrieb
    // bleibt bei einem Abruf je Stunde, sobald alle da sind).
    const val FX_LUECKE_MS = 60_000L
    const val FX_FEHLT_MS = 600_000L
    const val FX_FRISCH_MS = 3_600_000L

    // Muss der Wechselkurs neu geholt werden? Der Dollar gehoert immer dazu (Gold, Devisenpaare, US-Aktien rechnen damit); dazu
    // jede Waehrung, die ein Kurs der App gerade vermisst hat (fehlt). Vorher galt jede Tabelle mit mehr als einem Eintrag
    // als vollstaendig: Fehlte der Dollar, blieben alle Kurse in Dollar eine Stunde lang ohne Umrechnung und damit weg.
    fun fxNeuHolen(fx: Map<String, Double>, fehlt: Set<String>, letzterErfolg: Long, letzterVersuch: Long, jetzt: Long): Boolean {
        // Fehlt der Dollar, geht es nach einer Minute wieder los; fehlt nur eine seltene Waehrung, nach zehn Minuten
        if ("USD" !in fx) return jetzt - letzterVersuch >= FX_LUECKE_MS || jetzt < letzterVersuch
        if (fehlt.any { it != "EUR" && it !in fx }) return jetzt - letzterVersuch >= FX_FEHLT_MS || jetzt < letzterVersuch
        return fx.size <= 1 || jetzt - letzterErfolg >= FX_FRISCH_MS || jetzt < letzterErfolg
    }

    // Gilt die Tabelle als vollstaendig genug, um den Zeitpunkt des Erfolgs zu merken?
    fun fxVollstaendig(fx: Map<String, Double>): Boolean = "USD" in fx && fx.size > 1

    // ------------------------------------------------------------ Netzrueckkehr (2548)

    // Entscheidet, ob eine Meldung "Netz ist da" einen Abruf ausloesen soll: nur nach einem Ausfall (verloren gemeldet, Waechter
    // oder Fehlerstand) und hoechstens alle drei Sekunden, damit ein Wackeln des Netzes keine Abrufwelle macht.
    class Rueckkehr(private val abstandMs: Long = 3_000L) {
        @Volatile private var ausfall = false
        @Volatile private var zuletzt = 0L

        fun verloren() { ausfall = true }

        val imAusfall: Boolean get() = ausfall

        // true: jetzt handeln (Verbindungen erneuern, Fehlerzustaende zuruecksetzen, Abruf anstossen)
        @Synchronized fun melden(jetzt: Long, fehlerstand: Boolean): Boolean {
            if (!ausfall && !fehlerstand) return false
            if (jetzt - zuletzt in 0 until abstandMs) return false
            zuletzt = jetzt
            ausfall = false
            return true
        }
    }

    // ------------------------------------------------------------ Datenquellen (2550, Teil 3)

    // Welche abgeschalteten Quellen betreffen die Seite eines Werts? typ: Name des AssetType.
    // gemerkt: Der Kurs der Seite stammt aus dem Speicher, nicht aus dieser Sitzung.
    fun betroffeneQuellen(typ: String, gemerkt: Boolean, erlaubt: (String) -> Boolean): List<String> {
        val aus = ArrayList<String>()
        if (typ == "CRYPTO" && !erlaubt(Quellenrang.Q.KRAKEN)) aus += Quellenrang.Q.KRAKEN
        if (typ == "CURRENCY" && !erlaubt(Quellenrang.Q.EZB)) aus += Quellenrang.Q.EZB
        if (gemerkt && !erlaubt(Quellenrang.Q.YAHOO)) aus += Quellenrang.Q.YAHOO
        return aus
    }

    // Erste Stufe der Rangfolge, die gefragt wird, und die Zahl der weiteren gefragten Stufen. Abgeschaltete Quellen zaehlen nicht.
    fun hauptUndRest(stufen: List<String>, erlaubt: (String) -> Boolean): Pair<String?, Int> {
        val an = stufen.filter(erlaubt)
        return an.firstOrNull() to maxOf(0, an.size - 1)
    }

    // ------------------------------------------------------------ Einstiegskurse (2518)

    // Ein Abstand von mehr als 95 Prozent unter dem Einstieg bei Werten, die Insider gekauft haben, ist fast immer ein Split, den die
    // Kurse nicht abbilden. Solche Zeilen stehen nicht in der Rangliste, sondern gekennzeichnet darunter.
    const val NICHT_VERGLEICHBAR = -0.95

    fun nichtVergleichbar(abstand: Double): Boolean = !abstand.isFinite() || abstand <= NICHT_VERGLEICHBAR

    // Ist fuer das Kuerzel ein Aktiensplit belegt? Nur dann darf die Zeile „Aktiensplit“ nennen; sonst bleibt sie neutral.
    fun splitBelegt(symbol: String): Boolean = SplitFaktoren.bekannt(symbol) && SplitFaktoren.zwischen(symbol, 0L) != 1.0

    class Aufteilung(val rangliste: List<CopyUebersicht.Abschlag>, val nichtVergleichbar: List<CopyUebersicht.Abschlag>)

    fun aufteilen(l: List<CopyUebersicht.Abschlag>): Aufteilung {
        val (aus, ein) = l.partition { nichtVergleichbar(it.abstand) || it.ungeprueft }
        return Aufteilung(ein, aus)
    }
}
