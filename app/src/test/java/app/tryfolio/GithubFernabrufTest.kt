package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// The installed app fetches nothing from GitHub and related hosts (only the version check, market/Aktualisierung.kt).
// The test reads the source code of app, desktop and iOS and fails on an address of these hosts outside the exception list.
// New things coming from there are fetched at build time (tools/) and shipped as a file.
class GithubFernabrufTest {

    // Addresses with scheme to GitHub, GitHub pages, GitHub content, jsDelivr and Codeberg
    private val ADRESSE = Regex("""(?i)https?://([a-z0-9-]+\.)*(github\.com|githubusercontent\.com|github\.io|jsdelivr\.net|codeberg\.org|codeberg\.page)\b""")

    // Hosts without scheme (lists, routers); github.com alone occurs in host lists for links and is not covered here
    private val HOST = Regex("""(?i)githubusercontent\.com|github\.io|jsdelivr|codeberg""")

    // Calls that fetch data: never allowed on a line with a GitHub address
    private val ABRUF = Regex("""anfrage\(|buildRequest\(|\.bytes\(|holen\(|fetch\w*\(|newCall|Request\.Builder|openConnection|openStream|\.get\(\s*url""")

    // Files that contain GitHub addresses only as a link for the browser (tapped by the user), as a source reference or as
    // metadata of the source bundle. Aktualisierung.kt is the one allowed query.
    private val AUSNAHMEN = setOf(
        "market/Aktualisierung.kt",          // Version check: QUELLE
        "engine/Quellenbuendel.kt",          // built-in links (repo, releases, license), terms per source, allowed project hosts
        "engine/BtcFrueh.kt",                // Source reference (link)
        "engine/IndexZugehoerigkeit.kt",     // Source reference (link)
        "ui/AktienfinderScreen.kt",          // Source reference (link)
        "ui/FinderUniversum.kt",             // Source reference (link)
        "ui/LaenderWaehrung.kt",             // Source reference (link)
        "ui/PolitikScreen.kt",               // Source reference (link)
        "ui/SeitenQuellen.kt",               // Source reference (link)
        "ui/DatenquellenScreen.kt",          // Link to the releases (tap)
        "ui/ProfileScreen.kt",               // Link to the releases (tap)
        "market/Browserkennung.kt",          // Identification for filings.xbrl.org names the project page, no fetch
    )

    // Only these files name the hosts without scheme: the block itself, the host list of the bundle, the link list
    private val HOST_AUSNAHMEN = setOf("market/OhneGithub.kt", "engine/Quellenbuendel.kt", "engine/AppLinks.kt")

    private fun rootOf(): File =
        listOf("..", ".").map { File(it) }.first { File(it, "app/src/main").isDirectory || File(it, "src/main").isDirectory }.let {
            if (File(it, "app/src/main").isDirectory) it else File(it, "..")
        }

    private fun folderOf(): List<File> {
        val w = rootOf()
        return listOf("app/src/main/java", "app/src/android/java", "desktop/src/main/kotlin", "ios/src").map { File(w, it) }.filter { it.isDirectory }
    }

    private fun listedFiles(): List<Pair<String, File>> =
        folderOf().flatMap { o ->
            o.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "swift") }
                .map { it.relativeTo(o).path.replace('\\', '/').substringAfter("app/tryfolio/") to it }.toList()
        }

    // Comment lines do not count
    private fun codeLinesWithoutComments(f: File): List<Pair<Int, String>> =
        f.readLines().mapIndexed { i, z -> (i + 1) to z }.filter { (_, z) -> !z.trimStart().startsWith("//") && !z.trimStart().startsWith("*") }

    @Test fun noRemoteCallsToGithubOutsideExceptions() {
        val funde = mutableListOf<String>()
        val gesehen = listedFiles()
        assertTrue("Quelltext nicht gefunden", gesehen.size > 100)
        for ((name, f) in gesehen) {
            if (name in AUSNAHMEN) continue
            for ((nr, z) in codeLinesWithoutComments(f)) if (ADRESSE.containsMatchIn(z)) funde += "$name:$nr: ${z.trim().take(120)}"
        }
        assertEquals("Adressen von GitHub und Verwandten ausserhalb der Ausnahmeliste (Abruf beim Bauen statt in der App):\n" + funde.joinToString("\n"), emptyList<String>(), funde)
    }

    @Test fun exceptionsSendNoGithubAddressIntoRequest() {
        val funde = mutableListOf<String>()
        for ((name, f) in listedFiles()) {
            if (name !in AUSNAHMEN || name == "market/Aktualisierung.kt") continue
            for ((nr, z) in codeLinesWithoutComments(f)) if (ADRESSE.containsMatchIn(z) && ABRUF.containsMatchIn(z)) funde += "$name:$nr: ${z.trim().take(120)}"
        }
        assertEquals("GitHub-Adresse in einem Abruf:\n" + funde.joinToString("\n"), emptyList<String>(), funde)
    }

    @Test fun exceptionListNamesOnlyFilesWithHits() {
        // A file without a GitHub address needs no exception: keep the list small
        val mit = listedFiles().filter { (_, f) -> codeLinesWithoutComments(f).any { (_, z) -> ADRESSE.containsMatchIn(z) } }.map { it.first }.toSet()
        val ueberfluessig = AUSNAHMEN - mit
        assertTrue("Ausnahmen ohne Treffer: $ueberfluessig", ueberfluessig.isEmpty())
    }

    @Test fun schemelessHostsOnlyInBlockAndLists() {
        val funde = mutableListOf<String>()
        for ((name, f) in listedFiles()) {
            if (name in HOST_AUSNAHMEN || name in AUSNAHMEN) continue
            for ((nr, z) in codeLinesWithoutComments(f)) if (HOST.containsMatchIn(z)) funde += "$name:$nr: ${z.trim().take(120)}"
        }
        assertEquals("Hosts von GitHub-Inhalten, jsDelivr oder Codeberg im Code:\n" + funde.joinToString("\n"), emptyList<String>(), funde)
    }

    @Test fun everyNetworkSetupCarriesBlock() {
        val ohne = mutableListOf<String>()
        var gezaehlt = 0
        for ((name, f) in listedFiles()) {
            val text = f.readText()
            if (!text.contains("OkHttpClient.Builder()")) continue
            gezaehlt++
            if (!text.contains("OhneGithub.sperre")) ohne += name
        }
        assertTrue("Kein Netzaufbau gefunden", gezaehlt >= 4)
        assertEquals("Netzaufbau ohne OhneGithub.sperre: $ohne", emptyList<String>(), ohne)
    }

    @Test fun updateCheckStaysOnlyRequest() {
        val a = listedFiles().first { it.first == "market/Aktualisierung.kt" }.second.readText()
        assertTrue(a.contains("""const val QUELLE = "https://api.github.com/repositories/1481010267/releases/latest""""))
        // Otherwise there is no further address of a blocked host there
        val treffer = ADRESSE.findAll(a.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")).map { it.value.lowercase() }.toList()
        assertFalse(treffer.any { !it.startsWith("https://api.github.com") && !it.startsWith("https://github.com") })
    }
}
