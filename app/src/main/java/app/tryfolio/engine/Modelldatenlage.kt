package app.tryfolio.engine

// Completeness of the additional data the valuation models compute from. If a source fails while loading, the models with the company's own
// history drop out of the range: the same stock then appeared once with eleven and once with six models and a clearly different median. Such a state
// is provisional: it is labelled as such, not remembered as finished, and reloaded. "Does not exist for this company", by contrast, is not a failure.
object Modelldatenlage {

    enum class Quelle { ZINS, KURSE, GESCHICHTE, SEC, DIVIDENDEN }

    // ...Failed: the source is responsible for the security but gave no answer (network, server, block, timeout).
    fun failedSources(
        zinsAusgefallen: Boolean, kurseLeer: Boolean, geschichteAusgefallen: Boolean, secAusgefallen: Boolean, dividendenAusgefallen: Boolean,
    ): Set<Quelle> = buildSet {
        if (zinsAusgefallen) add(Quelle.ZINS)
        if (kurseLeer) add(Quelle.KURSE)
        if (geschichteAusgefallen) add(Quelle.GESCHICHTE)
        if (secAusgefallen) add(Quelle.SEC)
        if (dividendenAusgefallen) add(Quelle.DIVIDENDEN)
    }

    // Pauses before reloading while the page is open. The last one is longer than the pause after a block by the SEC (ten minutes).
    val NACHLADEN_MS = longArrayOf(20_000L, 60_000L, 180_000L, 660_000L)

    // Pauses before a new attempt for the annual financial statements if the source did not answer
    val ABSCHLUESSE_MS = longArrayOf(4_000L, 20_000L, 60_000L)
}
