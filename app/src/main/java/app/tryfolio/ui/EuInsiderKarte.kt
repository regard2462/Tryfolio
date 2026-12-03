package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.InsiderBetraege
import app.tryfolio.engine.ListenKern
import app.tryfolio.i18n.S
import app.tryfolio.market.EuInsider
import app.tryfolio.market.InsiderWelt
import app.tryfolio.market.Investegate
import app.tryfolio.market.NasdaqNordic
import app.tryfolio.market.Politik
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

// Insidergeschaefte einer Aktie aus den Registern weiterer Laender (Schweden, Frankreich, Niederlande, Grossbritannien,
// Schweiz, Indien, Hongkong, Australien, Nordeuropa, Baltikum, Tschechien, Luxemburg, Italien, Zypern und Ungarn):
// Insider-Trend und die letzten Geschaefte. Europa und die Schweiz kommen aus den Landesstaenden, die uebrigen Laender
// werden je Aktie geholt (Australien und Indien nur ueber Import, Hongkong nur als Link). Bei kanadischen Aktien steht
// nur ein Link zu SEDI. Grossbritannien ueber Investegate und Nordeuropa/Baltikum ueber Nasdaq Nordic.
@Composable
// zeile: Die Karte steht im Blatt hinter einer 90-Tage-Zeile und zeigt deren Trend zuerst.
internal fun EuInsiderKarte(
    state: AppState, symbol: String, isin: String, name: String = "", merker: SeitenMerker? = null, zeile: Boolean = false, onCluster: (() -> Unit)? = null,
) {
    val alle by state.euInsider.collectAsStateWithLifecycle()
    val welt by state.weltInsider.collectAsStateWithLifecycle()
    // Seit 5.91 auch Sri Lanka, Oman und importierte Laender (ueber Endung oder ISIN)
    val boerse = remember(symbol, isin) { InsiderWelt.ort(symbol, isin) }
    // Bis zum Ende dieses Ladens steht der Platzhalter; danach der Inhalt oder, ohne Geschaefte, wirklich nichts
    var geladen by gemerkt<Boolean>(merker, "eu/$symbol/$isin/geladen") { false }
    LaunchedEffect(symbol, isin) {
        // Schon geladen (Merker der Seite): beim Zurueckscrollen nichts neu holen
        if (geladen) return@LaunchedEffect
        try {
            if (boerse != null) {
                runCatching { state.weltLaden(symbol, isin) }
                return@LaunchedEffect
            }
            if (isin.length != 12) return@LaunchedEffect
            // Selbst importierte MAR-Formulare (seit 5.91) liegen im Land der ISIN
            isin.take(2).uppercase().takeIf { it !in EuInsider.LAENDER }?.let { runCatching { state.euLaden(it, netz = false) } }
            // Nur das Register des Landes der ISIN nachladen; ohne bekanntes Land alle ohne Netz pruefen (weniger Flow-Updates)
            // Sitzstaat zuerst (InsiderBehoerde): auch bei ISIN eines Registerorts oder Hinterlegungsschein
            val land0 = EuInsider.landFuerIsin(isin)
                ?: app.tryfolio.market.InsiderBehoerde.sitzland(symbol, isin, app.tryfolio.market.Catalog.landVon(symbol), app.tryfolio.market.Gleif.land(isin))
                    ?.takeIf { it in EuInsider.LAENDER || it == "GB" }
            for (land in listOfNotNull(land0).ifEmpty { EuInsider.LAENDER }) {
                val d = runCatching { state.euLaden(land, netz = false) }.getOrNull() ?: continue
                if (land0 == land || d.geschaefte.any { it.isin == isin }) runCatching { state.euLaden(land) }
            }
        } finally {
            // Beim Schlüsselwechsel abgebrochene Aufrufe duerfen das neue Flag nicht vorzeitig setzen
            if (isActive) geladen = true
        }
    }
    // Boersen, deren Meldungen sich nur im Browser ansehen lassen (5.92)
    val nurBrowser = remember(symbol, isin) { InsiderWelt.nurBrowser(symbol, isin) }
    // Land und Geschaefte: je Aktie geholt oder aus einem Register, das die Aktie fuehrt (bei mehreren das mit den
    // meisten). Ausserhalb des Hauptthreads gerechnet, weil das Zaehlen ueber alle Laender geht (5.93); Symbol und ISIN
    // im Ergebnis verhindern beim Wechsel kurz Daten des vorherigen Werts, bereit markiert das Ende der Rechnung
    // Letztes Ergebnis aus dem Merker: beim Zurueckscrollen steht die Karte sofort, die Rechnung laeuft dahinter
    val ergMerker = gemerkt(merker, "eu/$symbol/$isin/erg") { EuErgebnis("", "", emptyList(), symbol, isin) }
    val erg by produceState(ergMerker.value, alle, welt, symbol, isin) {
        value = withContext(Dispatchers.Default) {
            val r = welt[symbol]?.let { (l, liste) -> Triple(l, "", liste.sortedByDescending { it.d }) }
                ?: alle.values.filter { isin.isNotEmpty() }.maxByOrNull { l -> l.geschaefte.count { it.isin == isin } }
                    ?.let { l -> Triple(l.land, l.stand, l.geschaefte.filter { it.isin == isin }) }
                ?: Triple("", "", emptyList())
            EuErgebnis(r.first, r.second, r.third, symbol, isin, bereit = true)
        }
        ergMerker.value = value
    }
    val gueltig = erg.symbol == symbol && erg.isin == isin && erg.bereit
    val (land, stand, eigen) = if (gueltig) erg else EuErgebnis("", "", emptyList(), symbol, isin)
    // Bis zum Ende des Ladens und der Rechnung steht nichts; danach Inhalt oder, ohne Geschaefte, wirklich nichts
    val geld = rememberInsiderGeld(state)
    val links = appLinks()
    val landDaten = alle[land]
    val modell = remember(gueltig, geladen, symbol, isin, land, eigen, landDaten, welt, nurBrowser, geld, boerse, zeile) {
        if (!geladen || !gueltig) return@remember null
        fun sonder(inhalt: @Composable () -> Unit) = ListenModell("", false, null, emptyList(), kopf = inhalt)
        // Kanada: Stand aus den SEDI-Wochenberichten; steht die Aktie nicht darin, bleibt der Link zu SEDI
        if (boerse?.first == "CA" && welt[symbol]?.second.isNullOrEmpty()) return@remember sonder { SediHinweis() }
        if (eigen.isEmpty()) {
            // 5.95: Grossbritannien ueber Investegate, Nordeuropa und Baltikum ueber Nasdaq Nordic, Ungarn als Links (MNB)
            if (nurBrowser == "GB") Investegate.ticker(symbol)?.let { t -> return@remember sonder { InvestegateKarte(state, t) } }
            if (boerse?.first == "HU") {
                val firma = app.tryfolio.market.Symbols.find(symbol)?.name ?: name
                if (firma.isNotBlank()) return@remember sonder { MnbKarte(state, firma) }
            }
            if (nurBrowser != null && nurBrowser in NasdaqNordic.LAENDER) {
                val firma = app.tryfolio.market.Symbols.find(symbol)?.name ?: name
                if (firma.isNotBlank()) return@remember sonder { NasdaqNordicKarte(state, nurBrowser, firma) }
            }
            return@remember nurBrowser?.let { b -> sonder { InsiderBrowserHinweis(b) } }
        }
        euModell(state, land, stand, eigen, landDaten, geld, links, zeile, onCluster)
    }
    if (modell != null && modell.zeilen.isNotEmpty()) NennQuellen.aufsicht(land)?.let { QuellenMelden(it) }
    ModellAusgabe(merker, "eu", modell)
    // Kaeufer, die laut Meldungen noch halten und unter ihrem Einstieg stehen (0.78); nur Aktien in der Handelswaehrung
    val kurse by state.quotes.collectAsStateWithLifecycle()
    val waehrung = kurse[symbol]?.nativeCurrency.orEmpty()
    val handel = remember(eigen, symbol, waehrung) {
        eigen.filter { it.i.equals("Aktie", true) }.mapNotNull {
            app.tryfolio.engine.CopyUebersicht.insiderGeschaeft(it.person, symbol, it.kauf, it.verkauf, it.d, it.wert, it.preis, it.w, waehrung, it.anzeigeName)
        }
    }
    InsiderEinstiegKarte(state, symbol, "eu", handel, waehrung, merker)
}

internal fun LazyListScope.euInsiderAbschnitt(merker: SeitenMerker) {
    listenAbschnitt(merker, "eu")
    listenAbschnitt(merker, "eu-einstieg")
    listenAbschnitt(merker, "eu-verkauft")
}

private fun euModell(
    state: AppState, land: String, stand: String, eigen: List<EuInsider.Geschaeft>, landDaten: EuInsider.Datei?, geld: InsiderGeld, links: androidx.compose.ui.platform.UriHandler,
    zeile: Boolean = false, onCluster: (() -> Unit)? = null,
): ListenModell {
    fun betrag(v: Double, w: String) = Fmt.mitSymbol(Fmt.compact(v), Derivatives.currencySymbol(w))
    fun tag(iso: String) = Politik.tag(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
    // Ein Jahr Zeitraum (seit 5.93); ist darin keine Meldung, bleiben die letzten Meldungen stehen
    val ab = InsiderBetraege.abTag(java.time.LocalDate.now())
    val imJahr = eigen.filter { it.d >= ab }
    val liste = imJahr.ifEmpty { eigen }
    val trend = EuInsider.trend(liste, ab)
    // Im Blatt hinter einer 90-Tage-Zeile zuerst deren Trend (gleiches Fenster, gleiche Zaehlung)
    val kurz = if (zeile) EuInsider.trend(eigen, app.tryfolio.engine.Signale.insiderAb(null, app.tryfolio.engine.Uhr.heute())) else null
    val kaeufe = liste.filter { it.kauf }
    val verkaeufe = liste.filter { it.verkauf }
    val w = liste.firstOrNull { it.w.isNotBlank() }?.w.orEmpty()
    // Quellen ohne Preis (Oman) haben keine Summen
    val ohneBetrag = land in InsiderWelt.NEU && liste.none { it.wert > 0 }
    fun betraege(l: List<EuInsider.Geschaeft>) = l.filter { it.wert > 0 }.map { geld.umrechnen(it.wert, it.w) }
    // Summen in der Anzeigewaehrung; ohne noetigen Kurs in der Waehrung der Meldungen
    fun summe(l: List<EuInsider.Geschaeft>): String {
        val b = betraege(l)
        val s = InsiderBetraege.summe(b, geld.ziel)
        val fehlt = InsiderBetraege.ohneKurs(b, geld.ziel)
        if (s > 0 || b.isEmpty()) return Fmt.mitSymbol(Fmt.compact(s), Derivatives.currencySymbol(geld.ziel)) + if (fehlt > 0) " " + S.vdOhneKurs(fehlt) else ""
        val andere = b.count { it.second != w }
        return betrag(l.filter { it.w == w }.sumOf { it.wert }, w) + if (andere > 0) " " + S.vdOhneKurs(andere) else ""
    }
    // Ohne Meldung im Jahr stehen aeltere da: dann ohne Zeitraum
    val zusammen = if (ohneBetrag) null
        else if (imJahr.isEmpty()) S.vdZusammenfassungAelter(kaeufe.size, summe(kaeufe), verkaeufe.size, summe(verkaeufe))
        else S.vdZusammenfassung(kaeufe.size, summe(kaeufe), verkaeufe.size, summe(verkaeufe))
    // Zuerst echte Kaeufe und Verkaeufe; Zuteilungen und Aehnliches nur, wenn es nichts anderes gibt
    val gezeigt = liste.filter { it.kauf || it.verkauf }.ifEmpty { liste }
    val zeilen = gezeigt.mapIndexed { i, g ->
        ZeilenDaten("$i") { MitTrenner(i > 0) {
            // Betrag in der Anzeigewaehrung, Originalwaehrung darunter
            val (betragText, orig) = if (g.wert > 0) geld.text(g.wert, g.w)
                else if (ohneBetrag && g.n > 0) S.f144Stueck(Fmt.compact(g.n)) to null else "–" to null
            InsiderZeile(
                // Schweizer Meldungen nennen keine Namen, dann steht die Rolle oben
                name = g.anzeigeName.ifBlank { S.euRolle(g.r) },
                angaben = if (land == "OM") {
                    listOf(listOf(S.omAnteil(g.t), S.euArt(g.art)).filter { it.isNotBlank() }.joinToString(" · "))
                } else {
                    listOf(
                        // Bei nahestehenden Personen steht die Fuehrungsperson schon im Namen
                        if (app.tryfolio.market.Nahestehend.ist(g.p)) "" else g.fuer,
                        // Der Titel „Nahestehende Person von ...“ nennt die Rolle schon: darunter nur die Geschaeftsart
                        listOf(if (g.p.isBlank()) g.t else if (app.tryfolio.market.Nahestehend.ist(g.p)) "" else S.euRolle(g.r), S.euArt(g.art)).filter { it.isNotBlank() }.joinToString(" · "),
                    )
                },
                kauf = g.kauf,
                verkauf = g.verkauf,
                betrag = betragText,
                datum = tag(g.d),
                zusatz = orig,
                onClick = euInsiderLink(g)?.let { url ->
                    { runCatching { links.openUri(url) } }
                },
            )
        } }
    }
    val notiz = S.insiderNotiz(land, if (stand.isBlank()) "" else tag(stand))
    return ListenModell(
        titel = if (ListenKern.lohnt(zeilen.size)) S.kernMeldungen else "",
        gross = false,
        kern = if (ohneBetrag) KernZeile(listOf(KernTeil(S.kernKaeufe(kaeufe.size), if (kaeufe.isNotEmpty()) 1.0 else 0.0), KernTeil(S.kernVerkaeufe(verkaeufe.size), if (verkaeufe.isNotEmpty()) -1.0 else 0.0)))
        else meldungsKern(kaeufe.size, verkaeufe.size, summeOderNull(betraege(kaeufe), geld.ziel), summeOderNull(betraege(verkaeufe), geld.ziel), geld.ziel, imJahr.isNotEmpty()),
        zeilen = zeilen,
        kopf = {
            Column {
                // Oman meldet Halter ab 5 %, nicht unbedingt die Fuehrung
                SectionHeader(if (land == "OM") S.omTitel else S.vdKarteTitel)
                if (land == "OM") InfoZeile(null, S.omTitel, S.omHinweis)
                landDaten?.takeIf { it.stand.isNotBlank() }?.let { InsiderStand(it.stand, it.luecke()) }
                InsiderTrends(kurz, trend, onCluster)
            }
        },
        vorspann = zusammen?.let { z -> { Text(z, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) } },
        nachspann = {
            Text(
                notiz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        },
    )
}

// Kanada: SEDI laesst sich nur im Browser abfragen.
@Composable
private fun SediHinweis() {
    val links = appLinks()
    Column {
        SectionHeader(S.vdKarteTitel)
        Text(S.euSedi, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Text(
            S.euSediLink, style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link,
            modifier = Modifier.textKlick(20.dp) { runCatching { links.openUri(InsiderWelt.SEDI) } }.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
}

// Behoerdenlink einer Meldung: bei nahestehenden Privatpersonen nicht anklickbar.
internal fun euInsiderLink(g: EuInsider.Geschaeft): String? =
    g.q.takeIf { it.isNotBlank() && !app.tryfolio.market.Nahestehend.ist(g.p) }

// Land, Stand und Geschaefte einer Aktie aus der Rechnung der Karte; Symbol und ISIN gehoeren dazu, damit beim
// Wechsel nie kurz Daten des vorherigen Werts stehen, bereit erst nach der Rechnung.
private data class EuErgebnis(
    val land: String, val stand: String, val eigen: List<EuInsider.Geschaeft>, val symbol: String, val isin: String, val bereit: Boolean = false,
)
