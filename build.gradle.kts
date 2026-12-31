plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
    id("org.jetbrains.compose") version "1.9.3" apply false
    // Image comparison tests (Roborazzi, unit tests on the JVM only, see app/src/testAndroid/java/app/tryfolio/bild)
    id("io.github.takahirom.roborazzi") version "1.79.0" apply false
}
