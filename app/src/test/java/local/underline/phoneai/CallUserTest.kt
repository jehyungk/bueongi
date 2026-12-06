package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant

/** 3.9 총괄이 부르기 (the app calls the person when something happens): table reading, quiet hours, first read, ETag. Pure JVM. */
class CallUserTest {
    private val md = """
        # 사용자 부르기
        꼴: | 시각(UTC) | 급함/보통 | 한 줄(쉬운 한국어) |

        | 시각(UTC) | 급함 | 말 |
        |---|---|---|
        | 2026-12-01T10:00Z | 보통 | 3.9 앱이 준비됐어요 |
        | 2026-12-01T15:00Z | 급함 | 휴대폰 결제 창이 떠 있어요 |

        | 다른 표 | 칸 | 말 |
        |---|---|---|
        | x | y | z |
    """.trimIndent()

    @Test fun readsOnlyTheCallTable() {
        val r = CallUser.rows(md)
        assertEquals(2, r.size)
        assertEquals(CallUser.Row("2026-12-01T10:00Z", false, "3.9 앱이 준비됐어요"), r[0])
        assertTrue(r[1].urgent)
    }

    @Test fun quietHoursAreKoreanNight() {
        assertTrue(CallUser.quiet(Instant.parse("2026-12-01T14:30:00Z")))    // 23:30 in Korea
        assertTrue(CallUser.quiet(Instant.parse("2026-12-01T22:59:00Z")))    // 07:59
        assertFalse(CallUser.quiet(Instant.parse("2026-12-01T23:00:00Z")))   // 08:00
        assertFalse(CallUser.quiet(Instant.parse("2026-12-01T13:59:00Z")))   // 22:59
    }

    @Test fun firstReadRingsNothingThenNewRowsRing() {
        val rows = CallUser.rows(md)
        val day = Instant.parse("2026-12-01T03:00:00Z")      // 12:00 in Korea
        val (none, seen) = CallUser.due(rows, null, day)
        assertTrue(none.isEmpty()); assertEquals(2, seen.size)
        val more = rows + CallUser.Row("2026-12-01T03:01Z", false, "결정이 필요해요")
        val (ring, seen2) = CallUser.due(more, seen, day)
        assertEquals(listOf("결정이 필요해요"), ring.map { it.text }); assertEquals(3, seen2.size)
        assertTrue(CallUser.due(more, seen2, day).first.isEmpty())        // never twice
    }

    @Test fun nightRingsOnlyUrgentAndNormalWaitsForMorning() {
        val night = Instant.parse("2026-12-01T15:00:00Z")    // 00:00 in Korea
        val rows = listOf(CallUser.Row("a", false, "보통 일"), CallUser.Row("b", true, "급한 일"))
        val (ring, seen) = CallUser.due(rows, emptySet(), night)
        assertEquals(listOf("급한 일"), ring.map { it.text })
        assertFalse(seen.contains(rows[0].key))                           // the normal one waits
        val morning = Instant.parse("2026-12-01T23:30:00Z")  // 08:30
        assertEquals(listOf("보통 일"), CallUser.due(rows, seen, morning).first.map { it.text })
        assertEquals("총괄이에요. 급한 일이에요. 급한 일", CallUser.spoken(rows[1]))
    }

    @Test fun ringingIsDeclared() {
        val m = File("src/main/AndroidManifest.xml").readText()
        assertTrue(m.contains("android.permission.USE_FULL_SCREEN_INTENT"))
    }

    /** If-None-Match goes out and a 304 means "unchanged" (GitHub REST conditional requests), against a local stand-in. */
    @Test fun etagSavesReads() {
        var sentTag: String? = null
        val srv = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                sentTag = ex.requestHeaders.getFirst("If-None-Match")
                if (sentTag == "\"v1\"") { ex.sendResponseHeaders(304, -1); ex.close(); return@createContext }
                val b = GitHubReader.fileJson(md).toByteArray()
                ex.responseHeaders.add("ETag", "\"v1\""); ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
            }
            start()
        }
        try {
            val g = GitHubReader(Coordinator.OWNER, Coordinator.REPO, base = "http://127.0.0.1:${srv.address.port}")
            val first = g.read("github_pat_test0123456789", CallUser.PATH)
            assertTrue(first.ok); assertEquals("\"v1\"", first.etag); assertNull(sentTag); assertEquals(2, CallUser.rows(first.text!!).size)
            val again = g.read("github_pat_test0123456789", CallUser.PATH, etag = first.etag)
            assertTrue(again.unchanged); assertEquals("\"v1\"", sentTag); assertNull(again.text)
        } finally { srv.stop(0) }
    }
}
