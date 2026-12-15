package app.tryfolio

import android.Manifest
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.LocaleList
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import app.tryfolio.ui.RueckkehrMemo
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.tryfolio.data.Appearance
import app.tryfolio.engine.Erscheinung
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.AppNav
import app.tryfolio.ui.GuideScreen
import app.tryfolio.ui.EinrichtungSeite
import app.tryfolio.ui.TryfolioTheme
import kotlinx.coroutines.launch
import kotlin.math.sqrt

class MainActivity : ComponentActivity() {

    private var shake: ShakeDetector? = null

    // Sprache, mit der dieser Activity-Kontext gebaut wurde.
    private var appliedLang: Lang = Lang.DE


    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Berechtigung fuer Mitteilungen beim Einschalten der Kurse in der Leiste (0.88); die Antwort geht an die Oberflaeche zurueck
    private var kursAntwort: ((Boolean) -> Unit)? = null
    private val askKurse = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> kursAntwort?.invoke(ok); kursAntwort = null }

    // Datumswaehler, Dialoge und Blaetter haben eigene Fenster und nehmen ihre Ressourcen vom Activity-Kontext.
    // Deshalb wird die Sprache hier gesetzt. I18n.lang steht beim Start schon fest (AppContainer).
    override fun attachBaseContext(newBase: Context) {
        appliedLang = I18n.lang
        val conf = Configuration(newBase.resources.configuration).apply { setLocales(LocaleList(I18n.locale)) }
        super.attachBaseContext(newBase.createConfigurationContext(conf))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TryfolioApp).container
        container.state.start()
        app.tryfolio.engine.KursLeisteHaken.anfragen = { antwort ->
            if (Build.VERSION.SDK_INT < 33) antwort(true) else { kursAntwort = antwort; askKurse.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        // [0.86 Rueckkehr] Offene Karte und Seiten nach dem Oeffnen aus der Uebersicht der letzten Apps wieder zeigen. Der Merker
        // liegt nur ohne App-Sperre auf der Platte.
        val rueckPrefs = getSharedPreferences("rueckkehr", Context.MODE_PRIVATE)
        RueckkehrMemo.speicher = { text -> if (!container.state.store.sperre.aktiv) rueckPrefs.edit().putString("stand", text).apply() }
        RueckkehrMemo.laden(
            RueckkehrMemo.dekodieren(rueckPrefs.getString("stand", null)), System.currentTimeMillis(),
            ausUebersicht = ((intent?.flags ?: 0) and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0,
            hatGespeichertenZustand = savedInstanceState != null,
            ausWidget = intent?.getStringExtra(app.tryfolio.plattform.Widgets.ZIEL) != null,
        )
        // Aus einem Widget geoeffnet: dessen Seite zeigen
        if (savedInstanceState == null) container.state.springeZu(intent?.getStringExtra(app.tryfolio.plattform.Widgets.ZIEL))

        // Fensterhintergrund passend zum gewaehlten Erscheinungsbild, damit beim Start nichts blitzt.
        val startDark = Erscheinung.dunkel(
            container.initialSettings.appearance,
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES,
        )
        val startSepia = Erscheinung.sepia(container.initialSettings.appearance)
        window.setBackgroundDrawable(ColorDrawable(if (startDark) android.graphics.Color.BLACK else if (startSepia) Erscheinung.SEPIA_GRUND else android.graphics.Color.WHITE))

        // Nur einmal fragen: wer ablehnt, wird beim naechsten Start nicht noch einmal gefragt (Mitteilungen lassen sich
        // danach in den Systemeinstellungen einschalten)
        if (Build.VERSION.SDK_INT >= 33 && !container.notifier.canNotify()) {
            val gefragt = getSharedPreferences("start_hinweise", Context.MODE_PRIVATE)
            if (!gefragt.getBoolean("mitteilungenGefragt", false)) {
                gefragt.edit().putBoolean("mitteilungenGefragt", true).apply()
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            val settings by container.state.settingsFlow.collectAsStateWithLifecycle()
            val account by container.state.account.collectAsStateWithLifecycle()
            val system = isSystemInDarkTheme()
            val dark = Erscheinung.dunkel(settings.appearance, system)
            val sepia = Erscheinung.sepia(settings.appearance)
            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                )
                window.setBackgroundDrawable(ColorDrawable(if (dark) android.graphics.Color.BLACK else if (sepia) Erscheinung.SEPIA_GRUND else android.graphics.Color.WHITE))
            }

            // Bestehende Depots ueberspringen die Einrichtung.
            val alreadyUsed = account.positions.isNotEmpty() || account.transactions.size > 1 || account.plans.isNotEmpty()
            LaunchedEffect(alreadyUsed, settings.onboarded) {
                if (alreadyUsed && !settings.onboarded) container.settings.update { it.copy(onboarded = true) }
            }
            // Nach einem Sprachwechsel die Activity mit passendem Kontext neu aufbauen (siehe attachBaseContext),
            // aber nicht waehrend der Einrichtung, damit Eingaben erhalten bleiben.
            LaunchedEffect(settings.sprache, settings.onboarded) {
                if (settings.onboarded && settings.sprache != appliedLang) {
                    I18n.lang = settings.sprache
                    recreate()
                }
            }

            // Links nur als Webadresse oeffnen
            val links = androidx.compose.runtime.remember { app.tryfolio.plattform.WebLinks(this@MainActivity) }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalUriHandler provides links) {
            TryfolioTheme(dark = dark, coloredChart = settings.coloredChart, sepia = sepia) {
                // Surface setzt die Textfarbe; ohne sie stuende Schrift schwarz auf schwarzem Grund.
                Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                    when {
                        // Sprachwahl in der Einrichtung sofort speichern, sonst gilt nach dem Neustart wieder Deutsch
                        !settings.onboarded && !alreadyUsed -> EinrichtungSeite(container.state, onLanguage = { container.state.setLanguage(it, auto = it == Lang.system()) })
                        settings.guidePending -> GuideScreen(initial = settings.ownerName, systemInsets = true, state = container.state) {
                            lifecycleScope.launch { container.settings.update { it.copy(guidePending = false) } }
                        }
                        else -> AppNav(container.state)
                    }
                }
            }
            }
        }
    }

    override fun onDestroy() {
        // Der Haken haelt sonst diese Activity fest
        app.tryfolio.engine.KursLeisteHaken.anfragen = { it(false) }
        kursAntwort = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (application as TryfolioApp).container.state.springeZu(intent.getStringExtra(app.tryfolio.plattform.Widgets.ZIEL))
    }

    override fun onStart() {
        super.onStart()
        val c = (application as TryfolioApp).container
        c.state.resume()
        // Schuetteln blendet Betraege aus.
        shake = ShakeDetector(this) {
            val s = c.state.settingsFlow.value
            if (s.shakeToHide) lifecycleScope.launch { c.settings.update { it.copy(hideBalances = !it.hideBalances) } }
        }.also { it.start() }
    }

    override fun onStop() {
        super.onStop()
        val c = (application as TryfolioApp).container
        c.state.pause()
        RueckkehrMemo.beimVerlassen(System.currentTimeMillis())
        shake?.stop(); shake = null
    }
}

private class ShakeDetector(private val context: Context, private val onShake: () -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var last = 0L

    fun start() {
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() { manager?.unregisterListener(this) }

    override fun onSensorChanged(event: SensorEvent) {
        val g = sqrt(event.values[0] * event.values[0] + event.values[1] * event.values[1] + event.values[2] * event.values[2]) / SensorManager.GRAVITY_EARTH
        if (g > 2.7f) {
            val now = System.currentTimeMillis()
            if (now - last > 1_200) { last = now; onShake() }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
