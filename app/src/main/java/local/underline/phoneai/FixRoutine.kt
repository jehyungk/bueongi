package local.underline.phoneai

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 3.7 add-on 2: from the talk screen the person
 * asks for a change to this app; after one confirm the app wakes the person's own Claude Code scheduled task, which works
 * on a claude/ branch and leaves a line for the coordinator to review.
 * Official page https://code.claude.com/docs/en/routines (read 2026-11-30):
 * "POSTing to the endpoint with the task's bearer token starts a new session and returns a session URL";
 * POST https://api.anthropic.com/v1/claude_code/routines/{trigger id}/fire, Authorization: Bearer <token>,
 * anthropic-beta: experimental-cc-routine-2026-04-01, body has one field `text`; the reply has claude_code_session_url;
 * "The /fire endpoint is available to claude.ai users only"; the feature is "in research preview".
 * The token (shown once, for that one task only) and the task id are typed by the person and kept only on this phone
 * (KeyBox); the token is never written to a log, a caption or a message. The real call is 확인 안 됨 until the person tries.
 */
object FixRoutine {
    const val BASE = "https://api.anthropic.com"
    const val BETA = "experimental-cc-routine-2026-04-01"
    private val ID = Regex("^trig_[A-Za-z0-9]{6,80}$")
    private val ASK = listOf("앱 고쳐", "앱 수정", "앱 바꿔", "앱을 고쳐", "앱을 수정", "앱을 바꿔", "이 앱 고쳐")

    fun tokenBox(c: Context) = KeyBox(c, "fixbox", "fix_token_wrap", "sealed")
    fun idBox(c: Context) = KeyBox(c, "fixid", "fix_id_wrap", "sealed")

    /** "앱 고쳐 줘 …" and the like. Pure. */
    fun asks(text: String) = ASK.any { text.replace("  ", " ").contains(it) }
    fun validId(id: String) = ID.matches(id.trim())

    data class Request(val url: String, val headers: Map<String, String>, val body: String)

    /** Pure: what will be sent (the token goes only into the Authorization header). */
    fun request(token: String, triggerId: String, text: String, base: String = BASE): Request {
        require(validId(triggerId)) { "작업 번호가 이상해요" }
        return Request("$base/v1/claude_code/routines/${triggerId.trim()}/fire",
            mapOf("Authorization" to "Bearer $token", "anthropic-beta" to BETA, "anthropic-version" to ClaudeApi.API_VERSION,
                "content-type" to "application/json"),
            JSONObject().put("text", text.trim()).toString())
    }

    data class Result(val ok: Boolean, val sessionUrl: String?, val message: String)

    /** Pure: the reply → a link to open (only a claude.ai address) or a plain reason. */
    fun parse(code: Int, body: String): Result {
        if (code in 200..299) {
            val url = try { JSONObject(body).optString("claude_code_session_url") } catch (e: Exception) { "" }
            return if (url.startsWith("https://claude.ai/")) Result(true, url, "고치는 일을 맡겼어요. 아래 단추로 진행을 볼 수 있어요.")
                else Result(true, null, "맡기긴 했는데 진행을 볼 링크가 오지 않았어요.")
        }
        return Result(false, null, when (code) {
            -1 -> "인터넷에 닿지 못했어요."
            401 -> "고치기 열쇠가 맞지 않거나 지워졌어요. 클로드 코드에서 새 열쇠를 만들어 넣어 주세요."
            403 -> "이 열쇠로는 그 작업을 깨울 수 없어요(요금제나 권한을 확인해 주세요)."
            404 -> "작업 번호를 찾지 못했어요."
            429 -> "지금은 너무 자주 불렀어요. 조금 뒤에 다시 해 주세요."
            else -> "클로드 코드가 거절했어요 (코드 $code)."
        })
    }

    /** Sends it (worker thread). */
    fun fire(token: String, triggerId: String, text: String, base: String = BASE): Result {
        val r = try { request(token, triggerId, text, base) } catch (e: IllegalArgumentException) { return Result(false, null, e.message ?: "작업 번호가 이상해요") }
        val conn = URL(r.url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"; conn.connectTimeout = 15_000; conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            r.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.doOutput = true
            conn.outputStream.use { it.write(r.body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            parse(code, text)
        } catch (e: java.io.IOException) { parse(-1, "") } finally { conn.disconnect() }
    }
}
