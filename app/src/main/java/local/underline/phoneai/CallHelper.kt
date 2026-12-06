package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject

/**
 * 3.9 "통화 도우미": the person asks "가게에 전화해서 7시에 두 명 자리 있는지 물어봐
 * 줘"; after one confirm tap the phone places the call, and once the other side answers the 총괄 first says it is an AI
 * assistant for the person ([DISCLOSE]), then talks over the speaker and listens through the recogniser, one short sentence
 * a turn, with a live caption; the person can take over or hang up at any time. Nothing is recorded (no audio file), and
 * the model never gives card, account or ID numbers or agrees to pay ([guard]). The legal check (whether an AI may place
 * and speak in such calls) comes first and is not done yet (확인 안 됨). Pure, JVM-tested.
 */
object CallHelper {
    data class Ask(val number: String?, val who: String?, val goal: String)

    private val CALL = Regex("(.{1,20}?)(?:에|에게|한테|으로|로)?\\s*(?:대신\\s*)?전화(?:해서|하고|걸어서|해)\\s*(.*)")
    private val NUMBER = Regex("(0\\d{1,2})[- ]?(\\d{3,4})[- ]?(\\d{4})")

    /** "○○에 전화해서 …" → who or number, and what to say; null when it is not a call-for-me request. */
    fun parse(text: String): Ask? {
        val t = text.trim()
        if (!t.contains("전화")) return null
        val num = NUMBER.find(t)?.let { m -> m.groupValues[1] + m.groupValues[2] + m.groupValues[3] }
        val m = CALL.find(t) ?: return null
        val goal = m.groupValues[2].trim().trimEnd('.', '!').ifEmpty { return null }
        if (goal.length < 2) return null
        val who = m.groupValues[1].replace(NUMBER, "").trim().removeSuffix("대신").trim().takeIf { it.isNotEmpty() && num == null }
        return Ask(num, who, goal)
    }

    fun disclose(owner: String = "사용자") = "안녕하세요. 저는 $owner 님을 대신해 전화한 인공지능 비서예요. 통화는 녹음하지 않아요."

    const val END = "⟦end⟧"

    fun system(goal: String) = "You are on a live phone call in Korean, speaking for the user through the phone's speaker. You already said you " +
        "are the user's AI assistant. The user's goal: \"$goal\". Each turn: one or two short, polite spoken Korean sentences, no lists, no emoji. " +
        "Listen to what the other side said and move toward the goal. Never give card, account, resident registration or any ID numbers, " +
        "passwords or addresses that the goal does not state, and never agree to pay or sign up — say the user will handle that. If asked " +
        "something only the user knows, say you will check with the user. When the goal is done or the call should end, thank them, say " +
        "goodbye, and end the turn with $END. If the other side asks whether you are a person, say plainly that you are an AI assistant."

    fun body(goal: String, turns: List<Pair<Boolean, String>>, choice: ModelChoice = Router.SONNET_MED): String {
        val msgs = JSONArray()
        // the other side's words are the user turns, our spoken lines the assistant turns
        val start = "(통화가 이어졌고, 인공지능이라고 밝혔어요. 상대의 첫 말을 기다리는 중이 아니라면 용건을 말하세요.)"
        msgs.put(JSONObject().put("role", "user").put("content", start))
        var lastUser = true
        for ((other, text) in turns) {
            if (other == lastUser) {   // same role twice in a row: join, so roles alternate
                val o = msgs.getJSONObject(msgs.length() - 1); o.put("content", o.getString("content") + "\n" + text)
            } else msgs.put(JSONObject().put("role", if (other) "user" else "assistant").put("content", text))
            lastUser = other
        }
        if (!lastUser) msgs.put(JSONObject().put("role", "user").put("content", "(상대가 아직 말이 없어요)"))
        return JSONObject().put("model", choice.id).put("max_tokens", 300)
            .put("output_config", JSONObject().put("effort", "low")).put("system", system(goal)).put("messages", msgs).toString()
    }

    private val SECRET_NUM = Regex("\\d[\\d -]{8,}\\d")

    /** A spoken line is checked before it is said: long number runs (cards, accounts, IDs) are never read out. */
    fun guard(line: String): String {
        val clean = line.replace(END, "").trim()
        // a phone number (starts with 0, 9 to 11 digits) may be said; any other long digit run (card, account, ID) may not
        val secret = SECRET_NUM.findAll(clean).any { m -> val d = m.value.filter(Char::isDigit); !(d.startsWith("0") && d.length in 9..11) }
        return if (secret) "그 번호는 사용자분이 직접 알려 드릴게요." else clean
    }

    fun ends(line: String) = line.contains(END)
}
