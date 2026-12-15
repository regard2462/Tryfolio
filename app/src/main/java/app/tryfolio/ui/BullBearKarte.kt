package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.hausGegenlauf
import app.tryfolio.marktmachtFuer
import app.tryfolio.kapitalverwendung
import app.tryfolio.data.Quote
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.BullBear
import app.tryfolio.engine.Derivatives
import app.tryfolio.i18n.S
import app.tryfolio.market.Leerpositionen
import app.tryfolio.market.MarketApi

// Chancen und Risiken auf der Seite einer Aktie (seit 5.7 als Bull- und Bear-Case, seit 5.92 mit Analysten, Stimmung
// aus Optionen und Leerverkaeufen und Einzelheiten per Tipp): was dafuer und was dagegen spricht, aus Schlagzeilen
// (mit antippbarem Beleg) und Kennzahlen. Wie die Waage rechnet, steht hinter dem Info-Symbol.

// Einzelheiten, die ein Tipp auf einen Punkt oeffnet.
internal enum class Detail { ANALYSTEN, INSIDER, LEER, OPTIONEN, BEWERTUNG, BILANZ, EREIGNISSE, KONGRESS, FDA, WARNZEICHEN }

// Wohin ein Punkt fuehrt; null, wenn ein Tipp nur die Erklaerung zeigt.
private fun ziel(pt: BullBear.Punkt): Detail? = when (pt.kennzahl) {
    BullBear.Kennzahl.INSIDER_KAUFEN, BullBear.Kennzahl.INSIDER_VERKAUFEN -> Detail.INSIDER
    BullBear.Kennzahl.LEERVERKAUF_HOCH -> Detail.LEER
    BullBear.Kennzahl.ANALYSTEN_POSITIV, BullBear.Kennzahl.ANALYSTEN_SKEPTISCH, BullBear.Kennzahl.ANALYSTEN_VERHALTEN,
    BullBear.Kennzahl.STUFEN_HOCH, BullBear.Kennzahl.STUFEN_AB, BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN, BullBear.Kennzahl.HAUS_GEGENLAUF_VERKAUFEN -> Detail.ANALYSTEN
    BullBear.Kennzahl.BEWERTUNG_HOCH, BullBear.Kennzahl.BEWERTUNG_NIEDRIG, BullBear.Kennzahl.BEWERTUNG_ROT -> Detail.BEWERTUNG
    BullBear.Kennzahl.SCHULDEN, BullBear.Kennzahl.NETTOKASSE, BullBear.Kennzahl.BILANZ_GEFAEHRDET, BullBear.Kennzahl.BILANZ_AUFFAELLIG, BullBear.Kennzahl.PIOTROSKI_SCHWACH, BullBear.Kennzahl.BILANZ_AMPEL -> Detail.BILANZ
    BullBear.Kennzahl.UEBERTROFFEN, BullBear.Kennzahl.VERFEHLT -> Detail.EREIGNISSE
    BullBear.Kennzahl.KONGRESS_KAUFT, BullBear.Kennzahl.KONGRESS_VERKAUFT -> Detail.KONGRESS
    BullBear.Kennzahl.FDA_ZULASSUNG, BullBear.Kennzahl.FDA_RUECKRUF -> Detail.FDA
    BullBear.Kennzahl.WARNZEICHEN, BullBear.Kennzahl.VERWAESSERUNG, BullBear.Kennzahl.VERWAESSERUNG_VERTRAG -> Detail.WARNZEICHEN
    else -> if (pt.thema == BullBear.Thema.ABSTUFUNG) Detail.ANALYSTEN else null
}

// ISIN-Laender, deren Insidermeldungen in Euro stehen
private val EURO_LAENDER = setOf("DE", "NL", "FR", "AT", "IT", "ES", "BE", "FI", "IE", "PT", "LU")

// Was die Dialoge der Karte vom Lader brauchen: Optionsdaten und Stufe der Waage.
internal class ChancenDialogDaten(val optionen: MarketApi.OptionVolumes?, val waageStufe: Int?)

@Composable
private fun DialogDatenMelden(merker: SeitenMerker, daten: ChancenDialogDaten?) {
    val ziel = merker.zustand<ChancenDialogDaten?>("chancen/dialog") { null }
    SideEffect {
        val alt = ziel.value
        if (alt?.optionen !== daten?.optionen || alt?.waageStufe != daten?.waageStufe) ziel.value = daten
    }
}

// Lader der Karte: holt die Staende, rechnet die Punkte einmal (Ergebnis im Merker der Seite) und gibt die Zeilen als Modell
// an die LazyColumn der Seite (chancenAbschnitt). Er zeichnet selbst nichts; Dialoge und Blaetter stehen in ChancenDialoge.
@Composable
internal fun ChancenUndRisiken(
    state: AppState, symbol: String, isin: String, quote: Quote?, profile: MarketApi.Profile?, news: List<MarketApi.NewsItem>,
    // Bull- und Bear-Case nur bei Aktien
    aktie: Boolean,
    usWert: Boolean,
    // Optionen an US-Boersen fuer diesen Wert
    mitOptionen: Boolean,
    seite: SeitenWaehrung,
    ziel: Geldanzeige,
    // [0.77] Kongress und Hoch-/Abstufungen aus denselben Daten wie die Signale-Zeile unter dem Chart
    signale: SignaleStand? = null,
    merker: SeitenMerker,
    // [0.90] false, solange der Netzstand der Insider aussteht: Insider-Punkte, Haeufung und Waage warten, statt mit dem Zwischenstand zu springen (rememberInsiderBereit)
    insiderBereit: Boolean = true,
    onNews: (MarketApi.NewsItem) -> Unit,
) {
    // Nur die Staende auf dem Geraet, ohne Abruf: Die Karten mit Abruf oeffnen erst im Blatt
    LaunchedEffect(symbol, isin) {
        runCatching { state.secOhneNetz() }
        runCatching { state.bafinLaden(netz = false) }
        if (isin.length == 12) {
            app.tryfolio.market.EuInsider.landFuerIsin(isin)?.let { runCatching { state.euLaden(it, netz = false) } }
            Leerpositionen.landFuerIsin(isin)?.let { runCatching { state.lpLaden(it, netz = false) } }
        }
    }
    // Jahresabschluesse fuer Altman- und Beneish-Wert der Waage
    var abschluesse by gemerkt<List<app.tryfolio.engine.Qualitaet.Jahr>?>(merker, "chancen/abschluesse") { null }
    LaunchedEffect(symbol, aktie) { if (aktie && abschluesse == null) abschluesse = runCatching { state.jahresabschluesse(symbol) }.getOrNull() }
    var optionen by gemerkt<MarketApi.OptionVolumes?>(merker, "chancen/optionen") { null }
    // [0.88] Haeuser gegen den eigenen 13F-Bestand: erst die gemerkten Faelle, dann der Abruf im Hintergrund (US-Aktien)
    var gegenlauf by gemerkt<List<app.tryfolio.engine.HausGegenlauf.Fall>>(merker, "chancen/gegenlauf") { app.tryfolio.hausGegenlaufGemerkt(symbol) }
    // [0.90] Die Waage wartet auf Insider, 13F-Gegenlauf und Vertraege (hoechstens INSIDER_FRIST_MS), damit sie nach dem Erscheinen nicht noch umspringt
    var gegenlaufFertig by gemerkt(merker, "chancen/gegenlaufFertig") { !(aktie && usWert) }
    LaunchedEffect(symbol, aktie, usWert) {
        if (aktie && usWert) gegenlauf = runCatching { state.hausGegenlauf(symbol, profile?.country) }.getOrDefault(gegenlauf)
        gegenlaufFertig = true
    }
    val vertraegeFertig = gemerkt(merker, "chancen/vertraegeFertig") { !(aktie && usWert) }
    val waageFrist = rememberFristAbgelaufen("waage" to symbol, INSIDER_FRIST_MS)
    LaunchedEffect(symbol, mitOptionen, isin) { if (mitOptionen) optionen = runCatching { state.market.optionVolumes(symbol, isin) }.getOrNull() }
    val sec by state.sec.collectAsStateWithLifecycle()
    val bafin by state.bafin.collectAsStateWithLifecycle()
    val leer by state.leerpositionen.collectAsStateWithLifecycle()
    val fda by state.fda.collectAsStateWithLifecycle()
    val eu by state.euInsider.collectAsStateWithLifecycle()
    val welt by state.weltInsider.collectAsStateWithLifecycle()
    val achtkSchwer by app.tryfolio.market.AchtKAbruf.schwere.collectAsStateWithLifecycle()
    val secFormenStand by state.secFormen.collectAsStateWithLifecycle()
    val fxRaten by state.market.fxKurse.collectAsStateWithLifecycle()
    // [0912] Punkte 23 bis 27: eigene Schwankung, Bewertungs- und Bilanzampel, Trend, duenne Marge (Eingaben wie die Zeilen der Seite)
    val vertraege = rememberVertraege(state, symbol, aktie, usWert, quote, achtkSchwer[symbol], merker, vertraegeFertig)
    val luecken = rememberLueckenEingabe(state, symbol, quote, profile, aktie, abschluesse, seite, fxRaten, merker, vertraege)
    val leerTitel = merker.gerechnet("chancen/leerTitel", listOf(leer, isin)) { Leerpositionen.LAENDER.firstNotNullOfOrNull { leer[it]?.titel?.get(isin) } }
    // [0.88] Aktienzahl im Jahresvergleich (SEC, verwaessert): aus dem Speicher; die companyfacts werden nur geholt, wenn die Firma neue
    // Wertpapiere angemeldet hat (Shelf, 424B5, Item 3.02), sonst kostet die Waage keinen Abruf
    var kapital by remember(symbol) { mutableStateOf<app.tryfolio.engine.Kapitalverwendung.Ergebnis?>(null) }
    LaunchedEffect(symbol, aktie, usWert, achtkSchwer[symbol]) {
        if (!aktie || !usWert) return@LaunchedEffect
        val erg = app.tryfolio.market.AchtKAbruf.gemerkt(symbol) ?: return@LaunchedEffect
        val meldungen = app.tryfolio.market.AchtK.kapitalMeldungen(erg.warnzeichen, java.time.LocalDate.now(java.time.ZoneOffset.UTC))
        kapital = app.tryfolio.market.KapitalAbruf.gemerkt(erg.cik) ?: if (meldungen > 0) runCatching { state.kapitalverwendung(symbol) }.getOrNull() else null
    }
    // Die Punkte laufen aus dem Aufbau: Beim Zurueckscrollen kommt das gemerkte Ergebnis, solange die Eingaben gleich sind
    val punkte = merker.gerechnet(
        "chancen/punkte",
        listOf(quote?.nativePrice, quote?.marketCap, fxRaten, profile, news, sec, bafin, leerTitel, fda, eu, welt, aktie, signale?.kongress, signale?.stufen, achtkSchwer[symbol], abschluesse, gegenlauf, kapital, luecken, insiderBereit),
    ) {
        if (!aktie) return@gerechnet emptyList<BullBear.Punkt>()
        val fdaJetzt = fda[symbol]
        // Insider-Trend der Signale-Zeile: dieselbe Rechnung, dasselbe Fenster (90 Tage)
        val insiderErgebnis = if (insiderBereit) signalInsider(sec, bafin, eu, welt, symbol, isin) else null
        val insider = insiderErgebnis?.wert
        // Leerverkaeufe wie in der Zeile darunter: US-Werte am Streubesitz, sonst die gemeldeten Positionen am Grundkapital
        val leerUs = usWert && (profile?.mehr?.leerQuote ?: 0.0) > 0
        val p = profile
        // Marktwert in der Waehrung der Abschlusszahlen (Kasse, Schulden, Cashflow stehen dort)
        val marktwert = p?.let { boersenwertBericht(it.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }, it, quote, fxRaten) } ?: 0.0
        // Altman nur in der gefaehrdeten Zone, Beneish nur ueber der Schwelle (wie im Blatt Bilanz)
        val letzterAbschluss = abschluesse?.lastOrNull()
        // [0.90] Hersteller mit Finanzsparte: kein Altman Z (Kundenkredite zaehlten als Industrieschulden)
        val altmanZ = letzterAbschluss?.takeIf { !app.tryfolio.engine.Qualitaet.finanzsparte(p?.industry.orEmpty(), abschluesse.orEmpty()) }?.let { l -> app.tryfolio.engine.Qualitaet.fassung(p?.sector.orEmpty(), p?.industry.orEmpty())?.let { fa -> runCatching { app.tryfolio.engine.Qualitaet.altman(l, marktwert.takeIf { it > 0.0 }, fa) }.getOrNull() } }
            ?.takeIf { it.zone == app.tryfolio.engine.Qualitaet.Zone.GEFAEHRDET }?.z
        val beneishM = abschluesse?.takeIf { !app.tryfolio.engine.Qualitaet.ausgenommen(p?.sector.orEmpty(), p?.industry.orEmpty()) }?.let { runCatching { app.tryfolio.engine.Beneish.berechne(it) }.getOrNull() }?.takeIf { it.auffaellig }?.m
        val firmenStamm = app.tryfolio.market.Gleichwerte.stamm(quote?.name?.ifBlank { null } ?: p?.longName ?: p?.shortName ?: symbol)
        val f = BullBear.Fakten(
            altman = altmanZ, beneish = beneishM,
            piotroski = abschluesse?.let { runCatching { app.tryfolio.engine.Qualitaet.piotroski(it) }.getOrNull() }?.takeIf { it.geprueft >= 6 }?.score,
            // Die Summe nur dort, wo die Meldungen in USD oder EUR stehen (US-Werte und Euro-Laender); sonst unbekannt
            insiderKauf = insiderErgebnis?.kaufBetrag?.takeIf { usWert || isin.take(2) in EURO_LAENDER },
            kurs = quote?.nativePrice ?: 0.0, kursziel = p?.targetPrice ?: 0.0, empfehlung = p?.recommendationMean ?: 0.0,
            // Yahoo-Werte kommen in Prozent (MarketApi rechnet mal 100), BullBear erwartet Anteile
            analysten = p?.analystCount ?: 0, umsatzWachstum = (p?.revenueGrowth ?: 0.0) / 100, gewinnWachstum = (p?.earningsGrowth ?: 0.0) / 100,
            gewinnMarge = (p?.profitMargin ?: 0.0) / 100, kasse = p?.totalCash ?: 0.0, schulden = p?.totalDebt ?: 0.0,
            // [RM-16] Rueckkaeufe des letzten Abschlusses am Boersenwert, [RM-18] Gesamtkapitalrendite des letzten Abschlusses
            rueckkaufRendite = run {
                val l = abschluesse?.let { app.tryfolio.engine.Qualitaet.einheitBereinigt(it) }?.maxByOrNull { it.ende }
                val rk = l?.rueckkauf?.takeIf { it > 0.0 && it.isFinite() }
                if (rk != null && marktwert > 0.0) rk / marktwert else 0.0
            },
            roa = letzterAbschluss?.let { l ->
                val n = l.nettogewinn?.takeIf { it.isFinite() }
                val s = l.bilanzsumme?.takeIf { it > 0.0 && it.isFinite() }
                if (n != null && s != null) n / s else 0.0
            } ?: 0.0,
            freierCashflow = p?.freeCashflow ?: 0.0, marktwert = marktwert, kgv = quote?.peRatio ?: 0.0,
            kgvErwartet = p?.forwardPe ?: 0.0, beta = p?.beta ?: 0.0,
            // Dieselbe Quote wie im Bericht: Dividende je Aktie durch Gewinn je Aktie, wenn beide in einer Waehrung stehen, sonst die Zahl des Anbieters
            ausschuettung = run {
                val gleich = p != null && p.eps > 0.0 && (p.financialCurrency.isBlank() || p.financialCurrency == quote?.nativeCurrency)
                BullBear.ausschuettungsquote((p?.payoutRatio ?: 0.0) / 100, if (gleich) p?.dividendRate ?: 0.0 else 0.0, if (gleich) p?.eps ?: 0.0 else 0.0)
            },
            zumHoch = quote?.takeIf { it.weekHigh52 > 0 && it.price > 0 }?.let { it.price / it.weekHigh52 } ?: 0.0,
            dividendenRendite = (p?.dividendYield ?: 0.0) / 100, eigenkapitalRendite = (p?.returnOnEquity ?: 0.0) / 100,
            branche = p?.sector.orEmpty(), industrie = p?.industry.orEmpty(),
            ergebnisse = p?.epsHistory.orEmpty().map { it.actual to it.estimate }, insider = insider,
            leerverkauf = if (leerUs) p?.mehr?.leerQuote else leerTitel?.summe, leerUs = leerUs,
            fdaZulassungen = fdaJetzt?.zulassungen?.count { it.art != app.tryfolio.market.Fda.Art.ANWENDUNG },
            fdaRueckrufe = fdaJetzt?.rueckrufe?.count { it.klasse == 1 },
            kongress = signale?.kongress?.let { it.kaeufe to it.verkaeufe }, stufen = signale?.stufen?.let { it.hoch to it.ab }, warnzeichen = achtkSchwer[symbol], hausGegenlauf = gegenlauf,
            luecken = luecken,
            warnThemen = BullBear.warnThemen(
                app.tryfolio.market.AchtKAbruf.gemerkt(symbol)?.warnzeichen.orEmpty()
                    .filter { app.tryfolio.market.AchtK.schwer(it) && app.tryfolio.market.AchtK.zaehlt(it) }.map { it.art.name },
            ),
            aktienPlus = kapital?.let { app.tryfolio.engine.Kapitalverwendung.aktienPlus(it, java.time.LocalDate.now(java.time.ZoneOffset.UTC)) },
            kapitalMeldungen = app.tryfolio.market.AchtKAbruf.gemerkt(symbol)
                ?.let { app.tryfolio.market.AchtK.kapitalMeldungen(it.warnzeichen, java.time.LocalDate.now(java.time.ZoneOffset.UTC)) } ?: 0,
                   stamm = firmenStamm,
            // [0.86] Waehrung, Land und Rechtsform der Firma: Meldungen einer gleichnamigen Firma anderswo zaehlen in der Waage nicht
            zuordnung = app.tryfolio.engine.NewsZuordnung.kontext(quote?.name?.ifBlank { null } ?: p?.longName ?: p?.shortName ?: symbol, symbol, isin, listOf(quote?.nativeCurrency, p?.financialCurrency)),
        )
        val schlagzeilen = BullBear.zurFirma(news.map { BullBear.Schlagzeile(it.title, it.published, it.id) }, symbol, firmenStamm)
        BullBear.auswerten(f, schlagzeilen, System.currentTimeMillis())
    }
    val analystenDa = profile?.let { it.targetPrice > 0 || it.recommendation.isNotBlank() } == true
    // Leerverkaeufe in einer Zeile: US-Werte aus den Yahoo-Kennzahlen, sonst aus den Listen in Paris, Stockholm, London.
    // Oben das Urteil in Worten, darunter klein Zahl und Richtung (5.94).
    val leerZeile: Pair<String, String>? = run {
        val m = profile?.mehr
        if (usWert && m != null && m.leerQuote > 0) {
            S.lvStufe(Bewertungsblick.leerStufe(m.leerQuote, true)) to
                S.crLeer(Fmt.pct(m.leerQuote, 2), Bewertungsblick.leerTrend(m.leerAktien, m.leerAktienVormonat)?.ordinal, true)
        } else leerTitel?.let { t ->
            val vor = t.verlauf.getOrNull(t.verlauf.size - 5)?.s
            S.lvStufe(Bewertungsblick.leerStufe(t.summe, false)) to
                S.crLeer(Fmt.pct(t.summe, 2), Bewertungsblick.leerTrend(t.summe, vor)?.ordinal, false)
        }
    }
    val o = optionen?.takeIf { it.total > 0 }
    // [0.88 Welle 2] Signal-Haeufung aus den Staenden der Seite, ohne eigenen Abruf; zaehlt nicht in die Waage
    val leerStand: Pair<Int, Boolean>? = run {
        val m = profile?.mehr
        if (usWert && m != null && m.leerQuote > 0) Bewertungsblick.leerStufe(m.leerQuote, true) to (Bewertungsblick.leerTrend(m.leerAktien, m.leerAktienVormonat) == Bewertungsblick.Trend.FALLEND)
        else leerTitel?.let { t -> Bewertungsblick.leerStufe(t.summe, false) to (Bewertungsblick.leerTrend(t.summe, t.verlauf.getOrNull(t.verlauf.size - 5)?.s) == Bewertungsblick.Trend.FALLEND) }
    }
    val heuteTag = app.tryfolio.engine.Uhr.heute().toEpochDay()
    // Rueckkaeufe des letzten Abschlusses am Boersenwert, wie in der Waage
    val rueckkaufAnteil = run {
        val l = abschluesse?.let { app.tryfolio.engine.Qualitaet.einheitBereinigt(it) }?.maxByOrNull { it.ende }
        val rk = l?.rueckkauf?.takeIf { it > 0.0 && it.isFinite() }
        val mw = profile?.let { boersenwertBericht(it.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }, it, quote, fxRaten) } ?: 0.0
        if (rk != null && mw > 0.0) rk / mw else 0.0
    }
    val haeufung = merker.gerechnet("chancen/haeufung", listOf(sec, bafin, eu, welt, aktie, signale?.stufen, achtkSchwer[symbol], gegenlauf, leerStand, secFormenStand[symbol], isin, heuteTag, rueckkaufAnteil, insiderBereit)) {
        if (!aktie || !insiderBereit) null
        else app.tryfolio.engine.SignalHaeufung.rechnen(
            haeufungSignale(symbol, isin, sec, bafin, eu, welt, app.tryfolio.market.AchtKAbruf.gemerkt(symbol), signale?.stufen, secFormenStand[symbol], gegenlauf, leerStand?.first, leerStand?.second ?: false, heuteTag, rueckkaufAnteil),
            heuteTag,
        )
    }
    // Die Waage steht erst nach dem Netzstand der Insider und, soweit vorhanden, dem 13F-Gegenlauf und den Vertraegen (sonst sprang sie, und mit ihr die Schwellen der
    // Bewertung nach Modellen); der Netzstand der Insider hat seine eigene Frist, die uebrigen Abrufe hoechstens bis dieselbe Frist ablaeuft
    val waageBereit = insiderBereit && ((gegenlaufFertig && vertraegeFertig.value) || waageFrist)
    val waageBereitMerker = merker.zustand<Boolean>(WAAGE_BEREIT_SCHLUESSEL) { false }
    SideEffect { if (waageBereitMerker.value != waageBereit) waageBereitMerker.value = waageBereit }
    // [0.90] Kommen 13F-Gegenlauf und Vertraege erst nach der Frist, zeigt die Waage zuerst den Stand ohne sie und wechselt genau einmal auf den vollen Stand (danach stabil), statt bei jedem Eintreffen umzuspringen
    val waageVoll = gegenlaufFertig && vertraegeFertig.value
    val waageLive = if (waageBereit) BullBear.waage(punkte) else null
    var waageGezeigt by gemerkt<BullBear.Waage?>(merker, "chancen/waageGezeigt") { null }
    val waage = if (waageLive != null && (waageGezeigt == null || waageVoll)) waageLive else waageGezeigt
    SideEffect { if (waage != waageGezeigt) waageGezeigt = waage }
    // Fuer die Bewertung nach Modellen und den Export derselben Seite
    val waageMerker = merker.zustand<BullBear.Waage?>(WAAGE_SCHLUESSEL) { null }
    SideEffect { if (waageMerker.value != waage) waageMerker.value = waage }
    val marktmacht by androidx.compose.runtime.produceState<app.tryfolio.engine.Marktmacht.Ergebnis?>(null, symbol, aktie) {
        value = if (aktie) runCatching { state.marktmachtFuer(symbol) }.getOrNull() else null
    }
    // Eigene Optionsketten aus einem Import: die Zeile Optionen steht auch ohne laufende Optionsdaten
    val importStand by app.tryfolio.market.EigeneImporte.stand.collectAsStateWithLifecycle()
    val eigeneKetten = remember(symbol, importStand) { app.tryfolio.engine.ImportOptionen.hat(symbol) }
    val leer0 = punkte.isEmpty() && !analystenDa && leerZeile == null && marktmacht?.stufe == null
    DialogDatenMelden(merker, if (leer0) null else ChancenDialogDaten(o, waage?.stufe?.ordinal))
    val modell = remember(punkte, waage, analystenDa, leerZeile, o, profile, quote, seite, ziel, news, symbol, usWert, leer0, marktmacht, eigeneKetten, haeufung) {
        if (leer0) null else chancenModell(merker, punkte, waage, analystenDa, leerZeile, o, profile, quote, seite, ziel, news, onNews, marktmacht, eigeneKetten, haeufung)
    }
    ModellMelden(merker, "chancen", modell)
}

// Die Zeilen der Karte als Eintraege der LazyColumn: Kopf mit Info-Symbol, Analysten, Stimmung, Waage, dann je Punkt eine Zeile.
internal fun LazyListScope.chancenAbschnitt(merker: SeitenMerker) {
    UnterkategorieScope(this).listenAbschnitt(merker, "chancen")
}

private fun chancenModell(
    merker: SeitenMerker, punkte: List<BullBear.Punkt>, waage: BullBear.Waage?, analystenDa: Boolean, leerZeile: Pair<String, String>?,
    o: MarketApi.OptionVolumes?, profile: MarketApi.Profile?, quote: Quote?, seite: SeitenWaehrung, ziel: Geldanzeige,
    news: List<MarketApi.NewsItem>, onNews: (MarketApi.NewsItem) -> Unit,
    marktmacht: app.tryfolio.engine.Marktmacht.Ergebnis? = null,
    eigeneKetten: Boolean = false,
    haeufung: app.tryfolio.engine.SignalHaeufung.Ergebnis? = null,
): ListenModell {
    val detail = merker.zustand<Detail?>("chancen/detail") { null }
    val info = merker.zustand("chancen/info") { false }
    val haeufungInfo = merker.zustand("chancen/haeufungInfo") { false }
    // Erklaerungen der Punkte (5.95): verborgen, ein Tipp auf den Punkt zeigt oder verbirgt sie, ohne Pfeil
    val erklaert = merker.zustand("chancen/erklaert") { mutableStateMapOf<String, Boolean>() }.value
    val zeilen = ArrayList<ZeilenDaten>()
    if (analystenDa && profile != null) {
        zeilen.add(ZeilenDaten("analysten") {
            Column {
                Spacer(Modifier.height(8.dp))
                AnalystenKarte(profile, quote, seite) { detail.value = Detail.ANALYSTEN }
                Spacer(Modifier.height(6.dp))
            }
        })
    }
    // Stimmung zur Aktie: Leerverkaeufe in einer Zeile. Optionen stehen auf der Seite im Abschnitt Derivate und fliessen nicht in die Waage ein.
    leerZeile?.let { (urteil, zahl) -> zeilen.add(ZeilenDaten("leer") { StimmungsZeile(S.bhLeer, urteil, null, unter = zahl) { detail.value = Detail.LEER } }) }
    // Waage: welche Seite schwerer wiegt, als Balken; der erklaerende Satz steht hinter dem Info-Symbol
    waage?.let { w ->
        zeilen.add(ZeilenDaten("waage") {
            val signal = LocalSignal.current
            Column(Modifier.fillMaxWidth().clickable { info.value = true }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                ZeileMitUmbruch(Modifier.fillMaxWidth(), minAbstand = 12.dp) {
                    Text(S.bbWaage, style = kleineUeberschrift())
                    Text(S.bbStufe(w.stufe.ordinal), style = kleineUeberschrift(), color = trendFarbe(w.wert))
                }
                val plus = ((w.wert + 100) / 200f).coerceIn(0f, 1f)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp).clip(RoundedCornerShape(4.dp))) {
                    if (plus > 0f) Box(Modifier.weight(plus).fillMaxHeight().background(signal.up))
                    if (plus < 1f) Box(Modifier.weight(1f - plus).fillMaxHeight().background(signal.down))
                }
                if (w.duenn) Text(
                    app.tryfolio.i18n.Runde12Texte.t(if (w.anzahl == 1) "waage.duenn1" else "waage.duennN", w.anzahl.toString()),
                    style = MaterialTheme.typography.labelMedium, color = signal.warn, modifier = Modifier.padding(top = 2.dp),
                )
            }
        })
    }
    // [0.88 Welle 2] Signal-Haeufung: mehrere unabhaengige Quellen in 30 Tagen in dieselbe Richtung, mit Auflistung
    haeufung?.let { h -> zeilen.add(ZeilenDaten("haeufung") { HaeufungZeile(h, haeufungInfo) }) }
    // [0.77] Marktmacht der Firma aus den Abschluessen im Speicher des Aktienfinders
    marktmacht?.takeIf { it.stufe != null }?.let { mm -> zeilen.add(ZeilenDaten("marktmacht") { MarktmachtZeile(mm) }) }
    // Punkte, die schon als Karte oder Zeile oben stehen, zaehlen in der Waage, erscheinen aber nicht doppelt
    fun doppelt(pt: BullBear.Punkt): Boolean = when (pt.kennzahl) {
        BullBear.Kennzahl.ANALYSTEN_POSITIV, BullBear.Kennzahl.ANALYSTEN_SKEPTISCH, BullBear.Kennzahl.ANALYSTEN_VERHALTEN -> analystenDa
        BullBear.Kennzahl.LEERVERKAUF_HOCH -> leerZeile != null
        else -> false
    }
    val w = profile?.financialCurrency?.ifBlank { null } ?: quote?.nativeCurrency.orEmpty()
    fun geld(v: Double) = seite.kompakt(v, w)
    fun text(pt: BullBear.Punkt): String = bbPunktText(pt, quote?.nativeCurrency.orEmpty(), geld = ::geld)
    listOf(BullBear.Seite.BULL to S.bbDafuer, BullBear.Seite.BEAR to S.bbDagegen).forEach { (seiteBb, titel) ->
        // Schwerste Punkte zuerst, alle sichtbar; die Erklaerung zeigt ein Tipp auf den Punkt
        val sortiert = punkte.filter { it.seite == seiteBb && !doppelt(it) }.sortedByDescending { it.gewicht }
        if (sortiert.isEmpty()) return@forEach
        val bull = seiteBb == BullBear.Seite.BULL
        zeilen.add(ZeilenDaten(if (bull) "titel-dafuer" else "titel-dagegen") {
            val signal = LocalSignal.current
            Text(
                titel, style = kleineUeberschrift(), color = if (bull) signal.up else signal.down,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 2.dp),
            )
        })
        sortiert.forEachIndexed { i, pt ->
            zeilen.add(ZeilenDaten("pt-${if (bull) "d" else "g"}-$i-${pt.schluessel}") {
                val signal = LocalSignal.current
                val wohin = ziel(pt)
                val warum = S.bbWarum(pt.schluessel).ifBlank { app.tryfolio.i18n.Gegenlauf0712Texte.warum(pt.schluessel) }
                // Mit Erklaerung schaltet ein Tipp sie um, der Pfeil rechts fuehrt weiter; ohne Erklaerung fuehrt die
                // ganze Zeile weiter
                val antippen: (() -> Unit)? = when {
                    warum.isNotBlank() -> { { erklaert[pt.schluessel] = erklaert[pt.schluessel] != true } }
                    wohin != null -> { { detail.value = wohin } }
                    else -> null
                }
                MitTrenner(i > 0) {
                Row(
                    Modifier.fillMaxWidth().then(if (antippen != null) Modifier.clickable(onClick = antippen) else Modifier)
                        .heightIn(min = 40.dp).padding(start = 20.dp, end = if (wohin != null && warum.isNotBlank()) 8.dp else 20.dp, top = 4.dp, bottom = 4.dp),
                ) {
                    DirectionTriangle(if (bull) 1.0 else -1.0, Modifier.padding(top = 6.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(text(pt), style = MaterialTheme.typography.bodyMedium)
                        if (warum.isNotBlank() && erklaert[pt.schluessel] == true) Text(warum, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 2.dp))
                        pt.belege.forEach { b ->
                            val n = news.firstOrNull { it.id == b.id }
                            Text(
                                S.bhZitat(b.titel) + (if (b.zeit > 0) "  " + Fmt.relative(b.zeit) else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (n != null) signal.link else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp).then(if (n != null) Modifier.textKlick(0.dp) { onNews(n) } else Modifier),
                            )
                        }
                    }
                    if (wohin != null) {
                        Spacer(Modifier.width(8.dp))
                        // Eigene Tippflaeche fuer den Pfeil, wenn der Rest der Zeile die Erklaerung umschaltet
                        val pfeil = if (warum.isNotBlank()) Modifier.clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button) { detail.value = wohin }.beschreibung(S.more).padding(12.dp) else Modifier.padding(top = 4.dp)
                        ChevronRight(modifier = pfeil)
                    }
                }
                }
            })
        }
    }
    return ListenModell(
        titel = "", gross = true, kern = null, zeilen = zeilen, immerOffen = true,
        // Kopf wie SectionHeader, Antippen der Ueberschrift erklaert die Waage
        kopf = {
            Row(
                Modifier.fillMaxWidth()
                    .then(if (punkte.isNotEmpty()) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { info.value = true } else Modifier)
                    .padding(start = 20.dp, end = 8.dp).padding(top = 28.dp, bottom = 4.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.bwFuerUndWider, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
        },
    )
}

// Dialoge und Blaetter der Karte, ausserhalb der Liste: Sie bleiben, auch wenn die Zeilen aus dem Bild rollen.
@Composable
internal fun ChancenDialoge(
    state: AppState, merker: SeitenMerker, symbol: String, isin: String, name: String, quote: Quote?, profile: MarketApi.Profile?,
    seite: SeitenWaehrung, usWert: Boolean, euInsider: Boolean,
    // Zahl der Kongress-Zeile der Signale fuer das Blatt hinter dem Kongress-Punkt
    kongress: app.tryfolio.engine.Signale.Kongress? = null,
    onOpenRoute: (String) -> Unit,
) {
    var detail by merker.zustand<Detail?>("chancen/detail") { null }
    var info by merker.zustand("chancen/info") { false }
    val daten = merker.zustand<ChancenDialogDaten?>("chancen/dialog") { null }.value
    val o = daten?.optionen?.takeIf { it.total > 0 }
    if (info) {
        DetailBlatt(S.bwFuerUndWider, name, { info = false }) {
            // [0.83] Steckbrief der Waage zuerst, darunter die Lage und die Gewichte
            AnalyseSteckbrief("bullbear", Modifier.padding(top = 4.dp), mitName = false)
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    daten?.waageStufe?.let { Text(S.bbWaageSatz(it), style = MaterialTheme.typography.bodyMedium) }
                    // Gewichtung der Punkte als kleine Tabelle
                    Column {
                        listOf(S.bbGewichtKopf).plus(S.bbGewichte).forEachIndexed { i, (gewicht, beispiele) ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Text(gewicht, style = if (i == 0) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                                    color = if (i == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1, softWrap = false, modifier = Modifier.width(76.dp))
                                Text(beispiele, style = if (i == 0) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                                    color = if (i == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    Text(S.bbMehrfach, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(S.bbHinweis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    // Oeffnet ein Blatt eine Unterseite, wartet es und steht nach dem Zurueck wieder an derselben Stelle da
    if (detail != null) WiederkehrBlatt("chancen-detail") { w -> when (detail) {
        Detail.ANALYSTEN -> AnalystenBlatt(state, symbol, name, profile, seite, oeffnen = { w.verlassen(); onOpenRoute(it) }) { detail = null }
        Detail.INSIDER -> InsiderBlatt(state, symbol, isin, name, usWert, euInsider, oeffnen = { w.verlassen(); onOpenRoute(it) }) { detail = null }
        Detail.KONGRESS -> KongressBlatt(state, symbol, name, usWert, kongress, oeffnen = { w.verlassen(); onOpenRoute(it) }) { detail = null }
        // Die Themen aus dem Hintergrund der Seite: Zulassungen und Rueckrufe der FDA, Warnzeichen aus den 8-K
        Detail.FDA -> DetailBlatt(S.bwHintergrund, name, { detail = null }) { FdaKarte(state, symbol, profile?.longName?.ifBlank { null } ?: name) }
        Detail.WARNZEICHEN -> DetailBlatt(S.bwHintergrund, name, { detail = null }) { AchtKKarte(state, symbol) }
        Detail.LEER -> DetailBlatt(S.bhLeer, name, { detail = null }) {
            if (usWert) LeerverkaufVerlaufKarte(state, symbol, quote, profile)
            LeerverkaufKarte(state, symbol, isin, usWert, kopf = false, oeffnen = { w.verlassen(); onOpenRoute(it) })
            if (!usWert) ErklaerungAufklappen(S.lvKurz)
            if (usWert) DarkPoolKarte(state, symbol)
        }
        Detail.OPTIONEN -> DetailBlatt(S.opTitel, name, { detail = null }) {
            o?.takeIf { app.tryfolio.engine.Optionsanalyse.genugHandel(it.total, it.offen) }?.let { LongShortBars(it.longPct, onLong = { w.verlassen(); onOpenRoute("derivate/L/$symbol") }, onShort = { w.verlassen(); onOpenRoute("derivate/S/$symbol") }, wortLong = app.tryfolio.i18n.Verstaendnis081Texte.t("dv.calls"), wortShort = app.tryfolio.i18n.Verstaendnis081Texte.t("dv.puts")) }
            if (o != null && !app.tryfolio.engine.Optionsanalyse.genugHandel(o.total, o.offen)) ToolNote(app.tryfolio.i18n.Widerspruch081Texte.t("o.zuWenig"))
            val hv by androidx.compose.runtime.produceState<Double?>(null, symbol) { value = runCatching { state.historischeVol(symbol) }.getOrNull() }
            OptionenKarte(state, symbol, quote?.nativeCurrency?.ifBlank { null } ?: "USD", hv, kopf = false, onDerivat = { w.verlassen(); onOpenRoute("derivative/$it") }, onListe = { r -> w.verlassen(); onOpenRoute(r) })
        }
        Detail.BEWERTUNG -> BewertungBlatt(state, symbol, name, quote, profile, seite) { detail = null }
        Detail.BILANZ -> BilanzBlatt(state, symbol, name, quote, profile) { detail = null }
        Detail.EREIGNISSE -> EventsSheet(state, symbol, name, profile, seite, onDismiss = { detail = null })
        null -> {}
    } }
}

// Eine Zeile Stimmung zur Aktie: Titel, Wert, optional ein Erklaersatz und bei Optionen ein schmaler Long/Short-Balken;
// ein Tipp oeffnet die Einzelheiten.
@Composable
private fun StimmungsZeile(titel: String, wert: String, anteilLong: Double?, unter: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            ZeilenTitel(titel)
            Text(wert, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            unter?.let { PunktText(it, Modifier.padding(top = 2.dp), maxZeilen = 2) }
            anteilLong?.let { a ->
                val l = a.toFloat().coerceIn(0f, 1f)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
                    if (l > 0f) Box(Modifier.weight(l).fillMaxHeight().background(MaterialTheme.colorScheme.onSurfaceVariant))
                    if (l < 1f) Box(Modifier.weight(1f - l).fillMaxHeight().background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)))
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        ChevronRight()
    }
}

// Text eines Punkts der Waage (Seite und Export): Thema als Satz, Kennzahl mit ihren Werten. geld formatiert Betraege in der Berichtswaehrung.
internal fun bbPunktText(pt: BullBear.Punkt, nativeCurrency: String, strings: app.tryfolio.i18n.Strings = S, geld: (Double) -> String): String {
    pt.thema?.let { return strings.bbThema(it.name) }
    val v = pt.werte
    val kz = pt.kennzahl ?: return ""
    // [0.88] Haus gegen den eigenen Bestand: der wichtigste Fall als Satz, weitere Haeuser als Zahl
    if (kz == BullBear.Kennzahl.HAUS_GEGENLAUF_KAUFEN || kz == BullBear.Kennzahl.HAUS_GEGENLAUF_VERKAUFEN) {
        val f = pt.faelle.firstOrNull() ?: return ""
        return app.tryfolio.i18n.Gegenlauf0712Texte.punkt(
            strings.locale.language == "de", f.kauft, f.ausgestiegen, f.prozent == null, f.haus, Fmt.date(f.zeit),
            app.tryfolio.engine.HausGegenlauf.quartalName(f.stichtag).orEmpty(), f.prozent?.let { Fmt.pct(kotlin.math.abs(it), 0) }.orEmpty(), pt.faelle.size - 1,
        )
    }
    val werte = when (kz) {
        BullBear.Kennzahl.ANALYSTEN_POSITIV, BullBear.Kennzahl.ANALYSTEN_SKEPTISCH, BullBear.Kennzahl.ANALYSTEN_VERHALTEN ->
            listOf(Fmt.price(v[0], Derivatives.currencySymbol(nativeCurrency)), Fmt.signedPct(v[1], 0), v[2].toInt().toString(), v.getOrNull(3)?.let { Fmt.num(it, 1) }.orEmpty())
        BullBear.Kennzahl.NETTOKASSE, BullBear.Kennzahl.CASHFLOW_NEGATIV -> listOf(geld(kotlin.math.abs(v[0])))
        BullBear.Kennzahl.SCHULDEN, BullBear.Kennzahl.CASHFLOW_POSITIV -> listOf(geld(v[0]), Fmt.pct(v[1], 0))
        BullBear.Kennzahl.UEBERTROFFEN, BullBear.Kennzahl.VERFEHLT -> listOf(v[0].toInt().toString(), v[1].toInt().toString())
        // Ueber +300 % lag der alte Gewinn nahe null: dann keine Zahl, sondern "mehr als verdreifacht" (leerer Wert)
        BullBear.Kennzahl.GEWINNE_STEIGEN -> listOf(Fmt.num(v[0], 1), Fmt.num(v[1], 1), if (v[2] > 300.0) "" else Fmt.signedPct(v[2], 0))
        BullBear.Kennzahl.BEWERTUNG_HOCH -> listOf(Fmt.num(v[0], 1), if (v.getOrNull(1) == 1.0) "erwartet" else "")
        BullBear.Kennzahl.SCHWANKUNG -> listOf(Fmt.num(v[0], 1))
        BullBear.Kennzahl.BILANZ_GEFAEHRDET, BullBear.Kennzahl.BILANZ_AUFFAELLIG -> listOf(Fmt.num(v[0], 2))
        BullBear.Kennzahl.PIOTROSKI_SCHWACH -> listOf(v[0].toInt().toString())
        BullBear.Kennzahl.ZYKLISCH -> listOf(v.firstOrNull()?.toInt()?.toString().orEmpty())
        BullBear.Kennzahl.INSIDER_KAUFEN, BullBear.Kennzahl.INSIDER_VERKAUFEN -> listOf(v[0].toInt().toString().replace('-', '\u2212'))
        BullBear.Kennzahl.LEERVERKAUF_HOCH -> listOf(Fmt.pct(v[0], 1), if (v.getOrNull(1) == 1.0) "US" else "")
        BullBear.Kennzahl.FDA_ZULASSUNG, BullBear.Kennzahl.FDA_RUECKRUF, BullBear.Kennzahl.WARNZEICHEN -> listOf(v[0].toInt().toString())
        BullBear.Kennzahl.KONGRESS_KAUFT, BullBear.Kennzahl.KONGRESS_VERKAUFT, BullBear.Kennzahl.STUFEN_HOCH, BullBear.Kennzahl.STUFEN_AB ->
            listOf(v[0].toInt().toString(), v[1].toInt().toString())
        BullBear.Kennzahl.DIVIDENDE_SOLIDE -> {
            // [RM-16] Mit Rueckkaeufen (dritter Wert): Aktionaersrendite als Summe, Rueckkaufanteil getrennt
            val rueck = v.getOrNull(2)?.takeIf { it > 0.0 }
            listOf(Fmt.pct(v[0], 1), Fmt.pct(v[1], 0), rueck?.let { Fmt.pct(it, 1) }.orEmpty(), rueck?.let { Fmt.pct(v[0] + it, 1) }.orEmpty())
        }
        BullBear.Kennzahl.BEWERTUNG_NIEDRIG -> listOf(Fmt.num(v[0], 1))
        BullBear.Kennzahl.VERWAESSERUNG -> listOf(Fmt.signedPct(v[0], 1), v.getOrElse(1) { 0.0 }.toInt().toString())
        // [0912] Punkte 23 bis 27
        BullBear.Kennzahl.SCHWANKUNG_EIGEN -> listOf(Fmt.pct(v[0], 0))
        BullBear.Kennzahl.BEWERTUNG_ROT -> {
            fun wz(x: Double) = if (x >= 0) Fmt.pct(x, 1) else Fmt.signedPct(x, 1)
            val de = strings.locale.language == "de"
            val art = v.getOrElse(3) { 0.0 }.toInt()
            listOf(if (v.getOrElse(1) { 0.0 } == 1.0) (if (de) "über 150 %" else "above 150 %") else wz(v[0]), if (art == 0) "" else wz(v.getOrElse(2) { 0.0 }), art.toString())
        }
        BullBear.Kennzahl.BILANZ_AMPEL -> listOf(v[0].toInt().toString(), v.getOrElse(1) { 0.0 }.toInt().toString())
        BullBear.Kennzahl.TREND_ABWAERTS -> listOf(Fmt.pct(v[0], 1))
        BullBear.Kennzahl.MARGE_SCHRUMPFT -> listOf(Fmt.pct(v[0], 1), Fmt.pct(kotlin.math.abs(v[1]), 1), v.getOrElse(2) { 0.0 }.toInt().toString())
        BullBear.Kennzahl.VERWAESSERUNG_VERTRAG -> listOf(
            v[0].toInt().toString(), v.getOrElse(1) { 0.0 }.takeIf { it > 0.0 }?.let { Fmt.dollarKompakt(it) }.orEmpty(),
            v.getOrElse(2) { 0.0 }.takeIf { it > 0.0 }?.let { Fmt.pct(it * 100.0, 0) }.orEmpty(),
        )
        else -> listOf(Fmt.pct(kotlin.math.abs(v.firstOrNull() ?: 0.0), 0))
    }
    return strings.bbKennzahl(kz.name, werte)
}
