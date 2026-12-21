import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.time.Duration

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// MSI verlangt drei Zahlen. Muss zu versionName in app/build.gradle.kts passen.
val tryfolioVersion = "0.90.0"

// Anzeigename in Startmenue und Fensterleiste. Der Klassenname des Fensters (StartupWMClass) ist derselbe ohne Leerzeichen
// und muss zu DesktopIntegration.linuxFensterklasse (desktop/Main.kt) passen.
val anzeigeName = "Tryfolio"
val fensterKlasse = anzeigeName.replace(" ", "")

// DMG nur auf dem Mac baubar: -Ptryfolio.dmg. Compose und jpackage verlangen dort eine erste Zahl ueber 0, deshalb wird
// aus 0.90.0 fuer das DMG 1.90.0 (nur Anzeige in Finder und Info.plist).
val mitDmg = providers.gradleProperty("tryfolio.dmg").isPresent
val macVersion = tryfolioVersion.split(".").let { t -> if (t[0] == "0") "1.${t[1]}.${t.getOrElse(2) { "0" }}" else tryfolioVersion }

// Der gemeinsame Code liegt im Android-Modul unter app/src/main/java.
// Was nur auf Android laeuft, liegt in app/src/android/java. Die gleichnamigen Desktop-Gegenstuecke
// liegen hier in src/main/kotlin (Paket app.tryfolio.plattform).
kotlin {
    jvmToolchain(17)
    sourceSets["main"].kotlin.srcDirs("../app/src/main/java", "src/main/kotlin")
    sourceSets["test"].kotlin.srcDirs("../app/src/test/java", "src/test/kotlin")
}

sourceSets {
    // assets der App (Katalog, Finanzwissen) liegen im Klassenpfad an der Wurzel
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
    // Parquet mit ZSTD-Kompression im Import von Optionsketten: reiner Java-Entpacker (Apache 2.0)
    implementation("io.airlift:aircompressor:2.0.3")
    // Eingebettetes Chromium fuer MarketWatch-Artikel und das Finanzwissen. Die nativen Teile laedt die App bei Bedarf
    implementation("me.friwi:jcefmaven:152.0.6")

    testImplementation("junit:junit:4.13.2")
    @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
    testImplementation(compose.uiTest)
}

// Abhaengigkeiten der Laufzeit festgeschrieben (desktop/gradle.lockfile). Erneuern nach einer Aenderung:
// ./gradlew :desktop:dependencies --write-locks. Die nativen Teile von Compose und Skiko sind je Betriebssystem andere
// Bausteine (Windows, Linux, macOS) und daher ausgenommen; ihre Version folgt Compose.
configurations.matching { it.name == "runtimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}
dependencyLocking {
    ignoredDependencies.add("org.jetbrains.compose.desktop:desktop-jvm-*")
    ignoredDependencies.add("org.jetbrains.skiko:skiko-awt-runtime-*")
}

tasks.test {
    // Bildschirmtests rendern ohne Fenster, Daten nur im Testordner
    // Gesundheitscheck der Datenquellen nur mit -Dtryfolio.live=true (Fassung592QuellenLiveTest)
    (System.getProperty("tryfolio.live") ?: providers.gradleProperty("tryfolio.live").orNull)?.let { systemProperty("tryfolio.live", it) }
    systemProperty("java.awt.headless", "true")
    systemProperty("tryfolio.browser", "aus")
    // Die Rundgaenge dauern laenger als die Vorgabe von einer Minute je Test
    systemProperty("kotlinx.coroutines.test.default_timeout", "30m")
    systemProperty("tryfolio.daten", layout.buildDirectory.dir("testdaten").get().asFile.absolutePath)
    systemProperty("tryfolio.bilder", layout.buildDirectory.dir("testbilder").get().asFile.absolutePath)
    maxHeapSize = "2g"
    // Kleinerer Heap fuer den Import grosser Dateien (-Ptryfolio.testheap=384m), als Beweis, dass die Datei nur gestreamt wird
    providers.gradleProperty("tryfolio.testheap").orNull?.let { maxHeapSize = it }
    jvmArgs("--add-exports=java.desktop/sun.awt=ALL-UNNAMED", "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED", "--add-exports=java.desktop/sun.awt.windows=ALL-UNNAMED")
    // Haertetest der Kongress-Meldungen nur mit -Pkongress.ordner=<Ordner mit PDFs>
    providers.gradleProperty("kongress.ordner").orNull?.let { systemProperty("kongress.ordner", it) }
    // Bilder fuer die README nur mit -Ptryfolio.readme=alle oder mit einzelnen Motiven (-Ptryfolio.readme=behoerden,news)
    providers.gradleProperty("tryfolio.readme").orNull?.let { systemProperty("tryfolio.readme", it) }
    // Ohne die Oberflaechen-Rundgaenge: auf den Windows-Rechnern von GitHub ohne Grafikkarte braucht ein Rundgang ueber
    // 40 Minuten. Die Rundgaenge laufen auf Linux und Mac
    if (providers.gradleProperty("tryfolio.ohneRundgang").isPresent) filter { excludeTestsMatching("*OberflaecheTest") }
    // Auf GitHub jeden Test mit Namen ins Protokoll, damit ein haengender Test zu sehen ist. Nach 30 Minuten
    // bricht Gradle ab, statt stundenlang zu warten
    if (System.getenv("GITHUB_ACTIONS") == "true") {
        testLogging {
            events("started", "failed", "skipped")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
        timeout.set(Duration.ofMinutes(30))
    }
}

// Mitgelieferter Stand der Insidergeschaefte eines Landes (Werkzeug, nicht Teil der App):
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

// Rueckblick auf die Tendenz unter „Im Preis?“ (Werkzeug, nicht Teil der App), Rohdaten unter build/werkzeugdaten:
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

// Rueckblick-Test des Aktienfinders (Werkzeug, nicht Teil der App), schreibt nur Kennzahlen:
// gradlew :desktop:finderRueckblick [-Pfacts=<companyfacts.zip>] [-Pbericht=<Datei fuer Tabellen>] [-Puniversum=ndx100] [-Psec=<Form-4-Arbeitsdatei>]
// Mit -Puniversum=ndx100 gegen die Mitglieder des Nasdaq-100 (indizes/ndx100_mitglieder.json), Ziel finder_rueckblick_ndx100.json.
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

// Rueckblick Top 20 je Monat (Werkzeug, nicht Teil der App): Top 20 je Monatsende seit 2012 und ihre Gesamtrendite bis heute,
// schreibt assets/indikatoren/finder_top20.json (alte Stichtage bleiben eingefroren, neue kommen dazu):
// gradlew :desktop:finderTop20 [-Pcache=<Ordner>] [-Pfacts=<companyfacts.zip>]
// Zwischenspeicher: -Pcache, sonst Umgebungsvariable TRYFOLIO_FINDER20_CACHE, sonst build/werkzeugdaten/finder20.
// Abschluesse: -Pfacts, sonst Umgebungsvariable TRYFOLIO_COMPANYFACTS, sonst nur aus dem Zwischenspeicher.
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

// Die Zeichenflaeche von JCEF (JOGL) braucht unter Java 17 Zugriff auf interne AWT-Pakete.
// Fehlt ein Paket auf einem System, etwa sun.awt.windows ausserhalb von Windows, warnt Java nur
val browserExports = listOf("sun.awt", "sun.java2d", "sun.awt.windows", "sun.awt.X11", "sun.lwawt", "sun.lwawt.macosx")
    .map { "--add-exports=java.desktop/$it=ALL-UNNAMED" }

compose.desktop {
    application {
        mainClass = "app.tryfolio.desktop.MainKt"
        // Das Paket bekommt immer die Laufzeit der Toolchain (Java 17), nicht die des Gradle-Aufrufs: Ab Java 19 erkennen regulaere
        // Ausdruecke Wortgrenzen (\b) vor Umlauten nicht mehr, und die Einordnung deutscher Schlagzeilen wuerde ungenauer.
        javaHome = javaToolchains.launcherFor(java.toolchain).get().metadata.installationPath.asFile.absolutePath
        // sun.awt.X11 offen (add-opens): nur damit die App ihre Fensterklasse unter X11 und XWayland setzen kann
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx1g", "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED") + browserExports
        nativeDistributions {
            // Der MSI-Installer braucht WiX, das das Compose-Plugin selbst laedt. Lokal laesst er sich mit -Ptryfolio.ohneMsi
            // weglassen, zum Pruefen reicht die Programmfassung aus createDistributable
            val ohneMsi = providers.gradleProperty("tryfolio.ohneMsi").isPresent
            targetFormats(*listOfNotNull(TargetFormat.Msi.takeUnless { ohneMsi }, TargetFormat.Deb, TargetFormat.Dmg.takeIf { mitDmg }).toTypedArray())
            packageName = "Tryfolio"
            packageVersion = tryfolioVersion
            description = "Übungsdepot mit echten Kursen"
            vendor = "Tryfolio"
            copyright = "AGPL-3.0-or-later"
            licenseFile.set(rootProject.file("LICENSE"))
            // HTTPS mit EC-Zertifikaten, eingebauter Webserver fuer Finanzwissen, DataStore/Okio. jdk.localedata fuer deutsche
            // Monatsnamen und Zahlen, ohne das Modul kennt Java nur Englisch (Oct, 1,234.50)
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
                // Mac: Programm zum Entpacken, ohne Installation und ohne Signatur eines Entwicklerkontos
                bundleID = "app.tryfolio.desktop"
                appCategory = "public.app-category.finance"
                iconFile.set(project.file("icons/tryfolio.icns"))
                // Mindestversion, Name im Dock, Hell und Dunkel folgt dem System (die Fenster der Laufzeit uebernehmen es)
                minimumSystemVersion = "11.0"
                dockName = anzeigeName
                infoPlist {
                    extraKeysRawXml = "<key>NSRequiresAquaSystemAppearance</key><false/>"
                }
                if (mitDmg) dmgPackageVersion = macVersion
                // Signatur und Notarisierung nur mit -Ptryfolio.mac.signieren. Kennungen und Zugang kommen aus der Umgebung
                // des Laufs (TRYFOLIO_MAC_IDENTITY, TRYFOLIO_MAC_KEYCHAIN, TRYFOLIO_NOTAR_APPLE_ID, TRYFOLIO_NOTAR_PASSWORD,
                // TRYFOLIO_NOTAR_TEAM), nie aus einer Datei des Projekts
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

// Starter unter Linux: eigene .desktop-Datei statt der Vorlage von jpackage (Kategorien Office und Finance, Fensterklasse
// fuer die Zuordnung in der Taskleiste, Stichworte, deutsche Texte). jpackage leert seinen Ressourcenordner vor dem Lauf und
// nimmt dort keine eigene Vorlage an. Deshalb schreibt dieser Schritt das fertige deb um (dpkg-deb, auf Linux ohnehin da).
// Fehlt dpkg-deb, bleibt das deb wie es ist.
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

// Rueckblick „Haette man es sehen koennen?“ (Werkzeug, nicht Teil der App): rechnet aus den Rohreihen, die
// tools/warnrueckblick/holen.py holt, die mitgelieferte Datei:
// gradlew :desktop:warnzeichenRueckblick -Pdaten=<Ordner> [-Pziel=<Datei>] [-Pketten=<ketten.json>]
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

// Praesidentschaftszyklus und Saisonmuster (Werkzeug, nicht Teil der App): rechnet aus den Tagesreihen, die
// tools/warnrueckblick/holen.py holt, die mitgelieferte Datei: gradlew :desktop:kursmuster -Pdaten=<Ordner> [-Pziel=<Datei>]
// [-Phalbjahr=<Datei>]; die Halbjahresregel steht in assets/indikatoren/halbjahr.json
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

// Boersenweisheiten mit Urteil (Werkzeug, nicht Teil der App): rechnet aus der Tagesreihe des S&P 500, die
// tools/warnrueckblick/holen.py holt, die mitgelieferte Datei: gradlew :desktop:weisheiten -Pdaten=<Ordner> [-Pziel=<Datei>]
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

// Rueckblick fuer Bodenzeichen und Blasen-Detektor (Werkzeug, nicht Teil der App): rechnet aus den Rohreihen, die
// tools/warnrueckblick/holen.py holt, die mitgelieferte Datei:
// gradlew :desktop:zeichenRueckblick -Pdaten=<Ordner> [-Pziel=<Datei>] [-Pbericht=<Datei>]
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
