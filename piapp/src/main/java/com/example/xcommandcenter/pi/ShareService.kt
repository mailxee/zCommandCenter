package com.example.xcommandcenter.pi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Shares the Pi installer ([CodeServer]) as a foreground service, with a notification, so it keeps
 * answering while another app is on screen (Termux, a browser with Raspberry Pi Connect): Android
 * pauses apps in the background. It stops by itself after [LIMIT_MS].
 */
class ShareService : Service() {
    data class State(val on: Boolean = false, val log: String? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: CodeServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE, notification(), type) else startForeground(NOTE, notification())
        if (server == null) {
            val code = (application as PiApp).settings.current.value.code
            try {
                server = CodeServer(applicationContext, code).also { s -> s.start(scope) { msg -> state.value = state.value.copy(log = msg) } }
                state.value = State(on = true)
                scope.launch { delay(LIMIT_MS); stopSelf() }
            } catch (e: Exception) {
                state.value = State(on = false, log = "✖ Couldn't start sharing: ${e.message}")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        scope.cancel()
        state.value = state.value.copy(on = false)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "Sharing with the Pi", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ShareService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Sharing the Pi installer")
            .setContentText("Run the command on the Pi. Stops by itself in 30 minutes.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "share"
        private const val NOTE = 1
        private const val STOP = "stop"
        private const val LIMIT_MS = 30 * 60_000L

        private val state = MutableStateFlow(State())
        val current: StateFlow<State> = state

        fun start(context: Context) {
            state.value = State(on = true)
            context.startForegroundService(Intent(context, ShareService::class.java))
        }

        fun stop(context: Context) = context.startService(Intent(context, ShareService::class.java).setAction(STOP))
    }
}
