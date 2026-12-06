package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phone control: sentence → one fixed action; money/messages/calls marked for a confirm tap. No device. */
class ControlTest {
    @Test fun globalActions() {
        assertEquals(Control.Kind.HOME, Control.parse("홈으로 가 줘")!!.kind)
        assertEquals(Control.Kind.BACK, Control.parse("뒤로 가 줘")!!.kind)
        assertEquals(Control.Kind.NOTIFICATIONS, Control.parse("알림창 보여 줘")!!.kind)
        assertEquals(Control.Kind.SCROLL_DOWN, Control.parse("조금 내려 줘")!!.kind)
    }

    @Test fun openApp() {
        val a = Control.parse("카카오톡 열어 줘")!!
        assertEquals(Control.Kind.OPEN_APP, a.kind); assertEquals("카카오톡", a.arg); assertFalse(a.sensitive)
    }

    @Test fun clickAndSensitive() {
        val a = Control.parse("보내기 눌러 줘")!!
        assertEquals(Control.Kind.CLICK, a.kind); assertEquals("보내기", a.arg); assertTrue(a.sensitive)
        val b = Control.parse("확인 버튼 눌러")!!
        // 3.2: a bare "확인" can finalise what the screen asked, so it now needs a confirm tap too.
        assertEquals("확인", b.arg); assertTrue(b.sensitive)
        assertTrue(Control.parse("결제하기를 눌러 줘")!!.sensitive)
    }

    @Test fun nothingToDo() = assertNull(Control.parse("오늘 날씨 어때"))

    @Test fun appMatch() {
        val labels = listOf("카카오맵", "카카오톡", "Chrome", "설정")
        assertEquals(1, Control.matchApp("카카오톡", labels))
        assertEquals(2, Control.matchApp("chrome", labels))
        assertEquals(-1, Control.matchApp("없는앱", labels))
    }

    @Test fun pickerRoutesControlButNotMapOrAsk() {
        assertEquals(Picker.Job.CONTROL, Picker.pick("카카오톡 열어 줘").job)
        assertEquals(Picker.Job.MAP, Picker.pick("지도 열어 줘").job)
        assertEquals(Picker.Job.ASK, Picker.pick("일본어 알려줘").job)
    }
}
