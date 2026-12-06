package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.7 add-on 3: screen stays on while talking, the permission list, new global actions with the confirm rule. */
class FullControlTest {
    @Test fun screenStaysOnOnlyWhileTalkingOrLive() {
        assertFalse(Talk.keepAwake(Talk.State.IDLE, live = false))
        listOf(Talk.State.LISTENING, Talk.State.THINKING, Talk.State.SPEAKING).forEach { assertTrue(Talk.keepAwake(it, false)) }
        assertTrue(Talk.keepAwake(Talk.State.IDLE, live = true))
    }

    @Test fun permissionListIsHonest() {
        assertTrue(Perms.ALL.size >= 15)
        assertEquals(Perms.ALL.size, Perms.ALL.map { it.key }.toSet().size)
        Perms.ALL.filter { it.kind == Perms.Kind.RUNTIME }.forEach { assertTrue(it.name, it.permission!!.startsWith("android.permission.")) }
        Perms.ALL.filter { it.kind == Perms.Kind.ACCESSIBILITY || it.kind == Perms.Kind.BATTERY || it.kind == Perms.Kind.SPECIAL }.forEach { assertTrue(it.settingsAction!!.startsWith("android.settings.")) }
        // 3.8: every item can be turned on now; ones no feature uses yet say so
        assertEquals("알림 읽기 · 꺼짐 · 아직 쓰는 곳 없음", Perms.line(Perms.ALL.first { it.key == "listener" }, false))
        assertEquals("모든 파일 · 꺼짐", Perms.line(Perms.ALL.first { it.key == "files" }, false))
        assertEquals("마이크 · 켜짐", Perms.line(Perms.ALL.first { it.key == "mic" }, true))
        assertTrue(Perms.ALL.all { it.why.isNotBlank() })
    }

    @Test fun screenshotAndLockScreen() {
        assertEquals(Control.Kind.SCREENSHOT, Control.parse("화면 캡처해 줘")!!.kind)
        assertFalse(Control.parse("스크린샷 찍어 줘")!!.sensitive)
        val lock = Control.parse("화면 잠가 줘")!!
        assertEquals(Control.Kind.LOCK_SCREEN, lock.kind); assertTrue("locking is confirmed each time", lock.sensitive)
        assertEquals(Picker.Job.CONTROL, Picker.pick("화면 잠가 줘").job)
        assertTrue(Control.canSay().contains("화면 찍기"))
    }
}
