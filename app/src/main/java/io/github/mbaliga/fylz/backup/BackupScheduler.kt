package io.github.mbaliga.fylz.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.mbaliga.fylz.widget.WidgetTime
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class BackupScheduler(private val context: Context) {
    private val workManager = WorkManager.getInstance(context)

    /**
     * Runs on every app start, so it leaves work that is already queued or running alone: opening
     * Fylz must not cancel the backup that is in progress, or push back one waiting for a charger.
     */
    fun reconcile(plans: List<BackupPlan> = BackupStore(context).plans()) {
        val runs = BackupStore(context).runs()
        plans.forEach { plan ->
            val drifted = BackupWindowPolicy.hasDrifted(
                schedule = plan.schedule,
                latestDailyRun = runs.firstOrNull { it.planId == plan.id && it.trigger == BackupTrigger.DAILY_WINDOW },
                zone = ZoneId.systemDefault(),
            )
            enqueue(
                plan = plan,
                daily = if (drifted) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
                media = ExistingPeriodicWorkPolicy.KEEP,
            )
        }
    }

    /** For a plan the user just saved: its new hour, conditions and triggers replace the old ones. */
    fun schedule(plan: BackupPlan) = enqueue(
        plan = plan,
        daily = ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
        media = ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
    )

    private fun enqueue(plan: BackupPlan, daily: ExistingPeriodicWorkPolicy, media: ExistingPeriodicWorkPolicy) {
        val constraints = constraints(plan.conditions)
        if (plan.enabled && plan.schedule.dailyEnabled) {
            val request = PeriodicWorkRequestBuilder<BackupWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(
                    delayUntil(plan.schedule.dailyHour, plan.schedule.dailyMinute),
                    TimeUnit.MILLISECONDS,
                )
                .setConstraints(constraints)
                .setInputData(data(plan.id, BackupTrigger.DAILY_WINDOW))
                .addTag(tag(plan.id))
                .build()
            workManager.enqueueUniquePeriodicWork(dailyName(plan.id), daily, request)
        } else {
            workManager.cancelUniqueWork(dailyName(plan.id))
        }
        if (plan.enabled && plan.schedule.mediaCountEnabled) {
            val minutes = plan.schedule.mediaScanIntervalMinutes.toLong().coerceAtLeast(15L)
            val request = PeriodicWorkRequestBuilder<BackupWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setInputData(data(plan.id, BackupTrigger.MEDIA_THRESHOLD))
                .addTag(tag(plan.id))
                .build()
            workManager.enqueueUniquePeriodicWork(mediaName(plan.id), media, request)
        } else {
            workManager.cancelUniqueWork(mediaName(plan.id))
        }
    }

    fun runNow(planId: String) {
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInputData(data(planId, BackupTrigger.MANUAL))
            .addTag(tag(planId))
            .build()
        workManager.enqueueUniqueWork("fylz-backup-manual-$planId", ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(planId: String) {
        workManager.cancelUniqueWork(dailyName(planId))
        workManager.cancelUniqueWork(mediaName(planId))
        workManager.cancelAllWorkByTag(tag(planId))
    }

    private fun constraints(value: BackupConditions): Constraints = Constraints.Builder()
        .setRequiresCharging(value.requiresCharging)
        .setRequiresDeviceIdle(value.requiresDeviceIdle)
        .setRequiresBatteryNotLow(value.requiresBatteryNotLow)
        .setRequiresStorageNotLow(value.requiresStorageNotLow)
        .setRequiredNetworkType(
            when (value.network) {
                BackupNetworkConstraint.NONE -> NetworkType.NOT_REQUIRED
                BackupNetworkConstraint.CONNECTED -> NetworkType.CONNECTED
                BackupNetworkConstraint.UNMETERED -> NetworkType.UNMETERED
            },
        )
        .build()

    private fun delayUntil(hour: Int, minute: Int): Long {
        val now = System.currentTimeMillis()
        return WidgetTime.nextDailyWindow(hour, minute, now, ZoneId.systemDefault()) - now
    }

    private fun data(planId: String, trigger: BackupTrigger): Data = Data.Builder()
        .putString(BackupWorker.KEY_PLAN_ID, planId)
        .putString(BackupWorker.KEY_TRIGGER, trigger.name)
        .build()

    private fun tag(id: String) = "fylz-backup-$id"
    private fun dailyName(id: String) = "fylz-backup-daily-$id"
    private fun mediaName(id: String) = "fylz-backup-media-$id"
}

/** When a daily backup has slipped so far from its chosen time that it should be placed again. */
internal object BackupWindowPolicy {
    private const val TOLERANCE_MILLIS = 60L * 60L * 1_000L

    /**
     * A 24-hour repeat counts from when the last run ended, so each late run moves the next one.
     * A run still in progress never counts as drifted: placing it again would cancel it.
     */
    fun hasDrifted(schedule: BackupSchedule, latestDailyRun: BackupRunRecord?, zone: ZoneId): Boolean {
        if (!schedule.dailyEnabled || latestDailyRun == null) return false
        if (latestDailyRun.status == BackupRunStatus.RUNNING || latestDailyRun.status == BackupRunStatus.QUEUED) return false
        val window = Instant.ofEpochMilli(latestDailyRun.startedAtMillis).atZone(zone)
            .withHour(schedule.dailyHour).withMinute(schedule.dailyMinute).withSecond(0).withNano(0)
        val started = latestDailyRun.startedAtMillis
        // The nearest window may be the day before's: 23:30 started at 00:10 is 40 minutes late.
        return listOf(window.minusDays(1), window, window.plusDays(1))
            .minOf { kotlin.math.abs(started - it.toInstant().toEpochMilli()) } > TOLERANCE_MILLIS
    }
}

class BackupWorker(
    appContext: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        val planId = inputData.getString(KEY_PLAN_ID) ?: return Result.failure()
        val trigger = runCatching {
            BackupTrigger.valueOf(inputData.getString(KEY_TRIGGER) ?: BackupTrigger.MANUAL.name)
        }.getOrDefault(BackupTrigger.MANUAL)
        val store = BackupStore(applicationContext)
        val plan = store.plan(planId) ?: return Result.failure()
        if (trigger != BackupTrigger.MANUAL && (!plan.enabled || !plan.schedule.hasAutomaticTrigger)) {
            return Result.success()
        }

        val lease = store.acquireLease(plan.id)
        if (lease == null) {
            store.putRun(
                BackupRunRecord(
                    planId = plan.id,
                    trigger = trigger,
                    status = BackupRunStatus.SKIPPED_BUSY,
                    completedAtMillis = System.currentTimeMillis(),
                    message = "Another backup for this plan is already running.",
                ),
            )
            return Result.success()
        }

        return try {
            if (trigger == BackupTrigger.MEDIA_THRESHOLD) {
                val scan = scanMedia(plan, store)
                if (!scan.thresholdReached) {
                    store.putRun(
                        BackupRunRecord(
                            planId = plan.id,
                            trigger = trigger,
                            status = BackupRunStatus.SKIPPED_THRESHOLD,
                            completedAtMillis = System.currentTimeMillis(),
                            message = "${scan.pendingNewMedia}/${plan.schedule.mediaThreshold} new images or videos observed.",
                        ),
                    )
                    return Result.success()
                }
            }

            // Android 12+ can refuse a foreground service to work that starts while Fylz is in the
            // background. The backup still runs then, as ordinary background work.
            val foreground = try {
                setForeground(createForegroundInfo(plan.name, "Preparing backup…", 0))
                true
            } catch (cancelled: CancellationException) {
                throw cancelled // Also an IllegalStateException, and must not be mistaken for a refusal.
            } catch (_: IllegalStateException) {
                false
            }
            var lastReportAt = 0L
            val run = BackupService(applicationContext).runBackup(plan.id, trigger) { progress ->
                // Called for every buffer copied; the lease and the notification are written once a second.
                val now = System.currentTimeMillis()
                if (now - lastReportAt < PROGRESS_INTERVAL_MILLIS) return@runBackup
                lastReportAt = now
                store.refreshLease(plan.id, lease)
                setProgressAsync(
                    Data.Builder()
                        .putString(KEY_PROGRESS_NAME, progress.displayName)
                        .putInt(KEY_PROGRESS_FILES, progress.completedFiles)
                        .putLong(KEY_PROGRESS_BYTES, progress.completedBytes)
                        .build(),
                )
                if (foreground) {
                    setForegroundAsync(
                        createForegroundInfo(
                            plan.name,
                            "${progress.completedFiles} files · ${formatBytes(progress.completedBytes)}",
                            progress.completedFiles,
                        ),
                    )
                }
            }
            when (run.status) {
                BackupRunStatus.SUCCEEDED,
                BackupRunStatus.SKIPPED_THRESHOLD,
                BackupRunStatus.SKIPPED_BUSY,
                -> Result.success()
                BackupRunStatus.NEEDS_ATTENTION -> Result.failure()
                BackupRunStatus.FAILED -> if (runAttemptCount < 3) Result.retry() else Result.failure()
                BackupRunStatus.CANCELLED -> Result.failure()
                else -> Result.retry()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } finally {
            store.releaseLease(plan.id, lease)
        }
    }

    private fun scanMedia(plan: BackupPlan, store: BackupStore): BackupMediaScanResult {
        val root = DocumentFile.fromTreeUri(applicationContext, Uri.parse(plan.sourceTreeUri))
            ?: error("Backup source is unavailable.")
        val current = mutableSetOf<String>()
        collectMedia(root, current, 0)
        val previous = store.mediaState(plan.id)
        val newlyObserved = if (previous.initialized) (current - previous.knownMediaUris).size else 0
        val pending = if (previous.initialized) previous.pendingNewMedia + newlyObserved else 0
        store.putMediaState(
            plan.id,
            BackupMediaState(
                initialized = true,
                knownMediaUris = current,
                pendingNewMedia = pending,
                lastScanAtMillis = System.currentTimeMillis(),
            ),
        )
        return BackupMediaScanResult(
            newlyObserved = newlyObserved,
            pendingNewMedia = pending,
            thresholdReached = pending >= plan.schedule.mediaThreshold,
            initialized = previous.initialized,
        )
    }

    private fun collectMedia(directory: DocumentFile, output: MutableSet<String>, depth: Int) {
        require(depth <= MAX_MEDIA_DEPTH) { "Media scan nesting exceeds the safety limit." }
        directory.listFiles().forEach { child ->
            require(output.size <= MAX_MEDIA_ENTRIES) { "Media collection exceeds the scan safety limit." }
            if (child.isDirectory) collectMedia(child, output, depth + 1)
            else if (isMedia(child)) output += child.uri.toString()
        }
    }

    private fun isMedia(file: DocumentFile): Boolean {
        val mime = file.type.orEmpty()
        if (mime.startsWith("image/") || mime.startsWith("video/")) return true
        val extension = file.name?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return extension in MEDIA_EXTENSIONS
    }

    private fun createForegroundInfo(title: String, text: String, progress: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Backups", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress for manual and scheduled Fylz backups"
            },
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(0, progress, true)
            .build()
        return ForegroundInfo(
            NOTIFICATION_ID_BASE + title.hashCode().and(0x0fff),
            notification,
            // Must match the service's type in the manifest; required from Android 14.
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KiB"
        bytes < 1024L * 1024L * 1024L -> "${bytes / (1024L * 1024L)} MiB"
        else -> "${bytes / (1024L * 1024L * 1024L)} GiB"
    }

    companion object {
        const val KEY_PLAN_ID = "plan_id"
        const val KEY_TRIGGER = "trigger"
        const val KEY_PROGRESS_NAME = "progress_name"
        const val KEY_PROGRESS_FILES = "progress_files"
        const val KEY_PROGRESS_BYTES = "progress_bytes"
        private const val CHANNEL_ID = "fylz_backups"
        private const val NOTIFICATION_ID_BASE = 8_200
        private const val PROGRESS_INTERVAL_MILLIS = 1_000L
        private const val MAX_MEDIA_DEPTH = 64
        private const val MAX_MEDIA_ENTRIES = 250_000
        private val MEDIA_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif",
            "mp4", "m4v", "mov", "mkv", "webm", "3gp", "avi",
        )
    }
}
