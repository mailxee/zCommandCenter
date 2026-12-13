package com.example.xcommandcenter.pi

import android.app.Application

class PiApp : Application() {
    lateinit var settings: PiSettings
        private set

    override fun onCreate() {
        super.onCreate()
        settings = PiSettings(this)
    }
}
