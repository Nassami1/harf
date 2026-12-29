package app.harf.voice

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class HarfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(MicService.CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) }
        )
        AsrEngine.ensureLoaded(this)
    }
}
