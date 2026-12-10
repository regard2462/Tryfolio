package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zum verschluesselten Export und zum Abgleich ueber einen Ordner (09.12.2026). Ein Schluessel je Text, Platzhalter {0};
// der Test vergleicht beide Sprachen.
internal object Abgleich0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Export
        "exp.titel" to "Exportieren",
        "exp.text" to "Mit Passwort kann nur lesen, wer es kennt. Das schützt die Datei auch in einem Cloud-Ordner.",
        "exp.passwort" to "Passwort",
        "exp.wiederholen" to "Passwort wiederholen",
        "exp.regel" to "Mindestens 8 Zeichen. Ohne das Passwort lässt sich die Datei nicht mehr öffnen.",
        "exp.verschluesselt" to "Verschlüsselt exportieren",
        "exp.klar" to "Ohne Verschlüsselung exportieren",
        "exp.ungleich" to "Die Passwörter stimmen nicht überein.",
        "exp.rechnet" to "Wird verschlüsselt",
        "exp.zeigen" to "Zeigen",
        "exp.verbergen" to "Verbergen",
        // Import
        "imp.titel" to "Verschlüsselte Datei",
        "imp.text" to "Passwort der Datei eingeben.",
        "imp.oeffnen" to "Öffnen",
        "imp.falsch" to "Falsches Passwort oder veränderte Datei.",
        "imp.beschaedigt" to "Die Datei ist beschädigt oder stammt aus einer neueren Fassung.",
        "imp.ios" to "Verschlüsselte Dateien lassen sich auf iOS noch nicht öffnen.",
        "imp.rechnet" to "Wird entschlüsselt",
        // Abgleich
        "ab.zeile" to "Abgleich über Ordner",
        "ab.zeile.aus" to "Geräte über einen gemeinsamen Ordner abgleichen",
        "ab.zeile.an" to "Letzter Abgleich {0}",
        "ab.zeile.nie" to "Eingerichtet, noch nicht abgeglichen",
        "ab.zeile.fehler" to "Eingerichtet, Meldung beachten",
        "ab.titel" to "Abgleich über Ordner",
        "ab.anleitung" to "Jedes Gerät legt eine verschlüsselte Datei im Ordner ab und liest die der anderen.\nDen Ordner gleicht eine App deiner Wahl ab, etwa Syncthing, Nextcloud oder iCloud Drive. Tryfolio sendet selbst nichts ins Netz.\nAuf allen Geräten dasselbe Passwort einrichten.\nNeue Buchungen kommen auf alle Geräte, Merklisten, Alarme und Notizen werden vereinigt.\nGelöschtes kehrt zurück, solange ein anderes Gerät es noch hat.",
        "ab.anleitung.titel" to "So funktioniert es",
        "ab.ordner" to "Ordner wählen",
        "ab.ordner.aendern" to "Ordner ändern",
        "ab.ordner.keiner" to "Kein Ordner gewählt",
        "ab.geraet" to "Name dieses Geräts",
        "ab.geraet.handy" to "Handy",
        "ab.geraet.desktop" to "Desktop",
        "ab.passwort" to "Passwort",
        "ab.einrichten" to "Einrichten",
        "ab.speichern" to "Ordner und Passwort ändern",
        "ab.jetzt" to "Jetzt abgleichen",
        "ab.beenden" to "Abgleich beenden",
        "ab.beenden.hinweis" to "Entfernt Passwort und Einstellung auf diesem Gerät. Die Dateien im Ordner bleiben.",
        "ab.z.ordner" to "Ordner",
        "ab.z.geraet" to "Dieses Gerät",
        "ab.z.letzter" to "Letzter Abgleich",
        "ab.z.von" to "Zuletzt geändert von",
        "ab.z.andere" to "Andere Geräte",
        "ab.nie" to "Noch nie",
        "ab.laeuft" to "Wird abgeglichen",
        "ab.schliessen" to "Schließen",
        "ab.tresor.fehler" to "Das Passwort konnte nicht im Tresor gespeichert werden.",
        "ab.ordnerTitel" to "Ordner für den Abgleich wählen",
        // Fehler im Status
        "ab.f.passwort" to "Falsches Passwort für die Datei von Gerät {0}. Auf allen Geräten dasselbe Passwort einrichten.",
        "ab.f.ordner" to "Der Ordner ist nicht erreichbar. Ordner neu wählen.",
        "ab.f.konflikt" to "Nicht zusammengeführt: {0}. Beide Seiten haben eigene Buchungen ohne gemeinsame Buchung. Auf einem Gerät die Sicherung des anderen importieren und das Depot ersetzen.",
        "ab.f.gesperrt" to "Die App ist gesperrt. Der Abgleich läuft nach dem Entsperren.",
        "ab.f.tresor" to "Das Passwort ist im Tresor nicht lesbar. Passwort neu einrichten.",
        "ab.f.unvollstaendig.eins" to "1 Datei ist noch nicht vollständig übertragen. Der nächste Abgleich versucht es erneut.",
        "ab.f.unvollstaendig.n" to "{0} Dateien sind noch nicht vollständig übertragen. Der nächste Abgleich versucht es erneut.",
        "ab.f.fehler" to "Der Abgleich ist fehlgeschlagen. Der nächste Versuch folgt von selbst.",
    )

    private val EN = mapOf(
        "exp.titel" to "Export",
        "exp.text" to "With a password only people who know it can read the file. That protects it in a cloud folder too.",
        "exp.passwort" to "Password",
        "exp.wiederholen" to "Repeat password",
        "exp.regel" to "At least 8 characters. Without the password the file cannot be opened again.",
        "exp.verschluesselt" to "Export encrypted",
        "exp.klar" to "Export without encryption",
        "exp.ungleich" to "The passwords do not match.",
        "exp.rechnet" to "Encrypting",
        "exp.zeigen" to "Show",
        "exp.verbergen" to "Hide",
        "imp.titel" to "Encrypted file",
        "imp.text" to "Enter the password of the file.",
        "imp.oeffnen" to "Open",
        "imp.falsch" to "Wrong password or modified file.",
        "imp.beschaedigt" to "The file is damaged or comes from a newer version.",
        "imp.ios" to "Encrypted files cannot be opened on iOS yet.",
        "imp.rechnet" to "Decrypting",
        "ab.zeile" to "Sync through a folder",
        "ab.zeile.aus" to "Keep devices in sync through a shared folder",
        "ab.zeile.an" to "Last sync {0}",
        "ab.zeile.nie" to "Set up, not synced yet",
        "ab.zeile.fehler" to "Set up, check the message",
        "ab.titel" to "Sync through a folder",
        "ab.anleitung" to "Each device puts one encrypted file in the folder and reads the files of the others.\nAn app of your choice keeps the folder in sync, for example Syncthing, Nextcloud or iCloud Drive. Tryfolio sends nothing to the network itself.\nSet the same password on all devices.\nNew transactions reach all devices, watchlists, alerts and notes are combined.\nDeleted items come back as long as another device still has them.",
        "ab.anleitung.titel" to "How it works",
        "ab.ordner" to "Choose folder",
        "ab.ordner.aendern" to "Change folder",
        "ab.ordner.keiner" to "No folder chosen",
        "ab.geraet" to "Name of this device",
        "ab.geraet.handy" to "Phone",
        "ab.geraet.desktop" to "Desktop",
        "ab.passwort" to "Password",
        "ab.einrichten" to "Set up",
        "ab.speichern" to "Change folder and password",
        "ab.jetzt" to "Sync now",
        "ab.beenden" to "Stop syncing",
        "ab.beenden.hinweis" to "Removes the password and the setting on this device. The files in the folder stay.",
        "ab.z.ordner" to "Folder",
        "ab.z.geraet" to "This device",
        "ab.z.letzter" to "Last sync",
        "ab.z.von" to "Last changed by",
        "ab.z.andere" to "Other devices",
        "ab.nie" to "Never",
        "ab.laeuft" to "Syncing",
        "ab.schliessen" to "Close",
        "ab.tresor.fehler" to "The password could not be saved in the vault.",
        "ab.ordnerTitel" to "Choose the folder for syncing",
        "ab.f.passwort" to "Wrong password for the file of device {0}. Set the same password on all devices.",
        "ab.f.ordner" to "The folder is not reachable. Choose the folder again.",
        "ab.f.konflikt" to "Not merged: {0}. Both sides have their own transactions without a shared one. On one device import the backup of the other and replace the depot.",
        "ab.f.gesperrt" to "The app is locked. Syncing continues after unlocking.",
        "ab.f.tresor" to "The password cannot be read from the vault. Set the password again.",
        "ab.f.unvollstaendig.eins" to "1 file has not been transferred completely yet. The next sync tries again.",
        "ab.f.unvollstaendig.n" to "{0} files have not been transferred completely yet. The next sync tries again.",
        "ab.f.fehler" to "Syncing failed. The next attempt follows by itself.",
    )
}
