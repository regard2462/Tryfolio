package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import app.tryfolio.quartalsZahlen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.EreignisLink
import app.tryfolio.engine.Zahlentermine
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.ohneAbbruch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi

// Anstehende Termine (Geschaeftszahlen mit erwartetem Gewinn je Aktie und Umsatz, Ex-Dividende, Zahltag) und vergangene
// (gezahlte Dividenden, Quartalszahlen mit Ist und Erwartung, Ampel und Abweichung). Mit seite in der Waehrung, in der
// die Wertpapierseite gerade Kurse zeigt (5.92).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsSheet(state: AppState, symbol: String, name: String, profile: MarketApi.Profile?, seite: SeitenWaehrung? = null, onDismiss: () -> Unit) {
    val glocke = rememberTerminErinnerung(state, symbol, name)
    var dividends by remember(symbol) { mutableStateOf<List<MarketApi.DividendEvent>>(emptyList()) }
    LaunchedEffect(symbol) { dividends = state.dividendsFor(symbol, leerNeu = true) }
    // Bekannte Tage der Veroeffentlichung (Tage seit 1970), fuer vergangene Geschaeftszahlen
    var meldetage by remember(symbol) { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(symbol) { meldetage = ohneAbbruch { state.nasdaqUeberraschung(symbol) }.getOrNull().orEmpty().map { it.tag } }
    val now = System.currentTimeMillis()
    val glocken = terminGlocken(state, symbol)
    val fw = profile?.financialCurrency.orEmpty()
    val umr = seite ?: SeitenWaehrung(fw, emptyMap())

    data class Ev(val title: String, val ts: Long, val subtitle: String?, val ueberraschung: Bewertungsblick.Ueberraschung? = null, val unterschied: String? = null)
    val upcoming = buildList {
        profile?.earningsDate?.takeIf { anstehendZahlen(profile, now, meldetage) }?.let {
            add(Ev(S.eventEarnings, it, listOfNotNull(geschaetztText(profile), erwartungText(profile, umr)).joinToString("  ").ifEmpty { null }))
        }
        profile?.exDividendDate?.takeIf { it > now - 86_400_000L }?.let { add(Ev(S.eventExDividend, it, null)) }
        profile?.dividendDate?.takeIf { it > now - 86_400_000L }?.let { add(Ev(S.eventDividendPayment, it, null)) }
    }.sortedBy { it.ts }
    val past = buildList {
        // Die Betraege kommen schon in Euro je Stueck aus dem Marktdienst (zum heutigen Kurs umgerechnet): sie werden als Euro
        // in die Waehrung der Seite gebracht, nie noch einmal aus der Handelswaehrung des Werts (Yen: sonst Faktor 175 zu klein)
        EreignisAnzeige.vergangeneDividenden(dividends, now, umr).forEach { d -> add(Ev(S.eventExDividend, d.ts, d.text)) }
        val termine = bekannteTermine(profile, meldetage, now)
        // Zwei Quartale am selben Tag der Veroeffentlichung sind ein Termin: das naeher davor endende gilt
        val verdraengt = Zahlentermine.verdraengt(profile?.epsHistory.orEmpty().mapNotNull { quartalEnde(it.label) }, termine)
        // Ein Quartal, dessen Meldetag unbekannt ist (ihn teilt es mit einem spaeteren), faellt nicht weg: es steht mit seinem
        // Quartalsende da und sagt das auch (Runde 8b, 982)
        profile?.epsHistory.orEmpty().forEach { e ->
            val eigen = if (quartalEnde(e.label) in verdraengt) null else meldeTag(e.label, termine)
            val ts = eigen ?: quartalTag(e.label)
            val eps = EreignisAnzeige.epsText(e.actual, e.estimate, fw, umr)
            if (ts != null) add(Ev(S.eventEarnings, ts, if (eigen == null) app.tryfolio.i18n.Runde8bTexte.t("ev.quartalsende") + "  " + eps else eps, Bewertungsblick.ueberraschung(e.actual, e.estimate), EreignisAnzeige.unterschiedText(e.actual, e.estimate, fw, umr)))
        }
    }.sortedByDescending { it.ts }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(S.events, style = MaterialTheme.typography.headlineLarge)
                    NamenText(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { SectionHeader(S.upcomingEvents) }
            if (upcoming.isEmpty()) item { EmptyHint(S.noEvents) }
            itemsIndexed(upcoming, key = { zi, e -> "kommt-${e.title}-${e.ts}-$zi" }) { zi, e -> MitTrenner(zi > 0) { EventRow(e.title, e.ts, subtitle = listOfNotNull(Fmt.untilDay(e.ts), e.subtitle).joinToString("  "), onGlocke = terminGlocke(e.title)?.let { art -> { glocke(art, e.ts) } }, glockeAn = terminGlocke(e.title) in glocken) } }
            // Die Links zur Uebertragung stehen im Blatt der Quartalszahlen, nicht ausserhalb der Ereignisse. [Runde 25] Ohne
            // bekannten Termin der Geschaeftszahlen gibt es dieses Blatt nicht: dann bleiben Investor-Relations-Seite und SEC hier erreichbar
            if (upcoming.none { it.title == S.eventEarnings }) item(key = "ereignis-links") { Column { EreignisLinks(state, symbol, profile) } }
            if (past.isNotEmpty()) {
                item { SectionHeader(app.tryfolio.i18n.Ereignis0112Texte.t("past.termine")) }
                itemsIndexed(past, key = { zi, e -> "war-${e.title}-${e.ts}-$zi" }) { zi, e ->
                    MitTrenner(zi > 0) { EventRow(e.title, e.ts, subtitle = listOfNotNull(EreignisAnzeige.jahrZusatz(e.ts, now), e.subtitle).joinToString("  "), ueberraschung = e.ueberraschung, unterschied = e.unterschied) }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

// Art der Glocke zu einer Terminzeile: Geschaeftszahlen und Ex-Tag haben eine, andere Termine nicht.
private fun terminGlocke(titel: String): String? = when (titel) {
    S.eventEarnings -> app.tryfolio.engine.Alarmarten.QUARTAL
    S.eventExDividend -> app.tryfolio.engine.Alarmarten.EXDIV
    else -> null
}

// Eingeschaltete Glocken-Arten des Werts.
@Composable
private fun terminGlocken(state: AppState, symbol: String): Set<String> {
    val konto by state.account.collectAsStateWithLifecycle()
    return remember(konto.alerts, symbol) { konto.alerts.filter { it.symbol == symbol }.mapTo(HashSet()) { it.art } }
}

// Quartalsende („2025-09-30“) als Tag seit 1970; null bei anderem Format.
private fun quartalEnde(label: String): Long? = runCatching { java.time.LocalDate.parse(label).toEpochDay() }.getOrNull()

// Steht der Termin der naechsten Geschaeftszahlen noch aus? Ein Termin, der schon vorbei ist und zu dem die Zahlen vorliegen,
// gehoert nur noch zu den vergangenen (Yahoo nennt ihn manchmal noch tagelang).
private fun anstehendZahlen(p: MarketApi.Profile, jetzt: Long, meldetage: List<Long>): Boolean =
    Zahlentermine.anstehend(p.earningsDate, jetzt, nyTagVon(p.earningsDate), meldetage, p.epsHistory.mapNotNull { quartalEnde(it.label) })

// Quartalsende („2025-09-30“) als Zeitpunkt; null bei anderem Format.
private fun quartalTag(label: String): Long? =
    runCatching { java.time.LocalDate.parse(label).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()

// Tage (seit 1970), an denen Geschaeftszahlen veroeffentlicht wurden: die gemeldeten Termine und der bestaetigte
// Termin des Profils, sobald er vorbei ist.
private fun bekannteTermine(p: MarketApi.Profile?, meldetage: List<Long>, jetzt: Long): List<Long> =
    meldetage + listOfNotNull(p?.earningsDate?.takeIf { it > 0 && it <= jetzt && p.quartal?.geschaetzt != true }?.let { nyTagVon(it) })

// Tag der Veroeffentlichung zu einem Quartalsende als Zeitpunkt; null, wenn keiner bekannt ist.
private fun meldeTag(label: String, termine: List<Long>): Long? {
    val ende = runCatching { java.time.LocalDate.parse(label).toEpochDay() }.getOrNull() ?: return null
    val tag = Zahlentermine.veroeffentlicht(ende, termine) ?: return null
    return java.time.LocalDate.ofEpochDay(tag).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
}

// Kennzeichen eines nur geschaetzten Termins der naechsten Zahlen; null bei bestaetigtem Termin.
private fun geschaetztText(p: MarketApi.Profile): String? = if (p.quartal?.geschaetzt == true) S.qzGeschaetzt else null

// Eintrag des Ergebniskalenders zu einem Tag (Tage seit 1970) fuer diese Aktie oder eine ihrer Notierungen; null ohne
// Eintrag oder ohne Antwort.
private suspend fun kalenderTermin(state: AppState, symbol: String, tag: Long): Quartalszahlen.Termin? {
    val familie = Gleichwerte.familien.value[symbol].orEmpty() + symbol
    val d = java.time.LocalDate.ofEpochDay(tag)
    return withTimeoutOrNull(4_000L) {
        ohneAbbruch { state.quartalszahlen(listOf(d)) }.getOrNull()?.get(d)?.firstOrNull { it.symbol in familie }
    }
}

// Was zu den naechsten Geschaeftszahlen erwartet wird: Gewinn je Aktie und Umsatz; null ohne Erwartung.
private fun erwartungText(p: MarketApi.Profile, umr: SeitenWaehrung): String? {
    val fw = p.financialCurrency
    val eps = p.earningsEstimate.takeIf { it != 0.0 }?.let { umr.preis(it, fw) }
    val umsatz = p.mehr.umsatzErwartet.takeIf { it > 0 }?.let { umr.kompakt(it, fw) }
    if (eps == null && umsatz == null) return null
    return S.evErwartet(eps, umsatz)
}

// Ereignisse auf der Wertpapierseite (5.92): die naechsten zwei Termine, bei Geschaeftszahlen mit der Erwartung, und
// die letzten Zahlen gegen die Erwartung. Pfeile nur an den Zeilen, ein Tipp oeffnet alle Termine.
@Composable
internal fun EreignisseAbschnitt(
    state: AppState, symbol: String, profile: MarketApi.Profile, seite: SeitenWaehrung, merker: SeitenMerker? = null,
    name: String = symbol, onOpenSymbol: (String) -> Unit = {}, onOpenRoute: (String) -> Unit = {}, onOpen: () -> Unit,
) {
    val now = System.currentTimeMillis()
    val glocke = rememberTerminErinnerung(state, symbol, name)
    val glocken = terminGlocken(state, symbol)
    // Bekannte Tage der Veroeffentlichung; die Karte darunter holt dieselbe Liste, ein zweiter Abruf entsteht nicht
    var meldetage by gemerkt<List<Long>?>(merker, "evt/$symbol") { null }
    LaunchedEffect(symbol) {
        // Außerhalb der USA kennt der Ergebniskalender den Tag nicht: die gemerkten, bestätigten Termine der App
        if (meldetage == null) meldetage = ohneAbbruch { state.nasdaqUeberraschung(symbol) }.getOrNull().orEmpty().map { it.tag } + state.zahlentage(symbol)
    }
    // Ein Tipp auf Geschaeftszahlen oeffnet den Quartalsueberblick des Kalenders; ohne Kalendereintrag alle Termine
    val scope = rememberCoroutineScope()
    var ueberblick by remember(symbol) { mutableStateOf<Quartalszahlen.Termin?>(null) }
    val konto by state.account.collectAsStateWithLifecycle()
    fun zahlenOeffnen(tag: Long?) {
        if (tag == null) return onOpen()
        scope.launch { kalenderTermin(state, symbol, tag)?.let { ueberblick = it } ?: onOpen() }
    }
    val upcoming = listOfNotNull(
        profile.earningsDate.takeIf { anstehendZahlen(profile, now, meldetage.orEmpty()) }?.let {
            Triple(S.eventEarnings, it, listOfNotNull(geschaetztText(profile), erwartungText(profile, seite)).joinToString("  ").ifEmpty { null })
        },
        profile.exDividendDate.takeIf { it > now - 86_400_000L }?.let { Triple(S.eventExDividend, it, null) },
        profile.dividendDate.takeIf { it > now - 86_400_000L }?.let { Triple(S.eventDividendPayment, it, null) },
    ).sortedBy { it.second }
    // Letzte veroeffentlichte Zahlen; Yahoo nennt das Quartalsende, veroeffentlicht wird einige Wochen spaeter
    val letzte = profile.epsHistory.mapNotNull { e -> quartalTag(e.label)?.let { it to e } }.filter { it.first <= now }
        .maxByOrNull { it.first }?.takeIf { now - it.first < 200 * 86_400_000L }
    // Ohne Termin und ohne letzte Zahlen bleibt die Karte, wenn die Firma Links hat (Webseite, Investor Relations, SEC)
    val hatLinks = false
    // Yahoo abgeschaltet: der Termin der Geschaeftszahlen kommt von dort; ohne ihn steht der Grund da, die Karte bleibt
    val ausWahlEv by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahlEv.size
    val termineLuecke = app.tryfolio.engine.Quellenwahl.hauptquelleAus() && upcoming.none { it.first == S.eventEarnings }
    if (upcoming.isEmpty() && letzte == null && !hatLinks && !termineLuecke) return
    SectionHeader(S.events, onClick = onOpen)
    if (termineLuecke) {
        Text(
            app.tryfolio.i18n.Runde15Texte.t("term.luecke"), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), onOpenRoute)
    }
    upcoming.take(2).forEachIndexed { zi, (titel, ts, erwartung) ->
        MitTrenner(zi > 0) { EventRow(
            titel, ts, subtitle = listOfNotNull(Fmt.untilDay(ts), erwartung).joinToString("  "),
            onClick = if (titel == S.eventEarnings) ({ zahlenOeffnen(nyTagVon(ts)) }) else onOpen,
            onGlocke = terminGlocke(titel)?.let { art -> { glocke(art, ts) } }, glockeAn = terminGlocke(titel) in glocken,
        ) }
    }
    // Der Link zur Uebertragung steht im Blatt der Quartalszahlen (Tipp auf den Termin)
    // Die weiteren Termine stehen im Blatt hinter der Ueberschrift mit Pfeil
    letzte?.let { (ts, e) ->
        val fw = profile.financialCurrency
        // Die Plakette zeigt den Tag der Veroeffentlichung, soweit er bekannt ist, sonst das Quartalsende
        val meldung = meldeTag(e.label, bekannteTermine(profile, meldetage.orEmpty(), now))
        MitTrenner(upcoming.isNotEmpty() && upcoming.size <= 2) { EventRow(
            if (meldung != null) S.evLetzteZahlen else app.tryfolio.i18n.Finanz084Texte.t("ev.letztesQuartal"), meldung ?: ts, subtitle = S.evQuartal(Fmt.date(ts)) + "\n" + EreignisAnzeige.epsText(e.actual, e.estimate, fw, seite),
            onClick = { zahlenOeffnen(meldung?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay() }) },
            ueberraschung = Bewertungsblick.ueberraschung(e.actual, e.estimate),
            unterschied = EreignisAnzeige.unterschiedText(e.actual, e.estimate, fw, seite),
        ) }
    }
    ueberblick?.let { t ->
        val eigene = remember(konto) { (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet() }
        QuartalsUeberblickBlatt(state, t, eigene, onDismiss = { ueberblick = null }, onOpen = onOpenSymbol, hier = symbol)
    }
    // Eingepreist gegen tatsaechlich (0.76): bei kommenden Zahlen die erwartete Bewegung, sonst die des letzten Termins
    if (profile.quartal != null || letzte != null) {
        // Liegt der naechste Termin weit weg, gibt es noch keine Erwartung; dann zaehlt der letzte Termin
        val bevor = profile.earningsDate.takeIf { it > now - 86_400_000L && (letzte == null || it - now < 45 * 86_400_000L) }
        // [08.12.] Fehlt bei Yahoo das Vorjahresquartal, liefert der jüngste 10-Q der SEC Umsatz und Vorjahresumsatz
        val yahooVorjahr = remember(profile.quarterly) { app.tryfolio.engine.UmsatzVorjahr.prozent(profile.quarterly, null) }
        val secGeladen = remember(symbol) { androidx.compose.runtime.mutableStateOf(false) }
        val secQuartal by androidx.compose.runtime.produceState<app.tryfolio.market.QuartalsXbrl.Auswertung?>(null, symbol, yahooVorjahr == null) {
            value = if (yahooVorjahr == null && profile.quarterly.isNotEmpty()) runCatching { state.quartalsZahlen(symbol)?.auswertung }.getOrNull() else null
            secGeladen.value = true
        }
        val umsatzVorjahr = if (bevor == null) yahooVorjahr ?: app.tryfolio.engine.UmsatzVorjahr.prozent(profile.quarterly, secQuartal, profile.yearly) else null
        // Fehlt der Umsatz gegen das Vorjahresquartal, weil die SEC ruht, steht der Grund in der Zeile
        val secHinweis = if (umsatzVorjahr == null && bevor == null && profile.quarterly.isNotEmpty() && secGeladen.value) secHinweisLaufend(symbol) else null
        ZahlenReaktionKarte(
            state, symbol, bevor?.let { nyTagVon(it) }, bevor != null && nyStundeVon(bevor) >= 16, vergangen = bevor == null,
            verlauf = profile.quartal?.verlauf.orEmpty(),
            epsAbweichung = if (bevor == null) profile.quartal?.verlauf?.lastOrNull()?.abweichung else null,
            umsatzVorjahr = umsatzVorjahr, secHinweis = secHinweis,
            epsText = { EreignisAnzeige.preis(seite, it, profile.financialCurrency) },
            merker = merker,
        )
    }
}
