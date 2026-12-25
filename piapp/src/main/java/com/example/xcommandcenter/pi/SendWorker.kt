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

/**
 * Reads Manage Everything's copies and sends them on: the two website copies to zwaheed.com
 * (§2.101) and, if that is on, the full copy to the Pi (§2.94). On a network failure it tries again later.
 */
class SendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = (applicationContext as PiApp).settings
        val s = settings.current.value
        if (!s.enabled && !inputData.getBoolean(NOW, false)) return@withContext Result.success()
        if (!s.toSite && !s.toPi) {
            settings.recordResult(false, "Nothing to send to: switch on the website or the Pi.")
            return@withContext Result.success()
        }
        val sources = Copy.sources(applicationContext, s.source)
        if (sources.isEmpty()) {
            settings.recordResult(false, "Manage Everything isn't installed.")
            return@withContext Result.success()
        }
        val from = sources.firstOrNull { Copy.allowed(applicationContext, it) }
        if (from == null) {
            settings.recordResult(false, "Manage Everything hasn't allowed this app yet. Open it, Settings, Data sharing, and allow ME Pi.")
            return@withContext Result.success()
        }
        settings.setSource(from)
        val done = mutableListOf<String>()
        var retry = false
        var ok = true
        try {
            if (s.toSite) {
                when (val r = SiteUpload.send(applicationContext, from, s.siteAddress, s.siteKey)) {
                    is SiteUpload.Result.Sent -> done += r.summary
                    is SiteUpload.Result.Failed -> { ok = false; retry = retry || r.retry; done += r.message }
                }
            }
            if (s.toPi) {
                val file = File(applicationContext.cacheDir, "copy.zip")
                try {
                    Copy.read(applicationContext, from, file)
                    when (val r = Copy.upload(s.address, s.code, file)) {
                        is Copy.Result.Sent -> done += "Sent ${"%.1f".format(r.bytes / 1_048_576.0)} MB to the Pi"
                        is Copy.Result.Failed -> {
                            ok = false
                            // Unreachable now (away from Tailscale, Pi restarting): try again, a few times.
                            retry = retry || r.message.startsWith("Couldn't reach")
                            done += r.message
                        }
                    }
                } finally {
                    file.delete()
                }
            }
        } catch (e: SecurityException) {
            ok = false
            done += "Manage Everything hasn't allowed this app yet. Open it, Settings, Data sharing, and allow ME Pi."
        } catch (e: IllegalArgumentException) {
            // An older Manage Everything has no website copies.
            ok = false
            done += "Update Manage Everything to 1.15 or later to send to the website (${e.message})."
        } catch (e: Exception) {
            ok = false
            done += "Couldn't make the copy: ${e.message ?: e.javaClass.simpleName}"
        }
        settings.recordResult(ok, done.joinToString(" · "))
        if (!ok && retry && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object {
        private const val WORK = "send-to-pi" // its old name, so a send already queued keeps its place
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
