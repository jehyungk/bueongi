package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject

/**
 * 3.9: orders and bookings through the real apps on the phone. The 총괄
 * looks at the screen in front (phone control), picks one step at a time (open an app, press, type, scroll, back), the
 * person sees each step live (notification line and the light), and before the last button that pays, orders, books,
 * sends or calls ([isFinal]) it stops and asks once with what is on the screen. Hard rules, whatever the model says:
 *  - never types into password, card, account or login fields (MultiStep.secretField), never presses a final button
 *    without the person's yes for that exact button, never presses a field;
 *  - at most [MAX_STEPS] steps and [MAX_MILLIS] ms, stops on the person's 멈춤 at any time;
 *  - a login, a payment-method choice or anything unclear → asks the person and stops.
 * Pure core with interfaces ([Screen], [Brain], [Person]) so the whole loop is JVM-tested with a pretend delivery app.
 */
object Errand {
    const val MAX_STEPS = 25
    const val MAX_MILLIS = 5 * 60_000L
    const val MAX_NODES = 120

    /** One thing on the screen, as the accessibility tree gives it. */
    data class Node(val text: String, val clickable: Boolean, val editable: Boolean, val password: Boolean = false, val hint: String = "")

    /** Words on a button that make it the last step (it spends money, orders, books, sends or calls). */
    private val FINAL = listOf("결제", "주문하기", "주문 하기", "예약하기", "예약 하기", "예약 확정", "구매", "송금", "이체", "결제하기", "확정", "접수", "호출",
        "보내기", "전송", "전화 걸기", "바로 주문", "주문 완료", "pay", "checkout", "place order", "book now", "confirm booking", "buy", "request ride", "send")
    fun isFinal(label: String) = FINAL.any { label.contains(it, ignoreCase = true) }

    /** Screens that need the person (logging in, choosing how to pay, verification). */
    private val NEEDS_PERSON = listOf("로그인", "비밀번호", "인증번호", "본인인증", "결제수단", "결제 수단", "카드 등록", "sign in", "log in", "password", "verification code")
    fun needsPerson(nodes: List<Node>) = nodes.any { n -> n.password || (n.editable && MultiStep.secretField(n.hint + " " + n.text, n.password)) } ||
        nodes.count { n -> NEEDS_PERSON.any { n.text.contains(it, ignoreCase = true) } } >= 2

    /** The screen as numbered lines for the model (what the person would see), capped. */
    fun describe(nodes: List<Node>): String = nodes.take(MAX_NODES).mapIndexed { i, n ->
        "[$i] " + (if (n.editable) "칸 " else if (n.clickable) "단추 " else "") + n.text.take(80).ifEmpty { n.hint.take(40).ifEmpty { "(이름 없음)" } } +
            if (n.password) " (비밀번호 칸)" else ""
    }.joinToString("\n")

    sealed class Step {
        data class OpenApp(val name: String) : Step()
        data class Tap(val index: Int) : Step()
        data class Type(val index: Int, val text: String) : Step()
        data class Scroll(val down: Boolean) : Step()
        object Back : Step()
        data class Done(val summary: String) : Step()
        data class Ask(val question: String) : Step()
    }

    interface Screen {
        fun read(): List<Node>
        fun open(app: String): Boolean
        fun tap(index: Int): Boolean
        fun type(index: Int, text: String): Boolean
        fun scroll(down: Boolean): Boolean
        fun back(): Boolean
    }
    interface Brain { fun next(goal: String, log: List<String>, screen: String): Step? }
    interface Person {
        /** Show live what is being done ([n] of the step limit). */
        fun progress(line: String, n: Int)
        /** The last step: ask once, with the button and the screen's words; true only on yes. */
        fun confirmFinal(button: String, screen: List<Node>): Boolean
        fun stopped(): Boolean
        fun now(): Long
    }

    data class Result(val done: Boolean, val said: String, val steps: Int, val log: List<String>)

    /** Checks a step against the hard rules on this screen; null when allowed, else why not (plain Korean). */
    fun guard(s: Step, nodes: List<Node>): String? {
        val n = when (s) { is Step.Tap -> nodes.getOrNull(s.index); is Step.Type -> nodes.getOrNull(s.index); else -> return null } ?: return "그 번호가 화면에 없어요"
        return when (s) {
            is Step.Tap -> if (n.editable) "글 칸은 누르지 않아요" else null
            is Step.Type -> when {
                !n.editable -> "글 칸이 아니에요"
                MultiStep.secretField(n.hint + " " + n.text, n.password) -> "비밀번호·결제·로그인 칸에는 쓰지 않아요"
                MultiStep.secretField(s.text, false) && s.text.count(Char::isDigit) >= 4 -> "비밀번호나 카드 번호처럼 보이는 글은 쓰지 않아요"
                else -> null
            }
            else -> null
        }
    }

    fun say(s: Step, nodes: List<Node>): String = when (s) {
        is Step.OpenApp -> "${s.name} 열기"
        is Step.Tap -> "‘${nodes.getOrNull(s.index)?.text?.take(30) ?: "?"}’ 누르기"
        is Step.Type -> "‘${s.text.take(30)}’ 쓰기"
        is Step.Scroll -> if (s.down) "아래로 넘기기" else "위로 넘기기"
        Step.Back -> "뒤로"
        is Step.Done -> "끝"
        is Step.Ask -> "묻기"
    }

    fun run(goal: String, screen: Screen, brain: Brain, person: Person): Result {
        val log = mutableListOf<String>()
        val start = person.now()
        var n = 0
        while (true) {
            if (person.stopped()) return Result(false, "멈췄어요.", n, log)
            if (n >= MAX_STEPS) return Result(false, "단계가 ${MAX_STEPS}개를 넘어서 멈췄어요. 지금 화면에서 이어서 해 주세요.", n, log)
            if (person.now() - start > MAX_MILLIS) return Result(false, "5분이 지나서 멈췄어요.", n, log)
            val nodes = screen.read()
            if (needsPerson(nodes)) return Result(false, "로그인이나 결제 수단처럼 직접 하셔야 하는 화면이에요. 그 화면에서 멈췄어요.", n, log)
            val step = brain.next(goal, log, describe(nodes)) ?: return Result(false, "다음 단계를 정하지 못해 멈췄어요.", n, log)
            when (step) {
                is Step.Done -> return Result(true, step.summary.ifBlank { "다 했어요." }, n, log)
                is Step.Ask -> return Result(false, step.question, n, log)
                else -> {}
            }
            guard(step, nodes)?.let { why -> log += "거절: ${say(step, nodes)} ($why)"; n++; continue }
            val line = say(step, nodes)
            if (step is Step.Tap && isFinal(nodes[step.index].text)) {
                person.progress("마지막 단계 확인을 기다려요: $line", n)
                if (!person.confirmFinal(nodes[step.index].text, nodes)) return Result(false, "마지막 단계 ‘${nodes[step.index].text.take(20)}’ 앞에서 멈췄어요. 누르지 않았어요.", n, log + "멈춤: $line")
                log += "확인받음: $line"
            }
            person.progress(line, n + 1)
            val ok = when (step) {
                is Step.OpenApp -> screen.open(step.name)
                is Step.Tap -> screen.tap(step.index)
                is Step.Type -> screen.type(step.index, step.text)
                is Step.Scroll -> screen.scroll(step.down)
                Step.Back -> screen.back()
                else -> false
            }
            log += line + if (ok) " → 함" else " → 못 함"
            n++
            if (step is Step.Tap && ok && isFinal(nodes[step.index].text)) return Result(true, "‘${nodes[step.index].text.take(20)}’까지 눌렀어요. 화면에서 결과를 확인해 주세요.", n, log)
        }
    }

    // ---- the model side: one tool call per step ----

    const val SYSTEM = "You operate the user's Android phone (Korean apps) to finish one errand, one step at a time, by calling exactly one tool. " +
        "You see the screen as numbered lines. Press buttons by their number, type only into fields (칸), never into password, card, account or " +
        "login fields, and never invent numbers. Prefer the user's usual choices on screen; do not add extra items. When the next step would pay, " +
        "order, book, send or call, just press it — the phone asks the user first. Call errand_done when the errand is finished or the final " +
        "button was pressed; call errand_ask when you need the user (a choice only they can make, a login, anything unclear or risky)."

    fun tools(): JSONArray {
        fun t(name: String, desc: String, props: JSONObject, req: List<String>) = JSONObject().put("name", name).put("description", desc).put("strict", true)
            .put("input_schema", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req)).put("additionalProperties", false))
        val i = JSONObject().put("type", "integer"); val s = JSONObject().put("type", "string")
        return JSONArray()
            .put(t("errand_open_app", "Open an app by its name as shown on the phone.", JSONObject().put("name", s), listOf("name")))
            .put(t("errand_tap", "Press the numbered button.", JSONObject().put("index", i), listOf("index")))
            .put(t("errand_type", "Type text into the numbered field.", JSONObject().put("index", i).put("text", s), listOf("index", "text")))
            .put(t("errand_scroll", "Scroll the screen.", JSONObject().put("down", JSONObject().put("type", "boolean")), listOf("down")))
            .put(t("errand_back", "Go back.", JSONObject(), emptyList()))
            .put(t("errand_done", "The errand is finished; one short Korean summary for the user.", JSONObject().put("summary", s), listOf("summary")))
            .put(t("errand_ask", "Stop and ask the user one short Korean question.", JSONObject().put("question", s), listOf("question")))
    }

    fun body(goal: String, log: List<String>, screen: String, choice: ModelChoice = Router.SONNET_MED): String = JSONObject()
        .put("model", choice.id).put("max_tokens", 800)
        .put("output_config", JSONObject().put("effort", choice.effort))
        .put("system", SYSTEM)
        .put("tools", tools())
        .put("tool_choice", JSONObject().put("type", "any"))
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content",
            "할 일: $goal\n지금까지: " + (if (log.isEmpty()) "없음" else log.takeLast(12).joinToString(" / ")) + "\n\n지금 화면:\n$screen")))
        .toString()

    /** The model's tool call → a step (unknown or broken → null, the loop stops). */
    fun step(use: JSONObject?): Step? {
        val i = use?.optJSONObject("input") ?: return null
        return when (use.optString("name")) {
            "errand_open_app" -> i.optString("name").takeIf { it.isNotBlank() }?.let { Step.OpenApp(it) }
            "errand_tap" -> if (i.has("index")) Step.Tap(i.optInt("index")) else null
            "errand_type" -> if (i.has("index")) Step.Type(i.optInt("index"), i.optString("text")) else null
            "errand_scroll" -> Step.Scroll(i.optBoolean("down", true))
            "errand_back" -> Step.Back
            "errand_done" -> Step.Done(i.optString("summary"))
            "errand_ask" -> Step.Ask(i.optString("question").ifBlank { "어떻게 할까요?" })
            else -> null
        }
    }

    /** "배달의민족에서 치킨 주문해 줘", "식당 예약해 줘", "택시 불러 줘" — an errand in a real app. */
    private val ASK = listOf("주문해", "주문 해", "예약해", "예약 해", "시켜 줘", "시켜줘", "불러 줘", "불러줘", "배달시켜", "장 봐", "장봐", "구매해", "사 줘", "사줘", "끊어 줘", "예매해")
    fun asks(text: String) = ASK.any { text.replace("  ", " ").contains(it) }
}
