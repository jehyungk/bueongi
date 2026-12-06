package local.underline.phoneai

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.content.ContextCompat

/**
 * 3.8: whether each [Perms] item is on now, and the settings page that turns it on. Reads only; never grants. Checks are
 * the platform's own: Settings.canDrawOverlays, Settings.System.canWrite, Environment.isExternalStorageManager,
 * AlarmManager.canScheduleExactAlarms, NotificationManager.isNotificationPolicyAccessGranted / canUseFullScreenIntent,
 * PackageManager.canRequestPackageInstalls, AppOpsManager for usage access, the enabled notification listeners.
 */
object PermState {
    fun on(c: Context, i: Perms.Item): Boolean? = try {
        when (i.kind) {
            Perms.Kind.RUNTIME, Perms.Kind.ADB -> i.permission?.let { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }
            Perms.Kind.ACCESSIBILITY -> ControlService.state(c) == ControlService.Companion.State.ON
            Perms.Kind.BATTERY -> c.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName)
            Perms.Kind.SPECIAL -> when (i.key) {
                "overlay" -> Settings.canDrawOverlays(c)
                "write" -> Settings.System.canWrite(c)
                "files" -> Environment.isExternalStorageManager()
                "alarm" -> c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms()
                "dnd" -> c.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted
                "install" -> c.packageManager.canRequestPackageInstalls()
                "fullscreen" -> if (Build.VERSION.SDK_INT >= 34) c.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() else true
                "usage" -> c.getSystemService(AppOpsManager::class.java)?.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
                "listener" -> c.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(ComponentName(c, NoticeListener::class.java))
                else -> null
            }
            Perms.Kind.RESTRICTED, Perms.Kind.NOT_BUILT -> null
        }
    } catch (e: Throwable) { null }

    /** The page that turns [i] on (this app's own row when the page takes one). */
    fun intent(c: Context, i: Perms.Item): Intent {
        val action = i.settingsAction ?: Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        val pkg = i.withPackage || i.kind == Perms.Kind.RESTRICTED || i.kind == Perms.Kind.RUNTIME
        return Intent(if (i.kind == Perms.Kind.RUNTIME) Settings.ACTION_APPLICATION_DETAILS_SETTINGS else action).apply {
            if (pkg) data = Uri.fromParts("package", c.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

/**
 * The service Android lists under "알림 읽기" (notification access). 3.8 only declares it so the person can turn the access
 * on; it reads nothing yet (Perms says "아직 쓰는 곳 없음").
 */
class NoticeListener : NotificationListenerService()
