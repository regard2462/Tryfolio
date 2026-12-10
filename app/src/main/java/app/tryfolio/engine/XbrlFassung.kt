package app.tryfolio.engine

// [0.86] Welche Fassung eines Berichtswerts gilt. Dieselbe Periode steht in den XBRL-Daten der SEC mehrfach, weil spaetere
// Berichte sie als Vergleichswert wiederholen oder korrigieren. Zwei Regeln, bewusst getrennt und hier an einer Stelle:
//  - ZUERST: der zuerst eingereichte Wert. Der Rueckblick-Test und der Finder rechnen so, damit am Stichtag nur gilt, was damals
//    schon bekannt war (keine Vorausschau durch spaetere Korrekturen).
//  - ZULETZT: der zuletzt berichtete, angepasste Wert. Zeitreihen und der Bewertungsverlauf rechnen so, damit Teilungen,
//    Neufassungen und umgegliederte Posten in einer Reihe vergleichbar bleiben.
// Reine Rechnung ohne Netz.
object XbrlFassung {

    enum class Regel { ZUERST, ZULETZT }

    // Je Schluessel ein Eintrag. Bei gleichem Einreichungstag bleibt bei ZUERST der erste, bei ZULETZT der spaetere der Liste.
    fun <T, K> je(eintraege: Iterable<T>, regel: Regel, schluessel: (T) -> K, eingang: (T) -> Long): Map<K, T> {
        val aus = LinkedHashMap<K, T>()
        for (e in eintraege) {
            val k = schluessel(e)
            val alt = aus[k]
            val nimm = when {
                alt == null -> true
                regel == Regel.ZUERST -> eingang(e) < eingang(alt)
                else -> eingang(e) >= eingang(alt)
            }
            if (nimm) aus[k] = e
        }
        return aus
    }

    // Mehrere Karten (je Begriff eine) zu einer: die erste hat Vorrang, die folgenden fuellen nur Luecken. So laeuft eine Reihe ohne
    // Luecke und ohne Doppelzaehlung durch, wenn der Begriff wechselt (Umsatz bis 2017 SalesRevenueNet, danach
    // RevenueFromContractWithCustomerExcludingAssessedTax).
    fun <K, T> fuellen(vararg karten: Map<K, T>): Map<K, T> {
        val aus = LinkedHashMap<K, T>()
        for (k in karten) for ((s, w) in k) if (s !in aus) aus[s] = w
        return aus
    }

    fun jahresFormular(form: String): Boolean = form.startsWith("10-K") || form.startsWith("20-F") || form.startsWith("40-F")

    // Textschluessel (Quelle086Texte) der Fassung, die eine Verwendung benutzt
    fun textSchluessel(regel: Regel): String = if (regel == Regel.ZUERST) "fassung.zuerst" else "fassung.zuletzt"
}
