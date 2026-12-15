package app.tryfolio.engine

// Warum eine Liste aus einer Quelle mit Zustimmungspflicht leer ist (0.89): Fehlt die Zustimmung oder ist die Quelle abgeschaltet,
// kommt der Abruf nie an. Dann steht der Hinweis mit Schalter („Google News ist abgeschaltet“, ui/AktuelleNachrichten) statt
// einer stillen Leere oder „nicht geladen“. Nur wenn alle Quellen erlaubt sind, ist „nicht geladen“ die richtige Auskunft.
object QuelleLeer {
    enum class Grund { ABGESCHALTET, NICHT_GELADEN }

    fun grund(quellen: List<String>): Grund =
        if (quellen.any { !Quellenwahl.erlaubt(it) }) Grund.ABGESCHALTET else Grund.NICHT_GELADEN

    // Schlagzeilen der Suche bei Google News: Durchbrueche, Engpaesse, Spannungen, Laender, Konflikte, Boersengaenge, Archiv
    fun googleNews(): Grund = grund(listOf(Quellenrang.Q.GOOGLENEWS))

    fun googleNewsAus(): Boolean = googleNews() == Grund.ABGESCHALTET
}
