package app.tryfolio.engine

import app.tryfolio.data.Lot
import app.tryfolio.data.TaxState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.min

// Steuer je Wohnsitzland (0.80). Deutschland rechnet weiter Tax mit steuerwerte.json, alle anderen Laender dieses Modell
// aus steuerlaender.json (Datenbuendel, je Jahr und Land mit Quelle und Stand). Ein Land ohne Eintrag bekommt das
// generische Modell mit 25 % und eigenem Satz.
// Rechenweg: Ein Gewinn wird mit dem Anteil seiner Haltedauer gewichtet (Steuerbasis), zuerst mit dem Verlusttopf, dann mit
// dem Freibetrag des Landes verrechnet, der Rest mit dem Satz des Landes belastet. Der Steuerstand bleibt der TaxState des
// Kontos: lossPotStocks und lossPotGeneral sind der Verlustvortrag, allowanceStocks und allowanceGeneral der verbrauchte
// Freibetrag auf Kursgewinne und auf Dividenden und Zinsen, taxedStocks und taxedGeneral die versteuerte Basis des Jahres.
object Steuerland {

    // Pauschalbesteuerung des Vermoegens (Box 3 in den Niederlanden): Rendite und Satz in Prozent, Freibetrag in Euro.
    // Wird nur angezeigt, nicht gebucht.
    @Serializable
    data class Pauschal(val rendite: Double = 0.0, val satz: Double = 0.0, val freibetrag: Double = 0.0)

    // Ein Land in einem Jahr. Saetze in Prozent. kurs gilt nach der Frist (oder ohne Frist), kursKurz bis zur Frist
    // (Monate). nachFrist: Anteil der Gewinne in Prozent, der nach der Frist noch steuerpflichtig ist. kursAnteil und
    // ertragAnteil: Anteil, der in die Besteuerung eingeht (Kanada 50, Norwegen 172, Finnland Dividenden 85).
    @Serializable
    data class Eintrag(
        val kurs: Double = 0.0,
        val kursKurz: Double? = null,
        val frist: Int? = null,
        val nachFrist: Double = 100.0,
        val kursAnteil: Double = 100.0,
        val ertrag: Double = 0.0,
        val ertragAnteil: Double = 100.0,
        val fbKurs: Double = 0.0,
        val fbErtrag: Double = 0.0,
        val fbW: String = "EUR",
        // Verluste ins Folgejahr; ohne Vortrag verfallen sie zum Jahreswechsel
        val vortrag: Boolean = true,
        // Verluste aus Kursgewinnen mindern auch Dividenden und Zinsen
        val verlustErtrag: Boolean = false,
        // Anteil eines Verlusts in Prozent, der abziehbar ist (Schweden 70)
        val verlustAnteil: Double = 100.0,
        val kryptoSatz: Double? = null,
        // Monate, nach denen Krypto steuerfrei ist
        val kryptoFrist: Int? = null,
        // KURS, ERTRAG oder BEIDE: welche Saetze vom Einkommen abhaengen und der Nutzer selbst eintragen kann
        val variabel: String = "",
        // Ausländische Quellensteuer wird angerechnet
        val qst: Boolean = false,
        // Vorabsteuer in Prozent, die spaeter zurueckkommt (Schweiz)
        val vorab: Double? = null,
        // Der Broker oder die Auszahlstelle behaelt die Steuer ein
        val broker: Boolean = false,
        val begriff: String = "",
        // [0.80] Devisen (eigene Waehrungsbestaende) und CFDs; null = nicht erfasst, es gilt das Standardmodell (wie Kursgewinne).
        // devArt: KURS, ERTRAG oder FREI. devFrist: Monate, nach denen Gewinne steuerfrei sind. devFreigrenze: Jahresgrenze
        // aller Devisengewinne in fbW, bis zu der nichts anfaellt. devAusnahme: Gewinn je Geschaeft in fbW, bis zu dem nichts anfaellt.
        val devArt: String? = null,
        val devFrist: Int? = null,
        val devFreigrenze: Double = 0.0,
        val devAusnahme: Double = 0.0,
        // cfdArt: TERMIN (Termingeschaeft) oder KURS (Kursgewinn). cfdVerlustBeschraenkt: Verluste nur gegen CFD-Gewinne
        // und ohne Erstattung (Vortrag).
        val cfdArt: String? = null,
        val cfdVerlustBeschraenkt: Boolean = false,
        // Eigener Satz in Prozent je Klasse, wo das Land sie anders besteuert als Kursgewinne (Korea CFDs 10 bei Kursgewinn 0);
        // ersetzt den Kurssatz samt Frist und Anteil. null: wie oben.
        val devSatz: Double? = null,
        val cfdSatz: Double? = null,
        val anleiheKursSatz: Double? = null,
        // Kupon mit eigenem Satz statt des Ertragssatzes samt Anteil (Italien 12,5 fuer Staatsanleihen der weissen Liste)
        val anleiheKuponSatz: Double? = null,
        // Beginn des Steuerjahres
        val beginnM: Int = 1,
        val beginnT: Int = 1,
        val pauschal: Pauschal? = null,
        // Staatsanleihen (optional, ohne Angabe wie Zinsen und Kursgewinne): Kupon ERTRAG oder FREI, Kursgewinn KURS oder FREI,
        // gezahlte Stueckzinsen als negativer Ertrag abziehbar; Aussteller (Laendercodes), deren Kupons bzw. Kursgewinne frei sind.
        val anleiheKupon: String = "ERTRAG",
        val anleiheKurs: String = "KURS",
        val anleiheStueckzinsenAbzug: Boolean = true,
        val anleiheKuponFrei: List<String> = emptyList(),
        val anleiheKursFrei: List<String> = emptyList(),
        // voll: Saetze und Freibetraege amtlich belegt, teil: einzelne Angaben nicht amtlich belegt, nein: generisch
        val belegt: String = "nein",
        val quelle: List<String> = emptyList(),
        val stand: String = "",
        val de: String = "",
        val en: String = "",
    )

    @Serializable
    data class Datei(val v: Int = 1, val stand: String = "", val jahre: Map<String, Map<String, Eintrag>> = emptyMap())

    const val DATEI = "steuerlaender.json"

    private val GENERISCH = Eintrag(kurs = 25.0, ertrag = 25.0, variabel = "BEIDE", belegt = "nein")

    // Ein Land mit den Werten, die gerade gelten (eigener Satz eingerechnet).
    class Regel internal constructor(val code: String, val e: Eintrag, val generisch: Boolean, val eigen: Double?) {
        val istDe: Boolean get() = code == "DE"
        private val bKurs = e.variabel == "KURS" || e.variabel == "BEIDE"
        private val bErtrag = e.variabel == "ERTRAG" || e.variabel == "BEIDE"
        // Satz der Kursgewinne in Prozent (Haltedauer nach der Frist), ohne Anteil
        val kurs: Double = if (eigen != null && bKurs) eigen else e.kurs
        val kursKurz: Double? = e.kursKurz?.let { if (eigen != null && bKurs) max(it, eigen) else it }
        val ertrag: Double = if (eigen != null && bErtrag) eigen else e.ertrag
        // Wirksamer Satz als Bruchteil des Gewinns
        val kursSatz: Double get() = kurs * e.kursAnteil / 10_000.0
        val ertragSatz: Double get() = ertrag * e.ertragAnteil / 10_000.0
        // Wirksamer Satz langfristiger Gewinne (nach der Frist), etwa fuer die Entnahmeplanung
        val kursSatzLang: Double get() = kursSatz * (if (e.frist != null) e.nachFrist / 100.0 else 1.0)
        val eigenerSatzMoeglich: Boolean get() = e.variabel.isNotEmpty() && !istDe
        fun hinweis(deutsch: Boolean): String = (if (deutsch) e.de else e.en)
        val begriff: String get() = e.begriff
    }

    enum class Art { KURS, ERTRAG }

    // Staatsanleihen: Kupon bzw. Kursgewinn steuerfrei? aussteller ist der Laendercode des Ausstellers (DE, US, EU).
    // Deutschland rechnet Tax, dort ist beides steuerpflichtig.
    fun anleiheKuponFrei(r: Regel, aussteller: String): Boolean = !r.istDe && (r.e.anleiheKupon == "FREI" || aussteller in r.e.anleiheKuponFrei)
    fun anleiheKursFrei(r: Regel, aussteller: String): Boolean = !r.istDe && (r.e.anleiheKurs == "FREI" || aussteller in r.e.anleiheKursFrei)
    fun anleiheStueckzinsenAbzug(r: Regel): Boolean = r.istDe || r.e.anleiheStueckzinsenAbzug

    // Regel mit eigenem Satz einer Klasse statt des Kurssatzes (ohne Frist, voller Anteil); Deutschland und null unveraendert.
    fun mitSatz(r: Regel, satz: Double?): Regel =
        if (satz == null || r.istDe) r else Regel(r.code, r.e.copy(kurs = satz, kursKurz = null, frist = null, kursAnteil = 100.0, variabel = ""), r.generisch, null)

    // Dasselbe fuer Ertraege (Zinsen)
    fun mitErtragSatz(r: Regel, satz: Double?): Regel =
        if (satz == null || r.istDe) r else Regel(r.code, r.e.copy(ertrag = satz, ertragAnteil = 100.0, variabel = ""), r.generisch, null)

    // Deutschland als Regel: rechnet Tax selbst, die Werte hier sind ohne Bedeutung.
    val DE: Regel = Regel("DE", Eintrag(belegt = "voll"), false, null)

    // Datei und Auswahl

    fun lesen(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d -> d.jahre.isNotEmpty() && d.jahre.all { (j, m) -> j.toIntOrNull() != null && m.all { (c, e) -> c.length == 2 && gueltig(e) } } }

    private val json = Json { ignoreUnknownKeys = true }

    private fun gueltig(e: Eintrag): Boolean {
        fun r(v: Double?, bis: Double) = v == null || (v.isFinite() && v in 0.0..bis)
        return r(e.kurs, 100.0) && r(e.kursKurz, 100.0) && r(e.nachFrist, 100.0) && r(e.kursAnteil, 300.0) && r(e.ertrag, 100.0) &&
            r(e.ertragAnteil, 300.0) && r(e.fbKurs, 1e9) && r(e.fbErtrag, 1e9) && r(e.verlustAnteil, 100.0) && r(e.kryptoSatz, 100.0) &&
            r(e.vorab, 100.0) && (e.frist == null || e.frist in 0..600) && (e.kryptoFrist == null || e.kryptoFrist in 0..600) &&
            e.beginnM in 1..12 && e.beginnT in 1..31 && e.variabel in setOf("", "KURS", "ERTRAG", "BEIDE") &&
            e.belegt in setOf("voll", "teil", "nein") && e.anleiheKupon in setOf("ERTRAG", "FREI") && e.anleiheKurs in setOf("KURS", "FREI") &&
            (e.devArt == null || e.devArt in setOf("KURS", "ERTRAG", "FREI")) && (e.devFrist == null || e.devFrist in 0..600) &&
            r(e.devFreigrenze, 1e9) && r(e.devAusnahme, 1e9) && (e.cfdArt == null || e.cfdArt in setOf("TERMIN", "KURS")) &&
            r(e.devSatz, 100.0) && r(e.cfdSatz, 100.0) && r(e.anleiheKursSatz, 100.0) && r(e.anleiheKuponSatz, 100.0) &&
            (e.pauschal?.let { r(it.rendite, 100.0) && r(it.satz, 100.0) && r(it.freibetrag, 1e9) } ?: true)
    }

    @Volatile private var datei: Datei? = null
    private val geladen: Datei by lazy {
        runCatching { lesen(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() ?: Datei()
    }
    val daten: Datei get() = datei ?: geladen

    // Nur fuer Tests: Datei setzen (null: die gebuendelte)
    internal fun setzen(d: Datei?) { datei = d; zwischen = null }

    // Eintrag eines Landes: das Jahr selbst, sonst das juengste davor, sonst das aelteste mit dem Land; null ohne Eintrag.
    fun eintrag(code: String, jahr: Int, d: Datei = daten): Pair<Int, Eintrag>? {
        val mit = d.jahre.mapNotNull { (k, v) -> k.toIntOrNull()?.let { j -> v[code]?.let { j to it } } }.sortedBy { it.first }
        return mit.lastOrNull { it.first <= jahr } ?: mit.firstOrNull()
    }

    // Jahr, ab dem der Eintrag des Landes fuer das laufende Jahr nur geschaetzt ist (kein Eintrag fuer genau dieses Jahr)
    fun geschaetzt(code: String, jahr: Int, d: Datei = daten): Boolean = eintrag(code, jahr, d)?.first != jahr

    fun regel(code: String, eigen: Double? = null, jahr: Int = Uhr.heute().year, d: Datei = daten): Regel {
        if (code == "DE") return DE
        val e = eintrag(code, jahr, d)?.second
        return Regel(code, e ?: GENERISCH, e == null, eigen?.takeIf { it.isFinite() && it in 0.0..100.0 })
    }

    // Land des Nutzers und eigener Satz (negativ oder NaN: kein eigener), gesetzt aus den Einstellungen.
    @Volatile private var land = "DE"
    @Volatile private var eigenerSatz: Double? = null
    @Volatile private var zwischen: Regel? = null
    @Volatile private var zwischenJahr = 0

    fun einstellen(code: String, eigen: Double) {
        land = code.ifBlank { "DE" }
        eigenerSatz = eigen.takeIf { it.isFinite() && it >= 0.0 }
        zwischen = null
    }

    // Die Regel des Nutzers; im selben Kalenderjahr zwischengespeichert.
    fun aktiv(): Regel {
        val jahr = Uhr.heute().year
        val z = zwischen
        if (z != null && zwischenJahr == jahr) return z
        return regel(land, eigenerSatz, jahr).also { zwischenJahr = jahr; zwischen = it }
    }

    // Einheiten der Waehrung je Euro, 0 = unbekannt. Die App setzt hier die Wechselkurse ein.
    @Volatile var fx: (String) -> Double = { if (it == "EUR") 1.0 else 0.0 }

    // Freibetrag in Euro; ohne Wechselkurs 0 (kein Freibetrag statt eines erfundenen Kurses).
    fun inEuro(betrag: Double, waehrung: String): Double {
        if (betrag <= 0.0) return 0.0
        if (waehrung == "EUR") return betrag
        val k = fx(waehrung)
        return if (k.isFinite() && k > 0.0) betrag / k else 0.0
    }

    fun freibetrag(r: Regel, art: Art): Double = inEuro(if (art == Art.KURS) r.e.fbKurs else r.e.fbErtrag, r.e.fbW)

    // Waehrung der Devisen-Grenzen (devFreigrenze, devAusnahme): fbW, wo die Daten sie nennen, sonst die Waehrung des
    // Landes. Ohne diese Regel galt "200" der USA, "2.000" Daenemarks und "50.000" Tschechiens als Euro.
    fun devWaehrung(r: Regel): String = if (r.e.fbW != "EUR") r.e.fbW else Regionen.land(r.code).waehrung

    // Steuerjahr: bei Beginn nach dem 1. Januar zaehlt das Kalenderjahr des Beginns (Grossbritannien: 2026 ab 6. April 2026).
    fun jahrVon(ts: Long, r: Regel = aktiv()): Int {
        val z = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.of("Europe/Berlin"))
        val vorBeginn = z.monthValue < r.e.beginnM || (z.monthValue == r.e.beginnM && z.dayOfMonth < r.e.beginnT)
        return if (vorBeginn) z.year - 1 else z.year
    }

    // Zum Jahreswechsel werden Freibetrag und Summen genullt, ohne Vortrag auch die Verlusttoepfe.
    fun neuesJahr(state: TaxState, jahr: Int, r: Regel): TaxState = TaxState(
        year = jahr,
        lossPotStocks = if (r.e.vortrag) state.lossPotStocks else 0.0,
        lossPotGeneral = if (r.e.vortrag) state.lossPotGeneral else 0.0,
    )

    private fun cent(v: Double) = kotlin.math.round(v * 100.0) / 100.0

    // Verbucht einen Ertrag oder Verlust. anteil gewichtet einen Gewinn nach Haltedauer (1 = voller Satz).
    fun apply(state: TaxState, amount: Double, art: Art, now: Long, r: Regel, anteil: Double = 1.0): Tax.Result {
        var s = Tax.forYear(state, now, r)
        if (!amount.isFinite() || amount == 0.0) return Tax.Result(s, 0.0, amount)
        if (amount < 0) return verlust(s, -amount, r)
        var basis = amount * (if (anteil.isFinite()) max(0.0, anteil) else 1.0)
        if (art == Art.KURS || r.e.verlustErtrag) {
            val a = min(s.lossPotStocks, basis)
            s = s.copy(lossPotStocks = s.lossPotStocks - a); basis -= a
            val b = min(s.lossPotGeneral, basis)
            s = s.copy(lossPotGeneral = s.lossPotGeneral - b); basis -= b
        }
        val frei = max(0.0, freibetrag(r, art) - if (art == Art.KURS) s.allowanceStocks else s.allowanceGeneral)
        val fb = min(frei, basis)
        if (fb > 0.0) {
            s = if (art == Art.KURS) s.copy(allowanceUsed = s.allowanceUsed + fb, allowanceStocks = s.allowanceStocks + fb)
            else s.copy(allowanceUsed = s.allowanceUsed + fb, allowanceGeneral = s.allowanceGeneral + fb)
            basis -= fb
        }
        val tax = cent(basis * if (art == Art.KURS) r.kursSatz else r.ertragSatz)
        s = if (art == Art.KURS) s.copy(gainsStocks = s.gainsStocks + amount, taxedStocks = s.taxedStocks + basis, taxPaid = s.taxPaid + tax)
        else s.copy(gainsGeneral = s.gainsGeneral + amount, taxedGeneral = s.taxedGeneral + basis, taxPaid = s.taxPaid + tax)
        return Tax.Result(s, tax, amount - tax)
    }

    // Ein Verlust mindert zuerst die versteuerten Gewinne des Jahres (Steuer kommt zurueck), bei Verrechnung mit Ertraegen
    // auch diese, der Rest geht in den Topf.
    private fun verlust(start: TaxState, loss: Double, r: Regel): Tax.Result {
        var s = start
        var rest = loss * r.e.verlustAnteil / 100.0
        val u = min(rest, s.taxedStocks)
        s = s.copy(taxedStocks = s.taxedStocks - u); rest -= u
        var ue = 0.0
        if (r.e.verlustErtrag) {
            ue = min(rest, s.taxedGeneral)
            s = s.copy(taxedGeneral = s.taxedGeneral - ue); rest -= ue
        }
        val erstattung = min(max(0.0, s.taxPaid), cent(u * r.kursSatz + ue * r.ertragSatz))
        s = s.copy(taxPaid = s.taxPaid - erstattung)
        if (rest > 0.0) s = s.copy(lossPotStocks = s.lossPotStocks + rest)
        return Tax.Result(s, -erstattung, -loss + erstattung)
    }

    // Laenger als monate Monate gehalten: verkauft nach dem Jahrestag des Kaufs.
    internal fun haeltLaenger(kauf: Long, verkauf: Long, monate: Int): Boolean {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        val ende = java.time.Instant.ofEpochMilli(kauf).atZone(zone).toLocalDate().plusMonths(monate.toLong())
        return java.time.Instant.ofEpochMilli(verkauf).atZone(zone).toLocalDate().isAfter(ende)
    }

    // Gewicht eines Verkaufs nach Haltedauer: Steuerbasis geteilt durch den Gewinn. Jeder verbrauchte Posten zaehlt mit seinem
    // Satz im Verhaeltnis zum Hauptsatz des Landes (kurs): US-Gewinne bis 12 Monate mit 37 zu 20, australische nach
    // 12 Monaten zur Haelfte, Krypto mit eigenem Satz oder nach der Frist steuerfrei.
    fun verkaufsanteil(teile: List<Lot>, preis: Double, gebuehr: Double, gewinn: Double, krypto: Boolean, now: Long, r: Regel): Double {
        val haupt = r.kursSatz
        if (haupt <= 0.0 || gewinn <= 0.0 || teile.isEmpty()) return 1.0
        val menge = teile.sumOf { it.qty }
        if (menge <= 0.0) return 1.0
        val eigenKrypto = krypto && (r.e.kryptoSatz != null || r.e.kryptoFrist != null)
        var summe = 0.0
        var basis = 0.0
        for (l in teile) {
            val g = l.qty * (preis - l.price) - l.fee - gebuehr * l.qty / menge
            val satz = if (eigenKrypto) {
                val b = r.e.kryptoSatz?.let { it * r.e.kursAnteil / 10_000.0 } ?: haupt
                if (r.e.kryptoFrist != null && haeltLaenger(l.ts, now, r.e.kryptoFrist)) 0.0 else b
            } else if (r.e.frist != null) {
                if (haeltLaenger(l.ts, now, r.e.frist)) haupt * r.e.nachFrist / 100.0
                else (r.kursKurz?.let { it * r.e.kursAnteil / 10_000.0 } ?: haupt)
            } else haupt
            summe += g
            basis += g * satz / haupt
        }
        return if (summe > 0.0) max(0.0, basis / summe) else 1.0
    }

    // Jaehrliche Pauschalsteuer auf das Vermoegen (Box 3) in Euro, nur zur Anzeige; 0 ohne Pauschalbesteuerung.
    fun pauschalsteuer(r: Regel, vermoegen: Double): Double {
        val p = r.e.pauschal ?: return 0.0
        if (!vermoegen.isFinite()) return 0.0
        return max(0.0, vermoegen - p.freibetrag) * p.rendite / 100.0 * p.satz / 100.0
    }
}
