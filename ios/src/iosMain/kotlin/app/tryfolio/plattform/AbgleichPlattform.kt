package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import app.tryfolio.engine.AbgleichOrdner

// Abgleich ueber einen Ordner (0.88): auf iOS noch nicht verfuegbar, weil es hier keine Verschluesselung gibt (siehe Krypto) und
// keinen Zugriff auf einen frei gewaehlten Ordner. Die Oberflaeche blendet die Zeile aus, wenn verfuegbar falsch ist.
object AbgleichPlattform {
    val verfuegbar: Boolean = false

    fun oeffnen(verweis: String): AbgleichOrdner? = null
}

@Composable
fun rememberAbgleichOrdnerWahl(fertig: (verweis: String, anzeige: String) -> Unit): () -> Unit = {}
