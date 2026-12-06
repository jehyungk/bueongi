package local.underline.phoneai

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** 3.7 add-on 2: request builder and reply reader for waking a Claude Code task (shapes from code.claude.com/docs/en/routines). Local stand-in only. */
class FixRoutineTest {
    @Test fun asks() {
        assertTrue(FixRoutine.asks("앱 고쳐 줘, 자막 글씨를 더 크게"))
        assertTrue(FixRoutine.asks("이 앱 수정해 줘"))
        assertFalse(FixRoutine.asks("자전거 고쳐 줘"))
    }

    @Test fun requestShape() {
        val r = FixRoutine.request("sk-ant-secret-token", "trig_01AbCdEf", "  자막 글씨를 크게  ")
        assertEquals("https://api.anthropic.com/v1/claude_code/routines/trig_01AbCdEf/fire", r.url)
        assertEquals("Bearer sk-ant-secret-token", r.headers["Authorization"])
        assertEquals("experimental-cc-routine-2026-04-01", r.headers["anthropic-beta"])
        assertEquals("자막 글씨를 크게", JSONObject(r.body).getString("text"))
        assertFalse("token only in the header", r.body.contains("sk-ant") || r.url.contains("sk-ant"))
    }

    @Test fun badIdRefused() {
        assertFalse(FixRoutine.validId("../../v1/messages")); assertFalse(FixRoutine.validId("trig_"))
        val res = FixRoutine.fire("t", "../x", "a", base = "http://127.0.0.1:1")
        assertFalse(res.ok)
    }

    @Test fun replies() {
        val ok = FixRoutine.parse(200, """{"type":"routine_fire","claude_code_session_id":"session_01","claude_code_session_url":"https://claude.ai/code/session_01"}""")
        assertTrue(ok.ok); assertEquals("https://claude.ai/code/session_01", ok.sessionUrl)
        assertNull(FixRoutine.parse(200, """{"claude_code_session_url":"https://evil.example/x"}""").sessionUrl)   // only claude.ai links
        assertTrue(FixRoutine.parse(401, "").message.contains("열쇠"))
        assertTrue(FixRoutine.parse(429, "").message.contains("조금 뒤"))
    }

    @Test fun roundTripOverLocalStandIn() {
        val seen = mutableMapOf<String, String>()
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                seen["path"] = ex.requestURI.path; seen["auth"] = ex.requestHeaders.getFirst("Authorization").orEmpty()
                seen["beta"] = ex.requestHeaders.getFirst("anthropic-beta").orEmpty(); seen["body"] = ex.requestBody.bufferedReader().readText()
                val b = """{"claude_code_session_url":"https://claude.ai/code/session_x"}""".toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
            }; start()
        }
        try {
            val r = FixRoutine.fire("tok", "trig_01AbCdEf", "자막 크게", base = "http://127.0.0.1:${s.address.port}")
            assertTrue(r.ok); assertEquals("https://claude.ai/code/session_x", r.sessionUrl)
            assertEquals("/v1/claude_code/routines/trig_01AbCdEf/fire", seen["path"])
            assertEquals("Bearer tok", seen["auth"]); assertEquals(FixRoutine.BETA, seen["beta"])
            assertEquals("자막 크게", JSONObject(seen["body"]!!).getString("text"))
        } finally { s.stop(0) }
    }
}
