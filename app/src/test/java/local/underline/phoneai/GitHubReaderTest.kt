package local.underline.phoneai

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

/**
 * GitHubReader against a stand-in server on 127.0.0.1 that answers in the shape the api.github.com contents
 * endpoint returns (file -> {"type":"file","encoding":"base64",...}, folder -> JSON array). No real token, nothing
 * leaves this machine. It proves our request, guards and parsing, not the real service.
 */
class GitHubReaderTest {
    private lateinit var server: HttpServer
    private lateinit var base: String
    private val seen = mutableListOf<Map<String, String>>()

    @Before fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            seen += mapOf(
                "method" to ex.requestMethod, "path" to ex.requestURI.rawPath, "query" to (ex.requestURI.rawQuery ?: ""),
                "auth" to ex.requestHeaders.getFirst("Authorization").orEmpty(),
                "accept" to ex.requestHeaders.getFirst("Accept").orEmpty(),
                "version" to ex.requestHeaders.getFirst("X-GitHub-Api-Version").orEmpty(),
            )
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            val p = ex.requestURI.rawPath
            val (code, body) = when {
                auth == "Bearer expired" -> 401 to """{"message":"Bad credentials"}"""
                auth == "Bearer spent" -> { ex.responseHeaders.add("x-ratelimit-remaining", "0"); 403 to """{"message":"API rate limit exceeded"}""" }
                p.endsWith("/contents/CLAUDE.md") -> { ex.responseHeaders.add("x-ratelimit-remaining", "4999"); 200 to GitHubReader.fileJson("# 규칙\n중국 관련 금지\n") }
                p.endsWith("/contents/docs/WORK_BOARD.md") -> 200 to GitHubReader.fileJson("게시판 ".repeat(50))
                p.endsWith("/contents/docs") -> 200 to GitHubReader.dirJson()
                p.endsWith("/contents/big.bin") -> 200 to """{"type":"file","encoding":"none","content":""}"""
                p.endsWith("/contents/moved.md") -> { ex.responseHeaders.add("Location", "http://example.invalid/x"); 302 to "" }
                p.contains("%20") -> 200 to GitHubReader.fileJson("빈칸 이름")
                else -> 404 to """{"message":"Not Found"}"""
            }
            val b = body.toByteArray(); ex.sendResponseHeaders(code, if (b.isEmpty()) -1 else b.size.toLong())
            if (b.isNotEmpty()) ex.responseBody.use { it.write(b) } else ex.close()
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun down() = server.stop(0)

    private fun reader() = GitHubReader("example-owner", "example-repo", base, 5_000)

    @Test fun readsOneFileWithReadOnlyGet() {
        val r = reader().read("test-token", "CLAUDE.md")
        assertTrue(r.ok); assertEquals("# 규칙\n중국 관련 금지\n", r.text); assertEquals(4999, r.remaining)
        val s = seen.single()
        assertEquals("GET", s["method"]); assertEquals("/repos/example-owner/example-repo/contents/CLAUDE.md", s["path"])
        assertEquals("ref=main", s["query"]); assertEquals("Bearer test-token", s["auth"])
        assertEquals("application/vnd.github+json", s["accept"]); assertEquals("2022-11-28", s["version"])
    }

    @Test fun badPathsAreRefusedBeforeAnyRequest() {
        for (p in listOf("../secret", "/etc/passwd", "docs/../x", "a?b", "a#b", "a\\b", "", "docs/", "a//b", "./a"))
            assertFalse(p, reader().read("t", p).ok)
        assertTrue(seen.isEmpty())
        assertFalse(reader().read("t", "CLAUDE.md", ref = "main?x=1").ok)
        assertFalse(reader().read("", "CLAUDE.md").ok); assertFalse(reader().read("a b", "CLAUDE.md").ok)
        assertTrue(seen.isEmpty())
    }

    @Test fun tokenGoesOnlyToGitHubOrLoopback() {
        assertTrue(runCatching { GitHubReader("o", "r", "https://evil.example") }.isFailure)
        assertTrue(runCatching { GitHubReader("o", "r", "http://api.github.com") }.isFailure)
        assertTrue(runCatching { GitHubReader("o/x", "r") }.isFailure)
        GitHubReader("o", "r") // the real host is allowed
    }

    @Test fun errorsArePlainKoreanAndNeverShowTheToken() {
        val r401 = reader().read("expired", "CLAUDE.md")
        assertFalse(r401.ok); assertEquals(401, r401.code); assertEquals("깃허브 열쇠가 맞지 않거나 기한이 지났어요", r401.error)
        val rLimit = reader().read("spent", "CLAUDE.md")
        assertEquals("깃허브 사용 한도가 찼어요. 조금 뒤에 다시 해 주세요", rLimit.error)
        val r404 = reader().read("test-token", "nope.md")
        assertEquals(404, r404.code); assertNull(r404.text)
        for (r in listOf(r401, rLimit, r404)) assertFalse(r.error!!.contains("expired") || r.error!!.contains("test-token"))
    }

    @Test fun folderBigFileAndRedirectAreNotRead() {
        assertEquals("파일이 아니라 폴더예요", reader().read("t", "docs").error)
        assertEquals("파일이 너무 커서 이 길로는 못 읽어요", reader().read("t", "big.bin").error)
        val moved = reader().read("t", "moved.md")
        assertFalse(moved.ok); assertEquals(302, moved.code)
        assertEquals(3, seen.size) // the redirect was not followed
    }

    @Test fun spacesInNamesAreEncoded() {
        val r = reader().read("t", "docs/a b.md")
        assertTrue(r.ok); assertEquals("/repos/example-owner/example-repo/contents/docs/a%20b.md", seen.single()["path"])
    }

    @Test fun coordinatorContextKeepsOrderCutsAndListsMissing() {
        val (ctx, missing) = reader().coordinatorContext("t", maxEach = 40)
        assertTrue(ctx.startsWith("<file path=\"CLAUDE.md\" ref=\"main\">\n# 규칙"))
        assertTrue(ctx.indexOf("CLAUDE.md") < ctx.indexOf("docs/WORK_BOARD.md"))
        assertTrue(ctx.contains("…(잘림)"))
        assertEquals(listOf("docs/notes/COORDINATOR_QUEUE.md"), missing) // stand-in has no such file: listed, not invented
        val (small, cut) = reader().coordinatorContext("t", maxTotal = 60)
        assertTrue(small.length <= 60); assertTrue(cut.contains("docs/WORK_BOARD.md"))
    }
}
