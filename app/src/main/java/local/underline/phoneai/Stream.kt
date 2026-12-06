package local.underline.phoneai

import org.json.JSONObject

/**
 * 3.1 streaming, so the answer starts sooner. Pure, JVM-tested.
 * Anthropic "Streaming Messages", https://platform.claude.com/docs/en/build-with-claude/streaming (read 2026-11-30):
 * "you can set "stream": true to incrementally stream the response using server-sent events"; events message_start
 * (message.usage input), content_block_delta with delta.type "text_delta" (also "thinking_delta", "signature_delta",
 * skipped), message_delta (delta.stop_reason, usage.output_tokens), message_stop, ping, error.
 */
object Stream {
    sealed class Ev {
        data class Text(val s: String) : Ev()
        data class Start(val model: String, val usage: ClaudeApi.Usage) : Ev()
        data class Delta(val stop: String, val output: Long) : Ev()
        data class Error(val message: String) : Ev()
        object Stop : Ev()
        object Other : Ev()
    }

    fun withStream(body: String): String = JSONObject(body).put("stream", true).toString()

    /** One SSE "data:" line → event. Lines that are not data lines give null. */
    fun parse(line: String): Ev? {
        if (!line.startsWith("data:")) return null
        val o = try { JSONObject(line.removePrefix("data:").trim()) } catch (e: Exception) { return null }
        return when (o.optString("type")) {
            "content_block_delta" -> o.optJSONObject("delta")?.let { d -> if (d.optString("type") == "text_delta") Ev.Text(d.optString("text")) else Ev.Other } ?: Ev.Other
            "message_start" -> o.optJSONObject("message")?.let { m -> Ev.Start(m.optString("model"), ClaudeApi.usageOf(m.optJSONObject("usage"))) } ?: Ev.Other
            "message_delta" -> Ev.Delta(o.optJSONObject("delta")?.optString("stop_reason").orEmpty(), o.optJSONObject("usage")?.optLong("output_tokens") ?: 0)
            "message_stop" -> Ev.Stop
            "error" -> Ev.Error(o.optJSONObject("error")?.optString("message").orEmpty())
            else -> Ev.Other
        }
    }

    /**
     * 3.7: rebuilds the assistant's full content blocks from the stream (text, thinking with its signature, redacted
     * thinking, tool_use with its JSON input), so a tool turn can send them back unchanged — the API reference: "always
     * append the full response.content to preserve tool_use blocks, and ensure each tool_result includes the matching
     * tool_use_id". Events: content_block_start (content_block), content_block_delta (text_delta, thinking_delta,
     * signature_delta, input_json_delta.partial_json), content_block_stop. Pure, JVM-tested.
     */
    class Blocks {
        private val blocks = sortedMapOf<Int, JSONObject>()
        private val json = mutableMapOf<Int, StringBuilder>()

        fun feed(line: String) {
            if (!line.startsWith("data:")) return
            val o = try { JSONObject(line.removePrefix("data:").trim()) } catch (e: Exception) { return }
            val i = o.optInt("index", -1)
            when (o.optString("type")) {
                "content_block_start" -> o.optJSONObject("content_block")?.let { b -> blocks[i] = JSONObject(b.toString()); if (b.optString("type") == "tool_use") json[i] = StringBuilder() }
                "content_block_delta" -> {
                    val b = blocks[i] ?: return
                    val d = o.optJSONObject("delta") ?: return
                    when (d.optString("type")) {
                        "text_delta" -> b.put("text", b.optString("text") + d.optString("text"))
                        "thinking_delta" -> b.put("thinking", b.optString("thinking") + d.optString("thinking"))
                        "signature_delta" -> b.put("signature", b.optString("signature") + d.optString("signature"))
                        "input_json_delta" -> json[i]?.append(d.optString("partial_json"))
                    }
                }
                "content_block_stop" -> json[i]?.let { j -> blocks[i]?.put("input", try { JSONObject(j.toString().ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }) }
            }
        }

        /** The assistant content to send back, in order. */
        fun content(): org.json.JSONArray = org.json.JSONArray().apply { blocks.values.forEach { put(it) } }
        fun toolUses(): List<JSONObject> = blocks.values.filter { it.optString("type") == "tool_use" }
    }

    /** Collects text into whole sentences as they arrive, so speech can start at the first one. */
    class Sentences {
        private val buf = StringBuilder()
        fun push(s: String): List<String> {
            buf.append(s)
            val out = mutableListOf<String>()
            var from = 0
            // A sentence ends at . ! ? (or a line break) followed by a space, so "3.5" stays whole.
            for (i in buf.indices) if (buf[i] in ".!?。！？…\n" && i + 1 < buf.length && buf[i + 1].isWhitespace()) {
                buf.substring(from, i + 1).trim().takeIf { it.any(Char::isLetterOrDigit) }?.let { out += it }
                from = i + 1
            }
            buf.delete(0, from)
            return out
        }
        fun rest(): String = buf.toString().trim().also { buf.clear() }
    }
}
