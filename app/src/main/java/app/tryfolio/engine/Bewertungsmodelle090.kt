package app.tryfolio.engine

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.pow

// [0.90] Bewertung Paket 2 und 5 (neue Modelle und Transparenz). Alles rechnet mit dem zentralen Kostensatz (Kapitalkosten.kt), keine eigenen
// Diskontsaetze. Fehlende Eingaben ergeben keinen Wert, nie eine Null. Reine Rechnung ohne Netz.
//
// Einhaengestelle (alles Weitere liegt hier):
//  - Bewertungsmodelle085.alle() haengt modelle() an die Modellliste an (zaehlende Modelle: Excess Return, EV/EBITDA-Historie; Nebenwerte: Justified P/B,
//    Buchwert ohne AOCI, Bazin, Rankia).
//  - Bewertungsmodelle085.ersetzt() nennt die Basismodelle, die ein zaehlendes Modell hier in der Spanne ersetzt (Bank: Excess Return statt Residualeinkommen).
//  - Bewertungsmodelle085.Stand.zusatz haelt die Zeilen ohne Spannenwert (DCF-Transparenz, Szenario-DCF, Bank-Kennzahlen, Kiyohara, EV/(EBITDA-Capex)).
object Bewertungsmodelle090 {

    // ---------------------------------------------------------------- Konstanten

    // Excess Return (Simply Wall St, Damodaran): Dauerwachstum der Ueberrendite hoechstens so hoch (Prozent) und mindestens so weit unter den Eigenkapitalkosten.
    // Simply Wall St setzt es auf den Zins der langen Staatsanleihe; die Obergrenze 3 % ist eine eigene Vorsicht der App.
    const val EXCESS_WACHSTUM_MAX = 3.0
    const val ABSTAND_MIN = Bewertungsmodelle.GORDON_ABSTAND_MIN
    // Nachhaltiges Wachstum im Justified P/B hoechstens so hoch (wie im Gordon-Modell)
    const val PB_WACHSTUM_MAX = Bewertungsmodelle.GORDON_WACHSTUM_MAX
    // Eigenkapitalrendite im Excess Return nach unten begrenzt (wie im Residualeinkommen)
    const val ROE_MIN = -50.0

    // DCF-Matrix: Diskontsatz plus minus einen Punkt, Endwachstum plus minus einen halben Punkt (Prozentpunkte)
    const val MATRIX_ZINS = 1.0
    const val MATRIX_WACHSTUM = 0.5
    // Hinweis, wenn Eigenkapitalkosten minus Endwachstum darunter liegen (Prozentpunkte): der Endwert hebt dann ab
    const val ABSTAND_WARNUNG = 3.0
    // Eine Zelle der Matrix mit kleinerem Abstand bleibt leer
    const val ABSTAND_NENNER_MIN = 1.0
    // Implizites RONE (Wachstum durch Reinvestitionsrate) ueber diesem Wert in Prozent gilt als unplausibel
    const val RONE_MAX = 50.0
    // Jahre fuer die Reinvestitionsrate (Mittel)
    const val REINVEST_JAHRE = 3

    // Szenario-DCF: Wachstum der ersten fuenf Jahre plus minus so viele Prozentpunkte. Eigene Wahl der App ohne Beleg (kein Konsens fuer die Streuung).
    const val SZENARIO_STREUUNG = 5.0

    // Bazin-Preisdach: Zielrendite Standard 6 % (Bazin, Brasilien, gebunden an brasilianische Zinsen, deshalb einstellbar); Jahre mit Dividende mindestens
    const val BAZIN_ZIEL = 6.0
    const val BAZIN_MIN_JAHRE = 3
    const val BAZIN_JAHRE = 5

    // Rankia: Jahre der Fortschreibung
    const val RANKIA_JAHRE = 10

    // EV/EBITDA-Historie: mindestens so viele Stichtage (Yahoo gibt vier Jahre)
    const val EVEBITDA_MIN_PUNKTE = 4
    // ASC 842 (US-GAAP) und IFRS 16 gelten fuer Geschaeftsjahre ab 2019: davor stehen Operating Leases nicht in den Schulden. Yahoos TotalDebt enthaelt
    // Leasing, die SEC-Begriffe der App (LongTermDebt, Borrowings) nicht.
    val LEASING_AB: Long = LocalDate.of(2019, 1, 1).toEpochDay()

    // Kiyohara: Anteil der Anlagewertpapiere am Net Cash (Steuer beim Verkauf)
    const val KIYOHARA_WERTPAPIERE = 0.7

    // ---------------------------------------------------------------- Typen

    enum class RoneHinweis { OK, KEINE_REINVESTITION, ZU_HOCH, UNTER_KAPITALKOSTEN }

    // rate: Anteil des Gewinns, der nicht als freier Cashflow ankommt (1 minus FCF durch Gewinn), rone in Prozent (null ohne positive Rate)
    class Reinvest(val rate: Double, val rone: Double?, val hinweis: RoneHinweis)

    // zins: Zeilen der Matrix (Diskontsatz), wachstum: Spalten (Endwachstum), matrix[zeile][spalte] je Aktie (null: Abstand zu klein oder Wert nicht positiv).
    // endwertAnteil: Barwert des Endwerts am Barwert aller Cashflows in Prozent. exitFcf: Endwert durch Cashflow im Jahr zehn. exitKgv und exitEvEbitda:
    // der Endwert, ausgedrueckt als Vielfaches des Gewinns und des EBITDA im Jahr zehn (beide im Verhaeltnis zum Cashflow wie im Mittel der Cashflow-Jahre), null ohne die Angabe.
    class DcfTransparenz(
        val zins: List<Double>, val wachstum: List<Double>, val matrix: List<List<Double?>>,
        val endwertAnteil: Double, val exitFcf: Double, val exitKgv: Double?, val exitEvEbitda: Double?,
        val abstand: Double, val abstandMin: Double, val abstandWarnung: Boolean, val reinvest: Reinvest?,
    )

    class Szenario(val baer: Double, val basis: Double, val bulle: Double, val wachstum: Double, val streuung: Double)

    // ptbv: Boersenwert durch Tangible Book Value, rotce: Gewinn der Stammaktionaere durch Tangible Book Value in Prozent, kapitalkosten: Eigenkapitalkosten des
    // Satzes, pPpnr: Boersenwert durch Vorsteuergewinn plus Kreditvorsorge. Je Groesse null, wo die Quelle sie nicht fuehrt.
    class BankKennzahlen(val ptbv: Double?, val rotce: Double?, val kapitalkosten: Double, val pPpnr: Double?)

    // netCash: Umlaufvermoegen plus 70 % der Anlagewertpapiere minus alle Verbindlichkeiten (Betrag), quote: Net Cash durch Boersenwert, cnper:
    // (Boersenwert minus Net Cash) durch Gewinn (null bei Net Cash oder Gewinn nicht positiv), mitWertpapieren: die Quelle nannte Wertpapiere
    class Kiyohara(val netCash: Double, val quote: Double, val cnper: Double?, val mitWertpapieren: Boolean, val finanzsparte: Boolean = false)

    class CapexMultiple(val evEbitdaCapex: Double, val evEbitda: Double, val capexAnteil: Double)

    class Zusatz(
        val dcf: DcfTransparenz? = null, val szenario: Szenario? = null, val bank: BankKennzahlen? = null,
        val kiyohara: Kiyohara? = null, val capex: CapexMultiple? = null,
        // [0.90] Paket 4: erwartete Rendite, Rule of X, Franchise Value (Bewertungsmodelle090Paket4)
        val rendite: Bewertungsmodelle090Paket4.ErwarteteRendite? = null, val ruleOfX: Bewertungsmodelle090Paket4.RuleOfX? = null,
        val franchise: Bewertungsmodelle090Paket4.Franchise? = null,
    ) {
        val leer: Boolean get() = dcf == null && szenario == null && bank == null && kiyohara == null && capex == null && rendite == null && ruleOfX == null && franchise == null
    }

    // Modelle der Zusatzliste, die als Nebenwert gerechnet werden und bei fehlenden Daten nicht in der Liste der fehlenden Modelle stehen
    val NEBENWERTE = setOf(
        Bewertungsmodelle085.Modell.JUSTIFIED_PB, Bewertungsmodelle085.Modell.BV_OHNE_AOCI, Bewertungsmodelle085.Modell.BAZIN, Bewertungsmodelle085.Modell.RANKIA,
        // Paket 4: die Nebenwerte
        Bewertungsmodelle085.Modell.WEISS, Bewertungsmodelle085.Modell.NNWC, Bewertungsmodelle085.Modell.NORMALISIERTER_GEWINN,
        Bewertungsmodelle085.Modell.ZEHN_CAP, Bewertungsmodelle085.Modell.PAYBACK_ZEIT, Bewertungsmodelle085.Modell.LAO_TANG, Bewertungsmodelle085.Modell.STICKER_PREIS,
        Bewertungsmodelle085.Modell.PR_RATIO,
    )

    // Modelle, die ohne Wert nicht in der Liste der fehlenden Modelle stehen: die Nebenwerte und das Total-Payout-Modell (ohne Rueckkaeufe gibt es keinen Wert)
    val OHNE_FEHLZEILE = NEBENWERTE + Bewertungsmodelle085.Modell.TOTAL_PAYOUT

    // ---------------------------------------------------------------- Hilfen

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    private fun nicht(m: Bewertungsmodelle085.Modell, g: Bewertungsmodelle085.Grund, a: List<Bewertungsmodelle085.Annahme> = emptyList()) =
        Bewertungsmodelle085.Ergebnis(m, null, a, false, g)

    // nebenwert: der Wert zaehlt nicht in die Spanne (Anzeige "Nebenwert")
    private fun mit(m: Bewertungsmodelle085.Modell, wert: Double, a: List<Bewertungsmodelle085.Annahme>, nebenwert: Boolean = false): Bewertungsmodelle085.Ergebnis =
        if (wert.isFinite() && wert > 0.0) Bewertungsmodelle085.Ergebnis(m, wert, a, true, null, nebenwert)
        else nicht(m, Bewertungsmodelle085.Grund.WERT_NEGATIV, a)

    private fun letztes(e: Bewertungsmodelle.Eingabe): Qualitaet.Jahr? = Qualitaet.einheitBereinigt(e.jahre).maxByOrNull { it.ende }

    private fun boersenwert(e: Bewertungsmodelle.Eingabe): Double? {
        val k = e.kurs?.takeIf { it > 0 && it.isFinite() } ?: return null
        val a = Bewertungsmodelle.aktienZahl(e) ?: return null
        return (k * a).takeIf { it > 0 && it.isFinite() }
    }

    // Ausschuettungsquote in Anteilen: Angabe der Quelle, sonst Dividende durch Gewinn des letzten Abschlusses; null ohne beides
    private fun ausschuettung(e: Bewertungsmodelle.Eingabe): Double? {
        if (e.ausschuettung.isFinite() && e.ausschuettung in 1.0..100.0) return e.ausschuettung / 100.0
        val l = letztes(e) ?: return null
        val d = ok(l.dividenden)?.takeIf { it >= 0.0 } ?: return null
        val n = ok(l.nettogewinn)?.takeIf { it > 0.0 } ?: return null
        return (d / n).coerceIn(0.0, 1.0)
    }

    // Nachhaltiges Wachstum in Prozent fuer den Justified P/B: Eigenkapitalrendite mal Einbehaltung (Damodaran), ohne Quote das Wachstum der Historie;
    // hoechstens PB_WACHSTUM_MAX und r minus ABSTAND_MIN, nie unter null.
    fun nachhaltigesWachstum(roe: Double, ausschuettung: Double?, historie: Double?, r: Double): Double {
        val roh = if (ausschuettung != null && roe > 0) roe * (1.0 - ausschuettung) else historie ?: 0.0
        return roh.coerceIn(0.0, minOf(PB_WACHSTUM_MAX, r - ABSTAND_MIN))
    }

    // ---------------------------------------------------------------- Modelle in der Spanne und Nebenwerte

    // Alle Modelle dieses Pakets in der Reihenfolge der Anzeige. Bank-Modelle nur bei Banken und Versicherern, EV/EBITDA nur bei Gattung NORMAL.
    fun modelle(e: Bewertungsmodelle.Eingabe): List<Bewertungsmodelle085.Ergebnis> = listOf(
        excessReturn(e), justifiedPb(e), buchwertOhneAoci(e), evEbitdaHistorie(e), bazin(e), rankia(e),
    )

    // Excess Return (Simply Wall St, https://raw.githubusercontent.com/SimplyWallSt/Company-Analysis-Model/master/MODEL.markdown, nach Damodaran,
    // Valuing Financial Service Firms 2009):
    //   Ueberrendite = (Eigenkapitalrendite minus Eigenkapitalkosten) mal Buchwert, Endwert = Ueberrendite durch (Kosten minus Wachstum),
    //   Wert je Aktie = Buchwert + Endwert. Die Ueberrendite bleibt ewig, waechst mit g (hoechstens EXCESS_WACHSTUM_MAX, nie ueber dem Zins).
    // Handrechnung: Buchwert 100, Rendite 15 %, Kosten 10 %, g 2 %: Ueberrendite 5, Endwert 5 durch 0,08 gleich 62,5, Wert 162,5.
    // Bei Banken und Versicherern zaehlt dieses Modell in der Spanne statt des Residualeinkommens (gleiche Modellfamilie, sonst doppelt).
    fun excessReturn(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.EXCESS_RETURN
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val bw = Bewertungsmodelle.buchwert(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roh = Bewertungsmodelle.ekRenditeMittel(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roe = roh.coerceAtLeast(ROE_MIN)
        val satz = Kapitalkosten.satz(e)
        val r = satz.eigenkapital
        val g = satz.zins.coerceIn(0.0, minOf(EXCESS_WACHSTUM_MAX, r - ABSTAND_MIN))
        val ueber = bw * (roe - r) / 100.0
        // [0.90] Eine negative Ueberrendite waechst nicht mit g: sonst sinkt der Wert, je hoeher das Wachstum (Deutsche Bank)
        val gWirkt = if (ueber < 0.0) 0.0 else g
        val wert = bw + ueber / ((r - gWirkt) / 100.0)
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.BUCHWERT_JE_AKTIE, bw, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, roe, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DISKONTSATZ, r),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, gWirkt),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.UEBERRENDITE_JE_AKTIE, ueber),
            ) + Bewertungsmodelle085.satzAnnahmen(satz),
        )
    }

    // Justified P/B (Damodaran, https://pages.stern.nyu.edu/~adamodar/podcasts/valUGspr19/session19slides.pdf): KBV = (Rendite minus g) durch (Kosten minus g),
    // Wert je Aktie = KBV mal Buchwert je Aktie. g ist das nachhaltige Wachstum (Rendite mal Einbehaltung, hoechstens 4 % und r minus 3 Punkte).
    // Handrechnung: Rendite 12 %, Ausschuettung 40 % (g 7,2 %, gedeckelt auf 4 %), Kosten 9 %, Buchwert 50: (12 minus 4) durch (9 minus 4) gleich 1,6, Wert 80.
    // Nebenwert: das Excess-Return-Modell rechnet mit derselben Familie und zaehlt.
    fun justifiedPb(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.JUSTIFIED_PB
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val bw = Bewertungsmodelle.buchwert(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roe = Bewertungsmodelle.ekRenditeMittel(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val satz = Kapitalkosten.satz(e)
        val r = satz.eigenkapital
        val g = nachhaltigesWachstum(roe, ausschuettung(e), Bewertungsmodelle.wachstum(e), r)
        val kbv = (roe - g) / (r - g)
        return mit(
            m, kbv * bw,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.BUCHWERT_JE_AKTIE, bw, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, roe, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, g),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.FAIRES_KBV, kbv),
            ) + Bewertungsmodelle085.satzAnnahmen(satz),
            nebenwert = true,
        )
    }

    // Buchwert ohne AOCI (Banken und Versicherer): bereinigter Buchwert BV = Eigenkapital der Stammaktionaere minus Eigenkapitaleffekt ohne Gewinnruecklage
    // (Yahoo GainsLossesNotAffectingRetainedEarnings, die Entsprechung zum AOCI); Wert je Aktie = (NI durch BV minus g) durch (r minus g) mal BV durch Aktien.
    // Hartford, Lincoln National und ProAssurance melden diesen Buchwert selbst (https://www.sec.gov/Archives/edgar/data/874766/000087476626000079/ex991earningsnewsrelease93.htm),
    // eine Studie zur Prognosekraft liegt nicht vor: Nebenwert. Fehlt das Feld (zum Beispiel Allianz), gibt es keinen Wert.
    // Handrechnung: Eigenkapital 1000, AOCI minus 100, BV 1100, Gewinn 110 (Rendite 10 %), g 4 %, Kosten 9 %, 10 Aktien: (10 minus 4) durch (9 minus 4) mal 1100 durch 10 gleich 132.
    fun buchwertOhneAoci(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.BV_OHNE_AOCI
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.aktienZahl(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val l = letztes(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ek = ok(l.eigenkapitalStamm) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val aoci = ok(l.aoci) ?: return nicht(m, Bewertungsmodelle085.Grund.KEIN_AOCI)
        val bv = ek - aoci
        if (!(bv > 0)) return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ni = ok(l.nettogewinnStamm) ?: ok(l.nettogewinn) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roe = ni / bv * 100.0
        val satz = Kapitalkosten.satz(e)
        val r = satz.eigenkapital
        val g = nachhaltigesWachstum(roe, ausschuettung(e), Bewertungsmodelle.wachstum(e), r)
        val wert = (roe - g) / (r - g) * bv / a
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.BUCHWERT_BEREINIGT, bv / a, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, roe, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, g),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.AOCI_JE_AKTIE, aoci / a),
            ) + Bewertungsmodelle085.satzAnnahmen(satz),
            nebenwert = true,
        )
    }

    // EV/EBITDA gegen die eigene Historie: Median des Vielfachen (Unternehmenswert durch EBITDA) an den Stichtagen mal EBITDA heute, minus Schulden, plus Kasse,
    // je Aktie. EBITDA = EBIT plus Abschreibungen (Ersatz fuer das seit Dezember 2026 leere Yahoo-Feld, Historie078.ebitdaKette). Quelle der Stichtage: die
    // SEC-Reihen (nur US-Firmen, die Seite reicht sie in Eingabe.ebitdaBasen), sonst die Jahresabschluesse mit mindestens vier Stichtagen.
    // Leasing: Yahoos Schulden enthalten Leasingverbindlichkeiten, bei US-GAAP vor 2019 noch nicht (ASC 842): Stichtage davor zaehlen bei dieser Quelle nicht
    // (LEASING_AB). Die SEC-Begriffe der App (LongTermDebt, Borrowings) enthalten kein Leasing, dort gilt jedes Jahr.
    fun evEbitdaHistorie(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.EV_EBITDA_HISTORIE
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.aktienZahl(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        // [0.90] Der Median des Bands der Seite (gleiche Quelle, gleiche Wochenreihe) hat Vorrang. Ohne Band: die SEC-Stichtage; haben sie nicht genug
        // Stichtage mit EBITDA (Microsoft, Exxon: kein Operating Income oder keine Abschreibung), die Jahresabschluesse, nie eine leere Zeile.
        val band = e.historie[Historie078.Art.EV_EBITDA]?.takeIf { it.median > 0 && it.median.isFinite() && it.n >= EVEBITDA_MIN_PUNKTE }
        if (band == null && e.kursHistorie.isEmpty()) return nicht(m, Bewertungsmodelle085.Grund.KEINE_KURSHISTORIE)
        if (band == null && GewinnSchnitt.splitUngeklaert(e.jahre, e.splits, a)) return nicht(m, Bewertungsmodelle085.Grund.SPLIT)
        var sec = e.ebitdaBasen.isNotEmpty() && e.ebitdaBasenSec
        fun multiplikatoren(roh: List<Historie078.Basis>, quelleSec: Boolean): List<Historie078.Punkt> {
            val basen = if (quelleSec) roh else roh.filter { it.tag >= LEASING_AB }
            return Historie078.reihe(Historie078.Art.EV_EBITDA, basen, e.kursHistorie, 1.0)
                .filter { it.wert.isFinite() && it.wert > 0.0 && it.wert <= Bewertungsmodelle.EV_EBIT_OBERGRENZE }
        }
        var mult = if (band != null) emptyList() else multiplikatoren(if (e.ebitdaBasen.isNotEmpty()) e.ebitdaBasen else Historie078.basenAusJahren(e.jahre, e.splits, a), sec)
        if (band == null && mult.size < EVEBITDA_MIN_PUNKTE && sec) {
            sec = false
            mult = multiplikatoren(Historie078.basenAusJahren(e.jahre, e.splits, a), false)
        }
        if (band == null && mult.size < EVEBITDA_MIN_PUNKTE) return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_STICHTAGE)
        val med = band?.median ?: Bewertungsmodelle.median(mult.map { it.wert }) ?: return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_STICHTAGE)
        // [0.90] Jahre, die die Historie abdeckt (nicht die Zahl der Stichtage): erste bis letzte Woche des Bands, sonst erster bis letzter Stichtag plus ein Bericht
        val jahre = if (band != null) Bewertungsmodelle.bandJahre(band) else if (mult.size < 2) mult.size.toDouble() else (mult.last().tag - mult.first().tag) / 365.25 + 1.0
        val l = letztes(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ebit = ok(e.ebitTtm) ?: ok(l.ebit) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val da = ok(l.abschreibungen)?.let { abs(it) } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ebitda = ebit + da
        if (!(ebitda > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEIN_EBITDA)
        val heute = Bewertungsmodelle.nettoHeute(e)
        val schuld = heute?.first ?: ok(l.gesamtschulden) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val kasse = heute?.second ?: ok(l.kasse) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val wert = (med * ebitda - schuld + kasse) / a
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EV_EBITDA, med, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, jahre, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.LEASING, if (sec) 0.0 else 1.0),
            ),
        )
    }

    // Dividende je Aktie der letzten Jahre mit Dividende (Aktienzahl auf heutige Aktien umgerechnet), aelteste zuerst
    private fun dividendenJeAktie(e: Bewertungsmodelle.Eingabe): List<Double> {
        val a = Bewertungsmodelle.aktienZahl(e)
        return Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }.mapNotNull { x ->
            val d = ok(x.dividenden)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val st = GewinnSchnitt.aktienHeute(x, e.splits, a) ?: a ?: return@mapNotNull null
            (d / st).takeIf { it.isFinite() && it > 0.0 }
        }.takeLast(BAZIN_JAHRE)
    }

    // Bazin-Preisdach (Decio Bazin, Brasilien; Status Invest und Investidor10 zeigen es als "preco teto", https://investidor10.com.br/conteudo/preco-justo-das-acoes-graham-x-bazin-103692/):
    // Preisdach = mittlere Dividende je Aktie der letzten fuenf Jahre (bei kuerzerer Reihe der ganze Zeitraum, mindestens drei Jahre) durch die Zielrendite.
    // Die 6 % sind an brasilianische Zinsen gebunden und einstellbar. Konvention ohne Renditebeleg: Nebenwert. Verwandt mit Gordon bei g gleich 0.
    // Handrechnung: Dividenden je Aktie 1,0, 1,2, 1,4 (Mittel 1,2), Ziel 6 %: 1,2 durch 0,06 gleich 20.
    fun bazin(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.BAZIN
        val ziel = e.bazinZiel.takeIf { it.isFinite() && it > 0.0 } ?: BAZIN_ZIEL
        val d = dividendenJeAktie(e)
        if (d.isEmpty()) return nicht(m, Bewertungsmodelle085.Grund.KEINE_DIVIDENDE)
        if (d.size < BAZIN_MIN_JAHRE) return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE)
        val mittel = d.average()
        return mit(
            m, mittel / (ziel / 100.0),
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DIVIDENDE_JE_AKTIE, mittel, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.ZIELRENDITE, ziel, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, d.size.toDouble()),
            ),
            nebenwert = true,
        )
    }

    // Rankia-Halbwachstum (Rankia-Blog "Toros, osos y borricos", 25.08.2006): Gewinn je Aktie zehn Jahre mit dem halben bisherigen Wachstum fortschreiben,
    // mal das mittlere historische KGV, mit den Eigenkapitalkosten des zentralen Satzes abgezinst (der Blog nennt die Anleiherendite, die App rechnet mit einem Satz).
    // Handrechnung: Gewinn 2, Wachstum 10 % (halb 5 %), KGV 15, Kosten 9 %: 2 mal 1,05^10 mal 15 durch 1,09^10 gleich 20,64.
    // Konvention ohne Renditebeleg, dem KGV-Historienmodell verwandt: Nebenwert.
    fun rankia(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.RANKIA
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val eps = Bewertungsmodelle.gewinnJeAktie(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val kgv = Bewertungsmodelle.kgvHistorie(e)
        val med = kgv.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.KGV }?.wert?.takeIf { kgv.anwendbar && it > 0.0 }
            ?: return nicht(m, if (e.kursHistorie.isEmpty()) Bewertungsmodelle085.Grund.KEINE_KURSHISTORIE else Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE)
        val g = Bewertungsmodelle.wachstum(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val satz = Kapitalkosten.satz(e)
        val r = satz.eigenkapital
        val halb = g / 2.0
        val wert = eps * (1.0 + halb / 100.0).pow(RANKIA_JAHRE) * med / (1.0 + r / 100.0).pow(RANKIA_JAHRE)
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, halb, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV, med, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_JE_AKTIE, eps),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, RANKIA_JAHRE.toDouble()),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DISKONTSATZ, r),
            ) + Bewertungsmodelle085.satzAnnahmen(satz),
            nebenwert = true,
        )
    }

    // ---------------------------------------------------------------- Zeilen ohne Spannenwert

    fun zusatz(e: Bewertungsmodelle.Eingabe): Zusatz {
        if (e.jeAktieGesperrt) return Zusatz()
        return Zusatz(
            dcf = dcfTransparenz(e), szenario = szenario(e), bank = bankKennzahlen(e), kiyohara = kiyohara(e), capex = evEbitdaCapex(e),
            rendite = Bewertungsmodelle090Paket4.erwarteteRendite(e), ruleOfX = Bewertungsmodelle090Paket4.ruleOfX(e), franchise = Bewertungsmodelle090Paket4.franchise(e),
        )
    }

    // Liegt der Abstand zwischen Kosten und Endwachstum unter ABSTAND_WARNUNG? Der Endwert waechst dann stark (der Nenner nahe null).
    fun abstandWarnung(r: Double, gt: Double): Boolean = (r - gt) < ABSTAND_WARNUNG

    // Wertvergleich je Aktie des DCF bei geaendertem Satz und Endwachstum; null, wenn der Abstand zu klein ist oder der Wert nicht positiv
    private fun dcfWert(b: Bewertungsmodelle.DcfBasis, g: Double, r: Double, gt: Double): Double? {
        if (!(r - gt >= ABSTAND_NENNER_MIN)) return null
        val k = Bewertungsmodelle.dcfKern(b.basis, g, r, gt)
        return (k.summe + k.ende + b.kasseJeAktie).takeIf { it.isFinite() && it > 0.0 }
    }

    // Transparenz des DCF (Damodaran, "Terminal Value: The tail that wags the dog": Endwert oft drei Viertel und mehr,
    // https://pages.stern.nyu.edu/~adamodar/pdfiles/country/TerminalValue.pdf):
    //  - Endwert-Anteil: Barwert des Endwerts durch Barwert aller Cashflows (ohne Kasse), in Prozent.
    //  - Matrix: Diskontsatz plus minus MATRIX_ZINS, Endwachstum plus minus MATRIX_WACHSTUM, Mitte gleich DCF-Wert.
    //  - Exit-Vielfache: Endwert im Jahr zehn durch den Cashflow (und, soweit bekannt, durch Gewinn und EBITDA des Jahres zehn, die im selben Verhaeltnis zum Cashflow
    //    stehen wie im Mittel derselben Jahre, nicht wie der Gewinn von heute).
    //  - Reinvestition (McKinsey, Valuation: Wert = NOPLAT mal (1 minus g/RONIC) durch (WACC minus g)): Rate = 1 minus FCF durch Gewinn (Mittel der Jahre),
    //    implizites RONE = Endwachstum durch Rate. Hinweis bei Rate nicht positiv, RONE ueber 50 % oder unter den Eigenkapitalkosten (bei Endwachstum ueber null).
    // Handrechnung der Anteile: basis 100, g 0, gt 0, r 10: Endwert-Barwert 385,54 von 1000 gleich 38,55 %, Exit-Vielfaches 1/0,10 gleich 10.
    fun dcfTransparenz(e: Bewertungsmodelle.Eingabe): DcfTransparenz? {
        if (!Bewertungsrouter.passt(e, Bewertungsmodelle.Modell.DCF)) return null
        val b = Bewertungsmodelle.dcfBasis(e).first ?: return null
        val r = b.satz.eigenkapital
        val gt = Bewertungsmodelle.DCF_DAUERWACHSTUM
        val k = Bewertungsmodelle.dcfKern(b.basis, b.g, r, gt)
        val barwert = k.summe + k.ende
        if (!(barwert > 0.0)) return null
        val zins = listOf(r - MATRIX_ZINS, r, r + MATRIX_ZINS)
        val wachstum = listOf(gt - MATRIX_WACHSTUM, gt, gt + MATRIX_WACHSTUM)
        val matrix = zins.map { z -> wachstum.map { w -> dcfWert(b, b.g, z, w) } }
        val multiplikator = (1.0 + gt / 100.0) / ((r - gt) / 100.0)
        // Gewinn und EBITDA auf derselben Basis wie der Cashflow (Mittel derselben Jahre), sonst vergliche der Mittelwert mit dem Gewinn von heute
        val exitKgv = gewinnBasisJeAktie(e, b)?.let { multiplikator * b.basis / it }
        val l = letztes(e)
        val ebitda = ebitdaBasis(e)
        val exitEv = ebitda?.let { eb ->
            val schuld = Bewertungsmodelle085.schuldenAktuell(e, l)
            val kasse = Bewertungsmodelle085.kasseAktuell(e, l)
            // Endwert der Aktionaere im Jahr zehn gesamt plus heutige Nettoschulden (bleiben als Annahme gleich), durch EBITDA im Jahr zehn
            val tv = multiplikator * b.basis * b.aktien * k.faktor
            ((tv + schuld - kasse) / (eb * k.faktor)).takeIf { it.isFinite() && it > 0.0 }
        }
        // kleinster Abstand in der Matrix: niedrigster Diskontsatz, hoechstes Endwachstum
        val abstandMin = (r - MATRIX_ZINS) - (gt + MATRIX_WACHSTUM)
        return DcfTransparenz(
            zins, wachstum, matrix, k.ende / barwert * 100.0, multiplikator, exitKgv, exitEv,
            r - gt, abstandMin, abstandWarnung(abstandMin, 0.0), reinvest(e, gt, r),
        )
    }

    // Gewinn je Aktie auf der Basis des DCF-Cashflows: Mittel der Nettogewinne derselben Jahre, mit denselben Aktien geteilt. Im letzten Jahr zaehlt der
    // laufende Gewinn je Aktie (Kurs durch KGV), wo der Cashflow laufend ist. Null bei Verlust, fehlendem Gewinn eines Jahres oder Mittel nicht positiv.
    // Handrechnung: Cashflow 2, 4, 12 gleich Mittel 6, Gewinn 3, 6, 15 gleich Mittel 8: Verhaeltnis 0,75, bei Endwertvielfachem 10 ergibt das ein Exit-KGV von 7,5
    // (der Gewinn von heute 15 gaebe 4 und liesse den Mittelwert gegen den Spitzenwert antreten).
    private fun gewinnBasisJeAktie(e: Bewertungsmodelle.Eingabe, b: Bewertungsmodelle.DcfBasis): Double? {
        if (e.verlust) return null
        val j = e.jahre.sortedBy { it.ende }.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE)
        val werte = ArrayList<Double>()
        for ((i, x) in j.withIndex()) {
            val letztes = i == j.lastIndex
            val fcf = (if (letztes) x.freierCashflowLaufend ?: x.freierCashflow else x.freierCashflow)?.takeIf { it.isFinite() } ?: continue
            val laufend = if (letztes && x.freierCashflowLaufend != null) Bewertungsmodelle.gewinnJeAktie(e) else null
            werte.add(laufend ?: (ok(x.nettogewinn)?.let { it / b.aktien } ?: return null))
        }
        return werte.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() && it > 0.0 }
    }

    // EBITDA (EBIT plus Abschreibungen) als Mittel der Jahre des DCF-Cashflows (die Jahre mit Angabe), null ohne Angabe oder bei Mittel nicht positiv
    private fun ebitdaBasis(e: Bewertungsmodelle.Eingabe): Double? {
        val j = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE)
        val w = j.mapNotNull { x -> ok(x.ebit)?.let { eb -> ok(x.abschreibungen)?.let { da -> eb + abs(da) } } }
        return w.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() && it > 0.0 }
    }

    // Reinvestitionsrate und implizites RONE aus dem Mittel der letzten Jahre mit Gewinn und freiem Cashflow
    fun reinvest(e: Bewertungsmodelle.Eingabe, gt: Double, r: Double): Reinvest? {
        val j = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }.takeLast(REINVEST_JAHRE)
        var fcf = 0.0
        var ni = 0.0
        var n = 0
        for (x in j) {
            val f = ok(x.freierCashflow) ?: ok(Kapitalkennzahlen.freierCashflow(x)) ?: continue
            val g = ok(x.nettogewinn) ?: continue
            fcf += f; ni += g; n++
        }
        if (n == 0 || !(ni > 0.0)) return null
        val rate = 1.0 - fcf / ni
        if (!(rate > 0.0)) return Reinvest(rate, null, RoneHinweis.KEINE_REINVESTITION)
        val rone = gt / rate
        val hinweis = when {
            rone > RONE_MAX -> RoneHinweis.ZU_HOCH
            gt > 0.0 && rone < r -> RoneHinweis.UNTER_KAPITALKOSTEN
            else -> RoneHinweis.OK
        }
        return Reinvest(rate, rone, hinweis)
    }

    // Szenario-DCF: dasselbe DCF mit dem Wachstum der ersten fuenf Jahre minus und plus SZENARIO_STREUUNG Prozentpunkte (Baer, Bulle), Basis unveraendert.
    // Eine Bandbreite, kein Spannenwert und keine Wahrscheinlichkeiten (keine Pseudopraezision).
    fun szenario(e: Bewertungsmodelle.Eingabe): Szenario? {
        if (!Bewertungsrouter.passt(e, Bewertungsmodelle.Modell.DCF)) return null
        val b = Bewertungsmodelle.dcfBasis(e).first ?: return null
        val r = b.satz.eigenkapital
        val gt = Bewertungsmodelle.DCF_DAUERWACHSTUM
        val basis = dcfWert(b, b.g, r, gt) ?: return null
        val baer = dcfWert(b, b.g - SZENARIO_STREUUNG, r, gt) ?: return null
        val bulle = dcfWert(b, b.g + SZENARIO_STREUUNG, r, gt) ?: return null
        return Szenario(baer, basis, bulle, b.g, SZENARIO_STREUUNG)
    }

    // P/TBV gegen ROTCE und P/PPNR bei Banken und Versicherern. ROTCE = Gewinn der Stammaktionaere des letzten Geschaeftsjahrs durch den Tangible Book Value des juengsten Quartals (sonst des Jahres).
    // PPNR (Pre-Provision Net Revenue) = Vorsteuergewinn plus Kreditvorsorge (Aufwand); Yahoo fuehrt beide, bei Versicherern fehlt die Kreditvorsorge.
    // Handrechnung: Boersenwert 300, TBV 100, Gewinn Stamm 20: P/TBV 3,0, ROTCE 20 %; Vorsteuer 28 plus Vorsorge 7 gleich PPNR 35: P/PPNR 300/35 gleich 8,57.
    fun bankKennzahlen(e: Bewertungsmodelle.Eingabe): BankKennzahlen? {
        if (!Bewertungsrouter.passt(e, Bewertungsmodelle085.Modell.EXCESS_RETURN)) return null
        val l = letztes(e) ?: return null
        val bw = boersenwert(e)
        // [0.90] Tangible Book Value des juengsten Quartals vor dem des Geschaeftsjahrs: der Boersenwert ist von heute (Allianz 4,1x statt 3,8x)
        val tbv = ok(l.sachBuchwertQuartal)?.takeIf { it > 0.0 } ?: ok(l.sachBuchwert)?.takeIf { it > 0.0 }
        val ni = ok(l.nettogewinnStamm) ?: ok(l.nettogewinn)
        val ptbv = if (bw != null && tbv != null) bw / tbv else null
        val rotce = if (tbv != null && ni != null) ni / tbv * 100.0 else null
        val ppnr = ok(l.vorsteuergewinn)?.let { v -> ok(l.kreditvorsorge)?.let { v + it } }?.takeIf { it > 0.0 }
        val pPpnr = if (bw != null && ppnr != null) bw / ppnr else null
        if (ptbv == null && rotce == null && pPpnr == null) return null
        return BankKennzahlen(ptbv, rotce, Kapitalkosten.eigenkapital(e), pPpnr)
    }

    // Kiyohara-Net-Cash (Diamond Online, https://diamond.jp/articles/-/399871; kabukiso, https://kabukiso.com/column/security/monex_scouter_net_cash.html):
    //   Net Cash = Umlaufvermoegen + 70 % der Anlagewertpapiere minus alle Verbindlichkeiten (70 % wegen der Steuer beim Verkauf der Wertpapiere),
    //   Net-Cash-Quote = Net Cash durch Boersenwert (1 heisst: das Unternehmen ist zum Nulltarif zu haben),
    //   CNPER = (Boersenwert minus Net Cash) durch Gewinn, gleich KGV mal (1 minus Quote); nur bei positivem Net Cash und Gewinn.
    // Widerspruch der Quellen: ny-o.biz nennt "Umlaufvermoegen minus Vorraete", Diamond und kabukiso ziehen keine Vorraete ab. Die App folgt den zwei, kein Vorratsabzug.
    // Wertpapiere: Yahoo AvailableForSaleSecurities, sonst InvestmentinFinancialAssets, sonst InvestmentsAndAdvances; ohne das Feld steht der Zusatz ohne Wertpapiere.
    // Handrechnung: Umlauf 500, Wertpapiere 200 (70 % gleich 140), Verbindlichkeiten 400: Net Cash 240; Boersenwert 600: Quote 0,40; Gewinn 40: CNPER (600 minus 240) durch 40 gleich 9.
    fun kiyohara(e: Bewertungsmodelle.Eingabe): Kiyohara? {
        if (!Bewertungsrouter.passt(e, Bewertungsmodelle.Modell.NETNET)) return null
        val l = letztes(e) ?: return null
        val bw = boersenwert(e) ?: return null
        val ca = ok(l.umlaufvermoegen) ?: return null
        val tl = ok(l.verbindlichkeiten) ?: return null
        val wp = ok(l.wertpapiere)?.takeIf { it >= 0.0 }
        val netCash = ca + KIYOHARA_WERTPAPIERE * (wp ?: 0.0) - tl
        val a = Bewertungsmodelle.aktienZahl(e)
        val eps = Bewertungsmodelle.gewinnJeAktie(e)
        val ni = if (eps != null && a != null) eps * a else ok(l.nettogewinn)
        val cnper = if (netCash > 0.0 && ni != null && ni > 0.0) (bw - netCash) / ni else null
        return Kiyohara(netCash, netCash / bw, cnper, wp != null, Bewertungsrouter.finanzsparte(e))
    }

    // Kapitalintensive Branchen: Versorger, Telekom, Industrie (Yahoo-Sektor und Branche)
    fun kapitalintensiv(sektor: String, branche: String): Boolean {
        val s = sektor.lowercase()
        val b = branche.lowercase()
        return s.contains("utilities") || s.contains("industrials") || b.contains("telecom")
    }

    // EV/(EBITDA minus Capex) fuer kapitalintensive Branchen: der Unternehmenswert gegen das, was nach den Investitionen vom EBITDA bleibt.
    // EBITDA und Capex aus dem letzten Abschluss, Unternehmenswert aus Boersenwert heute plus Schulden minus Kasse. Nur bei positivem Nenner.
    // Handrechnung: Unternehmenswert 1000, EBITDA 200, Capex 80: 1000 durch 120 gleich 8,33 (EV/EBITDA 5,0, Capex 40 % des EBITDA).
    fun evEbitdaCapex(e: Bewertungsmodelle.Eingabe): CapexMultiple? {
        if (!Bewertungsrouter.passt(e, Bewertungsmodelle.Modell.EV_EBIT_HISTORIE) || !kapitalintensiv(e.sektor, e.branche)) return null
        val l = letztes(e) ?: return null
        val bw = boersenwert(e) ?: return null
        val ebit = ok(l.ebit) ?: return null
        val da = ok(l.abschreibungen)?.let { abs(it) } ?: return null
        val capex = ok(l.capex)?.let { abs(it) } ?: return null
        val ebitda = ebit + da
        if (!(ebitda > 0.0) || !(ebitda - capex > 0.0)) return null
        val heute = Bewertungsmodelle.nettoHeute(e)
        val schuld = heute?.first ?: ok(l.gesamtschulden) ?: return null
        val kasse = heute?.second ?: ok(l.kasse) ?: return null
        val ev = bw + schuld - kasse
        if (!(ev > 0.0)) return null
        return CapexMultiple(ev / (ebitda - capex), ev / ebitda, capex / ebitda * 100.0)
    }
}
