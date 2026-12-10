package app.tryfolio.ui

import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.engine.Branchentrends
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.Sektortabelle
import app.tryfolio.engine.Themenkoerbe
import app.tryfolio.engine.TrendListe
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

// Liste „Branchen und Themen“ im Reiter Trends: Branchen, Themenkoerbe und Themen der Durchbrueche in einer Liste
// (Zuordnung in engine/TrendListe.kt). Die zugeklappte Zeile sieht aus wie eine Wertzeile: rundes Zeichen, Name, eine
// gedaempfte Unterzeile, rechts die Kursentwicklung. Aufgeklappt folgen als eigene Eintraege der Liste: Verlauf der
// Branche, die Aktien des Korbs mit Breite und Median und die Tabelle der Durchbrueche; bei mehreren Teilen stehen
// Aktien und Durchbrueche hinter einer Zwischenzeile.

// Daten der Liste fuer den gewaehlten Zeitraum
internal class TrendListeDaten(
    val zeilen: List<TrendListe.Zeile>,
    // Kurse der Branchen sind da
    val geladen: Boolean,
    val kurse: Map<String, List<Candle>>,
    val zahlen: Map<String, Map<String, Double>>,
    val quotes: Map<String, Quote>,
    val tage: Int,
    val inhalt: Durchbrueche.Inhalt?,
    val neuStand: NeuStand,
    val jetzt: Long,
    val deutsch: Boolean,
    val links: UriHandler,
    // Zahl der Schlagzeilen je Branche oder Thema (Zeile "Nachrichten"); null, solange die Nachrichten nicht da sind
    val nachrichten: Map<String, Int>? = null,
    // KGV je Aktie der Koerbe ohne Fonds; null, solange sie laden
    val korbKgv: Map<String, Double>? = null,
)

// Was offen ist: die Zeile, darin die Zwischenzeile (aktien oder db:<thema>) und der Unterabschnitt der Durchbruch-Tabelle
@Stable
internal class TrendListeZustand {
    var offen by mutableStateOf<String?>(null)
    var teil by mutableStateOf<String?>(null)
    var unter by mutableStateOf<String?>(null)
    var info by mutableStateOf(false)
    var artikel by mutableStateOf<MarketApi.NewsItem?>(null)

    fun zeile(id: String) {
        offen = if (offen == id) null else id
        teil = null
        unter = null
    }

    fun teil(k: String) {
        teil = if (teil == k) null else k
        unter = null
    }

    // Oeffnet die Zeile eines Durchbruch-Themas mit seiner Tabelle; liefert den Schluessel der Zeile in der Liste
    fun zuThema(thema: String): String? {
        val e = TrendListe.zuDurchbruch(thema) ?: return null
        offen = e.id
        teil = DB + thema
        unter = null
        return ZEILE + e.id
    }
}

private const val ZEILE = "t-"
private const val DB = "db:"
private const val AKTIEN = "aktien"
internal const val TREND_KOPF = "trend-kopf"

// Laedt Kurse der Branchen, Aenderungen der Korbwerte und die Durchbrueche und baut daraus die Zeilen. zeitraum: Stelle
// in Branchentrends.ZEITRAEUME.
@Composable
internal fun rememberTrendListe(state: AppState, zeitraum: Int): TrendListeDaten {
    val deutsch = I18n.lang == Lang.DE
    val links = appLinks()
    var kurse by remember { mutableStateOf<Map<String, List<Candle>>?>(null) }
    var themenKurse by remember { mutableStateOf<Map<String, List<Candle>>>(emptyMap()) }
    // KGV, Dividendenrendite und Fondsgroesse je ETF (eine Abfrage fuer alle)
    var zahlen by remember { mutableStateOf<Map<String, Map<String, Double>>>(emptyMap()) }
    val symbole = remember { Themenkoerbe.ALLE_SYMBOLE }
    var quotes by remember { mutableStateOf<Map<String, Quote>>(emptyMap()) }
    var korbKgv by remember { mutableStateOf<Map<String, Double>?>(null) }
    var inhalt by remember { mutableStateOf(state.durchbruecheInhaltBekannt()) }
    val nachrichten = rememberNewsBranchenZahlen(state)
    var meldungen by remember { mutableStateOf(state.durchbruecheStand()) }
    var fertig by remember { mutableStateOf(meldungen != null) }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { kurse = state.branchenKurse() }
            // Themen-ETFs der Zeilen ohne Branche: Kurse wie die Branchen-ETFs, ein Abruf
            launch { themenKurse = runCatching { state.schlusskurse(TrendListe.THEMEN_ETFS, "1y") }.getOrDefault(emptyMap()) }
            launch { zahlen = runCatching { state.kennzahlen(Branchentrends.BRANCHEN.map { it.symbol } + TrendListe.THEMEN_ETFS, Sektortabelle.FELDER) }.getOrDefault(emptyMap()) }
            launch { quotes = runCatching { state.market.snapshot(symbole) }.getOrDefault(emptyMap()) }
            launch { inhalt = state.durchbruecheInhalt() }
            // Koerbe ohne Fonds (Abnehmen, Wasserstoff): KGV der Aktien, wie beim ETF forwardPE vor trailingPE
            launch {
                val s = TrendListe.KORB_OHNE_FONDS.flatMap { it.symbole }.distinct()
                val k = runCatching { state.kennzahlen(s, Sektortabelle.FELDER) }.getOrDefault(emptyMap())
                korbKgv = s.mapNotNull { x -> Sektortabelle.zeile(x, null, k[x]).kgv?.let { x to it } }.toMap()
            }
        }
    }
    // Fehlt einem ETF die Rendite in der Kursantwort, kommt sie aus den Zahlungen der letzten zwoelf Monate
    LaunchedEffect(zahlen.isNotEmpty()) {
        if (zahlen.isEmpty()) return@LaunchedEffect
        val fehlt = (Branchentrends.BRANCHEN.map { it.symbol } + TrendListe.THEMEN_ETFS).distinct().filter { !app.tryfolio.engine.Runde10c.hatRendite(zahlen[it]) }
        if (fehlt.isEmpty()) return@LaunchedEffect
        val preise = runCatching { state.market.snapshot(fehlt) }.getOrDefault(emptyMap())
        val ergaenzt = HashMap<String, Map<String, Double>>()
        for (s in fehlt) {
            val summe = runCatching { app.tryfolio.engine.Analysis.dividends(state.dividendenVerlauf(s)).trailing }.getOrNull() ?: continue
            val r = app.tryfolio.engine.Runde10c.renditeAusZahlungen(summe, preise[s]?.nativePrice ?: 0.0) ?: continue
            ergaenzt[s] = (zahlen[s] ?: emptyMap()) + ("yield" to r)
        }
        if (ergaenzt.isNotEmpty()) zahlen = zahlen + ergaenzt
    }
    // Gibt der Nutzer die Zustimmung zu Google News, laden die Durchbrueche gleich neu
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    val googleAus = app.tryfolio.engine.QuelleLeer.googleNewsAus().also { ausWahl.size }
    LaunchedEffect(deutsch, googleAus) {
        ohneAbbruch { state.durchbrueche() }.getOrNull()?.let { meldungen = it }
        fertig = true
    }
    val tage = Branchentrends.ZEITRAEUME.getOrElse(zeitraum) { 7 }
    // Korbwerte: beim Tag aus den Kursen von heute, sonst aus Schlusskursen ueber den Zeitraum
    var lang by remember(tage) { mutableStateOf<Map<String, Double>?>(null) }
    LaunchedEffect(tage) { if (tage > 1) lang = runCatching { ZeitraumKurse.aenderungen(state, symbole, tage) }.getOrDefault(emptyMap()) }
    val koerbe = remember(quotes, lang, tage) {
        val aenderung = if (tage <= 1) quotes.mapNotNull { (s, q) -> q.takeIf { it.prevClose > 0 && it.price > 0 }?.let { s to it.sitzungPct } }.toMap() else lang.orEmpty()
        Themenkoerbe.KOERBE.associate { it.schluessel to Themenkoerbe.auswerten(it, aenderung) }
    }
    val alleKurse = remember(kurse, themenKurse) { themenKurse + kurse.orEmpty() }
    val kursJe = remember(alleKurse, tage) {
        (Branchentrends.BRANCHEN.map { it.symbol } + TrendListe.THEMEN_ETFS).mapNotNull { s -> alleKurse[s]?.let { Branchentrends.veraenderung(it, tage) }?.let { s to it } }.toMap()
    }
    // Zeitpunkt des Aufbaus, damit die Alter beim Scrollen nicht springen
    val jetzt = remember(meldungen) { System.currentTimeMillis() }
    val bloecke = remember(inhalt, meldungen, jetzt) { Durchbrueche.trendBloecke(inhalt, meldungen.orEmpty(), jetzt) }
    val zeilen = remember(kursJe, koerbe, bloecke) { TrendListe.zeilen(kursJe, koerbe, bloecke) }
    // Ohne Abruf und ohne gespeicherten Stand steht „Nicht geladen“, nicht „Keine neuen Durchbrüche“
    val neuStand = if (meldungen != null) NeuStand.GELADEN else if (fertig) NeuStand.FEHLT else NeuStand.LAEDT
    return remember(zeilen, kurse, alleKurse, zahlen, quotes, tage, inhalt, neuStand, jetzt, deutsch, links, nachrichten, korbKgv) {
        TrendListeDaten(zeilen, kurse != null, alleKurse, zahlen, quotes, tage, inhalt, neuStand, jetzt, deutsch, links, nachrichten, korbKgv)
    }
}

// Die Eintraege der Liste. Jede Zeile und jeder aufgeklappte Teil ist ein eigener Eintrag, damit das Rollen fluessig bleibt.
internal fun LazyListScope.trendListe(
    state: AppState, d: TrendListeDaten, z: TrendListeZustand, zeitraum: Int, onZeitraum: (Int) -> Unit, onOpen: (String) -> Unit,
    // Nachrichten einer Branche oder eines Themas (Kennung wie TrendListe.Eintrag.id)
    onNews: (String) -> Unit = {},
) {
    item(key = TREND_KOPF, contentType = "kopf") {
        WidgetLangDruck(state, WidgetVorgabe.sektoren(), Modifier.fillMaxWidth()) { InfoUeberschrift(S.tlTitel) { z.info = true } }
        RangeSelector(
            HEATMAP_ZEITRAEUME, selected = HEATMAP_ZEITRAEUME.getOrNull(zeitraum),
            onSelect = { r -> onZeitraum(HEATMAP_ZEITRAEUME.indexOf(r).coerceAtLeast(0)) },
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
    if (!d.geladen) { item(key = "trend-laedt") { EmptyHint(S.trLaedt) }; return }
    if (d.zeilen.isEmpty()) { item(key = "trend-leer") { EmptyHint(S.heatmapLeer) }; return }
    // Gleiche Anfangsbuchstaben (Versorger, Versicherungen) bekommen verschiedene Zeichen
    val kuerzel = eindeutigeInitialen(d.zeilen.map { zeilenName(it.eintrag, d.deutsch) })
    d.zeilen.forEachIndexed { zi, zeile ->
        val e = zeile.eintrag
        val auf = z.offen == e.id
        val schluessel = ZEILE + e.id
        item(key = schluessel, contentType = "zeile") {
            // Langes Druecken legt das Widget der Art an: Sektoren, Themenkoerbe oder Durchbrueche
            val vorgabe = when {
                zeile.branche != null -> WidgetVorgabe.sektoren()
                zeile.korb != null -> WidgetVorgabe.themen()
                else -> WidgetVorgabe.abschnitt("durchbrueche")
            }
            MitTrenner(zi > 0) {
                WidgetLangDruck(state, vorgabe, Modifier.fillMaxWidth()) {
                    TrendZeile(zeile, zeilenName(e, d.deutsch), d.zahlen, kuerzel[zeilenName(e, d.deutsch)], korbKgv = d.korbKgv) { z.zeile(e.id) }
                }
            }
        }
        if (!auf) return@forEachIndexed
        zeile.fonds?.let { f ->
            item(key = "$schluessel-verlauf", contentType = "verlauf") {
                val marktwert = remember(d.zahlen, f) { Sektortabelle.zeile(f, null, d.zahlen[f]).marktwert }
                BranchenDepot(state, f, d.kurse[f].orEmpty(), d.tage, marktwert) { onOpen(f) }
            }
        }
        zeile.korb?.let { k ->
            val aktienAuf = zeile.einTeil || z.teil == AKTIEN
            item(key = "$schluessel-aktien", contentType = "teil") {
                WidgetLangDruck(state, WidgetVorgabe.themen(), Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        if (!zeile.einTeil) TeilZeile(S.stocks, null, k.anzahl.toString(), MaterialTheme.colorScheme.onSurfaceVariant, aktienAuf) { z.teil(AKTIEN) }
                        KorbKennzahlen(k, zeile.korbMedian, if (zeile.fonds == null) d.korbKgv?.let { TrendListe.korbKgv(k.korb, it)?.first } else null)
                    }
                }
            }
            if (aktienAuf) items(k.werte, key = { "$schluessel-a-" + it.first }, contentType = { "aktie" }) { (s, v) ->
                val q = d.quotes[s]
                // Aktien des Korbs eingerueckt und kleiner, durch feine Linien getrennt (0.79)
                Column(Modifier.fillMaxWidth()) {
                    Trennlinie(
                        Modifier.padding(start = 70.dp, end = 20.dp), thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    AssetRow(
                        state = state, symbol = s,
                        name = Symbols.find(s)?.name ?: q?.name?.ifBlank { null } ?: s,
                        subtitle = listOfNotNull(
                            q?.takeIf { it.price > 0 }?.let { Fmt.quotePreis(it) },
                            // Koerbe ohne Fonds: KGV je Aktie, k. A. bei Verlust oder ohne Wert
                            if (zeile.fonds == null && d.korbKgv != null) S.stKgv + " " + (d.korbKgv[s]?.takeIf { it > 0 }?.let { Fmt.num(it, 1) } ?: app.tryfolio.i18n.Runde7eTexte.t("tl.keine")) else null,
                        ).joinToString("  ").ifBlank { null },
                        change = v, changeText = Fmt.pct(abs(v)), eingerueckt = true, onClick = { onOpen(s) },
                    )
                }
            }
        }
        zeile.bloecke.forEach { b ->
            val id = b.thema.id
            val dbAuf = zeile.einTeil || z.teil == DB + id
            if (!zeile.einTeil) item(key = "$schluessel-db-$id", contentType = "teil") {
                WidgetLangDruck(state, WidgetVorgabe.abschnitt("durchbrueche"), Modifier.fillMaxWidth()) {
                    TeilZeile(
                        S.dbTitel, if (zeile.bloecke.size > 1) b.thema.name(d.deutsch) else null,
                        b.neu.takeIf { it.isNotEmpty() }?.let { S.dbNeuAnzahl(it.size) }, MaterialTheme.colorScheme.primary, dbAuf,
                    ) { z.teil(DB + id) }
                }
            }
            if (dbAuf) item(key = "$schluessel-tabelle-$id", contentType = "tabelle") {
                DurchbruchTabelle(
                    state, b, d.jetzt, d.deutsch, d.neuStand, z.unter, { k -> z.unter = if (z.unter == k) null else k },
                    onOpen, { z.artikel = it }, { d.links.openUri(it) },
                    // Kachel beginnt bei 70 dp, linksbuendig mit dem Text der Zwischenzeile darueber (TeilZeile)
                    einzug = PaddingValues(start = 70.dp, end = 20.dp),
                )
            }
        }
        // Nachrichten zu dieser Branche oder diesem Thema: die Nachrichtenseite mit der Auswahl
        val anzahl = d.nachrichten?.get(e.id) ?: 0
        item(key = "$schluessel-nachrichten", contentType = "teil") {
            TeilZeile(app.tryfolio.i18n.NewsBranchenTexte.t(d.deutsch, "bn.zeile"), null, anzahl.takeIf { it > 0 }?.toString(), MaterialTheme.colorScheme.onSurfaceVariant, false) { onNews(e.id) }
        }
    }
}

// Blaetter der Liste: Erklaerung hinter der Ueberschrift und die angetippte Meldung. Steht ausserhalb der Liste.
@Composable
internal fun TrendListeBlaetter(d: TrendListeDaten, z: TrendListeZustand) {
    if (z.info) {
        // Stand des gepflegten Teils („JJJJ-MM-TT“ in der Datei)
        val stand = d.inhalt?.stand?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size >= 2 }?.let { S.dbStand(it[0], it[1]) }
        val text = listOfNotNull(S.trBranchenHinweis, S.dbTitel + ": " + S.dbInfo, stand).joinToString("\n\n")
        MarktInfoBlatt(S.tlTitel, text) { z.info = false }
    }
    z.artikel?.let { NewsSheet(it, onDismiss = { z.artikel = null }) }
}

private fun zeilenName(e: TrendListe.Eintrag, deutsch: Boolean): String =
    TrendListe.name(e, deutsch) ?: Themenkoerbe.KOERBE.indexOfFirst { it.schluessel == e.korb }.takeIf { it >= 0 }?.let { S.korbName(it) } ?: e.id

// Zugeklappte Zeile im Aufbau der Wertzeilen: rundes Zeichen (Logo des ETF, sonst Anfangsbuchstabe), Name, eine
// gedaempfte Unterzeile und rechts die Kursentwicklung (ETF, sonst Median des Korbs). Unterzeile: KGV und Dividende
// des ETF, ohne ETF die Zahl der Aktien des Korbs, ohne Korb die Zahl neuer Durchbrueche.
@Composable
internal fun TrendZeile(z: TrendListe.Zeile, name: String, zahlen: Map<String, Map<String, Double>>, kuerzel: String?, korbKgv: Map<String, Double>? = null, onKlick: () -> Unit) {
    val f = z.fonds
    val unter = remember(z, zahlen, korbKgv) {
        when {
            f != null -> {
                val k = Sektortabelle.zeile(f, null, zahlen[f])
                // Immer dieselbe Form "KGV x · Dividende y"; fehlt eine Zahl beim ETF, steht k. A. an ihrer Stelle
                // Solange die Kennzahlen laden, steht an ihrer Stelle ein Strich; danach "k. A." (Biotechnologie: keine Gewinne, keine Dividende)
                val keine = if (zahlen.isEmpty()) "–" else app.tryfolio.i18n.Runde7eTexte.t("tl.keine")
                listOf(S.stKgv + " " + (k.kgv?.let { Fmt.num(it, 1) } ?: keine), S.stRendite + " " + (k.rendite?.let { Fmt.pct(it, 2) } ?: keine)).joinToString("  ")
            }
            // Ohne Fonds: Zahl der Aktien und ihr durchschnittliches KGV (Median), Strich solange es laedt
            z.korb != null -> S.tlAktien(z.korb.anzahl) + "  " + S.stKgv + " " + (
                if (korbKgv == null) "–" else TrendListe.korbKgv(z.korb.korb, korbKgv)?.let { Fmt.num(it.first, 1) } ?: app.tryfolio.i18n.Runde7eTexte.t("tl.keine")
            )
            z.neu > 0 -> S.tlNeu(z.neu)
            else -> S.dbTitel
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onKlick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // [0.81] Immer das Zeichen der Branche oder des Themas: das Logo des Fondsanbieters passt nicht zu "Spiele" oder "Medien".
        // Jede Zeile hat ein Symbol (trendSymbol); eine neue Zeile ohne Symbol zeigt den Buchstabenkreis.
        InstrumentAvatar(z.eintrag.id, name, beschriftung = kuerzel, bild = trendSymbol(z.eintrag.id))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            PunktText(unter, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        z.wert?.let {
            Spacer(Modifier.width(10.dp))
            MetricValue(it, Fmt.pct(abs(it)))
        }
    }
}

// Kennzahlen des Korbs im aufgeklappten Teil: Breite als Balken mit „n von m steigen“ und, neben einer Branche, der
// Median der Aktien. Bezeichnung links, Wert rechts.
@Composable
private fun KorbKennzahlen(k: Themenkoerbe.Ergebnis, median: Double?, kgv: Double? = null) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(start = 70.dp, end = 20.dp).padding(bottom = 8.dp)) {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val anteil = (k.steigend ?: 0.0).toFloat().coerceIn(0f, 1f)
            Row(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(signal.down.copy(alpha = 0.35f))) {
                if (anteil > 0f) Box(Modifier.weight(anteil).height(6.dp).background(signal.up))
                if (anteil < 1f) Spacer(Modifier.weight(1f - anteil))
            }
            Spacer(Modifier.width(12.dp))
            Text(S.korbSteigen(k.anzahlSteigend, k.anzahl), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false)
        }
        if (median != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(S.tlMedian, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            MetricValue(median, Fmt.pct(abs(median)), style = MaterialTheme.typography.bodySmall)
        }
        // Korb ohne Fonds: durchschnittliches KGV als Median der Aktien mit Gewinn
        if (kgv != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(app.tryfolio.i18n.Runde7eTexte.t("tl.kgvschnitt"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Text(Fmt.num(kgv, 1), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// Zwischenzeile in einer aufgeklappten Zeile mit mehreren Teilen: Titel, klein darunter ein Zusatz, rechts eine Zahl
@Composable
internal fun TeilZeile(titel: String, zusatz: String?, rechts: String?, rechtsFarbe: Color, offen: Boolean, onKlick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onKlick).padding(start = 70.dp, end = 20.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.labelLarge)
            if (zusatz != null) NamenText(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (rechts != null) {
            Spacer(Modifier.width(12.dp))
            Text(rechts, style = MaterialTheme.typography.bodySmall, color = rechtsFarbe, softWrap = false)
        }
        Spacer(Modifier.width(8.dp))
        AufklappPfeil(offen)
    }
}

// Antippbare Ueberschrift mit Info-Symbol rechts: der Tipp oeffnet die Erklaerung.
@Composable
private fun InfoUeberschrift(titel: String, onInfo: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onInfo).padding(start = 20.dp, end = 8.dp)
            .padding(top = LocalAbschnittOben.current - 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(titel, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
    }
}
