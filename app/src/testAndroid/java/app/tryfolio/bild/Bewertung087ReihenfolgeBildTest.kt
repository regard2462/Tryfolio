package app.tryfolio.bild

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.ui.ValuationSheetContent
import app.tryfolio.ui.Herkunft
import app.tryfolio.ui.SPANNE_PLATZ_TAG
import app.tryfolio.ui.SpannenQuelle
import app.tryfolio.ui.spannenLader
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sin

/*
 * Tryfolio 0.87: the "Bewertung" (valuation) sheet must not jump when opening. Previously "Bewertung gegen die eigene Geschichte" was at
 * the very top, stayed empty until the network replied and then pushed "Was im Kurs steckt" down. Now the order is fixed from the first
 * frame on: Was im Kurs steckt at the top, the history card at the bottom, with a placeholder until the reply. Measured are the position
 * of "Was im Kurs steckt" and the scroll position before and after the reply. Made-up numbers, without network.
 */
class Bewertung087ReihenfolgeBildTest : BildTestBasis() {

    @After
    fun resetValuationPath() {
        app.tryfolio.ui.spannenLader = { s, sym, q, p, k, j -> app.tryfolio.ui.loadRanges(s, sym, q, p, k, j) }
    }

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    private val kurse: List<Candle> by lazy {
        val start = dayOf("2014-01-06")
        (0 until 570).map { i ->
            val v = 100.0 + 25.0 * sin(i / 40.0) + i * 0.08
            Candle((start + i * 7L) * 86_400_000L, v, v, v, v)
        }
    }

    private val basen: List<Basis> by lazy {
        val tage = (2013..2024).flatMap { j -> listOf("03-31", "06-30", "09-30", "12-31").map { dayOf("$j-$it") } }
        tage.mapIndexed { i, t ->
            Basis(t, 4.0 + i * 0.05, 90_000.0 + i * 800.0, 20_000.0 + i * 100.0, 25_000.0 + i * 150.0, 1000.0, 9_000.0, 6_000.0, t + 30, 60_000.0 + i * 700.0)
        }
    }

    private fun quelle(art: Art): SpannenQuelle? {
        val letzteKurs = kurse.last().close
        val letzte = basen.lastOrNull { Historie078.valuationMultiple(art, it, letzteKurs) != null } ?: return null
        val heute = Historie078.valuationMultiple(art, letzte, letzteKurs)
        val s = Historie078.historyOf(art, basen, kurse, 1.0, letzteKurs, heute)?.spanne ?: return null
        return SpannenQuelle(art, s, basen, kurse, 1.0, letzteKurs, heute ?: s.heute, null, false, Herkunft.YAHOO, null)
    }

    private val profil = MarketApi.Profile(financialCurrency = "EUR", industry = "Software - Application", trailingPe = 21.0, priceToBook = 3.0, eps = 7.0)

    private val quote = Quote(symbol = "BSP", name = "Beispiel AG", price = 150.0, nativePrice = 150.0, currency = "EUR", nativeCurrency = "EUR", peRatio = 21.0)

    private fun y(text: String): Float =
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y

    @Test
    fun orderIsFixedBeforeAnswer() {
        val tor = CompletableDeferred<Unit>()
        spannenLader = { _, _, _, _, _, _ ->
            tor.await()
            listOfNotNull(quelle(Art.KGV), quelle(Art.KUV), quelle(Art.EV_EBITDA), quelle(Art.KBV))
        }
        val app = AppSzenen.createExport()
        val rollen = ScrollHalter()
        try {
            compose.setContent {
                Huelle(Varianten.seiten.first(), bildBreite) {
                    val scroll = rememberScrollState()
                    rollen.wert = scroll
                    Column(androidx.compose.ui.Modifier.verticalScroll(scroll)) {
                        Text("Kopf")
                        ValuationSheetContent(app.state, "BSP", quote, profil, null)
                    }
                }
            }
            compose.waitForIdle()
            // First frame: Was im Kurs steckt is there, the history card is not, the placeholder is in its place
            val rd = S.rdTitel
            val kopfVorher = y("Kopf")
            val rdVorher = y(rd)
            assertTrue("Was im Kurs steckt fehlt im ersten Bild", compose.onAllNodesWithText(rd).fetchSemanticsNodes().isNotEmpty())
            assertTrue("Platzhalter fehlt", compose.onAllNodes(hasTestTag(SPANNE_PLATZ_TAG)).fetchSemanticsNodes().isNotEmpty())
            assertEquals("Karte der Geschichte darf vor der Antwort nicht da sein", 0, compose.onAllNodesWithText(S.hqTitel).fetchSemanticsNodes().size)
            assertEquals(0, rollen.wert!!.value)
            tor.complete(Unit)
            compose.waitUntil(timeoutMillis = 20_000) { compose.onAllNodesWithText(S.hqTitel).fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            // After the reply: top section the same, scroll position the same, the history card below everything else
            assertEquals(kopfVorher, y("Kopf"), 0.5f)
            assertEquals("Was im Kurs steckt ist umgesprungen", rdVorher, y(rd), 0.5f)
            assertEquals(0, rollen.wert!!.value)
            assertTrue("Karte der Geschichte muss unter Was im Kurs steckt stehen", y(S.hqTitel) > y(rd))
            assertEquals(0, compose.onAllNodes(hasTestTag(SPANNE_PLATZ_TAG)).fetchSemanticsNodes().size)
        } finally {
            app.closeIt()
        }
    }

    // Reply without data: the placeholder goes away, nothing moves at the top
    @Test
    fun emptyAnswerDoesNotMoveTop() {
        val tor = CompletableDeferred<Unit>()
        spannenLader = { _, _, _, _, _, _ -> tor.await(); emptyList() }
        val app = AppSzenen.createExport()
        try {
            compose.setContent {
                Huelle(Varianten.seiten.first(), bildBreite) {
                    Column(androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) {
                        Text("Kopf")
                        ValuationSheetContent(app.state, "BSP", quote, profil, null)
                    }
                }
            }
            compose.waitForIdle()
            val rdVorher = y(S.rdTitel)
            tor.complete(Unit)
            compose.waitUntil(timeoutMillis = 20_000) { compose.onAllNodes(hasTestTag(SPANNE_PLATZ_TAG)).fetchSemanticsNodes().isEmpty() }
            compose.waitForIdle()
            assertEquals(rdVorher, y(S.rdTitel), 0.5f)
        } finally {
            app.closeIt()
        }
    }
}

internal class ScrollHalter { var wert: androidx.compose.foundation.ScrollState? = null }
