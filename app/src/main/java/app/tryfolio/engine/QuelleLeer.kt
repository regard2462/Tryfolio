package app.tryfolio.engine

// Why a list from a source requiring consent is empty (0.89): if consent is missing or the source is switched off,
// the fetch never arrives. Then the note with switch („Google News ist abgeschaltet“, ui/AktuelleNachrichten) is shown instead of
// a silent emptiness or „nicht geladen“ (not loaded). Only if all sources are permitted is „nicht geladen“ the right information.
object QuelleLeer {
    enum class Grund { ABGESCHALTET, NICHT_GELADEN }

    fun groundFor(quellen: List<String>): Grund =
        if (quellen.any { !Quellenwahl.allowed(it) }) Grund.ABGESCHALTET else Grund.NICHT_GELADEN

    // Headlines of the Google News search: breakthroughs, bottlenecks, tensions, countries, conflicts, IPOs, archive
    fun googleNewsReason(): Grund = groundFor(listOf(Quellenrang.Q.GOOGLENEWS))

    fun isGoogleNewsOff(): Boolean = googleNewsReason() == Grund.ABGESCHALTET
}
