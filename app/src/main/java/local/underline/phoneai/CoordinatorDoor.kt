package local.underline.phoneai

/**
 * The voice in the app is 총괄 itself (Coordinator), and that stays.
 * 3.9.1: "총괄 찾아 줘" / "총괄 불러 줘" (and 설정 > 다른 일 > 총괄 찾기) open the coordinator door page, which always finds
 * the current coordinator session, so a changing session number does not matter. Only claude.ai artifact and Claude Code
 * session links are opened ([safe]).
 */
object CoordinatorDoor {
    const val PAGE = "https://claude.ai/artifact/example-artifact-id"

    fun asks(text: String): Boolean {
        val t = text.replace(" ", "")
        return t.contains("총괄") && listOf("불러", "찾아", "연결", "열어", "어디", "들어와", "와줘", "나와").any { t.contains(it) }
    }

    private val SAFE = Regex("^https://claude\\.ai/(?:artifact/[A-Za-z0-9_-]{6,64}|code/session_[A-Za-z0-9]{10,64})/?$")

    /** Only claude.ai/artifact/… and claude.ai/code/session_… links. */
    fun safe(url: String): Boolean = SAFE.matches(url.trim())
}
