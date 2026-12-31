package app.tryfolio.plattform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.UriHandler

// Opens only web addresses in the browser. Other schemes like intent: or file: from feeds and third-party pages
// are silently ignored.
class WebLinks(private val context: Context) : UriHandler {
    override fun openUri(uri: String) {
        val u = runCatching { Uri.parse(uri.trim()) }.getOrNull() ?: return
        val schema = u.scheme?.lowercase()
        if (schema != "https" && schema != "http") return
        context.startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
