package app.tryfolio.ui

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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.S
import app.tryfolio.market.Fahrzeugrueckrufe
import app.tryfolio.market.Politik
import app.tryfolio.market.Produktrueckrufe
import app.tryfolio.market.Studien

// Open US registers per company in the „Hintergrund“ (background) section of the security page (0.77): clinical studies
// (ClinicalTrials.gov), vehicle recalls and defect investigations (NHTSA), product recalls (CPSC). The cards load
// only on expanding, the fetch is cached for one day; without hits no section appears.

private fun registerDate(iso: String): String = when {
    iso.length == 7 && app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE -> "${iso.substring(5)}.${iso.take(4)}"
    iso.length == 7 -> iso
    else -> Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
}

// Row of a list: main text, below it optionally an addition and a dot-separated line; a tap opens the entry's page.
@Composable
private fun RegisterRow(link: String?, oben: String, zusatz: String? = null, unten: String, untenFarbe: Color? = null) {
    val uri = appLinks()
    val m = if (!link.isNullOrBlank()) Modifier.clickable { runCatching { uri.openUri(link) } } else Modifier
    Column(Modifier.fillMaxWidth().then(m).padding(horizontal = 20.dp, vertical = 6.dp)) {
        // Study, recall and product titles are designations: written out in full
        Text(oben, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        if (!zusatz.isNullOrBlank()) ExpandableText(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DotSeparatedText(unten, style = MaterialTheme.typography.bodySmall, color = untenFarbe ?: MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// One bar per phase: label left, bar proportional to the largest number, number right.
@Composable
private fun PhaseBars(zahlen: List<Pair<String, Int>>) {
    val groesste = zahlen.maxOf { it.second }.coerceAtLeast(1)
    // A separate subtle color per phase; name width measured from the longest name
    val farben = zahlen.indices.map { AnteilsFarben.sequenceOf(it) }
    val stil = MaterialTheme.typography.bodySmall
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val namenBreite = with(dichte) { zahlen.maxOf { messer.measure(it.first, stil).size.width }.toDp() } + 2.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        zahlen.forEachIndexed { i, (name, n) ->
            val farbe = farben[i]
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.width(namenBreite))
                Box(Modifier.weight(1f)) {
                    if (n > 0) Box(Modifier.fillMaxWidth(n / groesste.toFloat()).height(8.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
                }
                Spacer(Modifier.width(10.dp))
                Text(Fmt.num(n.toDouble(), 0), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
    }
}

// ------------------------------------------------------------ Clinical studies

@Composable
internal fun StudiesCard(state: AppState, symbol: String, firma: String, merker: SeitenMerker? = null) {
    val zustand = remembered<Studien.Ergebnis?>(merker, "reg/studien") { null }
    LaunchedEffect(symbol, firma) {
        if (zustand.value == null) zustand.value = runCatching { state.register.fetchStudies(firma) }.getOrNull()
    }
    val e = zustand.value
    val modelle = remember(e) { e?.takeIf { !it.leer }?.let { studyListModels(it) } }
    if (modelle != null) ReportSources(NennQuellen.CLINICALTRIALS)
    ModelOutput(merker, "stu-kopf", modelle?.get(0))
    ModelOutput(merker, "stu-bald", modelle?.get(1))
    ModelOutput(merker, "stu-fertig", modelle?.get(2))
}

private fun studyListModels(e: Studien.Ergebnis): List<ListenModell?> {
    val heute = Uhr.heute().toString()
    val bald = Studien.nextAfter(e.laufend, heute)
    val beendet = Studien.recentlyCompleted(e.fertig, heute)
    // Phases 1 to 4 and „ohne Phase“ (no phase): the parts make up the total (round 9a, 2025)
    val phasen = app.tryfolio.engine.Runde9a.phaseDistribution(e.laufend.map { it.phase })
    val kopf = ListenModell(
        titel = "", gross = true, kern = null, zeilen = emptyList(), immerOffen = true,
        kopf = {
            Column {
                SectionHeader(S.rgStudienTitel)
                if (e.laufend.isNotEmpty()) {
                    Text(
                        S.rgTrialsRunning(e.laufend.size), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp), maxLines = 1, softWrap = false,
                    )
                    if (phasen.isNotEmpty()) PhaseBars(phasen.map { (p, n) -> (if (p == 0) app.tryfolio.i18n.Runde9aTexte.t("st.ohne") else S.rgPhase(p)) to n })
                }
            }
        },
    )
    val baldModell = if (bald.isEmpty()) null else ListenModell(
        titel = S.rgStudienBald, gross = false, info = S.rgStudienInfo,
        kern = KernZeile(listOf(KernTeil(S.rgTrialsSoonCore(registerDate(bald.first().abschluss))))),
        zeilen = bald.mapIndexed { zi, s ->
            ZeilenDaten("b-${s.nct}") {
                WithDivider(zi > 0) {
                    RegisterRow(
                        Studien.SEITE + s.nct, s.mittel.ifBlank { s.titel }, s.gebiet,
                        S.rgTrialEnd(s.phase, registerDate(s.abschluss)),
                    )
                }
            }
        },
    )
    val fertigModell = if (beendet.isEmpty()) null else {
        val abgebrochen = beendet.count { it.status == "TERMINATED" }
        ListenModell(
            titel = S.rgStudienFertig, gross = false, info = if (baldModell == null) S.rgStudienInfo else null,
            kern = KernZeile(listOf(KernTeil(S.rgTrialsDoneCore(beendet.size - abgebrochen, abgebrochen)))),
            zeilen = beendet.mapIndexed { zi, s ->
                val ab = s.status == "TERMINATED"
                ZeilenDaten("f-${s.nct}") {
                    WithDivider(zi > 0) {
                        RegisterRow(
                            Studien.SEITE + s.nct, s.mittel.ifBlank { s.titel }, listOf(s.gebiet, s.grund).filter { it.isNotBlank() }.joinToString("  "),
                            S.rgTrialEnded(ab, s.phase, registerDate(s.abschluss)), if (ab) LocalSignal.current.warn else null,
                        )
                    }
                }
            },
        )
    }
    return listOf(kopf, baldModell, fertigModell)
}

// ------------------------------------------------------------ Vehicle recalls and investigations

@Composable
internal fun VehicleRecallCard(state: AppState, symbol: String, firma: String, merker: SeitenMerker? = null) {
    val zustand = remembered<Fahrzeugrueckrufe.Ergebnis?>(merker, "reg/fahrzeuge") { null }
    LaunchedEffect(symbol, firma) {
        if (zustand.value == null) zustand.value = runCatching { state.register.fetchVehicleRecalls(firma) }.getOrNull()
    }
    val e = zustand.value
    val modelle = remember(e) { e?.takeIf { !it.leer }?.let { vehicleListModels(it) } }
    ModelOutput(merker, "fz-kopf", modelle?.get(0))
    ModelOutput(merker, "fz-rueck", modelle?.get(1))
    ModelOutput(merker, "fz-unter", modelle?.get(2))
}

private fun vehicleListModels(e: Fahrzeugrueckrufe.Ergebnis): List<ListenModell?> {
    val kopf = ListenModell(titel = "", gross = true, kern = null, zeilen = emptyList(), immerOffen = true, kopf = { SectionHeader(S.rgFahrzeugTitel) })
    val rueck = if (e.rueckrufe.isEmpty()) null else ListenModell(
        titel = S.rgRueckrufeTitel, gross = false, info = S.rgFahrzeugInfo,
        kern = KernZeile(listOf(KernTeil(S.rgRecallsCore(e.rueckrufe.size)), KernTeil(S.rgVehicles(Fmt.num(e.fahrzeuge.toDouble(), 0))))),
        zeilen = Fahrzeugrueckrufe.largestSegments(e.rueckrufe, e.rueckrufe.size).mapIndexed { zi, r ->
            ZeilenDaten("r-${r.nummer}") {
                WithDivider(zi > 0) {
                    RegisterRow(
                        Fahrzeugrueckrufe.recallPageUrl(r.nummer), r.thema.ifBlank { r.nummer },
                        unten = listOfNotNull(registerDate(r.tag), r.fahrzeuge.takeIf { it > 0 }?.let { S.rgVehicles(Fmt.num(it.toDouble(), 0)) }).joinToString("  "),
                    )
                }
            }
        },
    )
    val unter = if (e.untersuchungen.isEmpty()) null else ListenModell(
        titel = S.rgUntersuchungenTitel, gross = false, info = if (rueck == null) S.rgFahrzeugInfo else null,
        kern = KernZeile(listOf(KernTeil(S.rgProbesCore(e.untersuchungen.size)))),
        zeilen = e.untersuchungen.sortedByDescending { it.tag }.mapIndexed { zi, u ->
            ZeilenDaten("u-${u.nummer}") {
                WithDivider(zi > 0) { RegisterRow(Fahrzeugrueckrufe.investigationPageUrl(u.nummer), u.thema.ifBlank { u.nummer }, unten = S.rgProbeSince(u.art, registerDate(u.tag))) }
            }
        },
    )
    return listOf(kopf, rueck, unter)
}

// ------------------------------------------------------------ Product recalls

@Composable
internal fun ProductRecallCard(state: AppState, symbol: String, firma: String, merker: SeitenMerker? = null) {
    val zustand = remembered<List<Produktrueckrufe.Rueckruf>?>(merker, "reg/produkte") { null }
    LaunchedEffect(symbol, firma) {
        if (zustand.value == null) zustand.value = runCatching { state.register.derivativeProducts(firma) }.getOrNull()
    }
    val e = zustand.value
    val modell = remember(e) { e?.takeIf { it.isNotEmpty() }?.let { productRecallModel(it) } }
    ModelOutput(merker, "pr-liste", modell)
}

private fun productRecallModel(r: List<Produktrueckrufe.Rueckruf>) = ListenModell(
    titel = S.rgProdukteTitel, gross = true, info = S.rgProdukteInfo,
    kern = KernZeile(listOf(KernTeil(S.rgProductsCore(r.size)))),
    zeilen = r.mapIndexed { zi, x ->
        ZeilenDaten("p-${x.id}") {
            WithDivider(zi > 0) { RegisterRow(x.adresse, x.produkt, unten = listOf(registerDate(x.tag), x.gefahr).filter { it.isNotBlank() }.joinToString("  ")) }
        }
    },
)

// ------------------------------------------------------------ Consumer complaints (link only)

@Composable
internal fun ComplaintsCard(firma: String, merker: SeitenMerker? = null) {
    val adresse = remember(firma) { app.tryfolio.market.Verbraucherbeschwerden.addressFrom(firma) }
    val modell = remember(adresse) {
        adresse?.let { a ->
            ListenModell(
                titel = "", gross = true, kern = null, immerOffen = true,
                zeilen = listOf(ZeilenDaten("link") {
                    val uri = appLinks()
                    NavRow(S.rgBeschwerdenTitel) { runCatching { uri.openUri(a) } }
                }),
            )
        }
    }
    ModelOutput(merker, "bs-link", modell)
}

internal fun LazyListScope.registerSections(merker: SeitenMerker, studien: Boolean, fahrzeuge: Boolean, produkte: Boolean, beschwerden: Boolean = false) {
    if (beschwerden) listSection(merker, "bs-link")
    if (studien) {
        listSection(merker, "stu-kopf")
        listSection(merker, "stu-bald")
        listSection(merker, "stu-fertig")
    }
    if (fahrzeuge) {
        listSection(merker, "fz-kopf")
        listSection(merker, "fz-rueck")
        listSection(merker, "fz-unter")
    }
    if (produkte) listSection(merker, "pr-liste")
}
