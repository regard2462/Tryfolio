package app.tryfolio.ui

import java.io.File

// Persistent cache of the downloaded logo bytes (since 0.84), so logos appear while scrolling, when changing pages and
// after a restart without network. One file per image address in the app data folder:
// - Layout: 8 bytes storage time (ms), then the bytes of the image. The file's modification time is the last access.
// - Upper limit maxBytes: if exceeded, the least recently used logo is dropped first.
// - Expiry after ablaufMs: older entries count as not present. After nachpruefungMs an entry is still shown,
//   but fetched anew in the background (rarely).
// - Failures (address permanently delivers nothing, for example 404) are not requested again for fehlerSperreMs.
// All without network and with an injectable clock, so the logic stays testable.
class LogoPlatte(
    private val ordner: File,
    val maxBytes: Long = 100L * 1024 * 1024,
    val ablaufMs: Long = 42L * TAG,
    val nachpruefungMs: Long = 14L * TAG,
    val fehlerSperreMs: Long = 6L * 3_600_000L,
    private val uhr: () -> Long = { System.currentTimeMillis() },
) {
    class Treffer(val bytes: ByteArray, val nachpruefen: Boolean)

    private var summe = -1L
    private val lock = Any()

    private fun fileOf(url: String) = File(ordner, identifierOf(url) + ".l")
    private fun failureFile(url: String) = File(ordner, identifierOf(url) + ".f")

    private fun timeOf(b: ByteArray): Long {
        var t = 0L
        for (i in 0 until 8) t = (t shl 8) or (b[i].toLong() and 0xFF)
        return t
    }

    private fun timeToBytes(t: Long) = ByteArray(8) { i -> (t shr (56 - 8 * i)).toByte() }

    // Total size of the logo files, read once and then kept up to date
    private fun sizeFor(): Long {
        if (summe < 0) summe = ordner.listFiles()?.filter { it.name.endsWith(".l") }?.sumOf { it.length() } ?: 0L
        return summe
    }

    fun fetchOrGet(url: String): Treffer? = synchronized(lock) {
        val d = fileOf(url)
        if (!d.exists()) return null
        val b = runCatching { d.readBytes() }.getOrNull()
        if (b == null || b.size <= 8) { removeEntry(d); return null }
        val alter = uhr() - timeOf(b)
        if (alter > ablaufMs) { removeEntry(d); return null }
        runCatching { d.setLastModified(uhr()) }
        Treffer(b.copyOfRange(8, b.size), alter > nachpruefungMs)
    }

    fun persist(url: String, bytes: ByteArray) = synchronized(lock) {
        if (bytes.isEmpty() || bytes.size > MAX_EINZEL) return
        ordner.mkdirs()
        val d = fileOf(url)
        val alt = if (d.exists()) d.length() else 0L
        val vorher = sizeFor()
        val tmp = File(ordner, d.name + ".tmp")
        val ok = runCatching { tmp.writeBytes(timeToBytes(uhr()) + bytes); tmp.renameTo(d) }.getOrDefault(false)
        if (!ok) { runCatching { tmp.delete() }; return }
        runCatching { d.setLastModified(uhr()) }
        failureFile(url).let { if (it.exists()) it.delete() }
        summe = vorher - alt + d.length()
        trimDown()
    }

    // The address has delivered a clear no: do not ask again for a while
    fun noteFailure(url: String) = synchronized(lock) {
        ordner.mkdirs()
        runCatching { failureFile(url).writeBytes(timeToBytes(uhr())) }
        Unit
    }

    fun isBlocked(url: String): Boolean = synchronized(lock) {
        val f = failureFile(url)
        if (!f.exists()) return false
        val b = runCatching { f.readBytes() }.getOrNull()
        if (b == null || b.size < 8 || uhr() - timeOf(b) >= fehlerSperreMs) { f.delete(); return false }
        true
    }

    // At launch: remove entries unused for a long time (longer than the expiry) and expired locks, then trim to the
    // upper limit. The exact expiry by storage time is checked on reading.
    fun cleanUp() = synchronized(lock) {
        val jetzt = uhr()
        ordner.listFiles()?.forEach { f ->
            when {
                f.name.endsWith(".tmp") -> f.delete()
                f.name.endsWith(".l") -> if (jetzt - f.lastModified() > ablaufMs) f.delete()
                f.name.endsWith(".f") -> {
                    val b = runCatching { f.readBytes() }.getOrNull()
                    if (b == null || b.size < 8 || jetzt - timeOf(b) >= fehlerSperreMs) f.delete()
                }
            }
        }
        summe = -1L
        trimDown()
    }

    fun sizeBytes(): Long = synchronized(lock) { sizeFor() }

    private fun removeEntry(d: File) {
        val l = if (d.exists()) d.length() else 0L
        d.delete()
        if (summe >= 0) summe = (summe - l).coerceAtLeast(0L)
    }

    private fun trimDown() {
        if (sizeFor() <= maxBytes) return
        val dateien = ordner.listFiles()?.filter { it.name.endsWith(".l") }?.sortedBy { it.lastModified() }.orEmpty()
        for (f in dateien) {
            if (summe <= maxBytes) break
            removeEntry(f)
        }
    }

    companion object {
        const val TAG = 86_400_000L
        // A logo is small; anything over 2 MB is not a logo and stays out
        const val MAX_EINZEL = 2 * 1024 * 1024

        // File name from the address: two different 64-bit checksums (FNV-1a), so two addresses never share the same file
        fun identifierOf(url: String): String {
            var a = -0x340d631b7bdddcdbL
            var b = 0x2545F4914F6CDD1DL
            for (c in url.encodeToByteArray()) {
                a = (a xor (c.toLong() and 0xFF)) * 0x100000001b3L
                b = (b xor (c.toLong() and 0xFF)) * 0x100000001b3L + 0x9E3779B97F4A7C15uL.toLong()
            }
            return a.toULong().toString(16).padStart(16, '0') + b.toULong().toString(16).padStart(16, '0')
        }
    }
}

// The app's cache, set at launch (AppState) with the app data folder (store.ordner).
object LogoAblage {
    @Volatile var platte: LogoPlatte? = null

    // Afterwards call platte?.cleanUp() in the background (reads the folder)
    fun setUp(appOrdner: File) {
        platte = LogoPlatte(File(appOrdner, "logos"))
    }
}
