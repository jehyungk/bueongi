package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.9 call helper (no recording, says it is an AI first) and read-only calendar. Pure JVM; real calls not tried (폴드7 실기 확인 안 됨). */
class CallAndCalendarTest {
    @Test fun callRequestsAreRead() {
        val a = CallHelper.parse("김밥천국에 전화해서 7시에 두 명 자리 있는지 물어봐 줘")!!
        assertEquals("김밥천국", a.who); assertNull(a.number); assertTrue(a.goal.startsWith("7시에 두 명"))
        val b = CallHelper.parse("02-123-4567로 전화해서 영업시간 물어봐 줘")!!
        assertEquals("021234567", b.number); assertNull(b.who); assertEquals("영업시간 물어봐 줘", b.goal)
        assertNull(CallHelper.parse("엄마한테 전화해"))                    // no errand → the usual call path
        assertNull(CallHelper.parse("오늘 날씨 어때"))
    }

    @Test fun saysItIsAnAiFirstAndNeverReadsSecretNumbers() {
        assertTrue(CallHelper.disclose().contains("인공지능 비서") && CallHelper.disclose().contains("녹음하지 않아요"))
        assertEquals("그 번호는 사용자분이 직접 알려 드릴게요.", CallHelper.guard("카드 번호는 1234 5678 9012 3456이에요"))
        assertEquals("그 번호는 사용자분이 직접 알려 드릴게요.", CallHelper.guard("주민번호 900101-1234567"))
        assertEquals("두 명 예약할게요. 감사합니다.", CallHelper.guard("두 명 예약할게요. 감사합니다. ⟦end⟧"))
        assertTrue(CallHelper.ends("안녕히 계세요 ⟦end⟧"))
        val sys = CallHelper.system("자리 묻기")
        assertTrue(sys.contains("Never give card") && sys.contains("never agree to pay") && sys.contains("you are an AI assistant"))
    }

    @Test fun callTurnsAlternate() {
        val body = JSONObject(CallHelper.body("자리 묻기", listOf(false to "안녕하세요 인공지능 비서예요", true to "네 김밥천국입니다", true to "말씀하세요")))
        val m = body.getJSONArray("messages")
        val roles = (0 until m.length()).map { m.getJSONObject(it).getString("role") }
        assertEquals(listOf("user", "assistant", "user"), roles)
        assertTrue(m.getJSONObject(2).getString("content").contains("말씀하세요"))
        assertEquals("low", body.getJSONObject("output_config").getString("effort"))
    }

    @Test fun calendarIsReadOnlyAndNeedsThePermission() {
        val off = CalendarTool.result("t", allowed = false, events = null)
        assertTrue(off.getBoolean("is_error") && off.getString("content").contains("달력 읽기"))
        val z = java.time.ZoneId.of("Asia/Seoul")
        val t0 = java.time.ZonedDateTime.of(2026, 12, 2, 19, 0, 0, 0, z).toInstant().toEpochMilli()
        val r = CalendarTool.result("t", true, listOf(CalendarTool.Event("저녁 약속", t0, t0 + 7_200_000, false, "강남역")), z)
        val e = JSONObject(r.getString("content")).getJSONArray("events").getJSONObject(0)
        assertEquals("저녁 약속", e.getString("title")); assertEquals("12/2(수) 19:00", e.getString("when")); assertEquals("강남역", e.getString("where"))
        assertEquals(31, CalendarTool.days(JSONObject().put("days", 400))); assertEquals(1, CalendarTool.days(JSONObject().put("days", -3)))
        assertTrue(CalendarTool.PROMPT.contains("cannot read mail"))
        assertFalse(CalendarTool.tool().toString().contains("write"))
    }
}
