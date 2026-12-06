package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Request shape follows the vision page's base64 example; no network in these tests. */
class ClaudeVisionTest {
    @Test fun bodyHasOneImageThenText() {
        val o = JSONObject(ClaudeVision.body("QUJD"))
        assertEquals("claude-opus-5-5", o.getString("model"))
        assertEquals("medium", o.getJSONObject("output_config").getString("effort"))
        val c = o.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        val src = c.getJSONObject(0).getJSONObject("source")
        assertEquals("image", c.getJSONObject(0).getString("type"))
        assertEquals("base64", src.getString("type"))
        assertEquals("image/jpeg", src.getString("media_type"))
        assertEquals("QUJD", src.getString("data"))
        assertEquals("text", c.getJSONObject(1).getString("type"))
        assertTrue(c.getJSONObject(1).getString("text").contains("한국어"))
    }

    @Test fun parseJoinsTextBlocks() {
        val ok = """{"type":"message","content":[{"type":"text","text":"책상 위에 컵이 있어요."},{"type":"text","text":"가장자리에 있어 떨어질 수 있어요."}]}"""
        assertEquals("책상 위에 컵이 있어요. 가장자리에 있어 떨어질 수 있어요.", ClaudeVision.parse(200, ok))
    }

    @Test fun errorsBecomePlainKorean() {
        val err = """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""
        assertTrue(ClaudeVision.parse(401, err).startsWith("열쇠가 맞지 않아요"))
        assertTrue(ClaudeVision.parse(500, "not json").contains("코드 500"))
    }

    @Test fun imageEdgeWithinVisionLimit() {
        assertTrue(ClaudeVision.LONG_EDGE <= 8000)
    }

    @Test fun noKeyInSource() {
        val all = ClaudeVision.body("x") + ClaudeVision.PROMPT
        assertFalse(Regex("sk-ant-[A-Za-z0-9]").containsMatchIn(all))
    }
}
