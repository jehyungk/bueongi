package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject

/**
 * 3.9 "할 일 제안" (suggested tasks, only from accounts the user connects, read-only): the
 * phone's own calendar (the accounts the person added to the phone) is read through the calendar provider, read-only,
 * only with "달력 읽기" (READ_CALENDAR) on, and only when the model asks with read_calendar — which it is told to do only
 * when the user asks about their schedule or for suggestions. Nothing is written. Mail is not built: the phone has no
 * shared mail store an app may read; a Google mail connection would need the user's own sign-in set up (not done, said
 * plainly). Pure part here; the phone part (CalendarContract query) is in TalkActivity.
 */
object CalendarTool {
    data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean, val where: String)

    const val MAX_DAYS = 31
    const val MAX_EVENTS = 60

    fun tool(): JSONObject = JSONObject().put("name", "read_calendar")
        .put("description", "Read the user's phone calendar (read-only) for the next N days, only when the user asks about their schedule or for task suggestions.")
        .put("strict", true)
        .put("input_schema", JSONObject().put("type", "object")
            .put("properties", JSONObject().put("days", JSONObject().put("type", "integer").put("description", "1 to 31")))
            .put("required", JSONArray().put("days")).put("additionalProperties", false))

    const val PROMPT = "\n\n<schedule>With 달력 읽기 on you may read the phone calendar with read_calendar (read-only) when the user asks about their " +
        "schedule or for suggestions, then suggest concrete tasks (what to prepare, when to leave, what to book). You cannot read mail: say " +
        "that mail is not connected yet.</schedule>"

    fun days(input: JSONObject?): Int = (input?.optInt("days", 7) ?: 7).coerceIn(1, MAX_DAYS)

    fun result(id: String, allowed: Boolean, events: List<Event>?, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): JSONObject {
        val o = JSONObject().put("type", "tool_result").put("tool_use_id", id)
        if (!allowed) return o.put("content", "달력 읽기 권한이 꺼져 있어요. 사용자가 권한 한눈에서 ‘달력 읽기’를 켜야 해요.").put("is_error", true)
        if (events == null) return o.put("content", "달력을 읽지 못했어요.").put("is_error", true)
        val f = java.time.format.DateTimeFormatter.ofPattern("M/d(E) HH:mm", java.util.Locale.KOREAN).withZone(zone)
        val arr = JSONArray()
        events.sortedBy { it.begin }.take(MAX_EVENTS).forEach { e ->
            arr.put(JSONObject().put("title", e.title.take(80)).put("when", if (e.allDay) f.format(java.time.Instant.ofEpochMilli(e.begin)).substringBefore(" ") + " 하루 종일" else f.format(java.time.Instant.ofEpochMilli(e.begin)))
                .put("where", e.where.take(60)))
        }
        return o.put("content", JSONObject().put("events", arr).put("count", events.size).toString())
    }
}
