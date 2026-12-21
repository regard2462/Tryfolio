package app.tryfolio.engine

import app.tryfolio.data.MITTEILUNG_AUS
import app.tryfolio.data.MITTEILUNG_WICHTIGE
import app.tryfolio.data.Settings
import app.tryfolio.plattform.Notifier

// Structure of the notifications in the settings: which types exist, whether they are on and what a switch changes.
object Mitteilungsarten {
    enum class Art { DEPOT, ALARME, RUECKBLICK, NEWS, COPY, WELT, UPDATES }

    // All types in fixed order; updates only if the app can update itself.
    fun kindsOf(aktualisierbar: Boolean): List<Art> =
        Art.values().filter { it != Art.UPDATES || aktualisierbar }

    fun an(s: Settings, art: Art): Boolean = when (art) {
        Art.DEPOT -> s.mitteilungDepot
        Art.ALARME -> s.mitteilungAlarme
        Art.RUECKBLICK -> s.tagesrueckblick && s.rueckblickMitteilung
        Art.NEWS -> s.newsMitteilung != MITTEILUNG_AUS
        Art.COPY -> s.mitteilungCopy
        Art.WELT -> s.mitteilungWelt
        Art.UPDATES -> s.updateHinweis
    }

    // Toggle the switch. Turning off the review leaves the reviews themselves on, News remember the level.
    fun setTo(s: Settings, art: Art, an: Boolean): Settings = when (art) {
        Art.DEPOT -> s.copy(mitteilungDepot = an)
        Art.ALARME -> s.copy(mitteilungAlarme = an)
        Art.COPY -> s.copy(mitteilungCopy = an)
        Art.WELT -> s.copy(mitteilungWelt = an)
        Art.UPDATES -> s.copy(updateHinweis = an)
        Art.RUECKBLICK ->
            if (an) s.copy(rueckblickMitteilung = true, tagesrueckblick = true) else s.copy(rueckblickMitteilung = false)
        Art.NEWS ->
            if (!an) {
                val zuletzt = if (s.newsMitteilung != MITTEILUNG_AUS) s.newsMitteilung else s.newsMitteilungZuletzt
                s.copy(newsMitteilungZuletzt = zuletzt, newsMitteilung = MITTEILUNG_AUS)
            } else if (s.newsMitteilung == MITTEILUNG_AUS) {
                val stufe = s.newsMitteilungZuletzt.takeIf { it.isNotEmpty() && it != MITTEILUNG_AUS } ?: MITTEILUNG_WICHTIGE
                s.copy(newsMitteilung = stufe)
            } else s
    }

    // Position of the heading „Glocken“ in the list of the Mitteilungen page: before it are header, main switch and
    // one row per type.
    fun bellSlot(arten: Int): Int = 2 + arten

    // How many of the types are on.
    fun activeOnes(s: Settings, aktualisierbar: Boolean): Int = kindsOf(aktualisierbar).count { an(s, it) }

    // Channels that the notifier suppresses (AppState checks review, News and updates itself).
    fun blockedChannels(s: Settings): Set<String> = buildSet {
        if (!s.mitteilungDepot) {
            add(Notifier.CHANNEL_TRADES)
            add(Notifier.CHANNEL_CASH)
        }
        if (!s.mitteilungAlarme) add(Notifier.CHANNEL_ALERTS)
        if (!s.mitteilungCopy) add(Notifier.CHANNEL_COPY)
        if (!s.mitteilungWelt) add(Notifier.CHANNEL_WELT)
    }
}
