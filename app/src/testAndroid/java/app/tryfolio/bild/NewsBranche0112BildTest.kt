package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import app.tryfolio.i18n.NewsBranchenTexte
import app.tryfolio.market.Rss
import app.tryfolio.ui.EmptyHint
import app.tryfolio.ui.NewsArtenLeiste
import app.tryfolio.ui.NewsBranchenInhalt
import app.tryfolio.ui.NewsZeile
import app.tryfolio.ui.TeilZeile
import app.tryfolio.ui.Trennlinie
import org.junit.Test

/*
 * Tryfolio 0.86: Nachrichten nach Branche oder Thema. Drei Szenen mit erfundenen Schlagzeilen, ohne Netz: Pillenzeile mit gewaehlter
 * Branche und Schlagzeilen, das leere Thema, und die Zeile "Nachrichten" unter den Zeilen "Aktien" und "Durchbrueche" einer
 * aufgeklappten Zeile der Trends. Dazu der Inhalt des Auswahlblatts (das Blatt selbst ist ein eigenes Fenster).
 * Deutsch und Englisch, hell und dunkel, Schrift 1,0 und 2,0.
 */
class NewsBranche0112BildTest : BildTestBasis() {

    private val jetzt = 1_800_000_000_000L

    private fun e(titel: String, quelle: String, minuten: Int, text: String = "") =
        Rss.Eintrag(titel = titel, link = "https://beispiel.test/" + titel.hashCode(), zeit = jetzt - minuten * 60_000L, zusammenfassung = text, herausgeber = quelle, quelle = quelle, kategorien = setOf(Rss.Kategorie.UNTERNEHMEN))

    private val liste = listOf(
        e("Erfundener Ölpreis steigt nach Beschluss der Förderländer", "Beispiel Wirtschaft", 12, "Der Preis für ein Fass legt zu."),
        e("Nordlichtwerke erweitert das Feld vor der Küste", "Beispiel Börse", 95),
        e("Raffinerien melden volle Auftragsbücher im Winter", "Beispiel Magazin", 240),
    )

    @Test
    fun newsMitBranche() {
        aufnehmen("news_branche_oel", Varianten.barrierefrei) {
            Column {
                NewsArtenLeiste(
                    null, 0, onArt = {}, onKurs = {}, thema = null, onThema = {},
                    branche = "oel", brancheEintraege = liste, onBranche = {},
                )
                liste.forEachIndexed { i, x ->
                    if (i > 0) Trennlinie()
                    NewsZeile(
                        x, art = null, artSymbol = null, artAenderung = null, themen = emptyList(), themaGewaehlt = null, onThema = {},
                        wichtig = false, gemerkt = false, linkFarbe = Color(0xFF3B82F6), onMerken = {}, zeitZeigen = true, onClick = {},
                    )
                }
            }
        }
    }

    @Test
    fun leeresThema() {
        aufnehmen("news_branche_leer", Varianten.barrierefrei) {
            Column {
                NewsArtenLeiste(
                    null, 0, onArt = {}, onKurs = {}, thema = null, onThema = {},
                    branche = "quanten", brancheEintraege = emptyList(), onBranche = {},
                )
                EmptyHint(NewsBranchenTexte.t("bn.leer", app.tryfolio.ui.brancheName("quanten", app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)))
            }
        }
    }

    @Test
    fun zeileNachrichtenInDenTrends() {
        aufnehmen("trends_zeile_nachrichten", Varianten.barrierefrei) {
            val grau = MaterialTheme.colorScheme.onSurfaceVariant
            Column {
                TeilZeile(app.tryfolio.i18n.S.stocks, null, "13", grau, false) {}
                TeilZeile(app.tryfolio.i18n.S.dbTitel, null, app.tryfolio.i18n.S.dbNeuAnzahl(5), MaterialTheme.colorScheme.primary, false) {}
                TeilZeile(NewsBranchenTexte.t("bn.zeile"), null, "12", grau, false) {}
            }
        }
    }

    @Test
    fun zeileNachrichtenInDerBranchenphase() {
        val tag = 86_400_000L
        val verlauf = (0 until 60).map { i -> (1_700_000_000_000L + i * tag) to (100.0 + i * 0.4 + (i % 7)) }
        val phase = app.tryfolio.engine.Marktphase.Phase(
            "XLE", app.tryfolio.engine.Marktphase.Art.BULLE, 1_700_000_000_000L + 10 * tag, -4.2, 38.0, false, 6.5, true, 1_700_000_000_000L + 20 * tag, 90.0, verlauf,
        )
        aufnehmen("branchenphase_zeile_nachrichten", Varianten.barrierefrei) {
            val grau = MaterialTheme.colorScheme.onSurfaceVariant
            app.tryfolio.ui.MarktphaseZeile(phase, "Öl und Gas", true, {
                TeilZeile(NewsBranchenTexte.t("bn.zeile"), null, "17", grau, false) {}
            }) {}
        }
    }

    @Test
    fun auswahlBlatt() {
        aufnehmen("news_branche_auswahl", Varianten.barrierefrei) {
            NewsBranchenInhalt("oel", mapOf("oel" to 14, "banken" to 9, "halbleiter" to 21, "goldminen" to 3), {}, {})
        }
    }
}
