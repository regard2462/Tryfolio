package app.tryfolio.i18n

import app.tryfolio.data.Lang
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenrang.Bedingung
import app.tryfolio.engine.Quellenrang.Datenart
import app.tryfolio.engine.Quellenrang.Klasse

// Texte der Reihenfolge der Datenquellen (Profil > Datenquellen) und der Quellenangabe an Kursen. Ein Schluessel je Text,
// Platzhalter {0} fuer Werte.
object QuellenrangTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der Sprache der App.
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    // Alle Schluessel einer Sprache (der Test vergleicht beide Sprachen)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    fun datenart(a: Datenart, deutsch: Boolean = I18n.lang == Lang.DE): String = text(deutsch, "art." + a.name.lowercase())

    fun klasse(k: Klasse, deutsch: Boolean = I18n.lang == Lang.DE): String = text(deutsch, "klasse." + k.name.lowercase())

    // Bedingung in Klartext; leer fuer "immer"
    fun bedingung(b: Bedingung, deutsch: Boolean = I18n.lang == Lang.DE): String = when (b) {
        Bedingung.IMMER -> ""
        else -> text(deutsch, "bed." + b.name.lowercase())
    }

    fun zustand(z: Quellenrang.Zustand, relativ: (Long) -> String, uhrzeit: (Long) -> String, deutsch: Boolean = I18n.lang == Lang.DE): String = when (z) {
        Quellenrang.Zustand.AusNutzer -> text(deutsch, "zustand.aus")
        Quellenrang.Zustand.AusBuendel -> text(deutsch, "zustand.gesperrt")
        Quellenrang.Zustand.KeinSchluessel -> text(deutsch, "zustand.keinschluessel")
        Quellenrang.Zustand.KeinKontakt -> text(deutsch, "zustand.keinkontakt")
        is Quellenrang.Zustand.Ruht -> text(deutsch, "zustand.ruht", listOf(uhrzeit(z.bis)))
        is Quellenrang.Zustand.Antwortet -> text(deutsch, "zustand.antwortet", listOf(relativ(z.vorMs)))
        Quellenrang.Zustand.NochNicht -> text(deutsch, "zustand.nochnicht")
    }

    // Bei Yahoo: die Quellen, auf die die Kurse zurueckfallen, mit Hinweis auf den eigenen Schluessel
    fun ersatzListe(deutsch: Boolean = I18n.lang == Lang.DE): List<String> = Quellenrang.ersatzFuerKurse().map {
        if (it.zugang == Quellenrang.Zugang.SCHLUESSEL) text(deutsch, "mitschluessel", listOf(it.anzeige(deutsch))) else it.anzeige(deutsch)
    }

    private val DE = mapOf(
        "reihenfolge" to "Reihenfolge",
        "kopf" to "Reihenfolge der Quellen",
        "klasse.label" to "Für",
        "keine" to "Gilt nicht für {0}",
        "hauptquelle" to "Hauptquelle",
        "ersatz" to "Ersatz",
        "schalter.kopf" to "Quellen ein und aus",
        "schalter.gesperrt" to "Vom Herausgeber gesperrt",
        "mitschluessel" to "{0} (eigener Schlüssel)",
        "haupt.aus.titel" to "Yahoo Finance ist abgeschaltet",
        "haupt.aus.text" to "Kurse und Kennzahlen kommen nur aus den Ersatzquellen. Viele Werte haben dort keine Daten.",
        "haupt.aus.an" to "Wieder einschalten",
        "zustand.antwortet" to "zuletzt geantwortet {0}",
        "zustand.ruht" to "ruht bis {0} nach Fehler",
        "zustand.keinschluessel" to "kein Schlüssel hinterlegt",
        "zustand.keinkontakt" to "keine Kontaktadresse hinterlegt",
        "zustand.aus" to "abgeschaltet",
        "zustand.gesperrt" to "vom Herausgeber gesperrt",
        "zustand.nochnicht" to "noch nicht gefragt",
        "bed.mit_schluessel" to "nur mit eigenem Schlüssel",
        "bed.mit_kontakt" to "nur mit Kontaktadresse",
        "bed.offene_seite" to "nur bei offener Seite",
        "bed.sonderquelle" to "eigener Abruf für diese Werte",
        "bed.kennnummer" to "nur bei ISIN oder WKN",
        "quelle" to "Quelle: {0}",
        "stand.quelle" to "Letzter Stand vom {0}, Quelle: {1}",
        "ticket.schluss" to "Kein laufender Kurs. Schlusskurs vom {0}, Quelle: {1}",
        "art.kurs" to "Kurs",
        "art.historie_tage" to "Kursverlauf ab 3 Monaten",
        "art.historie_intraday" to "Kursverlauf bis 1 Monat",
        "art.suche" to "Suche",
        "art.profil" to "Firmenprofil und Kennzahlen",
        "art.abschluesse" to "Geschäftszahlen",
        "art.dividenden" to "Dividenden",
        "art.splits" to "Aktiensplits",
        "art.etf_bestand" to "Inhalt von ETFs",
        "art.optionskette" to "Optionen",
        "art.termine" to "Termine",
        "art.analysten" to "Analysten",
        "art.nachrichten" to "Nachrichten zum Wert",
        "klasse.us_aktie" to "US-Aktien",
        "klasse.eu_aktie" to "Europäische Aktien",
        "klasse.welt_aktie" to "Aktien weltweit",
        "klasse.etf_usa" to "ETFs USA",
        "klasse.etf_europa" to "ETFs Europa",
        "klasse.index" to "Indizes",
        "klasse.krypto" to "Krypto",
        "klasse.devisen" to "Devisen",
        "klasse.rohstoff" to "Rohstoffe",
        "klasse.anleihe" to "Anleihen",
    )

    private val EN = mapOf(
        "reihenfolge" to "Order",
        "kopf" to "Order of sources",
        "klasse.label" to "For",
        "keine" to "Does not apply to {0}",
        "hauptquelle" to "Main source",
        "ersatz" to "Fallback",
        "schalter.kopf" to "Sources on and off",
        "schalter.gesperrt" to "Blocked by the publisher",
        "mitschluessel" to "{0} (own key)",
        "haupt.aus.titel" to "Yahoo Finance is switched off",
        "haupt.aus.text" to "Prices and ratios come from the fallback sources only. Many assets have no data there.",
        "haupt.aus.an" to "Switch on again",
        "zustand.antwortet" to "last answered {0}",
        "zustand.ruht" to "paused until {0} after an error",
        "zustand.keinschluessel" to "no key saved",
        "zustand.keinkontakt" to "no contact address saved",
        "zustand.aus" to "switched off",
        "zustand.gesperrt" to "blocked by the publisher",
        "zustand.nochnicht" to "not asked yet",
        "bed.mit_schluessel" to "only with your own key",
        "bed.mit_kontakt" to "only with a contact address",
        "bed.offene_seite" to "only while the page is open",
        "bed.sonderquelle" to "separate request for these assets",
        "bed.kennnummer" to "only for ISIN or WKN",
        "quelle" to "Source: {0}",
        "stand.quelle" to "Last value from {0}, source: {1}",
        "ticket.schluss" to "Not a live price. Closing price of {0}, source: {1}",
        "art.kurs" to "Price",
        "art.historie_tage" to "Price chart, 3 months and longer",
        "art.historie_intraday" to "Price chart, up to 1 month",
        "art.suche" to "Search",
        "art.profil" to "Company profile and ratios",
        "art.abschluesse" to "Financial statements",
        "art.dividenden" to "Dividends",
        "art.splits" to "Stock splits",
        "art.etf_bestand" to "Fund holdings",
        "art.optionskette" to "Options",
        "art.termine" to "Dates",
        "art.analysten" to "Analysts",
        "art.nachrichten" to "News about the asset",
        "klasse.us_aktie" to "US stocks",
        "klasse.eu_aktie" to "European stocks",
        "klasse.welt_aktie" to "Stocks worldwide",
        "klasse.etf_usa" to "ETFs USA",
        "klasse.etf_europa" to "ETFs Europe",
        "klasse.index" to "Indices",
        "klasse.krypto" to "Crypto",
        "klasse.devisen" to "Currencies",
        "klasse.rohstoff" to "Commodities",
        "klasse.anleihe" to "Bonds",
    )
}
