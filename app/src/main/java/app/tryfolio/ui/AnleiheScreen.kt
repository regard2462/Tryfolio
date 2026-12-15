package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.data.OrderType
import app.tryfolio.data.Side
import app.tryfolio.data.Validity
import app.tryfolio.engine.Anleihen
import app.tryfolio.engine.Marktkurven
import app.tryfolio.i18n.AnleihenTexte
import app.tryfolio.i18n.Offene3011Texte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import java.time.Period

// Staatsanleihe der Position (engine/Anleihen.kt): oben der Kurs und die Rendite, darunter die Kennzahlen, die eigene
// Position und hinter dem Info-Symbol der Rechenweg. Die Kurse folgen den Zinskurven der Marktkurven, einen Verlauf
// speichert die App nicht, es steht der Stand von heute da.
@Composable
fun AnleiheScreen(state: AppState, symbol: String, onBack: () -> Unit) {
    val deutsch = I18n.lang == Lang.DE
    fun t(k: String, vararg w: String) = AnleihenTexte.text(deutsch, k, w.toList())
    val account by state.account.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val zins by state.anleihenZinsen.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val a = remember(symbol) { Anleihen.parse(symbol) }
    LaunchedEffect(symbol) { runCatching { state.zinskurven() } }
    // [0.88] Rating des Ausstellerlandes aus den Kreditratings (Wikipedia, schon im Laenderblatt); der Euroraum hat kein einzelnes Land
    val ratings by androidx.compose.runtime.produceState(emptyList<app.tryfolio.engine.Kreditratings.Note>(), symbol) {
        val land = a?.aussteller?.land?.takeIf { it != "EU" } ?: return@produceState
        value = app.tryfolio.market.ohneAbbruch {
            val karte = state.globusKarte()?.nachA2(land)
            if (karte == null) emptyList<app.tryfolio.engine.Kreditratings.Note>() else state.risikoRatings()?.let { app.tryfolio.engine.Kreditratings.fuer(it, karte) }.orEmpty()
        }.getOrNull().orEmpty()
    }

    val rollen = rememberScrollState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val jetzt = System.currentTimeMillis()
    val heute = Anleihen.heute(jetzt)
    val kurve = if (a == null) null else Anleihen.kurve(zins, a.aussteller, heute.toEpochDay())
    val stand = if (a != null && kurve != null) Anleihen.stand(a, heute, kurve) else null
    val position = valuation.positions.firstOrNull { it.position.key == symbol }
    val name = a?.let { Anleihen.anzeigeName(it, deutsch) } ?: symbol
    var sheet by remember { mutableStateOf<Side?>(null) }
    // [3011] Antippen einer Kennzahl erklaert sie (kein Info-Symbol)
    var kennzahlInfo by remember { mutableStateOf<Pair<String, String>?>(null) }
    kennzahlInfo?.let { (titel, text) -> MarktInfoBlatt(titel, text) { kennzahlInfo = null } }
    // Neu gekauft wird nur die Anleihe von heute; ältere gibt es nur im Depot
    val kaufbar = a != null && a.ausgabe == heute && stand != null

    Scaffold(
        modifier = Modifier.sheetDismiss(dismiss) { rollen.value == 0 },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    if (a != null) Text(AnleihenTexte.art(deutsch, a.aussteller), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rollen)) {
                if (a == null) {
                    Text(S.productUnavailable, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    return@Column
                }
                // Kernaussage: Rendite und Kurs
                Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                    if (stand != null) {
                        Text(Fmt.pct(stand.rendite), style = MaterialTheme.typography.displayMedium)
                        Text(
                            t("rendite") + "  " + t("kurs", Fmt.pct(stand.preis.kurs)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(t("ladeKurs"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (position != null) {
                    SectionHeader(S.yourPosition)
                    KeyValueRow(S.quantity, "${Fmt.qty(position.qty)} ${S.pieces}")
                    KeyValueRow(t("nennwert"), Fmt.moneyIn(position.qty * a.aussteller.nennwert, a.aussteller.waehrung, 0))
                    KeyValueRow(S.avgPrice, Fmt.price(position.position.avgPrice * app.tryfolio.engine.KaufTagKurs.faktor(position.position)))
                    KeyValueRow(S.value, Fmt.money(position.value))
                    KeyValueRow(S.result, "${Fmt.signedMoney(position.profit)}  ${Fmt.signedPct(position.profitPct)}", valueColor = signal.forChange(position.profit))
                }

                if (stand != null) {
                    SectionHeader(t("kennzahlen"))
                    KeyValueRow(t("kupon"), Fmt.pct(a.kupon, if (a.kuponMilli % 10 == 0) 2 else 3))
                    KeyValueRow(t("faellig"), Fmt.date(a.faelligkeit.toEpochDay() * 86_400_000L + 43_200_000L))
                    val rest = Period.between(heute, a.faelligkeit)
                    KeyValueRow(t("rest"), t("restFormat", (rest.years).toString(), rest.months.toString()))
                    KeyValueRow(t("stueckzinsen"), Fmt.pct(stand.preis.stueckzinsen), onClick = { kennzahlInfo = t("stueckzinsen") to Offene3011Texte.t("an.stueckInfo") })
                    KeyValueRow(t("duration"), t("dauerEinheit", Fmt.num(stand.duration, 2)), onClick = { kennzahlInfo = t("duration") to Offene3011Texte.t("an.durationInfo") })
                    KeyValueRow(app.tryfolio.i18n.Ideen0712Texte.t("an.konvex"), app.tryfolio.i18n.Ideen0712Texte.t("an.konvexEinheit", Fmt.num(stand.konvexitaet, 1)), onClick = { kennzahlInfo = app.tryfolio.i18n.Ideen0712Texte.t("an.konvex") to app.tryfolio.i18n.Ideen0712Texte.t("an.konvexInfo") })
                    KeyValueRow(t("anstieg"), Fmt.signedPct(stand.anstieg), valueColor = signal.forChange(stand.anstieg), onClick = { kennzahlInfo = t("anstieg") to Offene3011Texte.t("an.anstiegInfo") })
                    stand.naechsterKupon?.let { KeyValueRow(t("naechster"), Fmt.date(it.toEpochDay() * 86_400_000L + 43_200_000L)) }
                    // Geld und Brief um den Kurs der Seite, in der Währung des Ausstellers gerechnet wie der Kurs (868)
                    val mitte = stand.preis.voll / 100.0 * a.aussteller.nennwert
                    val halb = a.aussteller.spanne / 100.0 * a.aussteller.nennwert / 2.0
                    KeyValueRow(t("geldBrief"), Fmt.moneyIn(mitte - halb, a.aussteller.waehrung, 2) + " / " + Fmt.moneyIn(mitte + halb, a.aussteller.waehrung, 2))
                    // Die drei grossen Agenturen, die Herkunft nur an der ersten Zeile
                    for ((i, n) in ratings.filter { it.agentur in setOf("S&P", "Moody's", "Fitch") }.withIndex()) {
                        val wert = listOf(n.note, S.rkAusblick(n.ausblick)).filter { it.isNotEmpty() }.joinToString(", ")
                        KeyValueRow(
                            app.tryfolio.i18n.Isin0712Texte.t("rating", n.agentur), wert,
                            onClick = { kennzahlInfo = app.tryfolio.i18n.Isin0712Texte.t("rating", n.agentur) to S.rkRatingInfo },
                            hint = if (i == 0) app.tryfolio.i18n.Isin0712Texte.t("ratingHint", a.aussteller.landName(deutsch)) else null,
                        )
                    }
                }

                HinweisInfo(
                    t("info", Fmt.num(a.aussteller.kuponSchritt, when (a.aussteller.kuponSchritt) { 0.125 -> 3; 0.25 -> 2; else -> 1 }), Fmt.num(a.aussteller.spanne, 2), AnleihenTexte.kurve(deutsch, a.aussteller)),
                    kurz = t("stueckNennwert", a.aussteller.waehrung, Fmt.num(a.aussteller.nennwert, 0)) + ". " + t("alleStand"),
                    modifier = Modifier.padding(vertical = 16.dp),
                )
                if (!kaufbar && position != null) Text(t("nurAusgabe"), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(110.dp))
            }

            Box(Modifier.align(Alignment.BottomCenter)) {
                AktionsZeile(
                    listOfNotNull(if (position != null) S.sell to 0.dp else null, if (kaufbar || position == null) S.buy to 29.dp else null),
                    Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
                ) { knopf ->
                    if (position != null) FloatingPill(label = S.sell, filled = false, modifier = knopf) { sheet = Side.SELL }
                    if (kaufbar || position == null) FloatingPill(label = S.buy, plus = true, filled = true, enabled = kaufbar, modifier = knopf) { sheet = Side.BUY }
                }
            }
        }
    }

    sheet?.let { side ->
        val (geld, brief) = state.bidAsk(symbol)
        TradeSheet(
            title = name,
            subtitle = t("stueckNennwert", a?.aussteller?.waehrung.orEmpty(), Fmt.num(a?.aussteller?.nennwert ?: Anleihen.NENNWERT, 0)),
            price = if (side == Side.BUY) brief else geld,
            side = side,
            cash = account.frei.coerceAtLeast(0.0),
            reserviert = account.reserved,
            gebundenGeld = account.gebunden,
            ownedQty = position?.qty ?: 0.0,
            allowFractional = false,
            derivative = null,
            marketOpen = true,
            allowOrders = false,
            onDismiss = { sheet = null },
            onMarket = { qty, note ->
                if (side == Side.BUY) state.buy(symbol, name, symbol, qty, null, note) else state.sell(symbol, qty, note)
            },
            onLimit = { _: Double, _: Double, _: OrderType, _: Validity, _: String, _: Double -> false },
            vorschauState = state, vorschauKey = symbol, vorschauSymbol = symbol,
        )
    }
}

// Die Anleihen von heute als Liste der Suche: je Aussteller (Gruppe) die Laufzeiten, Unterzeile mit Rendite und Kupon.
internal fun anleihenItems(z: Marktkurven.Zinskurven?, jetzt: Long, deutsch: Boolean): List<DiscoverItem> =
    staatsanleihenItems(z, jetzt, deutsch) + eigeneAnleihenItems(jetzt, deutsch)

// Eigene Unternehmensanleihen aus Importen (engine/ImportAnleihen.kt), Gruppe BOND_EIGEN; abgelaufene stehen nicht in der Liste
internal fun eigeneAnleihenItems(jetzt: Long, deutsch: Boolean): List<DiscoverItem> {
    if (app.tryfolio.market.EigeneImporte.eintraegeDer(app.tryfolio.market.EigeneImporte.Art.ANLEIHEN).isEmpty()) return emptyList()
    val heute = Math.floorDiv(jetzt, 86_400_000L)
    return app.tryfolio.engine.ImportAnleihen.alle().mapNotNull { a ->
        val s = app.tryfolio.engine.ImportAnleihen.stand(a, heute) ?: return@mapNotNull null
        val z = if (a.rating.isBlank()) app.tryfolio.i18n.ImportTexte.text(deutsch, "anl.zeile", listOf(Fmt.num(s.rendite, 2), Fmt.num(a.kupon, 2)))
            else app.tryfolio.i18n.ImportTexte.text(deutsch, "anl.zeileRating", listOf(Fmt.num(s.rendite, 2), Fmt.num(a.kupon, 2), a.rating))
        DiscoverItem(symbol = app.tryfolio.engine.ImportAnleihen.PRAEFIX + a.isin, name = a.name, subtitle = z, assetClass = "BONDS", isin = a.isin, group = "BOND_EIGEN")
    }
}

internal fun anleihenGruppen(): List<String> =
    if (app.tryfolio.market.EigeneImporte.eintraegeDer(app.tryfolio.market.EigeneImporte.Art.ANLEIHEN).isEmpty()) ANLEIHEN_GRUPPEN else ANLEIHEN_GRUPPEN + "BOND_EIGEN"

private fun staatsanleihenItems(z: Marktkurven.Zinskurven?, jetzt: Long, deutsch: Boolean): List<DiscoverItem> =
    Anleihen.angebot(z, Anleihen.heute(jetzt)).map { o ->
        val a = o.anleihe
        DiscoverItem(
            symbol = a.id, name = Anleihen.listenName(a, deutsch),
            subtitle = AnleihenTexte.text(deutsch, if (a.aussteller.taeglich) "zeile" else "zeileMonat", listOf(Fmt.pct(o.rendite), Fmt.pct(a.kupon, if (a.kuponMilli % 10 == 0) 2 else 3))),
            assetClass = "BONDS", group = a.aussteller.gruppe,
        )
    }

// Pillen der Anleihenliste: je Vollkurve ein Land, alle Monatswerte unter "Weitere Länder"
internal val ANLEIHEN_GRUPPEN = listOf("BOND_DE", "BOND_US", "BOND_EU", "BOND_GB", "BOND_CA", "BOND_JP", "BOND_NO", "BOND_CH", Anleihen.GRUPPE_MONAT)

// Die Vorschauen unter Maerkte und Suche zeigen weiterhin nur die drei ersten Aussteller, die ganze Liste steht hinter dem Pfeil
internal val ANLEIHEN_VORSCHAU = setOf("BOND_DE", "BOND_US", "BOND_EU")
