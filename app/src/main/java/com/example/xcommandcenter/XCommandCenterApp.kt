package com.example.xcommandcenter

import android.app.Application
import com.example.xcommandcenter.reminder.Notifications
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class XCommandCenterApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)
        // Opens the database (seeding it on first launch) and makes sure every pending reminder,
        // including seeded ones, has an alarm registered.
        container.applicationScope.launch { container.reminderRepository.rescheduleAll() }
        // Makes sure the daily backup is registered when it is on (an existing registration is kept).
        container.applicationScope.launch { container.autoBackupRepository.schedule() }
        // What has been in the recycle bin longer than the days set goes for good.
        container.applicationScope.launch { container.recycleBin.purge() }
        // Tells an allowed Manage Everything Pi app when the data changes (§2.94).
        container.changeNotice.start()
        // Every task and habit under one plan, the default plans there (§2.106), after every change.
        container.planHomes.start(container.applicationScope)
        // Desktop access stays on until turned off (§2.103): started again if Android stopped it. Android
        // refuses this while the app is in the background, so it may wait for the next reboot or Settings.
        container.applicationScope.launch {
            if (container.desktopAccess.enabled.first()) runCatching { com.example.xcommandcenter.desktop.DesktopService.start(this@XCommandCenterApp) }
        }
    }
}
