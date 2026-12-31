package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

// New versions of the app: once a day the app asks GitHub for the latest published
// version and reports every newer one exactly once. This is the only fetch of the installed app from GitHub (OhneGithub blocks
// every other one). The request carries only the app's public identifier, nothing about the
// person; the link leads to the page of the version with all packages.
object Aktualisierung {
    // Version of this app. Must match versionName in app/build.gradle.kts (Fassung39Test checks this).
    const val FASSUNG = "0.90"

    // Day on which this version was built (YYYY-MM-DD); to be changed together with FASSUNG (Fassung39Test checks the format).
    const val BAUDATUM = "2026-12-03"

    // After this many months without a newer version the app reports its age once.
    val ALTER_STUFEN = listOf(12, 24)

    // Full months between the build date and now; 0 with an unreadable date or a changed clock.
    fun ageMonthsSince(jetzt: Long, baudatum: String = BAUDATUM): Int {
        val b = baudatum.split('-').map { it.toIntOrNull() ?: return 0 }
        if (b.size != 3) return 0
        val h = java.time.LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L))
        val m = (h.year - b[0]) * 12 + (h.monthValue - b[1]) - if (h.dayOfMonth < b[2]) 1 else 0
        return m.coerceAtLeast(0)
    }

    // Stage reached (12 or 24), 0 below that.
    fun ageLevel(monate: Int): Int = ALTER_STUFEN.lastOrNull { monate >= it } ?: 0

    // Latest version of the repo via its fixed number on GitHub (stays the same even if renamed).
    const val QUELLE = "https://api.github.com/repositories/1481010267/releases/latest"

    const val ABSTAND_MS = 24 * 60 * 60_000L

    // After an error (no network) try again at the latest this soon.
    const val WIEDERHOLUNG_MS = 60 * 60_000L

    data class Neu(val fassung: String, val link: String)

    // GitHub's answer (releases/latest): version without „v“ and page of the version; drafts and pre-releases excluded.
    fun readFrom(text: String): Neu? = runCatching {
        val o = Json.parseToJsonElement(text) as? JsonObject ?: return null
        if (o["draft"]?.jsonPrimitive?.booleanOrNull == true || o["prerelease"]?.jsonPrimitive?.booleanOrNull == true) return null
        val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().removePrefix("v").removePrefix("V")
        val link = o["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (numbersIn(tag).isEmpty() || !link.startsWith("https://github.com/")) return null
        Neu(tag, link)
    }.getOrNull()

    // Numbers of a version: „3.10.1“ to 3, 10, 1; suffixes such as „-beta“ do not count.
    private fun numbersIn(f: String): List<Int> =
        f.substringBefore('-').split('.').map { it.toIntOrNull() ?: return emptyList() }

    // Missing parts count as 0, „3.9“ and „3.9.0“ are equal.
    fun isNewerVersion(a: String, b: String): Boolean {
        val x = numbersIn(a)
        val y = numbersIn(b)
        if (x.isEmpty() || y.isEmpty()) return false
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    // geprueft is the last attempt, ok whether it got an answer.
    fun dueOnes(jetzt: Long, geprueft: Long, ok: Boolean): Boolean {
        if (geprueft <= 0L || jetzt < geprueft) return true
        return jetzt - geprueft >= if (ok) ABSTAND_MS else WIEDERHOLUNG_MS
    }

    // Result of a query: newer version (empty if none) and whether it still has to be reported.
    data class Ergebnis(val fassung: String, val link: String, val melden: Boolean)

    fun evaluate(neu: Neu?, aktuell: String, gemeldet: String, hinweis: Boolean): Ergebnis {
        if (neu == null || !isNewerVersion(neu.fassung, aktuell)) return Ergebnis("", "", false)
        return Ergebnis(neu.fassung, neu.link, hinweis && neu.fassung != gemeldet)
    }

    // GitHub's answer; neu is null if it contained no version (e.g. 404).
    data class Abfrage(val neu: Neu?)

    // Query the latest version; null without an answer (no network).
    suspend fun queryLatestVersion(api: MarketApi): Abfrage? {
        // A signed source bundle can replace the address if the repo moves
        val a = api.buildRequest(Quellen.link("releasesApi", QUELLE), mapOf("Accept" to "application/vnd.github+json"), max = 200_000)
        if (a.code == 0) return null
        return Abfrage(if (a.ok) readFrom(a.text.orEmpty()) else null)
    }
}
