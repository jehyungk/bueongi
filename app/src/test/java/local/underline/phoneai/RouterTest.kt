package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Router, request builders, batch parsing, cost table and meter levels. No network. */
class RouterTest {
    private fun ask(t: String, deep: Boolean = false, hist: Int = 0) = Router.route(Router.Mode.ASK, t, deep, false, hist)

    @Test fun easyQuestionGoesToHaiku() = assertEquals("claude-haiku-5-5", ask("오늘 몇 월 며칠이야?").choice!!.id)
    @Test fun hardWordGoesToSonnet() = assertEquals("claude-sonnet-5-5", ask("전세 계약 갱신 때 확인할 것 비교해 줘").choice!!.id)
    @Test fun deepGoesToOpus() = assertEquals("claude-opus-5-5", ask("짧아", deep = true).choice!!.id)

    @Test fun codeNeverUsesApi() {
        val r = Router.route(Router.Mode.CODE, "고쳐 줘", true, true)
        assertFalse(r.usesApi); assertNull(r.choice)
    }

    @Test fun handoverBatchOnlyWhenNotUrgent() {
        assertTrue(Router.route(Router.Mode.HANDOVER, "x", false, true).batch)
        assertFalse(Router.route(Router.Mode.HANDOVER, "x", false, false).batch)
        assertEquals("claude-opus-5-5", Router.route(Router.Mode.HANDOVER, "x", false, false).choice!!.id)
    }

    @Test fun cacheOnlyForLongConversation() {
        assertFalse(ask("안녕").cache)
        assertTrue(ask("이어서", hist = 2100).cache)
        assertTrue(Router.CACHE_FROM_TOKENS >= 512) // official minimum for these models
    }

    @Test fun askBodyHasTopLevelCacheControlOnlyWhenRouted() {
        val h = listOf(Modes.Msg(true, "a"), Modes.Msg(false, "b"))
        val on = JSONObject(Modes.askBody(h, "c", ask("c", hist = 4000)))
        assertEquals("ephemeral", on.getJSONObject("cache_control").getString("type"))
        assertEquals(3, on.getJSONArray("messages").length())
        assertEquals("assistant", on.getJSONArray("messages").getJSONObject(1).getString("role"))
        assertFalse(JSONObject(Modes.askBody(emptyList(), "c", ask("c"))).has("cache_control"))
    }

    @Test fun batchBodyAndResults() {
        val p = Modes.handoverParams("문서", "brief", Router.route(Router.Mode.HANDOVER, "b", false, true))
        val b = JSONObject(Modes.batchBody("handover-1", p)).getJSONArray("requests").getJSONObject(0)
        assertEquals("handover-1", b.getString("custom_id"))
        assertEquals("claude-opus-5-5", b.getJSONObject("params").getString("model"))
        val st = Modes.batchState("""{"id":"msgbatch_1","processing_status":"ended","results_url":"https://api.anthropic.com/v1/messages/batches/msgbatch_1/results"}""")!!
        assertEquals("ended", st.status)
        val jsonl = """{"custom_id":"other","result":{"type":"errored"}}
{"custom_id":"handover-1","result":{"type":"succeeded","message":{"type":"message","model":"claude-opus-5-5","content":[{"type":"text","text":"# 계획"}],"usage":{"input_tokens":100,"output_tokens":50}}}}"""
        val r = Modes.batchResult(jsonl, "handover-1")
        assertTrue(r.ok); assertEquals("# 계획", r.text); assertEquals(50L, r.usage.output)
    }

    @Test(expected = IllegalArgumentException::class) fun badCustomIdRefused() { Modes.batchBody("한글", org.json.JSONObject()) }

    @Test fun queueLineShape() {
        val l = Modes.queueLine("통역 | 일본어 기본", "여행", "2026-11-29T12:00:00Z")
        assertEquals("| [ ] | 휴대폰 일감(2026-11-29T12:00:00Z): 통역 ／ 일본어 기본 — 까닭: 여행 | 사용자 휴대폰 앱 1.0 | 보냄 |", l)
    }

    @Test fun pricingFollowsOfficialTable() {
        // Opus 5.5: 1M input $4 + 1M output $20
        assertEquals(24_000_000L, Pricing.micros("claude-opus-5-5", ClaudeApi.Usage(1_000_000, 1_000_000)))
        // Batch: 50 percent
        assertEquals(12_000_000L, Pricing.micros("claude-opus-5-5", ClaudeApi.Usage(1_000_000, 1_000_000), batch = true))
        // Sonnet 5.5 cache: write $2.50, hit $0.10
        assertEquals(2_600_000L, Pricing.micros("claude-sonnet-5-5", ClaudeApi.Usage(0, 0, 1_000_000, 1_000_000)))
        // Haiku 5.5 long prompt price over 100,000 tokens
        assertEquals(500_000L, Pricing.micros("claude-haiku-5-5", ClaudeApi.Usage(1_000_000, 0)))
        assertEquals(10_000L, Pricing.micros("claude-haiku-5-5", ClaudeApi.Usage(100_000, 0)))
        assertNull(Pricing.micros("unknown-model", ClaudeApi.Usage(1, 1)))
    }

    @Test fun meterLevels() {
        assertEquals(0, Meter.level(1, 10)); assertEquals(1, Meter.level(8, 10)); assertEquals(2, Meter.level(10, 10))
    }

    @Test fun usageParsedFromReply() {
        val r = ClaudeApi.parse(200, """{"type":"message","model":"claude-sonnet-5-5","content":[{"type":"text","text":"네"}],"usage":{"input_tokens":3,"output_tokens":4,"cache_creation_input_tokens":5,"cache_read_input_tokens":6}}""")
        assertEquals(ClaudeApi.Usage(3, 4, 5, 6), r.usage); assertEquals("claude-sonnet-5-5", r.model)
    }
}
