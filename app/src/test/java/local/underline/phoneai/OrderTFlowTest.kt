package local.underline.phoneai

import android.Manifest
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * The resting screen's "길 찾아 줘" pressed the way a person does - the app asks where to go, the
 * next sentence (typed here) is the place, and the map button appears; after the first sentence the things to try
 * are gone. Robolectric, not a Fold7 run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ko-rKR-w411dp-h900dp-xxhdpi")
class OrderTFlowTest {
    private fun scale(f: Float) { android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, f) }
    @org.junit.Before fun noMotion() = scale(0f)
    @org.junit.After fun motionBack() = scale(1f)
    private fun idle() = ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    @Test fun wayChipAsksWhereThenOpensTheMapOnThePlace() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        idle()
        val root = a.window.decorView
        val chips = all(root).filterIsInstance<Button>().filter { it.isShown && it.text.toString() in Suggest.CHIPS }
        assertEquals(Suggest.CHIPS, chips.map { it.text.toString() })
        chips.first { it.text.toString() == "길 찾아 줘" }.performClick(); idle()
        val m = androidx.lifecycle.ViewModelProvider(a)[TalkModel::class.java]
        assertTrue(m.said.joinToString("\n") { it.text }, m.said.any { !it.user && it.text == Suggest.WHERE })
        // after the first sentence the things to try are gone
        assertTrue(all(root).filterIsInstance<Button>().none { it.isShown && it.text.toString() in Suggest.CHIPS })
        // the next sentence is the place
        assertTrue(a.onKeyUp(KeyEvent.KEYCODE_SLASH, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SLASH))); idle()
        val box = all(root).filterIsInstance<EditText>().first { it.isShown }
        box.setText("강남역")
        all(root).filterIsInstance<Button>().first { it.isShown && it.text.toString() == "보내기" }.performClick(); idle()
        val mapButton = all(root).filterIsInstance<Button>().filter { it.isShown && it.text.toString().endsWith("열기") }
        assertTrue(all(root).filterIsInstance<Button>().filter { it.isShown }.joinToString { it.text }, mapButton.isNotEmpty())
        assertTrue(m.said.any { it.user && it.text == "강남역" })
    }
}
