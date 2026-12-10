package com.jondude1.orbit.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jondude1.orbit.builder.BuildSetup
import com.jondude1.orbit.data.Settings
import java.util.concurrent.TimeUnit

/** Runs a sync in the background: every 15 minutes, and soon after Orbit opens or closes. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val cfg = BuildSetup.current
        if (!cfg.syncReady) return Result.success()
        return try {
            SyncEngine.syncOnce(HttpSyncLink(cfg.syncUrl))
            Settings.putLong(SyncScheduler.LAST_OK_KEY, SyncEngine.status.value.lastOkAt)
            Result.success()
        } catch (e: Exception) {
            // Nexus asleep or off Tailscale: try again later rather than fail for good.
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

object SyncScheduler {
    const val LAST_OK_KEY = "sync.lastOk"
    private const val PERIODIC = "orbit-sync"
    private const val SOON = "orbit-sync-soon"

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun init(context: Context) {
        SyncEngine.restore(Settings.getLong(LAST_OK_KEY))
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Syncs right away, for "Sync now". Returns the failure in words, or null when it worked. */
    suspend fun now(): String? {
        val cfg = BuildSetup.current
        if (!cfg.syncReady) return "Add Nexus's sync address in Settings first."
        return try {
            SyncEngine.syncOnce(HttpSyncLink(cfg.syncUrl))
            Settings.putLong(LAST_OK_KEY, SyncEngine.status.value.lastOkAt)
            null
        } catch (e: Exception) {
            SyncEngine.plain(e)
        }
    }

    /** Reads rooms and devices from Home Assistant through Nexus. Returns a line for the screen. */
    suspend fun homeAssistant(): String {
        val cfg = BuildSetup.current
        if (!cfg.syncReady) return "Add Nexus's sync address in Settings first."
        return try {
            val (rooms, things) = SyncEngine.refreshHomeAssistant(HttpSyncLink(cfg.syncUrl))
            Settings.putLong(LAST_OK_KEY, SyncEngine.status.value.lastOkAt)
            if (rooms == 0 && things == 0) "Home Assistant had nothing new." else "Home Assistant: $rooms rooms and $things devices updated."
        } catch (e: Exception) {
            SyncEngine.plain(e)
        }
    }

    /** A sync in a few seconds; calling again before it runs just pushes it back. */
    fun soon(context: Context, delaySeconds: Long = 5) {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(online)
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE, req)
    }
}
