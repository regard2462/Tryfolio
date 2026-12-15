package app.tryfolio.bild

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.SignalUeberblick.Lage
import app.tryfolio.engine.SignalUeberblick.Quelle
import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.market.Vermoegen
import app.tryfolio.ui.AktionsZeile
import app.tryfolio.ui.FloatingPill
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.Kennzahlen
import app.tryfolio.ui.SparplanKnopf
import app.tryfolio.ui.SignalDaten
import app.tryfolio.ui.SignaleAnzeige
import app.tryfolio.ui.VermoegenZeile
import app.tryfolio.ui.vmNettoText
import app.tryfolio.ui.vmSpanneText
import app.tryfolio.engine.VermoegenAnzeige
import app.tryfolio.ui.bmText

/*
 * Szenen der Bildtests mit festen, erfundenen Daten. Sie stehen hier, damit die Bildtests und der Test auf einzeilige
 * Beschriftungen (EinzeiligBildTest) dasselbe zeigen. Keine Netzabrufe, kein Datum von heute, keine echten Personen.
 */
internal object Szenen {

    // ---------------------------------------------------------------- Leiste der Wertpapierseite

    // Streifen in kraeftigen Farben hinter dem Inhalt: ein durchsichtiger Knopf wuerde sie zeigen
    @Composable
    fun MitStreifen(inhalt: @Composable () -> Unit) {
        Box {
            Canvas(Modifier.matchParentSize()) {
                val h = 4.dp.toPx()
                var y = 0f
                var i = 0
                while (y < size.height) {
                    drawRect(if (i % 2 == 0) Color(0xFFE53935) else Color(0xFF43A047), Offset(0f, y), Size(size.width, h))
                    y += h
                    i++
                }
            }
            inhalt()
        }
    }

    // Aktionsleiste der Wertpapierseite (InstrumentScreen): gleiche Abstaende und weight(1f) wie dort
    @Composable
    fun Leiste(mitPosition: Boolean, aktiv: Boolean, kaufenAktiv: Boolean = aktiv) {
        AktionsZeile(
            listOf((if (mitPosition) S.sell else S.savingsPlan) to 0.dp, S.buy to 29.dp),
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        ) { knopf ->
            if (mitPosition) {
                FloatingPill(label = S.sell, filled = false, modifier = knopf) {}
            } else {
                SparplanKnopf(enabled = aktiv, modifier = knopf) {}
            }
            FloatingPill(label = S.buy, plus = true, filled = true, enabled = kaufenAktiv, modifier = knopf) {}
        }
    }

    @Composable
    fun LeisteAlle() {
        Column {
            Leiste(mitPosition = true, aktiv = true)
            Leiste(mitPosition = false, aktiv = true)
            Leiste(mitPosition = false, aktiv = false)
            Leiste(mitPosition = true, aktiv = true, kaufenAktiv = false)
        }
    }

    val leisteTexte: List<String> get() = listOf(S.sell, S.savingsPlan, S.buy)

    // ---------------------------------------------------------------- Einschaetzungen im Ueberblick

    fun signaleZeilen(): List<SignalDaten> = listOf(
        SignalDaten(
            Quelle.MODELLE, Lage.POSITIV, Widerspruch081Texte.t("w.modelle"),
            Widerspruch081Texte.t("w.modelle.n", "7", "142,00 \$"), bmText("ein." + Bewertungsmodelle.Einordnung.UNTERBEWERTET.name), {},
        ),
        SignalDaten(
            Quelle.ANALYSTEN, Lage.GEMISCHT, Widerspruch081Texte.t("w.analysten"),
            Widerspruch081Texte.t("w.an.n", "23"), Verstaendnis081Texte.t("sb.an.halten"), {},
        ),
        SignalDaten(
            Quelle.LEVERMANN, Lage.NEGATIV, Verstaendnis081Texte.t("sb.lev"),
            S.levKaufAbKurz(9), Verstaendnis081Texte.t("sb.lev.nein"), {},
        ),
        SignalDaten(
            Quelle.INSIDER, Lage.POSITIV, S.sgInsider, S.sgInsiderWert(5, 1), S.itStufe(3).replaceFirstChar { it.uppercase() }, {},
        ),
        SignalDaten(
            Quelle.WAAGE, Lage.NEGATIV, Verstaendnis081Texte.t("sb.waage"), "", S.bbStufe(0), {},
        ),
    )

    // SignaleAnzeige gibt mehrere Elemente nacheinander aus, in der App stehen sie in der Spalte der Seite
    @Composable
    fun Signale(sonder: Widerspruch.Sonder? = null, hinweis: String? = null) {
        Column { SignaleAnzeige(signaleZeilen(), sonder, hinweis) }
    }

    // Titel (Beschriftung) und Einstufung (Wert) je Zeile, in der Sprache der Variante
    fun signaleTitel(): List<String> = signaleZeilen().map { it.titel }
    fun signalePillen(): List<String> = signaleZeilen().map { it.pille }

    // ---------------------------------------------------------------- Personenseite (Politiker) mit Vermoegensmeldung

    fun kacheln(): List<List<Pair<String, String>>> = listOf(
        listOf(
            S.copyFilingsAll to Fmt.num(48.0, 0),
            S.calTrades to Fmt.num(212.0, 0),
            S.copyBuysEst to Fmt.dollarKompakt(18_400_000.0),
            S.copySalesEst to Fmt.dollarKompakt(9_700_000.0),
        ),
        listOf(
            S.mvMedian to S.mvTage(32),
            S.mvSpaet to Fmt.pct(38.0, 0),
            S.mvGeschaefte90 to "17",
            S.mvVolumen90 to Fmt.dollarKompakt(2_300_000.0),
        ),
    )

    // Vermoegen 1 bis 5 Mio. und Schulden 250.000 bis 500.000 Dollar (Spannen wie in den Jahresmeldungen)
    val vermoegen = Vermoegen.E(
        id = "B0", n = "Mustermann", v = "Erika", w = "XX", j = 2024,
        av = 1_000_001, ab = 5_000_000, sv = 250_001, sb = 500_000, z = 14,
    )

    @Composable
    fun Politik() {
        Column {
            kacheln().forEach { Kennzahlen(it) }
            VermoegenZeile(vermoegen, S.vmHinweis)
        }
    }

    // Beschriftungen und Werte der Kacheln
    fun kachelBeschriftungen(): List<String> = kacheln().flatten().map { it.first }
    fun kachelWerte(): List<String> = kacheln().flatten().map { it.second }

    // Zeilen der Vermoegensmeldung (KeyValueRow): Bezeichnung links, Spanne rechts
    fun vermoegenBeschriftungen(): List<String> = listOf(S.vmWerte, S.vmSchulden, S.vmNetto)
    fun vermoegenWerte(): List<String> {
        val t = VermoegenAnzeige.teile(vermoegen)
        return listOfNotNull(vmSpanneText(t.werte), t.schulden?.let { vmSpanneText(it) }, vmNettoText(t))
    }
}
