package app.tryfolio.engine

// Vollstaendigkeit der Zusatzdaten, aus denen die Bewertungsmodelle rechnen. Faellt eine Quelle beim Laden aus, scheiden die Modelle mit der eigenen
// Geschichte aus der Spanne aus: dieselbe Aktie stand dann einmal mit elf und einmal mit sechs Modellen und einem deutlich anderen Median da. Ein solcher Stand
// ist vorlaeufig: Er wird so benannt, nicht als fertig gemerkt und nachgeladen. "Gibt es fuer diese Firma nicht" ist dagegen kein Ausfall.
object Modelldatenlage {

    enum class Quelle { ZINS, KURSE, GESCHICHTE, SEC, DIVIDENDEN }

    // ...Ausgefallen: Die Quelle ist fuer den Wert zustaendig, gab aber keine Antwort (Netz, Server, Sperre, Zeitgrenze).
    fun ausgefallen(
        zinsAusgefallen: Boolean, kurseLeer: Boolean, geschichteAusgefallen: Boolean, secAusgefallen: Boolean, dividendenAusgefallen: Boolean,
    ): Set<Quelle> = buildSet {
        if (zinsAusgefallen) add(Quelle.ZINS)
        if (kurseLeer) add(Quelle.KURSE)
        if (geschichteAusgefallen) add(Quelle.GESCHICHTE)
        if (secAusgefallen) add(Quelle.SEC)
        if (dividendenAusgefallen) add(Quelle.DIVIDENDEN)
    }

    // Pausen vor dem Nachladen, solange die Seite offen ist. Die letzte liegt hinter der Pause nach einer Sperre der SEC (zehn Minuten).
    val NACHLADEN_MS = longArrayOf(20_000L, 60_000L, 180_000L, 660_000L)

    // Pausen vor einem neuen Versuch fuer die Jahresabschluesse, wenn die Quelle nicht antwortete
    val ABSCHLUESSE_MS = longArrayOf(4_000L, 20_000L, 60_000L)
}
