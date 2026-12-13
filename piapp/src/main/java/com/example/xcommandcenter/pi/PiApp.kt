package com.example.xcommandcenter.pi

import android.app.Application
import java.io.File

class PiApp : Application() {
    lateinit var settings: PiSettings
        private set

    override fun onCreate() {
        super.onCreate()
        // A crash is kept, so the next start shows what went wrong (MainActivity) instead of closing again.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { crashFile(this).writeText(android.util.Log.getStackTraceString(e)) }
            previous?.uncaughtException(thread, e)
        }
        settings = PiSettings(this)
    }

    companion object {
        fun crashFile(app: Application) = File(app.filesDir, "last-crash.txt")
    }
}
