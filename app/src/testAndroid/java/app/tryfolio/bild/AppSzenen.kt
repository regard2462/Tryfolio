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
 * Echter AppState fuer ganze Seiten in den Bildtests: eigener Ordner, Einstellungen im Arbeitsspeicher-Tresor, keine Netzabrufe
 * (BildTestBasis lenkt jede Verbindung auf einen Proxy, der sie ablehnt). Das Konto ist fest und erfunden. Kurse gibt es ohne Netz
 * nicht, die Seiten zeigen deshalb ihre Zustaende ohne Kurs.
 */
internal class TestApp(val state: AppState, private val bereich: CoroutineScope, private val ordner: File) {
    fun schliessen() {
        bereich.cancel()
        runCatching { ordner.deleteRecursively() }
    }
}

internal object AppSzenen {

    private object LeererTresor : TresorSpeicher {
        private val werte = HashMap<String, String>()
        override val verfuegbar: Boolean get() = true
        override fun lesen(name: String): TresorLesen = werte[name]?.let { TresorLesen.Wert(it) } ?: TresorLesen.Leer
        override fun schreiben(name: String, wert: String?) { if (wert == null) werte.remove(name) else werte[name] = wert }
    }

    // Konto mit drei Positionen, Guthaben und einem Verlauf ueber ein Jahr (feste Zeiten, unabhaengig vom Datum von heute)
    fun konto(): Account {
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

    fun erzeugen(konto: Account = konto()): TestApp {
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
