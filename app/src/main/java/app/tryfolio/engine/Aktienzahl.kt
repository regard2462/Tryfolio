package app.tryfolio.engine

import kotlin.math.abs

// Aktienzahl von Firmen mit mehreren Gattungen (A- und B-Aktien, Class A, B und C). Manche Quellen nennen in der Zahl der Aktien nur eine
// Gattung (Novo Nordisk: 3,33 Mrd. B-Aktien, alle Gattungen zusammen 4,41 Mrd.), waehrend der Boersenwert alle Gattungen umfasst.
// Die Gesamtzahl kommt aus der Zahl, die die Quelle ausdruecklich fuer alle Gattungen nennt (implizit), sonst aus Boersenwert durch Kurs.
// Reine Rechnung, ohne Netz testbar.
object Aktienzahl {
    // Ab diesem Verhaeltnis (Gesamtzahl durch gemeldete Zahl) gilt die gemeldete Zahl als unvollstaendig
    const val UNVOLLSTAENDIG = 1.05

    // Mehr als das Dreifache deutet auf eine Verwechslung (Einheit, Hinterlegungsschein) hin: die gemeldete Zahl bleibt
    const val HOECHSTENS = 3.0

    // Zwei Wege zur Gesamtzahl gelten als dieselbe Zahl, wenn sie hoechstens so weit auseinanderliegen
    const val UEBEREINSTIMMUNG = 0.05

    // Ab diesem Verhaeltnis ist eine Luecke so gross, dass der Hinweis auf eine Gattung noetig ist
    const val HINWEIS_AB = 1.25

    // aktien: Zahl der Quelle. nurGattung: Es ist erkennbar, dass mehr Aktien existieren, als gezaehlt sind, aber keine verlaessliche Gesamtzahl da ist.
    class Zahl(val aktien: Double, val nurGattung: Boolean)

    private fun pos(x: Double?): Boolean = x != null && x.isFinite() && x > 0.0

    // aktien: gemeldete Zahl; implizit: Zahl aller Gattungen laut Quelle (0 oder null = keine); boersenwert und kurs in derselben Waehrung.
    // Hinterlegungsscheine (ADR, ADS): Name nennt Depositary, ADR oder ADS, oder es ist eine US-Notierung (Handelswaehrung USD) einer Firma mit Sitz
    // ausserhalb der USA. Dort kann ein Bezugsverhaeltnis (ein Schein steht fuer mehrere oder einen Teil einer Aktie) wie eine zweite Gattung aussehen.
    private val SCHEIN = Regex("\\b(ADR|ADRS|ADS|DEPOSITARY|DEPOSITORY)\\b", RegexOption.IGNORE_CASE)
    private val US_NAMEN = setOf("united states", "usa", "us", "u.s.")

    fun hinterlegung(name: String, land: String, handelsWaehrung: String?): Boolean =
        SCHEIN.containsMatchIn(name) ||
            (handelsWaehrung.equals("USD", ignoreCase = true) && land.isNotBlank() && land.trim().lowercase() !in US_NAMEN)

    // hinterlegung: ein Hinterlegungsschein behaelt die gemeldete Zahl, ohne Hinweis
    fun waehle(aktien: Double, implizit: Double?, boersenwert: Double?, kurs: Double?, hinterlegung: Boolean = false): Zahl {
        if (hinterlegung && pos(aktien)) return Zahl(aktien, false)
        val i = implizit?.takeIf { pos(it) }
        val k = if (pos(boersenwert) && pos(kurs)) boersenwert!! / kurs!! else null
        val s = aktien.takeIf { pos(it) }
        // Beide Wege nennen dieselbe Gesamtzahl, oder es gibt nur einen. Widersprechen sie sich, gibt es keine verlaessliche Gesamtzahl.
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
        // Keine verlaessliche Gesamtzahl: liegt auch der kleinere der beiden Wege klar ueber der gemeldeten Zahl, steht sie nur fuer eine Gattung
        val q = (widerspruch ?: return Zahl(s, false)) / s
        return Zahl(s, q > HINWEIS_AB && q <= HOECHSTENS)
    }
}
