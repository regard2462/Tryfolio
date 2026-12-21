import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.time.Duration

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// MSI requires three numbers. Must match versionName in app/build.gradle.kts.
val tryfolioVersion = "0.90.0"

// Display name in start menu and window bar. The window's class name (StartupWMClass) is the same without spaces
// and must match DesktopIntegration.setLinuxWindowClass (desktop/Main.kt).
val anzeigeName = "Tryfolio"
val fensterKlasse = anzeigeName.replace(" ", "")

// DMG can only be built on a Mac: -Ptryfolio.dmg. Compose and jpackage require a first number above 0 there, so
// 0.90.0 becomes 1.90.0 for the DMG (only shown in Finder and Info.plist).
val mitDmg = providers.gradleProperty("tryfolio.dmg").isPresent
val macVersion = tryfolioVersion.split(".").let { t -> if (t[0] == "0") "1.${t[1]}.${t.getOrElse(2) { "0" }}" else tryfolioVersion }

// The shared code is in the Android module under app/src/main/java.
// What runs only on Android is in app/src/android/java. The desktop counterparts of the same name
// are here in src/main/kotlin (package app.tryfolio.plattform).
kotlin {
    jvmToolchain(17)
    sourceSets["main"].kotlin.srcDirs("../app/src/main/java", "src/main/kotlin")
    sourceSets["test"].kotlin.srcDirs("../app/src/test/java", "src/test/kotlin")
}

sourceSets {
    // assets of the app (catalogue, financial knowledge) are at the root of the classpath
    main { resources.srcDir("../app/src/main/assets") }
    test { resources.srcDir("../app/src/test/resources") }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose.animation)
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.datastore:datastore-preferences-core:1.3.0")

    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jsoup:jsoup:1.24.1")
    // Parquet with ZSTD compression in the import of option chains: pure Java decompressor (Apache 2.0)
    implementation("io.airlift:aircompressor:2.0.3")
    // Embedded Chromium for MarketWatch articles and the financial knowledge section. The app loads the native parts on demand
    implementation("me.friwi:jcefmaven:152.0.6")

    testImplementation("junit:junit:4.13.2")
    @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
    testImplementation(compose.uiTest)
}

// Runtime dependencies are locked (desktop/gradle.lockfile). Renew after a change:
// ./gradlew :desktop:dependencies --write-locks. The native parts of Compose and Skiko are different artifacts
// per operating system (Windows, Linux, macOS) and therefore excluded; their version follows Compose.
configurations.matching { it.name == "runtimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}
dependencyLocking {
    ignoredDependencies.add("org.jetbrains.compose.desktop:desktop-jvm-*")
    ignoredDependencies.add("org.jetbrains.skiko:skiko-awt-runtime-*")
}

tasks.test {
    // Screen tests render without a window, data only in the test folder
    // Health check of the data sources only with -Dtryfolio.live=true (Fassung592QuellenLiveTest)
    (System.getProperty("tryfolio.live") ?: providers.gradleProperty("tryfolio.live").orNull)?.let { systemProperty("tryfolio.live", it) }
    systemProperty("java.awt.headless", "true")
    systemProperty("tryfolio.browser", "aus")
    // The UI tours take longer than the default of one minute per test
    systemProperty("kotlinx.coroutines.test.default_timeout", "30m")
    systemProperty("tryfolio.daten", layout.buildDirectory.dir("testdaten").get().asFile.absolutePath)
    systemProperty("tryfolio.bilder", layout.buildDirectory.dir("testbilder").get().asFile.absolutePath)
    maxHeapSize = "2g"
    // Smaller heap for the import of large files (-Ptryfolio.testheap=384m), as proof that the file is only streamed
    providers.gradleProperty("tryfolio.testheap").orNull?.let { maxHeapSize = it }
    jvmArgs("--add-exports=java.desktop/sun.awt=ALL-UNNAMED", "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED", "--add-exports=java.desktop/sun.awt.windows=ALL-UNNAMED")
    // Stress test of the Congress filings only with -Pkongress.ordner=<folder with PDFs>
    providers.gradleProperty("kongress.ordner").orNull?.let { systemProperty("kongress.ordner", it) }
    // Images for the README only with -Ptryfolio.readme=alle or with individual subjects (-Ptryfolio.readme=behoerden,news)
    providers.gradleProperty("tryfolio.readme").orNull?.let { systemProperty("tryfolio.readme", it) }
    // Without the UI tours: on GitHub's Windows machines without a graphics card a single tour takes more than
    // 40 minutes. The tours run on Linux and Mac
    if (providers.gradleProperty("tryfolio.ohneRundgang").isPresent) filter { excludeTestsMatching("*OberflaecheTest") }
    // On GitHub log every test by name so that a hanging test can be seen. After 30 minutes
    // Gradle aborts instead of waiting for hours
    if (System.getenv("GITHUB_ACTIONS") == "true") {
        testLogging {
            events("started", "failed", "skipped")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
        timeout.set(Duration.ofMinutes(30))
    }
}

// Bundled snapshot of a country's insider trades (tool, not part of the app):
// gradlew :desktop:indikatorAllgemein -Pziel=../app/src/main/assets/indikatoren/allgemein.json -Panzahl=150
tasks.register<JavaExec>("indikatorAllgemein") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.IndikatorAllgemeinBauenKt")
    systemProperty("java.awt.headless", "true")
    systemProperty("tryfolio.daten", layout.buildDirectory.dir("werkzeugdaten").get().asFile.absolutePath)
    args(
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(""),
        providers.gradleProperty("anzahl").getOrElse("150"),
        rootProject.file("app/src/main/assets/katalog.json").absolutePath,
    )
}

// Look back at the trend under „Im Preis?“ (tool, not part of the app), raw data under build/werkzeugdaten:
// gradlew :desktop:tendenzRueckblick -Pziel=../app/src/main/assets/indikatoren/tendenz_rueckblick.json
tasks.register<JavaExec>("tendenzRueckblick") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.TendenzRueckblickBauenKt")
    systemProperty("java.awt.headless", "true")
    systemProperty("tryfolio.daten", layout.buildDirectory.dir("werkzeugdaten").get().asFile.absolutePath)
    maxHeapSize = "2g"
    args(
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(""),
        rootProject.file("app/src/main/assets/katalog.json").absolutePath,
        rootProject.file("app/src/main/assets").absolutePath,
        providers.gradleProperty("teil").getOrElse("alle"),
    )
}

// Look-back test of the stock finder (tool, not part of the app), writes only metrics:
// gradlew :desktop:finderRueckblick [-Pfacts=<companyfacts.zip>] [-Pbericht=<file for tables>] [-Puniversum=ndx100] [-Psec=<Form 4 working file>]
// With -Puniversum=ndx100 against the members of the Nasdaq-100 (indizes/ndx100_mitglieder.json), target finder_rueckblick_ndx100.json.
tasks.register<JavaExec>("finderRueckblick") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.FinderRueckblickBauenKt")
    systemProperty("java.awt.headless", "true")
    systemProperty("tryfolio.daten", layout.buildDirectory.dir("werkzeugdaten").get().asFile.absolutePath)
    maxHeapSize = "2g"
    args(
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(
            rootProject.file("app/src/main/assets/indikatoren/finder_rueckblick" + providers.gradleProperty("universum").map { "_$it" }.getOrElse("") + ".json").absolutePath,
        ),
        providers.gradleProperty("bericht").map { file(it).absolutePath }.getOrElse(""),
        providers.gradleProperty("facts").map { file(it).absolutePath }.getOrElse(""),
        rootProject.file("app/src/main/assets/katalog.json").absolutePath,
        providers.gradleProperty("sec").map { file(it).absolutePath }.getOrElse(layout.buildDirectory.dir("werkzeugdaten").get().asFile.resolve("sec-insider.json").absolutePath),
        rootProject.file("app/src/main/assets/indizes/" + providers.gradleProperty("universum").getOrElse("sp500") + "_mitglieder.json").absolutePath,
        providers.gradleProperty("universum").getOrElse(""),
    )
}

// Look back at the valuation models of the stock page (tool, not part of the app), writes only metrics:
// gradlew :desktop:valuationBacktest [-Pfacts=<companyfacts.zip>] [-PsecAgent=<client name for the SEC>] [-Pbericht=<file for tables>] [-Panzahl=<trial with n stocks>]
tasks.register<JavaExec>("valuationBacktest") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.BuildValuationBacktestKt")
    systemProperty("java.awt.headless", "true")
    systemProperty("tryfolio.daten", layout.buildDirectory.dir("werkzeugdaten").get().asFile.absolutePath)
    maxHeapSize = "6g"
    args(
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(rootProject.file("app/src/main/assets/indikatoren/valuation_backtest.json").absolutePath),
        rootProject.file("app/src/main/assets").absolutePath,
        providers.gradleProperty("bericht").map { file(it).absolutePath }.getOrElse(""),
        providers.gradleProperty("facts").map { file(it).absolutePath }.getOrElse(""),
        providers.gradleProperty("secAgent").getOrElse(""),
        providers.gradleProperty("anzahl").getOrElse(""),
    )
}

// Look back at the top 20 per month (tool, not part of the app): top 20 per month end since 2012 and their total return to date,
// writes assets/indikatoren/finder_top20.json (old reference dates stay frozen, new ones are added):
// gradlew :desktop:finderTop20 [-Pcache=<folder>] [-Pfacts=<companyfacts.zip>]
// Cache: -Pcache, otherwise environment variable TRYFOLIO_FINDER20_CACHE, otherwise build/werkzeugdaten/finder20.
// Financial statements: -Pfacts, otherwise environment variable TRYFOLIO_COMPANYFACTS, otherwise only from the cache.
tasks.register<JavaExec>("finderTop20") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.FinderTop20BauenKt")
    systemProperty("java.awt.headless", "true")
    maxHeapSize = "3g"
    args(
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(rootProject.file("app/src/main/assets/indikatoren/finder_top20.json").absolutePath),
        providers.gradleProperty("cache").orElse(providers.environmentVariable("TRYFOLIO_FINDER20_CACHE"))
            .map { file(it).absolutePath }.getOrElse(layout.buildDirectory.dir("werkzeugdaten/finder20").get().asFile.absolutePath),
        providers.gradleProperty("facts").orElse(providers.environmentVariable("TRYFOLIO_COMPANYFACTS")).map { file(it).absolutePath }.getOrElse(""),
        rootProject.file("app/src/main/assets/katalog.json").absolutePath,
        providers.gradleProperty("sec").map { file(it).absolutePath }.getOrElse(layout.buildDirectory.dir("werkzeugdaten").get().asFile.resolve("sec-insider.json").absolutePath),
        rootProject.file("app/src/main/assets/indizes/sp500_mitglieder.json").absolutePath,
    )
}

// The drawing surface of JCEF (JOGL) needs access to internal AWT packages under Java 17.
// If a package is missing on a system, such as sun.awt.windows outside Windows, Java only warns
val browserExports = listOf("sun.awt", "sun.java2d", "sun.awt.windows", "sun.awt.X11", "sun.lwawt", "sun.lwawt.macosx")
    .map { "--add-exports=java.desktop/$it=ALL-UNNAMED" }

compose.desktop {
    application {
        mainClass = "app.tryfolio.desktop.MainKt"
        // The package always gets the runtime of the toolchain (Java 17), not that of the Gradle invocation: from Java 19 on, regular
        // expressions no longer recognise word boundaries (\b) before umlauts, and the classification of German headlines would become less accurate.
        javaHome = javaToolchains.launcherFor(java.toolchain).get().metadata.installationPath.asFile.absolutePath
        // sun.awt.X11 opened (add-opens): only so that the app can set its window class under X11 and XWayland
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx1g", "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED") + browserExports
        nativeDistributions {
            // The MSI installer needs WiX, which the Compose plugin downloads itself. Locally it can be left out with -Ptryfolio.ohneMsi,
            // for testing the program build from createDistributable is enough
            val ohneMsi = providers.gradleProperty("tryfolio.ohneMsi").isPresent
            targetFormats(*listOfNotNull(TargetFormat.Msi.takeUnless { ohneMsi }, TargetFormat.Deb, TargetFormat.Dmg.takeIf { mitDmg }).toTypedArray())
            packageName = "Tryfolio"
            packageVersion = tryfolioVersion
            description = "Übungsdepot mit echten Kursen"
            vendor = "Tryfolio"
            copyright = "AGPL-3.0-or-later"
            licenseFile.set(rootProject.file("LICENSE"))
            // HTTPS with EC certificates, built-in web server for financial knowledge, DataStore/Okio. jdk.localedata for German
            // month names and numbers, without the module Java only knows English (Oct, 1,234.50)
            modules("java.instrument", "java.naming", "java.net.http", "jdk.crypto.ec", "jdk.httpserver", "jdk.unsupported", "java.management", "java.sql", "jdk.localedata")
            windows {
                menuGroup = "Tryfolio"
                upgradeUuid = "6b0c2f43-7a7e-4c39-9d65-2f5e8f1d9a21"
                perUserInstall = true
                dirChooser = true
                shortcut = true
                menu = true
                iconFile.set(project.file("icons/tryfolio.ico"))
            }
            macOS {
                // Mac: program to unpack, without installation and without a developer account signature
                bundleID = "app.tryfolio.desktop"
                appCategory = "public.app-category.finance"
                iconFile.set(project.file("icons/tryfolio.icns"))
                // Minimum version, name in the Dock, light and dark follow the system (the runtime's windows adopt it)
                minimumSystemVersion = "11.0"
                dockName = anzeigeName
                infoPlist {
                    extraKeysRawXml = "<key>NSRequiresAquaSystemAppearance</key><false/>"
                }
                if (mitDmg) dmgPackageVersion = macVersion
                // Signing and notarisation only with -Ptryfolio.mac.signieren. Identifiers and credentials come from the environment
                // of the run (TRYFOLIO_MAC_IDENTITY, TRYFOLIO_MAC_KEYCHAIN, TRYFOLIO_NOTAR_APPLE_ID, TRYFOLIO_NOTAR_PASSWORD,
                // TRYFOLIO_NOTAR_TEAM), never from a file of the project
                if (providers.gradleProperty("tryfolio.mac.signieren").isPresent) {
                    signing {
                        sign.set(true)
                        identity.set(providers.environmentVariable("TRYFOLIO_MAC_IDENTITY"))
                        keychain.set(providers.environmentVariable("TRYFOLIO_MAC_KEYCHAIN"))
                    }
                    notarization {
                        appleID.set(providers.environmentVariable("TRYFOLIO_NOTAR_APPLE_ID"))
                        password.set(providers.environmentVariable("TRYFOLIO_NOTAR_PASSWORD"))
                        teamID.set(providers.environmentVariable("TRYFOLIO_NOTAR_TEAM"))
                    }
                }
            }
            linux {
                packageName = "tryfolio"
                appCategory = "Office"
                menuGroup = "Office"
                shortcut = true
                iconFile.set(project.file("icons/tryfolio.png"))
            }
        }
    }
}

// Launcher on Linux: own .desktop file instead of jpackage's template (categories Office and Finance, window class
// for matching in the taskbar, keywords, German texts). jpackage empties its resource folder before the run and
// does not accept an own template there. So this step rewrites the finished deb (dpkg-deb, present on Linux anyway).
// If dpkg-deb is missing, the deb stays as it is.
tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>().configureEach {
    if (targetFormat == TargetFormat.Deb) {
        doLast {
            val ordner = layout.buildDirectory.dir("compose/binaries/main/deb").get().asFile
            val deb = ordner.listFiles { f -> f.name.endsWith(".deb") }?.firstOrNull() ?: return@doLast
            fun lauf(vararg a: String): Boolean = runCatching {
                ProcessBuilder(*a).redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor() == 0
            }.getOrDefault(false)
            val arbeit = temporaryDir.resolve("deb-umschreiben")
            arbeit.deleteRecursively()
            if (!lauf("dpkg-deb", "-R", deb.absolutePath, arbeit.absolutePath)) return@doLast
            val starter = arbeit.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".desktop") } ?: return@doLast
            val ersetzt = starter.readLines().filter { it.startsWith("Exec=") || it.startsWith("Icon=") }
            val zeilen = listOf(
                "[Desktop Entry]",
                "Name=$anzeigeName",
                "GenericName=Practice portfolio",
                "GenericName[de]=Übungsdepot",
                "Comment=Practice portfolio with real market prices",
                "Comment[de]=Übungsdepot mit echten Kursen",
            ) + ersetzt + listOf(
                "Terminal=false",
                "Type=Application",
                "Categories=Office;Finance;",
                "Keywords=portfolio;stocks;investing;depot;Aktien;Börse;",
                "StartupWMClass=$fensterKlasse",
            )
            starter.writeText(zeilen.joinToString("\n") + "\n", Charsets.UTF_8)
            val neu = File(arbeit.parentFile, deb.name)
            if (lauf("dpkg-deb", "--root-owner-group", "-b", arbeit.absolutePath, neu.absolutePath)) {
                neu.copyTo(deb, overwrite = true)
            }
            arbeit.deleteRecursively()
        }
    }
}

// Review „Haette man es sehen koennen?“ (could one have seen it?) (tool, not part of the app): computes from the raw series that
// tools/warnrueckblick/holen.py fetches the bundled file:
// gradlew :desktop:warnzeichenRueckblick -Pdaten=<folder> [-Pziel=<file>] [-Pketten=<ketten.json>]
tasks.register<JavaExec>("warnzeichenRueckblick") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.WarnzeichenRueckblickBauenKt")
    systemProperty("java.awt.headless", "true")
    maxHeapSize = "2g"
    args(
        providers.gradleProperty("daten").map { file(it).absolutePath }.getOrElse(""),
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(rootProject.file("app/src/main/assets/indikatoren/warnzeichen_rueckblick.json").absolutePath),
        providers.gradleProperty("ketten").map { file(it).absolutePath }.getOrElse(rootProject.file("tools/warnrueckblick/ketten.json").absolutePath),
    )
}

// Presidential cycle and seasonal patterns (tool, not part of the app): computes from the daily series that
// tools/warnrueckblick/holen.py fetches the bundled file: gradlew :desktop:kursmuster -Pdaten=<folder> [-Pziel=<file>]
// [-Phalbjahr=<file>]; the half-year rule is in assets/indikatoren/halbjahr.json
tasks.register<JavaExec>("kursmuster") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.KursmusterBauenKt")
    systemProperty("java.awt.headless", "true")
    args(
        providers.gradleProperty("daten").map { file(it).absolutePath }.getOrElse(""),
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(rootProject.file("app/src/main/assets/indikatoren/kursmuster.json").absolutePath),
        providers.gradleProperty("halbjahr").map { file(it).absolutePath }.getOrElse(rootProject.file("app/src/main/assets/indikatoren/halbjahr.json").absolutePath),
    )
}

// Stock market adages with verdict (tool, not part of the app): computes from the daily series of the S&P 500 that
// tools/warnrueckblick/holen.py fetches the bundled file: gradlew :desktop:weisheiten -Pdaten=<folder> [-Pziel=<file>]
tasks.register<JavaExec>("weisheiten") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.WeisheitenBauenKt")
    systemProperty("java.awt.headless", "true")
    maxHeapSize = "2g"
    args(
        providers.gradleProperty("daten").map { file(it).absolutePath }.getOrElse(""),
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(rootProject.file("app/src/main/assets/indikatoren/weisheiten.json").absolutePath),
    )
}

// Look-back for bottom signals and bubble detector (tool, not part of the app): computes from the raw series that
// tools/warnrueckblick/holen.py fetches the bundled file:
// gradlew :desktop:zeichenRueckblick -Pdaten=<folder> [-Pziel=<file>] [-Pbericht=<file>]
tasks.register<JavaExec>("zeichenRueckblick") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.tryfolio.werkzeuge.ZeichenRueckblickBauenKt")
    systemProperty("java.awt.headless", "true")
    maxHeapSize = "2g"
    args(
        providers.gradleProperty("daten").map { file(it).absolutePath }.getOrElse(""),
        providers.gradleProperty("ziel").map { file(it).absolutePath }.getOrElse(rootProject.file("app/src/main/assets/indikatoren/zeichen_rueckblick.json").absolutePath),
        providers.gradleProperty("bericht").map { file(it).absolutePath }.getOrElse(""),
    )
}
