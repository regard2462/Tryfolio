package app.tryfolio.engine

// Runde 14, Teil z: Absturz im Backtest, unplausible Kennzahlen auch aus gemerkten Abrufen und Kleinigkeiten der Nachtests.
// Reine Rechnung, ohne Netz testbar.
object Runde14z {

    // ------------------------------------------------------------ Liste mit gewaehltem Index (1757)

    // Gewaehlter Eintrag einer Liste mit anzahl Eintraegen: immer ein gueltiger Index, bei leerer Liste 0.
    fun gueltigerIndex(gewaehlt: Int, anzahl: Int): Int = gewaehlt.coerceIn(0, (anzahl - 1).coerceAtLeast(0))

    // Nach "Mischung entfernen" ist die erste Mischung aktiv (null, wenn keine mehr da ist: dann 0).
    fun nachEntfernen(anzahlNachher: Int): Int = gueltigerIndex(0, anzahlNachher)

    // Ein im Hintergrund gerechnetes Ergebnis gilt nur, solange es zu genau so vielen Eintraegen gehoert, wie jetzt angezeigt werden.
    fun ergebnisPasst(ergebnisZahl: Int, eintraege: Int): Boolean = ergebnisZahl == eintraege

    // Gemerkte Stelle einer Auswahl in einer Punktreihe der Laenge anzahl: gilt nur, wenn sie noch in der Reihe liegt; sonst der Punkt
    // mit dem kleinsten abstand (etwa zum Kurs), ohne Punkte 0.
    fun stelle(gemerkt: Int?, anzahl: Int, abstand: (Int) -> Double): Int =
        gemerkt?.takeIf { it in 0 until anzahl } ?: (0 until anzahl).minByOrNull(abstand) ?: 0

    // ------------------------------------------------------------ Blasen ohne Platz fuer den Namen (1754)

    // Nummern fuer die Blasen, deren Name im Bild keinen Platz fand: je Position in der Reihenfolge von positionen (groesste zuerst) 1, 2, ...
    fun nummern(positionen: List<Int>, platziert: Set<Int>): Map<Int, Int> {
        val aus = LinkedHashMap<Int, Int>()
        for (p in positionen) if (p !in platziert) aus[p] = aus.size + 1
        return aus
    }

    // ------------------------------------------------------------ Datum in Namen (1753)

    private val MONAT = Regex("""(\d{1,2}\.) (?=(?:Jan|Feb|Mär|Mrz|Mar|Apr|Mai|May|Jun|Jul|Aug|Sep|Okt|Oct|Nov|Dez|Dec)[a-zäöü]*\.?(?![A-Za-zäöü]))""")

    // Tag und Monat bleiben zusammen ("04. Dez."): ein geschuetztes Leerzeichen dazwischen, damit eine Zeile nicht dazwischen umbricht.
    fun datumZusammen(text: String): String = if (text.indexOf('.') < 0) text else MONAT.replace(text, "$1 ")

    // ------------------------------------------------------------ Datenstand (1706)

    // Eine gehaltene Vergleichslinie (Boerse zu) bekommt erst ab dieser Dauer einen Hinweis
    const val HALTE_MIN_MS = 20 * 60_000L

    // ------------------------------------------------------------ Banken im Aktienfinder (1702)

    // Banken und Versicherer bewertet man nach dem Kurs-Buchwert-Verhaeltnis: es steht in der Zeile, auch wenn es nicht zu den drei
    // staerksten Gruenden gehoert.
    fun kbvImmerNennen(branche: String, schonDrin: Boolean): Boolean = !schonDrin && Bewertungsblick.bilanzgeschaeft(branche)

    // ------------------------------------------------------------ Belege der Einflussverzeichnisse (1755)

    // Verstaendlicher Text fuer die Beleg-Zeilen der Handlisten (Engpass, Spannungsgebiet, Klima); null bei jedem anderen Beleg.
    fun listenBeleg(beleg: String, deutsch: Boolean): String? = when {
        beleg.startsWith("Handliste der Route") ->
            if (deutsch) "Auf der Liste der Werte, die an dieser Route hängen (IWF PortWatch)" else "On the list of stocks that depend on this route (IMF PortWatch)"
        beleg.startsWith("Handliste der Region") ->
            if (deutsch) "Auf der Liste der Werte, die von Spannungen in dieser Region betroffen sind (GDELT)" else "On the list of stocks exposed to tensions in this region (GDELT)"
        beleg.startsWith("Handliste Agrarwerte") ->
            if (deutsch) "Agrarwert, reagiert auf El Niño und La Niña (NOAA)" else "Agricultural stock, reacts to El Niño and La Niña (NOAA)"
        else -> null
    }

    // ------------------------------------------------------------ Unplausible Kennzahlen (1750)

    // Erwarteter Gewinn je Aktie aus der ersten brauchbaren Quelle: Yahoo-Wert, Analystenschaetzung des laufenden und des naechsten
    // Jahres, Wert aus der Sammelabfrage, sonst Kurs geteilt durch das erwartete KGV. null, wenn keine da ist.
    fun erwartetEps(vararg quellen: Double?, kurs: Double? = null, kgvErwartet: Double? = null): Double? {
        for (q in quellen) if (q != null && q.isFinite() && q > 0.0) return q
        if (kurs != null && kgvErwartet != null && kurs.isFinite() && kgvErwartet.isFinite() && kurs > 0.0 && kgvErwartet > 0.0) return kurs / kgvErwartet
        return null
    }

    // Dieselbe Regel wie im Aktienfinder (Runde13b): Gewinn der letzten zwoelf Monate mehr als 2,4 mal ueber der Erwartung und KGV unter 5.
    // Fehlt die Erwartung, laesst sich nichts pruefen (false).
    fun gewinnUnbrauchbar(epsLetzte: Double?, epsErwartet: Double?, kgv: Double?): Boolean =
        Runde13b.trailingUnbrauchbar(epsLetzte?.takeIf { it > 0.0 }, epsErwartet, kgv)
}
