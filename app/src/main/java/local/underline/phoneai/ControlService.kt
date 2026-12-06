package local.underline.phoneai

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The phone-control helper the person turns on themselves in Settings > Accessibility (it cannot turn itself on).
 * Official: "Create your own accessibility service", https://developer.android.com/guide/topics/ui/accessibility/service —
 * service with the BIND_ACCESSIBILITY_SERVICE permission, the android.accessibilityservice.AccessibilityService intent
 * filter and an <accessibility-service> meta-data file; "android:canRetrieveWindowContent: Must be true if your service needs"
 * the window content (to find a button by its text). AccessibilityService reference: performGlobalAction with
 * GLOBAL_ACTION_HOME / BACK / RECENTS / NOTIFICATIONS / QUICK_SETTINGS; AccessibilityNodeInfo.performAction(ACTION_CLICK,
 * ACTION_SCROLL_FORWARD/BACKWARD). It reads nothing on its own: it acts only when TalkActivity asks, and logs each action.
 */
class ControlService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** Runs one action on the window that is in front now; returns a plain Korean result. */
    fun run(a: Control.Action, signals: Signals? = null): String {
        this.signals = signals
        val ok = when (a.kind) {
            Control.Kind.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            Control.Kind.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            Control.Kind.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            Control.Kind.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            Control.Kind.QUICK_SETTINGS -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            Control.Kind.SCREENSHOT -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            Control.Kind.LOCK_SCREEN -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            Control.Kind.CLICK -> click(a.arg)
            Control.Kind.SCROLL_DOWN -> scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            Control.Kind.SCROLL_UP -> scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            Control.Kind.OPEN_APP -> false // done by TalkActivity with a launch intent
        }
        log(this, Control.describe(a) + if (ok) " → 했어요" else " → 못 했어요")
        return if (ok) "했어요." else lastMiss.ifEmpty { "하지 못했어요. 그 화면에서 찾지 못했을 수 있어요." }.also { lastMiss = "" }
    }

    private var signals: Signals? = null
    /** Why the last press was refused, in plain Korean (empty = simply not found). */
    @Volatile private var lastMiss = ""

    /** 2.5: is [text] visible in the window in front now (step check)? */
    fun screenHas(text: String): Boolean = text.isBlank() ||
        (rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.isNotEmpty() == true)

    /** 2.5: type into the focused field, never into a password or payment/login-looking field. */
    fun type(text: String): String {
        val root = rootInActiveWindow ?: return "글 칸을 찾지 못했어요."
        val f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return "글 칸을 찾지 못했어요."
        if (!f.isEditable) return "글 칸을 찾지 못했어요."
        val label = listOfNotNull(f.hintText?.toString(), f.viewIdResourceName, f.contentDescription?.toString()).joinToString(" ")
        if (MultiStep.secretField(label, f.isPassword)) { log(this, "거절: 비밀번호·결제 칸에 쓰기"); return "비밀번호나 결제 칸이라 쓰지 않았어요." }
        val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        val ok = f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        log(this, "‘$text’ 쓰기 → " + if (ok) "했어요" else "못 했어요")
        return if (ok) "썼어요." else "쓰지 못했어요."
    }

    private fun click(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val hits = root.findAccessibilityNodeInfosByText(text)
        // 3.2: press only the exact label, or the one label that contains the words (Control.pickTarget).
        val labels = hits.map { (it.text ?: it.contentDescription)?.toString().orEmpty() }
        val pick = Control.pickTarget(labels, text)
        if (pick == null) { lastMiss = if (hits.size > 1) "비슷한 단추가 ${hits.size}개라 누르지 않았어요. 단추 글자를 그대로 말해 주세요." else ""; return false }
        for (n in listOf(hits[pick])) {
            var c: AccessibilityNodeInfo? = n
            while (c != null && !c.isClickable) c = c.parent
            if (c != null) {
                // 3.3: judge the element that will really be pressed (state, kind, all its words), not only the spoken word.
                // "confirmed": the spoken step itself named a money/sending/deleting word, so it was already confirmed.
                val why = Control.refuse(c.className?.toString().orEmpty(), c.isEnabled, c.isVisibleToUser, c.isPassword,
                    wordsOf(c), text, confirmed = Control.sensitive(text))
                if (why != null) { lastMiss = why; return false }
                // 2.2: tell the particle layer where the button is (normalized to the screen).
                val r = android.graphics.Rect().also { c.getBoundsInScreen(it) }
                val dm = resources.displayMetrics
                signals?.target(r.left.toFloat() / dm.widthPixels, r.top.toFloat() / dm.heightPixels,
                    r.right.toFloat() / dm.widthPixels, r.bottom.toFloat() / dm.heightPixels, confirm = false)
                if (c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
        }
        return false
    }

    // ---------------- 3.9 errands (Errand): the screen as numbered nodes, press and type by number ----------------

    @Volatile private var lastNodes: List<AccessibilityNodeInfo> = emptyList()

    /** What the person sees in the window in front: visible things with words, buttons and fields, in reading order. */
    fun nodes(): List<Errand.Node> {
        val root = rootInActiveWindow ?: return emptyList<Errand.Node>().also { lastNodes = emptyList() }
        val infos = ArrayList<AccessibilityNodeInfo>(); val out = ArrayList<Errand.Node>()
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (out.size >= Errand.MAX_NODES || depth > 30 || !n.isVisibleToUser) return
            val words = listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).joinToString(" ").trim()
            val clickable = n.isClickable; val editable = n.isEditable
            if (words.isNotEmpty() || clickable || editable) {
                infos += n
                out += Errand.Node(if (clickable && words.isEmpty()) wordsOf(n).take(80) else words, clickable, editable, n.isPassword, n.hintText?.toString().orEmpty())
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        lastNodes = infos
        return out
    }

    private fun fresh(index: Int): AccessibilityNodeInfo? {
        val n = lastNodes.getOrNull(index) ?: return null
        if (n.refresh()) return n
        // the screen changed (for example after the person confirmed in our app): find the same words again
        val words = listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).joinToString(" ").trim()
        if (words.isEmpty()) return null
        return rootInActiveWindow?.findAccessibilityNodeInfosByText(words)?.firstOrNull()
    }

    fun tapAt(index: Int): Boolean {
        var c = fresh(index)
        while (c != null && !c.isClickable) c = c.parent
        if (c == null || c.isPassword || c.isEditable) return false
        val ok = c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        log(this, "심부름: ‘${wordsOf(c).take(30)}’ 누르기 → " + if (ok) "했어요" else "못 했어요")
        return ok
    }

    fun typeAt(index: Int, text: String): Boolean {
        val f = fresh(index) ?: return false
        val label = listOfNotNull(f.hintText?.toString(), f.viewIdResourceName, f.contentDescription?.toString()).joinToString(" ")
        if (!f.isEditable || MultiStep.secretField(label, f.isPassword)) { log(this, "거절: 비밀번호·결제 칸에 쓰기"); return false }
        val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        val ok = f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        log(this, "심부름: ‘${text.take(30)}’ 쓰기 → " + if (ok) "했어요" else "못 했어요")
        return ok
    }

    fun scrollOnce(down: Boolean) = scroll(if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    fun backOnce() = performGlobalAction(GLOBAL_ACTION_BACK)

    /** Every word the element says: its own text and description and those of what is inside it (a few levels). */
    private fun wordsOf(n: AccessibilityNodeInfo, depth: Int = 0): String {
        val own = listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).joinToString(" ")
        if (depth >= 3) return own
        return (listOf(own) + (0 until n.childCount).mapNotNull { n.getChild(it)?.let { ch -> wordsOf(ch, depth + 1) } }).joinToString(" ").trim()
    }

    private fun scroll(action: Int): Boolean {
        val root = rootInActiveWindow ?: return false
        val q = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (q.isNotEmpty()) {
            val n = q.removeFirst()
            if (n.isScrollable && n.performAction(action)) return true
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return false
    }

    companion object {
        @Volatile var instance: ControlService? = null

        enum class State { ON, TURNED_ON_NOT_RUNNING, OFF }

        /**
         * 3.6: is phone control on? From AccessibilityManager.getEnabledAccessibilityServiceList (the services the person
         * turned on) and whether ours is connected (onServiceConnected ran). "Turned on but not running" happens when the
         * system has not (re)connected it yet.
         */
        fun state(c: Context): State {
            if (instance != null) return State.ON
            val am = c.getSystemService(android.view.accessibility.AccessibilityManager::class.java) ?: return State.OFF
            val mine = try {
                am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                    .any { it.resolveInfo?.serviceInfo?.let { si -> si.packageName == c.packageName && si.name.endsWith(".ControlService") } == true }
            } catch (e: Throwable) { false }
            return if (mine) State.TURNED_ON_NOT_RUNNING else State.OFF
        }

        /** Visible action log (last 50), kept on this phone only. */
        fun log(c: Context, line: String) {
            val p = c.getSharedPreferences("control_log", Context.MODE_PRIVATE)
            val old = p.getString("log", "").orEmpty().lines().filter { it.isNotBlank() }.takeLast(49)
            p.edit().putString("log", (old + "${Instant.now().truncatedTo(ChronoUnit.SECONDS)} $line").joinToString("\n")).apply()
        }
        fun readLog(c: Context): String = c.getSharedPreferences("control_log", Context.MODE_PRIVATE).getString("log", "").orEmpty()
    }
}
