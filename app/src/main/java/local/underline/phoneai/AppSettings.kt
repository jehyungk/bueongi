package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * 3.8 add-on: the 총괄 inside the app can read and change every app setting by voice through two client tools,
 * get_settings and set_setting. Only the
 * keys in [SPECS] exist (a whitelist); each value is checked ([check]) before anything changes; what changed is read back
 * in one short line ([said]). Settings that spend money or send words off the phone ask the person once with a tap
 * ([Spec.confirm]). Keys, tokens and permissions are not settings here: the model can neither read nor change them
 * ([SCREEN_ONLY]); the person does that on the screen. Tool use shape (client tools, tool_use → tool_result in one user
 * message) as in Anthropic's "Tool use" docs, the same loop as Coordinator.read_file. Pure, JVM-tested.
 */
object AppSettings {
    enum class Type { BOOL, NUM, CHOICE }

    data class Spec(
        val key: String, val name: String, val type: Type, val min: Float = 0f, val max: Float = 0f,
        val choices: List<String> = emptyList(), val confirm: String? = null, val unit: String = "",
    )

    val SPECS: List<Spec> = listOf(
        Spec("voice", "목소리", Type.CHOICE),                                    // choices: the phone's installed voices, given at run time
        Spec("voice_network", "인터넷 목소리", Type.BOOL, confirm = "인터넷 목소리를 켜면 읽어 줄 글이 목소리 회사 서버로 가요. 켤까요?"),
        Spec("speech_rate", "말 빠르기", Type.NUM, 0.5f, 2.0f, unit = "배"),
        Spec("pitch", "목소리 높이", Type.NUM, 0.5f, 2.0f, unit = "배"),
        Spec("barge", "말로 끼어들기", Type.BOOL),
        Spec("live", "라이브 대화", Type.BOOL),
        Spec("captions", "자막", Type.BOOL),
        Spec("caption_size", "자막 글자 크기", Type.NUM, 12f, 40f, unit = "sp"),
        Spec("candour", "솔직함", Type.NUM, 0f, 100f),
        Spec("humour", "농담", Type.NUM, 0f, 100f),
        Spec("length", "말 길이", Type.NUM, 0f, 100f),
        Spec("discretion", "조심성", Type.NUM, 0f, 100f),
        Spec("light_shapes", "빛 모양 바꾸기", Type.BOOL),
        Spec("guard", "늘 곁에 있기", Type.BOOL),                               // 3.9 GuardService
        Spec("voice_provider", "목소리 회사", Type.CHOICE, choices = listOf("phone", "elevenlabs")),
        // the phone's own settings: need "시스템 설정 바꾸기" (special access) or, for animations, the computer-only grant
        Spec("phone_brightness", "화면 밝기", Type.NUM, 0f, 255f),
        Spec("phone_screen_timeout", "화면 꺼짐 시간", Type.NUM, 15f, 1800f, unit = "초"),
        Spec("phone_animations", "휴대폰 움직임 효과", Type.NUM, 0f, 1f, unit = "배"),
        Spec("camera_model", "카메라 판단 모델", Type.CHOICE, choices = ClaudeApi.CAMERA.map { it.id }, confirm = "카메라 판단 모델을 %s(으)로 바꿀까요? 요금이 달라질 수 있어요."),
        Spec("interpret_model", "통역 모델", Type.CHOICE, choices = ClaudeApi.INTERPRET.map { it.id }, confirm = "통역 모델을 %s(으)로 바꿀까요? 요금이 달라질 수 있어요."),
    )

    /** Only on the screen (the model never reads or sets these). */
    val SCREEN_ONLY = listOf("클로드 열쇠", "깃허브 읽기 열쇠", "고치기 열쇠", "작업 번호", "권한(권한 한눈에에서 사람이 켬)")

    fun spec(key: String): Spec? = SPECS.firstOrNull { it.key == key }

    data class Checked(val ok: Boolean, val value: String = "", val error: String? = null)

    private val YES = setOf("true", "on", "1", "yes", "켜", "켜기", "켬", "예", "네")
    private val NO = setOf("false", "off", "0", "no", "꺼", "끄기", "끔", "아니요", "아니")

    /** Is [raw] a good value for [key]? [voices] are the installed voice names (for "voice"). */
    fun check(key: String, raw: String, voices: List<String> = emptyList()): Checked {
        val s = spec(key) ?: return Checked(false, error = "모르는 설정이에요: $key")
        val v = raw.trim()
        return when (s.type) {
            Type.BOOL -> when (v.lowercase(Locale.ROOT)) { in YES -> Checked(true, "true"); in NO -> Checked(true, "false"); else -> Checked(false, error = "${top(s.name)} 켜기나 끄기만 돼요") }
            Type.NUM -> {
                val f = v.removeSuffix(s.unit).trim().toFloatOrNull()
                if (f == null || !f.isFinite()) Checked(false, error = "${top(s.name)} 숫자로 말해 주세요(${fmt(s.min)}~${fmt(s.max)})")
                else if (f < s.min || f > s.max) Checked(false, error = "${top(s.name)} ${fmt(s.min)}부터 ${fmt(s.max)}까지예요")
                else Checked(true, fmt(f))
            }
            Type.CHOICE -> {
                val list = if (s.key == "voice") voices else s.choices
                if (v in list) Checked(true, v) else Checked(false, error = "${top(s.name)} 이 중에서 골라 주세요: " + list.take(30).joinToString(", "))
            }
        }
    }

    private fun batchim(w: String): Boolean { val c = w.lastOrNull() ?: return false; return c in '가'..'힣' && (c - '가') % 28 != 0 }
    /** The word with 을/를 or 은/는 as Korean needs. */
    fun obj(w: String) = w + if (batchim(w)) "을" else "를"
    /** 로 or 으로 after a word or a number read aloud (0 영, 3 삼, 6 육 take 으로; ㄹ endings like 일·칠·팔 take 로). */
    fun ro(w: String): String { val c = w.lastOrNull() ?: return w; return w + when {
        c in '가'..'힣' -> if ((c - '가') % 28 == 0 || (c - '가') % 28 == 8) "로" else "으로"
        c in "036" -> "으로"
        else -> "로" } }
    fun top(w: String) = w + if (batchim(w)) "은" else "는"

    fun fmt(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else String.format(Locale.ROOT, "%.2f", f).trimEnd('0').trimEnd('.')

    /** The one line read back after a change. */
    fun said(key: String, value: String): String {
        val s = spec(key) ?: return "바꿨어요."
        return when (s.type) {
            Type.BOOL -> "${obj(s.name)} ${if (value == "true") "켰어요" else "껐어요"}."
            Type.NUM -> "${obj(s.name)} ${ro(value + if (s.unit == "배" || s.unit == "초") s.unit else "")} 바꿨어요."
            Type.CHOICE -> "${obj(s.name)} 바꿨어요."
        }
    }

    /** Where the app keeps its settings, so the tool runner can read, write and act. */
    interface Store {
        fun get(key: String): String
        /** Change it; null when done, else why not (in Korean, for the model to pass on). */
        fun set(key: String, value: String): String?
        fun voices(): List<String>
        /** Ask the person with a tap; true only when they said yes. */
        fun confirm(question: String): Boolean
    }

    fun tools(): JSONArray = JSONArray()
        .put(JSONObject().put("name", "get_settings")
            .put("description", "Read every app setting the user can change by voice: current value, allowed values or range. Keys and permissions are not included.")
            .put("strict", true)
            .put("input_schema", JSONObject().put("type", "object").put("properties", JSONObject()).put("additionalProperties", false)))
        .put(JSONObject().put("name", "set_setting")
            .put("description", "Change one app setting the user asked for. Use the exact key; for voice and models use a value from get_settings. " +
                "Some changes ask the user to tap yes first. Returns what changed or why not.")
            .put("strict", true)
            .put("input_schema", JSONObject().put("type", "object")
                .put("properties", JSONObject()
                    .put("key", JSONObject().put("type", "string").put("enum", JSONArray(SPECS.map { it.key })))
                    .put("value", JSONObject().put("type", "string").put("description", "true/false, a number, or one of the allowed values")))
                .put("required", JSONArray().put("key").put("value")).put("additionalProperties", false)))

    fun isMine(name: String) = name == "get_settings" || name == "set_setting"

    /** The tool_result for one get_settings / set_setting call; [changed] collects the lines to read back. */
    fun result(use: JSONObject, store: Store, changed: MutableList<String>): JSONObject {
        val o = JSONObject().put("type", "tool_result").put("tool_use_id", use.optString("id"))
        return when (use.optString("name")) {
            "get_settings" -> o.put("content", snapshot(store).toString())
            "set_setting" -> {
                val input = use.optJSONObject("input") ?: JSONObject()
                val key = input.optString("key"); val raw = input.optString("value")
                val c = check(key, raw, store.voices())
                if (!c.ok) return o.put("content", c.error).put("is_error", true)
                val s = checkNotNull(spec(key))
                if (store.get(key) == c.value) return o.put("content", "이미 그 값이에요: ${c.value}")
                s.confirm?.let { q -> if (!store.confirm(Josa.fix(if (q.contains("%s")) q.format(c.value) else q))) return o.put("content", "사용자가 바꾸지 않기로 했어요.") }
                store.set(key, c.value)?.let { why -> return o.put("content", why).put("is_error", true) }
                val line = said(key, c.value)
                changed += line
                o.put("content", "바뀜: $key = ${c.value}. 사용자에게 이렇게 한 줄로 말하세요: $line")
            }
            else -> o.put("content", "모르는 도구예요").put("is_error", true)
        }
    }

    fun snapshot(store: Store): JSONObject {
        val all = JSONObject()
        for (s in SPECS) {
            val item = JSONObject().put("name", s.name).put("value", store.get(s.key))
            when (s.type) {
                Type.BOOL -> item.put("allowed", "true/false")
                Type.NUM -> item.put("allowed", "${fmt(s.min)}..${fmt(s.max)}")
                Type.CHOICE -> item.put("allowed", JSONArray(if (s.key == "voice") store.voices().take(40) else s.choices))
            }
            if (s.confirm != null) item.put("asks_user_first", true)
            all.put(s.key, item)
        }
        return JSONObject().put("settings", all).put("screen_only", JSONArray(SCREEN_ONLY))
    }

    /** Added to the system prompt so the model never says "못 바꿔요" for something it can change. */
    val PROMPT: String = "\n\n<app_settings>You can change these app settings yourself with set_setting (read them with get_settings): " +
        SPECS.joinToString(", ") { "${it.name} (${it.key})" } + ". When the user asks to change any of them, do it with the tool — " +
        "never say you cannot. After a change, say the one line the tool gives. Only the user can change on the screen: " +
        SCREEN_ONLY.joinToString(", ") + "; you never see keys. The phone's theme follows the phone's own display setting.</app_settings>"
}
