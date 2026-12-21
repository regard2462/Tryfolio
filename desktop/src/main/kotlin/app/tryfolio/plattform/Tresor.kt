package app.tryfolio.plattform

import app.tryfolio.data.TresorLesen
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// Secrets such as saved keys: AES-GCM with a random key. The entry name is bound to the
// ciphertext as AAD. On Windows the key lies next to the data protected only with DPAPI (user scope), a
// program running under the same user can still decrypt it. On Linux and macOS it is a file that only the
// own user may read (a system keyring is not reachable without an additional dependency). This protects
// against others reading the settings and against backup copies without the key file.
object Tresor {
    val verfuegbar: Boolean = true

    val schutz: String get() = if (schluesselSchutz != null) "dpapi" else "datei"

    private val ordner: File get() = File(Plattform.daten, "tresor").apply { mkdirs(); restrictToOwner(this) }
    private val random = SecureRandom()

    // Protects the 32 bytes of the key for storage on disk (Windows: DPAPI).
    internal interface Schluesselschutz {
        fun protect(klar: ByteArray): ByteArray
        fun openResource(geschuetzt: ByteArray): ByteArray
    }

    internal var schluesselSchutz: Schluesselschutz? =
        if (System.getProperty("os.name").orEmpty().startsWith("Windows")) DpapiPowerShell else null

    // The key is loaded once per process and folder (one PowerShell call costs about a second).
    private var schluesselCache: Pair<String, SecretKeySpec>? = null

    // For tests: clear the cache and replace the protection.
    @Synchronized
    internal fun resetState(schutz: Schluesselschutz?) {
        schluesselSchutz = schutz
        schluesselCache = null
    }

    private fun restrictToOwner(f: File) {
        runCatching {
            val rechte = if (f.isDirectory) setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
            else setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
            Files.setPosixFilePermissions(f.toPath(), rechte)
        }.onFailure {
            // Windows: only the owner
            f.setReadable(false, false); f.setReadable(true, true)
            f.setWritable(false, false); f.setWritable(true, true)
        }
    }

    // A new key is created only if there are no encrypted entries yet; otherwise everything existing would be
    // unreadable. With a missing or damaged key file and existing entries there is an error.
    // A plaintext key file from older versions is stored protected on Windows at the first access and
    // deleted only afterwards; if the protection fails, it stays unchanged.
    @Synchronized
    private fun keyOf(): SecretKeySpec {
        val dir = ordner
        schluesselCache?.let { if (it.first == dir.absolutePath) return it.second }
        val klarDatei = File(dir, "schluessel")
        val geschuetztDatei = File(dir, "schluessel.dpapi")
        val schutz = schluesselSchutz
        var bytes: ByteArray? = null
        if (schutz != null && geschuetztDatei.exists()) {
            bytes = schutz.openResource(SichereDatei(geschuetztDatei).readFrom())
            check(bytes.size == 32) { "key file damaged" }
        } else if (klarDatei.exists() && klarDatei.length() == 32L) {
            bytes = klarDatei.readBytes()
            if (schutz != null) {
                val klar: ByteArray = bytes
                runCatching {
                    SichereDatei(geschuetztDatei).writeOut(schutz.protect(klar))
                    restrictToOwner(geschuetztDatei)
                    check(schutz.openResource(SichereDatei(geschuetztDatei).readFrom()).contentEquals(klar)) { "protect check failed" }
                    klarDatei.delete()
                }.onFailure { geschuetztDatei.delete() }
            }
        }
        if (bytes == null) {
            check(dir.listFiles { x -> x.name.endsWith(".bin") }.isNullOrEmpty()) { "key file missing or damaged, encrypted entries exist" }
            val neu = ByteArray(32).also { random.nextBytes(it) }
            bytes = neu
            val geschuetzt = schutz?.let { runCatching { it.protect(neu) }.getOrNull() }
            if (geschuetzt != null) {
                SichereDatei(geschuetztDatei).writeOut(geschuetzt)
                restrictToOwner(geschuetztDatei)
            } else {
                SichereDatei(klarDatei).writeOut(neu)
                restrictToOwner(klarDatei)
            }
        }
        return SecretKeySpec(bytes, "AES").also { schluesselCache = dir.absolutePath to it }
    }

    private fun fileOf(name: String) = File(ordner, name.filter { it.isLetterOrDigit() || it == '_' || it == '-' } + ".bin")

    // Structure of a file: 12 bytes of initialisation value, ciphertext with checksum.
    internal fun encrypt(schluessel: SecretKeySpec, name: String, wert: String): ByteArray {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, schluessel, GCMParameterSpec(128, iv))
        c.updateAAD(name.toByteArray(Charsets.UTF_8))
        return iv + c.doFinal(wert.toByteArray(Charsets.UTF_8))
    }

    // Second part of the result: true for an old entry without AAD.
    internal fun decrypt(schluessel: SecretKeySpec, name: String, b: ByteArray): Pair<String, Boolean> {
        fun attemptParse(aad: ByteArray?): String {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, schluessel, GCMParameterSpec(128, b.copyOfRange(0, 12)))
            if (aad != null) c.updateAAD(aad)
            return c.doFinal(b.copyOfRange(12, b.size)).toString(Charsets.UTF_8)
        }
        return try {
            attemptParse(name.toByteArray(Charsets.UTF_8)) to false
        } catch (e: AEADBadTagException) {
            attemptParse(null) to true
        }
    }

    @Synchronized
    fun readFrom(name: String): TresorLesen = runCatching {
        val f = fileOf(name)
        if (!f.exists()) return TresorLesen.Leer
        val (wert, ohneAad) = decrypt(keyOf(), name, SichereDatei(f).readFrom())
        // Old entry without AAD: rewrite with AAD immediately; if that fails, the old file stays readable
        if (ohneAad) runCatching {
            SichereDatei(f).writeOut(encrypt(keyOf(), name, wert))
            restrictToOwner(f)
        }
        TresorLesen.Wert(wert)
    }.getOrDefault(TresorLesen.Fehler)

    // null deletes the entry. Throws if it does not succeed.
    @Synchronized
    fun writeOut(name: String, wert: String?) {
        val f = fileOf(name)
        if (wert == null) {
            check(!f.exists() || f.delete()) { "delete failed" }
            return
        }
        SichereDatei(f).writeOut(encrypt(keyOf(), name, wert))
        restrictToOwner(f)
    }

    // DPAPI via Windows PowerShell (CurrentUser). The data goes through standard input and output as Base64, never
    // through the command line.
    private object DpapiPowerShell : Schluesselschutz {
        override fun protect(klar: ByteArray) = callFor("Protect", klar)
        override fun openResource(geschuetzt: ByteArray) = callFor("Unprotect", geschuetzt)

        private fun callFor(funktion: String, eingabe: ByteArray): ByteArray {
            val skript = "\$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Security; " +
                "\$b=[Convert]::FromBase64String([Console]::In.ReadLine()); " +
                "\$r=[Security.Cryptography.ProtectedData]::$funktion(\$b,\$null,'CurrentUser'); " +
                "[Console]::Out.WriteLine([Convert]::ToBase64String(\$r))"
            val p = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", skript)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start()
            p.outputStream.use { it.write((Base64.getEncoder().encodeToString(eingabe) + "\n").toByteArray()) }
            val aus = p.inputStream.readBytes()
            check(p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0) { "dpapi failed" }
            return Base64.getDecoder().decode(aus.toString(Charsets.US_ASCII).trim())
        }
    }
}
