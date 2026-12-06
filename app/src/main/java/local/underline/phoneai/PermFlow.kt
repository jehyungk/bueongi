package local.underline.phoneai

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * 3.8 "권한 한눈에" with "모두 켜기": every [Perms] item with its state, and
 * one row that (1) asks for all runtime permissions in one system dialog run — then once more for those Android only
 * gives after another (background location after fine location) — and (2) walks through each special-access settings page
 * one by one ("다음: …", 설정 열기 / 건너뛰기 / 그만), saying "N개 중 M개 켜짐" at the end. The person taps every grant;
 * the app only opens the pages. Computer-only items show the owner's own `adb shell pm grant` line to copy.
 * Created as a field of the activity (the permission launcher must be registered before the activity starts).
 */
class PermFlow(private val a: ComponentActivity, private val tell: (String) -> Unit) {
    private var queue = ArrayDeque<Perms.Item>()
    private var waiting = false          // a settings page is open; continue when the person comes back
    private var askedAfter = false

    private val ask = a.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        val more = Perms.toAsk(Build.VERSION.SDK_INT, granted())
        if (!askedAfter && more.isNotEmpty() && more.all { p -> Perms.ALL.first { it.permission == p }.after != null }) {
            askedAfter = true; launch(more)
            return@registerForActivityResult
        }
        startPages()
    }

    private fun granted(): Set<String> = Perms.ALL.mapNotNull { it.permission }
        .filter { ContextCompat.checkSelfPermission(a, it) == PackageManager.PERMISSION_GRANTED }.toSet()

    private fun launch(list: List<String>) { try { ask.launch(list.toTypedArray()) } catch (e: Throwable) { startPages() } }

    fun count(): String = Perms.count(Build.VERSION.SDK_INT) { PermState.on(a, it) }

    /** The list screen. */
    fun show() {
        val sdk = Build.VERSION.SDK_INT
        val items = Perms.ALL.filter { it.minSdk <= sdk }
        val rows = listOf("모두 켜기 · " + count()) + items.map { Perms.line(it, PermState.on(a, it)) }
        AlertDialog.Builder(a).setTitle("권한 한눈에").setItems(rows.toTypedArray()) { _, i ->
            if (i == 0) { allOn(); return@setItems }
            open(items[i - 1])
        }.setNegativeButton("닫기", null).show().let(Ui::m3)
    }

    /** One item: ask, open its page, or show how to turn it on from a computer. */
    fun open(it: Perms.Item) {
        when (it.kind) {
            Perms.Kind.NOT_BUILT -> tell("${it.name}: ${it.why}.")
            Perms.Kind.ADB -> adb(it)
            Perms.Kind.RUNTIME -> {
                tell("${it.name}: ${it.why}.")
                if (PermState.on(a, it) == true) return
                val p = checkNotNull(it.permission)
                // asked before and refused for good → the system shows no dialog; the app details page is the way
                if (Perms.toAsk(Build.VERSION.SDK_INT, granted()).contains(p)) launch(listOf(p)) else a.startActivity(PermState.intent(a, it))
            }
            else -> { tell("${it.name}: ${it.why}."); try { a.startActivity(PermState.intent(a, it)) } catch (e: Throwable) { a.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) } }
        }
    }

    private fun adb(it: Perms.Item) {
        val line = Perms.adbLine(it, a.packageName) ?: return
        if (PermState.on(a, it) == true) { tell("${it.name}은 켜져 있어요."); return }
        AlertDialog.Builder(a).setTitle("${it.name} · 컴퓨터로만 켤 수 있음")
            .setMessage("휴대폰 안에서는 켤 수 없는 권한이에요. 휴대폰 주인이 자기 컴퓨터에 휴대폰을 USB로 잇고(개발자 옵션의 USB 디버깅) 아래 한 줄을 넣으면 켜져요. 이 앱이 스스로 켜지는 않아요.\n\n$line\n\n${it.why}")
            .setPositiveButton("한 줄 복사") { _, _ -> a.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("adb", line)) }
            .setNegativeButton("닫기", null).show().let(Ui::m3)
    }

    /** Step 1: every runtime permission in one go; step 2 follows in the result. */
    fun allOn() {
        askedAfter = false
        val list = Perms.toAsk(Build.VERSION.SDK_INT, granted())
        if (list.isEmpty()) startPages() else launch(list)
    }

    private fun startPages() {
        queue = ArrayDeque(Perms.pages(Build.VERSION.SDK_INT).filter { PermState.on(a, it) != true })
        next()
    }

    /** Step 2: the next settings page, one at a time. */
    fun next() {
        if (a.isFinishing) return
        val it = queue.removeFirstOrNull() ?: run { tell("권한: " + count() + ". 컴퓨터로만 켤 수 있는 것은 권한 한눈에서 볼 수 있어요."); return }
        AlertDialog.Builder(a).setTitle("다음: ${it.name}").setMessage(it.why + "\n\n설정 화면에서 이 앱을 켜고 돌아오면 다음으로 넘어가요. 남은 화면 ${queue.size}개.")
            .setPositiveButton("설정 열기") { _, _ -> waiting = true; try { a.startActivity(PermState.intent(a, it)) } catch (e: Throwable) { waiting = false; next() } }
            .setNeutralButton("건너뛰기") { _, _ -> next() }
            .setNegativeButton("그만") { _, _ -> queue.clear(); tell("권한: " + count() + ".") }
            .setCancelable(false).show().let(Ui::m3)
    }

    /** The activity came back to the front: carry on after a settings page. */
    fun resumed() { if (waiting) { waiting = false; next() } }
}
