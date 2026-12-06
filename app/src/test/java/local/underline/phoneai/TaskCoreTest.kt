package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Same answers as the Python task helper on the same synthetic sample (src/test/resources/calendar.ics).
 * Expected values were produced by running that Python tool on the sample with today = 2026-12-01.
 */
class TaskCoreTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val today = LocalDate.of(2026, 12, 1)
    private fun ics() = javaClass.classLoader!!.getResource("calendar.ics")!!.readText()

    @Test fun calendarMatchesPythonOutput() {
        val rep = TaskCore.collect(listOf("calendar.ics" to ics()), today, zone)
        assertEquals(5, rep.events)
        assertEquals(listOf("calendar.ics" to "취소된 일정이라 뺐어요: 발표 연습"), rep.skipped)
        assertEquals(listOf("2026-12-02", "2026-12-07", "2026-12-09"), rep.suggestions.map { it.whenDate.toString() })
        assertEquals(listOf("7번째 줄", "18번째 줄", "25번째 줄"), rep.suggestions.map { it.source.where })
        assertEquals("SUMMARY:치과 상담 (정기 검진)", rep.suggestions[1].source.text)
        assertTrue(rep.suggestions[1].why.startsWith("2026-12-08 14:00에 열리는 일정이고, 이름에 이 말이 있어요: '상담'"))
        assertTrue(rep.suggestions[1].why.endsWith("아직 확정되지 않은 일정이에요"))
        // UTC 16:00 on 12-09 is 01:00 on 12-10 in Seoul (RFC 5545 "Z" form).
        assertTrue(rep.suggestions[2].why.startsWith("2026-12-10 01:00에"))
        assertTrue(rep.suggestions[2].why.endsWith("되풀이 일정이라 첫 번째 날만 봤어요"))
        assertTrue(rep.suggestions.all { it.label == "제안" })
    }

    @Test fun textNoteMatchesPythonRules() {
        // Python suggest_from_mail on the same three lines with sent=2026-12-01 gave:
        // 결제 2026-12-10 1번째 줄 / 예약 2026-12-02 2번째 줄 / 마감 2026-12-04 3번째 줄
        val note = "관리비 12월 10일까지 납부\n내일 치과 예약 확인\n보고서 마감 12/4\n"
        val s = TaskCore.suggestFromText("note.txt", note, today)
        assertEquals(listOf("결제", "예약", "마감"), s.map { it.kind })
        assertEquals(listOf("2026-12-10", "2026-12-02", "2026-12-04"), s.map { it.whenDate.toString() })
        assertEquals(listOf("1번째 줄", "2번째 줄", "3번째 줄"), s.map { it.source.where })
    }

    @Test fun cancelledBookingBecomesCancelCheck() {
        val s = TaskCore.suggestFromText("n.txt", "식당 예약 취소됨", today)
        assertTrue(s.single().what.contains("취소됐는지"))
    }

    @Test fun deadlineWithoutDateIsNotSuggested() {
        assertTrue(TaskCore.suggestFromText("n.txt", "빨리 끝낼 때까지", today).isEmpty())
    }

    @Test fun groupsLikePython() {
        assertEquals("오늘·내일", TaskCore.group(today.plusDays(1), today))
        assertEquals("이번 주 (7일 안)", TaskCore.group(today.plusDays(7), today))
        assertEquals("그 뒤", TaskCore.group(today.plusDays(8), today))
        assertEquals("지난 날짜 (이미 지났을 수 있어요)", TaskCore.group(today.minusDays(1), today))
        assertEquals("날짜 없음", TaskCore.group(null, today))
    }

    @Test fun renderSaysSuggestOnly() {
        val text = TaskCore.render(TaskCore.collect(listOf("calendar.ics" to ics()), today, zone))
        assertTrue(text.contains("보내지도, 전화하지도, 돈을 내지도, 일정을 바꾸지도 않아요"))
        assertFalse(text.contains("/home/"))
    }
}
