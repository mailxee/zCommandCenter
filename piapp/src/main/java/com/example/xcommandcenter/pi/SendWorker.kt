package com.example.xcommandcenter.pi

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/** Reads Manage Everything's copy and sends it to the Pi; on a network failure it tries again later. */
class SendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = (applicationContext as PiApp).settings
        val s = settings.current.value
        if (!s.enabled && !inputData.getBoolean(NOW, false)) return@withContext Result.success()
        val sources = Copy.sources(applicationContext, s.source)
        if (sources.isEmpty()) {
            settings.recordResult(false, "Manage Everything isn't installed.")
            return@withContext Result.success()
        }
        val file = File(applicationContext.cacheDir, "copy.zip")
        try {
            val from = sources.firstOrNull { authority ->
                try {
                    Copy.read(applicationContext, authority, file); true
                } catch (_: SecurityException) {
                    false
                }
            }
            if (from == null) {
                settings.recordResult(false, "Manage Everything hasn't allowed this app yet. Open it, Settings, Data sharing, and allow ME Pi.")
                return@withContext Result.success()
            }
            settings.setSource(from)
            when (val r = Copy.upload(s.address, s.code, file)) {
                is Copy.Result.Sent -> {
                    settings.recordResult(true, "Sent ${"%.1f".format(r.bytes / 1_048_576.0)} MB")
                    Result.success()
                }
                is Copy.Result.Failed -> {
                    settings.recordResult(false, r.message)
                    // Unreachable now (away from Tailscale, Pi restarting): try again, a few times.
                    if (runAttemptCount < 3 && r.message.startsWith("Couldn't reach")) Result.retry() else Result.success()
                }
            }
        } catch (e: Exception) {
            settings.recordResult(false, "Couldn't make the copy: ${e.message ?: e.javaClass.simpleName}")
            Result.success()
        } finally {
            file.delete()
        }
    }

    companion object {
        private const val WORK = "send-to-pi"
        private const val NOW = "now"

        /** How long after a change the copy goes, so a burst of changes sends once. */
        const val DELAY_SECONDS = 90L

        /**
         * After a change: one send [DELAY_SECONDS] from the first change not yet sent. A send already
         * waiting takes this change too; one already running is followed by another.
         */
        fun afterChange(context: Context) {
            val waiting = runCatching {
                WorkManager.getInstance(context).getWorkInfosForUniqueWork(WORK).get().any { it.state == androidx.work.WorkInfo.State.ENQUEUED }
            }.getOrDefault(false)
            if (!waiting) enqueue(context, DELAY_SECONDS, ExistingWorkPolicy.APPEND_OR_REPLACE, now = false)
        }

        /** "Send now". */
        fun now(context: Context) = enqueue(context, 0, ExistingWorkPolicy.REPLACE, now = true)

        private fun enqueue(context: Context, delay: Long, policy: ExistingWorkPolicy, now: Boolean) {
            val request = OneTimeWorkRequestBuilder<SendWorker>()
                .setInitialDelay(delay, TimeUnit.SECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(androidx.work.workDataOf(NOW to now))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
        }
    }
}
