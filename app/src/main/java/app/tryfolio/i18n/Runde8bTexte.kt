package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 8b des Nutzertests (0.81): Widgets, Kurzanleitung, Lizenzseite und Wertpapierseite.
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Runde8bTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Lizenzseite: Titel und Einleitung der englischen Sammeldatei in der Sprache der App (Lizenztexte bleiben im Original).
    // Liefert null, wenn der Text nicht uebersetzt wird oder die App englisch ist.
    fun lizenzUebersetzung(deutsch: Boolean, original: String): String? {
        if (!deutsch) return null
        val key = when {
            original == "Tryfolio: third-party licences" -> "lic.titel"
            original == "Libraries per package" -> "lic.pakete"
            original == "Android app" -> "lic.android"
            original == "Desktop app (Windows, Linux, macOS)" -> "lic.desktop"
            original == "iOS app" -> "lic.ios"
            original == "Inside the Skiko native library (desktop and iOS)" -> "lic.skiko"
            original.startsWith("Tryfolio itself is licensed under the GNU AGPL") -> "lic.intro"
            else -> return null
        }
        return DE[key]
    }

    private val DE = mapOf(
        // Widget Marktphase
        "mp.vomTief" to "{0} vom Tief",
        // Lizenzseite
        "lic.titel" to "Tryfolio: Lizenzen von Drittanbietern",
        "lic.pakete" to "Bibliotheken je Paket",
        "lic.android" to "Android-App",
        "lic.desktop" to "Desktop-App (Windows, Linux, macOS)",
        "lic.ios" to "iOS-App",
        "lic.skiko" to "In der nativen Skiko-Bibliothek (Desktop und iOS)",
        "lic.intro" to "Tryfolio steht unter der GNU AGPL 3.0 oder später (Datei LICENSE im Quellcode). Die Pakete enthalten die unten genannten Bibliotheken, die ihre eigenen Lizenzen behalten. Diese Datei nennt sie je Paket und gibt die Lizenztexte und Urheberrechtsvermerke wieder, die diese Lizenzen verlangen. Die Lizenztexte selbst stehen im englischen Original.",
        // Wertpapierseite
        "h.heimatZu" to "{0} öffnet {1}",
        "h.oeffnetHeute" to "heute {0}",
        "h.oeffnetMorgen" to "morgen {0}",
        "h.oeffnetAm" to "{0} {1}",
        "h.boerse" to "Börse öffnet {0}",
        "rb.mitDiv" to "Mit wieder angelegten Dividenden, heute {0} Stück",
        "stab.netto" to "Nettoschulden",
        "stab.kasse" to "Die Kasse deckt die Schulden",
        "stab.zins" to "Zinsdeckung",
        "stab.zinsSchwelle" to "ab 5 sehr gut, unter 2 kritisch",
        "stab.zinsFrei" to "Kein Zinsaufwand",
        "fv.dividenden" to "Dividenden in {0} Jahren",
        "div.letzterEx" to "Letzter Ex-Tag",
        "ly.umsatz" to "Gewinn {0} pro Jahr, aber Umsatz nur {1}",
        "ly.umsatzBasis" to "Gewinn {0} pro Jahr, oft nach einem schwachen Basisjahr, Umsatz nur {1}",
        "kv.plus" to "+ Aktie",
        "ev.quartalsende" to "Quartalsende",
        "ip.kurve" to "der Terminkurve",
        "ch.leer" to "Keine Kurse in diesem Zeitraum",
        // @@DE
    )

    private val EN = mapOf(
        "mp.vomTief" to "{0} from low",
        "lic.titel" to "Tryfolio: third-party licences",
        "lic.pakete" to "Libraries per package",
        "lic.android" to "Android app",
        "lic.desktop" to "Desktop app (Windows, Linux, macOS)",
        "lic.ios" to "iOS app",
        "lic.skiko" to "Inside the Skiko native library (desktop and iOS)",
        "lic.intro" to "Tryfolio is licensed under the GNU AGPL 3.0 or later (LICENSE in the source code). The packages contain the libraries listed below, which keep their own licences. This file names them per package and reproduces the licence texts and copyright notices that these licences require.",
        "h.heimatZu" to "{0} opens {1}",
        "h.oeffnetHeute" to "today at {0}",
        "h.oeffnetMorgen" to "tomorrow at {0}",
        "h.oeffnetAm" to "{0} at {1}",
        "h.boerse" to "Market opens {0}",
        "rb.mitDiv" to "Including reinvested dividends, {0} shares today",
        "stab.netto" to "Net debt",
        "stab.kasse" to "Cash covers the debt",
        "stab.zins" to "Interest cover",
        "stab.zinsSchwelle" to "from 5 very good, below 2 critical",
        "stab.zinsFrei" to "No interest expense",
        "fv.dividenden" to "Dividends over {0} years",
        "div.letzterEx" to "Last ex-dividend date",
        "ly.umsatz" to "Earnings {0} a year, but revenue only {1}",
        "ly.umsatzBasis" to "Earnings {0} a year, often after a weak base year, revenue only {1}",
        "kv.plus" to "+ Stock",
        "ev.quartalsende" to "Quarter end",
        "ip.kurve" to "the futures curve",
        "ch.leer" to "No prices in this period",
        // @@EN
    )
}
