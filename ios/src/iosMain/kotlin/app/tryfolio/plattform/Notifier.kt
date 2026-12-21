package app.tryfolio.plattform

import platform.Foundation.NSUUID
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject

// Notifications on iOS via the Notification Center, while the app is running (there are no background fetches in this
// version). Same building blocks as on Android (channels, enabled) so that AppState stays unchanged.
// Even with the app open the notification appears at the top as a banner. A tap on it opens the app; link and target of the
// notification are not yet passed along.
class Notifier(private val onKlick: () -> Unit = {}) {

    companion object {
        const val CHANNEL_TRADES = "trades"
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_CASH = "cash"
        const val CHANNEL_UPDATES = "updates"
        const val CHANNEL_NEWS = "news"
        const val CHANNEL_RUECKBLICK = "rueckblick"
        const val CHANNEL_COPY = "copytrading"
        const val CHANNEL_WELT = "welt"
    }

    @kotlin.concurrent.Volatile var enabled: Boolean = true

    // Channels whose kind is turned off in the settings (0.68).
    @kotlin.concurrent.Volatile var gesperrt: Set<String> = emptySet()

    // Opens a page of the app; set by AppState.
    @kotlin.concurrent.Volatile var beiZiel: (String) -> Unit = {}

    @kotlin.concurrent.Volatile private var erlaubt: Boolean = false

    private val zentrum get() = UNUserNotificationCenter.currentNotificationCenter()

    // The Notification Center holds the receiver only weakly; here it stays alive
    private val empfaenger = object : NSObject(), UNUserNotificationCenterDelegateProtocol {
        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            willPresentNotification: UNNotification,
            withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
        ) {
            withCompletionHandler(UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or UNNotificationPresentationOptionSound)
        }

        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            didReceiveNotificationResponse: UNNotificationResponse,
            withCompletionHandler: () -> Unit,
        ) {
            onKlick()
            withCompletionHandler()
        }
    }

    init {
        zentrum.delegate = empfaenger
        // At first start iOS asks once for permission; after that the system setting applies
        zentrum.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge) { ok, _ ->
            erlaubt = ok
        }
    }

    fun refreshChannelNames() {
        zentrum.getNotificationSettingsWithCompletionHandler { s ->
            erlaubt = s?.authorizationStatus == UNAuthorizationStatusAuthorized || s?.authorizationStatus == UNAuthorizationStatusProvisional
        }
    }

    fun canNotify(): Boolean = erlaubt

    fun notify(channel: String, title: String, text: String, link: String? = null, ziel: String? = null, kurz: String? = null, alarm: app.tryfolio.engine.AlarmBezug? = null) {
        if (!enabled || channel in gesperrt) return
        val inhalt = UNMutableNotificationContent().apply {
            setTitle(title)
            setBody(text)
            setThreadIdentifier(channel)
        }
        val anfrage = UNNotificationRequest.requestWithIdentifier(NSUUID().UUIDString, inhalt, null)
        zentrum.addNotificationRequest(anfrage, withCompletionHandler = null)
    }

    fun schliessen() {}
}
