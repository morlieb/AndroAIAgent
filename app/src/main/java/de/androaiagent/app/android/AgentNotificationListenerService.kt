package de.androaiagent.app.android

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Optional opt-in NotificationListenerService. Stays completely dormant until the user
 * enables it manually in Android Settings (HyperOS: Allow restricted settings first).
 */
class AgentNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return // Never mirror our own notifications
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        // Skip ongoing silent system progress notifications (e.g., downloads)
        if ((sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(sbn.packageName.substringAfterLast('.'))

        NotificationInboxStore.add(
            CapturedNotification(
                key = sbn.key,
                appLabel = appLabel.take(40),
                packageName = sbn.packageName,
                title = title.take(100),
                text = text.take(400),
                postedAtMs = sbn.postTime
            )
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) NotificationInboxStore.removeByKey(sbn.key)
    }
}
