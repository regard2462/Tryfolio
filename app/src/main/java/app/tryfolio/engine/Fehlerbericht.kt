package app.tryfolio.engine

import app.tryfolio.data.Settings
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Aktualisierung
import app.tryfolio.market.Quellen
import app.tryfolio.plattform.Plattform

// Error report: a text the person can attach to a bug report. It is created only on the device and only when
// the page is opened, nothing is sent. Contents: version and environment (fixed platform details), state of the data sources
// (on or off, last response, last error) and the error log. Never in it: portfolio, amounts, positions, names,
// addresses, keys, paths with user names. The report is in English so that it can be read everywhere.
object Fehlerbericht {
    // fixed platform details (build, system, device), set by Android and desktop at start
    @Volatile var umgebung: () -> List<Pair<String, String>> = { emptyList() }

    class Quellenzeile(val name: String, val status: String, val antwort: Long, val fehler: Long, val fehlerArt: String, val code: Int)

    class Eingabe(
        val erzeugt: Long,
        val kopf: List<Pair<String, String>>,
        val quellen: List<Quellenzeile>,
        val eintraege: List<Fehlerprotokoll.Eintrag>,
        val geheimnisse: List<String> = emptyList(),
    )

    // 2026-11-30 12:00:00 (UTC), without time zone classes
    fun timeOf(ms: Long): String {
        if (ms <= 0) return "none"
        val tag = java.time.LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L))
        val s = Math.floorMod(ms, 86_400_000L) / 1000
        fun z(n: Long) = n.toString().padStart(2, '0')
        return "${tag.year}-${z(tag.monthValue.toLong())}-${z(tag.dayOfMonth.toLong())} ${z(s / 3600)}:${z(s / 60 % 60)}:${z(s % 60)}"
    }

    // error type in English (the names of the counters are German)
    fun kindFor(name: String?): String = when (name) {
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

    // state as on the data sources page, as a short English text
    fun statusText(z: Quellenrang.Zustand): String = when (z) {
        Quellenrang.Zustand.AusNutzer -> "off (by user)"
        Quellenrang.Zustand.AusBuendel -> "off (disabled)"
        Quellenrang.Zustand.KeinSchluessel -> "off (no key)"
        Quellenrang.Zustand.KeinKontakt -> "off (no contact)"
        is Quellenrang.Zustand.Ruht -> "on (paused)"
        else -> "on"
    }

    fun fileNameFor(jetzt: Long): String = "tryfolio-error-report-" + timeOf(jetzt).substringBefore(' ') + ".txt"

    // values from the platform: printable characters only, limited length
    private fun sanitized(s: String) = s.filter { it >= ' ' && it != '\u007f' }.trim().take(80)

    fun buildFrom(e: Eingabe): String {
        val b = StringBuilder()
        b.append("Tryfolio error report\n")
        b.append("Created: ").append(timeOf(e.erzeugt)).append(" UTC\n\n")
        for ((k, v) in e.kopf) b.append(sanitized(k)).append(": ").append(sanitized(v)).append('\n')
        b.append("\nData sources\n")
        for (q in e.quellen) {
            b.append(sanitized(q.name)).append(": ").append(sanitized(q.status))
                .append(", last reply ").append(timeOf(q.antwort))
                .append(", last error ").append(if (q.fehler > 0) timeOf(q.fehler) + " " + q.fehlerArt + (if (q.code > 0) " " + q.code else "") else "none")
                .append('\n')
        }
        b.append("\nLog (").append(e.eintraege.size).append(if (e.eintraege.size == 1) " entry)\n" else " entries)\n")
        if (e.eintraege.isEmpty()) b.append("No errors logged.\n")
        for (x in e.eintraege) {
            // second redaction with the stored credentials, in case the entry is older than the credential
            val zeilen = Schwaerzung.applyTo(x.meldung, e.geheimnisse).lines()
            b.append(timeOf(x.zeit)).append("  ").append(x.bereich).append("  ").append(zeilen.first())
            if (x.anzahl > 1) b.append("  (x").append(x.anzahl).append(", first ").append(timeOf(x.erst)).append(')')
            b.append('\n')
            zeilen.drop(1).forEach { b.append("  ").append(it).append('\n') }
        }
        return b.toString()
    }

    // The report of this device. anzeige: screen details of the UI (size, density, font scale).
    // depotNamen: names of the person's portfolios, they are redacted if they appear anywhere in the text.
    fun currentOne(einstellungen: Settings, anzeige: String, depotNamen: List<String>, jetzt: Long = Uhr.nowValue()): String =
        buildFrom(inputFor(einstellungen, anzeige, depotNamen, jetzt))

    fun inputFor(einstellungen: Settings, anzeige: String, depotNamen: List<String>, jetzt: Long): Eingabe {
        val geheim = Schwaerzung.secretStrings(FehlerberichtFassung.secretValues(einstellungen) + depotNamen)
        val manifest = runCatching { app.tryfolio.engine.Datenbuendel.parseManifest(Plattform.asset("daten/manifest.json").decodeToString()) }.getOrNull()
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
        val quellen = Quellenrang.allSources().map { q ->
            val g = q.artId?.let { gesundheit[it] }
            Quellenzeile(
                q.nameEn, statusText(app.tryfolio.ui.sourceState(q, null, einstellungen, gesundheit, jetzt)),
                maxOf(Quellenstand.lastAnswerAnywhere(q.schluessel), g?.letzterErfolg ?: 0L),
                g?.letzterFehler ?: 0L, kindFor(g?.art?.name), g?.code ?: 0,
            )
        }
        return Eingabe(jetzt, kopf, quellen, Fehlerprotokoll.listOfItems(), geheim)
    }
}
