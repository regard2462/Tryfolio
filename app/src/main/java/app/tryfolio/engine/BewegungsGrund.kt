package app.tryfolio.engine

import kotlin.math.abs

// [0.88] Warum bewegt sich die Aktie, lokal: Eine ungewoehnliche Tagesbewegung (derselbe Sprung wie im Chart, ChartEreignisse.sprunge:
// mehr als das 2,5-Fache der ueblichen Tagesschwankung der letzten 60 Handelstage) wird den Meldungen zugeordnet, die die Seite
// ohnehin kennt: Quartalszahlen, 8-K, Analystenaenderungen, Meldungen von Grossaktionaeren und Schlagzeilen. Sprung, Tageszuordnung
// und die Ereignisse selbst stammen aus engine/ChartEreignisse.kt und ui/EreignisSpur.kt; neu ist die Regel fuer das Zeitfenster
// und die Rangfolge, dazu die Schlagzeilen. Reine Rechnung auf Tagen seit 1970, ohne Netz und ohne java.*.
//
// Zeitfenster: Ein Kandidat mit bekannter Uhrzeit (Schlagzeile) zaehlt nur am selben Handelstag; eine Meldung nach Boersenschluss ist
// dabei schon auf den naechsten Handelstag gelegt (Aufrufer). Ein Kandidat ohne Uhrzeit (Zahlen, 8-K, Analysten, Grossaktionaere) zaehlt
// am selben Handelstag oder am Handelstag davor, weil er vor Eroeffnung oder nach Schluss kam. Was erst nach dem Sprung kam,
// ist nie die Ursache. Eine Analystenaenderung gegen die Richtung der Bewegung zaehlt nicht.
//
// Rangfolge: Art (Zahlen, Uebernahme, Warnzeichen, Analyst, Grossaktionaer, wichtige Schlagzeile, uebrige Schlagzeile), dann der
// selbe Handelstag vor dem Vortag, dann die Punktzahl der Schlagzeile (Wichtig.bewerten), dann der juengere Tag.
object BewegungsGrund {

    enum class Art(val rang: Int) { ZAHLEN(0), UEBERNAHME(1), WARNZEICHEN(2), ANALYST(3), GROSSHALTER(4), MELDUNG_WICHTIG(5), MELDUNG(6) }

    // tag: Tag, an dem die Meldung wirkt (Tage seit 1970; Wochenende und Feiertage landen am naechsten Handelstag).
    // richtung: +1 spricht fuer steigenden, -1 fuer fallenden Kurs, 0 ohne Richtung. zeitBekannt: tag ist schon auf den Handelstag gelegt.
    class Kandidat(
        val art: Art, val tag: Long, val titel: String, val zusatz: String = "", val quelle: String = "", val link: String? = null,
        val richtung: Int = 0, val zeitBekannt: Boolean = false, val punkte: Int = 0,
    )

    // abstand: 0 selber Handelstag, -1 Handelstag davor
    class Grund(val kandidat: Kandidat, val abstand: Int)

    // streuung: uebliche Tagesschwankung als Anteil (0,02 = 2 %), tag: Tag des Sprungs
    class Erklaerung(val sprung: ChartEreignisse.Sprung, val tag: Long, val streuung: Double, val gruende: List<Grund>)

    const val MAX_GRUENDE = 4

    // Sprung auf der letzten Kerze (dem letzten Handelstag); sonst null
    fun letzterSprung(kerzenTage: LongArray, schluss: DoubleArray): ChartEreignisse.Sprung? {
        val n = minOf(kerzenTage.size, schluss.size)
        if (n < 2) return null
        return ChartEreignisse.sprunge(kerzenTage, schluss).lastOrNull()?.takeIf { it.index == n - 1 }
    }

    // Kandidaten aus den Ereignissen des Charts: nur Arten, die eine Bewegung ausloesen koennen (nicht Dividende, Split, Insider)
    fun ausEreignissen(ereignisse: List<ChartEreignisse.Ereignis>): List<Kandidat> = ereignisse.mapNotNull { e ->
        val art = when (e.art) {
            ChartEreignisse.Art.ZAHLEN -> Art.ZAHLEN
            ChartEreignisse.Art.UEBERNAHME -> Art.UEBERNAHME
            ChartEreignisse.Art.WARNZEICHEN -> Art.WARNZEICHEN
            ChartEreignisse.Art.ANALYST_HOCH, ChartEreignisse.Art.ANALYST_RUNTER -> Art.ANALYST
            ChartEreignisse.Art.GROSSHALTER -> Art.GROSSHALTER
            else -> return@mapNotNull null
        }
        val richtung = when (e.art) { ChartEreignisse.Art.ANALYST_HOCH -> 1; ChartEreignisse.Art.ANALYST_RUNTER -> -1; else -> 0 }
        Kandidat(art, e.wirksam, e.titel, e.zusatz, e.quelle, e.link, richtung)
    }

    // Schlagzeile mit Punktzahl nach Wichtig.bewerten: bis 0 Punkte (Ratgeber, Kauflisten) zaehlt sie nicht, ab Wichtig.SCHWELLE als wichtig
    fun ausSchlagzeile(titel: String, wirkTag: Long, punkte: Int, schwelle: Int, quelle: String = "", link: String? = null): Kandidat? =
        if (punkte <= 0) null
        else Kandidat(if (punkte >= schwelle) Art.MELDUNG_WICHTIG else Art.MELDUNG, wirkTag, titel, "", quelle, link, 0, true, punkte)

    // Gruende zu einem Sprung in der Rangfolge, hoechstens MAX_GRUENDE; gleiche Art mit gleichem Titel nur einmal
    fun gruende(sprung: ChartEreignisse.Sprung, kerzenTage: LongArray, kandidaten: List<Kandidat>): List<Grund> {
        val richtung = if (sprung.aenderung >= 0) 1 else -1
        return kandidaten.mapNotNull { k ->
            val h = ChartEreignisse.handelsIndex(k.tag, kerzenTage)
            if (h < 0) return@mapNotNull null
            val abstand = h - sprung.index
            val imFenster = if (k.zeitBekannt) abstand == 0 else abstand == 0 || abstand == -1
            if (!imFenster || (k.richtung != 0 && k.richtung != richtung)) null else Grund(k, abstand)
        }.sortedWith(compareBy({ it.kandidat.art.rang }, { -it.abstand }, { -it.kandidat.punkte }, { -it.kandidat.tag }))
            .distinctBy { it.kandidat.art to it.kandidat.titel }.take(MAX_GRUENDE)
    }

    // Erklaerung der letzten Tagesbewegung; null ohne Sprung am letzten Handelstag. Ohne passende Meldung bleibt gruende leer.
    fun erklaeren(kerzenTage: LongArray, schluss: DoubleArray, kandidaten: List<Kandidat>): Erklaerung? {
        val s = letzterSprung(kerzenTage, schluss) ?: return null
        val streuung = if (s.vielfaches > 0.0) abs(s.aenderung) / s.vielfaches else 0.0
        return Erklaerung(s, kerzenTage[s.index], streuung, gruende(s, kerzenTage, kandidaten))
    }
}
