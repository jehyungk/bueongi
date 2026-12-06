package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject

/**
 * One photo -> a short Korean answer from Claude's Messages API, using the person's own key.
 *
 * Official pages (read 2026-11-29):
 *  - Model choice, effort and max_tokens: see ClaudeApi (v0.3: default Opus 5.5 for expert-level judgement,
 *    lighter models selectable in the key/settings screen).
 *  - Vision, https://platform.claude.com/docs/en/build-with-claude/vision — base64 block
 *    `"type": "image", "source": { "type": "base64", "media_type": "image/jpeg", "data": ... }`;
 *    "The maximum dimensions for each image are 8000x8000 px."; "10 MB (base64-encoded) on the Claude API";
 *    "An image, therefore, costs ⌈width / 28⌉ × ⌈height / 28⌉ visual tokens." → we send one JPEG, long edge 1568 px.
 * Nothing is stored: the JPEG lives in memory for one request only.
 * 확인 안 됨: a real call from the phone (no key in the build environment; outbound calls were blocked there).
 */
object ClaudeVision {
    val MODEL: String get() = ClaudeApi.CAMERA.first().id
    const val LONG_EDGE = 1568

    /** Size to decode a w×h photo at so its long edge is at most [LONG_EDGE]; null when it is already small enough. */
    fun fit(w: Int, h: Int): Pair<Int, Int>? {
        val long = maxOf(w, h)
        if (w <= 0 || h <= 0 || long <= LONG_EDGE) return null
        val k = LONG_EDGE.toDouble() / long
        return maxOf(1, Math.round(w * k).toInt()) to maxOf(1, Math.round(h * k).toInt())
    }

    const val PROMPT = "이 사진은 휴대폰 카메라로 방금 찍은 장면이에요. 그 분야 전문가처럼 판단해서 한국어로 두세 문장만 말해 주세요. " +
        "첫 문장은 무엇이 보이는지 되도록 정확한 이름으로 말하고, 다음 문장은 조심하거나 알아 둘 것이 있으면 그 까닭과 함께 말해 주세요. " +
        "확실하지 않으면 얼마나 확실한지 짧게 밝히고, 잘 안 보이면 안 보인다고 말해 주세요. 사람 얼굴이 있어도 누구인지 짐작하지 마세요. " +
        "소리 내어 읽을 글이니 기호와 목록은 쓰지 마세요."

    /** Request body, kept pure so a JVM test can check its shape. Thinking stays adaptive (the default). */
    fun body(jpegBase64: String, choice: ModelChoice = ClaudeApi.CAMERA.first()): String = JSONObject()
        .put("model", choice.id)
        .put("max_tokens", choice.maxTokens)
        .put("output_config", JSONObject().put("effort", choice.effort))
        .put("messages", JSONArray().put(JSONObject()
            .put("role", "user")
            .put("content", JSONArray()
                .put(JSONObject().put("type", "image").put("source", JSONObject()
                    .put("type", "base64").put("media_type", "image/jpeg").put("data", jpegBase64)))
                .put(JSONObject().put("type", "text").put("text", PROMPT)))))
        .toString()

    fun parse(code: Int, json: String): String = ClaudeApi.parse(code, json).text

    /** Blocking call; run off the main thread. */
    fun ask(apiKey: String, jpegBase64: String, choice: ModelChoice): ClaudeApi.Reply =
        ClaudeApi.post(apiKey, body(jpegBase64, choice))
}
