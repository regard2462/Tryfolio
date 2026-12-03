package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zur Zustimmung zu Quellen mit inoffizieller Schnittstelle oder eingeschraenkten Bedingungen (Disclaimer, Hinweis beim
// ersten Start, Seite der Kurzanleitung). Ein Schluessel je Text, Platzhalter {0}; der Test vergleicht beide Sprachen.
internal object QuellenZustimmungTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "dlg.titel" to "{0} einschalten",
        "dlg.zeile1" to "Inoffizielle Schnittstelle. Sie kann sich ändern oder wegfallen.",
        "dlg.zeile1b" to "Der Anbieter beschränkt die Nutzung seiner Daten, zum Beispiel auf den privaten, nicht kommerziellen Gebrauch.",
        "dlg.zeile2" to "Nur für Bildungs- und Forschungszwecke und die persönliche Nutzung.",
        "dlg.zeile3" to "Es gelten die Bedingungen des Anbieters. Du bist selbst für die Nutzung verantwortlich.",
        "dlg.zeile4" to "Keine Anlageberatung, ohne Gewähr.",
        "dlg.zeile5" to "Tryfolio steht in keiner Verbindung zum Anbieter. Die Daten gehören dem Anbieter.",
        "dlg.ok" to "Bestätigen und einschalten",
        "dlg.abbruch" to "Abbrechen",
        "hinweis.titel" to "Datenquellen sind aus",
        "hinweis.text" to "Yahoo Finance und ähnliche Quellen mit inoffiziellem Abruf oder eingeschränkter Nutzung bleiben aus, bis du sie freigibst. Ohne sie fehlen viele Kurse und Kennzahlen. Du kannst sie jederzeit unter Profil › Datenquellen aktivieren.",
        "hinweis.an" to "Yahoo Finance einschalten",
        "hinweis.spaeter" to "Später",
                "logos.hinweis" to "FMP schränkt die Nutzung seiner Bilder ein, zum Beispiel auf private, nicht kommerzielle Nutzung. Es gelten die Bedingungen des Anbieters, du nutzt sie auf eigene Verantwortung.",
        "logos.titel" to "Firmenlogos von FMP laden?",
        "logos.text" to "Die Logos in Listen und auf Wertpapierseiten kommen von FMP. Ohne sie zeigen viele Werte nur Buchstaben. Änderbar unter Profil › Datenquellen.",
        "logos.laden" to "Laden",
        "logos.nicht" to "Nicht laden",
        "guide.titel" to "Datenquellen",
        "guide.text" to "Yahoo Finance liefert Kurse und Kennzahlen über einen inoffiziellen Zugang. Solche Quellen starten erst, wenn du sie einschaltest und den Hinweis bestätigst. Abschalten klappt jederzeit unter Profil › Datenquellen.",
        "guide.weitere" to "Weitere Quellen",
        "karte.titel" to "Yahoo Finance ist aus",
        "karte.text" to "Kurse und Kennzahlen kommen nur aus den Ersatzquellen. Viele Werte haben dort keine Daten.",
    )

    private val EN = mapOf(
        "dlg.titel" to "Switch on {0}",
        "dlg.zeile1" to "Unofficial interface. It can change or be discontinued.",
        "dlg.zeile1b" to "The provider restricts the use of its data, for example to private, non-commercial use.",
        "dlg.zeile2" to "For educational and research purposes and personal use only.",
        "dlg.zeile3" to "The provider's terms apply. You are responsible for the use yourself.",
        "dlg.zeile4" to "Not investment advice, no warranty.",
        "dlg.zeile5" to "Tryfolio is not affiliated with the provider. The data belongs to the provider.",
        "dlg.ok" to "Confirm and switch on",
        "dlg.abbruch" to "Cancel",
        "hinweis.titel" to "Data sources are off",
        "hinweis.text" to "Yahoo Finance and similar sources with unofficial access or restricted use stay off until you allow them. Without them, many prices and ratios are missing. You can switch them on any time under Profile › Data sources.",
        "hinweis.an" to "Switch on Yahoo Finance",
        "hinweis.spaeter" to "Later",
                "logos.hinweis" to "FMP restricts the use of its images, for example to private, non-commercial use. The provider's terms apply and you use them at your own responsibility.",
        "logos.titel" to "Load company logos from FMP?",
        "logos.text" to "The logos in lists and on security pages come from FMP. Without them many assets show only letters. You can change this under Profile › Data sources.",
        "logos.laden" to "Load",
        "logos.nicht" to "Do not load",
        "guide.titel" to "Data sources",
        "guide.text" to "Yahoo Finance provides prices and ratios through an unofficial interface. Such sources start only once you switch them on and confirm the notice. Switching off works at any time under Profile › Data sources.",
        "guide.weitere" to "More sources",
        "karte.titel" to "Yahoo Finance is off",
        "karte.text" to "Prices and ratios come from the fallback sources only. Many assets have no data there.",
    )
}
