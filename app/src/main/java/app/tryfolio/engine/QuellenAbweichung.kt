package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import kotlin.math.abs

// [0.88] Abweichungsmarke: Wer Fundamentaldaten von Financial Modeling Prep oder EODHD mit dem eigenen Schluessel abruft, sieht an einer
// Kennzahl eine kleine Marke, wenn der Wert deutlich vom Wert der SEC (companyfacts, gemeinfrei) abweicht. Verglichen wird nur, was
// wirklich dasselbe ist:
//  - gleiche Periode: Jahr (340 bis 380 Tage) und Quartal (80 bis 100 Tage) nur mit Anfang und Ende der SEC-Meldung, die zum Berichtstag
//    des Anbieters passt (hoechstens 5 Tage Abstand, EODHD nennt den Monatsletzten); Bestandsgroessen am Stichtag. Quartale, die die SEC
//    nur als Zeitraum seit Jahresbeginn meldet (Halbjahr, neun Monate) oder gar nicht (viertes Quartal), haben keinen Partner: keine Marke.
//  - gleiche Einheit: nur wenn die Waehrung des Imports die der SEC-Zahl ist (US-Dollar). Ohne Waehrungsangabe keine Marke.
//  - gleiche Groesse: nur Felder mit eindeutigem XBRL-Begriff (Umsatz, Bruttogewinn, Betriebsergebnis, Nettoergebnis, Bilanzsumme,
//    Eigenkapital, Kasse, operativer Cashflow). EBITDA, Schulden und freier Cashflow rechnet jeder Anbieter anders.
//  - Neufassungen: Die SEC nennt dieselbe Periode in mehreren Meldungen. Es gilt die zuerst eingereichte Fassung (XbrlFassung.ZUERST,
//    wie im Finder). Liegt der Import innerhalb der Schwelle bei einer anderen Fassung derselben Periode, gibt es keine Marke.
// Zu Widerspruch.kt (Sondersituationen eines Unternehmens) gibt es keine Ueberschneidung; geteilt ist nur die Schreibweise der
// reinen Rechnung ohne Netz. Texte stehen in i18n/Basis0712Texte.kt.
object QuellenAbweichung {

    // Ab dieser Abweichung in Prozent des SEC-Werts zeigt die Kennzahl die Marke
    const val SCHWELLE = 5.0

    // Hoechstabstand zwischen Berichtstag des Anbieters und Ende der SEC-Periode
    const val TAGE = 5L

    val FASSUNG = XbrlFassung.Regel.ZUERST

    enum class Art { FLUSS, BESTAND }

    // Feld der Importe (ImportFundamental.FELDER) mit den XBRL-Begriffen, in der Reihenfolge ihres Vorrangs
    class Feld(val schluessel: String, val art: Art, val begriffe: List<String>)

    val FELDER = listOf(
        Feld("umsatz", Art.FLUSS, listOf("Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RevenueFromContractWithCustomerIncludingAssessedTax", "SalesRevenueNet", "SalesRevenueGoodsNet")),
        Feld("brutto", Art.FLUSS, listOf("GrossProfit")),
        Feld("betrieb", Art.FLUSS, listOf("OperatingIncomeLoss")),
        Feld("gewinn", Art.FLUSS, listOf("NetIncomeLoss", "ProfitLoss")),
        Feld("cfbetrieb", Art.FLUSS, listOf("NetCashProvidedByUsedInOperatingActivities")),
        Feld("aktiva", Art.BESTAND, listOf("Assets")),
        Feld("eigenkapital", Art.BESTAND, listOf("StockholdersEquity")),
        Feld("kasse", Art.BESTAND, listOf("CashAndCashEquivalentsAtCarryingValue")),
    )

    // [0.90] Alle Begriffe, die dieser Leser aus den companyfacts braucht (FaktenFilter)
    val BEGRIFFE: Set<String> = FELDER.flatMap { it.begriffe }.toSet()

    // Ein Wert der SEC mit Periode und Meldung (FaktQuelle: Formular, Anfang, Ende, Einreichungstag, Nummer)
    class SecWert(val feld: String, val wert: Double, val einheit: String, val q: FaktQuelle)

    // Ergebnis: eigener Wert und SEC-Wert derselben Periode. prozent: Abstand zum SEC-Wert (positiv: Import hoeher). neugefasst: die SEC
    // nennt diese Periode in einer spaeteren Meldung mit anderem Wert (der Import weicht auch von dieser ab).
    class Abweichung(
        val feld: String, val ende: Long, val jahr: Boolean, val eigen: Double, val sec: Double, val prozent: Double,
        val einheit: String, val anbieter: String, val q: FaktQuelle, val neugefasst: Boolean,
    )

    // Kommt der Import von einem der Anbieter mit eigenem Schluessel? Der Name stammt aus ImportFundamental (Adapter oder Export).
    fun anbieterMitSchluessel(quelle: String): Boolean {
        val n = quelle.lowercase()
        return "fmp" in n || "financial modeling" in n || "eodhd" in n
    }

    // Die Abweichung, die zur Zeile der Seite gehoert: gleiches Feld, gleiche Periodenart, Berichtstag nah am Ende der Periode, und der
    // angezeigte Wert ist der Wert des Imports (die Seite gleicht Jahreswerte teils mit den Jahresabschluessen ab; dann steht dort
    // eine andere Zahl und die Marke entfaellt). endeTag: Tage seit 1970.
    fun fuerAnzeige(liste: List<Abweichung>, feld: String, jahr: Boolean, endeTag: Long, angezeigt: Double): Abweichung? =
        liste.firstOrNull { it.feld == feld && it.jahr == jahr && abs(it.ende - endeTag) <= TAGE && gleich(it.eigen, angezeigt) }

    private fun gleich(a: Double, b: Double): Boolean = abs(a - b) <= 0.005 * maxOf(abs(a), abs(b))

    fun prozent(eigen: Double, sec: Double): Double? = if (sec == 0.0 || !sec.isFinite() || !eigen.isFinite()) null else (eigen - sec) / abs(sec) * 100.0

    // Gehoert der SEC-Wert zur Periode des Imports? Fluss: Dauer passend zu Jahr oder Quartal und Ende nah am Berichtstag;
    // Bestand: Stichtag nah am Berichtstag.
    fun passt(feld: Feld, w: SecWert, ende: Long, jahr: Boolean): Boolean {
        if (abs(w.q.ende - ende) > TAGE) return false
        return when (feld.art) {
            Art.BESTAND -> w.q.beginn == null
            Art.FLUSS -> {
                val b = w.q.beginn ?: return false
                val tage = w.q.ende - b
                if (jahr) tage in 340L..380L else tage in 80L..100L
            }
        }
    }

    // Alle Abweichungen ueber der Schwelle: je Feld die juengste Periode von Jahr und Quartal, zu der die SEC einen Partner hat.
    fun vergleichen(fund: ImportFundamental.Fund, sec: List<SecWert>, schwelle: Double = SCHWELLE): List<Abweichung> {
        val einheit = fund.waehrung.trim().uppercase()
        if (einheit.isEmpty() || !anbieterMitSchluessel(fund.quelle)) return emptyList()
        val aus = ArrayList<Abweichung>()
        for (f in FELDER) {
            val werte = sec.filter { it.feld == f.schluessel && it.einheit.equals(einheit, ignoreCase = true) }
            if (werte.isEmpty()) continue
            for (jahr in listOf(true, false)) {
                val perioden = fund.perioden.filter { it.jahr == jahr && it.w.containsKey(f.schluessel) }.sortedByDescending { it.ende }
                for (p in perioden) {
                    val eigen = p.w[f.schluessel]?.takeIf { it.isFinite() } ?: continue
                    val partner = werte.filter { passt(f, it, p.ende, jahr) }
                    if (partner.isEmpty()) continue
                    val treffer = pruefen(f, partner, p.ende, jahr, eigen, einheit, fund.quelle, schwelle)
                    // Die juengste Periode mit Partner entscheidet; ist sie in Ordnung, steht keine Marke
                    if (treffer != null) aus += treffer
                    break
                }
            }
        }
        return aus
    }

    // Eine Periode: je Periode (Anfang, Ende) gilt die zuerst eingereichte Fassung (FASSUNG); gewaehlt wird die Periode, deren Ende dem
    // Berichtstag am naechsten liegt
    private fun pruefen(f: Feld, partner: List<SecWert>, ende: Long, jahr: Boolean, eigen: Double, einheit: String, anbieter: String, schwelle: Double): Abweichung? {
        val ersten = XbrlFassung.je(partner, FASSUNG, { it.q.beginn to it.q.ende }) { it.q.eingereicht }
        val erste = ersten.values.minByOrNull { abs(it.q.ende - ende) } ?: return null
        val alle = partner.filter { it.q.beginn == erste.q.beginn && it.q.ende == erste.q.ende }.map { it.wert }.distinct()
        // Der Import kommt an eine der gemeldeten Fassungen heran: keine Marke
        if (alle.any { w -> prozent(eigen, w)?.let { abs(it) <= schwelle + 1e-9 } == true }) return null
        val p = prozent(eigen, erste.wert) ?: return null
        return Abweichung(f.schluessel, erste.q.ende, jahr, eigen, erste.wert, p, einheit, anbieter, erste.q, neugefasst = alle.size > 1)
    }

    // ------------------------------------------------------------ SEC-Daten lesen

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun tag(s: String?): Long? = s?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() }

    // Die Werte der companyfacts (us-gaap, US-Dollar) zu den Feldern oben aus Jahres- und Quartalsberichten (Formular 10-K und 10-Q mit
    // Berichtigungen). Jeder Eintrag traegt seine Meldung. Fehlt der Begriff, fehlt das Feld; was nicht lesbar ist, bleibt weg.
    fun secLesen(text: String): List<SecWert> {
        val gaap = ((runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject)?.get("facts") as? JsonObject)?.get("us-gaap") as? JsonObject
            ?: return emptyList()
        val aus = ArrayList<SecWert>()
        for (f in FELDER) {
            // Begriffe mit Vorrang fuellen die Perioden zuerst; ein spaeterer Begriff liefert nur Perioden, die der erste nicht kennt
            // (der Umsatz wechselt den Begriff, ohne Vorrang entstuende Doppelzaehlung)
            val belegt = HashSet<Pair<Long?, Long>>()
            for (begriff in f.begriffe) {
                val einheiten = (gaap[begriff] as? JsonObject)?.get("units") as? JsonObject ?: continue
                val neu = HashSet<Pair<Long?, Long>>()
                for (e in (einheiten["USD"] as? JsonArray).orEmpty()) {
                    val o = e as? JsonObject ?: continue
                    val form = (o["form"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (!form.startsWith("10-")) continue
                    val wert = (o["val"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                    val ende = tag((o["end"] as? JsonPrimitive)?.contentOrNull) ?: continue
                    val start = tag((o["start"] as? JsonPrimitive)?.contentOrNull)
                    val filed = tag((o["filed"] as? JsonPrimitive)?.contentOrNull) ?: continue
                    val accn = (o["accn"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val q = FaktQuelle.aus(form, start, ende, filed, accn) ?: continue
                    val periode = start to ende
                    if (periode in belegt) continue
                    neu += periode
                    aus += SecWert(f.schluessel, wert, "USD", q)
                }
                belegt += neu
            }
        }
        return aus
    }
}
