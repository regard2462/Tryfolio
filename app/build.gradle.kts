plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "app.tryfolio"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "app.tryfolio"
        minSdk = 26
        targetSdk = 36
        // Beim Bau als Eigenschaft gesetzt und mit jeder Fassung um eins hoeher (5.2 = 221), damit Android die APK als
        // Aktualisierung annimmt.
        versionCode = providers.gradleProperty("tryfolio.versionCode").orNull?.toIntOrNull() ?: 43
        versionName = "0.89"
        // Fuer den Fotolauf der Kurzanleitung im Emulator
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release-Signatur mit dem Schluessel aus TRYFOLIO_KEYSTORE_DATEI (GitHub-Secrets, .github/workflows/apk.yml). Die
    // frueheren Namen TROETE_* gelten weiter, damit bestehende Einrichtungen weiter signieren. Ohne Schluessel brechen die
    // Release-Aufgaben ab, ausser lokal mit -PdebugSigniert=true (Debug-Schluessel, nicht ausliefern).
    fun umgebung(name: String): String? =
        (System.getenv("TRYFOLIO_$name")?.takeIf { it.isNotBlank() } ?: System.getenv("TROETE_$name"))
    val debugSigniert = providers.gradleProperty("debugSigniert").orNull == "true"
    val schluessel = umgebung("KEYSTORE_DATEI")?.takeIf { it.isNotBlank() && file(it).exists() }
    signingConfigs {
        if (schluessel != null) create("troete") {
            storeFile = file(schluessel)
            storePassword = umgebung("STORE_PW")
            keyAlias = umgebung("KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "troete"
            keyPassword = umgebung("KEY_PW")?.takeIf { it.isNotBlank() } ?: umgebung("STORE_PW")
        }
    }

    buildTypes {
        release {
            // Mit R8 und ohne Debug-Schalter: Compose laeuft damit beim Scrollen und Wischen deutlich fluessiger
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                schluessel != null -> signingConfigs.getByName("troete")
                debugSigniert -> signingConfigs.getByName("debug")
                else -> null
            }
        }
    }
    // Lint soll den Release-Bau nicht aufhalten.
    lint { checkReleaseBuilds = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // [0.71] Neue Compiler-Options-DSL (kotlinOptions entfaellt mit Kotlin 2.4)
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures { compose = true }
    // Bildvergleichs-Tests (Robolectric) brauchen die Android-Ressourcen im Klassenpfad der Unit-Tests
    testOptions { unitTests.isIncludeAndroidResources = true }
    // Gemeinsamer Code liegt in src/main/java, Android-eigener in src/android/java.
    sourceSets["main"].java.srcDir("src/android/java")
    // Tests fuer Android-eigenen Code; der Desktop kompiliert src/test/java mit und kennt diesen Code nicht.
    sourceSets["test"].java.srcDir("src/testAndroid/java")
    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}") }
    // Die Sprache wird in der App umgeschaltet, deshalb kein Aufteilen des Bundles nach Sprache.
    bundle { language { enableSplit = false } }
}

// Kein Release-Paket ohne Schluessel: sonst entstuende still eine mit dem Debug-Schluessel signierte APK
gradle.taskGraph.whenReady {
    val betroffen = allTasks.filter {
        it.project == project && Regex("(assemble|bundle|package|sign)(.*)Release.*").matches(it.name)
    }
    if (betroffen.isNotEmpty() && (System.getenv("TRYFOLIO_KEYSTORE_DATEI")?.takeIf { it.isNotBlank() } ?: System.getenv("TROETE_KEYSTORE_DATEI"))
            ?.takeIf { f -> f.isNotBlank() && file(f).exists() } == null &&
        providers.gradleProperty("debugSigniert").orNull != "true"
    ) {
        throw GradleException(
            "Release ohne Schluessel: TRYFOLIO_KEYSTORE_DATEI setzen (Datei muss existieren) oder fuer einen lokalen " +
                "Testbau -PdebugSigniert=true angeben. Betroffen: " + betroffen.joinToString { it.path },
        )
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.11.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // OkHttp ab 5.5 verlangt compileSdk 37 (Android-Gradle-Plugin 9); bis zum Wechsel bleibt Android auf 5.4
    implementation("com.squareup.okhttp3:okhttp:5.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Parquet mit ZSTD-Kompression im Import von Optionsketten (BSD 2-Clause, mit nativen Teilen fuer Android). Die reine Java-Bibliothek
    // aircompressor scheiterte auf Android: sun.misc.Unsafe fuehrt dort ARRAY_BYTE_BASE_OFFSET nicht.
    implementation("com.github.luben:zstd-jni:1.5.7-4@aar")
    implementation("androidx.webkit:webkit:1.18.0")

    testImplementation("junit:junit:4.13.2")
    // Bildvergleichs-Tests: Robolectric rendert Compose auf der JVM, Roborazzi speichert und vergleicht die Bilder
    testImplementation("org.robolectric:robolectric:4.18")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.79.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.79.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Abhaengigkeiten der Laufzeit festgeschrieben (app/gradle.lockfile). Erneuern nach einer Aenderung der Abhaengigkeiten:
// ./gradlew :app:dependencies --write-locks. Streng: eine Abhaengigkeit ausserhalb der Datei bricht den Bau ab.
configurations.matching { it.name == "debugRuntimeClasspath" || it.name == "releaseRuntimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}
dependencyLocking { lockMode.set(LockMode.STRICT) }

// Referenzbilder der Bildvergleichs-Tests: bash ../../gradle-sperre.sh bash ../../b36-bau.sh :app:recordRoborazziDebug (erneuern)
// bzw. :app:verifyRoborazziDebug (vergleichen). Anleitung im Kopf von app/src/testAndroid/java/app/tryfolio/bild/BildTestBasis.kt.
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

// Gesundheitscheck der Datenquellen gegen die echten Quellen nur mit -Dtryfolio.live=true (Fassung592QuellenLiveTest);
// die Ausgabe HEALTH|... steht dann im Testbericht und mit --info in der Konsole.
tasks.withType<Test>().configureEach {
    // Robolectric mit nativer Grafik braucht mehr Arbeitsspeicher als die uebrigen Unit-Tests
    maxHeapSize = "3g"
    (System.getProperty("tryfolio.live") ?: providers.gradleProperty("tryfolio.live").orNull)?.let { systemProperty("tryfolio.live", it) }
}
