package local.underline.phoneai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * 3.7: keeps a live conversation going when the
 * screen goes off or another app is in front, with an ongoing notification that has a 멈춤 button.
 * Official pages (developer.android.com, read 2026-11-30):
 *  - "Foreground service types": microphone — "Permission to declare in your manifest: FOREGROUND_SERVICE_MICROPHONE",
 *    "Request and be granted the RECORD_AUDIO runtime permission.", and "you cannot create a microphone foreground service
 *    while your app is in the background".
 *  - "Restrictions on starting a foreground service from the background": "you must call Context.startForegroundService()
 *    or Context.bindService() while your app has a visible activity" → the app starts this only from a tap on its screen.
 *  - "Launch a foreground service": startForegroundService(), then the service calls ServiceCompat.startForeground() with
 *    the declared type; "The status bar notification must use a priority of PRIORITY_LOW or higher."
 *  - "Stop a foreground service": "The service can call its own stopSelf() method" and "its notification is removed".
 * Only the microphone type: the camera stays tied to the visible screen (CameraX follows the screen's lifecycle), so in the
 * background the live talk goes on by voice only. Whether the phone's speech recognizer keeps listening with the screen
 * off is not confirmed on a device.
 */
class LiveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            try { onStopTap?.invoke() } catch (e: Throwable) {}
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CHANNEL, "라이브 대화", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, TalkActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, LiveService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("라이브 대화 중")
            .setContentText("화면을 꺼도 계속 들어요. 멈추려면 멈춤을 눌러요.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "멈춤", stop)
            .build()
        try {
            ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Throwable) {
            // e.g. started while not allowed: no live in the background, the screen still works.
            try { onStopTap?.invoke() } catch (x: Throwable) {}
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        const val ACTION_STOP = "local.underline.phoneai.LIVE_STOP"
        private const val CHANNEL = "live"
        private const val ID = 7
        /** Set by the talk screen: what to do when the person presses 멈춤 on the notification. */
        @Volatile var onStopTap: (() -> Unit)? = null
    }
}
