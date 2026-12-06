package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.6: four breakages seen on the Fold7 with 3.5, each played
 * back on the build computer. These are stand-ins (no microphone, no speaker, no network switch here); 실기 확인 안 됨.
 */
class RealUseTest {
    // Offline interpreting prep: with no internet the app must not start a download that waits for Wi-Fi.
    @Test fun offlinePrepNeverWaitsForWifi() {
        assertEquals(Offline.Prep.NO_NET, Offline.plan(online = false, wifi = false))
        assertEquals(Offline.Prep.NO_NET, Offline.plan(online = false, wifi = true))    // Wi-Fi joined but no internet
        assertEquals(Offline.Prep.ASK_DATA, Offline.plan(online = true, wifi = false))  // mobile data: ask first
        assertEquals(Offline.Prep.WIFI, Offline.plan(online = true, wifi = true))
        assertTrue(Offline.ANSWER_MS in 1..10_000)   // a measure that never answers is cut off, not waited for
    }

    // Cut off mid-sentence: a breath in the middle of a sentence is not the end of the turn.
    @Test fun aBreathMidSentenceWaitsForMore() {
        assertTrue(Talk.Listen.maybeMore("강남역에서 내려서"))
        assertTrue(Talk.Listen.maybeMore("내일 아침에 버스 타고"))
        assertTrue(Talk.Listen.maybeMore("엄마한테 문자로"))
    }

    @Test fun aFinishedSentenceGoesAtOnce() {
        listOf("강남역 가는 길 알려 줘", "지금 몇 시예요", "오늘 비 와?", "고마워", "네", "그만", "사진 보내.").forEach {
            assertFalse(it, Talk.Listen.maybeMore(it))
        }
        assertTrue(Talk.Listen.MAX_MORE in 1..3 && Talk.Listen.MORE_WAIT_MS in 500..3_000)
    }

    // Answer stopped by its own echo: the phone's own voice coming back must not count as a person.
    @Test fun ownVoiceEchoDoesNotStopTheAnswer() {
        assertFalse("off unless turned on", BargeIn.DEFAULT_ON)
        val quietRoom = List(15) { 0.01f }
        // echo of the app's voice after the echo canceller: 4× the room, in syllable bursts, for 4 seconds
        val echo = List(200) { if ((it / 6) % 2 == 0) 0.04f else 0.015f }
        val o = BargeIn.Onset()
        assertFalse((quietRoom + echo).any { o.feed(it) })
        // a louder echo burst shorter than 0.4 s does not count either
        val o2 = BargeIn.Onset()
        assertFalse((quietRoom + List(15) { 0.2f } + List(10) { 0.01f }).any { o2.feed(it) })
    }

    @Test fun aRealPersonStillCuts() {
        val o = BargeIn.Onset()
        assertTrue((List(15) { 0.01f } + List(25) { 0.12f }).any { o.feed(it) })   // 0.5 s of a clear voice
    }

    // Phone control: asks outside what control can do get an honest answer, not a wrong try.
    @Test fun controlSaysWhatItCannotDo() {
        listOf("와이파이 꺼 줘", "블루투스 켜 줘", "소리 키워 줘", "밝기 올려 줘").forEach {
            assertTrue(it, Control.cannot(it) != null)
            assertEquals(it, Picker.Job.CONTROL, Picker.pick(it).job)
        }
        assertEquals(null, Control.cannot("유튜브 켜 줘"))          // opening an app is in the list
        assertEquals(null, Control.cannot("와이파이 비밀번호 알려 줘")) // a question, not a switch
        assertTrue(Control.asksWhatCan("휴대폰 조종 뭐 할 수 있어?"))
        assertEquals(Picker.Job.CONTROL, Picker.pick("조종 뭐 돼?").job)
        assertTrue(Control.canSay().contains("앱 열기") && Control.canSay().contains("매번 물어봐요"))
    }
}
