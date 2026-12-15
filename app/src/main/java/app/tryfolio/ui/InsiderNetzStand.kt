package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

// [0.90] Der Insider-Stand einer Aktie kommt beim Aufruf der Seite erst vom Geraet und dann aus dem Netz. Rechnete die Seite mit dem ersten Stand,
// sprangen Insiderzeile und Waage (und mit ihr die Schwellen der Bewertung nach Modellen) beim Eintreffen des zweiten: Apple stand erst bei 0 Kaeufern
// und 1 Verkaeufer, dann bei 0 und 8. Jetzt zeigen Waage und Insiderzeile ihren Platzhalter, bis die Netzantwort da ist oder INSIDER_FRIST_MS
// verstrichen sind; danach gilt, was auf dem Geraet liegt, und die Zeilen aendern sich nicht mehr. Seite (Chancen und Risiken) und Marker der
// Signale rufen dieselbe Funktion, damit der Abruf je Wert nur einmal laeuft.
internal const val INSIDER_FRIST_MS = 8_000L

internal object InsiderNetzStand {
    // Wie lange ein erledigter Abruf gilt (danach holt der naechste Aufruf der Seite den Stand wieder nach)
    private const val GUELTIG_MS = 10 * 60_000L

    private val erledigt = ConcurrentHashMap<String, Long>()
    private val sperren = ConcurrentHashMap<String, Mutex>()

    // Liegt der Abruf dieses Werts hinter uns (Netzantwort oder Frist), und das vor weniger als GUELTIG_MS?
    fun bereit(schluessel: String, jetzt: Long = System.currentTimeMillis()): Boolean =
        erledigt[schluessel]?.let { jetzt - it < GUELTIG_MS } == true

    // Fuehrt den Abruf hoechstens frist Millisekunden aus und vermerkt ihn danach als erledigt, auch bei Fehler und Zeitueberschreitung.
    // Ein zweiter Aufruf fuer denselben Wert wartet auf den ersten (hoechstens dieselbe Frist) und ruft nicht noch einmal ab.
    // Gibt true zurueck, wenn die Netzantwort innerhalb der Frist kam.
    suspend fun sichern(schluessel: String, frist: Long = INSIDER_FRIST_MS, abruf: suspend () -> Unit): Boolean {
        if (bereit(schluessel)) return true
        return sperren.getOrPut(schluessel) { Mutex() }.withLock {
            if (bereit(schluessel)) return@withLock true
            var fertig = false
            var abgebrochen = false
            try {
                fertig = withTimeoutOrNull(frist) { abruf(); true } == true
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Die Seite wurde verlassen: der Abruf gilt nicht als erledigt
                abgebrochen = true
                throw e
            } catch (_: Exception) {
            } finally {
                if (!abgebrochen) erledigt[schluessel] = System.currentTimeMillis()
            }
            fertig
        }
    }

    // Nur fuer Tests
    internal fun vergessen() { erledigt.clear(); sperren.clear() }
}

// Gibt true zurueck, sobald der Netzstand der Insider-Meldungen dieses Werts da ist oder die Frist ablief (aktiv false: sofort). Bis dahin zeigen Waage und
// Insiderzeile ihren Platzhalter; die Waage fliesst auch in die Schwellen der Bewertung nach Modellen ein, darum rechnet nichts davon mit dem Zwischenstand.
@Composable
internal fun rememberInsiderBereit(state: AppState, symbol: String, isin: String, usWert: Boolean, euInsider: Boolean, aktiv: Boolean): Boolean {
    val schluessel = symbol + "|" + isin
    var bereit by remember(schluessel, aktiv) { mutableStateOf(!aktiv || InsiderNetzStand.bereit(schluessel)) }
    LaunchedEffect(schluessel, aktiv) {
        if (!aktiv || bereit) return@LaunchedEffect
        InsiderNetzStand.sichern(schluessel) { insiderNachladen(state, symbol, isin, usWert, euInsider) }
        bereit = true
    }
    return bereit
}
