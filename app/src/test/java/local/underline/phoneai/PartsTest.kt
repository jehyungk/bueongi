package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Local unit tests (JVM, no device), as in "Build local tests"
 * https://developer.android.com/training/testing/local-tests — sources in module-name/src/test/, JUnit 4.
 */
class PartsTest {
    @Test fun sixPartsInPlannedOrder() {
        assertEquals(listOf("할 일 비서", "전화", "카메라", "지도", "통역", "휴대폰 조종"), PARTS.map { it.name })
    }

    @Test fun everyPartSaysWhenItAsksAndWhatIfDenied() {
        PARTS.forEach {
            assertTrue(it.name, it.ask.isNotBlank())
            assertTrue(it.name, it.ifDenied.isNotBlank())
            assertTrue(it.name, it.does.isNotEmpty() && it.needs.isNotEmpty() && it.blocked.isNotEmpty())
        }
    }

    @Test fun describeShowsAllFiveSections() {
        val text = describe(PARTS.first { it.name == "전화" })
        listOf("할 일", "필요한 허락", "막힌 것", "언제·어떻게 묻나", "싫다고 하면").forEach {
            assertTrue(it, text.lines().contains(it))
        }
        assertTrue(text.contains("시스템 전용 권한"))
    }

    @Test fun mapPartNeverMixesTwoMaps() {
        val map = PARTS.first { it.name == "지도" }
        assertTrue(map.does.any { it.contains("섞지 않음") })
    }

    @Test fun noKeyInsideTheApp() {
        val all = PARTS.joinToString { describe(it) } + PHRASES.toString()
        assertFalse(Regex("sk-ant-|AIza").containsMatchIn(all))
    }
}
