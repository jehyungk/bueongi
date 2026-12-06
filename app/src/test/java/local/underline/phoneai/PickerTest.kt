package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-box home picks the job from ordinary words (1.2). */
class PickerTest {
    private fun job(s: String) = Picker.pick(s).job

    @Test fun picksEachJob() {
        assertEquals(Picker.Job.INTERPRET, job("일본어로 통역해 줘"))
        assertEquals(Picker.Job.INTERPRET, job("멕시코 사람이랑 대화하고 싶어"))
        assertEquals(Picker.Job.CAMERA, job("이게 뭔지 봐 줘"))
        assertEquals(Picker.Job.TASK, job("이번 주 할 일 정리해 줘"))
        assertEquals(Picker.Job.HANDOVER, job("영어로 편지 써 줘"))
        assertEquals(Picker.Job.CODE, job("앱 고쳐서 통역 기본을 일본어로"))
        assertEquals(Picker.Job.ASK, job("내일 서울 날씨 어때?"))
    }

    @Test fun languageFromWords() {
        assertEquals("ja-JP", Picker.pick("일본어로 통역해 줘").lang?.tag)
        assertEquals("es-MX", Picker.language("멕시코 사람")?.tag)
        assertEquals("id-ID", Picker.language("인도네시아어로 말해 줘")?.tag)
        assertEquals("zh-CN", Picker.language("중국어 통역")?.tag)
        assertEquals("en-GB", Picker.language("영국 사람이랑 얘기")?.tag)
        assertNull(Picker.language("내일 날씨"))
    }

    @Test fun saysWhy() {
        val p = Picker.pick("일본어로 통역해 줘")
        assertTrue(p.why, p.why.contains("통역") && p.why.contains("일본어"))
        assertTrue(Picker.pick("뭐든").why.contains("묻기"))
    }
}
