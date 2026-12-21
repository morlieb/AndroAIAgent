package de.androaiagent.app.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import de.androaiagent.app.data.TimerItem

object TimerAlarmScheduler {
    const val EXTRA_TIMER_ID = "timer_id"
    const val EXTRA_TIMER_LABEL = "timer_label"
    const val EXTRA_TIMER_DUR = "timer_dur"

    fun schedule(context: Context, timer: TimerItem) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = buildPendingIntent(context, timer.id, timer.label, timer.durationSeconds)
        val triggerMs = timer.expiresAtMs.coerceAtLeast(System.currentTimeMillis() + 500L)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        }
    }

    fun cancel(context: Context, timerId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, TimerAlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            timerId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun buildPendingIntent(context: Context, id: String, label: String, dur: Int): PendingIntent {
        val intent = Intent(context, TimerAlarmReceiver::class.java).apply {
            putExtra(EXTRA_TIMER_ID, id)
            putExtra(EXTRA_TIMER_LABEL, label)
            putExtra(EXTRA_TIMER_DUR, dur)
        }
        return PendingIntent.getBroadcast(
            context,
            id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
