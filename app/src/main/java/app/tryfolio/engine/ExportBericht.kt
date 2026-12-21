package app.tryfolio.engine

import app.tryfolio.i18n.BewertungsmodelleTexte
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.OffenlegungTexte
import app.tryfolio.i18n.Erwartung083Texte
import app.tryfolio.i18n.Qualitaet083Texte
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Export of a stock: short overview (one page) and report (several pages). All data arrives ready in ExportDaten
// (ui/ExportAktie.kt loads and computes); only the page layout is built here. A chapter appears only if it has data.
// No recommendation language: numbers and neutral assessment. Every page carries the footnote "Keine Anlageberatung".

// ------------------------------------------------------------ Data

class ExportDaten(
    val symbol: String,
    val name: String,
    // trading currency of the price
    val waehrung: String = "",
    val kurs: Double? = null,
    // change from the previous day in percent
    val aenderung: Double? = null,
    // date and time of creation, already as text
    val stand: String = "",
    // closing prices of one year, oldest first, with start and end date as text
    val kurve: List<Double> = emptyList(),
    val kurveVon: String = "",
    val kurveBis: String = "",
    val sektor: String = "",
    val branche: String = "",
    val land: String = "",
    val mitarbeiter: Int = 0,
    val beschreibung: String = "",
    // description comes from Wikipedia (CC BY-SA, source attribution)
    val beschreibungWikipedia: Boolean = false,
    val segmente: List<Konzern.Segment> = emptyList(),
    // revenue by segment, region and major customer from the SEC annual report (null without analysis)
    val umsatzBericht: app.tryfolio.market.SecBericht.Auswertung? = null,
    // management outlook in the company's own wording from the latest quarterly release (null if none)
    val ausblick: app.tryfolio.market.Ausblick.Fund? = null,
    // annual financial statements, oldest first; jahreWaehrung is the reporting currency
    val jahre: List<Qualitaet.Jahr> = emptyList(),
    val jahreWaehrung: String = "",
    // total assets and liabilities from the profile when there are no annual financial statements
    val bilanzProfil: Pair<Double, Double>? = null,
    val piotroski: Qualitaet.Piotroski? = null,
    val altman: Qualitaet.Altman? = null,
    val multiplikatoren: Multiplikatoren? = null,
    val modelle: List<ModellZeile> = emptyList(),
    // overall verdict from the valuation models (connection q81b)
    val urteil: Urteil? = null,
    // [0.86] priced-in and past growth from the same calculation as the page (null: calculation from the annual financial statements)
    val wachstum: Wachstum? = null,
    val analysten: Analysten? = null,
    // [0.83] analyst estimate revisions (current and next year), empty without data
    val revisionen: List<Revisionen.Zeile> = emptyList(),
    val dividende: DividendenUeberblick.Werte? = null,
    val insider: List<InsiderZeile> = emptyList(),
    // IDs of the insider sources (source bundles: sec, bafin, europa, welt, nasdaq)
    val insiderQuellen: List<String> = emptyList(),
    val halter: List<Halter> = emptyList(),
    val historie: List<Historie> = emptyList(),
    val landRisiko: LandDaten? = null,
    val konzern: KonzernDaten? = null,
    val szenarien: SzenarienDaten? = null,
    val markt: MarktDaten? = null,
    val nachrichten: List<Nachricht> = emptyList(),
    // price time of the source as finished text (empty if unknown)
    val kursStand: String = "",
    // times of the curve points in ms (same length as kurve, empty if not given), for the date of high and low
    val kurveZeit: List<Long> = emptyList(),
    // [0.83] the last point of the curve is the current price, not a closing price (trading is running or trading day not finished)
    val kurveAktuell: Boolean = false,
    // reason why there is no rating (empty if there is one or there is nothing to say)
    val keineEinstufung: String = "",
    // value of one unit of the trading currency in euros (0 = unknown); used to convert the dividends into the trading currency
    val eurJeEinheit: Double = 0.0,
    // number of news items before filtering out
    val nachrichtenGesamt: Int = 0,
    // ETFs and crypto: metrics as finished rows (label, value) and lists with bars (largest positions, sectors, countries)
    val kennzahlen: List<Pair<String, String>> = emptyList(),
    val kennzahlenTitel: String = "",
    val balkenListen: List<BalkenListe> = emptyList(),
    // ETFs and crypto: notes below the metrics (volatility explained, risk)
    val kennzahlenHinweise: List<String> = emptyList(),
    // scale (pros and cons) of the security page with its points and weights
    val waage: WaageDaten? = null,
    // end of the last fiscal year per provider (YYYY-MM-DD) when it differs from the month end of the annual table (Apple: last Saturday of September)
    val letztesJahrEnde: String = "",
    // texts from the 10-K in the company's own wording (business model, segments, competitors, risks); null if none
    val firmentext: app.tryfolio.market.BerichtText.Firmentext? = null,
    // [0.82] revenue share among the largest listed companies of the industry (approximation, not a market share); null without at least three companies
    val umsatzAnteil: app.tryfolio.market.UmsatzAnteil.Ergebnis? = null,
    // block "Was zuletzt passiert ist" (quarter, outlook vs. expectation, price reaction, most important news); null if none
    val aktuell: Aktuell? = null,
    // countries of the largest revenue regions with their country score (only with region data from the annual report)
    val umsatzLaender: List<UmsatzLand> = emptyList(),
    // calculation steps for models (e.g. earnings value), finished sentences
    val modellNotizen: List<String> = emptyList(),
    // headline reporting a leadership change (empty if none); the report then adds the note to check who holds the positions
    val fuehrungswechsel: String = "",
    // [0.83] capital use and debt maturities from the SEC annual reports (US companies in dollars); null if none
    val kapital: Kapitalverwendung.Ergebnis? = null,
    // [0.85] US bank quality from the FDIC (BankFind Suite, public domain); null outside US banks
    val fdic: app.tryfolio.market.FdicApi.Kennzahlen? = null,
    // [0.85] Yahoo Finance was activated/used for this export (the source directory names Yahoo only then)
    val yahooGenutzt: Boolean = false,
    // [0.85] IANA time zone for price and news data (empty = UTC)
    val zeitZone: String = "",
    // [0.84] Form 144 (announced sales), Schedule 13D/13G (large holders) and Form N-PX of the SEC; empty without data
    val secVerkaeufe: List<app.tryfolio.market.SecFormen.Verkauf> = emptyList(),
    val secHalter: List<app.tryfolio.market.SecFormen.Halter> = emptyList(),
    val npx: app.tryfolio.market.SecFormen.NpxUebersicht? = null,
    // [0.84] base network (industry, index, peers, known holders) when there is no usable org chart: role, name, value
    val basisNetz: List<Triple<String, String, String>> = emptyList(),
    // [0.84] volatility cone from the daily closing prices (without options data)
    val kegel: VolaKegel084.Ergebnis? = null,
    // [0.84] Bitcoin on-chain metrics are in the metrics (mempool.space as source)
    val onChainGenutzt: Boolean = false,
) {
    // sources with license or condition (name, license), from the app's source list; ExportBauer places them after the chapters
    var quellen: List<Pair<String, String>> = emptyList()

    // chapters without data with the reason as finished text (key is the name of the chapter); ExportBauer places them
    var luecken: List<Pair<String, String>> = emptyList()

    // sources for IDs (name, license); ExportBauer sets them, the short overview names only the sources of the cards shown
    var quellenAufloeser: ((List<String>) -> List<Pair<String, String>>)? = null

    // noetig: growth contained in the price (percent per year), ziel: P/E at the end of the ten years, bisher: earnings growth per year from the
    // annual earnings from von to bis (fiscal years), erwartet: growth according to the earnings estimate
    class Wachstum(val noetig: ReverseDcf.Ergebnis, val ziel: Double, val bisher: Double?, val von: String?, val bis: String?, val erwartet: Double?)

    class Multiplikatoren(
        val kgv: Double? = null, val kgvErwartet: Double? = null, val kbv: Double? = null, val kuv: Double? = null, val evEbitda: Double? = null,
        val boersenwert: Double? = null, val unternehmenswert: Double? = null, val gewinnJeAktie: Double? = null, val brancheKgv: Double? = null,
        // brancheKgv is the US industry average (otherwise the median of the peer stocks)
        val brancheDamodaran: Boolean = false,
        // forward P/E that is not shown because the earnings estimate differs strongly from current earnings (the source's value)
        val kgvErwartetAus: Double? = null,
        // the provider does not give the forward P/E, it is the app's estimate (as on the security page)
        val kgvErwartetGeschaetzt: Boolean = false,
    ) {
        val leer: Boolean get() = listOf(kgv, kgvErwartet, kbv, kuv, evEbitda, boersenwert, unternehmenswert).all { it == null }
    }

    // Connection for the valuation models (engine/Bewertungsmodelle.kt, task q81b): one row per model. wert and
    // annahmen are finished texts in the app's language.
    // abstand: distance of the value from the price as text (empty if not given)
    // zahl: the value as a number (for picking lowest, middle, highest), null if not given
    class ModellZeile(val modell: String, val wert: String, val annahmen: String, val abstand: String = "", val zahl: Double? = null)

    // Overall verdict: einstufung (Unterbewertet, Fair bewertet, Überbewertet) and einordnung as finished texts, kursziel in trading currency,
    // sicherheitsmarge as a fraction, methode in one line (method and assumptions)
    // spanne: range of the model values as text (empty if not given)
    // stufe: rating by margin and scale (color), herleitung: calculation steps as lines, grenzen: limits of the method as
    // lines, grenzeKurz: what the assessment does not mean (all finished texts)
    // spanneAlle: lowest to highest value of all listed models as text; grund: one sentence on why this rating
    // (margin against the thresholds); anzahl: number of model values in the range
    class Urteil(
        val einstufung: String, val kursziel: Double?, val sicherheitsmarge: Double?, val einordnung: String, val methode: String,
        val spanne: String = "", val waehrung: String = "",
        val stufe: Bewertungsmodelle.Einstufung? = null, val herleitung: List<String> = emptyList(), val grenzen: List<String> = emptyList(),
        val grenzeKurz: String = "", val spanneAlle: String = "", val grund: String = "", val anzahl: Int = 0,
        // warning about reliability (too few models, models disagree), empty if none
        val warnung: String = "",
        // what the median of the models alone would have yielded (einstufung/einordnung), for the verdict "Uneinheitlich"
        val medianAussage: String = "",
        // Upper to lower quartile of the weighted votes, the same number as on the page; null: from the rows shown
        val spread: Double? = null,
    )

    // note: average of the analyst verdicts (1 to 5, 1 = best grade); targets in trading currency
    // waehrung: currency of the targets if it differs from the trading currency and could not be converted (otherwise empty)
    class Analysten(val anzahl: Int, val note: Double?, val zielTief: Double?, val zielMittel: Double?, val zielHoch: Double?, val waehrung: String = "")

    // datum: YYYY-MM-DD; wert null if the filing gives no amount; waehrung of the value
    // pk: person ID of anonymized related persons (empty for named persons), keeps persons apart
    class InsiderZeile(val datum: String, val person: String, val rolle: String, val kauf: Boolean, val wert: Double?, val waehrung: String = "USD", val pk: String = "")

    // anteil in percent of voting rights (notifications under the WpHG)
    // anzahl: number of notifications with the same share that are combined into this row (attributions)
    // alt: the notification is older than two years
    class Halter(val name: String, val anteil: Double, val datum: String, val anzahl: Int = 1, val alt: Boolean = false)

    // one point of the scale: side, weight and text in the language of the export
    // schluessel: ID of the statement in the scale (BullBear.Punkt.schluessel), empty if not given
    class WaagePunkt(val dafuer: Boolean, val gewicht: Double, val text: String, val schluessel: String = "")

    class WaageDaten(val wert: Int, val punkte: List<WaagePunkt>) {
        val dafuer: Double get() = punkte.filter { it.dafuer }.sumOf { it.gewicht }
        val dagegen: Double get() = punkte.filter { !it.dafuer }.sumOf { it.gewicht }
    }

    // Valuation against its own history, the same calculation as the app's card (Historie078.bandView): one multiple
    // (art: KGV, KUV, KCV, EV_EBITDA, KBV) with the weekly values of the whole series, oldest first. von and bis: years of the first and last
    // week as text. unten and oben: 10th and 90th percentile. rang: share of weeks with a multiple equal to or lower than today's
    // (null without a current value). berichte: number of reporting dates the series comes from. zeitraeume: the shorter periods (3, 5, 10 years).
    // kapitelWert: the multiple in the valuation chapter if it differs clearly from today's.
    class Historie(
        val art: String, val werte: List<Double>, val median: Double?, val heute: Double?, val von: String = "", val bis: String = "",
        val unten: Double? = null, val oben: Double? = null, val rang: Double? = null, val berichte: Int = 0,
        val zeitraeume: List<Zeitraum> = emptyList(), val kapitelWert: Double? = null,
    )

    // range of a shorter period (jahre) of the same multiple
    class Zeitraum(val jahre: Int, val median: Double, val unten: Double, val oben: Double, val rang: Double?)

    // event without a number (Taiwan, Hormuz, embargo): whether the stock is affected according to the influence directory, with evidence
    class Ereignis(val name: String, val betroffen: Boolean, val detail: String)

    // bausteine: keys from LandRisikoBausteine (BASIS, SANKTIONEN_EU ...) with points; system: lines on the political system
    class LandDaten(val name: String, val punkte: Double?, val bausteine: List<Pair<String, Double>> = emptyList(), val system: List<String> = emptyList())

    // ohneLand: subsidiaries without a country (do not count in laender)
    // stand: date of the query on which the leadership line-up is based (Wikidata), as text; empty if not given
    // quelle: names of the sources that supply the leadership persons (Wikidata, SEC), empty if not given
    class KonzernDaten(val mutter: String, val leitung: List<Pair<String, String>>, val toechter: Int, val laender: Int, val modell: OrgGrafik.Modell?, val ohneLand: Int = 0, val stand: String = "", val quelle: String = "")

    // zeilen: label and value (quarterly figures), absaetze: finished sentences (outlook vs. expectation, price reaction), nachrichten: the most
    // important of the last 30 days, quellen: one sentence on source and data date
    class Aktuell(val zeilen: List<Pair<String, String>>, val absaetze: List<String>, val nachrichten: List<Nachricht>, val quellen: String)

    // revenue region with country: anteil as a fraction, punkte the country score (0 to 100)
    class UmsatzLand(val name: String, val anteil: Double, val punkte: Double?, val jahr: Int)

    // von and bis: change of the stock as a fraction for the named shock; richtung only for scenarios without a number (+1 with, -1 against)
    class SzenarioZeile(val bezeichnung: String, val von: Double?, val bis: Double?, val richtung: Int = 0)

    // aktie and markt: decline from the start to the low of the period as a fraction (negative)
    class Krise(val name: String, val zeitraum: String, val aktie: Double?, val markt: Double?)

    class SzenarienDaten(val zeilen: List<SzenarioZeile>, val krisen: List<Krise>, val beta: Double?, val ereignisse: List<Ereignis> = emptyList())

    // shares as fractions (0.12 = 12 %); verlauf: indexed to 100, same length
    class MarktDaten(
        val index: String, val indexRendite: Double?, val abstand200: Double?, val vix: Double?, val zins: Double?, val aktieRendite: Double?,
        val verlaufAktie: List<Double> = emptyList(), val verlaufIndex: List<Double> = emptyList(),
        // date of the last closing price of the index as text
        val stand: String = "",
        // start date of the returns as text (first price of the series that the chart also shows)
        val aktieVon: String = "", val indexVon: String = "",
        // [0.83] beta against index, interest rates, dollar and oil from daily returns (null without result)
        val kursfaktoren: Kursfaktoren.Ergebnis? = null,
    )

    class Nachricht(val titel: String, val quelle: String, val datum: String)

    // list with shares (as fractions) per name, e.g. the largest positions of an ETF; hinweis: a line below it (empty: none)
    class BalkenListe(val titel: String, val zeilen: List<Pair<String, Double>>, val hinweis: String = "")
}

enum class ExportKapitel { GESCHAEFT, BILANZ, BEWERTUNG, MODELLE, DIVIDENDE, SZENARIEN, MARKT, LAND, KONZERN, INSIDER, NACHRICHTEN, QUELLEN }

// colors (RGB), light for printing and sharing
internal object ExportFarbe {
    const val HINTERGRUND = 0xFFFFFF
    const val TEXT = 0x1B1F24
    const val GRAU = 0x6B7280
    // footnotes, sources and notes: darker than GRAU (contrast about 7.6 to 1 instead of 4.8 to 1)
    const val NOTIZ = 0x4B5563
    const val LINIE = 0xD5DAE1
    const val KARTE = 0xF3F5F8
    const val GRUEN = 0x1E9E5A
    const val ROT = 0xD64545
    const val BLAU = 0x2F6FDE
    const val AMBER = 0xD99A1E
    const val GRUEN_HELL = 0xDDF3E6
    const val ROT_HELL = 0xF9E0E0
    const val BLAU_HELL = 0xDCE7FA
    const val GRAU_HELL = 0xE3E6EB
}

// ------------------------------------------------------------ Canvas

internal class Leinwand {
    val befehle = ArrayList<SeitenBefehl>()

    fun drawBox(x: Float, y: Float, b: Float, h: Float, fuell: Int?, rand: Int? = null, radius: Float = 0f, randBreite: Float = 0.6f) {
        befehle += SeitenRechteck(x, y, b, h, fuell, rand, randBreite, radius)
    }

    fun lineFor(x1: Float, y1: Float, x2: Float, y2: Float, farbe: Int, breite: Float = 0.6f, gestrichelt: Boolean = false) {
        befehle += SeitenLinie(x1, y1, x2, y2, farbe, breite, gestrichelt)
    }

    // oben: top edge of the line; returns the width
    fun text(x: Float, oben: Float, t: String, groesse: Float, farbe: Int = ExportFarbe.TEXT, fett: Boolean = false, aus: SeitenAusrichtung = SeitenAusrichtung.LINKS): Float {
        val s = ExportSchrift.tidyUp(t)
        befehle += SeitenText(x, oben + groesse * 0.82f, s, groesse, fett, farbe, aus)
        return ExportSchrift.breadthOf(s, groesse, fett)
    }

    // paragraph wrapped at word boundaries; returns the height
    fun drawParagraph(x: Float, oben: Float, breite: Float, t: String, groesse: Float, farbe: Int = ExportFarbe.TEXT, fett: Boolean = false): Float {
        val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(t), groesse, fett, breite)
        val z = groesse * 1.3f
        zeilen.forEachIndexed { i, s -> text(x, oben + i * z, s, groesse, farbe, fett) }
        return zeilen.size * z
    }

    fun pathFor(punkte: List<Float>, geschlossen: Boolean, fuell: Int?, rand: Int? = null, breite: Float = 0.9f, gestrichelt: Boolean = false) {
        befehle += SeitenPfad(punkte, geschlossen, fuell, rand, breite, gestrichelt)
    }

    fun drawDisc(cx: Float, cy: Float, r: Float, fuell: Int?, rand: Int? = null) {
        befehle += SeitenKreis(cx, cy, r, fuell, rand)
    }

    // drawn triangle for the direction, center (cx, cy)
    fun drawTriangle(cx: Float, cy: Float, g: Float, hoch: Boolean, farbe: Int) {
        val h = g * 0.5f
        befehle += if (hoch) SeitenPfad(listOf(cx - g / 2f, cy + h, cx + g / 2f, cy + h, cx, cy - h), true, farbe)
        else SeitenPfad(listOf(cx - g / 2f, cy - h, cx + g / 2f, cy - h, cx, cy + h), true, farbe)
    }

    fun takeOver(von: Leinwand, dx: Float, dy: Float) {
        for (b in von.befehle) befehle += b.shiftedBy(dx, dy)
    }
}

object ExportBericht {
    const val BREITE = 595f
    const val HOEHE = 842f
    internal const val RAND = 34f
    internal const val INNEN = BREITE - 2 * RAND
    // [3011] 66 instead of 76: the disclosure text sits closer below the footer so that the last card of the short overview (dividend) fits on the page again
    private const val FUSS_OBEN = HOEHE - 66f

    private fun t(de: Boolean, key: String, vararg w: String): String = ExportTexte.text(de, key, w.toList())

    // ------------------------------------------------------------ Chapters

    fun exportChapters(d: ExportDaten): List<ExportKapitel> {
        val k = ArrayList<ExportKapitel>()
        if (d.beschreibung.isNotBlank() || d.segmente.isNotEmpty() || d.sektor.isNotBlank() || d.branche.isNotBlank() || d.land.isNotBlank() || d.mitarbeiter > 0 || d.aktuell != null || d.firmentext != null) k += ExportKapitel.GESCHAEFT
        if (d.jahre.isNotEmpty() || d.piotroski != null || d.altman != null || d.kapital != null || d.fdic != null) k += ExportKapitel.BILANZ
        if (d.multiplikatoren?.leer == false || d.historie.isNotEmpty()) k += ExportKapitel.BEWERTUNG
        if (d.modelle.isNotEmpty() || d.urteil != null) k += ExportKapitel.MODELLE
        if (d.dividende?.let { it.rendite != null || it.jeAktieEuro != null } == true) k += ExportKapitel.DIVIDENDE
        if (d.szenarien?.let { it.zeilen.isNotEmpty() || it.krisen.isNotEmpty() || it.beta != null || it.ereignisse.isNotEmpty() } == true) k += ExportKapitel.SZENARIEN
        if (d.markt != null || d.kegel != null) k += ExportKapitel.MARKT
        if (d.landRisiko != null || d.umsatzLaender.isNotEmpty()) k += ExportKapitel.LAND
        if (d.konzern?.let { it.modell != null || it.mutter.isNotBlank() || it.leitung.isNotEmpty() || it.toechter > 0 } == true || d.basisNetz.isNotEmpty()) k += ExportKapitel.KONZERN
        if (d.insider.isNotEmpty() || d.halter.isNotEmpty() || d.secVerkaeufe.isNotEmpty() || d.secHalter.isNotEmpty() || d.npx != null) k += ExportKapitel.INSIDER
        if (d.nachrichten.isNotEmpty()) k += ExportKapitel.NACHRICHTEN
        if (k.isNotEmpty() || d.kurve.size >= 2) k += ExportKapitel.QUELLEN
        return k
    }

    // IDs of the sources of the included chapters. Normal IDs are those of the app's source list (Quellenbuendel.ARTEN);
    // "land:..." are the sources of the country risk, "news" and "modelle" stand for news and the app's own calculation.
    fun sourceIds(d: ExportDaten): List<String> {
        val k = exportChapters(d).toSet()
        val ids = LinkedHashSet<String>()
        if (d.yahooGenutzt) ids += "yahoo"
        if (d.eurJeEinheit > 0.0 && d.eurJeEinheit.isFinite() && d.waehrung.isNotBlank() && d.waehrung != "EUR") ids += "ezb"
        if (ExportKapitel.MARKT in k && d.markt?.vix != null) ids += "cboe"
        if ((ExportKapitel.BEWERTUNG in k || ExportKapitel.MODELLE in k) && d.multiplikatoren?.brancheKgv != null && d.multiplikatoren.brancheDamodaran) ids += "damodaran"
        if (ExportKapitel.INSIDER in k) { ids += d.insiderQuellen; if (d.secVerkaeufe.isNotEmpty() || d.secHalter.isNotEmpty() || d.npx != null) ids += "sec" }
        if (d.onChainGenutzt) ids += "mempool"
        if (ExportKapitel.KONZERN in k) { ids += "gleif"; ids += "wikipedia"; ids += "sec" }
        if (ExportKapitel.LAND in k) {
            ids += listOf("land:worldbank", "land:ucdp", "land:opensanctions", "land:sanktionen", "land:reise")
            if (d.landRisiko?.system?.isNotEmpty() == true) ids += "land:factbook"
        }
        if (ExportKapitel.BILANZ in k && d.kapital != null) ids += "sec"
        if (ExportKapitel.BILANZ in k && d.fdic != null) ids += "fdic"
        if (ExportKapitel.NACHRICHTEN in k) ids += "news"
        if (ExportKapitel.MODELLE in k) ids += "modelle"
        if (d.beschreibungWikipedia && ExportKapitel.GESCHAEFT in k) ids += "wikipedia"
        // the texts from the 10-K and the press release come from the SEC, the news of the Aktuell block from the filings
        if (ExportKapitel.GESCHAEFT in k && (d.firmentext != null || (d.aktuell != null && d.ausblick != null))) ids += "sec"
        if (ExportKapitel.GESCHAEFT in k && d.aktuell?.nachrichten?.isNotEmpty() == true) ids += "news"
        return ids.toList()
    }

    private fun sourcesText(q: List<Pair<String, String>>): String = q.joinToString(", ") { if (it.second.isBlank()) it.first else it.first + " (" + it.second + ")" }

    // ------------------------------------------------------------ Page frame

    private fun footerLines(l: Leinwand, nr: Int, von: Int, d: ExportDaten, de: Boolean) {
        l.lineFor(RAND, FUSS_OBEN, BREITE - RAND, FUSS_OBEN, ExportFarbe.LINIE, 0.7f)
        l.text(RAND, FUSS_OBEN + 6f, t(de, if (hasRating(d)) "fuss.keine" else "fuss.keineNur"), 7.6f, ExportFarbe.NOTIZ)
        val stand = t(de, "fuss.stand", d.stand) + ", Tryfolio"
        l.text(RAND, FUSS_OBEN + 15f, stand, 7.6f, ExportFarbe.NOTIZ)
        if (von > 1) l.text(BREITE - RAND, FUSS_OBEN + 6f, t(de, "fuss.seite", nr.toString(), von.toString()), 7.6f, ExportFarbe.NOTIZ, false, SeitenAusrichtung.RECHTS)
        l.text(BREITE - RAND, FUSS_OBEN + 15f, d.symbol, 7.6f, ExportFarbe.NOTIZ, true, SeitenAusrichtung.RECHTS)
        // disclosure below model values and ratings: creator, fact and model assumption, price date and calculation, conflicts of interest
        // The line spacing shrinks only as far as needed for the text to stay on the page (font unchanged, at least 1.1 times)
        if (hasDisclosure(d)) {
            val g = 6.6f
            val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(OffenlegungTexte.wholeNumber(de, d.kursStand, d.stand)), g, false, INNEN)
            val oben = FUSS_OBEN + 23f
            val z = if (zeilen.size > 1) ((HOEHE - 8f - g - g * 0.82f - oben) / (zeilen.size - 1)).coerceIn(g * 1.1f, g * 1.3f) else g * 1.3f
            zeilen.forEachIndexed { i, s -> l.text(RAND, oben + i * z, s, g, ExportFarbe.NOTIZ) }
        }
    }

    // pages with a model value, rating or score carry the disclosure in the footer
    internal fun hasDisclosure(d: ExportDaten): Boolean = hasRating(d) || d.modelle.isNotEmpty() || d.urteil != null

    private fun finishedState(blaetter: List<Leinwand>, d: ExportDaten, de: Boolean): List<ExportSeite> =
        blaetter.mapIndexed { i, l ->
            val seite = Leinwand()
            seite.drawBox(0f, 0f, BREITE, HOEHE, ExportFarbe.HINTERGRUND)
            seite.befehle += l.befehle
            footerLines(seite, i + 1, blaetter.size, d, de)
            ExportSeite(BREITE, HOEHE, seite.befehle)
        }

    // ------------------------------------------------------------ Drawing building blocks

    // date from the data date ("18.11.2026 19:14 (UTC+1)" or "18 Nov 2026 19:14 (UTC+1)"): everything before the time
    internal fun datePart(stand: String): String {
        val ohneZone = stand.substringBefore(" (").trim()
        val i = ohneZone.lastIndexOf(' ')
        return if (i > 0 && ohneZone.substring(i + 1).contains(':')) ohneZone.substring(0, i) else ohneZone
    }

    private fun shareText(v: Double, de: Boolean, nk: Int = 1) = ExportFormat.shareOf(v, nk, de, true)

    private fun signColor(v: Double) = if (v > 0) ExportFarbe.GRUEN else if (v < 0) ExportFarbe.ROT else ExportFarbe.GRAU

    // ------------------------------------------------------------ [round 26] display rules (reviewer findings), purely computed

    // if the model range spreads beyond this limit (largest divided by smallest value), the report shows the verdict weakened
    internal const val STREUUNG_UNEINHEITLICH = Bewertungsmodelle085.STREUUNG_UNEINHEITLICH

    // price decline in 12 months against the high from which it counts as a counterargument
    internal const val RUECKGANG_STARK = -0.25

    // decline over the last 30 days from which analyst targets count as possibly outdated
    internal const val ZIELE_ALT_RUECKGANG = -0.15

    // distance to the 200-day average below 0.05 % (fraction 0.0005): rounded 0.0 %, no above or below
    internal fun isAtAverage(abstand: Double): Boolean = abs(abstand) < 0.0005

    internal fun dispersionOf(d: ExportDaten): Double? = d.urteil?.spread ?: Runde17x.dispersionMeasure(d.modelle.mapNotNull { it.zahl })

    internal fun isInconsistent(d: ExportDaten): Boolean = d.urteil?.einstufung?.isNotBlank() == true && (dispersionOf(d) ?: 0.0) > Runde17x.inconsistencyThreshold(d.modelle.count { it.zahl != null })

    // rating as the report shows it: with too wide a spread "Uneinheitlich" instead of the rating of the rules
    internal fun ratingDisplay(d: ExportDaten, de: Boolean): String {
        val u = d.urteil ?: return ""
        return if (isInconsistent(d)) t(de, "urteil.uneinheitlich") else u.einstufung
    }

    internal fun ratingColor(d: ExportDaten): Int = if (isInconsistent(d)) ExportFarbe.TEXT else verdictColor(d.urteil?.stufe)

    // reason for it: for Uneinheitlich the half sentence with the spread, otherwise the sentence of the rules
    internal fun reasonDisplay(d: ExportDaten, de: Boolean): String {
        val u = d.urteil ?: return ""
        val f = dispersionOf(d)
        return if (isInconsistent(d) && f != null) {
            t(de, "urteil.uneinheitlichGrund", ExportFormat.numberFrom(f, 1, de)) + u.medianAussage.takeIf { it.isNotBlank() }?.let { " " + t(de, "urteil.medianErgaebe", it) }.orEmpty()
        } else u.grund
    }

    // price change of the last 30 days as a fraction (negative = fallen); null without enough prices
    internal fun monthlyDecline(d: ExportDaten): Double? {
        val k = d.kurve
        if (k.size < 2) return null
        val z = d.kurveZeit
        val i = if (z.size == k.size) {
            val grenze = z.last() - 30L * 86_400_000L
            z.indexOfLast { it <= grenze }.takeIf { it >= 0 } ?: return null
        } else (k.size - 1 - 21).takeIf { it >= 0 } ?: return null
        val ref = k[i]
        val letzt = k.last()
        return if (ref > 0.0 && letzt > 0.0) letzt / ref - 1.0 else null
    }

    // decline against the high of the curve (one year) as a fraction (negative); null without prices
    // [0.83] the reference is the highest closing price of the curve (without the current price), the same value as "Hoechster Schlusskurs" in the chart
    internal fun declineFromHigh(d: ExportDaten): Double? {
        if (d.kurve.size < 2) return null
        return ExportSchluss.distanceToHigh(closingCurve(d), d.kurve.last())
    }

    // closing prices of the curve: without the current price at the end if it is not a closing price
    internal fun closingCurve(d: ExportDaten): List<Double> = if (d.kurveAktuell && d.kurve.size > 1) d.kurve.dropLast(1) else d.kurve

    // [0.85] time zone of the page (IANA ID from ExportDaten.zeitZone, empty = UTC)
    internal fun displayZone(d: ExportDaten): java.time.ZoneId =
        d.zeitZone.takeIf { it.isNotBlank() }?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() } ?: java.time.ZoneOffset.UTC

    // date of the last closing price as text (the day of the current price does not count)
    internal fun closeAsOf(d: ExportDaten, de: Boolean): String =
        if (d.kurveAktuell && d.kurveZeit.size == d.kurve.size && d.kurve.size > 1) ExportFormat.dateOf(d.kurveZeit[d.kurve.size - 2], de, displayZone(d)) else d.kurveBis

    // [0.83] singular and plural of the number of models and analysts ("Alle 3 Modelle", "Das einzige Modell")
    internal fun allModelsText(n: Int, de: Boolean): String = if (n == 1) t(de, "urteil.modellEins") else t(de, "urteil.modelleAlle", n.toString())

    // text with the number {0} and further values: for exactly one, the key with suffix 1 is used (same placeholders)
    internal fun pluralText(de: Boolean, key: String, n: Int, vararg w: String): String =
        t(de, if (n == 1) key + "1" else key, n.toString(), *w)

    // [0.83] Is there a rating by fixed rules on the pages (model verdict, scale, balance sheet quality, country score)?
    // Without one (crypto, ETFs) the footer only says "Keine Anlageberatung."
    internal fun hasRating(d: ExportDaten): Boolean =
        d.urteil?.einstufung?.isNotBlank() == true || d.waage?.punkte?.isNotEmpty() == true || d.piotroski != null || d.altman != null || d.landRisiko != null

    // analyst targets may be outdated: the price is below the lowest target or fell by more than 15 % in the last month
    internal fun areTargetsStale(d: ExportDaten): Boolean {
        val a = d.analysten ?: return false
        if ((a.zielMittel ?: 0.0) <= 0.0) return false
        val kurs = d.kurs?.takeIf { it > 0.0 && a.waehrung.isBlank() }
        val unterTief = kurs != null && a.zielTief != null && kurs < a.zielTief
        val fall = monthlyDecline(d)?.let { it < ZIELE_ALT_RUECKGANG } == true
        return unterTief || fall
    }

    // Dividend from a single number: per share of the last 12 months in the price's currency; yield from it and the price, payout ratio from it
    // and the EPS (both in the same currency), otherwise the source's values. laufend: sum of the current year to date.
    internal class DivAnzeige(
        val waehrung: String, val faktor: Double, val jeAktie: Double?, val rendite: Double?, val quote: Double?, val laufend: Pair<Int, Double>?, val sprung: Boolean,
    )

    internal fun dividendDisplay(d: ExportDaten): DivAnzeige? {
        val v = d.dividende ?: return null
        val (dw, faktor) = dividendConversion(d)
        val je = v.jeAktieEuro?.let { it * faktor }
        val kurs = d.kurs?.takeIf { it > 0.0 && d.waehrung == dw }
        val rendite = if (je != null && kurs != null) je / kurs * 100.0 else v.rendite
        val epsW = d.jahreWaehrung.ifBlank { d.waehrung }
        val eps = d.multiplikatoren?.gewinnJeAktie?.takeIf { it > 0.0 && epsW == dw }
        val quote = if (je != null && eps != null) je / eps * 100.0 else v.quote
        val letztes = v.jahre.lastOrNull()?.second?.times(faktor)
        val sprung = je != null && letztes != null && letztes > 0.0 && je > 2.5 * letztes
        return DivAnzeige(dw, faktor, je, rendite, quote, v.laufend, sprung)
    }

    // decimal places of a dividend per share: small amounts with three
    internal fun dividendDecimals(v: Double): Int = if (kotlin.math.abs(v) < 0.1) 3 else 2

    // euro value and exchange rate: only if the trading currency is not the euro and the app's price supplies an exchange rate
    internal fun showsEuro(d: ExportDaten): Boolean = d.kurs != null && d.waehrung.isNotBlank() && d.waehrung != "EUR" && d.eurJeEinheit > 0.0 && d.eurJeEinheit.isFinite()

    internal fun euroValueText(d: ExportDaten, v: Double, de: Boolean): String? =
        if (d.waehrung.isNotBlank() && d.waehrung != "EUR" && d.eurJeEinheit > 0.0 && d.eurJeEinheit.isFinite()) "≈ " + ExportFormat.priceFor(v * d.eurJeEinheit, de) + " EUR" else null

    internal fun fxText(d: ExportDaten, de: Boolean): String = t(de, "fx.kurs", d.waehrung, ExportFormat.numberFrom(d.eurJeEinheit, if (d.eurJeEinheit >= 10.0) 2 else 4, de))

    // fiscal years from which the past earnings growth is computed (first and last with net income)
    internal fun pastYears(d: ExportDaten): Pair<String, String>? {
        d.wachstum?.let { w -> return if (w.von != null && w.bis != null) w.von to w.bis else null }
        val j = d.jahre.filter { it.nettogewinn != null }
        return if (j.size >= 2) j.first().ende.take(4) to j.last().ende.take(4) else null
    }

    // margins of a model below -100 % (price more than twice as high as the model value) are shown in plain words
    internal fun marginText(marge: Double, de: Boolean): String = if (marge < -100.0) t(de, "modelle.margeUeber100") else ExportFormat.smartPercent(marge, de, true)

    // [0.84] English names of world regions and collective items (German, English)
    private val REGIONEN = mapOf(
        "other countries" to ("Übrige Länder" to "Other countries"), "other" to ("Übrige" to "Other"), "rest of world" to ("Übrige Welt" to "Rest of world"),
        "all other countries" to ("Übrige Länder" to "Other countries"), "united states" to ("USA" to "United States"), "uk" to ("Vereinigtes Königreich" to "United Kingdom"),
        "americas" to ("Amerika" to "Americas"), "europe" to ("Europa" to "Europe"), "greater china" to ("Greater China" to "Greater China"), "japan" to ("Japan" to "Japan"),
        "rest of asia pacific" to ("Übriges Asien-Pazifik" to "Rest of Asia Pacific"), "asia pacific" to ("Asien-Pazifik" to "Asia Pacific"), "north america" to ("Nordamerika" to "North America"),
        "latin america" to ("Lateinamerika" to "Latin America"), "middle east" to ("Naher Osten" to "Middle East"), "africa" to ("Afrika" to "Africa"), "asia" to ("Asien" to "Asia"),
        "emea" to ("Europa, Naher Osten, Afrika" to "EMEA"), "international" to ("International" to "International"), "all other" to ("Übrige" to "All other"),
        "products" to ("Produkte" to "Products"), "services" to ("Dienstleistungen" to "Services"), "corporate and other" to ("Konzern und Übrige" to "Corporate and other"),
        "eliminations" to ("Konsolidierung" to "Eliminations"),
    )
    private val WELTREGIONEN = setOf("americas", "europe", "greater china", "japan", "rest of asia pacific", "asia pacific", "north america", "latin america", "middle east", "africa", "asia", "emea", "international", "rest of world", "other countries", "all other countries", "united states")

    // if the segments are world regions (Apple: America, Europe, Greater China ...), "Geschaeftsbereich" does not fit
    internal fun areSegmentsRegions(namen: List<String>): Boolean =
        namen.size >= 2 && namen.count { it.trim().lowercase().removeSuffix(" segment").removeSuffix(" reportable segment").trim() in WELTREGIONEN } * 2 > namen.size

    // region name written out: country codes (TW) and English collective terms
    internal fun regionName(roh: String, de: Boolean): String {
        val n = roh.trim()
        // [0.84] segments often read "Americas Segment": the word Segment is dropped for matching
        val schluessel = n.lowercase().removeSuffix(" segment").removeSuffix(" reportable segment").trim()
        REGIONEN[schluessel]?.let { return if (de) it.first else it.second }
        if (n.length == 2 && n.all { it in 'A'..'Z' }) {
            val name = java.util.Locale("", n).getDisplayCountry(if (de) java.util.Locale.GERMAN else java.util.Locale.ENGLISH)
            if (name.isNotBlank() && name != n) return name
        }
        return n
    }

    // insiders: persons and filings counted separately, plus the largest sum of one selling person as text (empty without amount)
    internal class InsiderZahlen(val meldungenKauf: Int, val meldungenVerkauf: Int, val personenKauf: Int, val personenVerkauf: Int, val groessterVerkauf: String)

    // grouping key of an insider row: for anonymized related persons the key pk, otherwise the cleaned name
    internal fun insiderPersonKey(z: ExportDaten.InsiderZeile): String =
        if (z.pk.isNotBlank()) "~pk#" + z.pk else z.person.lowercase().filter { it.isLetter() }.ifBlank { z.person.lowercase() }

    internal fun insiderCounts(d: ExportDaten, de: Boolean): InsiderZahlen {
        val k = d.insider.filter { it.kauf }
        val v = d.insider.filter { !it.kauf }
        val summen = v.filter { it.wert != null }.groupBy { insiderPersonKey(it) + "|" + it.waehrung }.map { (_, g) -> g.first().waehrung to g.sumOf { it.wert ?: 0.0 } }
        val gross = summen.maxByOrNull { it.second }
        return InsiderZahlen(k.size, v.size, k.map { insiderPersonKey(it) }.distinct().size, v.map { insiderPersonKey(it) }.distinct().size, gross?.let { ExportFormat.compacted(it.second, de) + " " + it.first }.orEmpty())
    }

    internal fun filingCountText(n: Int, de: Boolean): String = t(de, if (n == 1) "ins.meldung1" else "ins.meldungenN", n.toString())

    internal fun personCountText(n: Int, de: Boolean): String = t(de, if (n == 1) "ins.person1" else "ins.personenN", n.toString())

    // line with a lightly filled area; werte oldest first
    private fun lineChart(
        l: Leinwand, x: Float, y: Float, b: Float, h: Float, reihen: List<Pair<List<Double>, Int>>, mitFlaeche: Boolean,
        referenz: Double? = null, referenzText: String = "",
        achse: ((Double) -> String)? = null, zeiten: List<Long> = emptyList(), zone: java.time.ZoneId = java.time.ZoneOffset.UTC, de: Boolean = true,
    ): Pair<Double, Double>? {
        val alle = reihen.flatMap { it.first }.filter { it.isFinite() }
        if (alle.isEmpty()) return null
        var lo = alle.min()
        var hi = alle.max()
        if (hi - lo < 1e-9) { lo -= 1.0; hi += 1.0 }
        val pad = (hi - lo) * 0.06
        lo -= pad; hi += pad
        // [0.84] three guide lines with their value to the left of the chart (never over the data)
        if (achse != null) for (f in listOf(0.25, 0.5, 0.75)) {
            val ly = y + h - (f * h).toFloat()
            l.lineFor(x, ly, x + b, ly, ExportFarbe.GRAU_HELL, 0.4f, true)
            l.text(x - 3f, ly - 3f, achse(lo + (hi - lo) * f), 6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
        }
        // [0.84] month marks below the chart: a tick at the start of the month, the month name after it if there is room
        val ersteReihe = reihen.firstOrNull()?.first
        if (zeiten.size >= 2 && ersteReihe != null && zeiten.size == ersteReihe.size) {
            val monate = if (de) listOf("Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez") else listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
            var letzteBeschriftung = -100f
            for (i in 1 until zeiten.size) {
                val vor = java.time.Instant.ofEpochMilli(zeiten[i - 1]).atZone(zone).monthValue
                val jetzt = java.time.Instant.ofEpochMilli(zeiten[i]).atZone(zone).monthValue
                if (vor == jetzt) continue
                val px = x + b * i / (zeiten.size - 1).toFloat()
                l.lineFor(px, y + h, px, y + h + 2.5f, ExportFarbe.GRAU, 0.5f)
                if (px - letzteBeschriftung >= 26f && px + 16f <= x + b) {
                    l.text(px + 1.5f, y + h + 2f, monate[jetzt - 1], 6f, ExportFarbe.GRAU)
                    letzteBeschriftung = px
                }
            }
        }
        if (referenz != null && referenz > lo && referenz < hi) {
            val ry = y + h - (((referenz - lo) / (hi - lo)).toFloat() * h)
            l.lineFor(x, ry, x + b, ry, ExportFarbe.GRAU, 0.7f, true)
            if (referenzText.isNotEmpty()) l.text(x + 2f, ry - 7.5f, referenzText, 6f, ExportFarbe.GRAU)
        }
        for ((werte, farbe) in reihen) {
            val n = werte.size
            if (n < 2) continue
            val schritt = max(1, n / 150)
            val idx = ArrayList<Int>()
            var i = 0
            while (i < n) { idx += i; i += schritt }
            if (idx.last() != n - 1) idx += n - 1
            val pts = ArrayList<Float>()
            for (k in idx) {
                pts += x + b * k / (n - 1).toFloat()
                pts += y + h - (((werte[k] - lo) / (hi - lo)).toFloat() * h)
            }
            if (mitFlaeche) {
                val flaeche = ArrayList<Float>(pts)
                flaeche += x + b; flaeche += y + h; flaeche += x; flaeche += y + h
                l.pathFor(flaeche, true, ExportFarbe.BLAU_HELL, null)
            }
            l.pathFor(pts, false, null, farbe, 1.1f)
            l.drawDisc(pts[pts.size - 2], pts[pts.size - 1], 2.2f, farbe)
        }
        return lo to hi
    }

    private fun sentenceOrRate(l: Leinwand, x: Float, y: Float, b: Float, label: String, wert: String, wertFarbe: Int = ExportFarbe.TEXT, groesse: Float = 8.3f): Float {
        l.text(x, y, label, groesse, ExportFarbe.GRAU)
        l.text(x + b, y, wert, groesse, wertFarbe, true, SeitenAusrichtung.RECHTS)
        return groesse * 1.45f
    }

    private fun cardHeading(l: Leinwand, b: Float, titel: String): Float {
        l.text(0f, 0f, titel, 9.5f, ExportFarbe.TEXT, true)
        return 16f
    }

    // ------------------------------------------------------------ Scale and quality

    internal class Waage(val summe: Double, val verbindlichkeiten: Double, val umlauf: Double?, val kurzfristig: Double?, val ende: String = "") {
        val fremd: Double get() = (verbindlichkeiten / summe).coerceIn(0.0, 1.0)
        val eigen: Double get() = 1.0 - fremd
    }

    internal fun balanceScale(d: ExportDaten): Waage? {
        val j = d.jahre.lastOrNull { (it.bilanzsumme ?: 0.0) > 0.0 && (it.verbindlichkeiten ?: it.gesamtschulden) != null }
        if (j != null) {
            val schulden = (j.verbindlichkeiten ?: j.gesamtschulden ?: 0.0).coerceAtLeast(0.0)
            return Waage(j.bilanzsumme ?: 0.0, schulden, j.umlaufvermoegen, j.kurzfristSchulden, displayYearEnd(d.letztesJahrEnde, j.ende))
        }
        val p = d.bilanzProfil ?: return null
        return if (p.first > 0.0 && p.second >= 0.0) Waage(p.first, p.second, null, null) else null
    }

    // top row: total assets as 100 %; below it the pans (assets left, capital right) and the legend with shares of total assets
    private fun drawScale(l: Leinwand, x: Float, y0: Float, w: Waage, b: Float, de: Boolean, waehrung: String = "", finanz: Boolean = false): Float {
        val summeText = ExportFormat.compacted(w.summe, de) + (if (waehrung.isBlank()) "" else " $waehrung")
        // [0.83] the balance sheet date is shown with it (end of the fiscal year of the annual table)
        l.text(x, y0, if (w.ende.length >= 10) t(de, "waage.summeStand", summeText, ExportFormat.iso(w.ende, de)) else t(de, "waage.summe", summeText), 7.6f, ExportFarbe.GRAU)
        val y = y0 + 13f
        val hoehe = 62f
        val breite = 34f
        val links = x + 6f
        val rechts = x + 6f + breite + 20f
        val grund = y + hoehe
        // left pan: assets, current assets at the bottom
        val umlaufAnteil = w.umlauf?.let { (it / w.summe).coerceIn(0.0, 1.0) }
        if (umlaufAnteil != null) {
            val hu = (hoehe * umlaufAnteil).toFloat()
            l.drawBox(links, y, breite, hoehe - hu, ExportFarbe.BLAU)
            l.drawBox(links, y + hoehe - hu, breite, hu, 0x8FB3F0)
        } else l.drawBox(links, y, breite, hoehe, ExportFarbe.BLAU)
        // right pan: equity at the bottom, liabilities on top
        val hf = (hoehe * w.fremd).toFloat()
        // banks and insurers: liabilities are the business (insurance contracts), gray instead of red, without a split by maturity
        val kurzAnteil = if (finanz) null else w.kurzfristig?.let { (it / w.summe).coerceIn(0.0, w.fremd) }
        val fremdFarbe = if (finanz) ExportFarbe.GRAU else ExportFarbe.ROT
        if (kurzAnteil != null && kurzAnteil > 0.0) {
            val hk = (hoehe * kurzAnteil).toFloat()
            l.drawBox(rechts, y, breite, hf - hk, ExportFarbe.ROT)
            l.drawBox(rechts, y + hf - hk, breite, hk, ExportFarbe.AMBER)
        } else l.drawBox(rechts, y, breite, hf, fremdFarbe)
        l.drawBox(rechts, y + hf, breite, hoehe - hf, ExportFarbe.GRUEN)
        // beam and pivot
        l.lineFor(x, grund + 1.5f, rechts + breite + 6f, grund + 1.5f, ExportFarbe.TEXT, 1.6f)
        val mitte = (x + rechts + breite + 6f) / 2f
        l.pathFor(listOf(mitte - 6f, grund + 12f, mitte + 6f, grund + 12f, mitte, grund + 2f), true, ExportFarbe.TEXT)
        l.text(links + breite / 2f, grund + 14f, t(de, "waage.vermoegen"), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        l.text(rechts + breite / 2f, grund + 14f, t(de, "waage.kapital"), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        // legend to the right of the scale: capital (equity, debt) and assets, the shares each add up to 100 %
        val lx = rechts + breite + 12f
        val textB = (x + b - (lx + 10f)).coerceAtLeast(60f)
        var ly = y + 1f
        fun zeile(farbe: Int, text: String) {
            l.drawBox(lx, ly + 1.5f, 6f, 6f, farbe)
            val zh = l.drawParagraph(lx + 10f, ly, textB, text, 7.0f)
            ly += max(11.4f, zh + 2.2f)
        }
        val lang = (w.fremd - (kurzAnteil ?: 0.0)).coerceAtLeast(0.0)
        if (kurzAnteil != null && kurzAnteil > 0.0) {
            val p = wholePercentages(listOf(w.eigen, kurzAnteil, lang))
            zeile(ExportFarbe.GRUEN, t(de, "waage.eigen", ExportFormat.percentOf(p[0].toDouble(), 0, de)))
            zeile(ExportFarbe.AMBER, t(de, "waage.kurz", ExportFormat.percentOf(p[1].toDouble(), 0, de)))
            zeile(ExportFarbe.ROT, t(de, "waage.lang", ExportFormat.percentOf(p[2].toDouble(), 0, de)))
        } else {
            val p = wholePercentages(listOf(w.eigen, w.fremd))
            zeile(ExportFarbe.GRUEN, t(de, "waage.eigen", ExportFormat.percentOf(p[0].toDouble(), 0, de)))
            zeile(fremdFarbe, t(de, "waage.fremd", ExportFormat.percentOf(p[1].toDouble(), 0, de)))
        }
        if (umlaufAnteil != null) {
            val p = wholePercentages(listOf(umlaufAnteil, 1.0 - umlaufAnteil))
            zeile(0x8FB3F0, t(de, "waage.umlauf", ExportFormat.percentOf(p[0].toDouble(), 0, de)))
            zeile(ExportFarbe.BLAU, t(de, "waage.uebrig", ExportFormat.percentOf(p[1].toDouble(), 0, de)))
        }
        return max(13f + hoehe + 24f, ly - y0 + 2f)
    }

    private fun zoneLabel(z: Qualitaet.Zone, de: Boolean) = t(de, "altman." + z.name)

    private fun zoneColor(z: Qualitaet.Zone) = when (z) {
        Qualitaet.Zone.SICHER -> ExportFarbe.GRUEN
        Qualitaet.Zone.GRAU -> ExportFarbe.AMBER
        Qualitaet.Zone.GEFAEHRDET -> ExportFarbe.ROT
    }

    private fun checkColor(e: Boolean?) = when (e) { true -> ExportFarbe.GRUEN; false -> ExportFarbe.ROT; null -> ExportFarbe.GRAU_HELL }
    // color of the rating (by margin of safety and scale)
    private fun verdictColor(stufe: Bewertungsmodelle.Einstufung?) = when (stufe) {
        Bewertungsmodelle.Einstufung.KAUFEN -> ExportFarbe.GRUEN
        Bewertungsmodelle.Einstufung.VERKAUFEN -> ExportFarbe.ROT
        else -> ExportFarbe.TEXT
    }

    // ------------------------------------------------------------ Cards of the short overview

    // quellen: IDs of the sources this card names (see sourceIds); name: for the note on what did not fit on the page
    private class Karte(val name: String, val quellen: List<String>, val zeichne: (Leinwand, Float) -> Float)

    private fun noteFor(l: Leinwand, y: Float, b: Float, text: String, groesse: Float = 7.2f): Float =
        l.drawParagraph(0f, y, b, text, groesse, ExportFarbe.NOTIZ) + 2f

    private val LAND_QUELLEN = listOf("land:worldbank", "land:ucdp", "land:opensanctions", "land:sanktionen", "land:reise")

    // whole percentages that add up to 100 (largest remainder first)
    internal fun wholePercentages(anteile: List<Double>): List<Int> {
        val roh = anteile.map { it.coerceIn(0.0, 1.0) * 100.0 }
        val unten = roh.map { kotlin.math.floor(it).toInt() }.toMutableList()
        var fehlt = (kotlin.math.round(roh.sum()).toInt() - unten.sum()).coerceAtLeast(0)
        for (i in roh.indices.sortedByDescending { roh[it] - unten[it] }) { if (fehlt <= 0) break; unten[i]++; fehlt-- }
        return unten
    }

    // Verdict box. kompakt (short overview): without rating and note, both are at the top in the box "Auf einen Blick"; otherwise with
    // a sentence giving the reason and the note directly below. Returns the height.
    private fun drawVerdict(l: Leinwand, x: Float, y0: Float, b: Float, u: ExportDaten.Urteil, d: ExportDaten, de: Boolean, kompakt: Boolean = false, knapp: Boolean = false): Float {
        var y = y0
        l.text(x, y, t(de, "urteil.titel"), 9.5f, ExportFarbe.TEXT, true)
        if (!kompakt && u.einstufung.isNotBlank()) l.text(x + b, y, ratingDisplay(d, de), 12f, ratingColor(d), true, SeitenAusrichtung.RECHTS)
        y += 17f
        // knapp (report, when the short version already shows the box): no repetition of the numbers from page 1
        if (!knapp) {
            if (u.spanne.isNotBlank()) y += sentenceOrRate(l, x, y, b, t(de, "urteil.spanne"), u.spanne)
            if (u.spanneAlle.isNotBlank()) y += sentenceOrRate(l, x, y, b, t(de, "urteil.alle", u.anzahl.toString()), u.spanneAlle)
            u.kursziel?.takeIf { it > 0 }?.let { y += sentenceOrRate(l, x, y, b, t(de, "urteil.kursziel"), ExportFormat.priceFor(it, de) + " " + u.waehrung.ifBlank { d.waehrung }) }
            u.sicherheitsmarge?.let {
                y += sentenceOrRate(l, x, y, b, t(de, "urteil.marge"), ExportFormat.smartShare(it, de, true), signColor(it))
                y += l.drawParagraph(x, y, b, t(de, "urteil.margeHinweis"), 7.2f, ExportFarbe.NOTIZ) + 2f
            }
            // for Uneinheitlich it also says Uneinheitlich here, not the assessment of the median
            val ordnung = if (isInconsistent(d)) t(de, "urteil.uneinheitlich") else u.einordnung
            if (ordnung.isNotBlank()) y += sentenceOrRate(l, x, y, b, t(de, "urteil.einordnung"), ordnung)
        }
        if (u.warnung.isNotBlank() && !isInconsistent(d)) y += l.drawParagraph(x, y, b, u.warnung, 7.6f, ExportFarbe.AMBER, true) + 2f
        if (kompakt) return y - y0 + 2f
        reasonDisplay(d, de).takeIf { it.isNotBlank() }?.let { g -> y += l.drawParagraph(x, y, b, g, 8.2f) + 2f }
        val grenze = if (isInconsistent(d)) t(de, "urteil.grenzeUneinheitlich") else u.grenzeKurz
        if (grenze.isNotBlank()) y += l.drawParagraph(x, y, b, grenze, 8.2f, ExportFarbe.TEXT, true) + 2f
        if (u.methode.isNotBlank() && !knapp) y += l.drawParagraph(x, y, b, t(de, "urteil.methode", u.methode), 7.4f, ExportFarbe.NOTIZ) + 2f
        l.text(x, y, t(de, "urteil.hinweis"), 8.6f, ExportFarbe.ROT, true)
        return y + 12f - y0
    }

    // lowest, middle and highest model value; without numbers the first three
    private fun modelSelection(m: List<ExportDaten.ModellZeile>): List<ExportDaten.ModellZeile> {
        val mitZahl = m.filter { it.zahl != null }.sortedBy { it.zahl }
        if (mitZahl.size < m.size || mitZahl.size <= 3) return m.take(3)
        val median = mitZahl[mitZahl.size / 2].zahl ?: 0.0
        val mitte = mitZahl.drop(1).dropLast(1).minByOrNull { abs((it.zahl ?: 0.0) - median) }
        return listOfNotNull(mitZahl.first(), mitte, mitZahl.last()).distinct()
    }

    // conversion of the dividend (reported in euros) into the stock's trading currency, if the price is known: currency and factor
    private fun dividendConversion(d: ExportDaten): Pair<String, Double> =
        if (d.eurJeEinheit > 0.0 && d.waehrung.isNotBlank() && d.waehrung != "EUR") d.waehrung to (1.0 / d.eurJeEinheit) else "EUR" to 1.0

    // dividend growth: if both figures are equal, only the one with the clear period is shown
    private fun growthRows(v: DividendenUeberblick.Werte): List<Pair<String, Double>> {
        val a = v.wachstum
        val c = v.wachstum5
        return if (a != null && c != null && abs(a - c) < 0.05) listOf("div.wachstum5" to c)
        else listOfNotNull(a?.let { "div.wachstum" to it }, c?.let { "div.wachstum5" to it })
    }

    // deductions of the country risk per group; groups without deduction are listed with 0 if mitNull is set
    private val LAND_GRUPPEN = listOf(
        "GR_SANKTIONEN" to listOf("SANKTIONEN_EU", "SANKTIONEN_US", "REGISTER"), "GR_KONFLIKT" to listOf("KONFLIKT", "KRIEG"),
        "GR_REISE" to listOf("REISE"), "GR_STRUKTUR" to listOf("STRUKTUR"),
    )

    private fun countryDeductions(lr: ExportDaten.LandDaten, mitNull: Boolean): List<Pair<String, Double>> {
        val aus = ArrayList<Pair<String, Double>>()
        for ((gruppe, keys) in LAND_GRUPPEN) {
            val da = lr.bausteine.filter { it.first in keys }
            if (da.isEmpty()) { if (mitNull) aus += gruppe to 0.0 } else aus += da
        }
        aus += lr.bausteine.filter { it.first != "BASIS" && LAND_GRUPPEN.none { g -> it.first in g.second } }
        return aus
    }

    // valuation metrics that are missing although others exist (short label, identical in both languages)
    private fun missingMetrics(m: ExportDaten.Multiplikatoren, de: Boolean): List<String> {
        val aus = ArrayList<String>()
        if (m.kgv == null && (m.gewinnJeAktie ?: 0.0) >= 0.0) aus += "KGV"
        if (m.kgvErwartet == null && m.kgvErwartetAus == null) aus += if (de) "KGV erwartet" else "forward P/E"
        if (m.kbv == null) aus += if (de) "KBV" else "P/B"
        if (m.kuv == null) aus += if (de) "KUV" else "P/S"
        if (m.evEbitda == null) aus += "EV/EBITDA"
        return aus
    }

    // "38 in 18 Ländern"; for subsidiaries without a country with their number, so that the countries (and the org chart) can be checked
    private fun subsidiariesText(k: ExportDaten.KonzernDaten, t: (String, Array<String>) -> String): String = when {
        k.laender > 0 && k.ohneLand > 0 -> t(if (k.laender == 1) "konzern.ohneLand1" else "konzern.ohneLand", arrayOf(k.toechter.toString(), k.laender.toString(), k.ohneLand.toString()))
        k.laender > 0 -> t(if (k.laender == 1) "konzern.inLand1" else "konzern.inLaendern", arrayOf(k.toechter.toString(), k.laender.toString()))
        else -> k.toechter.toString()
    }

    private fun exportCards(d: ExportDaten, de: Boolean): List<Karte> {
        val aus = ArrayList<Karte>()
        val jw = d.jahreWaehrung.ifBlank { d.waehrung }
        if (d.kennzahlen.isNotEmpty()) aus += Karte(d.kennzahlenTitel, emptyList()) { l, b ->
            var y = cardHeading(l, b, d.kennzahlenTitel)
            d.kennzahlen.forEach { (k, v) -> y += sentenceOrRate(l, 0f, y, b, k, v) }
            d.kennzahlenHinweise.forEach { y += noteFor(l, y, b, it) }
            y
        }
        for (liste in d.balkenListen.filter { it.zeilen.isNotEmpty() }) aus += Karte(liste.titel, emptyList()) { l, b ->
            var y = cardHeading(l, b, liste.titel)
            val gross = liste.zeilen.maxOf { it.second }.coerceAtLeast(1e-9)
            for ((name, anteil) in liste.zeilen) {
                val wert = ExportFormat.shareOf(anteil, 1, de)
                val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(name), 8.2f, false, b - ExportSchrift.breadthOf(wert, 8.2f, true) - 10f)
                zeilen.forEachIndexed { i, s -> l.text(0f, y + i * 10.6f, s, 8.2f) }
                l.text(b, y, wert, 8.2f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                y += max(1, zeilen.size) * 10.6f + 1f
                l.drawBox(0f, y, b, 3.5f, ExportFarbe.GRAU_HELL, radius = 1.7f)
                l.drawBox(0f, y, max(2f, (anteil / gross * b).toFloat()), 3.5f, ExportFarbe.BLAU, radius = 1.7f)
                y += 7.5f
            }
            if (liste.hinweis.isNotBlank()) y += noteFor(l, y, b, liste.hinweis)
            y
        }
        d.urteil?.let { u -> aus += Karte(t(de, "urteil.titel"), listOf("modelle")) { l, b -> drawVerdict(l, 0f, 0f, b, u, d, de, true) } }
        balanceScale(d)?.let { w ->
            aus += Karte(t(de, "card.waage"), emptyList()) { l, b ->
                var y = cardHeading(l, b, t(de, "card.waage"))
                y += drawScale(l, 0f, y + 4f, w, b, de, jw, Qualitaet.isExcludedByTemplate(d.sektor, d.branche)) + 4f
                if (d.waehrung.isNotBlank() && jw != d.waehrung) y += noteFor(l, y, b, t(de, "kurz.waehrungHinweis", jw, d.waehrung))
                y
            }
        }
        if (d.piotroski != null || d.altman != null) aus += Karte(t(de, "card.quali"), emptyList()) { l, b ->
            var y = cardHeading(l, b, t(de, "card.quali"))
            d.piotroski?.let { p ->
                y += sentenceOrRate(l, 0f, y, b, t(de, "quali.piotroski"), t(de, "quali.von", p.score.toString(), p.pruefungen.size.toString()), ExportFarbe.TEXT)
                p.pruefungen.forEachIndexed { i, pr -> l.drawBox(i * 16.5f, y + 2f, 13f, 13f, checkColor(pr.erfuellt), radius = 2f) }
                y += 22f
            }
            d.altman?.let { a ->
                l.text(0f, y, t(de, "quali.altman"), 8.3f, ExportFarbe.GRAU)
                l.text(b, y, ExportFormat.numberFrom(a.z, 2, de) + ", " + zoneLabel(a.zone, de), 8.3f, zoneColor(a.zone), true, SeitenAusrichtung.RECHTS)
                y += 13f
            }
            y
        }
        val mult = d.multiplikatoren?.takeIf { !it.leer }
        val auswahl = modelSelection(d.modelle)
        val bewQuellen = buildList {
            if (auswahl.isNotEmpty()) add("modelle")
            if (mult?.brancheKgv != null && mult.brancheDamodaran) add("damodaran")
        }
        if (mult != null || auswahl.isNotEmpty()) aus += Karte(t(de, "card.bew"), bewQuellen) { l, b ->
            var y = cardHeading(l, b, t(de, "card.bew"))
            fun multiplyBy(v: Double?) = v?.takeIf { it.isFinite() }?.let { ExportFormat.numberFrom(it, 1, de) + "×" }
            if (mult != null) {
                multiplyBy(mult.kgv)?.let { y += sentenceOrRate(l, 0f, y, b, t(de, "bew.kgv"), it) }
                if (mult.kgv == null && (mult.gewinnJeAktie ?: 0.0) < 0.0) y += noteFor(l, y, b, t(de, "bew.keinKgv"))
                multiplyBy(mult.kgvErwartet)?.let { y += sentenceOrRate(l, 0f, y, b, t(de, if (mult.kgvErwartetGeschaetzt) "bew.kgvErwGeschaetzt" else "bew.kgvErw"), it) }
                mult.kgvErwartetAus?.let { y += noteFor(l, y, b, t(de, "bew.erwartetAus", ExportFormat.numberFrom(it, 1, de))) }
                multiplyBy(mult.kbv)?.let { y += sentenceOrRate(l, 0f, y, b, t(de, "bew.kbv"), it) }
                multiplyBy(mult.kuv)?.let { y += sentenceOrRate(l, 0f, y, b, t(de, "bew.kuv"), it) }
                multiplyBy(mult.evEbitda)?.let { y += sentenceOrRate(l, 0f, y, b, t(de, "bew.evEbitda"), it) }
                pricedInGrowth(d)?.let { (e, _) ->
                    y += sentenceOrRate(l, 0f, y, b, t(de, "bew.dcf"), ExportFormat.percentOf(e.wachstum, 1, de) + t(de, "bew.paSuffix"))
                    // the priced-in growth stands next to the past one, otherwise the number alone says nothing
                    pastGrowthValue(d)?.let { g ->
                        // the period is in the label (short enough for the card), otherwise the label without years
                        val wertText = ExportFormat.percentOf(g, 1, de, true) + t(de, "bew.paSuffix")
                        val mitJahren = pastYears(d)?.let { (von, bis) -> t(de, "bew.bisherJahre", von, bis) }
                        val bez = if (mitJahren != null && ExportSchrift.breadthOf(ExportSchrift.tidyUp(mitJahren), 8.3f) + ExportSchrift.breadthOf(ExportSchrift.tidyUp(wertText), 8.3f, true) + 8f <= b) mitJahren else t(de, "bew.bisher")
                        y += sentenceOrRate(l, 0f, y, b, bez, wertText, if (g > 30.0) ExportFarbe.TEXT else signColor(g))
                    }
                }
            }
            if (mult != null) {
                val fehlen = missingMetrics(mult, de)
                if (fehlen.isNotEmpty()) y += noteFor(l, y, b, t(de, "bew.nichtDa", fehlen.joinToString(", ")))
            }
            // [0.84] model values as their own section: divider, heading, values, short note below (request 29.11.)
            if (auswahl.isNotEmpty()) {
                if (mult != null) { y += 3f; l.lineFor(0f, y, b, y, ExportFarbe.LINIE); y += 7f }
                l.text(0f, y, t(de, "bew.modelleTitel"), 8.3f, ExportFarbe.TEXT, true)
                y += 8.3f * 1.45f
                auswahl.forEach { mz -> y += sentenceOrRate(l, 0f, y, b, mz.modell, mz.wert) }
                y += 2f
                y += noteFor(l, y, b, if (auswahl.size >= d.modelle.size) allModelsText(d.modelle.size, de) else t(de, "urteil.modelle3", auswahl.size.toString(), d.modelle.size.toString()))
            }
            y
        }
        d.analysten?.let { a ->
            aus += Karte(t(de, "card.analysten"), emptyList()) { l, b -> drawAnalystCard(l, b, a, d, de) }
        }
        d.dividende?.takeIf { it.rendite != null || it.jeAktieEuro != null }?.let { v ->
            aus += Karte(t(de, "card.div"), emptyList()) { l, b ->
                var y = cardHeading(l, b, t(de, "card.div"))
                val a = dividendDisplay(d)!!
                val dw = a.waehrung
                a.rendite?.let { y += sentenceOrRate(l, 0f, y, b, t(de, "div.rendite"), ExportFormat.percentOf(it, 2, de)) }
                a.jeAktie?.let { y += sentenceOrRate(l, 0f, y, b, t(de, "div.jeAktie"), ExportFormat.numberFrom(it, dividendDecimals(it), de) + " " + dw) }
                a.quote?.let { y += sentenceOrRate(l, 0f, y, b, t(de, "div.quote"), ExportFormat.percentOf(it, if (it < 10.0) 1 else 0, de)) }
                growthRows(v).forEach { (k, w) -> y += sentenceOrRate(l, 0f, y, b, t(de, k), ExportFormat.percentOf(w, 1, de, true) + t(de, "bew.paSuffix"), signColor(w)) }
                if (v.jahre.size >= 2) {
                    y += 3f
                    y += noteFor(l, y, b, t(de, "div.jahre", dw) + (if (a.laufend != null) ", " + t(de, "div.laufendKurz") else ""))
                    y += yearlyBars(l, 0f, y, b, 38f, v.jahre.takeLast(if (a.laufend != null) 7 else 8), de, a.faktor, a.laufend)
                }
                y
            }
        }
        d.landRisiko?.let { lr ->
            aus += Karte(t(de, "card.land"), LAND_QUELLEN) { l, b -> drawCountryCard(l, b, lr, de) }
        }
        if (d.insider.isNotEmpty() || d.halter.isNotEmpty()) aus += Karte(t(de, "card.insider"), d.insiderQuellen) { l, b -> drawInsiderCard(l, b, d, de) }
        d.konzern?.takeIf { it.mutter.isNotBlank() || it.leitung.isNotEmpty() || it.toechter > 0 }?.let { k ->
            aus += Karte(t(de, "card.konzern"), listOf("gleif", "wikipedia", "sec")) { l, b ->
                var y = cardHeading(l, b, t(de, "card.konzern"))
                if (d.land.isNotBlank()) y += sentenceOrRate(l, 0f, y, b, t(de, "geschaeft.land"), d.land)
                if (k.mutter.isNotBlank()) y += drawShortLine(l, y, b, t(de, "konzern.mutter"), k.mutter)
                k.leitung.take(2).forEach { (n, r) -> y += drawShortLine(l, y, b, r, n) }
                if (d.fuehrungswechsel.isNotBlank()) y += noteFor(l, y, b, t(de, "konzern.wechselKurz"))
                if (d.mitarbeiter > 0) y += sentenceOrRate(l, 0f, y, b, t(de, "geschaeft.mitarbeiter"), ExportFormat.numberFrom(d.mitarbeiter.toDouble(), 0, de))
                if (k.toechter > 0) y += sentenceOrRate(l, 0f, y, b, t(de, "konzern.toechter"), subsidiariesText(k) { key, w -> t(de, key, *w) })
                y
            }
        }
        return aus
    }

    // label left, name right; long labels (e.g. English SEC titles) wrap on the left so nothing runs into the names
    internal fun drawShortLine(l: Leinwand, y: Float, b: Float, label: String, wert: String, groesse: Float = 8.3f): Float {
        val cleanLabel = ExportSchrift.tidyUp(label)
        val cleanWert = ExportSchrift.tidyUp(wert)
        val zeileH = groesse * 1.3f
        val lb = ExportSchrift.breadthOf(cleanLabel, groesse)
        val platz = b - lb - 8f
        if (platz > 0f) {
            val wz = ExportSchrift.wrapText(cleanWert, groesse, true, platz)
            if (wz.all { ExportSchrift.breadthOf(it, groesse, true) <= platz }) {
                l.text(0f, y, label, groesse, ExportFarbe.GRAU)
                wz.forEachIndexed { i, s -> l.text(b, y + i * zeileH, s, groesse, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS) }
                return max(1, wz.size) * zeileH + groesse * 0.15f
            }
        }
        val wb = ExportSchrift.breadthOf(cleanWert, groesse, true)
        val wertSpalte = min(wb, b * 0.48f).coerceAtLeast(40f)
        val labelSpalte = (b - wertSpalte - 8f).coerceAtLeast(40f)
        val lz = ExportSchrift.wrapText(cleanLabel, groesse, false, labelSpalte)
        val wz = ExportSchrift.wrapText(cleanWert, groesse, true, wertSpalte)
        val maxL = lz.maxOfOrNull { ExportSchrift.breadthOf(it, groesse, false) } ?: 0f
        val maxW = wz.maxOfOrNull { ExportSchrift.breadthOf(it, groesse, true) } ?: 0f
        if (maxL + 8f + maxW <= b) {
            lz.forEachIndexed { i, s -> l.text(0f, y + i * zeileH, s, groesse, ExportFarbe.GRAU) }
            wz.forEachIndexed { i, s -> l.text(b, y + i * zeileH, s, groesse, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS) }
            return max(1, max(lz.size, wz.size)) * zeileH + groesse * 0.15f
        }
        val lzVoll = ExportSchrift.wrapText(cleanLabel, groesse, false, b)
        val wzVoll = ExportSchrift.wrapText(cleanWert, groesse, true, b)
        lzVoll.forEachIndexed { i, s -> l.text(0f, y + i * zeileH, s, groesse, ExportFarbe.GRAU) }
        val wy = y + max(1, lzVoll.size) * zeileH
        wzVoll.forEachIndexed { i, s -> l.text(b, wy + i * zeileH, s, groesse, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS) }
        return (max(1, lzVoll.size) + max(1, wzVoll.size)) * zeileH + groesse * 0.15f
    }

    private fun drawAnalystCard(l: Leinwand, b: Float, a: ExportDaten.Analysten, d: ExportDaten, de: Boolean): Float {
        var y = cardHeading(l, b, t(de, "card.analysten"))
        // currency of the targets: the trading currency, or the named one if conversion was not possible
        val w = a.waehrung.ifBlank { d.waehrung }
        if (a.anzahl > 0) y += sentenceOrRate(l, 0f, y, b, t(de, "an.anzahl"), a.anzahl.toString())
        a.note?.takeIf { it in 1.0..5.0 }?.let { n ->
            y += sentenceOrRate(l, 0f, y, b, t(de, "an.note"), t(de, "an.noteWert", ExportFormat.numberFrom(n, 1, de)) + ", " + t(de, "an.wort." + gradeLevel(n)))
            // scale 1 to 5 with marker, the ends are labeled (1 is on the right)
            l.drawBox(0f, y + 5f, b, 5f, ExportFarbe.GRAU_HELL, radius = 2.5f)
            val x = ((5.0 - n) / 4.0 * b).toFloat()
            l.drawTriangle(x, y + 2.5f, 6f, false, ExportFarbe.BLAU)
            y += 12f
            l.text(0f, y, t(de, "an.skalaLinks"), 6.5f, ExportFarbe.GRAU)
            l.text(b, y, t(de, "an.skalaRechts"), 6.5f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            y += 10f
        }
        val tief = a.zielTief; val hoch = a.zielHoch; val mittel = a.zielMittel
        val kurs = d.kurs.takeIf { a.waehrung.isBlank() }
        if (mittel != null && mittel > 0) {
            val abstand = kurs?.takeIf { it > 0 }?.let { (mittel / it - 1.0) }
            // euro value of the target on the same line (if it fits next to the label); the exchange rate is at the top of the page, here only if no euro price is shown there
            val zielText = ExportFormat.priceFor(mittel, de) + " " + w
            val eur = if (a.waehrung.isBlank()) euroValueText(d, mittel, de) else null
            val mitEuro = eur?.let { "$zielText ($it)" }
            val passt = mitEuro != null && ExportSchrift.breadthOf(ExportSchrift.tidyUp(t(de, "an.ziel")), 8.3f) + ExportSchrift.breadthOf(ExportSchrift.tidyUp(mitEuro), 8.3f, true) + 8f <= b
            y += sentenceOrRate(l, 0f, y, b, t(de, "an.ziel"), if (passt) mitEuro!! else zielText)
            if (eur != null && d.aenderung == null) y += noteFor(l, y, b, fxText(d, de))
            if (abstand != null) y += sentenceOrRate(l, 0f, y, b, t(de, "an.abstand"), ExportFormat.shareOf(abstand, 1, de, true), signColor(abstand))
            if (areTargetsStale(d)) y += noteFor(l, y, b, t(de, "an.veraltet"))
            if (tief != null && hoch != null && hoch > tief) {
                val lo = min(tief, kurs ?: tief) * 0.97
                val hi = max(hoch, kurs ?: hoch) * 1.03
                fun px(v: Double) = ((v - lo) / (hi - lo) * b).toFloat()
                l.drawBox(0f, y + 3f, b, 4f, ExportFarbe.GRAU_HELL, radius = 2f)
                l.drawBox(px(tief), y + 3f, px(hoch) - px(tief), 4f, ExportFarbe.BLAU_HELL, ExportFarbe.BLAU, 2f, 0.5f)
                l.lineFor(px(mittel), y + 0f, px(mittel), y + 10f, ExportFarbe.BLAU, 1.4f)
                if (kurs != null && kurs > 0) l.lineFor(px(kurs), y - 1f, px(kurs), y + 11f, ExportFarbe.TEXT, 1.2f)
                y += 13f
                // range on one line so that no labels overlap
                y += sentenceOrRate(l, 0f, y, b, t(de, "an.spanne"), ExportFormat.priceFor(tief, de) + (if (de) " bis " else " to ") + ExportFormat.priceFor(hoch, de) + " " + w)
                l.text(0f, y, t(de, "an.legende", (kurs?.let { ExportFormat.priceFor(it, de) + " " + w } ?: "")), 6.8f, ExportFarbe.GRAU)
                y += 9f
            }
            if (kurs != null && kurs > 0 && tief != null && kurs < tief) y += noteFor(l, y, b, t(de, "an.unterTief"))
            if (kurs != null && kurs > 0 && hoch != null && kurs > hoch) y += noteFor(l, y, b, t(de, "an.ueberHoch"))
            if (a.anzahl in 1..4) y += noteFor(l, y, b, pluralText(de, "an.wenige", a.anzahl))
        }
        return y
    }

    // level 1 to 5 from the grade (1 = best): up to 1.5 Kaufen, up to 2.5 eher Kaufen, up to 3.5 Halten, up to 4.5 eher Verkaufen, otherwise Verkaufen
    private fun gradeLevel(n: Double): Int = if (n < 1.5) 1 else if (n < 2.5) 2 else if (n < 3.5) 3 else if (n < 4.5) 4 else 5

    private fun drawCountryCard(l: Leinwand, b: Float, lr: ExportDaten.LandDaten, de: Boolean): Float {
        var y = cardHeading(l, b, t(de, "card.land"))
        y += drawShortLine(l, y, b, t(de, "land.land"), lr.name)
        lr.punkte?.let { p ->
            y += sentenceOrRate(l, 0f, y, b, t(de, "land.punkte"), t(de, "land.punkteWert", ExportFormat.numberFrom(p, 0, de)), countryColor(p))
            y += drawCountryScale(l, 0f, y, b, p) + 3f
            lr.bausteine.firstOrNull { it.first == "BASIS" }?.let { (_, w) -> y += sentenceOrRate(l, 0f, y, b, t(de, "land.BASIS"), ExportFormat.numberFrom(w, 0, de), ExportFarbe.TEXT, 7.6f) }
            countryDeductions(lr, false).sortedBy { it.second }.take(3).forEach { (k, w) ->
                y += sentenceOrRate(l, 0f, y, b, t(de, "land.$k"), ExportFormat.numberFrom(w, 0, de), ExportFarbe.ROT, 7.6f)
            }
        }
        return y
    }

    private fun countryColor(p: Double) = if (p >= 60.0) ExportFarbe.GRUEN else if (p >= 40.0) ExportFarbe.AMBER else ExportFarbe.ROT

    // scale 0 to 100 in three sections with marker
    private fun drawCountryScale(l: Leinwand, x: Float, y: Float, b: Float, p: Double): Float {
        val dritte = b / 5f
        l.drawBox(x, y + 4f, dritte * 2f, 5f, 0xF0B4B4)
        l.drawBox(x + dritte * 2f, y + 4f, dritte, 5f, 0xF3D9A4)
        l.drawBox(x + dritte * 3f, y + 4f, dritte * 2f, 5f, 0xA9DDBF)
        l.drawTriangle(x + (p.coerceIn(0.0, 100.0) / 100.0 * b).toFloat(), y + 1.5f, 6f, false, ExportFarbe.TEXT)
        return 12f
    }

    private class InsiderSumme(val nK: Int, val nV: Int, val tK: String, val tV: String, val aK: Double, val aV: Double)

    // sums only if all amounts have the same currency; otherwise the filings are counted (bars) and the amount is shown as a dash
    private fun insiderTotal(d: ExportDaten, de: Boolean): InsiderSumme {
        val k = d.insider.filter { it.kauf }
        val v = d.insider.filter { !it.kauf }
        val waehrungen = d.insider.filter { it.wert != null }.map { it.waehrung }.distinct()
        val einheitlich = waehrungen.size == 1
        val sk = k.sumOf { it.wert ?: 0.0 }
        val sv = v.sumOf { it.wert ?: 0.0 }
        fun text(summe: Double) = if (einheitlich) ExportFormat.compacted(summe, de) + " " + waehrungen[0] else "–"
        val gross = max(sk, sv)
        val grossN = max(k.size, v.size).coerceAtLeast(1).toDouble()
        val aK = if (einheitlich && gross > 0.0) sk / gross else k.size / grossN
        val aV = if (einheitlich && gross > 0.0) sv / gross else v.size / grossN
        return InsiderSumme(k.size, v.size, text(sk), text(sv), aK, aV)
    }

    private fun drawInsiderCard(l: Leinwand, b: Float, d: ExportDaten, de: Boolean): Float {
        var y = cardHeading(l, b, t(de, "card.insider"))
        if (d.insider.isNotEmpty()) {
            val s = insiderTotal(d, de)
            val iz = insiderCounts(d, de)
            fun barFor(label: String, anzahl: Int, personen: Int, text: String, anteil: Double, farbe: Int, hoch: Boolean) {
                l.drawTriangle(4f, y + 5f, 6f, hoch, farbe)
                l.text(12f, y, t(de, label, filingCountText(anzahl, de), personCountText(personen, de)), 8.3f, ExportFarbe.GRAU)
                l.text(b, y, text, 8.3f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                y += 12f
                l.drawBox(0f, y, b, 4f, ExportFarbe.GRAU_HELL, radius = 2f)
                l.drawBox(0f, y, max(2f, (anteil * b).toFloat()), 4f, farbe, radius = 2f)
                y += 9f
            }
            barFor("ins.kaeufe", s.nK, iz.personenKauf, s.tK, s.aK, ExportFarbe.GRUEN, true)
            barFor("ins.verkaeufe", s.nV, iz.personenVerkauf, s.tV, s.aV, ExportFarbe.ROT, false)
            y += noteFor(l, y, b, t(de, "ins.zeitraum"))
        }
        d.halter.firstOrNull()?.let { h -> y += drawShortLine(l, y, b, t(de, "halter.groesster"), h.name + ", " + ExportFormat.percentOf(h.anteil, 1, de)) }
        return y
    }

    // bars per calendar year with the value above (if it fits above the bar) and a four-digit year below; faktor converts the values
    // laufend: the current year to date as the last, lighter bar with an asterisk
    private fun yearlyBars(l: Leinwand, x: Float, y: Float, b: Float, h: Float, jahre: List<Pair<Int, Double>>, de: Boolean, faktor: Double = 1.0, laufend: Pair<Int, Double>? = null): Float {
        val alle = if (laufend != null) jahre + laufend else jahre
        val gross = alle.maxOf { it.second }.coerceAtLeast(1e-9)
        // one number of decimal places for all bars: based on the largest value, small amounts with three
        val nk = if (gross * faktor >= 100.0) 0 else if (gross * faktor >= 10.0) 1 else if (gross * faktor >= 1.0) 2 else 3
        val breite = b / alle.size
        val kopf = 8f
        alle.forEachIndexed { i, (jahr, w) ->
            val istLaufend = laufend != null && i == alle.size - 1
            val bh = (w / gross * (h - kopf)).toFloat().coerceAtLeast(1f)
            l.drawBox(x + i * breite + breite * 0.18f, y + h - bh, breite * 0.64f, bh, if (istLaufend) 0x8FB3F0 else ExportFarbe.BLAU)
            val wert = ExportFormat.numberFrom(w * faktor, nk, de)
            if (ExportSchrift.breadthOf(wert, 5.8f, false) <= breite * 0.98f) l.text(x + i * breite + breite / 2f, y + h - bh - 7.5f, wert, 5.8f, ExportFarbe.TEXT, false, SeitenAusrichtung.MITTE)
            l.text(x + i * breite + breite / 2f, y + h + 2f, jahr.toString() + (if (istLaufend) "*" else ""), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        }
        return h + 11f
    }

    // ------------------------------------------------------------ Priced-in growth

    // The report states interest expense divided by total debt (percent) as an interest rate only if the value fits real loans. A value below
    // 0.5 % comes from net interest (interest income deducted) or debt of a finance arm and would be misleading as a sentence.
    internal const val ZINSSATZ_MIN = 0.5
    internal const val ZINSSATZ_MAX = 30.0

    internal fun isPlausibleInterestRate(satz: Double): Boolean = satz.isFinite() && satz in ZINSSATZ_MIN..ZINSSATZ_MAX

    // past earnings growth per year: the same calculation as the page (annual earnings of the profile), without them from the annual financial statements
    internal fun pastGrowthValue(d: ExportDaten): Double? =
        if (d.wachstum != null) d.wachstum.bisher else ReverseDcf.pastGrowth(d.jahre.mapNotNull { it.nettogewinn }.takeIf { it.size >= 3 } ?: emptyList())

    internal fun pricedInGrowth(d: ExportDaten): Pair<ReverseDcf.Ergebnis, Double>? {
        d.wachstum?.let { w -> return if (w.noetig.ausserhalb) null else w.noetig to w.ziel }
        val m = d.multiplikatoren ?: return null
        val kgv = m.kgv?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val ziel = Bewertungsblick.targetPe(m.brancheKgv)
        // [RM-5] with the dividend yield as on the security page (the dividends of the ten years count)
        val e = ReverseDcf.growthOf(kgv, 8.0, ziel, dividendenrendite = d.dividende?.rendite ?: 0.0)?.takeIf { !it.ausserhalb } ?: return null
        return e to ziel
    }

    // ------------------------------------------------------------ Short overview

    // line "Nicht auf dieser Seite: ...", wrapped to the width of the sheet
    internal fun missingLines(text: String): List<String> = ExportSchrift.wrapText(ExportSchrift.tidyUp(text), 7.2f, false, INNEN)

    // minimum distance between the left note and the right price column in the header
    internal const val KOPF_ABSTAND = 10f

    private fun summarySheet(d: ExportDaten, de: Boolean, imBericht: Boolean = false): Pair<Leinwand, Set<String>> {
        val l = Leinwand()
        // header
        val nameH = l.drawParagraph(RAND, RAND, 345f, d.name, 18f, ExportFarbe.TEXT, true)
        val untertitel = listOf(d.symbol, d.sektor.ifBlank { d.branche }).filter { it.isNotBlank() }.joinToString(", ")
        // [0.84] the subtitle wraps at 345 pt; the short-version mark follows the last line
        val utZeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(untertitel), 8.8f, false, 345f)
        var uw = 0f
        utZeilen.forEachIndexed { i, s -> uw = l.text(RAND, RAND + nameH + 2f + i * 11.5f, s, 8.8f, ExportFarbe.GRAU) }
        val utExtra = if (utZeilen.size > 1) (utZeilen.size - 1) * 11.5f else 0f
        var links = RAND + nameH + 16f + utExtra
        if (imBericht) {
            val kf = t(de, "kurz.kurzfassung")
            val trenner = if (untertitel.isBlank()) "" else "  "
            val tb = ExportSchrift.breadthOf(trenner, 7.4f)
            if (uw + tb + ExportSchrift.breadthOf(kf, 7.4f) <= 345f) {
                if (trenner.isNotEmpty()) l.text(RAND + uw, RAND + nameH + 3.2f + utExtra, trenner, 7.4f, ExportFarbe.GRAU)
                l.text(RAND + uw + tb, RAND + nameH + 3.2f + utExtra, kf, 7.4f, ExportFarbe.GRAU)
            } else {
                l.text(RAND, RAND + nameH + 14f + utExtra, kf, 7.4f, ExportFarbe.GRAU)
                links += 11f
            }
        }
        var ky = RAND
        // lines of the right price column: baseline and left edge, so that no note on the left runs into it
        val rechts = ArrayList<Pair<Float, Float>>()
        d.kurs?.let { k ->
            val kt = ExportFormat.priceFor(k, de) + " " + d.waehrung
            l.text(BREITE - RAND, ky, kt, 18f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
            rechts += ky to (BREITE - RAND - ExportSchrift.breadthOf(ExportSchrift.tidyUp(kt), 18f, true))
            ky += 24f
        }
        d.aenderung?.let { a ->
            val s = ExportFormat.percentOf(a, 2, de, true)
            val bw = ExportSchrift.breadthOf(ExportSchrift.tidyUp(s), 9.5f, true)
            l.text(BREITE - RAND, ky, s, 9.5f, signColor(a), true, SeitenAusrichtung.RECHTS)
            if (a != 0.0) l.drawTriangle(BREITE - RAND - bw - 8f, ky + 5.2f, 7f, a > 0, signColor(a))
            // price in euros on the same line to the left of the change (without changing the column height)
            val eur = d.kurs?.takeIf { d.waehrung.isNotBlank() && d.waehrung != "EUR" && d.eurJeEinheit > 0.0 && d.eurJeEinheit.isFinite() }
                ?.let { "≈ " + ExportFormat.priceFor(it * d.eurJeEinheit, de) + " EUR" }
            // the period of the change is shown with it, left of the arrow; the euro price moves to the left
            val vt = t(de, "kurz.aenderungVortag")
            val vtB = ExportSchrift.breadthOf(ExportSchrift.tidyUp(vt), 6.8f)
            l.text(BREITE - RAND - bw - 18f, ky + 1.6f, vt, 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            if (eur != null) l.text(BREITE - RAND - bw - 18f - vtB - 8f, ky + 1f, eur, 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            rechts += ky to (BREITE - RAND - bw - 18f - vtB - (if (eur != null) 8f + ExportSchrift.breadthOf(ExportSchrift.tidyUp(eur), 7.6f) else 0f))
            ky += 14f
        }
        if (d.kursStand.isNotBlank()) {
            l.text(BREITE - RAND, ky, d.kursStand, 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            rechts += ky to (BREITE - RAND - ExportSchrift.breadthOf(ExportSchrift.tidyUp(d.kursStand), 7f))
            ky += 10f
        }
        val standText = t(de, "fuss.stand", d.stand)
        l.text(BREITE - RAND, ky, standText, 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
        rechts += ky to (BREITE - RAND - ExportSchrift.breadthOf(ExportSchrift.tidyUp(standText), 7f))
        ky += 11f
        // The short overview is in the security's trading currency, not in the app's display currency: one line
        // below the name says so, left of the price column (costs no height as long as the price column is taller)
        // If a right line (e.g. the price date with a long exchange name) runs into the note line, the note goes below it
        fun noteHeader(text: String) {
            val w = ExportSchrift.breadthOf(ExportSchrift.tidyUp(text), 7.2f)
            if (rechts.any { kotlin.math.abs(it.first - (links - 1f)) < 9f && RAND + w + KOPF_ABSTAND > it.second }) links = max(links, ky + 1f)
            l.text(RAND, links - 1f, text, 7.2f, ExportFarbe.NOTIZ)
            links += 9f
        }
        if (d.waehrung.isNotBlank()) {
            noteHeader(app.tryfolio.i18n.Runde19Texte.text(de, if (d.analysten?.let { it.zielTief != null || it.zielMittel != null || it.zielHoch != null } == true) "sb.waehrung" else "sb.waehrungOhneZiele", listOf(d.waehrung)))
            // if there is a euro value, one line states the exchange rate (once in the report)
            if (d.aenderung != null && showsEuro(d)) {
                noteHeader(fxText(d, de))
            }
        }
        var y = max(links, ky + 4f)
        // at a glance: rating of the models, pros and cons
        y = drawQuickView(l, y, d, de)
        // price chart of one year, high and low with date and currency
        if (d.kurve.size >= 2) {
            val h = 90f
            l.drawBox(RAND, y, INNEN, h, ExportFarbe.KARTE, null, 6f)
            l.text(RAND + 10f, y + 7f, t(de, "kurz.chartSchluss"), 8f, ExportFarbe.GRAU, true)
            // [0.83] high and low count only closing prices: the current price at the end is not one if the trading day is not finished
            val sp = ExportSchluss.spreadOf(closingCurve(d)) ?: ExportSchluss.spreadOf(d.kurve)!!
            val hoch = sp.hoch; val tief = sp.tief
            val iHoch = sp.iHoch; val iTief = sp.iTief
            val wz = if (d.waehrung.isBlank()) "" else " " + d.waehrung
            val tagH = d.kurveZeit.getOrNull(iHoch)?.let { ExportFormat.dateOf(it, de, displayZone(d)) }
            val tagT = d.kurveZeit.getOrNull(iTief)?.let { ExportFormat.dateOf(it, de, displayZone(d)) }
            val ht = if (tagH != null && tagT != null) t(de, "kurz.hochTiefTag", ExportFormat.priceFor(hoch, de) + wz, tagH, ExportFormat.priceFor(tief, de) + wz, tagT)
            else t(de, "kurz.hochTief", ExportFormat.priceFor(hoch, de) + wz, ExportFormat.priceFor(tief, de) + wz)
            l.text(BREITE - RAND - 10f, y + 7f, ht, 7.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            val achseB = 32f
            val cx = RAND + 10f + achseB; val cy = y + 20f; val cb = INNEN - 20f - achseB; val ch = 40f
            val skala = lineChart(
                l, cx, cy, cb, ch, listOf(d.kurve to ExportFarbe.BLAU), true,
                achse = { v -> ExportFormat.priceFor(v, de) }, zeiten = d.kurveZeit, zone = displayZone(d), de = de,
            )
            if (skala != null && d.kurve.size > 2) {
                val n = d.kurve.size
                fun pointOf(i: Int, farbe: Int) {
                    val px = cx + cb * i / (n - 1).toFloat()
                    val py = cy + ch - (((d.kurve[i] - skala.first) / (skala.second - skala.first)).toFloat() * ch)
                    l.drawDisc(px, py, 2.6f, ExportFarbe.HINTERGRUND, farbe)
                }
                pointOf(iHoch, ExportFarbe.GRUEN)
                pointOf(iTief, ExportFarbe.ROT)
            }
            // start and end price are shown with date on the line (the image has no price axis)
            l.text(RAND + 10f, y + h - 11f, d.kurveVon + (if (d.kurveVon.isBlank()) "" else ": ") + ExportFormat.priceFor(d.kurve.first(), de) + wz, 6.8f, ExportFarbe.GRAU)
            // [0.83] if the last point is not a closing price, "aktuell" is added ("23.11.2026, aktuell: 183,40 EUR")
            val bisKopf = if (d.kurveAktuell) listOf(d.kurveBis, t(de, "kurz.aktuell")).filter { it.isNotBlank() }.joinToString(", ") else d.kurveBis
            l.text(BREITE - RAND - 10f, y + h - 11f, bisKopf + (if (bisKopf.isBlank()) "" else ": ") + ExportFormat.priceFor(d.kurve.last(), de) + wz, 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            y += h + 10f
        }
        // cards in two columns, the shorter one first; what does not fit is listed at the end
        val basisQuellen = buildList {
            if (d.yahooGenutzt) add("yahoo")
            if (showsEuro(d)) add("ezb")
        }
        val alleKarten = exportCards(d, de)
        val alleQuellen = d.quellenAufloeser?.invoke((basisQuellen + alleKarten.flatMap { it.quellen }).distinct()) ?: d.quellen
        val groesstQuellenH = ExportSchrift.wrapText(ExportSchrift.tidyUp(if (alleQuellen.isEmpty()) "" else t(de, "fuss.quellen", sourcesText(alleQuellen))), 7.2f, false, INNEN).size.coerceAtMost(4) * 9f + 4f
        val spaltenB = (INNEN - 12f) / 2f
        val pad = 9f
        val gemessen = alleKarten.map { k ->
            val inhalt = Leinwand()
            val h = k.zeichne(inhalt, spaltenB - 2 * pad) + 2 * pad
            Triple(k, h, inhalt)
        }
        fun missingName(k: Karte) = if (k.name == t(de, "card.insider")) t(de, "kurz.insiderEinzel") else k.name
        // [0.85 L-2] adjust the limit dynamically to the actual number of lines of kurz.fehlt and the source block
        var reserviertFehlt = 0f
        var platziert: List<Pair<Int, Triple<Karte, Float, Leinwand>>> = emptyList()
        var fehlt = emptyList<String>()
        var qz = emptyList<String>()
        var quellenH = groesstQuellenH
        for (versuch in 0 until 6) {
            val grenze = FUSS_OBEN - quellenH - reserviertFehlt - 4f
            val spalten = floatArrayOf(y, y)
            val pList = ArrayList<Pair<Int, Triple<Karte, Float, Leinwand>>>()
            val fList = ArrayList<String>()
            for (item in gemessen) {
                val reihenfolge = if (spalten[0] <= spalten[1]) listOf(0, 1) else listOf(1, 0)
                val s = reihenfolge.firstOrNull { spalten[it] + item.second <= grenze }
                if (s == null) { fList += missingName(item.first); continue }
                pList += s to item
                spalten[s] += item.second + 10f
            }
            val ids = (basisQuellen + pList.flatMap { it.second.first.quellen }).distinct()
            val quellen = d.quellenAufloeser?.invoke(ids) ?: d.quellen
            val quellenZeile = if (quellen.isEmpty()) "" else t(de, "fuss.quellen", sourcesText(quellen))
            val qNeu = ExportSchrift.wrapText(ExportSchrift.tidyUp(quellenZeile), 7.2f, false, INNEN).take(4)
            val qhNeu = qNeu.size * 9f + 4f
            val fzNeu = if (fList.isEmpty()) emptyList() else missingLines(t(de, if (imBericht) "kurz.fehltBericht" else "kurz.fehlt", fList.joinToString(", ")))
            val noetigFehlt = if (fzNeu.isEmpty()) 0f else fzNeu.size * 9f + 4f
            val maxUnten = max(if (spalten[0] > y) spalten[0] - 10f else y, if (spalten[1] > y) spalten[1] - 10f else y)
            platziert = pList
            fehlt = fList
            qz = qNeu
            quellenH = qhNeu
            if (maxUnten <= FUSS_OBEN - qhNeu - noetigFehlt - 4f) break
            reserviertFehlt = max(reserviertFehlt + 9f, noetigFehlt)
        }
        val spaltenDraw = floatArrayOf(y, y)
        val gezeigt = ArrayList<Karte>()
        for ((s, item) in platziert) {
            val (k, h, inhalt) = item
            val x = RAND + s * (spaltenB + 12f)
            l.drawBox(x, spaltenDraw[s], spaltenB, h, ExportFarbe.KARTE, null, 6f)
            l.takeOver(inhalt, x + pad, spaltenDraw[s] + pad)
            spaltenDraw[s] += h + 10f
            gezeigt += k
        }
        // sources at the foot: only those of the cards shown
        qz.forEachIndexed { i, s -> l.text(RAND, FUSS_OBEN - quellenH + i * 9f, s, 7.2f, ExportFarbe.NOTIZ) }
        if (fehlt.isNotEmpty()) {
            // the line wraps when many cards are missing; the first line moves up, the last stays in place
            val fz = missingLines(t(de, if (imBericht) "kurz.fehltBericht" else "kurz.fehlt", fehlt.joinToString(", ")))
            fz.forEachIndexed { i, s -> l.text(RAND, FUSS_OBEN - quellenH - 2f - 9f * (fz.size - i), s, 7.2f, ExportFarbe.NOTIZ) }
        }
        return l to gezeigt.map { it.name }.toSet()
    }

    // Box "Auf einen Blick" (engine/ExportSchnellblick.kt): at the top the rating of the valuation models with the note right next to it
    // and a sentence giving the reason, below on the left what speaks for, on the right what speaks against. Returns the new height; y stays without content.
    private fun drawQuickView(l: Leinwand, y0: Float, d: ExportDaten, de: Boolean): Float {
        val sb = ExportSchnellblick.calculate(d, de)
        val u = d.urteil?.takeIf { it.einstufung.isNotBlank() }
        val keine = d.keineEinstufung.isNotBlank() && u == null
        if (sb.leer && u == null && !keine) return y0
        val pad = 9f
        val luecke = 14f
        val spalteB = (INNEN - 2 * pad - luecke) / 2f
        val groesse = 8.2f
        val zeile = groesse * 1.3f
        val einzug = 9f
        fun umbruch(punkte: List<String>) = punkte.map { ExportSchrift.wrapText(ExportSchrift.tidyUp(it), groesse, false, spalteB - einzug) }
        val pro = umbruch(sb.pro)
        val kontra = umbruch(sb.kontra)
        fun heightOf(z: List<List<String>>) = if (z.isEmpty()) zeile * 1.6f else z.sumOf { it.size } * zeile + z.size * 3f
        // sentence below the header line: reason for the rating or, without a rating, the reason
        val kopfText = if (u != null) reasonDisplay(d, de).ifBlank { t(de, "pk.einstufung") } else if (keine) t(de, "kurz.keineEinstufung", d.keineEinstufung) else ""
        val kopfBreite = if (u != null) INNEN - 2 * pad - 118f else INNEN - 2 * pad
        val kopfZeilen = if (kopfText.isBlank()) emptyList() else ExportSchrift.wrapText(ExportSchrift.tidyUp(kopfText), 7.6f, false, kopfBreite)
        val kopf = if (kopfZeilen.isEmpty()) 16f else 17f + kopfZeilen.size * 10f + 3f
        val h = pad + kopf + 14f + max(heightOf(pro), heightOf(kontra)) + pad
        l.drawBox(RAND, y0, INNEN, h, ExportFarbe.KARTE, null, 6f)
        val x0 = RAND + pad
        l.text(x0, y0 + pad, t(de, "pk.titel"), 9.5f, ExportFarbe.TEXT, true)
        if (u != null) l.text(RAND + INNEN - pad, y0 + pad - 2f, ratingDisplay(d, de), 12f, ratingColor(d), true, SeitenAusrichtung.RECHTS)
        kopfZeilen.forEachIndexed { i, s -> l.text(x0, y0 + pad + 15f + i * 10f, s, 7.6f, ExportFarbe.GRAU) }
        if (u != null) l.text(RAND + INNEN - pad, y0 + pad + 15f, t(de, "urteil.hinweis"), 8.2f, ExportFarbe.ROT, true, SeitenAusrichtung.RECHTS)
        val yk = y0 + pad + kopf
        fun columnOf(x: Float, titel: String, farbe: Int, hoch: Boolean, z: List<List<String>>, leerText: String) {
            l.drawTriangle(x + 4f, yk + 5f, 6f, hoch, farbe)
            l.text(x + 12f, yk, titel, 8.6f, farbe, true)
            var y = yk + 14f
            if (z.isEmpty()) {
                ExportSchrift.wrapText(ExportSchrift.tidyUp(leerText), groesse, false, spalteB).forEachIndexed { i, s -> l.text(x, y + i * zeile, s, groesse, ExportFarbe.GRAU) }
                return
            }
            for (punkt in z) {
                l.drawDisc(x + 2.5f, y + groesse * 0.5f, 1.8f, farbe)
                punkt.forEachIndexed { i, s -> l.text(x + einzug, y + i * zeile, s, groesse, ExportFarbe.TEXT) }
                y += punkt.size * zeile + 3f
            }
        }
        columnOf(x0, t(de, "pk.pro"), ExportFarbe.GRUEN, true, pro, t(de, "pk.keinePro"))
        columnOf(x0 + spalteB + luecke, t(de, "pk.kontra"), ExportFarbe.ROT, false, kontra, t(de, "pk.keine"))
        return y0 + h + 10f
    }

    fun shortOverview(d: ExportDaten, de: Boolean): List<ExportSeite> = finishedState(listOf(summarySheet(d, de).first), d, de)

    // ------------------------------------------------------------ Report

    private class Bau(val d: ExportDaten, val de: Boolean) {
        val blaetter = ArrayList<Leinwand>()
        var l = Leinwand()
        var y = RAND
        // chapters with the page on which they start (page 1 is the short version)
        val inhalt = ArrayList<Pair<String, Int>>()
        // cards that the short version already shows on page 1 (names); the report does not repeat them
        var kurzGezeigt: Set<String> = emptySet()

        // heading with no content below yet: start of its commands, its position and the number of directory entries before it
        private var kopfBefehl = -1
        private var kopfY = 0f
        private var kopfInhalt = 0

        // Heading including introductory paragraphs (notes) preceding a table: start of the commands, position, directory state.
        // Applies until table or row content follows; if the table starts on a new page, the anchor moves along
        private var ankerBefehl = -1
        private var ankerY = 0f
        private var ankerInhalt = 0

        fun t(key: String, vararg w: String) = ExportBericht.t(de, key, *w)

        fun createNew() { if (l.befehle.isNotEmpty()) blaetter += l; l = Leinwand(); y = RAND; kopfBefehl = -1; ankerBefehl = -1 }

        // a heading with no content below never stays alone at the end of a page: it moves with the content to the new page
        // (the directory then also names the page on which the content is)
        private fun moveContent(von: Int = kopfBefehl, vonY: Float = kopfY, ab: Int = kopfInhalt) {
            val mit = l.befehle.subList(von, l.befehle.size).toList()
            repeat(mit.size) { l.befehle.removeAt(l.befehle.size - 1) }
            val dy = RAND - vonY
            val altY = y
            createNew()
            for (c in mit) l.befehle += c.shiftedBy(0f, dy)
            y = altY + dy
            for (i in ab until inhalt.size) inhalt[i] = inhalt[i].first to (blaetter.size + 1)
        }

        // [0.82] header row of the running table: repeated at the top of every following page (null outside a table)
        var tabKopf: Pair<Float, (Leinwand, Float) -> Unit>? = null

        fun placeFor(h: Float, ueberschrift: Boolean = false, tabelle: Boolean = false) {
            if (y + h > FUSS_OBEN - 6f) {
                if (kopfBefehl in 0 until l.befehle.size) moveContent() else createNew()
                kopfBefehl = -1
                if (tabelle && !ueberschrift) tabKopf?.let { (kh, zeichne) -> zeichne(l, y); y += kh }
            }
            if (!ueberschrift) kopfBefehl = -1
        }

        // [0.82] header row of a table: stays together with the first two rows (a small table entirely, zeilenGesamt = height of all rows,
        // 0 = unknown); the following block calls repeat it at the top of every following page until ende() is called
        fun headerOf(h: Float, zeilenGesamt: Float = 0f, zeile: Float = 13.5f, zeichne: (Leinwand, Float) -> Unit) {
            tabKopf = null
            val noetig = SeitenRegeln.tableStart(h, zeilenGesamt, zeile)
            // if there is not enough room, the heading moves with its introduction to the new page (only if it is not already at the top and not too tall)
            if (y + noetig > FUSS_OBEN - 6f && SeitenRegeln.anchorMovesAlong(ankerBefehl in 0 until l.befehle.size, ankerY, y, RAND)) {
                moveContent(ankerBefehl, ankerY, ankerInhalt)
            }
            placeFor(noetig)
            ankerBefehl = -1
            zeichne(l, y)
            y += h
            tabKopf = h to zeichne
        }

        fun endOf() { tabKopf = null }

        // [0.82] list of entries with known height: a short one stays together, a long one breaks with at least two entries per page
        fun listOfItems(hs: List<Float>, zusammen: Float = SeitenRegeln.LISTE_ZUSAMMEN, zeichne: (Int) -> Unit) {
            // [0.84] the split applies to every following page: after each break the remaining entries are divided again, so that a single item is never alone
            var i = 0
            var umgebrochen = false
            while (i < hs.size) {
                val rest = hs.subList(i, hs.size)
                val k = SeitenRegeln.listSplit(rest, FUSS_OBEN - 6f - y, zusammen)
                if (k >= rest.size || (k == 0 && umgebrochen)) { for (j in i until hs.size) zeichne(j); break }
                if (k == 0) { placeFor(100_000f, false, tabKopf != null); umgebrochen = true; continue }
                for (j in i until i + k) zeichne(j)
                placeFor(100_000f, false, tabKopf != null)
                umgebrochen = true
                i += k
            }
        }

        // bulleted list of paragraphs (each with "• " in front), set as a list
        fun paragraphList(texte: List<String>, groesse: Float, farbe: Int = ExportFarbe.TEXT) {
            val hs = texte.map { ExportSchrift.wrapText(ExportSchrift.tidyUp(it), groesse, false, INNEN).size * groesse * 1.35f + 5f }
            listOfItems(hs) { i -> drawParagraph(texte[i], groesse, farbe) }
        }

        private fun markHeader(abstandOben: Float = 0f) {
            if (kopfBefehl < 0) { kopfBefehl = l.befehle.size; kopfY = y - abstandOben; kopfInhalt = inhalt.size; ankerBefehl = kopfBefehl; ankerY = kopfY; ankerInhalt = kopfInhalt }
        }

        fun exportChapters(titel: String) {
            tabKopf = null
            placeFor(110f, true)
            markHeader()
            inhalt += titel to (blaetter.size + 1)
            if (y > RAND + 1f) y += 10f
            l.text(RAND, y, titel, 14f, ExportFarbe.TEXT, true)
            l.lineFor(RAND, y + 20f, BREITE - RAND, y + 20f, ExportFarbe.BLAU, 1.3f)
            y += 28f
        }

        fun unter(titel: String) {
            tabKopf = null
            placeFor(60f, true)
            markHeader()
            y += 4f
            l.text(RAND, y, titel, 9.5f, ExportFarbe.TEXT, true)
            y += 15f
        }

        fun drawParagraph(text: String, groesse: Float = 8.6f, farbe: Int = ExportFarbe.TEXT) {
            val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(text), groesse, false, INNEN)
            val z = groesse * 1.35f
            // [0.82] short paragraphs stay entirely on one page, long ones break with at least two lines per page (SeitenRegeln)
            var i = 0
            var erzwungen = false
            while (i < zeilen.size) {
                val rest = zeilen.subList(i, zeilen.size)
                val frei = ((FUSS_OBEN - 6f - y) / z).toInt().coerceAtLeast(0)
                var nimm = SeitenRegeln.paragraphSplit(rest, frei)
                if (nimm == 0 && !erzwungen) { placeFor(100_000f); erzwungen = true; continue }
                if (nimm == 0) nimm = min(frei, rest.size).coerceAtLeast(1)
                erzwungen = false
                placeFor(z * nimm)
                for (j in 0 until nimm) { l.text(RAND, y, rest[j], groesse, farbe); y += z }
                i += nimm
                if (i < zeilen.size) placeFor(100_000f)
            }
            y += 5f
        }

        fun noteOf(text: String) = drawParagraph(text, 7.8f, ExportFarbe.NOTIZ)

        fun zeile(label: String, wert: String, farbe: Int = ExportFarbe.TEXT) {
            ankerBefehl = -1
            placeFor(15f, false, tabKopf != null)
            l.text(RAND, y, label, 8.6f, ExportFarbe.GRAU)
            l.text(BREITE - RAND, y, wert, 8.6f, farbe, true, SeitenAusrichtung.RECHTS)
            y += 13.5f
            l.lineFor(RAND, y - 2.5f, BREITE - RAND, y - 2.5f, ExportFarbe.LINIE, 0.5f)
        }

        fun block(h: Float, zeichne: (Leinwand, Float) -> Unit) {
            ankerBefehl = -1
            placeFor(h, false, tabKopf != null)
            zeichne(l, y)
            y += h
        }
    }

    // table of contents at the top of page 2: short version and the existing chapters with their page
    private fun drawContents(b: Bau, toc: List<Pair<String, Int>>) {
        b.placeFor(30f + (toc.size + 1) * 12.5f)
        b.l.text(RAND, b.y, b.t("kap.inhalt"), 9.5f, ExportFarbe.TEXT, true)
        b.y += 15f
        fun zeile(titel: String, seite: Int) {
            b.l.text(RAND, b.y, titel, 8.6f, ExportFarbe.TEXT)
            b.l.text(BREITE - RAND, b.y, seite.toString(), 8.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            b.y += 12.5f
        }
        zeile(b.t("toc.kurz"), 1)
        toc.forEach { (titel, seite) -> zeile(titel, seite) }
        b.y += 6f
    }

    // builds the sheets of the report; with toc the table of contents is on page 2 (the page numbers come from a preceding pass)
    private fun buildFrom(d: ExportDaten, de: Boolean, toc: List<Pair<String, Int>>?): Pair<List<Leinwand>, List<Pair<String, Int>>> {
        val b = Bau(d, de)
        // the first page is the short overview, then the chapters with data
        val kurz = summarySheet(d, de, true)
        b.blaetter += kurz.first
        b.kurzGezeigt = kurz.second
        if (toc != null) drawContents(b, toc)
        for (k in exportChapters(d)) {
            if (k == ExportKapitel.QUELLEN) { dataGaps(b); glossarySection(b) }
            when (k) {
                ExportKapitel.GESCHAEFT -> businessOf(b)
                ExportKapitel.BILANZ -> balanceOf(b)
                ExportKapitel.BEWERTUNG -> valuationOf(b)
                ExportKapitel.MODELLE -> modelsOf(b)
                ExportKapitel.DIVIDENDE -> dividendOf(b)
                ExportKapitel.SZENARIEN -> scenarioList(b)
                ExportKapitel.MARKT -> marketOf(b)
                ExportKapitel.LAND -> countryOf(b)
                ExportKapitel.KONZERN -> groupStructure(b)
                ExportKapitel.INSIDER -> insider(b)
                ExportKapitel.NACHRICHTEN -> messagesFor(b)
                ExportKapitel.QUELLEN -> sourcesChapter(b)
            }
        }
        if (b.l.befehle.isNotEmpty()) b.blaetter += b.l
        return b.blaetter to b.inhalt
    }

    // The directory shifts the pages, hence two passes with directory: the second carries the page numbers of the first
    // (the directory is the same height in both, so the pages are then correct)
    fun reportOf(d: ExportDaten, de: Boolean): List<ExportSeite> {
        val ohne = buildFrom(d, de, null)
        if (ohne.second.size < 2) return finishedState(ohne.first, d, de)
        val erst = buildFrom(d, de, ohne.second)
        val zweit = buildFrom(d, de, erst.second)
        return finishedState(zweit.first, d, de)
    }

    // ---- Business

    private val ENGLISCH = setOf("the", "and", "of", "through", "its", "which", "that", "with", "for", "operates", "company", "provides", "is", "in", "as", "an", "to")

    // whether a description text is recognizably English (in the German version we mark the original text)
    internal fun isEnglishText(text: String): Boolean {
        val w = text.lowercase().split(Regex("[^a-zäöüß]+")).filter { it.length >= 2 }.take(60)
        if (w.size < 12) return false
        return w.count { it in ENGLISCH } * 100 / w.size >= 22
    }

    // a news item with date, title and source
    // [0.82] titles are shown in full (wrapped, never cut off); a short list stays on one page, a long one breaks with at least two items per page
    private fun newsHeights(liste: List<ExportDaten.Nachricht>): List<Float> =
        liste.map { ExportSchrift.wrapText(ExportSchrift.tidyUp(it.titel), 8.4f, true, INNEN - 78f).size * 11f + 12f }

    private fun drawNewsList(b: Bau, liste: List<ExportDaten.Nachricht>) {
        b.listOfItems(newsHeights(liste)) { i -> drawNewsBlock(b, liste[i]) }
    }

    private fun drawNewsBlock(b: Bau, n: ExportDaten.Nachricht) {
        val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(n.titel), 8.4f, true, INNEN - 78f)
        val h = zeilen.size * 11f + 12f
        b.block(h) { l, y ->
            l.text(RAND, y, n.datum, 7.6f, ExportFarbe.GRAU)
            zeilen.forEachIndexed { i, s -> l.text(RAND + 78f, y + i * 11f, s, 8.4f, ExportFarbe.TEXT, true) }
            l.text(RAND + 78f, y + zeilen.size * 11f, n.quelle, 7.4f, ExportFarbe.NOTIZ)
        }
    }

    // [0.83] columns profit, margin, share of group profit; loss in red. The row "nicht zugeordnet" is always there if the sum does not add up.
    private fun segmentProfitRows(b: Bau, u: app.tryfolio.market.SecBericht.Auswertung, g: SegmentQualitaet.SegmentErgebnis) {
        val de = b.de
        fun tx(k: String, vararg w: String) = Qualitaet083Texte.text(de, k, *w)
        val ra = BREITE - RAND
        val rm = ra - 56f
        val rg = rm - 66f
        val nameBreite = rg - 70f - RAND
        fun amountFor(v: Double) = ExportFormat.compacted(v, de) + (if (u.gewinnWaehrung.isBlank()) "" else " " + u.gewinnWaehrung)
        fun colorFor(v: Double?) = if (v != null && v < 0.0) ExportFarbe.ROT else ExportFarbe.TEXT
        fun pct(v: Double?, nk: Int) = if (v == null) "–" else ExportFormat.shareOf(v, nk, de)
        b.unter(tx("seg.titel") + " " + u.jahr)
        b.block(12f) { l, y ->
            l.text(rg, y, tx("seg.kopfGewinn"), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            l.text(rm, y, tx("seg.kopfMarge"), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            l.text(ra, y, tx("seg.kopfAnteil"), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
        }
        fun zeile(name: String, gewinn: Double, marge: Double?, anteil: Double?, fett: Boolean = false) {
            val z = ExportSchrift.wrapText(ExportSchrift.tidyUp(name), 8.4f, false, nameBreite)
            val h = max(1, z.size) * 11f + 5f
            b.block(h) { l, y ->
                z.forEachIndexed { i, t -> l.text(RAND, y + i * 11f, t, 8.4f, ExportFarbe.TEXT, fett) }
                l.text(rg, y, amountFor(gewinn), 8.4f, colorFor(gewinn), fett, SeitenAusrichtung.RECHTS)
                l.text(rm, y, pct(marge, 1), 8.4f, colorFor(marge), fett, SeitenAusrichtung.RECHTS)
                l.text(ra, y, pct(anteil, 0), 8.4f, colorFor(anteil), fett, SeitenAusrichtung.RECHTS)
            }
        }
        for (z in g.zeilen) zeile(regionName(z.name, de), z.gewinn, z.marge, z.anteil)
        g.nichtZugeordnet?.let { zeile(tx("seg.nichtZugeordnet"), it, null, g.nichtZugeordnetAnteil) }
        zeile(tx("seg.konzern"), g.konzernGewinn, g.konzernMarge, if (g.konzernGewinn > 0.0) 1.0 else null, true)
        b.noteOf(tx("seg.info"))
    }

    // [0.83] cash conversion and accruals ratio (not for banks and insurers, the caller checks)
    private fun earningsQualityRows(b: Bau, e: SegmentQualitaet.Ertragsqualitaet) {
        val de = b.de
        fun tx(k: String, vararg w: String) = Qualitaet083Texte.text(de, k, *w)
        b.unter(tx("eq.titel"))
        e.conversion?.let { b.zeile(tx("eq.conv"), ExportFormat.shareOf(it, 0, de) + "  (" + tx("eq.convHint", e.conversionJahre.toString(), e.conversionBis.take(4)) + ")") }
        e.accruals?.let { b.zeile(tx("eq.accr"), ExportFormat.shareOf(it, 1, de, true) + "  (" + e.accrualsEnde.take(4) + ")") }
        for (j in e.jahre.reversed()) {
            if (j.conversion == null && j.accruals == null) continue
            b.zeile(j.ende.take(4), tx("eq.kopfConv") + " " + (j.conversion?.let { ExportFormat.shareOf(it, 0, de) } ?: "–") + ", " + tx("eq.kopfAccr") + " " + (j.accruals?.let { ExportFormat.shareOf(it, 1, de, true) } ?: "–"))
        }
        b.noteOf(tx("eq.info"))
    }

    // [0.83] coverage of dividend and buybacks by free cash flow
    private fun coverageRows(b: Bau, dk: SegmentQualitaet.Deckung) {
        val de = b.de
        fun tx(k: String, vararg w: String) = Qualitaet083Texte.text(de, k, *w)
        val w = b.d.jahreWaehrung.ifBlank { b.d.waehrung }
        fun amountFor(v: Double) = ExportFormat.compacted(v, de) + (if (w.isBlank()) "" else " $w")
        val farbe = when (dk.stufe) { SegmentQualitaet.Stufe.GUT -> ExportFarbe.GRUEN; SegmentQualitaet.Stufe.KNAPP -> ExportFarbe.AMBER; SegmentQualitaet.Stufe.NICHT -> ExportFarbe.ROT }
        val stufe = tx("dk.stufe." + dk.stufe.name)
        b.zeile(tx("dk.label"), dk.quote?.let { tx("dk.wert", ExportFormat.shareOf(it, 0, de), stufe) } ?: tx("dk.fcfNegativ"), farbe)
        for (j in dk.jahre.reversed()) {
            val detail = if (j.rueckkauf > 0.0) tx("dk.detail", amountFor(j.dividenden), amountFor(j.rueckkauf), amountFor(j.fcf)) else tx("dk.detailOhneRueckkauf", amountFor(j.dividenden), amountFor(j.fcf))
            b.zeile(j.ende.take(4) + "  " + detail, j.quote?.let { ExportFormat.shareOf(it, 0, de) } ?: "–")
        }
        b.noteOf(tx("dk.info"))
    }

    private fun businessOf(b: Bau) {
        val d = b.d
        b.exportChapters(b.t(if (d.segmente.isEmpty()) "kap.geschaeftOhne" else "kap.geschaeft"))
        // what happened recently: quarterly figures, outlook vs. expectation, price reaction, most important news (each with source and date)
        d.aktuell?.let { a ->
            b.unter(b.t("akt.titel"))
            for ((k, v) in a.zeilen) b.zeile(k, v)
            for (s in a.absaetze) b.drawParagraph(s, 8.4f)
            if (a.nachrichten.isNotEmpty()) {
                b.unter(b.t("akt.nachrichten"))
                drawNewsList(b, a.nachrichten)
            }
            if (a.quellen.isNotBlank()) b.noteOf(a.quellen)
        }
        // the table is the same for every value, a gap reads "nicht verfuegbar"
        b.zeile(b.t("geschaeft.sektor"), d.sektor.ifBlank { b.t("nichtDa") }, if (d.sektor.isBlank()) ExportFarbe.GRAU else ExportFarbe.TEXT)
        b.zeile(b.t("geschaeft.branche"), d.branche.ifBlank { b.t("nichtDa") }, if (d.branche.isBlank()) ExportFarbe.GRAU else ExportFarbe.TEXT)
        b.zeile(b.t("geschaeft.land"), d.land.ifBlank { b.t("nichtDa") }, if (d.land.isBlank()) ExportFarbe.GRAU else ExportFarbe.TEXT)
        b.zeile(b.t("geschaeft.mitarbeiter"), if (d.mitarbeiter > 0) ExportFormat.numberFrom(d.mitarbeiter.toDouble(), 0, b.de) else b.t("nichtDa"), if (d.mitarbeiter > 0) ExportFarbe.TEXT else ExportFarbe.GRAU)
        d.multiplikatoren?.boersenwert?.let { b.zeile(b.t("geschaeft.boersenwert"), ExportFormat.compacted(it, b.de) + " " + d.waehrung) }
        if (d.multiplikatoren?.boersenwert != null || d.mitarbeiter > 0) b.noteOf(b.t("geschaeft.stand"))
        if (d.beschreibung.isNotBlank()) {
            b.y += 4f
            b.drawParagraph(d.beschreibung)
            val abruf = datePart(d.stand)
            if (b.de && isEnglishText(d.beschreibung)) b.noteOf(b.t("geschaeft.englisch"))
            if (d.beschreibungWikipedia) b.noteOf(b.t("geschaeft.beschreibungQuelle", abruf))
        }
        // business model and customers from the annual report: the first sentences of Item 1 verbatim, the customer concentration as a sentence
        val ft = d.firmentext
        val kundenSatz = d.umsatzBericht?.let { ExportAktuell.customerSentence(it, b.de) }
        if ((ft != null && ft.geschaeft.isNotEmpty()) || kundenSatz != null) {
            b.unter(b.t("gm.titel"))
            if (ft != null && ft.geschaeft.isNotEmpty()) {
                b.drawParagraph(ft.geschaeft.joinToString(" "), 8.4f)
                b.noteOf(b.t("gm.quelle", ft.form, ExportFormat.iso(ft.eingang, b.de)))
            }
            kundenSatz?.let { b.drawParagraph(it, 8.4f) }
        }
        // if the annual report shows the segments, the block does not appear a second time from the profile data
        if (d.segmente.isNotEmpty() && d.umsatzBericht?.segmente.isNullOrEmpty()) {
            b.unter(b.t("geschaeft.segmente"))
            for (s in d.segmente) {
                val z = ExportSchrift.wrapText(ExportSchrift.tidyUp(regionName(s.name, b.de)), 8.4f, false, 215f)
                val h = max(1, z.size) * 11f + 5f
                b.block(h) { l, y ->
                    z.forEachIndexed { i, t -> l.text(RAND, y + i * 11f, t, 8.4f) }
                    val bx = RAND + 230f
                    val bb = INNEN - 230f - 48f
                    l.drawBox(bx, y + 1.5f, bb, 6f, ExportFarbe.GRAU_HELL, radius = 3f)
                    l.drawBox(bx, y + 1.5f, max(2f, (s.anteil * bb).toFloat()), 6f, ExportFarbe.BLAU, radius = 3f)
                    l.text(BREITE - RAND, y, ExportFormat.shareOf(s.anteil, 0, b.de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
        }
        // management outlook in the company's own wording (short, with date of the release)
        d.ausblick?.takeIf { it.saetze.isNotEmpty() }?.let { a ->
            b.unter(b.t("ub.ausblick", ExportFormat.iso(a.datum, b.de)))
            for (s in a.saetze) b.drawParagraph(s.replace("::", ":"), 8.2f)
            b.noteOf(b.t("ub.ausblickHinweis"))
        }
        // revenue by segment, region and major customer from the annual report (shares of the group total, major customers of revenue)
        d.umsatzBericht?.let { u ->
            fun name(p: app.tryfolio.market.SecBericht.Posten): String = when (p.k) {
                1 -> b.t("ub.kunde", p.nr)
                2 -> b.t("ub.gruppe", p.nr)
                4 -> b.t("ub.sitz")
                5 -> b.t("ub.nichtUsa")
                else -> regionName(p.n, b.de)
            }
            fun groupFor(titelKey: String, posten: List<app.tryfolio.market.SecBericht.Posten>, status: Int, region: Boolean = false) {
                if (status != 0 && posten.isEmpty()) return
                if (posten.isEmpty()) return
                b.unter(b.t(titelKey, u.jahr.toString()))
                for (s in posten.take(8)) {
                    val z = ExportSchrift.wrapText(ExportSchrift.tidyUp(if (region && s.k == 0) regionName(s.n, b.de) else name(s)), 8.4f, false, 215f)
                    val h = max(1, z.size) * 11f + 5f
                    b.block(h) { l, y ->
                        z.forEachIndexed { i, t -> l.text(RAND, y + i * 11f, t, 8.4f) }
                        val bx = RAND + 230f
                        val bb = INNEN - 230f - 48f
                        l.drawBox(bx, y + 1.5f, bb, 6f, ExportFarbe.GRAU_HELL, radius = 3f)
                        l.drawBox(bx, y + 1.5f, max(2f, (s.w * bb).toFloat()), 6f, ExportFarbe.BLAU, radius = 3f)
                        l.text(BREITE - RAND, y, ExportFormat.shareOf(s.w, if (s.w < 0.1) 1 else 0, b.de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                    }
                }
            }
            groupFor(if (areSegmentsRegions(u.segmente.map { it.n })) "ub.segmenteRegion" else "ub.segmente", u.segmente, u.segmenteStatus)
            // [0.83] profit, margin and share per segment, plus the difference to group profit
            if (u.segmente.isNotEmpty()) SegmentQualitaet.topSegments(u)?.let { g -> segmentProfitRows(b, u, g) }
            // what the business areas cover: the descriptive sentence from Item 1, verbatim
            if (u.segmente.isNotEmpty() && ft != null && ft.segmente.isNotEmpty()) {
                b.unter(b.t("gm.segmente"))
                b.paragraphList(ft.segmente.map { (_, satz) -> "• " + satz }, 8.2f)
            }
            groupFor("ub.regionen", u.regionen, u.regionenStatus, true)
            // the major customers are a sentence in the business model; the bars only without this sentence
            if (kundenSatz == null) groupFor("ub.kunden", u.kunden, if (u.kunden.isEmpty()) 2 else 0)
            if (u.segmente.isNotEmpty() || u.regionen.isNotEmpty() || u.kunden.isNotEmpty()) b.noteOf(b.t(if (u.kunden.isNotEmpty()) "ub.quelle" else "ub.quelleOhneKunden"))
        }
        // company risks: heading sentences of the risk factors verbatim, plus the most important competitors
        if (ft != null && (ft.risiken.isNotEmpty() || ft.wettbewerber.isNotEmpty() || ft.wettbewerbSatz.isNotEmpty())) {
            b.unter(b.t("ri.titel"))
            b.paragraphList(ft.risiken.map { "• " + it }, 8.2f)
            if (ft.risiken.isNotEmpty()) b.noteOf(b.t("ri.quelle", ft.form, ExportFormat.iso(ft.eingang, b.de), ft.risiken.size.toString()))
            if (ft.wettbewerber.isNotEmpty()) {
                b.drawParagraph(b.t("ri.wettbewerber", ft.wettbewerber.joinToString(", ")), 8.4f)
                b.noteOf(b.t("ri.wettbewerbQuelle"))
            } else if (ft.wettbewerbSatz.isNotEmpty()) {
                b.drawParagraph(b.t("ri.wettbewerbSatz", ft.wettbewerbSatz), 8.2f)
                b.noteOf(b.t("ri.wettbewerbQuelle"))
            }
        }
        // [0.82] revenue share among listed companies of the industry: one bar per company (the company itself blue), clearly labeled as an approximation
        d.umsatzAnteil?.let { u ->
            b.unter(b.t("ua.titel"))
            fun zeile(namen: String, anteil: Double, selbst: Boolean) {
                val z = ExportSchrift.wrapText(ExportSchrift.tidyUp(namen), 8.4f, selbst, 215f)
                val h = max(1, z.size) * 11f + 5f
                b.block(h) { l, y ->
                    z.forEachIndexed { i, t -> l.text(RAND, y + i * 11f, t, 8.4f, ExportFarbe.TEXT, selbst) }
                    val bx = RAND + 230f
                    val bb = INNEN - 230f - 48f
                    l.drawBox(bx, y + 1.5f, bb, 6f, ExportFarbe.GRAU_HELL, radius = 3f)
                    l.drawBox(bx, y + 1.5f, max(2f, (anteil * bb).toFloat()), 6f, if (selbst) ExportFarbe.BLAU else ExportFarbe.GRAU, radius = 3f)
                    l.text(BREITE - RAND, y, ExportFormat.shareOf(anteil, if (anteil < 0.1) 1 else 0, b.de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            for (z in u.zeilen) zeile(if (z.selbst) z.name + " (" + b.t("ua.selbst") + ")" else z.name, z.anteil, z.selbst)
            if (u.uebrige > 0) zeile(b.t(if (u.uebrige == 1) "ua.uebrige1" else "ua.uebrige", u.uebrige.toString()), u.uebrigeAnteil, false)
            fun monthOf(m: String): String = if (b.de && m.length >= 7) m.drop(5) + "." + m.take(4) else m
            b.noteOf(b.t(if (monthOf(u.von) == monthOf(u.bis)) "ua.hinweisGleich" else "ua.hinweis", u.firmen.toString(), u.waehrung, monthOf(u.von), monthOf(u.bis), datePart(d.stand)))
        }
    }

    // ---- Balance sheet and quality

    private fun groupedBars(
        l: Leinwand, x: Float, y: Float, b: Float, h: Float, namen: List<String>, reihen: List<Pair<String, List<Double?>>>, farben: List<Int>, de: Boolean,
        format: (Double) -> String = { ExportFormat.compacted(it, de) }, negativText: String = "",
    ): Float {
        val alle = reihen.flatMap { it.second }.filterNotNull()
        if (alle.isEmpty() || namen.isEmpty()) return 0f
        val hi = max(alle.max(), 0.0)
        val lo = min(alle.min(), 0.0)
        val span = (hi - lo).coerceAtLeast(1e-9)
        // space above the bars for the value label, separate from the legend
        val oben = y + 22f
        val nullY = oben + (hi / span * h).toFloat()
        // series names on the element: colored, top left
        var lx = x
        reihen.forEachIndexed { i, (name, _) ->
            l.drawBox(lx, y + 1.5f, 6f, 6f, farben[i])
            lx += 9f + l.text(lx + 9f, y, name, 7f, ExportFarbe.GRAU) + 10f
        }
        if (negativText.isNotBlank() && alle.any { it < 0 }) {
            l.drawBox(lx, y + 1.5f, 6f, 6f, ExportFarbe.ROT)
            l.text(lx + 9f, y, negativText, 7f, ExportFarbe.GRAU)
        }
        val gb = b / namen.size
        val sb = gb * 0.72f / reihen.size
        namen.forEachIndexed { gi, n ->
            reihen.forEachIndexed { ri, (_, werte) ->
                val v = werte.getOrNull(gi) ?: return@forEachIndexed
                val bh = (abs(v) / span * h).toFloat()
                val bx = x + gi * gb + gb * 0.14f + ri * sb
                val by = if (v >= 0) nullY - bh else nullY
                l.drawBox(bx, by, sb * 0.92f, max(bh, 0.8f), if (v >= 0) farben[ri] else ExportFarbe.ROT)
                val label = format(v)
                // label only if it fits above the column, otherwise neighbors collide; the values are in the table above
                if (ExportSchrift.breadthOf(label, 5.8f, false) > sb * 0.92f) return@forEachIndexed
                if (v >= 0) l.text(bx + sb * 0.46f, by - 8f, label, 5.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
                else l.text(bx + sb * 0.46f, by + bh + 1.5f, label, 5.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
            l.text(x + gi * gb + gb / 2f, oben + h + 12f, n, 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        }
        l.lineFor(x, nullY, x + b, nullY, ExportFarbe.GRAU, 0.6f)
        return h + 44f
    }

    private fun yearFor(ende: String): String = ende.take(4)

    // unit for all amounts of a table: divisor and name (bn, M, k), so two units never stand side by side
    private fun unitLabel(maxBetrag: Double, de: Boolean): Pair<Double, String> = when {
        maxBetrag >= 1e12 -> 1e9 to (if (de) "Mrd." else "B")
        maxBetrag >= 1e9 -> 1e9 to (if (de) "Mrd." else "B")
        maxBetrag >= 1e6 -> 1e6 to (if (de) "Mio." else "M")
        maxBetrag >= 1e3 -> 1e3 to (if (de) "Tsd." else "K")
        else -> 1.0 to ""
    }

    private fun balanceOf(b: Bau) {
        val d = b.d
        val de = b.de
        b.exportChapters(b.t("kap.bilanz"))
        val finanz = Qualitaet.isExcludedByTemplate(d.sektor, d.branche)
        // years entirely without values (e.g. an empty first year) are dropped
        val jahre = d.jahre.filter { it.umsatz != null || it.nettogewinn != null || it.bilanzsumme != null || it.freierCashflow != null }.takeLast(5)
        if (jahre.isNotEmpty()) {
            val maxB = jahre.flatMap { listOf(it.umsatz, it.nettogewinn, it.cashflow, it.freierCashflow, it.bilanzsumme, it.verbindlichkeiten ?: it.gesamtschulden) }.filterNotNull().maxOfOrNull { abs(it) } ?: 0.0
            val (teiler, einheitName) = unitLabel(maxB, de)
            val nk = if (teiler >= 1e6) 2 else if (teiler >= 1e3) 1 else 0
            fun moneyText(v: Double) = ExportFormat.numberFrom(v / teiler, nk, de)
            val waehrung = d.jahreWaehrung.ifBlank { d.waehrung }
            b.noteOf(b.t("bilanz.hinweis", (einheitName + " " + waehrung).trim()))
            // the annual table applies to fiscal years, the metrics in the valuation chapter to the last 12 months
            jahre.lastOrNull()?.let { b.noteOf(b.t("bilanz.zeitraum", ExportFormat.iso(displayYearEnd(d.letztesJahrEnde, it.ende), de))) }
            val namen = jahre.map { yearFor(it.ende) }
            val spalte = (INNEN - 150f) / jahre.size
            // header row
            // [0.82] the header row is on every page the table runs onto (usually nine to thirteen rows)
            b.headerOf(14f, 13.5f * 11f) { l, y -> namen.forEachIndexed { i, n -> l.text(RAND + 150f + (i + 1) * spalte, y, n, 8f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS) } }
            fun tableOf(key: String, wert: (Qualitaet.Jahr) -> Double?, prozent: Boolean = false) {
                val werte = jahre.map(wert)
                if (werte.all { it == null }) return
                b.block(13.5f) { l, y ->
                    l.text(RAND, y, b.t(key), 8.4f, ExportFarbe.GRAU)
                    werte.forEachIndexed { i, v ->
                        val s = if (v == null) "–" else if (prozent) ExportFormat.shareOf(v, 0, de) else moneyText(v)
                        l.text(RAND + 150f + (i + 1) * spalte, y, s, 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                    }
                    l.lineFor(RAND, y + 11f, BREITE - RAND, y + 11f, ExportFarbe.LINIE, 0.5f)
                }
            }
            tableOf("bilanz.umsatz", { it.umsatz })
            tableOf("bilanz.gewinn", { it.nettogewinn })
            // banks and insurers: cash flow, capital expenditure and interest expense are no measures of quality or debt there
            if (finanz) b.zeile(b.t("bilanz.cashflowGruppe"), b.t("finanz.wenig"), ExportFarbe.GRAU)
            if (!finanz) tableOf("bilanz.cashflow", { it.cashflow })
            if (!finanz) tableOf("bilanz.fcf", { it.freierCashflow })
            // where the money goes: capital expenditure, research, share buybacks (amounts positive)
            if (!finanz) tableOf("bilanz.capex", { it.capex?.let { c -> kotlin.math.abs(c) } })
            tableOf("bilanz.forschung", { it.forschung })
            tableOf("bilanz.rueckkauf", { it.rueckkauf })
            tableOf("bilanz.summe", { it.bilanzsumme })
            tableOf("bilanz.schulden", { it.verbindlichkeiten ?: it.gesamtschulden })
            // debt structure: what is due within a year, what is long-term, what the debt costs
            tableOf("bilanz.kurzSchulden", { it.kurzfristFinanzschulden })
            tableOf("bilanz.langSchulden", { it.langfristSchulden })
            if (!finanz) tableOf("bilanz.zinsen", { it.zinsaufwand?.let { z -> kotlin.math.abs(z) } })
            tableOf("bilanz.quote", { j -> val ta = j.bilanzsumme; val tl = j.verbindlichkeiten ?: j.gesamtschulden; if (ta != null && ta > 0 && tl != null) 1.0 - tl / ta else null }, true)
            // [0.84] percent of revenue (common-size) and change from the previous year (YoY), values already in percent
            val alleJahre = d.jahre.filter { it.umsatz != null || it.nettogewinn != null || it.bilanzsumme != null || it.freierCashflow != null }
            fun previousYear(j: Qualitaet.Jahr): Qualitaet.Jahr? = alleJahre.indexOf(j).let { i -> if (i > 0) alleJahre[i - 1] else null }
            fun percentTable(key: String, mitVorzeichen: Boolean, wert: (Qualitaet.Jahr) -> Double?) {
                val werte = jahre.map(wert)
                if (werte.all { it == null }) return
                b.block(13.5f) { l, y ->
                    l.text(RAND, y, b.t(key), 8.4f, ExportFarbe.GRAU)
                    werte.forEachIndexed { i, v ->
                        val s = if (v == null) "–" else ExportFormat.percentOf(v, 1, de, mitVorzeichen)
                        l.text(RAND + 150f + (i + 1) * spalte, y, s, 8.4f, if (v == null || !mitVorzeichen) ExportFarbe.TEXT else signColor(v), false, SeitenAusrichtung.RECHTS)
                    }
                    l.lineFor(RAND, y + 11f, BREITE - RAND, y + 11f, ExportFarbe.LINIE, 0.5f)
                }
            }
            percentTable("bilanz.gewinnAnteil", false) { j -> FinanzAnalyse084.commonSizePercent(j.nettogewinn, j.umsatz) }
            if (!finanz) percentTable("bilanz.fcfAnteil", false) { j -> FinanzAnalyse084.commonSizePercent(j.freierCashflow, j.umsatz) }
            percentTable("bilanz.umsatzYoy", true) { j -> FinanzAnalyse084.yoyPercent(j.umsatz, previousYear(j)?.umsatz) }
            percentTable("bilanz.gewinnYoy", true) { j -> FinanzAnalyse084.yoyPercent(j.nettogewinn, previousYear(j)?.nettogewinn) }
            b.endOf()
            if (!finanz) jahre.lastOrNull { j -> (j.zinsaufwand ?: 0.0) != 0.0 && (j.gesamtschulden ?: 0.0) > 0.0 }?.let { j ->
                val satz = kotlin.math.abs(j.zinsaufwand ?: 0.0) / (j.gesamtschulden ?: 1.0) * 100.0
                if (isPlausibleInterestRate(satz)) {
                    // if the provider reports no interest expense for the latest year (Apple from 2024), the rate applies to the year in which it does report it, and that is stated
                    jahre.lastOrNull()?.takeIf { it.ende != j.ende }?.let { neu -> b.noteOf(b.t("bilanz.zinsAelter", yearFor(neu.ende), yearFor(j.ende))) }
                    b.noteOf(b.t("bilanz.zinssatz", ExportFormat.numberFrom(satz, 1, de), yearFor(j.ende)))
                    // which debt is in the rate: total debt per provider, with breakdown as far as it adds up
                    val gesamt = j.gesamtschulden ?: 0.0
                    fun withUnit(v: Double) = moneyText(v) + " " + (einheitName + " " + waehrung).trim()
                    val kz = j.kurzfristFinanzschulden
                    val lg = j.langfristSchulden
                    if (kz != null && lg != null && kz + lg < gesamt * 0.98) b.noteOf(b.t("bilanz.zinsPosten", withUnit(gesamt), withUnit(kz), withUnit(lg), withUnit(gesamt - kz - lg), yearFor(j.ende)))
                    else b.noteOf(b.t("bilanz.zinsPostenKurz", withUnit(gesamt), yearFor(j.ende)))
                }
            }
            b.y += 6f
            if (jahre.any { it.umsatz != null || it.nettogewinn != null }) {
                // [0.84] if profit and cash flow are below half of revenue, they are in a second chart with its own scale
                val umsatzMax = jahre.mapNotNull { it.umsatz }.maxOfOrNull { abs(it) } ?: 0.0
                val andereMax = (jahre.mapNotNull { it.nettogewinn } + (if (finanz) emptyList() else jahre.mapNotNull { it.freierCashflow })).maxOfOrNull { abs(it) } ?: 0.0
                val getrennt = umsatzMax > 0.0 && andereMax > 0.0 && andereMax < 0.5 * umsatzMax
                val reihenAndere = listOf(b.t("bilanz.gewinn") to jahre.map { it.nettogewinn }) +
                    (if (finanz) emptyList() else listOf(b.t("bilanz.fcf") to jahre.map { it.freierCashflow }))
                if (getrennt) {
                    b.block(130f) { l, y ->
                        groupedBars(l, RAND, y, INNEN, 78f, namen, listOf(b.t("bilanz.umsatz") to jahre.map { it.umsatz }), listOf(ExportFarbe.BLAU), de, { moneyText(it) }, b.t("bilanz.negativ"))
                    }
                    b.block(130f) { l, y ->
                        groupedBars(l, RAND, y, INNEN, 78f, namen, reihenAndere, listOf(ExportFarbe.GRUEN, ExportFarbe.AMBER), de, { moneyText(it) }, b.t("bilanz.negativ"))
                    }
                } else b.block(130f) { l, y ->
                    groupedBars(
                        l, RAND, y, INNEN, 78f, namen,
                        listOf(b.t("bilanz.umsatz") to jahre.map { it.umsatz }) + reihenAndere,
                        listOf(ExportFarbe.BLAU, ExportFarbe.GRUEN, ExportFarbe.AMBER), de, { moneyText(it) }, b.t("bilanz.negativ"),
                    )
                }
            }
        }
        d.kapital?.let { buildCapitalReport(b, it, finanz) }
        if (finanz && d.jahre.isNotEmpty()) b.zeile(b.t("bilanz.pioAltmanGruppe"), b.t("finanz.wenig"), ExportFarbe.GRAU)
        d.fdic?.let { fdicReport(b, it) }
        d.piotroski?.let { p ->
            // the nine checks stand together on one page
            b.placeFor(52f + 13f * p.pruefungen.size)
            b.unter(b.t("bilanz.piotroski", p.score.toString(), p.pruefungen.size.toString(), yearFor(p.jahr)))
            b.noteOf(b.t("pt.erklaerung"))
            for (pr in p.pruefungen) {
                b.block(13f) { l, y ->
                    l.drawBox(RAND, y + 0.5f, 9f, 9f, checkColor(pr.erfuellt), radius = 2f)
                    l.text(RAND + 15f, y, b.t("pt." + pr.punkt.name), 8.4f)
                    l.text(BREITE - RAND, y, b.t(if (pr.erfuellt == true) "pt.ja" else if (pr.erfuellt == false) "pt.nein" else "pt.offen"), 8.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                }
            }
            b.y += 4f
        }
        d.altman?.let { a ->
            b.unter(b.t("bilanz.altman"))
            b.zeile(b.t("bilanz.altmanWert"), ExportFormat.numberFrom(a.z, 2, de) + ", " + zoneLabel(a.zone, de), zoneColor(a.zone))
            b.noteOf(b.t("bilanz.altmanHinweis"))
            d.piotroski?.let { p ->
                if ((p.score >= 7 && a.zone == Qualitaet.Zone.GEFAEHRDET) || (p.score <= 3 && a.zone == Qualitaet.Zone.SICHER)) b.noteOf(b.t("bilanz.pioAltman"))
            }
        }
        val dupont = FinanzAnalyse084.dupontYears(d.jahre)
        if (dupont.isNotEmpty()) dupontRows(b, dupont)
        if (!finanz) SegmentQualitaet.earningsQuality(d.jahre)?.let { earningsQualityRows(b, it) }
    }

    // [0.85 F-1] compact DuPont ROE decomposition (net margin x asset turnover x financial leverage = ROE), computed locally from d.jahre
    private fun dupontRows(b: Bau, jahre: List<FinanzAnalyse084.DupontJahr>) {
        val de = b.de
        fun fx(key: String) = app.tryfolio.i18n.Finanz084Texte.text(de, key)
        b.unter(fx("dupont.titel"))
        val rRoe = BREITE - RAND
        val rHebel = rRoe - 90f
        val rUmschlag = rHebel - 90f
        val rMarge = rUmschlag - 90f
        b.headerOf(13f, jahre.size * 13.5f, 13.5f) { l, y ->
            l.text(RAND, y, b.t("dupont.jahrSpalte"), 7.6f, ExportFarbe.GRAU, true)
            l.text(rMarge, y, fx("dupont.kopf.marge"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            l.text(rUmschlag, y, fx("dupont.kopf.umschlag"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            l.text(rHebel, y, fx("dupont.kopf.hebel"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            l.text(rRoe, y, fx("dupont.kopf.roe"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
        }
        for (j in jahre.reversed()) {
            val roeFarbe = when {
                j.roePct >= 15.0 -> ExportFarbe.GRUEN
                j.roePct < 0.0 -> ExportFarbe.ROT
                else -> ExportFarbe.TEXT
            }
            b.block(13.5f) { l, y ->
                l.text(RAND, y, j.jahr, 8.4f, ExportFarbe.GRAU)
                l.text(rMarge, y, ExportFormat.percentOf(j.nettomargePct, 1, de), 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                l.text(rUmschlag, y, ExportFormat.numberFrom(j.kapitalumschlag, 2, de) + "×", 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                l.text(rHebel, y, ExportFormat.numberFrom(j.finanzhebel, 2, de) + "×", 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                l.text(rRoe, y, ExportFormat.percentOf(j.roePct, 1, de), 8.4f, roeFarbe, true, SeitenAusrichtung.RECHTS)
                l.lineFor(RAND, y + 11f, BREITE - RAND, y + 11f, ExportFarbe.LINIE, 0.5f)
            }
        }
        b.endOf()
        b.noteOf(b.t("dupont.hinweis"))
    }

    // [0.85 F-1] compact FDIC US bank quality in the banks section (where Piotroski/Altman/cash flow are omitted)
    private fun fdicReport(b: Bau, k: app.tryfolio.market.FdicApi.Kennzahlen) {
        val de = b.de
        fun tx(key: String, vararg w: String) = app.tryfolio.i18n.BankFx084Texte.text(de, key, *w)
        b.unter(tx("fdic.titel"))
        val ortStaat = listOf(k.name, k.staat).filter { it.isNotBlank() }.joinToString(", ")
        val kopf = listOf(ortStaat, k.berichtQuartal).filter { it.isNotBlank() }.joinToString(", ")
        if (kopf.isNotBlank()) b.noteOf(kopf)
        k.nimPct?.let { v ->
            val farbe = when { v >= 3.0 -> ExportFarbe.GRUEN; v < 1.5 -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            b.zeile(tx("fdic.nim"), ExportFormat.percentOf(v, 2, de), farbe)
        }
        k.nplPct?.let { v ->
            val farbe = when { v < 1.0 -> ExportFarbe.GRUEN; v >= 2.0 -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            b.zeile(tx("fdic.npl"), ExportFormat.percentOf(v, 2, de), farbe)
        }
        k.nettoAbschreibungenTsd?.let { tsd ->
            val betrag = ExportFormat.compacted(tsd * 1_000.0, de) + " USD"
            val zusatz = k.abschreibungsQuotePct?.let { " (" + tx("fdic.abschreibungQuote", ExportFormat.percentOf(it, 2, de)) + ")" }.orEmpty()
            b.zeile(tx("fdic.abschreibung"), betrag + zusatz)
        }
        k.tier1LeveragePct?.let { v ->
            val farbe = when { v >= 8.0 -> ExportFarbe.GRUEN; v < 5.0 -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            b.zeile(tx("fdic.tier1"), ExportFormat.percentOf(v, 2, de), farbe)
        }
        k.bilanzsummeTsd?.let { tsd ->
            b.zeile(tx("fdic.bilanzsumme"), ExportFormat.compacted(tsd * 1_000.0, de) + " USD")
        }
        k.roaPct?.let { v ->
            val farbe = when { v >= 1.0 -> ExportFarbe.GRUEN; v < 0.5 -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            b.zeile(tx("fdic.roa"), ExportFormat.percentOf(v, 2, de), farbe)
        }
        b.noteOf(tx("fdic.info"))
    }

    // [0.83] capital use and debt maturities as rows in the balance sheet chapter (SEC, US dollars). The free cash flow of the annual table
    // serves as a cross-check: if the SEC one differs from it by more than five percent, the rows with free cash flow are dropped.
    private fun buildCapitalReport(b: Bau, roh: Kapitalverwendung.Ergebnis, finanz: Boolean) {
        val de = b.de
        val w = b.d.jahreWaehrung.ifBlank { b.d.waehrung }
        if (w.isNotBlank() && w != "USD") return
        val k = Kapitalverwendung.displayOf(roh, finanz) { ende ->
            b.d.jahre.firstOrNull { Kapitalverwendung.isSameFiscalYear(it.ende, ende) }?.let { Runde18.unleveredCashFlow(it.freierCashflow, it.cashflow, it.capex) }
        } ?: return
        fun tx(key: String, vararg a: String) = app.tryfolio.i18n.Kapital083Texte.text(de, key, *a)
        fun moneyText(v: Double) = ExportFormat.compacted(v, de) + " USD"
        fun pct(v: Double) = ExportFormat.percentOf(v, if (abs(v) >= 10.0) 0 else 1, de, true)
        if (k.jahre.isNotEmpty()) {
            b.unter(tx("p.titel"))
            k.satz?.let { s -> app.tryfolio.i18n.Kapital083Texte.sentenceOrRate(de, s, ::pct, ::moneyText)?.let { b.drawParagraph(it, 8.6f) } }
            val jahre = k.jahre
            val spalte = (INNEN - 150f) / jahre.size
            val namen = jahre.map { yearFor(it.ende) }
            b.headerOf(14f, 13.5f * 5f) { l, y -> namen.forEachIndexed { i, n -> l.text(RAND + 150f + (i + 1) * spalte, y, n, 8f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS) } }
            fun zeile(key: String, wert: (Kapitalverwendung.Jahr) -> String?) {
                val werte = jahre.map(wert)
                if (werte.all { it == null }) return
                b.block(13.5f) { l, y ->
                    l.text(RAND, y, tx(key), 8.4f, ExportFarbe.GRAU)
                    werte.forEachIndexed { i, v -> l.text(RAND + 150f + (i + 1) * spalte, y, v ?: "–", 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS) }
                    l.lineFor(RAND, y + 11f, BREITE - RAND, y + 11f, ExportFarbe.LINIE, 0.5f)
                }
            }
            zeile("p.aktien") { j -> j.aktien?.let { ExportFormat.numberFrom(it / 1e9, 2, de) } }
            zeile("p.aktienPct") { j -> j.aktienPct?.let { ExportFormat.percentOf(it, 1, de, true) } }
            zeile("p.verg") { j -> j.verguetungAnteil?.let { ExportFormat.percentOf(it, 1, de) } }
            zeile("p.fcf") { j -> j.fcfNachVerguetung?.let { moneyText(it) } }
            b.endOf()
            b.noteOf(tx("p.quelle", ExportFormat.iso(jahre.last().ende, de)))
        }
        k.faelligkeit?.let { f ->
            b.unter(tx("p.faellig"))
            val basis = f.ende.take(4).toIntOrNull()
            f.jahre.forEachIndexed { i, v -> b.zeile((basis?.let { (it + 1 + i).toString() } ?: "+${i + 1}"), moneyText(v)) }
            b.zeile(tx("p.faellig.summe"), moneyText(f.summe))
            f.danach?.let { b.zeile(tx("p.faellig.danach"), moneyText(it)) }
            f.kasse?.let { b.zeile(tx("p.faellig.kasse"), moneyText(it)) }
            f.fcf?.let { b.zeile(tx("p.faellig.fcf"), moneyText(it)) }
            // the two numbers of the coverage come first so that it can be recalculated (funds divided by maturities within two years)
            f.mittel?.takeIf { f.faellig2 > 0.0 }?.let { m ->
                b.zeile(tx("p.faellig.mittel"), moneyText(m))
                b.zeile(tx("p.faellig.zwei"), moneyText(f.faellig2))
            }
            if (f.faellig2 <= 0.0) { if (f.mittel != null) b.zeile(tx("p.faellig.deckung"), tx("f.deckung.keine")) }
            else f.deckung?.let { b.zeile(tx("p.faellig.deckung"), ExportFormat.numberFrom(it, 1, de) + "×") }
            b.noteOf(tx("p.faellig.quelle", ExportFormat.iso(f.ende, de)))
        }
    }

    // ---- Valuation

    private fun valuationOf(b: Bau) {
        valuationFigures(b)
        historyData(b)
    }

    private fun valuationFigures(b: Bau) {
        val d = b.d
        val de = b.de
        val m = d.multiplikatoren ?: ExportDaten.Multiplikatoren()
        b.exportChapters(b.t("kap.bewertung"))
        fun multiplyBy(v: Double?) = v?.takeIf { it.isFinite() }?.let { ExportFormat.numberFrom(it, 1, de) + "×" }
        if (m.kgv != null || m.kuv != null || m.evEbitda != null) b.noteOf(b.t("bew.zeitraum", d.jahre.lastOrNull()?.ende?.let { ExportFormat.iso(displayYearEnd(d.letztesJahrEnde, it), de) } ?: b.t("nichtDa")))
        multiplyBy(m.kgv)?.let { b.zeile(b.t("bew.kgv"), it) }
        multiplyBy(m.kgvErwartet)?.let { b.zeile(b.t(if (m.kgvErwartetGeschaetzt) "bew.kgvErwGeschaetzt" else "bew.kgvErw"), it) }
        m.kgvErwartetAus?.let { b.noteOf(b.t("bew.erwartetAus", ExportFormat.numberFrom(it, 1, de))) }
        multiplyBy(m.kbv)?.let { b.zeile(b.t("bew.kbv"), it) }
        multiplyBy(m.kuv)?.let { b.zeile(b.t("bew.kuv"), it) }
        multiplyBy(m.evEbitda)?.let { b.zeile(b.t("bew.evEbitda"), it) }
        m.gewinnJeAktie?.let { b.zeile(b.t("bew.eps"), ExportFormat.numberFrom(it, 2, de) + " " + d.jahreWaehrung.ifBlank { d.waehrung }) }
        val letzterGewinn = d.jahre.lastOrNull { it.nettogewinn != null }
        if ((m.gewinnJeAktie ?: 0.0) < 0.0 && (letzterGewinn?.nettogewinn ?: 0.0) > 0.0) {
            b.noteOf(b.t("bew.epsKonflikt", ExportFormat.compacted(letzterGewinn?.nettogewinn ?: 0.0, de) + " " + d.jahreWaehrung.ifBlank { d.waehrung }, yearFor(letzterGewinn?.ende.orEmpty())))
        }
        if (m.kgv == null && (m.gewinnJeAktie ?: 0.0) < 0.0) b.noteOf(b.t("bew.keinKgv"))
        m.unternehmenswert?.let {
            b.zeile(b.t("bew.ev"), ExportFormat.compacted(it, de) + " " + d.waehrung)
            if (d.jahreWaehrung.isNotBlank() && d.jahreWaehrung != d.waehrung) b.noteOf(b.t("bew.evStand"))
            // [RM-32] deposits and loans are part of the business for banks and insurers: the enterprise value says little there
            if (Qualitaet.isExcludedByTemplate(d.sektor, d.branche)) b.noteOf(b.t("bew.evBank"))
        }
        // the US industry average says nothing for banks and insurers: instead of the number, the note
        m.brancheKgv?.let {
            val label = b.t(if (m.brancheDamodaran) "modelle.brancheDamodaran" else "bew.brancheQuelle")
            if (Qualitaet.isExcludedByTemplate(d.sektor, d.branche)) b.zeile(label, b.t("finanz.wenig"), ExportFarbe.GRAU) else b.zeile(label, ExportFormat.numberFrom(it, 1, de) + "×")
        }
        if (d.multiplikatoren != null) {
            val fehlen = missingMetrics(m, de)
            if (fehlen.isNotEmpty()) b.noteOf(b.t("bew.nichtDa", fehlen.joinToString(", ")))
        }
        pricedInGrowth(d)?.let { (e, ziel) ->
            b.unter(b.t("bew.dcfTitel"))
            b.zeile(b.t("bew.dcf"), ExportFormat.percentOf(e.wachstum, 1, de) + b.t("bew.paSuffix"))
            pastGrowthValue(d)?.let { g ->
                // an upward outlier (above 30 % per year) often comes from a weak base year: no color, with note
                b.zeile(pastYears(d)?.let { (von, bis) -> b.t("bew.bisherZeit", von, bis) } ?: b.t("bew.bisher"), ExportFormat.percentOf(g, 1, de, true) + b.t("bew.paSuffix"), if (g > 30.0) ExportFarbe.TEXT else signColor(g))
                if (g > 30.0) b.noteOf(b.t("bew.bisherAusreisser"))
                pastYears(d)?.let { (von, bis) -> b.noteOf(b.t("bew.bisherHinweis", von, bis)) }
            }
            b.noteOf(b.t("bew.dcfAnnahmen", ExportFormat.numberFrom(ziel, 0, de)))
        }
        // the short version on page 1 already shows the Analysten box with all numbers: no repetition
        d.analysten?.takeIf { b.t("card.analysten") !in b.kurzGezeigt }?.let { a ->
            b.unter(b.t("card.analysten"))
            if (a.anzahl > 0) b.zeile(b.t("an.anzahl"), a.anzahl.toString())
            a.note?.takeIf { it in 1.0..5.0 }?.let { b.zeile(b.t("an.note"), b.t("an.noteWert", ExportFormat.numberFrom(it, 1, de)) + ", " + b.t("an.wort." + gradeLevel(it))) }
            val zw = a.waehrung.ifBlank { d.waehrung }
            a.zielMittel?.takeIf { it > 0 }?.let { z ->
                val eur = if (a.waehrung.isBlank()) euroValueText(d, z, de) else null
                b.zeile(b.t("an.ziel"), ExportFormat.priceFor(z, de) + " " + zw + (eur?.let { " ($it)" } ?: ""))
                if (eur != null && d.aenderung == null) b.noteOf(fxText(d, de))
                d.kurs?.takeIf { it > 0 && a.waehrung.isBlank() }?.let { k -> b.zeile(b.t("an.abstand"), ExportFormat.shareOf(z / k - 1.0, 1, de, true), signColor(z / k - 1.0)) }
                if (areTargetsStale(d)) b.noteOf(b.t("an.veraltet"))
            }
            val tief = a.zielTief; val hoch = a.zielHoch
            if (tief != null && hoch != null && hoch > tief) b.zeile(b.t("an.spanne"), ExportFormat.priceFor(tief, de) + (if (de) " bis " else " to ") + ExportFormat.priceFor(hoch, de) + " " + zw)
            if (a.anzahl in 1..4) b.noteOf(pluralText(b.de, "an.wenige", a.anzahl))
        }
        revisionRows(b)
    }

    // [0.83] estimate revisions as rows below the analysts (also shown when the short version shows the Analysten box)
    private fun revisionRows(b: Bau) {
        val zeilen = b.d.revisionen
        if (zeilen.isEmpty()) return
        val de = b.de
        fun tx(k: String, vararg w: String) = Erwartung083Texte.text(de, k, *w)
        b.unter(tx("rev.titel"))
        for (z in zeilen) {
            val p = z.prozent90?.let { ExportFormat.shareOf(it / 100.0, 1, de, true) }.orEmpty()
            val text = when (z.richtung) {
                Revisionen.Richtung.STEIGEND -> tx("rev.steigend", p).trim()
                Revisionen.Richtung.FALLEND -> tx("rev.fallend", p).trim()
                Revisionen.Richtung.UNVERAENDERT -> if (p.isBlank()) tx("rev.gleich") else tx("rev.gleichMit", p)
                null -> null
            }
            val farbe = when (z.richtung) { Revisionen.Richtung.STEIGEND -> ExportFarbe.GRUEN; Revisionen.Richtung.FALLEND -> ExportFarbe.ROT; else -> ExportFarbe.TEXT }
            val titel = tx(if (z.laufendesJahr) "rev.0y" else "rev.1y") + (z.jahr?.let { " (" + it + ")" } ?: "")
            if (text != null) b.zeile(titel, text, farbe)
            if (z.hoch7 != null && z.runter7 != null) b.zeile(titel + ", " + tx("rev.z7"), tx("rev.zahl", z.hoch7.toString(), z.runter7.toString()))
            if (z.hoch30 != null && z.runter30 != null) b.zeile(titel + ", " + tx("rev.z30"), tx("rev.zahl", z.hoch30.toString(), z.runter30.toString()))
        }
        b.noteOf(tx("rev.berichtHinweis"))
    }

    // [0.83] price factors in the market chapter: one row per factor with beta and R²
    private fun priceFactorRows(b: Bau, kf: Kursfaktoren.Ergebnis) {
        val de = b.de
        fun tx(k: String, vararg w: String) = Erwartung083Texte.text(de, k, *w)
        // the beta to the index is already in the report under the scenarios, here only interest rates, dollar and oil
        val rest = kf.betas.filter { it.faktor != Kursfaktoren.Faktor.INDEX }
        if (rest.isEmpty()) return
        b.unter(tx("kf.titel"))
        for (x in rest) {
            val titel = when (x.faktor) {
                Kursfaktoren.Faktor.INDEX -> tx("kf.index", kf.index)
                Kursfaktoren.Faktor.ZINS -> tx("kf.zins")
                Kursfaktoren.Faktor.DOLLAR -> tx("kf.dollar")
                Kursfaktoren.Faktor.OEL -> tx("kf.oel")
            }
            val wert = if (x.faktor == Kursfaktoren.Faktor.ZINS) tx("kf.zinsWert", ExportFormat.numberFrom(Kursfaktoren.effectPercent(x), 1, de)) else ExportFormat.numberFrom(x.beta, 2, de)
            b.zeile(titel, tx("kf.berichtZeile", wert, ExportFormat.numberFrom(x.r2, 2, de)))
        }
        b.noteOf(tx("kf.berichtHinweis"))
    }

    private fun modelsOf(b: Bau) {
        b.exportChapters(b.t("kap.modelle"))
        val d = b.d
        d.urteil?.let { u ->
            val knapp = b.t("urteil.titel") in b.kurzGezeigt
            val h = drawVerdict(Leinwand(), 0f, 0f, INNEN, u, d, b.de, knapp = knapp)
            b.block(h + 6f) { l, y -> drawVerdict(l, RAND, y, INNEN, u, d, b.de, knapp = knapp) }
        }
        scaleSection(b)
        if (d.modelle.isEmpty()) return
        val c1 = 150f
        val c2 = 105f
        // wrap the lines in advance: the table stays together on one page if it fits
        class Zeile(val z1: List<String>, val z2: List<String>, val zA: List<String>, val z3: List<String>, val h: Float)
        val zeilen = d.modelle.map { m ->
            val z1 = ExportSchrift.wrapText(ExportSchrift.tidyUp(m.modell), 8.4f, true, c1 - 8f)
            val z2 = ExportSchrift.wrapText(ExportSchrift.tidyUp(m.wert), 8.4f, true, c2 - 8f)
            val zA = if (m.abstand.isBlank()) emptyList() else ExportSchrift.wrapText(ExportSchrift.tidyUp(m.abstand), 7.4f, false, c2 - 8f)
            val z3 = ExportSchrift.wrapText(ExportSchrift.tidyUp(m.annahmen), 7.6f, false, INNEN - c1 - c2)
            Zeile(z1, z2, zA, z3, max(max(z1.size * 11f, z2.size * 11f + zA.size * 9.5f), z3.size * 10f) + 6f)
        }
        // [0.82] a small table stays entirely on one page, a large one starts with header and two rows and repeats the header on the next page
        b.headerOf(14f, zeilen.sumOf { it.h.toDouble() }.toFloat(), zeilen.firstOrNull()?.h ?: 30f) { l, y ->
            l.text(RAND, y, b.t("modelle.modell"), 8f, ExportFarbe.GRAU, true)
            l.text(RAND + c1, y, b.t("modelle.wert"), 8f, ExportFarbe.GRAU, true)
            l.text(RAND + c1 + c2, y, b.t("modelle.annahmen"), 8f, ExportFarbe.GRAU, true)
        }
        for (zl in zeilen) {
            b.block(zl.h) { l, y ->
                zl.z1.forEachIndexed { i, s -> l.text(RAND, y + i * 11f, s, 8.4f, ExportFarbe.TEXT, true) }
                zl.z2.forEachIndexed { i, s -> l.text(RAND + c1, y + i * 11f, s, 8.4f, ExportFarbe.TEXT, true) }
                zl.zA.forEachIndexed { i, s -> l.text(RAND + c1, y + zl.z2.size * 11f + i * 9.5f, s, 7.4f, ExportFarbe.GRAU) }
                zl.z3.forEachIndexed { i, s -> l.text(RAND + c1 + c2, y + i * 10f, s, 7.6f, ExportFarbe.GRAU) }
                l.lineFor(RAND, y + zl.h - 2.5f, BREITE - RAND, y + zl.h - 2.5f, ExportFarbe.LINIE, 0.5f)
            }
        }
        b.endOf()
        if (d.modelle.any { it.abstand.isNotBlank() }) b.noteOf(b.t("modelle.margeHinweis"))
        b.noteOf(b.t("modelle.hinweis"))
        for (n in d.modellNotizen) b.noteOf(n)
        val epsText = b.t("modelle.epsSchluessel")
        val epsWerte = d.modelle.mapNotNull { m -> val i = m.annahmen.indexOf(epsText); if (i < 0) null else m.annahmen.substring(i + epsText.length).trim().substringBefore(' ').trimEnd(',') }.toSet() +
            listOfNotNull(d.multiplikatoren?.gewinnJeAktie?.let { ExportFormat.numberFrom(it, 2, b.de) })
        if (epsWerte.size >= 2) b.noteOf(b.t("modelle.epsHinweis"))
        // calculation of the rating and limits of the method
        d.urteil?.let { u ->
            if (u.herleitung.isNotEmpty()) {
                b.unter(BewertungsmodelleTexte.text(b.de, "herl.titel"))
                b.paragraphList(u.herleitung.map { "• " + it }, 8f)
            }
            if (u.grenzen.isNotEmpty()) {
                b.unter(BewertungsmodelleTexte.text(b.de, "grenzen.titel"))
                b.paragraphList(u.grenzen.map { "• " + it }, 8f)
            }
        }
    }

    // ---- Scale with its points

    // weight or sum with one decimal place if the second is zero
    private fun weightOf(v: Double, de: Boolean): String = ExportFormat.numberFrom(v, if (Math.round(v * 100.0) % 10L == 0L) 1 else 2, de)

    // the scale that shifts the rating thresholds, with every point and its weight so the sum can be recalculated
    private fun scaleSection(b: Bau) {
        val w = b.d.waage ?: return
        if (w.punkte.isEmpty()) return
        val de = b.de
        // title, explanation, column header and the first points stay together
        b.placeFor(110f)
        b.unter(b.t("waage.titel"))
        b.noteOf(b.t("waage.erklaerung"))
        val sortiert = w.punkte.sortedWith(compareByDescending<ExportDaten.WaagePunkt> { it.dafuer }.thenByDescending { it.gewicht })
        fun wrappedPointLines(p: ExportDaten.WaagePunkt) = ExportSchrift.wrapText(ExportSchrift.tidyUp(p.text), 8.2f, false, INNEN - 60f)
        // header row "Gewicht" repeats on every page the table runs onto
        b.headerOf(13f, sortiert.sumOf { (max(1, wrappedPointLines(it).size) * 10.8f + 4f).toDouble() }.toFloat(), 14.8f) { l, y -> l.text(BREITE - RAND, y, b.t("waage.gewicht"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS) }
        for (p in sortiert) {
            val zeilen = wrappedPointLines(p)
            val h = max(1, zeilen.size) * 10.8f + 4f
            b.block(h) { l, y ->
                val farbe = if (p.dafuer) ExportFarbe.GRUEN else ExportFarbe.ROT
                l.drawTriangle(RAND + 4f, y + 4.8f, 6.5f, p.dafuer, farbe)
                zeilen.forEachIndexed { i, s -> l.text(RAND + 14f, y + i * 10.8f, s, 8.2f) }
                l.text(BREITE - RAND, y, weightOf(p.gewicht, de), 8.2f, farbe, true, SeitenAusrichtung.RECHTS)
            }
        }
        b.endOf()
        b.zeile(b.t("waage.summeDafuer"), weightOf(w.dafuer, de), ExportFarbe.GRUEN)
        b.zeile(b.t("waage.summeDagegen"), weightOf(w.dagegen, de), ExportFarbe.ROT)
        b.drawParagraph(b.t("waage.rechnung", weightOf(w.dafuer, de), weightOf(w.dagegen, de), ExportFormat.signedText(w.wert.toDouble(), 0, de), w.punkte.size.toString()), 8.2f)
    }

    // ---- Dividend

    private fun dividendOf(b: Bau) {
        val v = b.d.dividende ?: return
        val a = dividendDisplay(b.d) ?: return
        val de = b.de
        val dw = a.waehrung
        // table, heading and chart stay together on one page (otherwise the chapter starts on the next one)
        if (v.jahre.size >= 2) {
            val zeilen = listOf(a.rendite, a.jeAktie, a.quote).count { it != null } + growthRows(v).size + (if (v.jahreErhoeht > 0) 1 else 0) + (if (v.naechsterExTag != null) 1 else 0)
            b.placeFor(30f + zeilen * 13.5f + 19f + 70f + 40f)
        }
        b.exportChapters(b.t("kap.dividende"))
        a.rendite?.let { b.zeile(b.t("div.rendite"), ExportFormat.percentOf(it, 2, de)) }
        a.jeAktie?.let { b.zeile(b.t("div.jeAktie"), ExportFormat.numberFrom(it, dividendDecimals(it), de) + " " + dw) }
        a.quote?.let { b.zeile(b.t("div.quote"), ExportFormat.percentOf(it, if (it < 10.0) 1 else 0, de)) }
        if (!Qualitaet.isExcludedByTemplate(b.d.sektor, b.d.branche)) SegmentQualitaet.cashCoverage(b.d.jahre)?.let { coverageRows(b, it) }
        growthRows(v).forEach { (k, w) -> b.zeile(b.t(k), ExportFormat.percentOf(w, 1, de, true) + b.t("bew.paSuffix"), signColor(w)) }
        if (v.jahreErhoeht > 0) b.zeile(b.t("div.erhoeht"), v.jahreErhoeht.toString())
        v.naechsterExTag?.let { b.zeile(b.t("div.exTag"), ExportFormat.dateOf(it, de)) }
        if (v.jahre.size >= 2) {
            b.unter(b.t("div.jahre", dw))
            b.block(70f) { l, y -> yearlyBars(l, RAND, y, INNEN, 52f, DividendenUeberblick.withZeroYears(v.jahre).takeLast(8), de, a.faktor, a.laufend) }
            if (a.laufend != null) b.noteOf(b.t("div.laufend", a.laufend.first.toString()))
            if (a.sprung && a.jeAktie != null) {
                val letztes = (v.jahre.lastOrNull()?.second ?: 0.0) * a.faktor
                b.noteOf(b.t("div.sprung", ExportFormat.numberFrom(a.jeAktie, dividendDecimals(a.jeAktie), de) + " " + dw, ExportFormat.numberFrom(letztes, dividendDecimals(letztes), de) + " " + dw))
            }
            b.noteOf(b.t("div.zeitraum"))
            // a year far above the others (special dividend?) is named
            DividendenUeberblick.peakYear(v.jahre.takeLast(8))?.let { b.noteOf(b.t("div.ausreisser", it.toString())) }
        }
    }

    // ---- Scenarios

    private fun scenarioList(b: Bau) {
        scenarioFigures(b)
        eventList(b)
    }

    private fun scenarioFigures(b: Bau) {
        val s = b.d.szenarien ?: return
        val de = b.de
        b.exportChapters(b.t("kap.szenarien"))
        b.noteOf(b.t("sz.hinweis"))
        s.beta?.let { b.zeile(b.t("sz.beta"), ExportFormat.numberFrom(it, 2, de)); b.noteOf(b.t("sz.betaHinweis")) }
        val mitZahl = s.zeilen.filter { it.von != null && it.bis != null }
        if (mitZahl.isNotEmpty()) {
            b.unter(b.t("sz.stress"))
            val skala = mitZahl.maxOf { max(abs(it.von ?: 0.0), abs(it.bis ?: 0.0)) }.coerceAtLeast(0.01)
            val labelB = 150f
            val rechtsB = 92f
            val flaeche = INNEN - labelB - rechtsB
            for (z in mitZahl) {
                val von = z.von ?: 0.0; val bis = z.bis ?: 0.0
                b.block(15f) { l, y ->
                    l.text(RAND, y, z.bezeichnung, 8.4f)
                    val x0 = RAND + labelB
                    val mitte = x0 + flaeche / 2f
                    l.drawBox(x0, y + 2f, flaeche, 6f, ExportFarbe.KARTE, radius = 3f)
                    val a = (mitte + (von / skala) * flaeche / 2f).toFloat()
                    val e = (mitte + (bis / skala) * flaeche / 2f).toFloat()
                    val farbe = if (bis <= 0) ExportFarbe.ROT else if (von >= 0) ExportFarbe.GRUEN else ExportFarbe.AMBER
                    l.drawBox(min(a, e), y + 2f, max(2f, abs(e - a)), 6f, farbe, radius = 2f)
                    l.lineFor(mitte, y, mitte, y + 10f, ExportFarbe.GRAU, 0.7f)
                    val (lo, hi) = if (von <= bis) von to bis else bis to von
                    l.text(BREITE - RAND, y, ExportFormat.shareOf(lo, 0, de, true) + (if (de) " bis " else " to ") + ExportFormat.shareOf(hi, 0, de, true), 8.2f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
        }
        val ohneZahl = s.zeilen.filter { it.von == null || it.bis == null }
        if (ohneZahl.isNotEmpty()) {
            b.unter(b.t("sz.richtung"))
            for (z in ohneZahl) {
                b.block(14f) { l, y ->
                    l.text(RAND, y, z.bezeichnung, 8.4f)
                    if (z.richtung != 0) {
                        l.drawTriangle(BREITE - RAND - 4f, y + 5f, 7f, z.richtung > 0, if (z.richtung > 0) ExportFarbe.GRUEN else ExportFarbe.ROT)
                        l.text(BREITE - RAND - 12f, y, b.t(if (z.richtung > 0) "sz.mit" else "sz.gegen"), 8.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    } else l.text(BREITE - RAND, y, b.t("sz.keinBeleg"), 8.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                }
            }
        }
        val krisen = s.krisen.filter { it.aktie != null }
        if (krisen.isNotEmpty()) {
            b.unter(b.t("sz.krisen"))
            val skala = krisen.maxOf { max(abs(it.aktie ?: 0.0), abs(it.markt ?: 0.0)) }.coerceAtLeast(0.05)
            val labelB = 170f
            val spalteB = 52f
            val flaeche = INNEN - labelB - 2 * spalteB - 8f
            b.headerOf(13f, krisen.size * 22f, 22f) { l, y ->
                l.text(BREITE - RAND - spalteB, y, b.t("sz.aktie"), 7.6f, ExportFarbe.BLAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND, y, b.t("sz.markt"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            for (k in krisen) {
                b.block(22f) { l, y ->
                    l.text(RAND, y, k.name, 8.4f)
                    l.text(RAND, y + 10f, k.zeitraum, 7f, ExportFarbe.GRAU)
                    val x0 = RAND + labelB
                    fun barFor(v: Double?, oy: Float, farbe: Int) {
                        if (v == null) return
                        val w = (abs(v) / skala * flaeche).toFloat().coerceAtLeast(1.5f)
                        l.drawBox(x0, y + oy, w, 5f, farbe, radius = 1.5f)
                    }
                    barFor(k.aktie, 1.5f, ExportFarbe.BLAU)
                    barFor(k.markt, 9f, ExportFarbe.GRAU)
                    l.text(BREITE - RAND - spalteB, y + 1f, k.aktie?.let { ExportFormat.shareOf(it, 0, de, true) } ?: "–", 8.2f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND, y + 1f, k.markt?.let { ExportFormat.shareOf(it, 0, de, true) } ?: "–", 8.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                }
            }
            b.endOf()
            b.noteOf(b.t("sz.krisenHinweis"))
            if (krisen.size < ExportRechnung.KRISEN.size) b.noteOf(b.t("sz.krisenFehlen"))
        }
    }

    // ---- Market environment

    private fun marketOf(b: Bau) {
        val m = b.d.markt
        if (m == null && b.d.kegel == null) return
        if (m != null) marketSectionBody(b, m) else b.exportChapters(b.t("kap.markt"))
        forecastCone(b)
    }

    // [0.84] volatility cone: per window (trading days) min to max as a line, 25th to 75th percentile as a box, median as a crossbar, current value as a dot
    private fun forecastCone(b: Bau) {
        val k = b.d.kegel ?: return
        val de = b.de
        val baender = k.baender
        if (baender.size < 2) return
        b.placeFor(60f + 130f)
        b.unter(b.t("kegel.titel"))
        val ref = baender.firstOrNull { it.fenster == 20 } ?: baender.first()
        val lageKey = when (ref.situationOf(ref.aktuell)) { VolaKegel084.Lage.NIEDRIG -> "kegel.niedrig"; VolaKegel084.Lage.HOCH -> "kegel.hoch"; else -> "kegel.normal" }
        b.zeile(b.t("kegel.aktuell", ref.fenster.toString()), ExportFormat.shareOf(ref.aktuell, 1, de))
        b.zeile(b.t("kegel.median", ref.fenster.toString()), ExportFormat.shareOf(ref.median, 1, de))
        b.zeile(b.t("kegel.einordnung"), b.t(lageKey), if (ref.situationOf(ref.aktuell) == VolaKegel084.Lage.NORMAL) ExportFarbe.TEXT else ExportFarbe.AMBER)
        b.block(130f) { l, y ->
            l.drawBox(RAND, y, INNEN, 120f, ExportFarbe.KARTE, null, 6f)
            val hoechst = baender.maxOf { it.max } * 1.08
            val x0 = RAND + 44f
            val breite = INNEN - 44f - 12f
            val oben = y + 12f
            val hoehe = 80f
            fun py(v: Double) = oben + hoehe - ((v / hoechst).toFloat() * hoehe)
            for (f in listOf(0.0, 0.5, 1.0)) {
                val v = hoechst * f
                l.lineFor(x0, py(v), x0 + breite, py(v), ExportFarbe.GRAU_HELL, 0.4f, true)
                l.text(x0 - 3f, py(v) - 3f, ExportFormat.shareOf(v, 0, de), 6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
            }
            val slot = breite / baender.size
            baender.forEachIndexed { i, band ->
                val cx = x0 + slot * (i + 0.5f)
                l.lineFor(cx, py(band.max), cx, py(band.min), ExportFarbe.GRAU, 1f)
                l.drawBox(cx - 9f, py(band.p75), 18f, max(1f, py(band.p25) - py(band.p75)), ExportFarbe.BLAU_HELL, ExportFarbe.BLAU)
                l.lineFor(cx - 9f, py(band.median), cx + 9f, py(band.median), ExportFarbe.BLAU, 1.4f)
                l.drawDisc(cx, py(band.aktuell), 2.6f, ExportFarbe.AMBER)
                l.text(cx, oben + hoehe + 4f, band.fenster.toString(), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
            l.text(x0 + breite / 2f, oben + hoehe + 14f, b.t("kegel.achse"), 6.8f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
        }
        b.noteOf(b.t("kegel.hinweis", k.tageBasis.toString()))
    }

    private fun marketSectionBody(b: Bau, m: ExportDaten.MarktDaten) {
        val de = b.de
        b.exportChapters(b.t("kap.markt"))
        m.indexRendite?.let { b.zeile(b.t("markt.index", m.index, m.indexVon), ExportFormat.shareOf(it, 1, de, true), signColor(it)) }
        m.aktieRendite?.let { b.zeile(b.t("markt.aktie", m.aktieVon), ExportFormat.shareOf(it, 1, de, true), signColor(it)) }
        m.abstand200?.let {
            // below a distance of 0.05 % it says "am Schnitt" in a neutral color, not "0,0 % darunter" in red
            if (isAtAverage(it)) b.zeile(b.t("markt.phase", m.index), b.t("markt.amSchnitt"), ExportFarbe.TEXT)
            else b.zeile(b.t("markt.phase", m.index), b.t(if (it >= 0) "markt.ueber" else "markt.unter", ExportFormat.shareOf(abs(it), 1, de)), if (it >= 0) ExportFarbe.GRUEN else ExportFarbe.ROT)
        }
        m.vix?.let { b.zeile(b.t("markt.vix"), ExportFormat.numberFrom(it, 1, de)) }
        m.zins?.let { b.zeile(b.t("markt.zins"), ExportFormat.percentOf(it, 2, de)) }
        m.kursfaktoren?.let { kf -> priceFactorRows(b, kf) }
        b.noteOf(b.t("markt.hinweis", m.stand.ifBlank { closeAsOf(b.d, b.de) }))
        if (m.index != "S&P 500") b.noteOf(b.t("markt.indexHinweis"))
        if (m.verlaufAktie.size >= 2 && m.verlaufIndex.size >= 2) {
            b.unter(b.t("markt.vergleich", m.index))
            // [0.84] legend: every entry stays whole, if the second no longer fits on the line it goes below and the chart moves down
            val legende = listOf(ExportFarbe.BLAU to b.d.name, ExportFarbe.AMBER to m.index)
            val legendeMaxX = BREITE - RAND - 12f
            val legendeZeile = IntArray(legende.size)
            val legendeX = FloatArray(legende.size)
            run {
                var lx = RAND + 12f
                var zl = 0
                legende.forEachIndexed { i, (_, name) ->
                    val bw = 9f + ExportSchrift.breadthOf(ExportSchrift.tidyUp(name), 7.2f, true)
                    if (lx > RAND + 12f && lx + bw > legendeMaxX) { zl++; lx = RAND + 12f }
                    legendeZeile[i] = zl
                    legendeX[i] = lx
                    lx += bw + 15f
                }
            }
            val legendeExtra = legendeZeile.last() * 10f
            b.block(112f + legendeExtra) { l, y ->
                l.drawBox(RAND, y, INNEN, 98f + legendeExtra, ExportFarbe.KARTE, null, 6f)
                lineChart(
                    l, RAND + 12f + 26f, y + 18f + legendeExtra, INNEN - 24f - 26f, 66f, listOf(m.verlaufIndex to ExportFarbe.AMBER, m.verlaufAktie to ExportFarbe.BLAU), false,
                    achse = { v -> ExportFormat.numberFrom(v, 0, de) },
                )
                // names on the element
                legende.forEachIndexed { i, (farbe, name) ->
                    val ly = y + 5f + legendeZeile[i] * 10f
                    l.drawBox(legendeX[i], ly + 1.5f, 6f, 6f, farbe)
                    l.text(legendeX[i] + 9f, ly, name, 7.2f, ExportFarbe.TEXT, true)
                }
                val yu = y + legendeExtra
                l.text(RAND + 12f, yu + 86f, b.d.kurveVon, 7f, ExportFarbe.GRAU)
                l.text(BREITE - RAND - 12f, yu + 86f, closeAsOf(b.d, b.de), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                l.text(BREITE / 2f, yu + 86f, b.t("markt.basisEnde", ExportFormat.numberFrom(m.verlaufAktie.last(), 0, de), ExportFormat.numberFrom(m.verlaufIndex.last(), 0, de)), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
        }
    }

    // ---- Country

    private fun countryOf(b: Bau) {
        val lr = b.d.landRisiko
        val de = b.de
        b.exportChapters(b.t("kap.land"))
        if (lr != null) {
            b.zeile(b.t("land.land"), lr.name)
            lr.punkte?.let { p ->
                b.zeile(b.t("land.punkte"), b.t("land.punkteWert", ExportFormat.numberFrom(p, 0, de)), countryColor(p))
                b.block(18f) { l, y -> drawCountryScale(l, RAND, y + 2f, INNEN, p) }
                lr.bausteine.firstOrNull { it.first == "BASIS" }?.let { (k, w) -> b.zeile(b.t("land.$k"), ExportFormat.numberFrom(w, 0, de), ExportFarbe.TEXT) }
                for ((k, w) in countryDeductions(lr, true)) b.zeile(b.t("land.$k"), ExportFormat.numberFrom(w, 0, de), if (w < 0.0) ExportFarbe.ROT else ExportFarbe.GRAU)
                b.noteOf(b.t("land.hinweis"))
            }
            if (lr.system.isNotEmpty()) {
                b.unter(b.t("land.system"))
                for (s in lr.system) b.drawParagraph(s, 8.6f)
            }
        }
        // countries of the largest revenue regions (annual report) with their country score
        val ul = b.d.umsatzLaender
        if (ul.isNotEmpty()) {
            b.unter(b.t("land.umsatz"))
            for (u in ul) {
                val p = u.punkte
                b.zeile(
                    b.t("land.umsatzZeile", u.name, ExportFormat.shareOf(u.anteil, if (u.anteil < 0.1) 1 else 0, de)),
                    p?.let { b.t("land.punkteWert", ExportFormat.numberFrom(it, 0, de)) } ?: b.t("nichtDa"), p?.let { countryColor(it) } ?: ExportFarbe.GRAU,
                )
            }
            b.noteOf(b.t("land.umsatzHinweis", ul.first().jahr.toString()))
        }
    }

    // ---- Group

    private fun groupStructure(b: Bau) {
        val k = b.d.konzern
        if (k == null && b.d.basisNetz.isEmpty()) return
        if (k != null) groupSectionBody(b, k) else b.exportChapters(b.t("kap.konzern"))
        // [0.84] without a usable org chart the base network is shown
        if (b.d.basisNetz.isNotEmpty() && k?.modell?.let { isOrgChartUsable(it) } != true) {
            b.unter(b.t("konzern.basis"))
            b.noteOf(b.t("konzern.basisHinweis"))
            for ((rolle, name, wert) in b.d.basisNetz) b.zeile(rolle, if (wert.isBlank()) name else "$name ($wert)")
        }
    }

    private fun groupSectionBody(b: Bau, k: ExportDaten.KonzernDaten) {
        val de = b.de
        b.exportChapters(b.t("kap.konzern"))
        // the leadership list stays together on one page
        b.placeFor(minOf(13.5f * ((if (k.mutter.isNotBlank()) 1 else 0) + (if (k.toechter > 0) 1 else 0) + k.leitung.size) + 40f, 560f))
        if (k.mutter.isNotBlank()) b.zeile(b.t("konzern.mutter"), k.mutter)
        if (k.toechter > 0) b.zeile(b.t("konzern.toechter"), subsidiariesText(k) { key, w -> b.t(key, *w) })
        if (k.toechter > 0) b.noteOf(b.t("konzern.hinweisGleif"))
        k.leitung.forEach { (n, r) -> b.zeile(r, n) }
        // date of the line-up (date of the source) and note in case of a leadership change in the news
        if (k.stand.isNotBlank() && k.leitung.isNotEmpty()) b.noteOf(b.t("konzern.leitungStand", k.stand, k.quelle.ifBlank { b.t("konzern.quelleNeutral") }))
        if (b.d.fuehrungswechsel.isNotBlank()) b.drawParagraph(b.t("konzern.wechsel", b.d.fuehrungswechsel), 8.4f, ExportFarbe.ROT)
        k.modell?.takeIf { isOrgChartUsable(it) }?.let { m -> drawOrgChart(b, m) }
    }

    // an org chart with only one box and one collective line ("Niederlande, 19 Toechter") says nothing: only from three boxes on
    internal fun isOrgChartUsable(m: OrgGrafik.Modell): Boolean {
        val k = m.knoten.distinctBy { it.id }
        // at least two named boxes (company, subsidiaries, segments), the collective lines (GRUPPE, WEITERE) do not count
        return k.count { it.art == OrgGrafik.KnotenArt.NORMAL || it.art == OrgGrafik.KnotenArt.HERVOR } >= 2
    }

    // the provider's annual table ends at month end; if it gives the exact end (within a week), that one is shown
    internal fun displayYearEnd(laut: String, tabelle: String): String {
        val a = ExportAktuell.epochDayFromIso(laut) ?: return tabelle
        val b = ExportAktuell.epochDayFromIso(tabelle) ?: return tabelle
        return if (abs(a - b) <= 7L) laut else tabelle
    }

    // smallest scale to which the org chart may shrink to still fit on the current page (1: never, otherwise a new page starts)
    private const val ORG_MIN = 1f

    private fun drawOrgChart(b: Bau, m: OrgGrafik.Modell) {
        val knoten = m.knoten.distinctBy { it.id }
        if (knoten.isEmpty()) return
        val maxInnen = 138f
        fun orgNodeTitleSize(k: OrgGrafik.Knoten) = if (k.art == OrgGrafik.KnotenArt.HERVOR) 8.6f else 7.6f
        class Text(val zeilen: List<String>, val groesse: Float, val fett: Boolean, val farbe: Int, val abstand: Float)
        class Inhalt(val b: Float, val h: Float, val texte: List<Text>)
        val inhalte = HashMap<String, Inhalt>()
        for (k in knoten) {
            val texte = ArrayList<Text>()
            fun add(s: String, g: Float, fett: Boolean, farbe: Int, abstand: Float) {
                val z = ExportSchrift.wrapText(ExportSchrift.tidyUp(s), g, fett, maxInnen)
                if (z.isNotEmpty()) texte += Text(z, g, fett, farbe, abstand)
            }
            add(k.titel, orgNodeTitleSize(k), true, ExportFarbe.TEXT, 0f)
            k.unter?.takeIf { it.isNotBlank() }?.let { add(it, 6.3f, false, ExportFarbe.GRAU, 1f) }
            for (z in k.zeilen) add(z.text, 6.5f, false, ExportFarbe.TEXT, 3f)
            var h = 10f
            var br = 0f
            for (tx in texte) {
                h += tx.abstand + tx.zeilen.size * tx.groesse * 1.2f
                for (zeile in tx.zeilen) br = max(br, ExportSchrift.breadthOf(zeile, tx.groesse, tx.fett))
            }
            inhalte[k.id] = Inhalt(max(60f, br + 14f), h, texte)
        }
        val groessen = HashMap<String, OrgGrafik.Groesse>()
        for ((id, i) in inhalte) groessen[id] = OrgGrafik.Groesse(i.b, i.h)
        val labels = HashMap<Int, OrgGrafik.Groesse>()
        m.kanten.forEachIndexed { i, kante ->
            val txt = kante.text?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
            labels[i] = OrgGrafik.Groesse(ExportSchrift.breadthOf(ExportSchrift.tidyUp(txt), 5.8f) + 5f, 8f)
        }
        val a = OrgGrafik.arrange(m, groessen, labels, OrgGrafik.Mass.forItem(0.8f))
        val gb = max(1f, a.rechts - a.links)
        val gh = max(1f, a.unten - a.oben)
        val skala0 = min(1f, min(INNEN / gb, 690f / gh))
        // Heading and graphic belong on the same page. The graphic moves at its size onto the current page if it fits there
        // entirely (otherwise the page would stay half empty), otherwise it starts at the top of the next one.
        b.placeFor(gh * skala0 * ORG_MIN + 6f + 24f)
        b.unter(b.t("konzern.organigramm"))
        val frei = FUSS_OBEN - 6f - b.y - 6.5f
        val skala = min(skala0, max(0.05f, frei / gh))
        val hoehe = gh * skala + 6f
        b.block(hoehe) { l, y ->
            val ox = RAND + (INNEN - gb * skala) / 2f
            fun px(v: Float) = ox + (v - a.links) * skala
            fun py(v: Float) = y + 3f + (v - a.oben) * skala
            for (p in a.pfade) {
                val pts = ArrayList<Float>()
                for (pt in p.punkte) { pts += px(pt.x); pts += py(pt.y) }
                if (pts.size < 4) continue
                val farbe = if (p.kante.art == OrgGrafik.KantenArt.GEHOERT) ExportFarbe.GRAU else 0x4B5563
                l.pathFor(pts, false, null, farbe, max(0.5f, 0.9f * skala), p.kante.art.gestrichelt)
                if (p.kante.art.pfeil) {
                    val n = pts.size
                    val x2 = pts[n - 2]; val y2 = pts[n - 1]; val x1 = pts[n - 4]; val y1 = pts[n - 3]
                    val dx = x2 - x1; val dy = y2 - y1
                    val len = kotlin.math.sqrt(dx * dx + dy * dy)
                    if (len > 0.01f) {
                        val ux = dx / len; val uy = dy / len
                        val g = max(3.5f, 6f * skala)
                        l.pathFor(listOf(x2, y2, x2 - ux * g - uy * g * 0.5f, y2 - uy * g + ux * g * 0.5f, x2 - ux * g + uy * g * 0.5f, y2 - uy * g - ux * g * 0.5f), true, farbe)
                    }
                }
            }
            for (k in knoten) {
                val kasten = a.kaesten[k.id] ?: continue
                val i = inhalte[k.id] ?: continue
                val x = px(kasten.x); val yy = py(kasten.y)
                val fuell = if (k.art == OrgGrafik.KnotenArt.HERVOR) ExportFarbe.BLAU_HELL else if (k.art == OrgGrafik.KnotenArt.WEITERE) ExportFarbe.GRAU_HELL else ExportFarbe.KARTE
                l.drawBox(x, yy, kasten.b * skala, kasten.h * skala, fuell, if (k.warnung) ExportFarbe.ROT else 0x9CA3AF, 3f * skala, 0.7f)
                var ty = yy + 5f * skala
                for (tx in i.texte) {
                    ty += tx.abstand * skala
                    for (zeile in tx.zeilen) {
                        l.text(x + 7f * skala, ty, zeile, tx.groesse * skala, tx.farbe, tx.fett)
                        ty += tx.groesse * 1.2f * skala
                    }
                }
            }
            for (p in a.pfade) {
                if (!p.beschriftet) continue
                val txt = p.kante.text?.takeIf { it.isNotBlank() } ?: continue
                val w = p.lb * skala; val h = p.lh * skala
                l.drawBox(px(p.lx) - w / 2f, py(p.ly) - h / 2f, w, h, ExportFarbe.HINTERGRUND)
                l.text(px(p.lx), py(p.ly) - 2.9f * skala, txt, 5.8f * skala, ExportFarbe.GRAU, false, SeitenAusrichtung.MITTE)
            }
        }
    }

    // ---- Insiders and large holders

    private fun insider(b: Bau) {
        val d = b.d
        val de = b.de
        b.exportChapters(b.t("kap.insider"))
        if (d.insider.isNotEmpty()) {
            val s = insiderTotal(d, de)
            val iz = insiderCounts(d, de)
            b.zeile(b.t("ins.kaeufe", filingCountText(s.nK, de), personCountText(iz.personenKauf, de)), s.tK, ExportFarbe.GRUEN)
            b.zeile(b.t("ins.verkaeufe", filingCountText(s.nV, de), personCountText(iz.personenVerkauf, de)), s.tV, ExportFarbe.ROT)
            if (iz.groessterVerkauf.isNotBlank()) b.zeile(b.t("ins.groesster"), iz.groessterVerkauf, ExportFarbe.ROT)
            b.noteOf(b.t("ins.zeitraum"))
            if (s.nV > 0) b.noteOf(b.t("ins.einordnung"))
            b.unter(b.t("ins.liste"))
            // multiple sales by one person are one row with count and sum: this way the rest of the filings is not hidden
            class Gruppe(val datum: String, val person: String, val rolle: String, val kauf: Boolean, val anzahl: Int, val summe: Double?, val waehrung: String, val ab: String = "")
            val gruppen = d.insider.groupBy { insiderPersonKey(it) + "|" + it.kauf }.values.map { g ->
                val neuste = g.maxByOrNull { it.datum }!!
                val werte = g.mapNotNull { it.wert }
                val einheitlich = g.map { it.waehrung }.distinct().size == 1
                // if the filings of a row are on different days, the whole period is shown (oldest to newest date)
                val aeltestes = g.minByOrNull { it.datum }!!.datum
                Gruppe(neuste.datum, neuste.person, neuste.rolle, neuste.kauf, g.size, if (werte.size == g.size && einheitlich) werte.sum() else null, neuste.waehrung, aeltestes.takeIf { it != neuste.datum }.orEmpty())
            }.sortedByDescending { it.datum }
            b.noteOf(b.t("ins.gruppiert", d.insider.size.toString(), d.insider.map { insiderPersonKey(it) }.distinct().size.toString()))
            b.headerOf(13f, 0f, 14.8f) { l, y ->
                l.text(RAND, y, b.t("ins.kopfDatum"), 7.6f, ExportFarbe.GRAU, true)
                l.text(RAND + 70f, y, b.t("ins.kopfPerson"), 7.6f, ExportFarbe.GRAU, true)
                l.text(RAND + 328f, y, b.t("ins.kopfArt"), 7.6f, ExportFarbe.GRAU, true)
                l.text(BREITE - RAND, y, b.t("ins.kopfBetrag"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            for (z in gruppen.take(20)) {
                val personB = 230f
                val personKopf = if (z.rolle.isBlank()) z.person else z.person + ", " + z.rolle
                val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(personKopf), 8.2f, false, personB)
                val h = max(if (z.ab.isNotEmpty()) 2 else 1, zeilen.size) * 10.8f + 4f
                b.block(h) { l, y ->
                    if (z.ab.isNotEmpty()) {
                        l.text(RAND, y, ExportFormat.iso(z.ab, de), 8.2f, ExportFarbe.GRAU)
                        l.text(RAND, y + 10.8f, b.t("ins.bis", ExportFormat.iso(z.datum, de)), 8.2f, ExportFarbe.GRAU)
                    } else l.text(RAND, y, ExportFormat.iso(z.datum, de), 8.2f, ExportFarbe.GRAU)
                    zeilen.forEachIndexed { i, s -> l.text(RAND + 70f, y + i * 10.8f, s, 8.2f) }
                    val farbe = if (z.kauf) ExportFarbe.GRUEN else ExportFarbe.ROT
                    l.drawTriangle(RAND + 320f, y + 4.8f, 6.5f, z.kauf, farbe)
                    val art = b.t(if (z.kauf) "ins.kauf" else "ins.verkauf")
                    l.text(RAND + 328f, y, if (z.anzahl > 1) b.t("ins.art", art, z.anzahl.toString()) else art, 8.2f, farbe, true)
                    l.text(BREITE - RAND, y, z.summe?.let { ExportFormat.compacted(it, de) + " " + z.waehrung } ?: "–", 8.2f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            b.endOf()
        }
        if (d.halter.isNotEmpty()) {
            b.unter(b.t("halter.liste"))
            b.headerOf(13f, 0f, 15f) { l, y ->
                l.text(BREITE - RAND - 60f, y, b.t("halter.kopfDatum"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND, y, b.t("halter.kopfAnteil"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            // the company's own shares: the company name appears in the holder
            val firma = d.name.lowercase().substringBefore(' ').trim()
            for (h in d.halter.take(10)) {
                val kl = h.name.lowercase()
                val eigene = firma.length >= 3 && kl.startsWith(firma) && !kl.contains("foundation") && !kl.contains("stiftung")
                val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(h.name + (if (eigene) b.t("halter.eigene") else "")), 8.4f, false, INNEN - 150f)
                val hoehe = max(1, zeilen.size) * 11f + 4f
                b.block(hoehe) { l, y ->
                    zeilen.forEachIndexed { i, s -> l.text(RAND, y + i * 11f, s, 8.4f) }
                    if (h.datum.isNotBlank()) l.text(BREITE - RAND - 60f, y, ExportFormat.iso(h.datum, de), 7.6f, if (h.alt) 0xB8BEC8 else ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND, y, ExportFormat.percentOf(h.anteil, 1, de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            b.endOf()
            b.noteOf(b.t("halter.hinweis"))
            if (d.halter.any { it.anzahl > 1 }) b.noteOf(b.t("halter.gruppeHinweis"))
            if (d.halter.any { it.alt }) b.noteOf(b.t("halter.alt"))
        }
        secFormsBlock(b)
    }

    // [0.84] SEC forms: announced sales (Form 144), large holders (Schedule 13D/13G) and voting behavior (Form N-PX)
    private fun secFormsBlock(b: Bau) {
        val d = b.d
        val de = b.de
        if (d.secVerkaeufe.isNotEmpty()) {
            b.unter(b.t("sf.titel144"))
            b.headerOf(13f, 0f, 14.8f) { l, y ->
                l.text(BREITE - RAND - 175f, y, b.t("sf.kopfStueck"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND - 95f, y, b.t("sf.kopfGeplant"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND, y, b.t("sf.kopfWert"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            for (v in d.secVerkaeufe) {
                val name = InsiderAnzeige.personOf(v.p) + (if (v.rolle.isBlank()) "" else ", " + InsiderAnzeige.titleOf(v.rolle, de))
                val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(name), 8.4f, false, INNEN - 270f)
                b.block(max(1, zeilen.size) * 11f + 4f) { l, y ->
                    zeilen.forEachIndexed { i, s -> l.text(RAND, y + i * 11f, s, 8.4f) }
                    l.text(BREITE - RAND - 175f, y, ExportFormat.compacted(v.n, de), 8.4f, ExportFarbe.TEXT, false, SeitenAusrichtung.RECHTS)
                    val tag = v.tag.ifBlank { v.gemeldet }
                    if (tag.isNotBlank()) l.text(BREITE - RAND - 95f, y, ExportFormat.iso(tag, de), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND, y, if (v.wert > 0) ExportFormat.compacted(v.wert, de) + " USD" else "–", 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            b.endOf()
            b.noteOf(b.t("sf.hinweis144"))
        }
        if (d.secHalter.isNotEmpty()) {
            b.unter(b.t("sf.titel13"))
            b.headerOf(13f, 0f, 14.8f) { l, y ->
                l.text(BREITE - RAND - 130f, y, b.t("sf.kopfDatum"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND - 60f, y, b.t("sf.kopfArt"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                l.text(BREITE - RAND, y, b.t("sf.kopfAnteil"), 7.6f, ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
            }
            for (h in d.secHalter) {
                val zeilen = ExportSchrift.wrapText(ExportSchrift.tidyUp(h.name), 8.4f, false, INNEN - 200f)
                b.block(max(1, zeilen.size) * 11f + 4f) { l, y ->
                    zeilen.forEachIndexed { i, s -> l.text(RAND, y + i * 11f, s, 8.4f) }
                    val tag = h.tag.ifBlank { h.gemeldet }
                    if (tag.isNotBlank()) l.text(BREITE - RAND - 130f, y, ExportFormat.iso(tag, de), 7.6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND - 60f, y, if (h.aktiv) "13D" else "13G", 8.4f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(BREITE - RAND, y, ExportFormat.percentOf(h.anteil, 1, de), 8.4f, ExportFarbe.TEXT, true, SeitenAusrichtung.RECHTS)
                }
            }
            b.endOf()
            b.noteOf(b.t("sf.hinweis13"))
        }
        d.npx?.takeIf { it.anzahl > 0 }?.let { n ->
            b.unter(b.t("sf.npx"))
            b.zeile(b.t("sf.npxZeile"), b.t(if (n.anzahl == 1) "sf.npxWert1" else "sf.npxWert", n.anzahl.toString(), if (n.letztesDatum.isBlank()) "–" else ExportFormat.iso(n.letztesDatum, de)))
            b.noteOf(b.t("sf.npxHinweis"))
        }
    }

    // ---- Valuation against its own history

    // One card per multiple with the weekly curve of the whole series (blue the middle 80 %, dashed the median) and below it the
    // periods 3, 5 and 10 years where the series is long enough. The numbers come from the same calculation as the app's card.
    private fun historyData(b: Bau) {
        val liste = b.d.historie.filter { it.werte.size >= 2 }
        if (liste.isEmpty()) return
        val de = b.de
        // heading, first card row and graphic are on one page
        b.placeFor(60f + 128f)
        b.unter(b.t("hist.titel"))
        val lueck = 10f
        val breite = (INNEN - lueck) / 2f
        for (reihe in liste.chunked(2)) {
            b.block(128f) { l, y ->
                reihe.forEachIndexed { i, h ->
                    val nk = if (h.art == "KGV") 2 else 1
                    fun multiplyBy(v: Double) = ExportFormat.numberFrom(v, nk, de) + "×"
                    fun shortRank(r: Double?): String? = r?.let {
                        val a = Historie078.rankStatement(it)
                        b.t(if (a.teurer) "hist.rang.teurer.kurz" else "hist.rang.guenstiger.kurz", ExportFormat.percentOf(a.anteil, 0, de))
                    }
                    val x = RAND + i * (breite + lueck)
                    l.drawBox(x, y, breite, 120f, ExportFarbe.KARTE, null, 6f)
                    l.text(x + 8f, y + 6f, b.t("hist." + h.art), 8f, ExportFarbe.TEXT, true)
                    val heute = h.heute
                    if (heute != null) l.text(x + breite - 8f, y + 6f, b.t("hist.heute", multiplyBy(heute)), 7.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    else l.text(x + breite - 8f, y + 6f, b.t("hist.keine"), 7.2f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    h.median?.let { l.text(x + 8f, y + 16f, b.t("hist.median", multiplyBy(it)), 7f, ExportFarbe.GRAU) }
                    h.rang?.let { r ->
                        val a = Historie078.rankStatement(r)
                        l.text(x + breite - 8f, y + 16f, b.t(if (a.teurer) "hist.rang.teurer" else "hist.rang.guenstiger", ExportFormat.percentOf(a.anteil, 0, de)), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    }
                    val unten = h.unten
                    val oben = h.oben
                    if (unten != null && oben != null) l.text(x + 8f, y + 25f, b.t("hist.meist", multiplyBy(unten), multiplyBy(oben)), 7f, ExportFarbe.GRAU)
                    if (h.berichte > 0 && h.von.isNotBlank()) l.text(x + breite - 8f, y + 25f, b.t("hist.seit", h.von, h.berichte.toString()), 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    // graphic: weekly values, the 10th to 90th percentile shaded blue, the median dashed
                    val achse = 30f
                    val cx = x + 8f + achse
                    val cb = breite - 16f - achse
                    val cy = y + 41f
                    val ch = 40f
                    val lo0 = min(h.werte.min(), unten ?: Double.MAX_VALUE)
                    val hi0 = max(h.werte.max(), oben ?: -Double.MAX_VALUE)
                    val spanne = (hi0 - lo0).takeIf { it > 1e-9 } ?: 1.0
                    fun py(v: Double) = cy + ch - (((v - lo0) / spanne).toFloat() * ch)
                    if (unten != null && oben != null) l.drawBox(cx, py(oben), cb, max(1f, py(unten) - py(oben)), ExportFarbe.BLAU_HELL)
                    h.median?.let { l.lineFor(cx, py(it), cx + cb, py(it), ExportFarbe.GRAU, 0.7f, true) }
                    val schritt = max(1, h.werte.size / 150)
                    val idx = ArrayList<Int>()
                    var k = 0
                    while (k < h.werte.size) { idx += k; k += schritt }
                    if (idx.last() != h.werte.size - 1) idx += h.werte.size - 1
                    val pts = ArrayList<Float>()
                    for (j in idx) {
                        pts += cx + (j.toFloat() / (h.werte.size - 1).toFloat()) * cb
                        pts += py(h.werte[j])
                    }
                    l.pathFor(pts, false, null, ExportFarbe.BLAU, 1.1f)
                    if (heute != null) l.drawDisc(pts[pts.size - 2], pts[pts.size - 1], 2.2f, ExportFarbe.AMBER)
                    l.text(cx - 3f, py(h.werte.max()) - 3f, multiplyBy(h.werte.max()), 6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    l.text(cx - 3f, py(h.werte.min()) - 5f, multiplyBy(h.werte.min()), 6f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    if (h.von.isNotBlank()) l.text(x + 8f, y + 84f, h.von, 7f, ExportFarbe.GRAU)
                    if (h.bis.isNotBlank()) l.text(x + breite - 8f, y + 84f, h.bis, 7f, ExportFarbe.GRAU, false, SeitenAusrichtung.RECHTS)
                    // shorter periods as one line per period
                    h.zeitraeume.forEachIndexed { n, z ->
                        val rang = shortRank(z.rang)
                        val text = b.t(if (rang != null) "hist.fenster" else "hist.fenster.ohne", b.t("hist.jahre", z.jahre.toString()), multiplyBy(z.median), multiplyBy(z.unten), multiplyBy(z.oben), rang.orEmpty())
                        l.text(x + 8f, y + 95f + n * 8.6f, text, 7f, ExportFarbe.GRAU)
                    }
                }
            }
        }
        b.noteOf(b.t("hist.hinweis"))
        for (h in liste) {
            val heute = h.heute
            val med = h.median
            val kapitel = h.kapitelWert
            if (heute != null && kapitel != null) b.noteOf(b.t("hist.andere", b.t("hist." + h.art), ExportFormat.numberFrom(kapitel, if (h.art == "KGV") 2 else 1, de)))
            if (heute != null && med != null && med > 0.0 && (heute > 2.5 * med || heute < 0.4 * med)) {
                b.noteOf(b.t("hist.abweichung", b.t("hist." + h.art), ExportFormat.numberFrom(heute, if (h.art == "KGV") 2 else 1, de), ExportFormat.numberFrom(med, if (h.art == "KGV") 2 else 1, de)))
            }
        }
    }

    // ---- Events without a number

    private fun eventList(b: Bau) {
        val liste = b.d.szenarien?.ereignisse.orEmpty()
        if (liste.isEmpty()) return
        b.unter(b.t("sz.ereignisse"))
        b.noteOf(b.t("sz.ereignisHinweis"))
        for (e in liste) {
            val detail = ExportSchrift.wrapText(ExportSchrift.tidyUp(e.detail), 7.4f, false, INNEN - 20f)
            val h = 13f + detail.size * 9.5f
            b.block(h) { l, y ->
                l.text(RAND, y, e.name, 8.4f)
                l.text(BREITE - RAND, y, b.t(if (e.betroffen) "sz.betroffen" else "sz.keinBezug"), 8.2f, if (e.betroffen) ExportFarbe.AMBER else ExportFarbe.GRAU, true, SeitenAusrichtung.RECHTS)
                detail.forEachIndexed { i, s -> l.text(RAND, y + 12f + i * 9.5f, s, 7.4f, ExportFarbe.GRAU) }
            }
        }
    }

    // ---- News

    private fun messagesFor(b: Bau) {
        val d = b.d
        // [0.82] heading, notes and the items stay together: a short list entirely, a long one with the first two items
        val hs = newsHeights(d.nachrichten.take(12))
        b.placeFor(110f + (if (hs.sum() <= SeitenRegeln.LISTE_ZUSAMMEN) hs.sum() else hs.take(SeitenRegeln.MIN_ZEILEN).sum()))
        b.exportChapters(b.t("kap.nachrichten"))
        b.noteOf(b.t("news.hinweis"))
        if (d.nachrichten.isEmpty()) { b.drawParagraph(b.t("news.keine")); return }
        if (d.nachrichtenGesamt > 0) b.noteOf(b.t("news.gefiltert", d.nachrichten.size.toString(), d.nachrichtenGesamt.toString()))
        drawNewsList(b, d.nachrichten.take(12))
    }

    // ---- Chapters without data

    private fun dataGaps(b: Bau) {
        val liste = b.d.luecken
        if (liste.isEmpty()) return
        b.exportChapters(b.t("kap.luecken"))
        b.noteOf(b.t("lk.intro"))
        b.paragraphList(liste.map { (_, text) -> "• " + text }, 8.4f)
    }

    // ---- Terms

    // the explanation "nach Rueckkaeufen ist das Eigenkapital klein" (after buybacks equity is small) only if true: equity ratio below 30 % and buybacks in the latest year
    internal fun hasBuybackExplanation(d: ExportDaten): Boolean {
        val quote = balanceScale(d)?.eigen ?: return false
        val rueck = d.jahre.lastOrNull { it.rueckkauf != null }?.rueckkauf ?: return false
        return quote < 0.30 && rueck > 0.0
    }

    private fun glossarySection(b: Bau) {
        val d = b.d
        val m = d.multiplikatoren
        val namen = d.modelle.joinToString(" ") { it.modell }.lowercase()
        val ids = ArrayList<String>()
        if (m?.kgv != null || m?.kgvErwartet != null || d.historie.any { it.art == "KGV" }) ids += "KGV"
        if (m?.kbv != null || d.historie.any { it.art == "KBV" }) ids += "KBV"
        if (m?.kuv != null || d.historie.any { it.art == "KUV" }) ids += "KUV"
        if (m?.evEbitda != null || d.historie.any { it.art == "EV_EBITDA" }) ids += "EV_EBITDA"
        if (pricedInGrowth(d) != null || namen.contains("dcf")) ids += "DCF"
        if (namen.contains("graham")) ids += "Graham"
        if (namen.contains("lynch")) { ids += "Lynch"; ids += "PEGY" }
        if (namen.contains("ev/ebit")) ids += "EV_EBIT"
        if (namen.contains("ertragswert") || namen.contains("earnings power")) ids += "Ertragswert"
        if (namen.contains("dcf")) { ids += "Diskontsatz"; ids += "Dauerwachstum" }
        if (namen.contains("residual")) ids += "Residual"
        if (namen.contains("gordon")) ids += "Gordon"
        if (d.urteil != null) { ids += "Sicherheitsmarge"; ids += "Waage" }
        // terms of the scale and the cards that would otherwise be unexplained
        val waageTexte = d.waage?.punkte.orEmpty().joinToString(" ") { it.text }.lowercase()
        if (waageTexte.contains("beneish")) ids += "Beneish"
        if (waageTexte.contains("eigenkapitalrendite") || waageTexte.contains("return on equity") || FinanzAnalyse084.dupontYears(d.jahre).isNotEmpty()) ids += "Eigenkapitalrendite"
        if (pricedInGrowth(d) != null) ids += "Eingepreist"
        if (waageTexte.contains("insider-trend") || waageTexte.contains("insider trend")) ids += "InsiderTrend"
        if (waageTexte.contains("kongress") || waageTexte.contains("congress")) ids += "Kongress"
        if (d.piotroski != null) ids += "Piotroski"
        if (d.altman != null) ids += "Altman"
        if (balanceScale(d) != null) ids += "Bilanz"
        if (d.szenarien?.beta != null) ids += "Beta"
        if (d.markt?.vix != null) ids += "VIX"
        if (d.dividende?.quote != null) ids += "Ausschuettung"
        if (d.dividende?.naechsterExTag != null) ids += "Ex"
        if (ids.isEmpty()) return
        b.exportChapters(b.t("kap.glossar"))
        fun p(v: Double) = ExportFormat.percentOf(v, 0, b.de)
        for (id in ids) b.drawParagraph(
            when (id) {
                "Eigenkapitalrendite" -> b.t("gl.Eigenkapitalrendite") + (if (hasBuybackExplanation(d)) " " + b.t("gl.EigenkapitalrenditeRueckkauf") else "")
                "Lynch" -> b.t("gl.Lynch", p(Bewertungsmodelle.LYNCH_WACHSTUM_MAX), p(Bewertungsmodelle.WACHSTUM_MAX))
                "Gordon" -> b.t("gl.Gordon", p(Bewertungsmodelle.GORDON_WACHSTUM_MAX))
                "Graham" -> b.t("gl.Graham", ExportFormat.numberFrom(Bewertungsmodelle.ANLEIHE_AUFSCHLAG, 0, b.de))
                else -> b.t("gl." + id)
            },
            8.2f,
        )
    }

    // ---- Source directory

    private fun sourcesChapter(b: Bau) {
        // the directory stays on one page if it fits on one (otherwise the chapter starts on the next one)
        class Q(val z0: List<String>, val z: List<String>, val h: Float)
        val zeilenQ = b.d.quellen.map { (name0, lizenz0) ->
            val name = name0 + ExportHilfen.plainSourceName(name0, b.de)
            val lizenz = ExportHilfen.plainLicenseName(lizenz0, b.de)
            val z0 = ExportSchrift.wrapText(ExportSchrift.tidyUp(name), 8.4f, true, 158f)
            val z = ExportSchrift.wrapText(ExportSchrift.tidyUp(lizenz), 8f, false, INNEN - 170f)
            Q(z0, z, max(max(1, z.size) * 10.6f, z0.size * 10.8f) + 4f)
        }
        val gesamt = 40f + zeilenQ.sumOf { it.h.toDouble() }.toFloat() + 6f + 50f
        if (gesamt < FUSS_OBEN - 6f - RAND) b.placeFor(gesamt)
        b.exportChapters(b.t("kap.quellen"))
        for (q in zeilenQ) {
            b.block(q.h) { l, y ->
                q.z0.forEachIndexed { i, s -> l.text(RAND, y + i * 10.8f, s, 8.4f, ExportFarbe.TEXT, true) }
                q.z.forEachIndexed { i, s -> l.text(RAND + 165f, y + i * 10.6f, s, 8f, ExportFarbe.NOTIZ) }
            }
        }
        b.y += 6f
        b.drawParagraph(b.t("quellen.hinweis"), 7.8f, ExportFarbe.NOTIZ)
        b.drawParagraph(b.t("quellen.abruf", datePart(b.d.stand)), 7.8f, ExportFarbe.NOTIZ)
    }
}
