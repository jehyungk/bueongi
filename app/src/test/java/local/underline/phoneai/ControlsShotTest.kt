package local.underline.phoneai

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Pictures of the talk screen's controls as a phone would show them - the typing row, the personality
 * dialog and the "more" menu over the dimmed screen (dim amount from the dialog window itself), light and dark, 411x900dp.
 * Runs only when SCREENS_DIR is set. Text is drawn with NanumGothic (ScreensTest explains why); NanumGothic has no medium
 * weight, so medium text (500) is drawn regular in these pictures. Drawn from the app's own code in Robolectric, not a
 * photo of a phone (확인 안 됨 on the Fold7).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ControlsShotTest {
    @org.junit.Before fun setUp() { ParticleOrb.handClock = true; scale(0f) }
    @org.junit.After fun tearDown() = scale(1f)
    private fun scale(f: Float) { android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, f) }

    private val nanum: Pair<Typeface, Typeface> by lazy {
        val dir = System.getenv("NANUM_DIR") ?: (System.getProperty("user.home") + "/.local/share/fonts/nanumgothic")
        val reg = File(dir, "NanumGothic-Regular.ttf"); val bold = File(dir, "NanumGothic-Bold.ttf")
        check(reg.isFile && bold.isFile) { "NanumGothic not found in $dir" }
        Typeface.createFromFile(reg) to Typeface.createFromFile(bold)
    }
    private fun font(v: View) {
        if (v is TextView) {
            val t = v.typeface
            v.typeface = if (t != null && (t.isBold || t.weight >= 600)) nanum.second else nanum.first
            (v.getTag(R.id.lead_px) as? Int)?.let { v.setLineHeight(it) }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) font(v.getChildAt(i))
    }

    private fun shots(tag: String) {
        val dir = System.getenv("SCREENS_DIR") ?: return
        File(dir).mkdirs()
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val v = a.window.decorView
        val w = v.resources.displayMetrics.widthPixels; val h = v.resources.displayMetrics.heightPixels
        fun screen(): Bitmap {
            font(v)
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(a.getColor(R.color.bg)); v.draw(Canvas(it)) }
        }
        fun save(b: Bitmap, name: String) = File(dir, "m3-$tag-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fun overDialog(name: String) {
            val dlg = ShadowAlertDialog.getLatestAlertDialog() ?: return
            val back = screen()
            val dv = dlg.window!!.decorView
            font(dv)
            dv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
            dv.layout(0, 0, dv.measuredWidth, dv.measuredHeight)
            val c = Canvas(back)
            val dim = dlg.window!!.attributes.dimAmount
            c.drawColor(Color.argb((dim * 255).toInt(), 0, 0, 0))
            c.save(); c.translate((w - dv.measuredWidth) / 2f, (h - dv.measuredHeight) / 2f); dv.draw(c); c.restore()
            save(back, name)
            dlg.dismiss()
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        }
        // the resting screen before the first question (things to try above the bottom bar)
        save(screen(), "idle")
        // the typing row (opened with "/" as in the flow test)
        a.onKeyUp(android.view.KeyEvent.KEYCODE_SLASH, android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_SLASH))
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        save(screen(), "typing")
        // the personality dialog
        TalkDialogs.persona(a)
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        overDialog("persona")
        // the "more" menu
        fun all(x: View): List<View> = listOf(x) + if (x is ViewGroup) (0 until x.childCount).flatMap { all(x.getChildAt(it)) } else emptyList()
        all(v).firstOrNull { it.contentDescription?.startsWith("더 보기") == true }?.performClick()
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        val menu = ShadowAlertDialog.getLatestAlertDialog()
        val labels = menu?.listView?.adapter?.let { ad -> (0 until ad.count).map { ad.getItem(it).toString() } } ?: emptyList()
        overDialog("menu")
        // the 설정 group (only when the menu has that row)
        if ("설정" in labels) {
            all(v).firstOrNull { it.contentDescription?.startsWith("더 보기") == true }?.performClick()
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
            ShadowAlertDialog.getLatestAlertDialog()?.let { m -> shadowOf(m).clickOnItem(labels.indexOf("설정")) }
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
            overDialog("settings")
        }
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-xxhdpi") fun controlsLight() = shots("light")
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-night-xxhdpi") fun controlsDark() = shots("dark")
}
