package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a screen reader hears about the light (LightWords). */
class LightWordsTest {
    @Test fun everyStateHasItsOwnWordsAndAction() {
        val states = Talk.State.values()
        assertEquals(states.size, states.map { LightWords.state(it) }.toSet().size)
        assertEquals(states.size, states.map { LightWords.action(it) }.toSet().size)
        // "Avoid redundancies in descriptions": no word for the kind of control, TalkBack says that itself
        states.forEach { s ->
            listOf(LightWords.state(s), LightWords.action(s), LightWords.describe(s)).forEach { w ->
                assertFalse(w, Regex("버튼|단추|button", RegexOption.IGNORE_CASE).containsMatchIn(w))
            }
        }
    }

    @Test fun descriptionIsNameStateShapeAndUnspokenLine() {
        assertEquals("인공지능, 듣는 중", LightWords.describe(Talk.State.LISTENING))
        assertEquals("인공지능, 말하는 중, 사람 옆얼굴 모양", LightWords.describe(Talk.State.SPEAKING, "사람 옆얼굴"))
        // 3.8 word shapes arrive with "모양" already (TalkActivity.showWord): said once, not "고양이 모양 모양".
        assertEquals("인공지능, 쉬는 중, 고양이 모양", LightWords.describe(Talk.State.IDLE, "고양이 모양"))
        assertEquals("인공지능, 쉬는 중, 자동차 모양", LightWords.describe(Talk.State.IDLE, " 자동차 "))
        assertEquals("인공지능, 쉬는 중. 멈췄어요.", LightWords.describe(Talk.State.IDLE, null, "멈췄어요."))
    }

    @Test fun announcesOnlyWhileThePhoneIsSilent() {
        assertTrue(LightWords.announce(Talk.State.LISTENING, voiceComing = false))
        assertTrue(LightWords.announce(Talk.State.THINKING, voiceComing = false))
        assertTrue(LightWords.announce(Talk.State.IDLE, voiceComing = false))
        assertFalse(LightWords.announce(Talk.State.SPEAKING, voiceComing = false))
        assertFalse(LightWords.announce(Talk.State.THINKING, voiceComing = true))
    }
}
