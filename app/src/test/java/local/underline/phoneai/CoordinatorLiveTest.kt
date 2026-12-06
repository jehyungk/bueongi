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
 * 3.7: the coordinator inside the app (rules from GitHub + read_file tool) and live mode pieces. Local stand-ins on
 * 127.0.0.1 answer in the documented shapes (Claude streaming events with a tool_use block; GitHub contents API file
 * JSON). Nothing leaves this machine; it proves our reading and sending, not the real services.
 */
class CoordinatorLiveTest {
    private val toolTurn = listOf(
        """data: {"type":"message_start","message":{"model":"claude-sonnet-5-5","usage":{"input_tokens":900,"output_tokens":1}}}""",
        """data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
        """data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":""}}""",
        """data: {"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig-abc"}}""",
        """data: {"type":"content_block_stop","index":0}""",
        """data: {"type":"content_block_start","index":1,"content_block":{"type":"text","text":""}}""",
        """data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"할 일표를 볼게요. "}}""",
        """data: {"type":"content_block_stop","index":1}""",
        """data: {"type":"content_block_start","index":2,"content_block":{"type":"tool_use","id":"toolu_01","name":"read_file","input":{}}}""",
        """data: {"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"{\"path\": \"docs/WO"}}""",
        """data: {"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"RK_BOARD.md\"}"}}""",
        """data: {"type":"content_block_stop","index":2}""",
        """data: {"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":40}}""",
        """data: {"type":"message_stop"}""")

    @Test fun streamKeepsEveryBlockForTheToolTurn() {
        val b = Stream.Blocks(); toolTurn.forEach { b.feed(it) }
        val c = b.content()
        assertEquals(3, c.length())
        assertEquals("sig-abc", c.getJSONObject(0).getString("signature"))          // thinking goes back unchanged
        assertEquals("할 일표를 볼게요. ", c.getJSONObject(1).getString("text"))
        val use = b.toolUses().single()
        assertEquals("toolu_01", use.getString("id")); assertEquals("docs/WORK_BOARD.md", use.getJSONObject("input").getString("path"))
    }

    private fun server(handler: (String, String) -> Pair<Int, String>): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = ex.requestBody.bufferedReader().readText()
                val (code, out) = handler(ex.requestURI.toString(), body)
                val b = out.toByteArray(); ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) }
            }
            start()
        }

    @Test fun toolLoopPiecesAgainstLocalStandIns() {
        // GitHub stand-in: the rule files and the board.
        val files = mapOf("CLAUDE.md" to "# 규칙\n중국 관련 모든 작업 금지", "AGENTS.md" to "공통 지침", "docs/LESSONS.md" to "교훈",
            "docs/WORK_BOARD.md" to "| TASK-1 | 3.7 |")
        val gh = server { uri, _ ->
            val path = uri.substringAfter("/contents/").substringBefore("?")
            files[java.net.URLDecoder.decode(path, "UTF-8")]?.let { 200 to GitHubReader.fileJson(it) } ?: (404 to """{"message":"Not Found"}""")
        }
        // Claude stand-in: first a tool turn, then the answer.
        var calls = 0; val bodies = mutableListOf<String>()
        val claude = server { _, body ->
            bodies += body; calls++
            200 to (if (calls == 1) toolTurn else listOf(
                """data: {"type":"message_start","message":{"model":"claude-sonnet-5-5","usage":{"input_tokens":950,"output_tokens":1}}}""",
                """data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
                """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"지금 TASK-1은 3.7을 하고 있어요."}}""",
                """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":12}}""")).joinToString("\n") + "\n"
        }
        try {
            val reader = GitHubReader(Coordinator.OWNER, Coordinator.REPO, base = "http://127.0.0.1:${gh.address.port}")
            val rules = Coordinator.load("github_pat_test0123456789", reader)
            assertEquals(listOf("CLAUDE.md", "AGENTS.md", "docs/WORK_BOARD.md", "docs/LESSONS.md"), rules.read)
            assertEquals(listOf("docs/COORDINATOR_HANDOFF.md", "docs/notes/COORDINATOR_QUEUE.md"), rules.missing)   // never invented
            assertTrue(Coordinator.readLine(rules)!!.contains("docs/notes/COORDINATOR_QUEUE.md"))
            val system = Talk.SYSTEM + Coordinator.system(rules)
            val url = "http://127.0.0.1:${claude.address.port}/v1/messages"
            val first = ClaudeApi.streamTurn("k", Talk.body(emptyList(), "TASK-1 지금 뭐 해?", emptyList(), Router.SONNET_MED, true, system, Coordinator.tools()), {}, 5_000, url)
            assertEquals("tool_use", first.stop)
            val after = listOf(JSONObject().put("role", "assistant").put("content", first.content),
                Coordinator.results("github_pat_test0123456789", first.toolUses, reader))
            val second = ClaudeApi.streamTurn("k", Talk.body(emptyList(), "TASK-1 지금 뭐 해?", emptyList(), Router.SONNET_MED, true, system, Coordinator.tools(), after), {}, 5_000, url)
            assertEquals("지금 TASK-1은 3.7을 하고 있어요.", second.reply.text)
            // what the second request carried: the rules in system, the tool, the assistant blocks unchanged, one tool_result
            val sent = JSONObject(bodies[1])
            assertTrue(sent.getString("system").contains("중국 관련 모든 작업 금지"))
            assertEquals("read_file", sent.getJSONArray("tools").getJSONObject(0).getString("name"))
            assertTrue(sent.has("cache_control"))
            val msgs = sent.getJSONArray("messages")
            assertEquals("assistant", msgs.getJSONObject(1).getString("role"))
            assertEquals("sig-abc", msgs.getJSONObject(1).getJSONArray("content").getJSONObject(0).getString("signature"))
            val tr = msgs.getJSONObject(2).getJSONArray("content").getJSONObject(0)
            assertEquals("tool_result", tr.getString("type")); assertEquals("toolu_01", tr.getString("tool_use_id"))
            assertEquals("| TASK-1 | 3.7 |", tr.getString("content"))
        } finally { gh.stop(0); claude.stop(0) }
    }

    @Test fun badToolCallsBecomeErrorsNotCrashes() {
        val uses = listOf(JSONObject().put("type", "tool_use").put("id", "t1").put("name", "write_file").put("input", JSONObject()),
            JSONObject().put("type", "tool_use").put("id", "t2").put("name", "read_file").put("input", JSONObject().put("path", "../secret")))
        val r = Coordinator.results("github_pat_test0123456789", uses).getJSONArray("content")
        assertTrue(r.getJSONObject(0).getBoolean("is_error")); assertTrue(r.getJSONObject(1).getBoolean("is_error"))
        assertEquals(2, r.length())                                        // every tool_use answered, in one message
    }

    // 3.7.2: 총괄 always; files only claimed when read; a failed read is said plainly.
    @Test fun identityAlwaysFilesOnlyWhenRead() {
        val none = Coordinator.system(null)
        assertTrue(none.contains("You are 총괄") && none.contains("저는 총괄이에요") && none.contains("never English sentences"))
        assertFalse(none.contains("<workspace_files>") || none.contains("저장소의 규칙을 읽어요"))
        val failed = Coordinator.Rules("", emptyList(), Coordinator.FILES)
        assertEquals(none, Coordinator.system(failed))
        assertTrue(Coordinator.readLine(failed)!!.contains("하나도 읽지 못했어요"))
        val read = Coordinator.system(Coordinator.Rules("<file path=\"CLAUDE.md\"/>", listOf("CLAUDE.md"), emptyList()))
        assertTrue(read.contains("You are 총괄") && read.contains("<workspace_files>") && read.contains("저장소의 규칙을 읽어요"))
        // the persona text comes first and the identity after it, so tone settings cannot replace who the app is
        val sys = Persona.system(Talk.SYSTEM, Persona.DEFAULT) + none
        assertTrue(sys.indexOf("You are 총괄") > sys.indexOf(Talk.SYSTEM.take(30)))
    }

    @Test fun liveWords() {
        assertEquals(Live.Cmd.START, Live.command("라이브 시작"))
        assertEquals(Live.Cmd.START, Live.command("라이브 모드 켜 줘"))
        assertEquals(Live.Cmd.STOP, Live.command("라이브 끝"))
        assertEquals(Live.Cmd.STOP, Live.command("라이브 그만할래"))
        assertNull(Live.command("오늘 날씨 어때"))
        assertTrue(Talk.LIVE.contains("one or two short sentences"))
    }

    @Test fun sceneChange() {
        val dark = IntArray(64 * 64) { 0xFF101010.toInt() }; val bright = IntArray(64 * 64) { 0xFFE0E0E0.toInt() }
        val a = Scene.signature(dark, 64, 64); val b = Scene.signature(bright, 64, 64)
        assertTrue(Scene.changed(a, b)); assertFalse(Scene.changed(a, a.copyOf())); assertFalse(Scene.changed(null, a))
        val slight = IntArray(64 * 64) { 0xFF181818.toInt() }
        assertFalse(Scene.changed(a, Scene.signature(slight, 64, 64)))
    }

    @Test fun latencySummary() {
        assertTrue(Latency.summary(emptyList()).startsWith("아직"))
        val s = Latency.summary(listOf(900, 1200, 1500, 2100, 4000))
        assertTrue(s, s.contains("5번") && s.contains("가운데 값 1.5초") && s.contains("마지막 4.0초"))
    }

    @Test fun liveBrainIsTheFastestModelUnlessCoordinatorRulesAreOn() {
        val usual = Router.SONNET_MED
        assertEquals("claude-haiku-5-5", Talk.Live.pick(live = true, coordinatorOn = false, usual = usual).id)
        assertEquals("low", Talk.Live.pick(true, false, usual).effort)
        assertEquals(usual, Talk.Live.pick(live = true, coordinatorOn = true, usual = usual))
        assertEquals(usual, Talk.Live.pick(live = false, coordinatorOn = false, usual = usual))
        assertTrue(Talk.Live.FRAME_EDGE < ClaudeVision.LONG_EDGE)
    }
}
