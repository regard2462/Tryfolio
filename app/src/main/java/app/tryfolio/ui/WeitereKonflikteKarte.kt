package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.KonfliktWiki
import app.tryfolio.engine.ThemaNachrichten
import app.tryfolio.i18n.Krieg0912Texte
import app.tryfolio.konfliktEintragLink
import kotlinx.coroutines.launch
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Konflikte084Texte

// Eigene farbige Karte fuer laufende Konflikte aus der Wikipedia-Live-Liste, die noch nicht in den
// gebuendelten UCDP-Daten stehen. Zeigt nur Fakten und Titel (Name, Region, Beginn, Intensitaet, Link), keinen Fliesstext.
@Composable
internal fun WeitereKonflikteKarte(
    eintraege: List<KonfliktWiki.Eintrag>,
    listeUrl: String,
    modifier: Modifier = Modifier,
    kurzLimit: Int = 5,
    state: app.tryfolio.AppState? = null,
) {
    if (eintraege.isEmpty()) return
    val uri = appLinks()
    val linkScope = androidx.compose.runtime.rememberCoroutineScope()
    val deutsch = I18n.lang == Lang.DE
    val signal = LocalSignal.current
    val rahmenFarbe = Kategorie.ocker.copy(alpha = 0.42f)
    val flaecheFarbe = Kategorie.ocker.copy(alpha = 0.11f)
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var alleOffen by rememberSaveable(eintraege.size) { mutableStateOf(false) }
    val sichtbar = if (alleOffen || eintraege.size <= kurzLimit) eintraege else eintraege.take(kurzLimit)

    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(Radius.card))
            .background(flaecheFarbe)
            .border(1.dp, rahmenFarbe, RoundedCornerShape(Radius.card))
            .padding(16.dp),
    ) {
        Text(
            Konflikte084Texte.t("karte.titel"),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            Konflikte084Texte.t("karte.unter"),
            style = MaterialTheme.typography.bodySmall,
            color = grau,
        )
        Spacer(Modifier.height(10.dp))

        sichtbar.forEachIndexed { idx, e ->
            if (idx > 0) {
                HorizontalDivider(color = rahmenFarbe.copy(alpha = 0.4f), modifier = Modifier.padding(vertical = 8.dp))
            }
            val intFarbe = when (e.intensitaet) {
                KonfliktWiki.INT_SCHWER, KonfliktWiki.INT_KRIEG -> signal.down
                KonfliktWiki.INT_BEGRENZT -> Kategorie.ocker
                else -> grau
            }
            val fakten = listOfNotNull(
                KonfliktWiki.regionLokal(e.region, deutsch).takeIf { it.isNotBlank() },
                e.beginn.takeIf { it.isNotBlank() }?.let { Konflikte084Texte.t("seit", it) },
                Konflikte084Texte.t("int." + e.intensitaet).takeIf { it.isNotBlank() },
            ).joinToString("  ")

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) {
                        // Zeile der deutschen Liste ohne deutschen Artikel: der englische Artikel (KonfliktWikiLader.kt)
                        linkScope.launch {
                            val ziel = if (state != null && KonfliktWiki.ohneArtikelLink(e)) state.konfliktEintragLink(e, listeUrl) else e.url.ifBlank { listeUrl }
                            runCatching { uri.openUri(ziel) }
                        }
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        e.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (fakten.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            fakten,
                            style = MaterialTheme.typography.labelSmall,
                            color = intFarbe,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                ChevronRight(color = grau.copy(alpha = 0.7f))
            }
            // Aktuelle Nachrichten (0.88) zu diesem Konflikt in einem Blatt
            if (state != null) {
                var nachrichten by rememberSaveable(e.name) { mutableStateOf(false) }
                Text(
                    Krieg0912Texte.t("nachrichten"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(role = Role.Button) { nachrichten = true }.padding(top = 4.dp, bottom = 2.dp),
                )
                if (nachrichten) {
                    NachrichtenBlatt(
                        state, "wiki-" + e.name, e.name, ThemaNachrichten.konflikt(e.name, deutsch), ThemaNachrichten.konflikt(e.name, deutsch),
                    ) { nachrichten = false }
                }
            }
        }

        if (eintraege.size > kurzLimit) {
            Spacer(Modifier.height(10.dp))
            Text(
                if (alleOffen) Konflikte084Texte.t("karte.weniger") else Konflikte084Texte.t("karte.mehr", eintraege.size.toString()),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(role = Role.Button) { alleOffen = !alleOffen }
                    .padding(vertical = 4.dp),
            )
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = rahmenFarbe.copy(alpha = 0.4f))
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                Konflikte084Texte.t("karte.quelle"),
                style = MaterialTheme.typography.labelSmall,
                color = grau,
                modifier = Modifier.clickable(role = Role.Button) {
                    val lizenz = if (deutsch) WikiQuellen.LIZENZ_DE else WikiQuellen.LIZENZ_EN
                    runCatching { uri.openUri(lizenz) }
                },
            )
            Text(
                Konflikte084Texte.t("karte.liste"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(role = Role.Button) {
                    runCatching { uri.openUri(listeUrl) }
                },
            )
        }
    }
}
