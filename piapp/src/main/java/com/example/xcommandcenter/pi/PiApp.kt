package com.example.xcommandcenter.pi

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import java.io.File

/** WorkManager starts on first use (not at launch), so a problem there can't stop the app opening. */
class PiApp : Application(), Configuration.Provider {
    lateinit var settings: PiSettings
        private set

    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Set before anything else starts: a crash is kept, so the next start shows what went wrong
        // (MainActivity) instead of closing again.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { File(base.filesDir, CRASH).writeText(android.util.Log.getStackTraceString(e)) }
            previous?.uncaughtException(thread, e)
        }
    }

    override fun onCreate() {
        super.onCreate()
        settings = PiSettings(this)
    }

    companion object {
        private const val CRASH = "last-crash.txt"

        fun crashFile(app: Application) = File(app.filesDir, CRASH)
    }
}
