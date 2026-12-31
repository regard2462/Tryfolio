// java.io.File on iOS: real paths in the app's sandbox (files via app.tryfolio.ios.Dateien).

package java.io

import app.tryfolio.ios.Dateien

class File(pfad: String) : Comparable<File> {
    constructor(parent: File?, child: String) : this(if (parent == null) child else parent.path + "/" + child)
    constructor(parent: String?, child: String) : this(if (parent == null) child else "$parent/$child")

    val path: String = normal(pfad)
    val absolutePath: String get() = path
    val canonicalPath: String get() = path
    val absoluteFile: File get() = this
    val name: String get() = path.substringAfterLast('/')
    val nameWithoutExtension: String get() = name.substringBeforeLast('.')
    val extension: String get() = name.substringAfterLast('.', "")
    val parent: String? get() = if (path == "/" || '/' !in path) null else path.substringBeforeLast('/').ifEmpty { "/" }
    val parentFile: File? get() = parent?.let { File(it) }
    val isFile: Boolean get() = Dateien.isFilePath(path)
    val isDirectory: Boolean get() = Dateien.isDirectoryPath(path)

    fun exists(): Boolean = Dateien.pathExists(path)
    fun canRead(): Boolean = exists()
    fun canWrite(): Boolean = true
    fun mkdirs(): Boolean = !isDirectory && Dateien.makeDirectories(path)
    fun mkdir(): Boolean = !isDirectory && Dateien.makeDirectories(path)
    fun delete(): Boolean = Dateien.deleteItem(path)
    fun deleteRecursively(): Boolean {
        listFiles()?.forEach { it.deleteRecursively() }
        return delete() || !exists()
    }
    fun createNewFile(): Boolean {
        if (exists()) return false
        return Dateien.writeOut(path, ByteArray(0))
    }
    fun length(): Long = Dateien.sizeFor(path)
    fun lastModified(): Long = Dateien.timeOf(path)
    fun setLastModified(time: Long): Boolean = Dateien.setModifiedTime(path, time)
    fun renameTo(dest: File): Boolean = Dateien.renameEntry(path, dest.path)

    // Permissions are set by the iOS sandbox; only the app itself can access its files
    fun setReadable(readable: Boolean, ownerOnly: Boolean = true): Boolean = true
    fun setWritable(writable: Boolean, ownerOnly: Boolean = true): Boolean = true
    fun setExecutable(executable: Boolean, ownerOnly: Boolean = true): Boolean = true

    fun list(): Array<String>? = if (isDirectory) Dateien.childCompanies(path).toTypedArray() else null
    fun listFiles(): Array<File>? = if (isDirectory) Dateien.childCompanies(path).map { File(this, it) }.toTypedArray() else null
    fun listFiles(filter: (File) -> Boolean): Array<File>? = listFiles()?.filter(filter)?.toTypedArray()

    fun resolve(relative: String): File = File(this, relative)

    fun readBytes(): ByteArray = Dateien.readFrom(path) ?: throw FileNotFoundException("$path (No such file or directory)")
    fun writeBytes(array: ByteArray) {
        if (!Dateien.writeOut(path, array)) throw IOException("$path (write failed)")
    }
    fun appendBytes(array: ByteArray) = writeBytes((Dateien.readFrom(path) ?: ByteArray(0)) + array)
    fun readText(): String = readBytes().decodeToString()
    fun readText(charset: java.nio.charset.Charset): String = app.tryfolio.ios.jvm.decodeText(readBytes(), charset)
    fun writeText(text: String) = writeBytes(text.encodeToByteArray())
    fun writeText(text: String, charset: java.nio.charset.Charset) = writeBytes(app.tryfolio.ios.jvm.encodeText(text, charset))
    fun appendText(text: String) = appendBytes(text.encodeToByteArray())
    fun readLines(): List<String> = readText().lines()
    fun forEachLine(action: (String) -> Unit) = readLines().forEach(action)
    fun inputStream(): InputStream = ByteArrayInputStream(readBytes())

    override fun compareTo(other: File): Int = path.compareTo(other.path)
    override fun equals(other: Any?): Boolean = other is File && other.path == path
    override fun hashCode(): Int = path.hashCode()
    override fun toString(): String = path

    private companion object {
        // Remove duplicate and trailing slashes, resolve . and ..
        fun normal(p: String): String {
            val absolut = p.startsWith("/")
            val teile = ArrayList<String>()
            for (t in p.split('/')) when (t) {
                "", "." -> {}
                ".." -> if (teile.isNotEmpty() && teile.last() != "..") teile.removeAt(teile.lastIndex) else if (!absolut) teile += t
                else -> teile += t
            }
            val s = teile.joinToString("/")
            return if (absolut) "/$s" else s.ifEmpty { "." }
        }
    }
}
