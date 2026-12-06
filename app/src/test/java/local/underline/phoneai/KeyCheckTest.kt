package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key self-check: tiny request and plain-Korean verdicts. No network. */
class KeyCheckTest {
    @Test fun tinyRequest() {
        val o = JSONObject(KeyCheck.body())
        assertEquals("claude-haiku-5-5", o.getString("model"))
        assertEquals("low", o.getJSONObject("output_config").getString("effort"))
        assertTrue(o.getInt("max_tokens") <= 300)
    }

    @Test fun verdicts() {
        assertTrue(KeyCheck.verdict(false, null).startsWith("아직 열쇠가 없어요"))
        assertTrue(KeyCheck.verdict(true, ClaudeApi.Reply(true, "네")).startsWith("열쇠가 잘 돼요"))
        assertTrue(KeyCheck.verdict(true, ClaudeApi.parse(401, """{"type":"error","error":{"message":"invalid x-api-key"}}""")).startsWith("열쇠가 맞지 않아요"))
        assertTrue(KeyCheck.verdict(true, ClaudeApi.parse(400, """{"type":"error","error":{"message":"Your credit balance is too low"}}""")).contains("크레딧"))
        assertTrue(KeyCheck.verdict(true, ClaudeApi.Reply(false, "인터넷에 닿지 못했어요. 연결을 보고 다시 눌러 주세요.")).startsWith("인터넷에 닿지"))
    }
}
