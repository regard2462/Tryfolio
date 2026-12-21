package app.tryfolio.ios

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.window.ComposeUIViewController
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.tryfolio.AppState
import app.tryfolio.data.Appearance
import app.tryfolio.engine.Erscheinung
import app.tryfolio.data.Settings
import app.tryfolio.data.SettingsStore
import app.tryfolio.data.Store
import app.tryfolio.i18n.I18n
import app.tryfolio.market.CopyRepository
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import app.tryfolio.market.NewsRepository
import app.tryfolio.plattform.Browser
import app.tryfolio.plattform.Notifier
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.ZurueckVerteiler
import app.tryfolio.ui.AppNav
import app.tryfolio.ui.EinrichtungSeite
import app.tryfolio.ui.GuideScreen
import app.tryfolio.ui.TryfolioTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import platform.UIKit.UIViewController
import java.io.File

// Tryfolio for iPhone and iPad: the same UI as on Android. Corresponds to TryfolioApp and MainActivity of the
// Android app and Main.kt on the desktop. The Swift wrapper in iosApp/ shows the screen from MainViewController().
// Back: the swipe gesture from the left edge.

private val container: IosContainer by lazy {
    Plattform.init(Plattform.standardOrdner())
    IosContainer().also { it.state.start() }
}

@OptIn(ExperimentalComposeUiApi::class)
fun MainViewController(): UIViewController = ComposeUIViewController(configure = { enableBackGesture = true }) {
    IosApp(container)
}

// Like AppContainer on Android, files in the app's data folder.
class IosContainer(ordner: File = Plattform.daten) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(PreferenceDataStoreFactory.createWithPath(
        // As on Android: with a damaged file the defaults apply, instead of every access to the settings failing.
        corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
    ) { File(ordner, "settings.preferences_pb").path.toPath() })

    // Language and appearance must be settled before the first frame, hence read once blocking.
    val initialSettings = runCatching { runBlocking { settings.startEinstellungen() } }.getOrDefault(Settings())

    val store = Store(ordner, scope)
    val api = MarketApi()
    val market = MarketRepository(api, scope, File(ordner, "zweitnotiz.json"), File(ordner, "stand"))
    val notifier = Notifier()
    val state: AppState

    init {
        I18n.lang = initialSettings.sprache
        val kontingent = app.tryfolio.market.Abrufkontingent(File(ordner, "abrufe.json"))
        state = AppState(
            store, market, settings, scope, notifier, NewsRepository(api, kontingent, app.tryfolio.market.SichereStandDatei(File(ordner, "stand/news.txt"))), CopyRepository(api, File(ordner, "copytrading")),
            uebersetzer = app.tryfolio.market.Uebersetzer(api, kontingent, File(ordner, "uebersetzungen.json")),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun IosApp(c: IosContainer) {
    val settings by c.state.settingsFlow.collectAsState()
    val account by c.state.account.collectAsState()
    val system = isSystemInDarkTheme()
    val dark = Erscheinung.dunkel(settings.appearance, system)
    val sepia = Erscheinung.sepia(settings.appearance)

    // As on Android: query prices only while the app is visible. Save when switching to the background,
    // because iOS ends apps in the background without warning.
    val lebenszyklus = LocalLifecycleOwner.current
    DisposableEffect(lebenszyklus) {
        val beobachter = LifecycleEventObserver { _, ereignis ->
            when (ereignis) {
                Lifecycle.Event.ON_RESUME -> c.state.resume()
                Lifecycle.Event.ON_PAUSE -> {
                    c.state.pause()
                    c.scope.launch { runCatching { c.state.sichern() } }
                }
                else -> {}
            }
        }
        lebenszyklus.lifecycle.addObserver(beobachter)
        onDispose { lebenszyklus.lifecycle.removeObserver(beobachter) }
    }

    // Existing portfolios, for example after an import, skip the setup.
    val alreadyUsed = account.positions.isNotEmpty() || account.transactions.size > 1 || account.plans.isNotEmpty()
    LaunchedEffect(alreadyUsed, settings.onboarded) {
        if (alreadyUsed && !settings.onboarded) c.settings.update { it.copy(onboarded = true) }
    }
    LaunchedEffect(settings.sprache, settings.onboarded) {
        if (settings.onboarded) I18n.lang = settings.sprache
    }

    // Edge gesture: to the most recently registered receiver, like Escape on the desktop
    BackHandler(enabled = true) { ZurueckVerteiler.zurueck() }

    CompositionLocalProvider(LocalUriHandler provides Browser) {
        TryfolioTheme(dark = dark, coloredChart = settings.coloredChart, sepia = sepia) {
            Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                Box(Modifier.fillMaxSize()) {
                    key(if (settings.onboarded) I18n.lang else null) {
                        when {
                            !settings.onboarded && !alreadyUsed -> EinrichtungSeite(c.state, onLanguage = { c.state.setLanguage(it, auto = it == app.tryfolio.data.Lang.system()) })
                            settings.guidePending -> GuideScreen(initial = settings.ownerName, state = c.state) {
                                c.scope.launch { c.settings.update { it.copy(guidePending = false) } }
                            }
                            else -> AppNav(c.state)
                        }
                    }
                }
            }
        }
    }
}
