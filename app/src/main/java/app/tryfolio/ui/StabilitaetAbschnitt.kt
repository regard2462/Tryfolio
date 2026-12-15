package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import app.tryfolio.engine.Stabilitaet
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi

// Stabilitaet im Bilanzblatt: Nettoschulden gegen Eigenkapital, freien Cashflow und EBITDA, je mit Ampel und Schwellen.
// Ohne Schuldenangabe erscheint nichts.
@Composable
internal fun StabilitaetAbschnitt(p: MarketApi.Profile, state: app.tryfolio.AppState? = null, symbol: String = "") {
    // Zinsdeckung des letzten Geschaeftsjahrs (Gewinn vor Zinsen durch Zinsaufwand), wo die Quelle den Zinsaufwand nennt
    val jahre by produceState<List<app.tryfolio.engine.Qualitaet.Jahr>?>(null, symbol) {
        value = if (state == null) null else runCatching { state.jahresabschluesse(symbol) }.getOrNull()
    }
    // Der freie Cashflow ist derselbe wie in „Alle Kennzahlen“: die letzten zwoelf Monate aus den Abschluessen, sonst der Wert der Quelle
    val zeilen = remember(p, jahre) { Stabilitaet.berechne(p.totalDebt, p.totalCash, p.equity, jahre?.lastOrNull()?.freierCashflowLaufend ?: p.freeCashflow, p.ebitda) }
    val zins = remember(jahre) { jahre?.lastOrNull()?.let { app.tryfolio.engine.Kapitalkennzahlen.zinsdeckung(it) }?.takeIf { it.isFinite() } }
    val zinsFrei = remember(jahre) { jahre?.lastOrNull()?.let { app.tryfolio.engine.Kapitalkennzahlen.zinsFrei(it) } == true }
    if (zeilen.isEmpty() && zins == null && !zinsFrei) return
    SectionHeader(S.stabTitel)
    // Deckt die Kasse die Schulden, stehen nicht drei gleiche Zeilen "Keine Nettoschulden" da, sondern eine (Runde 8b, 976)
    if (zeilen.isNotEmpty() && zeilen.all { it.lage == Stabilitaet.Lage.KEINE_NETTOSCHULDEN }) {
        AmpelZeile(app.tryfolio.i18n.Runde8bTexte.t("stab.netto"), app.tryfolio.engine.Bewertungsblick.Ampel.GRUEN, S.stabKeine, app.tryfolio.i18n.Runde8bTexte.t("stab.kasse"), null)
    } else zeilen.forEach { z ->
        val satz = when (z.lage) {
            Stabilitaet.Lage.KEINE_NETTOSCHULDEN -> S.stabKeine
            Stabilitaet.Lage.NENNER_NEGATIV -> S.stabNegativ(z.kennzahl.name)
            Stabilitaet.Lage.WERT -> S.stabSatz(
                z.kennzahl.name,
                when (z.kennzahl) {
                    Stabilitaet.Kennzahl.GEARING -> Fmt.pct(z.wert, 0)
                    else -> Fmt.num(z.wert, 1)
                },
            )
        }
        AmpelZeile(S.stabName(z.kennzahl.name), z.ampel, satz, S.stabSchwelle(z.kennzahl.name), null)
    }
    if (zins == null && zinsFrei) AmpelZeile(app.tryfolio.i18n.Runde8bTexte.t("stab.zins"), app.tryfolio.engine.Bewertungsblick.Ampel.GRUEN, app.tryfolio.i18n.Runde8bTexte.t("stab.zinsFrei"), app.tryfolio.i18n.Runde8bTexte.t("stab.zinsSchwelle"), null)
    zins?.let {
        val ampel = if (it >= 5.0) app.tryfolio.engine.Bewertungsblick.Ampel.GRUEN else if (it >= 2.0) app.tryfolio.engine.Bewertungsblick.Ampel.GELB else app.tryfolio.engine.Bewertungsblick.Ampel.ROT
        AmpelZeile(app.tryfolio.i18n.Runde8bTexte.t("stab.zins"), ampel, Fmt.num(it, 1) + "×", app.tryfolio.i18n.Runde8bTexte.t("stab.zinsSchwelle"), null)
    }
}
