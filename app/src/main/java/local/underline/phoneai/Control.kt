package local.underline.phoneai

/**
 * Phone control commands (2.0). Pure and JVM-tested.
 * A spoken sentence becomes one fixed action from a short list; the AI never plans a chain of taps on its own (Play's
 * accessibility policy forbids autonomous AI control for Play apps — this app is sideloaded, but the safer
 * shape is kept). Anything that could spend money, send a message or place a call needs one tap to confirm, and every
 * action goes into a log the person can read.
 */
object Control {
    enum class Kind { HOME, BACK, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, OPEN_APP, CLICK, SCROLL_DOWN, SCROLL_UP, SCREENSHOT, LOCK_SCREEN }

    data class Action(val kind: Kind, val arg: String = "", val sensitive: Boolean = false)

    /** Words that make Picker choose phone control. */
    val WORDS = listOf("홈으로", "홈 화면", "뒤로 가", "최근 앱", "알림 열", "알림창", "빠른 설정", "열어 줘", "열어줘", "실행해", "켜 줘", "켜줘",
        "눌러 줘", "눌러줘", "눌러", "스크롤", "내려 줘", "내려줘", "올려 줘", "올려줘", "스크린샷", "화면 캡처", "화면 찍어", "화면 잠가", "폰 잠가")

    /** Money, messages and calls: always one tap to confirm. */
    private val SENSITIVE = listOf("결제", "송금", "이체", "구매", "주문", "보내기", "전송", "보내", "전화", "통화", "발신", "pay", "send", "call", "buy", "order",
        // 3.2: buttons that commit to something also need a tap — subscribing, agreeing, signing up,
        // cancelling a plan, deleting, and a bare "확인"/"OK" that finalises whatever the screen was asking.
        "구독", "동의", "가입", "해지", "탈퇴", "삭제", "지우", "지워", "확인", "subscribe", "agree", "confirm", "delete")

    /**
     * 3.2: no press on a partial text match. Which on-screen label to press for [want]: an exact match (spaces and
     * case ignored) wins; otherwise a label that contains it only if it is the ONLY such label. Several partial matches
     * → null, so the phone asks instead of guessing. Pure, JVM-tested.
     */
    /**
     * 3.3: firmer than a word list. Checks on the thing that would really be pressed, from the
     * AccessibilityNodeInfo reference: isEnabled ("Gets whether this node is enabled"), isVisibleToUser ("Gets whether
     * this node is visible to the user"), getClassName ("Gets the class this node comes from"). [label] is everything
     * the pressed element says (its own text and description and all text inside it), so a button whose words are split
     * over several pieces is still read whole. Returns null when it is fine, otherwise why not (plain Korean).
     */
    fun refuse(className: String, enabled: Boolean, visible: Boolean, password: Boolean, label: String, want: String, confirmed: Boolean): String? = when {
        !enabled -> "그 단추는 지금 누를 수 없게 꺼져 있어요."
        !visible -> "그 단추가 화면에 보이지 않아서 누르지 않았어요."
        password || className.endsWith("EditText") -> "글 칸은 누르지 않아요. 무엇을 쓸지 말해 주세요."
        sensitive(label) && !confirmed -> "‘${label.take(20)}’ 단추는 확인이 필요해서 누르지 않았어요. 그 글자를 그대로 말해 주세요."
        else -> null
    }

    fun pickTarget(labels: List<String>, want: String): Int? {
        fun norm(x: String) = x.filterNot(Char::isWhitespace).lowercase()
        val w = norm(want)
        if (w.isEmpty()) return null
        labels.indexOfFirst { norm(it) == w }.takeIf { it >= 0 }?.let { return it }
        val part = labels.indices.filter { norm(labels[it]).contains(w) }
        return part.singleOrNull()
    }

    fun sensitive(s: String) = SENSITIVE.any { s.contains(it, ignoreCase = true) }

    /**
     * 3.6: what phone control can do, said to the person in plain words, so an ask
     * outside it gets an honest "아직 못 해요" instead of silence or a wrong try.
     */
    val CAN = listOf("홈 화면으로 가기", "뒤로 가기", "최근 앱 보기", "알림창 열기", "빠른 설정 열기", "앱 열기", "화면 찍기", "화면 잠그기(확인 뒤)",
        "화면에 보이는 글자의 단추 누르기", "화면 위아래로 넘기기", "앱 열어서 글 쓰고 보내기 같은 여러 단계(순서를 먼저 보여 줌)")

    fun canSay(): String = "제가 할 수 있는 조종은 " + CAN.joinToString(", ") + "이에요. 돈·문자·전화·지우기는 매번 물어봐요."

    // Settings the phone keeps to itself: an accessibility service cannot switch these (we only press visible buttons),
    // so say so instead of trying to "open an app" called 와이파이. Our word list.
    private val SETTING_WORDS = listOf("와이파이", "wifi", "블루투스", "비행기 모드", "밝기", "음량", "볼륨", "소리 키", "소리 줄", "무음", "진동 모드",
        "데이터 꺼", "데이터 켜", "위치 꺼", "위치 켜", "손전등", "플래시", "전원 꺼", "재부팅", "다시 켜", "화면 꺼")

    /** 3.6: a control ask we cannot do → plain reason; null when it is not one of those. Pure, JVM-tested. */
    fun cannot(text: String): String? {
        val t = text.trim().lowercase()
        if (SETTING_WORDS.none { t.contains(it) }) return null
        if (listOf("켜", "꺼", "올려", "내려", "키워", "줄여", "바꿔", "해 줘", "해줘").none { t.contains(it) }) return null
        return "그건 아직 못 해요. 와이파이·블루투스·소리·밝기 같은 휴대폰 설정은 제가 바꾸지 못해요. 빠른 설정을 열어 드릴 수는 있어요."
    }

    /** "뭐 조종할 수 있어?" and the like. */
    fun asksWhatCan(text: String): Boolean = (text.contains("조종") || text.contains("조정")) &&
        listOf("뭐", "무엇", "어떤", "할 수 있", "돼", "되나", "목록").any { text.contains(it) }

    fun parse(text: String): Action? {
        val t = text.trim()
        fun has(vararg w: String) = w.any { t.contains(it) }
        return when {
            // 3.7 add-on 3: global actions the accessibility service may do (AccessibilityService.performGlobalAction:
            // GLOBAL_ACTION_TAKE_SCREENSHOT, GLOBAL_ACTION_LOCK_SCREEN, API 28). Locking changes the phone's security
            // state → it is confirmed every time (sensitive).
            has("스크린샷", "화면 캡처", "화면캡처", "화면 찍어") -> Action(Kind.SCREENSHOT)
            has("화면 잠가", "화면 잠금", "폰 잠가", "휴대폰 잠가") -> Action(Kind.LOCK_SCREEN, "", true)
            has("홈으로", "홈 화면") -> Action(Kind.HOME)
            has("뒤로 가") -> Action(Kind.BACK)
            has("최근 앱") -> Action(Kind.RECENTS)
            has("빠른 설정") -> Action(Kind.QUICK_SETTINGS)
            has("알림 열", "알림창") -> Action(Kind.NOTIFICATIONS)
            has("내려 줘", "내려줘", "아래로 스크롤") -> Action(Kind.SCROLL_DOWN)
            has("올려 줘", "올려줘", "위로 스크롤") -> Action(Kind.SCROLL_UP)
            has("눌러") -> {
                val target = t.substringBefore("눌러").replace(Regex("(을|를|버튼|단추)\\s*$"), "").trim().trimEnd('을', '를').trim()
                if (target.isEmpty()) null else Action(Kind.CLICK, target, sensitive(target))
            }
            has("열어 줘", "열어줘", "실행해", "켜 줘", "켜줘") -> {
                val app = t.replace(Regex("(앱|어플)?\\s*(을|를)?\\s*(열어 ?줘|실행해 ?줘?|켜 ?줘).*$"), "").trim()
                if (app.isEmpty()) null else Action(Kind.OPEN_APP, app, sensitive(app))
            }
            else -> null
        }
    }

    fun describe(a: Action): String = when (a.kind) {
        Kind.HOME -> "홈 화면으로 갈게요"
        Kind.BACK -> "뒤로 갈게요"
        Kind.RECENTS -> "최근 앱을 열게요"
        Kind.NOTIFICATIONS -> "알림창을 열게요"
        Kind.QUICK_SETTINGS -> "빠른 설정을 열게요"
        Kind.OPEN_APP -> "${a.arg} 앱을 열게요"
        Kind.CLICK -> "뒤 화면에서 ${Josa.after("‘${a.arg}’", "을를")} 누를게요"
        Kind.SCROLL_DOWN -> "뒤 화면을 아래로 내릴게요"
        Kind.SCROLL_UP -> "뒤 화면을 위로 올릴게요"
        Kind.SCREENSHOT -> "화면을 찍을게요"
        Kind.LOCK_SCREEN -> "화면을 잠글게요"
    }

    /** Best app label match: exact (ignoring spaces and case), then contains. */
    fun matchApp(name: String, labels: List<String>): Int {
        fun n(s: String) = s.replace(" ", "").lowercase()
        val k = n(name)
        labels.indexOfFirst { n(it) == k }.let { if (it >= 0) return it }
        return labels.indexOfFirst { n(it).contains(k) || k.contains(n(it)) && n(it).length >= 2 }
    }
}
