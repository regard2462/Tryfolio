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

// [0.88] Echtes Hebelprodukt eines Emittenten per ISIN, mit den Stammdaten aus dem Basisinformationsblatt von Hand eingegeben.
// Es gibt keine freie Quelle fuer diese Stammdaten (OpenFIGI liefert nur den Namen, die Emittentenseiten verbieten den
// automatischen Abruf). Der Kurs wird deshalb wie bei den Produkten der App aus dem Basiswert gerechnet (Pricing), nie vom Emittenten geholt.
object EigenesHebelprodukt {

    // Die sechs Arten der Eingabe, je eine Art der App. Turbo und Mini Future unterscheiden sich nur durch die Schwelle:
    // gleich dem Basispreis (Turbo) oder davon verschieden (Mini Future).
    enum class Art(val kind: DerivativeKind) {
        KO_CALL(DerivativeKind.KO_LONG), KO_PUT(DerivativeKind.KO_SHORT),
        SCHEIN_CALL(DerivativeKind.CALL), SCHEIN_PUT(DerivativeKind.PUT),
        FAKTOR_LONG(DerivativeKind.FACTOR_LONG), FAKTOR_SHORT(DerivativeKind.FACTOR_SHORT),
    }

    enum class Fehler { ISIN, BASISWERT, KURS, BASISPREIS, SCHWELLE, BEZUG, FAKTOR, LAUFZEIT, KAUFKURS }

    // Eingabe wie im Blatt. Zahlen sind schon gelesen (0 = leer). verfallTag: Mitternacht UTC, 0 = endlos.
    class Eingabe(
        val isin: String,
        val art: Art,
        val emittent: String,
        val symbol: String,
        val name: String,
        val waehrung: String,
        val basispreis: Double = 0.0,
        val schwelle: Double = 0.0,
        // Bezugsverhaeltnis wie im Blatt: 0,1 heisst, 10 Zertifikate beziehen sich auf eine Einheit des Basiswerts
        val bezug: Double = 0.0,
        val faktor: Double = 0.0,
        val verfallTag: Long = 0L,
        val kaufkurs: Double = 0.0,
    )

    class Ergebnis(val produkt: Derivative?, val fehler: Fehler?, val ausgeknockt: Boolean = false)

    // ISIN: zwei Buchstaben, neun Zeichen, Pruefziffer nach ISO 6166 (Buchstaben zu Zahlen, dann Luhn).
    fun isinGueltig(s: String): Boolean {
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

    // Verfalltag aus der Eingabe: 31.12.2027 oder 2027-12-31; Mitternacht UTC, null bei Unsinn. Leer = endlos (0).
    fun verfallTagLesen(text: String): Long? {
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

    // Zahl aus der Eingabe mit Komma oder Punkt; null bei Unsinn, 0 bei leer.
    fun zahlLesen(text: String): Double? {
        val t = text.trim().replace(" ", "")
        if (t.isEmpty()) return 0.0
        val norm = if (t.contains(',')) t.replace(".", "").replace(',', '.') else t
        return norm.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    }

    // Produkt aus der Eingabe. spotNative: Kurs des Basiswerts in der Handelswaehrung, spot und fx: Kurs in Euro und Euro je Einheit
    // der Handelswaehrung (Pricing). vol: Schwankung p. a. fuer Optionsscheine.
    fun bauen(e: Eingabe, spotNative: Double, spot: Double, vol: Double, now: Long = System.currentTimeMillis()): Ergebnis {
        fun nein(f: Fehler) = Ergebnis(null, f)
        val isin = e.isin.trim().uppercase()
        if (!isinGueltig(isin)) return nein(Fehler.ISIN)
        if (e.symbol.isBlank()) return nein(Fehler.BASISWERT)
        if (spotNative <= 0 || spot <= 0) return nein(Fehler.KURS)
        val kind = e.art.kind
        if (e.kaufkurs < 0) return nein(Fehler.KAUFKURS)
        val verfall = if (e.verfallTag > 0) e.verfallTag.let { tag ->
            LocalDate.ofEpochDay(Math.floorDiv(tag, 86_400_000L)).atTime(17, 30).atZone(berlin).toInstant().toEpochMilli()
        } else 0L
        if (verfall > 0 && verfall <= now && !kind.isFactor) return nein(Fehler.LAUFZEIT)
        if (kind.isOption && verfall <= 0) return nein(Fehler.LAUFZEIT)
        val tag = "isin:$isin"
        val ratio = if (e.bezug > 0) 1.0 / e.bezug else 0.0
        when {
            kind.isFactor -> {
                if (e.faktor < 1.0 || e.faktor > 100.0) return nein(Fehler.FAKTOR)
                val f = if (kind == DerivativeKind.FACTOR_LONG) e.faktor else -e.faktor
                return Ergebnis(Derivative(
                    id = Derivatives.idOf(kind, e.symbol, abs(f), 0L, 1.0, tag),
                    underlying = e.symbol, underlyingName = e.name, kind = kind, factor = f, ratio = 1.0,
                    // Bezugskurs ist der Kaufkurs des Zertifikats, sonst 100; ab jetzt wird mit dem Basiswert fortgeschrieben
                    factorPrice = if (e.kaufkurs > 0) e.kaufkurs else 100.0, factorRef = spot,
                    createdAt = now, ccy = "EUR", issuer = e.emittent.trim(), nominalLeverage = abs(f), eigeneIsin = isin,
                ), null)
            }
            kind.isKnockout -> {
                val long = kind == DerivativeKind.KO_LONG
                if (e.basispreis <= 0) return nein(Fehler.BASISPREIS)
                val schwelle = if (e.schwelle > 0) e.schwelle else e.basispreis
                // Long: Schwelle ueber oder gleich dem Basispreis, Short darunter oder gleich (Turbo: gleich)
                if (if (long) schwelle < e.basispreis else schwelle > e.basispreis) return nein(Fehler.SCHWELLE)
                if (ratio <= 0) return nein(Fehler.BEZUG)
                val d = Derivative(
                    id = Derivatives.idOf(kind, e.symbol, e.basispreis, verfall, ratio, tag),
                    underlying = e.symbol, underlyingName = e.name, kind = kind, strike = e.basispreis, barrier = schwelle, ratio = ratio,
                    expiry = verfall, createdAt = now, ccy = e.waehrung, issuer = e.emittent.trim(), eigeneIsin = isin,
                )
                val fx = spot / spotNative
                val aus = Pricing.isKnockedOut(d, spot, fx)
                val fertig = if (aus) d.copy(knockedOutAt = now, restwert = Pricing.restwert(d, spot, fx)) else d
                return Ergebnis(fertig.copy(nominalLeverage = Pricing.leverage(d, spot, now, fx).let { if (aus) 0.0 else round(it * 100) / 100 }), null, aus)
            }
            else -> {
                if (e.basispreis <= 0) return nein(Fehler.BASISPREIS)
                if (ratio <= 0) return nein(Fehler.BEZUG)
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

    // Abweichung des gerechneten Kurses vom eingegebenen Kaufkurs in Prozent des Kaufkurses; null ohne Kaufkurs.
    fun abweichungProzent(berechnet: Double, kaufkurs: Double): Double? =
        if (kaufkurs > 0 && berechnet > 0) (berechnet / kaufkurs - 1.0) * 100.0 else null

    // Gehoert die Kennung zu einem selbst eingegebenen Produkt?
    fun istEigen(d: Derivative): Boolean = d.eigeneIsin.isNotBlank()

    fun art(d: Derivative): Art? = Art.entries.firstOrNull { it.kind == d.kind }

    // Nur fuer Faktor-Zertifikate ohne Verfall nutzt die Eingabe kein Datum.
    fun hatLaufzeit(art: Art): Boolean = !art.kind.isFactor

    fun istSchein(art: Art): Boolean = art.kind.isOption
}
