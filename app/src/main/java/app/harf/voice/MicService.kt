package app.harf.voice

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Short-lived foreground service that keeps microphone access while you dictate into another app. */
class MicService : Service() {
    companion object {
        const val CHANNEL = "listening"
        private var onReady: (() -> Unit)? = null

        fun begin(ctx: Context, ready: () -> Unit) {
            onReady = ready
            try {
                ctx.startForegroundService(Intent(ctx, MicService::class.java))
            } catch (t: Throwable) {
                // could not start (rare) — record anyway
                onReady = null
                ready()
            }
        }

        fun end(ctx: Context) {
            ctx.stopService(Intent(ctx, MicService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_listening))
            .setColor(0xFF7C4DFF.toInt())
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(1, n)
            }
        } catch (_: Throwable) {
        }
        onReady?.invoke()
        onReady = null
        return START_NOT_STICKY
    }
}
