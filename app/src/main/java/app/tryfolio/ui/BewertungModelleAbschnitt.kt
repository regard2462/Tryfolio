package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.async
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.KapitalUmfeld
import app.tryfolio.bazinZiel
import app.tryfolio.sbcModus
import app.tryfolio.erpWahl
import app.tryfolio.kapitalUmfeld
import app.tryfolio.residualBleibt
import app.tryfolio.sichererZinsFuer
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.Bewertungsmodelle.Art
import app.tryfolio.engine.Bewertungsmodelle.Einheit
import app.tryfolio.engine.Bewertungsmodelle085
import app.tryfolio.engine.Bewertungsmodelle090
import app.tryfolio.i18n.Bewertung090Texte
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.LaenderPraemie
import app.tryfolio.engine.LynchTyp
import app.tryfolio.engine.Modelldatenlage
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Splits
import app.tryfolio.i18n.Bewertungsmodelle085Texte
import app.tryfolio.i18n.BewertungsmodelleTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ohneAbbruch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Bewertung nach Modellen auf der Aktienseite (0.81): eingeklappt eine Kernzeile (Einordnung, Einstufung nach festen Regeln,
// Kursziel, darunter "Keine Anlageberatung"), aufgeklappt der Balken der Spanne mit Kursmarke und je Modell eine Zeile mit Wert, Abstand und
// den Annahmen. Ein Tipp auf ein Modell zeigt die Erklaerung, die Rechnung und die Quelle. Die Rechnung steht in
// engine/Bewertungsmodelle.kt, hier das Zusammentragen der Angaben (modellEingabe) und die Anzeige.

// [0.90] Die Texte der Modelle aus engine/Bewertungsmodelle090 stehen in Bewertung090Texte; ohne eigenen Schluessel gilt dieser Rueckfall
internal fun bmText(key: String, vararg w: String): String =
    BewertungsmodelleTexte.text(I18n.lang == Lang.DE, key, w.toList()).ifBlank { Bewertung090Texte.t(key, *w) }
internal fun bm085Text(key: String, vararg w: String): String =
    Bewertungsmodelle085Texte.text(I18n.lang == Lang.DE, key, w.toList()).ifBlank { Bewertung090Texte.t(key, *w) }
internal fun bm090Text(key: String, vararg w: String): String = Bewertung090Texte.t(key, *w)

// Schluessel der Waage im Merker der Wertpapierseite (ChancenUndRisiken schreibt, Bewertung und Export lesen)
internal const val WAAGE_SCHLUESSEL = "chancen/waage"
// [0.90] true, sobald die Waage ihre Eingaben aus dem Netz hat (oder die Frist ablief): davor zeigen Waage und Waagenzeile ihren Platzhalter
internal const val WAAGE_BEREIT_SCHLUESSEL = "chancen/waageBereit"

// Was die Modelle ausser dem Profil und den Abschluessen brauchen: Rendite zehnjaehriger US-Staatsanleihen in Prozent, Tageskurse
// in der Handelswaehrung und die Splits (nur bei Verdacht auf einen Split geholt).
// [0.90] zins: sicherer Zins nach Handelswaehrung mit Quelle (AppStateKapital.sichererZinsFuer), erp: Aktienrisikopraemie, residualBleibt: Anteil der
// Ueberrendite im Residualeinkommen. anleihezins ist der alte Wert der US-Rendite und gilt nur noch ohne zins.
internal class ModellDaten(
    val anleihezins: Double?, val kurse: List<Candle>, val splits: List<Splits.Split>,
    val zins: app.tryfolio.engine.Kapitalkosten.Zins? = null, val erp: Double = app.tryfolio.engine.Kapitalkosten.ERP_FEST,
    val residualBleibt: Double = Bewertungsmodelle.RESIDUAL_BLEIBT,
    // [0.90] Zielrendite des Bazin-Preisdachs und, bei US-Firmen mit SEC-Kennung, die SEC-Stichtage fuer die EV/EBITDA-Historie des Modells
    val bazinZiel: Double = Bewertungsmodelle090.BAZIN_ZIEL,
    val ebitdaBasen: List<Historie078.Basis> = emptyList(),
    val ebitdaBasenSec: Boolean = false,
    // [0.90] Paket 4: Schalter "SBC abziehen" (Aktienverguetung.AUTO, IMMER, NIE) und Kalenderjahre in Folge mit Dividende (null ohne Ex-Tage der Quelle)
    val sbcModus: Int = app.tryfolio.engine.Aktienverguetung.AUTO,
    val dividendenJahre: Int? = null,
    // [0.90] Summe der Ex-Tage der letzten zwoelf Monate je Aktie in Handelswaehrung (null ohne Ex-Tage): die eine Dividende fuer Weiss, Total Payout, Gordon,
    // H-Modell und die Rendite im Kennzahlenblatt
    val dividendeTtm: Double? = null,
    // [0.90] Dividendenwachstum pro Jahr in Prozent wie im Kennzahlenblatt (Summe der Ex-Tage je Kalenderjahr, Analysis.dividends); null ohne genug Jahre
    val dividendenWachstum: Double? = null,
    // [0.90] Baender der eigenen Geschichte (dieselben Spannen wie die Karte im Blatt Finanzen)
    val historie: Map<Historie078.Art, Historie078.Spanne> = emptyMap(),
    // [0.90] Die schlanke Fassung (Finder) hatte keine Baender der Geschichte im Speicher: ihr Median folgt den Jahresabschluessen und kann vom Median der Seite abweichen
    val vereinfacht: Boolean = false,
    // Eine Quelle der Zusatzdaten fehlt noch oder fiel aus (engine/Modelldatenlage): Zahl der Modelle und Median koennen sich noch aendern
    val vorlaeufig: Boolean = false,
)

// [0.90] Die Baender der Geschichte je Wert, wie die Seite sie zuletzt geladen hat (zwoelf Stunden): der Finder rechnet mit ihnen, wenn sie da sind, und nennt
// seinen Median sonst "vereinfacht". So steht in Liste und Seite derselbe Median, sobald die Seite einmal offen war.
internal object SpannenSpeicher {
    private const val GUELTIG_MS = 12 * 3_600_000L
    private val eintraege = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Map<Historie078.Art, Historie078.Spanne>>>()

    fun merken(symbol: String, spannen: Map<Historie078.Art, Historie078.Spanne>, jetzt: Long = System.currentTimeMillis()) {
        if (spannen.isNotEmpty()) eintraege[symbol] = jetzt to spannen
    }

    fun holen(symbol: String, jetzt: Long = System.currentTimeMillis()): Map<Historie078.Art, Historie078.Spanne>? =
        eintraege[symbol]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second

    internal fun leeren() = eintraege.clear()
}

// Vier Werte aus parallelen Abrufen (Triple reicht fuer vier nicht)
private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

// [0.90] Die geladenen Zusatzdaten der Modelle je Wert (Zins, Kurse, SEC-Stichtage, Dividenden und Baender der Geschichte), wie die zweite Stufe sie zuletzt geliefert hat.
// Liegen sie im Speicher, zeigt die Seite die Modelle sofort mit dem vollen Stand und der Bericht rechnet mit ihnen; Einstellungen (Risikopraemie, SBC-Schalter) gelten immer frisch.
internal class ModellRoh(
    val zins: app.tryfolio.engine.Kapitalkosten.Zins?, val kurse: List<Candle>, val sec: List<Historie078.Basis>?, val div: Triple<Int?, Double?, Double?>?,
    val baender: Map<Historie078.Art, Historie078.Spanne>,
    // false: Mindestens eine Quelle antwortete nicht (engine/Modelldatenlage)
    val vollstaendig: Boolean = true,
)

internal object ModellRohSpeicher {
    private const val GUELTIG_MS = 10 * 60_000L
    private const val GUELTIG_OHNE_BAENDER_MS = 2 * 60_000L
    private const val LETZTER_VOLLER_MS = 24 * 3_600_000L
    private val eintraege = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Any>>()

    // Letzter vollstaendiger Stand je Wert: die Seite zeigt ihn sofort und behaelt ihn, wenn eine Quelle beim neuen Abruf ausfaellt
    private val volle = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, ModellRoh>>()

    internal fun merken(symbol: String, roh: Any, jetzt: Long = System.currentTimeMillis()) {
        eintraege[symbol] = jetzt to roh
        if (roh is ModellRoh && roh.vollstaendig && roh.baender.isNotEmpty()) volle[symbol] = jetzt to roh
    }

    internal fun letzterVoller(symbol: String, jetzt: Long = System.currentTimeMillis()): ModellRoh? =
        volle[symbol]?.takeIf { jetzt - it.first < LETZTER_VOLLER_MS }?.second

    private fun holenRoh(symbol: String, jetzt: Long): ModellRoh? = eintraege[symbol]?.takeIf {
        val r = it.second as ModellRoh
        jetzt - it.first < (if (r.baender.isNotEmpty() && r.vollstaendig) GUELTIG_MS else GUELTIG_OHNE_BAENDER_MS)
    }?.second as? ModellRoh

    // Liegt der volle Stand (mit Baendern der Geschichte) im Speicher? Dann braucht die Seite keine zweite Stufe.
    fun liegtVor(symbol: String, jetzt: Long = System.currentTimeMillis()): Boolean = holenRoh(symbol, jetzt)?.let { it.vollstaendig && it.baender.isNotEmpty() } == true
    internal fun holen(symbol: String, jetzt: Long = System.currentTimeMillis()): Any? = holenRoh(symbol, jetzt)
    internal fun leeren() { eintraege.clear(); volle.clear() }
}

// [0.90] Wie lange die Seite auf die Baender der Geschichte wartet, bevor sie die Modelle mit dem ersten Stand einmal stabil zeigt (wie bei Waage und Insider)
internal const val MODELL_FRIST_MS = 10_000L

// true, sobald die Modelle ihren stabilen Stand haben: die Baender sind da oder die Frist lief ab. Davor zeigen Zeile und Abschnitt der Modelle ihren Platzhalter,
// statt von "6 Modelle, Median 130,16" auf "10 Modelle, Median 144,25" zu springen.
@Composable
internal fun rememberModelleStabil(merker: SeitenMerker?, symbol: String): Boolean {
    val stabil by gemerkt(merker, "mod/stabil") { false }
    val frist = rememberFristAbgelaufen("modelle" to symbol, MODELL_FRIST_MS)
    return stabil || frist
}

internal class ModellLage(val eingabe: Bewertungsmodelle.Eingabe, val bericht: String)

// Die Kennzahlen der Seite fehlen (Gewinn je Aktie, Boersenwert, KGV): ein Median weit vom Kurs ist dann kein Urteil
internal fun kennzahlenFehlen(p: MarketApi.Profile, quote: Quote?): Boolean =
    app.tryfolio.engine.Runde20.kennzahlenFehlen(p.eps, quote?.marketCap, seitenKgv(p, quote), p.jeAktieGesperrt)

// [RM-12] Die Kennzahlen der Quelle (Umsatz, operative Marge) stehen in der Waehrung der Abschluesse oder sind unbezeichnet
private fun ttmWaehrungOk(p: MarketApi.Profile, jahre: List<Qualitaet.Jahr>): Boolean {
    val j = jahre.lastOrNull()?.waehrung.orEmpty()
    return p.financialCurrency.isBlank() || j.isBlank() || p.financialCurrency == j
}

// Eingabe der Modelle aus Profil, Kurs und Abschluessen, alles in der Berichtswaehrung der Abschluesse. risikofrei in Prozent
// (bei der Seite der Einlagesatz der Einstellungen). Auch der Bericht ruft sie auf.
internal fun modellEingabe(
    p: MarketApi.Profile, quote: Quote?, jahre: List<Qualitaet.Jahr>, seite: SeitenWaehrung, risikofrei: Double,
    daten: ModellDaten?, brancheKgv: Double?, laenderPraemie: Double = 0.0,
): ModellLage {
    val handel = quote?.nativeCurrency.orEmpty()
    val bericht = jahre.lastOrNull()?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { handel }
    val kurs = berichtsKurs(quote?.nativePrice ?: 0.0, handel, bericht, seite)
    // Kursverlauf nur, wenn Handels- und Berichtswaehrung dieselbe Waehrung meinen: ein heutiger Wechselkurs verzerrte die Stichtage
    val faktor = Historie078.waehrungsFaktor(handel, bericht)
    val kurse = if (faktor == null || daten == null) emptyList() else daten.kurse.map { if (faktor == 1.0) it else it.copy(close = it.close * faktor) }
    val aktien = p.mehr.aktien.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien
    val eingabe = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.gattung(p.sector, p.industry),
        kurs = kurs,
        // [0.90] Gewinn je Aktie mit fester Rangfolge: der Wert des Profils (Abschluss, verwaessert) vor dem KGV der Kursabfrage, die einen anderen
        // Zeitraum meinen kann (Apple 8,98 gegen 8,82 je nach Abruf); nur bei gleicher Waehrung von Kurs und Gewinn
        kgv = seitenKgv(p, quote),
        verlust = p.eps < 0,
        jahre = jahre,
        aktien = aktien,
        kasse = p.totalCash.takeIf { it > 0 },
        schulden = p.totalDebt.takeIf { it > 0 },
        ekRendite = p.returnOnEquity.takeIf { it != 0.0 },
        // Ein Buchwert je Aktie, der nicht zum Eigenkapital passt (Faktor 2), taugt nicht fuer das Modell
        buchwertJeAktie = p.mehr.buchwertJeAktie.takeIf {
            it > 0 && (handel == bericht || handel.isBlank()) &&
                app.tryfolio.engine.Runde17x.buchwertOk(it, aktien, app.tryfolio.engine.Runde17x.eigenkapital(jahre))
        },
        // [0.90] Dividende und Rendite aus der Summe der Ex-Tage der letzten zwoelf Monate (wie im Blatt Finanzen); ohne sie die Werte der Quelle
        dividendenrendite = daten?.dividendeTtm?.let { t -> (quote?.nativePrice ?: 0.0).takeIf { it > 0 }?.let { np -> t / np * 100.0 } } ?: p.dividendYield,
        ausschuettung = Bewertungsmodelle.ausschuettungStabil(p.payoutRatio, jahre),
        dividendenrendite5J = p.mehr.dividendeFuenfJahre,
        beta = p.beta.takeIf { it != 0.0 },
        // [0.90] Der sichere Zins nach Handelswaehrung (zentral); ohne ihn der Einlagesatz der Einstellungen. Die Graham-Formel nimmt den langen
        // Zins nur, wenn er aus einer Anleiherendite stammt (nicht aus dem Einlagesatz).
        risikofrei = daten?.zins?.wert ?: risikofrei,
        zinsQuelle = daten?.zins?.quelle ?: app.tryfolio.engine.Kapitalkosten.ZinsQuelle.EINSTELLUNG,
        erp = daten?.erp ?: app.tryfolio.engine.Kapitalkosten.ERP_FEST,
        residualBleibt = daten?.residualBleibt ?: Bewertungsmodelle.RESIDUAL_BLEIBT,
        bazinZiel = daten?.bazinZiel ?: Bewertungsmodelle090.BAZIN_ZIEL,
        ebitdaBasen = daten?.ebitdaBasen.orEmpty(),
        ebitdaBasenSec = daten?.ebitdaBasenSec ?: false,
        // [0.90] Paket 4: erwartetes KGV und erwartetes Gewinnwachstum der Analysten (naechstes Jahr), Schalter SBC, Dividendenjahre in Folge
        kgvErwartet = p.forwardPe.takeIf { it > 0.0 && it.isFinite() },
        wachstumErwartet = p.mehr.gewinnWachstumFolgejahr.takeIf { it != 0.0 && it.isFinite() },
        sbcModus = daten?.sbcModus ?: app.tryfolio.engine.Aktienverguetung.AUTO,
        dividendenJahre = daten?.dividendenJahre,
        dividendenWachstumSeite = daten?.dividendenWachstum,
        historie = daten?.historie.orEmpty(),
        berichtInDollar = seite.nach("USD").umrechnen(1.0, bericht).takeIf { it.second == "USD" }?.first,
        anleihezins = if (daten?.zins != null) daten.zins.takeIf { it.quelle != app.tryfolio.engine.Kapitalkosten.ZinsQuelle.EINSTELLUNG }?.wert else daten?.anleihezins,
        lynch = LynchTyp.berechne(lynchEingabe(p)),
        kursHistorie = kurse,
        splits = daten?.splits.orEmpty(),
        // Ein Branchen-KGV ausserhalb von 3 bis 60 (verzerrter Durchschnitt) zaehlt nicht
        // [0.90] Das US-Branchen-KGV zaehlt nur, wo die Karte "KGV gegen die Branche" ein Urteil traegt: nicht bei Firmen ausserhalb der USA und nicht bei Ausreisserwerten
        brancheKgv = app.tryfolio.engine.Runde17x.brancheKgvOk(brancheKgv?.takeIf { app.tryfolio.engine.Damodaran.ohneUrteil(it, p.country) == null }),
        jeAktieGesperrt = p.jeAktieGesperrt,
        // [Gemini-Pruefung] Dividende je Aktie der Quelle in der Berichtswaehrung (Umrechnung ueber das Verhaeltnis der Kurse), nur wenn sie zur Rendite passt
        dividendeJeAktie = run {
            val np = quote?.nativePrice ?: 0.0
            val ttm = daten?.dividendeTtm?.takeIf { it > 0 }
            val rate = ttm ?: p.dividendRate
            val passt = ttm != null || (rate > 0 && np > 0 && (p.dividendYield <= 0 || kotlin.math.abs(rate / np * 100.0 / p.dividendYield - 1.0) < 0.5))
            if (passt && np > 0 && kurs != null && kurs > 0) rate * kurs / np else null
        },
        sektor = p.sector,
        branche = p.industry,
        laenderPraemie = laenderPraemie,
        // [RM-12] Umsatz und EBIT der letzten zwoelf Monate (Quelle: Kennzahlen der Seite), nur in derselben Waehrung wie die Abschluesse
        umsatzTtm = p.revenue.takeIf { it > 0 && ttmWaehrungOk(p, jahre) },
        ebitTtm = if (p.revenue > 0 && p.operatingMargin != 0.0 && ttmWaehrungOk(p, jahre)) p.revenue * p.operatingMargin / 100.0 else null,
    )
    return ModellLage(eingabe, bericht)
}

private fun zinsQuelleVon(w: Double): app.tryfolio.engine.Kapitalkosten.ZinsQuelle =
    app.tryfolio.engine.Kapitalkosten.ZinsQuelle.entries.getOrElse(w.toInt()) { app.tryfolio.engine.Kapitalkosten.ZinsQuelle.EINSTELLUNG }

private fun annahmeWert085(a: Bewertungsmodelle085.Annahme, bericht: String, seite: SeitenWaehrung): String = when (a.art.einheit) {
    // [0.90] Kleine Renditen mit zwei Stellen (Weiss: 0,46 % statt 0,5 %), damit die Rechnung nachvollziehbar bleibt
    Einheit.PROZENT -> Fmt.pct(a.wert, if (kotlin.math.abs(a.wert) < 1.0) 2 else 1)
    Einheit.GELD -> seite.betrag(a.wert, bericht)
    Einheit.FAKTOR -> Fmt.num(a.wert, 1) + "×"
    Einheit.ZAHL -> if (a.art == Bewertungsmodelle085.Art.JAHRE || a.art == Bewertungsmodelle085.Art.HALBWERTSZEIT) {
        bmText("jahre", Fmt.num(a.wert, 0))
    } else if (a.art == Bewertungsmodelle085.Art.LEASING) bm090Text(if (a.wert > 0.5) "leasing.1" else "leasing.0") else if (a.art == Bewertungsmodelle085.Art.ZINS_QUELLE) bmText("zq." + zinsQuelleVon(a.wert).name) else Fmt.num(a.wert, 2)
}

private fun modellInfo085(e: Bewertungsmodelle085.Ergebnis, bericht: String, seite: SeitenWaehrung, kurs: Double?): String = buildString {
    val n = e.modell.name
    append(bm085Text("e.$n")).append("\n\n")
    append(bmText("rechnung")).append(": ").append(bm085Text("r.$n"))
    if (!e.zaehlt) append("\n\n").append(
        if (e.nebenwert && kurzeReihe(e.annahmen.firstOrNull { it.art == Bewertungsmodelle085.Art.JAHRE }?.wert, e.modell.name in app.tryfolio.engine.Bewertungsrouter.HISTORIE_MODELLE)) kurzeReiheText(e.annahmen.first { it.art == Bewertungsmodelle085.Art.JAHRE }.wert)
        // [0.90] Der Standardtext "gleiche Dividende wie Gordon" gilt nur fuer das H-Modell; jedes andere Modell ohne eigenen Text bekommt den neutralen (Rule of 40, EV-Modelle bei Finanzsparte)
        else if (e.nebenwert) bm085Text("ni.$n").ifBlank { if (e.modell == Bewertungsmodelle085.Modell.DIVIDEND_H_MODEL) bm085Text("nebenwertInfo") else bm090Text("nebenwertNeutral") } else bm085Text("orientierungInfo"),
    )
    else e.wertJeAktie?.let { v -> Bewertungsmodelle.margeJeModell(v, kurs) }?.let { m ->
        append("\n\n").append(bmText("marge", Fmt.signedPct(m, 0), Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0)))
    }
    if (e.annahmen.isNotEmpty()) {
        append("\n\n").append(bmText("annahmen"))
        e.annahmen.forEach { append("\n• ").append(bm085Text("a." + it.art.name)).append(": ").append(annahmeWert085(it, bericht, seite)) }
    }
    bm085Text("q.$n").takeIf { it.isNotBlank() }?.let { append("\n\n").append(bmText("quelle", it)) }
}

// [0.90] Historienmodell mit zu kurzer Reihe: Text mit den Jahren der Reihe und dem Mindestwert
private fun kurzeReihe(jahre: Double?, historie: Boolean): Boolean = historie && app.tryfolio.engine.Bewertungsrouter.historieZuKurz(jahre)

private fun kurzeReiheText(jahre: Double): String =
    bm090Text("kurz.historie", Fmt.num(jahre, 0), Fmt.num(app.tryfolio.engine.Bewertungsrouter.HISTORIE_JAHRE_MIN, 0))

// [0.90] Historienmodelle mit Wert, aber zu kurzer Reihe (Zeilenname und Jahre): ohne sie bleiben bei Firmen mit wenigen Berichten (Deutsche Bank) weniger als vier Modelle
internal fun kurzeReihen(stand: ModellStand): List<Pair<String, Double>> =
    stand.erweitert.kurzeHistorie.mapNotNull { m ->
        stand.ergebnisse.firstOrNull { it.modell == m && it.anwendbar }?.annahmen?.firstOrNull { it.art == Art.JAHRE }?.wert?.let { bmText("m." + m.name) to it }
    } + stand.erweitert.modelle.filter { it.anwendbar && it.nebenwert && it.modell.name in app.tryfolio.engine.Bewertungsrouter.HISTORIE_MODELLE }.mapNotNull { e ->
        e.annahmen.firstOrNull { it.art == Bewertungsmodelle085.Art.JAHRE }?.wert?.takeIf { app.tryfolio.engine.Bewertungsrouter.historieZuKurz(it) }?.let { bm085Text("m." + e.modell.name) to it }
    }

// Wert einer Annahme mit Einheit.
private fun annahmeWert(a: Bewertungsmodelle.Annahme, bericht: String, seite: SeitenWaehrung): String = when (a.art.einheit) {
    Einheit.PROZENT -> Fmt.pct(a.wert, 1)
    Einheit.GELD -> seite.betrag(a.wert, bericht)
    Einheit.FAKTOR -> Fmt.num(a.wert, 1) + "×"
    Einheit.ZAHL -> if (a.art == Art.JAHRE) bmText("jahre", Fmt.num(a.wert, 0)) else if (a.art == Art.ABSCHLUSS_STATT_TTM) app.tryfolio.i18n.Offene3011Texte.t("bm.abschlussStatt") else if (a.art == Art.ZINS_QUELLE) bmText("zq." + zinsQuelleVon(a.wert).name) else if (a.art == Art.LEASING) bm090Text(if (a.wert > 0.5) "leasing.1" else "leasing.0") else Fmt.num(a.wert, 2)
}

// Steckbrief (engine/Steckbriefe) zu einem Modell: die Historien- und Branchenzeilen teilen sich den der eigenen Bewertung.
internal fun modellSteckbrief(m: Bewertungsmodelle.Modell): String = when (m) {
    Bewertungsmodelle.Modell.DCF -> "dcf"
    Bewertungsmodelle.Modell.GRAHAM_ZAHL -> "graham_zahl"
    Bewertungsmodelle.Modell.GRAHAM_FORMEL -> "graham_formel"
    Bewertungsmodelle.Modell.NETNET -> "netnet"
    Bewertungsmodelle.Modell.EPV -> "epv"
    Bewertungsmodelle.Modell.GORDON -> "gordon"
    Bewertungsmodelle.Modell.RESIDUAL -> "residual"
    Bewertungsmodelle.Modell.LYNCH -> "lynch"
    Bewertungsmodelle.Modell.KGV_HISTORIE, Bewertungsmodelle.Modell.EV_EBIT_HISTORIE, Bewertungsmodelle.Modell.KUV_HISTORIE,
    Bewertungsmodelle.Modell.KGV_BRANCHE -> "bewertung_eigen"
}

// Erklaerung, Rechnung, Annahmen und Quelle eines Modells fuer das Blatt.
private fun modellInfo(e: Bewertungsmodelle.Ergebnis, bericht: String, seite: SeitenWaehrung, kurs: Double?, ersetzt: Boolean = false): String = buildString {
    val n = e.modell.name
    // [0.83] Der Zweck steht im Steckbrief des Modells, nur die Zeilen zur eigenen Historie und Branche behalten ihren Satz
    if (modellSteckbrief(e.modell) == "bewertung_eigen") append(bmText("e.$n")).append("\n\n")
    append(bmText("rechnung")).append(": ").append(bmText("r.$n"))
    // Einstufung dieses Modells: Marge und Schwellen; Net-Net nennt nur eine Untergrenze
    val reiheJahre = e.annahmen.firstOrNull { it.art == Art.JAHRE }?.wert
    if (ersetzt && kurzeReihe(reiheJahre, e.modell.name in app.tryfolio.engine.Bewertungsrouter.HISTORIE_MODELLE)) append("\n\n").append(kurzeReiheText(reiheJahre!!))
    else if (ersetzt) append("\n\n").append(bm090Text("ersetzt." + e.modell.name))
    else if (!e.modell.gesamt) append("\n\n").append(bmText(if (e.modell == Bewertungsmodelle.Modell.NETNET) "untergrenzeInfo" else "nebenwertInfo"))
    else e.wertJeAktie?.let { v -> Bewertungsmodelle.margeJeModell(v, kurs) }?.let { m ->
        append("\n\n").append(bmText("marge", Fmt.signedPct(m, 0), Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0)))
    }
    if (e.annahmen.isNotEmpty()) {
        append("\n\n").append(bmText("annahmen"))
        e.annahmen.forEach { append("\n• ").append(bmText("a." + it.art.name)).append(": ").append(annahmeWert(it, bericht, seite)) }
    }
    bmText("q.$n").takeIf { it.isNotBlank() }?.let { append("\n\n").append(bmText("quelle", it)) }
}

/// Zeile eines Modells (0.81): Name und farbige Einstufung (Pille in den Signalfarben), darunter der Balken (gefuellt bis zum
// Wert, Strich beim Kurs) und Wert mit Abstand und Kurs in einer Zeile. Die Annahmen stehen erst im Blatt nach dem Tipp.
// Ohne Kurs bleibt die einfache Zeile mit Name und Wert. Die Einstufung gilt je Modell nach den Grundschwellen und ist
// keine Anlageberatung (der Hinweis steht am Kopf der Liste).
@Composable
private fun ModellZeile(
    name: String, wert: String, v: Double, kurs: Double?, kursText: String?, abstand: Double?, stufe: Bewertungsmodelle.Einordnung?,
    untergrenze: Boolean, pilleOverride: String? = null, onClick: () -> Unit,
) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = when (stufe) {
        Bewertungsmodelle.Einordnung.UNTERBEWERTET -> signal.up
        Bewertungsmodelle.Einordnung.UEBERBEWERTET -> signal.down
        Bewertungsmodelle.Einordnung.FAIR -> signal.warn
        null -> grau
    }
    val pille = when {
        stufe != null -> bmText("ein." + stufe.name)
        pilleOverride != null -> pilleOverride
        untergrenze -> bmText("untergrenze")
        else -> null
    }
    Column(Modifier.fillMaxWidth().zeilenKlick(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp)) {
        // Passt der Name samt Pille nicht in eine Zeile, ohne dass ein Wort mitten getrennt wird, steht die Pille unter dem Namen
        if (pille != null) {
            TitelMitPille(
                Modifier.fillMaxWidth(), titelEinzeilig = false, mitte = false, hatZusatz = false,
                titel = { Text(name, style = MaterialTheme.typography.bodyMedium) }, zusatz = {},
                pille = { EinstufungsPille(pille, farbe) },
                titelText = name, titelStil = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(name, style = MaterialTheme.typography.bodyMedium)
        }
        if (kurs != null && kursText != null) {
            Spacer(Modifier.height(6.dp))
            ModellBalken(v, kurs, farbe)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(bmText("wert", wert), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                    if (abstand != null && abs(abstand) >= 0.5) {
                        Spacer(Modifier.width(8.dp))
                        DirectionTriangle(abstand, width = 8.dp, color = farbe)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (abstand <= -100.0 && kurs != null && v > 0) app.tryfolio.i18n.Bewertung086Texte.t("zeile.mal", Fmt.num(kurs / v, 1)) else Fmt.pct(abs(abstand), 0),
                            style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false,
                        )
                    }
                }
                Text(bmText("kursZeile", kursText), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false)
            }
        } else {
            Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// Einstufung als Pille: Schrift in der Signalfarbe auf einem leichten Grund derselben Farbe, einzeilig.
@Composable
internal fun EinstufungsPille(text: String, farbe: androidx.compose.ui.graphics.Color) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = farbe, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(farbe.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

// Balken eines Modells: gefuellt bis zum Wert, ein Strich beim Kurs; die Skala reicht bis zum groesseren von beiden. Liegt der
// Strich vor dem Ende des Balkens, ist der Wert hoeher als der Kurs.
@Composable
private fun ModellBalken(wert: Double, kurs: Double, farbe: androidx.compose.ui.graphics.Color) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val tinte = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val h = 8.dp.toPx()
        val oben = (size.height - h) / 2f
        val hoechste = max(max(wert, kurs), 1e-9)
        balkenRect(bahn, Offset(0f, oben), Size(size.width, h))
        val w = (size.width * (max(wert, 0.0) / hoechste)).toFloat()
        if (w > 0f) balkenRect(farbe, Offset(0f, oben), Size(max(w, h), h))
        val mx = (size.width * (kurs / hoechste)).toFloat().coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
        drawLine(tinte, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 2.dp.toPx())
    }
}

// Hinweis unter Einordnung und Median, solange Zusatzdaten der Modelle fehlen
@Composable
private fun VorlaeufigHinweis(stand: ModellStand) {
    if (stand.vorlaeufig) Text(
        bm090Text("vorlaeufig.satz"), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
    )
}

// Balken der Spanne: Linie vom kleinsten bis zum groessten Modellwert, darauf die mittlere Hälfte als Band, der Median als Strich
// (Name darueber) und der Kurs als Strich (Name darunter).
@Composable
private fun SpannenBalken(g: Bewertungsmodelle.Gesamt, kurs: Double?, werte: List<Double>, kursText: String?) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val primaer = MaterialTheme.colorScheme.primary
    val band = primaer.copy(alpha = 0.35f)
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val tinte = MaterialTheme.colorScheme.onSurface
    val messer = rememberTextMeasurer()
    val klein = MaterialTheme.typography.labelSmall
    val textMedian = bmText("balken.median")
    val textKurs = bmText("balken.kurs") + (kursText?.let { " $it" } ?: "")
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(56.dp)) {
        val klo = werte.min()
        val khi = werte.max()
        val lo0 = if (kurs != null) min(klo, kurs) else klo
        val hi0 = if (kurs != null) max(khi, kurs) else khi
        val rand = (hi0 - lo0).takeIf { it > 0 }?.let { it * 0.04 } ?: 1.0
        val von = lo0 - rand
        val bis = hi0 + rand
        fun x(v: Double): Float = (((v - von) / (bis - von)).toFloat() * size.width).coerceIn(0f, size.width)
        val mitte = size.height / 2f
        val h = 8.dp.toPx()
        drawRoundRect(bahn, Offset(0f, mitte - h / 2), Size(size.width, h), CornerRadius(h / 2))
        drawLine(grau.copy(alpha = 0.7f), Offset(x(klo), mitte), Offset(x(khi), mitte), strokeWidth = 1.dp.toPx())
        val bx = x(g.unten)
        drawRoundRect(band, Offset(bx, mitte - h / 2), Size(max(x(g.oben) - bx, h), h), CornerRadius(h / 2))
        drawLine(primaer, Offset(x(g.median), mitte - 9.dp.toPx()), Offset(x(g.median), mitte + 9.dp.toPx()), strokeWidth = 2.dp.toPx())
        fun beschriften(t: String, mx: Float, oben: Float, farbe: androidx.compose.ui.graphics.Color) {
            val l = messer.measure(t, klein.copy(color = farbe))
            drawText(l, topLeft = Offset((mx - l.size.width / 2).coerceIn(0f, size.width - l.size.width), oben))
        }
        beschriften(textMedian, x(g.median), 0f, primaer)
        if (kurs != null) {
            drawLine(tinte, Offset(x(kurs), mitte - 12.dp.toPx()), Offset(x(kurs), mitte + 12.dp.toPx()), strokeWidth = 2.5.dp.toPx())
            beschriften(textKurs, x(kurs), mitte + 14.dp.toPx(), tinte)
        }
    }
}

// [0.90] DCF im Detail: aufklappbare Zeile unter dem DCF-Modell. Endwert-Anteil, Exit-Vielfache, Abstand zwischen Kosten und Endwachstum, Matrix des
// Werts je Aktie bei anderem Diskontsatz und Endwachstum, Reinvestitionsrate mit implizitem RONE und der Vergleich mit der IDW-Praxis.
@Composable
private fun DcfDetail(
    t: Bewertungsmodelle090.DcfTransparenz, symbol: String, kurs: Double?, bericht: String, seite: SeitenWaehrung, erp: Double,
) {
    var offen by rememberSaveable("dcf090-offen-$symbol") { mutableStateOf(false) }
    val unter = if (t.exitKgv != null) bm090Text("dcf.unter.kgv", Fmt.num(t.endwertAnteil, 0), Fmt.num(t.exitKgv, 1)) else bm090Text("dcf.unter", Fmt.num(t.endwertAnteil, 0))
    AufklappZeile(bm090Text("dcf.titel"), unter, offen) { offen = !offen }
    if (!offen) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    KeyValueRow(bm090Text("dcf.endwert"), Fmt.pct(t.endwertAnteil, 0), hint = bm090Text("dcf.endwert.hint"), titel = true)
    t.exitKgv?.let { Trennlinie(); KeyValueRow(bm090Text("dcf.exitKgv"), Fmt.num(it, 1) + "×", titel = true) }
    t.exitEvEbitda?.let { Trennlinie(); KeyValueRow(bm090Text("dcf.exitEv"), Fmt.num(it, 1) + "×", titel = true) }
    Trennlinie()
    KeyValueRow(bm090Text("dcf.exitFcf"), Fmt.num(t.exitFcf, 1) + "×", hint = bm090Text("dcf.exit.hint"), titel = true)
    Trennlinie()
    KeyValueRow(bm090Text("dcf.abstand"), bm090Text("dcf.abstand.wert", Fmt.num(t.abstand, 1)), titel = true)
    if (t.abstandWarnung) {
        Text(
            bm090Text("dcf.warnung", Fmt.num(t.abstandMin, 1)), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
        )
    }
    DcfMatrix(t, kurs, bericht, seite)
    t.reinvest?.let { r ->
        Trennlinie()
        val wert = when {
            r.rone != null -> bm090Text("dcf.reinv.wert", Fmt.num(r.rate * 100.0, 0), Fmt.num(r.rone, 1))
            r.rate <= 0.0 -> bm090Text("dcf.reinv.keine")
            else -> bm090Text("dcf.reinv.ohne", Fmt.num(r.rate * 100.0, 0))
        }
        KeyValueRow(bm090Text("dcf.reinv"), wert, hint = bm090Text("dcf.reinv.hint"), titel = true)
        if (r.hinweis != Bewertungsmodelle090.RoneHinweis.OK) {
            Text(
                bm090Text("dcf.rone." + r.hinweis.name), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
            )
        }
    }
    Text(
        bm090Text("dcf.idw", Fmt.num(erp, 2)), style = MaterialTheme.typography.bodySmall, color = grau,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 6.dp),
    )
}

// Matrix 3 mal 3: Zeilen Diskontsatz, Spalten Endwachstum, Wert je Aktie; die Mitte ist der DCF-Wert. Werte ueber dem Kurs gruen, darunter rot.
@Composable
private fun DcfMatrix(t: Bewertungsmodelle090.DcfTransparenz, kurs: Double?, bericht: String, seite: SeitenWaehrung) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text(bm090Text("dcf.matrix"), style = MaterialTheme.typography.labelMedium, color = grau)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(bm090Text("dcf.matrix.zeilen") + " / " + bm090Text("dcf.matrix.spalten"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1.2f))
            t.wachstum.forEach { w ->
                Text(Fmt.pct(w, 1), style = MaterialTheme.typography.labelMedium, color = grau, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            }
        }
        t.zins.forEachIndexed { i, z ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(Fmt.pct(z, 1), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1.2f))
                t.matrix[i].forEachIndexed { j, v ->
                    val farbe = when {
                        v == null || kurs == null -> MaterialTheme.colorScheme.onSurface
                        v >= kurs -> signal.up
                        else -> signal.down
                    }
                    Text(
                        v?.let { seite.betrag(it, bericht) } ?: "–", style = MaterialTheme.typography.bodySmall, color = farbe, textAlign = TextAlign.End,
                        fontWeight = if (i == 1 && j == 1) androidx.compose.ui.text.font.FontWeight.Bold else null,
                        maxLines = 1, softWrap = false, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// Kernzeile, Satz zur Lage des Kurses gegen den Median.
private fun medianSatz(g: Bewertungsmodelle.Gesamt, bericht: String, seite: SeitenWaehrung): String? {
    val a = g.abstandMedian ?: return null
    val med = seite.betrag(g.median, bericht)
    return when {
        abs(a) < 0.5 -> bmText("median.gleich", med)
        a < 0 -> bmText("median.unter", Fmt.pct(abs(a), 0), med)
        else -> bmText("median.ueber", Fmt.pct(abs(a), 0), med)
    }
}

// Ergebnis der Modelle samt Waage: laedt die Abschluesse und Kurse (Merker der Seite, einmal je Wert) und rechnet.
// Der Abschnitt und der Block „Signale“ oben auf der Seite rufen dieselbe Funktion auf und zeigen darum dasselbe.
internal class ModellStand(
    val lage: ModellLage, val ergebnisse: List<Bewertungsmodelle.Ergebnis>, val gesamt: Bewertungsmodelle.Gesamt?,
    val waage: BullBear.Waage?, val abschluesse: List<Qualitaet.Jahr>,
    val erweitert: Bewertungsmodelle085.Stand,
    // Zusatzdaten fehlen noch (ModellDaten.vorlaeufig)
    val vorlaeufig: Boolean = false,
) {
    // Streuung und "Uneinheitlich" aus denselben Werten wie Median und Spanne (Bewertungsmodelle085.auswerten), auch im Bericht
    val streuFaktor: Double? by lazy {
        app.tryfolio.engine.Runde17x.streuMass(Bewertungsmodelle085.kombinierteWerte(ergebnisse, erweitert, lage.eingabe.gattung))
    }
    val uneinheitlich: Boolean get() = Bewertungsmodelle085.uneinheitlich(gesamt, streuFaktor)
}

// [0.90] Zins und Praemie des zentralen Kostensatzes fuer eine Aktie, geladen im Hintergrund; null bis zur Antwort
@Composable
internal fun rememberKapitalUmfeld(state: AppState, handelsWaehrung: String): KapitalUmfeld? {
    val u by androidx.compose.runtime.produceState<KapitalUmfeld?>(null, handelsWaehrung) { value = ohneAbbruch { state.kapitalUmfeld(handelsWaehrung) }.getOrNull() }
    return u
}

private val laenderPraemieDatei: LaenderPraemie.Datei? by lazy {
    runCatching { LaenderPraemie.lesen(app.tryfolio.market.Daten.text(LaenderPraemie.DATEI)) }.getOrNull()
}

internal fun laenderPraemieFuer(land: String): Double {
    val iso3 = Bewertungsmodelle085.landZuIso3(land) ?: return 0.0
    return laenderPraemieDatei?.let { LaenderPraemie.fuer(it, iso3)?.laenderPraemie } ?: 0.0
}

// [0.90] SEC-Stichtage (nur US-Firmen in Dollar mit Kontaktkennung) fuer die EV/EBITDA-Historie des Modells; null ohne Kennung, ohne SEC-Berichte
// oder ausserhalb der USA. Die Reihen liegen schon im Zwischenspeicher der Karte "Bewertung gegen die eigene Geschichte".
private suspend fun secBasenFuer(state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, jahre: List<Qualitaet.Jahr>): List<Historie078.Basis>? {
    val kennung = app.tryfolio.market.SecInsider.kennung(state.settingsFlow.value.secKontakt) ?: return null
    if (quote?.nativeCurrency != "USD" || symbol.contains('.')) return null
    val bericht = p.financialCurrency.ifBlank { jahre.lastOrNull()?.waehrung.orEmpty() }.ifBlank { "USD" }
    if (bericht != "USD") return null
    val splits = runCatching { state.market.splits(symbol) }.getOrNull().orEmpty()
    return app.tryfolio.market.Historie078Abruf.secReihen(symbol, kennung, splits, "USD")?.basen?.takeIf { it.isNotEmpty() }
}

// [0.90] Die eine Stelle, die die Zusatzdaten der Modelle laedt: Seite, Bericht (Dossier) und Finder rufen sie auf, damit alle dieselbe Eingabe rechnen
// (Zinsen, Kurse, SEC-Stichtage und Dividenden gleichzeitig; haengt eine Quelle, rechnen die Modelle nach zwanzig Sekunden ohne sie).
// schlank: ohne Baender der Geschichte und ohne SEC-Stichtage (Finder-Liste: hunderte Werte, kein schwerer Abruf je Wert; ihr Median folgt dann den Jahresabschluessen)
// neu: ein vorlaeufiger Stand im Speicher gilt nicht, die Quellen werden noch einmal gefragt (Nachladen der offenen Seite)
internal suspend fun modellDatenLaden(
    state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, j: List<Qualitaet.Jahr>, schlank: Boolean = false, neu: Boolean = false,
): ModellDaten {
    val roh = if (schlank) modellRohLaden(state, symbol, quote, p, j, schlank = true)
    else (ModellRohSpeicher.holen(symbol) as? ModellRoh)?.takeIf { it.vollstaendig || !neu } ?: modellRohGemeinsam(state, symbol, quote, p, j)
    return modellDatenAus(state, symbol, p, j, roh, vereinfacht = schlank && roh.baender.isEmpty())
}

// Der letzte vollstaendige Stand des Werts (hoechstens einen Tag alt), ohne Abruf der Quellen; null ohne ihn
internal suspend fun modellDatenVomLetztenStand(state: AppState, symbol: String, p: MarketApi.Profile, j: List<Qualitaet.Jahr>): ModellDaten? =
    ModellRohSpeicher.letzterVoller(symbol)?.let { modellDatenAus(state, symbol, p, j, it, vereinfacht = false) }

private suspend fun modellDatenAus(state: AppState, symbol: String, p: MarketApi.Profile, j: List<Qualitaet.Jahr>, roh: ModellRoh, vereinfacht: Boolean): ModellDaten {
    val aktien = p.mehr.aktien.takeIf { it > 0 } ?: j.lastOrNull()?.aktien
    val splits = if (GewinnSchnitt.splitVerdacht(j, aktien)) ohneAbbruch { state.market.splits(symbol) }.getOrNull().orEmpty() else emptyList()
    return ModellDaten(
        null, roh.kurse, splits, roh.zins, state.erpWahl(), state.residualBleibt(), state.bazinZiel(), roh.sec.orEmpty(), roh.sec != null, state.sbcModus(),
        roh.div?.first, roh.div?.second, roh.div?.third, roh.baender, vereinfacht = vereinfacht, vorlaeufig = !roh.vollstaendig,
    )
}

// Ein voller Abruf je Wert: Seite, Dossier und Nachladen warten auf denselben. Er laeuft im Bereich der App weiter, auch wenn die Seite vorher
// verlassen wird; sonst begaennen die vielen Anfragen an die SEC beim naechsten Oeffnen von vorn.
private val modellFlug = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<ModellRoh>>()

private suspend fun modellRohGemeinsam(state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, j: List<Qualitaet.Jahr>): ModellRoh {
    val neu = state.imAppBereich {
        try {
            val geladen = modellRohLaden(state, symbol, quote, p, j, schlank = false)
            // Fiel eine Quelle aus, gilt der letzte vollstaendige Stand weiter, statt dass Modelle verschwinden
            (if (geladen.vollstaendig) geladen else ModellRohSpeicher.letzterVoller(symbol) ?: geladen).also {
                if (it === geladen) ModellRohSpeicher.merken(symbol, it)
            }
        } finally { modellFlug.remove(symbol) }
    }
    val laufend = modellFlug.putIfAbsent(symbol, neu)
    if (laufend == null) neu.start() else neu.cancel()
    return (laufend ?: neu).await()
}

private suspend fun modellRohLaden(
    state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, j: List<Qualitaet.Jahr>, schlank: Boolean,
): ModellRoh = kotlinx.coroutines.coroutineScope {
    // Baender der eigenen Geschichte: dieselbe Funktion wie die Karte im Blatt Finanzen (spannenLaden), damit Modell und Seite einen Median nennen
    val bj = async<Map<Historie078.Art, Historie078.Spanne>> {
        if (schlank) SpannenSpeicher.holen(symbol).orEmpty() else kotlinx.coroutines.withTimeoutOrNull(90_000L) {
            val q = quote ?: return@withTimeoutOrNull null
            ohneAbbruch { spannenLaden(state, symbol, q, p, state.settingsFlow.value.secKontakt, j) }.getOrNull()
        }.also { if (it == null) SpannenAusfall.melden(symbol, true) }?.associate { it.art to it.spanne }.orEmpty()
    }
    val z = async { kotlinx.coroutines.withTimeoutOrNull(20_000L) { ohneAbbruch { state.sichererZinsFuer(quote?.nativeCurrency.orEmpty()) }.getOrNull() } }
    val k0 = async { kotlinx.coroutines.withTimeoutOrNull(20_000L) { ohneAbbruch { state.kurseNativ(symbol) }.getOrNull().orEmpty() }.orEmpty() }
    // Antwort der SEC-Stichtage; false, wenn die Zeitgrenze griff
    var secFertig = schlank
    val s = async {
        if (schlank) null else kotlinx.coroutines.withTimeoutOrNull(90_000L) { ohneAbbruch { secBasenFuer(state, symbol, quote, p, j) }.getOrNull().also { secFertig = true } }
    }
    // [0.90] Die SEC-Stichtage reichen bis 2009 zurueck, die Tageskurse (kurseNativ) nur sechs Jahre: EV/EBIT, EV/FCF und P/FFO bekamen damit nur Stichtage der
    // letzten sechs Jahre, bei Exxon (Verlustjahr 2020) 5,75 Jahre, und galten als zu kurz (Nebenwert). Mit SEC-Reihe gilt die ganze Kursreihe (dieselbe wie im Band der Seite).
    val k = async {
        val kurz = k0.await()
        if (s.await() == null) kurz
        else kotlinx.coroutines.withTimeoutOrNull(20_000L) { ohneAbbruch { state.gesamtHistorie(symbol) }.getOrNull().orEmpty() }?.takeIf { it.size > kurz.size } ?: kurz
    }
    // Ex-Tage der Dividenden (ganze Historie): Kalenderjahre in Folge fuer Weiss und die Summe der letzten zwoelf Monate
    val d = async {
        if (p.dividendYield <= 0.0 && p.dividendRate <= 0.0) null else kotlinx.coroutines.withTimeoutOrNull(20_000L) {
            ohneAbbruch { state.market.gesamtDividendenNativ(symbol, "1mo") }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { l ->
                val jetzt = System.currentTimeMillis()
                Triple(
                    app.tryfolio.engine.Bewertungsmodelle090Paket4.jahreInFolge(l.map { it.exDate }, jetzt),
                    l.filter { it.exDate > jetzt - 365L * 86_400_000L && it.exDate <= jetzt }.sumOf { it.amount }.takeIf { it > 0.0 },
                    app.tryfolio.engine.Analysis.dividends(l).growth,
                )
            }
        }
    }
    val (zins, kurse, sec, div) = Quad(z.await(), k.await(), s.await(), d.await())
    val baender = bj.await()
    val fehlt = app.tryfolio.engine.Modelldatenlage.ausgefallen(
        zinsAusgefallen = zins == null,
        kurseLeer = kurse.isEmpty(),
        geschichteAusgefallen = schlank || SpannenAusfall.war(symbol),
        secAusgefallen = schlank || !secFertig || (sec == null && app.tryfolio.market.Historie078Abruf.secAusgefallen(symbol)),
        dividendenAusgefallen = div == null && (p.dividendYield > 0.0 || p.dividendRate > 0.0),
    )
    // Ein Stand mit ausgefallener Geschichte ersetzt keine guten Baender
    if (!schlank && (fehlt.isEmpty() || SpannenSpeicher.holen(symbol) == null)) SpannenSpeicher.merken(symbol, baender)
    ModellRoh(zins, kurse, sec, div, baender, vollstaendig = fehlt.isEmpty())
}

@Composable
internal fun rememberModellStand(
    state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung, merker: SeitenMerker?,
): ModellStand? {
    val p = profile ?: return null
    var jahre by gemerkt<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
    var keineAbschluesse by gemerkt(merker, "mod/keineAbschluesse") { false }
    // Antwortet die Quelle nicht, ist das keine leere Liste: noch einmal versuchen, sonst blieben die Modelle bis zum Verlassen der Seite weg
    LaunchedEffect(symbol) {
        for (pause in longArrayOf(0L) + Modelldatenlage.ABSCHLUESSE_MS) {
            if (!jahre.isNullOrEmpty()) break
            kotlinx.coroutines.delay(pause)
            val antwort = ohneAbbruch { state.jahresabschluesseOderNull(symbol) }.getOrNull()
            if (antwort != null) {
                if (jahre.isNullOrEmpty()) jahre = antwort
                keineAbschluesse = antwort.isEmpty()
                break
            }
        }
    }
    var daten by gemerkt<ModellDaten?>(merker, "mod/daten") { null }
    var stabil by gemerkt(merker, "mod/stabil") { false }
    val bereit = rememberModelleStabil(merker, symbol)
    // [0.90] Das Branchen-KGV (Datei der Branchen) gehoert zum stabilen Stand: laedt die Datei erst nach den Zusatzdaten, kam ein Modell (KGV gegen die Branche) eine Sekunde spaeter dazu
    // und der Median sprang (5 auf 6 Modelle); hoechstens drei Sekunden ab Aufruf der Seite warten, ohne Datei rechnet es ohne
    val damodaran = LangeLageDaten.damodaran.rememberDatei()
    val damodaranFrist = rememberFristAbgelaufen("damodaran" to symbol, 3_000L)
    val seitenStart = remember(symbol) { System.currentTimeMillis() }
    val j = jahre
    LaunchedEffect(symbol, keineAbschluesse) { if (keineAbschluesse) stabil = true }
    LaunchedEffect(symbol, j) {
        if (j.isNullOrEmpty() || daten != null) return@LaunchedEffect
        // [0.81] Signale oben und Abschnitt unten rufen diese Funktion beide auf: geladen wird einmal je Seite (im Bereich der Seite)
        // [0.90] Zwei Stufen (erst ohne Baender und SEC-Stichtage, dann mit ihnen, kalt bis zu einer Minute). Die Seite zeigt den vollen Stand, sobald er da ist, hoechstens
        // MODELL_FRIST_MS lang; danach den ersten, und trifft der volle Stand spaeter ein, wird die Anzeige genau einmal auf ihn aktualisiert (danach stabil). Liegt er schon im Speicher
        // (auch vom Dossier gefuellt), steht er sofort da. Das Dossier nimmt immer den vollen Stand; die Seite zieht nach. Vorher zeigen Zeile und Abschnitt ihren Platzhalter.
        val laden: suspend () -> Unit = {
            if (ModellRohSpeicher.liegtVor(symbol)) {
                daten = modellDatenLaden(state, symbol, quote, p, j)
                stabil = true
            } else {
                val start = seitenStart
                val letzter = modellDatenVomLetztenStand(state, symbol, p, j)
                daten = letzter ?: modellDatenLaden(state, symbol, quote, p, j, schlank = true)
                if (letzter != null) stabil = true
                kotlinx.coroutines.coroutineScope {
                    val voll = async { ohneAbbruch { modellDatenLaden(state, symbol, quote, p, j) }.getOrNull() }
                    val rest = (MODELL_FRIST_MS - (System.currentTimeMillis() - start)).coerceAtLeast(0L)
                    kotlinx.coroutines.withTimeoutOrNull(rest) { voll.await() }?.let { daten = it }
                    stabil = true
                    // Der spaete Wechsel auf den vollen Stand; bis dahin ist die Anzeige als vorlaeufig gekennzeichnet
                    voll.await()?.let { daten = it }
                }
                // Fiel eine Quelle aus, fragt die offene Seite sie mit wachsenden Pausen noch einmal
                for (pause in Modelldatenlage.NACHLADEN_MS) {
                    if (daten?.vorlaeufig != true) break
                    kotlinx.coroutines.delay(pause)
                    ohneAbbruch { modellDatenLaden(state, symbol, quote, p, j, neu = true) }.getOrNull()?.let { daten = it }
                }
            }
        }
        if (merker != null) merker.starte("mod/daten/laden/$symbol") { laden() } else laden()
    }
    // Vor dem stabilen Stand rechnet und zeigt nichts (Platzhalter in der Signalzeile, kein Abschnitt)
    if (!bereit || (damodaran == null && !damodaranFrist)) return null
    val brancheKgv = remember(damodaran, p.industry) { damodaran?.let { d -> Damodaran.branche(d, p.industry)?.werte?.lastOrNull() } }
    val abschluesse = j?.takeIf { it.isNotEmpty() } ?: return null
    val d = daten ?: return null
    val risikofrei = state.riskFree * 100.0
    // Waage aus dem Fuer und Wider derselben Seite (ChancenUndRisiken legt sie im Merker ab); ohne Waage die Grundschwellen
    val waage = merker?.zustand<BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }?.value
    // [0.81] Signale oben und Abschnitt unten brauchen dieselben Modelle: gerechnet wird einmal je Eingabe (im Merker der Seite), nicht
    // bei jedem der beiden Aufrufe und nicht bei jedem Aufbau der Seite
    val laenderPraemie = remember(p.country) { laenderPraemieFuer(p.country) }
    val eingaben = listOf(p, quote?.nativePrice, quote?.peRatio, quote?.nativeCurrency, abschluesse, d, seite, risikofrei, brancheKgv, waage?.wert, laenderPraemie, d.zins?.wert, d.erp, d.residualBleibt)
    val rechne = {
        val l = modellEingabe(p, quote, abschluesse, seite, risikofrei, d, brancheKgv, laenderPraemie)
        // Eine Quelle fuer Modellmenge, Median und Urteil: dieselbe Funktion wie im Bericht und im Finder
        val aus = Bewertungsmodelle085.auswerten(l.eingabe, waage?.wert, kennzahlenFehlen(p, quote))
        ModellStand(l, aus.basis, aus.gesamt, waage, abschluesse, aus.erweitert, vorlaeufig = d.vorlaeufig)
    }
    val stand = if (merker != null) merker.gerechnet("mod/stand", eingaben, rechne) else remember(*eingaben.toTypedArray()) { rechne() }
    val gesamt = stand.gesamt
    // [0.81] Ohne Gesamtwert bleibt der Abschnitt weg, ausser Modelle sind als unplausibel ausgeschieden (dann steht der Grund da) oder es gibt Modelle
    // mit Wert, die fuer ein Urteil nicht reichen (weniger als vier, [0.90]): dann stehen ihre Werte und Nebenwerte ohne Einordnung da
    if (gesamt == null && stand.ergebnisse.none { it.grund == Bewertungsmodelle.Grund.UNPLAUSIBEL } &&
        stand.erweitert.modelle.none { it.grund == Bewertungsmodelle085.Grund.UNPLAUSIBEL } && kurzeReihen(stand).isEmpty() &&
        stand.ergebnisse.none { it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 } && stand.erweitert.modelle.none { it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 }
    ) return null
    return stand
}

@Composable
internal fun BewertungModelleAbschnitt(
    state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung, merker: SeitenMerker?,
) {
    val p = profile ?: return
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    val stand = rememberModellStand(state, symbol, quote, profile, seite, merker) ?: return
    BewertungModelleAnzeige(stand, symbol, quote, p, seite, merker, fx) { zu -> BilanzBlatt(state, symbol, name, quote, profile, zu) }
}

// [0.90] Eine Zeile der Liste ohne Einordnung (zu wenige Modelle): Name, Wert, Hinweis und das Blatt mit den Annahmen
private class NullZeile(val name: String, val wert: String, val hint: String, val klick: () -> Unit)

// Darstellung des Abschnitts aus dem fertigen Stand der Modelle. Getrennt vom Laden der Zahlen, damit die Bildtests sie ohne
// AppState mit festen Daten zeigen; bilanzBlatt ist das Blatt der Bilanzpruefung (braucht den AppState).
@Composable
internal fun BewertungModelleAnzeige(
    stand: ModellStand, symbol: String, quote: Quote?, p: MarketApi.Profile, seite: SeitenWaehrung, merker: SeitenMerker?,
    fx: Map<String, Double>, jetzt: Long = 0L, bilanzBlatt: @Composable (zu: () -> Unit) -> Unit,
) {
    val abschluesse = stand.abschluesse
    val lage = stand.lage
    val ergebnisse = stand.ergebnisse
    val waage = stand.waage
    val gesamt = stand.gesamt
    val bericht = lage.bericht
    if (gesamt == null) {
        // Keine Einordnung: zu wenige zaehlende Modelle (unter Bewertungsmodelle.SPANNE_MIN_MODELLE) oder Werte, die nicht zum Kurs passen.
        // Die Modelle und Nebenwerte stehen mit ihren Werten da; ein Median gibt es nur als Information (infoMedian), nie als Urteil.
        val unplausibel = ergebnisse.any { it.grund == Bewertungsmodelle.Grund.UNPLAUSIBEL } || stand.erweitert.modelle.any { it.grund == Bewertungsmodelle085.Grund.UNPLAUSIBEL }
        val zaehlWerte = remember(ergebnisse, stand.erweitert, lage.eingabe.gattung) { Bewertungsmodelle085.kombinierteWerte(ergebnisse, stand.erweitert, lage.eingabe.gattung) }
        val zuWenig = !unplausibel && zaehlWerte.size < Bewertungsmodelle.SPANNE_MIN_MODELLE
        val ersetztNull = remember(stand.erweitert, lage.eingabe.gattung) { Bewertungsmodelle085.ersetzt(stand.erweitert, lage.eingabe.gattung) }
        var infoNull by remember(symbol) { mutableStateOf<Bewertungsmodelle.Ergebnis?>(null) }
        var infoNull085 by remember(symbol) { mutableStateOf<Bewertungsmodelle085.Ergebnis?>(null) }
        FirmaAbschnitt(
            bmText("titel"), KernZeile(listOf(KernTeil(if (zuWenig) bm090Text("zuwenig.kern") else bmText("ohneGesamt.kern"))), KernTeil(bmText("keineBeratung"))), bmText("info"), firmaOffen(merker, "modelle"), titelGross = true,
        ) {
            VorlaeufigHinweis(stand)
            val kurzeZeilen = kurzeReihen(stand)
            // [0.90] Zu wenige zaehlende Modelle: der Satz nennt die Zahl, die Mindestzahl und, wenn kurze Reihen der Grund sind, diesen
            Text(
                when {
                    zuWenig -> bm090Text("zuwenig.satz", Fmt.num(zaehlWerte.size.toDouble(), 0), Fmt.num(Bewertungsmodelle.SPANNE_MIN_MODELLE.toDouble(), 0)) +
                        (if (kurzeZeilen.isNotEmpty()) " " + bm090Text("kurz.grund", Fmt.num(app.tryfolio.engine.Bewertungsrouter.HISTORIE_JAHRE_MIN.toDouble(), 0)) else "")
                    else -> bmText("ohneGesamt.satz")
                },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
            )
            // Median nur zur Information, mit der Zahl der Modelle; ohne Einordnung, Spanne und Kursziel
            Bewertungsmodelle.infoMedian(zaehlWerte)?.takeIf { zuWenig }?.let { m ->
                Text(
                    bm090Text("zuwenig.median", Fmt.num(zaehlWerte.size.toDouble(), 0), seite.betrag(m, bericht)),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
                )
            }
            val kurzeNamen = kurzeZeilen.map { it.first }.toSet()
            // Modelle mit Wert: zaehlende (hint "zaehlt") und Nebenwerte (hint "Nebenwert"), jeweils ohne Urteil je Zeile; ein Tipp oeffnet das Blatt mit den Annahmen
            val mitWertZeilen = if (unplausibel) emptyList() else {
                ergebnisse.filter { it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 && bmText("m." + it.modell.name) !in kurzeNamen }.map { e ->
                    val zaehlt = e.modell.gesamt && e.modell !in ersetztNull
                    NullZeile(bmText("m." + e.modell.name), seite.betrag(e.wertJeAktie!!, bericht), bm090Text(if (zaehlt) "kurz.zaehlt" else "zuwenig.nebenwert")) { infoNull = e }
                } + stand.erweitert.modelle.filter { it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 && bm085Text("m." + it.modell.name) !in kurzeNamen }.map { e ->
                    NullZeile(bm085Text("m." + e.modell.name), seite.betrag(e.wertJeAktie!!, bericht), bm090Text(if (e.zaehlt) "kurz.zaehlt" else "zuwenig.nebenwert")) { infoNull085 = e }
                }
            }
            val ohneWert = ergebnisse.filter { !it.anwendbar && it.grund != Bewertungsmodelle.Grund.BANK && it.grund != Bewertungsmodelle.Grund.REIT }
            var zeile = 0
            ohneWert.forEach { e ->
                if (zeile++ > 0) Trennlinie()
                KeyValueRow(bmText("m." + e.modell.name), "–", hint = e.grund?.let { bmText("g." + it.name) }, titel = true)
            }
            mitWertZeilen.forEach { z ->
                if (zeile++ > 0) Trennlinie()
                KeyValueRow(z.name, z.wert, hint = z.hint, titel = true, onClick = z.klick)
            }
            kurzeZeilen.forEach { (name, jahre) ->
                if (zeile++ > 0) Trennlinie()
                KeyValueRow(name, "–", hint = bm090Text("kurz.hint", Fmt.num(jahre, 0), Fmt.num(app.tryfolio.engine.Bewertungsrouter.HISTORIE_JAHRE_MIN, 0)), titel = true)
            }
        }
        infoNull?.let { e ->
            val sb = modellSteckbrief(e.modell)
            MarktInfoBlatt(bmText("m." + e.modell.name), modellInfo(e, bericht, seite, lage.eingabe.kurs, e.modell in ersetztNull), sb, steckbriefName = sb == "bewertung_eigen") { infoNull = null }
        }
        infoNull085?.let { e ->
            MarktInfoBlatt(bm085Text("m." + e.modell.name), modellInfo085(e, bericht, seite, lage.eingabe.kurs)) { infoNull085 = null }
        }
        return
    }
    val kurs = lage.eingabe.kurs
    val erweitert = stand.erweitert
    // [0.90] Basismodelle, die ein zaehlendes Zusatzmodell in der Spanne ersetzt (Bank: Excess Return statt Residualeinkommen): sie bleiben als Nebenwert sichtbar
    val ersetzt = remember(erweitert, lage.eingabe.gattung) { Bewertungsmodelle085.ersetzt(erweitert, lage.eingabe.gattung) }
    var zusatzInfo by remember(symbol) { mutableStateOf<String?>(null) }
    val werte = remember(ergebnisse, erweitert, lage.eingabe.gattung) {
        Bewertungsmodelle085.kombinierteWerte(ergebnisse, erweitert, lage.eingabe.gattung)
    }
    val pruefung = remember(abschluesse, p, quote?.marketCap, fx, bericht) {
        Bewertungsmodelle.pruefung(abschluesse, boersenwertBericht(bericht, p, quote, fx), p.sector, p.industry, seite.nach("USD").umrechnen(1.0, bericht).takeIf { it.second == "USD" }?.first)
    }

    // Kernaussage: Einordnung, Einstufung nach den festen Regeln und Kursziel, darunter gut sichtbar der Hinweis
    // Eigene Rechnung und Analystenkonsens stehen getrennt und mit Quelle da: „Fair bewertet“ ist das Urteil der Modelle,
    // „Raten zum Kauf“ die Meinung der Analysten. Die Einstufung nach Regeln und Waage steht in der Zeile darunter.
    val analystenRichtung = app.tryfolio.engine.AnalystenAnzeige.richtung(p.recommendation)
    val analystenLage = app.tryfolio.engine.SignalUeberblick.analysten(analystenRichtung, p.analystCount)
    val kern = KernZeile(
        listOfNotNull(
            gesamt.einordnung?.let { KernTeil(Widerspruch081Texte.t("w.kern.modelle", if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("ein.uneinheitlich") else bmText("ein." + it.name))) },
            if (analystenLage != null) KernTeil(
                Widerspruch081Texte.t(
                    "w.kern.analysten",
                    Verstaendnis081Texte.t(when (analystenRichtung) { 1 -> "sb.an.kaufen"; 0 -> "sb.an.halten"; else -> "sb.an.verkaufen" }),
                ),
            ) else null,
            KernTeil(bmText("kursziel", seite.betrag(gesamt.kursziel, bericht))),
        ),
        KernTeil(bmText("keineBeratung")),
    )
    var infoBlatt by remember(symbol) { mutableStateOf<Bewertungsmodelle.Ergebnis?>(null) }
    var infoBlatt085 by remember(symbol) { mutableStateOf<Bewertungsmodelle085.Ergebnis?>(null) }
    var bilanz by remember(symbol) { mutableStateOf(false) }
    var herleitungBlatt by remember(symbol) { mutableStateOf(false) }
    var grenzenBlatt by remember(symbol) { mutableStateOf(false) }
    val de = I18n.lang == Lang.DE
    FirmaAbschnitt(bmText("titel"), kern, bmText("info"), firmaOffen(merker, "modelle"), titelGross = true) {
        VorlaeufigHinweis(stand)
        // Einstufung: ein Tipp erklaert die Regeln mit ihren Schwellen und der Waage
        gesamt.einstufung?.let { st ->
            InfoWertZeile(
                Widerspruch081Texte.t("w.stufe"), if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("ein.uneinheitlich") else bmText("stufe." + st.name), bmText("stufeZeile"),
                bmText(
                    "regel", Fmt.signedPct(Bewertungsmodelle.KAUFEN_AB, 0), Fmt.signedPct(Bewertungsmodelle.VERKAUFEN_UNTER, 0),
                    Fmt.num(Bewertungsmodelle.WAAGE_SCHIEBT, 0), BewertungsmodelleTexte.waageZahl(Bewertungsmodelle.WAAGE_FALLE),
                ) + "\n\n" + app.tryfolio.i18n.Bewertung086Texte.t("regel.spanne", Fmt.pct(Bewertungsmodelle.SPANNE_MARGE_MIN, 0)) +
                    "\n\n" + app.tryfolio.i18n.Bewertung086Texte.t("regel.uneinheitlich", Fmt.num(Bewertungsmodelle085.STREUUNG_UNEINHEITLICH, 0), Fmt.num(app.tryfolio.engine.Runde17x.QUARTIL_UNEINHEITLICH, 0)),
            )
            // [0.90] Unsicherheitsstufe nach der Zahl der Modelle (ab 6 normal, 4 bis 5 erhoeht, 3 hoch), eine kurze Zeile unter der Einstufung
            Bewertungsmodelle085.unsicherheit(gesamt.anzahl)?.let { u ->
                Text(
                    app.tryfolio.i18n.Bewertung086Texte.t("unsicher." + u.name, gesamt.anzahl.toString()), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp),
                )
            }
        }
        Text(
            bmText("keineBeratung"), style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
        )
        // Rechenweg mit den Zahlen dieser Aktie und die Grenzen der Methode, beide als Blatt
        if (gesamt.herleitung != null) {
            AmpelZeile(bmText("herl.titel"), null, BewertungsmodelleTexte.herleitungKurz(de, gesamt) { Fmt.signedPct(it, 0) }.orEmpty()) { herleitungBlatt = true }
        }
        AmpelZeile(bmText("grenzen.titel"), null, if (stand.uneinheitlich) app.tryfolio.i18n.Bewertung086Texte.t("grenze.uneinheitlich") else BewertungsmodelleTexte.grenzeKurz(de, gesamt.einordnung)) { grenzenBlatt = true }
        medianSatz(gesamt, bericht, seite)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) }
        SpannenBalken(gesamt, kurs, werte, kurs?.let { seite.betrag(it, bericht) })
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(app.tryfolio.i18n.Bewertung086Texte.t("bal.tief", seite.betrag(werte.first(), bericht)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Text(app.tryfolio.i18n.Bewertung086Texte.t("bal.hoch", seite.betrag(werte.last(), bericht)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        val unter = listOfNotNull(
            gesamt.ueberKurs?.let { bmText("kern.ueber", it.toString(), gesamt.anzahl.toString()) } ?: bmText("kern.ohneKurs", gesamt.anzahl.toString()),
            if (gesamt.anzahl >= Bewertungsmodelle.VIERTEL_AB) app.tryfolio.i18n.Bewertung086Texte.t("kern.haelfte", seite.betrag(gesamt.unten, bericht), seite.betrag(gesamt.oben, bericht))
                else bmText("kern.spanne", seite.betrag(gesamt.unten, bericht), seite.betrag(gesamt.oben, bericht)),
            gesamt.lage?.let { if (gesamt.anzahl >= Bewertungsmodelle.VIERTEL_AB) app.tryfolio.i18n.Bewertung086Texte.t("lage." + it.name) else bmText("lage." + it.name) },
            bmText("streuung", Fmt.pct(gesamt.streuung, 0)),
            bmText("gattung." + lage.eingabe.gattung.name).takeIf { lage.eingabe.gattung != Bewertungsmodelle.Gattung.NORMAL },
        ).joinToString(PUNKT)
        PunktText(unter, Modifier.padding(horizontal = 20.dp).padding(top = 6.dp))

        val mitWert = ergebnisse.filter { it.anwendbar && it.wertJeAktie != null }
        val fehlt = ergebnisse.filter { !it.anwendbar && it.grund != Bewertungsmodelle.Grund.BANK && it.grund != Bewertungsmodelle.Grund.REIT }
        // Die Einstufungen der Zeilen sind Urteile: der Hinweis steht gleich daneben
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) { Zwischenkopf(bmText("kopf.modelle")) }
            Text(
                bmText("keineBeratung"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 20.dp, bottom = 4.dp),
            )
        }
        val kursText = kurs?.let { seite.betrag(it, bericht) }
        mitWert.forEachIndexed { i, e ->
            if (i > 0) Trennlinie()
            val v = e.wertJeAktie ?: return@forEachIndexed
            val istErsetzt = e.modell in ersetzt
            ModellZeile(
                // Der Prozentwert neben dem Pfeil ist dieselbe Sicherheitsmarge wie im Blatt und in der Einstufung (Runde 8b, 972)
                bmText("m." + e.modell.name), seite.betrag(v, bericht), v, kurs, kursText, Bewertungsmodelle.margeJeModell(v, kurs),
                if (istErsetzt) null else Bewertungsmodelle.ordnungJeModell(e.modell, v, kurs), !e.modell.gesamt && !istErsetzt,
                if (e.modell == Bewertungsmodelle.Modell.GRAHAM_FORMEL || istErsetzt) bmText("nebenwert") else null,
            ) { infoBlatt = e }
            // [0.90] Wie der DCF zustande kommt: Endwert-Anteil, Matrix, Exit-Vielfache, Reinvestition (aufklappbar, gemerkt je Wert)
            if (e.modell == Bewertungsmodelle.Modell.DCF && !istErsetzt) erweitert.zusatz.dcf?.let { t ->
                Trennlinie()
                DcfDetail(t, symbol, kurs, bericht, seite, lage.eingabe.erp)
            }
            // [0.90] Franchise Value (Ertragswert minus grober Wiederbeschaffungswert) als Erklaerzeile unter dem Ertragswert
            if (e.modell == Bewertungsmodelle.Modell.EPV) erweitert.zusatz.franchise?.let { f ->
                Trennlinie()
                KeyValueRow(
                    bm090Text("fv.titel"), if (f.franchise > 0.0) bm090Text("fv.wert", seite.betrag(f.franchise, bericht)) else bm090Text("fv.keine"),
                    hint = bm090Text("fv.hint", seite.betrag(f.epv, bericht), seite.betrag(f.arv, bericht)), titel = true, onClick = { zusatzInfo = "fv" },
                )
            }
        }
        val mitWert085 = erweitert.modelle.filter { it.anwendbar && it.wertJeAktie != null }
        // [0.90] Nebenwerte ohne Wert (Bazin, Rankia, Justified P/B, Buchwert ohne AOCI) stehen nicht in der Liste der fehlenden Modelle
        val fehlt085 = erweitert.modelle.filter {
            !it.anwendbar && it.grund != Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG && it.grund != Bewertungsmodelle085.Grund.KEIN_SAAS &&
                it.modell !in Bewertungsmodelle090.OHNE_FEHLZEILE
        }
        if (mitWert085.isNotEmpty()) {
            Zwischenkopf(bm085Text("kopf.neu"))
            mitWert085.forEachIndexed { i, e ->
                if (i > 0) Trennlinie()
                val v = e.wertJeAktie ?: return@forEachIndexed
                val stufe = if (!e.zaehlt) null else Bewertungsmodelle.margeJeModell(v, kurs)?.let { Bewertungsmodelle.ordnungFuer(Bewertungsmodelle.stufeFuer(it)) }
                ModellZeile(
                    bm085Text("m." + e.modell.name), seite.betrag(v, bericht), v, kurs, kursText, Bewertungsmodelle.margeJeModell(v, kurs),
                    stufe, !e.zaehlt, if (!e.zaehlt) bm085Text(if (e.nebenwert) "nebenwert" else "orientierung") else null,
                ) { infoBlatt085 = e }
            }
        }
        val zu = erweitert.zusatz
        val hatVertiefung = erweitert.fcfReverseDcf != null || erweitert.evaAnalyse != null || erweitert.shareholderYield != null || erweitert.ruleOf40 != null ||
            zu.szenario != null || zu.bank != null || zu.kiyohara != null || zu.capex != null || zu.rendite != null || zu.ruleOfX != null
        if (hatVertiefung) {
            Zwischenkopf(bm085Text("kopf.kennzahlen"))
            var zIdx = 0
            erweitert.fcfReverseDcf?.let { f ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm085Text("d.fcfRev.titel"),
                    bm085Text("d.fcfRev.wert", Fmt.signedPct(f.implizitesWachstum, 1)),
                    hint = bm085Text("d.fcfRev.hint", Fmt.pct(f.fcfYieldEv, 1), Fmt.num(f.evFcf, 1) + "×", Fmt.pct(f.wacc, 1)),
                    titel = true,
                )
            }
            erweitert.evaAnalyse?.let { ev ->
                if (zIdx++ > 0) Trennlinie()
                val lageText = bm085Text(if (ev.wertschaffend) "d.eva.wertschaffend" else "d.eva.vernichtend")
                KeyValueRow(
                    bm085Text("d.eva.titel"),
                    bm085Text("d.eva.wert", Fmt.signedPct(ev.spread, 1)),
                    hint = bm085Text("d.eva.hint", Fmt.pct(ev.roic, 1), Fmt.pct(ev.wacc, 1)) + PUNKT + lageText,
                    titel = true,
                )
            }
            erweitert.shareholderYield?.let { sy ->
                if (zIdx++ > 0) Trennlinie()
                val chowder = sy.chowder?.let { PUNKT + bm085Text("d.tsy.chowder", Fmt.pct(it, 1)) }.orEmpty()
                KeyValueRow(
                    bm085Text("d.tsy.titel"),
                    bm085Text("d.tsy.wert", Fmt.pct(sy.gesamtRendite, 1)),
                    hint = bm085Text("d.tsy.hint", Fmt.pct(sy.dividendenRendite, 1), Fmt.pct(sy.rueckkaufRendite, 1)) + chowder,
                    titel = true,
                )
            }
            erweitert.ruleOf40?.let { r40 ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm085Text("d.r40.titel"),
                    bm085Text("d.r40.wert", Fmt.pct(r40.punktzahl, 0)),
                    hint = bm085Text("d.r40.hint", Fmt.signedPct(r40.umsatzWachstum, 0), Fmt.pct(r40.marge, 0)) + PUNKT + bm085Text("d.r40." + r40.stufe.name),
                    titel = true,
                )
            }
            // [0.90] Zeilen ohne Spannenwert: Szenario-DCF, P/TBV gegen ROTCE, P/PPNR, Net Cash nach Kiyohara, EV/(EBITDA minus Capex)
            zu.szenario?.let { s ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm090Text("sz.titel"), bm090Text("sz.wert", seite.betrag(s.baer, bericht), seite.betrag(s.bulle, bericht)),
                    hint = bm090Text("sz.hint", seite.betrag(s.baer, bericht), seite.betrag(s.basis, bericht), seite.betrag(s.bulle, bericht), Fmt.num(s.streuung, 0)),
                    titel = true, onClick = { zusatzInfo = "sz" },
                )
            }
            zu.bank?.let { b ->
                if (b.ptbv != null || b.rotce != null) {
                    if (zIdx++ > 0) Trennlinie()
                    val wert = when {
                        b.ptbv != null && b.rotce != null -> bm090Text("bk.ptbv.wert", Fmt.num(b.ptbv, 1), Fmt.num(b.rotce, 1))
                        b.ptbv != null -> bm090Text("bk.ptbv.nurptbv", Fmt.num(b.ptbv, 1))
                        else -> bm090Text("bk.ptbv.nurrotce", Fmt.num(b.rotce ?: 0.0, 1))
                    }
                    KeyValueRow(bm090Text("bk.ptbv.titel"), wert, hint = bm090Text("bk.ptbv.hint", Fmt.num(b.kapitalkosten, 1)), titel = true, onClick = { zusatzInfo = "bk.ptbv" })
                }
                b.pPpnr?.let { p2 ->
                    if (zIdx++ > 0) Trennlinie()
                    KeyValueRow(bm090Text("bk.ppnr.titel"), bm090Text("bk.ppnr.wert", Fmt.num(p2, 1)), hint = bm090Text("bk.ppnr.hint"), titel = true, onClick = { zusatzInfo = "bk.ppnr" })
                }
            }
            zu.kiyohara?.let { k ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm090Text("ki.titel"), bm090Text("ki.wert", Fmt.num(k.quote * 100.0, 0)),
                    hint = bm090Text("ki.hint") + (if (k.finanzsparte) PUNKT + bm090Text("ki.finanz") else "") + (k.cnper?.let { PUNKT + bm090Text("ki.cnper", Fmt.num(it, 1)) }.orEmpty()) + (if (k.mitWertpapieren) "" else PUNKT + bm090Text("ki.ohneWp")),
                    titel = true, onClick = { zusatzInfo = "ki" },
                )
            }
            zu.capex?.let { c ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm090Text("cx.titel"), bm090Text("cx.wert", Fmt.num(c.evEbitdaCapex, 1)),
                    hint = bm090Text("cx.hint", Fmt.num(c.evEbitda, 1), Fmt.num(c.capexAnteil, 0)), titel = true, onClick = { zusatzInfo = "cx" },
                )
            }
            // [0.90] Paket 4: erwartete Jahresrendite (Rechnung des Fair-Value-Rechners) und Rule of X neben der Rule of 40, beide ohne Spannenwert
            zu.rendite?.let { r ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm090Text("re.titel"), bm090Text("re.wert", Fmt.num(r.rendite, 1)),
                    hint = bm090Text("re.hint", Fmt.num(r.wachstum, 1), bm090Text(if (r.analysten) "re.quelle.analysten" else "re.quelle.bisher"), Fmt.num(r.exitKgv, 1) + "×"),
                    titel = true, onClick = { zusatzInfo = "re" },
                )
            }
            zu.ruleOfX?.let { x ->
                if (zIdx++ > 0) Trennlinie()
                KeyValueRow(
                    bm090Text("rx.titel"), bm090Text("rx.wert", Fmt.num(x.punktzahl, 0)),
                    hint = bm090Text("rx.hint", Fmt.num(x.wachstum, 0), Fmt.num(x.marge, 0)), titel = true, onClick = { zusatzInfo = "rx" },
                )
            }
        }
        if (fehlt.isNotEmpty() || fehlt085.isNotEmpty()) {
            Zwischenkopf(bmText("kopf.fehlt"))
            var fIdx = 0
            fehlt.forEach { e ->
                if (fIdx++ > 0) Trennlinie()
                KeyValueRow(bmText("m." + e.modell.name), "–", hint = e.grund?.let { bmText("g." + it.name) }, titel = true)
            }
            fehlt085.forEach { e ->
                if (fIdx++ > 0) Trennlinie()
                KeyValueRow(bm085Text("m." + e.modell.name), "–", hint = e.grund?.let { bm085Text("g." + it.name) }, titel = true)
            }
        }
        // Qualitaetspruefung neben den Werten: Piotroski, Altman, Beneish, Ohlson O-Score; ein Tipp oeffnet das Blatt der Bilanz
        val teile = bilanzMessungen(pruefung.piotroski, pruefung.altman, false) +
            listOfNotNull(
                pruefung.beneish?.let { bmText(if (it.auffaellig) "q.m.auffaellig" else "q.m.unauffaellig") },
                pruefung.ohlson?.let { bm085Text("d.ohlson." + it.zone.name, Fmt.pct(it.wahrscheinlichkeit * 100.0, 0)) },
                app.tryfolio.i18n.Scores090Texte.cFlag(abschluesse, p.sector, p.industry),
                bm090Text("q.altmanFinanz").takeIf { pruefung.finanzsparte },
            )
        if (teile.isNotEmpty()) {
            AmpelZeile(bmText("q.titel"), null, teile.first(), teile.drop(1).joinToString(PUNKT).ifEmpty { null }) { bilanz = true }
        }
        OffenlegungZeile(
            quote?.let { it.marketTime.takeIf { m -> m > 0L } ?: it.updatedAt } ?: 0L,
            app.tryfolio.ui.ExportBauer.anzeigeZone(symbol, quote), jetzt,
        )
    }
    infoBlatt?.let { e ->
        val sb = modellSteckbrief(e.modell)
        MarktInfoBlatt(bmText("m." + e.modell.name), modellInfo(e, bericht, seite, kurs, e.modell in ersetzt), sb, steckbriefName = sb == "bewertung_eigen") { infoBlatt = null }
    }
    infoBlatt085?.let { e ->
        MarktInfoBlatt(bm085Text("m." + e.modell.name), modellInfo085(e, bericht, seite, kurs)) { infoBlatt085 = null }
    }
    zusatzInfo?.let { k ->
        val text = when (k) {
            "sz" -> bm090Text("sz.info", Fmt.num(Bewertungsmodelle090.SZENARIO_STREUUNG, 0))
            "ki" -> bm090Text("ki.info") + "\n\n" + bmText("quelle", bm090Text("ki.quelle"))
            else -> bm090Text("$k.info")
        }
        MarktInfoBlatt(bm090Text("$k.titel"), text) { zusatzInfo = null }
    }
    if (herleitungBlatt) {
        val zeilen = BewertungsmodelleTexte.herleitung(
            de, gesamt, seite.betrag(gesamt.median, bericht), kurs?.let { seite.betrag(it, bericht) } ?: "–", waage?.let { S.bbStufe(it.stufe.ordinal) },
            { Fmt.pct(it, 0) }, { Fmt.signedPct(it, 0) }, { Fmt.num(it, 1) },
            uneinheitlich = if (stand.uneinheitlich) (stand.streuFaktor ?: 0.0) to (gesamt.einstufung?.let { s -> bmText("stufe." + s.name) }.orEmpty()) else null,
        )
        MarktInfoBlatt(bmText("herl.titel"), zeilen.joinToString("\n") { "• $it" } + "\n\n" + bmText("keineBeratung")) { herleitungBlatt = false }
    }
    if (grenzenBlatt) {
        MarktInfoBlatt(bmText("grenzen.titel"), BewertungsmodelleTexte.grenzen(de) { Fmt.pct(it, 0) }.joinToString("\n") { "• $it" }) { grenzenBlatt = false }
    }
    if (bilanz) bilanzBlatt { bilanz = false }
    if (ergebnisse.any { it.modell == Bewertungsmodelle.Modell.KGV_BRANCHE && it.anwendbar }) {
        QuellenMelden(QuelleLink("Aswath Damodaran, NYU Stern", Damodaran.SEITE))
    }
}
