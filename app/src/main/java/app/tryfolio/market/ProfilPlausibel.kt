package app.tryfolio.market

import app.tryfolio.engine.Runde14z
import app.tryfolio.engine.Runde16
import app.tryfolio.engine.Runde20

// Plausibilitaetsregel der Je-Aktie-Zahlen (Gewinn der letzten zwoelf Monate mehr als 2,4 mal ueber der Erwartung
// und KGV unter 5, siehe Runde13b) fuer jedes Profil, auch fuer ein von frueher gemerktes: es hat die Pruefung beim Abruf noch nicht
// gekannt oder die Erwartung kam erst mit dem Kurs. Wertpapierseite, Bewertung, Waage und Kennzahlen lesen dasselbe bereinigte Profil,
// so steht aus unplausiblen Zahlen weder ein KGV noch ein fairer Wert noch ein Urteil da.
// Zweite Regel ohne Schaetzungen (Runde16): Gewinn je Aktie mal Aktienzahl gegen den Nettogewinn, Buchwert je Aktie
// mal Aktienzahl gegen das Eigenkapital. KGV und KBV werden dann aus den Gesamtgroessen gerechnet oder bleiben leer.
object ProfilPlausibel {

    // [0.90] Die letzten vier Quartale, nur wenn jedes einen Gewinn hat: ein Quartal mit Gewinn 0 meldet die Quelle, wenn es fehlt (BASF 3. Quartal
    // 2026), es ist kein Gewinn von null. Dann gilt der Jahreswert statt einer zu kleinen Summe.
    fun vierQuartale(p: MarketApi.Profile): List<MarketApi.FinPeriod>? =
        p.quarterly.takeLast(4).takeIf { q -> q.size == 4 && q.all { it.earnings != 0.0 && it.earnings.isFinite() } }

    // Nettogewinn der letzten zwoelf Monate: Summe der letzten vier Quartale (alle mit Gewinn), sonst das letzte Geschaeftsjahr
    fun nettogewinn(p: MarketApi.Profile): Double {
        val q = vierQuartale(p)
        return if (q != null) q.sumOf { it.earnings } else p.netIncome
    }

    // erwartetKurs: erwarteter Gewinn je Aktie aus dem Kursabruf (epsForward), 0 oder null ohne
    // kurs, boersenwert, handelsWaehrung: aus dem Kursabruf; ohne Handelswaehrung entfaellt die zweite Regel
    fun bereinigt(
        p: MarketApi.Profile, erwartetKurs: Double? = null,
        kurs: Double? = null, boersenwert: Double? = null, handelsWaehrung: String? = null, aktie: Boolean = false,
        kgvKurs: Double? = null,
    ): MarketApi.Profile = ebitdaBereinigt(
        abgeglichen(jeAktieBereinigt(bilanzEinheit(aktienGesamt(p, kurs, boersenwert, handelsWaehrung), boersenwert, handelsWaehrung), erwartetKurs, kurs, boersenwert, handelsWaehrung, aktie), kurs, boersenwert, handelsWaehrung, kgvKurs),
    )

    // Zeigt die Umsatzreihe einen Sprung von mehr als dem 2,2-fachen von einem Jahr zum nächsten, hat die Quelle vermutlich
    // Konzern- und Einzelabschluss gemischt (Toyota: 37, 18, 18, 51 Billionen Yen statt 37, 45, 48, 51).
    fun umsatzSprung(p: MarketApi.Profile): Boolean =
        p.yearly.map { it.revenue }.filter { it > 0.0 }.zipWithNext().any { (a, b) -> b / a > 2.2 || a / b > 2.2 }

    // Umsatz und Nettogewinn je Geschäftsjahr aus den Jahresabschlüssen (ws/fundamentals-timeseries). Der Umsatz ersetzt den Wert des
    // Diagramms der Quelle ab einer Abweichung von einem Fünftel (das Diagramm mischt mitunter Konzern- und Einzelabschluss). Der
    // Nettogewinn gilt ab einem Prozent Abweichung aus dem Jahresabschluss, damit Seite und Bericht dieselbe Zahl und dasselbe
    // Wachstum nennen. Ein fehlender Gewinn des Diagramms wird aus dem Abschluss ergänzt.
    fun jahreAbgeglichen(p0: MarketApi.Profile, jahre: List<app.tryfolio.engine.Qualitaet.Jahr>?): MarketApi.Profile {
        val p = luckenGefuellt(p0, jahre)
        if (jahre.isNullOrEmpty() || p.yearly.isEmpty()) return p
        var geaendert = false
        val neu = p.yearly.map { y ->
            val j = jahre.firstOrNull { it.ende.take(4) == y.label.take(4) && (it.waehrung.isBlank() || p.financialCurrency.isBlank() || it.waehrung == p.financialCurrency) }
            var r = y
            val u = j?.umsatz?.takeIf { it > 0.0 }
            if (u != null && y.revenue > 0.0 && (u / y.revenue !in 0.8..1.25)) { r = r.copy(revenue = u) }
            val n = j?.nettogewinn?.takeIf { it.isFinite() && it != 0.0 }
            if (n != null && (y.earnings == 0.0 || kotlin.math.abs(n - y.earnings) > kotlin.math.abs(n) * 0.01)) { r = r.copy(earnings = n) }
            if (r !== y) geaendert = true
            r
        }
        return if (geaendert) p.copy(yearly = neu) else p
    }

    // [0.90] Fuehrt die Quelle Umsatz oder EBITDA der letzten zwoelf Monate leer (Yahoo am 15.12.2026), gelten Umsatz und EBIT plus Abschreibungen des
    // letzten Abschlusses (nur in derselben Waehrung). Ohne beide Angaben bleibt es leer, nie null als Wert.
    internal fun luckenGefuellt(p: MarketApi.Profile, jahre: List<app.tryfolio.engine.Qualitaet.Jahr>?): MarketApi.Profile {
        val l = jahre?.maxByOrNull { it.ende } ?: return p
        if (p.financialCurrency.isNotBlank() && l.waehrung.isNotBlank() && p.financialCurrency != l.waehrung) return p
        var r = p
        if (!(r.revenue > 0.0)) l.umsatz?.takeIf { it.isFinite() && it > 0.0 }?.let { r = r.copy(revenue = it) }
        if (r.ebitda == 0.0) {
            val e = l.ebit?.takeIf { it.isFinite() }
            val d = l.abschreibungen?.takeIf { it.isFinite() }?.let { kotlin.math.abs(it) }
            if (e != null && d != null && e + d > 0.0) r = r.copy(ebitda = e + d)
        }
        return r
    }

    // Firmen mit mehreren Gattungen (A- und B-Aktien): zaehlt die Quelle nur eine, gilt Boersenwert durch Kurs als Gesamtzahl. Wirkt auch auf ein
    // von frueher gemerktes Profil. Ohne verlaessliche Gesamtzahl bleibt die Zahl und das Profil merkt, dass sie nur eine Gattung zaehlt.
    private fun aktienGesamt(p: MarketApi.Profile, kurs: Double?, boersenwert: Double?, handelsWaehrung: String?): MarketApi.Profile {
        val s = p.mehr.aktien
        // Ein beim Abruf erkannter Hinweis bleibt: dort lagen zwei Wege zur Gesamtzahl vor, die sich widersprachen
        if (!(s > 0.0) || p.mehr.aktienNurGattung) return p
        val k = kurs?.takeIf { it > 0.0 }?.let { Runde16.kursInHauptwaehrung(it, handelsWaehrung) }
        val schein = app.tryfolio.engine.Aktienzahl.hinterlegung(p.longName + " " + p.shortName, p.country, handelsWaehrung)
        val z = app.tryfolio.engine.Aktienzahl.waehle(s, null, boersenwert?.takeIf { it > 0.0 }, k, schein)
        if (z.aktien == s) return p
        return p.copy(mehr = p.mehr.copy(aktien = z.aktien))
    }

    // Bilanzsumme und Posten des Profils in Millionen oder Tausend statt Einheiten: wie in Qualitaet.einheitBereinigt auf die
    // Einheit des Umsatzes gebracht, sonst (kein Faktor passt) ohne Bilanzsumme, Verbindlichkeiten und Eigenkapital. Der Boersenwert zaehlt nur,
    // wenn Handels- und Berichtswaehrung dieselbe sind.
    private fun bilanzEinheit(p: MarketApi.Profile, boersenwert: Double?, handelsWaehrung: String?): MarketApi.Profile {
        if (!(p.totalAssets > 0.0)) return p
        val umsatz = p.revenue.takeIf { it > 0.0 } ?: p.yearly.lastOrNull()?.revenue?.takeIf { it > 0.0 }
        val gleich = handelsWaehrung != null && (p.financialCurrency.isBlank() || Runde16.hauptwaehrung(p.financialCurrency) == Runde16.hauptwaehrung(handelsWaehrung))
        val mv = if (gleich) boersenwert?.takeIf { it > 0.0 } ?: p.marketCap.takeIf { it > 0.0 } else null
        val f = Runde20.bilanzFaktor(p.totalAssets, umsatz, mv) ?: return p.copy(totalAssets = 0.0, totalLiabilities = 0.0, equity = 0.0)
        if (f == 1.0) return p
        val grenze = p.totalAssets * 1.5
        fun g(x: Double): Double = if (kotlin.math.abs(x) <= grenze) x * f else x
        return p.copy(
            totalAssets = p.totalAssets * f, totalLiabilities = g(p.totalLiabilities), equity = g(p.equity),
            totalCash = g(p.totalCash), totalDebt = g(p.totalDebt),
        )
    }

    // Gesamtgroessen gehen vor: KGV, Gewinn je Aktie und Nettomarge, die den Betraegen daneben widersprechen (Runde20.abgleich),
    // werden aus Boersenwert, Nettogewinn, Aktienzahl und Umsatz gerechnet. Modelle, Urteil und Anzeige lesen dasselbe bereinigte Profil.
    private fun abgeglichen(p: MarketApi.Profile, kurs: Double?, boersenwert: Double?, handelsWaehrung: String?, kgvKurs: Double?): MarketApi.Profile {
        val q = vierQuartale(p) ?: emptyList()
        val vier = q.size == 4
        val j = p.yearly.lastOrNull()
        val netto = if (vier) q.sumOf { it.earnings } else j?.earnings?.takeIf { it != 0.0 } ?: p.netIncome.takeIf { it != 0.0 }
        val umsatz = if (vier) q.sumOf { it.revenue } else j?.revenue?.takeIf { it > 0.0 } ?: p.revenue.takeIf { it > 0.0 }
        val gleich = handelsWaehrung != null && (p.financialCurrency.isBlank() || Runde16.hauptwaehrung(p.financialCurrency) == Runde16.hauptwaehrung(handelsWaehrung))
        val a = Runde20.abgleich(
            kgvGeliefert = p.trailingPe.takeIf { it > 0.0 } ?: kgvKurs?.takeIf { it > 0.0 },
            boersenwert = if (p.jeAktieGesperrt) null else boersenwert?.takeIf { it > 0.0 },
            kurs = kurs?.takeIf { it > 0.0 }?.let { Runde16.kursInHauptwaehrung(it, handelsWaehrung) },
            aktienQuelle = p.mehr.aktien.takeIf { it > 0.0 },
            netto = netto, umsatz = umsatz, margeGeliefert = p.profitMargin, waehrungGleich = gleich,
        )
        if (a.kgv == null && a.marge == null) return p
        var r = p
        if (a.kgv != null) r = r.copy(
            trailingPe = a.kgv, eps = a.eps ?: p.eps, kgvAbgeglichen = true,
            mehr = p.mehr.copy(aktien = a.aktien ?: p.mehr.aktien, peg = 0.0),
        )
        if (a.marge != null) r = r.copy(profitMargin = a.marge)
        return r
    }

    // Ein EBITDA ueber dem Bruttogewinn (aus dem Abschluss, sonst Umsatz mal Bruttomarge) entfaellt samt EBITDA-Marge; Wertpapierseite,
    // Finanzblatt, Stabilitaet und Kennzahlen lesen dasselbe bereinigte Profil
    private fun ebitdaBereinigt(p: MarketApi.Profile): MarketApi.Profile {
        val umsatz = p.revenue.takeIf { it > 0.0 } ?: p.yearly.lastOrNull()?.revenue
        val brutto = p.yearly.lastOrNull()?.grossProfit
        val betragMarge = if (p.mehr.ebitdaMarge != 0.0 && umsatz != null && umsatz > 0.0) umsatz * p.mehr.ebitdaMarge / 100.0 else 0.0
        val ebitdaWeg = Runde20.ebitdaFalsch(p.ebitda, umsatz, p.grossMargin, brutto)
        val margeWeg = betragMarge != 0.0 && Runde20.ebitdaFalsch(betragMarge, umsatz, p.grossMargin, brutto)
        if (!ebitdaWeg && !margeWeg) return p
        return p.copy(
            ebitda = if (ebitdaWeg) 0.0 else p.ebitda,
            mehr = if (margeWeg) p.mehr.copy(ebitdaMarge = 0.0) else p.mehr,
        )
    }

    private fun jeAktieBereinigt(
        p: MarketApi.Profile, erwartetKurs: Double?, kurs: Double?, boersenwert: Double?, handelsWaehrung: String?, aktie: Boolean,
    ): MarketApi.Profile {
        val erwartet = Runde14z.erwartetEps(
            p.epsErwartet, p.mehr.gewinnErwartet, erwartetKurs,
            kurs = p.currentPrice, kgvErwartet = p.forwardPe,
        )
        val alt = Runde14z.gewinnUnbrauchbar(p.eps, erwartet, p.trailingPe)
        val gleich = handelsWaehrung != null && (p.financialCurrency.isBlank() || Runde16.hauptwaehrung(p.financialCurrency) == Runde16.hauptwaehrung(handelsWaehrung))
        val k = Runde16.kursInHauptwaehrung(kurs?.takeIf { it > 0.0 } ?: p.currentPrice, handelsWaehrung)
        val neu = Runde16.pruefen(
            eps = p.eps, buchwert = p.mehr.buchwertJeAktie, kurs = k,
            boersenwert = boersenwert?.takeIf { it > 0.0 } ?: p.marketCap, aktien = p.mehr.aktien,
            nettogewinn = nettogewinn(p), eigenkapital = p.equity, waehrungGleich = gleich,
            kgvRechnen = boersenwert != null && boersenwert > 0.0,
        )
        // Fehlt der Gewinn je Aktie (die Quelle oder die erste Pruefung beim Abruf hat ihn geleert), zeigt die Seite
        // auch kein KGV, kein Modell mit Gewinn je Aktie und kein Urteil. Ein KGV aus dem Kursabruf zaehlt dann ebenfalls nicht: gesperrt
        // gilt es als leer (kgvSperre in AppState). Die Pruefung gilt bei jedem Anzeigen, auch fuer ein von frueher gemerktes Profil.
        if (!alt && !neu.unbrauchbar) {
            return if (Runde20.epsFehlt(p.eps, aktie) && !p.jeAktieGesperrt) {
                p.copy(trailingPe = 0.0, mehr = p.mehr.copy(peg = 0.0), jeAktieGesperrt = true)
            } else p
        }
        val rate = p.dividendRate
        val dividendeWeg = (alt && erwartet != null && rate > erwartet) ||
            (neu.unbrauchbar && rate > 0.0 && !Runde16.ausschuettungBelegt(rate, neu.aktien, nettogewinn(p)))
        return p.copy(
            eps = 0.0, trailingPe = neu.kgv ?: 0.0, priceToBook = neu.kbv ?: 0.0,
            dividendYield = if (dividendeWeg) 0.0 else p.dividendYield,
            dividendRate = if (dividendeWeg) 0.0 else p.dividendRate,
            epsErwartet = erwartet ?: p.epsErwartet,
            mehr = p.mehr.copy(buchwertJeAktie = 0.0, peg = 0.0),
            jeAktieGesperrt = true,
        )
    }
}
