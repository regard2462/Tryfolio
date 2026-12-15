package app.tryfolio.engine

import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

// [0.85] Erweiterte Bewertungs- und Qualitaetsmodelle (100 % aus vorhandenen Abschluss-, Kurs- und Laenderdaten):
//  1. EV/FCF-Historie, Entity-FCF-Yield-Modell (inkl. Nettokasse/Schulden) und Entity-FCF-Reverse-DCF
//  2. ROIC-WACC-Spread & EVA-Bewertung (mit dynamischem WACC inkl. Damodaran-Laenderpraemie)
//  3. REIT-spezifisches P/FFO- und AFFO-Discount-Modell (FFO = Nettogewinn + Abschreibungen)
//  4. 2-Phasen-Dividend-H-Model (Fuller-Hsia) + Total Shareholder Yield (Dividende + Rueckkaeufe) & Chowder-Zahl
//  5. Rule of 40 (Software/SaaS) + Ohlson O-Score (1980, krisenfester Insolvenz-Score auch fuer Buyback-Konzerne)
// Reine Rechnung ohne Netzabruf und ohne Android-Abhaengigkeiten.
object Bewertungsmodelle085 {

    // ---------------------------------------------------------------- Konstanten

    const val WACC_MIN = 5.0
    const val WACC_MAX = 15.0
    const val STANDARD_STEUER = 0.25
    // [0.90] Obergrenze des Steuersatzes, mit dem Zinsen nach Steuern zurueckkommen (Yahoo-Pfad und SEC-Reihe rechnen mit demselben Satz)
    const val STEUER_MAX = 0.40

    // [0.90] Effektiver Steuersatz eines Jahres: Steueraufwand durch Ergebnis vor Steuern, auf 0 bis 40 % begrenzt; ohne positives Vorsteuerergebnis oder ohne Angabe 25 %.
    // satz: schon gebildeter Satz des Jahres (Yahoo: annualTaxRateForCalcs), gilt wie der Quotient aus Steueraufwand und Vorsteuerergebnis
    fun effektiverSteuersatz(steuer: Double? = null, vorSteuern: Double? = null, satz: Double? = null): Double {
        val q = if (steuer != null && vorSteuern != null && steuer.isFinite() && vorSteuern.isFinite() && vorSteuern > 0.0) steuer / vorSteuern else satz
        return q?.takeIf { it.isFinite() }?.coerceIn(0.0, STEUER_MAX) ?: STANDARD_STEUER
    }

    const val EV_FCF_OBERGRENZE = 120.0
    const val FCF_WACHSTUM_MAX = 20.0
    const val FCF_DAUERWACHSTUM = 2.5
    const val FCF_PHASE = 5
    const val REVERSE_DCF_MIN = -30.0
    const val REVERSE_DCF_MAX = 80.0

    // Persistenz der Ueberrendite im EVA-Modell: eigene Wahl der App ohne Beleg (das Residualeinkommen nutzt 0,9 nach der S-RIM-Methode,
    // siehe Bewertungsmodelle.RESIDUAL_BLEIBT). Bleibt bei 0,75, bis eine Quelle vorliegt.
    const val EVA_OMEGA = 0.75
    const val EVA_ROIC_MAX = 50.0

    const val REIT_P_FFO_OBERGRENZE = 80.0
    const val REIT_WACHSTUM_MAX = 8.0
    const val REIT_DAUERWACHSTUM = 2.0
    const val REIT_CAPEX_ANTEIL_MAX = 0.25
    const val REIT_AFFO_RUECKFALL = 0.85

    const val H_MODEL_HALBWERTSZEIT = 5.0
    const val H_MODEL_G_LANG = 2.5
    const val H_MODEL_G_KURZ_MAX = 12.0
    const val H_MODEL_ABSTAND_MIN = 2.5

    const val RULE40_STARK = 40.0
    const val RULE40_SOLIDE = 25.0

    // Ohlson (1980, Journal of Accounting Research 18(1), 109 bis 131): US-GNP-Preisindex (Basis 1968 = 100, fortgeschrieben auf heutiges
    // Preisniveau). Die Koeffizienten sind die Originalwerte der Studie (Daten 1970 bis 1976); fuer heutige Firmen sind sie nicht neu geschaetzt.
    // [0.90] Gefahr ab O > 0, das ist P = 1/(1+e^-O) > 50 % (https://metricgate.com/docs/ohlson-o-score-bankruptcy/); vorher 0,38 (P > 59 %) ohne Beleg.
    const val OHLSON_GNP_INDEX = 700.0
    // [0.90] Einheit der Bilanzsumme im SIZE-Term: US-Dollar (Einheiten), geteilt durch den GNP-Preisindex (1968 gleich 100); Bilanzen in anderer Waehrung werden zuerst
    // in Dollar umgerechnet. Begruendung (15.12.2026, zweite Runde): Den Wortlaut der Studie konnte kein abrufbarer Text belegen (JSTOR, Scribd und Semantic Scholar
    // sperren, die Kopie bei Ryerson hat kein gueltiges Zertifikat); die Nachbauten nennen Dollar (FinanceToolkit: "in the units of the statements"; Replikation an der
    // CBS: Mittel von SIZE 13,4, also Dollar; ein Kommentar im fonrex-Issue 91: "total assets are in dollars, as Ohlson (1980) writes", nicht am Text geprueft). Entscheidend ist die
    // Probe mit den Zahlen der Studie selbst: Ihre Grenze liegt bei P = 3,8 % (O = minus 3,23). Ein gesunder Industriekonzern (Schulden 45 % der Bilanzsumme, Umlauf-
    // quote 0,25, Gewinn 5 % der Bilanzsumme) hat vor dem SIZE-Term O = 0,45 und SIZE bei Bilanzsumme 60 Mio. Dollar durch Index 130: in Dollar 13,0 (O minus 4,9, P 0,8 %),
    // in Tausend 6,1 (P 11 %, ueber der Grenze), in Millionen minus 0,8 (P 68 %). Nur Dollar haelt gesunde Firmen unter der Grenze der Studie. Bei SAP: 0,09 % in Dollar,
    // 10 % in Millionen.
    const val OHLSON_EINHEIT = 1.0
    const val OHLSON_GEFAHR_AB = 0.0
    const val OHLSON_AUFMERKSAM_AB = -1.0

    // ---------------------------------------------------------------- Typen

    // gesamt: zaehlt der Modellwert in die Gesamtspanne (Rule-of-40-EV/Umsatz ist eine indikative Orientierung fuer SaaS).
    enum class Modell(val gesamt: Boolean = true) {
        EV_FCF_HISTORIE,
        FCF_YIELD,
        EVA,
        REIT_P_FFO,
        REIT_AFFO,
        DIVIDEND_H_MODEL,
        RULE_OF_40_EV_UMSATZ(false),
        // [0.90] Paket 2 und 5 (Bewertungsmodelle090): Excess Return ersetzt bei Banken das Residualeinkommen in der Spanne, EV/EBITDA-Historie zaehlt;
        // die uebrigen sind Nebenwerte (zaehlen nicht)
        EXCESS_RETURN,
        EV_EBITDA_HISTORIE,
        JUSTIFIED_PB(false),
        BV_OHNE_AOCI(false),
        BAZIN(false),
        RANKIA(false),
        // [0.90] Paket 4 und 5 (Bewertungsmodelle090Paket4): Forward-KGV zaehlt, Total Payout zaehlt oder ist Nebenwert (siehe Ergebnis.nebenwert),
        // die uebrigen sind Nebenwerte
        FORWARD_KGV,
        TOTAL_PAYOUT,
        WEISS(false),
        NNWC(false),
        NORMALISIERTER_GEWINN(false),
        ZEHN_CAP(false),
        PAYBACK_ZEIT(false),
        LAO_TANG(false),
        STICKER_PREIS(false),
        PR_RATIO(false),
    }

    enum class Grund {
        UNPASSENDE_GATTUNG,
        KEINE_DATEN,
        KEIN_CASHFLOW,
        KEINE_KURSHISTORIE,
        ZU_WENIG_JAHRE,
        SPLIT,
        KEINE_DIVIDENDE,
        DIVIDENDE_INSTABIL,
        KEIN_SAAS,
        WERT_NEGATIV,
        UNPLAUSIBEL,
        // [0.90] Das Feld Eigenkapitaleffekt ohne Gewinnruecklage (AOCI) fehlt bei der Quelle; kein positives EBITDA
        KEIN_AOCI,
        KEIN_EBITDA,
        // weniger als vier Stichtage mit EBITDA (EV/EBITDA-Historie)
        ZU_WENIG_STICHTAGE,
        // [0.90] Paket 4: kein erwarteter Gewinn der Analysten, keine Netto-Rueckkaeufe, Ausschuettung ausserhalb der Grenzen des Modells, kein Wachstum,
        // weniger als sieben Jahre fuer die mittlere Marge
        KEIN_ERWARTETER_GEWINN,
        KEINE_RUECKKAEUFE,
        AUSSCHUETTUNG_AUSSERHALB,
        KEIN_WACHSTUM,
        ZU_WENIG_JAHRE_SIEBEN,
    }

    enum class Art(val einheit: Bewertungsmodelle.Einheit) {
        EV_FCF(Bewertungsmodelle.Einheit.FAKTOR),
        FCF_YIELD(Bewertungsmodelle.Einheit.PROZENT),
        WACC(Bewertungsmodelle.Einheit.PROZENT),
        ROIC(Bewertungsmodelle.Einheit.PROZENT),
        SPREAD(Bewertungsmodelle.Einheit.PROZENT),
        EVA_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        LAENDERPRAEMIE(Bewertungsmodelle.Einheit.PROZENT),
        FFO_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        AFFO_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        P_FFO(Bewertungsmodelle.Einheit.FAKTOR),
        DIVIDENDE_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        WACHSTUM_KURZ(Bewertungsmodelle.Einheit.PROZENT),
        WACHSTUM_LANG(Bewertungsmodelle.Einheit.PROZENT),
        HALBWERTSZEIT(Bewertungsmodelle.Einheit.ZAHL),
        DISKONTSATZ(Bewertungsmodelle.Einheit.PROZENT),
        RULE_OF_40(Bewertungsmodelle.Einheit.PROZENT),
        EV_UMSATZ(Bewertungsmodelle.Einheit.FAKTOR),
        JAHRE(Bewertungsmodelle.Einheit.ZAHL),
        NETTOKASSE_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        // [0.90] Bestandteile der Eigenkapitalkosten (Kapitalkosten.kt)
        SICHERER_ZINS(Bewertungsmodelle.Einheit.PROZENT),
        ZINS_QUELLE(Bewertungsmodelle.Einheit.ZAHL),
        RISIKOPRAEMIE(Bewertungsmodelle.Einheit.PROZENT),
        BETA(Bewertungsmodelle.Einheit.ZAHL),
        // [0.90] Paket 2 und 5
        BUCHWERT_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        BUCHWERT_BEREINIGT(Bewertungsmodelle.Einheit.GELD),
        AOCI_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        UEBERRENDITE_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        EK_RENDITE(Bewertungsmodelle.Einheit.PROZENT),
        FAIRES_KBV(Bewertungsmodelle.Einheit.FAKTOR),
        EV_EBITDA(Bewertungsmodelle.Einheit.FAKTOR),
        KGV(Bewertungsmodelle.Einheit.FAKTOR),
        GEWINN_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        ZIELRENDITE(Bewertungsmodelle.Einheit.PROZENT),
        // Hinweis ohne Zahl: 1 = die Schulden enthalten Leasing (Yahoo), 0 = ohne Leasing (SEC)
        LEASING(Bewertungsmodelle.Einheit.ZAHL),
        // [0.90] Paket 4 und 5
        SBC_ABZUG(Bewertungsmodelle.Einheit.PROZENT),
        GEWINN_ERWARTET(Bewertungsmodelle.Einheit.GELD),
        KGV_ERWARTET(Bewertungsmodelle.Einheit.FAKTOR),
        RUECKKAUF_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        RENDITE_5J(Bewertungsmodelle.Einheit.PROZENT),
        AUSSCHUETTUNG(Bewertungsmodelle.Einheit.PROZENT),
        MARGE_MEDIAN(Bewertungsmodelle.Einheit.PROZENT),
        OWNER_EARNINGS_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        FCF_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        KAUFGRENZE(Bewertungsmodelle.Einheit.GELD),
        VERKAUFSGRENZE(Bewertungsmodelle.Einheit.GELD),
        ABSCHLAG_SCHULDEN(Bewertungsmodelle.Einheit.PROZENT),
        KGV_ZUKUNFT(Bewertungsmodelle.Einheit.FAKTOR),
        FAKTOR_N(Bewertungsmodelle.Einheit.ZAHL),
        NNWC_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
    }

    // [0.90] Die Annahmen des Satzes in einheitlicher Reihenfolge; die Laenderpraemie steht (wo vorhanden) als LAENDERPRAEMIE da
    fun satzAnnahmen(s: Kapitalkosten.Satz): List<Annahme> = buildList {
        add(Annahme(Art.SICHERER_ZINS, s.zins))
        add(Annahme(Art.ZINS_QUELLE, s.zinsQuelle.ordinal.toDouble()))
        add(Annahme(Art.RISIKOPRAEMIE, s.erp))
        add(Annahme(Art.BETA, s.beta))
        if (s.laenderPraemie > 0.0) add(Annahme(Art.LAENDERPRAEMIE, s.laenderPraemie))
    }

    data class Annahme(val art: Art, val wert: Double, val kurz: Boolean = false)

    data class Ergebnis(
        val modell: Modell,
        val wertJeAktie: Double?,
        val annahmen: List<Annahme>,
        val anwendbar: Boolean,
        val grund: Grund?,
        // [0.90] Das Modell hat einen Wert, zaehlt aber nicht in die Spanne, weil ein anderes auf derselben Grundlage zaehlt
        // (H-Modell neben Gordon: beide rechnen mit derselben Dividende)
        val nebenwert: Boolean = false,
    ) {
        // zaehlt in die Gesamtspanne
        val zaehlt: Boolean get() = modell.gesamt && !nebenwert
    }

    data class WaccErgebnis(
        val wacc: Double,
        val eigenkapitalkosten: Double,
        val fremdkapitalkosten: Double,
        val steuersatz: Double,
        val eigenkapitalAnteil: Double,
        val laenderPraemie: Double,
        // [0.90] der Satz der Eigenkapitalkosten mit allen Bestandteilen (Kapitalkosten.kt)
        val satz: Kapitalkosten.Satz,
    )

    data class FcfReverseDcfErgebnis(
        val implizitesWachstum: Double,
        val ausserhalb: Boolean,
        val fcfYieldEv: Double,
        val evFcf: Double,
        val wacc: Double,
    )

    data class EvaAnalyse(
        val roic: Double,
        val wacc: Double,
        val spread: Double,
        val eva: Double,
        val investiertesKapital: Double,
        val nopat: Double,
        val laenderPraemie: Double,
        val wertschaffend: Boolean,
    )

    data class ShareholderYieldErgebnis(
        val dividendenRendite: Double,
        val rueckkaufRendite: Double,
        val gesamtRendite: Double,
        val dividendenWachstum: Double?,
        val chowder: Double?,
    )

    enum class RuleOf40Stufe { STARK, SOLIDE, SCHWACH }

    data class RuleOf40Ergebnis(
        val punktzahl: Double,
        val umsatzWachstum: Double,
        val marge: Double,
        val ausFcf: Boolean,
        val stufe: RuleOf40Stufe,
        val fairesEvUmsatz: Double,
        val aktuellesEvUmsatz: Double?,
    )

    enum class OhlsonZone { SICHER, AUFMERKSAM, GEFAEHRDET }

    data class OhlsonErgebnis(
        val oScore: Double,
        val wahrscheinlichkeit: Double,
        val zone: OhlsonZone,
        val negativesEigenkapital: Boolean,
    )

    data class Stand(
        val modelle: List<Ergebnis>,
        val wacc: WaccErgebnis,
        val fcfReverseDcf: FcfReverseDcfErgebnis?,
        val evaAnalyse: EvaAnalyse?,
        val shareholderYield: ShareholderYieldErgebnis?,
        val ruleOf40: RuleOf40Ergebnis?,
        val ohlson: OhlsonErgebnis?,
        // [0.90] Zeilen ohne Spannenwert (DCF-Transparenz, Szenario-DCF, Bank-Kennzahlen, Kiyohara, EV/(EBITDA minus Capex))
        val zusatz: Bewertungsmodelle090.Zusatz = Bewertungsmodelle090.Zusatz(),
        // [0.90] Basismodelle der eigenen Geschichte, deren Median aus zu wenigen Jahren stammt (Bewertungsrouter.HISTORIE_JAHRE_MIN): Nebenwert wie ein ersetztes Modell
        val kurzeHistorie: Set<Bewertungsmodelle.Modell> = emptySet(),
    )

    // ---------------------------------------------------------------- Hilfen

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    private fun nicht(m: Modell, g: Grund, a: List<Annahme> = emptyList()) = Ergebnis(m, null, a, false, g)

    private fun mit(m: Modell, wert: Double, a: List<Annahme>): Ergebnis =
        if (wert.isFinite() && wert > 0.0) Ergebnis(m, wert, a, true, null) else nicht(m, Grund.WERT_NEGATIV, a)

    private fun aktienZahl(e: Bewertungsmodelle.Eingabe): Double? =
        e.aktien?.takeIf { it > 0 && it.isFinite() }
            ?: e.jahre.maxByOrNull { it.ende }?.let { it.aktien ?: it.aktienAusgegeben }?.takeIf { it > 0 && it.isFinite() }

    private fun median(l: List<Double>): Double? {
        if (l.isEmpty()) return null
        val s = l.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    private fun kursAm(e: Bewertungsmodelle.Eingabe, ende: String): Double? {
        val tag = Historie078.datum(ende) ?: return null
        return FinderRueckblick.kursZum(e.kursHistorie, tag)
    }

    private fun jahrZahl(ende: String): Double? =
        runCatching { LocalDate.parse(ende.trim().take(10)).toEpochDay() / 365.25 }.getOrNull()
            ?: ende.trim().take(4).toDoubleOrNull()

    // Jaehrliches Wachstum (CAGR in %) aus datierten Paaren (Stichtag, positiver Wert) ueber echte Kalenderjahre
    // (verhindert aufgeblaehte Raten bei Lueckenjahren).
    internal fun cagrDatiert(paare: List<Pair<String, Double>>, minJahre: Int = 3): Double? {
        val gueltig = paare.filter { it.second.isFinite() && it.second > 0.0 }
        if (gueltig.size < minJahre) return null
        val t0 = jahrZahl(gueltig.first().first) ?: return null
        val t1 = jahrZahl(gueltig.last().first) ?: return null
        val spanne = t1 - t0
        if (!(spanne >= 0.9)) return null
        val g = ((gueltig.last().second / gueltig.first().second).pow(1.0 / spanne) - 1.0) * 100.0
        return g.takeIf { it.isFinite() }
    }

    // [0.90] Freier Cashflow vor Zinsen (FCFF): der Cashflow der Quelle ist nach Zinsen (FCFE); wer ihn mit dem WACC abzinst oder gegen den Unternehmenswert stellt und
    // dann die Nettoschulden abzieht, belastete die Zinsen doppelt. Die Zinsen nach Steuern kommen zurueck (Zinsaufwand mal (1 minus Steuersatz) des Jahres).
    // [0.90] Freier Cashflow eines SEC-Stichtags nach derselben Definition wie fcfVorZinsen und der SBC-Abzug im Yahoo-Pfad: operativer Cashflow minus Investitionen (Basis.fcf),
    // plus Zinsaufwand nach Steuern (effektiver Satz des Stichtags aus Steueraufwand und Vorsteuerergebnis der SEC, sonst 25 %), minus SBC, wenn der Schalter sie abzieht (ohne SBC-Angabe kein Abzug)
    internal fun secFcf(b: Historie078.Basis, sbcAb: Boolean): Double? {
        val f = b.fcf?.takeIf { it.isFinite() } ?: return null
        val zins = b.zins?.takeIf { it.isFinite() && it > 0.0 }?.let { it * (1.0 - effektiverSteuersatz(satz = b.steuersatz)) } ?: 0.0
        val sbc = if (sbcAb) b.sbc?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0 else 0.0
        return f + zins - sbc
    }

    internal fun fcfVorZinsen(j: Qualitaet.Jahr, laufendNutzen: Boolean): Double? {
        val f = fcfVon(j, laufendNutzen) ?: return null
        val zins = ok(j.zinsaufwand)?.takeIf { it > 0.0 } ?: return f
        return f + zins * (1.0 - effektiverSteuersatz(satz = j.steuersatz))
    }

    private fun fcfVon(j: Qualitaet.Jahr, laufendNutzen: Boolean): Double? {
        val direkt = if (laufendNutzen) j.freierCashflowLaufend ?: j.freierCashflow else j.freierCashflow
        return ok(direkt) ?: ok(Kapitalkennzahlen.freierCashflow(j))
    }

    internal fun schuldenAktuell(e: Bewertungsmodelle.Eingabe, letztes: Qualitaet.Jahr?): Double =
        e.schulden?.takeIf { it.isFinite() && it >= 0.0 }
            ?: letztes?.gesamtschulden?.takeIf { it.isFinite() && it >= 0.0 }
            ?: ((letztes?.langfristSchulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0) +
                (letztes?.kurzfristFinanzschulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0))

    internal fun kasseAktuell(e: Bewertungsmodelle.Eingabe, letztes: Qualitaet.Jahr?): Double =
        e.kasse?.takeIf { it.isFinite() && it >= 0.0 }
            ?: letztes?.kasse?.takeIf { it.isFinite() && it >= 0.0 }
            ?: 0.0

    // Zuordnung eines Laendernamens oder ISO-2-Codes zu ISO-alpha-3 fuer Damodaran-Laenderpraemien.
    fun landZuIso3(land: String): String? {
        val roh = land.trim()
        if (roh.isEmpty()) return null
        val gross = roh.uppercase(Locale.ROOT)
        if (gross.length == 3 && gross.all { it in 'A'..'Z' }) return gross
        if (gross.length == 2) {
            runCatching { Locale("", gross).isO3Country }.getOrNull()?.takeIf { it.length == 3 }?.let { return it }
        }
        val klein = roh.lowercase(Locale.ROOT)
        Regionen.LAENDER.firstOrNull {
            it.en.equals(roh, ignoreCase = true) || it.de.equals(roh, ignoreCase = true) || it.code.equals(roh, ignoreCase = true)
        }?.let { l ->
            runCatching { Locale("", l.code).isO3Country }.getOrNull()?.takeIf { it.length == 3 }?.let { return it }
        }
        for (iso2 in Locale.getISOCountries()) {
            val loc = Locale("", iso2)
            if (loc.getDisplayCountry(Locale.ENGLISH).lowercase(Locale.ROOT) == klein ||
                loc.getDisplayCountry(Locale.GERMAN).lowercase(Locale.ROOT) == klein
            ) {
                return runCatching { loc.isO3Country }.getOrNull()?.takeIf { it.length == 3 }
            }
        }
        return null
    }

    // ---------------------------------------------------------------- Dynamischer WACC (inkl. Damodaran-CRP)

    fun wacc(e: Bewertungsmodelle.Eingabe): WaccErgebnis {
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre)
        val letztes = bereinigt.maxByOrNull { it.ende }
        // [0.90] Eigenkapitalkosten aus der zentralen Funktion, wie in allen anderen Modellen
        val satz = Kapitalkosten.satz(e)
        val rf = satz.zins
        val crp = satz.laenderPraemie
        val re = satz.eigenkapital

        val d = schuldenAktuell(e, letztes)
        val a = aktienZahl(e)
        val boersenwert = if (e.kurs != null && e.kurs > 0.0 && e.kurs.isFinite() && a != null) e.kurs * a else null
        val buchEk = letztes?.let { j ->
            val ta = ok(j.bilanzsumme)
            val tl = ok(j.verbindlichkeiten)
            if (ta != null && tl != null && ta > tl) ta - tl else null
        }
        val ek = boersenwert ?: buchEk
        val steuer = letztes?.steuersatz?.takeIf { it.isFinite() && it in 0.0..0.5 } ?: STANDARD_STEUER
        val zins = letztes?.zinsaufwand?.takeIf { it.isFinite() && it > 0.0 }
        val rd = if (d > 0.0 && zins != null) {
            (zins / d * 100.0).coerceIn(rf.coerceAtLeast(1.0), 12.0)
        } else {
            (rf + 1.5).coerceIn(2.0, 12.0)
        }

        val (waccWert, wE) = if (ek != null && ek > 0.0 && ek + d > 0.0) {
            val eAnteil = ek / (ek + d)
            val dAnteil = d / (ek + d)
            val w = (eAnteil * re + dAnteil * rd * (1.0 - steuer)).coerceIn(WACC_MIN, WACC_MAX)
            w to eAnteil
        } else {
            re.coerceIn(WACC_MIN, WACC_MAX) to 1.0
        }
        return WaccErgebnis(waccWert, re, rd, steuer, wE, crp, satz)
    }

    // ---------------------------------------------------------------- 1. EV/FCF-Historie, Entity-FCF-Yield & FCF-Reverse-DCF

    fun evFcfHistorie(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.EV_FCF_HISTORIE
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre)
        // [0.90] US-Firmen mit SEC-Reihe: der Median der ganzen SEC-Geschichte, Yahoo nur als Rueckfall. Derselbe freie Cashflow wie im Yahoo-Pfad: operativer Cashflow minus
        // Investitionen, Zinsen nach Steuern zurueck (FCFF) und, je nach Schalter "SBC abziehen" (Auto, Immer, Nie), minus aktienbasierte Verguetung.
        val sbcAb = Aktienverguetung.abziehen(e.jahre, e.sbcModus)
        val sec = Bewertungsmodelle.secHistorie(e, true, { b -> secFcf(b, sbcAb) }, EV_FCF_OBERGRENZE)
        if (sec != null) {
            val l = bereinigt.sortedBy { it.ende }.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
            val fcfAktuell = fcfVorZinsen(l, true)?.let { it - Aktienverguetung.abzug(l, sbcAb) } ?: return nicht(m, Grund.KEINE_DATEN)
            if (!(fcfAktuell > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)
            val wert = (sec.median * fcfAktuell - schuldenAktuell(e, l) + kasseAktuell(e, l)) / a
            return mit(
                m, wert,
                listOf(
                    Annahme(Art.EV_FCF, sec.median, true),
                    Annahme(Art.JAHRE, sec.jahre, true),
                    Annahme(Art.NETTOKASSE_JE_AKTIE, (kasseAktuell(e, l) - schuldenAktuell(e, l)) / a),
                ),
            )
        }
        if (GewinnSchnitt.splitUngeklaert(bereinigt, e.splits, a)) return nicht(m, Grund.SPLIT)
        val j = bereinigt.sortedBy { it.ende }.takeLast(Bewertungsmodelle.HISTORIE_MAX)
        // [0.90] Gleiche Einstellung "SBC abziehen" wie DCF und Entity-FCF (Auto, Immer, Nie) und der Cashflow vor Zinsen gegen den Unternehmenswert
        val fcfJahr = { x: Qualitaet.Jahr, laufend: Boolean -> fcfVorZinsen(x, laufend)?.let { it - Aktienverguetung.abzug(x, sbcAb) } }
        val mult = j.mapNotNull { x ->
            val k = kursAm(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.aktienHeute(x, e.splits, a) ?: return@mapNotNull null
            val fcf = fcfJahr(x, false)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val schuld = x.gesamtschulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val kasse = x.kasse?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val ev = k * st + schuld - kasse
            if (!(ev > 0.0)) return@mapNotNull null
            (ev / fcf).takeIf { it.isFinite() && it in 1.0..EV_FCF_OBERGRENZE }
        }
        // [0.90] Fehlen die Stichtage, weil der freie Cashflow in den meisten Jahren negativ war, steht der echte Grund da (Toyota), nicht "zu wenige Jahre"
        if (mult.size < Bewertungsmodelle.HISTORIE_MIN) {
            val positiv = j.count { x -> fcfJahr(x, false)?.let { it > 0.0 } == true }
            return nicht(m, if (positiv < Bewertungsmodelle.HISTORIE_MIN && j.size >= Bewertungsmodelle.HISTORIE_MIN) Grund.KEIN_CASHFLOW else Grund.ZU_WENIG_JAHRE)
        }
        val med = median(mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        val l = j.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
        val fcfAktuell = fcfJahr(l, true) ?: return nicht(m, Grund.KEINE_DATEN)
        if (!(fcfAktuell > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)
        val schuld = schuldenAktuell(e, l)
        val kasse = kasseAktuell(e, l)
        val wert = (med * fcfAktuell - schuld + kasse) / a
        return mit(
            m, wert,
            listOf(
                Annahme(Art.EV_FCF, med, true),
                Annahme(Art.JAHRE, mult.size.toDouble(), true),
                Annahme(Art.NETTOKASSE_JE_AKTIE, (kasse - schuld) / a),
            ),
        )
    }

    // Entity-FCF-Bewertung mit dynamischem WACC und Nettokasse/Nettoschulden (korrigiert Substanz-Bias bei Tech/Quality).
    fun fcfYieldBewertung(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): Ergebnis {
        val m = Modell.FCF_YIELD
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        if (bereinigt.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val letzte = bereinigt.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE)
        // [0.90] Aktienbasierte Verguetung vom freien Cashflow abziehen, wenn der Schalter es verlangt (Aktienverguetung.kt)
        val sbcAb = Aktienverguetung.abziehen(e.jahre, e.sbcModus)
        val fcfRoh = letzte.mapIndexedNotNull { i, x -> fcfVorZinsen(x, laufendNutzen = i == letzte.lastIndex)?.let { x to it } }
        if (fcfRoh.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val fcfs = fcfRoh.map { (x, v) -> v - Aktienverguetung.abzug(x, sbcAb) }
        val abzugSumme = fcfRoh.sumOf { (x, _) -> Aktienverguetung.abzug(x, sbcAb) }
        val sbcAnteil = fcfRoh.sumOf { it.second }.takeIf { abzugSumme > 0.0 && it > 0.0 }?.let { abzugSumme / it * 100.0 }
        val basisFcf = fcfs.average()
        if (!(basisFcf > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)

        // Wachstum aus realen Kalenderjahren (FCF, sonst Gewinn, sonst Umsatz), gedeckelt auf 0 bis 20 %
        val reihe = bereinigt.takeLast(Bewertungsmodelle.WACHSTUM_JAHRE)
        val gRoh = cagrDatiert(reihe.mapNotNull { x -> fcfVon(x, false)?.let { x.ende to it } })
            ?: cagrDatiert(reihe.mapNotNull { x -> ok(x.nettogewinn)?.let { x.ende to it } })
            ?: cagrDatiert(reihe.mapNotNull { x -> ok(x.umsatz)?.let { x.ende to it } })
            ?: Bewertungsmodelle.wachstum(bereinigt)
            ?: return nicht(m, Grund.KEINE_DATEN)
        // [0.90] Hoechstens so hoch wie das Wachstum der DCF-Historie (15 %): bei 20 % stand Nestle mit 355 $ beim 3,5-Fachen des Kurses, der DCF bei 98 $
        val g = gRoh.coerceIn(0.0, minOf(FCF_WACHSTUM_MAX, Bewertungsmodelle.WACHSTUM_MAX))
        val r = maxOf(waccErg.wacc, FCF_DAUERWACHSTUM + 1.5)
        val gt = FCF_DAUERWACHSTUM

        var cf = basisFcf
        var evSumme = 0.0
        for (t in 1..2 * FCF_PHASE) {
            val w = if (t <= FCF_PHASE) g else g + (gt - g) * (t - FCF_PHASE) / FCF_PHASE
            cf *= 1.0 + w / 100.0
            evSumme += cf / (1.0 + r / 100.0).pow(t)
        }
        val endwert = cf * (1.0 + gt / 100.0) / ((r - gt) / 100.0) / (1.0 + r / 100.0).pow(2 * FCF_PHASE)
        val l = bereinigt.last()
        val nettokasse = kasseAktuell(e, l) - schuldenAktuell(e, l)
        val wert = (evSumme + endwert + nettokasse) / a

        val fcfAktuell = fcfVorZinsen(l, laufendNutzen = true)?.let { it - Aktienverguetung.abzug(l, sbcAb) }?.takeIf { it > 0.0 } ?: basisFcf
        val fcfYield = e.kurs?.takeIf { it > 0.0 && it.isFinite() }?.let { k ->
            val evAkt = k * a - nettokasse
            if (evAkt > 0.0) fcfAktuell / evAkt * 100.0 else null
        }
        val annahmen = buildList {
            if (fcfYield != null) add(Annahme(Art.FCF_YIELD, fcfYield, true))
            add(Annahme(Art.WACC, r, true))
            add(Annahme(Art.WACHSTUM_KURZ, g))
            add(Annahme(Art.WACHSTUM_LANG, gt))
            add(Annahme(Art.NETTOKASSE_JE_AKTIE, nettokasse / a))
            addAll(satzAnnahmen(waccErg.satz))
            if (sbcAnteil != null) add(Annahme(Art.SBC_ABZUG, sbcAnteil))
        }
        return mit(m, wert, annahmen)
    }

    // Entity-FCF-Reverse-DCF: sucht das implizite 10-Jahres-FCF-Wachstum g*, das den aktuellen Enterprise Value rechtfertigt.
    fun fcfReverseDcf(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): FcfReverseDcfErgebnis? {
        if (!Bewertungsrouter.passt(e, Modell.FCF_YIELD)) return null
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val a = aktienZahl(e) ?: return null
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        val l = bereinigt.lastOrNull() ?: return null
        val fcf0 = fcfVorZinsen(l, laufendNutzen = true)?.let { it - Aktienverguetung.abzug(l, Aktienverguetung.abziehen(e.jahre, e.sbcModus)) }?.takeIf { it > 0.0 } ?: return null
        val nettokasse = kasseAktuell(e, l) - schuldenAktuell(e, l)
        val ev = kurs * a - nettokasse
        if (!(ev > 0.0) || !ev.isFinite()) return null
        val waccPct = maxOf(waccErg.wacc, FCF_DAUERWACHSTUM + 1.5)
        val r = waccPct / 100.0
        val gt = minOf(FCF_DAUERWACHSTUM, waccPct - 1.5) / 100.0

        fun evBei(gProzent: Double): Double {
            val g = gProzent / 100.0
            var cf = fcf0
            var summe = 0.0
            for (t in 1..10) {
                cf *= 1.0 + g
                summe += cf / (1.0 + r).pow(t)
            }
            val terminal = cf * (1.0 + gt) / (r - gt) / (1.0 + r).pow(10)
            return summe + terminal
        }

        val fcfYieldEv = fcf0 / ev * 100.0
        val evFcf = ev / fcf0
        var lo = REVERSE_DCF_MIN
        var hi = REVERSE_DCF_MAX
        if (evBei(lo) >= ev) return FcfReverseDcfErgebnis(lo, true, fcfYieldEv, evFcf, waccPct)
        if (evBei(hi) <= ev) return FcfReverseDcfErgebnis(hi, true, fcfYieldEv, evFcf, waccPct)
        repeat(80) {
            val mid = (lo + hi) / 2.0
            if (evBei(mid) < ev) lo = mid else hi = mid
        }
        return FcfReverseDcfErgebnis((lo + hi) / 2.0, false, fcfYieldEv, evFcf, waccPct)
    }

    // ---------------------------------------------------------------- 2. ROIC-WACC-Spread & EVA-Bewertung

    private fun investiertesKapital(j: Qualitaet.Jahr): Double? {
        Kapitalkennzahlen.investiertesKapital(j)?.let { return it }
        val ta = ok(j.bilanzsumme) ?: return null
        val cl = ok(j.kurzfristSchulden) ?: 0.0
        val kasse = ok(j.kasse) ?: 0.0
        val ic = ta - cl - kasse
        return ic.takeIf { it.isFinite() && it > 0.0 }
    }

    fun evaAnalyse(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): EvaAnalyse? {
        if (!Bewertungsrouter.passt(e, Modell.EVA)) return null
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre)
        val l = bereinigt.maxByOrNull { it.ende } ?: return null
        val ebit = ok(l.ebit) ?: return null
        val ic = investiertesKapital(l) ?: return null
        val steuer = l.steuersatz?.takeIf { it.isFinite() && it in 0.0..0.5 } ?: waccErg.steuersatz
        val nopat = ebit * (1.0 - steuer)
        val roic = nopat / ic * 100.0
        if (!roic.isFinite()) return null
        val spread = roic - waccErg.wacc
        val eva = (spread / 100.0) * ic
        return EvaAnalyse(roic, waccErg.wacc, spread, eva, ic, nopat, waccErg.laenderPraemie, spread > 0.0)
    }

    fun evaBewertung(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): Ergebnis {
        val m = Modell.EVA
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val analyse = evaAnalyse(e, waccErg) ?: return nicht(m, Grund.KEINE_DATEN)
        val roicGekappt = analyse.roic.coerceIn(-50.0, EVA_ROIC_MAX)
        val evaGekappt = (roicGekappt - analyse.wacc) / 100.0 * analyse.investiertesKapital
        val nenner = 1.0 + analyse.wacc / 100.0 - EVA_OMEGA
        val ev = analyse.investiertesKapital + evaGekappt / nenner
        val l = Qualitaet.einheitBereinigt(e.jahre).maxByOrNull { it.ende }
        val nettokasse = kasseAktuell(e, l) - schuldenAktuell(e, l)
        val wert = (ev + nettokasse) / a
        val annahmen = buildList {
            add(Annahme(Art.ROIC, roicGekappt, true))
            add(Annahme(Art.WACC, analyse.wacc, true))
            add(Annahme(Art.SPREAD, roicGekappt - analyse.wacc))
            add(Annahme(Art.EVA_JE_AKTIE, evaGekappt / a))
            addAll(satzAnnahmen(waccErg.satz))
        }
        return mit(m, wert, annahmen)
    }

    // ---------------------------------------------------------------- 3. REIT P/FFO & AFFO

    // NAREIT-Naeherung: FFO = Nettogewinn + Abschreibungen (auf Immobilien).
    fun ffo(j: Qualitaet.Jahr): Double? {
        val ni = ok(j.nettogewinn) ?: return null
        val da = ok(j.abschreibungen)?.let { abs(it) } ?: return null
        return (ni + da).takeIf { it.isFinite() }
    }

    // AFFO-Naeherung: FFO minus Erhaltungs-CapEx (gedeckelt auf 25 % des FFO, um Akquisitions-CapEx abzugrenzen).
    fun affo(j: Qualitaet.Jahr): Double? {
        val f = ffo(j)?.takeIf { it > 0.0 } ?: return null
        val capex = ok(j.capex)?.let { abs(it) }
        val a = if (capex != null) f - minOf(capex, REIT_CAPEX_ANTEIL_MAX * f) else f * REIT_AFFO_RUECKFALL
        return a.takeIf { it.isFinite() && it > 0.0 }
    }

    // FFO-Ausschuettungsquote in Prozent (ersetzt fuer REITs die verzerrte EPS-Quote).
    fun reitFfoQuote(j: Qualitaet.Jahr): Double? {
        val f = ffo(j)?.takeIf { it > 0.0 } ?: return null
        val div = ok(j.dividenden)?.takeIf { it > 0.0 } ?: return null
        return (div / f * 100.0).takeIf { it.isFinite() }
    }

    fun reitPFfo(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.REIT_P_FFO
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre)
        // [0.90] US-Firmen mit SEC-Reihe: Median aus der ganzen SEC-Geschichte (FFO gleich Gewinn plus Abschreibungen), Yahoo nur als Rueckfall
        val sec = Bewertungsmodelle.secHistorie(e, false, { it.ffo }, REIT_P_FFO_OBERGRENZE)
        if (sec != null) {
            val l = bereinigt.sortedBy { it.ende }.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
            val ffoAktuell = ffo(l)?.takeIf { it > 0.0 } ?: return nicht(m, Grund.KEIN_CASHFLOW)
            val ffoJe = ffoAktuell / a
            return mit(m, sec.median * ffoJe, listOf(Annahme(Art.P_FFO, sec.median, true), Annahme(Art.FFO_JE_AKTIE, ffoJe, true), Annahme(Art.JAHRE, sec.jahre)))
        }
        if (GewinnSchnitt.splitUngeklaert(bereinigt, e.splits, a)) return nicht(m, Grund.SPLIT)
        val j = bereinigt.sortedBy { it.ende }.takeLast(Bewertungsmodelle.HISTORIE_MAX)
        val mult = j.mapNotNull { x ->
            val k = kursAm(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.aktienHeute(x, e.splits, a) ?: return@mapNotNull null
            val f = ffo(x)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val ffoJe = f / st
            (k / ffoJe).takeIf { it.isFinite() && it in 1.0..REIT_P_FFO_OBERGRENZE }
        }
        if (mult.size < Bewertungsmodelle.HISTORIE_MIN) return nicht(m, Grund.ZU_WENIG_JAHRE)
        val med = median(mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        val l = j.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
        val ffoAktuell = ffo(l)?.takeIf { it > 0.0 } ?: return nicht(m, Grund.KEIN_CASHFLOW)
        val ffoJe = ffoAktuell / a
        return mit(
            m, med * ffoJe,
            listOf(
                Annahme(Art.P_FFO, med, true),
                Annahme(Art.FFO_JE_AKTIE, ffoJe, true),
                Annahme(Art.JAHRE, mult.size.toDouble()),
            ),
        )
    }

    fun reitAffo(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.REIT_AFFO
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        // [0.90] AFFO je Aktie des jeweiligen Jahres (Aktienzahl des Jahres), nicht die Summe durch die Aktien von heute: bei Kapitalerhoehungen waere die Basis zu hoch
        val affos = bereinigt.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE).mapNotNull { x -> affo(x)?.let { f -> f / (GewinnSchnitt.aktienHeute(x, e.splits, a) ?: a) } }
        if (affos.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val basis = affos.average()
        if (!(basis > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)
        // [0.90] Wachstum des FFO je Aktie, nicht des Gesamt-FFO: Kapitalerhoehungen blaehen den Gesamtwert auf (Realty Income: 12,1 % gesamt, minus 0,1 % je Aktie)
        val ffoPaare = bereinigt.takeLast(Bewertungsmodelle.WACHSTUM_JAHRE).mapNotNull { x ->
            val st = GewinnSchnitt.aktienHeute(x, e.splits, a) ?: return@mapNotNull null
            ffo(x)?.let { f -> x.ende to f / st }
        }
        val g = (cagrDatiert(ffoPaare) ?: REIT_DAUERWACHSTUM).coerceIn(0.0, REIT_WACHSTUM_MAX)
        val satz = Kapitalkosten.satz(e)
        val r = satz.eigenkapital
        val gt = REIT_DAUERWACHSTUM
        var cf = basis
        var summe = 0.0
        for (t in 1..2 * FCF_PHASE) {
            val w = if (t <= FCF_PHASE) g else g + (gt - g) * (t - FCF_PHASE) / FCF_PHASE
            cf *= 1.0 + w / 100.0
            summe += cf / (1.0 + r / 100.0).pow(t)
        }
        val ende = cf * (1.0 + gt / 100.0) / ((r - gt) / 100.0) / (1.0 + r / 100.0).pow(2 * FCF_PHASE)
        return mit(
            m, summe + ende,
            listOf(
                Annahme(Art.AFFO_JE_AKTIE, basis, true),
                Annahme(Art.WACHSTUM_KURZ, g, true),
                Annahme(Art.DISKONTSATZ, r),
                Annahme(Art.WACHSTUM_LANG, gt),
            ) + satzAnnahmen(satz),
        )
    }

    // ---------------------------------------------------------------- 4. 2-Phasen-Dividend-H-Model & Total Shareholder Yield

    internal fun dividendenWachstum(e: Bewertungsmodelle.Eingabe): Double? {
        // [0.90] Die Zahl der Seite (Ex-Tage) vor der Rechnung aus den Abschluessen: eine Zahl fuer eine Groesse (Apple 5,0 gegen 3,9 %, NVIDIA 20,1 gegen 35,4 %)
        e.dividendenWachstumSeite?.takeIf { it.isFinite() }?.let { return it }
        val a = aktienZahl(e)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }.takeLast(Bewertungsmodelle.WACHSTUM_JAHRE)
        val jeAktie = bereinigt.mapNotNull { x ->
            val d = ok(x.dividenden)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val st = GewinnSchnitt.aktienHeute(x, e.splits, a) ?: a ?: return@mapNotNull null
            x.ende to (d / st)
        }
        return cagrDatiert(jeAktie, minJahre = 3)
    }

    fun dividendHModel(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.DIVIDEND_H_MODEL
        val y = e.dividendenrendite
        if (!(y > 0.0) || !y.isFinite()) return nicht(m, Grund.KEINE_DIVIDENDE)
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() }
        val dRate = e.dividendeJeAktie?.takeIf { it > 0.0 && it.isFinite() }
        if (kurs == null && dRate == null) return nicht(m, Grund.KEINE_DATEN)

        val sortiert = e.jahre.sortedBy { it.ende }
        val letzte = sortiert.takeLast(Bewertungsmodelle.GORDON_GEWINNJAHRE).mapNotNull { ok(it.nettogewinn) }
        val reitQuoteOk = e.gattung == Bewertungsmodelle.Gattung.REIT &&
            (sortiert.lastOrNull()?.let { reitFfoQuote(it) }?.let { it <= 95.0 } ?: true)
        val ausschuettungOk = reitQuoteOk || e.ausschuettung <= 0.0 || e.ausschuettung <= Bewertungsmodelle.GORDON_AUSSCHUETTUNG_MAX
        val gewinneOk = e.gattung == Bewertungsmodelle.Gattung.REIT || (letzte.isNotEmpty() && letzte.all { it > 0.0 })
        val divJahre = sortiert.count { (it.dividenden ?: 0.0) > 0.0 }
        if (!ausschuettungOk || !gewinneOk || (!(e.dividendenrendite5J > 0.0) && divJahre < 3)) {
            return nicht(m, Grund.DIVIDENDE_INSTABIL)
        }

        val d0 = dRate ?: (kurs!! * y / 100.0)
        val satz = Kapitalkosten.satz(e)
        val r = satz.eigenkapital
        val gL = minOf(H_MODEL_G_LANG, r - H_MODEL_ABSTAND_MIN)
        val gRoh = dividendenWachstum(e) ?: Bewertungsmodelle.wachstum(e) ?: gL
        val gS = gRoh.coerceIn(gL, H_MODEL_G_KURZ_MAX)
        val wert = (d0 * (1.0 + gL / 100.0) + d0 * H_MODEL_HALBWERTSZEIT * (gS - gL) / 100.0) / ((r - gL) / 100.0)
        return mit(
            m, wert,
            listOf(
                Annahme(Art.DIVIDENDE_JE_AKTIE, d0, true),
                Annahme(Art.WACHSTUM_KURZ, gS, true),
                Annahme(Art.WACHSTUM_LANG, gL),
                Annahme(Art.HALBWERTSZEIT, H_MODEL_HALBWERTSZEIT),
                Annahme(Art.DISKONTSATZ, r),
            ) + satzAnnahmen(satz),
        )
    }

    fun shareholderYield(e: Bewertungsmodelle.Eingabe): ShareholderYieldErgebnis? {
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val a = aktienZahl(e) ?: return null
        val boersenwert = kurs * a
        if (!(boersenwert > 0.0)) return null
        val l = Qualitaet.einheitBereinigt(e.jahre).maxByOrNull { it.ende }
        val divRendite = when {
            e.dividendenrendite > 0.0 && e.dividendenrendite.isFinite() -> e.dividendenrendite
            l?.dividenden != null && l.dividenden > 0.0 && l.dividenden.isFinite() -> l.dividenden / boersenwert * 100.0
            else -> 0.0
        }
        val rueckkaufRendite = l?.rueckkauf?.takeIf { it > 0.0 && it.isFinite() }?.let { it / boersenwert * 100.0 } ?: 0.0
        val gesamt = divRendite + rueckkaufRendite
        if (!(gesamt > 0.0)) return null
        val divWachstum = if (divRendite > 0.0) dividendenWachstum(e) else null
        val chowder = if (divRendite > 0.0 && divWachstum != null) divRendite + divWachstum else null
        return ShareholderYieldErgebnis(divRendite, rueckkaufRendite, gesamt, divWachstum, chowder)
    }

    // ---------------------------------------------------------------- 5A. Rule of 40 (Software / SaaS)

    fun istSaas(sektor: String, branche: String): Boolean {
        val s = sektor.lowercase(Locale.ROOT)
        val b = branche.lowercase(Locale.ROOT)
        return listOf("software", "saas", "cloud", "information technology services").any { b.contains(it) } ||
            (s.contains("technology") && b.contains("internet"))
    }

    fun ruleOf40(e: Bewertungsmodelle.Eingabe): RuleOf40Ergebnis? {
        if (!Bewertungsrouter.passt(e, Modell.RULE_OF_40_EV_UMSATZ)) return null
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        if (bereinigt.size < 2) return null
        val l = bereinigt.last()
        val v = bereinigt[bereinigt.size - 2]
        val uNeu = ok(l.umsatz)?.takeIf { it > 0.0 } ?: return null
        val uAlt = ok(v.umsatz)?.takeIf { it > 0.0 } ?: return null
        val wachstum = (uNeu / uAlt - 1.0) * 100.0
        val fcf = fcfVon(l, laufendNutzen = true)
        val ebit = ok(l.ebit)
        val (marge, ausFcf) = when {
            fcf != null -> (fcf / uNeu * 100.0) to true
            ebit != null -> (ebit / uNeu * 100.0) to false
            else -> return null
        }
        val punktzahl = wachstum + marge
        if (!punktzahl.isFinite()) return null
        val stufe = when {
            punktzahl >= RULE40_STARK -> RuleOf40Stufe.STARK
            punktzahl >= RULE40_SOLIDE -> RuleOf40Stufe.SOLIDE
            else -> RuleOf40Stufe.SCHWACH
        }
        val fairesEvUmsatz = maxOf(1.0, 0.20 * punktzahl - 2.0)
        val a = aktienZahl(e)
        val aktuellesEvUmsatz = if (e.kurs != null && e.kurs > 0.0 && a != null) {
            val ev = e.kurs * a + schuldenAktuell(e, l) - kasseAktuell(e, l)
            if (ev > 0.0) ev / uNeu else null
        } else null
        return RuleOf40Ergebnis(punktzahl, wachstum, marge, ausFcf, stufe, fairesEvUmsatz, aktuellesEvUmsatz)
    }

    fun ruleOf40Bewertung(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.RULE_OF_40_EV_UMSATZ
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Grund.KEIN_SAAS)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val r40 = ruleOf40(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val l = Qualitaet.einheitBereinigt(e.jahre).maxByOrNull { it.ende } ?: return nicht(m, Grund.KEINE_DATEN)
        val umsatz = ok(l.umsatz)?.takeIf { it > 0.0 } ?: return nicht(m, Grund.KEINE_DATEN)
        val evFair = r40.fairesEvUmsatz * umsatz
        val wert = (evFair - schuldenAktuell(e, l) + kasseAktuell(e, l)) / a
        return mit(
            m, wert,
            listOf(
                Annahme(Art.RULE_OF_40, r40.punktzahl, true),
                Annahme(Art.EV_UMSATZ, r40.fairesEvUmsatz, true),
            ),
        )
    }

    // ---------------------------------------------------------------- 5B. Ohlson O-Score (1980)

    // Krisenfester Insolvenz-Score (Ohlson 1980): saldiert negatives Buch-Eigenkapital (X = 1) gegen Groesse, Cashflow (CFO/TL)
    // und Profitabilitaet (NI/TA) statt Buyback-Konzerne blind als Pleitefall zu markieren. Nicht fuer Banken/Versicherer.
    fun ohlsonOScore(jahreRoh: List<Qualitaet.Jahr>, berichtInDollar: Double? = null): OhlsonErgebnis? {
        val jahre = Qualitaet.einheitBereinigt(jahreRoh).sortedBy { it.ende }
        if (jahre.size < 2) return null
        val j = jahre.last()
        val v = jahre[jahre.size - 2]
        val ta = ok(j.bilanzsumme)?.takeIf { it > 0.0 } ?: return null
        val tl = ok(j.verbindlichkeiten)?.takeIf { it > 0.0 } ?: return null
        val ca = ok(j.umlaufvermoegen)?.takeIf { it > 0.0 } ?: return null
        val cl = ok(j.kurzfristSchulden)?.takeIf { it > 0.0 } ?: return null
        val wc = ok(j.betriebskapital) ?: (ca - cl)
        val ni = ok(j.nettogewinn) ?: return null
        val niVorher = ok(v.nettogewinn) ?: return null
        val cfo = ok(j.cashflowLaufend) ?: ok(j.cashflow) ?: return null

        val size = ln(maxOf(1.0, ta * (berichtInDollar?.takeIf { it > 0 && it.isFinite() } ?: 1.0) / OHLSON_EINHEIT / OHLSON_GNP_INDEX))
        val x = if (tl > ta) 1.0 else 0.0
        val y = if (ni < 0.0 && niVorher < 0.0) 1.0 else 0.0
        val chinNenner = abs(ni) + abs(niVorher)
        val chin = if (chinNenner > 0.0) (ni - niVorher) / chinNenner else 0.0

        val o = -1.32 -
            0.407 * size +
            6.03 * (tl / ta) -
            1.43 * (wc / ta) +
            0.0757 * (cl / ca) -
            1.72 * x -
            2.37 * (ni / ta) -
            1.83 * (cfo / tl) +
            0.285 * y -
            0.521 * chin
        if (!o.isFinite()) return null
        val p = (1.0 / (1.0 + exp(-o.coerceIn(-40.0, 40.0)))).coerceIn(0.0, 1.0)
        val zone = when {
            o > OHLSON_GEFAHR_AB -> OhlsonZone.GEFAEHRDET
            o > OHLSON_AUFMERKSAM_AB -> OhlsonZone.AUFMERKSAM
            else -> OhlsonZone.SICHER
        }
        return OhlsonErgebnis(o, p, zone, tl > ta)
    }

    // ---------------------------------------------------------------- Gesamtauswertung & Einbindung

    fun alle(e: Bewertungsmodelle.Eingabe): Stand {
        val waccErg = wacc(e)
        val roh = if (e.jeAktieGesperrt) {
            Modell.entries.map { nicht(it, Grund.KEINE_DATEN) }
        } else {
            listOf(
                evFcfHistorie(e),
                fcfYieldBewertung(e, waccErg),
                evaBewertung(e, waccErg),
                reitPFfo(e),
                reitAffo(e),
                dividendHModel(e),
                ruleOf40Bewertung(e),
            ).plus(Bewertungsmodelle090.modelle(e)).plus(Bewertungsmodelle090Paket4.modelle(e)).map { r ->
                val w = r.wertJeAktie
                // [0.90] Das Band Kurs durch fuenf bis Kurs mal fuenf gilt auch fuer Nebenwerte (Weiss 3.333 $ bei Kurs 124 $, Bazin 0,44 $); nur die
                // strengen Untergrenzen (Net-Net, NNWC) liegen planmaessig weit unter dem Kurs
                if (r.anwendbar && w != null && r.modell != Modell.NNWC && !Bewertungsmodelle.plausibel(w, e.kurs)) {
                    nicht(r.modell, Grund.UNPLAUSIBEL, r.annahmen)
                } else if (r.anwendbar && !r.nebenwert && Bewertungsrouter.rolle(e, r.modell) == Bewertungsrouter.Rolle.NEBENWERT) r.copy(nebenwert = true)
                // [0.90] Historienmodell mit zu kurzer Reihe (weniger als HISTORIE_JAHRE_MIN Jahre): zeigt seinen Wert, zaehlt aber nicht
                else if (r.anwendbar && !r.nebenwert && r.modell.name in Bewertungsrouter.HISTORIE_MODELLE &&
                    Bewertungsrouter.historieZuKurz(r.annahmen.firstOrNull { it.art == Art.JAHRE }?.wert)
                ) r.copy(nebenwert = true) else r
            }.let { liste ->
                // Das H-Modell zaehlt nur, wenn weder Gordon noch das Total-Payout-Modell (beide rechnen mit derselben Dividende) in der Spanne steht
                val tpZaehlt = liste.any { it.modell == Modell.TOTAL_PAYOUT && it.zaehlt && it.anwendbar }
                liste.map { r -> if (r.modell == Modell.DIVIDEND_H_MODEL && r.anwendbar && (tpZaehlt || gordonZaehlt(e))) r.copy(nebenwert = true) else r }
            }
        }
        val ohlson = if (e.gattung == Bewertungsmodelle.Gattung.BANK || Qualitaet.ausgenommen(e.sektor, e.branche)) null else ohlsonOScore(e.jahre, e.berichtInDollar)
        return Stand(
            modelle = roh,
            wacc = waccErg,
            fcfReverseDcf = if (e.jeAktieGesperrt) null else fcfReverseDcf(e, waccErg),
            evaAnalyse = if (e.jeAktieGesperrt) null else evaAnalyse(e, waccErg),
            shareholderYield = if (e.jeAktieGesperrt) null else shareholderYield(e),
            ruleOf40 = if (e.jeAktieGesperrt) null else ruleOf40(e),
            ohlson = ohlson,
            zusatz = Bewertungsmodelle090.zusatz(e),
            kurzeHistorie = if (e.jeAktieGesperrt) emptySet() else kurzeHistorie(e),
        )
    }

    // [0.90] Basismodelle der eigenen Geschichte (KGV, EV/EBIT, KUV) mit Wert und weniger als HISTORIE_JAHRE_MIN Jahren Reihe
    internal fun kurzeHistorie(e: Bewertungsmodelle.Eingabe): Set<Bewertungsmodelle.Modell> =
        listOf(Bewertungsmodelle.Modell.KGV_HISTORIE, Bewertungsmodelle.Modell.EV_EBIT_HISTORIE, Bewertungsmodelle.Modell.KUV_HISTORIE).filter { m ->
            Bewertungsrouter.passt(e, m) && Bewertungsmodelle.einzelnHistorie(m, e).let { r ->
                r.anwendbar && Bewertungsrouter.historieZuKurz(r.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.JAHRE }?.wert)
            }
        }.toSet()

    // [0.90] Gordon und H-Modell rechnen beide mit der Dividende. Gordon zaehlt in die Spanne; das H-Modell nur, wenn Gordon keinen
    // plausiblen Wert liefert (zum Beispiel Ausschuettung ausserhalb von 25 bis 90 %), sonst steht es als Nebenwert da. Gilt auch fuer Banken.
    fun gordonZaehlt(e: Bewertungsmodelle.Eingabe): Boolean {
        if (e.jeAktieGesperrt || !Bewertungsrouter.passt(e, Bewertungsmodelle.Modell.GORDON)) return false
        val g = Bewertungsmodelle.gordon(e)
        val w = g.wertJeAktie
        return g.anwendbar && w != null && w > 0.0 && Bewertungsmodelle.plausibel(w, e.kurs)
    }

    // Werte der 0.85-Modelle, die in die Gesamtspanne zaehlen.
    fun werte(stand: Stand): List<Double> =
        stand.modelle.filter { it.zaehlt && it.anwendbar }
            .mapNotNull { it.wertJeAktie?.takeIf { v -> v > 0.0 && v.isFinite() } }

    // Kombinierte Gesamtbewertung aus Basis- und 0.85-Modellen:
    // Bei REITs ersetzt das spezifische AFFO-Modell den unpassenden Standard-DCF, sobald AFFO vorliegt.
    fun gesamtMitErweiterung(
        basis: List<Bewertungsmodelle.Ergebnis>,
        stand: Stand,
        gattung: Bewertungsmodelle.Gattung,
        kurs: Double?,
        waage: Int? = null,
        kennzahlenFehlen: Boolean = false,
    ): Bewertungsmodelle.Gesamt? {
        val gefilterteBasis = basis.filterNot { it.modell in ersetzt(stand, gattung) }
        // Bei Banken gilt der Excess-Return-Wert fuer die Bankfalle wie das Residualeinkommen, das er in der Spanne ersetzt
        val bilanz = stand.modelle.firstOrNull { it.modell == Modell.EXCESS_RETURN && it.zaehlt && it.anwendbar }?.wertJeAktie
        return Bewertungsmodelle.gesamt(gefilterteBasis, kurs, waage, kennzahlenFehlen, werte(stand), bilanz)
    }

    // [0.90] Basismodelle, die ein zaehlendes Modell der Zusatzliste in der Spanne ersetzt (gleiche Modellfamilie, sonst doppelt gezaehlt):
    //  - REIT: das AFFO-Modell ersetzt den Standard-DCF
    //  - Bank und Versicherer: Excess Return ersetzt das Residualeinkommen
    // Die ersetzten Zeilen bleiben sichtbar, als Nebenwert.
    fun ersetzt(stand: Stand, gattung: Bewertungsmodelle.Gattung): Set<Bewertungsmodelle.Modell> {
        fun hat(m: Modell) = stand.modelle.any { it.modell == m && it.zaehlt && it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 }
        return buildSet {
            addAll(stand.kurzeHistorie)
            if (gattung == Bewertungsmodelle.Gattung.REIT && hat(Modell.REIT_AFFO)) add(Bewertungsmodelle.Modell.DCF)
            if (gattung == Bewertungsmodelle.Gattung.BANK && hat(Modell.EXCESS_RETURN)) add(Bewertungsmodelle.Modell.RESIDUAL)
            // Total Payout rechnet mit Dividende plus Netto-Rueckkaeufen und ersetzt Gordon (dieselbe Familie), wenn die Rueckkaeufe die Dividende uebersteigen
            if (hat(Modell.TOTAL_PAYOUT)) add(Bewertungsmodelle.Modell.GORDON)
        }
    }

    // Alle in der Gesamtspanne wirksamen Modellwerte (Basis + 0.85), aufsteigend sortiert.
    fun kombinierteWerte(
        basis: List<Bewertungsmodelle.Ergebnis>,
        stand: Stand,
        gattung: Bewertungsmodelle.Gattung,
    ): List<Double> {
        val gefilterteBasis = basis.filterNot { it.modell in ersetzt(stand, gattung) }
        return (Bewertungsmodelle.werte(gefilterteBasis) + werte(stand)).sorted()
    }

    // Streut die Spanne der Modellwerte (hoechster durch niedrigsten) ueber diesen Faktor, gilt das Urteil als uneinheitlich:
    // Seite, Blatt und Bericht zeigen dann "Uneinheitlich" statt der Einstufung der Regeln.
    // [0.90] Ab vier Werten gilt Q3/Q1 > 3 (Runde17x.QUARTIL_UNEINHEITLICH), bei drei Werten hoechster durch niedrigsten > 5 (diese Konstante).
    const val STREUUNG_UNEINHEITLICH = Runde17x.MAXMIN_UNEINHEITLICH

    // Eine Quelle fuer Modellmenge, Median und Urteil: Basis- und Zusatzmodelle (beide zaehlen in die Spanne), dieselben Werte fuer
    // Median, Streuung und Lage des Kurses. Seite, Bewertungsblatt, Finder und Export rufen nur diese Funktion auf.
    // basis: alle Basismodelle (auch die nicht anwendbaren), zaehlendeBasis: die Basismodelle, die in die Spanne zaehlen koennen
    // (bei REITs mit AFFO ohne den Standard-DCF), erweitert: die Zusatzmodelle, werte: alle Werte der Spanne aufsteigend,
    // gesamt: Median, Spanne und Einstufung (null mit weniger als vier Modellen), infoMedian: Median nur zur Information bei zu wenigen Modellen, streuFaktor: hoechster durch niedrigsten Wert.
    class Auswertung(
        val basis: List<Bewertungsmodelle.Ergebnis>,
        val zaehlendeBasis: List<Bewertungsmodelle.Ergebnis>,
        val erweitert: Stand,
        val werte: List<Double>,
        val gesamt: Bewertungsmodelle.Gesamt?,
        val streuFaktor: Double?,
    ) {
        // Zusatzmodelle mit Wert, die in die Spanne zaehlen (ohne Rule of 40)
        // Median als blosse Information, wenn es zu wenige Modelle fuer ein Urteil gibt (null sonst)
        val infoMedian: Double? get() = if (gesamt == null) Bewertungsmodelle.infoMedian(werte) else null

        val zaehlendeErweiterung: List<Ergebnis>
            get() = erweitert.modelle.filter { it.zaehlt && it.anwendbar && (it.wertJeAktie ?: 0.0).let { v -> v > 0.0 && v.isFinite() } }

        // Zahl der Modelle, die in Median und Spanne zaehlen: dieselbe Zahl wie gesamt.anzahl
        val anzahl: Int get() = werte.size

        // Tragfaehiges Urteil mit zu breiter Streuung: "Uneinheitlich"
        val uneinheitlich: Boolean
            get() = uneinheitlich(gesamt, streuFaktor)
    }

    // [0.90] Unsicherheitsstufe nach der Zahl gueltiger Modelle (Vorbild: Finbox, https://finbox.com/blog/introducing-finbox-uncertainty-levels-to-fair-value-estimates/):
    // ab 6 normal, 4 bis 5 erhoeht; darunter gibt es keine Spanne und kein Urteil (Bewertungsmodelle.SPANNE_MIN_MODELLE).
    enum class Unsicherheit { NORMAL, ERHOEHT }

    fun unsicherheit(anzahl: Int): Unsicherheit? = when {
        anzahl >= 6 -> Unsicherheit.NORMAL
        anzahl >= Bewertungsmodelle.SPANNE_MIN_MODELLE -> Unsicherheit.ERHOEHT
        else -> null
    }

    fun uneinheitlich(gesamt: Bewertungsmodelle.Gesamt?, streuFaktor: Double?): Boolean =
        gesamt != null && gesamt.einstufung != null && Runde17x.tragfaehig(gesamt.anzahl) && (streuFaktor ?: 0.0) > Runde17x.schwelleUneinheitlich(gesamt.anzahl)

    fun auswerten(e: Bewertungsmodelle.Eingabe, waage: Int?, kennzahlenFehlen: Boolean): Auswertung {
        val basis = Bewertungsmodelle.alle(e)
        val erw = alle(e)
        val zaehlend = zaehlendeBasis(basis, erw, e.gattung)
        val werte = kombinierteWerte(basis, erw, e.gattung)
        val gesamt = gesamtMitErweiterung(basis, erw, e.gattung, e.kurs, waage, kennzahlenFehlen)
        return Auswertung(basis, zaehlend, erw, werte, gesamt, Runde17x.streuMass(werte))
    }

    // Basismodelle, die in die Spanne zaehlen koennen (ohne die ersetzten, siehe ersetzt)
    fun zaehlendeBasis(basis: List<Bewertungsmodelle.Ergebnis>, stand: Stand, gattung: Bewertungsmodelle.Gattung): List<Bewertungsmodelle.Ergebnis> =
        basis.filterNot { it.modell in ersetzt(stand, gattung) }
}
