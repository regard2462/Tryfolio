package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max

// [0.83] Kapitalverwendung und Schuldenfaelligkeiten aus den XBRL-Angaben der SEC (companyfacts). [0.86] Neben us-gaap mit
// Jahresbericht 10-K auch ifrs-full mit 20-F und 40-F (Kernfelder, in der Berichtswaehrung der Firma); Schuldenfaelligkeiten gibt
// es nur mit us-gaap. Reine Rechnung ohne Netz. Nichts wird geschaetzt: fehlt eine Angabe, fehlt die Zeile.
//  1. Aktienzahl (verwaessert) mit Veraenderung zum Vorjahr, Rueckkaeufe, Aktienverguetung (Anteil am Umsatz), Free Cashflow nach
//     Aktienverguetung
//  2. Schulden, die in den naechsten fuenf Jahren faellig sind, gegen Kasse und Free Cashflow
// Regeln der Rechnung (an Apple, NVIDIA und AT&T geprueft, siehe Fassung083KapitalTest):
//  - Jahreswerte sind Geschaeftsjahre aus dem Jahresbericht (340 bis 380 Tage), je Stichtag zaehlt die zuletzt eingereichte Meldung
//    (XbrlFassung, ZULETZT).
//  - Die Aktienzahl wird nie ueber verschiedene Meldungen hinweg verglichen: Aktienteilungen werden rueckwirkend umgerechnet, aber
//    nur in Meldungen nach der Teilung (NVIDIA: 2,535 Mrd. im Jahr 2022, 25,07 Mrd. im Jahr 2023). Die Veraenderung eines Jahres
//    steht darum immer in der juengsten Meldung, die beide Jahre enthaelt, und der Verlauf ist die Kette dieser Schritte.
//  - Von mehreren Begriffen fuer dieselbe Groesse gilt je Stichtag der Begriff mit dem juengsten Stichtag; die anderen fuellen nur
//    Jahre, die er nicht hat (alte Begriffe enden irgendwann, die Reihe bleibt ohne Luecke).
//  - Die Faelligkeiten kommen aus einer Meldung und einem Stichtag, nur wenn das der letzte Jahresabschluss ist; ein fehlender
//    Posten ist keine Null. Kasse und Free Cashflow gehoeren zum selben Stichtag.
object Kapitalverwendung {

    // ------------------------------------------------------------ Begriffe

    const val AKTIEN = "WeightedAverageNumberOfDilutedSharesOutstanding"
    val RUECKKAUF = listOf("PaymentsForRepurchaseOfCommonStock", "PaymentsForRepurchaseOfEquity")
    val VERGUETUNG = listOf("ShareBasedCompensation", "AllocatedShareBasedCompensationExpense")
    val UMSATZ = listOf(
        "Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RevenueFromContractWithCustomerIncludingAssessedTax", "SalesRevenueNet",
    )
    const val BETRIEB = "NetCashProvidedByUsedInOperatingActivities"
    val INVESTITION = listOf("PaymentsToAcquirePropertyPlantAndEquipment", "PaymentsToAcquireProductiveAssets")
    const val KASSE = "CashAndCashEquivalentsAtCarryingValue"
    val ANLAGEN = listOf("MarketableSecuritiesCurrent", "ShortTermInvestments")
    private const val P = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
    val FAELLIG = listOf("${P}InNextTwelveMonths", "${P}InYearTwo", "${P}InYearThree", "${P}InYearFour", "${P}InYearFive")
    const val DANACH = "${P}AfterYearFive"

    val ALLE: List<String> = listOf(AKTIEN, BETRIEB, KASSE, DANACH) + RUECKKAUF + VERGUETUNG + UMSATZ + INVESTITION + ANLAGEN + FAELLIG

    // Ein Wert aus den companyfacts. beginn fehlt bei Bestandsgroessen (Stichtag), konto ist die Nummer der Meldung.
    class Punkt(val beginn: String, val ende: String, val wert: Double, val form: String, val eingang: String, val konto: String)

    // ------------------------------------------------------------ Ergebnis

    // Ein Geschaeftsjahr; null, wo die Angabe fehlt. aktien: verwaessert, auf die Teilungen der juengsten Meldung umgerechnet.
    // aktienPct: Veraenderung zum Vorjahr in Prozent. verguetungAnteil: Prozent vom Umsatz. fcf: operativer Cashflow minus Investitionen.
    data class Jahr(
        val ende: String, val aktien: Double? = null, val aktienPct: Double? = null, val rueckkauf: Double? = null,
        val verguetung: Double? = null, val verguetungAnteil: Double? = null, val fcf: Double? = null, val fcfNachVerguetung: Double? = null,
        // Einreichung je Groesse (aktien, rueckkauf, verguetung, betrieb, invest, umsatz)
        val quellen: Map<String, FaktQuelle> = emptyMap(),
    ) {
        val leer: Boolean get() = listOf(aktien, rueckkauf, verguetung, fcf).all { it == null }
    }

    // Satz zur Kapitalverwendung: Aktienzahl ueber jahreAktien Geschaeftsjahre, Rueckkaeufe im Schnitt je Jahr ueber jahreRueck
    // (ohne Rueckkaeufe oder mit einer Luecke im Zeitraum null)
    data class Satz(val jahreAktien: Int, val aktienPct: Double?, val jahreRueck: Int, val rueckkaufSchnitt: Double?)

    // Faellig in den fuenf Jahren nach dem Stichtag (jahre[0] binnen zwoelf Monaten), danach der Rest. kasse: Kasse samt kurzfristigen
    // Anlagen am Stichtag, fcf: Free Cashflow des Jahres, das an diesem Stichtag endet.
    data class Faelligkeit(
        val ende: String, val jahre: List<Double>, val danach: Double?, val kasse: Double?, val fcf: Double?, val quelle: FaktQuelle? = null,
    ) {
        val summe: Double get() = jahre.sum()
        val faellig2: Double get() = jahre[0] + jahre[1]
        val mittel: Double? get() = if (kasse != null && fcf != null) kasse + fcf else null

        // Kasse plus ein Jahr Free Cashflow geteilt durch das, was in zwei Jahren faellig ist; null ohne Kasse, ohne Free Cashflow
        // oder wenn nichts faellig ist. Reichen die Mittel nicht (auch bei negativem Free Cashflow), ist es 0 oder darunter, also 0.
        val deckung: Double? get() = mittel?.takeIf { faellig2 > 0.0 }?.let { max(0.0, it / faellig2) }
    }

    // waehrung: Berichtswaehrung der Betraege (US-Dollar bei den meisten Firmen); standard: Rechnungslegung der Zahlen; cik: Kennung
    // der Firma fuer den Link auf die Einreichung.
    data class Ergebnis(
        val jahre: List<Jahr>, val satz: Satz?, val faelligkeit: Faelligkeit?,
        val waehrung: String = "USD", val standard: Rechnungslegung.Standard = Rechnungslegung.Standard.US_GAAP, val cik: String = "",
    ) {
        // Stichtag des juengsten Geschaeftsjahrs
        val ende: String get() = (jahre.map { it.ende } + listOfNotNull(faelligkeit?.ende)).maxOrNull().orEmpty()
    }

    // ------------------------------------------------------------ Lesen der companyfacts

    private val json = Json { ignoreUnknownKeys = true }

    private fun punkt(e: kotlinx.serialization.json.JsonElement): Punkt? {
        val o = e as? JsonObject ?: return null
        val form = (o["form"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (!XbrlFassung.jahresFormular(form)) return null
        val wert = (o["val"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val ende = (o["end"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.length >= 10 } ?: return null
        return Punkt(
            (o["start"] as? JsonPrimitive)?.contentOrNull.orEmpty(), ende, wert, form,
            (o["filed"] as? JsonPrimitive)?.contentOrNull.orEmpty(), (o["accn"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }

    // [0.86] Begriffe der IFRS-Taxonomie (ifrs-full), die in der Rechnung unter dem gleichwertigen us-gaap-Begriff stehen. Je Ziel gilt der
    // erste Begriff mit Daten. Fuer Rueckzahlungen nach Jahren gibt es in IFRS keine einfachen Begriffe: keine Faelligkeiten.
    val IFRS_ALS: List<Pair<String, String>> = listOf(
        "AdjustedWeightedAverageShares" to AKTIEN, "WeightedAverageShares" to AKTIEN,
        "CashFlowsFromUsedInOperatingActivities" to BETRIEB, "CashFlowsFromUsedInOperatingActivitiesContinuingOperations" to BETRIEB,
        "CashAndCashEquivalents" to KASSE,
        "PaymentsToAcquireOrRedeemEntitysShares" to "PaymentsForRepurchaseOfCommonStock", "PurchaseOfTreasuryShares" to "PaymentsForRepurchaseOfEquity",
        "AdjustmentsForSharebasedPayments" to "ShareBasedCompensation",
        "ExpenseFromSharebasedPaymentTransactionsWithEmployees" to "AllocatedShareBasedCompensationExpense",
        "Revenue" to "Revenues", "RevenueFromContractsWithCustomers" to "RevenueFromContractWithCustomerExcludingAssessedTax",
        "PurchaseOfPropertyPlantAndEquipmentClassifiedAsInvestingActivities" to "PaymentsToAcquirePropertyPlantAndEquipment",
        "PurchaseOfPropertyPlantAndEquipment" to "PaymentsToAcquireProductiveAssets",
    )

    // [0.90] Alle Begriffe, die dieser Leser aus den companyfacts braucht (FaktenFilter)
    val BEGRIFFE: Set<String> = (ALLE + IFRS_ALS.map { it.first }).toSet()

    // Ergebnis des Lesens: Werte je Begriff (bei IFRS unter dem gleichwertigen us-gaap-Namen), Rechnungslegung und Berichtswaehrung
    class Gelesen(val punkte: Map<String, List<Punkt>>, val standard: Rechnungslegung.Standard, val waehrung: String)

    private val GELD = Regex("^[A-Z]{3}$")

    // Waehrung der Betraege: die Geldeinheit mit den meisten Eintraegen unter den genannten Begriffen, sonst US-Dollar
    private fun waehrungVon(quelle: JsonObject, namen: List<String>): String {
        var beste = "USD"
        var n = 0
        for (name in namen) {
            val einheiten = (quelle[name] as? JsonObject)?.get("units") as? JsonObject ?: continue
            for ((k, v) in einheiten) {
                if (!GELD.matches(k)) continue
                val c = (v as? JsonArray)?.size ?: 0
                if (c > n) { n = c; beste = k }
            }
        }
        return beste
    }

    private fun begriffLesen(quelle: JsonObject, name: String, einheit: String): List<Punkt> {
        val konzept = quelle[name] as? JsonObject ?: return emptyList()
        val reihe = (konzept["units"] as? JsonObject)?.get(einheit) as? JsonArray ?: return emptyList()
        return reihe.mapNotNull { punkt(it) }
    }

    // Die benoetigten Begriffe aus us-gaap, sonst aus ifrs-full, nur Werte aus Jahresberichten (10-K, 20-F, 40-F); null bei unlesbarer Datei
    // oder ohne Werte
    fun lesenMitStandard(text: String): Gelesen? = runCatching {
        val facts = (json.parseToJsonElement(text) as? JsonObject)?.get("facts") as? JsonObject ?: return@runCatching null
        val gaap = facts[Rechnungslegung.NAMENSRAUM_US] as? JsonObject
        if (gaap != null) {
            val w = waehrungVon(gaap, listOf(BETRIEB) + UMSATZ)
            val aus = HashMap<String, List<Punkt>>()
            for (name in ALLE) {
                val l = begriffLesen(gaap, name, if (name == AKTIEN) "shares" else w)
                if (l.isNotEmpty()) aus[name] = l
            }
            if (aus.isNotEmpty()) return@runCatching Gelesen(aus, Rechnungslegung.Standard.US_GAAP, w)
        }
        val ifrs = facts[Rechnungslegung.NAMENSRAUM_IFRS] as? JsonObject ?: return@runCatching null
        val w = waehrungVon(ifrs, IFRS_ALS.filter { it.second == BETRIEB || it.second == UMSATZ[0] }.map { it.first })
        val aus = HashMap<String, List<Punkt>>()
        for ((ifrsName, ziel) in IFRS_ALS) {
            if (ziel in aus) continue
            val l = begriffLesen(ifrs, ifrsName, if (ziel == AKTIEN) "shares" else w)
            if (l.isNotEmpty()) aus[ziel] = l
        }
        aus.takeIf { it.isNotEmpty() }?.let { Gelesen(it, Rechnungslegung.Standard.IFRS, w) }
    }.getOrNull()

    // Die benoetigten Begriffe als Werte je Begriff (ohne Angabe von Standard und Waehrung)
    fun lesen(text: String): Map<String, List<Punkt>>? = lesenMitStandard(text)?.punkte

    // ------------------------------------------------------------ Hilfen

    private fun tag(iso: String): Long? = runCatching { LocalDate.parse(iso.take(10)).toEpochDay() }.getOrNull()

    private fun dauer(p: Punkt): Long {
        val b = tag(p.beginn) ?: return 0L
        val e = tag(p.ende) ?: return 0L
        return e - b
    }

    // Zwei Stichtage desselben Geschaeftsjahrs (Wochenjahre wie bei Apple verschieben das Ende um einige Tage)
    fun gleichesJahr(a: String, b: String, toleranz: Long = 20L): Boolean {
        val x = tag(a) ?: return false
        val y = tag(b) ?: return false
        return abs(x - y) <= toleranz
    }

    private fun <T> nah(m: Map<String, T>, ende: String, toleranz: Long = 10L): T? {
        m[ende]?.let { return it }
        val t = tag(ende) ?: return null
        return m.entries.mapNotNull { (k, v) -> tag(k)?.let { d -> Triple(abs(d - t), v, k) } }.filter { it.first <= toleranz }.minByOrNull { it.first }?.second
    }

    // Geschaeftsjahre (340 bis 380 Tage) je Stichtag, die zuletzt eingereichte Meldung gilt (XbrlFassung.ZULETZT)
    private fun jahrePunkte(l: List<Punkt>): Map<String, Punkt> =
        XbrlFassung.je(l.filter { it.beginn.isNotBlank() && dauer(it) in 340L..380L }, XbrlFassung.Regel.ZULETZT, { it.ende }) { tag(it.eingang) ?: 0L }

    private fun jahreswerte(l: List<Punkt>): Map<String, Double> = jahrePunkte(l).mapValues { it.value.wert }

    // Von mehreren Begriffen je Stichtag der Begriff mit dem juengsten Stichtag, die anderen fuellen nur Jahre, die er nicht hat
    // (Bei Gleichstand der Stichtage gilt der erste.) So bricht die Reihe nicht ab, wenn der Begriff wechselt.
    private fun bestePunkte(r: Map<String, List<Punkt>>, namen: List<String>): Map<String, Punkt> {
        val karten = namen.map { jahrePunkte(r[it].orEmpty()) }.filter { it.isNotEmpty() }.sortedByDescending { m -> m.keys.max() }
        return XbrlFassung.fuellen(*karten.toTypedArray())
    }

    private fun beste(r: Map<String, List<Punkt>>, namen: List<String>): Map<String, Double> = bestePunkte(r, namen).mapValues { it.value.wert }

    private fun quelleVon(p: Punkt?): FaktQuelle? =
        p?.let { FaktQuelle.aus(it.form, tag(it.beginn), tag(it.ende), tag(it.eingang), it.konto) }

    // Stichtage, die weniger als zehn Tage auseinanderliegen, zaehlen als einer (der spaetere)
    private fun zusammenfassen(enden: Collection<String>): List<String> {
        val aus = ArrayList<String>()
        for (e in enden.distinct().sorted()) {
            val letzter = aus.lastOrNull()
            if (letzter != null && gleichesJahr(letzter, e, 10L)) aus[aus.size - 1] = e else aus += e
        }
        return aus
    }

    // ------------------------------------------------------------ Aktienzahl

    // wert: verwaessert, auf die Basis der juengsten Meldung gebracht. faktor: Wert des Jahres geteilt durch den des Vorjahres, nur fuer
    // die Kette der Jahre bis zum letzten Geschaeftsjahr. enden: Stichtage der Kette, juengster zuerst.
    class AktienKette(val wert: Map<String, Double>, val faktor: Map<String, Double>, val enden: List<String>) {
        val jahre: Int get() = faktor.size
        val gesamt: Double get() = faktor.values.fold(1.0) { a, b -> a * b }
    }

    private const val MAX_KETTE = 5

    fun aktienKette(punkte: List<Punkt>): AktienKette? {
        val gueltig = punkte.filter { it.beginn.isNotBlank() && dauer(it) in 340L..380L && it.wert > 0.0 }
        if (gueltig.isEmpty()) return null
        // Je Meldung die Jahreswerte, juengste Meldung zuerst
        val meldungen = gueltig.groupBy { it.konto }.values
            .map { g -> g.maxOf { it.eingang } to g.associate { it.ende to it.wert } }.sortedByDescending { it.first }
        val faktor = HashMap<String, Double>()
        val vor = HashMap<String, String>()
        for ((_, werte) in meldungen) {
            for ((ende, w) in werte) {
                if (ende in faktor) continue
                val t = tag(ende) ?: continue
                // Das Vorjahr derselben Meldung: der Stichtag, der am naechsten bei einem Jahr davor liegt (335 bis 395 Tage)
                val vorEnde = werte.keys.mapNotNull { k -> tag(k)?.let { d -> k to (t - d) } }.filter { it.second in 335L..395L }
                    .minByOrNull { abs(it.second - 365L) }?.first ?: continue
                val wv = werte[vorEnde] ?: continue
                faktor[ende] = w / wv
                vor[ende] = vorEnde
            }
        }
        val juengst = gueltig.maxBy { it.ende }.ende
        val letzterWert = gueltig.filter { it.ende == juengst }.maxBy { it.eingang }.wert
        val kette = LinkedHashMap<String, Double>()
        val wert = LinkedHashMap<String, Double>()
        val enden = ArrayList<String>()
        var e = juengst
        wert[e] = letzterWert
        enden += e
        while (kette.size < MAX_KETTE) {
            val f = faktor[e] ?: break
            val v = vor[e] ?: break
            kette[e] = f
            wert[v] = wert.getValue(e) / f
            enden += v
            e = v
        }
        if (kette.isEmpty()) return null
        return AktienKette(wert, kette, enden)
    }

    // ------------------------------------------------------------ Rechnung

    // Zeitraum der Tabelle: hoechstens fuenf Geschaeftsjahre, das aelteste hoechstens vier Jahre vor dem juengsten
    private const val SPANNE_TAGE = 4L * 365L + 60L
    private const val MAX_JAHRE = 5

    // Mit Standard und Waehrung der gelesenen Datei
    fun rechnen(g: Gelesen, cik: String = ""): Ergebnis? = rechnen(g.punkte)?.copy(waehrung = g.waehrung, standard = g.standard, cik = cik)

    fun rechnen(r: Map<String, List<Punkt>>): Ergebnis? {
        val kette = r[AKTIEN]?.let { aktienKette(it) }
        val umsatzP = bestePunkte(r, UMSATZ)
        val vergP = bestePunkte(r, VERGUETUNG)
        val rueckP = bestePunkte(r, RUECKKAUF)
        val betriebP = jahrePunkte(r[BETRIEB].orEmpty())
        val investP = bestePunkte(r, INVESTITION)
        val umsatz = umsatzP.mapValues { it.value.wert }
        val verg = vergP.mapValues { it.value.wert }
        val rueck = rueckP.mapValues { it.value.wert }
        val betrieb = betriebP.mapValues { it.value.wert }
        val invest = investP.mapValues { it.value.wert }
        val aktienPunkte = r[AKTIEN].orEmpty()

        val alleEnden = zusammenfassen(
            betrieb.keys + verg.keys + rueck.keys + umsatz.keys + invest.keys + (kette?.wert?.keys ?: emptySet()),
        )
        val juengst = alleEnden.lastOrNull()
        val schwelle = juengst?.let { tag(it) }?.minus(SPANNE_TAGE)
        // Eine Kette, die nicht bis zum letzten Geschaeftsjahr reicht (die Firma meldet die Angabe nicht mehr), zaehlt nicht
        val aktuell = kette?.takeIf { juengst != null && gleichesJahr(it.enden.first(), juengst) }
        val enden = alleEnden.filter { e -> schwelle != null && (tag(e) ?: 0L) >= schwelle }.takeLast(MAX_JAHRE)

        fun fcfZu(e: String): Double? {
            val b = nah(betrieb, e) ?: return null
            val i = nah(invest, e) ?: return null
            return b - abs(i)
        }

        val jahre = enden.map { e ->
            val u = nah(umsatz, e)
            val v = nah(verg, e)
            val f = fcfZu(e)
            Jahr(
                ende = e,
                aktien = aktuell?.let { nah(it.wert, e) },
                aktienPct = aktuell?.let { k -> nah(k.faktor, e)?.let { x -> (x - 1.0) * 100.0 } },
                rueckkauf = nah(rueck, e)?.let { abs(it) },
                verguetung = v,
                verguetungAnteil = if (v != null && u != null && u > 0.0) v / u * 100.0 else null,
                fcf = f,
                fcfNachVerguetung = if (f != null && v != null) f - v else null,
                quellen = listOf(
                    "aktien" to aktienPunkte.filter { gleichesJahr(it.ende, e, 10L) && it.beginn.isNotBlank() && dauer(it) in 340L..380L }
                        .maxByOrNull { tag(it.eingang) ?: 0L },
                    "rueckkauf" to nah(rueckP, e), "verguetung" to nah(vergP, e), "betrieb" to nah(betriebP, e),
                    "invest" to nah(investP, e), "umsatz" to nah(umsatzP, e),
                ).mapNotNull { (k, p) -> quelleVon(p)?.let { k to it } }.toMap(),
            )
        }.filter { !it.leer }

        val faellig = faelligkeit(r, juengst, jahre)
        if (jahre.isEmpty() && faellig == null) return null
        return Ergebnis(jahre, satzRechnen(aktuell, rueck, jahre), faellig)
    }

    // Aktienzahl ueber die ganze Kette (mindestens zwei Jahre), Rueckkaeufe im Schnitt ueber dieselben Jahre. Rueckkaeufe nur, wenn
    // jedes Jahr gemeldet ist (eine gemeldete Null zaehlt) und der Schnitt ueber null liegt. Ohne Kette: das juengste zusammenhaengende
    // Stueck der Jahre mit gemeldeten Rueckkaeufen (mindestens zwei).
    private fun satzRechnen(kette: AktienKette?, rueck: Map<String, Double>, jahre: List<Jahr>): Satz? {
        fun schnitt(werte: List<Double?>): Double? =
            if (werte.size >= 2 && werte.all { it != null }) werte.filterNotNull().map { abs(it) }.average().takeIf { it > 0.0 } else null
        if (kette != null && kette.jahre >= 2) {
            val s = schnitt(kette.enden.take(kette.jahre).map { nah(rueck, it) })
            return Satz(kette.jahre, (kette.gesamt - 1.0) * 100.0, kette.jahre, s)
        }
        // Ohne Kette: Jahre der Tabelle mit Rueckkauf, vom juengsten rueckwaerts ohne Luecke
        val lauf = ArrayList<Double>()
        for (j in jahre.reversed()) { j.rueckkauf?.let { lauf += it } ?: break }
        val s = schnitt(lauf)
        return if (s != null) Satz(0, null, lauf.size, s) else null
    }

    // Schuldenfaelligkeiten: alle fuenf Posten aus derselben Meldung und demselben Stichtag, der Stichtag ist der letzte Jahresabschluss
    // (hoechstens 20 Tage vor dem juengsten Stichtag der Jahreswerte). Null ohne vollstaendigen Satz, mit negativen Werten oder ohne
    // Schulden (alles null).
    private fun faelligkeit(r: Map<String, List<Punkt>>, juengst: String?, jahre: List<Jahr>): Faelligkeit? {
        val gruppen = FAELLIG.map { n -> r[n].orEmpty().filter { it.beginn.isBlank() }.groupBy { it.konto to it.ende } }
        val gemeinsam = gruppen.map { it.keys }.reduce { a, b -> a intersect b }
        if (gemeinsam.isEmpty()) return null
        val (konto, ende) = gemeinsam.maxWith(compareBy<Pair<String, String>>({ it.second }, { k -> gruppen[0].getValue(k).maxOf { x -> x.eingang } }))
        if (juengst != null && tag(ende)?.let { d -> d < (tag(juengst) ?: d) - 20L } == true) return null
        val werte = gruppen.map { g -> g.getValue(konto to ende).maxBy { it.eingang }.wert }
        val danach = r[DANACH].orEmpty().filter { it.beginn.isBlank() && it.konto == konto && it.ende == ende }.maxByOrNull { it.eingang }?.wert
        if (werte.any { it < 0.0 } || (danach != null && danach < 0.0)) return null
        if (werte.sum() + (danach ?: 0.0) <= 0.0) return null
        val fcf = jahre.firstOrNull { gleichesJahr(it.ende, ende) }?.fcf
        val erste = gruppen[0].getValue(konto to ende).maxBy { it.eingang }
        return Faelligkeit(ende, werte, danach, kasse(r, ende), fcf, quelleVon(erste))
    }

    // Kasse am Stichtag: Zahlungsmittel plus kurzfristige Anlagen, aber nur, wenn alle Teile fuer dieses Datum da sind. Meldet die Firma
    // kurzfristige Anlagen (in den letzten gut zwei Jahren), fehlen sie aber an diesem Stichtag, ist die Kasse unbekannt.
    private fun kasse(r: Map<String, List<Punkt>>, ende: String): Double? {
        fun amStichtag(n: String): Double? =
            r[n].orEmpty().filter { it.beginn.isBlank() && gleichesJahr(it.ende, ende, 3L) }.maxByOrNull { it.eingang }?.wert
        val bar = amStichtag(KASSE) ?: return null
        val t = tag(ende) ?: return null
        var anlagen = 0.0
        for (n in ANLAGEN) {
            val l = r[n].orEmpty().filter { it.beginn.isBlank() }
            if (l.isEmpty()) continue
            val da = amStichtag(n)
            val aktiv = l.any { p -> tag(p.ende)?.let { d -> t - d in 0L..800L } == true }
            if (da != null) { anlagen = da; break }
            if (aktiv) return null
        }
        return bar + anlagen
    }

    // [0.88] Zunahme der verwaesserten Aktienzahl im letzten Geschaeftsjahr gegen das Vorjahr in Prozent (Aktienteilungen sind
    // herausgerechnet, siehe aktienKette); null ohne Angabe oder wenn das Geschaeftsjahr mehr als 18 Monate zurueckliegt.
    fun aktienPlus(e: Ergebnis, heute: LocalDate): Double? {
        val j = e.jahre.lastOrNull() ?: return null
        val p = j.aktienPct?.takeIf { it.isFinite() } ?: return null
        val t = tag(j.ende) ?: return null
        return p.takeIf { heute.toEpochDay() - t <= 548L }
    }

    // ------------------------------------------------------------ Anzeige

    private const val ABWEICHUNG = 0.05

    // Stimmt der Free Cashflow der SEC mit dem der Seite (Yahoo) im Rahmen von fuenf Prozent ueberein? Ohne Vergleichswert gilt er.
    fun fcfPasst(sec: Double, quelle: Double?): Boolean = quelle == null || abs(sec - quelle) <= ABWEICHUNG * abs(quelle)

    private fun Jahr.ohneFcf() = copy(fcf = null, fcfNachVerguetung = null)

    // Ergebnis fuer die Anzeige. finanz: Banken und Versicherer (Free Cashflow ist dort keine Masse, wie auf der Seite). quelle: Free
    // Cashflow der Seite zu einem Stichtag (null, wenn sie keinen zeigt); weicht der der SEC um mehr als fuenf Prozent ab, bleiben die
    // Zeilen mit Free Cashflow weg, damit die Seite keine zwei Zahlen fuer dasselbe Jahr nennt. Null, wenn nichts mehr zu zeigen ist.
    fun anzeige(e: Ergebnis, finanz: Boolean, quelle: (String) -> Double?): Ergebnis? {
        val jahre = e.jahre.map { j ->
            if (finanz || (j.fcf != null && !fcfPasst(j.fcf, quelle(j.ende)))) j.ohneFcf() else j
        }.filter { !it.leer }
        val f = e.faelligkeit?.let { x ->
            val streichen = finanz || (x.fcf != null && !fcfPasst(x.fcf, quelle(x.ende)))
            if (streichen) x.copy(fcf = null, kasse = if (finanz) null else x.kasse) else x
        }
        if (jahre.isEmpty() && f == null) return null
        return e.copy(jahre = jahre, satz = e.satz, faelligkeit = f)
    }

    // [0.88] Renditen nach Aktienverguetung, beide in Prozent des Boersenwerts (gleiche Waehrung wie die Betraege der SEC).
    // fcfRendite: Free Cashflow nach Aktienverguetung durch Boersenwert. netto: Dividendenrendite plus Rueckkaufrendite minus die
    // Verguetung in Aktien (Wert der als Verguetung ausgegebenen Aktien, wie ihn die Gewinnrechnung bucht), jeweils durch Boersenwert.
    // Fehlt eine Angabe, fehlt die Zahl.
    data class NachVerguetung(
        val fcfRendite: Double?, val netto: Double?, val dividende: Double?, val rueckkauf: Double?, val verguetung: Double?,
    ) {
        val leer: Boolean get() = fcfRendite == null && netto == null
    }

    fun nachVerguetung(j: Jahr, boersenwert: Double?, dividendenRendite: Double?): NachVerguetung? {
        val bw = boersenwert?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val fcf = j.fcfNachVerguetung?.takeIf { it.isFinite() }?.let { it / bw * 100.0 }
        val rueck = j.rueckkauf?.takeIf { it.isFinite() }?.let { it / bw * 100.0 }
        val verg = j.verguetung?.takeIf { it.isFinite() }?.let { it / bw * 100.0 }
        val div = dividendenRendite?.takeIf { it.isFinite() && it >= 0.0 }
        val netto = if (rueck != null && verg != null && div != null) div + rueck - verg else null
        return NachVerguetung(fcf, netto, div, rueck, verg).takeIf { !it.leer }
    }
}
