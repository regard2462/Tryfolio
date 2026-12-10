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
import app.tryfolio.konfliktWikiLive
import app.tryfolio.konfliktLink
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

// Alles, was der Abschnitt zeigt; Teile kommen nacheinander an, fehlende bleiben leer.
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

private fun deutsch() = I18n.locale.language == "de"

private fun datumText(d: Wahlen.Datum): String = when {
    d.monat == 0 -> d.jahr.toString()
    d.tag == 0 -> YearMonth.of(d.jahr, d.monat).format(DateTimeFormatter.ofPattern("MMMM yyyy", I18n.locale))
    else -> LocalDate.of(d.jahr, d.monat, d.tag).format(DateTimeFormatter.ofPattern(if (deutsch()) "dd.MM.yyyy" else "d MMM yyyy", I18n.locale))
}

// Mit Jahr, wenn es nicht das laufende ist ("Duerre: Orange (21.12.2025)")
private fun tagText(iso: String): String =
    runCatching {
        val d = LocalDate.parse(iso)
        val mitJahr = d.year != LocalDate.now().year
        d.format(DateTimeFormatter.ofPattern(if (deutsch()) (if (mitJahr) "dd.MM.yyyy" else "dd.MM.") else (if (mitJahr) "d MMM yyyy" else "d MMM"), I18n.locale))
    }.getOrDefault(iso)

private fun mitJahr(wert: String, jahr: Int?) = if (jahr == null) wert else "$wert ($jahr)"

// Abschnitt Risiken im Laenderblatt: Regierungsfuehrung als Balken, Konflikte, Kreditratings, Reisehinweise und Sanktionen;
// Naturkatastrophen und Wahlen aufklappbar. Jede Quelle laedt fuer sich, die Zeilen erscheinen nach und nach. Die
// strukturellen Hinweise stehen im Abschnitt "Strukturelle Probleme" (LaenderStrukturen.kt).
@Composable
internal fun LaenderRisiken(state: AppState, land: GlobusLand) {
    var d by rememberBlatt("risiken.daten") { Daten() }
    var geholt by rememberBlatt("risiken.geholt") { false }
    var info by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    val uri = appLinks()

    LaunchedEffect(land) {
        // [Ruckeln] Schon Geholtes bleibt beim Zurueckrollen stehen: kein Leeren, kein zweiter Abruf
        if (geholt) return@LaunchedEffect
        val heute = LocalDate.now()
        coroutineScope {
            launch {
                val r = ohneAbbruch {
                    val reihen = state.weltbankViele(Laenderrisiken.WGI.map { Laenderrisiken.wgiKennung(it) }, quelle = 3)
                    Laenderrisiken.WGI.mapNotNull { k ->
                        reihen[Laenderrisiken.wgiKennung(k)]?.let { Laenderrisiken.perzentil(it, land.a3) }?.let { k to it }
                    }
                }.getOrNull()
                if (!r.isNullOrEmpty()) d = d.copy(wgi = r)
            }
            launch {
                val gefunden = ohneAbbruch {
                    withContext(Dispatchers.Default) {
                        LaenderPraemie.lesen(app.tryfolio.market.Daten.text(LaenderPraemie.DATEI))?.let { f -> LaenderPraemie.fuer(f, land.a3)?.let { f to it } }
                    }
                }.getOrNull()
                if (gefunden != null) d = d.copy(praemie = gefunden)
            }
            launch {
                val gelistet = ohneAbbruch {
                    withContext(Dispatchers.Default) {
                        LaenderFatf.lesen(app.tryfolio.market.Daten.text(LaenderFatf.DATEI))?.let { f -> LaenderFatf.fuer(f, land.a3)?.let { f to it } }
                    }
                }.getOrNull()
                if (gelistet != null) d = d.copy(fatf = gelistet)
            }
            launch {
                val gefunden = ohneAbbruch {
                    withContext(Dispatchers.Default) {
                        ZollUs.lesen(app.tryfolio.market.Daten.text(ZollUs.DATEI))?.let { f -> ZollUs.fuer(f, land.a3)?.let { f to it } }
                    }
                }.getOrNull()
                if (gefunden != null) d = d.copy(zoll = gefunden)
            }
            launch { ohneAbbruch { state.risikoUs()?.let { Reisehinweise.usStufe(it, land) } }.getOrNull()?.let { d = d.copy(us = it) } }
            launch { ohneAbbruch { state.risikoAa() }.getOrNull()?.let { d = d.copy(aa = it) } }
            launch { ohneAbbruch { state.risikoSanktionenListe() }.getOrNull()?.let { d = d.copy(liste = it) } }
            launch { ohneAbbruch { state.risikoOpenSanctions()?.laender?.get(land.a2) }.getOrNull()?.let { d = d.copy(os = it) } }
            launch { ohneAbbruch { state.risikoRatings()?.let { Kreditratings.fuer(it, land) } }.getOrNull()?.let { d = d.copy(ratings = it) } }
            launch {
                val karte = ohneAbbruch { state.globusKarte() }.getOrNull()
                ohneAbbruch { state.risikoKonflikte() }.getOrNull()?.let { d = d.copy(konflikte = it, karte = karte) }
            }
            launch { ohneAbbruch { state.konfliktWikiLive(deutsch()) }.getOrNull()?.let { d = d.copy(wikiKonflikte = it) } }
            launch { ohneAbbruch { state.risikoKatastrophen()?.let { Katastrophen.fuer(it, land.a3, heute) } }.getOrNull()?.let { d = d.copy(katastrophen = it) } }
            launch { ohneAbbruch { state.risikoWahlen()?.let { Wahlen.fuer(it, land, heute) } }.getOrNull()?.let { d = d.copy(wahl = it) } }
        }
        geholt = true
    }

    val zeile: @Composable (String, String, String) -> Unit = { label, wert, text -> LbZeile(label, wert) { info = label to text } }
    val deutsch = deutsch()
    val signal = LocalSignal.current
    val quellen = ArrayList<Pair<String, String>>()

    LaenderAbschnitt(S.globusRisiken, "risiken") {
        if (d.wgi.isNotEmpty()) {
            LbUnterkopf(S.rkRegierung)
            BalkenListe(d.wgi.map { (k, r) ->
                BalkenZeile(S.rkWgiName(k), r.perzentil / 100f, mitJahr(r.perzentil.toString(), r.jahr), lerp(signal.down, signal.up, r.perzentil / 100f)) { info = S.rkWgiName(k) to S.rkWgiInfo(k) }
            })
            LbHinweis(S.lbWgiHinweis)
            quellen += LaenderQuellen.wgi()
        }

        // [Ruckeln] Jede der gut zehn Teilladungen baut den Abschnitt neu auf: Gefiltertes nicht jedes Mal neu rechnen
        val konflikte = remember(d.konflikte, land) { d.konflikte?.let { Konflikte.fuer(it, land) }.orEmpty() }
        if (konflikte.isNotEmpty()) {
            val jahr = d.konflikte?.jahr ?: 0
            LbUnterkopf(S.rkKonflikte)
            val linkScope = androidx.compose.runtime.rememberCoroutineScope()
            for (k in konflikte) {
                val schluessel = k.seiteA + "|" + k.seiteB
                Column(Modifier.fillMaxWidth()) {
                    LbAbsatz(
                        S.lbKonfliktZeile(k.stufe, Konflikte.seiteAnzeige(k.seiteA, d.karte, deutsch), Konflikte.seiteAnzeige(k.seiteB, d.karte, deutsch)),
                        onClick = { info = S.rkKonfliktArt(k.stufe) to S.rkKonfliktInfo(k.stufe, jahr) },
                    )
                    Text(
                        Konflikte084Texte.t("link.artikel"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable(role = Role.Button) { linkScope.launch { runCatching { uri.openUri(state.konfliktLink(schluessel, deutsch)) } } }
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 8.dp),
                    )
                }
            }
            quellen += LaenderQuellen.ucdp()
        }
        val wikiStand = d.wikiKonflikte
        val wikiExtra = remember(wikiStand, d.konflikte, d.karte, land) {
            wikiStand?.let { KonfliktWiki.fuerLand(KonfliktWiki.abgleichen(it.eintraege, d.konflikte, d.karte), land) }.orEmpty()
        }
        if (wikiExtra.isNotEmpty() && wikiStand != null) {
            WeitereKonflikteKarte(wikiExtra, wikiStand.listeUrl, state = state)
            quellen += LaenderQuellen.wikipedia(wikiStand.listeUrl)
        }

        if (d.ratings.isNotEmpty()) {
            LbUnterkopf(S.rkRatings)
            val grenze = LocalDate.now().year - 1
            for (n in d.ratings) {
                val wert = listOf(n.note, S.rkAusblick(n.ausblick)).filter { it.isNotEmpty() }.joinToString(", ")
                zeile(n.agentur, mitJahr(wert, n.jahr.takeIf { it in 1 until grenze }), S.rkRatingInfo)
            }
            quellen += LaenderQuellen.wikipedia("https://en.wikipedia.org/wiki/List_of_countries_by_credit_rating")
        }

        d.praemie?.let { (datei, p) ->
            val monat = Fmt.monthYear(YearMonth.of(LaenderPraemie.bezugJahr(datei), LaenderPraemie.bezugMonat(datei)))
            val zusatz = if (p.geschaetzt) LaenderIndizes084Texte.t("praemie.geschaetzt.info") else ""
            fun wert(x: Double) = if (p.geschaetzt) LaenderIndizes084Texte.t("praemie.geschaetzt", Fmt.pct(x, 2)) else Fmt.pct(x, 2)
            LbUnterkopf(LaenderIndizes084Texte.t("praemie.kopf"))
            val farbe = when { p.laenderPraemie >= 10.0 -> signal.down; p.laenderPraemie >= 4.0 -> signal.warn; else -> null }
            LbZeile(LaenderIndizes084Texte.t("praemie.laender"), wert(p.laenderPraemie), farbe) {
                info = LaenderIndizes084Texte.t("praemie.laender") to (LaenderIndizes084Texte.t("praemie.laender.info", monat) + zusatz)
            }
            LbZeile(LaenderIndizes084Texte.t("praemie.erp"), wert(p.aktienPraemie)) {
                info = LaenderIndizes084Texte.t("praemie.erp") to (LaenderIndizes084Texte.t("praemie.erp.info", Fmt.pct(datei.reife, 2), monat) + zusatz)
            }
            quellen += LaenderQuellen.damodaran()
        }

        val aaWert = when {
            d.aa?.warnung?.contains(land.a2) == true -> S.rkAaWarnung
            d.aa?.teilwarnung?.contains(land.a2) == true -> S.rkAaTeil
            else -> S.rkAaLink
        }
        if (d.us != null || land.a2 != "DE") LbUnterkopf(S.rkReise)
        d.us?.let { zeile(S.rkUsLabel, S.rkUsStufe(it), S.rkUsInfo); quellen += LaenderQuellen.usReise() }
        // Das Auswaertige Amt oeffnet in der Ansicht der App (AppLinks), ohne Info-Blatt; Warnstufe nur, wenn die Schnittstelle sie liefert.
        // Fuer Deutschland selbst gibt es keine Reise- und Sicherheitshinweise.
        if (land.a2 != "DE") { LbZeile(S.rkAaLabel, aaWert) { runCatching { uri.openUri(Reisehinweise.AA_SEITE) } }; quellen += LaenderQuellen.auswaertiges() }

        val eu = d.liste?.eu?.get(land.a2).orEmpty()
        val us = d.liste?.us?.get(land.a2).orEmpty()
        if (eu.isNotEmpty() || us.isNotEmpty() || d.os != null || d.zoll != null) {
            LbUnterkopf(S.rkSanktionen)
            val stand = d.liste?.stand.orEmpty()
            if (eu.isNotEmpty()) {
                val namen = eu.map { if (deutsch) it.de else it.en }
                zeile(S.rkEuLabel, S.rkRegimeAnzahl(eu.size), S.rkEuInfo(namen, stand))
                quellen += LaenderQuellen.euSanktionen()
            }
            if (us.isNotEmpty()) { zeile(S.rkUsProgrammLabel, S.rkProgrammeAnzahl(us.size), S.rkUsProgrammInfo(us, stand)); quellen += LaenderQuellen.ofac() }
            d.os?.let { zeile(S.rkOsLabel, Fmt.num(it.toDouble(), 0), S.rkOsInfo); quellen += LaenderQuellen.openSanctions() }
            d.zoll?.let { (datei, z) ->
                fun monat(minus: Int) = Fmt.monthYear(YearMonth.of(ZollUs.bezugJahr(datei), ZollUs.bezugMonat(datei)).minusMonths(minus.toLong()))
                val farbe = when { z.jetzt >= 20.0 -> signal.down; z.jetzt >= 10.0 -> signal.warn; else -> null }
                LbZeile(LaenderIndizes084Texte.t("zoll.label"), Fmt.pct(z.jetzt, 1), farbe) {
                    info = LaenderIndizes084Texte.t("zoll.label") to LaenderIndizes084Texte.t(
                        "zoll.info", monat(ZollUs.MONATE - 1), monat(0), Fmt.pct(z.davor, 1), Fmt.pct(datei.alle.jetzt, 1),
                    )
                }
                quellen += LaenderQuellen.etrx()
            }
        }

        // Nur Laender auf der grauen oder schwarzen Liste der FATF bekommen eine Zeile
        d.fatf?.let { (datei, stufe) ->
            val tag = runCatching {
                java.time.LocalDate.parse(datei.stand).format(DateTimeFormatter.ofPattern(if (deutsch) "dd.MM.yyyy" else "d MMM yyyy", I18n.locale))
            }.getOrDefault(datei.stand)
            val monat = runCatching { Fmt.monthYear(YearMonth.from(java.time.LocalDate.parse(datei.stand))) }.getOrDefault(datei.stand)
            LbUnterkopf(LaenderIndizes084Texte.t("fatf.kopf"))
            LbZeile(
                LaenderIndizes084Texte.t("fatf.label"), LaenderIndizes084Texte.t("fatf." + stufe.name),
                if (stufe == LaenderFatf.Stufe.GRAU) signal.warn else signal.down,
            ) { info = LaenderIndizes084Texte.t("fatf.label") to (LaenderIndizes084Texte.t("fatf." + stufe.name + ".info", tag) + "\n\n" + LaenderIndizes084Texte.t("fatf.hinweis")) }
            quellen += LaenderIndizes084Texte.t("quelle.fatf", monat) to datei.url
        }

        val weitere = d.katastrophen.isNotEmpty() || d.wahl != null
        if (d.katastrophen.isNotEmpty()) quellen += LaenderQuellen.gdacs()
        if (d.wahl != null) quellen += LaenderQuellen.wikipedia("https://en.wikipedia.org/wiki/List_of_next_general_elections")
        if (weitere) LaenderAbschnitt(S.lbRisikoWeitere, "risiken-weitere", startOffen = false, tief = true) {
            if (d.katastrophen.isNotEmpty()) {
                LbUnterkopf(S.rkKatastrophen)
                var alleKat by rememberBlatt("risiken.alleKat") { false }
                for (e in if (alleKat) d.katastrophen else d.katastrophen.take(5)) zeile(S.rkKatArt(e.typ), S.rkKatStufe(e.rot, tagText(e.von)), S.rkKatInfo)
                if (d.katastrophen.size > 5) ListenPfeil(alleKat, label = if (alleKat) S.less else S.bbAlle(d.katastrophen.size)) { alleKat = !alleKat }
            }
            d.wahl?.let { w ->
                // Die Parlamentswahl steht schon im Politischen System: dort nur ein Termin, hier die Wahl des Staatsoberhaupts
                val politikHatWahl = PolitikLader.gespeichert()?.let { app.tryfolio.engine.LaenderPolitik.fuer(it, land)?.wahl } != null
                val pw = w.parlament
                val rw = w.praesident
                val gleich = pw != null && rw != null && pw.jahr == rw.jahr && pw.monat == rw.monat && pw.tag == rw.tag
                val p = if (politikHatWahl) null else pw
                val r = if (politikHatWahl && gleich) null else rw
                if (p != null || r != null) LbUnterkopf(S.rkWahlen)
                if (p != null && r != null && p.jahr == r.jahr && p.monat == r.monat && p.tag == r.tag) zeile(S.rkWahlBeide, datumText(p), S.rkWahlInfo)
                else {
                    p?.let { zeile(S.rkWahlParlament, datumText(it), S.rkWahlInfo) }
                    r?.let { zeile(S.rkWahlPraesident, datumText(it), S.rkWahlInfo) }
                }
            }
        }
        QuellenLeiste(quellen.distinctBy { it.first })
    }

    info?.let { (titel, text) -> MarktInfoBlatt(titel, text) { info = null } }
}
