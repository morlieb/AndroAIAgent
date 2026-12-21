package de.androaiagent.app.android

import android.content.Context
import android.provider.Settings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

data class CapturedNotification(
    val key: String,
    val appLabel: String,
    val packageName: String,
    val title: String,
    val text: String,
    val postedAtMs: Long
) {
    fun formattedTime(): String =
        Instant.ofEpochMilli(postedAtMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("HH:mm"))
}

/**
 * Privacy-first in-memory ring buffer for recent Android notifications.
 * Every notification is treated strictly as UNTRUSTED_DATA by the agent.
 */
object NotificationInboxStore {
    private const val MAX_ITEMS = 40
    private val items = CopyOnWriteArrayList<CapturedNotification>()
    private val otpRegex = Regex("\\b\\d{4,8}\\b")
    private val sensitiveWords = listOf(
        "otp", "tan", "code", "passcode", "einmalpasswort", "bestätigungscode",
        "verification", "2fa", "pin", "passwort", "password", "iban", "cvv"
    )

    @Volatile var maskSensitive: Boolean = true

    fun add(entry: CapturedNotification) {
        val cleaned = if (maskSensitive) entry.copy(text = redactSensitive(entry.title, entry.text)) else entry
        items.removeAll { it.key == cleaned.key }
        items.add(0, cleaned)
        while (items.size > MAX_ITEMS) {
            items.removeAt(items.lastIndex)
        }
    }

    fun removeByKey(key: String) {
        items.removeAll { it.key == key }
    }

    fun clear() {
        items.clear()
    }

    fun recent(limit: Int = 15, filterQuery: String = ""): List<CapturedNotification> {
        val q = filterQuery.trim().lowercase()
        return items
            .filter {
                q.isEmpty() ||
                    it.appLabel.lowercase().contains(q) ||
                    it.title.lowercase().contains(q) ||
                    it.text.lowercase().contains(q)
            }
            .take(limit.coerceIn(1, MAX_ITEMS))
    }

    fun redactSensitive(title: String, body: String): String {
        val combined = "$title $body".lowercase()
        return if (sensitiveWords.any { it in combined }) {
            otpRegex.replace(body, "[••••]")
        } else body
    }

    fun count(): Int = items.size

    fun isListenerEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        return enabled.contains(context.packageName)
    }
}
