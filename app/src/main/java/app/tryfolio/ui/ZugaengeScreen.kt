package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Abrufkontingent
import app.tryfolio.market.NewsRepository
import kotlinx.coroutines.delay

// A service with its own key: group of the quota, name, page for getting the key.
private data class Dienst(val gruppe: String, val name: String, val holen: String)

private val DIENSTE = listOf(
    Dienst(Abrufkontingent.GUARDIAN, "The Guardian", "https://open-platform.theguardian.com/access/"),
    Dienst(Abrufkontingent.FINNHUB, "Finnhub", "https://finnhub.io/register"),
    Dienst(Abrufkontingent.ALPHAVANTAGE, "Alpha Vantage", "https://www.alphavantage.co/support/#api-key"),
    Dienst(Abrufkontingent.EODHD, "EODHD", "https://eodhd.com/register"),
    Dienst(Abrufkontingent.DEEPL, "DeepL", "https://www.deepl.com/pro-api"),
    Dienst(Abrufkontingent.REDDIT, "Reddit", app.tryfolio.market.RedditApi.APPS),
    Dienst(Abrufkontingent.FEC, "FEC (api.data.gov)", "https://api.data.gov/signup/"),
    Dienst(Abrufkontingent.USPTO, "USPTO Open Data Portal", "https://data.uspto.gov/apis/getting-started"),
    Dienst(Abrufkontingent.DOL, "Department of Labor", "https://dataportal.dol.gov/registration"),
    Dienst(Abrufkontingent.FINRA, "FINRA", app.tryfolio.market.Finra.KONSOLE),
)

// Message of a service for display (limit, rejected key or the provider's text).
fun serviceMessageText(m: String): String = when (m) {
    NewsRepository.LIMIT -> S.zgLimit
    NewsRepository.SCHLUESSEL -> S.zgKeyRejected
    else -> S.zgProviderSays(m.take(300))
}

// Access: own keys for The Guardian, Finnhub, Alpha Vantage and DeepL, with purpose, limits,
// terms and the usage in the current window. The keys stay on the device.
@Composable
fun AccessKeysScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit = {}) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val stand by state.news.stand.collectAsStateWithLifecycle()
    // Getting a key requires a sign-in: always in the browser (externalLinks)
    val uri = externalLinks()
    val liste = rememberLazyListState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    // Own price files (ui/KursDateiImport.kt)
    val kursEinlesen = rememberPriceFileReader(state)
    val kursReihen by app.tryfolio.market.EigeneKurse.eintraege.collectAsStateWithLifecycle()
    var kursOffen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // No screenshots while the keys can be shown here
    app.tryfolio.plattform.ScreenshotProtection(settings.screenshots != app.tryfolio.data.Bildschirmfotos.ERLAUBT)
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(S.zgTitle, null, onBack) }
        // Nothing here is mandatory
        item(key = "freiwillig") {
            Text(
                Runde2Texte.t("zg.frei"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        // Everything the person has to load or import themselves
        item(key = "anstossen") { NavRow(S.anTitel, S.anUntertitel) { oeffnen(Anstossen.ROUTE) } }
        // Traffic light per source; the page is otherwise only under advanced
        item(key = "datenquellen") { NavRow(S.dqTitel) { oeffnen(DATENQUELLEN) } }
        DIENSTE.forEach { d ->
            item(key = d.gruppe) {
                val gespeichert = when (d.gruppe) {
                    Abrufkontingent.GUARDIAN -> settings.keyGuardian
                    Abrufkontingent.FINNHUB -> settings.keyFinnhub
                    Abrufkontingent.ALPHAVANTAGE -> settings.keyAlphaVantage
                    Abrufkontingent.EODHD -> settings.keyEodhd
                    Abrufkontingent.REDDIT -> settings.keyRedditId
                    Abrufkontingent.FEC -> settings.keyFec
                    Abrufkontingent.USPTO -> settings.keyUspto
                    Abrufkontingent.DOL -> settings.keyDol
                    Abrufkontingent.FINRA -> settings.keyFinraId
                    else -> settings.keyDeepl
                }
                var eingabe by remember(d.gruppe) { mutableStateOf(gespeichert) }
                var zeigen by remember(d.gruppe) { mutableStateOf(false) }
                // Save inputs shortly after typing
                LaunchedEffect(eingabe) {
                    if (eingabe.trim() == gespeichert) return@LaunchedEffect
                    delay(700)
                    state.setApiKey(d.gruppe, eingabe)
                }
                val (verbraucht, erlaubt) = remember(stand.geladenAm, gespeichert) { state.kontingent.stateOf(d.gruppe) }
                val meldung = when (d.gruppe) {
                    Abrufkontingent.DEEPL -> state.uebersetzer.meldung
                    Abrufkontingent.REDDIT -> state.reddit.meldung
                    Abrufkontingent.FINRA -> state.behoerden.finraMeldung
                    // Finnhub: message of the news, otherwise that of the prices (fallback behind Yahoo)
                    Abrufkontingent.FINNHUB -> stand.meldungen[d.gruppe] ?: state.market.finnhubMeldung
                    else -> stand.meldungen[d.gruppe]
                }
                val reddit = d.gruppe == Abrufkontingent.REDDIT
                val finra = d.gruppe == Abrufkontingent.FINRA
                // The first sentence of the purpose is already in the row, the rest expands
                val zweck = S.zgPurpose(d.gruppe)
                val erster = zweck.substringBefore(". ").let { if (it.endsWith(".")) it else "$it." }
                val rest = if (". " in zweck) zweck.substringAfter(". ") else ""
                Zugang(
                    d.gruppe, d.name, kostenlos = true, gesetzt = gespeichert.isNotBlank(), fehler = meldung != null,
                    verbrauch = "${Fmt.num(verbraucht.toDouble(), 0)}/${Fmt.num(erlaubt.toDouble(), 0)}",
                    anteil = (verbraucht.toDouble() / erlaubt.toDouble().coerceAtLeast(1.0)).toFloat(),
                    kurz = erster,
                ) {
                    // What the service is good for, below it the provider's terms as bullet points
                    if (rest.isNotBlank()) AccessPurpose(rest)
                    AccessBulletPoints(S.zgPoints(d.gruppe))
                    OutlinedTextField(
                        value = eingabe,
                        onValueChange = { eingabe = it.trim().take(120) },
                        label = { Text(if (reddit || finra) S.zgRedditId else S.zgKey) },
                        singleLine = true,
                        visualTransformation = if (zeigen) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            TextButton(onClick = { zeigen = !zeigen }) { Text(if (zeigen) S.zgHide else S.zgShow) }
                        },
                        shape = RoundedCornerShape(Radius.field),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    // Reddit: with the client ID the secret that only apps of type „script“ and „web app“ have
                    if (reddit) KeyField(settings.keyRedditSecret, S.zgRedditSecret) { state.setApiKey(REDDIT_SECRET, it) }
                    if (finra) KeyField(settings.keyFinraSecret, S.zgFinraSecret) { state.setApiKey(FINRA_SECRET, it) }
                    Text(
                        S.zgUsage(d.gruppe, Fmt.num(verbraucht.toDouble(), 0), Fmt.num(erlaubt.toDouble(), 0)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                    )
                    if (gespeichert.isNotBlank() && meldung != null) {
                        Text(serviceMessageText(meldung), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                    }
                    Text(
                        if (reddit) S.zgRedditHolen else if (finra) S.zgFinraHolen else S.zgGetKey(d.name), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(d.holen) } }.padding(8.dp),
                    )
                }
            }
        }
        item(key = "massive") { MassiveAccess(state, settings.keyMassive, stand.geladenAm) }
        item(key = "tiingo") {
            val tx = app.tryfolio.i18n.KursRueckfallTexte
            PriceProviderAccess(
                state, tx.t("name.tiingo"), tx.t("zweck.tiingo"), Abrufkontingent.TIINGO, settings.keyTiingo, stand.geladenAm,
                state.market.tiingoMeldung, app.tryfolio.market.TiingoKurse.NAME, app.tryfolio.market.TiingoKurse.ANMELDUNG,
            )
        }
        item(key = "twelvedata") {
            val tx = app.tryfolio.i18n.KursRueckfallTexte
            PriceProviderAccess(
                state, tx.t("name.twelve"), tx.t("zweck.twelve"), Abrufkontingent.TWELVEDATA, settings.keyTwelveData, stand.geladenAm,
                state.market.twelveMeldung, app.tryfolio.market.TwelveDataKurse.NAME, app.tryfolio.market.TwelveDataKurse.ANMELDUNG,
            )
        }
        // Own price files: fallback behind the price providers and supplement for old prices
        ownPriceFiles(kursEinlesen, kursReihen, kursOffen) { kursOffen = !kursOffen }
        item(key = "agsi") { AgsiAccess(state, settings.keyAgsi) }
        item(key = "dart") { DartAccess(state, settings.keyDart) }
        item(key = "entsoe") { ElectricityAccess(state, settings.keyEntsoe, stand.geladenAm) }
        // 5.92 Further sources: federal judges via CourtListener, mentions on Bluesky
        item(key = "courtlistener") { CourtListenerAccess(state, settings.keyCourtListener, stand.geladenAm) }
        item(key = "bluesky") { BlueskyAccess(state, settings.bskyHandle, settings.bskyAppPasswort) }
        item(key = "polymarket") { PolymarketAddress(state, settings.polyAdresse) }
        item(key = "metaculus") { MetaculusAccess(state, settings.keyMetaculus) }
        item(key = "sec") { SecContact(state, settings.secKontakt) }
        item(key = "erklaerer") { ExplainerAccess(state, settings) }
        // [0.78] Flex report from Interactive Brokers, ui/FlexAbgleich.kt
        item(key = "flex") { FlexAccess(state, settings) }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Massive (formerly Polygon.io): second price source for US securities behind the main source, only with an own key.
@Composable
private fun MassiveAccess(state: AppState, gespeichert: String, neu: Long) {
    val uri = externalLinks()
    val t = app.tryfolio.i18n.KursRueckfallTexte
    val (verbraucht, erlaubt) = remember(neu, gespeichert) { state.kontingent.stateOf(Abrufkontingent.MASSIVE) }
    val meldung = state.market.kursRueckfallMeldung
    Zugang(
        "massive", t.t("name"), kostenlos = true, gesetzt = gespeichert.isNotBlank(), fehler = meldung != null,
        verbrauch = "${Fmt.num(verbraucht.toDouble(), 0)}/${Fmt.num(erlaubt.toDouble(), 0)}",
        anteil = (verbraucht.toDouble() / erlaubt.toDouble().coerceAtLeast(1.0)).toFloat(),
        kurz = purposeFirstSentence(t.t("zweck")),
    ) {
        AccessPurpose(purposeRemainder(t.t("zweck")))
        AccessBulletPoints(t.t("punkte").split('\n'))
        KeyField(gespeichert, S.zgKey) { state.setApiKey(Abrufkontingent.MASSIVE, it) }
        Text(
            t.t("stand", Fmt.num(verbraucht.toDouble(), 0), Fmt.num(erlaubt.toDouble(), 0)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        if (gespeichert.isNotBlank() && meldung != null) Text(serviceMessageText(meldung), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        Text(
            S.zgGetKey(app.tryfolio.market.MassiveKurse.NAME), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(app.tryfolio.market.MassiveKurse.SEITE) } }.padding(8.dp),
        )
    }
}

// Tiingo and Twelve Data: further price sources for US securities behind Massive, only with an own key; one line on what they deliver.
@Composable
private fun PriceProviderAccess(
    state: AppState, name: String, zweck: String, gruppe: String, gespeichert: String, neu: Long, meldung: String?, anbieter: String, anmeldung: String,
) {
    val uri = externalLinks()
    val (verbraucht, erlaubt) = remember(neu, gespeichert) { state.kontingent.stateOf(gruppe) }
    Zugang(
        gruppe, name, kostenlos = true, gesetzt = gespeichert.isNotBlank(), fehler = meldung != null,
        verbrauch = "${Fmt.num(verbraucht.toDouble(), 0)}/${Fmt.num(erlaubt.toDouble(), 0)}",
        anteil = (verbraucht.toDouble() / erlaubt.toDouble().coerceAtLeast(1.0)).toFloat(),
        kurz = purposeFirstSentence(zweck),
    ) {
        AccessPurpose(purposeRemainder(zweck))
        // Terms and limits as for the other services (907)
        AccessBulletPoints(app.tryfolio.i18n.Runde8aTexte.t(if (gruppe == Abrufkontingent.TIINGO) "zg.tiingo" else "zg.twelve").split('\n'))
        KeyField(gespeichert, S.zgKey) { state.setApiKey(gruppe, it) }
        Text(
            app.tryfolio.i18n.KursRueckfallTexte.t("stand.tag", Fmt.num(verbraucht.toDouble(), 0), Fmt.num(erlaubt.toDouble(), 0)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        if (gespeichert.isNotBlank() && meldung != null) Text(serviceMessageText(meldung), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        Text(
            S.zgGetKey(anbieter), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(anmeldung) } }.padding(8.dp),
        )
    }
}

// ID of the key for OpenDART in AppState.setApiKey.
const val DART_SCHLUESSEL = "dart"

// OpenDART (South Korea): insider filings of Korean stocks, only with the own free key. Without a key
// there is a link to the filing page on the stock's page.
@Composable
private fun DartAccess(state: AppState, gespeichert: String) {
    val uri = externalLinks()
    val tx = app.tryfolio.i18n.InsiderSchluesselTexte
    Zugang(DART_SCHLUESSEL, tx.t("dart.name"), kostenlos = true, gesetzt = gespeichert.isNotBlank(), kurz = purposeFirstSentence(tx.t("dart.zweck"))) {
        AccessPurpose(purposeRemainder(tx.t("dart.zweck")))
        AccessBulletPoints(tx.t("dart.punkte").split('\n'))
        KeyField(gespeichert, S.zgKey) { state.setApiKey(DART_SCHLUESSEL, it) }
        Text(
            S.zgGetKey("OpenDART"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri("https://opendart.fss.or.kr/") } }.padding(8.dp),
        )
    }
}

// ID of the key for GIE AGSI+ in AppState.setApiKey.
const val AGSI_SCHLUESSEL = "agsi"

// GIE AGSI+ (5.92): EU gas storage for the early signals. The API requires a free registration; without a
// key the app shows a note about this access instead of the data.
@Composable
private fun AgsiAccess(state: AppState, gespeichert: String) {
    val uri = externalLinks()
    Zugang(AGSI_SCHLUESSEL, S.zgAgsiName, kostenlos = true, gesetzt = gespeichert.isNotBlank(), kurz = purposeFirstSentence(S.zgAgsiZweck)) {
        AccessPurpose(purposeRemainder(S.zgAgsiZweck))
        AccessBulletPoints(S.zgAgsiPunkte)
        KeyField(gespeichert, S.zgKey) { state.setApiKey(AGSI_SCHLUESSEL, it) }
        Text(
            S.zgAgsiHolen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri("https://agsi.gie.eu/account") } }.padding(8.dp),
        )
    }
}

// ENTSO-E Transparency Platform: electricity prices per country in the country sheet, only with the own token. The app ships no
// token of its own and creates no account.
@Composable
private fun ElectricityAccess(state: AppState, gespeichert: String, neu: Long) {
    val uri = externalLinks()
    val t = app.tryfolio.i18n.StromTexte
    val (verbraucht, erlaubt) = remember(neu, gespeichert) { state.kontingent.stateOf(Abrufkontingent.ENTSOE) }
    Zugang(
        Abrufkontingent.ENTSOE, t.t("zg.name"), kostenlos = true, gesetzt = gespeichert.isNotBlank(),
        verbrauch = "${Fmt.num(verbraucht.toDouble(), 0)}/${Fmt.num(erlaubt.toDouble(), 0)}",
        anteil = (verbraucht.toDouble() / erlaubt.toDouble().coerceAtLeast(1.0)).toFloat(),
        kurz = purposeFirstSentence(t.t("zg.zweck")),
    ) {
        AccessPurpose(purposeRemainder(t.t("zg.zweck")))
        AccessBulletPoints(t.t("zg.punkte").split('\n'))
        KeyField(gespeichert, t.t("zg.feld")) { state.setApiKey(Abrufkontingent.ENTSOE, it) }
        Text(
            t.t("zg.stand", Fmt.num(verbraucht.toDouble(), 0), Fmt.num(erlaubt.toDouble(), 0)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        Text(
            t.t("zg.holen"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(app.tryfolio.engine.StromMarkt.ENTSOE_SEITE) } }.padding(8.dp),
        )
        Text(
            t.t("zg.anleitung"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(app.tryfolio.engine.StromMarkt.ENTSOE_ANLEITUNG) } }.padding(8.dp),
        )
    }
}

// ID of the token for Metaculus in AppState.setApiKey.
const val METACULUS_TOKEN = "metaculus_token"

// Metaculus: community forecasts of the prediction markets, only with the token of an own account.
@Composable
private fun MetaculusAccess(state: AppState, gespeichert: String) {
    val uri = externalLinks()
    val t = app.tryfolio.i18n.PrognoseQuellenTexte
    Zugang(METACULUS_TOKEN, "Metaculus", kostenlos = true, gesetzt = gespeichert.isNotBlank(), kurz = purposeFirstSentence(t.t("zg.zweck"))) {
        AccessPurpose(purposeRemainder(t.t("zg.zweck")))
        AccessBulletPoints(t.t("zg.punkte").split('\n'))
        KeyField(gespeichert, t.t("zg.feld")) { state.setApiKey(METACULUS_TOKEN, it) }
        Text(
            t.t("zg.holen"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(app.tryfolio.market.PrognoseWeitere.METACULUS_TOKEN_SEITE) } }.padding(8.dp),
        )
    }
}

// IDs of handle and app password for Bluesky in AppState.setApiKey (5.92).
const val BSKY_HANDLE = "bsky_handle"
const val BSKY_PASSWORT = "bsky_passwort"

// Usage in the longest window and the last message of the service.
@Composable
private fun AccessUsage(verbraucht: Long, erlaubt: Long, meldung: String?, gesetzt: Boolean) {
    Text(
        S.zgUsage("", Fmt.num(verbraucht.toDouble(), 0), Fmt.num(erlaubt.toDouble(), 0)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
    )
    if (gesetzt && meldung != null) Text(S.wqNotice(meldung), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
}

// CourtListener (5.92): financial disclosures of US federal judges, only with an own free token.
@Composable
private fun CourtListenerAccess(state: AppState, gespeichert: String, neu: Long) {
    val uri = externalLinks()
    val (verbraucht, erlaubt) = remember(neu, gespeichert) { state.kontingent.stateOf(Abrufkontingent.COURTLISTENER) }
    Zugang(
        Abrufkontingent.COURTLISTENER, S.wqClName, kostenlos = true, gesetzt = gespeichert.isNotBlank(), fehler = state.weitere.clMeldung != null,
        verbrauch = "${Fmt.num(verbraucht.toDouble(), 0)}/${Fmt.num(erlaubt.toDouble(), 0)}",
        anteil = (verbraucht.toDouble() / erlaubt.toDouble().coerceAtLeast(1.0)).toFloat(),
        kurz = purposeFirstSentence(S.wqClZweck),
    ) {
        AccessPurpose(purposeRemainder(S.wqClZweck))
        AccessBulletPoints(S.wqClPunkte)
        KeyField(gespeichert, S.wqClFeld) { state.setApiKey(Abrufkontingent.COURTLISTENER, it) }
        AccessUsage(verbraucht, erlaubt, state.weitere.clMeldung, gespeichert.isNotBlank())
        Text(
            S.wqClHolen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(app.tryfolio.engine.WeitereQuellen.CL_TOKEN_SEITE) } }.padding(8.dp),
        )
    }
}

// Bluesky (5.92): handle and an app password that Bluesky issues for third-party applications. Anything other than the form
// xxxx-xxxx-xxxx-xxxx is not saved, so that a main password never ends up in the app.
@Composable
private fun BlueskyAccess(state: AppState, handle: String, passwort: String) {
    val uri = externalLinks()
    var h by remember { mutableStateOf(handle) }
    var pw by remember { mutableStateOf(passwort) }
    var zeigen by remember { mutableStateOf(false) }
    val hGueltig = h.isBlank() || app.tryfolio.engine.WeitereQuellen.cleanedHandle(h) != null
    val pwGueltig = pw.isBlank() || app.tryfolio.engine.WeitereQuellen.isAppPasswordValid(pw)
    LaunchedEffect(h) {
        if (h.trim() == handle || !hGueltig) return@LaunchedEffect
        delay(700)
        state.setApiKey(BSKY_HANDLE, h)
    }
    LaunchedEffect(pw) {
        if (pw.trim() == passwort || !pwGueltig) return@LaunchedEffect
        delay(700)
        state.setApiKey(BSKY_PASSWORT, pw)
    }
    Zugang(BSKY_HANDLE, "Bluesky", kostenlos = true, gesetzt = handle.isNotBlank() && passwort.isNotBlank(), fehler = state.weitere.bskyMeldung != null, kurz = purposeFirstSentence(S.wqBskyZweck)) {
        AccessPurpose(purposeRemainder(S.wqBskyZweck))
        AccessBulletPoints(S.wqBskyPunkte)
        OutlinedTextField(
            value = h,
            onValueChange = { h = it.trim().take(80) },
            label = { Text(S.wqBskyHandle) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = RoundedCornerShape(Radius.field),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (!hGueltig) Text(S.wqBskyHandleUngueltig, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        OutlinedTextField(
            value = pw,
            // Only the characters of an app password, at most 19
            onValueChange = { pw = it.trim().lowercase().take(19) },
            label = { Text(S.wqBskyPasswort) },
            singleLine = true,
            visualTransformation = if (zeigen) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { TextButton(onClick = { zeigen = !zeigen }) { Text(if (zeigen) S.zgHide else S.zgShow) } },
            shape = RoundedCornerShape(Radius.field),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (!pwGueltig) Text(S.wqBskyUngueltig, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        val (verbraucht, erlaubt) = remember(handle, passwort) { state.kontingent.stateOf(Abrufkontingent.BLUESKY) }
        AccessUsage(verbraucht, erlaubt, state.weitere.bskyMeldung, handle.isNotBlank() && passwort.isNotBlank())
        Text(
            S.wqBskyHolen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri(app.tryfolio.engine.WeitereQuellen.BSKY_PASSWOERTER) } }.padding(8.dp),
        )
    }
}

// IDs of the explainer assistant in AppState.setApiKey (0.77).
const val ERK_ANBIETER = "erk_anbieter"
const val ERK_ADRESSE = "erk_adresse"
const val ERK_MODELL = "erk_modell"
const val ERK_SCHLUESSEL = "erk_schluessel"

// Explainer assistant: provider, model and own key (held in the vault). Paid according to the provider's tariff.
@Composable
private fun ExplainerAccess(state: AppState, s: app.tryfolio.data.Settings) {
    val uri = externalLinks()
    val openai = s.erklaererAnbieter == app.tryfolio.engine.Erklaerer.OPENAI
    var adresse by remember { mutableStateOf(s.erklaererAdresse) }
    var modell by remember { mutableStateOf(s.erklaererModell) }
    val adresseGueltig = adresse.isBlank() || app.tryfolio.engine.Erklaerer.baseAddress(adresse) != null
    LaunchedEffect(adresse) {
        if (adresse.trim() == s.erklaererAdresse || !adresseGueltig) return@LaunchedEffect
        delay(700)
        state.setApiKey(ERK_ADRESSE, adresse)
    }
    LaunchedEffect(modell) {
        if (modell.trim() == s.erklaererModell) return@LaunchedEffect
        delay(700)
        state.setApiKey(ERK_MODELL, modell)
    }
    Zugang(ERK_ANBIETER, S.erkTitel, kostenlos = false, gesetzt = s.keyErklaerer.isNotBlank(), kurz = purposeFirstSentence(S.erkZweck)) {
        AccessPurpose(purposeRemainder(S.erkZweck))
        AccessBulletPoints(S.erkPunkte)
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            Chip("Anthropic", !openai) { state.setApiKey(ERK_ANBIETER, app.tryfolio.engine.Erklaerer.ANTHROPIC) }
            Chip(S.erkOpenai, openai) { state.setApiKey(ERK_ANBIETER, app.tryfolio.engine.Erklaerer.OPENAI) }
        }
        if (openai) {
            OutlinedTextField(
                value = adresse,
                onValueChange = { adresse = it.trim().take(200) },
                label = { Text(S.erkAdresse) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            )
            if (!adresseGueltig) Text(S.erkAdresseUngueltig, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            OutlinedTextField(
                value = modell,
                onValueChange = { modell = it.trim().take(80) },
                label = { Text(S.erkModellname) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            )
        } else {
            val aktuell = s.erklaererModell.ifBlank { app.tryfolio.engine.Erklaerer.VORGABE_MODELL }
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                app.tryfolio.engine.Erklaerer.ANTHROPIC_MODELLE.forEach { m ->
                    Chip(m.removePrefix("claude-").substringBefore('-').replaceFirstChar { it.uppercase() }, aktuell == m) { state.setApiKey(ERK_MODELL, m) }
                }
            }
        }
        KeyField(s.keyErklaerer, S.zgKey) { state.setApiKey(ERK_SCHLUESSEL, it) }
        if (!openai) Text(
            S.zgGetKey("Anthropic"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri("https://console.anthropic.com/settings/keys") } }.padding(8.dp),
        )
    }
}

// ID of the SEC contact address in AppState.setApiKey.
const val SEC_KONTAKT = "sec_kontakt"

// Contact address for the SEC: only with it does the app fetch new US insider filings; it is included in the identification of the fetches.
@Composable
private fun SecContact(state: AppState, gespeichert: String) {
    var eingabe by remember(gespeichert) { mutableStateOf(gespeichert) }
    val t = eingabe.trim()
    val gueltig = t.isEmpty() || app.tryfolio.market.SecInsider.identifierOf(t) != null
    LaunchedEffect(t) {
        if (t == gespeichert || !gueltig) return@LaunchedEffect
        delay(700)
        state.setApiKey(SEC_KONTAKT, t)
    }
    Zugang(SEC_KONTAKT, S.zgSecTitel, kostenlos = true, gesetzt = gespeichert.isNotBlank(), kurz = purposeFirstSentence(S.zgPurpose(SEC_KONTAKT))) {
        AccessPurpose(purposeRemainder(S.zgPurpose(SEC_KONTAKT)))
        AccessBulletPoints(S.zgPoints(SEC_KONTAKT))
        OutlinedTextField(
            value = eingabe,
            onValueChange = { eingabe = it.trim().take(120) },
            label = { Text(S.zgSecFeld) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            shape = RoundedCornerShape(Radius.field),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (!gueltig) Text(S.zgSecUngueltig, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    }
}

// ID of the Polymarket address in AppState.setApiKey.
const val POLY_ADRESSE = "poly_adresse"

// Polymarket: only the public address, openly visible. Anything that looks like a private key or seed words
// is discarded immediately and never saved.
@Composable
private fun PolymarketAddress(state: AppState, gespeichert: String) {
    var eingabe by remember { mutableStateOf(gespeichert) }
    var abgewiesen by remember { mutableStateOf(false) }
    val t = eingabe.trim()
    val gueltig = t.isEmpty() || app.tryfolio.market.Prognose.isValidWalletAddress(t)
    LaunchedEffect(t) {
        if (t.lowercase() == gespeichert || !gueltig) return@LaunchedEffect
        delay(700)
        state.setApiKey(POLY_ADRESSE, t)
    }
    Zugang(POLY_ADRESSE, "Polymarket", kostenlos = true, gesetzt = gespeichert.isNotBlank(), kurz = purposeFirstSentence(S.zgPurpose(POLY_ADRESSE))) {
        AccessPurpose(purposeRemainder(S.zgPurpose(POLY_ADRESSE)))
        AccessBulletPoints(S.zgPoints(POLY_ADRESSE))
        OutlinedTextField(
            value = eingabe,
            onValueChange = { neu ->
                abgewiesen = app.tryfolio.market.Prognose.looksLikeSecret(neu)
                eingabe = if (abgewiesen) "" else neu.trim().take(42)
            },
            label = { Text(S.zgPolyAdresse) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            shape = RoundedCornerShape(Radius.field),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        val meldung = when {
            abgewiesen -> S.zgPolyGeheim
            !gueltig -> S.zgPolyUngueltig
            else -> null
        }
        if (meldung != null) Text(meldung, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    }
}

// ID for the secret of the Reddit app in AppState.setApiKey.
const val REDDIT_SECRET = "reddit_secret"

// ID for the secret of the FINRA access (5.94).
const val FINRA_SECRET = "finra_secret"

// Another hidden input field that saves shortly after typing.
@Composable
internal fun KeyField(gespeichert: String, titel: String, speichern: (String) -> Unit) {
    var eingabe by remember { mutableStateOf(gespeichert) }
    var zeigen by remember { mutableStateOf(false) }
    LaunchedEffect(eingabe) {
        if (eingabe.trim() == gespeichert) return@LaunchedEffect
        delay(700)
        speichern(eingabe)
    }
    OutlinedTextField(
        value = eingabe,
        onValueChange = { eingabe = it.trim().take(120) },
        label = { Text(titel) },
        singleLine = true,
        visualTransformation = if (zeigen) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = { TextButton(onClick = { zeigen = !zeigen }) { Text(if (zeigen) S.zgHide else S.zgShow) } },
        shape = RoundedCornerShape(Radius.field),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

// An access as one row with name and state (not set, active with usage, error); purpose, terms and
// input only on expanding. The state of the row is remembered.
@Composable
private fun Zugang(
    key: String, name: String, kostenlos: Boolean, gesetzt: Boolean, fehler: Boolean = false, verbrauch: String? = null,
    anteil: Float? = null,
    // What the service unlocks, one line below the name
    kurz: String? = null,
    inhalt: @Composable ColumnScope.() -> Unit,
) {
    var offen by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(false) }
    val signal = LocalSignal.current
    val zustand = when {
        !gesetzt -> S.zgZustandNein
        fehler -> S.zgZustandFehler
        else -> S.zgZustandJa
    }
    val farbe = when {
        !gesetzt -> MaterialTheme.colorScheme.onSurfaceVariant
        fehler -> MaterialTheme.colorScheme.error
        else -> signal.up
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                if (kurz != null) Text(kurz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!kostenlos) Text(S.zgKostenpflichtig, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Usage in the fetch window as a bar with the number after it
                if (gesetzt && verbrauch != null && anteil != null) {
                    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
                    val balken = if (anteil >= 0.9f) signal.down else AnteilsFarben.sequenceOf(0)
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.Canvas(Modifier.weight(1f).height(5.dp)) {
                            val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2, size.height / 2)
                            drawRoundRect(spur, cornerRadius = r)
                            val w = size.width * anteil.coerceIn(0f, 1f)
                            if (w > 0f) drawRoundRect(balken, size = androidx.compose.ui.geometry.Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(verbrauch, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(zustand, style = MaterialTheme.typography.labelLarge, color = farbe, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
            ExpandArrow(offen)
        }
        if (offen) {
            inhalt()
            Spacer(Modifier.height(8.dp))
        }
        SeparatorLine(Modifier, thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

// The first sentence of a purpose stands as a line below the name (what the access unlocks), the rest expands
private fun purposeFirstSentence(zweck: String): String = zweck.substringBefore(". ").let { if (it.endsWith(".")) it else "$it." }

private fun purposeRemainder(zweck: String): String = if (". " in zweck) zweck.substringAfter(". ") else ""

@Composable
private fun AccessPurpose(text: String) {
    if (text.isBlank()) return
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
}

// Bullet points, one line per point; wrapping points stay indented behind the bullet.
@Composable
private fun AccessBulletPoints(punkte: List<String>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        punkte.forEach { p ->
            Row(Modifier.padding(vertical = 1.dp)) {
                Text("•", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(14.dp))
                Text(p, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
