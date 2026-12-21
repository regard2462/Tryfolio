package app.tryfolio.engine

// Link between the UI (all platforms) and the ongoing price notification (Android only). On desktop and iOS
// verfuegbar stays false, then the UI hides the setting. Android sets the values at startup.
object KursLeisteHaken {
    @Volatile var verfuegbar: Boolean = false

    // May the app show notifications (Android 13: POST_NOTIFICATIONS)
    @Volatile var erlaubt: () -> Boolean = { false }

    // Requests the permission; the callback reports the result (true = granted)
    @Volatile var anfragen: ((Boolean) -> Unit) -> Unit = { it(false) }
}
