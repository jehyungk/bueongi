package local.underline.phoneai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * 3.9: a small foreground service that keeps
 * 부엉이 ready all day — started when the person turns it on (settings or by voice) and again after the phone restarts
 * ([Boot]), restarted by the system if it is killed (START_STICKY). Its notification has "라이브 시작" (opens the app and
 * starts the hands-free talk, because the microphone can only be started from the visible app) and "멈춤".
 * Official limits (developer.android.com, read 2026-12-01): "Apps that target Android 12 (API level 31) or higher can't
 * start foreground services while the app is running in the background" with exemptions including the boot broadcast;
 * from BOOT_COMPLETED "you cannot launch a `microphone` foreground service … with a few exceptions" (service-types page),
 * so this service is of type specialUse (no microphone) and declares why in PROPERTY_SPECIAL_USE_FGS_SUBTYPE. Whether
 * One UI 9 on the Fold7 still stops it with its own battery rules is 확인 안 됨 — 권한 한눈에 has "배터리 최적화 제외".
 */
class GuardService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACT_DECLINE) { getSystemService(NotificationManager::class.java)?.cancel(RING_ID); return START_STICKY }
        if (intent?.action == ACTION_STOP) {
            setOn(this, false)
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY
        }
        if (!isOn(this)) { stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CHANNEL, "부엉이 곁에 있음", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 30, Intent(this, TalkActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val live = PendingIntent.getActivity(this, 31, Intent(this, TalkActivity::class.java).setAction(ACT_LIVE)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 32, Intent(this, GuardService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("${Owl.NAME}가 곁에 있어요").setContentText("누르면 열려요. 라이브 시작을 누르면 바로 들어요.")
            .setContentIntent(open).setOngoing(true).setPriority(NotificationCompat.PRIORITY_MIN)
            .addAction(0, "라이브 시작", live).addAction(0, "멈춤", stop).build()
        try { startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) } catch (e: Throwable) { stopSelf(); return START_NOT_STICKY }
        if (!polling) { polling = true; handler.post(poll) }
        return START_STICKY
    }

    // ---------------- 3.9 총괄이 부르기 (CallUser) ----------------

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var polling = false
    private val poll = object : Runnable {
        override fun run() {
            pool.execute { try { checkCalls() } catch (e: Throwable) {} }
            handler.postDelayed(this, CallUser.EVERY_MS)
        }
    }

    override fun onDestroy() { polling = false; handler.removeCallbacks(poll); pool.shutdown(); super.onDestroy() }

    /** Reads the call file (CallUser.PATH, If-None-Match) and rings for a new row. Nothing without the person's GitHub read key. */
    private fun checkCalls() {
        val token = Coordinator.token(this) ?: return
        val p = getSharedPreferences("call_user", MODE_PRIVATE)
        val r = GitHubReader(Coordinator.OWNER, Coordinator.REPO).read(token, CallUser.PATH, etag = p.getString("etag", null))
        if (r.unchanged || !r.ok || r.text == null) return
        val seen = if (p.contains("seen")) p.getStringSet("seen", emptySet())!!.toSet() else null
        val (ring, keep) = CallUser.due(CallUser.rows(r.text), seen, java.time.Instant.now())
        // a row waiting for the morning keeps the file "changed", so the ETag is kept only when nothing waits
        val waiting = CallUser.rows(r.text).any { it.key !in keep }
        p.edit().putStringSet("seen", keep).putString("etag", if (waiting) null else r.etag).apply()
        ring.lastOrNull()?.let { ring(it) }
    }

    /** Rings like an incoming call: full-screen intent, ringtone, 받기 / 거절. */
    private fun ring(row: CallUser.Row) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val sound = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
        nm.createNotificationChannel(NotificationChannel(RING_CHANNEL, "총괄이 부를 때", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(sound, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
            enableVibration(true)
        })
        fun pi(action: String, code: Int) = PendingIntent.getActivity(this, code, Intent(this, TalkActivity::class.java).setAction(action)
            .putExtra(EXTRA_LINE, CallUser.spoken(row)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val answer = pi(ACT_ANSWER, 34)
        val decline = PendingIntent.getService(this, 35, Intent(this, GuardService::class.java).setAction(ACT_DECLINE), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, RING_CHANNEL).setSmallIcon(R.drawable.ic_call)
            .setContentTitle("총괄이 불러요" + if (row.urgent) " · 급함" else "").setContentText(row.text)
            .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(answer, true).setOngoing(true).setTimeoutAfter(60_000)
            .addAction(0, "받기", answer).addAction(0, "거절", decline).build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        try { nm.notify(RING_ID, n) } catch (e: SecurityException) {}
    }

    /** After the phone restarts: start again if the person had it on. */
    class Boot : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_BOOT_COMPLETED && isOn(c)) start(c)
        }
    }

    companion object {
        const val CHANNEL = "guard"
        const val ID = 41
        const val ACTION_STOP = "local.underline.phoneai.GUARD_STOP"
        const val ACT_LIVE = "local.underline.phoneai.LIVE"
        const val ACT_ANSWER = "local.underline.phoneai.RING_ANSWER"
        const val ACT_DECLINE = "local.underline.phoneai.RING_DECLINE"
        const val EXTRA_LINE = "line"
        const val RING_CHANNEL = "ring"
        const val RING_ID = 42
        private fun prefs(c: Context) = c.getSharedPreferences("voice", Context.MODE_PRIVATE)
        fun isOn(c: Context) = prefs(c).getBoolean("guard", false)
        fun setOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean("guard", on).apply()
        fun start(c: Context) = try { c.startForegroundService(Intent(c, GuardService::class.java)); true } catch (e: Throwable) { false }
        fun stop(c: Context) { setOn(c, false); c.stopService(Intent(c, GuardService::class.java)) }
    }
}
