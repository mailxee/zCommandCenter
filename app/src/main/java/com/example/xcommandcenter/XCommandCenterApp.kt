package com.example.xcommandcenter

import android.app.Application
import com.example.xcommandcenter.reminder.Notifications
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
        // Tells an allowed Manage Everything Pi app when the data changes (§2.95).
        container.changeNotice.start()
    }
}
