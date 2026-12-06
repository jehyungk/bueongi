package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One-screen voice conversation: request shape with attachments, model choice, speakable text. No network. */
class TalkTest {
    private val img = Talk.Attachment("a.jpg", Talk.Attachment.Kind.IMAGE, "QUJD")
    private val pdf = Talk.Attachment("b.pdf", Talk.Attachment.Kind.PDF, "JVBERi0=")

    @Test fun thisTurnCarriesAttachmentsThenText() {
        val o = JSONObject(Talk.body(emptyList(), "이게 뭐야?", listOf(img, pdf), Router.SONNET_MED, false))
        val c = o.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("image", c.getJSONObject(0).getString("type"))
        assertEquals("document", c.getJSONObject(1).getString("type"))
        assertEquals("application/pdf", c.getJSONObject(1).getJSONObject("source").getString("media_type"))
        assertEquals("이게 뭐야?", c.getJSONObject(2).getString("text"))
        assertTrue(o.getString("system").contains("read aloud"))
        assertFalse(o.has("cache_control"))
    }

    @Test fun historyKeepsNotesNotFiles() {
        val h = listOf(Talk.Said(true, "봐 줘", Talk.note(listOf(img))), Talk.Said(false, "사과예요"))
        val m = JSONObject(Talk.body(h, "더 알려 줘", emptyList(), Router.HAIKU_LOW, true)).getJSONArray("messages")
        assertEquals("봐 줘 [붙인 것: a.jpg]", m.getJSONObject(0).getString("content"))
        assertEquals(3, m.length())
    }

    @Test fun historyStartsWithUser() {
        val h = listOf(Talk.Said(false, "안녕하세요"), Talk.Said(true, "응"), Talk.Said(false, "네"))
        val m = JSONObject(Talk.body(h, "다음", emptyList(), Router.HAIKU_LOW, false)).getJSONArray("messages")
        assertEquals("user", m.getJSONObject(0).getString("role"))
    }

    @Test fun picturesNeedAtLeastSonnet() {
        assertEquals("claude-haiku-5-5", Talk.choose("뭐야?", false, 0).choice!!.id)
        assertEquals("claude-sonnet-5-5", Talk.choose("뭐야?", true, 0).choice!!.id)
    }

    @Test fun speakableDropsMarks() {
        assertEquals("제목 첫째 둘째", Talk.speakable("# 제목\n- 첫째\n- **둘째** https://x.y"))
    }

    @Test fun japaneseRequestStaysInThisScreenAsAsk() {
        // "일본어 알려줘" must be answered here by voice, not open another screen.
        assertEquals(Picker.Job.ASK, Picker.pick("일본어 알려줘").job)
    }
}
