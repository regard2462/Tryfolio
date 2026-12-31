package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.Katastrophen
import app.tryfolio.engine.KonfliktWiki
import app.tryfolio.engine.Konflikte
import app.tryfolio.engine.Kreditratings
import app.tryfolio.engine.LaenderFatf
import app.tryfolio.engine.LaenderPraemie
import app.tryfolio.engine.Laenderrisiken
import app.tryfolio.engine.Reisehinweise
import app.tryfolio.engine.Sanktionen
import app.tryfolio.engine.ZollUs
import app.tryfolio.engine.Wahlen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Konflikte084Texte
import app.tryfolio.i18n.LaenderIndizes084Texte
import app.tryfolio.i18n.S
import app.tryfolio.liveConflictWiki
import app.tryfolio.conflictLink
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

// Everything the section shows; parts arrive one after another, missing ones stay empty.
private data class Daten(
    val wgi: List<Pair<String, Laenderrisiken.Rang>> = emptyList(),
    val us: Int? = null,
    val aa: Reisehinweise.AaStand? = null,
    val liste: Sanktionen.Liste? = null,
    val os: Int? = null,
    val ratings: List<Kreditratings.Note> = emptyList(),
    val konflikte: Konflikte.Stand? = null,
    val wikiKonflikte: KonfliktWiki.Stand? = null,
    val karte: GlobusKarte? = null,
    val katastrophen: List<Katastrophen.Ereignis> = emptyList(),
    val wahl: Wahlen.Wahl? = null,
    val praemie: Pair<LaenderPraemie.Datei, LaenderPraemie.Eintrag>? = null,
    val fatf: Pair<LaenderFatf.Datei, LaenderFatf.Stufe>? = null,
    val zoll: Pair<ZollUs.Datei, ZollUs.Eintrag>? = null,
)

private fun inGerman() = I18n.locale.language == "de"

private fun historyDateText(d: Wahlen.Datum): String = when {
    d.monat == 0 -> d.jahr.toString()
    d.tag == 0 -> YearMonth.of(d.jahr, d.monat).format(DateTimeFormatter.ofPattern("MMMM yyyy", I18n.locale))
    else -> LocalDate.of(d.jahr, d.monat, d.tag).format(DateTimeFormatter.ofPattern(if (inGerman()) "dd.MM.yyyy" else "d MMM yyyy", I18n.locale))
}

// With year if it is not the current one ("Duerre: Orange (21.12.2025)")
private fun dayText(iso: String): String =
    runCatching {
        val d = LocalDate.parse(iso)
        val mitJahr = d.year != LocalDate.now().year
        d.format(DateTimeFormatter.ofPattern(if (inGerman()) (if (mitJahr) "dd.MM.yyyy" else "dd.MM.") else (if (mitJahr) "d MMM yyyy" else "d MMM"), I18n.locale))
    }.getOrDefault(iso)

private fun valueWithYear(wert: String, jahr: Int?) = if (jahr == null) wert else "$wert ($jahr)"

// Risks section in the country sheet: governance as bars, conflicts, credit ratings, travel advice and sanctions;
// natural disasters and elections expandable. Each source loads on its own, the rows appear bit by bit. The
// structural notes are in the "Strukturelle Probleme" (structural problems) section (LaenderStrukturen.kt).
@Composable
internal fun CountryRisks(state: AppState, land: GlobusLand) {
    var d by rememberSheetState("risiken.daten") { Daten() }
    var geholt by rememberSheetState("risiken.geholt") { false }
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    val uri = appLinks()

    LaunchedEffect(land) {
        // [Jank] What was already fetched stays when scrolling back: no clearing, no second fetch
        if (geholt) return@LaunchedEffect
        val heute = LocalDate.now()
        coroutineScope {
            launch {
                val r = rethrowCancellation {
                    val reihen = state.worldBankMany(Laenderrisiken.WGI.map { Laenderrisiken.wgiId(it) }, quelle = 3)
                    Laenderrisiken.WGI.mapNotNull { k ->
                        reihen[Laenderrisiken.wgiId(k)]?.let { Laenderrisiken.percentileOf(it, land.a3) }?.let { k to it }
                    }
                }.getOrNull()
                if (!r.isNullOrEmpty()) d = d.copy(wgi = r)
            }
            launch {
                val gefunden = rethrowCancellation {
                    withContext(Dispatchers.Default) {
                        LaenderPraemie.readFrom(app.tryfolio.market.Daten.text(LaenderPraemie.DATEI))?.let { f -> LaenderPraemie.forItem(f, land.a3)?.let { f to it } }
                    }
                }.getOrNull()
                if (gefunden != null) d = d.copy(praemie = gefunden)
            }
            launch {
                val gelistet = rethrowCancellation {
                    withContext(Dispatchers.Default) {
                        LaenderFatf.readFrom(app.tryfolio.market.Daten.text(LaenderFatf.DATEI))?.let { f -> LaenderFatf.forItem(f, land.a3)?.let { f to it } }
                    }
                }.getOrNull()
                if (gelistet != null) d = d.copy(fatf = gelistet)
            }
            launch {
                val gefunden = rethrowCancellation {
                    withContext(Dispatchers.Default) {
                        ZollUs.readFrom(app.tryfolio.market.Daten.text(ZollUs.DATEI))?.let { f -> ZollUs.forItem(f, land.a3)?.let { f to it } }
                    }
                }.getOrNull()
                if (gefunden != null) d = d.copy(zoll = gefunden)
            }
            launch { rethrowCancellation { state.usTravelAdvice()?.let { Reisehinweise.usAdvisoryLevel(it, land) } }.getOrNull()?.let { d = d.copy(us = it) } }
            launch { rethrowCancellation { state.aaTravelAdvice() }.getOrNull()?.let { d = d.copy(aa = it) } }
            launch { rethrowCancellation { state.sanctionsList() }.getOrNull()?.let { d = d.copy(liste = it) } }
            launch { rethrowCancellation { state.openSanctionsData()?.laender?.get(land.a2) }.getOrNull()?.let { d = d.copy(os = it) } }
            launch { rethrowCancellation { state.creditRatingsData()?.let { Kreditratings.forItem(it, land) } }.getOrNull()?.let { d = d.copy(ratings = it) } }
            launch {
                val karte = rethrowCancellation { state.globeMap() }.getOrNull()
                rethrowCancellation { state.conflictState() }.getOrNull()?.let { d = d.copy(konflikte = it, karte = karte) }
            }
            launch { rethrowCancellation { state.liveConflictWiki(inGerman()) }.getOrNull()?.let { d = d.copy(wikiKonflikte = it) } }
            launch { rethrowCancellation { state.disasterData()?.let { Katastrophen.forItem(it, land.a3, heute) } }.getOrNull()?.let { d = d.copy(katastrophen = it) } }
            launch { rethrowCancellation { state.electionData()?.let { Wahlen.forItem(it, land, heute) } }.getOrNull()?.let { d = d.copy(wahl = it) } }
        }
        geholt = true
    }

    val zeile: @Composable (String, String, String) -> Unit = { label, wert, text -> LbRow(label, wert) { info = label to text } }
    val deutsch = inGerman()
    val signal = LocalSignal.current
    val quellen = ArrayList<Pair<String, String>>()

    CountrySection(S.globusRisiken, "risiken") {
        if (d.wgi.isNotEmpty()) {
            LbSubHeader(S.rkRegierung)
            BalkenListe(d.wgi.map { (k, r) ->
                BalkenZeile(S.rkWgiName(k), r.perzentil / 100f, valueWithYear(r.perzentil.toString(), r.jahr), lerp(signal.down, signal.up, r.perzentil / 100f)) { info = S.rkWgiName(k) to S.rkWgiInfo(k) }
            })
            LbNote(S.lbWgiHinweis)
            quellen += LaenderQuellen.wgi()
        }

        // [Jank] Each of the ten-plus partial loads rebuilds the section: do not recompute the filtered data every time
        val konflikte = remember(d.konflikte, land) { d.konflikte?.let { Konflikte.forItem(it, land) }.orEmpty() }
        if (konflikte.isNotEmpty()) {
            val jahr = d.konflikte?.jahr ?: 0
            LbSubHeader(S.rkKonflikte)
            val linkScope = androidx.compose.runtime.rememberCoroutineScope()
            for (k in konflikte) {
                val schluessel = k.seiteA + "|" + k.seiteB
                Column(Modifier.fillMaxWidth()) {
                    LbParagraph(
                        S.lbConflictLine(k.stufe, Konflikte.displayConflictSide(k.seiteA, d.karte, deutsch), Konflikte.displayConflictSide(k.seiteB, d.karte, deutsch)),
                        onClick = { info = S.rkConflictKind(k.stufe) to S.rkConflictInfo(k.stufe, jahr) },
                    )
                    Text(
                        Konflikte084Texte.t("link.artikel"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable(role = Role.Button) { linkScope.launch { runCatching { uri.openUri(state.conflictLink(schluessel, deutsch)) } } }
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 8.dp),
                    )
                }
            }
            quellen += LaenderQuellen.ucdp()
        }
        val wikiStand = d.wikiKonflikte
        val wikiExtra = remember(wikiStand, d.konflikte, d.karte, land) {
            wikiStand?.let { KonfliktWiki.conflictsForCountry(KonfliktWiki.reconcile(it.eintraege, d.konflikte, d.karte), land) }.orEmpty()
        }
        if (wikiExtra.isNotEmpty() && wikiStand != null) {
            MoreConflictsCard(wikiExtra, wikiStand.listeUrl, state = state)
            quellen += LaenderQuellen.wikipediaOf(wikiStand.listeUrl)
        }

        if (d.ratings.isNotEmpty()) {
            LbSubHeader(S.rkRatings)
            val grenze = LocalDate.now().year - 1
            for (n in d.ratings) {
                val wert = listOf(n.note, S.rkOutlook(n.ausblick)).filter { it.isNotEmpty() }.joinToString(", ")
                zeile(n.agentur, valueWithYear(wert, n.jahr.takeIf { it in 1 until grenze }), S.rkRatingInfo)
            }
            quellen += LaenderQuellen.wikipediaOf("https://en.wikipedia.org/wiki/List_of_countries_by_credit_rating")
        }

        d.praemie?.let { (datei, p) ->
            val monat = Fmt.monthYear(YearMonth.of(LaenderPraemie.referenceYear(datei), LaenderPraemie.referenceMonth(datei)))
            val zusatz = if (p.geschaetzt) LaenderIndizes084Texte.t("praemie.geschaetzt.info") else ""
            fun valueFor(x: Double) = if (p.geschaetzt) LaenderIndizes084Texte.t("praemie.geschaetzt", Fmt.pct(x, 2)) else Fmt.pct(x, 2)
            LbSubHeader(LaenderIndizes084Texte.t("praemie.kopf"))
            val farbe = when { p.laenderPraemie >= 10.0 -> signal.down; p.laenderPraemie >= 4.0 -> signal.warn; else -> null }
            LbRow(LaenderIndizes084Texte.t("praemie.laender"), valueFor(p.laenderPraemie), farbe) {
                info = LaenderIndizes084Texte.t("praemie.laender") to (LaenderIndizes084Texte.t("praemie.laender.info", monat) + zusatz)
            }
            LbRow(LaenderIndizes084Texte.t("praemie.erp"), valueFor(p.aktienPraemie)) {
                info = LaenderIndizes084Texte.t("praemie.erp") to (LaenderIndizes084Texte.t("praemie.erp.info", Fmt.pct(datei.reife, 2), monat) + zusatz)
            }
            quellen += LaenderQuellen.damodaran()
        }

        val aaWert = when {
            d.aa?.warnung?.contains(land.a2) == true -> S.rkAaWarnung
            d.aa?.teilwarnung?.contains(land.a2) == true -> S.rkAaTeil
            else -> S.rkAaLink
        }
        if (d.us != null || land.a2 != "DE") LbSubHeader(S.rkReise)
        d.us?.let { zeile(S.rkUsLabel, S.rkUsLevel(it), S.rkUsInfo); quellen += LaenderQuellen.usTravel() }
        // The Federal Foreign Office opens in the app's view (AppLinks), without an info sheet; warning level only if the interface delivers it.
        // For Germany itself there is no travel and security advice.
        if (land.a2 != "DE") { LbRow(S.rkAaLabel, aaWert) { runCatching { uri.openUri(Reisehinweise.AA_SEITE) } }; quellen += LaenderQuellen.germanForeignOffice() }

        val eu = d.liste?.eu?.get(land.a2).orEmpty()
        val us = d.liste?.us?.get(land.a2).orEmpty()
        if (eu.isNotEmpty() || us.isNotEmpty() || d.os != null || d.zoll != null) {
            LbSubHeader(S.rkSanktionen)
            val stand = d.liste?.stand.orEmpty()
            if (eu.isNotEmpty()) {
                val namen = eu.map { if (deutsch) it.de else it.en }
                zeile(S.rkEuLabel, S.rkRegimeCount(eu.size), S.rkEuInfo(namen, stand))
                quellen += LaenderQuellen.euSanctions()
            }
            if (us.isNotEmpty()) { zeile(S.rkUsProgrammLabel, S.rkProgramCount(us.size), S.rkUsProgramInfo(us, stand)); quellen += LaenderQuellen.ofac() }
            d.os?.let { zeile(S.rkOsLabel, Fmt.num(it.toDouble(), 0), S.rkOsInfo); quellen += LaenderQuellen.openSanctions() }
            d.zoll?.let { (datei, z) ->
                fun monthOf(minus: Int) = Fmt.monthYear(YearMonth.of(ZollUs.referenceYear(datei), ZollUs.referenceMonth(datei)).minusMonths(minus.toLong()))
                val farbe = when { z.jetzt >= 20.0 -> signal.down; z.jetzt >= 10.0 -> signal.warn; else -> null }
                LbRow(LaenderIndizes084Texte.t("zoll.label"), Fmt.pct(z.jetzt, 1), farbe) {
                    info = LaenderIndizes084Texte.t("zoll.label") to LaenderIndizes084Texte.t(
                        "zoll.info", monthOf(ZollUs.MONATE - 1), monthOf(0), Fmt.pct(z.davor, 1), Fmt.pct(datei.alle.jetzt, 1),
                    )
                }
                quellen += LaenderQuellen.etrx()
            }
        }

        // Only countries on the FATF grey or black list get a row
        d.fatf?.let { (datei, stufe) ->
            val tag = runCatching {
                java.time.LocalDate.parse(datei.stand).format(DateTimeFormatter.ofPattern(if (deutsch) "dd.MM.yyyy" else "d MMM yyyy", I18n.locale))
            }.getOrDefault(datei.stand)
            val monat = runCatching { Fmt.monthYear(YearMonth.from(java.time.LocalDate.parse(datei.stand))) }.getOrDefault(datei.stand)
            LbSubHeader(LaenderIndizes084Texte.t("fatf.kopf"))
            LbRow(
                LaenderIndizes084Texte.t("fatf.label"), LaenderIndizes084Texte.t("fatf." + stufe.name),
                if (stufe == LaenderFatf.Stufe.GRAU) signal.warn else signal.down,
            ) { info = LaenderIndizes084Texte.t("fatf.label") to (LaenderIndizes084Texte.t("fatf." + stufe.name + ".info", tag) + "\n\n" + LaenderIndizes084Texte.t("fatf.hinweis")) }
            quellen += LaenderIndizes084Texte.t("quelle.fatf", monat) to datei.url
        }

        val weitere = d.katastrophen.isNotEmpty() || d.wahl != null
        if (d.katastrophen.isNotEmpty()) quellen += LaenderQuellen.gdacs()
        if (d.wahl != null) quellen += LaenderQuellen.wikipediaOf("https://en.wikipedia.org/wiki/List_of_next_general_elections")
        if (weitere) CountrySection(S.lbRisikoWeitere, "risiken-weitere", startOffen = false, tief = true) {
            if (d.katastrophen.isNotEmpty()) {
                LbSubHeader(S.rkKatastrophen)
                var alleKat by rememberSheetState("risiken.alleKat") { false }
                for (e in if (alleKat) d.katastrophen else d.katastrophen.take(5)) zeile(S.rkDisasterKind(e.typ), S.rkDisasterLevel(e.rot, dayText(e.von)), S.rkKatInfo)
                if (d.katastrophen.size > 5) ListArrow(alleKat, label = if (alleKat) S.less else S.bbAll(d.katastrophen.size)) { alleKat = !alleKat }
            }
            d.wahl?.let { w ->
                // The parliamentary election is already in the political system section: there only one date, here the election of the head of state
                val politikHatWahl = PolitikLader.storedValue()?.let { app.tryfolio.engine.LaenderPolitik.forItem(it, land)?.wahl } != null
                val pw = w.parlament
                val rw = w.praesident
                val gleich = pw != null && rw != null && pw.jahr == rw.jahr && pw.monat == rw.monat && pw.tag == rw.tag
                val p = if (politikHatWahl) null else pw
                val r = if (politikHatWahl && gleich) null else rw
                if (p != null || r != null) LbSubHeader(S.rkWahlen)
                if (p != null && r != null && p.jahr == r.jahr && p.monat == r.monat && p.tag == r.tag) zeile(S.rkWahlBeide, historyDateText(p), S.rkWahlInfo)
                else {
                    p?.let { zeile(S.rkWahlParlament, historyDateText(it), S.rkWahlInfo) }
                    r?.let { zeile(S.rkWahlPraesident, historyDateText(it), S.rkWahlInfo) }
                }
            }
        }
        SourceBar(quellen.distinctBy { it.first })
    }

    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
}
