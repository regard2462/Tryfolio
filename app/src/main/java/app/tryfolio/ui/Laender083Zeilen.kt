package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.Laender083
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Laender083Texte
import app.tryfolio.market.ohneAbbruch

// [0.83] Weltbank-Zeilen im Laenderblatt (engine/Laender083.kt): laden erst, wenn der Abschnitt im Blatt erscheint (die
// Abschnitte sind Eintraege einer LazyColumn), nur die Kennungen dieses Abschnitts, je Kennung ein Abruf fuer alle Laender.

// Zeilen der Gruppe fuer das Land; leer, solange geladen wird und wenn das Land keinen Wert hat.
@Composable
internal fun rememberLaender083(state: AppState, land: GlobusLand, gruppe: Laender083.Gruppe): List<Laender083.Zeile> {
    // [Ruckeln] Im Blatt gehalten: beim Zurueckrollen stehen die Zeilen gleich da, ohne neuen Abruf
    var zeilen by rememberBlatt("083.$gruppe") { emptyList<Laender083.Zeile>() }
    var geholt by rememberBlatt("083.geholt.$gruppe") { false }
    val jahr = remember { java.time.LocalDate.now(java.time.ZoneOffset.UTC).year }
    LaunchedEffect(land, gruppe) {
        if (geholt) return@LaunchedEffect
        val reihen = ohneAbbruch { state.weltbankViele(Laender083.kennungen(gruppe)) }.getOrDefault(emptyMap())
        // [Ruckeln] Rechnen im Hintergrund, nicht im Hauptfaden
        zeilen = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Laender083.zeilen(gruppe, land.a3, reihen, jahr) }
        geholt = true
    }
    return zeilen
}

// Wert mit Einheit und Jahr: "3,9 % (2025)", "68,94 Bio. $ (2025)". Das Jahr steht immer dabei, die Weltbank liefert je Land das juengste.
internal fun laender083Wert(z: Laender083.Zeile): String {
    val t = when (z.kennzahl.einheit) {
        Laender083.Einheit.PROZENT -> if (z.wert < 0) Fmt.signedPct(z.wert, 1) else Fmt.pct(z.wert, 1)
        Laender083.Einheit.DOLLAR, Laender083.Einheit.DOLLAR_VZ ->
            Laender083.dollarText(z.wert, I18n.locale.language == "de") { Fmt.compact(it) }
    }
    return "$t (${z.jahr})"
}

internal fun laender083Bezeichnung(z: Laender083.Zeile): String = Laender083Texte.label(z.kennzahl)

internal fun laender083Info(z: Laender083.Zeile): String = Laender083Texte.info(z.kennzahl)
