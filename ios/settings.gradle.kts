// Separate Gradle build for iPhone and iPad, apart from the build of the Android and desktop app in the main folder.
// It has its own versions of Kotlin and Compose Multiplatform (iOS is stable only from Compose 1.8) and compiles
// the same shared code from app/src/main/java. Android and desktop thus remain untouched.
// Invocation from the main folder: ./gradlew -p ios <task>
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}
rootProject.name = "TryfolioIos"
