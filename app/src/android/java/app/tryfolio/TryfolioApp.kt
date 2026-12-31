package app.tryfolio

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import app.tryfolio.data.SettingsStore
import app.tryfolio.data.Store
import app.tryfolio.i18n.I18n
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import app.tryfolio.plattform.Notifier
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class TryfolioApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Plattform.init(this)
        // Error log and crash catcher for the error report (local, nothing is sent)
        runCatching { app.tryfolio.plattform.installErrorLog(this) }
        // Parquet with ZSTD (import of option chains)
        runCatching { app.tryfolio.plattform.ParquetZstd.installIt() }
        // Before every widget draw: old sentiment widgets without a selection keep the stocks, new ones show the overall sentiment
        runCatching { app.tryfolio.plattform.Widgets.migrateLegacyBarometer(this) }
        container = AppContainer(this)
        runCatching { app.tryfolio.plattform.CopyPruefung.scheduleRun(this) }
        runCatching { app.tryfolio.plattform.NewsPruefung.scheduleRun(this) }
        // Daily review at the chosen time: at startup only schedule if nothing is scheduled yet (a running
        // job starts the app itself), reschedule on every change
        container.scope.launch {
            var erster = true
            container.settings.flow.map { it.tagesrueckblick to it.rueckblickMinute }.distinctUntilChanged().collect { (an, ab) ->
                runCatching { app.tryfolio.plattform.RueckblickPlanung.scheduleRun(this@TryfolioApp, an, ab, ersetzen = !erster) }
                erster = false
            }
        }
        // Prices in the notification bar (0.88): the UI shows the setting only with this hook
        app.tryfolio.engine.KursLeisteHaken.verfuegbar = true
        // Alerts with actions and the “time-critical” channel (0.88)
        app.tryfolio.engine.AlarmHaken.verfuegbar = true
        app.tryfolio.engine.AlarmHaken.kanalOeffnen = {
            runCatching {
                startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                        .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, app.tryfolio.plattform.Notifier.CHANNEL_ZEITKRITISCH)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        app.tryfolio.engine.KursLeisteHaken.erlaubt = { container.notifier.canNotify() }
        container.scope.launch {
            container.settings.flow.map { it.kursLeisteAn to it.kursLeisteWerte }.distinctUntilChanged().collectLatest { (an, _) ->
                runCatching { app.tryfolio.plattform.KursLeisteMitteilung.scheduleRun(this@TryfolioApp, an) }
                if (!an) return@collectLatest
                val s = container.settings.flow.first()
                var erster = true
                // With the app open from the observed prices, on the first pass without fresh prices once by fetch
                while (true) {
                    val live = runCatching { container.state.liveTickerRows(s) }.getOrDefault(emptyList())
                    val werte = if (live.isNotEmpty() || !erster) live else runCatching { container.state.fetchTickerRows(s) }.getOrDefault(emptyList())
                    app.tryfolio.plattform.KursLeisteMitteilung.showIt(this@TryfolioApp, werte)
                    erster = false
                    delay(30_000L)
                }
            }
        }
        // Look for a new version once a day
        runCatching { app.tryfolio.plattform.UpdatePruefung.scheduleRun(this) }
        // Update widgets in the background as long as any are on the home screen
        runCatching { app.tryfolio.plattform.Widgets.scheduleRun(this) }
        // Preload the stock finder in the background
        runCatching { app.tryfolio.plattform.FinderVorladen.scheduleRun(this) }
    }
}

// Do not change name and location, otherwise existing settings are lost.
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    "settings",
    // With a damaged file the defaults apply, instead of the app crashing on every start.
    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
)

class AppContainer(anwendung: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(anwendung.dataStore)

    // Language and appearance must be fixed before the first frame, so read once here in a blocking way.
    val initialSettings = runCatching { runBlocking { settings.readInitialSettings() } }.getOrDefault(app.tryfolio.data.Settings())

    val store = Store(anwendung.filesDir, scope)
    val api = MarketApi()
    val market = MarketRepository(api, scope, java.io.File(anwendung.filesDir, "zweitnotiz.json"), java.io.File(anwendung.filesDir, "stand"))
    val notifier: Notifier
    val state: AppState

    init {
        I18n.lang = initialSettings.sprache
        notifier = Notifier(anwendung)
        val kontingent = app.tryfolio.market.Abrufkontingent(java.io.File(anwendung.filesDir, "abrufe.json"))
        state = AppState(store, market, settings, scope, notifier, app.tryfolio.market.NewsRepository(api, kontingent, app.tryfolio.market.SichereStandDatei(java.io.File(anwendung.filesDir, "stand/news.txt"))),
            app.tryfolio.market.CopyRepository(api, java.io.File(anwendung.filesDir, "copytrading")),
            uebersetzer = app.tryfolio.market.Uebersetzer(api, kontingent, java.io.File(anwendung.filesDir, "uebersetzungen.json")))
    }
}
