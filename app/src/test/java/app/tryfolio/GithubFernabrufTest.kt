package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Die installierte App ruft nichts von GitHub und verwandten Hosts ab (nur die Fassungspruefung, market/Aktualisierung.kt).
// Der Test liest den Quelltext von App, Desktop und iOS und schlaegt bei einer Adresse dieser Hosts ausserhalb der Ausnahmeliste fehl.
// Neues, das von dort kommt, wird beim Bauen geholt (tools/) und als Datei mitgeliefert.
class GithubFernabrufTest {

    // Adressen mit Schema an GitHub, GitHub-Seiten, GitHub-Inhalte, jsDelivr und Codeberg
    private val ADRESSE = Regex("""(?i)https?://([a-z0-9-]+\.)*(github\.com|githubusercontent\.com|github\.io|jsdelivr\.net|codeberg\.org|codeberg\.page)\b""")

    // Hosts ohne Schema (Listen, Weichen); github.com allein kommt in Hostlisten fuer Links vor und ist hier nicht erfasst
    private val HOST = Regex("""(?i)githubusercontent\.com|github\.io|jsdelivr|codeberg""")

    // Aufrufe, die Daten holen: in einer Zeile mit einer GitHub-Adresse nie erlaubt
    private val ABRUF = Regex("""anfrage\(|\.bytes\(|holen\(|newCall|Request\.Builder|openConnection|openStream|\.get\(\s*url""")

    // Dateien, die GitHub-Adressen nur als Link fuer den Browser (Antippen durch den Nutzer), als Quellenangabe oder als
    // Metadaten des Quellenbuendels enthalten. Aktualisierung.kt ist die eine erlaubte Abfrage.
    private val AUSNAHMEN = setOf(
        "market/Aktualisierung.kt",          // Fassungspruefung: QUELLE
        "engine/Quellenbuendel.kt",          // eingebaute Links (Repo, Fassungen, Lizenz), Bedingungen je Quelle, erlaubte Projekt-Hosts
        "engine/BtcFrueh.kt",                // Quellenangabe (Link)
        "engine/IndexZugehoerigkeit.kt",     // Quellenangabe (Link)
        "ui/AktienfinderScreen.kt",          // Quellenangabe (Link)
        "ui/FinderUniversum.kt",             // Quellenangabe (Link)
        "ui/LaenderWaehrung.kt",             // Quellenangabe (Link)
        "ui/PolitikScreen.kt",               // Quellenangabe (Link)
        "ui/SeitenQuellen.kt",               // Quellenangabe (Link)
        "ui/DatenquellenScreen.kt",          // Link zu den Fassungen (Antippen)
        "ui/ProfileScreen.kt",               // Link zu den Fassungen (Antippen)
        "market/Browserkennung.kt",          // Kennung fuer filings.xbrl.org nennt die Projektseite, kein Abruf
    )

    // Nur diese Dateien nennen die Hosts ohne Schema: die Sperre selbst, die Hostliste des Buendels, die Linkliste
    private val HOST_AUSNAHMEN = setOf("market/OhneGithub.kt", "engine/Quellenbuendel.kt", "engine/AppLinks.kt")

    private fun wurzel(): File =
        listOf("..", ".").map { File(it) }.first { File(it, "app/src/main").isDirectory || File(it, "src/main").isDirectory }.let {
            if (File(it, "app/src/main").isDirectory) it else File(it, "..")
        }

    private fun ordner(): List<File> {
        val w = wurzel()
        return listOf("app/src/main/java", "app/src/android/java", "desktop/src/main/kotlin", "ios/src").map { File(w, it) }.filter { it.isDirectory }
    }

    private fun dateien(): List<Pair<String, File>> =
        ordner().flatMap { o ->
            o.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "swift") }
                .map { it.relativeTo(o).path.replace('\\', '/').substringAfter("app/tryfolio/") to it }.toList()
        }

    // Kommentarzeilen zaehlen nicht
    private fun codeZeilen(f: File): List<Pair<Int, String>> =
        f.readLines().mapIndexed { i, z -> (i + 1) to z }.filter { (_, z) -> !z.trimStart().startsWith("//") && !z.trimStart().startsWith("*") }

    @Test fun keineFernabrufeAnGithubAusserhalbDerAusnahmen() {
        val funde = mutableListOf<String>()
        val gesehen = dateien()
        assertTrue("Quelltext nicht gefunden", gesehen.size > 100)
        for ((name, f) in gesehen) {
            if (name in AUSNAHMEN) continue
            for ((nr, z) in codeZeilen(f)) if (ADRESSE.containsMatchIn(z)) funde += "$name:$nr: ${z.trim().take(120)}"
        }
        assertEquals("Adressen von GitHub und Verwandten ausserhalb der Ausnahmeliste (Abruf beim Bauen statt in der App):\n" + funde.joinToString("\n"), emptyList<String>(), funde)
    }

    @Test fun inDenAusnahmenGehtKeineGithubAdresseInEinenAbruf() {
        val funde = mutableListOf<String>()
        for ((name, f) in dateien()) {
            if (name !in AUSNAHMEN || name == "market/Aktualisierung.kt") continue
            for ((nr, z) in codeZeilen(f)) if (ADRESSE.containsMatchIn(z) && ABRUF.containsMatchIn(z)) funde += "$name:$nr: ${z.trim().take(120)}"
        }
        assertEquals("GitHub-Adresse in einem Abruf:\n" + funde.joinToString("\n"), emptyList<String>(), funde)
    }

    @Test fun dieAusnahmelisteNenntNurDateienMitTreffer() {
        // Eine Datei ohne GitHub-Adresse braucht keine Ausnahme: Liste klein halten
        val mit = dateien().filter { (_, f) -> codeZeilen(f).any { (_, z) -> ADRESSE.containsMatchIn(z) } }.map { it.first }.toSet()
        val ueberfluessig = AUSNAHMEN - mit
        assertTrue("Ausnahmen ohne Treffer: $ueberfluessig", ueberfluessig.isEmpty())
    }

    @Test fun hostsOhneSchemaNurInDerSperreUndInDenListen() {
        val funde = mutableListOf<String>()
        for ((name, f) in dateien()) {
            if (name in HOST_AUSNAHMEN || name in AUSNAHMEN) continue
            for ((nr, z) in codeZeilen(f)) if (HOST.containsMatchIn(z)) funde += "$name:$nr: ${z.trim().take(120)}"
        }
        assertEquals("Hosts von GitHub-Inhalten, jsDelivr oder Codeberg im Code:\n" + funde.joinToString("\n"), emptyList<String>(), funde)
    }

    @Test fun jederNetzaufbauTraegtDieSperre() {
        val ohne = mutableListOf<String>()
        var gezaehlt = 0
        for ((name, f) in dateien()) {
            val text = f.readText()
            if (!text.contains("OkHttpClient.Builder()")) continue
            gezaehlt++
            if (!text.contains("OhneGithub.sperre")) ohne += name
        }
        assertTrue("Kein Netzaufbau gefunden", gezaehlt >= 4)
        assertEquals("Netzaufbau ohne OhneGithub.sperre: $ohne", emptyList<String>(), ohne)
    }

    @Test fun diePruefungAufNeueFassungBleibtDieEinzigeAbfrage() {
        val a = dateien().first { it.first == "market/Aktualisierung.kt" }.second.readText()
        assertTrue(a.contains("""const val QUELLE = "https://api.github.com/repositories/1481010267/releases/latest""""))
        // Sonst steht dort keine weitere Adresse eines gesperrten Hosts
        val treffer = ADRESSE.findAll(a.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")).map { it.value.lowercase() }.toList()
        assertFalse(treffer.any { !it.startsWith("https://api.github.com") && !it.startsWith("https://github.com") })
    }
}
