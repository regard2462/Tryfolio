package app.tryfolio.engine

import app.tryfolio.data.Settings
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Aktualisierung
import app.tryfolio.market.Quellen
import app.tryfolio.plattform.Plattform

// Fehlerbericht: ein Text, den die Person an eine Fehlermeldung haengen kann. Er entsteht nur auf dem Geraet und nur beim
// Oeffnen der Seite, nichts wird gesendet. Inhalt: Version und Umgebung (feste Angaben der Plattform), Stand der Datenquellen
// (an oder aus, letzte Antwort, letzter Fehler) und das Fehlerprotokoll. Nie darin: Depot, Betraege, Positionen, Namen,
// Adressen, Schluessel, Pfade mit Benutzernamen. Der Bericht ist englisch, damit er sich ueberall lesen laesst.
object Fehlerbericht {
    // Feste Angaben der Plattform (Build, System, Geraet), von Android und Desktop beim Start gesetzt
    @Volatile var umgebung: () -> List<Pair<String, String>> = { emptyList() }

    class Quellenzeile(val name: String, val status: String, val antwort: Long, val fehler: Long, val fehlerArt: String, val code: Int)

    class Eingabe(
        val erzeugt: Long,
        val kopf: List<Pair<String, String>>,
        val quellen: List<Quellenzeile>,
        val eintraege: List<Fehlerprotokoll.Eintrag>,
        val geheimnisse: List<String> = emptyList(),
    )

    // 2026-11-30 12:00:00 (UTC), ohne Zeitzonenklassen
    fun zeit(ms: Long): String {
        if (ms <= 0) return "none"
        val tag = java.time.LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L))
        val s = Math.floorMod(ms, 86_400_000L) / 1000
        fun z(n: Long) = n.toString().padStart(2, '0')
        return "${tag.year}-${z(tag.monthValue.toLong())}-${z(tag.dayOfMonth.toLong())} ${z(s / 3600)}:${z(s / 60 % 60)}:${z(s % 60)}"
    }

    // Fehlerart englisch (die Namen der Zaehler sind deutsch)
    fun art(name: String?): String = when (name) {
        "LEER" -> "empty"
        "FORM" -> "format"
        "GESPERRT" -> "blocked"
        "ZEIT" -> "timeout"
        "NETZ" -> "network"
        "SERVER" -> "server"
        "AUS" -> "off"
        null -> ""
        else -> name.lowercase()
    }

    // Zustand wie auf der Seite Datenquellen, als englischer Kurztext
    fun statusText(z: Quellenrang.Zustand): String = when (z) {
        Quellenrang.Zustand.AusNutzer -> "off (by user)"
        Quellenrang.Zustand.AusBuendel -> "off (disabled)"
        Quellenrang.Zustand.KeinSchluessel -> "off (no key)"
        Quellenrang.Zustand.KeinKontakt -> "off (no contact)"
        is Quellenrang.Zustand.Ruht -> "on (paused)"
        else -> "on"
    }

    fun dateiname(jetzt: Long): String = "tryfolio-error-report-" + zeit(jetzt).substringBefore(' ') + ".txt"

    // Werte aus der Plattform: nur druckbare Zeichen, begrenzte Laenge
    private fun sauber(s: String) = s.filter { it >= ' ' && it != '\u007f' }.trim().take(80)

    fun bauen(e: Eingabe): String {
        val b = StringBuilder()
        b.append("Tryfolio error report\n")
        b.append("Created: ").append(zeit(e.erzeugt)).append(" UTC\n\n")
        for ((k, v) in e.kopf) b.append(sauber(k)).append(": ").append(sauber(v)).append('\n')
        b.append("\nData sources\n")
        for (q in e.quellen) {
            b.append(sauber(q.name)).append(": ").append(sauber(q.status))
                .append(", last reply ").append(zeit(q.antwort))
                .append(", last error ").append(if (q.fehler > 0) zeit(q.fehler) + " " + q.fehlerArt + (if (q.code > 0) " " + q.code else "") else "none")
                .append('\n')
        }
        b.append("\nLog (").append(e.eintraege.size).append(if (e.eintraege.size == 1) " entry)\n" else " entries)\n")
        if (e.eintraege.isEmpty()) b.append("No errors logged.\n")
        for (x in e.eintraege) {
            // Zweite Schwaerzung mit den gespeicherten Zugaengen, falls der Eintrag aelter ist als der Zugang
            val zeilen = Schwaerzung.anwenden(x.meldung, e.geheimnisse).lines()
            b.append(zeit(x.zeit)).append("  ").append(x.bereich).append("  ").append(zeilen.first())
            if (x.anzahl > 1) b.append("  (x").append(x.anzahl).append(", first ").append(zeit(x.erst)).append(')')
            b.append('\n')
            zeilen.drop(1).forEach { b.append("  ").append(it).append('\n') }
        }
        return b.toString()
    }

    // Der Bericht dieses Geraets. anzeige: Bildschirmangaben der Oberflaeche (Groesse, Dichte, Schriftfaktor).
    // depotNamen: Namen der Depots der Person, sie werden geschwaerzt, falls sie irgendwo im Text auftauchen.
    fun aktuell(einstellungen: Settings, anzeige: String, depotNamen: List<String>, jetzt: Long = Uhr.jetzt()): String =
        bauen(eingabe(einstellungen, anzeige, depotNamen, jetzt))

    fun eingabe(einstellungen: Settings, anzeige: String, depotNamen: List<String>, jetzt: Long): Eingabe {
        val geheim = Schwaerzung.geheimnisse(FehlerberichtFassung.geheimeWerte(einstellungen) + depotNamen)
        val manifest = runCatching { app.tryfolio.engine.Datenbuendel.manifestLesen(Plattform.asset("daten/manifest.json").decodeToString()) }.getOrNull()
        val kopf = buildList {
            add("App" to FehlerberichtFassung.APP_NAME)
            add("Version" to Aktualisierung.FASSUNG + " (built " + Aktualisierung.BAUDATUM + ")")
            addAll(runCatching { umgebung() }.getOrDefault(emptyList()))
            add("Language" to I18n.lang.code + if (einstellungen.languageAuto) " (system)" else " (chosen)")
            add("Display" to anzeige)
            add("Appearance" to einstellungen.appearance.name.lowercase())
            add("Data manifest" to (manifest?.let { "version " + it.version + ", created " + it.erzeugt } ?: "unreadable"))
        }
        val gesundheit = Quellen.gesundheit.value
        val quellen = Quellenrang.alleQuellen().map { q ->
            val g = q.artId?.let { gesundheit[it] }
            Quellenzeile(
                q.nameEn, statusText(app.tryfolio.ui.quellenZustand(q, null, einstellungen, gesundheit, jetzt)),
                maxOf(Quellenstand.zuletztIrgendwo(q.schluessel), g?.letzterErfolg ?: 0L),
                g?.letzterFehler ?: 0L, art(g?.art?.name), g?.code ?: 0,
            )
        }
        return Eingabe(jetzt, kopf, quellen, Fehlerprotokoll.liste(), geheim)
    }
}
