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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class TryfolioApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Plattform.init(this)
        // Fehlerprotokoll und Absturzfang fuer den Fehlerbericht (lokal, nichts wird gesendet)
        runCatching { app.tryfolio.plattform.fehlerprotokollInstallieren(this) }
        // Parquet mit ZSTD (Import von Optionsketten)
        runCatching { app.tryfolio.plattform.ParquetZstd.installieren() }
        // Vor jedem Widget-Zeichnen: alte Stimmungs-Widgets ohne Wahl behalten die Aktien, neue zeigen die Gesamtstimmung
        runCatching { app.tryfolio.plattform.Widgets.barometerAltbestand(this) }
        container = AppContainer(this)
        runCatching { app.tryfolio.plattform.CopyPruefung.planen(this) }
        runCatching { app.tryfolio.plattform.NewsPruefung.planen(this) }
        // Tagesrueckblick zur gewaehlten Uhrzeit: beim Start nur planen, wenn noch nichts geplant ist (ein laufender
        // Auftrag startet die App selbst), bei jeder Aenderung neu planen
        container.scope.launch {
            var erster = true
            container.settings.flow.map { it.tagesrueckblick to it.rueckblickMinute }.distinctUntilChanged().collect { (an, ab) ->
                runCatching { app.tryfolio.plattform.RueckblickPlanung.planen(this@TryfolioApp, an, ab, ersetzen = !erster) }
                erster = false
            }
        }
        // Einmal am Tag nach einer neuen Fassung suchen
        runCatching { app.tryfolio.plattform.UpdatePruefung.planen(this) }
        // Widgets im Hintergrund aktualisieren, solange welche auf dem Startbildschirm liegen
        runCatching { app.tryfolio.plattform.Widgets.planen(this) }
        // Aktienfinder im Hintergrund vorladen
        runCatching { app.tryfolio.plattform.FinderVorladen.planen(this) }
    }
}

// Name und Ort nicht aendern, sonst gehen bestehende Einstellungen verloren.
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    "settings",
    // Bei beschaedigter Datei gelten die Vorgaben, statt dass die App bei jedem Start abstuerzt.
    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
)

class AppContainer(anwendung: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(anwendung.dataStore)

    // Sprache und Erscheinungsbild muessen vor dem ersten Bild feststehen, daher hier einmal blockierend lesen.
    val initialSettings = runCatching { runBlocking { settings.startEinstellungen() } }.getOrDefault(app.tryfolio.data.Settings())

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
