package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.9 errands: the loop against a pretend delivery app. Pure JVM; the real apps on the
 * Fold7 are not tried here (폴드7 실기 확인 안 됨).
 */
class ErrandTest {
    /** A pretend delivery app: home → chicken → item → cart → order done. */
    private class Shop : Errand.Screen {
        var at = "launcher"; val did = mutableListOf<String>(); var typed = ""
        val screens = mapOf(
            "launcher" to listOf(Errand.Node("배달앱", true, false)),
            "home" to listOf(Errand.Node("검색", false, true, hint = "메뉴나 가게 검색"), Errand.Node("치킨", true, false), Errand.Node("피자", true, false)),
            "chicken" to listOf(Errand.Node("황금올리브 20,000원", true, false), Errand.Node("양념치킨 19,000원", true, false)),
            "item" to listOf(Errand.Node("황금올리브", false, false), Errand.Node("장바구니 담기", true, false)),
            "cart" to listOf(Errand.Node("황금올리브 1개", false, false), Errand.Node("총 20,000원", false, false), Errand.Node("20,000원 주문하기", true, false)),
            "done" to listOf(Errand.Node("주문이 접수됐어요", false, false)),
        )
        override fun read() = screens.getValue(at)
        override fun open(app: String) = (app == "배달앱").also { if (it) { at = "home"; did += "open" } }
        override fun tap(index: Int): Boolean {
            val label = read()[index].text; did += "tap:$label"
            at = when { label == "치킨" -> "chicken"; label.startsWith("황금올리브") -> "item"; label == "장바구니 담기" -> "cart"; label.endsWith("주문하기") -> "done"; else -> at }
            return true
        }
        override fun type(index: Int, text: String): Boolean { typed = text; return true }
        override fun scroll(down: Boolean) = true
        override fun back() = true
    }

    /** A pretend brain that does what a person would: open, pick, add, order. */
    private class Brain : Errand.Brain {
        override fun next(goal: String, log: List<String>, screen: String): Errand.Step? {
            fun idx(word: String) = screen.lines().firstOrNull { it.contains(word) }?.substringAfter("[")?.substringBefore("]")?.toInt()
            return when {
                screen.contains("배달앱") -> Errand.Step.OpenApp("배달앱")
                screen.contains("주문이 접수") -> Errand.Step.Done("주문했어요.")
                screen.contains("주문하기") -> Errand.Step.Tap(idx("주문하기")!!)
                screen.contains("장바구니 담기") -> Errand.Step.Tap(idx("장바구니 담기")!!)
                screen.contains("황금올리브") -> Errand.Step.Tap(idx("황금올리브")!!)
                screen.contains("치킨") -> Errand.Step.Tap(idx("치킨")!!)
                else -> null
            }
        }
    }

    private class Person(val yes: Boolean) : Errand.Person {
        val lines = mutableListOf<String>(); var asked: String? = null; var stop = false; var t = 0L
        override fun progress(line: String, n: Int) { lines += line }
        override fun confirmFinal(button: String, screen: List<Errand.Node>): Boolean { asked = button; return yes }
        override fun stopped() = stop
        override fun now() = t
    }

    @Test fun ordersButStopsAtTheLastButtonWhenTheAnswerIsNo() {
        val shop = Shop(); val p = Person(yes = false)
        val r = Errand.run("치킨 시켜 줘", shop, Brain(), p)
        assertFalse(r.done)
        assertEquals("20,000원 주문하기", p.asked)
        assertFalse(shop.did.contains("tap:20,000원 주문하기"))           // never pressed
        assertEquals("cart", shop.at)
        assertTrue(r.said.contains("누르지 않았어요"))
        assertTrue(p.lines.any { it.contains("장바구니 담기") })          // each step was shown live
    }

    @Test fun ordersWhenThePersonSaysYes() {
        val shop = Shop(); val p = Person(yes = true)
        val r = Errand.run("치킨 시켜 줘", shop, Brain(), p)
        assertTrue(r.done); assertEquals("done", shop.at)
        assertEquals(listOf("open", "tap:치킨", "tap:황금올리브 20,000원", "tap:장바구니 담기", "tap:20,000원 주문하기"), shop.did)
        assertTrue(r.log.any { it.startsWith("확인받음") })
    }

    @Test fun loginAndPaymentScreensNeedThePerson() {
        val shop = object : Errand.Screen by Shop() {
            override fun read() = listOf(Errand.Node("로그인", false, false), Errand.Node("", false, true, password = true, hint = "비밀번호"), Errand.Node("로그인", true, false))
        }
        val r = Errand.run("치킨 시켜 줘", shop, Brain(), Person(true))
        assertFalse(r.done); assertTrue(r.said.contains("직접"))
    }

    @Test fun neverTypesSecretsOrPressesFields() {
        val nodes = listOf(Errand.Node("", false, true, hint = "카드 번호"), Errand.Node("", false, true, hint = "메뉴 검색"), Errand.Node("담기", true, false))
        assertTrue(Errand.guard(Errand.Step.Type(0, "치킨"), nodes)!!.contains("비밀번호·결제"))
        assertTrue(Errand.guard(Errand.Step.Type(1, "카드 1234 5678"), nodes)!!.contains("카드"))
        assertNull(Errand.guard(Errand.Step.Type(1, "치킨"), nodes))
        assertTrue(Errand.guard(Errand.Step.Tap(1), nodes)!!.contains("글 칸"))
        assertTrue(Errand.guard(Errand.Step.Tap(9), nodes)!!.contains("없어요"))
        assertTrue(Errand.guard(Errand.Step.Type(2, "x"), nodes)!!.contains("글 칸이 아니"))
    }

    @Test fun limitsAndStop() {
        val loop = object : Errand.Brain { override fun next(goal: String, log: List<String>, screen: String) = Errand.Step.Scroll(true) }
        val r = Errand.run("x", Shop().apply { at = "home" }, loop, Person(true))
        assertEquals(Errand.MAX_STEPS, r.steps); assertTrue(r.said.contains("25"))
        val p = Person(true).apply { stop = true }
        assertTrue(Errand.run("x", Shop(), Brain(), p).said.contains("멈췄어요"))
        val slow = object : Errand.Person by Person(true) { var t = 0L; override fun now(): Long { t += 70_000; return t } }
        assertTrue(Errand.run("x", Shop().apply { at = "home" }, loop, slow).said.contains("5분"))
    }

    @Test fun finalWordsAndScreenText() {
        for (w in listOf("결제하기", "20,000원 주문하기", "예약하기", "호출하기", "Place order", "보내기")) assertTrue(w, Errand.isFinal(w))
        for (w in listOf("장바구니 담기", "치킨", "메뉴 보기", "뒤로")) assertFalse(w, Errand.isFinal(w))
        val big = (1..200).map { Errand.Node("n$it", true, false) }
        assertEquals(Errand.MAX_NODES, Errand.describe(big).lines().size)
        assertTrue(Errand.describe(listOf(Errand.Node("", false, true, true, "비번"))).contains("비밀번호 칸"))
    }

    @Test fun toolCallsBecomeSteps() {
        fun u(name: String, input: JSONObject) = JSONObject().put("name", name).put("input", input)
        assertEquals(Errand.Step.Tap(3), Errand.step(u("errand_tap", JSONObject().put("index", 3))))
        assertEquals(Errand.Step.Type(1, "치킨"), Errand.step(u("errand_type", JSONObject().put("index", 1).put("text", "치킨"))))
        assertEquals(Errand.Step.OpenApp("배달앱"), Errand.step(u("errand_open_app", JSONObject().put("name", "배달앱"))))
        assertEquals(Errand.Step.Back, Errand.step(u("errand_back", JSONObject())))
        assertNull(Errand.step(u("rm_rf", JSONObject())))
        assertNull(Errand.step(null))
        val body = JSONObject(Errand.body("치킨 시켜 줘", listOf("배달앱 열기 → 함"), "[0] 단추 치킨"))
        assertEquals("any", body.getJSONObject("tool_choice").getString("type"))
        assertEquals(7, body.getJSONArray("tools").length())
        assertTrue(Errand.asks("배달앱에서 치킨 주문해 줘") && Errand.asks("택시 불러 줘") && Errand.asks("식당 예약해 줘"))
        assertFalse(Errand.asks("오늘 날씨 어때"))
    }
}
