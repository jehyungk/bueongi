package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "성격 조절" sliders -> system prompt. No network, no Android context. */
class PersonaTest {
    private val all = (0..100 step 5)

    @Test fun bandsSplitInThree() {
        assertEquals(Persona.Band.LOW, Persona.band(0)); assertEquals(Persona.Band.LOW, Persona.band(33))
        assertEquals(Persona.Band.MID, Persona.band(34)); assertEquals(Persona.Band.MID, Persona.band(66))
        assertEquals(Persona.Band.HIGH, Persona.band(67)); assertEquals(Persona.Band.HIGH, Persona.band(100))
        assertEquals(Persona.Band.HIGH, Persona.band(250)); assertEquals(Persona.Band.LOW, Persona.band(-9))
    }

    private val edges = listOf(0, 33, 34, 66, 67, 100)

    @Test fun truthFloorIsAlwaysThereAndNoSettingAllowsLying() {
        for (c in edges) for (h in edges) for (l in edges) for (d in edges) {
            val s = Persona.system("BASE", Persona(c, h, l, d))
            assertTrue(s.startsWith("BASE"))
            assertTrue(s.contains("never state anything false"))
            assertTrue(s.contains("제가 확실하진 않지만"))
            assertFalse(s.lowercase().contains("you may lie"))
            assertFalse(s.lowercase().contains("white lie"))
        }
    }

    @Test fun humourAlwaysGuardsSeriousTopics() {
        for (h in all) {
            val r = Persona.humourRule(h)
            if (Persona.band(h) == Persona.Band.LOW) assertTrue(r.contains("no jokes"))
            else { assertTrue(r.contains("Never joke about health, money, law, safety, grief")); assertTrue(r.contains("answer always comes before")) }
        }
    }

    @Test fun lengthOverridesBaseSentenceCount() {
        assertTrue(Persona.lengthRule(0).contains("one or two"))
        assertTrue(Persona.lengthRule(50).contains("two to four"))
        assertTrue(Persona.lengthRule(100).contains("up to seven"))
        for (v in all) { assertTrue(Persona.lengthRule(v).contains("overrides")); assertTrue(Persona.lengthRule(v).contains("already knows")) }
    }

    @Test fun discretionNeverHidesSafety() {
        for (v in all) assertTrue(Persona.system("B", Persona(50, 0, 50, v)).contains("never hide a risk or a safety warning"))
        assertTrue(Persona.discretionRule(100).contains("ask first"))
    }

    @Test fun valuesAreClampedIntoPrompt() {
        val s = Persona.system("B", Persona(150, -3, 40, 70))
        assertTrue(s.contains("candour 100, humour 0, length 40, discretion 70"))
    }

    @Test fun defaultStaysClosestToOldPrompt() {
        // Old prompt: no humour rule, "two to four sentences", attachments described as they are -> closest bands.
        val s = Persona.system(Talk.SYSTEM, Persona.DEFAULT)
        assertTrue(s.contains("Humour off")); assertTrue(s.contains("two to four sentences"))
        assertTrue(s.contains("Discretion relaxed")); assertTrue(s.contains("Candour balanced"))
    }

    @Test fun talkBodyCarriesPersonaSystem() {
        val sys = Persona.system(Talk.SYSTEM, Persona(90, 80, 10, 90))
        val o = JSONObject(Talk.body(emptyList(), "안녕", emptyList(), Router.HAIKU_LOW, false, sys))
        assertEquals(sys, o.getString("system"))
        assertEquals(Talk.SYSTEM, JSONObject(Talk.body(emptyList(), "안녕", emptyList(), Router.HAIKU_LOW, false)).getString("system"))
    }

    @Test fun koreanWordsForEachBand() {
        assertEquals("곧바로", Persona.word(0, 90)); assertEquals("농담 없음", Persona.word(1, 10))
        assertEquals("보통", Persona.word(2, 50)); assertEquals("조심", Persona.word(3, 80))
    }
}
