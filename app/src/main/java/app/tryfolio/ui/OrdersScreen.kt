package app.tryfolio.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.style.TextAlign
import app.tryfolio.data.Validity
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Side
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isOption
import app.tryfolio.i18n.S
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.launch

// Seite „Orders“ (5.93): Reiter Orders und Sparplaene. Orders zeigt die offenen Auftraege mit Gueltigkeit und
// Stornieren, darunter die Historie; Sparplaene die Liste aller Sparplaene. startSeite 1 oeffnet die Sparplaene.
@Composable
fun OrdersScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, onOpenDerivative: (String) -> Unit, onSearch: () -> Unit = {}, startSeite: Int = 0) {
    val account by state.account.collectAsStateWithLifecycle()
    // [0.78] Kurse fuer das Verhaeltnis von Chance zu Risiko bei Stopp mit Ziel
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val open = account.orders.filter { it.status == OrderStatus.OPEN }.sortedByDescending { it.createdAt }
    val done = account.orders.filter { it.status != OrderStatus.OPEN }.sortedByDescending { it.executedAt }

    // Offene Order in Bearbeitung
    var bearbeiten by remember { mutableStateOf<String?>(null) }
    // Offene Order, deren Stornieren noch bestaetigt werden muss
    var stornieren by remember { mutableStateOf<String?>(null) }

    val pager = rememberPagerState(initialPage = startSeite.coerceIn(0, 1)) { 2 }
    val scope = rememberCoroutineScope()
    val listen = remember { List(2) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { !listen[pager.currentPage].canScrollBackward },
    ) {
        // Ohne Untertitel, damit die Reiter beim Wechseln nicht springen; die Zusammenfassung steht in jedem Reiter
        ScreenHeader(S.orders, null, onBack)
        val wm = rememberReiterWidgetMenue(state) { i -> app.tryfolio.data.WidgetVorgabe.orders(i) }
        MitlaufendeReiter(2, pager, titel = { if (it == 0) S.orders else S.savingsPlans }, modifier = Modifier.padding(vertical = 12.dp), langDruecken = wm.langDruecken, menue = { i -> wm.menue(i) }) { i ->
            scope.launch { pager.animateScrollToPage(i) }
        }
        HorizontalPager(
            state = pager, beyondViewportPageCount = 1, verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().weight(1f).mausWischen(pager),
        ) { seite ->
            if (seite == 1) PlaeneSeite(state, listen[1], onSearch)
            else LazyColumn(Modifier.fillMaxSize(), state = listen[0]) {
        item { SectionHeader(S.open) }
        if (open.isEmpty()) item { EmptyHint(S.noOpenOrders, S.search to onSearch) }
        itemsIndexed(open, key = { _, it -> it.id }) { i, o ->
            if (i > 0) Trennlinie()
            OrderLine(
                o, onCancel = { stornieren = o.id },
                onEdit = if (o.type != OrderType.MARKET) ({ bearbeiten = o.id }) else null,
                partner = app.tryfolio.engine.OrderPaar.partner(open, o),
                kurs = if (o.derivative == null) quotes[o.symbol]?.price ?: 0.0 else 0.0,
            ) { if (o.derivative != null) onOpenDerivative(o.key) else onOpen(o.symbol) }
        }
        if (done.isNotEmpty()) {
            item { SectionHeader(S.doneOrders) }
            itemsIndexed(done.take(GESCHAEFTE_GEZEIGT), key = { _, it -> it.id }) { i, o ->
                if (i > 0) Trennlinie()
                OrderLine(o, onCancel = null) { if (o.derivative != null) onOpenDerivative(o.key) else onOpen(o.symbol) }
            }
            // Alle ausgefuehrten Geschaefte stehen in der Aktivitaet unter Handel
            item { NavRow(S.dp("dv.alle")) { onOpen(SEITEN_PRAEFIX + AKTIVITAET_HANDEL) } }
        }
        item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }

    val offen = bearbeiten?.let { id -> open.firstOrNull { it.id == id } }
    if (offen != null) OrderAendernSheet(state, offen, onDismiss = { bearbeiten = null }, onStornieren = { stornieren = offen.id })

    // Ein Tipp storniert nicht sofort: erst die Rueckfrage wie beim Loeschen eines Sparplans. Ist die Order inzwischen
    // ausgefuehrt, verschwindet die Frage.
    stornieren?.let { id -> open.firstOrNull { it.id == id } }?.let { o ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { stornieren = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.auStornierenTitel) },
            text = {
                // Art, Menge und Preis der Order, bei einem Paar der Hinweis auf die Gegenorder (880, 881)
                val partner = app.tryfolio.engine.OrderPaar.partner(open, o)
                Column {
                    Text(app.tryfolio.i18n.Runde8aTexte.t("st.text", o.name, orderKurz(o)))
                    if (partner != null) {
                        Text(
                            app.tryfolio.i18n.Runde8aTexte.t(if (partner.type == OrderType.LIMIT) "st.ziel" else "st.stopp", Fmt.limitPreis(partner)),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                        )
                        TextButton(onClick = {
                            state.cancelOrder(o.id); state.cancelOrder(partner.id)
                            stornieren = null
                            if (bearbeiten == o.id || bearbeiten == partner.id) bearbeiten = null
                        }) { Text(app.tryfolio.i18n.Runde8aTexte.t("st.beide")) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    state.cancelOrder(o.id)
                    stornieren = null
                    if (bearbeiten == o.id) bearbeiten = null
                }) { Text(S.cancelOrder) }
            },
            dismissButton = { TextButton(onClick = { stornieren = null }) { Text(S.auBehalten) } },
        )
    }
}

// Art, Menge und Preis einer Order in einer Zeile, etwa "Verkaufen 2 Stück · Stopp 40,00 $".
private fun orderKurz(o: Order): String = buildString {
    append(if (o.side == app.tryfolio.data.Side.BUY) S.buy else S.sell).append(" ").append(Fmt.qty(o.qty)).append(" ").append(S.pieces)
    when (o.type) {
        OrderType.LIMIT -> append(" · ").append(S.limit).append(" ").append(Fmt.limitPreis(o))
        OrderType.STOP -> append(" · ").append(S.stop).append(" ").append(Fmt.limitPreis(o))
        OrderType.TRAILING_STOP -> append(" · ").append(S.trailingInfo(Fmt.pct(o.trailPct), Fmt.priceEuro(o.limitPrice)))
        OrderType.MARKET -> {}
    }
}

// Kurze Zusammenfassung oben in einem Reiter der Seite Orders.
@Composable
internal fun ReiterHinweis(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
}

// Kauf grün, Verkauf rot, dahinter die übrigen Angaben der Order als Punktzeile.
@Composable
private fun SeiteUndRest(seite: Side, rest: String) {
    val signal = LocalSignal.current
    Row(verticalAlignment = Alignment.Top) {
        Text(
            if (seite == Side.BUY) S.buy else S.sell, style = MaterialTheme.typography.bodySmall,
            color = if (seite == Side.BUY) signal.up else signal.down, maxLines = 1, softWrap = false,
        )
        Text(PUNKT, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        PunktText(rest, Modifier.weight(1f))
    }
}

@Composable
private fun OrderLine(o: Order, onCancel: (() -> Unit)?, onEdit: (() -> Unit)? = null, partner: Order? = null, kurs: Double = 0.0, onClick: () -> Unit) {
    val signal = LocalSignal.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InstrumentLogo(o.symbol, o.name, size = 36)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            NamenText(o.name, style = MaterialTheme.typography.titleSmall)
            // [0.81] Art des Produkts mit Basiswert und Verfall, damit Scheine mit gleichem Namen unterscheidbar sind
            o.derivative?.let { d ->
                val art = app.tryfolio.i18n.Rest081Texte.t(if (d.kind.isKnockout) "d.ko" else if (d.kind.isFactor) "d.fz" else "d.os")
                val teile = listOfNotNull(art, app.tryfolio.i18n.Rest081Texte.t("d.basis", d.underlyingName).takeIf { d.underlyingName.isNotBlank() },
                    app.tryfolio.i18n.Verstaendnis081Texte.t("dv.verfall", Fmt.date(d.expiry)).takeIf { d.kind.isOption })
                PunktText(teile.joinToString(PUNKT), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SeiteUndRest(
                o.side,
                buildString {
                    append(Fmt.qty(o.qty)).append(" ").append(S.pieces)
                    when (o.type) {
                        OrderType.LIMIT -> append(" · ").append(S.limit).append(" ").append(Fmt.limitPreis(o))
                        OrderType.STOP -> append(" · ").append(S.stop).append(" ").append(Fmt.limitPreis(o))
                        OrderType.TRAILING_STOP -> append(" · ").append(S.trailingInfo(Fmt.pct(o.trailPct), Fmt.priceEuro(o.limitPrice)))
                        OrderType.MARKET -> {}
                    }
                    if (o.status == OrderStatus.OPEN) append(" · ").append(S.validityLabel(o.validity))
                },
            )
            if (o.status == OrderStatus.OPEN && o.expiresAt > 0) {
                // [0.81] Mit Zeitzone: Boersenhandel in Ortszeit der Boerse, sonst UTC-Versatz des Geraets
                val boerse = remember(o.symbol, o.derivative) { app.tryfolio.engine.MarketHours.windowFor(app.tryfolio.market.Symbols.typeOf(o.symbol), o.derivative != null) != null }
                Text(S.validUntil(Fmt.zeitMitZone(o.expiresAt, boerse)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Stopp mit Ziel: die Gegenorder, die mit dieser steht und faellt
            if (partner != null) Text(
                S.st(if (partner.type == OrderType.LIMIT) "zl.mitZiel" else "zl.mitStopp", listOf(Fmt.limitPreis(partner))),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // [0.78] Chance zu Risiko gegen den aktuellen Kurs, einmal je Paar an der Stopp-Order
            if (partner != null && o.type == OrderType.STOP && partner.type == OrderType.LIMIT) {
                app.tryfolio.engine.Risikoregeln.chanceRisiko(kurs, o.limitPrice, partner.limitPrice)?.let { ChanceRisikoZeile(it) }
            }
            val reasonText = o.reason.takeIf { it.isNotBlank() }?.let { S.reason(it) } ?: o.note.takeIf { it.isNotBlank() && o.status != OrderStatus.OPEN }
            if (reasonText != null) {
                Text(reasonText, style = MaterialTheme.typography.bodySmall, color = if (o.status == OrderStatus.REJECTED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onCancel != null) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onEdit != null) Box(Modifier.auswahlChip(false, onClick = onEdit), contentAlignment = Alignment.Center) {
                    Text(S.orderAendern, style = MaterialTheme.typography.labelLarge)
                }
                Box(Modifier.auswahlChip(false, onClick = onCancel), contentAlignment = Alignment.Center) {
                    Text(S.cancelOrder, style = MaterialTheme.typography.labelLarge)
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    S.orderStatus(o.status),
                    style = MaterialTheme.typography.bodySmall,
                    color = when (o.status) {
                        OrderStatus.FILLED -> MaterialTheme.colorScheme.onSurface
                        OrderStatus.REJECTED -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (o.executedAt > 0) Text(Fmt.dateTime(o.executedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (o.status == OrderStatus.FILLED && o.executedPrice > 0) Text(Fmt.priceEuro(o.executedPrice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// Stueckzahl, Limit- oder Stoppreis oder Trailing-Abstand ueber das Ziffernfeld, dazu die Gueltigkeit.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OrderAendernSheet(state: AppState, o: Order, onDismiss: () -> Unit, onStornieren: () -> Unit) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val trailing = o.type == OrderType.TRAILING_STOP
    // 0 = Stueckzahl, 1 = Preis oder Abstand
    var feld by remember(o.id) { mutableStateOf(1) }
    var menge by remember(o.id) { mutableStateOf(toInput(o.qty, 6)) }
    // Der Preis steht in der Anzeigewaehrung; die Order selbst bleibt in Euro. Ein unveraenderter Preis behaelt seinen
    // Euro-Wert (Rundung der Anzeige gilt nicht als Aenderung).
    var preis by remember(o.id) {
        mutableStateOf(if (trailing) toInput(o.trailPct, 2) else toInput(Fmt.limitInAnzeige(o), 4))
    }
    var gueltig by remember(o.id) { mutableStateOf(o.validity) }
    val qty = parseAmount(menge)
    val wert = parseAmount(preis)
    val limitEuro = if (trailing) wert else if (kotlin.math.abs(wert - Fmt.limitInAnzeige(o)) < 0.5e-4) o.limitPrice else Fmt.ausEingabe(wert)
    val gueltigeEingabe = qty > 0 && wert > 0 && (!trailing || wert <= 50)
    val geaendert = qty != o.qty || gueltig != o.validity || (if (trailing) wert != o.trailPct else limitEuro != o.limitPrice)
    val preisName = when (o.type) { OrderType.STOP -> S.stopPrice; OrderType.TRAILING_STOP -> S.trailDistance; else -> S.limitPrice }
    val kurs = quotes[o.symbol]?.price?.takeIf { o.derivative == null } ?: 0.0
    // Eine Stopp-Order prueft den neuen Preis gegen den Kurs: ohne aktuellen Kurs bleibt "Aenderung speichern" grau und nennt den Grund;
    // der Kopf zeigt den alten Kurs mit seinem Stand. Limit-Orders brauchen fuer die Aenderung keinen Kurs.
    val handelJetzt by rememberHandelJetzt()
    val kursDa = app.tryfolio.engine.Runde12.handelbar(quotes[o.symbol], handelJetzt)
    val sperre = o.type == OrderType.STOP && !kursDa
    val kursStand = quotes[o.symbol]?.let { q -> (q.marketTime.takeIf { it > 0 } ?: q.updatedAt).takeIf { it > 0 } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InstrumentLogo(o.symbol, o.name, size = 36)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    SeiteUndRest(o.side, preisName)
                    NamenText(o.name, style = MaterialTheme.typography.titleMedium)
                }
                if (kurs > 0) Column(horizontalAlignment = Alignment.End) {
                    Text(Fmt.priceEuro(kurs), style = MaterialTheme.typography.titleSmall)
                    if (!kursDa && kursStand != null) Text(standText(kursStand), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(S.quantity, feld == 0) { feld = 0 }
                Chip(preisName, feld == 1) { feld = 1 }
            }
            Spacer(Modifier.height(14.dp))
            BetragText(
                if (feld == 0) "${displayAmount(menge)}\u00A0${S.pieces}" else if (trailing) "${displayAmount(preis)}\u00A0%" else Fmt.eingabeText(displayAmount(preis)),
                style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                if (feld == 0) "$preisName ${if (trailing) Fmt.pct(wert) else Fmt.priceEuro(limitEuro)}"
                else "${S.quantity} ${Fmt.qty(qty)}" + if (kurs > 0 && !trailing && wert > 0) " · " + Fmt.signedPct((limitEuro / kurs - 1) * 100) else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
            Spacer(Modifier.height(14.dp))
            Keypad(
                allowDecimal = feld == 1 || o.derivative == null,
                onDigit = { d ->
                    if (feld == 0) menge = appendDigit(menge, d, maxDecimals = 6)
                    else preis = appendDigit(preis, d, maxDecimals = if (trailing) 2 else 4)
                },
                onBackspace = { if (feld == 0) menge = menge.dropLast(1) else preis = preis.dropLast(1) },
            )
            Spacer(Modifier.height(14.dp))
            Text(S.validity, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Validity.entries.forEach { v -> Chip(S.validityLabel(v), gueltig == v) { gueltig = v } }
            }
            Spacer(Modifier.height(18.dp))
            if (sperre) Text(
                handelSperreText(null, state.market.ohneVerbindung()), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FloatingPill(label = S.cancelOrder, filled = false, modifier = Modifier.weight(1f)) { onStornieren() }
                FloatingPill(label = S.orderAendernSpeichern, enabled = gueltigeEingabe && geaendert && !sperre, modifier = Modifier.weight(1f)) {
                    val p = if (trailing) o.limitPrice else limitEuro
                    if (state.orderAendern(o.id, qty, p, if (trailing) wert else o.trailPct, gueltig)) onDismiss()
                }
            }
        }
    }
}
