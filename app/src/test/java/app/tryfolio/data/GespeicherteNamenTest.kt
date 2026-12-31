package app.tryfolio.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

// Names that end up in files (depot, backup, settings, caches, bundled data) must survive every renaming in the code. This test
// compares them with the recorded list in src/test/resources/namen/. New entries are fine and only need recording; a missing or changed
// entry means that existing files can no longer be read: keep the old name with @SerialName instead.
//
// After renaming a class on purpose the diff of the recorded list may only show class names, never field names.
// Record again after adding fields: TRYFOLIO_NAMEN_SCHREIBEN=1 ./gradlew :desktop:test --tests '*GespeicherteNamenTest*'
@OptIn(ExperimentalSerializationApi::class)
class GespeicherteNamenTest {
    private val schreiben = System.getenv("TRYFOLIO_NAMEN_SCHREIBEN") == "1"

    private fun sourcesOf(): File = listOf("app/src", "src", "../app/src").map(::File).first { File(it, "main/java/app/tryfolio").isDirectory }

    // All class files of the app itself (directory or jar the Account class was loaded from)
    private fun storedClassNames(): List<String> {
        val ort = File(Account::class.java.protectionDomain.codeSource.location.toURI())
        val namen = if (ort.isDirectory) ort.walkTopDown().filter { it.extension == "class" }.map { it.relativeTo(ort).invariantSeparatorsPath }.toList()
        else java.util.jar.JarFile(ort).use { j -> j.entries().asSequence().map { it.name }.filter { it.endsWith(".class") }.toList() }
        return namen.filter { it.startsWith("app/tryfolio/") }.map { it.removeSuffix(".class").replace('/', '.') }.sorted()
    }

    private fun tradeDescription(d: SerialDescriptor): String = when {
        d.kind == SerialKind.ENUM -> "enum[" + (0 until d.elementsCount).joinToString("|") { d.getElementName(it) } + "]"
        d.kind is PolymorphicKind -> "polymorph"
        d.elementsCount > 0 && (d.serialName.startsWith("kotlin.collections")) -> d.serialName.substringAfterLast('.') + "<" + (0 until d.elementsCount).joinToString(",") { tradeDescription(d.getElementDescriptor(it)) } + ">"
        else -> d.serialName.removePrefix("kotlin.").removePrefix("app.tryfolio.").removeSuffix("?") + if (d.isNullable) "?" else ""
    }

    // One line per field: number of the class within its file name, field name, type, optional or not
    private fun fieldsOf(): List<String> = storedClassNames().filter { it.endsWith("\$\$serializer") }.flatMap { name ->
        val typ = Class.forName(name)
        val d = (typ.getField("INSTANCE").get(null) as KSerializer<*>).descriptor
        val klasse = name.removeSuffix("\$\$serializer").removePrefix("app.tryfolio.")
        (0 until d.elementsCount).map { i -> "$klasse ${d.getElementName(i)}: ${tradeDescription(d.getElementDescriptor(i))}${if (d.isElementOptional(i)) " optional" else ""}" }
    }

    // Constants of the enums that the code reads back by name (valueOf), for example in the settings
    private fun enumerations(): List<String> {
        val gelesen = HashSet<String>()
        val muster = Regex("([A-Z]\\w+)(?:\\.valueOf\\(|\\.entries\\.(?:firstOrNull|find|first) \\{ it\\.name)")
        for (ordner in listOf("main/java", "android/java").map { File(sourcesOf(), it) }) if (ordner.isDirectory)
            ordner.walkTopDown().filter { it.extension == "kt" }.forEach { f -> muster.findAll(f.readText()).forEach { gelesen += it.groupValues[1] } }
        return storedClassNames().filter { it.substringAfterLast('.').substringAfterLast('$') in gelesen }.mapNotNull { name ->
            val c = Class.forName(name, false, javaClass.classLoader)
            if (!c.isEnum) null else name.removePrefix("app.tryfolio.") + ": " + c.enumConstants.joinToString("|") { (it as Enum<*>).name }
        }
    }

    // Keys of the preferences files
    private fun keyOf(): List<String> {
        val muster = Regex("PreferencesKey\\(\\s*\"([^\"]+)\"")
        return File(sourcesOf(), "main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> muster.findAll(f.readText()).map { it.groupValues[1] } }.distinct().sorted().toList()
    }

    private fun verify(datei: String, jetzt: List<String>) {
        assertTrue("nothing found for $datei", jetzt.size > 20)
        val f = File(sourcesOf(), "test/resources/namen/$datei")
        if (schreiben) { f.parentFile.mkdirs(); f.writeText(jetzt.joinToString("\n", postfix = "\n")); return }
        val bekannt = f.readLines().filter { it.isNotBlank() }
        val fehlt = bekannt.toSet() - jetzt.toSet()
        if (fehlt.isNotEmpty()) fail("$datei: names in existing files changed or missing:\n" + fehlt.joinToString("\n"))
        assertEquals("$datei: new entries, please record them", emptyList<String>(), jetzt - bekannt.toSet())
    }

    @Test fun fieldsOfStoredTypes() = verify("felder.txt", fieldsOf())

    @Test fun valuesOfEnumerations() = verify("aufzaehlungen.txt", enumerations())

    @Test fun settingsKeys() = verify("einstellungen.txt", keyOf())
}
