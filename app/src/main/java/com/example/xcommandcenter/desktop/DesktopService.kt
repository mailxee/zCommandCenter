package com.example.xcommandcenter.desktop

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.xcommandcenter.MainActivity
import com.example.xcommandcenter.R
import com.example.xcommandcenter.XCommandCenterApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps desktop access serving (§2.103) while it is on, with a notification saying where, until
 * it is turned off: Android stops a server in the background otherwise. A Wi-Fi lock keeps the
 * phone answering with the screen off. Started again after a reboot or an update if it was on.
 */
class DesktopService : Service() {
    private val container get() = (application as XCommandCenterApp).container
    private var wifiLock: WifiManager.WifiLock? = null
    private var updates: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            container.applicationScope.launch { container.desktopAccess.setEnabled(false) }
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel(this)
        androidx.core.app.ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        container.desktopServer.start()
        if (wifiLock == null) {
            wifiLock = getSystemService(WifiManager::class.java)?.createWifiLock(
                if (android.os.Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                "ManageEverything:desktop",
            )?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        updates?.cancel()
        updates = container.applicationScope.launch {
            container.desktopServer.status.collect { s ->
                getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(s))
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        updates?.cancel()
        container.desktopServer.stop()
        runCatching { wifiLock?.release() }
        wifiLock = null
        super.onDestroy()
    }

    private fun notification(status: DesktopStatus?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, DesktopService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val text = when {
            status?.error != null -> status.error
            status?.address != null -> "Open ${status.address} on the computer"
            status?.running == true -> "Connect the phone to Wi-Fi to use it from a computer"
            else -> "Starting…"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Desktop access is on")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .addAction(0, "Turn off", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL = "desktop"
        private const val NOTIFICATION_ID = 7031
        private const val ACTION_STOP = "com.example.xcommandcenter.desktop.STOP"

        fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, "Desktop access", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Shown while a computer can open the app over Wi-Fi" },
            )
        }

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DesktopService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DesktopService::class.java))
        }
    }

    /** Starts desktop access again after a reboot or an app update, if it was on. */
    class Restart : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
            val container = (context.applicationContext as XCommandCenterApp).container
            val pending = goAsync()
            container.applicationScope.launch {
                try {
                    if (container.desktopAccess.enabled.first()) runCatching { start(context) }
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
