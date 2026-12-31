package app.tryfolio.engine

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

// Node tests for the financial knowledge: tariff, base interest rate, tax values from the app and legal status with the clock set forward
// (alterung.test.mjs) as well as a calculation smoke test of all calculators (rechner.test.mjs). Skipped without Node.
class AlterungFinanzwissenTest {

    private fun node(): String? = listOf("node", "node.exe").firstOrNull {
        runCatching { ProcessBuilder(it, "--version").redirectErrorStream(true).start().also { p -> p.inputStream.readBytes(); p.waitFor(20, TimeUnit.SECONDS) }.exitValue() == 0 }.getOrDefault(false)
    }

    private fun runOnce(name: String) {
        val knoten = node()
        assumeTrue("node nicht gefunden", knoten != null)
        val datei = listOf(File("src/test/js/$name"), File("app/src/test/js/$name"), File("../app/src/test/js/$name")).first { it.exists() }
        val p = ProcessBuilder(knoten, "--test", datei.absolutePath).redirectErrorStream(true).start()
        val ausgabe = p.inputStream.readBytes().decodeToString()
        assertTrue(p.waitFor(120, TimeUnit.SECONDS))
        assertTrue(ausgabe, p.exitValue() == 0)
    }

    @Test fun jsTimeTravel() = runOnce("alterung.test.mjs")

    @Test fun jsCalculators() = runOnce("rechner.test.mjs")
}
