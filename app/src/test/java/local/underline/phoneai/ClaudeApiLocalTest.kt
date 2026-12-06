package local.underline.phoneai

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

/**
 * The app's real HTTP path (ClaudeApi.http/post, Modes batch helpers) against a local stand-in server on 127.0.0.1 that
 * answers in the shape Anthropic's pages show (Messages: content blocks + usage; Batches: id, processing_status,
 * results_url, .jsonl results). Nothing leaves this machine. It proves our headers, body and parsing, not the real service.
 */
class ClaudeApiLocalTest {
    private lateinit var server: HttpServer
    private val seen = mutableMapOf<String, String>()
    private lateinit var base: String

    @Before fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun reply(ex: com.sun.net.httpserver.HttpExchange, code: Int, body: String) {
            val b = body.toByteArray(); ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.createContext("/v1/messages") { ex ->
            seen["key"] = ex.requestHeaders.getFirst("x-api-key").orEmpty()
            seen["version"] = ex.requestHeaders.getFirst("anthropic-version").orEmpty()
            seen["type"] = ex.requestHeaders.getFirst("content-type").orEmpty()
            seen["body"] = ex.requestBody.bufferedReader().readText()
            if (seen["key"] == "bad") reply(ex, 401, """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""")
            else reply(ex, 200, """{"type":"message","model":"claude-sonnet-5-5","stop_reason":"end_turn","content":[{"type":"thinking","thinking":"…"},{"type":"text","text":"네, 강남역이에요."}],"usage":{"input_tokens":120,"output_tokens":30,"cache_creation_input_tokens":0,"cache_read_input_tokens":0}}""")
        }
        server.createContext("/v1/messages/batches") { ex ->
            when {
                ex.requestMethod == "POST" -> reply(ex, 200, """{"id":"msgbatch_1","type":"message_batch","processing_status":"in_progress","results_url":null}""")
                ex.requestURI.path.endsWith("/results") -> reply(ex, 200, """{"custom_id":"handover-1","result":{"type":"succeeded","message":{"type":"message","model":"claude-opus-5-5","content":[{"type":"text","text":"# 계획"}],"usage":{"input_tokens":10,"output_tokens":5}}}}""")
                else -> reply(ex, 200, """{"id":"msgbatch_1","processing_status":"ended","results_url":"$base/v1/messages/batches/msgbatch_1/results"}""")
            }
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun down() = server.stop(0)

    @Test fun messagesRoundTrip() {
        val body = Talk.body(emptyList(), "여기가 어디야?", emptyList(), Router.SONNET_LOW, false)
        val r = ClaudeApi.post("test-key", body, 5_000, "$base/v1/messages")
        assertTrue(r.ok); assertEquals("네, 강남역이에요.", r.text)
        assertEquals(ClaudeApi.Usage(120, 30, 0, 0), r.usage)
        assertEquals("test-key", seen["key"]); assertEquals(ClaudeApi.API_VERSION, seen["version"])
        assertTrue(seen["type"]!!.startsWith("application/json"))
        assertEquals("claude-sonnet-5-5", JSONObject(seen["body"]!!).getString("model"))
        assertTrue(Pricing.micros(r.model, r.usage)!! > 0)
    }

    @Test fun wrongKeyBecomesPlainKorean() {
        val r = ClaudeApi.post("bad", "{}", 5_000, "$base/v1/messages")
        assertTrue(!r.ok && r.text.startsWith("열쇠가 맞지 않아요"))
    }

    @Test fun batchCreatePollResults() {
        val (c1, b1) = ClaudeApi.http("k", "POST", "$base/v1/messages/batches", Modes.batchBody("handover-1", JSONObject().put("model", "claude-opus-5-5")))
        assertEquals(200, c1); assertEquals("in_progress", Modes.batchState(b1)!!.status)
        val (c2, b2) = ClaudeApi.http("k", "GET", "$base/v1/messages/batches/msgbatch_1", null)
        val st = Modes.batchState(b2)!!
        assertEquals(200, c2); assertEquals("ended", st.status)
        val (c3, lines) = ClaudeApi.http("k", "GET", st.resultsUrl!!, null)
        assertEquals(200, c3)
        val r = Modes.batchResult(lines, "handover-1")
        assertTrue(r.ok); assertEquals("# 계획", r.text)
    }

    @Test fun noNetworkIsPlainKorean() {
        val r = ClaudeApi.post("k", "{}", 2_000, "http://127.0.0.1:1/v1/messages")
        assertTrue(!r.ok && r.text.startsWith("인터넷에 닿지 못했어요"))
    }
}
