package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject

/**
 * "열쇠 확인": one short request to see whether the person's own key works, with the reason in plain
 * Korean when it does not. Pure, JVM-tested. Model: Haiku 5.5 at low effort (Models overview "fastest", Effort page
 * "Use low, the cheapest and fastest level"); max_tokens leaves room for thinking (Steering thinking page).
 */
object KeyCheck {
    const val MODEL = "claude-haiku-5-5"

    fun body(): String = JSONObject()
        .put("model", MODEL).put("max_tokens", 300)
        .put("output_config", JSONObject().put("effort", "low"))
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "한 낱말로만 대답해 주세요: 네")))
        .toString()

    fun verdict(hasKey: Boolean, r: ClaudeApi.Reply?): String = when {
        !hasKey -> "아직 열쇠가 없어요. 더 보기의 클로드 열쇠에서 넣어 주세요."
        r == null -> "열쇠를 읽지 못했어요. 다시 넣어 주세요."
        r.ok -> "열쇠가 잘 돼요. 이제 말로 물어보면 클로드가 대답해요."
        r.text.startsWith("열쇠가 맞지 않아요") -> "열쇠가 맞지 않아요. 클로드 콘솔에서 새 열쇠를 만들어 다시 넣어 주세요."
        r.text.contains("credit", ignoreCase = true) || r.text.contains("balance", ignoreCase = true) -> "열쇠는 맞지만 그 계정에 쓸 돈(크레딧)이 없어요. 클로드 콘솔에서 확인해 주세요."
        r.text.startsWith("인터넷에 닿지") -> "인터넷에 닿지 못했어요. 와이파이나 데이터를 켜고 다시 해 주세요."
        r.text.startsWith("지금 요청이 많아요") || r.text.startsWith("클로드가 지금 바빠요") -> "열쇠는 맞는 것 같지만 지금 클로드가 바빠요. 잠시 뒤 다시 해 주세요."
        else -> "열쇠 확인이 안 됐어요. " + r.text
    }
}
