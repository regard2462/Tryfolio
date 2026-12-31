package app.tryfolio.plattform

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

private fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

// On Android the screen protection takes effect (Screenshots setting in the profile).
val bildschutzMoeglich: Boolean = true

// Number of places currently requiring protection (whole app, page with keys); it is lifted only at zero.
private var schutzZaehler = 0

// While active: no screenshots and screen recordings, blacked out in the app overview.
// No effect on Windows and Linux.
@Composable
fun ScreenshotProtection(aktiv: Boolean) {
    val act = LocalContext.current.activity() ?: return
    DisposableEffect(aktiv, act) {
        if (aktiv) {
            schutzZaehler++
            act.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (aktiv) {
                schutzZaehler = (schutzZaehler - 1).coerceAtLeast(0)
                if (schutzZaehler == 0) act.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}

// While active, the app overview shows no image of the app, so that account balances are not readable there. Screenshots
// remain possible. From Android 13.
@Composable
fun PreviewProtection(aktiv: Boolean) {
    val act = LocalContext.current.activity() ?: return
    DisposableEffect(aktiv) {
        if (Build.VERSION.SDK_INT >= 33) act.setRecentsScreenshotEnabled(!aktiv)
        onDispose { if (Build.VERSION.SDK_INT >= 33) act.setRecentsScreenshotEnabled(true) }
    }
}
