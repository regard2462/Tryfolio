package app.tryfolio.plattform

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

// Load a file from the network into the download folder (since 5.92, e.g. PDFs of politicians' filings). Android: via
// the system DownloadManager with a notification; a tap on it opens the file. Up to Android 9 it ends up in the
// app's download folder, because the general folder there needs a storage permission.
// meldung receives true as soon as the download is running, false if it could not start.
@Composable
fun rememberHerunterladen(meldung: (Boolean) -> Unit): (url: String, dateiname: String) -> Unit {
    val context = LocalContext.current.applicationContext
    return { url, name -> meldung(herunterladen(context, url, name)) }
}

private fun herunterladen(context: Context, url: String, name: String): Boolean = runCatching {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val r = DownloadManager.Request(Uri.parse(url))
        .setTitle(name)
        .setMimeType(if (name.endsWith(".pdf", true)) "application/pdf" else "application/octet-stream")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        // Generic browser identifier as with the logos, no information about the user
        .addRequestHeader("User-Agent", app.tryfolio.market.Browserkennung.kennungFuerAdresse(url, app.tryfolio.market.Browserkennung.android()) ?: return@runCatching false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
    else r.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, name)
    dm.enqueue(r)
    true
}.getOrDefault(false)
