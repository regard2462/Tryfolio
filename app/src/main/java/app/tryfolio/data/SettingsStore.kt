package app.tryfolio.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update

// Default is dark.
enum class Appearance { SYSTEM, LIGHT, DARK, SEPIA }

enum class Lang(val code: String) {
    DE("de"), EN("en");

    companion object {
        // System language: German if the device is set to German, otherwise English.
        fun system(): Lang = if (java.util.Locale.getDefault().language == "de") DE else EN
    }
}

// Levels of notifications about new headlines (Settings.newsMitteilung).
const val MITTEILUNG_WICHTIGE = "wichtige"
const val MITTEILUNG_ALLE = "alle"
const val MITTEILUNG_AUS = "aus"
// Only headlines of the own feeds, own feeds and important reports, only chosen sources (5.96).
const val MITTEILUNG_EIGENE = "eigene"
const val MITTEILUNG_EIGENE_WICHTIGE = "eigene_wichtige"
const val MITTEILUNG_QUELLEN = "quellen"

data class Settings(
    val appearance: Appearance = Appearance.DARK,
    // Fixed language choice; applies only if languageAuto is off.
    val language: Lang = Lang.DE,
    // Follow the system language.
    val languageAuto: Boolean = true,
    val refreshSeconds: Int = 15,
    // Own interest rate on cash, in hundredths of a percent (225 = 2.25 %). Applies if interestAuto is off.
    val interestBps: Int = 200,
    // Have the interest rate automatically follow the ECB deposit rate (default).
    val interestAuto: Boolean = true,
    // Last loaded ECB deposit rate in hundredths of a percent, time of the fetch and start of validity.
    val ecbBps: Int = 0,
    val ecbFetchedAt: Long = 0L,
    val ecbSince: String = "",
    val lastMaintainDay: Long = 0L,
    val lastInterestDay: Long = 0L,
    val onboarded: Boolean = false,
    // After setting up a new installation show the quick guide once.
    val guidePending: Boolean = false,
    val metric: Metric = Metric.TODAY_PCT,
    val watchMetric: WatchMetric = WatchMetric.TODAY_PCT,
    // Trading spread in basis points (100 bp = 1 %).
    val spreadStockBps: Int = 20,
    val spreadDerivativeBps: Int = 50,
    // Display name; the initial is in the avatar.
    val ownerName: String = "",
    val hideBalances: Boolean = false,
    val shakeToHide: Boolean = false,
    val notifications: Boolean = true,
    // Chart in green/red instead of neutral.
    val coloredChart: Boolean = false,
    // Tiles of the home page stacked (two per row) instead of as a row to swipe.
    val kachelRaster: Boolean = true,
    // Company logos in color (default) or black and white (0.79).
    val logosFarbig: Boolean = true,
    // Logos and letter fallback round (default) or as a rounded square; separators between list rows on or off.
    val logoRund: Boolean = true,
    val trennlinien: Boolean = false,
    // Remove the background of single-color logos (default: keep).
    val logoHintergrundEntfernen: Boolean = false,
    // Choice „Alle“ (all) of the dividend dates and quarterly figures (0.68); applies on the page and in the preview in the Bewegungen tab.
    val dividendenAlle: Boolean = false,
    val quartalszahlenAlle: Boolean = false,
    // Indicators in the price chart of the security page; all off at first.
    val indSma50: Boolean = false,
    val indSma200: Boolean = false,
    val indRsi: Boolean = false,
    val indBollinger: Boolean = false,
    val indMacd: Boolean = false,
    val indStoch: Boolean = false,
    val indAtr: Boolean = false,
    val indObv: Boolean = false,
    val indIchimoku: Boolean = false,
    val indSar: Boolean = false,
    val indKerzen: Boolean = false,
    val indKreuz: Boolean = false,
    // Tax allowance (Freistellungsauftrag) in EUR; 0 = not set up.
    val allowance: Double = 0.0,
    val taxId: String = "",
    // Self-entered news feeds: per line name, tab, address.
    val newsEigene: String = "",
    // Switched-off news sources, keys separated by commas.
    val newsAus: String = "",
    // [0.81] Switched-off data sources (engine/Quellenrang), keys separated by commas; empty = all on.
    val datenquellenAus: String = "",
    // Sources with an unofficial interface or restricted terms (engine/Quellenrang, zustimmung): keys separated by
    // commas for which the user has confirmed the notice; empty = all off. quellenHinweisGesehen: the one-time notice has run.
    val quellenZustimmung: String = "",
    val quellenHinweisGesehen: Boolean = false,
    // Markers hidden in the trading calendar (TradeCalendar.Art.schluessel separated by commas); empty = everything on.
    val kalenderAus: String = "",
    // Own feeds as categories of the news page (5.96), storage text of EigenerFeed.text.
    val newsFeedKategorien: String = "",
    // Sources for notifications with MITTEILUNG_QUELLEN (5.96): one key per line.
    val newsMeldeQuellen: String = "",
    // Up to this time headlines count as read (last opening of the news page).
    val newsGelesenBis: Long = 0L,
    // Notifications about new headlines: „wichtige“ (only the marked ones, default), „alle“ or „aus“.
    val newsMitteilung: String = MITTEILUNG_WICHTIGE,
    // Headlines up to this time have been notified or were already known; 0 = never checked yet.
    val newsGemeldetBis: Long = 0L,
    // Securities already notified as much discussed on Reddit: „Kuerzel:Tag“ separated by commas.
    val redditGemeldet: String = "",
    // Remembered headlines: per line time, link, title, source (separated by tabs).
    val newsGemerkt: String = "",
    // Most recently notified headlines (5.94): per line time and title separated by a tab, so that the same story in
    // different wording is not notified again.
    val newsGemeldeteTitel: String = "",
    // Headlines of the last summary notifications under their mark (engine/SammelMitteilung), so that a tap shows all
    val newsSammel: String = "",
    // Copytrading: followed persons and investors, per line „k:<Schluessel>“ or „i:<id>“.
    val copyGefolgt: String = "",
    // Last seen filing per followed one: lines „<Schluessel>, Tabulator, <Meldung>“.
    val copyGesehen: String = "",
    // Notifications in copytrading: persons with bell, per line one key as in copyGefolgt.
    val copyGlocke: String = "",
    // Only read, without effect.
    val copyGlockeUebernommen: Boolean = false,
    // Only read, without effect.
    val anzeigeUsd: Boolean = false,
    // Level of the display: 0 chosen currency, then US dollar and euro (app.tryfolio.ui.Fmt.stufen).
    val anzeigeStufe: Int = 0,
    // Last known rate, US dollars per euro, so that the display is right at startup even without network.
    val usdJeEuro: Double = 0.0,
    // Country of the user (ISO code, app.tryfolio.engine.Regionen); empty = Germany.
    val land: String = "",
    // Own tax rate in percent for the part of the tax that depends on income (Steuerland); negative = default of the country.
    val steuerSatz: Double = -1.0,
    // Currency of the display. Booking is in euros; anzeigeUsd switches to the second currency (US dollar, with
    // US dollar as currency to euro).
    val waehrung: String = "EUR",
    // Last known rate of waehrung per euro, for startup without network; 0 = none yet.
    val waehrungJeEuro: Double = 0.0,
    // Trading hours: home exchange of the country, own or around the clock (app.tryfolio.engine.MarketHours).
    val handelszeiten: String = "land",
    // Own trading hours on weekdays, minutes after midnight local time.
    val handelVon: Int = 8 * 60,
    val handelBis: Int = 22 * 60,
    // Is emptied at startup (AppState.cleanUpVault).
    val broker: String = "",
    // Own keys for services with login. They stay on the device, go only to the respective provider
    // and are not contained in backups.
    val keyGuardian: String = "",
    val keyFinnhub: String = "",
    val keyAlphaVantage: String = "",
    val keyDeepl: String = "",
    val keyFec: String = "",
    val keyUspto: String = "",
    // Key of the Open Data Portal of the US Department of Labor (OSHA penalties), free after registration
    val keyDol: String = "",
    // Key for the EU gas storage (GIE AGSI+), free after registration (5.92)
    val keyAgsi: String = "",
    // OpenDART (South Korea): key for the insider filings of Korean stocks
    val keyDart: String = "",
    // Token of the ENTSO-E Transparency Platform (European electricity prices), free after registration
    val keyEntsoe: String = "",
    // Own token for Metaculus (prediction markets); without a token the source stays off
    val keyMetaculus: String = "",
    // Public Polymarket address (0x and 40 characters); only for reading the own positions.
    val polyAdresse: String = "",
    // Contact address for fetches at the SEC (Form 4); the SEC requires it in the identifier. Empty: no fetch.
    val secKontakt: String = "",
    val secKontaktErzeugt: Boolean = false,
    // Reddit: client ID of an own app at Reddit and, for „script“ or „web app“, its secret.
    val keyRedditId: String = "",
    val keyRedditSecret: String = "",
    // 5.92 Further sources: token from CourtListener (financial disclosures of US federal judges) and for the search at
    // Bluesky handle and app password (never the main password, only the form xxxx-xxxx-xxxx-xxxx is stored).
    val keyCourtListener: String = "",
    // 5.94 FINRA: client ID and secret of an own API access (Public Credential).
    val keyFinraId: String = "",
    val keyFinraSecret: String = "",
    // 5.95 Sources: key from EODHD for news on the page of a security.
    val keyEodhd: String = "",
    val keyFmp: String = "",
    // Key from Massive: fallback for prices of US securities.
    val keyMassive: String = "",
    // Keys from Tiingo and Twelve Data: further fallbacks for prices of US securities.
    val keyTiingo: String = "",
    val keyTwelveData: String = "",
    val bskyHandle: String = "",
    val bskyAppPasswort: String = "",
    // [0.77] Explainer assistant: provider ("anthropic" or "openai" for an OpenAI-compatible address), base address (only
    // OpenAI-compatible), model name (empty: provider's default) and the own key, which is in the vault.
    val erklaererAnbieter: String = "anthropic",
    val erklaererAdresse: String = "",
    val erklaererModell: String = "",
    val keyErklaerer: String = "",
    // [0.78] Flex report of Interactive Brokers: token and query number (both in the vault), reconciliation at startup
    // (off by default) and time of the last fetch at startup.
    val flexToken: String = "",
    val flexAbfrage: String = "",
    val flexBeimStart: Boolean = false,
    val flexZuletzt: Long = 0L,
    // Notification of a new version of the app.
    val updateHinweis: Boolean = true,
    // Last check for a new version and whether it got a response.
    val updateGeprueft: Long = 0L,
    val updateOk: Boolean = false,
    // Newer version than this app with the download page; empty if none is known.
    val updateFassung: String = "",
    val updateLink: String = "",
    // Most recently notified version; each is notified only once.
    val updateGemeldet: String = "",
    // Advanced chart: drawings per security as JSON (app.tryfolio.engine.ChartZeichnungen).
    val chartZeichnungen: String = "",
    // Advanced chart: switched-on indicators, separated by commas.
    val chartIndikatoren: String = "volumen",
    // Advanced chart: remembered comparison per security (app.tryfolio.engine.ChartVergleich).
    val chartVergleich: String = "",
    // Advanced chart: chosen representation „linie“, „kerzen“ or „heikin“; empty as long as nothing is chosen (then
    // Heikin-Ashi, see ChartLayout.art).
    val chartArtWahl: String = "",
    // Advanced chart: events (quarterly figures, 8-K, insiders, 13D/13G, analysts, dividend, split) as markers; off by default.
    val chartEreignisse: Boolean = false,
    // Yahoo live stream (WebSocket) as price source, unofficial; off by default.
    val yahooStrom: Boolean = false,
    // Order of the house ranking (Haeuserliste.Sortierung); empty = hit rate.
    val haeuserSortierung: String = "",
    // Securities in the widget „Werte“, separated by commas; empty = the first six of the watchlist.
    val widgetWerte: String = "",
    // Test portfolio of the crash test (Testdepot.speichern); applies only there.
    val crashTestdepot: String = "",
    // Screenshots: Bildschirmfotos.ERLAUBT, Bildschirmfotos.SCHLUESSEL (default) or Bildschirmfotos.GESPERRT.
    val screenshots: String = Bildschirmfotos.SCHLUESSEL,
    // Daily review in the evening and weekly review on Friday.
    val tagesrueckblick: Boolean = true,
    // Since 5.93: notification for the daily and weekly review; off by default. The reviews themselves are controlled by tagesrueckblick.
    val rueckblickMitteilung: Boolean = false,
    // 0.88: morning report (weekdays in the morning) and week preview (Mondays) as notification; off by default. berichtZuletzt: per kind the day of the
    // last notification as "morgen=Tag;woche=Montag" (days since 1970), so that nothing comes twice.
    val morgenBericht: Boolean = false,
    val wochenVorschau: Boolean = false,
    val berichtZuletzt: String = "",
    // 0.88: hide promo and advertising in the news (off by default), host blocking of the page view for ads and trackers (on by default)
    val newsPromoAus: Boolean = false,
    val leserWerbeSperre: Boolean = true,
    // 0.68: time of the daily review in minutes since midnight (Tagesrueckblick.UHRZEITEN).
    val rueckblickMinute: Int = app.tryfolio.engine.Tagesrueckblick.AB_MINUTE,
    // 0.88: prices in the notification bar (Android only), off by default; up to three symbols, separated by commas (KursLeiste).
    val kursLeisteAn: Boolean = false,
    val kursLeisteWerte: String = "",
    // 0.88: radar, quiet hours, reminders and snoozed securities of the alerts as one text (AlarmEinstellung.lesen).
    val alarmEinst: String = "",
    // 0.88: background of the text view of articles (LeseHintergrund.Art.kennung), empty = design of the app
    val leseHintergrund: String = "",
    // 0.88: view per watchlist (WatchAnsicht): metric and layout
    val watchAnsicht: String = "",
    // 0.68: kinds of notifications (Mitteilungsarten); on by default.
    val mitteilungDepot: Boolean = true,
    val mitteilungAlarme: Boolean = true,
    val mitteilungCopy: Boolean = true,
    // 0.73: notification "Betrifft dein Depot" (WeltMeldung)
    val mitteilungWelt: Boolean = true,
    // 0.68: level of the news notifications before switching off, for switching back on.
    val newsMitteilungZuletzt: String = MITTEILUNG_WICHTIGE,
    // Since 5.92: currencies when tapping an amount (app.tryfolio.engine.Waehrungsfolge), empty = default.
    val waehrungFolge: String = "",
    // Since 5.92: automatically reinvest dividends in the practice portfolio (selectable differently per position).
    val divWiederanlage: Boolean = false,
    // Since 0.88: Form W-8BEN is on file with the broker (US withholding tax then 15 % instead of 30 %), default on
    val w8ben: Boolean = true,
    // Since 0.68: in English „Wichtigste“ shows only English headlines (tab, widget, notifications, review).
    val newsWichtigEnglisch: Boolean = true,
    // Since 0.79: colored category labels in the „Wichtigste“ tab; off by default (plain as before)
    val newsWichtigFarbig: Boolean = false,
    // Since 0.78: in English only English news sources (Rss.Quelle.sprache); own feeds remain.
    val newsNurEnglisch: Boolean = true,
    // Confirmed once (5.94): reports of US representatives, senators and government only privately under 5 U.S.C. 13107.
    val ok13107: Boolean = false,
    // Confirmed once (5.95): Investegate only for private investors and only personal use.
    val okInvestegate: Boolean = false,
    // Search history (0.68, app.tryfolio.engine.Suchverlauf): stays on the device and is not in backups.
    val suchverlauf: String = "",
    // History fully off: nothing is remembered any more and the section in the search disappears.
    val suchverlaufAus: Boolean = false,
    // [0812] Most recently opened tool bundles, newest first, separated by commas (engine/ListenAuswahl)
    val werkzeugZuletzt: String = "",
    // [0812] Selection in the quarterly calendar: empty (Bekannte or Alle according to quartalszahlenAlle), SP500, NDX100 or MERKLISTE
    val quartalszahlenWahl: String = "",
    // 0.76: own categories and target weights in rebalancing as JSON (app.tryfolio.engine.Kategorien).
    val kategorien: String = "",
    // 0.84: method of cost basis on sales (FIFO, LIFO, HIFO, DURCHSCHNITT).
    val kostenbasis: String = app.tryfolio.engine.KostenbasisMethode.FIFO.name,
    // [0.85] Percent mode (portfolio shares instead of money amounts) and large fetches only on Wi-Fi.
    val prozentModus: Boolean = false,
    val nurWlan: Boolean = false,
    // [0.90] Equity risk premium of the valuation models: off = fixed 5 %, on = implied premium by Damodaran (engine/Kapitalkosten.kt)
    val erpDamodaran: Boolean = false,
    // [0.90] Share of the excess return that remains from year to year in the residual income, in percent: 80, 90 (default) or 100 (S-RIM)
    val residualBleibtProzent: Int = 90,
    // [0.90] Target yield of the Bazin price ceiling in percent (5, 6 default, 7 or 8)
    val bazinZielProzent: Int = 6,
    // [0.90] Stock-based compensation in the free cash flow of the valuation models: 0 automatic (default), 1 always deduct, 2 never (engine/Aktienverguetung.kt)
    val sbcModus: Int = 0,
) {
    // Own feeds as pairs of name to address.
    val eigeneFeeds: List<Pair<String, String>>
        get() = newsEigene.lines().mapNotNull { z ->
            val teile = z.split('\t')
            if (teile.size == 2 && teile[1].isNotBlank()) teile[0] to teile[1] else null
        }

    // Effective language of the UI.
    val sprache: Lang get() = if (languageAuto) Lang.system() else language

    // „Wichtigste“ only with English headlines: in English, unless switched off.
    val wichtigNurEnglisch: Boolean get() = sprache == Lang.EN && newsWichtigEnglisch

    // Only English sources: in English, unless switched off; without effect in German.
    val nurEnglischeQuellen: Boolean get() = sprache == Lang.EN && newsNurEnglisch

    val quellenAus: Set<String> get() = app.tryfolio.market.Rss.disabledSources(newsAus)

    // Effective interest rate in percent.
    val interestPct: Double get() = (if (interestAuto && ecbBps > 0) ecbBps else interestBps) / 100.0

    // Effective cost basis method (fallback to FIFO).
    val kostenbasisMethode: app.tryfolio.engine.KostenbasisMethode
        get() = runCatching { app.tryfolio.engine.KostenbasisMethode.valueOf(kostenbasis) }
            .getOrDefault(app.tryfolio.engine.KostenbasisMethode.FIFO)
}

// Read bells. Before the marker, bells that are also followed are dropped (keys k: or i:).
// All others stay.
fun readBells(glocke: String, gefolgt: String, marker: Boolean): String {
    if (marker) return glocke
    val gef = gefolgt.lines().map { it.trim() }.toSet()
    return glocke.lines().map { it.trim() }.filter { it.isNotEmpty() }
        .filterNot { (it.startsWith("k:") || it.startsWith("i:")) && it in gef }
        .joinToString("\n")
}

// Notification for the review: before the marker always off, afterwards the stored choice (default off).
fun readReviewNotification(gespeichert: Boolean?, marker: Boolean): Boolean =
    if (!marker) false else gespeichert ?: false

// Settings in a DataStore; Android and desktop each create it themselves.
class SettingsStore(
    private val dataStore: DataStore<Preferences>,
    tresor: TresorSpeicher = PlattformTresor,
) {

    private object K {
        val DARK = booleanPreferencesKey("dark")
        val FOLLOW = booleanPreferencesKey("follow_system")
        val APPEARANCE = stringPreferencesKey("appearance")
        val LANGUAGE = stringPreferencesKey("language")
        val LANGUAGE_AUTO = booleanPreferencesKey("language_auto")
        val REFRESH = intPreferencesKey("refresh")
        val INTEREST = intPreferencesKey("interest")
        val INTEREST_BPS = intPreferencesKey("interest_bps")
        val INTEREST_AUTO = booleanPreferencesKey("interest_auto")
        val ECB_BPS = intPreferencesKey("ecb_bps")
        val ECB_AT = longPreferencesKey("ecb_at")
        val ECB_SINCE = stringPreferencesKey("ecb_since")
        val LAST_DAY = longPreferencesKey("last_day")
        val LAST_INTEREST = longPreferencesKey("last_interest")
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val GUIDE_PENDING = booleanPreferencesKey("guide_pending")
        val METRIC = stringPreferencesKey("metric")
        val WATCH_METRIC = stringPreferencesKey("watch_metric")
        val SPREAD_STOCK = intPreferencesKey("spread_stock")
        val SPREAD_DERIV = intPreferencesKey("spread_deriv")
        val OWNER = stringPreferencesKey("owner")
        val IBAN = stringPreferencesKey("iban")
        val PIN = stringPreferencesKey("pin_hash")
        val HIDE = booleanPreferencesKey("hide_balances")
        val SHAKE = booleanPreferencesKey("shake_to_hide")
        val NOTIFY = booleanPreferencesKey("notifications")
        val COLORED = booleanPreferencesKey("colored_chart")
        val KACHEL_RASTER = booleanPreferencesKey("kachel_raster")
        val LOGOS_FARBIG = booleanPreferencesKey("logos_farbig")
        val LOGO_RUND = booleanPreferencesKey("logo_rund")
        val TRENNLINIEN = booleanPreferencesKey("trennlinien")
        val LOGO_HINTERGRUND_ENTFERNEN = booleanPreferencesKey("logo_hintergrund_entfernen")
        val DIVIDENDEN_ALLE = booleanPreferencesKey("dividenden_alle")
        val QUARTALSZAHLEN_ALLE = booleanPreferencesKey("quartalszahlen_alle")
        val IND_SMA50 = booleanPreferencesKey("ind_sma50")
        val IND_SMA200 = booleanPreferencesKey("ind_sma200")
        val IND_RSI = booleanPreferencesKey("ind_rsi")
        val IND_BB = booleanPreferencesKey("ind_bollinger")
        val IND_MACD = booleanPreferencesKey("ind_macd")
        val IND_STOCH = booleanPreferencesKey("ind_stoch")
        val IND_ATR = booleanPreferencesKey("ind_atr")
        val IND_OBV = booleanPreferencesKey("ind_obv")
        val IND_ICHIMOKU = booleanPreferencesKey("ind_ichimoku")
        val IND_SAR = booleanPreferencesKey("ind_sar")
        val IND_KERZEN = booleanPreferencesKey("ind_kerzen")
        val IND_KREUZ = booleanPreferencesKey("ind_kreuz")
        val ALLOWANCE = doublePreferencesKey("allowance")
        val TAX_ID = stringPreferencesKey("tax_id")
        val NEWS_EIGENE = stringPreferencesKey("news_eigene")
        val NEWS_AUS = stringPreferencesKey("news_aus")
        val DATENQUELLEN_AUS = stringPreferencesKey("datenquellen_aus")
        val QUELLEN_ZUSTIMMUNG = stringPreferencesKey("quellen_zustimmung")
        val QUELLEN_HINWEIS_GESEHEN = booleanPreferencesKey("quellen_hinweis_gesehen")
        val KALENDER_AUS = stringPreferencesKey("kalender_aus")
        val NEWS_FEED_KATEGORIEN = stringPreferencesKey("news_feed_kategorien")
        val NEWS_MELDE_QUELLEN = stringPreferencesKey("news_melde_quellen")
        val NEWS_GELESEN = longPreferencesKey("news_gelesen")
        val NEWS_MITTEILUNG = stringPreferencesKey("news_mitteilung")
        val LAND = stringPreferencesKey("land")
        val STEUER_SATZ = doublePreferencesKey("steuer_satz")
        val ANZEIGE_STUFE = intPreferencesKey("anzeige_stufe")
        val WAEHRUNG = stringPreferencesKey("waehrung")
        val WAEHRUNG_JE_EURO = doublePreferencesKey("waehrung_je_euro")
        val HANDELSZEITEN = stringPreferencesKey("handelszeiten")
        val HANDEL_VON = intPreferencesKey("handel_von")
        val HANDEL_BIS = intPreferencesKey("handel_bis")
        val BROKER = stringPreferencesKey("broker")
        val NEWS_GEMELDET = longPreferencesKey("news_gemeldet")
        val REDDIT_GEMELDET = stringPreferencesKey("reddit_gemeldet")
        val NEWS_GEMERKT = stringPreferencesKey("news_gemerkt")
        val NEWS_GEMELDETE_TITEL = stringPreferencesKey("news_gemeldete_titel")
        val NEWS_SAMMEL = stringPreferencesKey("news_sammel")
        val COPY_GEFOLGT = stringPreferencesKey("copy_gefolgt")
        val COPY_GESEHEN = stringPreferencesKey("copy_gesehen")
        val COPY_GLOCKE = stringPreferencesKey("copy_glocke")
        val CHART_ZEICHNUNGEN = stringPreferencesKey("chart_zeichnungen")
        val CHART_INDIKATOREN = stringPreferencesKey("chart_indikatoren")
        val CHART_VERGLEICH = stringPreferencesKey("chart_vergleich")
        val CHART_ART = stringPreferencesKey("chart_art")
        val CHART_ART_WAHL = stringPreferencesKey("chart_art_wahl")
        val CHART_EREIGNISSE = booleanPreferencesKey("chart_ereignisse")
        val YAHOO_STROM = booleanPreferencesKey("yahoo_strom")
        val HAEUSER_SORTIERUNG = stringPreferencesKey("haeuser_sortierung")
        val WIDGET_WERTE = stringPreferencesKey("widget_werte")
        val CRASH_TESTDEPOT = stringPreferencesKey("crash_testdepot")
        val SCREENSHOTS = stringPreferencesKey("screenshots")
        val TAGESRUECKBLICK = booleanPreferencesKey("tagesrueckblick")
        val RUECKBLICK_MITTEILUNG = booleanPreferencesKey("rueckblick_mitteilung")
        val MORGEN_BERICHT = booleanPreferencesKey("morgen_bericht")
        val WOCHEN_VORSCHAU = booleanPreferencesKey("wochen_vorschau")
        val BERICHT_ZULETZT = stringPreferencesKey("bericht_zuletzt")
        val NEWS_PROMO_AUS = booleanPreferencesKey("news_promo_aus")
        val LESER_WERBESPERRE = booleanPreferencesKey("leser_werbesperre")
        val RUECKBLICK_MINUTE = intPreferencesKey("rueckblick_minute")
        val KURS_LEISTE_AN = booleanPreferencesKey("kurs_leiste_an")
        val KURS_LEISTE_WERTE = stringPreferencesKey("kurs_leiste_werte")
        val ALARM_EINST = stringPreferencesKey("alarm_einst")
        val LESE_HINTERGRUND = stringPreferencesKey("lese_hintergrund")
        val WATCH_ANSICHT = stringPreferencesKey("watch_ansicht")
        val MITTEILUNG_DEPOT = booleanPreferencesKey("mitteilung_depot")
        val MITTEILUNG_ALARME = booleanPreferencesKey("mitteilung_alarme")
        val MITTEILUNG_COPY = booleanPreferencesKey("mitteilung_copy")
        val MITTEILUNG_WELT = booleanPreferencesKey("mitteilung_welt")
        val NEWS_MITTEILUNG_ZULETZT = stringPreferencesKey("news_mitteilung_zuletzt")
        // Set as soon as settings have been saved: from then on bells and review notification apply as stored.
        val GLOCKE_593 = booleanPreferencesKey("glocke_593")
        val COPY_GLOCKE_UEBERNOMMEN = booleanPreferencesKey("copy_glocke_uebernommen")
        val ANZEIGE_USD = booleanPreferencesKey("anzeige_usd")
        val USD_JE_EURO = doublePreferencesKey("usd_je_euro")
        val KEY_GUARDIAN = stringPreferencesKey("key_guardian")
        val KEY_FINNHUB = stringPreferencesKey("key_finnhub")
        val KEY_ALPHAVANTAGE = stringPreferencesKey("key_alphavantage")
        val KEY_DEEPL = stringPreferencesKey("key_deepl")
        val KEY_FEC = stringPreferencesKey("key_fec")
        val KEY_USPTO = stringPreferencesKey("key_uspto")
        val KEY_DOL = stringPreferencesKey("key_dol")
        val KEY_AGSI = stringPreferencesKey("key_agsi")
        val KEY_ENTSOE = stringPreferencesKey("key_entsoe")
        val KEY_METACULUS = stringPreferencesKey("key_metaculus")
        val POLY_ADRESSE = stringPreferencesKey("poly_adresse")
        val SEC_KONTAKT = stringPreferencesKey("sec_kontakt")
        val SEC_KONTAKT_ERZEUGT = booleanPreferencesKey("sec_kontakt_erzeugt")
        val KEY_REDDIT_ID = stringPreferencesKey("key_reddit_id")
        val KEY_REDDIT_SECRET = stringPreferencesKey("key_reddit_secret")
        val KEY_COURTLISTENER = stringPreferencesKey("key_courtlistener")
        val KEY_FINRA_ID = stringPreferencesKey("key_finra_id")
        val KEY_FINRA_SECRET = stringPreferencesKey("key_finra_secret")
        val ERKLAERER_ANBIETER = stringPreferencesKey("erklaerer_anbieter")
        val ERKLAERER_ADRESSE = stringPreferencesKey("erklaerer_adresse")
        val ERKLAERER_MODELL = stringPreferencesKey("erklaerer_modell")
        val KEY_ERKLAERER = stringPreferencesKey("key_erklaerer")
        val FLEX_TOKEN = stringPreferencesKey("flex_token")
        val FLEX_ABFRAGE = stringPreferencesKey("flex_abfrage")
        val FLEX_BEIM_START = booleanPreferencesKey("flex_beim_start")
        val FLEX_ZULETZT = longPreferencesKey("flex_zuletzt")
        val KEY_EODHD = stringPreferencesKey("key_eodhd")
        val KEY_MASSIVE = stringPreferencesKey("key_massive")
        val KEY_TIINGO = stringPreferencesKey("key_tiingo")
        val KEY_FMP = stringPreferencesKey("key_fmp")
        val KEY_TWELVEDATA = stringPreferencesKey("key_twelvedata")
        val KEY_DART = stringPreferencesKey("key_dart")
        val BSKY_HANDLE = stringPreferencesKey("bsky_handle")
        val BSKY_APP_PASSWORT = stringPreferencesKey("bsky_app_passwort")
        val UPDATE_HINWEIS = booleanPreferencesKey("update_hinweis")
        val UPDATE_GEPRUEFT = longPreferencesKey("update_geprueft")
        val UPDATE_OK = booleanPreferencesKey("update_ok")
        val UPDATE_FASSUNG = stringPreferencesKey("update_fassung")
        val UPDATE_LINK = stringPreferencesKey("update_link")
        val UPDATE_GEMELDET = stringPreferencesKey("update_gemeldet")
        // Set as soon as the privacy switches have been reset to off once.
        val DEFAULTS_23 = booleanPreferencesKey("defaults_23")
        val DEFAULTS_48 = booleanPreferencesKey("defaults_48")
        // Set since 5.93 as soon as settings have been saved: from then on the stored level of the
        // news notifications applies, also „aus“.
        val DEFAULTS_593 = booleanPreferencesKey("defaults_593")
        val WAEHRUNG_FOLGE = stringPreferencesKey("waehrung_folge")
        val DIV_WIEDERANLAGE = booleanPreferencesKey("div_wiederanlage")
        val W8BEN = booleanPreferencesKey("w8ben")
        val NEWS_WICHTIG_ENGLISCH = booleanPreferencesKey("news_wichtig_englisch")
        val NEWS_WICHTIG_FARBIG = booleanPreferencesKey("news_wichtig_farbig")
        val NEWS_NUR_ENGLISCH = booleanPreferencesKey("news_nur_englisch")
        val OK_13107 = booleanPreferencesKey("ok_13107")
        val OK_INVESTEGATE = booleanPreferencesKey("ok_investegate")
        val SUCHVERLAUF = stringPreferencesKey("suchverlauf")
        val SUCHVERLAUF_AUS = booleanPreferencesKey("suchverlauf_aus")
        val WERKZEUG_ZULETZT = stringPreferencesKey("werkzeug_zuletzt")
        val QUARTALSZAHLEN_WAHL = stringPreferencesKey("quartalszahlen_wahl")
        val KATEGORIEN = stringPreferencesKey("kategorien")
        val KOSTENBASIS = stringPreferencesKey("kostenbasis")
        val PROZENT_MODUS = booleanPreferencesKey("prozent_modus")
        val NUR_WLAN = booleanPreferencesKey("nur_wlan")
        val ERP_DAMODARAN = booleanPreferencesKey("erp_damodaran")
        val RESIDUAL_BLEIBT = intPreferencesKey("residual_bleibt")
        val BAZIN_ZIEL = intPreferencesKey("bazin_ziel")
        val SBC_MODUS = intPreferencesKey("sbc_modus")
    }

    // [Sicherheit 0.71] These details are secrets and are stored encrypted in the platform's vault, not in
    // plain text in the settings file: API keys, app password of Bluesky and the tax ID. Public details
    // (client IDs, handle, SEC contact address) stay in the file. The vault name per field is here; without
    // an available vault the file applies as before.
    private object G {
        const val GUARDIAN = "schluessel_guardian"
        const val FINNHUB = "schluessel_finnhub"
        const val ALPHAVANTAGE = "schluessel_alphavantage"
        const val DEEPL = "schluessel_deepl"
        const val FEC = "schluessel_fec"
        const val USPTO = "schluessel_uspto"
        const val DOL = "schluessel_dol"
        const val AGSI = "schluessel_agsi"
        const val ENTSOE = "schluessel_entsoe"
        const val METACULUS = "schluessel_metaculus"
        const val REDDIT_SECRET = "schluessel_reddit_secret"
        const val COURTLISTENER = "schluessel_courtlistener"
        const val FINRA_SECRET = "schluessel_finra_secret"
        const val EODHD = "schluessel_eodhd"
        const val MASSIVE = "schluessel_massive"
        const val TIINGO = "schluessel_tiingo"
        const val FMP = "schluessel_fmp"
        const val TWELVEDATA = "schluessel_twelvedata"
        const val DART = "schluessel_dart"
        const val BSKY_PASSWORT = "schluessel_bsky_passwort"
        const val STEUER_ID = "schluessel_steuer_id"
        const val ERKLAERER = "schluessel_erklaerer"
        const val FLEX_TOKEN = "schluessel_flex_token"
        const val FLEX_ABFRAGE = "schluessel_flex_abfrage"
    }

    // [Sicherheit 0.71] The secret fields (since 0.78 with token and query number of the Flex report): vault name, old plain text key, access to Settings
    private val lager = GeheimnisLager(
        tresor,
        listOf(
            GeheimFeld(G.GUARDIAN, K.KEY_GUARDIAN, { it.keyGuardian }, { s, v -> s.copy(keyGuardian = v) }),
            GeheimFeld(G.FINNHUB, K.KEY_FINNHUB, { it.keyFinnhub }, { s, v -> s.copy(keyFinnhub = v) }),
            GeheimFeld(G.ALPHAVANTAGE, K.KEY_ALPHAVANTAGE, { it.keyAlphaVantage }, { s, v -> s.copy(keyAlphaVantage = v) }),
            GeheimFeld(G.DEEPL, K.KEY_DEEPL, { it.keyDeepl }, { s, v -> s.copy(keyDeepl = v) }),
            GeheimFeld(G.FEC, K.KEY_FEC, { it.keyFec }, { s, v -> s.copy(keyFec = v) }),
            GeheimFeld(G.USPTO, K.KEY_USPTO, { it.keyUspto }, { s, v -> s.copy(keyUspto = v) }),
            GeheimFeld(G.DOL, K.KEY_DOL, { it.keyDol }, { s, v -> s.copy(keyDol = v) }),
            GeheimFeld(G.AGSI, K.KEY_AGSI, { it.keyAgsi }, { s, v -> s.copy(keyAgsi = v) }),
            GeheimFeld(G.ENTSOE, K.KEY_ENTSOE, { it.keyEntsoe }, { s, v -> s.copy(keyEntsoe = v) }),
            GeheimFeld(G.METACULUS, K.KEY_METACULUS, { it.keyMetaculus }, { s, v -> s.copy(keyMetaculus = v) }),
            GeheimFeld(G.REDDIT_SECRET, K.KEY_REDDIT_SECRET, { it.keyRedditSecret }, { s, v -> s.copy(keyRedditSecret = v) }),
            GeheimFeld(G.COURTLISTENER, K.KEY_COURTLISTENER, { it.keyCourtListener }, { s, v -> s.copy(keyCourtListener = v) }),
            GeheimFeld(G.FINRA_SECRET, K.KEY_FINRA_SECRET, { it.keyFinraSecret }, { s, v -> s.copy(keyFinraSecret = v) }),
            GeheimFeld(G.EODHD, K.KEY_EODHD, { it.keyEodhd }, { s, v -> s.copy(keyEodhd = v) }),
            GeheimFeld(G.MASSIVE, K.KEY_MASSIVE, { it.keyMassive }, { s, v -> s.copy(keyMassive = v) }),
            GeheimFeld(G.TIINGO, K.KEY_TIINGO, { it.keyTiingo }, { s, v -> s.copy(keyTiingo = v) }),
            GeheimFeld(G.FMP, K.KEY_FMP, { it.keyFmp }, { s, v -> s.copy(keyFmp = v) }),
            GeheimFeld(G.TWELVEDATA, K.KEY_TWELVEDATA, { it.keyTwelveData }, { s, v -> s.copy(keyTwelveData = v) }),
            GeheimFeld(G.DART, K.KEY_DART, { it.keyDart }, { s, v -> s.copy(keyDart = v) }),
            GeheimFeld(G.BSKY_PASSWORT, K.BSKY_APP_PASSWORT, { it.bskyAppPasswort }, { s, v -> s.copy(bskyAppPasswort = v) }),
            GeheimFeld(G.STEUER_ID, K.TAX_ID, { it.taxId }, { s, v -> s.copy(taxId = v) }),
            GeheimFeld(G.ERKLAERER, K.KEY_ERKLAERER, { it.keyErklaerer }, { s, v -> s.copy(keyErklaerer = v) }),
            GeheimFeld(G.FLEX_TOKEN, K.FLEX_TOKEN, { it.flexToken }, { s, v -> s.copy(flexToken = v) }),
            GeheimFeld(G.FLEX_ABFRAGE, K.FLEX_ABFRAGE, { it.flexAbfrage }, { s, v -> s.copy(flexAbfrage = v) }),
        ),
    )

    // Counter that emits the settings anew after the vault has been read again
    private val tresorStand = MutableStateFlow(0)

    private fun readPreferences(p: Preferences): Settings {
        val d = Settings()
        // Older installations store the interest rate in whole percent.
        val bps = p[K.INTEREST_BPS] ?: p[K.INTEREST]?.let { it * 100 } ?: d.interestBps
        // Older installations: two switches instead of the three-way choice. Without an entry dark applies.
        val appearance = p[K.APPEARANCE]?.let { v -> runCatching { Appearance.valueOf(v) }.getOrNull() }
            ?: if (p[K.FOLLOW] == false && p[K.DARK] == false) Appearance.LIGHT else Appearance.DARK
        val basis = Settings(
            appearance = appearance,
            language = p[K.LANGUAGE]?.let { v -> runCatching { Lang.valueOf(v) }.getOrNull() } ?: d.language,
            languageAuto = p[K.LANGUAGE_AUTO] ?: d.languageAuto,
            refreshSeconds = p[K.REFRESH] ?: d.refreshSeconds,
            interestBps = bps,
            interestAuto = p[K.INTEREST_AUTO] ?: d.interestAuto,
            ecbBps = p[K.ECB_BPS] ?: d.ecbBps,
            ecbFetchedAt = p[K.ECB_AT] ?: d.ecbFetchedAt,
            ecbSince = p[K.ECB_SINCE] ?: d.ecbSince,
            lastMaintainDay = p[K.LAST_DAY] ?: d.lastMaintainDay,
            lastInterestDay = p[K.LAST_INTEREST] ?: d.lastInterestDay,
            onboarded = p[K.ONBOARDED] ?: d.onboarded,
            guidePending = p[K.GUIDE_PENDING] ?: d.guidePending,
            metric = p[K.METRIC]?.let { v -> runCatching { Metric.valueOf(v) }.getOrNull() } ?: d.metric,
            watchMetric = p[K.WATCH_METRIC]?.let { v -> runCatching { WatchMetric.valueOf(v) }.getOrNull() } ?: d.watchMetric,
            spreadStockBps = p[K.SPREAD_STOCK] ?: d.spreadStockBps,
            spreadDerivativeBps = p[K.SPREAD_DERIV] ?: d.spreadDerivativeBps,
            ownerName = p[K.OWNER] ?: d.ownerName,
            // Reset to off once; only a later toggle applies.
            hideBalances = if (p[K.DEFAULTS_23] == true) p[K.HIDE] ?: d.hideBalances else false,
            shakeToHide = if (p[K.DEFAULTS_23] == true) p[K.SHAKE] ?: d.shakeToHide else false,
            notifications = p[K.NOTIFY] ?: d.notifications,
            coloredChart = p[K.COLORED] ?: d.coloredChart,
            kachelRaster = p[K.KACHEL_RASTER] ?: d.kachelRaster,
            logosFarbig = p[K.LOGOS_FARBIG] ?: d.logosFarbig,
            logoRund = p[K.LOGO_RUND] ?: d.logoRund,
            trennlinien = p[K.TRENNLINIEN] ?: d.trennlinien,
            logoHintergrundEntfernen = p[K.LOGO_HINTERGRUND_ENTFERNEN] ?: d.logoHintergrundEntfernen,
            dividendenAlle = p[K.DIVIDENDEN_ALLE] ?: d.dividendenAlle,
            quartalszahlenAlle = p[K.QUARTALSZAHLEN_ALLE] ?: d.quartalszahlenAlle,
            indSma50 = p[K.IND_SMA50] ?: d.indSma50,
            indSma200 = p[K.IND_SMA200] ?: d.indSma200,
            indRsi = p[K.IND_RSI] ?: d.indRsi,
            indBollinger = p[K.IND_BB] ?: d.indBollinger,
            indMacd = p[K.IND_MACD] ?: d.indMacd,
            indStoch = p[K.IND_STOCH] ?: d.indStoch,
            indAtr = p[K.IND_ATR] ?: d.indAtr,
            indObv = p[K.IND_OBV] ?: d.indObv,
            indIchimoku = p[K.IND_ICHIMOKU] ?: d.indIchimoku,
            indSar = p[K.IND_SAR] ?: d.indSar,
            indKerzen = p[K.IND_KERZEN] ?: d.indKerzen,
            indKreuz = p[K.IND_KREUZ] ?: d.indKreuz,
            allowance = p[K.ALLOWANCE] ?: d.allowance,
            taxId = p[K.TAX_ID] ?: d.taxId,
            newsEigene = p[K.NEWS_EIGENE] ?: d.newsEigene,
            newsAus = p[K.NEWS_AUS] ?: d.newsAus,
            datenquellenAus = p[K.DATENQUELLEN_AUS] ?: d.datenquellenAus,
            quellenZustimmung = p[K.QUELLEN_ZUSTIMMUNG] ?: d.quellenZustimmung,
            quellenHinweisGesehen = p[K.QUELLEN_HINWEIS_GESEHEN] ?: d.quellenHinweisGesehen,
            kalenderAus = p[K.KALENDER_AUS] ?: d.kalenderAus,
            newsFeedKategorien = p[K.NEWS_FEED_KATEGORIEN] ?: d.newsFeedKategorien,
            newsMeldeQuellen = p[K.NEWS_MELDE_QUELLEN] ?: d.newsMeldeQuellen,
            newsGelesenBis = p[K.NEWS_GELESEN] ?: d.newsGelesenBis,
            // Without an own choice (DEFAULTS_593) a stored „aus“ becomes „wichtige“.
            newsMitteilung = if (p[K.DEFAULTS_48] != true) d.newsMitteilung
                else (p[K.NEWS_MITTEILUNG] ?: d.newsMitteilung).let { if (p[K.DEFAULTS_593] != true && it == MITTEILUNG_AUS) MITTEILUNG_WICHTIGE else it },
            land = p[K.LAND] ?: d.land,
            steuerSatz = p[K.STEUER_SATZ] ?: d.steuerSatz,
            // Setting anzeigeUsd from older stored states: dollar is the second level
            anzeigeStufe = p[K.ANZEIGE_STUFE] ?: if (p[K.ANZEIGE_USD] == true) 1 else 0,
            waehrung = p[K.WAEHRUNG] ?: d.waehrung,
            waehrungJeEuro = p[K.WAEHRUNG_JE_EURO] ?: d.waehrungJeEuro,
            handelszeiten = p[K.HANDELSZEITEN] ?: d.handelszeiten,
            handelVon = p[K.HANDEL_VON] ?: d.handelVon,
            handelBis = p[K.HANDEL_BIS] ?: d.handelBis,
            broker = p[K.BROKER] ?: d.broker,
            newsGemeldetBis = p[K.NEWS_GEMELDET] ?: d.newsGemeldetBis,
            redditGemeldet = p[K.REDDIT_GEMELDET] ?: d.redditGemeldet,
            newsGemerkt = p[K.NEWS_GEMERKT] ?: d.newsGemerkt,
            newsGemeldeteTitel = p[K.NEWS_GEMELDETE_TITEL] ?: d.newsGemeldeteTitel,
            newsSammel = p[K.NEWS_SAMMEL] ?: d.newsSammel,
            copyGefolgt = p[K.COPY_GEFOLGT] ?: d.copyGefolgt,
            copyGesehen = p[K.COPY_GESEHEN] ?: d.copyGesehen,
            copyGlocke = readBells(p[K.COPY_GLOCKE] ?: d.copyGlocke, p[K.COPY_GEFOLGT] ?: d.copyGefolgt, p[K.GLOCKE_593] == true),
            chartZeichnungen = p[K.CHART_ZEICHNUNGEN] ?: d.chartZeichnungen,
            chartIndikatoren = p[K.CHART_INDIKATOREN] ?: d.chartIndikatoren,
            chartVergleich = p[K.CHART_VERGLEICH] ?: d.chartVergleich,
            // The old key was on „kerzen“ for everyone, even without a choice: only line and Heikin-Ashi count as a choice
            chartArtWahl = p[K.CHART_ART_WAHL] ?: p[K.CHART_ART]?.takeIf { it == "linie" || it == "heikin" } ?: d.chartArtWahl,
            chartEreignisse = p[K.CHART_EREIGNISSE] ?: d.chartEreignisse,
            yahooStrom = p[K.YAHOO_STROM] ?: d.yahooStrom,
            haeuserSortierung = p[K.HAEUSER_SORTIERUNG] ?: d.haeuserSortierung,
            widgetWerte = p[K.WIDGET_WERTE] ?: d.widgetWerte,
            crashTestdepot = p[K.CRASH_TESTDEPOT] ?: d.crashTestdepot,
            screenshots = p[K.SCREENSHOTS] ?: d.screenshots,
            tagesrueckblick = p[K.TAGESRUECKBLICK] ?: d.tagesrueckblick,
            rueckblickMitteilung = readReviewNotification(p[K.RUECKBLICK_MITTEILUNG], p[K.GLOCKE_593] == true),
            morgenBericht = p[K.MORGEN_BERICHT] ?: d.morgenBericht,
            wochenVorschau = p[K.WOCHEN_VORSCHAU] ?: d.wochenVorschau,
            berichtZuletzt = p[K.BERICHT_ZULETZT] ?: d.berichtZuletzt,
            newsPromoAus = p[K.NEWS_PROMO_AUS] ?: d.newsPromoAus,
            leserWerbeSperre = p[K.LESER_WERBESPERRE] ?: d.leserWerbeSperre,
            rueckblickMinute = (p[K.RUECKBLICK_MINUTE] ?: d.rueckblickMinute).takeIf { it in 0 until 24 * 60 } ?: d.rueckblickMinute,
            kursLeisteAn = p[K.KURS_LEISTE_AN] ?: d.kursLeisteAn,
            kursLeisteWerte = p[K.KURS_LEISTE_WERTE] ?: d.kursLeisteWerte,
            alarmEinst = p[K.ALARM_EINST] ?: d.alarmEinst,
            leseHintergrund = p[K.LESE_HINTERGRUND] ?: d.leseHintergrund,
            watchAnsicht = p[K.WATCH_ANSICHT] ?: d.watchAnsicht,
            mitteilungDepot = p[K.MITTEILUNG_DEPOT] ?: d.mitteilungDepot,
            mitteilungAlarme = p[K.MITTEILUNG_ALARME] ?: d.mitteilungAlarme,
            mitteilungCopy = p[K.MITTEILUNG_COPY] ?: d.mitteilungCopy,
            mitteilungWelt = p[K.MITTEILUNG_WELT] ?: d.mitteilungWelt,
            newsMitteilungZuletzt = p[K.NEWS_MITTEILUNG_ZULETZT] ?: d.newsMitteilungZuletzt,
            copyGlockeUebernommen = p[K.COPY_GLOCKE_UEBERNOMMEN] ?: d.copyGlockeUebernommen,
            anzeigeUsd = p[K.ANZEIGE_USD] ?: d.anzeigeUsd,
            usdJeEuro = p[K.USD_JE_EURO] ?: d.usdJeEuro,
            keyGuardian = p[K.KEY_GUARDIAN] ?: d.keyGuardian,
            keyFinnhub = p[K.KEY_FINNHUB] ?: d.keyFinnhub,
            keyAlphaVantage = p[K.KEY_ALPHAVANTAGE] ?: d.keyAlphaVantage,
            keyDeepl = p[K.KEY_DEEPL] ?: d.keyDeepl,
            keyFec = p[K.KEY_FEC] ?: d.keyFec,
            keyUspto = p[K.KEY_USPTO] ?: d.keyUspto,
            keyDol = p[K.KEY_DOL] ?: d.keyDol,
            keyAgsi = p[K.KEY_AGSI] ?: d.keyAgsi,
            keyEntsoe = p[K.KEY_ENTSOE] ?: d.keyEntsoe,
            keyMetaculus = p[K.KEY_METACULUS] ?: d.keyMetaculus,
            polyAdresse = p[K.POLY_ADRESSE] ?: d.polyAdresse,
            secKontakt = p[K.SEC_KONTAKT] ?: d.secKontakt,
            secKontaktErzeugt = p[K.SEC_KONTAKT_ERZEUGT] ?: (!p[K.SEC_KONTAKT].isNullOrBlank()),
            keyRedditId = p[K.KEY_REDDIT_ID] ?: d.keyRedditId,
            keyRedditSecret = p[K.KEY_REDDIT_SECRET] ?: d.keyRedditSecret,
            keyCourtListener = p[K.KEY_COURTLISTENER] ?: d.keyCourtListener,
            keyFinraId = p[K.KEY_FINRA_ID] ?: d.keyFinraId,
            keyFinraSecret = p[K.KEY_FINRA_SECRET] ?: d.keyFinraSecret,
            keyEodhd = p[K.KEY_EODHD] ?: d.keyEodhd,
            keyMassive = p[K.KEY_MASSIVE] ?: d.keyMassive,
            keyTiingo = p[K.KEY_TIINGO] ?: d.keyTiingo,
            keyFmp = p[K.KEY_FMP] ?: d.keyFmp,
            keyTwelveData = p[K.KEY_TWELVEDATA] ?: d.keyTwelveData,
            keyDart = p[K.KEY_DART] ?: d.keyDart,
            bskyHandle = p[K.BSKY_HANDLE] ?: d.bskyHandle,
            bskyAppPasswort = p[K.BSKY_APP_PASSWORT] ?: d.bskyAppPasswort,
            keyErklaerer = p[K.KEY_ERKLAERER] ?: d.keyErklaerer,
            flexToken = p[K.FLEX_TOKEN] ?: d.flexToken,
            flexAbfrage = p[K.FLEX_ABFRAGE] ?: d.flexAbfrage,
            flexBeimStart = p[K.FLEX_BEIM_START] ?: d.flexBeimStart,
            flexZuletzt = p[K.FLEX_ZULETZT] ?: d.flexZuletzt,
            erklaererAnbieter = p[K.ERKLAERER_ANBIETER] ?: d.erklaererAnbieter,
            erklaererAdresse = p[K.ERKLAERER_ADRESSE] ?: d.erklaererAdresse,
            erklaererModell = p[K.ERKLAERER_MODELL] ?: d.erklaererModell,
            updateHinweis = p[K.UPDATE_HINWEIS] ?: d.updateHinweis,
            updateGeprueft = p[K.UPDATE_GEPRUEFT] ?: d.updateGeprueft,
            updateOk = p[K.UPDATE_OK] ?: d.updateOk,
            updateFassung = p[K.UPDATE_FASSUNG] ?: d.updateFassung,
            updateLink = p[K.UPDATE_LINK] ?: d.updateLink,
            updateGemeldet = p[K.UPDATE_GEMELDET] ?: d.updateGemeldet,
            waehrungFolge = p[K.WAEHRUNG_FOLGE] ?: d.waehrungFolge,
            divWiederanlage = p[K.DIV_WIEDERANLAGE] ?: d.divWiederanlage,
            w8ben = p[K.W8BEN] ?: d.w8ben,
            newsWichtigEnglisch = p[K.NEWS_WICHTIG_ENGLISCH] ?: d.newsWichtigEnglisch,
            newsWichtigFarbig = p[K.NEWS_WICHTIG_FARBIG] ?: d.newsWichtigFarbig,
            newsNurEnglisch = p[K.NEWS_NUR_ENGLISCH] ?: d.newsNurEnglisch,
            ok13107 = p[K.OK_13107] ?: d.ok13107,
            okInvestegate = p[K.OK_INVESTEGATE] ?: d.okInvestegate,
            suchverlauf = p[K.SUCHVERLAUF] ?: d.suchverlauf,
            suchverlaufAus = p[K.SUCHVERLAUF_AUS] ?: d.suchverlaufAus,
            werkzeugZuletzt = p[K.WERKZEUG_ZULETZT] ?: d.werkzeugZuletzt,
            quartalszahlenWahl = p[K.QUARTALSZAHLEN_WAHL] ?: d.quartalszahlenWahl,
            kategorien = p[K.KATEGORIEN] ?: d.kategorien,
            kostenbasis = p[K.KOSTENBASIS] ?: d.kostenbasis,
            prozentModus = p[K.PROZENT_MODUS] ?: d.prozentModus,
            nurWlan = p[K.NUR_WLAN] ?: d.nurWlan,
            erpDamodaran = p[K.ERP_DAMODARAN] ?: d.erpDamodaran,
            residualBleibtProzent = p[K.RESIDUAL_BLEIBT] ?: d.residualBleibtProzent,
            bazinZielProzent = p[K.BAZIN_ZIEL] ?: d.bazinZielProzent,
            sbcModus = p[K.SBC_MODUS] ?: d.sbcModus,
        )
        return basis
    }

    // [Sicherheit 0.71] Secrets from the vault; if the file remains (without vault, until the takeover or after a read error), its plain text applies
    private suspend fun read(p: Preferences): Settings = lager.insertSecrets(readPreferences(p))

    val flow: Flow<Settings> = combine(dataStore.data, tresorStand) { p, _ -> read(p) }.flowOn(Dispatchers.Default)

    // For startup: language and appearance without access to the vault (the keys are missing here).
    suspend fun readInitialSettings(): Settings = readPreferences(dataStore.data.first())

    // Rereads fields whose vault read failed (e.g. with a locked device), and emits the settings anew.
    suspend fun reloadVault() {
        if (runCatching { lager.rereadVault() }.getOrDefault(false)) tresorStand.update { it + 1 }
    }

    suspend fun update(block: (Settings) -> Settings) {
        // A write error (full storage) must not terminate the app; the setting then applies until restart
        runCatching { writeOut(block) }
    }

    private suspend fun writeOut(block: (Settings) -> Settings) {
        var geheimGeaendert = false
        dataStore.edit { p ->
            val alt = read(p)
            val n = block(alt)
            p[K.APPEARANCE] = n.appearance.name
            p[K.LANGUAGE] = n.language.name
            p[K.LANGUAGE_AUTO] = n.languageAuto
            p[K.REFRESH] = n.refreshSeconds
            p[K.INTEREST_BPS] = n.interestBps
            p[K.INTEREST_AUTO] = n.interestAuto
            p[K.ECB_BPS] = n.ecbBps
            p[K.ECB_AT] = n.ecbFetchedAt
            p[K.ECB_SINCE] = n.ecbSince
            p[K.LAST_DAY] = n.lastMaintainDay
            p[K.LAST_INTEREST] = n.lastInterestDay
            p[K.ONBOARDED] = n.onboarded
            p[K.GUIDE_PENDING] = n.guidePending
            p[K.METRIC] = n.metric.name
            p[K.WATCH_METRIC] = n.watchMetric.name
            p[K.SPREAD_STOCK] = n.spreadStockBps
            p[K.SPREAD_DERIV] = n.spreadDerivativeBps
            p[K.OWNER] = n.ownerName
            // The keys IBAN and PIN hash are removed on writing
            p.remove(K.IBAN)
            p.remove(K.PIN)
            p[K.HIDE] = n.hideBalances
            p[K.SHAKE] = n.shakeToHide
            p[K.NOTIFY] = n.notifications
            p[K.COLORED] = n.coloredChart
            p[K.KACHEL_RASTER] = n.kachelRaster
            p[K.LOGOS_FARBIG] = n.logosFarbig
            p[K.LOGO_RUND] = n.logoRund
            p[K.TRENNLINIEN] = n.trennlinien
            p[K.LOGO_HINTERGRUND_ENTFERNEN] = n.logoHintergrundEntfernen
            p[K.DIVIDENDEN_ALLE] = n.dividendenAlle
            p[K.QUARTALSZAHLEN_ALLE] = n.quartalszahlenAlle
            p[K.IND_SMA50] = n.indSma50
            p[K.IND_SMA200] = n.indSma200
            p[K.IND_RSI] = n.indRsi
            p[K.IND_BB] = n.indBollinger
            p[K.IND_MACD] = n.indMacd
            p[K.IND_STOCH] = n.indStoch
            p[K.IND_ATR] = n.indAtr
            p[K.IND_OBV] = n.indObv
            p[K.IND_ICHIMOKU] = n.indIchimoku
            p[K.IND_SAR] = n.indSar
            p[K.IND_KERZEN] = n.indKerzen
            p[K.IND_KREUZ] = n.indKreuz
            p[K.ALLOWANCE] = n.allowance
            p[K.NEWS_EIGENE] = n.newsEigene
            p[K.NEWS_AUS] = n.newsAus
            p[K.DATENQUELLEN_AUS] = n.datenquellenAus
            p[K.QUELLEN_ZUSTIMMUNG] = n.quellenZustimmung
            p[K.QUELLEN_HINWEIS_GESEHEN] = n.quellenHinweisGesehen
            p[K.KALENDER_AUS] = n.kalenderAus
            p[K.NEWS_FEED_KATEGORIEN] = n.newsFeedKategorien
            p[K.NEWS_MELDE_QUELLEN] = n.newsMeldeQuellen
            p[K.NEWS_GELESEN] = n.newsGelesenBis
            p[K.NEWS_MITTEILUNG] = n.newsMitteilung
            p[K.LAND] = n.land
            p[K.STEUER_SATZ] = n.steuerSatz
            p[K.ANZEIGE_STUFE] = n.anzeigeStufe
            p[K.WAEHRUNG] = n.waehrung
            p[K.WAEHRUNG_JE_EURO] = n.waehrungJeEuro
            p[K.HANDELSZEITEN] = n.handelszeiten
            p[K.HANDEL_VON] = n.handelVon
            p[K.HANDEL_BIS] = n.handelBis
            p[K.BROKER] = n.broker
            p[K.NEWS_GEMELDET] = n.newsGemeldetBis
            p[K.REDDIT_GEMELDET] = n.redditGemeldet
            p[K.NEWS_GEMERKT] = n.newsGemerkt
            p[K.NEWS_GEMELDETE_TITEL] = n.newsGemeldeteTitel
            p[K.NEWS_SAMMEL] = n.newsSammel
            p[K.COPY_GEFOLGT] = n.copyGefolgt
            p[K.COPY_GESEHEN] = n.copyGesehen
            p[K.COPY_GLOCKE] = n.copyGlocke
            p[K.CHART_ZEICHNUNGEN] = n.chartZeichnungen
            p[K.CHART_INDIKATOREN] = n.chartIndikatoren
            p[K.CHART_VERGLEICH] = n.chartVergleich
            p[K.CHART_ART_WAHL] = n.chartArtWahl
            p[K.CHART_EREIGNISSE] = n.chartEreignisse
            p[K.YAHOO_STROM] = n.yahooStrom
            p[K.HAEUSER_SORTIERUNG] = n.haeuserSortierung
            p[K.WIDGET_WERTE] = n.widgetWerte
            p[K.CRASH_TESTDEPOT] = n.crashTestdepot
            p[K.SCREENSHOTS] = n.screenshots
            p[K.TAGESRUECKBLICK] = n.tagesrueckblick
            p[K.RUECKBLICK_MITTEILUNG] = n.rueckblickMitteilung
            p[K.MORGEN_BERICHT] = n.morgenBericht
            p[K.WOCHEN_VORSCHAU] = n.wochenVorschau
            p[K.BERICHT_ZULETZT] = n.berichtZuletzt
            p[K.NEWS_PROMO_AUS] = n.newsPromoAus
            p[K.LESER_WERBESPERRE] = n.leserWerbeSperre
            p[K.RUECKBLICK_MINUTE] = n.rueckblickMinute
            p[K.KURS_LEISTE_AN] = n.kursLeisteAn
            p[K.KURS_LEISTE_WERTE] = n.kursLeisteWerte
            p[K.ALARM_EINST] = n.alarmEinst
            p[K.LESE_HINTERGRUND] = n.leseHintergrund
            p[K.WATCH_ANSICHT] = n.watchAnsicht
            p[K.MITTEILUNG_DEPOT] = n.mitteilungDepot
            p[K.MITTEILUNG_ALARME] = n.mitteilungAlarme
            p[K.MITTEILUNG_COPY] = n.mitteilungCopy
            p[K.MITTEILUNG_WELT] = n.mitteilungWelt
            p[K.NEWS_MITTEILUNG_ZULETZT] = n.newsMitteilungZuletzt
            p[K.COPY_GLOCKE_UEBERNOMMEN] = n.copyGlockeUebernommen
            p[K.ANZEIGE_USD] = n.anzeigeUsd
            p[K.USD_JE_EURO] = n.usdJeEuro
            // [Sicherheit 0.71] Secrets encrypted into the vault, remove plain text from the file (as previously IBAN and PIN)
            geheimGeaendert = lager.applyTo(p, alt, n)
            p[K.POLY_ADRESSE] = n.polyAdresse.trim()
            p[K.SEC_KONTAKT] = n.secKontakt.trim()
            p[K.SEC_KONTAKT_ERZEUGT] = n.secKontaktErzeugt
            p[K.KEY_REDDIT_ID] = n.keyRedditId.trim()
            p[K.KEY_FINRA_ID] = n.keyFinraId.trim()
            p[K.BSKY_HANDLE] = n.bskyHandle.trim()
            p[K.ERKLAERER_ANBIETER] = n.erklaererAnbieter
            p[K.ERKLAERER_ADRESSE] = n.erklaererAdresse.trim()
            p[K.ERKLAERER_MODELL] = n.erklaererModell.trim()
            p[K.UPDATE_HINWEIS] = n.updateHinweis
            p[K.UPDATE_GEPRUEFT] = n.updateGeprueft
            p[K.UPDATE_OK] = n.updateOk
            p[K.UPDATE_FASSUNG] = n.updateFassung
            p[K.UPDATE_LINK] = n.updateLink
            p[K.UPDATE_GEMELDET] = n.updateGemeldet
            p[K.FLEX_BEIM_START] = n.flexBeimStart
            p[K.FLEX_ZULETZT] = n.flexZuletzt
            p[K.DEFAULTS_23] = true
            p[K.DEFAULTS_48] = true
            p[K.DEFAULTS_593] = true
            p[K.GLOCKE_593] = true
            p[K.WAEHRUNG_FOLGE] = n.waehrungFolge
            p[K.DIV_WIEDERANLAGE] = n.divWiederanlage
            p[K.W8BEN] = n.w8ben
            p[K.NEWS_WICHTIG_ENGLISCH] = n.newsWichtigEnglisch
            p[K.NEWS_WICHTIG_FARBIG] = n.newsWichtigFarbig
            p[K.NEWS_NUR_ENGLISCH] = n.newsNurEnglisch
            p[K.OK_13107] = n.ok13107
            p[K.OK_INVESTEGATE] = n.okInvestegate
            p[K.SUCHVERLAUF] = n.suchverlauf
            p[K.SUCHVERLAUF_AUS] = n.suchverlaufAus
            p[K.WERKZEUG_ZULETZT] = n.werkzeugZuletzt
            p[K.QUARTALSZAHLEN_WAHL] = n.quartalszahlenWahl
            p[K.KATEGORIEN] = n.kategorien
            p[K.KOSTENBASIS] = n.kostenbasis
            p[K.PROZENT_MODUS] = n.prozentModus
            p[K.NUR_WLAN] = n.nurWlan
            p[K.ERP_DAMODARAN] = n.erpDamodaran
            p[K.RESIDUAL_BLEIBT] = n.residualBleibtProzent
            p[K.BAZIN_ZIEL] = n.bazinZielProzent
            p[K.SBC_MODUS] = n.sbcModus
        }
        // Secrets are in the vault, the file then does not report their change
        if (geheimGeaendert) tresorStand.update { it + 1 }
    }

    companion object {
    }
}

// When the app allows screenshots and screen recordings.
object Bildschirmfotos {
    // Allowed everywhere, also on the page with the keys.
    const val ERLAUBT = "erlaubt"
    // Allowed, only not on the page with the keys (default).
    const val SCHLUESSEL = "broker"
    // Blocked in the whole app; the app overview shows no image.
    const val GESPERRT = "gesperrt"
    val ALLE = listOf(ERLAUBT, SCHLUESSEL, GESPERRT)
}
