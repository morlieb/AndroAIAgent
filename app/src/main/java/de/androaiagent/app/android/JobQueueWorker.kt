package de.androaiagent.app.android

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.androaiagent.app.AndroAIAgentApplication
import de.androaiagent.app.AppContainer
import de.androaiagent.app.core.device.DeviceProfiles
import de.androaiagent.app.data.JobQueuePolicy
import de.androaiagent.app.data.QueuedJobItem
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * WorkManager background worker executing queued long-horizon agent jobs (10–50 turns).
 * Charging-only jobs are scheduled with Constraints.setRequiresCharging(true) and pause
 * cooperatively at step boundaries if the charger is unplugged mid-run.
 */
class JobQueueWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? AndroAIAgentApplication ?: return Result.success()
        val container = app.container
        return runQueueSweep(container, forceOverride = false)
    }

    companion object {
        private const val UNIQUE_CHARGING_WORK = "androaiagent_job_queue_charging"
        private const val UNIQUE_ANY_WORK = "androaiagent_job_queue_any"
        private val runMutex = Mutex()

        /**
         * Enqueues WorkManager triggers matching pending jobs:
         * - Charging-only jobs get strict setRequiresCharging(true)
         * - Non-charging jobs get immediate execution when eligible
         */
        fun schedule(context: Context, requiresCharging: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (requiresCharging) {
                val req = OneTimeWorkRequestBuilder<JobQueueWorker>()
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiresCharging(true)
                            .setRequiresBatteryNotLow(false) // Already on charger!
                            .build()
                    )
                    .build()
                wm.enqueueUniqueWork(UNIQUE_CHARGING_WORK, ExistingWorkPolicy.KEEP, req)
            } else {
                val req = OneTimeWorkRequestBuilder<JobQueueWorker>().build()
                wm.enqueueUniqueWork(UNIQUE_ANY_WORK, ExistingWorkPolicy.REPLACE, req)
            }
        }

        suspend fun runQueueSweep(container: AppContainer, forceOverride: Boolean = false): Result {
            if (!runMutex.tryLock()) return Result.success()
            return try {
                while (true) {
                    val tel = container.androidBridge.getTelemetry()
                    val pending = container.jobQueue.listPending()
                    val next = if (forceOverride) {
                        pending.minByOrNull { JobQueuePolicy.priorityRank(it.priority) }
                    } else {
                        JobQueuePolicy.pickNextRunnable(pending, tel.isCharging)
                    } ?: break

                    val outcome = executeSingleJob(container, next, forceOverride = forceOverride)
                    if (outcome == "paused_charging" || outcome == "paused_waiting_model") {
                        // Re-schedule charging trigger so the job resumes automatically when plugged in
                        schedule(container.app, requiresCharging = next.requiresCharging)
                        break
                    }
                }
                Result.success()
            } finally {
                runMutex.unlock()
            }
        }

        suspend fun executeSingleJob(
            container: AppContainer,
            job: QueuedJobItem,
            forceOverride: Boolean = false,
            onProgress: (QueuedJobItem) -> Unit = {}
        ): String {
            val tel = container.androidBridge.getTelemetry()
            if (!JobQueuePolicy.canRunNow(job, tel.isCharging, forceOverride)) {
                return "paused_charging"
            }

            // Thermal protection still applies while charging!
            val settings = container.settingsStore.load()
            val advice = DeviceProfiles.evaluateThermalAndBattery(
                DeviceProfiles.XIAOMI_14T_PRO,
                tel,
                settings.maxTokens,
                settings.nCtx
            )
            if (settings.thermalPacingEnabled && advice.level == "critical" && !forceOverride) {
                container.jobQueue.updateStatus(job.id, "paused_charging", error = "Thermik-Pause: ${advice.reason}")
                return "paused_charging"
            }

            container.jobQueue.updateStatus(job.id, "running", error = "")
            container.jobQueue.get(job.id)?.let(onProgress)

            val shouldContinue: () -> Boolean = {
                if (forceOverride || !job.requiresCharging) true
                else container.androidBridge.getTelemetry().isCharging
            }
            val progressHook: (Int, Int, String) -> Unit = { step, _, _ ->
                container.jobQueue.updateStatus(job.id, "running", currentStep = step)
                container.jobQueue.get(job.id)?.let(onProgress)
            }

            val resp = if (job.taskId.isNotBlank() && job.status in setOf("paused_charging", "paused", "waiting_approval")) {
                container.agentEngine.resumeTask(
                    taskId = job.taskId,
                    customMaxSteps = job.maxSteps,
                    shouldContinue = shouldContinue,
                    onStepProgress = progressHook,
                    pauseOnApproval = !forceOverride
                )
            } else {
                container.agentEngine.runTurn(
                    userPrompt = job.prompt,
                    forceSlm = true,
                    customMaxSteps = job.maxSteps,
                    shouldContinue = shouldContinue,
                    onStepProgress = progressHook,
                    pauseOnApproval = !forceOverride
                )
            }

            val savedTask = resp.taskId?.let { container.repos.getTask(it) }
            val newStatus = when {
                savedTask?.status == "paused_charging" -> "paused_charging"
                savedTask?.status == "paused_waiting_approval" -> "waiting_approval"
                savedTask?.status == "paused_waiting_model" -> "paused"
                resp.paused -> "paused"
                resp.aborted -> "failed"
                else -> "completed"
            }

            container.jobQueue.updateStatus(
                id = job.id,
                status = newStatus,
                currentStep = resp.steps,
                taskId = resp.taskId ?: job.taskId,
                resultText = resp.reply,
                error = if (newStatus == "failed") resp.reply else "",
                finished = newStatus in setOf("completed", "failed")
            )
            container.jobQueue.get(job.id)?.let(onProgress)

            val notifTitle = when (newStatus) {
                "completed" -> "Job fertig: ${job.title}"
                "waiting_approval" -> "Freigabe nötig: ${job.title}"
                "paused_charging" -> "Job pausiert (Akku): ${job.title}"
                else -> "Job-Status ($newStatus): ${job.title}"
            }
            container.androidBridge.showNotification(
                NotificationChannels.CRON,
                job.id.hashCode(),
                notifTitle,
                resp.reply.take(260)
            )
            return newStatus
        }
    }
}
