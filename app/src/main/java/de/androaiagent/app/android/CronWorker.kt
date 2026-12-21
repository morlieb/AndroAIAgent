package de.androaiagent.app.android

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.androaiagent.app.AndroAIAgentApplication
import de.androaiagent.app.core.agent.Reconciler
import de.androaiagent.app.core.device.DeviceProfiles
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class CronWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? AndroAIAgentApplication ?: return Result.success()
        val container = app.container
        val due = container.repos.cron.dueJobs()
        if (due.isEmpty()) return Result.success()

        val settings = container.settingsStore.load()
        val advice = DeviceProfiles.evaluateThermalAndBattery(
            DeviceProfiles.XIAOMI_14T_PRO,
            container.androidBridge.getTelemetry(),
            settings.maxTokens,
            settings.nCtx
        )

        for (job in due) {
            if (settings.thermalPacingEnabled && advice.pauseBackgroundJobs && job.actionType in setOf("prompt", "reconcile", "auto_plan")) {
                container.repos.cron.markExecuted(job, "deferred (${advice.reason})")
                continue
            }
            val summary = executeJob(container, job.actionType, job.name, job.payload, job.lang)
            container.repos.cron.markExecuted(job, summary)
            container.androidBridge.showNotification(
                NotificationChannels.CRON,
                job.id.hashCode(),
                "AndroAIAgent Cron: ${job.name}",
                summary.take(300)
            )
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "androaiagent_agent_cron_sweep"

        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<CronWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        suspend fun executeJob(
            container: de.androaiagent.app.AppContainer,
            actionType: String,
            name: String,
            payload: String,
            lang: String
        ): String {
            return when (actionType) {
                "notify" -> payload.ifBlank { name }
                "daily_briefing" -> container.buildDailyBriefing(lang)
                "reconcile" -> {
                    val todos = container.repos.todos.list("open").map { it.toSimple() }
                    val allTodos = container.repos.todos.list("all").map { it.toSimple() }
                    val events = container.combinedUpcomingEvents(14)
                    val docs = container.repos.docs.allDeadlines()
                    Reconciler.reconcile(todos, allTodos, events, docs, lang = lang).summary
                }
                "auto_plan" -> {
                    val todos = container.repos.todos.list("open").map { it.toSimple() }
                    val events = container.combinedUpcomingEvents(2)
                    val plan = Reconciler.autoPlanDay(LocalDate.now(), todos, events, lang)
                    if (plan.isEmpty()) "No unscheduled todos to plan." else plan.joinToString("\n") { "${it.second.label}: ${it.first.title}" }
                }
                "export_ics" -> {
                    val f = container.repos.calendar.exportIcs()
                    "Exported ${f.name}"
                }
                "habit_reminder" -> {
                    val today = LocalDate.now().toString()
                    val pending = container.repos.habits.list().filter { it.lastDoneDate != today }
                    if (pending.isEmpty()) "All habits done today!" else "Open habits: ${pending.joinToString { it.name }}"
                }
                "prompt" -> {
                    if (payload.isBlank()) "empty prompt"
                    else container.agentEngine.runTurn(payload).reply.take(260)
                }
                else -> "Unknown action: $actionType"
            }
        }
    }
}
