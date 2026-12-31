package app.tryfolio.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.RegelGlocke
import app.tryfolio.engine.StrategieLabor
import app.tryfolio.i18n.S

// Security for which the strategy test is currently open; the bell button on the selected rule reads it from here.
internal class RegelGlockeZiel(val state: AppState, val symbol: String, val name: String)

internal val LocalRegelGlocke = compositionLocalOf<RegelGlockeZiel?> { null }

// Bell on the selected rule for this security (buy and sell signal at the daily close). Missing for buy and
// hold; it can also be turned off in the security's bell sheet.
@Composable
internal fun RuleBellButton(regel: StrategieLabor.Regel) {
    val ziel = LocalRegelGlocke.current ?: return
    if (!RegelGlocke.isRulePossible(regel)) return
    val konto by ziel.state.account.collectAsStateWithLifecycle()
    val art = RegelGlocke.kindFor(regel)
    val an = konto.alerts.any { it.symbol == ziel.symbol && it.art == art }
    IconButton(onClick = {
        ziel.state.setStockAlertKinds(ziel.symbol, ziel.name, listOf(art), !an)
        if (!an) ziel.state.showToast(S.st("rg.gesetzt"))
    }) {
        Icon(
            if (an) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone,
            if (an) S.glockeAus else S.st("rg.setzen"),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}
