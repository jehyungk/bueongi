package local.underline.phoneai

/**
 * 3.9 "총괄이 부르기": the always-on service reads the call file ([PATH]) with the person's GitHub read key every
 * few minutes (If-None-Match, so an unchanged file costs a 304) and, for a new row, rings like an incoming call; on answer
 * 총괄's voice reads the line and the talk goes on. No phone number, no text message. 23:00–08:00 in Korea only rows marked
 * 급함 ring; others wait for the morning. The first read only remembers what is there (old rows never ring). Pure, JVM-tested.
 */
object CallUser {
    const val PATH = "docs/notes/CALL_USER.md"
    const val EVERY_MS = 5 * 60_000L
    val ZONE: java.time.ZoneId = java.time.ZoneId.of("Asia/Seoul")

    data class Row(val at: String, val urgent: Boolean, val text: String) {
        /** What identifies the row (time and words), remembered once rung. */
        val key: String get() = at.trim() + "|" + text.trim()
    }

    /** Rows of the table under the "| 시각(UTC) | 급함 | 말 |" header; other tables and lines are ignored. */
    fun rows(md: String): List<Row> {
        val out = ArrayList<Row>()
        var inTable = false
        for (line in md.lines()) {
            val l = line.trim()
            if (!l.startsWith("|")) { if (inTable) inTable = false; continue }
            val cells = l.trim('|').split('|').map { it.trim() }
            if (cells.size >= 3 && cells[0].startsWith("시각") && cells[1].startsWith("급함") && cells[2] == "말") { inTable = true; continue }
            if (!inTable || cells.all { it.matches(Regex("-{3,}|:?-+:?")) }) continue
            if (cells.size < 3 || cells[2].isBlank()) continue
            out += Row(cells[0], cells[1].contains("급함") || cells[1].equals("urgent", true), cells.drop(2).joinToString(" | ").take(400))
        }
        return out
    }

    /** 23:00 to 08:00 in Korea. */
    fun quiet(now: java.time.Instant): Boolean { val h = now.atZone(ZONE).hour; return h >= 23 || h < 8 }

    /**
     * Which rows to ring now, given the keys already rung ([seen], null = never read before). In quiet hours a normal row
     * waits (it is not marked seen, so it rings after 08:00). Returns (rows to ring, keys to remember).
     */
    fun due(rows: List<Row>, seen: Set<String>?, now: java.time.Instant): Pair<List<Row>, Set<String>> {
        if (seen == null) return emptyList<Row>() to rows.map { it.key }.toSet()
        val fresh = rows.filter { it.key !in seen }
        val ring = fresh.filter { it.urgent || !quiet(now) }
        return ring to (seen + ring.map { it.key })
    }

    /** What 총괄 says when the person answers. */
    fun spoken(r: Row) = "총괄이에요. " + (if (r.urgent) "급한 일이에요. " else "") + r.text
}
