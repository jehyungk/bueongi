package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Multi-step phone control: plan parsing limits and safety marks. No device, no network. */
class MultiStepTest {
    @Test fun goodPlanParsesAndMarksSending() {
        val p = MultiStep.parse("""계획: {"steps":[{"do":"open_app","arg":"카카오톡","expect":"채팅"},{"do":"tap","arg":"엄마","expect":""},{"do":"type","arg":"곧 도착해요","expect":""},{"do":"tap","arg":"전송","expect":""}],"ask":""}""")
        assertEquals(4, p.steps.size)
        assertFalse(p.steps[2].sensitive)
        assertTrue(p.steps[3].sensitive)          // 전송 = sending → own confirm tap
    }

    @Test fun refusesOpenAppLater() = assertTrue(MultiStep.parse("""{"steps":[{"do":"tap","arg":"a","expect":""},{"do":"open_app","arg":"b","expect":""}]}""").steps.isEmpty())

    @Test fun refusesTooManySteps() {
        val s = (1..7).joinToString(",") { """{"do":"back","arg":"","expect":""}""" }
        assertTrue(MultiStep.parse("""{"steps":[$s]}""").steps.isEmpty())
    }

    @Test fun refusesUnknownStepAndGarbage() {
        assertTrue(MultiStep.parse("""{"steps":[{"do":"install","arg":"x"}]}""").steps.isEmpty())
        assertEquals("계획을 읽지 못했어요.", MultiStep.parse("안 돼요").ask)
    }

    @Test fun modelAskIsPassedOn() = assertEquals("어느 계좌인가요?", MultiStep.parse("""{"steps":[],"ask":"어느 계좌인가요?"}""").ask)

    @Test fun neverTypesPinLikeText() = assertTrue(MultiStep.parse("""{"steps":[{"do":"type","arg":"비밀번호 1234","expect":""}]}""").steps.isEmpty())

    @Test fun secretFields() {
        assertTrue(MultiStep.secretField("com.bank:id/card_number", false))
        assertTrue(MultiStep.secretField("이름", true))
        assertFalse(MultiStep.secretField("메시지 입력", false))
    }

    @Test fun deleteIsSensitive() = assertTrue(MultiStep.sensitive("사진 삭제"))

    @Test fun pickerRoutesMultiSentences() {
        assertTrue(MultiStep.looksMulti("카카오톡 열어서 엄마한테 곧 도착해요 보내 줘"))
        assertEquals(Picker.Job.CONTROL, Picker.pick("카카오톡 열어서 엄마한테 곧 도착해요 보내 줘").job)
        assertEquals(Picker.Job.ASK, Picker.pick("일본어 알려줘").job)
    }
}
