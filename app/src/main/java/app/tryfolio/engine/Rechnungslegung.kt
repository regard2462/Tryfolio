package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

// [0.86] Rechnungslegung einer Firma nach den XBRL-Angaben der SEC: US-GAAP (Namensraum us-gaap) oder IFRS (ifrs-full). Entscheidend
// ist der Namensraum der Zahlen, nicht das Formular, denn auch 20-F- und 40-F-Firmen koennen nach US-GAAP berichten. Beim Vergleich
// von EBITDA und operativem Cashflow wirkt der Unterschied: Nach IFRS 16 steht Leasing als Abschreibung und Zins (EBITDA hoeher), die
// Tilgung liegt im Finanzierungs-Cashflow (operativer Cashflow hoeher). Nach US-GAAP steht das operative Leasing im Betriebsaufwand.
object Rechnungslegung {

    enum class Standard { US_GAAP, IFRS, UNBEKANNT }

    const val NAMENSRAUM_US = "us-gaap"
    const val NAMENSRAUM_IFRS = "ifrs-full"

    // Standard nach dem Namensraum; bei beiden zaehlt der mit mehr Begriffen
    fun ausNamensraeumen(us: Int, ifrs: Int): Standard = when {
        us <= 0 && ifrs <= 0 -> Standard.UNBEKANNT
        ifrs > us -> Standard.IFRS
        us > 0 -> Standard.US_GAAP
        else -> Standard.IFRS
    }

    // Aus dem Text einer companyfacts-Datei: Zahl der Begriffe je Namensraum
    fun ausFakten(text: String): Standard {
        val facts = runCatching { (Json.parseToJsonElement(text) as? JsonObject)?.get("facts") as? JsonObject }.getOrNull() ?: return Standard.UNBEKANNT
        fun n(k: String) = (facts[k] as? JsonObject)?.size ?: 0
        return ausNamensraeumen(n(NAMENSRAUM_US), n(NAMENSRAUM_IFRS))
    }

    // Aus der Einreichungsliste einer Firma allein laesst sich der Standard nicht lesen. Zwei kleine Abrufe (companyconcept fuer die
    // Bilanzsumme) genuegen: Antwort vorhanden im jeweiligen Namensraum.
    fun ausProben(usDa: Boolean, ifrsDa: Boolean): Standard = ausNamensraeumen(if (usDa) 1 else 0, if (ifrsDa) 1 else 0)

    // Werte aus verschiedenen Standards stehen nebeneinander: dann braucht der Vergleich den Hinweis
    fun gemischt(standards: Collection<Standard>): Boolean = Standard.US_GAAP in standards && Standard.IFRS in standards
}
