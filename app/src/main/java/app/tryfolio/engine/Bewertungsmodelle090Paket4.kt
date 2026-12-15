package app.tryfolio.engine

import java.time.LocalDate
import kotlin.math.pow

// [0.90] Bewertung Paket 4 und 5 (Uebernahmen aus der Gegenrecherche, nach Faktencheck 07 und 08): Forward-KGV, Dividendenrendite-Theorie nach Weiss,
// Total-Payout-Modell, Graham-NNWC, normalisierter Gewinn, 10-Cap, Payback Time, Lao Tang, Sticker Price, PR-Ratio sowie die Zeilen ohne Spannenwert
// (erwartete Rendite, Rule of X, Franchise Value). Alle Modelle rechnen mit dem zentralen Kostensatz (Kapitalkosten.kt), fehlende Eingaben ergeben keinen
// Wert, nie eine Null. Welches Modell bei welcher Gattung zaehlt, sagt allein Bewertungsrouter. Reine Rechnung ohne Netz.
object Bewertungsmodelle090Paket4 {

    // ---------------------------------------------------------------- Konstanten

    // Total Payout: Ausschuettung (Dividenden plus Netto-Rueckkaeufe) am Gewinn mindestens und hoechstens in Prozent. Rueckkaeufe duerfen den Gewinn kurz
    // uebersteigen (Apple 2026: Dividenden 15,7 und Rueckkaeufe 86,4 Mrd. bei 132 Mrd. Gewinn), ueber 120 % ist der Wert nicht tragfaehig. Eigene Wahl der App.
    const val TP_QUOTE_MIN = 25.0
    const val TP_QUOTE_MAX = 120.0
    // Jahre, ueber die die Netto-Rueckkaeufe gemittelt werden (sie schwanken), und die Mindestzahl davon mit Angabe
    const val TP_JAHRE = 3
    const val TP_JAHRE_MIN = 2

    // Weiss: Mindestzahl Kalenderjahre in Folge mit Dividende und Ausschuettungsquote hoechstens (Prozent), nach Auftrag und AAII-Artikel
    // (Weiss verlangt 25 Jahre ununterbrochene Dividende fuer Blue Chips, die App fuenf)
    const val WEISS_JAHRE_MIN = 5
    const val WEISS_AUSSCHUETTUNG_MAX = 80.0

    // Graham-NNWC (verbreitete Abschlaege, kein Primaertext von Graham): Forderungen 75 %, Vorraete 50 % des Buchwerts
    const val NNWC_FORDERUNGEN = 0.75
    const val NNWC_VORRAETE = 0.5

    // Normalisierter Gewinn: mindestens so viele Jahre mit Umsatz und Gewinn, Abstand zweier Stichtage in Tagen mindestens (SEC liefert Quartale)
    const val NORM_JAHRE_MIN = 7
    const val NORM_ABSTAND_TAGE = 340L

    // 10-Cap (Phil Town): Owner Earnings durch 10 % Rendite
    const val ZEHN_CAP_RENDITE = 10.0

    // Payback Time (Phil Town): in acht Jahren soll der kumulierte freie Cashflow den Kaufpreis erreichen
    const val PAYBACK_JAHRE = 8

    // Lao Tang: Jahre der Fortschreibung, Kaufgrenze, Verkaufsgrenze (Anteil des Zielwerts und Kurs-Gewinn-Verhaeltnis), Abschlag bei hoher Verschuldung.
    // Die Quelle nennt "hoch verschuldet" ohne Zahl: die Schwelle (Finanzschulden durch Bilanzsumme) ist eine eigene Wahl der App.
    const val LAO_JAHRE = 3
    const val LAO_KAUF = 0.5
    const val LAO_VERKAUF = 1.5
    const val LAO_VERKAUF_KGV = 50.0
    const val LAO_ABSCHLAG_SCHULDEN = 0.7
    const val LAO_SCHULDEN_HOCH = 0.4
    // Der sichere Zins im Nenner mindestens so hoch (Prozent): bei 0,5 % wuerde der Zielwert das Zweihundertfache des Cashflows
    const val LAO_ZINS_MIN = 1.0

    // Sticker Price (Phil Town): Jahre, Mindestrendite, Kaufgrenze, Obergrenze des Wachstums. Town nennt keine Obergrenze: 15 % ist eine eigene Vorsicht (wie die Historie der Modelle; bei 25 % stand Microsoft beim 2,6-Fachen des Kurses).
    const val STICKER_JAHRE = 10
    const val STICKER_RENDITE = 15.0
    const val STICKER_KAUF = 0.5
    const val STICKER_WACHSTUM_MAX = 15.0

    // Erwartete Rendite: Jahre der Fortschreibung, Wachstum begrenzt wie die Historie der Modelle (0 bis 15 Prozent)
    const val RENDITE_JAHRE = 5

    // ---------------------------------------------------------------- Hilfen

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    private fun nicht(m: Bewertungsmodelle085.Modell, g: Bewertungsmodelle085.Grund, a: List<Bewertungsmodelle085.Annahme> = emptyList()) =
        Bewertungsmodelle085.Ergebnis(m, null, a, false, g)

    // nebenwert: der Wert zaehlt nicht in die Spanne
    private fun mit(m: Bewertungsmodelle085.Modell, wert: Double, a: List<Bewertungsmodelle085.Annahme>, nebenwert: Boolean = false): Bewertungsmodelle085.Ergebnis =
        if (wert.isFinite() && wert > 0.0) Bewertungsmodelle085.Ergebnis(m, wert, a, true, null, nebenwert)
        else nicht(m, Bewertungsmodelle085.Grund.WERT_NEGATIV, a)

    private fun letztes(e: Bewertungsmodelle.Eingabe): Qualitaet.Jahr? = Qualitaet.einheitBereinigt(e.jahre).maxByOrNull { it.ende }

    private fun kgvMedian(e: Bewertungsmodelle.Eingabe): Pair<Double?, Bewertungsmodelle085.Grund> {
        val k = Bewertungsmodelle.kgvHistorie(e)
        val med = k.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.KGV }?.wert?.takeIf { k.anwendbar && it > 0.0 }
        val grund = if (e.kursHistorie.isEmpty()) Bewertungsmodelle085.Grund.KEINE_KURSHISTORIE else Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE
        return med to grund
    }

    // [0.90] Jahre, aus denen der KGV-Median stammt (Annahme JAHRE des KGV-Modells); null ohne Median
    private fun kgvJahre(e: Bewertungsmodelle.Eingabe): Double? =
        Bewertungsmodelle.kgvHistorie(e).annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.JAHRE }?.wert

    // Dividende je Aktie der letzten zwoelf Monate: Angabe der Quelle, sonst Kurs mal Rendite; null ohne Dividende
    private fun dividendeTtm(e: Bewertungsmodelle.Eingabe): Double? {
        e.dividendeJeAktie?.takeIf { it > 0.0 && it.isFinite() }?.let { return it }
        val k = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        return (e.dividendenrendite.takeIf { it > 0.0 && it.isFinite() } ?: return null).let { k * it / 100.0 }
    }

    // Ausschuettungsquote in Anteilen: Angabe der Quelle, sonst Dividende durch Gewinn des letzten Abschlusses
    private fun ausschuettung(e: Bewertungsmodelle.Eingabe): Double? {
        if (e.ausschuettung.isFinite() && e.ausschuettung in 1.0..100.0) return e.ausschuettung / 100.0
        val l = letztes(e) ?: return null
        val d = ok(l.dividenden)?.takeIf { it >= 0.0 } ?: return null
        val n = ok(l.nettogewinn)?.takeIf { it > 0.0 } ?: return null
        return (d / n).coerceIn(0.0, 1.0)
    }

    // Kalenderjahre in Folge mit mindestens einem Ex-Tag, vom juengsten Jahr rueckwaerts. Das laufende Jahr zaehlt, wenn es schon einen Ex-Tag hat, sonst
    // beginnt die Zaehlung im Vorjahr. exTageMs: Ex-Tage in Millisekunden.
    // Handrechnung: Ex-Tage in 2021, 2022, 2023, 2025, 2026, jetzt 2026: 2026, 2025 gezaehlt, 2024 fehlt: 2 Jahre.
    fun jahreInFolge(exTageMs: List<Long>, jetztMs: Long): Int {
        fun jahr(ms: Long) = LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L)).year
        val jahre = exTageMs.map { jahr(it) }.toSet()
        if (jahre.isEmpty()) return 0
        val jetzt = jahr(jetztMs)
        var j = if (jetzt in jahre) jetzt else jetzt - 1
        var n = 0
        while (j in jahre) { n++; j-- }
        return n
    }

    // ---------------------------------------------------------------- Modelle in der Spanne und Nebenwerte

    // Alle Modelle dieses Pakets in der Reihenfolge der Anzeige
    fun modelle(e: Bewertungsmodelle.Eingabe): List<Bewertungsmodelle085.Ergebnis> = listOf(
        forwardKgv(e), totalPayout(e), weiss(e), nnwc(e), normalisierterGewinn(e), zehnCap(e), paybackZeit(e), laoTang(e), stickerPreis(e), prRatio(e),
    )

    // Forward-KGV (Liu, Nissim und Thomas, Journal of Accounting Research 40(1), 2002: Vielfache auf erwartete Gewinne bewerten genauer als auf vergangene,
    // https://business.columbia.edu/sites/default/files-efs/pubfiles/318/Equity_Valuation_Using_Multiples.pdf):
    //   Wert je Aktie = erwarteter Gewinn je Aktie des naechsten Jahres mal angemessenes Vorwaerts-KGV.
    // [0.90] Das angemessene Vorwaerts-KGV ist der eigene Median der Seite (nachlaufendes KGV, Band der eigenen Geschichte) auf Vorwaertsbasis gebracht:
    // Median mal Gewinn heute durch Gewinn naechstes Jahr, hoechstens der Median selbst. Ein nachlaufendes Vielfaches auf einen Gewinn von morgen
    // zu legen zaehlte das Wachstum doppelt (Apple 371 $, Microsoft 867 $ bei Kursen von 340 und 430 $). Waechst der Gewinn, gleicht der Wert damit dem KGV-Modell
    // der Historie; faellt er, liegt der Wert darunter (der erwartete Gewinn gilt mit dem Median selbst). Der erwartete Gewinn ist Kurs durch das erwartete
    // KGV der Quelle (damit stimmt die Waehrung mit dem Kurs ueberein).
    // Handrechnung: Kurs 100, erwartetes KGV 20 gleich Gewinn 5, Gewinn heute 4, Median-KGV 15: Vorwaerts-KGV 15 mal 4 durch 5 gleich 12, Wert 60.
    fun forwardKgv(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.FORWARD_KGV
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val fkgv = e.kgvErwartet?.takeIf { it > 0.0 && it.isFinite() } ?: return nicht(m, Bewertungsmodelle085.Grund.KEIN_ERWARTETER_GEWINN)
        val (med, grund) = kgvMedian(e)
        if (med == null) return nicht(m, grund)
        val eps = kurs / fkgv
        val heute = Bewertungsmodelle.gewinnJeAktie(e)
        val angemessen = if (heute != null && heute > 0.0) minOf(med, med * heute / eps) else med
        return mit(
            m, eps * angemessen,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_ERWARTET, eps, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV, angemessen, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV_ERWARTET, fkgv),
            ) + listOfNotNull(kgvJahre(e)?.let { Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, it, true) }),
        )
    }

    // Total-Payout-Modell (Boudoukh, Michaely, Richardson und Roberts, Journal of Finance 62(2), 2007: Dividenden plus Netto-Rueckkaeufe sagen Renditen
    // besser voraus als die Dividende allein, https://econpapers.repec.org/RePEc:bla:jfinan:v:62:y:2007:i:2:p:877-915):
    //   Ausschuettung je Aktie = Dividende der letzten zwoelf Monate plus Netto-Rueckkauf je Aktie (Mittel der letzten drei Jahre, weil Rueckkaeufe schwanken),
    //   Wert je Aktie = Ausschuettung mal (1 plus g) durch (Eigenkapitalkosten minus g), g wie im Gordon-Modell (Wachstum der Historie, hoechstens 4 %).
    // Netto-Rueckkauf = Rueckkaeufe minus neu ausgegebene Aktien (Yahoo NetCommonStockIssuance mit umgekehrtem Vorzeichen). Zaehlt in die Spanne und ersetzt
    // dann das Gordon-Modell, wenn die Rueckkaeufe die Dividende uebersteigen; sonst Nebenwert (beide rechnen mit derselben Dividende).
    // Handrechnung: Dividende 1,0, Netto-Rueckkauf 2,0 je Aktie, Kosten 9 %, g 2 %: 3,0 mal 1,02 durch 0,07 gleich 43,71.
    fun totalPayout(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.TOTAL_PAYOUT
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.aktienZahl(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val jahre = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        val netto = jahre.takeLast(TP_JAHRE).mapNotNull { ok(it.nettoRueckkauf) }
        if (netto.size < TP_JAHRE_MIN) return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val rueck = netto.average() / a
        if (!(rueck > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEINE_RUECKKAEUFE)
        val div = dividendeTtm(e) ?: 0.0
        val gewinne = jahre.takeLast(Bewertungsmodelle.GORDON_GEWINNJAHRE).mapNotNull { ok(it.nettogewinn) }
        if (e.gattung != Bewertungsmodelle.Gattung.REIT && (gewinne.isEmpty() || gewinne.any { it <= 0.0 })) return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val gesamt = div + rueck
        val eps = Bewertungsmodelle.gewinnJeAktie(e)
        if (eps != null) {
            val quote = gesamt / eps * 100.0
            if (quote < TP_QUOTE_MIN || quote > TP_QUOTE_MAX) return nicht(m, Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB)
        }
        val satz = Kapitalkosten.satz(e)
        val r = satz.eigenkapital
        val g = (Bewertungsmodelle.wachstum(e) ?: 0.0).coerceIn(0.0, minOf(Bewertungsmodelle.GORDON_WACHSTUM_MAX, r - Bewertungsmodelle.GORDON_ABSTAND_MIN))
        val wert = gesamt * (1.0 + g / 100.0) / ((r - g) / 100.0)
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DIVIDENDE_JE_AKTIE, div, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.RUECKKAUF_JE_AKTIE, rueck, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, g),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DISKONTSATZ, r),
            ) + Bewertungsmodelle085.satzAnnahmen(satz),
            nebenwert = !(rueck > div),
        )
    }

    // Dividendenrendite-Theorie nach Weiss (Geraldine Weiss, "Investment Quality Trends"; AAII-Artikel "The Weiss Approach to Value in Blue-Chip Stocks",
    // https://www.aaii.com/journal/article/the-weiss-approach-to-value-in-blue-chip-stocks): Eine Aktie ist guenstig, wenn die Dividendenrendite nahe ihrem
    // historischen Hoch liegt, teuer nahe dem Tief. Umgeformt: Wert je Aktie = Dividende der letzten zwoelf Monate durch die mittlere Dividendenrendite der
    // letzten fuenf Jahre. Die Umformung ist keine Zitierung von Weiss (er nennt Hoch und Tief, die Quelle der App liefert nur den Fuenfjahresschnitt).
    // Nur bei mindestens fuenf Kalenderjahren in Folge mit Dividende und einer Ausschuettung unter 80 %. Fuer die Regel gibt es keinen unabhaengigen
    // Einzelaktien-Beleg (Faktencheck 15.12.2026, Notiz 07 Nr. 8; Marktebene: Fama und French 1988): Nebenwert.
    // Handrechnung: Dividende 3,0, mittlere Rendite 3 %: 3,0 durch 0,03 gleich 100.
    fun weiss(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.WEISS
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val d = dividendeTtm(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DIVIDENDE)
        val y5 = e.dividendenrendite5J.takeIf { it > 0.0 && it.isFinite() } ?: return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val jahre = e.dividendenJahre ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (jahre < WEISS_JAHRE_MIN) return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val q = ausschuettung(e)?.times(100.0) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (q >= WEISS_AUSSCHUETTUNG_MAX) return nicht(m, Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB)
        return mit(
            m, d / (y5 / 100.0),
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DIVIDENDE_JE_AKTIE, d, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.RENDITE_5J, y5, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, jahre.toDouble()),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.AUSSCHUETTUNG, q),
            ),
            nebenwert = true,
        )
    }

    // Strenger Net-Net, Graham-NNWC (verbreitete Abschlaege, kein Primaertext von Graham; oldschoolvalue.com/?p=190): Kasse samt kurzfristigen Anlagen zu 100 %,
    // Forderungen zu 75 %, Vorraete zu 50 %, minus alle Verbindlichkeiten, je Aktie. Das strengere Gegenstueck zum Net-Net (Umlaufvermoegen minus Verbindlichkeiten
    // ohne Abschlaege) und eine Untergrenze, die nicht in die Spanne zaehlt. Fehlt die Angabe zu Vorraeten (Dienstleister fuehren keine), zaehlen sie null;
    // fehlen Kasse, Forderungen oder Verbindlichkeiten, gibt es keinen Wert.
    // Handrechnung: Kasse 100, Forderungen 200 (150), Vorraete 100 (50), Verbindlichkeiten 250: 50 insgesamt, bei 10 Aktien 5.
    fun nnwc(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.NNWC
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.aktienZahl(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val l = letztes(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val kasse = ok(l.kasse)?.takeIf { it >= 0.0 } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ford = ok(l.forderungen)?.takeIf { it >= 0.0 } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val vor = ok(l.vorraete)?.takeIf { it >= 0.0 } ?: 0.0
        val verb = ok(l.verbindlichkeiten) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val je = (kasse + NNWC_FORDERUNGEN * ford + NNWC_VORRAETE * vor - verb) / a
        if (!(je > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.WERT_NEGATIV)
        return mit(
            m, je, listOf(Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.NNWC_JE_AKTIE, je, true)), nebenwert = true,
        )
    }

    // Stichtage der Nettomarge: aus den SEC-Reihen (Gewinn je Aktie mal Aktien durch Umsatz je Stichtag, im Abstand von rund einem Jahr, juengster zuerst)
    // oder aus den Jahresabschluessen (Nettogewinn durch Umsatz). Mindestens NORM_JAHRE_MIN Stichtage, sonst null.
    fun nettomargen(e: Bewertungsmodelle.Eingabe): List<Double>? {
        if (e.ebitdaBasenSec) {
            val basen = e.ebitdaBasen.sortedByDescending { it.tag }
            val gewaehlt = ArrayList<Historie078.Basis>()
            for (b in basen) {
                if (gewaehlt.isEmpty() || gewaehlt.last().tag - b.tag >= NORM_ABSTAND_TAGE) gewaehlt.add(b)
            }
            val marge = gewaehlt.mapNotNull { b ->
                val eps = ok(b.eps) ?: return@mapNotNull null
                val ak = ok(b.aktien)?.takeIf { it > 0.0 } ?: return@mapNotNull null
                val u = ok(b.umsatz)?.takeIf { it > 0.0 } ?: return@mapNotNull null
                (eps * ak / u * 100.0).takeIf { it.isFinite() }
            }
            if (marge.size >= NORM_JAHRE_MIN) return marge
        }
        val marge = Qualitaet.einheitBereinigt(e.jahre).mapNotNull { j ->
            val n = ok(j.nettogewinn) ?: return@mapNotNull null
            val u = ok(j.umsatz)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            (n / u * 100.0).takeIf { it.isFinite() }
        }
        return marge.takeIf { it.size >= NORM_JAHRE_MIN }
    }

    // Normalisierter Gewinn, Mid-Cycle (Damodaran, "Normalizing earnings": bei zyklischen Firmen den Gewinn aus dem Umsatz mal der mittleren Marge ueber den
    // Zyklus schaetzen, https://pages.stern.nyu.edu/~adamodar/New_Home_Page/valquestions/normearn.htm):
    //   Gewinn je Aktie = Umsatz je Aktie mal Median der Nettomarge ueber mindestens sieben Jahre, Wert je Aktie = dieser Gewinn mal Median des eigenen KGV.
    // Die Reihe stammt bei US-Firmen aus den SEC-Daten, sonst aus den Jahresabschluessen; Yahoo liefert nur vier Jahre, also gibt es dort keinen Wert.
    // Nebenwert fuer Zykliker (Lynch-Typ Zykliker).
    // Handrechnung: Margen 2, 4, 6, 8, 10, 12, 14 Prozent (Median 8), Umsatz 1000 bei 100 Aktien (10 je Aktie), Median-KGV 12: 10 mal 0,08 mal 12 gleich 9,6.
    fun normalisierterGewinn(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.NORMALISIERTER_GEWINN
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.aktienZahl(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val margen = nettomargen(e) ?: return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE_SIEBEN)
        val med = Bewertungsmodelle.median(margen) ?: return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE_SIEBEN)
        if (!(med > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.WERT_NEGATIV)
        val l = letztes(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val umsatz = e.umsatzTtm?.takeIf { it > 0.0 && it.isFinite() } ?: ok(l.umsatz)?.takeIf { it > 0.0 } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val (kgv, grund) = kgvMedian(e)
        if (kgv == null) return nicht(m, grund)
        val eps = umsatz / a * med / 100.0
        return mit(
            m, eps * kgv,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.MARGE_MEDIAN, med, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV, kgv, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, margen.size.toDouble()),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_JE_AKTIE, eps),
            ),
            nebenwert = true,
        )
    }

    // 10-Cap (Phil Town, Rule #1, ruleoneinvesting.com Blog "Calculate the buy price of a stock"): Der Kaufpreis ist so hoch, dass die Owner Earnings 10 % des
    // Preises ausmachen, also Owner Earnings mal 10. Owner Earnings nach Greenwald (Kapitalkennzahlen.ownerEarnings: Erhaltungs-Capex statt Gesamt-Capex).
    // Konvention ohne Renditebeleg: Nebenwert.
    // Handrechnung: Owner Earnings 500 bei 100 Aktien: 500 durch 0,10 gleich 5000, je Aktie 50.
    fun zehnCap(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.ZEHN_CAP
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.aktienZahl(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val oe = Kapitalkennzahlen.ownerEarnings(Qualitaet.einheitBereinigt(e.jahre)) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val je = oe / a
        return mit(
            m, je / (ZEHN_CAP_RENDITE / 100.0),
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.OWNER_EARNINGS_JE_AKTIE, je, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.ZIELRENDITE, ZEHN_CAP_RENDITE),
            ),
            nebenwert = true,
        )
    }

    // Freier Cashflow je Aktie des juengsten Jahres (letzte zwoelf Monate vor dem Abschluss), nach dem Schalter ohne aktienbasierte Verguetung
    private fun fcfJeAktie(e: Bewertungsmodelle.Eingabe, a: Double): Pair<Double, Double?>? {
        val l = letztes(e) ?: return null
        val roh = ok(l.freierCashflowLaufend) ?: ok(l.freierCashflow) ?: ok(Kapitalkennzahlen.freierCashflow(l)) ?: return null
        val abz = Aktienverguetung.abzug(l, Aktienverguetung.abziehen(e.jahre, e.sbcModus))
        val netto = roh - abz
        return netto / a to (if (abz > 0.0 && roh > 0.0) abz / roh * 100.0 else null)
    }

    // Payback Time (Phil Town, Rule #1, Blog "Calculate the buy price of a stock": sechs bis acht Jahre, bis der freie Cashflow den Preis zurueckverdient):
    //   Preis, bei dem die Summe der freien Cashflows der naechsten acht Jahre, mit dem bisherigen Gewinnwachstum (0 bis 15 %) fortgeschrieben, gleich dem
    //   Kaufpreis ist: FCF je Aktie mal Summe von (1 plus g) hoch t fuer t gleich 1 bis 8. Acht Jahre sind das obere Ende der Spanne von Town.
    // Handrechnung: FCF 10 je Aktie, g gleich 10 %: 10 mal (1,1 plus 1,1^2 bis 1,1^8) gleich 125,80. Bei g gleich 0 gilt 80.
    fun paybackZeit(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.PAYBACK_ZEIT
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.aktienZahl(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val (fcf, sbc) = fcfJeAktie(e, a) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (!(fcf > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEIN_CASHFLOW)
        val g = Bewertungsmodelle.wachstum(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val summe = (1..PAYBACK_JAHRE).sumOf { (1.0 + g / 100.0).pow(it) }
        return mit(
            m, fcf * summe,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.FCF_JE_AKTIE, fcf, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, g, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, PAYBACK_JAHRE.toDouble()),
            ) + (sbc?.let { listOf(Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.SBC_ABZUG, it)) } ?: emptyList()),
            nebenwert = true,
        )
    }

    // Lao Tang (老唐, "Value Investing Praxishandbuch"; Blog values.fun/posts/2212afae.html, Faktencheck 07 Nr. 10): Zielwert in drei Jahren = freier Cashflow des
    // dritten Jahres durch den sicheren Zins (4 % gleich das 25-Fache), bei hoher Verschuldung minus 30 %. Kauf bei hoechstens 50 % des Zielwerts, Verkauf beim
    // Kleineren von 150 % des Zielwerts und dem 50-fachen Gewinn. Der Cashflow des dritten Jahres ist der heutige mit dem bisherigen Wachstum (0 bis 15 %)
    // fortgeschrieben. Eine Konvention ohne Studie: Nebenwert.
    // Handrechnung: FCF 10 je Aktie, g gleich 0, Zins 4 %: Zielwert 10 durch 0,04 gleich 250, Kaufgrenze 125, Verkaufsgrenze 375 (bei Gewinn 10: Grenze 500).
    fun laoTang(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.LAO_TANG
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.aktienZahl(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val (fcf0, sbc) = fcfJeAktie(e, a) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (!(fcf0 > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEIN_CASHFLOW)
        val g = Bewertungsmodelle.wachstum(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val satz = Kapitalkosten.satz(e)
        val zins = maxOf(satz.zins, LAO_ZINS_MIN)
        val l = letztes(e)
        val schuldenAnteil = l?.let { x -> ok(x.gesamtschulden)?.let { s -> ok(x.bilanzsumme)?.takeIf { it > 0.0 }?.let { b -> s / b } } }
        val hoch = schuldenAnteil != null && schuldenAnteil > LAO_SCHULDEN_HOCH
        val fcf3 = fcf0 * (1.0 + g / 100.0).pow(LAO_JAHRE)
        val ziel = fcf3 / (zins / 100.0) * (if (hoch) LAO_ABSCHLAG_SCHULDEN else 1.0)
        val eps = Bewertungsmodelle.gewinnJeAktie(e)
        // [0.90] Die Verkaufsgrenze liegt nie unter der Kaufgrenze (Nestle: 166 gegen 190)
        val verkauf = maxOf(minOf(LAO_VERKAUF * ziel, eps?.let { LAO_VERKAUF_KGV * it } ?: Double.MAX_VALUE), ziel * LAO_KAUF)
        return mit(
            m, ziel,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.FCF_JE_AKTIE, fcf3, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.SICHERER_ZINS, zins),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KAUFGRENZE, ziel * LAO_KAUF, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.VERKAUFSGRENZE, verkauf),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, g),
            ) + (if (hoch) listOf(Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.ABSCHLAG_SCHULDEN, (1.0 - LAO_ABSCHLAG_SCHULDEN) * 100.0)) else emptyList()) +
                (sbc?.let { listOf(Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.SBC_ABZUG, it)) } ?: emptyList()),
            nebenwert = true,
        )
    }

    // Sticker Price (Phil Town, Rule #1, AAII-Artikel "The Rule #1 Approach to Finding Wonderful Companies"):
    //   g = Kleineres von bisherigem Eigenkapitalwachstum und geschaetztem Gewinnwachstum, Gewinn in zehn Jahren = Gewinn heute mal (1 plus g) hoch 10,
    //   Zukunfts-KGV = Kleineres von 2 mal g und dem mittleren KGV der Historie, Sticker Price = Gewinn mal KGV, mit 15 % ueber zehn Jahre abgezinst.
    //   Kaufgrenze (Margin of Safety) 50 % des Sticker Price.
    // Das geschaetzte Gewinnwachstum sind die Analysten fuer das naechste Jahr, ohne sie das bisherige Gewinnwachstum. Wachstum hoechstens 15 %.
    // Handrechnung: Gewinn 2, g 10 %, mittleres KGV 25: Zukunfts-KGV min(20, 25) gleich 20, Gewinn in zehn Jahren 2 mal 1,1^10 gleich 5,187, mal 20 gleich
    // 103,75, durch 1,15^10 (4,0456) gleich 25,65; Kaufgrenze 12,82.
    fun stickerPreis(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.STICKER_PREIS
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val eps = Bewertungsmodelle.gewinnJeAktie(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val jahre = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }
        val ekWachstum = Bewertungsmodelle085.cagrDatiert(jahre.mapNotNull { j -> ok(j.eigenkapitalStamm)?.let { j.ende to it } }) ?: return nicht(m, Bewertungsmodelle085.Grund.KEIN_WACHSTUM)
        val epsWachstum = e.wachstumErwartet?.takeIf { it.isFinite() } ?: Bewertungsmodelle.wachstum(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEIN_WACHSTUM)
        val g = minOf(ekWachstum, epsWachstum).coerceAtMost(STICKER_WACHSTUM_MAX)
        if (!(g > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEIN_WACHSTUM)
        val (kgv, grund) = kgvMedian(e)
        if (kgv == null) return nicht(m, grund)
        val zukunft = minOf(2.0 * g, kgv)
        val preis = eps * (1.0 + g / 100.0).pow(STICKER_JAHRE) * zukunft / (1.0 + STICKER_RENDITE / 100.0).pow(STICKER_JAHRE)
        return mit(
            m, preis,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, g, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV_ZUKUNFT, zukunft, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KAUFGRENZE, preis * STICKER_KAUF, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_JE_AKTIE, eps),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.ZIELRENDITE, STICKER_RENDITE),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, STICKER_JAHRE.toDouble()),
            ),
            nebenwert = true,
        )
    }

    // N der PR-Ratio (Ding Ning): 1 ab 50 % Ausschuettung, 2 bis 25 %, dazwischen 0,5 durch die Ausschuettung (Anteil)
    fun prFaktorN(ausschuettung: Double): Double = when {
        ausschuettung >= 0.5 -> 1.0
        ausschuettung <= 0.25 -> 2.0
        else -> 0.5 / ausschuettung
    }

    // PR-Ratio (市赚率, Ding Ning auf Xueqiu, Community-Konvention ohne Studie; Faktencheck 08 Nr. 3.16): PR = N mal KGV durch Eigenkapitalrendite (in Prozent),
    // fair bei PR gleich 1. Umgestellt: faires KGV = Rendite in Prozent durch N, Wert je Aktie = Gewinn je Aktie mal faires KGV, also Gewinn mal 100 mal Rendite
    // (als Anteil) durch N. Nur fuer stabile Dividendenzahler (Ausschuettung unter 90 %, drei Jahre mit Dividende und Gewinn), nicht fuer Zykliker und Tech.
    // Handrechnung: Gewinn 5, Rendite 20 %, Ausschuettung 60 % (N gleich 1): 5 mal 100 mal 0,20 durch 1 gleich 100. Bei 40 % ist N gleich 1,25 und der Wert 80.
    fun prRatio(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.PR_RATIO
        if (!Bewertungsrouter.passt(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        if (!(e.dividendenrendite > 0.0) || !(e.dividendenrendite5J > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val eps = Bewertungsmodelle.gewinnJeAktie(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roe = Bewertungsmodelle.ekRenditeMittel(e)?.takeIf { it > 0.0 } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val q = ausschuettung(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (!(q > 0.0) || q * 100.0 > Bewertungsmodelle.GORDON_AUSSCHUETTUNG_MAX) return nicht(m, Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB)
        val gewinne = Qualitaet.einheitBereinigt(e.jahre).sortedBy { it.ende }.takeLast(Bewertungsmodelle.GORDON_GEWINNJAHRE).mapNotNull { ok(it.nettogewinn) }
        if (gewinne.isEmpty() || gewinne.any { it <= 0.0 }) return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val n = prFaktorN(q)
        return mit(
            m, eps * 100.0 * (roe / 100.0) / n,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_JE_AKTIE, eps, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, roe, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.AUSSCHUETTUNG, q * 100.0),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.FAKTOR_N, n),
            ),
            nebenwert = true,
        )
    }

    // ---------------------------------------------------------------- Zeilen ohne Spannenwert

    // Erwartete Jahresrendite in Prozent bei fuenf Jahren Halten: Gewinn mit dem erwarteten (sonst bisherigen) Wachstum fortgeschrieben, am Ende zum eigenen
    // Median-KGV verkauft, dazu die mit dem Gewinn wachsende Dividende. Die Rechnung ist Analysis.fairValue (Fair-Value-Rechner der App, Regler Wachstum,
    // Jahre, Exit-KGV): impliedReturn loest Kurs gleich Summe der Dividenden und Endkurs, abgezinst mit i. Keine Prognose, eine Rechnung auf Annahmen.
    // analysten: das Wachstum stammt von den Analysten fuer das naechste Jahr, sonst aus der Historie.
    class ErwarteteRendite(val rendite: Double, val wachstum: Double, val exitKgv: Double, val jahre: Int, val analysten: Boolean)

    fun erwarteteRendite(e: Bewertungsmodelle.Eingabe): ErwarteteRendite? {
        if (!Bewertungsrouter.zeigtRendite(e)) return null
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val eps = Bewertungsmodelle.gewinnJeAktie(e) ?: return null
        val analysten = e.wachstumErwartet?.takeIf { it.isFinite() }
        val g = (analysten ?: Bewertungsmodelle.wachstum(e) ?: return null).coerceIn(0.0, Bewertungsmodelle.WACHSTUM_MAX)
        val (kgv, _) = kgvMedian(e)
        // [0.90] Das KGV beim Verkauf liegt hoechstens beim heutigen KGV: die Rueckkehr auf einen alten Median (NVIDIA 45,6 gegen heute 13,3) ergab 47,8 % im Jahr allein aus der Aufwertung
        val exit = (kgv ?: return null).let { med -> e.kgv?.takeIf { it > 0.0 && it.isFinite() }?.let { minOf(med, it) } ?: med }
        val fv = Analysis.fairValue(eps, kurs, g, RENDITE_JAHRE, exit, 0.0, e.dividendenrendite) ?: return null
        if (!fv.impliedReturn.isFinite()) return null
        return ErwarteteRendite(fv.impliedReturn, g, exit, RENDITE_JAHRE, analysten != null)
    }

    // Rule of X (Bessemer Venture Partners, "The Rule of X", 02.01.2024, https://www.bvp.com/atlas/the-rule-of-x): Wachstum mal Multiplikator plus Marge des freien
    // Cashflows. Bessemer nennt 2 fuer private und 2 bis 3 fuer boersennotierte Firmen, die App rechnet mit 2. Gegen den fairen Unternehmenswert zum Umsatz
    // erklaert die Kennzahl mehr als die Rule of 40 (R-Quadrat 62 gegen 50 Prozent, Bessemer, Stand spaetes 2023). Eine Abbildung der Zahl auf einen Preis nennt
    // Bessemer nicht: Kennzahlzeile ohne Modellwert. Nur bei Software mit freiem Cashflow.
    // Handrechnung: Wachstum 20 %, Marge des freien Cashflows 22 %: 2 mal 20 plus 22 gleich 62.
    const val RULE_X_MULTIPLIKATOR = 2.0

    class RuleOfX(val punktzahl: Double, val wachstum: Double, val marge: Double, val multiplikator: Double)

    fun ruleOfX(e: Bewertungsmodelle.Eingabe): RuleOfX? {
        if (!Bewertungsrouter.zeigtRuleOfX(e)) return null
        val r = Bewertungsmodelle085.ruleOf40(e) ?: return null
        if (!r.ausFcf) return null
        val p = r.umsatzWachstum * RULE_X_MULTIPLIKATOR + r.marge
        if (!p.isFinite()) return null
        return RuleOfX(p, r.umsatzWachstum, r.marge, RULE_X_MULTIPLIKATOR)
    }

    // Franchise Value (Greenwald, Judd, Kahn, Sonkin, "Value Investing: From Graham to Buffett and Beyond", 2001): Ertragswert (EPV) minus Wiederbeschaffungswert der
    // Aktiva (ARV). Liegt der EPV ueber dem ARV, haelt eine Eintrittsbarriere den Gewinn hoch, sonst nicht. Der ARV ist hier grob: der Buchwert ohne Firmenwert und
    // immaterielle Werte (Tangible Book Value, sonst der Buchwert), ohne Anpassung der einzelnen Posten. Greenwald nennt Abschlaege je Posten, die die Quellen der
    // App nicht belegen (Faktencheck 15.12.2026, Notiz 07 Nr. 17). Je Aktie.
    // Handrechnung: EPV 40, ARV grob 25: Franchise Value 15.
    class Franchise(val epv: Double, val arv: Double, val franchise: Double)

    fun franchise(e: Bewertungsmodelle.Eingabe): Franchise? {
        if (!Bewertungsrouter.zeigtFranchise(e)) return null
        val epv = Bewertungsmodelle.ertragswert(e).takeIf { it.anwendbar }?.wertJeAktie?.takeIf { it > 0.0 } ?: return null
        val a = Bewertungsmodelle.aktienZahl(e) ?: return null
        val arv = letztes(e)?.let { ok(it.sachBuchwert)?.takeIf { v -> v > 0.0 }?.let { v -> v / a } } ?: Bewertungsmodelle.buchwert(e)?.takeIf { it > 0.0 } ?: return null
        return Franchise(epv, arv, epv - arv)
    }
}
