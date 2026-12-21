package app.tryfolio.engine

import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isOption
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.round

// [0.88] Real leveraged product of an issuer by ISIN, with the master data from the key information document entered by hand.
// There is no free source for this master data (OpenFIGI only delivers the name, the issuer pages forbid
// automated retrieval). The price is therefore calculated from the underlying as for the app's products (Pricing), never fetched from the issuer.
object EigenesHebelprodukt {

    // The six types of input, each a type of the app. Turbo and Mini Future differ only in the barrier:
    // equal to the strike (Turbo) or different from it (Mini Future).
    enum class Art(val kind: DerivativeKind) {
        KO_CALL(DerivativeKind.KO_LONG), KO_PUT(DerivativeKind.KO_SHORT),
        SCHEIN_CALL(DerivativeKind.CALL), SCHEIN_PUT(DerivativeKind.PUT),
        FAKTOR_LONG(DerivativeKind.FACTOR_LONG), FAKTOR_SHORT(DerivativeKind.FACTOR_SHORT),
    }

    enum class Fehler { ISIN, BASISWERT, KURS, BASISPREIS, SCHWELLE, BEZUG, FAKTOR, LAUFZEIT, KAUFKURS }

    // Input as in the document. Numbers are already read (0 = empty). verfallTag: midnight UTC, 0 = open-end.
    class Eingabe(
        val isin: String,
        val art: Art,
        val emittent: String,
        val symbol: String,
        val name: String,
        val waehrung: String,
        val basispreis: Double = 0.0,
        val schwelle: Double = 0.0,
        // Ratio as in the document: 0,1 means 10 certificates refer to one unit of the underlying
        val bezug: Double = 0.0,
        val faktor: Double = 0.0,
        val verfallTag: Long = 0L,
        val kaufkurs: Double = 0.0,
    )

    class Ergebnis(val produkt: Derivative?, val fehler: Fehler?, val ausgeknockt: Boolean = false)

    // ISIN: two letters, nine characters, check digit per ISO 6166 (letters to numbers, then Luhn).
    fun isValidIsin(s: String): Boolean {
        val t = s.trim().uppercase()
        if (t.length != 12 || !Regex("[A-Z]{2}[A-Z0-9]{9}[0-9]").matches(t)) return false
        val ziffern = StringBuilder()
        for (c in t) if (c.isDigit()) ziffern.append(c) else ziffern.append(c - 'A' + 10)
        var summe = 0
        var verdoppeln = false
        for (i in ziffern.length - 1 downTo 0) {
            var d = ziffern[i] - '0'
            if (verdoppeln) { d *= 2; if (d > 9) d -= 9 }
            summe += d
            verdoppeln = !verdoppeln
        }
        return summe % 10 == 0
    }

    // Expiry day from the input: 31.12.2027 or 2027-12-31; midnight UTC, null for nonsense. Empty = open-end (0).
    fun parseExpiryDay(text: String): Long? {
        val t = text.trim()
        if (t.isEmpty()) return 0L
        val tag = Regex("""^(\d{1,2})\.(\d{1,2})\.(\d{4})$""").matchEntire(t)?.let { m ->
            runCatching { LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()
        } ?: Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""").matchEntire(t)?.let { m ->
            runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
        } ?: return null
        return tag.toEpochDay() * 86_400_000L
    }

    private val berlin: ZoneId = ZoneId.of("Europe/Berlin")

    // Number from the input in the notation of the display, with or without thousands separator (18.500 in German, 18,500 in
    // English); null for nonsense, 0 if empty.
    fun parseNumberInput(text: String, dezimal: Char = app.tryfolio.ui.Fmt.decimalSep): Double? =
        if (text.isBlank()) 0.0 else app.tryfolio.ui.parseAmountText(text, dezimal)

    // Product from the input. spotNative: price of the underlying in the trading currency, spot and fx: price in euros and euros per unit
    // of the trading currency (Pricing). vol: volatility p. a. for warrants.
    fun buildFrom(e: Eingabe, spotNative: Double, spot: Double, vol: Double, now: Long = System.currentTimeMillis()): Ergebnis {
        fun rejectInput(f: Fehler) = Ergebnis(null, f)
        val isin = e.isin.trim().uppercase()
        if (!isValidIsin(isin)) return rejectInput(Fehler.ISIN)
        if (e.symbol.isBlank()) return rejectInput(Fehler.BASISWERT)
        if (spotNative <= 0 || spot <= 0) return rejectInput(Fehler.KURS)
        val kind = e.art.kind
        if (e.kaufkurs < 0) return rejectInput(Fehler.KAUFKURS)
        val verfall = if (e.verfallTag > 0) e.verfallTag.let { tag ->
            LocalDate.ofEpochDay(Math.floorDiv(tag, 86_400_000L)).atTime(17, 30).atZone(berlin).toInstant().toEpochMilli()
        } else 0L
        if (verfall > 0 && verfall <= now && !kind.isFactor) return rejectInput(Fehler.LAUFZEIT)
        if (kind.isOption && verfall <= 0) return rejectInput(Fehler.LAUFZEIT)
        val tag = "isin:$isin"
        val ratio = if (e.bezug > 0) 1.0 / e.bezug else 0.0
        when {
            kind.isFactor -> {
                if (e.faktor < 1.0 || e.faktor > 100.0) return rejectInput(Fehler.FAKTOR)
                val f = if (kind == DerivativeKind.FACTOR_LONG) e.faktor else -e.faktor
                return Ergebnis(Derivative(
                    id = Derivatives.idOf(kind, e.symbol, abs(f), 0L, 1.0, tag),
                    underlying = e.symbol, underlyingName = e.name, kind = kind, factor = f, ratio = 1.0,
                    // Reference price is the purchase price of the certificate, otherwise 100; from now on it is carried forward with the underlying
                    factorPrice = if (e.kaufkurs > 0) e.kaufkurs else 100.0, factorRef = spot,
                    createdAt = now, ccy = "EUR", issuer = e.emittent.trim(), nominalLeverage = abs(f), eigeneIsin = isin,
                ), null)
            }
            kind.isKnockout -> {
                val long = kind == DerivativeKind.KO_LONG
                if (e.basispreis <= 0) return rejectInput(Fehler.BASISPREIS)
                val schwelle = if (e.schwelle > 0) e.schwelle else e.basispreis
                // Long: barrier above or equal to the strike, short below or equal (Turbo: equal)
                if (if (long) schwelle < e.basispreis else schwelle > e.basispreis) return rejectInput(Fehler.SCHWELLE)
                if (ratio <= 0) return rejectInput(Fehler.BEZUG)
                val d = Derivative(
                    id = Derivatives.idOf(kind, e.symbol, e.basispreis, verfall, ratio, tag),
                    underlying = e.symbol, underlyingName = e.name, kind = kind, strike = e.basispreis, barrier = schwelle, ratio = ratio,
                    expiry = verfall, createdAt = now, ccy = e.waehrung, issuer = e.emittent.trim(), eigeneIsin = isin,
                )
                val fx = spot / spotNative
                val aus = Pricing.isKnockedOut(d, spot, fx)
                val fertig = if (aus) d.copy(knockedOutAt = now, restwert = Pricing.residualValue(d, spot, fx)) else d
                return Ergebnis(fertig.copy(nominalLeverage = Pricing.leverage(d, spot, now, fx).let { if (aus) 0.0 else round(it * 100) / 100 }), null, aus)
            }
            else -> {
                if (e.basispreis <= 0) return rejectInput(Fehler.BASISPREIS)
                if (ratio <= 0) return rejectInput(Fehler.BEZUG)
                val call = kind == DerivativeKind.CALL
                return Ergebnis(Derivative(
                    id = Derivatives.idOf(kind, e.symbol, e.basispreis, verfall, ratio, tag),
                    underlying = e.symbol, underlyingName = e.name, kind = kind, strike = e.basispreis, ratio = ratio, expiry = verfall,
                    vol = round(Pricing.smileVol(vol, spotNative, e.basispreis, call) * 10_000) / 10_000, createdAt = now, ccy = e.waehrung,
                    issuer = e.emittent.trim(), eigeneIsin = isin,
                ), null)
            }
        }
    }

    // Deviation of the computed price from the entered purchase price in percent of the purchase price; null without purchase price.
    fun deviationPercent(berechnet: Double, kaufkurs: Double): Double? =
        if (kaufkurs > 0 && berechnet > 0) (berechnet / kaufkurs - 1.0) * 100.0 else null

    // Does the identifier belong to a self-entered product?
    fun isCustomProduct(d: Derivative): Boolean = d.eigeneIsin.isNotBlank()

    fun kindFor(d: Derivative): Art? = Art.entries.firstOrNull { it.kind == d.kind }

    // Only for factor certificates without expiry does the input use no date.
    fun hasExpiry(art: Art): Boolean = !art.kind.isFactor

    fun isWarrantKind(art: Art): Boolean = art.kind.isOption
}
