package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote

// Runde 12: Ausfalltest ohne Netz und mit abgeschaltetem Yahoo. Eine Regel fuer jeden Handel, Gruende statt leerer Anzeigen,
// Urteile nie aus fehlenden Daten guenstiger. Reine Rechnung, ohne Netz testbar.
object Runde12 {

    // ------------------------------------------------------------ Handelskurs (2150)

    // Wie alt ein Kurs hoechstens sein darf, damit zu ihm gehandelt wird. Die einzige Stelle: Trading.isQuoteFresh nimmt diesen Wert,
    // und jeder Orderweg (Aktie, ETF, Krypto, Devisen, Derivat, Option, Anleihe, Sparplan, Limit, Stopp, Rollen, Stillhalter) fragt dort.
    const val HANDEL_MAX_ALTER_MS = 300_000L

    // Gilt dieser Kurs fuer einen Handel? Gemerkte Kurse des letzten Starts stehen nie in der Kursliste der App und zaehlen nicht.
    // Bei Derivaten ist der Kurs der des Basiswerts (der Preis des Produkts wird daraus gerechnet).
    // Die Uhr der Seite (rememberHandelJetzt) tickt nur alle paar Sekunden und geht dem Abruf damit nach: Ein Kurs, der nach dem letzten
    // Tick eintraf, hat ein Abrufdatum nach dieser Uhr. Sein Alter zaehlt dann als null, nicht als ungueltig (Runde 13, 2563: Kaufen war
    // bei laufendem Abruf grau, weil Kursschleife und Seitenuhr im selben 15-Sekunden-Takt liefen).
    fun handelbar(quote: Quote?, jetzt: Long): Boolean = Trading.isQuoteFresh(quote, maxOf(jetzt, quote?.updatedAt ?: 0L))

    // Preis fuer ein Ticket: der gerechnete Preis nur mit aktuellem Kurs des Basiswerts, sonst 0 (Ticket sagt dann "ohne Kurs").
    fun ticketPreis(quote: Quote?, jetzt: Long, preis: Double): Double = if (handelbar(quote, jetzt)) preis else 0.0

    // ------------------------------------------------------------ Gruende fuer leere Anzeigen (2152, 2157)

    enum class Grund { NETZ, QUELLE_AUS, UNBEKANNT }

    // Warum fehlt ein Kurs, Verlauf oder eine Liste? Ohne Verbindung zuerst das Netz; sonst eine abgeschaltete Hauptquelle.
    fun grund(ohneVerbindung: Boolean, hauptquelleAus: Boolean): Grund = when {
        ohneVerbindung -> Grund.NETZ
        hauptquelleAus -> Grund.QUELLE_AUS
        else -> Grund.UNBEKANNT
    }

    // ------------------------------------------------------------ Kennzahlenabruf (Aktienfinder, 2155)

    // Bei grossen Listen (mehr als die Ergaenzung je Aufruf schafft) lohnt weder ohne Netz noch bei abgeschaltetem Yahoo die Ergaenzung
    // je Wert, wenn der Sammelabruf nichts brachte: sofort zurueck, die Seite meldet den Ausfall statt endlos zu laden.
    fun kennzahlenAbbrechen(sammelLeer: Boolean, ohneVerbindung: Boolean, yahooAus: Boolean, anzahl: Int, ergaenzungMax: Int): Boolean =
        sammelLeer && (ohneVerbindung || (yahooAus && anzahl > ergaenzungMax))

    // ------------------------------------------------------------ Ladefrist (2155)

    // Eine Ladeanzeige haelt nicht ewig: nach der Frist steht der Grund da.
    const val LADEFRIST_MS = 20_000L

    fun fristAbgelaufen(seitMs: Long, jetzt: Long, frist: Long = LADEFRIST_MS): Boolean = jetzt - seitMs >= frist || jetzt < seitMs

    // ------------------------------------------------------------ Heatmap (2156, 2158)

    // Wie viele Kacheln haben keinen Bezugskurs (grau wie 0 %)? Bei Depot und Watchlist ohne Netz ist das ein Teil oder alle.
    fun ohneAenderung(aenderungen: List<Double?>): Int = aenderungen.count { it == null }

    // ------------------------------------------------------------ Gattung aus gemerkten Stammdaten (2162)

    const val ART_PRAEFIX = "art|"

    fun artSchluessel(symbol: String): String = ART_PRAEFIX + symbol

    // Eintrag der Kursablage: Schluessel "art|SYMBOL", Wert der Name der Gattung.
    fun artLesen(schluessel: String, wert: String): Pair<String, AssetType>? {
        if (!schluessel.startsWith(ART_PRAEFIX)) return null
        val symbol = schluessel.removePrefix(ART_PRAEFIX).takeIf { it.isNotBlank() } ?: return null
        val art = runCatching { AssetType.valueOf(wert.trim()) }.getOrNull() ?: return null
        return symbol to art
    }

    // ------------------------------------------------------------ Quellen in der Kopfzeile (2166)

    // Bleibt nach dem Abschalten einer Quelle eine als Hauptquelle uebrig? Sonst steht kein Name da.
    fun hauptquelle(stufen: List<String>, erlaubt: (String) -> Boolean): String? = stufen.firstOrNull(erlaubt)

    // ------------------------------------------------------------ Bewertung mit fehlenden Angaben (2159)

    // Ein Urteil aus x von y Punkten: fest nur, wenn es sich nicht aendert, egal wie die fehlenden Kriterien ausfielen. Jedes fehlende
    // Kriterium kann zwischen -1 und +1 liegen. Ergibt sich dasselbe Urteil im schlechtesten wie im besten Fall, gilt es; sonst gibt es keins.
    // stufe: ordnet eine Punktsumme einem Urteil zu.
    fun <T> festesUrteil(punkte: Int, fehlend: Int, stufe: (Int) -> T): T? {
        if (fehlend <= 0) return stufe(punkte)
        val schlecht = stufe(punkte - fehlend)
        val gut = stufe(punkte + fehlend)
        return if (schlecht == gut) schlecht else null
    }
}
