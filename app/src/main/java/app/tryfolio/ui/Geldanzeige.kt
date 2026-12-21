package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.Waehrungsfolge

// Switch amounts in foreign currency by tapping, in the order of the setting „Waehrungen beim Antippen“ (Currencies on tap)
// (default: original currency, chosen currency, US dollar, euro). wahl is an entry of this sequence, ORIGINAL stands
// for the currency of the amount. Conversion uses the app's exchange rates (Yahoo's euro reference rates,
// refreshed hourly). If a rate is missing, the amount stays in the original currency.
class Geldanzeige(
    private val kurse: Map<String, Double>,
    private val wahl: String,
    private val setzen: (String) -> Unit,
    private val folge: List<String> = Waehrungsfolge.effectiveDisabled(Fmt.folge, Fmt.basis),
    // Rate per euro if the exchange rate table does not yet know the currency (directly after start)
    private val ersatz: (String) -> Double? = { null },
) {
    private fun sentenceOrRate(w: String): Double? = ExchangeRates.rate(w, kurse) ?: ersatz(w)


    private fun targetCurrencyFor(eintrag: String, waehrung: String) = if (eintrag == Waehrungsfolge.ORIGINAL) waehrung else eintrag

    // Currency in which an amount in waehrung is currently displayed.
    fun targetOf(waehrung: String): String {
        val z = targetCurrencyFor(wahl, waehrung)
        return if (z == waehrung || isConvertible(waehrung, z)) z else waehrung
    }

    private fun isConvertible(von: String, nach: String) = sentenceOrRate(von) != null && sentenceOrRate(nach) != null

    fun convertAmount(wert: Double, waehrung: String): Pair<Double, String> {
        val z = targetOf(waehrung)
        if (z == waehrung) return wert to waehrung
        val von = sentenceOrRate(waehrung) ?: return wert to waehrung
        val nach = sentenceOrRate(z) ?: return wert to waehrung
        return wert / von * nach to z
    }

    fun priceFor(wert: Double, waehrung: String): String {
        val (v, w) = convertAmount(wert, waehrung)
        return Fmt.price(v, Derivatives.currencySymbol(w))
    }

    fun compacted(wert: Double, waehrung: String): String {
        val (v, w) = convertAmount(wert, waehrung)
        return Fmt.compact(v) + " " + w
    }

    // Next entry of the sequence that visibly differs for waehrung; after the last one the first again.
    fun advance(waehrung: String) {
        if (folge.isEmpty()) return
        val jetzt = targetOf(waehrung)
        val ab = folge.indexOf(wahl)
        for (k in 1..folge.size) {
            val e = folge[Math.floorMod(ab + k, folge.size)]
            val z = targetCurrencyFor(e, waehrung)
            if (z != jetzt && (z == waehrung || isConvertible(waehrung, z))) { setzen(e); return }
        }
    }

    companion object {
        // First entry for the previous levels: 0 original currency, 1 US dollar, otherwise the currency currently displayed.
        // If the original currency is not part of the sequence, 0 also starts with the displayed currency.
        fun startCurrencyEntry(start: Int): String = when {
            start == 0 && Fmt.mitOriginal -> Waehrungsfolge.ORIGINAL
            start == 1 -> "USD"
            else -> Fmt.anzeigeWaehrung
        }
    }
}

@Composable
fun rememberMoneyDisplay(state: AppState, schluessel: String, start: Int = 0): Geldanzeige {
    val kurse by state.market.fxKurse.collectAsStateWithLifecycle()
    var wahl by rememberSaveable(schluessel, start) { mutableStateOf(Geldanzeige.startCurrencyEntry(start)) }
    return Geldanzeige(kurse, wahl, { wahl = it })
}

// Amount in the currency in which the page currently shows (display currency, on tapping the price the home currency), tap on the
// amount to move to the others of the sequence. The currency is read anew at every composition and not fixed at the first one, so that
// it does not differ from the page after start while settings and exchange rates are still loading. folgt: entry of the sequence that
// the amount follows as long as it has not been tapped.
@Composable
fun rememberFollowingMoneyDisplay(state: AppState, schluessel: String, folgt: String): Geldanzeige {
    val kurse by state.market.fxKurse.collectAsStateWithLifecycle()
    var eigene by rememberSaveable(schluessel) { mutableStateOf<String?>(null) }
    return Geldanzeige(kurse, eigene ?: folgt, { eigene = it }, ersatz = { w -> Fmt.perEuro(w).takeIf { it > 0 } })
}

// Amount of an insider transaction in the display currency; second figure: original small behind it if converted.
class InsiderGeld(private val anzeige: Geldanzeige) {
    val ziel: String get() = Fmt.anzeigeWaehrung
    fun convertAmount(wert: Double, w: String): Pair<Double, String> = anzeige.convertAmount(wert, w.ifBlank { ziel })
    fun text(wert: Double, w: String): Pair<String, String?> {
        val (v, z) = convertAmount(wert, w)
        fun f(x: Double, c: String) = Fmt.textWithSymbol(Fmt.compact(x), Derivatives.currencySymbol(c))
        return f(v, z) to (if (w.isNotBlank() && z != w) f(wert, w) else null)
    }
}

@Composable
fun rememberInsiderMoney(state: AppState): InsiderGeld {
    val kurse by state.market.fxKurse.collectAsStateWithLifecycle()
    return remember(kurse, Fmt.anzeigeWaehrung) { InsiderGeld(Geldanzeige(kurse, Fmt.anzeigeWaehrung, {})) }
}
