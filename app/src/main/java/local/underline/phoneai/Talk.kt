package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure parts of the one-screen voice conversation (1.5): everything on one screen without switching windows, talking
 * by voice like a person, and attaching files and photos.
 *
 * Content blocks follow Anthropic's pages (read 2026-11-30):
 *  - Vision: image block {"type":"image","source":{"type":"base64","media_type":"image/jpeg","data":…}}.
 *  - PDF support, https://platform.claude.com/docs/en/build-with-claude/pdf-support — {"type":"document","source":
 *    {"type":"base64","media_type":"application/pdf","data":…}}; "Maximum request size 128 MB on the first-party Claude API";
 *    "Maximum pages per request 600 (100 when the request's context window is under 1M tokens)".
 * Attachments are sent only with the turn they belong to; later turns keep a short note instead, so they are not paid for
 * again on every turn. JVM-tested.
 */
object Talk {
    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    /** One thing the person attached, already encoded (images as JPEG, PDFs as they are, text read as text). */
    data class Attachment(val name: String, val kind: Kind, val data: String) {
        enum class Kind { IMAGE, PDF, TEXT }
    }

    data class Said(val user: Boolean, val text: String, val note: String = "")

    /**
     * 3.6 end-of-turn hints for the speech recognizer, so the phone does not cut in while the person is still talking. Android
     * RecognizerIntent extras EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS / …POSSIBLY_COMPLETE… / …MINIMUM_LENGTH….
     * The numbers are ours: wait 2.5 s of silence before the turn is surely over, 2 s before it may be, and listen at
     * least 2 s. Whether the phone's recognizer follows them is not verified.
     */
    object Listen {
        const val COMPLETE_SILENCE_MS = 2_500L
        const val POSSIBLY_COMPLETE_SILENCE_MS = 2_000L
        const val MINIMUM_MS = 2_000L

        /** Our own guard, because the official page says the hints above "may have no effect": wait this long for
         *  the person to go on when the words heard so far do not sound finished, at most [MAX_MORE] times. */
        const val MORE_WAIT_MS = 1_500L
        const val MAX_MORE = 2

        // Korean sentences usually end in one of these (요/다/까/죠/니/네/어/야/자/지 and the like) or a mark;
        // a pause after "강남역에서 내려서" is a breath, not the end. Our word list, not an official grammar list.
        private val ENDINGS = listOf("요", "다", "까", "죠", "니", "네", "어", "야", "자", "지", "래", "게", "줘", "해", "봐", "나", "고마워", "응", "아니")
        /** Does [text] sound like it may go on? Pure, JVM-tested. Very short answers ("네") are taken as finished. */
        fun maybeMore(text: String): Boolean {
            val t = text.trim().trimEnd('.', '!', '?', '~', ',').trim()
            if (t.isEmpty() || text.trim().last() in ".!?") return false
            if (t.length <= 2) return false
            return ENDINGS.none { t.endsWith(it) }
        }
    }

    /**
     * 3.7 add-on (Claude docs): the live loop's brain.
     * Models overview: Haiku 5.5 "Fastest"; reduce-latency page: "Claude Haiku 5.5 offers the fastest response times …
     * [Effort] is its main control for speed and cost", keep input and output short, stream, pre-resize pictures.
     * → Haiku 5.5, effort low, max_tokens 1500 (thinking counts toward it), frames with a 768 px long edge (our number:
     * about ⌈768/28⌉×⌈576/28⌉ = 588 picture tokens by the vision page's formula, against about 3,000 at 1568 px).
     * With the coordinator's GitHub rules turned on, the person's usual model choice stays. The brain stays swappable:
     * only [pick] decides it.
     */
    object Live {
        val BRAIN = ModelChoice("claude-haiku-5-5", "하이쿠 5.5", "low", 1500, "")
        const val FRAME_EDGE = 768
        fun pick(live: Boolean, coordinatorOn: Boolean, usual: ModelChoice): ModelChoice = if (live && !coordinatorOn) BRAIN else usual
    }

    /** 3.7 live mode: quick back-and-forth like a person — one or two short sentences unless asked for more. */
    const val LIVE = "\n\nLive conversation mode: this is a quick spoken back-and-forth. Answer in one or two short sentences, " +
        "then stop and let the user talk; give more only when they ask. If a camera picture is attached, it is what the phone sees right now."

    /** 3.7 add-on 3: keep the screen on while talking or in live mode. Pure. */
    fun keepAwake(s: State, live: Boolean) = live || s != State.IDLE

    /** Turns sent word for word with each question (cached by the top-level cache_control, so repeats cost little). */
    const val KEEP_TURNS = 60
    /** Older than that: the person's own past lines (newest last, up to this many characters) go into the system text. */
    const val MEMORY_CHARS = 4_000

    /**
     * The coordinator must remember earlier talk: what the person said before the last [KEEP_TURNS] turns,
     * as a short list, so 총괄 still knows earlier talk. Only the person's own lines, never a key. Pure, JVM-tested.
     */
    fun memory(history: List<Said>): String {
        val older = history.dropLast(KEEP_TURNS).filter { it.user && it.text.isNotBlank() }
        if (older.isEmpty()) return ""
        val lines = ArrayDeque<String>(); var n = 0
        for (s in older.asReversed()) { val l = "- " + s.text.take(300); if (n + l.length > MEMORY_CHARS) break; lines.addFirst(l); n += l.length + 1 }
        return "\n\nEarlier in this conversation (before the messages below) the user said, in order:\n" + lines.joinToString("\n")
    }
    const val MAX_PDF_BYTES = 20_000_000   // our cap, well under the 128 MB request limit, to keep phone memory and cost sane
    const val MAX_TEXT_CHARS = 60_000

    const val SYSTEM = "You are the voice of an assistant on the user's own phone, talking with them like a calm, expert friend. " +
        "Everything you write is read aloud by text-to-speech, so answer in natural spoken Korean (unless asked for another " +
        "language): short sentences, the answer first, usually two to four sentences, no lists, no markdown, no symbols, no URLs. " +
        "If they want to learn a language, teach a little at a time: say the phrase, its meaning and how to say it, then invite " +
        "them to try. If something must be checked with an official source, say so plainly. Never invent facts, prices, laws or dates. " +
        "If attachments are given, look at them carefully and refer to what is actually there."

    fun block(a: Attachment): JSONObject = when (a.kind) {
        Attachment.Kind.IMAGE -> JSONObject().put("type", "image").put("source",
            JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", a.data))
        Attachment.Kind.PDF -> JSONObject().put("type", "document").put("source",
            JSONObject().put("type", "base64").put("media_type", "application/pdf").put("data", a.data))
        Attachment.Kind.TEXT -> JSONObject().put("type", "text").put("text", "<file name=\"${a.name}\">\n${a.data}\n</file>")
    }

    fun note(atts: List<Attachment>): String = if (atts.isEmpty()) "" else "[붙인 것: " + atts.joinToString(", ") { it.name } + "]"

    /** Messages body: last KEEP_TURNS turns as plain text (with attachment notes), then this turn with its attachments. */
    /**
     * [tools]: client tools (3.7: the coordinator's read_file). [after]: messages that follow this user turn in a tool
     * loop — the assistant's full content blocks, then a user turn of tool_result blocks — kept exactly as received.
     */
    fun body(history: List<Said>, text: String, atts: List<Attachment>, choice: ModelChoice, cache: Boolean, system: String = SYSTEM,
             tools: JSONArray? = null, after: List<JSONObject> = emptyList()): String {
        val msgs = JSONArray()
        var turns = history.takeLast(KEEP_TURNS)
        while (turns.isNotEmpty() && !turns.first().user) turns = turns.drop(1)   // must start with the user
        turns.forEach { s ->
            val t = listOf(s.text, s.note).filter { it.isNotEmpty() }.joinToString(" ")
            msgs.put(JSONObject().put("role", if (s.user) "user" else "assistant").put("content", t))
        }
        val content = JSONArray()
        atts.forEach { content.put(block(it)) }
        content.put(JSONObject().put("type", "text").put("text", text.trim().ifEmpty { "붙인 것을 보고 무엇인지, 알아 둘 것을 말해 줘." }))
        msgs.put(JSONObject().put("role", "user").put("content", content))
        after.forEach { msgs.put(it) }
        val o = JSONObject()
            .put("model", choice.id).put("max_tokens", choice.maxTokens)
            .put("output_config", JSONObject().put("effort", choice.effort))
            .put("system", system)
            .put("messages", msgs)
        if (tools != null && tools.length() > 0) o.put("tools", tools)
        if (cache) o.put("cache_control", JSONObject().put("type", "ephemeral"))
        return o.toString()
    }

    /** Model for a voice turn: Router for words; attachments or camera need at least Sonnet (vision judgement). */
    fun choose(text: String, hasPictureOrFile: Boolean, historyChars: Int): Router.Route {
        val r = Router.route(Router.Mode.ASK, text, false, false, historyChars)
        return if (hasPictureOrFile && r.choice?.id == "claude-haiku-5-5")
            r.copy(choice = Router.SONNET_MED, reason = "붙인 것이 있어 소넷 5.5로 꼼꼼히 봐요") else r
    }

    /** Speakable: drop markdown marks a model may still add, so TextToSpeech does not read them. */
    fun speakable(s: String): String = s
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("[*_#>`|]+"), "")
        .replace(Regex("^\\s*[-•]\\s+", RegexOption.MULTILINE), "")
        .replace(Regex("https?://\\S+"), "")
        .replace(Regex("\\s+"), " ").trim()
}
