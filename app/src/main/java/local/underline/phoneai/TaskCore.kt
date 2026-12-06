package local.underline.phoneai

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Rule-based core of the task helper, ported from a Python task helper (task_helper.py).
 * Same rules, same words, same order: calendar events -> "회의 준비"; text lines -> 결제/예약/회신/마감.
 * Suggest only: this file has no network, no sending, no calling, no paying, no calendar writing.
 *
 * Kept from the Python core (and checked by TaskCoreTest against the Python output on the same sample):
 *  - RFC 5545 (https://www.rfc-editor.org/rfc/rfc5545): 3.1 line unfolding, 3.3.5 DTSTART forms
 *    (date, floating, UTC "Z", TZID), 3.8.1.11 STATUS (CANCELLED dropped, TENTATIVE noted), RRULE noted.
 *  - Every suggestion is labelled "제안" and carries the exact source line.
 * Not ported: .eml/JSON mail and the reply/follow-up checks (need mail headers); a picked text file
 * is read like one mail body with "today" as its date.
 */
data class Source(val file: String, val where: String, val text: String)

data class Suggestion(
    val kind: String,
    val what: String,
    val whenDate: LocalDate?,
    val why: String,
    val source: Source,
    val label: String = "제안",
)

data class Event(
    val file: String,
    val summary: String,
    val startDate: LocalDate?,
    val startTime: LocalDateTime?,
    val status: String,
    val recurring: Boolean,
    val summaryLine: Pair<Int, String>?,
)

data class TaskReport(
    val suggestions: List<Suggestion>,
    val lines: Int,
    val events: Int,
    val skipped: List<Pair<String, String>>,
    val today: LocalDate,
)

object TaskCore {
    private val ISO = Regex("(20\\d\\d)[-./](\\d{1,2})[-./](\\d{1,2})")
    private val KO = Regex("(?:(20\\d\\d)년\\s*)?(\\d{1,2})월\\s*(\\d{1,2})일")
    private val SLASH = Regex("(?<![\\d/])(\\d{1,2})/(\\d{1,2})(?![\\d/])")
    private val REL = listOf("오늘" to 0L, "내일" to 1L, "모레" to 2L)

    private data class Rule(val kind: String, val words: List<String>, val what: String, val why: String)

    private val MAIL_RULES = listOf(
        Rule("결제", listOf("결제", "납부", "입금", "청구", "송금", "invoice", "payment"),
            "낼 돈이 있는지 확인하기 (돈은 직접 내세요)", "메일에 이 말이 있어요: '{w}'"),
        Rule("예약", listOf("예약", "booking", "reservation"),
            "예약할 일인지, 이미 된 예약인지 확인하기", "메일에 이 말이 있어요: '{w}'"),
        Rule("회신", listOf("회신", "답장", "답변 부탁", "답변 주", "알려주", "알려 주", "reply", "rsvp"),
            "답장 쓰기 (초안만, 보내기는 직접)", "메일이 답을 바라고 있어요: '{w}'"),
        Rule("마감", listOf("마감", "까지", "기한", "deadline", "due"),
            "마감 전에 끝내기", "메일에 기한을 뜻하는 말이 있어요: '{w}'"),
    )
    private val CANCEL_WORDS = listOf("취소", "cancel")
    private val PREP_WORDS = listOf("회의", "미팅", "면담", "발표", "meeting", "인터뷰", "상담")
    val GROUPS = listOf(
        "지난 날짜 (이미 지났을 수 있어요)", "오늘·내일", "이번 주 (7일 안)", "그 뒤", "날짜 없음",
    )

    fun match(text: String, words: List<String>): String? {
        val low = text.lowercase()
        return words.firstOrNull { low.contains(it.lowercase()) }
    }

    private fun date(y: Int, m: Int, d: Int): LocalDate? =
        try { LocalDate.of(y, m, d) } catch (e: DateTimeException) { null }

    /** First date written in the line; same order and year rule as find_date() in task_helper.py. */
    fun findDate(text: String, base: LocalDate?): LocalDate? {
        ISO.findAll(text).forEach { m ->
            date(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())?.let { return it }
        }
        for (rx in listOf(KO, SLASH)) {
            for (m in rx.findAll(text)) {
                val g = m.groupValues
                val year = if (rx === KO && g[1].isNotEmpty()) g[1].toInt() else null
                val mon = g[g.size - 2].toInt()
                val day = g[g.size - 1].toInt()
                val y = year ?: base?.year ?: continue
                var d = date(y, mon, day) ?: continue
                if (year == null && base != null && d.isBefore(base.minusDays(31))) d = d.withYear(y + 1)
                return d
            }
        }
        if (base != null) REL.forEach { (w, add) -> if (text.contains(w)) return base.plusDays(add) }
        return null
    }

    /** RFC 5545 DTSTART: returns (date, time-or-null) shown in [zone]. */
    fun parseDtStart(rawLine: String, zone: ZoneId): Pair<LocalDate, LocalDateTime?>? {
        val head = rawLine.substringBefore(":")
        val value = rawLine.substringAfter(":", "").trim()
        val params = head.split(";").drop(1).filter { "=" in it }
            .associate { it.substringBefore("=").uppercase() to it.substringAfter("=") }
        val m = Regex("(\\d{4})(\\d{2})(\\d{2})(?:T(\\d{2})(\\d{2})(\\d{2})(Z)?)?").matchEntire(value) ?: return null
        val g = m.groupValues
        return try {
            if (g[4].isEmpty() || params["VALUE"]?.uppercase() == "DATE") {
                LocalDate.of(g[1].toInt(), g[2].toInt(), g[3].toInt()) to null
            } else {
                val t = LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt())
                val shown = when {
                    g[7].isNotEmpty() -> t.atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDateTime()
                    params.containsKey("TZID") -> try {
                        t.atZone(ZoneId.of(params.getValue("TZID").trim('"'))).withZoneSameInstant(zone).toLocalDateTime()
                    } catch (e: DateTimeException) { t } // unknown zone name: keep the written local time
                    else -> t // floating time: as written
                }
                shown.toLocalDate() to shown
            }
        } catch (e: DateTimeException) { null }
    }

    private fun unescape(s: String) =
        s.replace("\\n", " ").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\").trim()

    fun readIcs(fileName: String, text: String, zone: ZoneId): List<Event> {
        val logical = mutableListOf<Pair<Int, String>>()
        text.lines().forEachIndexed { i, raw ->
            val line = raw.removeSuffix("\r")
            if ((line.startsWith(" ") || line.startsWith("\t")) && logical.isNotEmpty()) {
                val (n0, prev) = logical.last()
                logical[logical.lastIndex] = n0 to prev + line.substring(1)
            } else logical += (i + 1) to line
        }
        val events = mutableListOf<Event>()
        var cur: MutableMap<String, Pair<Int, String>>? = null
        for ((no, line) in logical) {
            when {
                line == "BEGIN:VEVENT" -> cur = mutableMapOf()
                line == "END:VEVENT" && cur != null -> {
                    val c = cur
                    val summary = unescape((c["SUMMARY"]?.second ?: "SUMMARY:").substringAfter(":"))
                    val status = (c["STATUS"]?.second ?: "STATUS:").substringAfter(":").trim().uppercase()
                    val start = c["DTSTART"]?.let { parseDtStart(it.second, zone) }
                    events += Event(fileName, summary, start?.first, start?.second, status, "RRULE" in c, c["SUMMARY"])
                    cur = null
                }
                cur != null && ":" in line -> {
                    val name = line.substringBefore(":").substringBefore(";").uppercase()
                    cur.putIfAbsent(name, no to line)
                }
            }
        }
        return events
    }

    fun suggestFromEvent(ev: Event): List<Suggestion> {
        val w = match(ev.summary, PREP_WORDS) ?: return emptyList()
        val day = ev.startDate ?: return emptyList()
        val (no, raw) = ev.summaryLine ?: (0 to ev.summary)
        val at = ev.startTime?.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) ?: day.toString()
        var why = "${at}에 열리는 일정이고, 이름에 이 말이 있어요: '$w'. 하루 전에 준비하면 좋아요"
        if (ev.status == "TENTATIVE") why += ". 아직 확정되지 않은 일정이에요"
        if (ev.recurring) why += ". 되풀이 일정이라 첫 번째 날만 봤어요"
        return listOf(Suggestion("회의 준비", "[${ev.summary}] 준비하기 (자료·질문 미리 보기)",
            day.minusDays(1), why, Source(ev.file, "${no}번째 줄", raw.trim())))
    }

    /** One suggestion per kind per text, as suggest_from_mail() with answered=false and no subject. */
    fun suggestFromText(fileName: String, text: String, base: LocalDate): List<Suggestion> {
        val lines = text.lines().mapIndexedNotNull { i, t -> t.trim().takeIf { it.isNotEmpty() }?.let { "${i + 1}번째 줄" to it } }
        data class Hit(val where: String, val text: String, val w: String, val d: LocalDate?)
        val hits = linkedMapOf<String, MutableList<Hit>>()
        for ((where, t) in lines) {
            for (r in MAIL_RULES) {
                val w = match(t, r.words) ?: continue
                hits.getOrPut(r.kind) { mutableListOf() } += Hit(where, t, w, findDate(t, base))
                break
            }
        }
        val out = mutableListOf<Suggestion>()
        for (r in MAIL_RULES) {
            val hs = hits[r.kind] ?: continue
            var h = hs.firstOrNull { it.d != null } ?: hs.first()
            var what = r.what
            var why = r.why
            if (r.kind == "마감" && h.d == null) continue
            if (r.kind == "예약") {
                hs.firstOrNull { match(it.text, CANCEL_WORDS) != null }?.let {
                    h = it
                    what = "예약이 정말 취소됐는지, 다시 잡을지 확인하기"
                    why = "한 줄에 두 말이 함께 있어요: '{w}', '" + match(it.text, CANCEL_WORDS) + "'"
                }
            }
            out += Suggestion(r.kind, "[$fileName] $what", h.d,
                why.replace("{w}", h.w).replace("메일", "글") + (h.d?.let { ". 그 줄의 날짜는 $it" } ?: ""),
                Source(fileName, h.where, h.text))
        }
        return out
    }

    /** Same sort as Suggestion.sort_key in task_helper.py: dated first, then date, kind, file. */
    private val order = compareBy<Suggestion>({ it.whenDate == null }, { it.whenDate ?: LocalDate.MAX }, { it.kind }, { it.source.file })

    fun collect(files: List<Pair<String, String>>, today: LocalDate, zone: ZoneId): TaskReport {
        val sug = mutableListOf<Suggestion>()
        val skipped = mutableListOf<Pair<String, String>>()
        var events = 0
        var lines = 0
        for ((name, text) in files) {
            if (name.lowercase().endsWith(".ics") || text.contains("BEGIN:VCALENDAR")) {
                for (ev in readIcs(name, text, zone)) {
                    events++
                    if (ev.status == "CANCELLED") { skipped += ev.file to "취소된 일정이라 뺐어요: ${ev.summary}"; continue }
                    sug += suggestFromEvent(ev)
                }
            } else {
                lines += text.lines().count { it.isNotBlank() }
                sug += suggestFromText(name, text, today)
            }
        }
        return TaskReport(sug.sortedWith(order), lines, events, skipped, today)
    }

    fun group(d: LocalDate?, t: LocalDate): String = when {
        d == null -> GROUPS[4]
        d.isBefore(t) -> GROUPS[0]
        !d.isAfter(t.plusDays(1)) -> GROUPS[1]
        !d.isAfter(t.plusDays(7)) -> GROUPS[2]
        else -> GROUPS[3]
    }

    fun render(rep: TaskReport): String = buildString {
        appendLine("기준 날짜 ${rep.today} · 읽은 글 줄 ${rep.lines}개 · 읽은 일정 ${rep.events}개 · 제안 ${rep.suggestions.size}개 · 뺀 것 ${rep.skipped.size}개")
        appendLine()
        appendLine("모두 제안이에요. 이 비서는 메일을 보내지도, 전화하지도, 돈을 내지도, 일정을 바꾸지도 않아요. '그 줄'을 직접 보고 맞는지 확인해 주세요.")
        if (rep.suggestions.isEmpty()) { appendLine(); appendLine("찾은 제안이 없어요.") }
        var n = 0
        for (g in GROUPS) {
            val items = rep.suggestions.filter { group(it.whenDate, rep.today) == g }
            if (items.isEmpty()) continue
            appendLine(); appendLine("■ $g (${items.size}개)")
            for (s in items) {
                n++
                appendLine()
                appendLine("$n. [${s.label}] ${s.kind} · ${s.what}")
                appendLine("  언제: ${s.whenDate ?: "날짜 없음"}")
                appendLine("  까닭: ${s.why}")
                appendLine("  어디서: ${s.source.file}, ${s.source.where}")
                appendLine("  그 줄: ${s.source.text}")
            }
        }
        if (rep.skipped.isNotEmpty()) {
            appendLine(); appendLine("■ 뺀 것과 까닭")
            rep.skipped.forEach { (f, why) -> appendLine("  $f: $why") }
        }
    }
}
