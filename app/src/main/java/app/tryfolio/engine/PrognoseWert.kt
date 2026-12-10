package app.tryfolio.engine

import app.tryfolio.market.FirmaName
import app.tryfolio.market.Prognose

// Prognosemaerkte zu einem Wert (0.88): Welche Ereignisse der offenen Suche der Boerse gehoeren zu einer Aktie? Die Zuordnung
// laeuft nur ueber den Titel: Der Firmenname steht als ganzes Wort darin, oder das Kuerzel steht als Cashtag oder in Grossbuchstaben
// als ganzes Wort. Kurze Kuerzel (unter vier Buchstaben) und Firmennamen, die ein Alltagswort sind, zaehlen nur zusammen mit dem
// zweiten Hinweis. Danach gilt die Auswahl der Seite „Wichtigste“ (PrognoseAuswahl): kein Sport, genug Umsatz, nicht entschieden.
object PrognoseWert {
    const val MAX = 8
    const val MIN_NAME = 3

    // Firmennamen, die zugleich ein gewoehnliches Wort sind: allein kein Treffer
    private val ALLTAGSNAMEN = setOf(
        "target", "visa", "meta", "ford", "shell", "general", "best", "home", "block", "square", "snap", "unity", "match", "gap", "ally",
        "citizens", "discover", "dollar", "first", "key", "united", "southern", "national", "american", "international", "southwest", "delta",
    )

    // Name der Firma fuer die Suche und den Vergleich: ohne Rechtsform und Zusaetze am Ende, wie geschrieben
    fun kurzname(name: String): String = FirmaName.woerter(name).joinToString(" ")

    // Kuerzel ohne Boersenendung ("SAP.DE" wird "SAP")
    fun kuerzel(symbol: String): String = symbol.substringBefore('.').substringBefore('-').uppercase()

    // Begriffe fuer die Suche: Firmenname, dazu das Kuerzel, wenn es lang genug ist
    fun suchbegriffe(symbol: String, name: String): List<String> {
        val a = ArrayList<String>()
        val n = kurzname(name)
        if (n.length >= MIN_NAME) a += n
        val k = kuerzel(symbol)
        if (k.length >= 4 && k.all { it.isLetter() } && a.none { it.equals(k, true) }) a += k
        return a
    }

    private fun wortRegex(s: String): Regex = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(s) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

    // Ob der Titel (mit Untertitel) zu dem Wert gehoert
    fun passt(titel: String, symbol: String, name: String): Boolean {
        val n = kurzname(name)
        val k = kuerzel(symbol)
        val mitName = n.length >= MIN_NAME && wortRegex(n).containsMatchIn(titel)
        val cashtag = k.isNotEmpty() && Regex("\\$" + Regex.escape(k) + "(?![A-Za-z])", RegexOption.IGNORE_CASE).containsMatchIn(titel)
        val grossWort = k.length >= 4 && k.all { it.isLetter() } && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(k) + "(?![\\p{L}\\p{N}])").containsMatchIn(titel)
        // Der Cashtag gilt immer. Ein Alltagsname zaehlt nur zusammen mit dem Kuerzel als Wort. Das Kuerzel allein (mindestens vier
        // Buchstaben, Grossbuchstaben) genuegt ebenfalls.
        if (cashtag) return true
        if (mitName && n.lowercase() in ALLTAGSNAMEN) return grossWort
        return mitName || grossWort
    }

    // Auswahl aus den Treffern der Suche: passend, wichtig im Sinne der Seite, zuerst der groesste Umsatz, hoechstens MAX
    fun waehlen(alle: List<Prognose.Ereignis>, symbol: String, name: String, jetzt: Long): List<Prognose.Ereignis> =
        alle.distinctBy { it.quelle to it.id }
            .filter { it.quelle == Prognose.Quelle.POLYMARKET }
            .filter { passt(it.titel + " " + it.untertitel, symbol, name) }
            .filter { PrognoseAuswahl.wichtig(it, jetzt) }
            .sortedByDescending { it.volumen }
            .take(MAX)
}
