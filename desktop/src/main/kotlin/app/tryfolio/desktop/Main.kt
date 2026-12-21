package app.tryfolio.desktop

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.tryfolio.AppState
import app.tryfolio.data.Appearance
import app.tryfolio.engine.Erscheinung
import app.tryfolio.data.Settings
import app.tryfolio.data.SettingsStore
import app.tryfolio.data.Store
import app.tryfolio.i18n.I18n
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import app.tryfolio.market.NewsRepository
import app.tryfolio.market.CopyRepository
import app.tryfolio.plattform.Browser
import app.tryfolio.plattform.Notifier
import app.tryfolio.plattform.PagerTasten
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.ZurueckVerteiler
import app.tryfolio.plattform.hauptfenster
import app.tryfolio.ui.AppNav
import app.tryfolio.ui.GuideScreen
import app.tryfolio.ui.EinrichtungSeite
import app.tryfolio.ui.TryfolioTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.awt.Dimension
import java.io.File

// Tryfolio fuer Windows, macOS und Linux: dieselbe Oberflaeche wie auf Android in einem Fenster in Telefonform.
// Entspricht TryfolioApp (Container) und MainActivity (Einrichtung, Kurzanleitung, Navigation) der Android-App.
// Zurueck: Escape oder die Zurueck-Taste der Maus.
private const val ANZEIGENAME = "Tryfolio"

// Zweite Instanz: kurzer Hinweis, dann Ende. Zwei Instanzen wuerden dieselben Dateien schreiben.
private fun laeuftBereits() {
    val text = if (java.util.Locale.getDefault().language == "de") "$ANZEIGENAME läuft bereits." else "$ANZEIGENAME is already running."
    System.err.println(text)
    runCatching {
        if (!java.awt.GraphicsEnvironment.isHeadless()) javax.swing.JOptionPane.showMessageDialog(null, text, ANZEIGENAME, javax.swing.JOptionPane.INFORMATION_MESSAGE)
    }
}

@OptIn(FlowPreview::class)
fun main(args: Array<String>) {
    if (args.firstOrNull() == "--selbsttest") {
        kotlin.system.exitProcess(Selbsttest.laufen(args.getOrNull(1)))
    }
    val os = Os.aktuell
    // Vor dem ersten AWT-Aufruf (Mac: Menueleiste, Dock-Name, Hell/Dunkel nach dem System)
    DesktopIntegration.vorAwt(os, ANZEIGENAME)
    Plattform.init(Plattform.standardOrdner())
    // Fehlerprotokoll und Absturzfang fuer den Fehlerbericht (lokal, nichts wird gesendet)
    runCatching { app.tryfolio.plattform.fehlerprotokollInstallieren(Plattform.daten) }
    val sperre = EinzelInstanzSperre(File(Plattform.daten, "tryfolio.lock"))
    if (!sperre.sperren()) {
        laeuftBereits()
        kotlin.system.exitProcess(0)
    }
    DesktopIntegration.linuxFensterklasse(os, ANZEIGENAME.replace(" ", ""))
    app.tryfolio.plattform.ImportDesktop.zstdInstallieren()
    val c = DesktopContainer()
    c.state.start()
    application {
        // Groesse und Lage vom letzten Mal; ohne sie Telefonform, hoechstens 90 % der Bildschirmhoehe
        val merkDatei = remember { File(Plattform.daten, FensterMerker.DATEI) }
        val gemerkt = remember { FensterMerker.laden(merkDatei, DesktopIntegration.bildschirme()) }
        val anfang = remember { FensterMerker.anfangsgroesse(DesktopIntegration.hauptBildschirm()) }
        val fenster = rememberWindowState(
            placement = if (gemerkt?.maximiert == true) WindowPlacement.Maximized else WindowPlacement.Floating,
            size = if (gemerkt != null) DpSize(gemerkt.breite.dp, gemerkt.hoehe.dp) else DpSize(anfang.first.dp, anfang.second.dp),
            position = if (gemerkt?.x != null && gemerkt.y != null) WindowPosition(gemerkt.x.dp, gemerkt.y.dp) else WindowPosition(Alignment.Center),
        )
        LaunchedEffect(fenster) {
            var normal = gemerkt
            snapshotFlow { listOf(fenster.size, fenster.position, fenster.placement, fenster.isMinimized) }
                .debounce(500)
                .collect {
                    if (fenster.isMinimized) return@collect
                    val gross = fenster.placement == WindowPlacement.Maximized
                    if (fenster.placement == WindowPlacement.Floating && fenster.position.isSpecified && fenster.size.isSpecified) {
                        normal = FensterLage(fenster.size.width.value.toInt(), fenster.size.height.value.toInt(), fenster.position.x.value.toInt(), fenster.position.y.value.toInt(), false)
                    }
                    FensterMerker.speichern(merkDatei, normal?.let { FensterLage(it.breite, it.hoehe, it.x, it.y, gross) } ?: return@collect)
                }
        }
        val symbol = remember { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Plattform.asset("tryfolio.png")).toComposeImageBitmap()) }
        var schnellsucheOffen by remember { mutableStateOf(false) }
        val schliessen = {
            c.beenden()
            app.tryfolio.plattform.WebBaustein.beenden()
            sperre.freigeben()
            exitApplication()
        }
        Window(
            onCloseRequest = schliessen,
            title = ANZEIGENAME,
            icon = symbol,
            state = fenster,
            // Strg+K (Mac: Cmd+K) oeffnet die Desktop-Schnellsuche; Escape schliesst sie zuerst. Mac: Cmd+W schliesst, Cmd+Komma Einstellungen.
            // Pfeiltasten links und rechts blaettern in Reitern, Widgets und Kategorien, Textfelder nehmen sie vorher.
            onPreviewKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) {
                    false
                } else if (e.key == Key.K && Kuerzel.hauptTaste(os, e.isCtrlPressed, e.isMetaPressed)) {
                    schnellsucheOffen = !schnellsucheOffen
                    true
                } else if (e.key == Key.W && Kuerzel.fensterSchliessen(os, e.isMetaPressed)) {
                    schliessen()
                    true
                } else if (e.key == Key.Comma && Kuerzel.einstellungen(os, e.isMetaPressed)) {
                    c.state.springeDirekt(app.tryfolio.ui.PROFIL_ERWEITERT)
                    true
                } else {
                    false
                }
            },
            onKeyEvent = { e ->
                e.type == KeyEventType.KeyDown && when (e.key) {
                    Key.Escape -> if (schnellsucheOffen) { schnellsucheOffen = false; true } else ZurueckVerteiler.zurueck()
                    Key.DirectionLeft -> if (schnellsucheOffen) false else PagerTasten.blaettern(-1)
                    Key.DirectionRight -> if (schnellsucheOffen) false else PagerTasten.blaettern(1)
                    else -> false
                }
            },
        ) {
            DisposableEffect(Unit) {
                hauptfenster = window
                // Dateien aus dem Dateimanager auf das Fenster ziehen: Import eigener Daten
                app.tryfolio.plattform.ImportDesktop.ablageAnmelden(window)
                window.minimumSize = Dimension(FensterMerker.MIN_BREITE, FensterMerker.MIN_HOEHE)
                // Dock- und Taskleistensymbol, Programmmenue am Mac (Beenden, Einstellungen, Ueber)
                DesktopIntegration.nachAwt(
                    os, ANZEIGENAME,
                    runCatching { javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(Plattform.asset("tryfolio.png"))) }.getOrNull(),
                    beenden = schliessen,
                    einstellungen = { c.state.springeDirekt(app.tryfolio.ui.PROFIL_ERWEITERT) },
                )
                onDispose { hauptfenster = null }
            }
            // Wie auf Android: Kurse nur abfragen, solange die App zu sehen ist
            LaunchedEffect(fenster.isMinimized) {
                if (fenster.isMinimized) c.state.pause() else c.state.resume()
                c.lebenszyklus.zustand(if (fenster.isMinimized) Lifecycle.State.CREATED else Lifecycle.State.RESUMED)
            }
            DesktopApp(
                c,
                schnellsucheOffen = schnellsucheOffen,
                onSchnellsucheOeffnen = { schnellsucheOffen = true },
                onSchnellsucheSchliessen = { schnellsucheOffen = false },
            )
        }
    }
}

// Wie AppContainer auf Android, Dateien im Datenordner der Plattform.
class DesktopContainer(ordner: File = Plattform.daten) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(PreferenceDataStoreFactory.create(
        // Wie auf Android: Bei beschaedigter Datei gelten die Vorgaben, statt dass jeder Zugriff auf die Einstellungen scheitert.
        corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
    ) { File(ordner, "settings.preferences_pb") })

    // Sprache und Erscheinungsbild muessen vor dem ersten Bild feststehen, daher einmal blockierend lesen.
    val initialSettings = runCatching { runBlocking { settings.startEinstellungen() } }.getOrDefault(Settings())

    val store = Store(ordner, scope)
    val api = MarketApi()
    val market = MarketRepository(api, scope, File(ordner, "zweitnotiz.json"), File(ordner, "stand"))
    val notifier = Notifier { hauptfenster?.toFront() }
    val lebenszyklus = Lebenszyklus()
    val state: AppState

    init {
        I18n.lang = initialSettings.sprache
        val kontingent = app.tryfolio.market.Abrufkontingent(File(ordner, "abrufe.json"))
        state = AppState(
            store, market, settings, scope, notifier, NewsRepository(api, kontingent, app.tryfolio.market.SichereStandDatei(File(ordner, "stand/news.txt"))), CopyRepository(api, File(ordner, "copytrading")),
            uebersetzer = app.tryfolio.market.Uebersetzer(api, kontingent, File(ordner, "uebersetzungen.json")),
        )
    }

    fun beenden() {
        // Ausstehende Aenderungen (Kanal auf Daemon-Threads) noch schreiben, sonst fehlt der letzte Trade
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(3_000L) { state.sichern() } }
        // Abgleich ueber einen Ordner: den letzten Stand noch ablegen, bevor das Fenster schliesst
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(5_000L) { runCatching { state.abgleichSchreiben() } } }
        state.pause()
        notifier.schliessen()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopApp(
    c: DesktopContainer,
    schnellsucheOffen: Boolean = false,
    onSchnellsucheOeffnen: () -> Unit = {},
    onSchnellsucheSchliessen: () -> Unit = {},
) {
    val settings by c.state.settingsFlow.collectAsState()
    val account by c.state.account.collectAsState()
    val system = isSystemInDarkTheme()
    val dark = Erscheinung.dunkel(settings.appearance, system)
    val sepia = Erscheinung.sepia(settings.appearance)

    // Bestehende Depots, etwa nach einem Import, ueberspringen die Einrichtung.
    val alreadyUsed = account.positions.isNotEmpty() || account.transactions.size > 1 || account.plans.isNotEmpty()
    LaunchedEffect(alreadyUsed, settings.onboarded) {
        if (alreadyUsed && !settings.onboarded) c.settings.update { it.copy(onboarded = true) }
    }
    // Android baut beim Sprachwechsel die Activity neu auf, hier die Oberflaeche. Waehrend der Einrichtung nicht,
    // damit Eingaben erhalten bleiben.
    LaunchedEffect(settings.sprache, settings.onboarded) {
        if (settings.onboarded) I18n.lang = settings.sprache
    }

    CompositionLocalProvider(LocalUriHandler provides Browser, LocalLifecycleOwner provides c.lebenszyklus) {
        TryfolioTheme(dark = dark, coloredChart = settings.coloredChart, sepia = sepia) {
            Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                Box(
                    Modifier.fillMaxSize().onPointerEvent(PointerEventType.Press) { e ->
                        if (e.buttons.isBackPressed) ZurueckVerteiler.zurueck()
                    },
                ) {
                    key(if (settings.onboarded) I18n.lang else null) {
                        when {
                            !settings.onboarded && !alreadyUsed -> EinrichtungSeite(c.state, onLanguage = { c.state.setLanguage(it, auto = it == app.tryfolio.data.Lang.system()) })
                            settings.guidePending -> GuideScreen(initial = settings.ownerName, state = c.state) {
                                c.scope.launch { c.settings.update { it.copy(guidePending = false) } }
                            }
                            else -> DesktopBreitbildRahmen(c.state, onSucheOeffnen = onSchnellsucheOeffnen) { AppNav(c.state) }
                        }
                    }
                    if (schnellsucheOffen && (settings.onboarded || alreadyUsed) && !settings.guidePending) {
                        DesktopSchnellsuche(c.state, onClose = onSchnellsucheSchliessen)
                    }
                }
            }
        }
    }
}

// Lebenszyklus fuer collectAsStateWithLifecycle: aktiv, solange das Fenster offen ist, CREATED, solange es
// minimiert ist. Entspricht onStart und onStop auf Android.
class Lebenszyklus : LifecycleOwner {
    private val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    override val lifecycle: Lifecycle get() = registry

    fun zustand(z: Lifecycle.State) {
        registry.currentState = z
    }
}
