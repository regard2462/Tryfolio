package app.tryfolio.market

import app.tryfolio.engine.Quellenbuendel

// Hinweis, wenn Zeilen aus SEC-Daten fehlen, weil die App die SEC gerade nicht fragt (Pause nach 429 oder einer Sperrseite). Zwei Pausen
// zaehlen: die im Speicher (SecTakt, zehn Minuten) und die der Quelle auf dem Geraet (AbrufAblage, gestaffelt, haelt auch einen Neustart).
// Eine Adresse ohne Datei (403 mit Fehlerseite des Dateispeichers, Quellen.fehlendeSecDatei) pausiert die Quelle nicht und erscheint hier nie.
object SecHinweis {
    // Zeitpunkt, bis zu dem die App keine SEC-Abrufe macht; 0 ohne Pause
    fun ruhtBis(jetzt: Long): Long {
        val speicher = SecTakt.takt.pauseBis()
        val geraet = AbrufAblage.gesperrtBis(Quellenbuendel.sperrSchluessel("sec", "www.sec.gov"))
        return maxOf(speicher, geraet).takeIf { it > jetzt } ?: 0L
    }

    // Aktien mit Berichten bei der SEC: US-Kuerzel ohne Boersenendung. Fuer alle anderen kommen die Zeilen nie aus der SEC.
    fun moeglich(symbol: String): Boolean = symbol.isNotBlank() && '.' !in symbol && '=' !in symbol && '^' !in symbol && !symbol.startsWith("BOND:")
}
