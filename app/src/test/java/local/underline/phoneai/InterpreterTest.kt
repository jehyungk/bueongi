package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Interpreter request shape, language list and offline line; no network. */
class InterpreterTest {
    private val en = Interpreter.OTHERS.first { it.mlkit == "en" }

    @Test fun bodyUsesSystemPromptAndEffort() {
        val o = JSONObject(Interpreter.body("화장실이 어디예요?", Interpreter.KOREAN, en, emptyList()))
        assertEquals("claude-sonnet-5-5", o.getString("model"))
        assertEquals("low", o.getJSONObject("output_config").getString("effort"))
        assertTrue(o.getInt("max_tokens") >= 1000) // room for adaptive thinking (Steering thinking page)
        // 1.2 prompt names the language in English with its tag: "English (United States) (en-US)".
        assertTrue(o.getString("system").contains("(en-US)") && o.getString("system").contains("English"))
        val user = o.getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(user.contains("<speech>\n화장실이 어디예요?\n</speech>"))
        assertFalse(user.contains("<context>"))
    }

    @Test fun historyIsLimitedContext() {
        val h = (1..6).map { Turn(it % 2 == 0, "원문$it", "tr$it", "클로드") }
        val user = JSONObject(Interpreter.body("네", Interpreter.KOREAN, en, h))
            .getJSONArray("messages").getJSONObject(0).getString("content")
        assertFalse(user.contains("원문2 "))
        assertTrue(user.contains("원문3") && user.contains("원문6"))
    }

    /** ML Kit translation list (developers.google.com/ml-kit/language/translation/translation-language-support, 2026-11-30). */
    private val mlkit = ("af ar be bg bn ca cs cy da de el en eo es et fa fi fr ga gl gu he hi hr ht hu id is it ja ka kn ko " +
        "lt lv mk mr ms mt nl no pl pt ro ru sk sl sq sv sw ta te th tl tr uk ur vi zh").split(" ").toSet()

    @Test fun languagesFollowMlKitAndChineseIsMandarinOnly() {
        val tags = Interpreter.OTHERS.map { it.tag }
        assertEquals(tags.size, tags.toSet().size)
        assertTrue(Interpreter.OTHERS.all { it.mlkit in mlkit })
        // Every ML Kit language except Korean (our side) is offered.
        assertEquals(mlkit - "ko", Interpreter.OTHERS.map { it.mlkit }.toSet())
        // Chinese: Mandarin (zh-CN) only.
        assertEquals(listOf("zh-CN"), tags.filter { it.startsWith("zh") })
        val speechCode = mapOf("no" to "nb", "tl" to "fil")
        assertTrue(Interpreter.OTHERS.all { it.tag == it.mlkit || it.tag.startsWith((speechCode[it.mlkit] ?: it.mlkit) + "-") })
        assertTrue(Interpreter.COMMON.all { c -> tags.contains(c) })
        assertEquals("en-US", Interpreter.OTHERS.first().tag)
    }

    @Test fun namesInKoreanAndOwnScript() {
        Interpreter.OTHERS.forEach { l ->
            assertTrue(l.tag, l.name.isNotBlank() && l.name != l.tag)
            assertTrue(l.tag, l.native.isNotBlank())
        }
        val mx = Interpreter.OTHERS.first { it.tag == "es-MX" }
        assertTrue(mx.name, mx.name.contains("멕시코"))
        val de = Interpreter.OTHERS.first { it.tag == "de-DE" }
        assertEquals("독일어", de.name)  // one variant only: no region
        assertEquals("Deutsch", de.native)
        assertEquals("중국어", Interpreter.OTHERS.first { it.tag == "zh-CN" }.name)
        assertEquals(Interpreter.match("fr-CA")?.tag, "fr-CA")
        assertEquals(Interpreter.match("fr")?.locale?.language, "fr")
        assertEquals(Interpreter.OTHERS.size, Interpreter.pickerOrder().size)
    }

    @Test fun promptAsksForNativeLocalSpeech() {
        val mx = Interpreter.OTHERS.first { it.tag == "es-MX" }
        val s = Interpreter.system(Interpreter.KOREAN, mx)
        assertTrue(s.contains("native speaker") && s.contains("Mexico") && s.contains("es-MX"))
    }

    @Test fun cleanStripsQuotes() {
        assertEquals("Where is the restroom?", Interpreter.clean("\"Where is the restroom?\""))
        assertEquals("Hi", Interpreter.clean("<speech>Hi</speech>"))
    }

    @Test fun offlineLineSaysEachPart() {
        val s = Interpreter.offlineLine(en, true, false, null, true, false)
        // English has four regional variants in 1.2, so its name carries the region.
        assertEquals("인터넷 없이: 듣기 한국어 됨, 영어(미국) 안 됨 · 번역 모름 · 말하기 한국어 됨, 영어(미국) 안 됨", s)
    }

    @Test fun cameraDefaultsToStrongModel() {
        assertEquals("claude-opus-5-5", ClaudeApi.CAMERA.first().id)
        assertEquals("claude-haiku-5-5", ClaudeApi.pick(ClaudeApi.CAMERA, "claude-haiku-5-5").id)
        assertEquals("claude-opus-5-5", ClaudeApi.pick(ClaudeApi.CAMERA, "gone-model").id)
    }

    @Test fun cutOffAnswerIsExplained() {
        val r = ClaudeApi.parse(200, """{"type":"message","stop_reason":"max_tokens","content":[{"type":"thinking","thinking":"..."}]}""")
        assertFalse(r.ok)
        assertTrue(r.text.contains("잘렸어요"))
    }

    @Test fun rightToLeftLanguagesAreMarked() {
        val rtl = Interpreter.OTHERS.filter { it.rtl }.map { it.tag }.toSet()
        assertEquals(setOf("ar-SA", "ar-EG", "he-IL", "fa-IR", "ur-PK"), rtl)
        assertFalse(Interpreter.KOREAN.rtl)
        assertFalse(Interpreter.OTHERS.first { it.tag == "zh-CN" }.rtl)
    }

    @Test fun offlineSummaryIsShortAndHidesNothing() {
        val zh = Interpreter.OTHERS.first { it.tag == "zh-CN" }
        assertEquals("인터넷 없이도 다 돼요", Interpreter.offlineSummary(zh, true, true, true, true, true))
        assertEquals("인터넷 없이 안 되는 것: 중국어 듣기, 번역", Interpreter.offlineSummary(zh, true, false, false, null, true))
        assertEquals("인터넷 없이 되는지 아직 몰라요", Interpreter.offlineSummary(zh, null, null, null, null, null))
    }

    @Test fun tallScriptsKeepTallerLines() {
        fun l(tag: String) = Interpreter.OTHERS.first { it.tag == tag }
        listOf("ja-JP", "zh-CN", "en-US", "ru-RU", "el-GR").forEach { assertTrue(it, Interpreter.evenScript(l(it))) }
        assertTrue(Interpreter.evenScript(Interpreter.KOREAN))
        listOf("th-TH", "hi-IN", "ar-EG", "vi-VN", "he-IL").forEach { assertFalse(it, Interpreter.evenScript(l(it))) }
    }
}
