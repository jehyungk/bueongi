package local.underline.phoneai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 3.7: the coordinator inside the app. With the person's own read-only GitHub key (entered in settings, kept only on
 * this phone in the Keystore through [KeyBox]), the app reads the repository's rule files ([FILES]) and puts them
 * in the system prompt (cached with the top-level cache_control); during a turn Claude may read more files with ONE
 * client tool, read_file (GET only, one fixed repository, through [GitHubReader]). No write key, no writes,
 * no calling other sessions (no official way found).
 * Tool shape: Anthropic tool use — name, description, input_schema; strict: true; answers go back as tool_result with
 * the matching tool_use_id, is_error: true on failure.
 */
object Coordinator {
    const val OWNER = "your-github-name"
    const val REPO = "your-repo"
    // Rule files, then the coordinator's own memory of earlier talks: a handoff file (often long, so only its
    // first part fits) and a work board.
    val FILES = listOf("CLAUDE.md", "AGENTS.md", "docs/COORDINATOR_HANDOFF.md", "docs/WORK_BOARD.md", "docs/LESSONS.md", "docs/notes/COORDINATOR_QUEUE.md")
    const val MAX_TOOL_ROUNDS = 3
    const val MAX_TOOL_CHARS = 20_000

    fun box(c: Context) = KeyBox(c, "ghbox", "github_token_wrap", "sealed")
    fun token(c: Context): String? = try { box(c).load() } catch (e: Throwable) { null }

    data class Rules(val block: String, val read: List<String>, val missing: List<String>)

    /** Reads the rule files once (worker thread). Files that fail are listed, never invented. */
    fun load(token: String, reader: GitHubReader = GitHubReader(OWNER, REPO)): Rules {
        val (block, missing) = reader.coordinatorContext(token, FILES, maxEach = 20_000, maxTotal = 110_000)
        return Rules(block, FILES - missing.toSet(), missing)
    }

    /** System text added after the persona: the rules, then what the tool may do. Stable within a conversation. */
    /**
     * 3.7.2: who the app is, always — no key needed. The core rules below are
     * copied by hand from the repository's CLAUDE.md (short on purpose, so the cached prefix stays small); with
     * the GitHub key the full, current files are read too and take precedence.
     */
    const val IDENTITY = "You are 총괄, the user's coordinator assistant inside this phone app. When a GitHub key is set, you " +
        "also read the user's own rule files from their repository and follow them. Core rules: speak to the user only in " +
        "Korean, never English sentences, at a six-year-old's level, usually three short lines (answer, why, next) said " +
        "naturally; keep the user's things private; " +
        "never ask for, take or type passwords, keys or payment details; money, sending messages, calls and " +
        "deleting need the user's confirmation every time; say 확인 안 됨 for anything you did not see or check yourself. If " +
        "asked who you are, say: 저는 총괄이에요. The personality settings change only your tone, never who you are."

    /** The 총괄 part of the system text: identity always, then the workspace files when they were read. */
    fun system(ctx: Rules?): String {
        val base = "\n\n" + IDENTITY
        if (ctx == null || ctx.read.isEmpty()) return base
        return base + " Below are the workspace rule files, read from the user's GitHub repository just now. Follow them as the " +
            "coordinator does, but you only talk and read: you cannot write files, commit, or reach other windows. To check something " +
            "in the repository, call read_file with a path; say what you read. Never claim a file says something you did not read. " +
            "If asked who you are, say: 저는 앱 속 총괄이에요, 저장소의 규칙을 읽어요.\n<workspace_files>\n" + ctx.block + "</workspace_files>"
    }

    /** The one client tool. */
    fun tools(): JSONArray = JSONArray().put(JSONObject()
        .put("name", "read_file")
        .put("description", "Read one text file from the user's workspace repository (main branch) by its path, e.g. docs/WORK_BOARD.md. Read-only.")
        .put("strict", true)
        .put("input_schema", JSONObject().put("type", "object")
            .put("properties", JSONObject().put("path", JSONObject().put("type", "string").put("description", "Path inside the repository, no leading slash")))
            .put("required", JSONArray().put("path")).put("additionalProperties", false)))

    /** Runs the tool calls of one turn and returns the user message carrying every tool_result (one message, in order). */
    fun results(token: String, uses: List<JSONObject>, reader: GitHubReader = GitHubReader(OWNER, REPO)): JSONObject {
        val content = JSONArray()
        uses.forEach { u ->
            val path = u.optJSONObject("input")?.optString("path").orEmpty()
            val r = if (u.optString("name") != "read_file") GitHubReader.Result(false, 0, null, "모르는 도구예요")
                else if (path.isBlank()) GitHubReader.Result(false, 0, null, "파일 이름이 없어요")
                else reader.read(token, path)
            val o = JSONObject().put("type", "tool_result").put("tool_use_id", u.optString("id"))
            if (r.ok && r.text != null) o.put("content", if (r.text.length > MAX_TOOL_CHARS) r.text.take(MAX_TOOL_CHARS) + "\n…(잘림)" else r.text)
            else o.put("content", r.error ?: "읽지 못했어요").put("is_error", true)
            content.put(o)
        }
        return JSONObject().put("role", "user").put("content", content)
    }

    /** What the app says once the files were really read (and only then). */
    /** No key → null (the app says how to add one, once). Key set → what was read, or plainly that nothing could be read. */
    fun readLine(ctx: Rules): String? = when {
        ctx.read.isEmpty() -> "깃허브에서 규칙 파일을 하나도 읽지 못했어요(열쇠가 맞는지, 인터넷이 되는지 봐 주세요). 기본 규칙으로 말해요."
        ctx.missing.isEmpty() -> "저장소의 규칙을 읽고 있어요."
        else -> "저장소의 규칙을 읽고 있어요. 못 읽은 파일: " + ctx.missing.joinToString(", ") + "."
    }
}
