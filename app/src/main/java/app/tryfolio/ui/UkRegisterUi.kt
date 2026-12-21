package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.UkRegister
import app.tryfolio.i18n.I18n
import app.tryfolio.data.Lang
import app.tryfolio.i18n.S
import app.tryfolio.i18n.UkRegisterTexte
import app.tryfolio.market.Politik

// Register of members' financial interests of the British House of Commons (0.78): reported holdings under Copytrading,
// Politics, Others with search by person or company, and on a stock's page the MPs who have reported a
// holding in exactly that company. The register names holdings, no transactions.

internal fun ukText(key: String, vararg w: String): String = UkRegisterTexte.text(I18n.lang == Lang.DE, key, w.toList())

internal val UK_REGISTER_QUELLE = QuelleLink(UkRegister.NENNUNG, UkRegister.LIZENZ)

private fun ukDate(iso: String): String? = iso.takeIf { it.isNotEmpty() }?.let { Politik.dayOf(it) }?.takeIf { it > 0 }?.let { Fmt.date(it) }

// Reporting threshold of the entry in words, null without information.
private fun ukThreshold(b: UkRegister.Beteiligung): String? =
    b.schwelleProzent?.let { ukText("schwelle.prozent", Fmt.pct(it.toDouble(), 0)) }
        ?: b.schwellePfund?.let { ukText("schwelle.wert", Fmt.textWithSymbol(Fmt.num(it.toDouble(), 0), "£")) }

// One holding: at the top the company, below it person and party (on the stock page person, below it party), threshold and start;
// on the right the filing date. A tap opens Parliament's page with the person's filings.
@Composable
private fun UkRow(b: UkRegister.Beteiligung, mitFirma: Boolean) {
    val links = appLinks()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth()
            .then(if (b.personId > 0) Modifier.clickable(role = Role.Button) { runCatching { links.openUri(UkRegister.personPageUrl(b.personId)) } } else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (mitFirma) b.firma else b.person, style = MaterialTheme.typography.titleSmall)
            val zweite = if (mitFirma) listOf(b.person, b.partei) else listOf(b.partei)
            DotSeparatedText(zweite.filter { it.isNotBlank() }.joinToString("  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            val dritte = listOfNotNull(
                ukThreshold(b),
                ukDate(b.ende)?.let { ukText("beendet", it) } ?: ukDate(b.seit)?.let { ukText("seit", it) },
            )
            if (dritte.isNotEmpty()) DotSeparatedText(dritte.joinToString("  "), style = MaterialTheme.typography.bodySmall, color = grau)
        }
        ukDate(b.gemeldet)?.let { d ->
            Spacer(Modifier.width(12.dp))
            Text(d, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
        }
    }
}

// ------------------------------------------------------------ Copytrading, Politics, Others

// State of the section in the list „Weitere“.
internal class UkRegisterZustand(
    val liste: MutableState<List<UkRegister.Beteiligung>?>, val geladen: MutableState<Boolean>,
    val offen: MutableState<Boolean>, val suche: MutableState<String>, val mehr: MutableState<Boolean>,
    // Counter for „Erneut versuchen“ (try again) after a failed fetch (round 9a, E1 2013)
    val neu: MutableState<Int>,
)

@Composable
internal fun rememberUkRegister(state: AppState): UkRegisterZustand {
    val z = UkRegisterZustand(
        remember { mutableStateOf<List<UkRegister.Beteiligung>?>(null) }, remember { mutableStateOf(false) },
        rememberSaveable { mutableStateOf(false) }, rememberSaveable { mutableStateOf("") }, rememberSaveable { mutableStateOf(false) },
        remember { mutableStateOf(0) },
    )
    LaunchedEffect(z.neu.value) {
        z.geladen.value = false
        z.liste.value = state.ukRegister.shareholdingLinks(erzwingen = z.neu.value > 0)
        z.geladen.value = true
    }
    return z
}

private const val UK_ZUERST = 20

// Entries of the list: header with core line (number of existing holdings and of MPs, last filing),
// expanded a search field and one entry per holding. Without data after loading, the app's note is shown.
internal fun LazyListScope.ukRegisterSection(z: UkRegisterZustand) {
    val alle = z.liste.value
    val offen = z.offen.value
    item(key = "uk-kopf", contentType = "kern-kopf") {
        var info by rememberSheetOpen("UkRegisterUi:info#1")
        val kern = remember(alle, I18n.lang) {
            alle?.takeIf { it.isNotEmpty() }?.let { l ->
                KernZeile(
                    listOf(
                        KernTeil(ukText("kern.anzahl", Fmt.num(l.count { it.aktuell }.toDouble(), 0))),
                        KernTeil(ukText("kern.personen", Fmt.num(UkRegister.personsOf(l).toDouble(), 0))),
                    ),
                    l.firstOrNull()?.gemeldet?.let(::ukDate)?.let { KernTeil(ukText("kern.zuletzt", it)) },
                )
            }
        }
        KeySectionHeader(ukText("titel"), kern, offen, onInfo = { info = true }) { z.offen.value = !z.offen.value }
        if (info) MarketInfoSheet(ukText("titel"), ukText("info")) { info = false }
    }
    if (!offen) return
    when {
        !z.geladen.value -> item(key = "uk-laedt") { CopyLoading(); EmptyHint(S.loading) }
        alle.isNullOrEmpty() -> item(key = "uk-fehlt") {
            EmptyHint(S.copyUnavailable, app.tryfolio.i18n.Runde9aTexte.t("erneut") to { z.neu.value = z.neu.value + 1 })
        }
        else -> {
            item(key = "uk-suche") {
                OutlinedTextField(
                    value = z.suche.value, onValueChange = { z.suche.value = it.take(40) }, singleLine = true,
                    placeholder = { Text(ukText("suche")) }, shape = RoundedCornerShape(Radius.field),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            val treffer = UkRegister.suche(alle, z.suche.value)
            val gezeigt = if (z.mehr.value || z.suche.value.isNotBlank()) treffer else treffer.take(UK_ZUERST)
            if (treffer.isEmpty()) item(key = "uk-leer") { EmptyHint(ukText("leer")) }
            itemsIndexed(gezeigt, key = { _, it -> "uk-${it.id}" }, contentType = { _, _ -> "uk-zeile" }) { zi, it -> WithDivider(zi > 0) { UkRow(it, mitFirma = true) } }
            if (z.suche.value.isBlank() && treffer.size > UK_ZUERST) item(key = "uk-mehr") { ListArrow(z.mehr.value, label = if (z.mehr.value) null else S.bbAll(treffer.size)) { z.mehr.value = !z.mehr.value } }
        }
    }
}

// ------------------------------------------------------------ Page of a stock

// MPs with a reported holding in this company. firmenname: full name with legal form; without it or without
// a hit nothing appears.
@Composable
internal fun UkRegisterCard(state: AppState, firmenname: String?, merker: SeitenMerker?) {
    val ziel = remember(firmenname) { firmenname?.takeIf { UkRegister.companyKey(it) != null } }
    if (ziel == null) { ModelOutput(merker, "ukreg", null); return }
    var liste by remembered<List<UkRegister.Beteiligung>?>(merker, "ukreg/daten") { null }
    var geladen by remembered(merker, "ukreg/geladen") { false }
    LaunchedEffect(ziel) {
        if (geladen) return@LaunchedEffect
        liste = state.ukRegister.shareholdingLinks()
        geladen = true
    }
    val treffer = remember(liste, ziel) { liste?.let { UkRegister.holdingsOfCompany(it, ziel) }.orEmpty() }
    if (treffer.isNotEmpty()) ReportSources(UK_REGISTER_QUELLE)
    val modell = remember(treffer, I18n.lang) {
        if (treffer.isEmpty()) null else {
            val personen = UkRegister.personsOf(treffer)
            val kern = KernZeile(listOf(KernTeil(if (personen == 1) ukText("aktie.kern.1") else ukText("aktie.kern.n", Fmt.num(personen.toDouble(), 0)))))
            ListenModell(
                ukText("aktie.titel"), true, kern, treffer.mapIndexed { zi, b -> ZeilenDaten("b${b.id}") { WithDivider(zi > 0) { UkRow(b, mitFirma = false) } } },
                info = ukText("info.aktie"),
            )
        }
    }
    ModelOutput(merker, "ukreg", modell)
}

internal fun LazyListScope.ukRegisterStockSection(merker: SeitenMerker) {
    listSection(merker, "ukreg")
}
