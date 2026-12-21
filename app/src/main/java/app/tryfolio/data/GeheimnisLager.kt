package app.tryfolio.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Result of a read access to the platform's vault: value present, no entry or error (locked
// device, invalid key, damaged file). An error is never the same as "empty".
sealed interface TresorLesen {
    data class Wert(val text: String) : TresorLesen
    data object Leer : TresorLesen
    data object Fehler : TresorLesen
}

// Interface to the platform's vault, so that the settings also run with a substitute (unit tests).
interface TresorSpeicher {
    val verfuegbar: Boolean

    fun readFrom(name: String): TresorLesen

    // null deletes the entry. Throws if writing or deleting fails.
    fun writeOut(name: String, wert: String?)
}

// The vault of the respective platform (Keystore, file, keychain).
object PlattformTresor : TresorSpeicher {
    override val verfuegbar: Boolean get() = app.tryfolio.plattform.Tresor.verfuegbar

    override fun readFrom(name: String): TresorLesen = app.tryfolio.plattform.Tresor.readFrom(name)

    override fun writeOut(name: String, wert: String?) = app.tryfolio.plattform.Tresor.writeOut(name, wert)
}

// A secret field of the settings: name in the vault, key of the old plain text entry in the file and the
// access to the field in Settings.
internal class GeheimFeld(
    val name: String,
    val klartext: Preferences.Key<String>,
    val holen: (Settings) -> String,
    val setzen: (Settings, String) -> Settings,
)

// Keeps the secret fields in memory and syncs them with the vault. Rules:
// - The vault is read once per field (on an error again on the next access).
// - After a read error nothing is written to the vault and nothing deleted for the field.
// - Deletion only happens if the field was explicitly emptied and had been read successfully.
// - Old plain text entries are removed only when the value read back from the vault is identical.
internal class GeheimnisLager(private val tresor: TresorSpeicher, private val felder: List<GeheimFeld>) {
    private val sperre = Mutex()

    private class Stand {
        // null: not read yet
        var tresor: TresorLesen? = null
        // Value that applies in this session, although the vault could not take it
        var lokal: String? = null
    }

    private val staende = felder.associate { it.name to Stand() }

    private fun stateOf(f: GeheimFeld) = staende.getValue(f.name)

    private fun isReadable(s: Stand) = s.tresor is TresorLesen.Wert || s.tresor is TresorLesen.Leer

    // Reads all fields that are not yet read or read with an error. Returns whether a state has changed.
    private fun loadFrom(): Boolean {
        var geaendert = false
        for (f in felder) {
            val s = stateOf(f)
            val alt = s.tresor
            if (alt != null && alt != TresorLesen.Fehler) continue
            val neu = runCatching { tresor.readFrom(f.name) }.getOrDefault(TresorLesen.Fehler)
            s.tresor = neu
            if (alt != null && neu != alt) geaendert = true
        }
        return geaendert
    }

    // Puts the secret fields into the settings read from the file. Without a vault the plain text stays.
    suspend fun insertSecrets(basis: Settings): Settings {
        if (!tresor.verfuegbar) return basis
        return sperre.withLock {
            loadFrom()
            felder.fold(basis) { s, f ->
                val st = stateOf(f)
                val imTresor = (st.tresor as? TresorLesen.Wert)?.text?.takeIf { it.isNotBlank() }
                f.setzen(s, st.lokal ?: imTresor ?: f.holen(s))
            }
        }
    }

    // Tries to reread fields with a read error; true if something changed as a result.
    suspend fun rereadVault(): Boolean {
        if (!tresor.verfuegbar) return false
        return sperre.withLock { loadFrom() }
    }

    // Transfers the changes from alt (as displayed) to neu into vault and file. true if a secret field has
    // changed: the file then often stays the same and reports no new settings.
    suspend fun applyTo(p: MutablePreferences, alt: Settings, neu: Settings): Boolean {
        val geaendert = felder.any { f -> f.holen(alt).trim() != f.holen(neu).trim() }
        if (!tresor.verfuegbar) {
            for (f in felder) p[f.klartext] = f.holen(neu).trim()
            return geaendert
        }
        sperre.withLock {
            loadFrom()
            for (f in felder) applyTo(p, f, f.holen(alt).trim(), f.holen(neu).trim())
        }
        return geaendert
    }

    private fun applyTo(p: MutablePreferences, f: GeheimFeld, alt: String, neu: String) {
        val s = stateOf(f)
        val klartext = p[f.klartext]
        if (neu != alt) {
            when {
                // Vault not readable: touch nothing there, the new value stays in the file
                !isReadable(s) -> {
                    s.lokal = neu
                    if (neu.isBlank()) p.remove(f.klartext) else p[f.klartext] = neu
                }
                neu.isBlank() -> {
                    if (runCatching { tresor.writeOut(f.name, null) }.isSuccess) {
                        s.tresor = TresorLesen.Leer
                        s.lokal = null
                    } else s.lokal = ""
                    p.remove(f.klartext)
                }
                writeAndVerify(f, s, neu) -> {
                    s.lokal = null
                    p.remove(f.klartext)
                }
                else -> {
                    s.lokal = neu
                    p[f.klartext] = neu
                }
            }
        } else if (klartext != null) {
            takeOver(p, f, s, klartext.trim())
        }
    }

    // Old plain text from the file: into the vault, read back and compared, only then removed from the file.
    private fun takeOver(p: MutablePreferences, f: GeheimFeld, s: Stand, klartext: String) {
        if (klartext.isBlank()) {
            p.remove(f.klartext)
            return
        }
        when (val t = s.tresor) {
            is TresorLesen.Wert -> if (t.text == klartext) {
                s.lokal = null
                p.remove(f.klartext)
            }
            // A different value in the vault is never overwritten
            TresorLesen.Leer -> if (writeAndVerify(f, s, klartext)) {
                s.lokal = null
                p.remove(f.klartext)
            }
            else -> {}
        }
    }

    private fun writeAndVerify(f: GeheimFeld, s: Stand, wert: String): Boolean {
        if (runCatching { tresor.writeOut(f.name, wert) }.isFailure) return false
        val zurueck = runCatching { tresor.readFrom(f.name) }.getOrDefault(TresorLesen.Fehler)
        s.tresor = zurueck
        return zurueck == TresorLesen.Wert(wert)
    }
}
