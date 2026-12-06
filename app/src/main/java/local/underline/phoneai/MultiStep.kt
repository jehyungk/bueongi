package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject

/**
 * Multi-step phone control (2.5): one sentence → a step plan → a screen check at each step; money, messages, calls and
 * deleting need one confirm tap every time; a screen outside the plan stops the run and asks; password and payment
 * fields are never filled.
 * Pure and JVM-tested: plan request, plan parsing with hard limits, safety marks.
 *
 * Why confirmations come before the run: "Restrictions on starting activities from the background",
 * https://developer.android.com/guide/components/activities/background-starts — the exceptions read ("The app has a
 * visible window …", "SYSTEM_ALERT_WINDOW …", "bound by a service that has been granted permission …") do not include an
 * accessibility service, so the app cannot count on coming back to the front mid-run. So every sensitive step is shown and
 * tapped one by one while the app is still in front; during the run an unexpected screen stops everything.
 * Typing uses AccessibilityNodeInfo.ACTION_SET_TEXT with ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE and never runs on a node
 * where isPassword() ("Gets whether this node is a password") is true or whose label looks like a payment/login field.
 */
object MultiStep {
    enum class Do { OPEN_APP, TAP, TYPE, SCROLL_DOWN, SCROLL_UP, BACK, HOME }

    data class Step(val act: Do, val arg: String, val expect: String, val sensitive: Boolean)
    data class Plan(val steps: List<Step>, val ask: String)

    const val MAX_STEPS = 6

    private val JOIN = listOf("하고 ", "한 다음", "한 뒤", "열어서", "들어가서", "해서 ", "그리고", "다음에", "찾아서")
    private val ACT = listOf("열어", "눌러", "보내", "써 ", "적어", "찾아", "켜", "들어가")

    /** A sentence that asks for more than one action on the phone. */
    fun looksMulti(t: String) = JOIN.any { it in t } && ACT.count { it in t } >= 1 && !t.contains("코드")

    /** Words that make a step need its own confirm tap (money, messages, calls, deleting). */
    private val SENSITIVE = listOf("결제", "송금", "이체", "구매", "주문", "보내", "전송", "전화", "통화", "발신", "삭제", "지우", "지워", "탈퇴",
        "구독", "동의", "가입", "해지", "확인", "pay", "send", "call", "delete", "buy", "subscribe", "agree", "confirm")
    fun sensitive(s: String) = SENSITIVE.any { s.contains(it, ignoreCase = true) }

    /** Fields we never fill, whatever the plan says. */
    private val SECRET = listOf("비밀번호", "암호", "password", "passcode", "pin", "카드", "card", "cvc", "cvv", "유효기간", "계좌", "주민", "결제", "otp", "인증번호")
    fun secretField(hintOrId: String?, isPassword: Boolean) = isPassword || SECRET.any { (hintOrId ?: "").contains(it, ignoreCase = true) }

    const val SYSTEM = "You plan actions on the user's Android phone (Samsung Galaxy, Korean UI). Output JSON only, no prose: " +
        "{\"steps\":[{\"do\":\"open_app|tap|type|scroll_down|scroll_up|back|home\",\"arg\":\"app name, the exact visible button text, or the text to type\"," +
        "\"expect\":\"a short visible text that should be on screen after this step, or empty\"}],\"ask\":\"\"}. " +
        "At most 6 steps. open_app only as the first step. Use the button labels people actually see in Korean apps. " +
        "Never plan typing passwords, PINs, card or account numbers, or anything for logging in or paying; if the task needs that, " +
        "or is unclear, or could cause harm, return {\"steps\":[],\"ask\":\"one short Korean question or reason\"}."

    fun body(text: String, choice: ModelChoice = Router.SONNET_MED): String = JSONObject()
        .put("model", choice.id).put("max_tokens", choice.maxTokens)
        .put("output_config", JSONObject().put("effort", choice.effort))
        .put("system", SYSTEM)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", text.trim())))
        .toString()

    /** Parses the model's JSON (tolerating text around it) and enforces the limits; anything odd → empty plan with a reason. */
    fun parse(reply: String): Plan {
        val a = reply.indexOf('{'); val b = reply.lastIndexOf('}')
        if (a < 0 || b <= a) return Plan(emptyList(), "계획을 읽지 못했어요.")
        val o = try { JSONObject(reply.substring(a, b + 1)) } catch (e: Exception) { return Plan(emptyList(), "계획을 읽지 못했어요.") }
        val ask = o.optString("ask")
        val arr = o.optJSONArray("steps") ?: JSONArray()
        if (arr.length() == 0) return Plan(emptyList(), ask.ifEmpty { "무엇을 할지 정하지 못했어요." })
        if (arr.length() > MAX_STEPS) return Plan(emptyList(), "단계가 너무 많아서 하지 않을게요. 더 작게 나눠 말해 주세요.")
        val steps = mutableListOf<Step>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: return Plan(emptyList(), "계획을 읽지 못했어요.")
            val act = when (s.optString("do")) {
                "open_app" -> Do.OPEN_APP; "tap" -> Do.TAP; "type" -> Do.TYPE; "scroll_down" -> Do.SCROLL_DOWN
                "scroll_up" -> Do.SCROLL_UP; "back" -> Do.BACK; "home" -> Do.HOME
                else -> return Plan(emptyList(), "모르는 단계가 있어서 하지 않을게요.")
            }
            val arg = s.optString("arg").trim()
            if (act == Do.OPEN_APP && i != 0) return Plan(emptyList(), "앱 열기는 첫 단계에서만 해요.")
            if ((act == Do.TAP || act == Do.TYPE || act == Do.OPEN_APP) && arg.isEmpty()) return Plan(emptyList(), "빈 단계가 있어서 하지 않을게요.")
            if (act == Do.TYPE && secretField(arg, false) && arg.any(Char::isDigit)) return Plan(emptyList(), "비밀번호나 결제 정보처럼 보이는 글은 쓰지 않아요.")
            steps += Step(act, arg, s.optString("expect").trim(), sensitive(arg) || (act == Do.TAP && sensitive(s.optString("expect"))))
        }
        return Plan(steps, ask)
    }

    fun say(s: Step): String = when (s.act) {
        Do.OPEN_APP -> "${s.arg} 앱 열기"; Do.TAP -> "‘${s.arg}’ 누르기"; Do.TYPE -> "‘${s.arg}’ 쓰기"
        Do.SCROLL_DOWN -> "아래로 내리기"; Do.SCROLL_UP -> "위로 올리기"; Do.BACK -> "뒤로"; Do.HOME -> "홈 화면"
    }
}
