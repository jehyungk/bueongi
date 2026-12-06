package local.underline.phoneai

/**
 * 3.9: the words around the app's nickname ("부엉이") and the message for 총괄. Pure, JVM-tested.
 *  - [wake]: "부엉아", "부엉이야", "부엉이" at the start of a sentence call the app; what follows is the request.
 *    There is no official always-on wake word for an ordinary app that we could confirm: the hotword detection service page
 *    could not be read (404 on 2026-12-01, 확인 안 됨). So "부엉아" is heard only while the app is listening (on screen or in
 *    라이브 대화, whose microphone service the person starts on the screen — "you cannot create a `microphone` foreground
 *    service while your app is in the background", developer.android.com service-types page, read 2026-12-01).
 *  - [courier]: "총괄에게 전해 줘 …" → the words for 총괄, sent through the task wake-up (FixRoutine) with a label.
 *    The app never names a coordinator number; it is always 총괄.
 */
object Owl {
    const val NAME = "부엉이"
    // Answers to many forms of the name ("부엉아", "부엉!", "부엉이~") and stays silent on "아니야" or "너 안 불렀어".
    // The phrases these patterns must handle are in OwlTest.
    private const val SEP = "[\\s,.!?~…]*"
    private val WAKE = Regex("^\\s*(?:(?:야|저기|어이|이봐|헤이)[\\s,!~]*)?(?:(?:부\\s?엉\\s?(?:아|이\\s?야|이|님)|부엉)(?=$|[\\s,.!?~…]|부)$SEP)+")
    private val DISMISS = Regex("^(?:아니(?:야|요|에요|예요)?|아냐|(?:너|널|너를)?\\s*안\\s?불렀어(?:요)?|(?:너\\s?)?부른\\s?(?:거|것)\\s?아니(?:야|요|에요|예요)?)$SEP$")

    /** The request after the nickname ("" when only the name was said), or null when the sentence does not start with it. */
    fun wake(text: String): String? = WAKE.find(text)?.let { text.substring(it.range.last + 1).trim() }

    /** "아니야" / "너 안 불렀어" (alone, or right after the name): the person did not mean to call — say and show nothing. */
    fun dismiss(text: String): Boolean = DISMISS.matches((wake(text) ?: text).trim())

    /**
     * "부엉이 모양 보여 줘" also starts with the nickname, so [wake] leaves
     * "모양 보여 줘". Given those words after the name: true when they ask for a shape but name none, so the nickname itself is
     * the shape asked for ("부엉아, 부엉이 모양 보여 줘", "부엉이 로 바뀌어 봐" too). "부엉아, 하트 모양 보여 줘" stays a call (하트 is named).
     */
    fun nameIsShape(rest: String): Boolean =
        rest.isNotEmpty() && ShapeWords.asked(rest) == null && ShapeWords.asked("$NAME $rest") == NAME

    private val COURIER = listOf(
        Regex("^총괄(?:에게|한테|께)\\s*(?:이렇게\\s*)?(?:전해|말해|알려)\\s*(?:줘|주세요|줄래|)[\\s:,.]*(.+)$"),
        Regex("^(.+?)\\s*(?:라고|이라고|고)?\\s*총괄(?:에게|한테|께)\\s*(?:전해|말해|알려)\\s*(?:줘|주세요|줄래)?[.!]?$"),
    )

    /** "총괄에게 전해 줘 내일 회의 미뤄" / "내일 회의 미루라고 총괄한테 전해 줘" → the message, else null. */
    fun courier(text: String): String? {
        val t = text.trim()
        for (r in COURIER) r.find(t)?.let { m -> val msg = m.groupValues[1].trim().trimEnd('.', '!'); if (msg.length >= 2) return msg }
        return null
    }

    fun courierText(message: String, at: String = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()) =
        "[휴대폰 앱에서 사용자가 총괄에게 전하는 말 · $at] $message"
}
