package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

// Data bundle, computation part (the app no longer fetches any data bundle from the network, only the shipped manifest is read;
// check and signature apply to the tools and tests): curated files (breakthroughs, structures, country data, catalog ...) come from a
// signed manifest in the project repository (daten/manifest.json), which names version, SHA-256, size, date, schema and
// minimum app version per file. Signature chain: the main key (or backup) signs the certificate of the data key
// (daten/schluessel.json: key, valid until, version), the data key signs the manifest. The data key
// never signs the source bundle (addresses). A file from remote is only taken if chain, checksum, schema and
// minimum version are right and it is newer than the built-in one. A new certificate with a higher version revokes
// the previous data key.
object Datenbuendel {

    const val MAX_DATEI = 8_000_000
    const val MAX_GESAMT = 64_000_000L
    const val MAX_MANIFEST = 64_000
    const val MAX_ZERTIFIKAT = 4_000

    // Files a manifest may deliver, with the highest schema this version of the app can read. Unknown
    // files of a manifest (from a later version) are skipped.
    val SCHEMA: Map<String, Int> = mapOf(
        "durchbrueche/inhalt.json" to 1,
        "globus/strukturen.json" to 1,
        "globus/politik.json" to 1,
        "globus/institutionen.json" to 1,
        "globus/boersen.json" to 1,
        "globus/parteien.json" to 1,
        "globus/laenderdaten.json" to 1,
        "globus/etf-laender.json" to 1,
        "globus/sanktionen.json" to 1,
        "globus/konflikte.json" to 1,
        "globus/firmen.json" to 1,
        "globus/firmen-privat.json" to 1,
        "globus/ersatz.json" to 1,
        "globus/steckbrief.json" to 1,
        "globus/taetigkeit.json" to 1,
        "globus/wiki-wirtschaft.json" to 1,
        "katalog.json" to 1,
        "copytrading/investoren.json" to 1,
        "copytrading/personen.json" to 1,
        "copytrading/amt.json" to 1,
        "steuerwerte.json" to 1,
        "steuerlaender.json" to 1,
        "quellensteuer.json" to 1,
        "welt/einfluss.json" to 1,
        "welt/rohstoffe.json" to 1,
        "welt/anlagen.json" to 1,
        "indikatoren/warnzeichen_rueckblick.json" to 1,
        "copytrading/cluster.json" to 1,
        "analysten/haeuser.json" to 1,
        "copytrading/gesamt13f.json" to 1,
        "firmen/emissionen.json" to 1,
        "firmen/emissionen-eu.json" to 1,
        "firmen/staatsgeld-eu.json" to 1,
        "globus/hauspreise.json" to 1,
        "globus/waehrung.json" to 1,
        "globus/bigmac.json" to 1,
        "globus/ranglisten.json" to 1,
        "globus/ranglisten-wipo.json" to 1,
        "globus/laenderpraemie.json" to 1,
        "globus/zoll-us.json" to 1,
        "globus/fatf.json" to 1,
        "indikatoren/rezession_nyfed.json" to 1,
        "indikatoren/cot_archiv.json" to 1,
        "indikatoren/krypto_fng.json" to 1,
        "indikatoren/kursmuster.json" to 1,
        "indikatoren/zeichen_rueckblick.json" to 1,
        "welt/oel.json" to 1,
        "welt/energie.json" to 1,
        "welt/gold.json" to 1,
        "globus/schulden.json" to 1,
        "indikatoren/lange_reihen.json" to 1,
        "indikatoren/btc_frueh.json" to 1,
        "indikatoren/lebensrenditen.json" to 1,
        "globus/langreihen.json" to 1,
        "etf-abstand.json" to 1,
        "globus/leitzins.json" to 1,
        "indikatoren/fed_punkte.json" to 1,
        "netz/kanten.json" to 1,
        "netz/zulieferer.json" to 1,
        "indikatoren/gpr.json" to 1,
        "indikatoren/epu.json" to 1,
        "welt/damodaran.json" to 1,
        "welt/damodaran-firmen.json" to 1,
        "globus/konflikte-reihe.json" to 1,
        "copytrading/senat.json" to 1,
        "copytrading/haus.json" to 1,
        "copytrading/regierung.json" to 1,
        "copytrading/kongress.json" to 1,
        "copytrading/vermoegen.json" to 1,
        "behoerden/entlassungen.json" to 1,
        "behoerden/lobbying.json" to 1,
        "indikatoren/finder_top20.json" to 1,
    )

    class Zertifikat(val version: Long, val schluessel: ByteArray, val ausgestellt: String, val gueltigBis: String) {
        // Today (YYYY-MM-DD) after expiry?
        fun isExpired(heute: String): Boolean = heute > gueltigBis
    }

    class Datei(val fassung: Int, val sha256: String, val bytes: Long, val stand: String, val schema: Int, val minApp: String)

    class Manifest(val version: Long, val erzeugt: String, val dateien: Map<String, Datei>)

    enum class Grund { SIGNATUR, FORM, ABGELAUFEN, VERSION }

    sealed class Ergebnis<out T> {
        class Ok<T>(val wert: T) : Ergebnis<T>()
        class Nein(val grund: Grund) : Ergebnis<Nothing>()
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = false }
    private val TAG = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    private val HEX64 = Regex("^[0-9a-f]{64}$")
    private val NAME = Regex("^[a-z0-9][a-z0-9_./-]{0,120}\\.json$")

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.numberFrom(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

    // Name safe (no path traversal, no absolute path)?
    fun isSafeName(n: String): Boolean = NAME.matches(n) && !n.contains("..") && !n.contains("//")

    fun readCertificate(text: String): Zertifikat? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        if (o.numberFrom("zertifikat") != 1L) return null
        val version = o.numberFrom("version")?.takeIf { it > 0 } ?: return null
        val schluessel = o.text("schluessel")?.takeIf { HEX64.matches(it) } ?: return null
        val bis = o.text("gueltigBis")?.takeIf { TAG.matches(it) } ?: return null
        Zertifikat(version, Quellenbuendel.hex(schluessel), o.text("ausgestellt").orEmpty(), bis)
    }.getOrNull()

    // Certificate of the data key: signature with main or backup key, form, higher version than the active one
    // (aktiveVersion 0: any, e.g. when loading from the cache) and, with ablaufPruefen, not yet expired.
    fun verifyCertificate(
        bytes: ByteArray, signatur: String, haupt: List<ByteArray>, aktiveVersion: Long, heute: String,
        sha512: (ByteArray) -> ByteArray, ablaufPruefen: Boolean = true,
    ): Ergebnis<Zertifikat> {
        if (bytes.size > MAX_ZERTIFIKAT) return Ergebnis.Nein(Grund.FORM)
        if (!Quellenbuendel.isSignatureValid(bytes, signatur, haupt, sha512)) return Ergebnis.Nein(Grund.SIGNATUR)
        val z = readCertificate(bytes.toString(Charsets.UTF_8)) ?: return Ergebnis.Nein(Grund.FORM)
        if (z.version <= aktiveVersion) return Ergebnis.Nein(Grund.VERSION)
        if (ablaufPruefen && z.isExpired(heute)) return Ergebnis.Nein(Grund.ABGELAUFEN)
        return Ergebnis.Ok(z)
    }

    // Manifest from the text, without signature (the built-in state is inside the program). Unknown fields do not count,
    // files with an unsafe name or wrong entries are missing from the result; null for a wrong basic form.
    fun parseManifest(text: String): Manifest? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        if (o.numberFrom("manifest") != 1L) return null
        val version = o.numberFrom("version")?.takeIf { it > 0 } ?: return null
        val erzeugt = o.text("erzeugt")?.takeIf { TAG.matches(it) } ?: return null
        val dateien = (o["dateien"] as? JsonObject ?: return null).mapNotNull { (name, e) ->
            val d = e as? JsonObject ?: return@mapNotNull null
            if (!isSafeName(name)) return@mapNotNull null
            val fassung = d.numberFrom("fassung")?.takeIf { it in 1..1_000_000 }?.toInt() ?: return@mapNotNull null
            val sha = d.text("sha256")?.takeIf { HEX64.matches(it) } ?: return@mapNotNull null
            val bytes = d.numberFrom("bytes")?.takeIf { it in 1..MAX_DATEI } ?: return@mapNotNull null
            val stand = d.text("stand")?.takeIf { TAG.matches(it) } ?: return@mapNotNull null
            val schema = d.numberFrom("schema")?.takeIf { it >= 1 }?.toInt() ?: return@mapNotNull null
            name to Datei(fassung, sha, bytes, stand, schema, d.text("minApp").orEmpty().take(20))
        }.toMap()
        Manifest(version, erzeugt, dateien)
    }.getOrNull()

    // Manifest from remote: signature with the key of the certificate, form, higher version than the active one, not created
    // after the certificate expired and, with ablaufPruefen, certificate still valid today.
    fun verifyManifest(
        bytes: ByteArray, signatur: String, zert: Zertifikat, aktiveVersion: Long, heute: String,
        sha512: (ByteArray) -> ByteArray, ablaufPruefen: Boolean = true,
    ): Ergebnis<Manifest> {
        if (bytes.size > MAX_MANIFEST) return Ergebnis.Nein(Grund.FORM)
        if (!Quellenbuendel.isSignatureValid(bytes, signatur, listOf(zert.schluessel), sha512)) return Ergebnis.Nein(Grund.SIGNATUR)
        val m = parseManifest(bytes.toString(Charsets.UTF_8)) ?: return Ergebnis.Nein(Grund.FORM)
        if (m.erzeugt > zert.gueltigBis) return Ergebnis.Nein(Grund.ABGELAUFEN)
        if (ablaufPruefen && zert.isExpired(heute)) return Ergebnis.Nein(Grund.ABGELAUFEN)
        if (m.version <= aktiveVersion) return Ergebnis.Nein(Grund.VERSION)
        return Ergebnis.Ok(m)
    }

    // Same check without version and expiry comparison, for loading a previously checked state from the device.
    fun checkedManifest(bytes: ByteArray, signatur: String, zert: Zertifikat, sha512: (ByteArray) -> ByteArray): Manifest? {
        if (!Quellenbuendel.isSignatureValid(bytes, signatur, listOf(zert.schluessel), sha512)) return null
        return parseManifest(bytes.toString(Charsets.UTF_8))
    }

    // Should the file be fetched from remote? Only known files, schema and minimum version must fit, and the
    // version must be higher than the built-in one and the one already present.
    fun fetchOrGet(name: String, d: Datei, eingebaut: Datei?, vorhanden: Datei?, appFassung: String): Boolean {
        val schema = SCHEMA[name] ?: return false
        if (d.schema > schema) return false
        if (d.minApp.isNotEmpty() && app.tryfolio.market.Aktualisierung.isNewerVersion(d.minApp, appFassung)) return false
        return d.fassung > maxOf(eingebaut?.fassung ?: 0, vorhanden?.fassung ?: 0)
    }

    // Are size and checksum right?
    fun fileMatches(bytes: ByteArray, d: Datei, sha256: (ByteArray) -> ByteArray): Boolean =
        bytes.size.toLong() == d.bytes && bytes.size <= MAX_DATEI && hexOf(sha256(bytes)) == d.sha256

    fun hexOf(b: ByteArray): String {
        val s = StringBuilder(b.size * 2)
        for (x in b) { val v = x.toInt() and 0xff; s.append("0123456789abcdef"[v shr 4]); s.append("0123456789abcdef"[v and 15]) }
        return s.toString()
    }
}
