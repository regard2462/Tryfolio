plugins {
    kotlin("multiplatform") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21"
}

// Tryfolio for iPhone and iPad: the same shared code as Android and desktop (app/src/main/java), compiled with
// Kotlin/Native. What needs Java libraries there (date, files, network via OkHttp) is supplied under the same names by
// src/iosMain/kotlin/shims. The iOS counterparts of the platform objects are in src/iosMain/kotlin/.../plattform.
// The result is the static framework TryfolioKit, which the Xcode wrapper in iosApp/ includes.

val gemeinsam = rootDir.resolve("../app/src/main/java").normalize()

/** For each package of the shared code the JVM parts of the standard library (System, Math, String.format ...). */
val iosJvm by tasks.registering {
    val vorlage = file("jvm-vorlage.kt")
    val ziel = layout.buildDirectory.dir("generated/iosJvm")
    inputs.file(vorlage)
    inputs.dir(gemeinsam)
    outputs.dir(ziel)
    doLast {
        val text = vorlage.readText()
        val pakete = gemeinsam.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.parentFile.relativeTo(gemeinsam).path.replace(File.separatorChar, '.') }.toSet() + "app.tryfolio.plattform"
        val wurzel = ziel.get().asFile.apply { deleteRecursively(); mkdirs() }
        for (p in pakete) File(wurzel, p.replace('.', '/') + "/Jvm.kt").apply { parentFile.mkdirs() }.writeText(text.replace("package PAKET", "package $p"))
    }
}

// Places in the shared code whose Compose call differs between the Compose versions of the platforms.
// The build creates an adapted copy of the file; if the place in the shared code changes, the build aborts with
// a message instead of silently compiling something else. [0.71] Empty since Compose 1.9 on all platforms:
// SheetState now uses the thresholds in the shared code.
val anpassungen: Map<String, List<Pair<String, String>>> = mapOf(
)

val iosAnpassung by tasks.registering {
    val ziel = layout.buildDirectory.dir("generated/iosAnpassung")
    inputs.files(anpassungen.keys.map { File(gemeinsam, it) })
    inputs.property("anpassungen", anpassungen.toString())
    outputs.dir(ziel)
    doLast {
        val wurzel = ziel.get().asFile.apply { deleteRecursively(); mkdirs() }
        for ((pfad, ersetzungen) in anpassungen) {
            var text = File(gemeinsam, pfad).readText()
            for ((alt, neu) in ersetzungen) {
                check(text.contains(alt)) { "$pfad hat sich geaendert, die iOS-Anpassung passt nicht mehr: $alt" }
                text = text.replace(alt, neu)
            }
            File(wurzel, pfad).apply { parentFile.mkdirs() }.writeText(text)
        }
    }
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { ziel ->
        // Static as in the JetBrains template; the Xcode wrapper includes it via embedAndSignAppleFrameworkForXcode
        ziel.binaries.framework {
            baseName = "TryfolioKit"
            isStatic = true
            binaryOption("bundleId", "app.tryfolio.kit")
        }
    }

    compilerOptions {
        optIn.addAll(
            "kotlinx.cinterop.ExperimentalForeignApi",
            "kotlinx.cinterop.BetaInteropApi",
            "kotlin.experimental.ExperimentalNativeApi",
        )
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        iosMain {
            kotlin.srcDir(gemeinsam)
            kotlin.srcDir(iosJvm)
            kotlin.srcDir(iosAnpassung)
            // Replaced by the adapted copies above
            kotlin.exclude { e -> e.file.toPath().startsWith(gemeinsam.toPath()) && e.file.relativeTo(gemeinsam).invariantSeparatorsPath in anpassungen }
            dependencies {
                implementation("org.jetbrains.compose.runtime:runtime:1.9.3")
                implementation("org.jetbrains.compose.foundation:foundation:1.9.3")
                implementation("org.jetbrains.compose.ui:ui:1.9.3")
                implementation("org.jetbrains.compose.animation:animation:1.9.3")
                implementation("org.jetbrains.compose.material3:material3:1.9.0")
                implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
                implementation("androidx.datastore:datastore-preferences-core:1.3.0")
                implementation("com.squareup.okio:okio:3.18.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
                implementation("org.jetbrains.kotlinx:atomicfu:0.33.0")
            }
        }
    }
}
