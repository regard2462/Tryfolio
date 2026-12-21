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

// What a calendar block (quarterly results, dividends, economic dates) shows. The dates come from Nasdaq, a source that
// requires consent: after consenting to Yahoo Finance it stays off. Without data and without consent, therefore, the
// note with the switch is shown and not the message that the calendar is unreachable.
internal enum class KalenderAnsicht { LAEDT, DATEN, HINWEIS, FEHLER }

internal object KalenderZustand {
    // nasdaqAus: Nasdaq is switched off or without consent; hatDaten: at least one date is available; fehlt: the fetch failed
    fun von(nasdaqAus: Boolean, hatDaten: Boolean, fehlt: Boolean): KalenderAnsicht = when {
        hatDaten -> KalenderAnsicht.DATEN
        nasdaqAus -> KalenderAnsicht.HINWEIS
        fehlt -> KalenderAnsicht.FEHLER
        else -> KalenderAnsicht.LAEDT
    }

    // Sources the calendar needs
    val QUELLE: String = Quellenrang.Q.NASDAQ

    // Heights of the placeholder in dp, following the finished rows (date row 66, economy row 73, date line 24, time header 28)
    const val DATUM_HOEHE = 24
    const val GRUPPE_HOEHE = 28
    const val TERMIN_HOEHE = 66
    const val WIRTSCHAFT_HOEHE = 73

    // Total height of the placeholder
    fun placeholderHeightDp(zeilen: Int, zeilenHoehe: Int, gruppen: Int): Int = DATUM_HOEHE + gruppen * GRUPPE_HOEHE + zeilen * zeilenHoehe
}

// Is Nasdaq switched off (consent missing or turned off by the user)? Redraws when the switch changes.
@Composable
internal fun rememberNasdaqOff(): Boolean {
    val aus by Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    return aus.contains(KalenderZustand.QUELLE) || !Quellenwahl.allowed(KalenderZustand.QUELLE)
}

// Note with a switch instead of the message that a calendar is unreachable
@Composable
internal fun NasdaqCalendarNote(oeffnen: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            Runde11Texte.t("kal.nasdaq"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        DisabledSourcesNote(listOf(KalenderZustand.QUELLE), oeffnen)
    }
}

// Placeholder of a calendar block while loading: date line, time headers and date rows at the height of the finished rows,
// so that nothing below jumps down when the dates arrive.
@Composable
internal fun CalendarPlaceholder(zeilen: Int, zeilenHoehe: Int = KalenderZustand.TERMIN_HOEHE, gruppen: Int = 0, zusatzDp: Int = 0, mitLogo: Boolean = true) {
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
