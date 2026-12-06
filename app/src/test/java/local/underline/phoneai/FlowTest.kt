package local.underline.phoneai

import android.Manifest
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * 3.3: screen flows without a device (Robolectric): what the person sees after fold/unfold, the reason
 * shown before the microphone is asked for, the keyboard, and the pure pieces they rely on. Not a Fold7 run.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ko-rKR-w411dp-h900dp-xxhdpi")
class FlowTest {
    private fun android.view.View.findViewsWithTextOrDesc(s: String): ArrayList<android.view.View> =
        ArrayList<android.view.View>().also { findViewsWithText(it, s, android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }

    // The light animates every frame; with animations off (like the phone's "remove animations" setting, which the light
    // obeys: ParticleOrb draws once instead of running its clock) the flows run in moments instead of drawing frames.
    private fun scale(f: Float) { android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, f) }
    @org.junit.Before fun noMotion() = scale(0f)
    @org.junit.After fun motionBack() = scale(1f)

    private fun idle() = ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

    @Test fun reasonComesBeforeTheMicrophoneQuestion() {
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        idle()
        val d = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("the app explains first", d)
        val shown = shadowOf(d)
        assertEquals("마이크를 쓸게요", shown.title.toString())
        assertTrue(shown.message.toString().contains("녹음은 남기지 않아요"))
        // No system permission request yet: the person has not pressed "허락하러 가기".
        assertNull(shadowOf(a).lastRequestedPermission)
    }

    @Test fun foldKeepsTheConversation() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val c = Robolectric.buildActivity(TalkActivity::class.java).setup()
        idle()
        val m = androidx.lifecycle.ViewModelProvider(c.get())[TalkModel::class.java]
        m.said += Talk.Said(true, "강남역 가는 길"); m.said += Talk.Said(false, "강남역은 2호선이에요.")
        m.interpretTo = Interpreter.OTHERS.first()
        val before = m.said.toList()
        c.recreate()   // what Android does on fold/unfold or rotation
        idle()
        val m2 = androidx.lifecycle.ViewModelProvider(c.get())[TalkModel::class.java]
        assertTrue("same model after re-making the screen", m === m2)
        assertEquals(before, m2.said.toList()); assertTrue(m2.said.any { it.text == "강남역은 2호선이에요." })
        assertEquals(Interpreter.OTHERS.first(), m2.interpretTo)
    }

    @Test fun escapeAndSpaceKeys() {
        assertEquals(Keys.Act.TALK, Keys.action(KeyEvent.KEYCODE_SPACE, false))
        assertEquals(Keys.Act.TALK, Keys.action(KeyEvent.KEYCODE_ENTER, false))
        assertEquals(Keys.Act.STOP, Keys.action(KeyEvent.KEYCODE_ESCAPE, false))
        assertEquals(Keys.Act.TYPE, Keys.action(KeyEvent.KEYCODE_SLASH, false))
        assertNull(Keys.action(KeyEvent.KEYCODE_SPACE, true))   // Ctrl/Alt/Meta+Space belongs to the system
        assertNull(Keys.action(KeyEvent.KEYCODE_A, false))
    }

    @Test fun ctrlShortcutsAndZoom() {
        assertEquals(Keys.Act.COPY, Keys.ctrl(KeyEvent.KEYCODE_C)); assertEquals(Keys.Act.PASTE, Keys.ctrl(KeyEvent.KEYCODE_V))
        assertEquals(Keys.Act.BIGGER, Keys.ctrl(KeyEvent.KEYCODE_EQUALS)); assertEquals(Keys.Act.SMALLER, Keys.ctrl(KeyEvent.KEYCODE_MINUS))
        assertEquals(20f, Keys.zoom(18f, true), 0f); assertEquals(32f, Keys.zoom(32f, true), 0f); assertEquals(14f, Keys.zoom(14f, false), 0f)
    }

    @Test fun ctrlCCopiesTheLastAnswer() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        idle()
        androidx.lifecycle.ViewModelProvider(a)[TalkModel::class.java].said += Talk.Said(false, "강남역은 2호선이에요.")
        val ev = KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_C, 0, KeyEvent.META_CTRL_ON)
        assertTrue(a.onKeyUp(KeyEvent.KEYCODE_C, ev))
        val clip = a.getSystemService(android.content.ClipboardManager::class.java).primaryClip
        assertEquals("강남역은 2호선이에요.", clip?.getItemAt(0)?.text.toString())
    }

    /**
     * 3.6 (preparing offline interpreting with no internet used to crash the app): airplane mode, then 더 보기 >
     * 인터넷 없이 통역 준비, pressed the way a person does. The app must stay open and say something plain.
     */
    @Test fun offlinePrepInAirplaneModeDoesNotCrash() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        @Suppress("DEPRECATION") shadowOf(cm).setActiveNetworkInfo(null)
        val c = Robolectric.buildActivity(TalkActivity::class.java).setup(); val a = c.get()
        idle()
        a.window.decorView.findViewsWithTextOrDesc("더 보기").first { it.isClickable }.performClick(); idle()
        val menu = ShadowAlertDialog.getLatestAlertDialog()
        val labels = (0 until menu.listView.adapter.count).map { menu.listView.adapter.getItem(it).toString() }
        // the row moved into the 설정 group of the shorter menu: 더 보기 > 설정 > 인터넷 없이 통역 준비
        shadowOf(menu).clickOnItem(labels.indexOf("설정")); idle()
        val settings = ShadowAlertDialog.getLatestAlertDialog()
        val rows = ArrayList<android.view.View>().also { settings.window!!.decorView.findViewsWithText(it, "인터넷 없이 통역 준비", android.view.View.FIND_VIEWS_WITH_TEXT) }
        rows.first { it.isClickable }.performClick(); ShadowLooper.idleMainLooper(8, TimeUnit.SECONDS)
        assertTrue("still open", !a.isFinishing && !a.isDestroyed)
        val m = androidx.lifecycle.ViewModelProvider(a)[TalkModel::class.java]
        assertTrue(m.said.joinToString("\n") { it.text }, m.said.any { it.text.contains("인터넷") || it.text.contains("꾸러미") })
    }

    // control off → the help card with the way to turn it on (not a silent failure); on → the action runs.
    @Test fun controlOffShowsHowToTurnItOn() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        idle()
        ControlService.instance = null
        assertEquals(ControlService.Companion.State.OFF, ControlService.state(a))
        val heard = TalkActivity::class.java.getDeclaredMethod("heard", String::class.java).apply { isAccessible = true }
        heard.invoke(a, "뒤로 가 줘"); idle()
        val d = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(d)
        assertEquals("휴대폰 조종 켜기", shadowOf(d).title.toString())
        assertTrue(shadowOf(d).message.toString().contains("제한된 설정 허용"))
        heard.invoke(a, "와이파이 꺼 줘"); idle()
        val m = androidx.lifecycle.ViewModelProvider(a)[TalkModel::class.java]
        assertTrue(m.said.last().text.startsWith("그건 아직 못 해요"))
    }

    // 3.7: live mode starts the microphone foreground service from the visible screen and stops it again.
    @Test fun liveStartsAndStopsTheService() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        val info = app.packageManager.getServiceInfo(android.content.ComponentName(app, LiveService::class.java), 0)
        assertEquals(android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, info.foregroundServiceType)
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        idle()
        val heard = TalkActivity::class.java.getDeclaredMethod("heard", String::class.java).apply { isAccessible = true }
        heard.invoke(a, "라이브 시작"); idle()
        val m = androidx.lifecycle.ViewModelProvider(a)[TalkModel::class.java]
        assertTrue(m.live)
        assertEquals(LiveService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
        heard.invoke(a, "라이브 끝"); idle()
        assertTrue(!m.live)
        assertEquals(LiveService::class.java.name, shadowOf(app).nextStoppedService?.component?.className)
        // long-press on the mic does the same (the menu stays at five rows)
        a.window.decorView.findViewsWithTextOrDesc("말하기").first { it.isLongClickable }.performLongClick(); idle()
        assertTrue(m.live)
        a.window.decorView.findViewsWithTextOrDesc("말하기").first { it.isLongClickable }.performLongClick(); idle()
        assertTrue(!m.live)
    }

    @Test fun crashRecordKeepsNoWords() {
        val e = IllegalStateException("사용자가 말한 비밀 글", RuntimeException("또 다른 글"))
        val d = CrashLog.describe(e, "main", "2026-11-30T12:00:00Z")
        assertTrue(d.contains("java.lang.IllegalStateException") && d.contains("java.lang.RuntimeException"))
        assertTrue("no message text kept", !d.contains("비밀") && !d.contains("또 다른"))
    }

    @Test fun slashOpensTyping() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        idle()
        val before = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(a.onKeyUp(KeyEvent.KEYCODE_SLASH, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SLASH)))
        idle()
        // the typing row opens on the same screen (no new screen, no dialog)
        assertNull(shadowOf(a).nextStartedActivity)
        assertTrue(ShadowAlertDialog.getLatestAlertDialog() === before)
        // the field is named by its hint (Android Views principles, editable elements)
        fun all(v: android.view.View): List<android.view.View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
        val box = all(a.window.decorView).filterIsInstance<android.widget.EditText>().filter { it.hint?.toString() == "무엇이든 써요" }
        assertTrue(box.isNotEmpty() && box[0].isShown)
    }

    @Test fun savedConversationRoundTrip() {
        val said = listOf(Talk.Said(true, "안녕", "사진 1"), Talk.Said(false, "네, \"안녕\"하세요.\n둘째 줄"))
        assertEquals(said, ChatStore.decode(ChatStore.encode(said)))
        assertEquals(ChatStore.KEEP, ChatStore.decode(ChatStore.encode((1..1000).map { Talk.Said(it % 2 == 0, "$it") })).size)
        assertTrue(ChatStore.decode("망가진 글").isEmpty())
    }

    @Test fun pressSafetyLooksAtTheRealElement() {
        assertNull(Control.refuse("android.widget.Button", true, true, false, "다음", "다음", false))
        assertNotNull(Control.refuse("android.widget.Button", false, true, false, "다음", "다음", false))   // switched off
        assertNotNull(Control.refuse("android.widget.Button", true, false, false, "다음", "다음", false))   // not on screen
        assertNotNull(Control.refuse("android.widget.EditText", true, true, false, "검색", "검색", false))
        // the spoken word was harmless but the element says "결제" inside it → refuse; once confirmed → allowed
        assertNotNull(Control.refuse("android.view.ViewGroup", true, true, false, "다음 1,000원 결제", "다음", false))
        assertNull(Control.refuse("android.view.ViewGroup", true, true, false, "1,000원 결제", "결제", true))
    }
}
