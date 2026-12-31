package app.tryfolio.engine

import kotlin.math.abs

// Share count of companies with several share classes (A and B shares, Class A, B and C). Some sources name only one
// class in the number of shares (Novo Nordisk: 3.33 bn B shares, all classes together 4.41 bn), while the market capitalization covers all classes.
// The total comes from the number the source explicitly names for all classes (implicit), otherwise from market capitalization divided by price.
// Pure calculation, testable without a network.
object Aktienzahl {
    // From this ratio (total divided by reported number) the reported number counts as incomplete
    const val UNVOLLSTAENDIG = 1.05

    // More than three times points to a mix-up (unit, depositary receipt): the reported number stays
    const val HOECHSTENS = 3.0

    // Two ways to the total count as the same number if they are at most this far apart
    const val UEBEREINSTIMMUNG = 0.05

    // From this ratio a gap is so large that the note about one share class is needed
    const val HINWEIS_AB = 1.25

    // aktien: number of the source. nurGattung: it is evident that more shares exist than are counted, but there is no reliable total.
    class Zahl(val aktien: Double, val nurGattung: Boolean)

    private fun positionOrValue(x: Double?): Boolean = x != null && x.isFinite() && x > 0.0

    // aktien: reported number; implizit: number of all classes according to the source (0 or null = none); boersenwert and kurs in the same currency.
    // Depositary receipts (ADR, ADS): the name mentions Depositary, ADR or ADS, or it is a US listing (trading currency USD) of a company headquartered
    // outside the USA. There a conversion ratio (one receipt stands for several or a part of a share) can look like a second share class.
    private val SCHEIN = Regex("\\b(ADR|ADRS|ADS|DEPOSITARY|DEPOSITORY)\\b", RegexOption.IGNORE_CASE)
    private val US_NAMEN = setOf("united states", "usa", "us", "u.s.")

    fun isDepositaryReceipt(name: String, land: String, handelsWaehrung: String?): Boolean =
        SCHEIN.containsMatchIn(name) ||
            (handelsWaehrung.equals("USD", ignoreCase = true) && land.isNotBlank() && land.trim().lowercase() !in US_NAMEN)

    // hinterlegung: a depositary receipt keeps the reported number, without a note
    fun chooseValue(aktien: Double, implizit: Double?, boersenwert: Double?, kurs: Double?, hinterlegung: Boolean = false): Zahl {
        if (hinterlegung && positionOrValue(aktien)) return Zahl(aktien, false)
        val i = implizit?.takeIf { positionOrValue(it) }
        val k = if (positionOrValue(boersenwert) && positionOrValue(kurs)) boersenwert!! / kurs!! else null
        val s = aktien.takeIf { positionOrValue(it) }
        // Both ways name the same total, or there is only one. If they contradict each other, there is no reliable total.
        val verlaesslich: Double?
        val widerspruch: Double?
        if (i != null && k != null) {
            val einig = abs(i / k - 1.0) <= UEBEREINSTIMMUNG
            verlaesslich = if (einig) i else null
            widerspruch = if (einig) null else minOf(i, k)
        } else {
            verlaesslich = i ?: k
            widerspruch = null
        }
        if (s == null) return Zahl(verlaesslich ?: 0.0, false)
        if (verlaesslich != null) {
            val q = verlaesslich / s
            return if (q > UNVOLLSTAENDIG && q <= HOECHSTENS) Zahl(verlaesslich, false) else Zahl(s, false)
        }
        // No reliable total: if the smaller of the two ways is also clearly above the reported number, it stands for only one class
        val q = (widerspruch ?: return Zahl(s, false)) / s
        return Zahl(s, q > HINWEIS_AB && q <= HOECHSTENS)
    }
}
