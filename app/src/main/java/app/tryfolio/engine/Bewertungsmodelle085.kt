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
    const val CAPM_MIN = 7.0
    const val CAPM_MAX = 15.0
    const val STANDARD_STEUER = 0.25

    const val EV_FCF_OBERGRENZE = 120.0
    const val FCF_WACHSTUM_MAX = 20.0
    const val FCF_DAUERWACHSTUM = 2.5
    const val FCF_PHASE = 5
    const val REVERSE_DCF_MIN = -30.0
    const val REVERSE_DCF_MAX = 80.0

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

    // Ohlson (1980): US-GNP-Preisindex (Basis 1968 = 100, fortgeschrieben auf heutiges Preisniveau) und Schwelle 0,38 (P > 59 %)
    const val OHLSON_GNP_INDEX = 700.0
    const val OHLSON_GEFAHR_AB = 0.38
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
    }

    data class Annahme(val art: Art, val wert: Double, val kurz: Boolean = false)

    data class Ergebnis(
        val modell: Modell,
        val wertJeAktie: Double?,
        val annahmen: List<Annahme>,
        val anwendbar: Boolean,
        val grund: Grund?,
    )

    data class WaccErgebnis(
        val wacc: Double,
        val eigenkapitalkosten: Double,
        val fremdkapitalkosten: Double,
        val steuersatz: Double,
        val eigenkapitalAnteil: Double,
        val laenderPraemie: Double,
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

    private fun fcfVon(j: Qualitaet.Jahr, laufendNutzen: Boolean): Double? {
        val direkt = if (laufendNutzen) j.freierCashflowLaufend ?: j.freierCashflow else j.freierCashflow
        return ok(direkt) ?: ok(Kapitalkennzahlen.ownerEarnings(j))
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
        val rf = e.risikofrei.takeIf { it.isFinite() && it >= 0.0 } ?: 2.0
        val beta = e.beta?.takeIf { it.isFinite() && it > 0.0 }
            ?.coerceIn(Bewertungsmodelle.BETA_MIN, Bewertungsmodelle.BETA_MAX) ?: 1.0
        val crp = e.laenderPraemie.takeIf { it.isFinite() && it >= 0.0 }?.coerceAtMost(15.0) ?: 0.0
        val re = (rf + Bewertungsmodelle.AKTIENPRAEMIE * beta + crp).coerceIn(CAPM_MIN, CAPM_MAX)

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
        return WaccErgebnis(waccWert, re, rd, steuer, wE, crp)
    }

    // ---------------------------------------------------------------- 1. EV/FCF-Historie, Entity-FCF-Yield & FCF-Reverse-DCF

    fun evFcfHistorie(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.EV_FCF_HISTORIE
        if (e.gattung != Bewertungsmodelle.Gattung.NORMAL) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre)
        if (GewinnSchnitt.splitUngeklaert(bereinigt, e.splits, a)) return nicht(m, Grund.SPLIT)
        val j = bereinigt.sortedBy { it.ende }.takeLast(Bewertungsmodelle.HISTORIE_MAX)
        val mult = j.mapNotNull { x ->
            val k = kursAm(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.aktienHeute(x, e.splits, a) ?: return@mapNotNull null
            val fcf = fcfVon(x, laufendNutzen = false)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val schuld = x.gesamtschulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val kasse = x.kasse?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val ev = k * st + schuld - kasse
            if (!(ev > 0.0)) return@mapNotNull null
            (ev / fcf).takeIf { it.isFinite() && it in 1.0..EV_FCF_OBERGRENZE }
        }
        if (mult.size < Bewertungsmodelle.HISTORIE_MIN) return nicht(m, Grund.ZU_WENIG_JAHRE)
        val med = median(mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        val l = j.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
        val fcfAktuell = fcfVon(l, laufendNutzen = true) ?: return nicht(m, Grund.KEINE_DATEN)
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
        if (e.gattung != Bewertungsmodelle.Gattung.NORMAL) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        if (bereinigt.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val letzte = bereinigt.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE)
        val fcfs = letzte.mapIndexedNotNull { i, x -> fcfVon(x, laufendNutzen = i == letzte.lastIndex) }
        if (fcfs.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val basisFcf = fcfs.average()
        if (!(basisFcf > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)

        // Wachstum aus realen Kalenderjahren (FCF, sonst Gewinn, sonst Umsatz), gedeckelt auf 0 bis 20 %
        val reihe = bereinigt.takeLast(Bewertungsmodelle.WACHSTUM_JAHRE)
        val gRoh = cagrDatiert(reihe.mapNotNull { x -> fcfVon(x, false)?.let { x.ende to it } })
            ?: cagrDatiert(reihe.mapNotNull { x -> ok(x.nettogewinn)?.let { x.ende to it } })
            ?: cagrDatiert(reihe.mapNotNull { x -> ok(x.umsatz)?.let { x.ende to it } })
            ?: Bewertungsmodelle.wachstum(bereinigt)
            ?: return nicht(m, Grund.KEINE_DATEN)
        val g = gRoh.coerceIn(0.0, FCF_WACHSTUM_MAX)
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

        val fcfAktuell = fcfVon(l, laufendNutzen = true)?.takeIf { it > 0.0 } ?: basisFcf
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
        }
        return mit(m, wert, annahmen)
    }

    // Entity-FCF-Reverse-DCF: sucht das implizite 10-Jahres-FCF-Wachstum g*, das den aktuellen Enterprise Value rechtfertigt.
    fun fcfReverseDcf(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): FcfReverseDcfErgebnis? {
        if (e.gattung != Bewertungsmodelle.Gattung.NORMAL) return null
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val a = aktienZahl(e) ?: return null
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        val l = bereinigt.lastOrNull() ?: return null
        val fcf0 = fcfVon(l, laufendNutzen = true)?.takeIf { it > 0.0 } ?: return null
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
        j.investiertesKapital?.takeIf { it.isFinite() && it > 0.0 }?.let { return it }
        val ta = ok(j.bilanzsumme) ?: return null
        val cl = ok(j.kurzfristSchulden) ?: 0.0
        val kasse = ok(j.kasse) ?: 0.0
        val ic = ta - cl - kasse
        return ic.takeIf { it.isFinite() && it > 0.0 }
    }

    fun evaAnalyse(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): EvaAnalyse? {
        if (e.gattung != Bewertungsmodelle.Gattung.NORMAL) return null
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
        if (e.gattung != Bewertungsmodelle.Gattung.NORMAL) return nicht(m, Grund.UNPASSENDE_GATTUNG)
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
            if (analyse.laenderPraemie > 0.0) add(Annahme(Art.LAENDERPRAEMIE, analyse.laenderPraemie))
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
        if (e.gattung != Bewertungsmodelle.Gattung.REIT) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre)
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
        if (e.gattung != Bewertungsmodelle.Gattung.REIT) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val bereinigt = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        val affos = bereinigt.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE).mapNotNull { affo(it) }
        if (affos.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val basis = affos.average() / a
        if (!(basis > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)
        val ffoPaare = bereinigt.takeLast(Bewertungsmodelle.WACHSTUM_JAHRE).mapNotNull { x -> ffo(x)?.let { x.ende to it } }
        val g = (cagrDatiert(ffoPaare) ?: REIT_DAUERWACHSTUM).coerceIn(0.0, REIT_WACHSTUM_MAX)
        val crp = e.laenderPraemie.takeIf { it.isFinite() && it >= 0.0 }?.coerceAtMost(15.0) ?: 0.0
        val r = (Bewertungsmodelle.eigenkapitalkosten(e.risikofrei, e.beta) + crp).coerceIn(CAPM_MIN, CAPM_MAX)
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
            ),
        )
    }

    // ---------------------------------------------------------------- 4. 2-Phasen-Dividend-H-Model & Total Shareholder Yield

    internal fun dividendenWachstum(e: Bewertungsmodelle.Eingabe): Double? {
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
        val crp = e.laenderPraemie.takeIf { it.isFinite() && it >= 0.0 }?.coerceAtMost(15.0) ?: 0.0
        val r = (Bewertungsmodelle.eigenkapitalkosten(e.risikofrei, e.beta) + crp).coerceIn(CAPM_MIN, CAPM_MAX)
        val gL = minOf(H_MODEL_G_LANG, r - H_MODEL_ABSTAND_MIN)
        val gRoh = dividendenWachstum(e) ?: Bewertungsmodelle.wachstum(e.jahre) ?: gL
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
            ),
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
        if (!istSaas(e.sektor, e.branche)) return null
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
        if (!istSaas(e.sektor, e.branche)) return nicht(m, Grund.KEIN_SAAS)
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
    fun ohlsonOScore(jahreRoh: List<Qualitaet.Jahr>): OhlsonErgebnis? {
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

        val size = ln(maxOf(1.0, ta / OHLSON_GNP_INDEX))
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
            ).map { r ->
                val w = r.wertJeAktie
                if (r.modell.gesamt && r.anwendbar && w != null && !Bewertungsmodelle.plausibel(w, e.kurs)) {
                    nicht(r.modell, Grund.UNPLAUSIBEL, r.annahmen)
                } else r
            }
        }
        val ohlson = if (e.gattung == Bewertungsmodelle.Gattung.BANK || Qualitaet.ausgenommen(e.sektor, e.branche)) null else ohlsonOScore(e.jahre)
        return Stand(
            modelle = roh,
            wacc = waccErg,
            fcfReverseDcf = if (e.jeAktieGesperrt) null else fcfReverseDcf(e, waccErg),
            evaAnalyse = if (e.jeAktieGesperrt) null else evaAnalyse(e, waccErg),
            shareholderYield = if (e.jeAktieGesperrt) null else shareholderYield(e),
            ruleOf40 = if (e.jeAktieGesperrt) null else ruleOf40(e),
            ohlson = ohlson,
        )
    }

    // Werte der 0.85-Modelle, die in die Gesamtspanne zaehlen.
    fun werte(stand: Stand): List<Double> =
        stand.modelle.filter { it.modell.gesamt && it.anwendbar }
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
        val hatReitAffo = gattung == Bewertungsmodelle.Gattung.REIT &&
            stand.modelle.any { it.modell == Modell.REIT_AFFO && it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 }
        val gefilterteBasis = if (hatReitAffo) basis.filterNot { it.modell == Bewertungsmodelle.Modell.DCF } else basis
        return Bewertungsmodelle.gesamt(gefilterteBasis, kurs, waage, kennzahlenFehlen, werte(stand))
    }

    // Alle in der Gesamtspanne wirksamen Modellwerte (Basis + 0.85), aufsteigend sortiert.
    fun kombinierteWerte(
        basis: List<Bewertungsmodelle.Ergebnis>,
        stand: Stand,
        gattung: Bewertungsmodelle.Gattung,
    ): List<Double> {
        val hatReitAffo = gattung == Bewertungsmodelle.Gattung.REIT &&
            stand.modelle.any { it.modell == Modell.REIT_AFFO && it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 }
        val gefilterteBasis = if (hatReitAffo) basis.filterNot { it.modell == Bewertungsmodelle.Modell.DCF } else basis
        return (Bewertungsmodelle.werte(gefilterteBasis) + werte(stand)).sorted()
    }

    // Streut die Spanne der Modellwerte (hoechster durch niedrigsten) ueber diesen Faktor, gilt das Urteil als uneinheitlich:
    // Seite, Blatt und Bericht zeigen dann "Uneinheitlich" statt der Einstufung der Regeln.
    const val STREUUNG_UNEINHEITLICH = 5.0

    // Eine Quelle fuer Modellmenge, Median und Urteil: Basis- und Zusatzmodelle (beide zaehlen in die Spanne), dieselben Werte fuer
    // Median, Streuung und Lage des Kurses. Seite, Bewertungsblatt, Finder und Export rufen nur diese Funktion auf.
    // basis: alle Basismodelle (auch die nicht anwendbaren), zaehlendeBasis: die Basismodelle, die in die Spanne zaehlen koennen
    // (bei REITs mit AFFO ohne den Standard-DCF), erweitert: die Zusatzmodelle, werte: alle Werte der Spanne aufsteigend,
    // gesamt: Median, Spanne und Einstufung (null mit weniger als drei Modellen), streuFaktor: hoechster durch niedrigsten Wert.
    class Auswertung(
        val basis: List<Bewertungsmodelle.Ergebnis>,
        val zaehlendeBasis: List<Bewertungsmodelle.Ergebnis>,
        val erweitert: Stand,
        val werte: List<Double>,
        val gesamt: Bewertungsmodelle.Gesamt?,
        val streuFaktor: Double?,
    ) {
        // Zusatzmodelle mit Wert, die in die Spanne zaehlen (ohne Rule of 40)
        val zaehlendeErweiterung: List<Ergebnis>
            get() = erweitert.modelle.filter { it.modell.gesamt && it.anwendbar && (it.wertJeAktie ?: 0.0).let { v -> v > 0.0 && v.isFinite() } }

        // Zahl der Modelle, die in Median und Spanne zaehlen: dieselbe Zahl wie gesamt.anzahl
        val anzahl: Int get() = werte.size

        // Tragfaehiges Urteil mit zu breiter Streuung: "Uneinheitlich"
        val uneinheitlich: Boolean
            get() = uneinheitlich(gesamt, streuFaktor)
    }

    fun uneinheitlich(gesamt: Bewertungsmodelle.Gesamt?, streuFaktor: Double?): Boolean =
        gesamt != null && gesamt.einstufung != null && Runde17x.tragfaehig(gesamt.anzahl) && (streuFaktor ?: 0.0) > STREUUNG_UNEINHEITLICH

    fun auswerten(e: Bewertungsmodelle.Eingabe, waage: Int?, kennzahlenFehlen: Boolean): Auswertung {
        val basis = Bewertungsmodelle.alle(e)
        val erw = alle(e)
        val zaehlend = zaehlendeBasis(basis, erw, e.gattung)
        val werte = kombinierteWerte(basis, erw, e.gattung)
        val gesamt = gesamtMitErweiterung(basis, erw, e.gattung, e.kurs, waage, kennzahlenFehlen)
        return Auswertung(basis, zaehlend, erw, werte, gesamt, Runde17x.streuung(werte))
    }

    // Basismodelle, die in die Spanne zaehlen koennen: bei REITs mit AFFO-Wert ersetzt AFFO den Standard-DCF
    fun zaehlendeBasis(basis: List<Bewertungsmodelle.Ergebnis>, stand: Stand, gattung: Bewertungsmodelle.Gattung): List<Bewertungsmodelle.Ergebnis> {
        val hatReitAffo = gattung == Bewertungsmodelle.Gattung.REIT &&
            stand.modelle.any { it.modell == Modell.REIT_AFFO && it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 }
        return if (hatReitAffo) basis.filterNot { it.modell == Bewertungsmodelle.Modell.DCF } else basis
    }
}
