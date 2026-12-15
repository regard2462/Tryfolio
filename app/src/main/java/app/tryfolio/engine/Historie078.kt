package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import kotlin.math.abs

// Rechenteil (0.76): Bewertung gegen die eigene Geschichte (Vielfache je Stichtag als TTM, mittlere 80 %,
// Median), Verlaeufe aus Jahres- und Quartalszahlen, Leerverkaufsreihen der Nasdaq, Fail-to-Deliver der SEC und
// Reg-SHO-Liste. Alles ohne Netz pruefbar; Tage sind Tage seit 1970.
object Historie078 {

    data class Punkt(val tag: Long, val wert: Double)

    // Die Reihenfolge bleibt: S.hqArt und die Texte hq.unp.* zaehlen nach der Stelle (neue Arten nur hinten anhaengen).
    enum class Art { KGV, KUV, KCV, EV_EBITDA, KBV }

    // ------------------------------------------------------------ Spanne

    // unten/oben: mittlere 80 Prozent der Stichtage (10. und 90. Perzentil); von/bis: Tage der ersten und letzten Reihe.
    class Spanne(
        val unten: Double, val oben: Double, val median: Double, val heute: Double, val n: Int, val von: Long, val bis: Long,
        val min: Double, val max: Double,
    ) {
        // Abstand von heute zum Median in Prozent (positiv: ueber dem Median)
        val abstand: Double get() = (heute / median - 1.0) * 100.0
    }

    const val MINDEST_PUNKTE = 6

    const val KBV_OBERGRENZE = 100.0

    // Plausibilitaetsgrenze je Vielfachem (wie bei den Bewertungsmodellen): Darueber ist der Nenner winzig und die Zahl sagt
    // nichts (EV/EBITDA 320 bei fast verschwundenem EBITDA).
    fun obergrenze(art: Art): Double = when (art) {
        Art.KGV -> Bewertungsmodelle.KGV_OBERGRENZE
        Art.KUV -> Bewertungsmodelle.KUV_OBERGRENZE
        Art.KCV -> Bewertungsmodelle.KUV_OBERGRENZE
        Art.EV_EBITDA -> Bewertungsmodelle.EV_EBIT_OBERGRENZE
        Art.KBV -> KBV_OBERGRENZE
    }

    fun aussagekraeftig(art: Art, heute: Double): Boolean = heute.isFinite() && heute > 0 && heute <= obergrenze(art)

    // Linear interpolierte Perzentile einer sortierten Liste (p von 0 bis 1).
    fun perzentil(sortiert: List<Double>, p: Double): Double {
        if (sortiert.size == 1) return sortiert[0]
        val pos = p.coerceIn(0.0, 1.0) * (sortiert.size - 1)
        val i = pos.toInt()
        val frac = pos - i
        return if (i + 1 < sortiert.size) sortiert[i] + (sortiert[i + 1] - sortiert[i]) * frac else sortiert[i]
    }

    // KGV fuer die Spanne: der Wert der Kennzahlenseite, solange er hoechstens 25 Prozent vom gerechneten abweicht.
    fun kgvDerSeite(gerechnet: Double?, seite: Double?): Double? =
        if (gerechnet != null && seite != null && seite.isFinite() && seite > 0 && gerechnet > 0 && kotlin.math.abs(seite / gerechnet - 1.0) <= 0.25) seite else gerechnet

    fun spanne(reihe: List<Punkt>, heute: Double?, mindest: Int = MINDEST_PUNKTE): Spanne? {
        if (heute == null || !heute.isFinite() || heute <= 0 || reihe.size < mindest) return null
        val werte = reihe.map { it.wert }.sorted()
        val median = perzentil(werte, 0.5)
        if (median <= 0) return null
        return Spanne(
            perzentil(werte, 0.1), perzentil(werte, 0.9), median, heute, reihe.size, reihe.minOf { it.tag }, reihe.maxOf { it.tag },
            werte.first(), werte.last(),
        )
    }

    // Passt die eigene Rechnung zum KGV der Kennzahlenseite? Kurs je Hinterlegungsschein (ADS) und Zahlen je Stammaktie weichen um das
    // Verhaeltnis der beiden ab (1:5 ergibt das Fuenffache), dann ist keines der Vielfachen dieser Quelle brauchbar. Ohne beide Werte
    // (Verlust, keine Seite) gibt es nichts zu pruefen. Grenzen 0,6 und 1,67: Abweichungen durch Stichtag und Rundung bleiben darunter.
    fun adsStimmig(gerechnet: Double?, seite: Double?): Boolean {
        if (gerechnet == null || seite == null || !gerechnet.isFinite() || !seite.isFinite() || gerechnet <= 0 || seite <= 0) return true
        val v = gerechnet / seite
        return v in 0.6..1.67
    }

    // [0.90] Stimmt die Aktienzahl der juengsten Basis mit der Aktienzahl der Seite ueberein (0,8 bis 1,25)? Dann haben Reihe und Kurs dieselbe Einheit; ohne eine der
    // beiden Zahlen gibt es nichts zu sagen (false).
    fun aktienStimmig(basen: List<Basis>, aktienSeite: Double?): Boolean {
        val seite = aktienSeite?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val a = basen.lastOrNull { (it.aktien ?: 0.0) > 0.0 }?.aktien ?: return false
        return (a / seite) in 0.8..1.25
    }

    // [0.90] Taugt die Quelle fuer die Vielfachen? Das KGV der Quelle passt zur Seite (adsStimmig), oder sie ist eine SEC-Reihe, deren Aktienzahl zur Seite passt
    // (dann liegt der Abstand im KGV am nachhinkenden Gewinn, nicht an einer anderen Einheit von Kurs und Gewinn je Aktie).
    fun quelleTauglich(kgvGerechnet: Double?, kgvSeite: Double?, basen: List<Basis>, aktienSeite: Double?, sec: Boolean): Boolean =
        adsStimmig(kgvGerechnet, kgvSeite) || (sec && aktienStimmig(basen, aktienSeite))

    // Anteil der Stichtage, an denen das Vielfache niedriger war als heute, in Prozent.
    fun anteilDarunter(reihe: List<Punkt>, heute: Double): Double =
        if (reihe.isEmpty()) 0.0 else reihe.count { it.wert < heute } * 100.0 / reihe.size

    // ------------------------------------------------------------ Stichtage aus Yahoo

    // Ein Stichtag mit den TTM-Werten (Gewinn je Aktie, Umsatz, operativer Cashflow, EBITDA) und den Bestaenden zum
    // Stichtag (Aktienzahl, Schulden, Kasse), alles in der Berichtswaehrung.
    // bekannt: Tag, ab dem die Zahlen veroeffentlicht waren (SEC: Einreichungstag); ohne Angabe gilt tag plus Meldeverzug.
    // eigenkapital: Eigenkapital der Aktionaere zum Stichtag (fuer das Kurs-Buchwert-Verhaeltnis).
    class Basis(
        val tag: Long, val eps: Double?, val umsatz: Double?, val cashflow: Double?, val ebitda: Double?,
        val aktien: Double?, val schulden: Double?, val kasse: Double?, val bekannt: Long? = null, val eigenkapital: Double? = null,
        // [0.90] Nur SEC-Reihen: EBIT, freier Cashflow (operativer Cashflow minus Investitionen in Sachanlagen) und FFO (Gewinn plus Abschreibungen) der zwoelf Monate;
        // sie tragen die Historienmodelle EV/EBIT, EV/FCF und P/FFO ueber die ganze Geschichte der SEC (Yahoo gibt nur vier Jahre)
        val ebit: Double? = null, val fcf: Double? = null, val ffo: Double? = null,
        // [0.90] Nur SEC-Reihen: aktienbasierte Verguetung und Zinsaufwand der zwoelf Monate, damit EV/FCF denselben freien Cashflow misst wie der Yahoo-Pfad (Schalter SBC, Zinsen zurueck)
        val sbc: Double? = null, val zins: Double? = null,
        // [0.90] Nur SEC-Reihen: effektiver Steuersatz der zwoelf Monate (Steueraufwand durch Ergebnis vor Steuern, 0 bis 40 %), fuer die Zinsen nach Steuern im freien Cashflow
        val steuersatz: Double? = null,
    )

    // Typen des Yahoo-Endpunkts ws/fundamentals-timeseries, aus denen die Stichtage entstehen: TTM-Typen (trailing) fuer die
    // Quartale, Jahreswerte fuer die Jahresenden davor.
    val YAHOO_TYPEN = listOf(
        "trailingDilutedEPS", "annualDilutedEPS", "trailingTotalRevenue", "annualTotalRevenue", "trailingOperatingRevenue", "annualOperatingRevenue",
        "trailingOperatingCashFlow", "annualOperatingCashFlow", "trailingEBITDA", "annualEBITDA",
        // [0.90] Ersatz fuer EBITDA, das Yahoo seit Dezember 2026 leer fuehrt (Probe 15.12.2026: TotalRevenue und EBITDA 0 von 12, EBIT, D&A und
        // NormalizedEBITDA gefuellt): EBIT plus Abschreibungen, sonst NormalizedEBITDA
        "trailingEBIT", "annualEBIT", "trailingDepreciationAndAmortization", "annualDepreciationAndAmortization", "annualReconciledDepreciation",
        "trailingNormalizedEBITDA", "annualNormalizedEBITDA",
        "quarterlyOrdinarySharesNumber", "annualOrdinarySharesNumber", "quarterlyTotalDebt", "annualTotalDebt",
        "quarterlyCashCashEquivalentsAndShortTermInvestments", "annualCashCashEquivalentsAndShortTermInvestments",
        "quarterlyStockholdersEquity", "annualStockholdersEquity",
        // [0.90] Yahoo fuehrt seit Dezember 2026 keinen Gewinn je Aktie mehr (DilutedEPS leer, Probe 15.12.2026 bei MSFT, SAP.DE, ASML.AS, 7203.T, XOM); der Gewinn der
        // Stammaktionaere ist da: Gewinn je Aktie gleich Gewinn durch Aktienzahl des Stichtags (epsAusGewinn)
        "trailingNetIncomeCommonStockholders", "annualNetIncomeCommonStockholders", "trailingNetIncome", "annualNetIncome",
    )

    fun datum(iso: String): Long? = runCatching { LocalDate.parse(iso.trim().take(10)).toEpochDay() }.getOrNull()

    fun tagZuMs(tag: Long): Long = tag * 86_400_000L

    // Liest die Antwort von ws/fundamentals-timeseries: je Typ die Punkte (asOfDate, reportedValue.raw), nach Tag sortiert.
    fun yahooReihen(text: String): Map<String, List<Punkt>> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
        val ergebnis = ((wurzel["timeseries"] as? JsonObject)?.get("result") as? JsonArray).orEmpty()
        val aus = HashMap<String, List<Punkt>>()
        for (e in ergebnis) {
            val o = e as? JsonObject ?: continue
            val typ = ((o["meta"] as? JsonObject)?.get("type") as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.content } ?: continue
            val punkte = ArrayList<Punkt>()
            for (p in (o[typ] as? JsonArray).orEmpty()) {
                val po = p as? JsonObject ?: continue
                val tag = (po["asOfDate"] as? JsonPrimitive)?.content?.let { datum(it) } ?: continue
                val roh = ((po["reportedValue"] as? JsonObject)?.get("raw") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                if (roh.isFinite()) punkte += Punkt(tag, roh)
            }
            if (punkte.isNotEmpty()) aus[typ] = punkte.sortedBy { it.tag }
        }
        return aus
    }

    // Letzter Bestand am Tag oder davor, hoechstens maxAlter Tage alt.
    fun bestandZum(reihe: List<Punkt>, tag: Long, maxAlter: Long = 200L): Double? {
        var lo = 0
        var hi = reihe.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (reihe[mid].tag <= tag) lo = mid + 1 else hi = mid
        }
        val p = reihe.getOrNull(lo - 1) ?: return null
        return if (tag - p.tag <= maxAlter) p.wert else null
    }

    private fun mischen(vararg reihen: List<Punkt>?): List<Punkt> {
        val m = HashMap<Long, Double>()
        // Die erste Reihe hat Vorrang: zuletzt schreiben
        for (r in reihen.reversed()) r?.forEach { m[it.tag] = it.wert }
        return m.map { Punkt(it.key, it.value) }.sortedBy { it.tag }
    }

    // [0.90] Umsatz je Stichtag: TotalRevenue, sonst OperatingRevenue (je Stichtag, die laufenden zwoelf Monate vor dem Jahreswert)
    fun umsatzKette(r: Map<String, List<Punkt>>): List<Punkt> =
        mischen(r["trailingTotalRevenue"], r["trailingOperatingRevenue"], r["annualTotalRevenue"], r["annualOperatingRevenue"])

    // [0.90] EBITDA je Stichtag: EBITDA, sonst EBIT plus Abschreibungen (D&A, sonst ReconciledDepreciation, am selben Stichtag), sonst
    // NormalizedEBITDA. Ohne EBIT und Abschreibungen entsteht kein Wert (Banken fuehren sie nicht), nie eine Null.
    fun ebitdaKette(r: Map<String, List<Punkt>>): List<Punkt> {
        fun absDa(l: List<Punkt>?) = l?.map { Punkt(it.tag, abs(it.wert)) }
        fun jeLaufzeit(vor: String): List<Punkt> {
            val ebit = r[vor + "EBIT"].orEmpty()
            val aus = mischen(
                r[vor + "EBITDA"],
                summe(ebit, mischen(absDa(r[vor + "DepreciationAndAmortization"]), absDa(r[vor + "ReconciledDepreciation"]))),
                r[vor + "NormalizedEBITDA"],
            )
            return aus
        }
        return mischen(jeLaufzeit("trailing"), jeLaufzeit("annual"))
    }

    // Felder, die trotz vorhandener Kennzahlen aus Yahoo auch nach allen Ersatzwegen leer bleiben (Anzeige im Datenstand)
    fun luecken(r: Map<String, List<Punkt>>): List<String> {
        if (r.isEmpty()) return emptyList()
        val aus = ArrayList<String>()
        if (umsatzKette(r).isEmpty()) aus += "Umsatz"
        val teilweise = listOf("trailingEBIT", "annualEBIT", "trailingDepreciationAndAmortization", "annualDepreciationAndAmortization", "annualNormalizedEBITDA", "trailingNormalizedEBITDA")
            .any { r[it].orEmpty().isNotEmpty() }
        if (teilweise && ebitdaKette(r).isEmpty()) aus += "EBITDA"
        return aus
    }

    // [0.90] Gewinn je Aktie je Stichtag aus dem Gewinn der Stammaktionaere (TTM, sonst Jahr) durch die Aktienzahl desselben Stichtags, wo Yahoo keinen Gewinn je Aktie
    // liefert. Das ist eine Naeherung (Aktien am Periodenende statt gewichteter verwaesserter Durchschnitt, MSFT: 142,6 Mrd. durch 7,427 Mrd. gleich 19,20 gegen 19,15
    // der SEC), reicht aber fuer die Vielfachen der Baender. Ohne Aktienzahl oder bei Verlust entsteht kein Punkt.
    fun epsAusGewinn(r: Map<String, List<Punkt>>, aktien: List<Punkt>): List<Punkt> {
        val gewinn = mischen(
            r["trailingNetIncomeCommonStockholders"], r["trailingNetIncome"], r["annualNetIncomeCommonStockholders"], r["annualNetIncome"],
        )
        return gewinn.mapNotNull { g ->
            val a = bestandZum(aktien, g.tag)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            (g.wert / a).takeIf { it.isFinite() }?.let { Punkt(g.tag, it) }
        }
    }

    fun basenYahoo(r: Map<String, List<Punkt>>): List<Basis> {
        val aktienReihe = mischen(r["quarterlyOrdinarySharesNumber"], r["annualOrdinarySharesNumber"])
        val epsYahoo = mischen(r["trailingDilutedEPS"], r["annualDilutedEPS"])
        val eps = if (epsYahoo.isNotEmpty()) epsYahoo else epsAusGewinn(r, aktienReihe)
        val umsatz = umsatzKette(r)
        val cash = mischen(r["trailingOperatingCashFlow"], r["annualOperatingCashFlow"])
        val ebitda = ebitdaKette(r)
        val aktien = aktienReihe
        val schulden = mischen(r["quarterlyTotalDebt"], r["annualTotalDebt"])
        val kasse = mischen(r["quarterlyCashCashEquivalentsAndShortTermInvestments"], r["annualCashCashEquivalentsAndShortTermInvestments"])
        val eigenkapital = mischen(r["quarterlyStockholdersEquity"], r["annualStockholdersEquity"])
        return basen(eps, umsatz, cash, ebitda, aktien, schulden, kasse, eigenkapital = eigenkapital)
    }

    fun basen(
        eps: List<Punkt>, umsatz: List<Punkt>, cash: List<Punkt>, ebitda: List<Punkt>,
        aktien: List<Punkt>, schulden: List<Punkt>, kasse: List<Punkt>, bekannt: Map<Long, Long> = emptyMap(),
        eigenkapital: List<Punkt> = emptyList(), ebit: List<Punkt> = emptyList(), fcf: List<Punkt> = emptyList(), ffo: List<Punkt> = emptyList(),
        sbc: List<Punkt> = emptyList(), zins: List<Punkt> = emptyList(), steuersatz: List<Punkt> = emptyList(),
    ): List<Basis> {
        fun karte(l: List<Punkt>) = l.associate { it.tag to it.wert }
        val e = karte(eps); val u = karte(umsatz); val c = karte(cash); val b = karte(ebitda)
        val eb = karte(ebit); val fc = karte(fcf); val ff = karte(ffo); val sb = karte(sbc); val zi = karte(zins); val st = karte(steuersatz)
        val tage = (e.keys + u.keys + c.keys + b.keys).toSortedSet()
        return tage.map { t ->
            Basis(t, e[t], u[t], c[t], b[t], bestandZum(aktien, t), bestandZum(schulden, t), bestandZum(kasse, t), bekannt[t], bestandZum(eigenkapital, t), eb[t], fc[t], ff[t], sb[t], zi[t], st[t])
        }
    }

    // Stichtage aus den Jahresabschluessen der App (Berichtswaehrung): je Geschaeftsjahr ein Stichtag, bekannt MELDE_VERZUG_JAHR Tage
    // nach dem Jahresende. Gewinn je Aktie und Aktienzahl stehen auf heutigen Aktien (Splits nach dem Stichtag eingerechnet). Ohne
    // Abschreibungen entsteht kein EBITDA (sonst stuende EV/EBIT unter der Beschriftung EV/EBITDA).
    const val MELDE_VERZUG_JAHR = 60L

    fun basenAusJahren(jahre: List<Qualitaet.Jahr>, splits: List<Splits.Split> = emptyList(), aktienHeute: Double? = null): List<Basis> {
        if (jahre.isEmpty()) return emptyList()
        val bereinigt = Qualitaet.einheitBereinigt(jahre)
        val heute = aktienHeute?.takeIf { it.isFinite() && it > 0.0 }
        val bezug = heute ?: bereinigt.sortedBy { it.ende }.lastOrNull { ((it.aktien ?: it.aktienAusgegeben) ?: 0.0) > 0.0 }?.let { it.aktien ?: it.aktienAusgegeben }
        return bereinigt.mapNotNull { j ->
            val tag = datum(j.ende) ?: return@mapNotNull null
            val f = GewinnSchnitt.splitFaktor(j, splits, bezug)
            val aktien = j.aktien?.takeIf { it.isFinite() && it > 0.0 }?.let { it * f }
                ?: j.aktienAusgegeben?.takeIf { it.isFinite() && it > 0.0 }?.let { it * f }
                ?: heute
            val gewinn = j.nettogewinn?.takeIf { it.isFinite() }
            val eps = GewinnSchnitt.epsBereinigt(j, f)?.takeIf { it.isFinite() && it > 0.0 }
                ?: if (gewinn != null && gewinn > 0.0 && aktien != null) gewinn / aktien else null
            val ebitda = j.ebit?.takeIf { it.isFinite() }?.let { ebit ->
                val da = j.abschreibungen?.takeIf { it.isFinite() }?.let { abs(it) } ?: return@let null
                (ebit + da).takeIf { it.isFinite() && it > 0.0 }
            }
            val schulden = j.gesamtschulden?.takeIf { it.isFinite() && it >= 0.0 }
                ?: ((j.langfristSchulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0) +
                    (j.kurzfristFinanzschulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0))
            val kasse = j.kasse?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val eigenkapital = j.bilanzsumme?.let { b -> j.verbindlichkeiten?.let { v -> (b - v).takeIf { it.isFinite() && it > 0.0 } } }
            Basis(
                tag, eps, j.umsatz?.takeIf { it.isFinite() && it > 0.0 }, j.cashflow?.takeIf { it.isFinite() && it > 0.0 }, ebitda,
                aktien, schulden, kasse, tag + MELDE_VERZUG_JAHR, eigenkapital,
            )
        }.sortedBy { it.tag }
    }

    // Tag je Periodenende, ab dem alle beteiligten Berichte eingereicht waren: der spaeteste Einreichungstag der Reihen
    fun bekanntJeTag(vararg reihen: List<TtmPunkt>): Map<Long, Long> {
        val aus = HashMap<Long, Long>()
        for (r in reihen) for (p in r) aus[p.tag] = maxOf(aus[p.tag] ?: Long.MIN_VALUE, p.fakt.erst)
        return aus
    }

    // ------------------------------------------------------------ Vielfache

    // Vielfaches an einem Stichtag zum Kurs (in der Berichtswaehrung). Nur positive, sinnvolle Werte.
    fun vielfach(art: Art, b: Basis, kurs: Double): Double? {
        if (!kurs.isFinite() || kurs <= 0) return null
        val wert = b.aktien?.takeIf { it > 0 }?.let { kurs * it }
        val v = when (art) {
            Art.KGV -> b.eps?.takeIf { it > 0 }?.let { kurs / it }
            Art.KUV -> wert?.let { w -> b.umsatz?.takeIf { it > 0 }?.let { w / it } }
            Art.KCV -> wert?.let { w -> b.cashflow?.takeIf { it > 0 }?.let { w / it } }
            Art.EV_EBITDA -> wert?.let { w -> b.ebitda?.takeIf { it > 0 }?.let { (w + (b.schulden ?: 0.0) - (b.kasse ?: 0.0)) / it } }
            Art.KBV -> wert?.let { w -> b.eigenkapital?.takeIf { it > 0 }?.let { w / it } }
        }
        return v?.takeIf { it.isFinite() && it > 0 && it < 1000 }
    }

    // Reihe je Stichtag; kurse in Handelswaehrung, faktor rechnet den Kurs in die Berichtswaehrung um.
    fun reihe(art: Art, basen: List<Basis>, kurse: List<Candle>, faktor: Double): List<Punkt> =
        basen.mapNotNull { b ->
            val k = FinderRueckblick.kursZum(kurse, b.tag)?.times(faktor) ?: return@mapNotNull null
            vielfach(art, b, k)?.let { Punkt(b.tag, it) }
        }

    // Faktor vom Kurs in der Handelswaehrung zur Berichtswaehrung, wenn beide dieselbe Waehrung meinen (Pence, Agorot,
    // Cent als Unterwaehrung); sonst null (dann keine Spanne, ein Wechselkurs wuerde die Stichtage verzerren).
    fun waehrungsFaktor(handel: String, bericht: String): Double? {
        if (handel.isBlank() || bericht.isBlank() || handel == bericht) return 1.0
        return when {
            (handel == "GBp" || handel == "GBX") && bericht == "GBP" -> 0.01
            handel == "ILA" && bericht == "ILS" -> 0.01
            handel == "ZAc" && bericht == "ZAR" -> 0.01
            else -> null
        }
    }

    // Wechselkurspaar von der Handels- zur Berichtswaehrung (Yahoo-Paar, etwa USDEUR = Euro je Dollar). Unterwaehrungen zaehlen als ihre
    // Hauptwaehrung mal malKurs. Das Paar in Gegenrichtung (invers) ist der Ersatz, wenn Yahoo das direkte nicht fuehrt.
    class FxPaar(val symbol: String, val invers: Boolean, val malKurs: Double)

    private fun hauptWaehrung(w: String): Pair<String, Double> = when (w) {
        "GBp", "GBX" -> "GBP" to 0.01
        "ILA" -> "ILS" to 0.01
        "ZAc" -> "ZAR" to 0.01
        else -> w.trim().uppercase() to 1.0
    }

    // Leer, wenn beide Waehrungen dieselbe Hauptwaehrung meinen oder eine fehlt (dann gilt waehrungsFaktor).
    fun fxPaare(handel: String, bericht: String): List<FxPaar> {
        val (h, m) = hauptWaehrung(handel)
        val b = bericht.trim().uppercase()
        if (h.isBlank() || b.isBlank() || h == b) return emptyList()
        return listOf(FxPaar(h + b + "=X", false, m), FxPaar(b + h + "=X", true, m))
    }

    private fun fxFaktor(r: Double, p: FxPaar): Double = (if (p.invers) 1.0 / r else r) * p.malKurs

    // Kurse in die Berichtswaehrung: je Kerze der Wechselkurs desselben Tages (der juengste davor, hoechstens wenige Tage alt). Kerzen ohne
    // Wechselkurs fallen weg. Leer ohne Wechselkurse.
    fun inBerichtswaehrung(kurse: List<Candle>, fx: List<Candle>, p: FxPaar): List<Candle> {
        if (fx.isEmpty()) return emptyList()
        // [0.90] Wechselkurskerzen nach Handelstag (Sommer 23:00 UTC des Vortags), wie beim Kaufwert in KaufTagKurs
        val fxTag = KaufTagKurs.handelstagKerzen(fx)
        return kurse.mapNotNull { c ->
            val r = FinderRueckblick.kursZum(fxTag, FinderRueckblick.tag(c.t)) ?: return@mapNotNull null
            val f = fxFaktor(r, p)
            Candle(c.t, c.open * f, c.high * f, c.low * f, c.close * f, c.volume)
        }
    }

    // Faktor vom heutigen Kurs der Handelswaehrung zur Berichtswaehrung: der juengste Wechselkurs
    fun fxJetzt(fx: List<Candle>, p: FxPaar): Double? =
        fx.lastOrNull { it.close > 0 && it.close.isFinite() }?.let { fxFaktor(it.close, p) }

    // Marktwert je Stichtag (Kurs mal Aktienzahl) in der Handelswaehrung; kurse in Handelswaehrung. Aktienzahl in
    // Berichtswaehrung ist eine Stueckzahl und braucht keine Umrechnung.
    fun marktwerte(basen: List<Basis>, kurse: List<Candle>): List<Punkt> =
        basen.mapNotNull { b ->
            val a = b.aktien?.takeIf { it > 0 } ?: return@mapNotNull null
            val k = FinderRueckblick.kursZum(kurse, b.tag) ?: return@mapNotNull null
            Punkt(b.tag, k * a)
        }.distinctBy { it.tag }

    // ------------------------------------------------------------ SEC XBRL (companyconcept)

    // periodenwert: start null bei Bestandsgroessen; eingereicht: Tag des Berichts, aus dem der Wert stammt; form, fp und accn
    // (Einreichungsnummer) benennen die Einreichung.
    // [0.90] erst: Tag der ersten Einreichung dieser Periode (der Wert ist bekannt, seit sie erstmals berichtet wurde); eingereicht ist der Tag des
    // Berichts, aus dem der gueltige (juengste) Wert stammt. Mit dem juengsten Tag als Bekanntheitstag fiel die Periode aus der Wochenreihe heraus
    // (Apple: das Geschaeftsjahr 2009 gilt erst ab dem Bericht von 2011, die Wochen davor hatten kein Vielfaches).
    class Fakt(
        val start: Long?, val ende: Long, val wert: Double, val eingereicht: Long,
        val form: String = "", val fp: String = "", val accn: String = "",
        val erst: Long = eingereicht,
    ) {
        val quelle: FaktQuelle get() = FaktQuelle(form, start, ende, eingereicht, accn)
    }

    fun conceptAdresse(cik: String, namensraum: String, begriff: String) =
        "https://data.sec.gov/api/xbrl/companyconcept/CIK" + cik.trimStart('0').padStart(10, '0') + "/$namensraum/$begriff.json"

    // Fassung der Reihen: je Periode der zuletzt berichtete, angepasste Wert (Bewertungsverlauf, Zeitreihen). Der Rueckblick des
    // Aktienfinders nimmt dagegen den zuerst berichteten (FinderRueckblick, XbrlFassung).
    val FASSUNG = XbrlFassung.Regel.ZULETZT

    private fun schluessel(f: Fakt): Pair<Long?, Long> = f.start to f.ende

    // Liest die Antwort von companyconcept; es gilt die genannte Einheit, sonst die mit den meisten Eintraegen. Je Periode zaehlt
    // nach FASSUNG der juengste Bericht.
    fun faktenLesen(text: String, einheit: String? = null): List<Fakt> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        val einheiten = wurzel["units"] as? JsonObject ?: return emptyList()
        val liste = (if (einheit != null) einheiten[einheit] as? JsonArray else einheiten.values.mapNotNull { it as? JsonArray }.maxByOrNull { it.size })
            ?: return emptyList()
        val alle = ArrayList<Fakt>()
        for (e in liste) {
            val o = e as? JsonObject ?: continue
            val ende = (o["end"] as? JsonPrimitive)?.content?.let { datum(it) } ?: continue
            val start = (o["start"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.let { datum(it) }
            val wert = (o["val"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            val filed = (o["filed"] as? JsonPrimitive)?.content?.let { datum(it) } ?: ende
            fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
            alle += Fakt(start, ende, wert, filed, s("form"), s("fp"), s("accn"))
        }
        val ersterTag = HashMap<Pair<Long?, Long>, Long>()
        for (f in alle) ersterTag[schluessel(f)] = minOf(ersterTag[schluessel(f)] ?: Long.MAX_VALUE, f.eingereicht)
        return XbrlFassung.je(alle, FASSUNG, ::schluessel) { it.eingereicht }.values
            .map { f -> Fakt(f.start, f.ende, f.wert, f.eingereicht, f.form, f.fp, f.accn, minOf(f.eingereicht, ersterTag[schluessel(f)] ?: f.eingereicht)) }
            .sortedBy { it.ende }
    }

    // Fakten mehrerer Begriffe fuer dieselbe Groesse zu einer Liste: der erste Begriff hat je Periode Vorrang, die folgenden fuellen
    // nur Luecken. Das gehoert VOR die TTM-Rechnung: Wechselt der Begriff (Umsatz 2018 von SalesRevenueNet auf
    // RevenueFromContractWithCustomerExcludingAssessedTax), liegen Quartal und Vergleichsquartal des Vorjahres unter verschiedenen
    // Begriffen, und die TTM jedes einzelnen Begriffs hat dort eine Luecke.
    fun faktenZusammen(vararg listen: List<Fakt>): List<Fakt> =
        XbrlFassung.fuellen(*listen.map { l -> l.associateBy { schluessel(it) } }.toTypedArray()).values.sortedBy { it.ende }

    // [0.90] Fakten desselben Begriffs aus mehreren CIK (Holding und Vorgaengerin): je Periode gilt die erste Liste, die weiteren fuellen die aelteren Perioden
    fun faktenAusCiks(listen: List<List<Fakt>>): List<Fakt> = if (listen.size == 1) listen[0] else faktenZusammen(*listen.toTypedArray())

    // Werte je Aktie mit Splits nach dem Berichtstag auf den heutigen Aktienstand: Gewinn je Aktie durch den Faktor,
    // Aktienzahl mal Faktor.
    fun splitAngepasst(f: List<Fakt>, splits: List<Splits.Split>, jeAktie: Boolean): List<Fakt> =
        if (splits.isEmpty()) f else f.map {
            val faktor = FinderRueckblick.splitFaktor(splits, it.eingereicht)
            if (faktor == 1.0) it else Fakt(it.start, it.ende, if (jeAktie) it.wert / faktor else it.wert * faktor, it.eingereicht, it.form, it.fp, it.accn, it.erst)
        }

    private fun tage(f: Fakt): Long = f.ende - (f.start ?: f.ende)

    // Ein TTM-Wert samt der Einreichung, aus der er stammt (das Jahr selbst oder der laufende Zeitraum seit Jahresbeginn).
    class TtmPunkt(val tag: Long, val wert: Double, val fakt: Fakt)

    // TTM je Periodenende: ein Geschaeftsjahr ist sein eigener TTM-Wert; ein Zeitraum seit Jahresbeginn (drei, sechs, neun
    // Monate) ergibt sich als Jahr davor plus Zeitraum minus gleicher Zeitraum des Vorjahres. Fehlt ein Teil, entfaellt das Ende.
    // Bekannt ist der Wert, sobald der juengste der beteiligten Berichte eingereicht ist (bekannt in Basis).
    fun ttmMitQuelle(fakten: List<Fakt>): List<TtmPunkt> {
        val dauer = fakten.filter { it.start != null }
        val jahre = dauer.filter { tage(it) in 350..380 }
        val aus = HashMap<Long, TtmPunkt>()
        for (f in dauer) {
            val d = tage(f)
            if (d !in 80..290) continue
            val s = f.start ?: continue
            val vorjahr = jahre.firstOrNull { abs(it.ende - (s - 1)) <= 12 } ?: continue
            val gleich = dauer.firstOrNull { abs((it.start ?: -1000) - (s - 365)) <= 12 && abs(it.ende - (f.ende - 365)) <= 12 && abs(tage(it) - d) <= 12 } ?: continue
            aus[f.ende] = TtmPunkt(f.ende, vorjahr.wert + f.wert - gleich.wert, f)
        }
        for (j in jahre) aus[j.ende] = TtmPunkt(j.ende, j.wert, j)
        return aus.values.sortedBy { it.tag }
    }

    fun ttm(fakten: List<Fakt>): List<Punkt> = ttmMitQuelle(fakten).map { Punkt(it.tag, it.wert) }

    fun bestaende(fakten: List<Fakt>): List<Punkt> =
        fakten.filter { it.start == null }.map { Punkt(it.ende, it.wert) }.sortedBy { it.tag }

    // Summe zweier TTM-Reihen an den gemeinsamen Tagen (EBIT plus Abschreibungen).
    fun summe(a: List<Punkt>, b: List<Punkt>): List<Punkt> {
        val m = b.associate { it.tag to it.wert }
        return a.mapNotNull { p -> m[p.tag]?.let { Punkt(p.tag, p.wert + it) } }
    }

    // [0.90] Ergebnis (vor Steuern oder Umsatz minus Kosten) plus Zinsaufwand je gemeinsamem Stichtag als EBIT-Reihe; ohne Zinsaufwand leer
    internal fun ebitAusErgebnis(ergebnis: List<TtmPunkt>, zins: List<TtmPunkt>): List<TtmPunkt> {
        val z = zins.associate { it.tag to it.wert }
        return ergebnis.mapNotNull { p -> z[p.tag]?.let { TtmPunkt(p.tag, p.wert + abs(it), p.fakt) } }
    }

    // [0.90] Effektiver Steuersatz je gemeinsamem Stichtag (Bewertungsmodelle085.effektiverSteuersatz: 0 bis 40 %); ohne positives Vorsteuerergebnis kein Punkt
    internal fun steuersaetze(steuer: List<Punkt>, vorSteuern: List<Punkt>): List<Punkt> {
        val v = vorSteuern.associate { it.tag to it.wert }
        return steuer.mapNotNull { p -> v[p.tag]?.takeIf { it > 0.0 }?.let { Punkt(p.tag, Bewertungsmodelle085.effektiverSteuersatz(p.wert, it)) } }
    }

    internal fun differenz(a: List<TtmPunkt>, b: List<TtmPunkt>): List<TtmPunkt> {
        val m = b.associate { it.tag to it.wert }
        return a.mapNotNull { p -> m[p.tag]?.let { TtmPunkt(p.tag, p.wert - it, p.fakt) } }
    }

    fun zusammen(vararg reihen: List<Punkt>?): List<Punkt> = mischen(*reihen)

    // ------------------------------------------------------------ SEC: Begriffe je Rechnungslegung

    // Begriffe einer Rechnungslegung fuer die Kernfelder. Je Groesse erst der Begriff mit Vorrang, dann die Ersatzbegriffe. Der
    // Umsatz fasst alle Begriffe zusammen (Wechsel des Begriffs ueber die Jahre), alle anderen Groessen nehmen den ersten mit Daten.
    class Begriffe(
        val standard: Rechnungslegung.Standard, val namensraum: String,
        val eps: List<String>, val umsatz: List<String>, val cashflow: List<String>, val ebit: List<String>,
        val abschreibung: List<String>, val aktienLaufend: List<String>, val schulden: List<String>, val kasse: List<String>,
        val eigenkapital: List<String>,
        // [0.90] Investitionen in Sachanlagen (fuer den freien Cashflow) und Gewinn (fuer den FFO)
        val investition: List<String> = emptyList(), val gewinn: List<String> = emptyList(),
        // [0.90] Aktienbasierte Verguetung (Cashflow-Rechnung) und Zinsaufwand; Ersatz fuer ein fehlendes EBIT: Ergebnis vor Steuern oder Umsatz minus Gesamtkosten, jeweils plus Zinsaufwand
        val aktienVerguetung: List<String> = emptyList(), val zinsaufwand: List<String> = emptyList(),
        val vorSteuern: List<String> = emptyList(), val gesamtkosten: List<String> = emptyList(),
        // [0.90] Steueraufwand (mit dem Ergebnis vor Steuern der effektive Steuersatz)
        val steuer: List<String> = emptyList(),
    )

    val BEGRIFFE_US = Begriffe(
        Rechnungslegung.Standard.US_GAAP, Rechnungslegung.NAMENSRAUM_US,
        eps = listOf("EarningsPerShareDiluted", "EarningsPerShareBasicAndDiluted"),
        umsatz = listOf(
            "RevenueFromContractWithCustomerExcludingAssessedTax", "Revenues", "SalesRevenueNet", "RevenueFromContractWithCustomerIncludingAssessedTax",
        ),
        cashflow = listOf("NetCashProvidedByUsedInOperatingActivities"),
        ebit = listOf("OperatingIncomeLoss"),
        abschreibung = listOf(
            "DepreciationDepletionAndAmortization", "DepreciationAndAmortization", "DepreciationAmortizationAndAccretionNet",
            // [0.90] Microsoft meldet die Abschreibungen im Cashflow als DepreciationAmortizationAndOther
            "DepreciationAmortizationAndOther",
        ),
        aktienLaufend = listOf("WeightedAverageNumberOfDilutedSharesOutstanding"),
        schulden = listOf("LongTermDebt", "LongTermDebtNoncurrent"),
        kasse = listOf("CashAndCashEquivalentsAtCarryingValue"),
        eigenkapital = listOf("StockholdersEquity", "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest"),
        investition = listOf("PaymentsToAcquirePropertyPlantAndEquipment", "PaymentsToAcquireProductiveAssets"),
        gewinn = listOf("NetIncomeLoss", "ProfitLoss"),
        aktienVerguetung = listOf("ShareBasedCompensation", "AllocatedShareBasedCompensationExpense"),
        zinsaufwand = listOf("InterestExpense", "InterestExpenseNonoperating", "InterestExpenseDebt"),
        vorSteuern = listOf(
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest",
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesMinorityInterestAndIncomeLossFromEquityMethodInvestments",
        ),
        gesamtkosten = listOf("CostsAndExpenses"),
        steuer = listOf("IncomeTaxExpenseBenefit"),
    )

    // IFRS (ifrs-full): Begriffe der Taxonomie, als Kandidaten gefuehrt; fehlt einer bei einer Firma, greift der naechste. Geprueft an den
    // companyfacts von SAP, Novartis und Novo Nordisk (Dezember 2026): Novartis meldet den Umsatz als RevenueFromSaleOfGoods, SAP die
    // Abschreibungen im Cashflow als AdjustmentsForDepreciationAndAmortisationExpense, Novo Nordisk unter dem langen Begriff mit
    // Wertminderungen (DepreciationAndAmortisationExpense steht dort erst seit 2022).
    val BEGRIFFE_IFRS = Begriffe(
        Rechnungslegung.Standard.IFRS, Rechnungslegung.NAMENSRAUM_IFRS,
        eps = listOf("DilutedEarningsLossPerShare", "BasicAndDilutedEarningsLossPerShare", "DilutedEarningsLossPerShareFromContinuingOperations"),
        umsatz = listOf("Revenue", "RevenueFromContractsWithCustomers", "RevenueFromSaleOfGoods"),
        cashflow = listOf("CashFlowsFromUsedInOperatingActivities", "CashFlowsFromUsedInOperatingActivitiesContinuingOperations"),
        ebit = listOf("ProfitLossFromOperatingActivities"),
        abschreibung = listOf(
            "DepreciationAndAmortisationExpense", "AdjustmentsForDepreciationAndAmortisationExpense",
            "DepreciationAmortisationAndImpairmentLossReversalOfImpairmentLossRecognisedInProfitOrLoss",
        ),
        aktienLaufend = listOf("AdjustedWeightedAverageShares", "WeightedAverageShares"),
        schulden = listOf("Borrowings", "LongtermBorrowings"),
        kasse = listOf("CashAndCashEquivalents"),
        eigenkapital = listOf("EquityAttributableToOwnersOfParent", "Equity"),
        investition = listOf("PurchaseOfPropertyPlantAndEquipmentClassifiedAsInvestingActivities", "PurchaseOfPropertyPlantAndEquipment"),
        gewinn = listOf("ProfitLossAttributableToOwnersOfParent", "ProfitLoss"),
        aktienVerguetung = listOf("AdjustmentsForSharebasedPayments"),
        zinsaufwand = listOf("InterestExpense"),
        vorSteuern = listOf("ProfitLossBeforeTax"),
        steuer = listOf("IncomeTaxExpenseContinuingOperations"),
    )

    // Die Fakten mehrerer Begriffe einer Groesse zu einer Reihe: der Begriff mit dem juengsten Periodenende zuerst (Vorrang bei gleicher Periode)
    fun abschreibungKette(listen: List<List<Fakt>>): List<Fakt> =
        faktenZusammen(*listen.filter { it.isNotEmpty() }.sortedByDescending { l -> l.maxOf { it.ende } }.toTypedArray())

    // Ergebnis der SEC-Reihen einer Firma: Stichtage, Umsatzreihe, Rechnungslegung und je Groesse die Einreichung des juengsten Werts.
    class SecErgebnis(
        val basen: List<Basis>, val umsatz: List<Punkt>, val standard: Rechnungslegung.Standard,
        val quellen: Map<String, FaktQuelle>,
    )

    // lesen(namensraum, begriff, einheit) liefert die Fakten eines Begriffs (leer, wenn es ihn bei der Firma nicht gibt). Zuerst US-GAAP,
    // ohne Gewinn je Aktie dort die IFRS-Begriffe. waehrung: Berichtswaehrung der Zahlen (die Reihen gelten nur in ihr).
    suspend fun secAufbauen(
        lesen: suspend (String, String, String?) -> List<Fakt>, splits: List<Splits.Split>, waehrung: String = "USD",
    ): SecErgebnis? {
        for (b in listOf(BEGRIFFE_US, BEGRIFFE_IFRS)) aufbauen(b, lesen, splits, waehrung)?.let { return it }
        return null
    }

    private suspend fun aufbauen(
        b: Begriffe, lesen: suspend (String, String, String?) -> List<Fakt>, splits: List<Splits.Split>, waehrung: String,
    ): SecErgebnis? {
        val geld = waehrung
        val jeAktie = "$waehrung/shares"
        suspend fun erste(namen: List<String>, einheit: String): List<Fakt> {
            for (n in namen) lesen(b.namensraum, n, einheit).takeIf { it.isNotEmpty() }?.let { return it }
            return emptyList()
        }
        suspend fun alle(namen: List<String>, einheit: String): List<Fakt> =
            faktenZusammen(*namen.map { lesen(b.namensraum, it, einheit) }.toTypedArray())

        val eps = ttmMitQuelle(splitAngepasst(erste(b.eps, jeAktie), splits, true))
        if (eps.isEmpty()) return null
        val umsatz = ttmMitQuelle(alle(b.umsatz, geld))
        val cash = ttmMitQuelle(erste(b.cashflow, geld))
        val zinsTtm = if (b.zinsaufwand.isEmpty()) emptyList() else ttmMitQuelle(erste(b.zinsaufwand, geld))
        // [0.90] Fehlt OperatingIncomeLoss (Exxon fuehrt es nicht), gilt das Ergebnis vor Steuern plus Zinsaufwand, sonst Umsatz minus Gesamtkosten plus Zinsaufwand;
        // ohne Zinsaufwand der Quelle bleibt es leer (dann gilt Yahoo), statt eine Groesse mit anderem Inhalt zu liefern
        val vorTtm = if (b.vorSteuern.isEmpty()) emptyList() else ttmMitQuelle(erste(b.vorSteuern, geld))
        val ebit = ttmMitQuelle(erste(b.ebit, geld)).ifEmpty {
            ebitAusErgebnis(vorTtm, zinsTtm).ifEmpty {
                if (b.gesamtkosten.isEmpty()) emptyList() else ebitAusErgebnis(differenz(ttmMitQuelle(alle(b.umsatz, geld)), ttmMitQuelle(erste(b.gesamtkosten, geld))), zinsTtm)
            }
        }
        // Abschreibungen: der Begriff mit den meisten Eintraegen (Novo Nordisk nennt DepreciationAndAmortisationExpense erst seit 2022)
        // [0.90] Wechselt die Firma den Begriff (Apple, NVIDIA, Salesforce), gelten alle Begriffe zusammen: der mit dem juengsten Periodenende hat Vorrang,
        // die anderen fuellen die aelteren Perioden. Frueher gewann der Begriff mit den meisten Eintraegen, und ab seinem Ende fehlte jedes EBITDA.
        val abschreibung = ttm(abschreibungKette(b.abschreibung.map { lesen(b.namensraum, it, geld) }))
        val ebitda = summe(ebit.map { Punkt(it.tag, it.wert) }, abschreibung)
        var aktien = bestaende(splitAngepasst(lesen("dei", "EntityCommonStockSharesOutstanding", "shares"), splits, false))
        if (aktien.isEmpty()) {
            aktien = splitAngepasst(erste(b.aktienLaufend, "shares"), splits, false).map { Punkt(it.ende, it.wert) }.sortedBy { it.tag }
        }
        val schulden = zusammen(*b.schulden.map { bestaende(lesen(b.namensraum, it, geld)) }.toTypedArray())
        val kasse = bestaende(erste(b.kasse, geld))
        // Eigenkapital: der erste Begriff, die weiteren nur, wenn er fehlt oder dem juengsten Gewinn je Aktie um ueber 100 Tage hinterherhinkt
        var ekFakten = lesen(b.namensraum, b.eigenkapital.first(), geld)
        if (ekFakten.isEmpty() || ekFakten.last().ende < eps.last().tag - 100) {
            for (n in b.eigenkapital.drop(1)) ekFakten = faktenZusammen(ekFakten, lesen(b.namensraum, n, geld))
        }
        val eigenkapital = bestaende(ekFakten)
        val umsatzReihe = umsatz.map { Punkt(it.tag, it.wert) }
        // [0.90] Freier Cashflow und FFO je Stichtag, damit EV/FCF und P/FFO wie KGV und EV/EBITDA die ganze Geschichte der SEC nutzen
        val invest = if (b.investition.isEmpty()) emptyList() else ttm(erste(b.investition, geld))
        val gewinn = if (b.gewinn.isEmpty()) emptyList() else ttm(erste(b.gewinn, geld))
        val fcf = cash.mapNotNull { c -> invest.firstOrNull { it.tag == c.tag }?.let { Punkt(c.tag, c.wert - abs(it.wert)) } }
        val sbcTtm = if (b.aktienVerguetung.isEmpty()) emptyList() else ttm(erste(b.aktienVerguetung, geld))
        val steuerTtm = if (b.steuer.isEmpty() || vorTtm.isEmpty()) emptyList() else ttm(erste(b.steuer, geld))
        val satzJeTag = steuersaetze(steuerTtm, vorTtm.map { Punkt(it.tag, it.wert) })
        val ffo = summe(gewinn, abschreibung.map { Punkt(it.tag, abs(it.wert)) })
        val basen = basen(
            eps.map { Punkt(it.tag, it.wert) }, umsatzReihe, cash.map { Punkt(it.tag, it.wert) }, ebitda, aktien, schulden, kasse,
            bekanntJeTag(eps, umsatz, cash, ebit), eigenkapital, ebit.map { Punkt(it.tag, it.wert) }, fcf, ffo,
            sbcTtm.map { Punkt(it.tag, abs(it.wert)) }, zinsTtm.map { Punkt(it.tag, abs(it.wert)) }, satzJeTag,
        )
        val quellen = LinkedHashMap<String, FaktQuelle>()
        eps.lastOrNull()?.let { quellen["eps"] = it.fakt.quelle }
        umsatz.lastOrNull()?.let { quellen["umsatz"] = it.fakt.quelle }
        cash.lastOrNull()?.let { quellen["cashflow"] = it.fakt.quelle }
        ebit.lastOrNull()?.let { quellen["ebit"] = it.fakt.quelle }
        ekFakten.lastOrNull { it.start == null }?.let { quellen["eigenkapital"] = it.quelle }
        return SecErgebnis(basen, umsatzReihe, b.standard, quellen)
    }

    // ------------------------------------------------------------ Verlauf auf Handelstagsraster

    // Meldeverzug, wenn eine Basis kein Einreichungsdatum traegt (Yahoo): die Zahlen gelten erst 45 Tage nach dem Periodenende.
    const val MELDE_VERZUG_TAGE = 45L

    // Abstand der Rasterpunkte in Tagen (woechentlich) und Fenster des rollierenden Durchschnitts in Rasterpunkten (ein halbes Jahr).
    const val RASTER_TAGE = 7L
    const val ROLLEND_PUNKTE = 26

    // Eine Basis gilt an einem Tag hoechstens so lange nach ihrem Periodenende (danach meldet die Firma nicht mehr).
    const val MAX_ALTER_TAGE = 400L

    // Ein Rasterpunkt: Tag, Vielfaches und Stichtag (Periodenende) der Basis, aus der es stammt.
    class RasterPunkt(val tag: Long, val wert: Double, val stichtag: Long)

    fun gueltigAb(b: Basis, verzug: Long = MELDE_VERZUG_TAGE): Long = b.bekannt ?: (b.tag + verzug)

    // Die Basis, die an einem Tag gilt: der juengste Stichtag, dessen Zahlen an dem Tag schon veroeffentlicht waren. Am letzten
    // Tag der Reihe zaehlt der juengste vorhandene Stichtag, denn die Daten liegen ja vor.
    fun basisZum(basen: List<Basis>, tag: Long, letzter: Boolean = false, verzug: Long = MELDE_VERZUG_TAGE): Basis? {
        var gefunden: Basis? = null
        for (b in basen) {
            val ab = if (letzter) b.tag else gueltigAb(b, verzug)
            if (ab <= tag && tag - b.tag <= MAX_ALTER_TAGE && (gefunden == null || b.tag > gefunden.tag)) gefunden = b
        }
        return gefunden
    }

    // Vielfaches je Woche: Schlusskurs der Woche (in die Berichtswaehrung umgerechnet) gegen die TTM-Werte der Basis, die an dem Tag
    // galt. Ausgeschlossene Stichtage bleiben ohne Punkt (die Linie laeuft darueber, die Stelle ist gekennzeichnet).
    fun raster(
        art: Art, basen: List<Basis>, kurse: List<Candle>, faktor: Double,
        ausgeschlossen: Set<Long> = emptySet(), verzug: Long = MELDE_VERZUG_TAGE,
    ): List<RasterPunkt> {
        if (basen.isEmpty() || kurse.isEmpty()) return emptyList()
        val start = basen.minOf { it.tag } + verzug
        val ende = FinderRueckblick.tag(kurse.last().t)
        val tage = ArrayList<Long>()
        var d = ende
        while (d >= start) { tage += d; d -= RASTER_TAGE }
        tage.reverse()
        val aus = ArrayList<RasterPunkt>()
        for (t in tage) {
            val b = basisZum(basen, t, letzter = t == ende, verzug = verzug) ?: continue
            if (b.tag in ausgeschlossen) continue
            val k = FinderRueckblick.kursZum(kurse, t)?.times(faktor) ?: continue
            val v = vielfach(art, b, k) ?: continue
            aus += RasterPunkt(t, v, b.tag)
        }
        return aus
    }

    // Rollierender Durchschnitt der Rasterpunkte (die letzten ROLLEND_PUNKTE, mindestens die Haelfte davon). Stichtag bleibt der des Punkts.
    fun rollend(r: List<RasterPunkt>, fenster: Int = ROLLEND_PUNKTE): List<RasterPunkt> {
        val mind = (fenster / 2).coerceAtLeast(1)
        return r.indices.mapNotNull { i ->
            val von = (i - fenster + 1).coerceAtLeast(0)
            val n = i - von + 1
            if (n < mind) null else RasterPunkt(r[i].tag, (von..i).sumOf { r[it].wert } / n, r[i].stichtag)
        }
    }

    // Auffaellige Stichtage: das Vielfache liegt mehr als faktor mal ueber oder unter dem Median der Stichtage (Sonderabschreibung,
    // ein Gewinn kurz vor Null). Die staerksten zuerst, hoechstens maxAnzahl. Ohne genug Stichtage keine.
    fun ausreisser(reihe: List<Punkt>, faktor: Double = 2.5, maxAnzahl: Int = 4): List<Punkt> {
        if (reihe.size < MINDEST_PUNKTE) return emptyList()
        val median = perzentil(reihe.map { it.wert }.sorted(), 0.5)
        if (median <= 0) return emptyList()
        return reihe.filter { it.wert > median * faktor || it.wert < median / faktor }
            .sortedByDescending { abs(kotlin.math.ln(it.wert / median)) }.take(maxAnzahl).sortedBy { it.tag }
    }

    // Schalter "Ausreisser ausblenden" (0.87): alle auffaelligen Stichtage der Reihe auf einmal aus dem eigenen Verlauf nehmen oder wieder
    // einblenden; einzeln ausgeblendete Stichtage bleiben unberuehrt.
    fun ausreisserAus(auffaellig: List<Punkt>, ausgeblendet: Set<Long>): Boolean = auffaellig.isNotEmpty() && auffaellig.all { it.tag in ausgeblendet }

    fun ausreisserSchalten(auffaellig: List<Punkt>, ausgeblendet: Set<Long>, an: Boolean): Set<Long> {
        val tage = auffaellig.map { it.tag }.toSet()
        return if (an) ausgeblendet + tage else ausgeblendet - tage
    }

    // Spanne aus den Rasterpunkten (gleich gewichtet nach Zeit); n zaehlt die Stichtage, aus denen sie stammen.
    fun spanneRaster(r: List<RasterPunkt>, heute: Double?, mindest: Int = MINDEST_PUNKTE * 2): Spanne? {
        if (heute == null || !heute.isFinite() || heute <= 0 || r.size < mindest) return null
        val werte = r.map { it.wert }.sorted()
        val median = perzentil(werte, 0.5)
        if (median <= 0) return null
        val stichtage = r.map { it.stichtag }.distinct().size
        return Spanne(perzentil(werte, 0.1), perzentil(werte, 0.9), median, heute, stichtage, r.first().tag, r.last().tag, werte.first(), werte.last())
    }

    // Alles, was die Ansicht je Vielfachem braucht: Wochenreihe (berichtet), rollierende Reihe, Spanne, auffaellige Stichtage und die
    // Stichtage, die gerade ausgeblendet sind.
    // veraltet: Am letzten Kurstag gibt es kein Vielfaches (Verlust oder Wert ueber der Grenze), der letzte Rasterpunkt liegt davor. Dann
    // gilt der heutige Wert als nicht bewertbar. rang: Anteil der Wochen mit gleich hohem oder niedrigerem Vielfachen als heute, in Prozent.
    class Verlauf(
        val art: Art, val raster: List<RasterPunkt>, val rollend: List<RasterPunkt>, val spanne: Spanne?,
        val auffaellig: List<Punkt>, val ausgeblendet: List<Long>, val veraltet: Boolean = false, val rang: Double? = null,
        // [0.90] Perzentil von heute unter den Stichtagen des Zeitraums, null unter PERZENTIL_MIN_STICHTAGE Stichtagen
        val perzentil: Perzentil? = null,
    )

    // [0.90] Perzentil von heute unter den Stichtagen (Lixinger, https://www.lixinger.com/wiki/value-position): (Rang minus 1) durch (Anzahl minus 1), wobei heute
    // zu den n Stichtagen als weiterer Wert zaehlt, also Rang gleich 1 plus die Zahl der Stichtage mit niedrigerem Vielfachen und Anzahl gleich n plus 1. Das ergibt
    // den Anteil der Stichtage unter heute: 0 % ist das Tief der Geschichte, 100 % das Hoch. Erst ab PERZENTIL_MIN_STICHTAGE Stichtagen (SEC-Reihen, Yahoo gibt vier).
    // Die Zonen und Schwellen anderer Anbieter uebernimmt die App nicht (Faktencheck 15.12.2026: nicht bestaetigt).
    // Handrechnung: zehn Stichtage, drei davon unter heute: Rang 4 von 11, (4 minus 1) durch (11 minus 1) gleich 30 %.
    const val PERZENTIL_MIN_STICHTAGE = 8

    class Perzentil(val wert: Double, val n: Int)

    fun perzentilHeute(stichtage: List<Double>, heute: Double): Perzentil? {
        val w = stichtage.filter { it.isFinite() }
        if (w.size < PERZENTIL_MIN_STICHTAGE || !heute.isFinite()) return null
        val rang = 1 + w.count { it < heute }
        return Perzentil((rang - 1).toDouble() / (w.size + 1 - 1) * 100.0, w.size)
    }

    // Anteil der Rasterpunkte mit Vielfachem bis heute, in Prozent; null ohne Punkte.
    fun rang(r: List<RasterPunkt>, heute: Double): Double? =
        if (r.isEmpty() || !heute.isFinite()) null else r.count { it.wert <= heute } * 100.0 / r.size

    // Zeitraeume der Ansicht in Jahren; angeboten wird nur, was kuerzer ist als die ganze Reihe (die ganze Reihe heisst "alle").
    val FENSTER_JAHRE = listOf(3, 5, 10)

    fun fensterAngebot(spanneTage: Long): List<Int> = FENSTER_JAHRE.filter { spanneTage > it * 365L + 90L }

    // kurs: heutiger Kurs in der Berichtswaehrung; heute: das Vielfache von heute, wie es die Ansicht nennt (sonst aus kurs und der
    // letzten gueltigen Basis). Blendet der Nutzer den juengsten Stichtag aus, rechnet heute mit dem davor. jahre: nur die letzten n
    // Jahre der Wochenreihe (null: alles).
    fun verlauf(
        art: Art, basen: List<Basis>, kurse: List<Candle>, faktor: Double, kurs: Double, heute: Double?, ausgeblendet: Set<Long> = emptySet(),
        jahre: Int? = null,
    ): Verlauf? {
        val jeStichtag = reihe(art, basen, kurse, faktor)
        val voll = raster(art, basen, kurse, faktor)
        if (voll.isEmpty()) return null
        val veraltet = voll.last().tag < FinderRueckblick.tag(kurse.last().t)
        var r = if (ausgeblendet.isEmpty()) voll else raster(art, basen, kurse, faktor, ausgeblendet)
        var fensterAb: Long? = null
        if (jahre != null && r.isNotEmpty()) {
            val ab = r.last().tag - jahre * 365L
            fensterAb = ab
            r = r.filter { it.tag >= ab }
        }
        val letzteAlle = basen.lastOrNull { vielfach(art, it, kurs) != null }
        val letzteGueltig = basen.lastOrNull { it.tag !in ausgeblendet && vielfach(art, it, kurs) != null }
        val h = if (letzteGueltig == null) null else if (letzteGueltig === letzteAlle && heute != null) heute else vielfach(art, letzteGueltig, kurs)
        val spanne = spanneRaster(r, h)
        val perz = spanne?.let { sp -> perzentilHeute(jeStichtag.filter { it.tag !in ausgeblendet && (fensterAb == null || it.tag >= fensterAb) }.map { it.wert }, sp.heute) }
        return Verlauf(
            art, r, rollend(r), spanne, ausreisser(jeStichtag), ausgeblendet.filter { s -> basen.any { it.tag == s } }.sorted(),
            veraltet, spanne?.let { rang(r, it.heute) }, perz,
        )
    }

    // Die Ansicht eines Vielfachen in einem Zeitraum, wie Karte und Bericht sie zeigen: voll = ganze Reihe, angebot = die kuerzeren Zeitraeume
    // (3, 5, 10 Jahre), die es fuer die Reihe gibt, jahre = der gezeigte Zeitraum (0 = alle). Ohne Wochenreihe gilt die Spanne aus den
    // Stichtagen (fallback), dann gibt es keinen Rang und keinen Verlauf.
    class BandAnsicht(
        val art: Art, val voll: Verlauf?, val angebot: List<Int>, val jahre: Int, val verlauf: Verlauf?, val spanne: Spanne,
    ) {
        // Heute ohne Wert (Verlust oder ueber der Grenze), die Spanne gehoert zur Vergangenheit
        val veraltet: Boolean get() = verlauf?.veraltet == true
        val rang: Double? get() = if (veraltet) null else verlauf?.rang
        val perzentil: Perzentil? get() = if (veraltet) null else verlauf?.perzentil
        // Ueber der Plausibilitaetsgrenze: kein Wert, kein Vergleich
        val plausibel: Boolean get() = veraltet || aussagekraeftig(art, spanne.heute)
    }

    fun bandAnsicht(
        art: Art, basen: List<Basis>, kurse: List<Candle>, faktor: Double, kurs: Double, heute: Double?, fallback: Spanne,
        ausgeblendet: Set<Long> = emptySet(), wunschJahre: Int = 0,
    ): BandAnsicht {
        val voll = verlauf(art, basen, kurse, faktor, kurs, heute, ausgeblendet)
        val angebot = voll?.raster?.takeIf { it.size >= 2 }?.let { fensterAngebot(it.last().tag - it.first().tag) }.orEmpty()
        val wahl = if (wunschJahre in angebot) wunschJahre else 0
        val v = if (wahl == 0) voll else verlauf(art, basen, kurse, faktor, kurs, heute, ausgeblendet, wahl)
        return BandAnsicht(art, voll, angebot, wahl, v, v?.spanne ?: fallback)
    }

    // Aussage zum Rang: Anteil der Wochen, in denen das Vielfache gleich hoch oder niedriger war als heute (rang). Ab der Haelfte steht
    // "teurer als in x % der Wochen", darunter "guenstiger als in x % der Wochen" mit dem Anteil der Wochen, in denen es teurer war.
    class RangAussage(val teurer: Boolean, val anteil: Double)

    fun rangAussage(rang: Double): RangAussage = if (rang >= 50.0) RangAussage(true, rang) else RangAussage(false, 100.0 - rang)

    // ------------------------------------------------------------ Leerverkauf (Nasdaq)

    // aktien: offene Leerverkaeufe zum Stichtag; volumen: durchschnittliches Tagesvolumen; deckung: Tage bis Deckung.
    class Leer(val tag: Long, val aktien: Double, val volumen: Double, val deckung: Double?)

    fun leerAdresse(symbol: String) = "https://api.nasdaq.com/api/quote/" + symbol.trim().uppercase() + "/short-interest?assetClass=stocks"

    private fun zahl(s: String?): Double? = s?.replace(",", "")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }

    // Stichtag als MM/TT/JJJJ
    fun usDatum(s: String): Long? {
        val t = s.trim().split('/')
        if (t.size != 3) return null
        return runCatching { LocalDate.of(t[2].toInt(), t[0].toInt(), t[1].toInt()).toEpochDay() }.getOrNull()
    }

    // Liest short-interest der Nasdaq; null bei unlesbarem Text oder Fehler-rCode. Nur an der Nasdaq notierte Werte haben
    // Daten: dort ist data null (Antwort 200), das ergibt eine leere Liste. Aelteste zuerst.
    fun leerLesen(text: String): List<Leer>? {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val rc = ((wurzel["status"] as? JsonObject)?.get("rCode") as? JsonPrimitive)?.content?.toIntOrNull()
        if (rc != null && rc !in 200..299) return null
        val daten = wurzel["data"] as? JsonObject ?: return if (wurzel.containsKey("data")) emptyList() else null
        val zeilen = ((daten["shortInterestTable"] as? JsonObject)?.get("rows") as? JsonArray).orEmpty()
        return zeilen.mapNotNull { z ->
            val o = z as? JsonObject ?: return@mapNotNull null
            val tag = (o["settlementDate"] as? JsonPrimitive)?.content?.let { usDatum(it) } ?: return@mapNotNull null
            val a = zahl((o["interest"] as? JsonPrimitive)?.content) ?: return@mapNotNull null
            val v = zahl((o["avgDailyShareVolume"] as? JsonPrimitive)?.content) ?: 0.0
            val d = zahl((o["daysToCover"] as? JsonPrimitive)?.content)
            Leer(tag, a, v, d)
        }.sortedBy { it.tag }
    }

    // Streubesitz aus Yahoo: offene Leerverkaeufe geteilt durch den Anteil am Streubesitz (in Prozent) desselben Stands.
    fun streubesitz(leerAktien: Double, leerQuotePct: Double): Double? =
        if (leerAktien > 0 && leerQuotePct > 0) leerAktien / (leerQuotePct / 100.0) else null

    // Nasdaq-Kennungen bei Yahoo (NMS, NGM, NCM, sowie NasdaqGS und aehnlich)
    fun nasdaqBoerse(kuerzel: String): Boolean {
        val k = kuerzel.trim().uppercase()
        return k == "NMS" || k == "NGM" || k == "NCM" || k.startsWith("NASDAQ")
    }

    // ------------------------------------------------------------ Fail-to-Deliver (SEC)

    class Ftd(val tag: Long, val menge: Double)

    const val FTD_BASIS = "https://www.sec.gov/files/data/fails-deliver-data/"

    // Dateinamen der letzten Halbmonate, neueste zuerst. Die SEC stellt eine Datei etwa zwei Wochen nach dem Ende ihres
    // Zeitraums ein; erste Haelfte „a“ (1. bis 15.), zweite „b“.
    fun ftdAdressen(heute: LocalDate, anzahl: Int): List<String> {
        var d = heute.minusDays(14)
        var jahr = d.year
        var monat = d.monthValue
        var haelfte = if (d.dayOfMonth <= 15) 0 else 1
        val aus = ArrayList<String>()
        repeat(anzahl) {
            aus += FTD_BASIS + "cnsfails" + jahr + monat.toString().padStart(2, '0') + (if (haelfte == 0) "a" else "b") + ".zip"
            if (haelfte == 1) haelfte = 0 else {
                haelfte = 1
                monat -= 1
                if (monat == 0) { monat = 12; jahr -= 1 }
            }
        }
        return aus
    }

    // Zeilen im Format TAG|CUSIP|KUERZEL|MENGE|BESCHREIBUNG|KURS mit Tag als JJJJMMTT; behalten wird nur das gesuchte Kuerzel.
    // text: der ganze Inhalt der Datei, zeilenweise gelesen.
    fun ftdLesen(text: String, kuerzel: Set<String>): List<Ftd> {
        val aus = ArrayList<Ftd>()
        var i = 0
        val n = text.length
        while (i < n) {
            var j = text.indexOf('\n', i)
            if (j < 0) j = n
            // Zeile i bis j, nur wenn das Kuerzel (dritte Spalte) vorkommt, in Felder zerlegen
            val z = text.substring(i, j).trimEnd('\r')
            i = j + 1
            val f = z.split('|')
            if (f.size < 4 || f[2].trim().uppercase() !in kuerzel) continue
            val t = f[0].trim()
            if (t.length != 8) continue
            val tag = runCatching { LocalDate.of(t.substring(0, 4).toInt(), t.substring(4, 6).toInt(), t.substring(6, 8).toInt()).toEpochDay() }.getOrNull() ?: continue
            val m = f[3].trim().toDoubleOrNull() ?: continue
            aus += Ftd(tag, m)
        }
        return aus
    }

    // Kuerzel in den Schreibweisen der SEC (Punkt oder Strich als Klassentrenner, oder ohne)
    fun ftdKuerzel(symbol: String): Set<String> {
        val s = symbol.trim().uppercase()
        return setOf(s, s.replace('-', '.'), s.replace('.', '-'), s.replace("-", "").replace(".", ""))
    }

    // ------------------------------------------------------------ Reg-SHO-Schwellenliste (Nasdaq Trader)

    fun regShoAdresse(tag: LocalDate): String =
        "https://www.nasdaqtrader.com/dynamic/symdir/regsho/nasdaqth" + tag.year + tag.monthValue.toString().padStart(2, '0') + tag.dayOfMonth.toString().padStart(2, '0') + ".txt"

    // Letzte Handelstage vor heute (ohne Wochenende), neueste zuerst; die Liste eines Tages erscheint am Abend.
    fun regShoTage(heute: LocalDate, anzahl: Int): List<LocalDate> {
        val aus = ArrayList<LocalDate>()
        var d = heute
        while (aus.size < anzahl) {
            val w = d.dayOfWeek.value
            if (w < 6) aus += d
            d = d.minusDays(1)
        }
        return aus
    }

    // Kuerzel der Liste (Spalte Symbol, Flag Y); null, wenn der Text keine Kopfzeile der Liste hat.
    fun regShoLesen(text: String): Set<String>? {
        val zeilen = text.lines()
        if (zeilen.firstOrNull()?.startsWith("Symbol|") != true) return null
        return zeilen.drop(1).mapNotNull { z ->
            val f = z.split('|')
            if (f.size >= 4 && f[3].trim() == "Y") f[0].trim().uppercase() else null
        }.toSet()
    }

    // ------------------------------------------------------------ Export als CSV

    private fun feld(s: String, trenner: Char) =
        if (s.any { it == trenner || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun zahlText(v: Double, deutsch: Boolean): String {
        if (!v.isFinite()) return ""
        val s = java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
        return if (deutsch) s.replace('.', ',') else s
    }

    // Kurse als OHLCV, ein Tag je Zeile: Datum, Eroeffnung, Hoch, Tief, Schluss, Volumen. bom: UTF-8-BOM (Standard auf Deutsch fuer Excel).
    fun ohlcvCsv(kerzen: List<Candle>, deutsch: Boolean, bom: Boolean = deutsch): String {
        val t = if (deutsch) ';' else ','
        val sb = StringBuilder()
        if (bom) sb.append('\uFEFF')
        sb.append(if (deutsch) "Datum;Eröffnung;Hoch;Tief;Schluss;Volumen" else "Date,Open,High,Low,Close,Volume").append("\r\n")
        for (c in kerzen) {
            val tag = Math.floorDiv(c.t, 86_400_000L)
            sb.append(listOf(LocalDate.ofEpochDay(tag).toString(), zahlText(c.open, deutsch), zahlText(c.high, deutsch), zahlText(c.low, deutsch), zahlText(c.close, deutsch), zahlText(c.volume, deutsch))
                .joinToString(t.toString()) { feld(it, t) }).append("\r\n")
        }
        return sb.toString()
    }

    // Finanzen als CSV: je Zeile ein Berichtszeitraum mit Gewinnrechnung, Bilanz und Cashflow. Was die Quelle nicht nennt,
    // bleibt leer (keine 0). waehrung nur, wenn sie von der Berichtswaehrung des Aufrufs abweicht.
    class FinZeile(
        val art: String, val ende: String, val umsatz: Double?, val brutto: Double?, val betrieb: Double?, val gewinn: Double?,
        val bilanzsumme: Double? = null, val verbindlichkeiten: Double? = null, val eigenkapital: Double? = null,
        val langfristSchulden: Double? = null, val cashflow: Double? = null, val investitionen: Double? = null,
        val freierCashflow: Double? = null, val waehrung: String? = null,
    )

    // Jahreszeilen aus den vollstaendigen Abschluessen (Bilanz und Cashflow dabei); fehlen sie, die Jahre des Profils.
    // Quartale kommen aus dem Profil.
    fun finZeilen(jahre: List<Qualitaet.Jahr>, profilJahre: List<FinZeile>, profilQuartale: List<FinZeile>): List<FinZeile> {
        val ausAbschluss = jahre.filter { it.umsatz != null || it.nettogewinn != null || it.bilanzsumme != null }.map { j ->
            FinZeile(
                "Y", j.ende, j.umsatz, j.bruttogewinn, j.ebit, j.nettogewinn,
                bilanzsumme = j.bilanzsumme, verbindlichkeiten = j.verbindlichkeiten,
                eigenkapital = j.bilanzsumme?.let { b -> j.verbindlichkeiten?.let { b - it } },
                langfristSchulden = j.langfristSchulden, cashflow = j.cashflow, investitionen = j.capex,
                freierCashflow = j.freierCashflow ?: j.cashflow?.let { c -> j.capex?.let { k -> c - kotlin.math.abs(k) } },
                waehrung = j.waehrung.ifBlank { null },
            )
        }
        return ausAbschluss.ifEmpty { profilJahre } + profilQuartale
    }

    fun finanzenCsv(zeilen: List<FinZeile>, waehrung: String, deutsch: Boolean, bom: Boolean = deutsch): String {
        val t = if (deutsch) ';' else ','
        val sb = StringBuilder()
        if (bom) sb.append('\uFEFF')
        sb.append(
            if (deutsch) "Art;Periode;Währung;Umsatz;Bruttogewinn;Betriebsergebnis;Gewinn;Bilanzsumme;Verbindlichkeiten;Eigenkapital;Langfristige Schulden;Operativer Cashflow;Investitionen;Freier Cashflow"
            else "Type,Period,Currency,Revenue,Gross profit,Operating income,Net income,Total assets,Total liabilities,Equity,Long-term debt,Operating cash flow,Capital expenditure,Free cash flow",
        ).append("\r\n")
        fun z(v: Double?) = v?.let { zahlText(it, deutsch) }.orEmpty()
        for (e in zeilen) {
            sb.append(
                listOf(
                    e.art, e.ende, e.waehrung ?: waehrung, z(e.umsatz), z(e.brutto), z(e.betrieb), z(e.gewinn), z(e.bilanzsumme), z(e.verbindlichkeiten),
                    z(e.eigenkapital), z(e.langfristSchulden), z(e.cashflow), z(e.investitionen), z(e.freierCashflow),
                ).joinToString(t.toString()) { feld(it, t) },
            ).append("\r\n")
        }
        return sb.toString()
    }
}
