package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

/**
 * Reads files of ONE GitHub repository with a read-only token, so the phone app can load the coordinator's rules
 * and memory (CLAUDE.md and the other rule files) into a Claude API conversation.
 *
 * Official pages below could NOT be opened when this was written (docs.github.com blocked by the network policy)
 * -> their wording is 확인 안 됨. What IS checked: a live GET on the repository answered
 * file -> {"type":"file","encoding":"base64"}, folder -> JSON array, header X-Github-Api-Version-Selected: 2022-11-28.
 *  - REST "Get repository content", https://docs.github.com/en/rest/repos/contents — GET /repos/{owner}/{repo}/contents/{path},
 *    optional `ref`; files come back with base64 `content` and `encoding`; fine-grained token needs "Contents" read.
 *  - Getting started with the REST API, https://docs.github.com/en/rest/using-the-rest-api/getting-started-with-the-rest-api —
 *    Accept: application/vnd.github+json, X-GitHub-Api-Version header, Authorization: Bearer <token>.
 *  - Fine-grained personal access tokens, https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens
 *    — the person makes a token limited to this one repository with Contents: Read-only; it is kept with [KeyBox] (Keystore).
 *
 * Safety by construction: only GET; one fixed owner/repo; the token is sent only to api.github.com (or a loopback test
 * server); paths with "..", a leading "/", "?", "#" or "\" are refused before any request; the token never appears in a
 * result or message.
 */
class GitHubReader(
    private val owner: String,
    private val repo: String,
    private val base: String = API,
    private val timeoutMs: Int = 15_000,
) {
    init {
        require(NAME.matches(owner) && NAME.matches(repo)) { "저장소 이름이 이상해요" }
        require(base == API || LOOPBACK.matches(base)) { "깃허브 말고 다른 곳에는 열쇠를 보내지 않아요" }
    }

    data class Result(val ok: Boolean, val code: Int, val text: String?, val error: String?, val remaining: Int? = null, val etag: String? = null) {
        /** 3.9: the file did not change since [etag] (HTTP 304; GitHub REST "conditional requests"). */
        val unchanged: Boolean get() = code == 304
    }

    /** Reads one text file at [path] on branch/tag/commit [ref]. */
    /** [etag]: send If-None-Match so an unchanged file answers 304 (3.9 총괄이 부르기 polls every few minutes). */
    fun read(token: String, path: String, ref: String = "main", etag: String? = null): Result {
        if (!safePath(path)) return Result(false, 0, null, "열 수 없는 파일 이름이에요")
        if (!REF.matches(ref)) return Result(false, 0, null, "가지 이름이 이상해요")
        if (token.isBlank() || token.any { it.isWhitespace() || it.code < 0x21 || it.code > 0x7e })
            return Result(false, 0, null, "깃허브 열쇠를 먼저 넣어 주세요")
        val encPath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val url = "$base/repos/$owner/$repo/contents/$encPath?ref=" + URLEncoder.encode(ref, "UTF-8")
        val got = try { get(token, url, etag) } catch (e: Exception) {
            return Result(false, 0, null, "깃허브에 닿지 않았어요(인터넷을 확인해 주세요)")
        }
        val (code, body, remaining) = got
        if (code == 304) return Result(true, 304, null, null, remaining, etag)
        if (code != 200) return Result(false, code, null, plain(code, remaining), remaining)
        return try { decode(body, code, remaining).copy(etag = lastEtag) } catch (e: Exception) {
            Result(false, code, null, "깃허브 답을 읽지 못했어요", remaining)
        }
    }

    /**
     * Builds the coordinator's context block for a Claude system prompt from [paths] (in order), each cut to [maxEach]
     * characters, the whole cut to [maxTotal]. Files that fail are listed as missing, never invented.
     */
    fun coordinatorContext(token: String, paths: List<String> = COORDINATOR_FILES, ref: String = "main",
                           maxEach: Int = 20_000, maxTotal: Int = 60_000): Pair<String, List<String>> {
        val sb = StringBuilder(); val missing = mutableListOf<String>()
        for (p in paths) {
            val r = read(token, p, ref)
            if (!r.ok || r.text == null) { missing += p; continue }
            val body = if (r.text.length > maxEach) r.text.take(maxEach) + "\n…(잘림)" else r.text
            val part = "<file path=\"$p\" ref=\"$ref\">\n$body\n</file>\n"
            if (sb.length + part.length > maxTotal) { missing += p; continue }
            sb.append(part)
        }
        return sb.toString() to missing
    }

    private fun decode(body: String, code: Int, remaining: Int?): Result {
        if (body.trimStart().startsWith("[")) return Result(false, code, null, "파일이 아니라 폴더예요", remaining)
        val j = JSONObject(body)
        if (j.optString("type") != "file") return Result(false, code, null, "파일이 아니에요", remaining)
        if (j.optString("encoding") != "base64") return Result(false, code, null, "파일이 너무 커서 이 길로는 못 읽어요", remaining)
        val bytes = Base64.getMimeDecoder().decode(j.getString("content"))
        return Result(true, code, String(bytes, Charsets.UTF_8), null, remaining)
    }

    @Volatile private var lastEtag: String? = null

    private fun get(token: String, url: String, etag: String? = null): Triple<Int, String, Int?> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false // never carry the token to another host
            conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", API_VERSION)
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("User-Agent", "phone-ai") // REST API requires a User-Agent; generic name only
            if (!etag.isNullOrBlank() && etag.none { it == '\r' || it == '\n' }) conn.setRequestProperty("If-None-Match", etag)
            val code = conn.responseCode
            lastEtag = conn.getHeaderField("ETag")
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val remaining = conn.getHeaderField("x-ratelimit-remaining")?.toIntOrNull()
            return Triple(code, text, remaining)
        } finally { conn.disconnect() }
    }

    private fun plain(code: Int, remaining: Int?): String = when {
        code == 401 -> "깃허브 열쇠가 맞지 않거나 기한이 지났어요"
        (code == 403 || code == 429) && remaining == 0 -> "깃허브 사용 한도가 찼어요. 조금 뒤에 다시 해 주세요"
        code == 403 -> "이 열쇠로는 이 저장소를 읽을 수 없어요"
        code == 404 -> "파일이 없거나, 열쇠가 이 저장소를 볼 수 없어요"
        code in 300..399 -> "깃허브가 다른 곳으로 보내려 해서 멈췄어요"
        else -> "깃허브가 오류를 냈어요($code)"
    }

    companion object {
        const val API = "https://api.github.com"
        const val API_VERSION = "2022-11-28"
        val COORDINATOR_FILES = listOf("CLAUDE.md", "docs/WORK_BOARD.md", "docs/notes/COORDINATOR_QUEUE.md")
        private val NAME = Regex("^[A-Za-z0-9._-]{1,100}$")
        private val REF = Regex("^[A-Za-z0-9._/-]{1,200}$")
        private val LOOPBACK = Regex("^http://127\\.0\\.0\\.1:\\d{1,5}$")

        fun safePath(p: String): Boolean =
            p.isNotBlank() && p.length <= 400 && !p.startsWith("/") && !p.endsWith("/") &&
                p.none { it == '?' || it == '#' || it == '\\' || it.code < 0x20 } &&
                p.split('/').none { it.isEmpty() || it == "." || it == ".." }

        /** For tests: names the JSON an api.github.com file answer has (type, encoding, base64 content). */
        internal fun fileJson(text: String): String = JSONObject()
            .put("type", "file").put("encoding", "base64")
            .put("content", Base64.getMimeEncoder().encodeToString(text.toByteArray(Charsets.UTF_8)))
            .toString()

        internal fun dirJson(): String = JSONArray().put(JSONObject().put("type", "file").put("name", "a.md")).toString()
    }
}
