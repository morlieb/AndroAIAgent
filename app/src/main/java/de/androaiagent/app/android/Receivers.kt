package de.androaiagent.app.android

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import de.androaiagent.app.MainActivity
import de.androaiagent.app.AndroAIAgentApplication
import de.androaiagent.app.core.i18n.I18n

class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(TimerAlarmScheduler.EXTRA_TIMER_ID) ?: return
        val label = intent.getStringExtra(TimerAlarmScheduler.EXTRA_TIMER_LABEL) ?: "Timer"
        val dur = intent.getIntExtra(TimerAlarmScheduler.EXTRA_TIMER_DUR, 0)

        val app = context.applicationContext as? AndroAIAgentApplication
        app?.container?.repos?.timers?.markFired(id)

        NotificationChannels.ensureCreated(context)
        val snoozeIntent = Intent(context, TimerActionReceiver::class.java).apply {
            action = TimerActionReceiver.ACTION_SNOOZE
            putExtra(TimerAlarmScheduler.EXTRA_TIMER_ID, id)
            putExtra(TimerAlarmScheduler.EXTRA_TIMER_LABEL, label)
        }
        val dismissIntent = Intent(context, TimerActionReceiver::class.java).apply {
            action = TimerActionReceiver.ACTION_DISMISS
            putExtra(TimerAlarmScheduler.EXTRA_TIMER_ID, id)
        }
        val openPi = PendingIntent.getActivity(
            context, id.hashCode(), Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozePi = PendingIntent.getBroadcast(
            context, (id + "_s").hashCode(), snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val dismissPi = PendingIntent.getBroadcast(
            context, (id + "_d").hashCode(), dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, NotificationChannels.TIMERS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("⏰ $label")
            .setContentText("Timer completed (${I18n.formatDuration(dur)})")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .addAction(0, "+5 min", snoozePi)
            .addAction(0, "OK", dismissPi)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(id.hashCode(), notif)
    }
}

class TimerActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SNOOZE = "de.androaiagent.app.ACTION_TIMER_SNOOZE"
        const val ACTION_DISMISS = "de.androaiagent.app.ACTION_TIMER_DISMISS"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(TimerAlarmScheduler.EXTRA_TIMER_ID) ?: return
        val label = intent.getStringExtra(TimerAlarmScheduler.EXTRA_TIMER_LABEL) ?: "Timer"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(id.hashCode())

        if (intent.action == ACTION_SNOOZE) {
            val app = context.applicationContext as? AndroAIAgentApplication ?: return
            val (newTimer, _) = app.container.repos.timers.create(300, "$label (Snooze)", "de")
            TimerAlarmScheduler.schedule(context, newTimer)
        }
    }
}

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as? AndroAIAgentApplication ?: return
        val now = System.currentTimeMillis()
        app.container.repos.timers.list("active").forEach { t ->
            if (t.expiresAtMs > now) TimerAlarmScheduler.schedule(context, t)
        }
        CronWorker.schedulePeriodic(context)
    }
}
