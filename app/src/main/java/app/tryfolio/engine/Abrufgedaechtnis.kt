package app.tryfolio.engine

import app.tryfolio.data.CompanyInfo

// Rules for rejected fetches (429, 403, 5xx, error page instead of data). A rejection is never an empty result:
// what exists stays visible, the source is not asked again until a point in time, after that again. The block per
// key (source, host, address, security) is stored as text on the device and survives a restart of the app.
object Abrufgedaechtnis {
    const val MINUTE = 60_000L

    // Waiting time per consecutive rejection without Retry-After: 5 minutes, 30 minutes, 2 hours, 12 hours
    val STAFFEL = longArrayOf(5 * MINUTE, 30 * MINUTE, 120 * MINUTE, 720 * MINUTE)
    const val HOECHSTENS_MS = 720 * MINUTE

    // An expired block remembers its level for one more day, after that the sequence starts from the beginning
    const val VERGESSEN_MS = 24 * 60 * MINUTE
    const val MAX_EINTRAEGE = 300

    // 403 rises only up to the second level: for sources with a key, a wrong key may be behind it
    private const val STUFEN_403 = 2

    data class Sperre(val bis: Long, val stufe: Int)

    // Access for readers that want to store their pause (the device provides the store, tests a dummy)
    interface Dienst {
        // Point in time until which nothing is asked; 0 without a block
        fun blockedUntil(schluessel: String): Long
        // Records a rejection and returns the end of the block
        fun rejectionOf(schluessel: String, code: Int, retryAfter: String? = null, mindestMs: Long = 0L): Long
        fun markSuccess(schluessel: String)
    }

    // Does the server reject? 0 (no connection) does not count here: without a network the source is not to blame.
    fun isRejected(code: Int): Boolean = code == 429 || code == 403 || code == 408 || code in 500..599

    // Retry-After in seconds; a date or something unreadable counts as not stated. Between one second and twelve hours.
    fun retryAfterMs(kopf: String?): Long? {
        val s = kopf?.trim()?.toLongOrNull()?.takeIf { it >= 0 } ?: return null
        return (s * 1000L).coerceIn(1_000L, HOECHSTENS_MS)
    }

    fun backoffMs(stufe: Int): Long = STAFFEL[(stufe - 1).coerceIn(0, STAFFEL.size - 1)]

    // A response with status 200 that is an error page instead of data (block page, maintenance page, login)
    fun isHtmlInsteadOfData(text: String?): Boolean {
        if (text == null) return false
        val kopf = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').take(400).lowercase()
        return kopf.startsWith("<!doctype html") || kopf.startsWith("<html") || (kopf.startsWith("<") && "<html" in kopf)
    }

    // Description and master data: a new fetch replaces existing data only with something better. Without a find (missing), an
    // earlier hit stays; missing fields of a new hit come from the earlier one.
    fun keepCompanyInfo(neu: CompanyInfo, alt: CompanyInfo?): CompanyInfo {
        if (alt == null || alt.missing) return neu
        if (neu.missing) return alt.copy(fetchedAt = neu.fetchedAt)
        return neu.copy(
            isin = neu.isin.ifBlank { alt.isin },
            logoUrl = neu.logoUrl.ifBlank { alt.logoUrl },
            website = neu.website.ifBlank { alt.website },
            descriptionDe = neu.descriptionDe.ifBlank { alt.descriptionDe },
            descriptionEn = neu.descriptionEn.ifBlank { alt.descriptionEn },
            articleDe = neu.articleDe.ifBlank { alt.articleDe },
            articleEn = neu.articleEn.ifBlank { alt.articleEn },
            standDe = if (neu.descriptionDe.isNotBlank()) neu.standDe else alt.standDe,
            standEn = if (neu.descriptionEn.isNotBlank()) neu.standEn else alt.standEn,
        )
    }

    // Blocks per key. All points in time come from the caller (controllable in tests).
    class Speicher(private val maxEintraege: Int = MAX_EINTRAEGE) {
        private val karte = LinkedHashMap<String, Sperre>()

        private fun keyOf(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

        @Synchronized
        fun blockEntry(schluessel: String): Sperre? = karte[keyOf(schluessel)]

        // End of the block, 0 if none applies
        @Synchronized
        fun untilFor(schluessel: String, jetzt: Long): Long = karte[keyOf(schluessel)]?.bis?.takeIf { it > jetzt } ?: 0L

        @Synchronized
        fun isBlocked(schluessel: String, jetzt: Long): Boolean = untilFor(schluessel, jetzt) > jetzt

        // A rejection: next level, waiting time from Retry-After or the sequence (at least mindestMs). During a
        // running block nothing changes (a second fetch by another path does not raise the level).
        @Synchronized
        fun rejectionOf(schluessel: String, code: Int, retryAfter: String?, jetzt: Long, mindestMs: Long = 0L): Sperre {
            val k = keyOf(schluessel)
            val alt = karte[k]?.takeIf { jetzt - it.bis < VERGESSEN_MS }
            if (alt != null && alt.bis > jetzt) return alt
            val obergrenze = if (code == 403) STUFEN_403 else STAFFEL.size
            val stufe = maxOf(minOf((alt?.stufe ?: 0) + 1, obergrenze), alt?.stufe ?: 0)
            val ms = (retryAfterMs(retryAfter) ?: maxOf(backoffMs(stufe), mindestMs)).coerceAtMost(HOECHSTENS_MS)
            val neu = Sperre(jetzt + ms, stufe)
            karte.remove(k)
            karte[k] = neu
            trimDown(jetzt)
            return neu
        }

        // A fetch arrived: block and level are dropped. true if there was an entry.
        @Synchronized
        fun markSuccess(schluessel: String): Boolean = karte.remove(keyOf(schluessel)) != null

        @Synchronized
        fun resetState() = karte.clear()

        @Synchronized
        fun countOf(): Int = karte.size

        // Removes all blocks whose key matches; number of removed ones
        @Synchronized
        fun removeEntry(passt: (String) -> Boolean): Int {
            val weg = karte.keys.filter(passt)
            weg.forEach { karte.remove(it) }
            return weg.size
        }

        // Remove expired and forgotten entries, then the oldest ones until the limit is met
        private fun trimDown(jetzt: Long) {
            karte.entries.removeAll { jetzt - it.value.bis >= VERGESSEN_MS }
            if (karte.size <= maxEintraege) return
            val nachAlter = karte.entries.sortedBy { it.value.bis }.map { it.key }
            var i = 0
            while (karte.size > maxEintraege && i < nachAlter.size) karte.remove(nachAlter[i++])
        }

        // One line per entry: key, end of the block, level, separated by tabs
        @Synchronized
        fun text(jetzt: Long): String {
            trimDown(jetzt)
            return karte.entries.joinToString("\n") { "${it.key}\t${it.value.bis}\t${it.value.stufe}" }
        }

        // Reads a stored text and adds it to the stock; damaged lines and forgotten entries are dropped.
        // What exists (more recent block) takes precedence.
        @Synchronized
        fun loadFrom(text: String?, jetzt: Long) {
            if (text.isNullOrEmpty()) return
            for (zeile in text.split('\n')) {
                val t = zeile.split('\t')
                if (t.size != 3 || t[0].isBlank()) continue
                val bis = t[1].toLongOrNull() ?: continue
                val stufe = t[2].toIntOrNull()?.coerceIn(1, STAFFEL.size) ?: continue
                if (jetzt - bis >= VERGESSEN_MS) continue
                val da = karte[t[0]]
                if (da == null || da.bis < bis) karte[t[0]] = Sperre(bis, stufe)
            }
            trimDown(jetzt)
        }
    }
}
