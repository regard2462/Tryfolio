package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.Epu
import app.tryfolio.engine.Gpr
import app.tryfolio.engine.KonfliktReihe
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.LangeLageTexte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Bundled file, read once and held for all cards (like LangreihenLader). Applies per process; the data
// comes via Daten.text, i.e. with the state the data bundle last delivered.
internal class DateiLader<T : Any>(private val lese: () -> T?) {
    @Volatile private var wert: T? = null
    @Volatile private var versucht = false

    fun storedValue(): T? = wert

    suspend fun loadFrom(): T? {
        if (versucht) return wert
        val d = withContext(Dispatchers.Default) { runCatching(lese).getOrNull() }
        wert = d
        versucht = true
        return d
    }
}

internal object LangeLageDaten {
    val gpr = DateiLader { Gpr.readFrom(app.tryfolio.market.Daten.text(Gpr.DATEI)) }
    val epu = DateiLader { Epu.readFrom(app.tryfolio.market.Daten.text(Epu.DATEI)) }
    val damodaran = DateiLader { Damodaran.readFrom(app.tryfolio.market.Daten.text(Damodaran.DATEI)) }
    val damodaranFirmen = DateiLader { app.tryfolio.engine.DamodaranFirmen.readFrom(app.tryfolio.market.Daten.text(app.tryfolio.engine.DamodaranFirmen.DATEI)) }
    val konflikte = DateiLader { KonfliktReihe.readFrom(app.tryfolio.market.Daten.text(KonfliktReihe.DATEI)) }
}

// File of the card: the held state immediately, otherwise after reading in the background
@Composable
internal fun <T : Any> DateiLader<T>.rememberFileData(): T? {
    var d by remember { mutableStateOf(storedValue()) }
    LaunchedEffect(Unit) { if (d == null) d = loadFrom() }
    return d
}

// Text of the cards in the app's language
internal fun longViewText(key: String, vararg w: String): String = LangeLageTexte.t(key, *w)

// Date of the file (YYYY-MM-DD) as a date in the display language
internal fun dayToDateText(tag: String): String {
    val t = tag.split("-")
    return if (t.size == 3 && I18n.locale.language == "de") t[2] + "." + t[1] + "." + t[0] else tag
}
