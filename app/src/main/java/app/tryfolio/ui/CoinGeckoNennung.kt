package app.tryfolio.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.market.SecRueckfall

// Nennung der Quelle direkt an den Daten von CoinGecko (Krypto-Suche, Coins im Trend), in der Hinweisschrift der App.
@Composable
internal fun CoinGeckoNennung(modifier: Modifier = Modifier) {
    Text(
        SecRueckfall.COINGECKO_NENNUNG,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
}
