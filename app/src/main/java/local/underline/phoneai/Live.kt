package local.underline.phoneai

/** 3.7 live mode words. Pure, JVM-tested. */
object Live {
    enum class Cmd { START, STOP }

    fun command(text: String): Cmd? {
        val t = text.replace(" ", "")
        if (!t.contains("라이브")) return null
        return when {
            listOf("끝", "꺼", "그만", "멈춰", "종료").any { t.contains(it) } -> Cmd.STOP
            listOf("시작", "켜", "해줘", "하자", "모드").any { t.contains(it) } -> Cmd.START
            else -> null
        }
    }

    /** What the app asks Claude when the camera picture changed a lot and the person is quiet. */
    const val SCENE_PROMPT = "(앱이 묻는 말: 사용자는 말하지 않았고, 카메라 장면이 방금 크게 바뀌었어요. 붙인 사진에서 눈에 띄거나 " +
        "조심할 것이 있으면 한 문장으로만 말하고, 없으면 아주 짧게 '네, 보고 있어요'처럼만 말하세요.)"
}
