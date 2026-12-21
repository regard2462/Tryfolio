package app.tryfolio.engine

import java.util.Locale
import kotlin.math.abs

// Price line under a notification about an asset: "262,30 € · +1,2 % heute". Pure, without access to display and network.
object Kursmeldung {
    private const val TAG_MS = 86_400_000L

    // Price and previous day's close in the same (display) currency; null if one of the two is missing.
    fun zeile(kurs: Double, vortag: Double, symbol: String, de: Boolean, heute: String, bezeichnung: String? = null): String? {
        if (!(vortag > 0.0) || !vortag.isFinite() || !(kurs > 0.0) || !kurs.isFinite()) return null
        return percentLine(kurs, (kurs / vortag - 1.0) * 100.0, symbol, de, heute, bezeichnung)
    }

    // Like zeile, with a ready-made change in percent (the number of the news list).
    fun percentLine(kurs: Double, prozent: Double?, symbol: String, de: Boolean, heute: String, bezeichnung: String? = null): String? {
        if (prozent == null || !prozent.isFinite() || !(kurs > 0.0) || !kurs.isFinite()) return null
        val teile = listOfNotNull(
            listOfNotNull(bezeichnung?.takeIf { it.isNotBlank() }, priceFor(kurs, symbol, de)).joinToString(" "),
            "${signedPercentText(prozent, de)} $heute",
        )
        return teile.joinToString("  ")
    }

    // Only the change, if the price is already in the text.
    fun changeOnlyLine(prozent: Double?, de: Boolean, heute: String): String? =
        if (prozent == null || !prozent.isFinite()) null else "${signedPercentText(prozent, de)} $heute"

    // Several assets in one line, without price: "NVDA +1,2 % · AMD −0,8 %"; assets without a change are dropped.
    fun multiStockLine(werte: List<Pair<String, Double?>>, de: Boolean, max: Int = 3): String? =
        werte.mapNotNull { (k, p) -> if (p == null || !p.isFinite()) null else "$k ${signedPercentText(p, de)}" }
            .take(max).joinToString("  ").ifEmpty { null }

    // Total length up to which a line of the collective notification stays visible on one line (expanded)
    const val ZEILE_MAX = 46
    // First line of the collapsed notification: there Android truncates much earlier (about 36 characters including the dot)
    const val ZEILE_KURZ = 32
    private const val TITEL_MIN = 12

    // Headline with today's change of its asset: "Title · NVDA +1,8 %". The value is the state when the
    // notification was created and does not change afterwards. The change is at the back and is always kept: the title is
    // shortened at a word boundary ("..." only at the end of the title). Without symbol or change the title stays unchanged.
    fun priceHeadline(titel: String, kuerzel: String?, prozent: Double?, de: Boolean, max: Int = ZEILE_MAX): String {
        val k = kuerzel?.trim().orEmpty()
        if (k.isEmpty() || prozent == null || !prozent.isFinite()) return titel
        val hinten = "  $k ${signedPercentText(prozent, de)}"
        return trimDown(titel, maxOf(TITEL_MIN, max - hinten.length)) + hinten
    }

    // Title to at most max characters including "…", at the last word boundary
    fun trimDown(titel: String, max: Int): String {
        val t = titel.trim()
        if (t.length <= max) return t
        val ab = t.substring(0, max - 1)
        val stelle = ab.lastIndexOf(' ')
        val kurz = (if (stelle >= max / 2) ab.substring(0, stelle) else ab).trimEnd(' ', ',', ';', ':', '-', '–', '.')
        return "$kurz…"
    }

    // Display symbol of an asset without exchange suffix: "SAP.DE" becomes "SAP"
    fun shortTicker(symbol: String): String = symbol.substringBefore('.').ifBlank { symbol }

    // Lines of a collective notification: for every title the first assigned asset (kuerzelVon) with its change
    // today (prozentVon, by symbol); if one of the two is missing, only the title is shown.
    fun headlineList(titel: List<String>, de: Boolean, kuerzelVon: (String) -> String?, prozentVon: (String) -> Double?, max: Int = ZEILE_MAX): List<String> =
        titel.map { t ->
            val s = kuerzelVon(t)
            priceHeadline(t, s?.let { shortTicker(it) }, s?.let { prozentVon(it) }, de, max)
        }

    // Is the price still valid? At most one trading day (weekday) between price time and now; weekends do not count.
    fun currentOne(kursZeit: Long, jetzt: Long): Boolean {
        if (kursZeit <= 0L || jetzt < kursZeit) return false
        val von = Math.floorDiv(kursZeit, TAG_MS)
        val bis = Math.floorDiv(jetzt, TAG_MS)
        var werktage = 0
        for (t in von + 1..bis) if (Math.floorMod(t + 3, 7L) < 5) werktage++
        return werktage <= 1
    }

    // +1,2 % / −0,8 % / 0,0 %: one decimal place, what rounds to zero gets no sign.
    fun signedPercentText(p: Double, de: Boolean): String {
        val zehntel = Math.round(abs(p) * 10.0)
        val zahl = String.format(if (de) Locale.GERMANY else Locale.US, "%,.1f", zehntel / 10.0)
        val v = if (zehntel == 0L) "" else if (p > 0) "+" else "−"
        return v + zahl + if (de) " %" else "%"
    }

    private fun priceFor(kurs: Double, symbol: String, de: Boolean): String {
        val stellen = if (kurs >= 1.0) 2 else if (kurs >= 0.01) 4 else 6
        val zahl = String.format(if (de) Locale.GERMANY else Locale.US, "%,.${stellen}f", kurs)
        return if (de) "$zahl $symbol" else if (symbol.length == 1) "$symbol$zahl" else "$zahl $symbol"
    }
}
