package com.example.xcommandcenter.pi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Manage Everything's data changed: a copy goes to the Pi a minute or two later, if sending is on. */
class ChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = (context.applicationContext as PiApp).settings
        intent.getStringExtra("authority")?.takeIf { it in Copy.authorities }?.let(settings::setSource)
        if (settings.current.value.enabled) SendWorker.afterChange(context)
    }
}
