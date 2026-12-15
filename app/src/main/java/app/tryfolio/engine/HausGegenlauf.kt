package app.tryfolio.engine

import java.time.LocalDate

// [0.88] Analysehaus gegen den eigenen Bestand: Ein Haus empfiehlt Kaufen und hat im selben oder im folgenden 13F-Quartal seinen
// Bestand deutlich verringert (oder umgekehrt: Verkaufen und deutlich aufgestockt). Reine Rechnung ohne Netz.
//
// Grenzen, die im Text der App stehen muessen: Die 13F-Bestaende grosser Banken enthalten Kundendepots, Fonds der Vermoegensverwaltung,
// Absicherungen und Market-Making. Research ist davon getrennt. Das Ergebnis ist ein Hinweis und kein Beleg.
//
// Regeln:
// - Haltung: Ein Haus zaehlt mit seiner juengsten Einstufung (Kaufen oder Verkaufen, auch bestaetigt). Steht dort Halten, gibt es keine
//   Aussage. Gezaehlt werden die Einstufungen der letzten FENSTER_TAGE Tage, die dieselbe Richtung ohne Unterbrechung tragen.
// - Quartal: Eine Einstufung gilt fuer die Aenderung im Quartal, in dem sie fiel, und fuer die im folgenden. Aenderungen davor zaehlen nicht,
//   ein noch nicht gemeldetes Quartal sagt nichts.
// - Schwelle: mindestens MIN_PROZENT Aenderung der Stueckzahl und mindestens MIN_BETRAG Dollar Aenderung des Werts. Ein Ausstieg ist -100 %,
//   ein neuer Bestand hat keine Prozentzahl. Fehlt der Bestand in beiden Quartalen, gibt es keine Aussage.
// - Splits: Liegt ein Split im Vergleichszeitraum oder sieht die Aenderung nach einem aus, bleibt sie draussen.
object HausGegenlauf {

    const val FENSTER_TAGE = 183
    const val MIN_PROZENT = 20.0
    const val MIN_BETRAG = 10_000_000.0

    private const val TAG = 86_400_000L

    enum class Quelle { EDGAR, GESAMT13F, YAHOO }

    // Aenderung der Stueckzahl eines Hauses in einem 13F-Quartal. stichtag: Ende des Quartals (JJJJ-MM-TT). kurs: Wert je Stueck am Stichtag in
    // Dollar, kursVorher am Stichtag davor (0 = unbekannt).
    data class Aenderung(
        val stichtag: String, val vorher: Double, val nachher: Double, val kurs: Double = 0.0, val kursVorher: Double = 0.0,
        val quelle: Quelle = Quelle.EDGAR,
    ) {
        val prozent: Double? get() = if (vorher > 0.0) (nachher / vorher - 1.0) * 100.0 else null

        // Wert der Aenderung in Dollar, Zukauf positiv; 0 ohne Kurs
        val betrag: Double get() = (nachher - vorher) * kurs
    }

    // Bestand eines Hauses laut einer Quelle: name wie die Quelle ihn nennt (Halter oder Melder).
    data class Bestand(val name: String, val aenderungen: List<Aenderung>)

    // kauft: Das Haus empfiehlt Kaufen (und hat verkleinert). Sonst empfiehlt es Verkaufen (und hat aufgestockt).
    // empfehlung: Einstufung wie bei Yahoo (etwa "Buy"); zeit: Tag der Einstufung; prozent null bei neuem Bestand; betrag in Dollar mit Vorzeichen
    data class Fall(
        val haus: String, val kauft: Boolean, val empfehlung: String, val zeit: Long, val stichtag: String,
        val prozent: Double?, val betrag: Double, val quelle: Quelle,
    ) {
        val ausgestiegen: Boolean get() = kauft && prozent != null && prozent <= -99.95
    }

    // Einstufung als Richtung: +1 Kaufen (auch Outperform, Overweight), -1 Verkaufen, 0 Halten oder unbekannt.
    fun richtung(nach: String): Int {
        val s = Analystenbilanz.stufe(nach) ?: return 0
        return if (s > 0) 1 else if (s < 0) -1 else 0
    }

    // Tag als Epochentag (UTC)
    private fun tag(ms: Long): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(ms, TAG))

    // Letzter Tag des Kalenderquartals, in das der Tag faellt (13F-Stichtage sind Quartalsenden).
    fun quartalsende(tag: LocalDate): LocalDate {
        val m = ((tag.monthValue - 1) / 3 + 1) * 3
        return LocalDate.of(tag.year, m, 1).plusMonths(1).minusDays(1)
    }

    fun quartalsende(ms: Long): LocalDate = quartalsende(tag(ms))

    fun folgendes(ende: LocalDate): LocalDate = quartalsende(ende.plusDays(1))

    // „Q3 2026“ zum Stichtag, null bei unlesbarem Tag
    fun quartalName(stichtag: String): String? {
        val d = runCatching { LocalDate.parse(stichtag.trim()) }.getOrNull() ?: return null
        return "Q" + ((d.monthValue - 1) / 3 + 1) + " " + d.year
    }

    // Eine Einstufung mit Richtung
    class Haltung(val haus: String, val richtung: Int, val einstufungen: List<Analystenbilanz.Urteil>)

    // Haltung je Haus aus den Urteilen: juengste Einstufung bestimmt die Richtung; dazu die Einstufungen im Fenster, die sie ohne Bruch tragen
    // (neueste zuerst). Einstufungen mit unbekannter Stufe werden uebergangen. Ohne Einstufung im Fenster oder bei Halten keine Haltung.
    fun haltungen(urteile: List<Analystenbilanz.Urteil>, jetzt: Long, tage: Int = FENSTER_TAGE): List<Haltung> {
        val ab = jetzt - tage * TAG
        val aus = ArrayList<Haltung>()
        urteile.filter { it.haus.isNotBlank() && it.zeit <= jetzt }.groupBy { it.haus.trim().lowercase() }.values.forEach { liste ->
            val neu = liste.sortedByDescending { it.zeit }.filter { Analystenbilanz.stufe(it.nach) != null }
            val r = neu.firstOrNull()?.let { richtung(it.nach) } ?: return@forEach
            if (r == 0) return@forEach
            val lauf = neu.takeWhile { richtung(it.nach) == r }.filter { it.zeit >= ab }
            if (lauf.isNotEmpty()) aus += Haltung(lauf.first().haus.trim(), r, lauf)
        }
        return aus
    }

    // Split im Vergleichszeitraum (Vorquartal, Stichtag] oder eine Aenderung, die danach aussieht: Die Stueckzahl wechselt um mehr als das
    // 1,8-fache und der Kurs gegenlaeufig, sodass der Wert der Position fast gleich bleibt.
    fun splitVerdacht(a: Aenderung, splits: List<Long>): Boolean {
        val ende = runCatching { LocalDate.parse(a.stichtag) }.getOrNull() ?: return false
        val start = quartalsende(ende.minusMonths(3))
        if (splits.any { val d = tag(it); d > start && d <= ende }) return true
        if (a.vorher <= 0.0 || a.nachher <= 0.0 || a.kurs <= 0.0 || a.kursVorher <= 0.0) return false
        val r = a.nachher / a.vorher
        val p = a.kurs / a.kursVorher
        val wert = r * p
        if (wert !in 0.6..1.5) return false
        return (r >= 1.8 && p <= 0.6) || (r <= 1.0 / 1.8 && p >= 1.0 / 0.6)
    }

    // Reicht die Aenderung gegen die Richtung der Empfehlung? kauft: Verkleinerung, sonst Aufstockung.
    internal fun gegenlauf(a: Aenderung, kauft: Boolean): Boolean {
        if (a.vorher <= 0.0 && a.nachher <= 0.0) return false
        if (a.kurs <= 0.0) return false
        val betrag = a.betrag
        if (kauft) {
            if (betrag > -MIN_BETRAG) return false
            val p = a.prozent ?: return false
            return p <= -MIN_PROZENT + 1e-9
        }
        if (betrag < MIN_BETRAG) return false
        val p = a.prozent
        return p == null || p >= MIN_PROZENT - 1e-9
    }

    // Aenderungen verschiedener Quellen zu einem Haus: je Stichtag eine, EDGAR vor Gesamtbild vor Yahoo.
    fun zusammen(bestaende: List<Aenderung>): List<Aenderung> =
        bestaende.groupBy { it.stichtag }.map { (_, l) -> l.minByOrNull { it.quelle.ordinal }!! }.sortedBy { it.stichtag }

    // Faelle: je Haus mit passendem Bestand hoechstens einer, der mit dem groessten Betrag. gleich entscheidet, ob ein Bestand zu einem Haus gehoert
    // (HausListe.gleich). Sortiert nach Betrag, der groesste zuerst.
    fun faelle(
        urteile: List<Analystenbilanz.Urteil>, bestaende: List<Bestand>, jetzt: Long, splits: List<Long> = emptyList(),
        gleich: (String, String) -> Boolean = HausListe::gleich,
    ): List<Fall> {
        val aus = ArrayList<Fall>()
        for (h in haltungen(urteile, jetzt)) {
            val aenderungen = zusammen(bestaende.filter { gleich(h.haus, it.name) }.flatMap { it.aenderungen })
            if (aenderungen.isEmpty()) continue
            val kauft = h.richtung > 0
            var beste: Fall? = null
            for (u in h.einstufungen) {
                val q = quartalsende(u.zeit)
                val gilt = setOf(q.toString(), folgendes(q).toString())
                for (a in aenderungen) {
                    val stichtag = runCatching { quartalsende(LocalDate.parse(a.stichtag)) }.getOrNull() ?: continue
                    if (stichtag.toString() !in gilt) continue
                    if (splitVerdacht(a, splits) || !gegenlauf(a, kauft)) continue
                    val f = Fall(h.haus, kauft, u.nach.trim(), u.zeit, stichtag.toString(), a.prozent, a.betrag, a.quelle)
                    if (beste == null || kotlin.math.abs(f.betrag) > kotlin.math.abs(beste.betrag)) beste = f
                }
            }
            beste?.let { aus += it }
        }
        return aus.sortedByDescending { kotlin.math.abs(it.betrag) }
    }

    // Summe der gesuchten Stueckzahl eines Hauses in einem Quartal (Quelle EDGAR); zeilen: Zahl aller Zeilen der Tabelle.
    class QuartalSumme(val stichtag: String, val zeilen: Int, val stueck: Double)

    // Kleinstes Verhaeltnis der Zeilenzahlen zweier Meldungen, ab dem sie vergleichbar sind. Eine Meldung mit nur einem Bruchteil der Zeilen des
    // Nachbarquartals ist unvollstaendig (etwa nur ein Teil der Unternehmensgruppe) und taugt nicht zum Vergleich.
    const val MIN_ZEILEN_VERHAELTNIS = 0.5

    // Aenderungen aus aufeinanderfolgenden Quartalen: Das Vorquartal muss das unmittelbar vorangehende Quartalsende sein. kurs liefert den
    // Kurs in Dollar zum Stichtag (0 = unbekannt). Fehlt der Bestand in beiden Quartalen, entsteht keine Aenderung.
    fun aenderungen(quartale: List<QuartalSumme>, kurs: (String) -> Double): List<Aenderung> {
        val nach = quartale.associateBy { it.stichtag }
        return quartale.sortedBy { it.stichtag }.mapNotNull { q ->
            val ende = runCatching { LocalDate.parse(q.stichtag) }.getOrNull() ?: return@mapNotNull null
            val v = nach[quartalsende(ende.minusMonths(3)).toString()] ?: return@mapNotNull null
            if (v.stueck <= 0.0 && q.stueck <= 0.0) return@mapNotNull null
            if (v.zeilen <= 0 || q.zeilen <= 0) return@mapNotNull null
            if (minOf(v.zeilen, q.zeilen).toDouble() / maxOf(v.zeilen, q.zeilen) < MIN_ZEILEN_VERHAELTNIS) return@mapNotNull null
            Aenderung(q.stichtag, v.stueck, q.stueck, kurs(q.stichtag), kurs(v.stichtag), Quelle.EDGAR)
        }
    }

    // Halter einer Liste (Yahoo oder Gesamtbild) mit Aenderung der Stueckzahl in Prozent gegenueber dem Vorquartal: eine Aenderung im Quartal des
    // Stichtags. wert: Wert der Position in Dollar. Null ohne Stueckzahl, Wert oder Angabe.
    fun ausHalter(name: String, stichtag: Long, stueck: Double, wert: Double, prozent: Double?, quelle: Quelle): Bestand? {
        if (prozent == null || !prozent.isFinite() || prozent <= -100.0 || stueck <= 0.0 || wert <= 0.0 || stichtag <= 0L) return null
        val vorher = stueck / (1.0 + prozent / 100.0)
        return Bestand(name, listOf(Aenderung(quartalsende(stichtag).toString(), vorher, stueck, wert / stueck, 0.0, quelle)))
    }

    // Gewicht in der Waage je Zahl der Haeuser auf einer Seite: ein Haus 0,75, zwei 1,0, drei und mehr 1,25.
    fun faktor(anzahl: Int): Double = when {
        anzahl <= 0 -> 0.0
        anzahl == 1 -> 0.75
        anzahl == 2 -> 1.0
        else -> 1.25
    }
}
