package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.i18n.Runde11Texte
import app.tryfolio.ui.umbruch.Text

// Was ein Kalenderblock (Quartalszahlen, Dividenden, Wirtschaftstermine) zeigt. Die Termine kommen von Nasdaq, einer Quelle mit
// Zustimmungspflicht: Nach der Zustimmung zu Yahoo Finance bleibt sie aus. Ohne Daten und ohne Zustimmung steht darum der
// Hinweis mit dem Schalter da und nicht die Meldung, der Kalender sei nicht erreichbar.
internal enum class KalenderAnsicht { LAEDT, DATEN, HINWEIS, FEHLER }

internal object KalenderZustand {
    // nasdaqAus: Nasdaq ist abgeschaltet oder ohne Zustimmung; hatDaten: mindestens ein Termin liegt vor; fehlt: der Abruf ist gescheitert
    fun von(nasdaqAus: Boolean, hatDaten: Boolean, fehlt: Boolean): KalenderAnsicht = when {
        hatDaten -> KalenderAnsicht.DATEN
        nasdaqAus -> KalenderAnsicht.HINWEIS
        fehlt -> KalenderAnsicht.FEHLER
        else -> KalenderAnsicht.LAEDT
    }

    // Quellen, die der Kalender braucht
    val QUELLE: String = Quellenrang.Q.NASDAQ

    // Hoehen des Platzhalters in dp, nach den fertigen Zeilen (Terminzeile 66, Wirtschaftszeile 73, Datumszeile 24, Zeitkopf 28)
    const val DATUM_HOEHE = 24
    const val GRUPPE_HOEHE = 28
    const val TERMIN_HOEHE = 66
    const val WIRTSCHAFT_HOEHE = 73

    // Gesamthoehe des Platzhalters
    fun platzDp(zeilen: Int, zeilenHoehe: Int, gruppen: Int): Int = DATUM_HOEHE + gruppen * GRUPPE_HOEHE + zeilen * zeilenHoehe
}

// Ist Nasdaq abgeschaltet (Zustimmung fehlt oder vom Nutzer aus)? Zeichnet neu, wenn der Schalter wechselt.
@Composable
internal fun rememberNasdaqAus(): Boolean {
    val aus by Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    return aus.contains(KalenderZustand.QUELLE) || !Quellenwahl.erlaubt(KalenderZustand.QUELLE)
}

// Hinweis mit Schalter statt der Meldung, ein Kalender sei nicht erreichbar
@Composable
internal fun NasdaqKalenderHinweis(oeffnen: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            Runde11Texte.t("kal.nasdaq"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        QuellenAusHinweis(listOf(KalenderZustand.QUELLE), oeffnen)
    }
}

// Platzhalter eines Kalenderblocks beim Laden: Datumszeile, Zeitkoepfe und Terminzeilen in der Hoehe der fertigen Zeilen,
// damit nichts darunter nach unten springt, wenn die Termine eintreffen.
@Composable
internal fun KalenderPlatzhalter(zeilen: Int, zeilenHoehe: Int = KalenderZustand.TERMIN_HOEHE, gruppen: Int = 0, zusatzDp: Int = 0, mitLogo: Boolean = true) {
    val farbe = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
    Column {
        Box(Modifier.fillMaxWidth().height(KalenderZustand.DATUM_HOEHE.dp).padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.width(110.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
        }
        repeat(gruppen) {
            Box(Modifier.fillMaxWidth().height(KalenderZustand.GRUPPE_HOEHE.dp).padding(horizontal = 20.dp), contentAlignment = Alignment.BottomStart) {
                Box(Modifier.width(150.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
            }
        }
        repeat(zeilen) {
            Row(Modifier.fillMaxWidth().height(zeilenHoehe.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                if (mitLogo) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(farbe))
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    Box(Modifier.width(140.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.width(80.dp).height(11.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.width(56.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(farbe))
            }
        }
        if (zusatzDp > 0) Spacer(Modifier.height(zusatzDp.dp))
    }
}
