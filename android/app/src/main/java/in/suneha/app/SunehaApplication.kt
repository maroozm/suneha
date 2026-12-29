package `in`.suneha.app

import android.app.Application
import `in`.suneha.app.notifications.NotificationHelper
import `in`.suneha.app.notifications.NoticeSyncWorker

class SunehaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        NoticeSyncWorker.schedule(this)
    }
}
