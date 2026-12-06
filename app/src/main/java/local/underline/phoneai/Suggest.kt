package local.underline.phoneai

/**
 * Helps a first-time person find what the app can do (the map especially) without a long menu. Two answers here:
 *  - things to try, shown as buttons on the resting screen before the first question; a tap starts the
 *    conversation with that sentence;
 *  - "길 찾아 줘" (or "지도" alone) with no place in it: the app first asks where to go, and the next sentence is
 *    taken as the place, so the map opens on the place instead of searching for the words "길 찾아 줘".
 */
object Suggest {
    /** The sentences shown as buttons, in this order. */
    // 3.9: six things to try - the first three as before, then call, order, booking.
    val CHIPS = listOf("길 찾아 줘", "영어 통역해 줘", "이거 뭐야?", "가게에 전화해서 물어봐 줘", "배달 주문해 줘", "식당 예약해 줘")

    /** What the app asks before opening the map when no place was said. */
    const val WHERE = "어디로 갈까요? 가고 싶은 곳을 말해 주세요."

    // Words of a request for a way or a map that carry no place (our list).
    private val ASK_WORDS = setOf("길", "길을", "찾아", "찾아줘", "찾아 줘", "줘", "주세요", "찾기", "길찾기", "지도", "지도를",
        "보여", "보여줘", "알려", "알려줘", "좀", "부탁해", "열어", "열어줘", "켜", "켜줘")

    /** True when [text] asks for a way or a map but names no place ("길 찾아 줘", "지도", "길 좀 알려 줘"). */
    fun asksWhere(text: String): Boolean {
        val words = text.replace(Regex("[?!.,~]"), " ").trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return false
        val wayOrMap = text.contains("길") || text.contains("지도")
        return wayOrMap && words.all { it in ASK_WORDS }
    }

    /** The place the person said after [WHERE], made into a way request the map router understands. */
    fun wayTo(place: String) = place.trim().removeSuffix(".").removeSuffix("요") + " 가는 길"

    /** Said after [WHERE] to drop it ("그만", "아니", "됐어", "취소"). */
    fun dropsIt(text: String) = listOf("그만", "아니", "됐어", "취소").any { it in text }
}
