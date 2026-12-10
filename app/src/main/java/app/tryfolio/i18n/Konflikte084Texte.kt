package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte fuer Wikipedia-Links bei Konflikten und die Live-Karte weiterer laufender Konflikte.
// Keine Gedankenstriche, keine Semikolons, zweisprachig DE/EN.
internal object Konflikte084Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "karte.titel" to "Weitere Konflikte laut Wikipedia",
        "karte.unter" to "Laufende bewaffnete Konflikte, die noch nicht in den UCDP-Jahresdaten stehen.",
        "karte.quelle" to "Wikipedia (CC BY-SA 4.0)",
        "karte.liste" to "Vollständige Liste auf Wikipedia",
        "karte.mehr" to "Alle {0} Konflikte zeigen",
        "karte.weniger" to "Weniger zeigen",
        "link.artikel" to "Artikel auf Wikipedia",
        "link.kurz" to "Wikipedia",
        "link.land" to "Konflikte dieses Landes auf Wikipedia",
        "seit" to "Seit {0}",
        "int.MAJOR_WAR" to "Schwerer Krieg",
        "int.WAR" to "Krieg",
        "int.MINOR" to "Begrenzter Konflikt",
        "int.SKIRMISH" to "Scharmützel",
        "int.UNKNOWN" to "Laufender Konflikt",
    )

    private val EN = mapOf(
        "karte.titel" to "More conflicts according to Wikipedia",
        "karte.unter" to "Ongoing armed conflicts not yet listed in the annual UCDP dataset.",
        "karte.quelle" to "Wikipedia (CC BY-SA 4.0)",
        "karte.liste" to "Full list on Wikipedia",
        "karte.mehr" to "Show all {0} conflicts",
        "karte.weniger" to "Show less",
        "link.artikel" to "Article on Wikipedia",
        "link.kurz" to "Wikipedia",
        "link.land" to "Conflicts of this country on Wikipedia",
        "seit" to "Since {0}",
        "int.MAJOR_WAR" to "Major war",
        "int.WAR" to "War",
        "int.MINOR" to "Minor conflict",
        "int.SKIRMISH" to "Skirmishes",
        "int.UNKNOWN" to "Ongoing conflict",
    )
}
