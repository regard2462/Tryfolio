package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Durchschau
import app.tryfolio.engine.EtfOverlap084
import app.tryfolio.engine.NportBestand
import app.tryfolio.i18n.EtfVola084Texte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Sheet for the two-ETF comparison (Holdings Overlap, 0.84): choice of a second ETF from the catalog
// or by ticker, loading both holdings (preferably SEC N-PORT, otherwise Yahoo top positions) and
// display of the weighted overlap, common positions and shares.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EtfOverlapSheet(
    state: AppState,
    symbolA: String,
    nameA: String,
    bestandA: Durchschau.Bestand?,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit = {},
) {
    var katalog by remember { mutableStateOf<List<Catalog.Etf>>(emptyList()) }
    var suche by remember { mutableStateOf("") }
    var ziel by remember { mutableStateOf<Pair<String, String>?>(null) }

    var ladend by remember { mutableStateOf(false) }
    var ergebnis by remember { mutableStateOf<EtfOverlap084.Ergebnis?>(null) }
    var quelleA by remember { mutableStateOf<BestandQuelle?>(null) }
    var quelleB by remember { mutableStateOf<BestandQuelle?>(null) }
    var fehler by remember { mutableStateOf(false) }
    var alleZeigen by remember { mutableStateOf(false) }

    // Cache for holdings A, so that switching ETF B does not reload holdings A
    var posA by remember(symbolA) { mutableStateOf<List<EtfOverlap084.Position>?>(null) }
    var quelleACache by remember(symbolA) { mutableStateOf<BestandQuelle?>(null) }

    LaunchedEffect(Unit) {
        katalog = withContext(Dispatchers.IO) {
            runCatching { Catalog.get().etfs }.getOrDefault(emptyList())
        }.filter { !it.s.equals(symbolA, ignoreCase = true) }
    }

    LaunchedEffect(ziel) {
        val (symB, nameB) = ziel ?: return@LaunchedEffect
        ladend = true
        fehler = false
        ergebnis = null
        alleZeigen = false

        val (listeA, qA) = if (posA != null) {
            posA!! to quelleACache
        } else {
            val geladenA = loadHoldings(state, symbolA, nameA, bestandA)
            posA = geladenA.first
            quelleACache = geladenA.second
            geladenA
        }
        val (listeB, qB) = loadHoldings(state, symB, nameB, null)

        quelleA = qA
        quelleB = qB
        if (listeA.isEmpty() || listeB.isEmpty()) {
            fehler = true
        } else {
            ergebnis = withContext(Dispatchers.Default) { EtfOverlap084.compareWith(listeA, listeB) }
        }
        ladend = false
    }

    val trefferListe = remember(katalog, suche, symbolA) {
        val q = suche.trim().lowercase()
        val usZuerst = NportBestand.usTicker(symbolA)
        val gefiltert = if (q.isEmpty()) {
            val sortiert = if (usZuerst) katalog.sortedByDescending { NportBestand.usTicker(it.s) } else katalog
            sortiert.take(10)
        } else {
            katalog.filter { e ->
                e.s.lowercase().contains(q) ||
                    e.n.lowercase().contains(q) ||
                    e.a.lowercase().contains(q) ||
                    e.isin.lowercase().contains(q)
            }.take(16)
        }
        gefiltert
    }

    val direktSymbol = remember(suche, symbolA, trefferListe) {
        val raw = suche.trim().uppercase()
        val gueltig = raw.length in 1..12 && raw.all { it.isLetterOrDigit() || it == '.' || it == '-' }
        if (gueltig && !raw.equals(symbolA, ignoreCase = true) && trefferListe.none { it.s.equals(raw, ignoreCase = true) }) raw else null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        val grau = MaterialTheme.colorScheme.onSurfaceVariant
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
        ) {
            Text(
                EtfVola084Texte.t("ov.titel"),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 2.dp),
            )
            Text(
                EtfVola084Texte.t("ov.basis", "$nameA ($symbolA)"),
                style = MaterialTheme.typography.bodySmall,
                color = grau,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )

            val auswahl = ziel
            if (auswahl == null) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = suche,
                    onValueChange = { suche = it },
                    singleLine = true,
                    placeholder = { Text(EtfVola084Texte.t("ov.suche"), style = MaterialTheme.typography.bodyMedium) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    EtfVola084Texte.t("ov.vorschlaege"),
                    style = MaterialTheme.typography.labelLarge,
                    color = grau,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                if (direktSymbol != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { ziel = direktSymbol to (Symbols.find(direktSymbol)?.name ?: direktSymbol) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            EtfVola084Texte.t("ov.direkt", direktSymbol),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalSignal.current.link,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    SeparatorLine(Modifier.padding(horizontal = 20.dp))
                }
                trefferListe.forEachIndexed { idx, etf ->
                    if (idx > 0) SeparatorLine(Modifier.padding(horizontal = 20.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { ziel = etf.s to etf.n }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            NameText(etf.n, style = MaterialTheme.typography.bodyMedium)
                            if (etf.a.isNotBlank()) {
                                Text(
                                    etf.a,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = grau,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            etf.s,
                            style = MaterialTheme.typography.labelMedium,
                            color = grau,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            } else {
                val (symB, nameB) = auswahl
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NameText("$nameB ($symB)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        EtfVola084Texte.t("ov.anderer"),
                        style = MaterialTheme.typography.labelMedium,
                        color = LocalSignal.current.link,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clickable { ziel = null }.padding(vertical = 4.dp),
                    )
                }

                if (ladend) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp))
                    Text(
                        EtfVola084Texte.t("ov.laden"),
                        style = MaterialTheme.typography.bodySmall,
                        color = grau,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                } else if (fehler || ergebnis == null) {
                    Text(
                        EtfVola084Texte.t("ov.keineDaten"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = grau,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                } else {
                    val erg = ergebnis!!
                    Spacer(Modifier.height(10.dp))
                    // Weighted overlap as metric and bar
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            EtfVola084Texte.t("ov.gewichtet"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            Fmt.pct(erg.gewichteteUeberlappung * 100.0, 1),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    OverlapBar(erg.gewichteteUeberlappung)
                    Spacer(Modifier.height(6.dp))
                    OverlapMetric(
                        EtfVola084Texte.t("ov.gemeinsam"),
                        Fmt.num(erg.gemeinsamAnzahl.toDouble(), 0),
                    )
                    OverlapMetric(
                        EtfVola084Texte.t("ov.anteilIn", symbolA),
                        Fmt.pct(erg.anteilInA * 100.0, 1) + " (" + erg.gemeinsamAnzahl + "/" + erg.gesamtA + ")",
                    )
                    OverlapMetric(
                        EtfVola084Texte.t("ov.anteilIn", symB),
                        Fmt.pct(erg.anteilInB * 100.0, 1) + " (" + erg.gemeinsamAnzahl + "/" + erg.gesamtB + ")",
                    )
                    val qA = quelleA
                    val qB = quelleB
                    if (qA != null && qB != null) {
                        val quellenText = when {
                            qA == BestandQuelle.TOP && qB == BestandQuelle.TOP -> EtfVola084Texte.t("ov.quelleBeideTop")
                            qA == BestandQuelle.NPORT && qB == BestandQuelle.NPORT -> EtfVola084Texte.t("ov.quelleBeideNport")
                            else -> EtfVola084Texte.t("ov.quelleHinweis", symbolA, holdingsSourceLabel(qA), symB, holdingsSourceLabel(qB))
                        }
                        Text(
                            quellenText,
                            style = MaterialTheme.typography.labelSmall,
                            color = grau,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        )
                    }

                    if (erg.gemeinsam.isEmpty()) {
                        Text(
                            EtfVola084Texte.t("ov.keineTreffer"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = grau,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    } else {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            EtfVola084Texte.t("ov.groesste"),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                EtfVola084Texte.t("ov.spalteName"),
                                style = MaterialTheme.typography.labelSmall,
                                color = grau,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                symbolA,
                                style = MaterialTheme.typography.labelSmall,
                                color = grau,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(SPALTE_BREITE),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                symB,
                                style = MaterialTheme.typography.labelSmall,
                                color = grau,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(SPALTE_BREITE),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                EtfVola084Texte.t("ov.spalteUeberlappung"),
                                style = MaterialTheme.typography.labelSmall,
                                color = grau,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(SPALTE_BREITE),
                            )
                        }
                        val doppelteNamen = remember(erg.gemeinsam) {
                            erg.gemeinsam.groupingBy { it.name.trim().lowercase() }.eachCount().filterValues { it > 1 }.keys
                        }
                        val sichtbar = if (alleZeigen) erg.gemeinsam else erg.gemeinsam.take(TREFFER_ZUERST)
                        sichtbar.forEachIndexed { idx, t ->
                            if (idx > 0) SeparatorLine(Modifier.padding(horizontal = 20.dp))
                            val bekannt = t.symbol.isNotBlank() && Symbols.find(t.symbol) != null
                            val anzeigeName = if (
                                t.symbol.isNotBlank() &&
                                t.name.trim().lowercase() in doppelteNamen &&
                                !t.name.contains(t.symbol, ignoreCase = true)
                            ) {
                                "${t.name} (${t.symbol})"
                            } else {
                                t.name
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .then(if (bekannt) Modifier.clickable { onOpen("instrument/${t.symbol}") } else Modifier)
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NameText(anzeigeName, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    Fmt.pct(t.gewichtA * 100.0, 2),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = grau,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(SPALTE_BREITE),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    Fmt.pct(t.gewichtB * 100.0, 2),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = grau,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(SPALTE_BREITE),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    Fmt.pct(t.ueberlappung * 100.0, 2),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(SPALTE_BREITE),
                                )
                            }
                        }
                        if (erg.gemeinsam.size > TREFFER_ZUERST) {
                            Text(
                                if (alleZeigen) EtfVola084Texte.t("ov.weniger")
                                else EtfVola084Texte.t("ov.alle", erg.gemeinsam.size.toString()),
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalSignal.current.link,
                                modifier = Modifier
                                    .clickable { alleZeigen = !alleZeigen }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val TREFFER_ZUERST = 15
private val SPALTE_BREITE = 56.dp

private enum class BestandQuelle { NPORT, TOP }

private fun holdingsSourceLabel(q: BestandQuelle): String = when (q) {
    BestandQuelle.NPORT -> EtfVola084Texte.t("ov.quelleNport")
    BestandQuelle.TOP -> EtfVola084Texte.t("ov.quelleTop")
}

private suspend fun loadHoldings(
    state: AppState,
    symbol: String,
    name: String,
    bekannt: Durchschau.Bestand?,
): Pair<List<EtfOverlap084.Position>, BestandQuelle?> {
    val nport = rethrowCancellation { state.market.nportBestand(symbol, name) }.getOrNull()
    if (nport != null) {
        val pos = withContext(Dispatchers.Default) { EtfOverlap084.positionsFromNport(nport) }
        if (pos.isNotEmpty()) return pos to BestandQuelle.NPORT
    }
    val yahoo = bekannt ?: rethrowCancellation { state.etfHoldings(symbol) }.getOrNull()
    if (yahoo != null) {
        val pos = EtfOverlap084.positionsFromHoldings(yahoo)
        if (pos.isNotEmpty()) return pos to BestandQuelle.TOP
    }
    return emptyList<EtfOverlap084.Position>() to null
}

@Composable
private fun OverlapBar(anteil: Double) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
    val farbe = Kategorie.blau
    Canvas(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .height(10.dp),
    ) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(spur, cornerRadius = r)
        val w = (size.width * anteil.coerceIn(0.0, 1.0)).toFloat()
        if (w > 0f) {
            drawRoundRect(farbe, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
        }
    }
}

@Composable
private fun OverlapMetric(label: String, wert: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}
