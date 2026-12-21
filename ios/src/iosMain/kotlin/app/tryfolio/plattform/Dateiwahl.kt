package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.ios.Dateien
import app.tryfolio.ios.alsBytes
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject

// Files on iOS: saving via the share menu (there also „In Dateien sichern“), reading via the system's file
// picker. The picker delivers a copy of the file; the app needs no access to other folders.

// Topmost visible screen from which share menu and file picker open.
internal fun obersterBildschirm(): UIViewController? {
    var vc = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (true) vc = vc.presentedViewController ?: return vc
}

// Store a file named dateiname in the app's temporary folder and show the share menu. fertig receives the text and whether
// the person completed saving; a cancel reports nothing.
@Composable
fun rememberSpeichern(inhalt: () -> String, mime: String = "application/json", fertig: (text: String, ok: Boolean) -> Unit): (dateiname: String) -> Unit {
    val text by rememberUpdatedState(inhalt)
    val ende by rememberUpdatedState(fertig)
    return { name ->
        val t = text()
        val pfad = NSTemporaryDirectory().trimEnd('/') + "/" + sauber(name)
        if (!Dateien.schreiben(pfad, t.encodeToByteArray())) ende(t, false)
        else teilen(pfad) { ok -> if (ok) ende(t, true) }
    }
}

// Read a file: fertig receives the text or null if the file was not readable; a cancel reports nothing.
@Composable
fun rememberOeffnen(fertig: (String?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        auswaehlen { _, daten ->
            ende(daten?.let { b -> b.decodeToString().takeIf { '�' !in it } ?: app.tryfolio.ios.jvm.dekodieren(b, java.nio.charset.Charset.forName("windows-1252")) })
        }
    }
}

// Read a file as bytes (PDF, spreadsheets, CSV): fertig receives the file name and the bytes or null if the file
// was not readable; a cancel reports nothing.
@Composable
fun rememberOeffnenRoh(fertig: (name: String, daten: ByteArray?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return { auswaehlen { name, daten -> ende(name, daten) } }
}

// On iOS it stays at one file, as a list with one entry.
@Composable
fun rememberOeffnenMehrere(fertig: (dateien: List<Pair<String, ByteArray?>>) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return { auswaehlen { name, daten -> ende(listOf(name to daten)) } }
}

// Choose a large file (import of the transcripts): on iOS it is read into memory and passed on as ByteQuelle. Files over
// 2 GB do not work here, the app's message then says that the file is not readable.
@Composable
fun rememberOeffnenQuelle(fertig: (name: String, quelle: app.tryfolio.engine.ParquetQuelle?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return { auswaehlen { name, daten -> ende(name, daten?.let { app.tryfolio.engine.ByteQuelle(name, it) }) } }
}

// Load a file from the network and offer it via the share menu (save to Files, open in another app).
// meldung receives true if the file has been loaded, otherwise false.
@Composable
fun rememberHerunterladen(meldung: (Boolean) -> Unit): (url: String, dateiname: String) -> Unit {
    val scope = rememberCoroutineScope()
    val melden by rememberUpdatedState(meldung)
    return { url, name ->
        scope.launch {
            val pfad = withContext(app.tryfolio.ios.ioDispatcher) {
                val bytes = Netz.bytes(url, 40 * 1024 * 1024, Netz.BROWSER) ?: return@withContext null
                (NSTemporaryDirectory().trimEnd('/') + "/" + sauber(name)).takeIf { Dateien.schreiben(it, bytes) }
            }
            melden(pfad != null)
            if (pfad != null) teilen(pfad) {}
        }
    }
}

private fun sauber(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "download" }

private fun teilen(pfad: String, fertig: (Boolean) -> Unit) {
    val vc = obersterBildschirm() ?: return fertig(false)
    val menue = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(pfad)), applicationActivities = null)
    menue.completionWithItemsHandler = { _, ok, _, _ -> fertig(ok) }
    // iPad: the menu needs an anchor point
    menue.popoverPresentationController?.sourceView = vc.view
    vc.presentViewController(menue, animated = true, completion = null)
}

// The file picker holds its receiver only weakly; it stays here until a file is chosen or cancelled.
private var offeneAuswahl: Auswahl? = null

private class Auswahl(private val fertig: (String, ByteArray?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        offeneAuswahl = null
        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
        val zugriff = url.startAccessingSecurityScopedResource()
        val daten = NSData.dataWithContentsOfURL(url)?.alsBytes()
        if (zugriff) url.stopAccessingSecurityScopedResource()
        fertig(url.lastPathComponent ?: "datei", daten)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        offeneAuswahl = null
    }
}

private fun auswaehlen(fertig: (String, ByteArray?) -> Unit) {
    val vc = obersterBildschirm() ?: return
    val a = Auswahl(fertig)
    offeneAuswahl = a
    val wahl = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = true)
    wahl.delegate = a
    wahl.allowsMultipleSelection = false
    vc.presentViewController(wahl, animated = true, completion = null)
}
