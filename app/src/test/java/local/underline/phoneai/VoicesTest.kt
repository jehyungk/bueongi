package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** Voice choice and sentence splitting (2.1: voices that sound like a real person). No device. */
class VoicesTest {
    private val ko = Locale.forLanguageTag("ko-KR")
    private val list = listOf(
        Voices.V("ko-low", ko, 300, 300, false, true),
        Voices.V("ko-best", ko, 500, 300, false, true),
        Voices.V("ko-net", ko, 500, 200, true, true),
        Voices.V("ko-missing", ko, 500, 100, false, false),
        Voices.V("ja-best", Locale.JAPAN, 500, 300, false, true),
    )

    @Test fun picksMostNaturalInstalledOfflineVoice() = assertEquals("ko-best", Voices.pick(list, ko, false)!!.name)
    @Test fun networkOnlyWhenAllowed() = assertEquals("ko-net", Voices.pick(list, ko, true)!!.name)
    @Test fun personsPickWins() = assertEquals("ko-low", Voices.pick(list, ko, false, "ko-low")!!.name)
    @Test fun noVoiceForLanguage() = assertNull(Voices.pick(list, Locale.GERMAN, true))

    @Test fun sentencesSplitWithEndings() {
        assertEquals(listOf("안녕하세요.", "오늘은 맑아요!", "우산은 필요 없어요?"), Voices.sentences("안녕하세요. 오늘은 맑아요! 우산은 필요 없어요?"))
        assertEquals(listOf("끝 없는 말"), Voices.sentences("끝 없는 말"))
        assertEquals(listOf("요금은 3.5달러예요.", "좋아요."), Voices.sentences("요금은 3.5달러예요. 좋아요."))
    }

    @Test fun interpreterAsksForLocalSpeech() {
        // Interpreter phrasing: the system prompt asks for native, idiomatic speech (사람 귀 점검 안 됨).
        val s = Interpreter.system(Interpreter.KOREAN, Interpreter.OTHERS.first { it.mlkit == "ja" })
        assert(s.contains("native speaker") && s.contains("never word-for-word"))
    }
}
