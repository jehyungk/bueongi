package local.underline.phoneai

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/**
 * 3.1 streaming. Event lines are in the shape of the example on Anthropic "Streaming Messages"
 * (platform.claude.com/docs/en/build-with-claude/streaming): event:/data: pairs, message_start → content_block_start →
 * ping → content_block_delta(text_delta)… → content_block_stop → message_delta(stop_reason, usage) → message_stop.
 * The local server is a stand-in on 127.0.0.1; it proves our reading of the shape, not the real service.
 */
class StreamTest {
    private val sse = listOf(
        "event: message_start",
        """data: {"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","content":[],"model":"claude-sonnet-5-5","stop_reason":null,"usage":{"input_tokens":25,"output_tokens":1}}}""",
        "",
        "event: content_block_start",
        """data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
        "",
        """data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"생각"}}""",
        "",
        "event: ping",
        """data: {"type": "ping"}""",
        "",
        """data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"여기는 강남"}}""",
        "",
        """data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"역이에요. 출구는 "}}""",
        "",
        """data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"열한 번이 가까워요"}}""",
        "",
        "event: message_delta",
        """data: {"type":"message_delta","delta":{"stop_reason":"end_turn","stop_sequence":null},"usage":{"output_tokens":15}}""",
        "",
        "event: message_stop",
        """data: {"type":"message_stop"}""",
        "")

    @Test fun parsesOnlyTextDeltasAsText() {
        val ev = sse.mapNotNull { Stream.parse(it) }
        assertEquals(listOf("여기는 강남", "역이에요. 출구는 ", "열한 번이 가까워요"), ev.filterIsInstance<Stream.Ev.Text>().map { it.s })
        val start = ev.filterIsInstance<Stream.Ev.Start>().single()
        assertEquals("claude-sonnet-5-5", start.model); assertEquals(25L, start.usage.input)
        assertEquals(Stream.Ev.Delta("end_turn", 15), ev.filterIsInstance<Stream.Ev.Delta>().single())
        assertTrue(ev.contains(Stream.Ev.Stop))
        assertNull(Stream.parse("event: ping"))
    }

    @Test fun errorEvent() {
        val e = Stream.parse("""data: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}""")
        assertEquals(Stream.Ev.Error("Overloaded"), e)
    }

    @Test fun sentencesComeOutWhole() {
        val c = Stream.Sentences()
        assertEquals(emptyList<String>(), c.push("여기는 강남"))
        assertEquals(listOf("여기는 강남역이에요."), c.push("역이에요. 출구는 "))
        assertEquals(emptyList<String>(), c.push("열한 번이 가까워요"))
        assertEquals("출구는 열한 번이 가까워요", c.rest())
        assertEquals("", c.rest())
    }

    @Test fun decimalPointIsNotASentenceEnd() {
        val c = Stream.Sentences()
        assertEquals(emptyList<String>(), c.push("요금은 3.5달"))
        assertEquals(listOf("요금은 3.5달러예요."), c.push("러예요. "))
    }

    @Test fun withStreamAddsFlag() = assertTrue(JSONObject(Stream.withStream("""{"model":"m"}""")).getBoolean("stream"))

    @Test fun streamOverLocalServer() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var body = ""
        server.createContext("/v1/messages") { ex ->
            body = ex.requestBody.bufferedReader().readText()
            ex.responseHeaders.add("content-type", "text/event-stream")
            ex.sendResponseHeaders(200, 0)
            ex.responseBody.use { o -> sse.forEach { o.write((it + "\n").toByteArray()); o.flush() } }
        }
        server.start()
        try {
            val pieces = mutableListOf<String>()
            val r = ClaudeApi.stream("k", Talk.body(emptyList(), "여기 어디야?", emptyList(), Router.SONNET_LOW, false),
                { pieces += it }, 5_000, "http://127.0.0.1:${server.address.port}/v1/messages")
            assertTrue(JSONObject(body).getBoolean("stream"))
            assertTrue(r.ok); assertEquals("여기는 강남역이에요. 출구는 열한 번이 가까워요", r.text)
            assertEquals(3, pieces.size)
            assertEquals(ClaudeApi.Usage(25, 15, 0, 0), r.usage); assertEquals("claude-sonnet-5-5", r.model)
        } finally { server.stop(0) }
    }

    @Test fun streamHttpErrorIsPlainKorean() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/messages") { ex ->
            val b = """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""".toByteArray()
            ex.sendResponseHeaders(401, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.start()
        try {
            val r = ClaudeApi.stream("bad", "{}", {}, 5_000, "http://127.0.0.1:${server.address.port}/v1/messages")
            assertFalse(r.ok); assertTrue(r.text.contains("열쇠"))
        } finally { server.stop(0) }
    }

    @Test fun bigPhotoDecodesSmall() {
        assertEquals(1568 to 1176, ClaudeVision.fit(8160, 6120))
        assertEquals(1176 to 1568, ClaudeVision.fit(6120, 8160))
        assertNull(ClaudeVision.fit(1200, 900))
    }

    @Test fun overloadedThenOkIsRetried() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var calls = 0
        server.createContext("/v1/messages") { ex ->
            ex.requestBody.readBytes(); calls++
            if (calls == 1) {
                val b = """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}""".toByteArray()
                ex.responseHeaders.add("retry-after", "0"); ex.sendResponseHeaders(529, b.size.toLong()); ex.responseBody.use { it.write(b) }
            } else { ex.sendResponseHeaders(200, 0); ex.responseBody.use { o -> sse.forEach { o.write((it + "\n").toByteArray()) } } }
        }
        server.start()
        try {
            val r = ClaudeApi.stream("k", "{}", {}, 5_000, "http://127.0.0.1:${server.address.port}/v1/messages")
            assertTrue(r.ok); assertEquals(2, calls)
        } finally { server.stop(0) }
    }

    @Test fun cancelStopsReading() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/messages") { ex -> ex.requestBody.readBytes(); ex.sendResponseHeaders(200, 0); ex.responseBody.use { o -> sse.forEach { o.write((it + "\n").toByteArray()) } } }
        server.start()
        try {
            var seen = 0
            val r = ClaudeApi.stream("k", "{}", { seen++ }, 5_000, "http://127.0.0.1:${server.address.port}/v1/messages", cancelled = { seen >= 1 })
            assertFalse(r.ok); assertEquals(ClaudeApi.CANCELLED, r.text); assertEquals(1, seen)
        } finally { server.stop(0) }
    }
}
