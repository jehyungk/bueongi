package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's voice is 총괄, so the person talks to it directly: no window to find, it answers itself. */
class CoordinatorDoorTest {
    @Test fun voicePhrases() {
        assertTrue(CoordinatorDoor.asks("총괄 불러 줘")); assertTrue(CoordinatorDoor.asks("총괄 어디 있어"))
        assertFalse(CoordinatorDoor.asks("총괄적으로 정리해 줘"))
    }

    /** 3.9.1 총괄 찾기: the door page, and only claude.ai links are opened. */
    @Test fun doorPageOnlyClaudeLinks() {
        assertTrue(CoordinatorDoor.asks("총괄 찾아 줘"))
        assertTrue(CoordinatorDoor.safe(CoordinatorDoor.PAGE))
        assertTrue(CoordinatorDoor.safe("https://claude.ai/code/session_01ExampleExampleExample"))
        for (bad in listOf("http://claude.ai/artifact/example-artifact-id", "https://claude.ai.evil.com/artifact/abcdef", "https://claude.ai/artifact/abc def",
            "https://evil.com/?u=https://claude.ai/artifact/abcdef", "intent://claude.ai/artifact/abcdef", "https://claude.ai/settings"))
            assertFalse(bad, CoordinatorDoor.safe(bad))
        assertFalse(CoordinatorDoor.asks("총괄에게 전해 줘 내일 회의 미뤄"))     // a message for 총괄, not a door
    }

    @Test fun appSpeaksAsTheCoordinatorOnlyWhenRulesWereRead() {
        val sys = Coordinator.system(Coordinator.Rules("<file/>", listOf("CLAUDE.md"), emptyList()))
        assertTrue(sys.contains("You are 총괄") && sys.contains("저는 앱 속 총괄이에요"))
        assertTrue(Coordinator.system(Coordinator.Rules("", emptyList(), Coordinator.FILES)).contains("You are 총괄"))
    }

    // 총괄 keeps the earlier conversation in memory
    @Test fun remembersEarlierTalk() {
        assertTrue(Coordinator.FILES.contains("docs/COORDINATOR_HANDOFF.md") && Coordinator.FILES.contains("docs/WORK_BOARD.md"))
        val hist = (1..100).map { Talk.Said(it % 2 == 1, if (it % 2 == 1) "질문 $it" else "대답 $it") }
        val mem = Talk.memory(hist)
        assertTrue(mem.contains("- 질문 1\n") && mem.contains("- 질문 39"))    // older than the last 60 turns
        assertTrue(!mem.contains("대답") && !mem.contains("질문 41"))           // only the person's lines, only the older part
        assertEquals("", Talk.memory(hist.takeLast(Talk.KEEP_TURNS)))
        assertEquals(400, ChatStore.KEEP)
        val body = org.json.JSONObject(Talk.body(hist, "지금", emptyList(), Router.SONNET_MED, true))
        assertTrue(body.getJSONArray("messages").length() >= Talk.KEEP_TURNS)
    }
}
