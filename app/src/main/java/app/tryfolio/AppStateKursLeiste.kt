package app.tryfolio

import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import app.tryfolio.data.Settings
import app.tryfolio.engine.KursLeiste
import app.tryfolio.engine.Runde8bLogik
import app.tryfolio.market.Symbols
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.abbreviatedName

// Prices in the notification bar (0.88, Android): lines from prices. The notification itself is built by the platform.
internal fun tickerBarRow(symbol: String, q: Quote): KursLeiste.Zeile? {
    if (!q.price.isFinite() || q.price <= 0) return null
    val kurs = if (Symbols.typeOf(symbol) == AssetType.INDEX) Fmt.num(Runde8bLogik.indexPoints(q.price, q.price, q.nativePrice), 2) else Fmt.price(q.price)
    return KursLeiste.Zeile(abbreviatedName(symbol, q.name), kurs, Fmt.signedPct(q.changePct), q.changePct >= 0, sessionMarker(q, erweitert = app.tryfolio.engine.AlarmHaken.einst.kursErweitert))
}

// Small mark for the session of a US price: pre-market or after-hours according to the state of the source, at night the overnight price with
// its change against the last regular close (only if the source delivers it, it was traded tonight and
// extended applies). Empty in the regular session and for securities outside the US venues.
internal fun sessionMarker(q: Quote, jetzt: Long = System.currentTimeMillis(), erweitert: Boolean = true): String {
    val deu = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
    fun t(k: String, vararg w: String) = app.tryfolio.i18n.AlarmRadar0812Texte.text(deu, k, *w)
    val nacht = q.overnightPrice > 0 && q.overnightTime > 0 && q.regularPrice > 0 && jetzt - q.overnightTime < 8 * 3_600_000L &&
        app.tryfolio.engine.UsSitzung.situationOf(java.time.Instant.ofEpochMilli(jetzt)).art == app.tryfolio.engine.UsSitzung.Art.OVERNIGHT
    return when {
        q.marketState.equals("PRE", true) -> t("sitz.vor")
        q.marketState.equals("POST", true) -> t("sitz.nach")
        nacht && erweitert && q.nativeCurrency == "USD" -> t("kurs.overnight", Fmt.signedPct((q.overnightPrice / (q.overnightBezug.takeIf { it > 0 } ?: q.regularPrice) - 1) * 100))
        else -> ""
    }
}


// From the continuously watched prices (app in the foreground); only prices of the last two minutes, otherwise the notification stays
internal fun AppState.liveTickerRows(s: Settings): List<KursLeiste.Zeile> {
    val jetzt = System.currentTimeMillis()
    val q = quotes.value
    return KursLeiste.readFrom(s.kursLeisteWerte).mapNotNull { sym ->
        q[sym]?.takeIf { jetzt - it.updatedAt < 120_000L }?.let { tickerBarRow(sym, it) }
    }
}

// From a fetch (background, every 15 minutes): without a response an empty list
internal suspend fun AppState.fetchTickerRows(s: Settings): List<KursLeiste.Zeile> {
    val symbole = KursLeiste.readFrom(s.kursLeisteWerte)
    if (symbole.isEmpty()) return emptyList()
    val q = runCatching { market.snapshot(symbole, 60_000L) }.getOrDefault(emptyMap())
    return symbole.mapNotNull { sym -> q[sym]?.let { tickerBarRow(sym, it) } }
}
