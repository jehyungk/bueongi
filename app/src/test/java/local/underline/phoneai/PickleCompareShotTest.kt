package local.underline.phoneai

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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
 * Our screens for the Pickle comparison - the resting screen, a call request (the one confirm before
 * dialing), a way request (the one map button) and interpreting - each reached the way a person would, by saying the
 * sentence (typed here, the typing row stands in for the voice). Runs only when SCREENS_DIR is set; Robolectric, light,
 * 411x900dp, NanumGothic like ControlsShotTest. Not a phone photo.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class PickleCompareShotTest {
    @org.junit.Before fun setUp() { ParticleOrb.handClock = true; scale(0f) }
    @org.junit.After fun tearDown() = scale(1f)
    private fun scale(f: Float) { android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, f) }
    private val nanum: Pair<Typeface, Typeface> by lazy {
        val dir = System.getenv("NANUM_DIR") ?: (System.getProperty("user.home") + "/.local/share/fonts/nanumgothic")
        Typeface.createFromFile(File(dir, "NanumGothic-Regular.ttf")) to Typeface.createFromFile(File(dir, "NanumGothic-Bold.ttf"))
    }
    private fun font(v: View) {
        if (v is TextView) { val t = v.typeface; v.typeface = if (t != null && (t.isBold || t.weight >= 600)) nanum.second else nanum.first; (v.getTag(R.id.lead_px) as? Int)?.let { v.setLineHeight(it) } }
        if (v is ViewGroup) for (i in 0 until v.childCount) font(v.getChildAt(i))
    }
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun run(name: String, sentence: String?, dir: String) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val v = a.window.decorView
        val w = v.resources.displayMetrics.widthPixels; val h = v.resources.displayMetrics.heightPixels
        if (sentence != null) {
            a.onKeyUp(KeyEvent.KEYCODE_SLASH, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SLASH)); ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
            all(v).filterIsInstance<EditText>().first { it.isShown }.setText(sentence)
            all(v).filterIsInstance<Button>().first { it.isShown && it.text.toString() == "보내기" }.performClick()
            ShadowLooper.idleMainLooper(800, TimeUnit.MILLISECONDS)
        }
        font(v)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(a.getColor(R.color.bg)); v.draw(Canvas(it)) }
        ShadowAlertDialog.getLatestAlertDialog()?.takeIf { it.isShowing }?.let { dlg ->
            val dv = dlg.window!!.decorView; font(dv)
            dv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST)); dv.layout(0, 0, dv.measuredWidth, dv.measuredHeight)
            val c = Canvas(bmp); c.drawColor(Color.argb((dlg.window!!.attributes.dimAmount * 255).toInt(), 0, 0, 0))
            c.save(); c.translate((w - dv.measuredWidth) / 2f, (h - dv.measuredHeight) / 2f); dv.draw(c); c.restore()
        }
        File(dir).mkdirs(); File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ShadowAlertDialog.getLatestAlertDialog()?.dismiss()
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-xxhdpi") fun screens() {
        val dir = System.getenv("SCREENS_DIR") ?: return
        run("v-rest", null, dir)
        run("v-call", "010-1234-5678에 전화해서 오늘 저녁 두 명 자리 있는지 물어봐 줘", dir)
        run("v-map", "강남역 가는 길", dir)
        run("v-interp", "영어 통역해 줘", dir)
    }
}
