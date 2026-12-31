package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.Investegate
import app.tryfolio.market.Tr1
import kotlin.math.abs

// Voting rights filings of British companies (TR-1 under DTR 5, 5.95) via Investegate: the latest filings with
// holder, holdings before and after and the threshold derived from them. Without the confirmation as a
// private investor, Investegate's prompt appears first.

// List of voting rights filings, the latest three, up to ten on button press. Per filing the form comes via
// tr1; without a readable form, title, date and source remain.
@Composable
internal fun VotingRightsList(eintraege: List<Tr1.Eintrag>, tr1: suspend (Tr1.Eintrag) -> Tr1.Meldung?, onOeffnen: (Tr1.Eintrag) -> Unit) {
    var mehr by remember(eintraege) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        eintraege.take(if (mehr) 10 else 3).forEachIndexed { zi, e ->
            key(e.link) {
                if (zi > 0) SeparatorLine()
                var meldung by remember(e.link) { mutableStateOf<Tr1.Meldung?>(null) }
                LaunchedEffect(e.link) {
                    meldung = try { tr1(e) } catch (ce: kotlinx.coroutines.CancellationException) { throw ce } catch (_: Exception) { null }
                }
                VotingRightsRow(e, meldung, onOeffnen)
            }
        }
        if (eintraege.size > 3) ListArrow(mehr) { mehr = !mehr }
    }
}

// One voting rights filing: holder, holdings before and after, split into shares and instruments, derived
// threshold, reference date and source; on the right the change in percentage points.
@Composable
private fun VotingRightsRow(eintrag: Tr1.Eintrag, meldung: Tr1.Meldung?, onOeffnen: (Tr1.Eintrag) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOeffnen(eintrag) }.padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(meldung?.halter?.ifBlank { eintrag.titel } ?: eintrag.titel, style = MaterialTheme.typography.bodyMedium)
            val m = meldung
            if (m == null) {
                DotSeparatedText(listOf(Fmt.date(eintrag.zeit), eintrag.quelle).filter { it.isNotBlank() }.joinToString("  "))
            } else {
                val nachher = m.nachher
                val anteile = ArrayList<String>()
                if (nachher.unter != null) anteile.add(S.srBelow(Fmt.pct(nachher.unter, 0)))
                else nachher.gesamt?.let { anteile.add(S.srAfter(Fmt.pct(it, 2))) }
                val vorher = m.vorher
                if (vorher?.gesamt != null) anteile.add(S.srBefore(Fmt.pct(vorher.gesamt, 2)))
                else if (vorher?.unter != null) anteile.add(S.srBefore(S.srBelow(Fmt.pct(vorher.unter, 0))))
                if (anteile.isNotEmpty()) DotSeparatedText(anteile.joinToString("  "))
                val aufteilung = ArrayList<String>()
                nachher.aktien?.let { aufteilung.add(S.srStocks(Fmt.pct(it, 2))) }
                nachher.instrumente?.takeIf { it > 0 || nachher.aktien == null }?.let { aufteilung.add(S.srInstruments(Fmt.pct(it, 2))) }
                if (aufteilung.isNotEmpty()) DotSeparatedText(aufteilung.joinToString("  "))
                val angaben = ArrayList<String>()
                m.schwelle?.let { s ->
                    angaben.add(if (s.steigend) S.srThresholdAbove(Fmt.pct(s.prozent.toDouble(), 0)) else S.srThresholdBelow(Fmt.pct(s.prozent.toDouble(), 0)))
                }
                angaben.add(m.stichtag?.let { S.srReferenceDate(Fmt.date(it)) } ?: Fmt.date(eintrag.zeit))
                if (eintrag.quelle.isNotBlank()) angaben.add(eintrag.quelle)
                DotSeparatedText(angaben.joinToString("  "))
            }
        }
        val nachherWert = meldung?.nachher?.gesamt
        val vorherWert = meldung?.vorher?.gesamt
        if (nachherWert != null && vorherWert != null) {
            val d = nachherWert - vorherWert
            if (abs(d) >= 0.005) {
                Spacer(Modifier.width(12.dp))
                ChangeValue(change = d, text = S.srPoints(Fmt.num(abs(d), 2)), style = MaterialTheme.typography.labelLarge, colored = true, triangleWidth = 8.dp)
            }
        }
    }
}

// Card of a British company's voting rights filings with its own collapsed header; only when expanded is it
// loaded or, without confirmation, the private investor status asked. After a no, the
// note pointing to the company page remains. On the page one LazyColumn entry per filing, state in the page's Merker.
@Composable
internal fun UkVotingRightsCard(state: AppState, kuerzel: String, onMeldung: (Investegate.Meldung) -> Unit, merker: SeitenMerker? = null) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val ok = settings.okInvestegate
    val uri = appLinks()
    val offenZustand = remembered(merker, "sr/offen") { false }
    val offen = offenZustand.value
    var abgelehnt by remembered(merker, "sr/abgelehnt") { false }
    var liste by remembered<List<Tr1.Eintrag>?>(merker, "sr/liste") { null }
    var geladen by remembered(merker, "sr/geladen") { false }
    var mehr by remembered(merker, "sr/mehr") { false }
    // After a failure, expanding again reloads
    val kopf: @Composable () -> Unit = {
        SectionHeader(S.srTitel, chevron = true, onClick = { offenZustand.value = !offenZustand.value; if (offenZustand.value && liste == null) geladen = false })
    }
    if (offen && ok) {
        LaunchedEffect(kuerzel, geladen) {
            if (geladen) return@LaunchedEffect
            liste = try { state.investegateVotingRights(kuerzel) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            geladen = true
        }
    }
    val rows = ArrayList<ZeilenDaten>()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    if (offen) {
        if (!ok) {
            if (abgelehnt) {
                rows.add(ZeilenDaten("ohne") { Text(S.srOhne, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) })
                rows.add(ZeilenDaten("seite") { SourceLine(S.q5IgSeite) { runCatching { uri.openUri(Investegate.companyPageUrl(kuerzel)) } } })
            } else {
                rows.add(ZeilenDaten("privat") {
                    Column {
                        Text(S.q5IgPrivat, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                        InvestegateConfirmation(state, onNein = { abgelehnt = true })
                    }
                })
            }
        } else {
            val l = liste
            when {
                !geladen -> rows.add(ZeilenDaten("laedt") { EmptyHint(S.trLaedt) })
                l == null -> rows.add(ZeilenDaten("nicht") { Text(S.q5Nicht, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) })
                l.isEmpty() -> rows.add(ZeilenDaten("keine") { Text(S.srKeine, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) })
                else -> {
                    ReportSources(INVESTEGATE_QUELLE)
                    // The latest three, up to ten on button press; per filing the form comes via tr1
                    l.take(if (mehr) 10 else 3).forEachIndexed { i, e ->
                        rows.add(ZeilenDaten("m$i-${e.link}") {
                            WithDivider(i > 0) { VotingRightsEntry(merker, e, { state.investegateTr1(it.link) }) { x -> onMeldung(Investegate.Meldung(x.zeit, "", kuerzel, x.titel, x.quelle, x.link)) } }
                        })
                    }
                    if (l.size > 3) rows.add(ZeilenDaten("mehr") { ListArrow(mehr) { mehr = !mehr } })
                    rows.add(ZeilenDaten("fuss") {
                        Column {
                            SourceLine(S.q5IgSeite) { runCatching { uri.openUri(Investegate.companyPageUrl(kuerzel)) } }
                            NoteInfo(S.srHinweis)
                        }
                    })
                }
            }
        }
    }
    ModelOutput(merker, "sr", ListenModell(titel = "", gross = true, kern = null, zeilen = rows, kopf = kopf, immerOffen = true))
}

internal fun LazyListScope.ukVotingRightsSection(merker: SeitenMerker) {
    listSection(merker, "sr")
}

// One filing as its own entry: the form comes via tr1 and stays in the page's Merker.
@Composable
private fun VotingRightsEntry(merker: SeitenMerker?, e: Tr1.Eintrag, tr1: suspend (Tr1.Eintrag) -> Tr1.Meldung?, onOeffnen: (Tr1.Eintrag) -> Unit) {
    var meldung by remembered<Tr1.Meldung?>(merker, "sr/tr1/${e.link}") { null }
    LaunchedEffect(e.link) {
        if (meldung != null) return@LaunchedEffect
        meldung = try { tr1(e) } catch (ce: kotlinx.coroutines.CancellationException) { throw ce } catch (_: Exception) { null }
    }
    VotingRightsRow(e, meldung, onOeffnen)
}
