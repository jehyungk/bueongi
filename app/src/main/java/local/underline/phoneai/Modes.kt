package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject

/** Pure request builders for the three home modes. JVM-tested; no network here. */
object Modes {
    data class Msg(val user: Boolean, val text: String)

    const val ASK_SYSTEM = "You are a careful expert assistant on the user's own phone. Answer in Korean unless asked otherwise. " +
        "Put the answer first, short and plain, then only the reasons that matter. Say clearly when you are not sure or when " +
        "something must be checked with an official source. Never invent facts, prices, laws or dates."

    /** Messages API body for a chat turn. Top-level cache_control is the official "automatic caching" switch. */
    fun askBody(history: List<Msg>, text: String, route: Router.Route): String {
        val c = checkNotNull(route.choice)
        val msgs = JSONArray()
        (history + Msg(true, text.trim())).forEach {
            msgs.put(JSONObject().put("role", if (it.user) "user" else "assistant").put("content", it.text))
        }
        val o = JSONObject()
            .put("model", c.id).put("max_tokens", c.maxTokens)
            .put("output_config", JSONObject().put("effort", c.effort))
            .put("system", ASK_SYSTEM)
            .put("messages", msgs)
        if (route.cache) o.put("cache_control", JSONObject().put("type", "ephemeral"))
        return o.toString()
    }

    val KINDS = listOf("문서", "계획표", "비교표", "편지·메일 초안", "발표 줄거리", "체크리스트")

    fun handoverSystem(kind: String) = "You are a senior professional who delivers finished work, the way an expert consultant would. " +
        "Produce a complete, ready-to-use $kind in Korean Markdown from the user's brief: a clear title, sections with headings, " +
        "tables where they help, concrete steps, and a short 'still to check' list at the end for anything that needs an " +
        "official source or the user's decision. Do not ask questions back; make reasonable assumptions and state them at the top. " +
        "Never invent facts, prices, laws or dates; mark unknowns as 확인 필요."

    fun handoverParams(kind: String, brief: String, route: Router.Route): JSONObject {
        val c = checkNotNull(route.choice)
        return JSONObject()
            .put("model", c.id).put("max_tokens", c.maxTokens)
            .put("output_config", JSONObject().put("effort", c.effort))
            .put("system", handoverSystem(kind))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", brief.trim())))
    }

    /** Batch create body: {"requests":[{"custom_id", "params"}]} (Batch processing page; custom_id ^[a-zA-Z0-9_-]{1,64}$). */
    fun batchBody(customId: String, params: JSONObject): String {
        require(Regex("^[a-zA-Z0-9_-]{1,64}$").matches(customId)) { "bad custom_id" }
        return JSONObject().put("requests", JSONArray().put(JSONObject().put("custom_id", customId).put("params", params))).toString()
    }

    data class BatchState(val id: String, val status: String, val resultsUrl: String?)

    fun batchState(json: String): BatchState? = try {
        val o = JSONObject(json)
        BatchState(o.getString("id"), o.optString("processing_status"), o.optString("results_url").takeIf { it.isNotEmpty() && it != "null" })
    } catch (e: Exception) { null }

    /** Find our line in the .jsonl results; succeeded → the message parsed like a normal reply. */
    fun batchResult(jsonl: String, customId: String): ClaudeApi.Reply {
        for (line in jsonl.lineSequence()) {
            if (line.isBlank()) continue
            val o = try { JSONObject(line) } catch (e: Exception) { continue }
            if (o.optString("custom_id") != customId) continue
            val r = o.optJSONObject("result") ?: break
            return when (r.optString("type")) {
                "succeeded" -> ClaudeApi.parse(200, r.getJSONObject("message").toString())
                "expired" -> ClaudeApi.Reply(false, "24시간 안에 끝나지 않아 없어졌어요. 다시 맡겨 주세요.")
                else -> ClaudeApi.Reply(false, "만들지 못했어요 (${r.optString("type")}).")
            }
        }
        return ClaudeApi.Reply(false, "결과에서 이 일을 찾지 못했어요.")
    }

    /** A task line for a Claude Code window's queue file, made on the phone and shared by the person (no GitHub, no token). */
    fun queueLine(what: String, why: String, nowUtc: String): String {
        fun clean(s: String) = s.trim().replace("|", "／").replace(Regex("\\s+"), " ")
        val w = clean(what)
        require(w.isNotEmpty()) { "empty task" }
        val y = clean(why)
        return "| [ ] | 휴대폰 일감($nowUtc): $w" + (if (y.isEmpty()) "" else " — 까닭: $y") + " | 사용자 휴대폰 앱 1.0 | 보냄 |"
    }
}
