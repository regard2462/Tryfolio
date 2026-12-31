package app.tryfolio.bild

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.Position
import app.tryfolio.data.SettingsStore
import app.tryfolio.data.Snapshot
import app.tryfolio.data.Store
import app.tryfolio.data.TresorLesen
import app.tryfolio.data.TresorSpeicher
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File

/*
 * Real AppState for whole pages in the image tests: own folder, settings in the in-memory vault, no network fetches
 * (BildTestBasis directs every connection to a proxy that refuses it). The account is fixed and made up. Without a network there
 * are no prices, so the pages show their states without a price.
 */
internal class TestApp(val state: AppState, private val bereich: CoroutineScope, private val ordner: File) {
    fun closeIt() {
        bereich.cancel()
        runCatching { ordner.deleteRecursively() }
    }
}

internal object AppSzenen {

    private object LeererTresor : TresorSpeicher {
        private val werte = HashMap<String, String>()
        override val verfuegbar: Boolean get() = true
        override fun readFrom(name: String): TresorLesen = werte[name]?.let { TresorLesen.Wert(it) } ?: TresorLesen.Leer
        override fun writeOut(name: String, wert: String?) { if (wert == null) werte.remove(name) else werte[name] = wert }
    }

    // Account with three positions, cash balance and a history over one year (fixed times, independent of today's date)
    fun accountOf(): Account {
        val tag = 86_400_000L
        val start = java.time.Instant.parse("2025-12-01T12:00:00Z").toEpochMilli()
        return Account(
            cash = 2_350.40,
            deposited = 20_000.0,
            positions = listOf(
                Position(key = "AAPL", name = "Apple", symbol = "AAPL", qty = 12.0, avgPrice = 168.20, openedAt = start),
                Position(key = "MSFT", name = "Microsoft", symbol = "MSFT", qty = 5.0, avgPrice = 342.10, openedAt = start + 30 * tag),
                Position(key = "SAP.DE", name = "SAP", symbol = "SAP.DE", qty = 20.0, avgPrice = 184.50, openedAt = start + 60 * tag),
            ),
            history = (0..300 step 6).map { i -> Snapshot(start + i * tag, 18_000.0 + i * 31.0 + (if (i % 12 == 0) -240.0 else 120.0)) },
            createdAt = start,
        )
    }

    fun createExport(konto: Account = accountOf()): TestApp {
        val anwendung = ApplicationProvider.getApplicationContext<Application>()
        app.tryfolio.plattform.Plattform.init(anwendung)
        val ordner = File(anwendung.cacheDir, "bild-app-" + System.nanoTime()).also { it.mkdirs() }
        val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val einstellungen = SettingsStore(
            PreferenceDataStoreFactory.create(scope = bereich) { File(ordner, "settings.preferences_pb") }, LeererTresor,
        )
        val speicher = Store(File(ordner, "daten").also { it.mkdirs() }, bereich)
        speicher.replace(konto)
        val api = MarketApi()
        val markt = MarketRepository(api, bereich, File(ordner, "zweitnotiz.json"), File(ordner, "stand").also { it.mkdirs() })
        val zustand = AppState(speicher, markt, einstellungen, bereich)
        return TestApp(zustand, bereich, ordner)
    }
}
