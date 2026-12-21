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

    // Language with which this activity context was built.
    private var appliedLang: Lang = Lang.DE


    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Permission for notifications when turning on prices in the bar (0.88); the answer goes back to the UI
    private var kursAntwort: ((Boolean) -> Unit)? = null
    private val askKurse = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> kursAntwort?.invoke(ok); kursAntwort = null }

    // Date pickers, dialogs and sheets have their own windows and take their resources from the activity context.
    // That is why the language is set here. I18n.lang is already fixed at startup (AppContainer).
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
        // [0.86 return] Show the open card and pages again after opening from the recent apps overview. The marker
        // is stored on disk only without app lock.
        val rueckPrefs = getSharedPreferences("rueckkehr", Context.MODE_PRIVATE)
        RueckkehrMemo.speicher = { text -> if (!container.state.store.sperre.aktiv) rueckPrefs.edit().putString("stand", text).apply() }
        RueckkehrMemo.laden(
            RueckkehrMemo.dekodieren(rueckPrefs.getString("stand", null)), System.currentTimeMillis(),
            ausUebersicht = ((intent?.flags ?: 0) and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0,
            hatGespeichertenZustand = savedInstanceState != null,
            ausWidget = intent?.getStringExtra(app.tryfolio.plattform.Widgets.ZIEL) != null,
        )
        // Opened from a widget: show its page
        if (savedInstanceState == null) container.state.springeZu(intent?.getStringExtra(app.tryfolio.plattform.Widgets.ZIEL))

        // Window background matching the chosen appearance, so nothing flashes at startup.
        val startDark = Erscheinung.dunkel(
            container.initialSettings.appearance,
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES,
        )
        val startSepia = Erscheinung.sepia(container.initialSettings.appearance)
        window.setBackgroundDrawable(ColorDrawable(if (startDark) android.graphics.Color.BLACK else if (startSepia) Erscheinung.SEPIA_GRUND else android.graphics.Color.WHITE))

        // Ask only once: whoever declines is not asked again at the next start (notifications can be
        // turned on later in the system settings)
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

            // Existing portfolios skip the setup.
            val alreadyUsed = account.positions.isNotEmpty() || account.transactions.size > 1 || account.plans.isNotEmpty()
            LaunchedEffect(alreadyUsed, settings.onboarded) {
                if (alreadyUsed && !settings.onboarded) container.settings.update { it.copy(onboarded = true) }
            }
            // After a language change, rebuild the activity with a matching context (see attachBaseContext),
            // but not during setup, so that inputs are kept.
            LaunchedEffect(settings.sprache, settings.onboarded) {
                if (settings.onboarded && settings.sprache != appliedLang) {
                    I18n.lang = settings.sprache
                    recreate()
                }
            }

            // Open links only as web addresses
            val links = androidx.compose.runtime.remember { app.tryfolio.plattform.WebLinks(this@MainActivity) }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalUriHandler provides links) {
            TryfolioTheme(dark = dark, coloredChart = settings.coloredChart, sepia = sepia) {
                // Surface sets the text color; without it the text would be black on a black background.
                Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                    when {
                        // Save the language choice during setup immediately, otherwise German applies again after the restart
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
        // Otherwise the hook keeps this activity alive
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
        // Shaking hides amounts.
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
