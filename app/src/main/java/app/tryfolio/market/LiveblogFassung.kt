package app.tryfolio.market

import app.tryfolio.engine.Liveblog

// Liveblogs zu Kriegen in der offenen Fassung (0.89). ZDFheute mit Uhrzeit, Ueberschrift und Link auf den Eintrag; die Nutzungsbedingungen
// des ZDF verlangen fuer Textteile eine Zustimmung, daher kein Anriss (gleiche Lage wie bei den ZDF-Feeds). The Guardian: Titel und
// Link des Blogs des Tages aus den Themen-Feeds, die die Fassung schon liest. NZZ und Al Jazeera nur als fester Verweis ohne Abruf
// (Al Jazeera untersagt automatisiertes Auslesen). Quellen mit Verlauf ausser ZDFheute erst auf Antippen ihres Kopfes, Blog-Verweise (Guardian) beim Aufklappen der Kachel.
internal object LiveblogFassung {
    const val ANRISS = false

    fun quellen(t: Liveblog.Thema): List<Liveblog.Quelle> = if (t == Liveblog.Thema.BOERSE || t == Liveblog.Thema.ZINSTAG) listOf(
        Liveblog.guardianBoerse(t),
        Liveblog.ntvBoerse(),
        Liveblog.cnbcLink(),
    ) else listOfNotNull(
        Liveblog.zdf(t),
        Liveblog.guardian(t),
        if (t == Liveblog.Thema.UKRAINE) Liveblog.nzz() else null,
        Liveblog.aljazeeraLink(t),
    )

    suspend fun laden(q: Liveblog.Quelle): List<Liveblog.Eintrag>? = when (q.art) {
        Liveblog.ART_ZDF -> LiveblogAbruf.zdf(q)
        Liveblog.ART_LINK -> Liveblog.verweis(q)
        Liveblog.ART_GUARDIAN -> LiveblogAbruf.guardian(q)
        Liveblog.ART_NTV_BOERSE -> LiveblogAbruf.text(q.adresse, 600_000, LiveblogAbruf.RSS)?.let { Liveblog.ntvBoerseLesen(it) }
        else -> null
    }
}
