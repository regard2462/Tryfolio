package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.IpoSperrfristen
import app.tryfolio.i18n.S
import app.tryfolio.market.IpoKalender

// „Sperrfristen“ (lock-up periods) tab of the IPOs (0.78): past IPOs whose lock-up period ends within the
// next 90 days according to the prospectus, the nearest end first. Per row company, „in x Tagen“ (in x days) as a badge, ticker and the
// locked share, as far as the prospectus names it; on the right the end date, below it the length of the period. A tap
// opens the IPO's sheet. The explanation is behind the info icon.
@Composable
internal fun IpoSperrfristSeite(
    liste: LazyListState, eintraege: List<IpoSperrfristen.Eintrag>?, geladen: Boolean, mitKontakt: Boolean, ohneFrist: List<String> = emptyList(),
    onAngebot: (IpoKalender.Angebot) -> Unit,
) {
    val voraus = Fmt.num(IpoSperrfristen.VORAUS_TAGE.toDouble(), 0)
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "kopf", contentType = "kopf") {
            MarktInfoKopf(ipoText("sperr.titel", voraus), ipoText("sperr.info", Fmt.num(IpoSperrfristen.KANDIDATEN.toDouble(), 0)))
        }
        val e = eintraege.orEmpty()
        when {
            !mitKontakt -> item(key = "kontakt") { EmptyHint(ipoText("sperr.kontakt")) }
            e.isEmpty() && !geladen -> item(key = "laedt") { EmptyHint(S.trLaedt) }
            e.isEmpty() -> item(key = "leer") { EmptyHint(ipoText("sperr.leer", voraus)) }
            else -> itemsIndexed(e, key = { _, it -> IpoSperrfristen.schluessel(it.angebot) }, contentType = { _, _ -> "sperrfrist" }) { zi, x -> MitTrenner(zi > 0) { IpoSperrfristZeile(x) { onAngebot(x.angebot) } } }
        }
        // Large IPOs without a fixed period in the prospectus would otherwise be missing from the list without a note
        if (mitKontakt && geladen && ohneFrist.isNotEmpty()) item(key = "ohne-frist", contentType = "hinweis") {
            Text(
                app.tryfolio.i18n.Runde7eTexte.t("sperr.ohneFrist", ohneFrist.joinToString(", ").trimEnd('.')),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
        if (mitKontakt && e.isNotEmpty()) item(key = "quellen") { QuellenAnhang(listOf(QuelleLink("SEC EDGAR", "https://www.sec.gov/edgar"))) }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun IpoSperrfristZeile(x: IpoSperrfristen.Eintrag, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val a = x.angebot
    // The next two weeks stand out
    val farbe = if (x.inTagen <= 14) LocalSignal.current.warn else Kategorie.farbe(0)
    val anteil = x.anteil?.let { ipoText(if (x.nachAngebot) "sperr.nach" else "sperr.vor", Fmt.pct(it, 0)) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IpoLogo(a)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NamenText(a.name, style = MaterialTheme.typography.titleSmall)
            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                IpoMarke(ipoTageText(x.inTagen), farbe)
                Spacer(Modifier.width(8.dp))
                Text(a.symbol.orEmpty(), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
            }
            if (anteil != null) Text(anteil, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.date(x.ende * IPO_TAG_MS + 12 * 3_600_000L), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            Text(ipoText("sperr.frist", Fmt.num(x.tage.toDouble(), 0)), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
        }
    }
}
