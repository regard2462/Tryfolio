package app.tryfolio.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Direction triangles are drawn (DirectionTriangle, ChangeValue, drawDirectionTriangle), never as text characters.
// The test reads the sources and fails as soon as a triangle or arrow appears as a character in the UI again.
class Fassung077RichtungsDreieckeTest {
    private fun sourcesOf(): File =
        listOf("src/main/java/app/tryfolio", "../app/src/main/java/app/tryfolio").map { File(it) }.first { it.isDirectory }

    // Triangles and pointer characters
    private val dreiecke = "\u25B2\u25BC\u25B6\u25C0\u25B3\u25BD\u25B4\u25BE\u25B8\u25C2\u25BA\u25C4\u25E2\u25E3\u25E4\u25E5\u2B06\u2B07\u23F6\u23F7\u23F5\u23F4"
    // Arrows that would show a price direction in the UI
    private val pfeile = "\u2191\u2193\u2197\u2198\u2195"

    // Files in which a character from external source texts is read (not display text)
    private val ausnahmen = setOf("market/BoersenDirekt.kt")

    private fun listedFiles(unter: String) =
        File(sourcesOf(), unter).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun matchFor(dateien: List<File>, zeichen: String): List<String> {
        val escape = Regex("\\\\u(?i:" + zeichen.map { "%04x".format(it.code) }.joinToString("|") + ")")
        val gefunden = ArrayList<String>()
        for (d in dateien) {
            val rel = runCatching { d.relativeTo(sourcesOf()).path.replace('\\', '/') }.getOrDefault(d.name)
            if (rel in ausnahmen) continue
            d.readLines().forEachIndexed { i, z ->
                if (z.any { it in zeichen } || escape.containsMatchIn(z)) gefunden += "$rel:${i + 1}"
            }
        }
        return gefunden
    }

    @Test
    fun noTriangleAsTextCharacter() {
        val alle = listedFiles("")
        val t = matchFor(alle, dreiecke)
        assertTrue("Dreieck als Textzeichen, stattdessen DirectionTriangle oder ChangeValue benutzen: $t", t.isEmpty())
    }

    @Test
    fun noArrowAsTextCharacterInUiAndTexts() {
        val t = matchFor(listedFiles("ui") + listedFiles("i18n"), pfeile)
        assertTrue("Richtungspfeil als Textzeichen in ui oder i18n, stattdessen das gezeichnete Dreieck benutzen: $t", t.isEmpty())
    }

    @Test
    fun scannerDetectsTriangle() {
        val probe = File.createTempFile("probe", ".kt")
        try {
            probe.writeText("val x = \"" + '\u25B2' + " 1\"\nval y = \"\\u25BC\"\n")
            val t = matchFor(listOf(probe), dreiecke)
            assertTrue(t.size == 2)
        } finally {
            probe.delete()
        }
    }
}
