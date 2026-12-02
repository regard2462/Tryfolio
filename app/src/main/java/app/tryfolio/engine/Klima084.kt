package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import kotlin.math.abs

// [0.84] Klima ueber ENSO hinaus: weitere Indizes und Messreihen aus freien Quellen (NOAA, US Drought Monitor, PEGELONLINE),
// je Signal eine belegte Wirkungskette auf Maerkte (Staerke der Belege, Quelle, Verzug) und eine Messung der historischen
// Reaktion aus den Kursreihen. Alle Zahlen stammen aus den Abrufen, nichts wird geschaetzt.
object Klima084 {

    // t: Tag seit 1970 (bei Monatswerten der 15. des Monats), wert: Messwert
    @Serializable
    class Punkt(val t: Int, val wert: Double)

    @Serializable
    class Reihe(val abgerufen: Long, val punkte: List<Punkt>)

    const val TAG = 86_400_000L
    private const val AB_JAHR = 1970
    private const val FEHLT = 90.0

    // Quelle eines Abrufs: Schluessel (auch Name der Speicherdatei), Adresse, Gueltigkeit, Lesefunktion
    class Quelle(val schluessel: String, val gueltigMs: Long, val max: Int, val adresse: (LocalDate) -> String, val lesen: (String, Long) -> Reihe?)

    private const val CPC = "https://www.cpc.ncep.noaa.gov/"

    val QUELLEN: List<Quelle> = listOf(
        Quelle("NAO", 2 * TAG, 1_000_000, { CPC + "products/precip/CWlink/pna/norm.nao.monthly.b5001.current.ascii.table" }, ::tabelleLesen),
        Quelle("AO", 2 * TAG, 1_000_000, { CPC + "products/precip/CWlink/daily_ao_index/monthly.ao.index.b50.current.ascii.table" }, ::tabelleLesen),
        Quelle("PDO", 2 * TAG, 1_000_000, { "https://www.ncei.noaa.gov/pub/data/cmb/ersst/v5/index/ersst.v5.pdo.dat" }, ::tabelleLesen),
        Quelle("NINO12", 2 * TAG, 1_000_000, { CPC + "data/indices/sstoi.indices" }) { t, j -> spaltenLesen(t, j, 3) },
        Quelle("NATL", 2 * TAG, 1_000_000, { CPC + "data/indices/sstoi.atl.indices" }) { t, j -> spaltenLesen(t, j, 3) },
        Quelle("DUERRE", TAG, 1_000_000, { usdmAdresse(it) }, ::usdmLesen),
        Quelle("KAUB", 3 * 3_600_000L, 3_000_000, { "https://www.pegelonline.wsv.de/webservices/rest-api/v2/stations/KAUB/W/measurements.json?start=P30D" }, ::pegelLesen),
        Quelle("STURM", 3_600_000L, 500_000, { "https://www.nhc.noaa.gov/CurrentStorms.json" }, ::sturmLesen),
    )

    fun tag(jahr: Int, monat: Int): Int = LocalDate.of(jahr, monat, 15).toEpochDay().toInt()

    // ---- Lesen -------------------------------------------------------------------------------------------------

    // Tabelle "Jahr, zwoelf Monatswerte" (NAO, AO, PDO): Zeilen mit weniger Werten (laufendes Jahr) sind erlaubt, Fehlwerte (99,99 und aehnlich) fallen weg
    fun tabelleLesen(text: String, jetzt: Long): Reihe? = runCatching {
        val aus = ArrayList<Punkt>()
        for (z in text.lineSequence()) {
            val t = z.trim().split(Regex("\\s+"))
            val j = t.firstOrNull()?.toIntOrNull() ?: continue
            if (j !in 1800..2200 || t.size !in 2..13) continue
            for (i in 1 until t.size) {
                val w = t[i].toDoubleOrNull() ?: continue
                if (abs(w) < FEHLT && j >= AB_JAHR) aus += Punkt(tag(j, i), w)
            }
        }
        if (aus.isEmpty()) null else Reihe(jetzt, aus)
    }.getOrNull()

    // Tabelle "YR MON" mit Spalten (CPC sstoi): der Wert steht in Spalte `spalte`; Fehlwerte fallen weg
    fun spaltenLesen(text: String, jetzt: Long, spalte: Int): Reihe? = runCatching {
        val aus = ArrayList<Punkt>()
        for (z in text.lineSequence()) {
            val t = z.trim().split(Regex("\\s+"))
            if (t.size <= spalte) continue
            val j = t[0].toIntOrNull() ?: continue
            val m = t[1].toIntOrNull() ?: continue
            val w = t[spalte].toDoubleOrNull() ?: continue
            if (j in AB_JAHR..2200 && m in 1..12 && abs(w) < FEHLT) aus += Punkt(tag(j, m), w)
        }
        if (aus.isEmpty()) null else Reihe(jetzt, aus)
    }.getOrNull()

    fun usdmAdresse(heute: LocalDate): String {
        fun f(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth}/${d.year}"
        return "https://usdmdataservices.unl.edu/api/USStatistics/GetDroughtSeverityStatisticsByAreaPercent?aoi=us&startdate=" +
            f(heute.minusDays(400)) + "&enddate=" + f(heute) + "&statisticsType=1"
    }

    // US Drought Monitor: Kopfzeile MapDate,AreaOfInterest,None,D0..D4; kumulativ (D1 enthaelt D2 bis D4). Wert: Anteil der
    // Flaeche der 48 Staaten (CONUS) mit Duerre ab D1, neueste Zeile zuletzt.
    fun usdmLesen(text: String, jetzt: Long): Reihe? = runCatching {
        val zeilen = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopf = zeilen.firstOrNull()?.split(',') ?: return null
        val iDatum = kopf.indexOf("MapDate"); val iGebiet = kopf.indexOf("AreaOfInterest"); val iD1 = kopf.indexOf("D1")
        if (iDatum < 0 || iGebiet < 0 || iD1 < 0) return null
        val aus = ArrayList<Punkt>()
        for (z in zeilen.drop(1)) {
            val t = z.split(',')
            if (t.size <= iD1 || t[iGebiet] != "CONUS") continue
            val d = t[iDatum]
            if (d.length != 8) continue
            val tag = LocalDate.of(d.take(4).toInt(), d.substring(4, 6).toInt(), d.substring(6, 8).toInt()).toEpochDay().toInt()
            val w = t[iD1].toDoubleOrNull() ?: continue
            if (w in 0.0..100.0) aus += Punkt(tag, w)
        }
        if (aus.isEmpty()) null else Reihe(jetzt, aus.sortedBy { it.t })
    }.getOrNull()

    // PEGELONLINE Kaub: JSON-Liste {timestamp, value} (cm, Viertelstunden), je Tag ein Mittel, letzte 30 Tage
    fun pegelLesen(text: String, jetzt: Long): Reihe? = runCatching {
        val liste = Laenderrisiken.json.parseToJsonElement(text) as? JsonArray ?: return null
        val je = java.util.TreeMap<Int, MutableList<Double>>()
        for (e in liste) {
            val o = e as? JsonObject ?: continue
            val ts = o["timestamp"]?.jsonPrimitive?.contentOrNull ?: continue
            val w = o["value"]?.jsonPrimitive?.doubleOrNull ?: continue
            val d = runCatching { LocalDate.parse(ts.take(10)).toEpochDay().toInt() }.getOrNull() ?: continue
            je.getOrPut(d) { ArrayList() } += w
        }
        if (je.isEmpty()) null else Reihe(jetzt, je.entries.map { Punkt(it.key, it.value.average()) }.takeLast(30))
    }.getOrNull()

    // NHC: {"activeStorms":[...]}; eine leere Liste ist ein gueltiger Stand (keine aktiven Stuerme)
    fun sturmLesen(text: String, jetzt: Long): Reihe? = runCatching {
        val l = Laenderrisiken.json.parseToJsonElement(text).jsonObject["activeStorms"] as? JsonArray ?: return null
        Reihe(jetzt, listOf(Punkt((jetzt / TAG).toInt(), l.size.toDouble())))
    }.getOrNull()

    // ---- Kennzahlen --------------------------------------------------------------------------------------------

    // Skala und Schwelle je Kennzahl. schwelle: ab diesem Betrag auffaellig (null: nur Anzeige); amtlich: die Schwelle stammt
    // von einer Behoerde, sonst ist sie eine Schwelle der App (die Erklaerung sagt es)
    class Art(val schluessel: String, val kennzahl: String, val skala: Double, val schwelle: Double?, val amtlich: Boolean, val monatlich: Boolean = true)

    val ARTEN = listOf(
        Art("NAO", "K_NAO", 3.0, 1.0, false),
        Art("AO", "K_AO", 3.0, 1.0, false),
        Art("PDO", "K_PDO", 3.0, 1.0, false),
        Art("NINO12", "K_NINO12", 5.0, null, false),
        Art("NATL", "K_NATL", 2.0, 0.5, false),
        Art("DUERRE", "K_DUERRE", 100.0, SCHWELLE_DUERRE, false, false),
        Art("KAUB", "K_KAUB", 300.0, null, false, false),
        Art("STURM", "K_STURM", 0.0, null, true, false),
    )

    // Anteil der Flaeche der 48 Staaten ab Duerrestufe D1, ab dem die App die Lage als auffaellig zeigt
    const val SCHWELLE_DUERRE = 40.0

    // Pegel Kaub in cm: Auslastung eines Grossmotorschiffs bei 135 cm etwa die Haelfte, bei 75 cm etwa ein Viertel
    // (Wikipedia und Contargo, Suchauszug); darunter wird die Fahrt fuer die meisten Schiffe unwirtschaftlich
    const val KAUB_HALB = 135.0
    const val KAUB_VIERTEL = 75.0

    // Monate der Saison, in denen ein Signal gilt (1 bis 12)
    val WINTER = setOf(11, 12, 1, 2, 3)
    val HURRIKAN = setOf(6, 7, 8, 9, 10, 11)
    val ANBAU_USA = setOf(5, 6, 7, 8, 9)

    private fun name(t: Int): String = LocalDate.ofEpochDay(t.toLong()).let { "%04d-%02d".format(it.year, it.monthValue) }
    private fun nameTag(t: Int): String = LocalDate.ofEpochDay(t.toLong()).toString()

    // Kennzahlen der Reihen: jeweils der letzte Wert, der davor (Monat, Woche, Tag) oder derselbe Zeitpunkt vor einem Jahr
    // als Vergleich, bis zu zwoelf Werte als Verlauf
    fun kennzahlen(reihen: Map<String, Reihe>): List<Lagebild.Kennzahl> {
        val aus = ArrayList<Lagebild.Kennzahl>()
        for (a in ARTEN) {
            val r = reihen[a.schluessel] ?: continue
            val p = r.punkte.lastOrNull() ?: continue
            val stand = r.abgerufen / TAG
            val vor = r.punkte.getOrNull(r.punkte.size - 2)?.wert
            val vorJahr = r.punkte.lastOrNull { it.t <= p.t - 360 }?.wert
            val auff = a.schwelle != null && abs(p.wert) >= a.schwelle
            aus += when (a.schluessel) {
                "DUERRE" -> Lagebild.Kennzahl(a.kennzahl, Lagebild.Einheit.PROZENT, p.wert, vorJahr, stand, p.wert >= SCHWELLE_DUERRE, nameTag(p.t),
                    r.punkte.takeLast(12).map { Lagebild.Posten(nameTag(it.t), it.wert) })
                "KAUB" -> Lagebild.Kennzahl(a.kennzahl, Lagebild.Einheit.PUNKTE, p.wert, r.punkte.getOrNull(r.punkte.size - 8)?.wert, stand, p.wert <= KAUB_HALB, nameTag(p.t),
                    r.punkte.takeLast(30).map { Lagebild.Posten(nameTag(it.t), it.wert) })
                "STURM" -> Lagebild.Kennzahl(a.kennzahl, Lagebild.Einheit.ANZAHL, p.wert, null, stand, p.wert >= 1.0, nameTag(p.t))
                else -> Lagebild.Kennzahl(a.kennzahl, Lagebild.Einheit.PUNKTE, p.wert, vor, stand, auff, name(p.t),
                    r.punkte.takeLast(12).map { Lagebild.Posten(name(it.t), it.wert) })
            }
        }
        return aus
    }

    // ---- Signale und Wirkungsketten -----------------------------------------------------------------------------

    enum class Evidenz { STARK, MAESSIG, SCHWACH, UMSTRITTEN }

    // markt: Schluessel des Marktes (Text), richtung: +1 steigt, -1 faellt, 0 gemischt; evidenz: Staerke der Belege fuer genau
    // diese Aussage; quelle: Schluessel in QUELLEN_TEXT; verzug: Schluessel der Verzugszeit; symbol: Kursreihe fuer die
    // Messung (null: keine); laender: Laender mit Wirkung (alpha-3), laenderRichtung +1 Gewinner, -1 Verlierer
    class Kette(
        val signal: String, val markt: String, val richtung: Int, val evidenz: Evidenz, val quelle: String, val verzug: String,
        val symbol: String? = null,
    )

    class Laender(val signal: String, val gewinner: List<String>, val verlierer: List<String>, val quelle: String)

    // Zuordnung zu den Wirkungslisten von Enso: dort stehen Rohstoff und Richtung, hier kommen Staerke und Beleg dazu
    private fun enso(signal: String, liste: List<Enso.Wirkung>, ev: Map<String, Triple<Evidenz, String, String>>, richtung: Map<String, Int> = emptyMap()): List<Kette> =
        liste.map { w ->
            val (e, q, v) = ev[w.schluessel] ?: Triple(Evidenz.SCHWACH, "ohne", "unklar")
            Kette(signal, w.schluessel, richtung[w.schluessel] ?: w.richtung, e, q, v, ENSO_SYMBOLE[w.schluessel])
        }

    // Kursreihen fuer die Messung (Yahoo-Fortsetzungsreihen, seit 2000 vorhanden, am 24.11.2026 abgerufen)
    val ENSO_SYMBOLE = mapOf(
        "weizen" to "ZW=F", "mais" to "ZC=F", "soja" to "ZS=F", "zucker" to "SB=F", "kaffee" to "KC=F", "kakao" to "CC=F",
        "erdgas" to "NG=F", "kupfer" to "HG=F",
    )

    private val EV_NINO = mapOf(
        "palmoel" to Triple(Evidenz.MAESSIG, "iwf16", "m9_24"),
        "zucker" to Triple(Evidenz.MAESSIG, "iwf16", "m12_18"),
        "kakao" to Triple(Evidenz.UMSTRITTEN, "mcdermott22", "jahre"),
        "kaffee" to Triple(Evidenz.SCHWACH, "iwf16", "m6_16"),
        "reis" to Triple(Evidenz.MAESSIG, "ezb23", "m16"),
        "weizen" to Triple(Evidenz.SCHWACH, "ezb23", "m16"),
        "soja" to Triple(Evidenz.UMSTRITTEN, "ezb23", "m16"),
        "erdgas" to Triple(Evidenz.SCHWACH, "iwf16", "winter"),
    )
    private val EV_NINA = mapOf(
        "soja" to Triple(Evidenz.STARK, "dialogue23", "saison"),
        "mais" to Triple(Evidenz.MAESSIG, "ezb23", "saison"),
        "weizen" to Triple(Evidenz.SCHWACH, "ezb23", "saison"),
        "erdgas" to Triple(Evidenz.SCHWACH, "ohne", "unklar"),
        "kohle" to Triple(Evidenz.SCHWACH, "ohne", "unklar"),
    )

    val KETTEN: List<Kette> =
        enso("ENSO_NINO", Enso.WIRKUNG_NINO, EV_NINO, richtung = mapOf("soja" to 0)) + listOf(
            Kette("ENSO_NINO", "rohstoffe", 1, Evidenz.MAESSIG, "iwf16", "m12", null),
            Kette("ENSO_NINO", "kupfer", 1, Evidenz.SCHWACH, "iwf16", "m12", "HG=F"),
            Kette("ENSO_NINO", "fischmehl", 1, Evidenz.MAESSIG, "seafood26", "wochen"),
            Kette("ENSO_NINO", "hurrikane", -1, Evidenz.STARK, "noaa_aoml", "saison"),
        ) +
        enso("ENSO_NINA", Enso.WIRKUNG_NINA, EV_NINA) + listOf(
            Kette("ENSO_NINA", "hurrikane", 1, Evidenz.STARK, "noaa_aoml", "saison"),
            Kette("ENSO_NINA", "euroinflation", 1, Evidenz.UMSTRITTEN, "bde24", "m12"),
        ) + listOf(
            Kette("NAO_NEG", "gas_eu", 1, Evidenz.SCHWACH, "erl19", "wochen"),
            Kette("NAO_NEG", "strom_eu", 1, Evidenz.SCHWACH, "erl19", "wochen"),
            Kette("NAO_POS", "gas_eu", -1, Evidenz.SCHWACH, "erl19", "wochen"),
            Kette("NAO_POS", "strom_eu", -1, Evidenz.SCHWACH, "erl19", "wochen"),
            Kette("ATL_WARM", "golf_foerderung", -1, Evidenz.STARK, "eia_golf", "sofort"),
            Kette("ATL_WARM", "versicherer", 1, Evidenz.MAESSIG, "munichre25", "tage"),
            Kette("ATL_WARM", "oelpreis", 1, Evidenz.SCHWACH, "ohne", "tage"),
            Kette("ATL_WARM", "orangensaft", 1, Evidenz.MAESSIG, "oj24", "wochen"),
            Kette("DUERRE_US", "mais", 1, Evidenz.MAESSIG, "cornejo26", "saison", "ZC=F"),
            Kette("DUERRE_US", "soja", 1, Evidenz.MAESSIG, "cornejo26", "saison", "ZS=F"),
            Kette("DUERRE_US", "weizen", 1, Evidenz.SCHWACH, "brooks14", "saison", "ZW=F"),
            Kette("KAUB_NIEDRIG", "industrie_de", -1, Evidenz.STARK, "kiel2155", "wochen"),
            Kette("KAUB_NIEDRIG", "fracht_rhein", 1, Evidenz.MAESSIG, "kiel2155", "tage"),
            Kette("KAUB_NIEDRIG", "basf", -1, Evidenz.MAESSIG, "basf18", "wochen", "BAS.DE"),
        )

    // Laender mit Wirkung je Signal (IWF F&D 2016 fuer ENSO: kurzfristiger Output-Verlust bzw. Gewinn)
    val LAENDER = listOf(
        Laender("ENSO_NINO", listOf("USA", "ARG", "CAN", "MEX"), listOf("AUS", "CHL", "IND", "IDN", "JPN", "NZL", "ZAF", "PER"), "iwf16"),
        Laender("ENSO_NINA", emptyList(), listOf("ARG"), "dialogue23"),
    )

    // Reihenfolge der Signale in der Uebersicht
    val SIGNALE = listOf("ENSO_NINO", "ENSO_NINA", "NAO_NEG", "NAO_POS", "ATL_WARM", "DUERRE_US", "KAUB_NIEDRIG")

    fun ketten(signal: String): List<Kette> = KETTEN.filter { it.signal == signal }

    // Aktive Signale aus den Kennzahlen der Klimaaussage. ensoPhase: +1 El Nino, -1 La Nina (laeuft oder moeglich), monat: 1 bis 12.
    // Ein Signal ausserhalb seiner Saison gilt nicht als aktiv.
    fun aktive(k: List<Lagebild.Kennzahl>, ensoPhase: Int, monat: Int): List<String> {
        fun w(s: String) = k.firstOrNull { it.schluessel == s }?.wert
        val aus = ArrayList<String>()
        if (ensoPhase > 0) aus += "ENSO_NINO"
        if (ensoPhase < 0) aus += "ENSO_NINA"
        val kalt = listOfNotNull(w("K_NAO"), w("K_AO"))
        if (monat in WINTER) {
            if (kalt.any { it <= -1.0 }) aus += "NAO_NEG"
            if (kalt.any { it >= 1.0 }) aus += "NAO_POS"
        }
        val sturm = (w("K_STURM") ?: 0.0) >= 1.0
        val warm = (w("K_NATL") ?: 0.0) >= 0.5
        if (monat in HURRIKAN && (sturm || warm)) aus += "ATL_WARM"
        if (monat in ANBAU_USA && (w("K_DUERRE") ?: 0.0) >= SCHWELLE_DUERRE) aus += "DUERRE_US"
        if ((w("K_KAUB") ?: Double.MAX_VALUE) <= KAUB_HALB) aus += "KAUB_NIEDRIG"
        return SIGNALE.filter { it in aus }
    }

    // ---- Messung der historischen Reaktion ----------------------------------------------------------------------

    // Ereignismonate eines Index: Monatsnummer (Jahr * 12 + Monat - 1) des ersten Monats jeder Folge von mindestens `mind`
    // Monaten mit Wert ab `schwelle` (richtung +1) bzw. bis -schwelle (richtung -1). Fehlende Monate beenden die Folge.
    fun ereignisse(index: List<Pair<Int, Double>>, richtung: Int, schwelle: Double, mind: Int): List<Int> {
        val aus = ArrayList<Int>()
        var start = -1
        var letzt = -10
        var laenge = 0
        for ((m, w) in index.sortedBy { it.first }) {
            val erfuellt = if (richtung > 0) w >= schwelle else w <= -schwelle
            if (!erfuellt) { start = -1; laenge = 0; letzt = -10; continue }
            if (start >= 0 && m == letzt + 1) laenge++ else { start = m; laenge = 1 }
            letzt = m
            if (laenge == mind) aus += start
        }
        return aus
    }

    // n Ereignisse, mittel/median/min/max: Rendite in Prozent ueber `horizont` Monate ab dem Ende des Startmonats; positiv:
    // Zahl der Ereignisse im Plus; basis: mittlere Rendite ueber denselben Zeitraum aus allen Monaten der Reihe
    class Messung(
        val n: Int, val mittel: Double, val median: Double, val min: Double, val max: Double, val positiv: Int, val basis: Double,
        val horizont: Int, val vonJahr: Int,
    )

    fun messen(starts: List<Int>, enden: List<Pair<Int, Double>>, horizont: Int): Messung? {
        if (enden.size < horizont + 2 || horizont < 1) return null
        val kurs = enden.toMap()
        fun rendite(m: Int): Double? {
            val a = kurs[m] ?: return null
            val b = kurs[m + horizont] ?: return null
            return if (a > 0 && b > 0) (b / a - 1) * 100 else null
        }
        val r = starts.mapNotNull { rendite(it) }.sorted()
        if (r.isEmpty()) return null
        val alle = enden.mapNotNull { rendite(it.first) }
        val median = if (r.size % 2 == 1) r[r.size / 2] else (r[r.size / 2 - 1] + r[r.size / 2]) / 2
        return Messung(r.size, r.average(), median, r.first(), r.last(), r.count { it > 0 }, if (alle.isEmpty()) 0.0 else alle.average(), horizont, enden.first().first / 12)
    }

    enum class Urteil { BESTAETIGT, WIDERSPRICHT, UNKLAR, ZU_WENIG }

    const val MIND_FAELLE = 5

    // Passt die Messung zur Richtung der Kette? Gegen die Basis gemessen, und die Mehrheit der Ereignisse muss mitlaufen.
    fun urteil(m: Messung?, richtung: Int): Urteil {
        if (m == null || m.n < MIND_FAELLE) return Urteil.ZU_WENIG
        if (richtung == 0) return Urteil.UNKLAR
        val diff = (m.mittel - m.basis) * richtung
        val anteil = m.positiv.toDouble() / m.n
        val mehrheit = if (richtung > 0) anteil >= 0.6 else anteil <= 0.4
        return when {
            diff > 0 && mehrheit -> Urteil.BESTAETIGT
            diff < 0 -> Urteil.WIDERSPRICHT
            else -> Urteil.UNKLAR
        }
    }

    // Monatsnummer und Wert der Dreimonatsreihe RONI (Saison DJF gehoert zum Januar, NDJ zum Dezember)
    private val SAISONEN = listOf("DJF", "JFM", "FMA", "MAM", "AMJ", "MJJ", "JJA", "JAS", "ASO", "SON", "OND", "NDJ")
    fun ensoMonate(punkte: List<Enso.Punkt>): List<Pair<Int, Double>> =
        punkte.mapNotNull { p -> SAISONEN.indexOf(p.saison).takeIf { it >= 0 }?.let { (p.jahr * 12 + it) to p.wert } }

    // Monatsnummer und Wert einer Reihe der Klimadaten
    fun monate(r: Reihe): List<Pair<Int, Double>> = r.punkte.map { p -> LocalDate.ofEpochDay(p.t.toLong()).let { (it.year * 12 + it.monthValue - 1) to p.wert } }

    // Letzter Kurs je Monat (ohne den angebrochenen) aus Tagen seit 1970 und Kursen
    fun monatsEnden(tage: LongArray, kurs: DoubleArray): List<Pair<Int, Double>> = Kursmuster.monatsEnden(tage, kurs)

    const val RONI_MIND = 5

    // Belege der Ketten: Schluessel zu Name und Adresse (null: keine Adresse); der Name steht in der Sprache der Quelle
    val BELEGE: Map<String, Pair<String, String?>> = mapOf(
        "iwf16" to ("IWF Finance & Development 2016" to "https://www.imf.org/external/pubs/ft/fandd/2016/03/cashin.htm"),
        "ezb23" to ("EZB Wirtschaftsbericht 6/2023" to "https://www.ecb.europa.eu/press/economic-bulletin/focus/2023/html/ecb.ebbox202306_01~36e78cc75e.en.html"),
        "bde24" to ("Banco de España WP 2432" to "https://www.bde.es/wbe/en/publicaciones/analisis-economico-investigacion/documentos-trabajo/el-nino-and-la-nina-revisiting-the-impact-on-food-commodity-prices-and-euro-area-consumer-prices.html"),
        "mcdermott22" to ("Scientific Reports 2022, Kakao in Ghana" to "https://www.nature.com/articles/s41598-022-22967-7"),
        "dialogue23" to ("Dialogue Earth 2023, Argentinien" to "https://dialogue.earth/en/climate/370215-la-nina-ends-but-drought-exposes-deeper-problems-for-argentina/"),
        "seafood26" to ("SeafoodSource, Peru Anchovis" to "https://www.seafoodsource.com/news/supply-trade/peru-extends-anchovy-fishing-suspension-again-threatening-global-fishmeal-supply"),
        "noaa_aoml" to ("NOAA AOML" to "https://www.aoml.noaa.gov/how-does-el-nino-impact-atlantic-hurricane-season/"),
        "erl19" to ("Environmental Research Letters 2019" to "https://physicsworld.com/a/best-predictions-of-winter-gas-demand-are-written-on-the-wind"),
        "eia_golf" to ("EIA, Golf von Mexiko" to "https://www.eia.gov/todayinenergy/detail.php?id=37212"),
        "munichre25" to ("Munich Re, Bilanz 2025" to "https://www.munichre.com/en/company/media-relations/media-information-and-corporate-news/media-information/2026/natural-disaster-figures-2025.en.html"),
        "oj24" to ("BNN Bloomberg 2024, Orangensaft" to "https://bnnbloomberg.ca/investing/commodities/2024/10/14/orange-juice-climbs-as-hurricane-milton-shrinks-florida-crop"),
        "cornejo26" to ("Cornejo u. a. 2026, Mais und Soja" to null),
        "brooks14" to ("Brooks und Mattos 2014" to "https://ageconsearch.umn.edu/record/285821"),
        "kiel2155" to ("Kiel Institut WP 2155" to "https://www.ifw-kiel.de/fileadmin/Dateiverwaltung/IfW-Publications/fis-import/859784e9-2447-4878-87b9-4014cb0d356a-KWP_2155_low_water_econ_activity.pdf"),
        "basf18" to ("BASF 2018" to "https://www.basf.com/global/en/media/news-releases/2018/08/p-18-287"),
        "ohne" to ("" to null),
    )

    // Quellen der Zahlen (Anhang am Seitenende): Name und Adresse
    val DATEN_QUELLEN: List<Pair<String, String>> = listOf(
        "NOAA CPC" to "https://www.cpc.ncep.noaa.gov/",
        "NOAA NCEI" to "https://www.ncei.noaa.gov/",
        "NOAA NHC" to "https://www.nhc.noaa.gov/",
        "US Drought Monitor, NDMC" to "https://droughtmonitor.unl.edu",
        "PEGELONLINE (dl-de/zero-2.0)" to "https://www.pegelonline.wsv.de/",
    )
}
