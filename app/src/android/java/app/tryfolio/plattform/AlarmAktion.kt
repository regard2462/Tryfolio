package app.tryfolio.plattform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import app.tryfolio.TryfolioApp
import app.tryfolio.engine.AlarmAktionen
import app.tryfolio.engine.AlarmBezug
import kotlinx.coroutines.launch

// Aktionen an der Mitteilung eines Alarms: zwei Stunden zurueckstellen, stumm stellen, pausieren, Kursalarm wieder scharf stellen.
// Der Empfaenger ist nicht exportiert; die Intents tragen nur Kuerzel, Name und Zahlen. Danach verschwindet die Mitteilung.
class AlarmAktion : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? TryfolioApp ?: return
        val aktion = runCatching { AlarmAktionen.Aktion.valueOf(intent.getStringExtra(AKTION).orEmpty()) }.getOrNull() ?: return
        val symbol = intent.getStringExtra(SYMBOL)?.takeIf { it.isNotBlank() && it.length <= 40 } ?: return
        val name = intent.getStringExtra(NAME).orEmpty().take(120)
        val art = intent.getStringExtra(ART).orEmpty()
        val nummer = intent.getIntExtra(NUMMER, 0)
        val pending = goAsync()
        app.container.scope.launch {
            try {
                val s = app.container.state
                when (aktion) {
                    AlarmAktionen.Aktion.ZURUECK -> s.alarmZurueckstellen(symbol)
                    AlarmAktionen.Aktion.STUMM -> s.alarmStumm(symbol)
                    AlarmAktionen.Aktion.PAUSE -> if (art.isNotEmpty()) s.alarmPausieren(symbol, art, true)
                    AlarmAktionen.Aktion.SCHARF -> s.markeWiederScharf(symbol, name, intent.getDoubleExtra(MARKE, 0.0), intent.getBooleanExtra(UEBER, true))
                }
                runCatching { NotificationManagerCompat.from(context).cancel(nummer) }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val AKTION = "aktion"
        private const val SYMBOL = "symbol"
        private const val NAME = "name"
        private const val ART = "art"
        private const val MARKE = "marke"
        private const val UEBER = "ueber"
        private const val NUMMER = "nummer"

        fun intent(context: Context, aktion: AlarmAktionen.Aktion, b: AlarmBezug, nummer: Int): Intent =
            Intent(context, AlarmAktion::class.java).setAction("app.tryfolio.alarm." + aktion.name + "." + nummer)
                .putExtra(AKTION, aktion.name).putExtra(SYMBOL, b.symbol).putExtra(NAME, b.name).putExtra(ART, b.art.orEmpty())
                .putExtra(MARKE, b.marke).putExtra(UEBER, b.ueber).putExtra(NUMMER, nummer)
    }
}
