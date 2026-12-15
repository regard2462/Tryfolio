package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.engine.OrderVorschau0912
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.OrderVorschau0912Texte as T
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import app.tryfolio.orderVorschauDurchschau0912
import app.tryfolio.orderVorschauRendite0912
import app.tryfolio.ui.umbruch.Text

// Vorher-Nachher-Zeilen in der Uebersicht des Orderblatts (09.12.2026), unter "Guthaben danach" und vor den Warnungen:
// Anteil der Position am Depot, Dividendenrendite des Depots, Branche und Land mit ETF-Durchschau, beim Verkauf Gewinn und
// Steuer. Die Durchschau und die Rendite laden im Hintergrund; ihre Zeilen stehen von Anfang an da (feste Hoehe, nichts springt).

// Zeile mit Bezeichnung, Wert und optionaler Nebenangabe; ein Tipp zeigt darunter die Erklaerung.
@Composable
private fun VorschauZeile(schluessel: String, label: String, wert: String, farbe: Color?, info: String, hint: String? = null) {
    var offen by rememberSaveable(schluessel) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        KeyValueRow(label, wert, valueColor = farbe, hint = hint, onClick = { offen = !offen })
        if (offen) Text(
            info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
    }
}

private fun wechsel(v: OrderVorschau0912.VorNach, stellen: Int = 1): String =
    T.t("wechsel", Fmt.pct(v.vorher, stellen), Fmt.pct(v.nachher, stellen))

@Composable
internal fun OrderVorschauZeilen(
    state: AppState, key: String, name: String, symbol: String, hebelprodukt: Boolean, kauf: Boolean,
    menge: Double, kurs: Double, betrag: Double, marktorder: Boolean, marktkurs: Double,
) {
    if (!betrag.isFinite() || betrag <= 0.0 || menge <= 0.0) return
    val signal = LocalSignal.current
    // Bei Limit und Stopp zaehlt die Position zum Marktkurs (Wert im Depot), wie in der Durchschau; der Kurs der Order gilt nur fuer die Steuer
    val wertBetrag = if (marktorder || marktkurs <= 0.0) betrag else menge * marktkurs
    val v = remember(key, kauf, betrag) { state.valuation.value }

    // 1. Gewicht der Position: Kauf und Verkauf
    val gewicht = remember(key, kauf, wertBetrag) {
        OrderVorschau0912.gewicht(v.securities + v.cash, v.positions.filter { it.key == key }.sumOf { it.value }, wertBetrag, kauf, Trading.FEE)
    }
    gewicht?.let { g ->
        val klumpen = kauf && g.nachher >= OrderVorschau0912.KLUMPEN_PCT
        VorschauZeile(
            "gew", if (klumpen) T.t("gew.klumpen", Fmt.pct(OrderVorschau0912.KLUMPEN_PCT, 0)) else T.t("gew"), wechsel(g),
            if (klumpen) signal.warn else null, T.t("gew.info"),
        )
    }

    // 2. Branche und Land (Anteile am ganzen Depot wie "Anteil am Depot") nach der Durchschau mit den ETF-Bestaenden des Depots.
    // Beim Rechnen stehen zwei Platzhalter; danach nur die Zeilen, die sich aendern.
    val typ = Symbols.typeOf(symbol)
    val mitWert = !hebelprodukt && (typ == AssetType.STOCK || typ == AssetType.ETF)
    if (mitWert) {
        val ds by produceState<Pair<Boolean, OrderVorschau0912.Durchschau?>>(false to null, key, kauf, menge, marktkurs) {
            value = true to state.orderVorschauDurchschau0912(key, name, symbol, menge, if (marktkurs > 0.0) marktkurs else kurs, kauf)
        }
        val karte by produceState<app.tryfolio.engine.GlobusKarte?>(state.globusKarteBekannt()) {
            value = app.tryfolio.market.ohneAbbruch { state.globusKarte() }.getOrNull() ?: value
        }
        val fertig = ds.first
        val d = ds.second
        if (!fertig) {
            VorschauZeile("branche", T.t("branche"), T.t("rechnet"), null, T.t("gr.info"))
            VorschauZeile("land", T.t("land"), T.t("rechnet"), null, T.t("gr.info"))
        } else if (d != null) {
            val hinweis = if (d.ohneEtfBestand) T.t("gr.ohneBestand") else null
            // Laender kommen als ISO-2-Code: Name aus der Laenderkarte (Deutsch oder Englisch), sonst Tabelle, sonst der Code
            val deutsch = app.tryfolio.i18n.I18n.locale.language == "de"
            val landName = { a2: String -> karte?.nachA2(a2)?.name(deutsch) ?: S.countryName(a2) }
            @Composable fun zeile(id: String, labelKey: String, g: OrderVorschau0912.Gruppe?, name: (String) -> String, nebenangabe: String?) {
                if (g != null) VorschauZeile(id, T.t(labelKey, name(g.name)), T.t("wechsel", Fmt.pct(g.vorher, 1), Fmt.pct(g.nachher, 1)), null, T.t("gr.info"), hint = nebenangabe)
            }
            zeile("branche", "branche.name", d.branche.eigene, { S.industryName(it) }, null)
            zeile("brancheGr", "branche.groesste", d.branche.groesste, { S.industryName(it) }, null)
            zeile("land", "land.name", d.land.eigene, landName, hinweis)
            zeile("landGr", "land.groesste", d.land.groesste, landName, null)
            d.klumpen?.let { k ->
                VorschauZeile("klumpen", T.t("klumpen", k.name), Fmt.pct(k.pct, 1), signal.warn, T.t("klumpen.info"), hint = hinweis)
            }
        }
    }

    // 3. Dividendenrendite des Depots, wenn der Wert Dividende zahlt (Aktien und ETFs) und sie sich aendert
    if (!hebelprodukt && (typ == AssetType.STOCK || typ == AssetType.ETF)) {
        val rend by produceState<Pair<Boolean, OrderVorschau0912.VorNach?>>(false to null, key, kauf, wertBetrag) {
            value = true to state.orderVorschauRendite0912(key, symbol, wertBetrag, kauf)
        }
        val r = rend.second
        if (!rend.first) VorschauZeile("div", T.t("div"), T.t("rechnet"), null, T.t("div.info"))
        else if (r != null && !OrderVorschau0912.gleich(r.vorher, r.nachher, 2)) VorschauZeile("div", T.t("div"), wechsel(r, 2), null, T.t("div.info"))
    }

    // 4. Verkauf: geschaetzter Gewinn und Steuer, bei Limit und Stopp zum Kurs der Order
    if (!kauf) {
        val vorschau = remember(key, menge, kurs, marktorder) { state.previewSell(key, menge, if (marktorder) 0.0 else kurs) }
        val info = T.t(if (marktorder) "verkauf.info" else "verkauf.infoOrder")
        vorschau?.let { tx ->
            val gewinn = tx.realized >= 0.0
            // [0.90] In einer Fremdwaehrung mit dem Kurs der Kauftage fuer den Kaufwert (VerkaufTagKurs)
            val pos = state.account.value.positions.firstOrNull { it.key == key }
            val anzeige = pos?.let { app.tryfolio.engine.VerkaufTagKurs.vorschau(it, tx, state.settingsFlow.value.kostenbasisMethode) }?.realisiert ?: tx.realized
            VorschauZeile(
                "gewinn", if (gewinn) T.t("gewinn") else T.t("verlust"), Fmt.signedEuro(anzeige),
                if (tx.realized > 0.0) signal.up else if (tx.realized < 0.0) signal.down else null, info,
            )
            VorschauZeile("steuer", T.t("steuer"), Fmt.euro(tx.tax), null, info)
        }
    }
}
