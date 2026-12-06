package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One model the person can pick. effort and maxTokens follow Anthropic's "Effort" page per model. */
data class ModelChoice(val id: String, val label: String, val effort: String, val maxTokens: Int, val price: String)

/**
 * Model lists and the plain HTTP call shared by the camera and the interpreter.
 *
 * Official pages (read 2026-11-29):
 *  - Models overview, https://platform.claude.com/docs/en/about-claude/models/overview —
 *    "If you're unsure which model to use, start with Claude Opus 5.5 for most workloads. Use Claude Fable 5.2 for
 *    demanding reasoning"; "All current models support text and image input"; pricing row
 *    Fable 5.2 "$8 / input MTok $40 / output MTok", Opus 5.5 "$4 / input MTok $20 / output MTok",
 *    Sonnet 5.5 "$2 / input MTok $10 / output MTok", Haiku 5.5 "From $0.10 / input MTok From $0.50 / output MTok";
 *    Sonnet 5.5 "The best combination of speed and intelligence".
 *  - Effort, https://platform.claude.com/docs/en/build-with-claude/effort — "Set output_config.effort on the request";
 *    Opus 5.5 "medium is the default", "Adaptive thinking is always on and can't be turned off";
 *    Fable 5.2 "Start with high"; Sonnet 5.5 "For chat and other latency-sensitive work, start with medium or low";
 *    Haiku 5.5 "Use low, the cheapest and fastest level, for chat".
 *  - Steering thinking, https://platform.claude.com/docs/en/build-with-claude/adaptive-thinking —
 *    "max_tokens is a hard cap on total output for the request, thinking and response text combined" and
 *    "set it high enough to leave room for both the reasoning and the answer" → maxTokens in the thousands, the
 *    spoken answer length is set by the prompt instead.
 *  - API overview, https://platform.claude.com/docs/en/api/overview — `POST /v1/messages`, `x-api-key`,
 *    `anthropic-version` (example "2026-10-21").
 */
object ClaudeApi {
    const val API_VERSION = "2026-10-21"
    const val ENDPOINT = "https://api.anthropic.com/v1/messages"

    /** Camera: expert-level judgement first, so the default is Opus 5.5. */
    val CAMERA = listOf(
        ModelChoice("claude-opus-5-5", "오푸스 5.5 · 기본, 전문가처럼 판단", "medium", 4000, "입력 4달러 · 출력 20달러 (백만 토큰마다)"),
        ModelChoice("claude-fable-5-2", "페이블 5.2 · 가장 깊이 생각, 느리고 비쌈", "high", 8000, "입력 8달러 · 출력 40달러 (백만 토큰마다)"),
        ModelChoice("claude-sonnet-5-5", "소넷 5.5 · 더 빠르고 가벼움", "medium", 3000, "입력 2달러 · 출력 10달러 (백만 토큰마다)"),
        ModelChoice("claude-haiku-5-5", "하이쿠 5.5 · 가장 빠르고 쌈", "low", 1500, "입력 0.1달러 · 출력 0.5달러부터 (백만 토큰마다)"),
    )

    /** Interpreter: a person is waiting mid-conversation, so speed matters; Sonnet 5.5 at low effort by default. */
    val INTERPRET = listOf(
        ModelChoice("claude-sonnet-5-5", "소넷 5.5 · 기본, 빠르고 자연스러움", "low", 2000, "입력 2달러 · 출력 10달러 (백만 토큰마다)"),
        ModelChoice("claude-opus-5-5", "오푸스 5.5 · 더 정확, 조금 느림", "low", 3000, "입력 4달러 · 출력 20달러 (백만 토큰마다)"),
        ModelChoice("claude-haiku-5-5", "하이쿠 5.5 · 가장 빠르고 쌈", "low", 1500, "입력 0.1달러 · 출력 0.5달러부터 (백만 토큰마다)"),
    )

    fun pick(list: List<ModelChoice>, id: String?): ModelChoice = list.firstOrNull { it.id == id } ?: list.first()

    /** Token counts from the response "usage" object (prompt caching page: cache_creation_input_tokens, cache_read_input_tokens). */
    /** 3.7: a streamed turn's full assistant content (for tool turns) and why it stopped. */
    data class Turn(val reply: Reply, val content: JSONArray, val stop: String, val toolUses: List<JSONObject>)

    data class Usage(val input: Long = 0, val output: Long = 0, val cacheWrite: Long = 0, val cacheRead: Long = 0)

    data class Reply(val ok: Boolean, val text: String, val usage: Usage = Usage(), val model: String = "")

    fun usageOf(o: JSONObject?): Usage = if (o == null) Usage() else Usage(
        o.optLong("input_tokens"), o.optLong("output_tokens"),
        o.optLong("cache_creation_input_tokens"), o.optLong("cache_read_input_tokens"))

    const val CANCELLED = "멈췄어요."

    /** Joins every text block (thinking blocks are skipped); error replies become plain Korean. Pure, JVM-testable. */
    fun parse(code: Int, json: String): Reply {
        val o = try { JSONObject(json) } catch (e: Exception) { return Reply(false, "대답을 읽지 못했어요 (코드 $code).") }
        if (code !in 200..299 || o.optString("type") == "error") {
            val msg = o.optJSONObject("error")?.optString("message").orEmpty()
            return Reply(false, when (code) {
                401 -> "열쇠가 맞지 않아요. 설정에서 열쇠를 다시 넣어 주세요."
                429 -> "지금 요청이 많아요. 잠시 뒤에 다시 눌러 주세요."
                529 -> "클로드가 지금 바빠요. 잠시 뒤에 다시 눌러 주세요."
                else -> "클로드가 거절했어요 (코드 $code). $msg".trim()
            })
        }
        val content = o.optJSONArray("content")
        val text = if (content == null) "" else (0 until content.length()).map { content.getJSONObject(it) }
            .filter { it.optString("type") == "text" }.joinToString(" ") { it.optString("text") }.trim()
        val usage = usageOf(o.optJSONObject("usage"))
        val model = o.optString("model")
        if (text.isNotEmpty()) return Reply(true, text, usage, model)
        return Reply(false, if (o.optString("stop_reason") == "max_tokens") "생각이 길어 대답이 잘렸어요. 설정에서 더 가벼운 모델을 골라 보세요." else "대답이 비어 있어요.", usage, model)
    }

    /** Blocking call; run off the main thread. */
    fun post(apiKey: String, body: String, readTimeoutMs: Int = 90_000, endpoint: String = ENDPOINT): Reply {
        val r = http(apiKey, "POST", endpoint, body, readTimeoutMs)
        return if (r.first == -1) Reply(false, r.second) else parse(r.first, r.second)
    }

    /**
     * 3.1: streaming call. [onText] gets each text piece as it arrives (worker thread); the returned Reply holds the whole
     * text and the usage (input from message_start, output from message_delta), like a normal reply.
     */
    fun stream(apiKey: String, body: String, onText: (String) -> Unit, readTimeoutMs: Int = 120_000, endpoint: String = ENDPOINT,
               cancelled: () -> Boolean = { false }, attempt: Int = 0): Reply = streamTurn(apiKey, body, onText, readTimeoutMs, endpoint, cancelled, attempt).reply

    fun streamTurn(apiKey: String, body: String, onText: (String) -> Unit, readTimeoutMs: Int = 120_000, endpoint: String = ENDPOINT,
                   cancelled: () -> Boolean = { false }, attempt: Int = 0): Turn {
        val blocks = Stream.Blocks()
        fun none(r: Reply) = Turn(r, JSONArray(), "", emptyList())
        val conn = URL(endpoint).openConnection() as HttpURLConnection
        var started = false
        return try {
            conn.requestMethod = "POST"; conn.connectTimeout = 15_000; conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("x-api-key", apiKey)
            conn.setRequestProperty("anthropic-version", API_VERSION)
            conn.setRequestProperty("content-type", "application/json")
            conn.doOutput = true
            conn.outputStream.use { it.write(Stream.withStream(body).toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                // Nothing has been said yet, so trying again is safe (Retry: Anthropic "Errors").
                val wait = Retry.delayMs(attempt, code, conn.getHeaderField("x-should-retry"), conn.getHeaderField("retry-after"))
                if (wait != null && !cancelled()) { conn.disconnect(); Thread.sleep(wait); return streamTurn(apiKey, body, onText, readTimeoutMs, endpoint, cancelled, attempt + 1) }
                return none(parse(code, err))
            }
            val text = StringBuilder(); var model = ""; var usage = Usage(); var stop = ""
            conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (cancelled()) return none(Reply(false, CANCELLED, usage, model))
                    blocks.feed(line)
                    when (val e = Stream.parse(line)) {
                    is Stream.Ev.Text -> { started = true; text.append(e.s); onText(e.s) }
                    is Stream.Ev.Start -> { model = e.model; usage = e.usage }
                    is Stream.Ev.Delta -> { stop = e.stop; if (e.output > 0) usage = usage.copy(output = e.output) }
                    is Stream.Ev.Error -> return none(Reply(false, "클로드가 멈췄어요. ${e.message}".trim(), usage, model))
                    else -> {}
                    }
                }
            }
            val t = text.toString().trim()
            val uses = blocks.toolUses()
            val r = if (t.isNotEmpty() || (stop == "tool_use" && uses.isNotEmpty())) Reply(true, t, usage, model)
                else Reply(false, if (stop == "max_tokens") "생각이 길어 대답이 잘렸어요." else "대답이 비어 있어요.", usage, model)
            Turn(r, blocks.content(), stop, uses)
        } catch (e: java.io.IOException) {
            val wait = Retry.delayMs(attempt, -1, null, null)
            if (wait != null && !cancelled() && !started) { conn.disconnect(); Thread.sleep(wait); return streamTurn(apiKey, body, onText, readTimeoutMs, endpoint, cancelled, attempt + 1) }
            none(Reply(false, "인터넷에 닿지 못했어요. 연결을 보고 다시 눌러 주세요."))
        } finally { conn.disconnect() }
    }

    /** Raw HTTP; code -1 means the network was not reached. Used by post() and the Batch calls. Tries again per [Retry]. */
    fun http(apiKey: String, method: String, url: String, body: String?, readTimeoutMs: Int = 90_000): Pair<Int, String> {
        var attempt = 0
        while (true) {
            val (code, text, h) = once(apiKey, method, url, body, readTimeoutMs)
            val wait = Retry.delayMs(attempt++, code, h["x-should-retry"], h["retry-after"]) ?: return code to text
            Thread.sleep(wait)
        }
    }

    private fun once(apiKey: String, method: String, url: String, body: String?, readTimeoutMs: Int): Triple<Int, String, Map<String, String>> {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("x-api-key", apiKey)
            conn.setRequestProperty("anthropic-version", API_VERSION)
            conn.setRequestProperty("content-type", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            Triple(code, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty(), headers(conn))
        } catch (e: java.io.IOException) {
            Triple(-1, "인터넷에 닿지 못했어요. 연결을 보고 다시 눌러 주세요.", emptyMap())
        } finally {
            conn.disconnect()
        }
    }

    private fun headers(conn: HttpURLConnection): Map<String, String> =
        listOf("x-should-retry", "retry-after").mapNotNull { k -> conn.getHeaderField(k)?.let { k to it } }.toMap()
}
