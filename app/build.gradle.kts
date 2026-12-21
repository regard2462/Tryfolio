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
        // Set as a property at build time and raised by one with each version (5.2 = 221), so that Android accepts the APK as
        // an update.
        versionCode = providers.gradleProperty("tryfolio.versionCode").orNull?.toIntOrNull() ?: 43
        versionName = "0.90"
        // For the photo run of the quick guide in the emulator
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signature with the key from TRYFOLIO_KEYSTORE_DATEI (GitHub secrets, .github/workflows/apk.yml). The
    // earlier names TROETE_* still apply so that existing setups keep signing. Without a key the release tasks
    // abort, except locally with -PdebugSigniert=true (debug key, do not ship).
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
            // With R8 and without the debug switch: Compose then runs noticeably smoother when scrolling and swiping
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                schluessel != null -> signingConfigs.getByName("troete")
                debugSigniert -> signingConfigs.getByName("debug")
                else -> null
            }
        }
    }
    // Lint should not hold up the release build.
    lint { checkReleaseBuilds = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // [0.71] New compiler options DSL (kotlinOptions is removed with Kotlin 2.4)
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures { compose = true }
    // Image comparison tests (Robolectric) need the Android resources on the unit test classpath
    testOptions { unitTests.isIncludeAndroidResources = true }
    // Shared code is in src/main/java, Android-specific code in src/android/java.
    sourceSets["main"].java.srcDir("src/android/java")
    // Tests for Android-specific code; the desktop also compiles src/test/java and does not know this code.
    sourceSets["test"].java.srcDir("src/testAndroid/java")
    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}") }
    // The language is switched inside the app, so the bundle is not split by language.
    bundle { language { enableSplit = false } }
}

// No release package without a key: otherwise an APK signed with the debug key would silently be produced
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

    // OkHttp from 5.5 requires compileSdk 37 (Android Gradle plugin 9); until the switch Android stays on 5.4
    implementation("com.squareup.okhttp3:okhttp:5.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Parquet with ZSTD compression in the import of option chains (BSD 2-Clause, with native parts for Android). The pure Java library
    // aircompressor failed on Android: sun.misc.Unsafe there does not provide ARRAY_BYTE_BASE_OFFSET.
    implementation("com.github.luben:zstd-jni:1.5.7-4@aar")
    implementation("androidx.webkit:webkit:1.18.0")

    testImplementation("junit:junit:4.13.2")
    // Image comparison tests: Robolectric renders Compose on the JVM, Roborazzi saves and compares the images
    testImplementation("org.robolectric:robolectric:4.18")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.79.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.79.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Runtime dependencies are locked (app/gradle.lockfile). Renew after a change of the dependencies:
// ./gradlew :app:dependencies --write-locks. Strict: a dependency outside the file breaks the build.
configurations.matching { it.name == "debugRuntimeClasspath" || it.name == "releaseRuntimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}
dependencyLocking { lockMode.set(LockMode.STRICT) }

// Reference images of the image comparison tests: bash ../../gradle-sperre.sh bash ../../b36-bau.sh :app:recordRoborazziDebug (renew)
// or :app:verifyRoborazziDebug (compare). Instructions at the top of app/src/testAndroid/java/app/tryfolio/bild/BildTestBasis.kt.
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

// Health check of the data sources against the real sources only with -Dtryfolio.live=true (Fassung592QuellenLiveTest);
// the output HEALTH|... then appears in the test report and with --info in the console.
tasks.withType<Test>().configureEach {
    // Robolectric with native graphics needs more memory than the other unit tests
    maxHeapSize = "3g"
    (System.getProperty("tryfolio.live") ?: providers.gradleProperty("tryfolio.live").orNull)?.let { systemProperty("tryfolio.live", it) }
}
