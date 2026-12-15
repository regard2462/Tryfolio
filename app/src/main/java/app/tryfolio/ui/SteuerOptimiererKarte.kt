package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.KostenbasisMethode
import app.tryfolio.engine.SteuerOptimierer085
import app.tryfolio.i18n.Ausbau085Texte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Interaktive Karte im Steuerbereich (Deutschland): zeigt je Position im Plus exakt, wie viele
// Anteile ohne 1 Cent Steuer verkauft werden koennen, um offenen Sparer-Pauschbetrag und Verlusttoepfe zu nutzen.
// Die Rechnung laeuft im Hintergrund; der Schluessel enthaelt Bestand und Kaufposten, aber keine Kurse, damit Kurs-Ticks
// keine neue Rechnung anstossen.
@Composable
internal fun SteuerOptimiererKarte(
    account: Account,
    positionen: List<ValuedPosition>,
    freibetragGesamt: Double,
    methode: KostenbasisMethode,
    verdeckt: Boolean,
) {
    val schluessel = positionen.joinToString("|") { vp ->
        "${vp.position.symbol}:${vp.position.qty}:${vp.position.lots.size}:${vp.position.avgPrice}"
    } + "#" + account.tax + "#" + freibetragGesamt + "#" + methode.name
    val ergebnis by produceState<SteuerOptimierer085.Ergebnis?>(null, schluessel) {
        value = withContext(Dispatchers.Default) {
            runCatching { SteuerOptimierer085.berechnen(account, positionen, freibetragGesamt, methode) }.getOrNull()
        }
    }
    val erg = ergebnis ?: return
    val signal = LocalSignal.current
    val geld: (Double) -> String = { if (verdeckt) "•••• " + Fmt.symbol else Fmt.euro(it) }

    SectionHeader(Ausbau085Texte.t("steuer.titel"))
    Column(
        Modifier.padding(horizontal = 20.dp).fillMaxWidth()
            .clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(14.dp),
    ) {
        Text(
            Ausbau085Texte.t("steuer.untertitel"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))

        val hatOffen = erg.offenerFreibetrag > 1.0 || erg.offenerAktientopf > 1.0 || erg.offenerAllgemeinerTopf > 1.0
        if (!hatOffen) {
            Text(Ausbau085Texte.t("steuer.nichtsOffen"), style = MaterialTheme.typography.bodyMedium)
        } else {
            if (erg.offenerFreibetrag > 1.0) {
                SteuerZeileKurz(Ausbau085Texte.t("steuer.freibetragOffen"), geld(erg.offenerFreibetrag))
            }
            if (erg.offenerAktientopf > 1.0) {
                SteuerZeileKurz(Ausbau085Texte.t("steuer.topfAktien"), geld(erg.offenerAktientopf))
            }
            if (erg.offenerAllgemeinerTopf > 1.0) {
                SteuerZeileKurz(Ausbau085Texte.t("steuer.topfAllg"), geld(erg.offenerAllgemeinerTopf))
            }

            if (erg.aktientopfOhneAktienWarnung) {
                Spacer(Modifier.height(6.dp))
                Text(
                    Ausbau085Texte.t("steuer.aktientopfWarnung", geld(erg.offenerAktientopf)),
                    style = MaterialTheme.typography.bodySmall,
                    color = signal.warn,
                )
            }

            Spacer(Modifier.height(10.dp))
            if (erg.vorschlaege.isEmpty()) {
                Text(
                    Ausbau085Texte.t("steuer.keineGewinne"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    Ausbau085Texte.t("steuer.empfehlung", Ausbau085Texte.t("steuer.methode." + methode.name)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (methode != KostenbasisMethode.FIFO) {
                    Text(
                        Ausbau085Texte.t("steuer.methodeHinweis"),
                        style = MaterialTheme.typography.labelSmall,
                        color = signal.warn,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (erg.vorschlaege.size > 1) {
                    Text(
                        Ausbau085Texte.t("steuer.verteilt"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                for (v in erg.vorschlaege.take(5)) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(v.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                Ausbau085Texte.t(if (v.typ == AssetType.STOCK) "steuer.stueckVerkaufen" else "steuer.einheitenVerkaufen", Fmt.qty(v.stueckVerkaufen)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = signal.up,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        SteuerZeileKurz(Ausbau085Texte.t("steuer.verkaufswert"), geld(v.verkaufsWertEur))
                        SteuerZeileKurz(Ausbau085Texte.t("steuer.gewinnSteuerpflichtig"), geld(v.steuerpflichtigerGewinnEur))
                        if (v.teilfreistellungAktiv) {
                            Text(
                                Ausbau085Texte.t("steuer.tfsHinweis", Fmt.pct(v.teilfreistellungPct.toDouble(), 0)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        if (erg.verlustKandidaten.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                Ausbau085Texte.t("steuer.verlustTitel"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            for (k in erg.verlustKandidaten.take(4)) {
                val topf = Ausbau085Texte.t(if (k.inAktientopf) "steuer.topfArtAktie" else "steuer.topfArtAllg")
                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    SteuerZeileKurz(k.name, geld(k.verlustEur))
                    Text(topf, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            Ausbau085Texte.t("steuer.haftung"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// Bezeichnung links (bricht bei Bedarf um), Wert rechts in einer Zeile
@Composable
private fun SteuerZeileKurz(links: String, rechts: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(links, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text(rechts, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
    }
}
