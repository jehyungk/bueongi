package local.underline.phoneai

import java.util.Locale

/**
 * One box for everything (1.2), instead of a long menu:
 * the home screen takes what the person types or says and picks the job here — ask, interpret, camera, task helper,
 * hand over a deliverable, or code task — and says why in one line, so a wrong pick is easy to see. Pure and JVM-tested;
 * no network, so it also works without internet. The words are ordinary Korean (and a few English) request words.
 */
object Picker {
    enum class Job { ASK, INTERPRET, CAMERA, TASK, HANDOVER, CODE, MAP, CONTROL }

    data class Pick(val job: Job, val lang: Lang?, val why: String)

    private val CODE = listOf("저장소", "코드", "버그", "앱을 고쳐", "앱 고쳐", "총괄에게", "기능을 추가", "기능 추가")
    private val INTERPRET = listOf("통역", "번역", "translate", "interpret")
    private val TALK = listOf("사람", "대화", "얘기", "이야기", "말해", "말하", "말을", "말로")
    private val CAMERA = listOf("사진", "카메라", "찍어", "이거 뭐", "이게 뭐", "뭔지 봐", "봐 줘", "봐줘", "보여 줄게", "camera", "what is this")
    private val TASK = listOf("할 일", "할일", "일정", "달력", "스케줄", "캘린더", "to-do", "todo")
    private val HANDOVER = listOf("만들어 줘", "만들어줘", "작성", "문서", "계획표", "비교표", "보고서", "편지", "초안", "기획서", "이력서", "써 줘", "써줘")

    private fun first(t: String, words: List<String>) = words.firstOrNull { t.contains(it, ignoreCase = true) }

    /**
     * The language a request names. Every Korean language name ("일본어"), own-script name ("Español") and, for languages
     * with variants, region name ("멕시코") that appears is a candidate; the longest wins, so "인도네시아어" is not read
     * as "인도" (India) and "멕시코 사람" picks Spanish (Mexico).
     */
    fun language(text: String): Lang? {
        val t = text.lowercase()
        var best: Lang? = null
        var bestLen = 0
        Interpreter.OTHERS.forEach { l ->
            val variants = Interpreter.OTHERS.count { it.locale.language == l.locale.language }
            val keys = mutableListOf(l.locale.getDisplayLanguage(Locale.KOREAN), l.locale.getDisplayLanguage(l.locale))
            if (variants > 1) keys += l.locale.getDisplayCountry(Locale.KOREAN)
            keys.map { it.lowercase() }.filter { it.length >= 2 && t.contains(it) }.forEach { k ->
                if (k.length > bestLen) { best = l; bestLen = k.length }
            }
        }
        return best
    }

    fun pick(text: String): Pick {
        val t = text.trim()
        if (t.isEmpty()) return Pick(Job.ASK, null, "")
        first(t, CODE)?.let { return Pick(Job.CODE, null, "‘$it’ 말이 있어 코드 일감으로 골랐어요") }
        val lang = language(t)
        first(t, INTERPRET)?.let { return Pick(Job.INTERPRET, lang, "‘$it’ 말이 있어 통역으로 골랐어요" + (lang?.let { l -> " · ${l.name}" } ?: "")) }
        if (lang != null) first(t, TALK)?.let { return Pick(Job.INTERPRET, lang, "${lang.name}와 ‘$it’ 말이 있어 통역으로 골랐어요") }
        // 1.4 map: after code/interpret so "버스에서 영어로 통역" stays interpret.
        first(t, MapJob.WORDS + MapRouter.PICKER_WORDS)?.let { return Pick(Job.MAP, null, "‘$it’ 말이 있어 지도로 골랐어요") }
        // 3.6: questions about phone control, and control asks we cannot do, go to control so the answer is honest.
        if (Control.asksWhatCan(t) || Control.cannot(t) != null) return Pick(Job.CONTROL, null, "휴대폰 조종에 대한 말이라 조종으로 골랐어요")
        // 2.5: several actions in one sentence ("카카오톡 열어서 … 보내 줘") → multi-step phone control.
        if (MultiStep.looksMulti(t)) return Pick(Job.CONTROL, null, "여러 단계를 시키는 말이라 휴대폰 조종으로 골랐어요")
        // 2.0 phone control: only when the sentence parses to one of the fixed actions.
        if (Control.parse(t) != null) first(t, Control.WORDS)?.let { return Pick(Job.CONTROL, null, "‘$it’ 말이 있어 휴대폰 조종으로 골랐어요") }
        first(t, CAMERA)?.let { return Pick(Job.CAMERA, null, "‘$it’ 말이 있어 카메라로 골랐어요") }
        first(t, TASK)?.let { return Pick(Job.TASK, null, "‘$it’ 말이 있어 할 일 비서로 골랐어요") }
        first(t, HANDOVER)?.let { return Pick(Job.HANDOVER, null, "‘$it’ 말이 있어 결과물 맡기기로 골랐어요") }
        return Pick(Job.ASK, null, "다른 일을 뜻하는 말이 없어 묻기로 골랐어요")
    }
}
