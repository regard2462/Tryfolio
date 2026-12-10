package app.tryfolio.i18n

import app.tryfolio.data.Lang
import app.tryfolio.engine.Quellenrang

// Texte der Runde 12 (Ausfall ohne Netz und mit abgeschaltetem Yahoo: Handelssperre, Gruende statt leerer Anzeigen, unvollstaendige
// Wertungen). Ein Schluessel je Text, Platzhalter {0}; der Test vergleicht beide Sprachen.
internal object Runde12Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Anzeigename einer Quelle in der gewaehlten Sprache
    fun quelleName(schluessel: String): String = Quellenrang.name(schluessel, I18n.lang == Lang.DE)

    private val DE = mapOf(
        "han.netz" to "Ohne aktuellen Kurs kann nicht gehandelt werden. Keine Verbindung.",
        "han.aus" to "Ohne aktuellen Kurs kann nicht gehandelt werden. {0} ist abgeschaltet.",
        "han.ohne" to "Ohne aktuellen Kurs kann nicht gehandelt werden.",
        "leer.netz" to "Keine Verbindung. Kurse nicht erreichbar.",
        "leer.kurse" to "Gerade keine Kurse erreichbar.",
        "kz.fehlen" to "Kennzahlen nicht geladen.",
        "lev.unvoll" to "Unvollständig: {0} von {1} Kriterien",
        "lev.unvollKein" to "Unvollständig: {0} von {1} Kriterien, kein Urteil",
        "lev.pille" to "Unvollständig",
        "waage.duenn1" to "Nur 1 Angabe, Urteil unter Vorbehalt",
        "waage.duennN" to "Nur {0} Angaben, Urteil unter Vorbehalt",
        "hm.ohne" to "Kein Kurs bei {0} von {1} Werten, graue Kacheln",
        "hm.ohneNetz" to "Keine Verbindung. Kein Kurs bei {0} von {1} Werten, graue Kacheln",
        "of.verlaufAus" to "Verlauf nicht gemerkt. {0} ist abgeschaltet.",
        "dv.netz" to "Keine Verbindung. Der Verlauf braucht Kurse.",
        "dv.aus" to "{0} ist abgeschaltet. Der Verlauf braucht Kurse.",
        "dv.ohne" to "Gerade keine Kurse erreichbar. Der Verlauf braucht Kurse.",
        "kachel.netz" to "ohne Netz",
        "kachel.aus" to "Quelle aus",
        "su.netz" to "Keine Verbindung. Es wurde nur der Katalog durchsucht.",
        "su.aus" to "{0} ist abgeschaltet. Es wurden nur Katalog und Ersatzquellen durchsucht.",
        "news.netz" to "Keine Verbindung. Meldungen vom letzten Abruf.",
        "sw.anzahl" to "{0} von {1} an",
    )

    private val EN = mapOf(
        "han.netz" to "Trading needs a current price. No connection.",
        "han.aus" to "Trading needs a current price. {0} is switched off.",
        "han.ohne" to "Trading needs a current price.",
        "leer.netz" to "No connection. Prices not reachable.",
        "leer.kurse" to "No prices available right now.",
        "kz.fehlen" to "Key figures not loaded.",
        "lev.unvoll" to "Incomplete: {0} of {1} criteria",
        "lev.unvollKein" to "Incomplete: {0} of {1} criteria, no verdict",
        "lev.pille" to "Incomplete",
        "waage.duenn1" to "Only 1 input, verdict with reservation",
        "waage.duennN" to "Only {0} inputs, verdict with reservation",
        "hm.ohne" to "No price for {0} of {1} stocks, grey tiles",
        "hm.ohneNetz" to "No connection. No price for {0} of {1} stocks, grey tiles",
        "of.verlaufAus" to "History not saved. {0} is switched off.",
        "dv.netz" to "No connection. The history needs prices.",
        "dv.aus" to "{0} is switched off. The history needs prices.",
        "dv.ohne" to "No prices available right now. The history needs prices.",
        "kachel.netz" to "no network",
        "kachel.aus" to "source off",
        "su.netz" to "No connection. Only the catalog was searched.",
        "su.aus" to "{0} is switched off. Only the catalog and fallback sources were searched.",
        "news.netz" to "No connection. Headlines from the last update.",
        "sw.anzahl" to "{0} of {1} on",
    )
}
