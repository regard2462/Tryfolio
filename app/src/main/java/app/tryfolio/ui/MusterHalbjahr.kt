package app.tryfolio.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.Halbjahr
import app.tryfolio.i18n.HalbjahrTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S

internal fun halfYearText(key: String, vararg w: String): String = HalbjahrTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Halloween indicator of an index: mean return from November to April versus May to October and how often winter was
// ahead; expanded, both half-years as bars and the comparison „only invested in winter“ versus „invested throughout“
// as annual return (row in the „Muster der Vergangenheit“ (patterns of the past) section, ui/MusterVergangenheit.kt)
@Composable
internal fun HalfYearRow(x: Halbjahr.Index, monat: Int, auf: Boolean, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    PatternRow(
        halfYearText("name", S.vmIndex(x.id)), Fmt.signedPct(x.winter.mittel, 1),
        halfYearText("satz", Fmt.signedPct(x.sommer.mittel, 1), x.winterVorn.toString(), x.jahre.toString(), x.vonJahr.toString()), auf, onClick, quote = x.winterVorn.toFloat() / x.jahre.coerceAtLeast(1),
    ) {
        val werte = listOf(x.winter, x.sommer)
        val namen = listOf(halfYearText("winter"), halfYearText("sommer"))
        PatternBars(werte, if (Halbjahr.isInWinter(monat)) 0 else 1, name = { namen[it] }) { i ->
            S.vmBarHeader(namen[i], Fmt.signedPct(werte[i].mittel, 1), werte[i].positiv, werte[i].anzahl)
        }
        Spacer(Modifier.height(6.dp))
        Text(halfYearText("proJahr"), style = MaterialTheme.typography.labelSmall, color = grau)
        NameAndValue(halfYearText("halten"), Fmt.signedPct(x.haltenJahr, 1), Modifier.padding(top = 2.dp))
        NameAndValue(halfYearText("regel"), Fmt.signedPct(x.regelJahr, 1), Modifier.padding(top = 2.dp))
        Text(
            halfYearText(if (x.haltenJahr >= x.regelJahr) "fazit.halten" else "fazit.regel"), style = MaterialTheme.typography.bodySmall,
            color = grau, modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            halfYearText("grundlage", S.vmBasis(x.id, x.vonJahr, x.bisJahr)), style = MaterialTheme.typography.labelSmall, color = grau,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
