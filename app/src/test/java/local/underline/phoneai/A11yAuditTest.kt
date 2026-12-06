package local.underline.phoneai

import android.Manifest
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The talk screen and its dialogs checked against the Android accessibility guide
 * (developer.android.com/guide/topics/ui/accessibility/apps, read 2026-11-30):
 *  - "each interactive UI element have a focusable area, or touch target size, of at least 48dpx48dp";
 *  - "include a description that describes the element's purpose" and "Avoid redundancies in descriptions"
 *    (a Korean label should not say 버튼/단추, TalkBack says the role itself);
 *  - text "smaller than 18sp, or ... bold and smaller than 14sp" needs "a color contrast ratio of at least 4.5:1",
 *    other text at least 3:1.
 * Contrast is worked out against the nearest solid background up the view tree (the page colour if none). Writes a
 * list to A11Y_DIR when set. Not a TalkBack run on a phone.
 *
 * It also checks:
 *  - text sizes only from the Material 3 type scale (m3.material.io/styles/typography/type-scale-tokens);
 *  - the light is a polite live region named "인공지능, <state>" with a double-tap word (WCAG 2.2 4.1.3 status messages
 *    "presented to the user by assistive technologies without receiving focus");
 *  - reading order: the light first, the voice button last (WCAG 2.2 2.4.3 "an order that preserves meaning");
 *  - the personality sliders: Material 3 extra small sizes (16dp track, 44dp handle), the value said as a word, and the
 *    handle at least 3:1 against the dialog (WCAG 2.2 1.4.11 non-text contrast "at least 3:1");
 *  - the "more" menu: rows at least 48dp tall (Material 3 baseline menu "List item height 48dp").
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class A11yAuditTest {
    private fun scale(f: Float) { android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, f) }
    @org.junit.Before fun noMotion() = scale(0f)
    @org.junit.After fun motionBack() = scale(1f)

    private fun lum(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
    }
    private fun over(fg: Int, bg: Int): Int {
        val a = Color.alpha(fg) / 255.0
        fun m(f: Int, b: Int) = (f * a + b * (1 - a)).toInt()
        return Color.rgb(m(Color.red(fg), Color.red(bg)), m(Color.green(fg), Color.green(bg)), m(Color.blue(fg), Color.blue(bg)))
    }
    private fun ratio(a: Int, b: Int): Double { val x = lum(a); val y = lum(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }

    /** The nearest solid colour behind [v]: its own or an ancestor's ColorDrawable or solid GradientDrawable. */
    private fun backgroundOf(v: View, page: Int): Int {
        var p: View? = v
        while (p != null) {
            solid(p.background)?.let { return it }
            p = p.parent as? View
        }
        return page
    }

    /** The solid colour of a background, looking inside inset and layer drawables (the dialog's window background is one). */
    private fun solid(d: android.graphics.drawable.Drawable?): Int? = when (d) {
        is ColorDrawable -> d.color.takeIf { Color.alpha(it) > 200 }
        is GradientDrawable -> d.color?.defaultColor?.takeIf { Color.alpha(it) > 200 }
        is InsetDrawable -> solid(d.drawable)
        is android.graphics.drawable.DrawableContainer -> solid(d.current)   // a state list: the drawable shown now
        // a ripple's mask layer is never drawn (it only shapes the ripple), so it is not a background
        is android.graphics.drawable.RippleDrawable -> (d.numberOfLayers - 1 downTo 0).filter { d.getId(it) != android.R.id.mask }.firstNotNullOfOrNull { solid(d.getDrawable(it)) }
        is LayerDrawable -> (d.numberOfLayers - 1 downTo 0).firstNotNullOfOrNull { solid(d.getDrawable(it)) }
        else -> null
    }

    /** Material 3 baseline type sizes in sp (display, headline, title, body, label). */
    private val m3Sizes = listOf(57f, 45f, 36f, 32f, 28f, 24f, 22f, 16f, 14f, 12f, 11f)

    private val seen = ArrayList<String>()   // every control checked, with its size (written next to the list)

    private fun audit(root: View, page: Int, where: String, out: MutableList<String>) {
        val d = root.resources.displayMetrics.density
        val sd = root.resources.displayMetrics.scaledDensity
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            // text a person can select and copy (long press) is content, not a control with a touch target
            val selectableText = v is TextView && v !is EditText && v.isTextSelectable && !v.hasOnClickListeners()
            // a list is a container: its rows are what a person presses (and are checked one by one)
            val interactive = !selectableText && v !is android.widget.AbsListView && (v.isClickable || v.isLongClickable || v is EditText || v is SeekBar)
            if (interactive && v.isEnabled) {
                val label = (v.contentDescription?.toString() ?: "").ifBlank { (v as? TextView)?.text?.toString() ?: "" }
                    .ifBlank { (v as? TextView)?.hint?.toString() ?: "" }
                val name = label.ifBlank { v.javaClass.simpleName }
                if (label.isBlank()) out += "$where: 이름 없음 (${v.javaClass.simpleName})"
                if (Regex("버튼|단추|button", RegexOption.IGNORE_CASE).containsMatchIn(label)) out += "$where: 이름에 '버튼' 같은 말 ($label)"
                val wDp = v.width / d; val hDp = v.height / d
                seen += "$where: %.0f×%.0fdp '%s'".format(wDp, hDp, name)
                if (wDp < 47.5f || hDp < 47.5f) out += "$where: 누르는 자리 %.0f×%.0fdp ($name)".format(wDp, hDp)
            }
            if (v is TextView && v.text.isNotBlank() && v !is EditText) {
                val bg = backgroundOf(v, page)
                val fg = over(v.currentTextColor, bg)
                val sp = v.textSize / sd
                val bold = v.typeface?.isBold == true
                val need = if (sp >= 18f || (bold && sp >= 14f)) 3.0 else 4.5
                val r = ratio(fg, bg)
                if (r < need) out += "$where: 글자 대비 %.2f:1 < %.1f:1 (%.0fsp, '%s', 글자 #%06X, 바탕 #%06X)".format(r, need, sp, v.text.toString().take(20), v.currentTextColor and 0xFFFFFF, bg and 0xFFFFFF)
            }
            if (v is TextView && (v.text.isNotBlank() || v is EditText)) {
                val sp = v.textSize / sd
                if (m3Sizes.none { kotlin.math.abs(it - sp) < 0.3f }) out += "$where: 글자 크기 %.1fsp는 머티리얼 3 단계가 아님 ('%s')".format(sp, v.text.toString().take(20))
                seen += "$where: 글자 %.0fsp '%s'".format(sp, v.text.toString().ifBlank { v.hint?.toString() ?: "" }.take(16))
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
    }

    private fun run(dark: Boolean): List<String> {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val v = a.window.decorView
        val w = v.resources.displayMetrics.widthPixels; val h = v.resources.displayMetrics.heightPixels
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val page = a.getColor(R.color.bg)
        val out = ArrayList<String>()
        val tag = if (dark) "어두운" else "밝은"
        audit(v, page, "$tag 대화 화면", out)
        // the light: polite live region, "인공지능, <state>", a double-tap word
        val orb = find<ParticleOrb>(v).single()
        if (orb.accessibilityLiveRegion != View.ACCESSIBILITY_LIVE_REGION_POLITE) out += "$tag: 빛이 차분히 알리는 칸이 아님"
        if (!orb.contentDescription.toString().startsWith("인공지능, ")) out += "$tag: 빛 이름이 '${orb.contentDescription}'"
        val info = android.view.accessibility.AccessibilityNodeInfo.obtain(); orb.onInitializeAccessibilityNodeInfo(info)
        val click = info.actionList.firstOrNull { it.id == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK }
        if (click?.label.isNullOrBlank()) out += "$tag: 빛을 두 번 누르면 무엇을 하는지 말이 없음"
        seen += "$tag 빛: '${orb.contentDescription}', 두 번 누르면 '${click?.label}'"
        // reading order (a pre-order walk, which is how the views are laid in the tree)
        val order = ArrayList<View>()
        fun walk(x: View) {
            if (x.visibility != View.VISIBLE) return
            val named = !x.contentDescription.isNullOrBlank() || (x is TextView && x.text.isNotBlank())
            if (x.isImportantForAccessibility && (x.isFocusable || x.isClickable || named) && x !is ViewGroup) order += x
            else if (x.isImportantForAccessibility && x.isClickable && named) order += x
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(v)
        val names = order.map { (it.contentDescription ?: (it as? TextView)?.text ?: it.javaClass.simpleName).toString().take(18) }
        seen += "$tag 읽는 순서: " + names.joinToString(" → ")
        if (order.firstOrNull() !== orb) out += "$tag: 처음 읽는 것이 빛이 아님 (${names.firstOrNull()})"
        if (order.lastOrNull()?.contentDescription?.toString() != LightWords.action(Talk.State.LISTENING) &&
            order.lastOrNull()?.contentDescription?.toString() != LightWords.action(Talk.State.IDLE)) out += "$tag: 마지막이 말하기 단추가 아님 (${names.lastOrNull()})"
        // the things to try on the resting screen, each a named 48dp button
        val tries = find<android.widget.Button>(v).filter { it.isShown && it.text.toString() in Suggest.CHIPS }
        if (tries.size != Suggest.CHIPS.size) out += "$tag 쉬는 화면: 해 볼 말 단추 ${tries.size}개"   // 3.9: six
        seen += "$tag 쉬는 화면 해 볼 말: " + tries.joinToString(", ") { "'${it.text}' %.0f×%.0fdp".format(it.width / it.resources.displayMetrics.density, it.height / it.resources.displayMetrics.density) }
        // the typing row (opened with "/" like the flow test) with its box and send button
        a.onKeyUp(android.view.KeyEvent.KEYCODE_SLASH, android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_SLASH))
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        audit(v, page, "$tag 글로 쓰기 줄", out)
        // the personality dialog (성격 조절)
        TalkDialogs.persona(a)
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        ShadowAlertDialog.getLatestAlertDialog()?.let { dlg ->
            val dv = dlg.window!!.decorView
            dv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
            dv.layout(0, 0, dv.measuredWidth, dv.measuredHeight)
            audit(dv, page, "$tag 성격 조절 칸", out)
            val surface = a.getColor(R.color.surface_container_high)
            find<SeekBar>(dv).forEach { s ->
                val d = s.resources.displayMetrics.density
                if (s.stateDescription.isNullOrBlank()) out += "$tag: 밀대 '${s.contentDescription}' 값이 말로 없음"
                if (s.maxHeight / d > 16.5f || s.thumb.intrinsicHeight / d < 43.5f) out += "$tag: 밀대 치수 (막대 ${s.maxHeight / d}dp, 손잡이 ${s.thumb.intrinsicHeight / d}dp)"
                val handle = a.getColor(R.color.primary)
                val r = ratio(handle, surface)
                if (r < 3.0) out += "$tag: 밀대 손잡이 대비 %.2f:1 < 3:1".format(r)
                seen += "$tag 밀대 '${s.contentDescription}': 값 '${s.stateDescription}', 막대 ${s.maxHeight / d}dp, 손잡이 ${s.thumb.intrinsicHeight / d}dp, 손잡이 대비 %.2f:1".format(r)
            }
            dlg.dismiss()
        }
        // the "more" menu: rows at least 48dp tall, text from the type scale
        find<android.widget.ImageButton>(v).firstOrNull { it.contentDescription?.startsWith("더 보기") == true }?.performClick()
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        ShadowAlertDialog.getLatestAlertDialog()?.takeIf { it.listView != null }?.let { dlg ->
            val dv = dlg.window!!.decorView
            dv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
            dv.layout(0, 0, dv.measuredWidth, dv.measuredHeight)
            audit(dv, page, "$tag 더 보기 메뉴", out)
            val lv = dlg.listView
            val d = lv.resources.displayMetrics.density
            for (i in 0 until lv.childCount) {
                val row = lv.getChildAt(i)
                if (row.height / d < 47.5f) out += "$tag 더 보기 메뉴: 줄 높이 %.0fdp".format(row.height / d)
            }
            seen += "$tag 더 보기 메뉴: 보이는 줄 ${lv.childCount}개, 첫 줄 높이 %.0fdp".format((lv.getChildAt(0)?.height ?: 0) / d)
            // five rows, 길 찾기 first; 설정 opens the grouped list
            val labels = (0 until lv.adapter.count).map { lv.adapter.getItem(it).toString() }
            if (labels.size > 5 || labels.firstOrNull() != "길 찾기" || "설정" !in labels) out += "$tag 더 보기 메뉴: 줄이 $labels"
            shadowOf(dlg).clickOnItem(labels.indexOf("설정"))
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
            ShadowAlertDialog.getLatestAlertDialog()?.takeIf { it !== dlg }?.let { st ->
                val sv = st.window!!.decorView
                sv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
                sv.layout(0, 0, sv.measuredWidth, sv.measuredHeight)
                audit(sv, page, "$tag 설정 묶음", out)
                val heads = all(sv).filter { it.isAccessibilityHeading && it is TextView }
                val rows = all(sv).filter { it is TextView && it.isClickable && it !is android.widget.Button }
                if (heads.size != 4) out += "$tag 설정 묶음: 머리말 ${heads.size}개"
                // 3.7: rows added inside the groups — 깃허브 읽기 열쇠, 반응 빠르기, 권한 한눈에, 고치기 열쇠, 작업 번호 — so 15; the first menu stays at five.
                // 3.9: + 일레븐랩스 열쇠, 일레븐랩스 목소리 → 17.
                // 3.9.1: + 지금 목소리 (which voice speaks), 총괄 찾기 → 19.
                if (rows.size != 19) out += "$tag 설정 묶음: 줄 ${rows.size}개"
                seen += "$tag 설정 묶음: 머리말 " + heads.joinToString(", ") { (it as TextView).text } + " / 줄 ${rows.size}개"
                st.dismiss()
            } ?: run { out += "$tag: 설정 묶음이 열리지 않음" }
            dlg.dismiss()
        }
        System.getenv("A11Y_DIR")?.let { dir ->
            File(dir).mkdirs()
            File(dir, "a11y-${if (dark) "dark" else "light"}.txt").writeText(out.joinToString("\n") + "\n")
            File(dir, "a11y-${if (dark) "dark" else "light"}-checked.txt").writeText(seen.joinToString("\n") + "\n")
        }
        return out
    }

    private fun all(root: View): List<View> {
        val out = ArrayList<View>()
        fun walk(x: View) { out += x; if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i)) }
        walk(root); return out
    }
    private inline fun <reified T : View> find(root: View): List<T> = all(root).filterIsInstance<T>()

    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-xxhdpi") fun lightTalkScreen() {
        val out = run(false); assertTrue(out.joinToString("\n"), out.isEmpty())
    }
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-night-xxhdpi") fun darkTalkScreen() {
        val out = run(true); assertTrue(out.joinToString("\n"), out.isEmpty())
    }
}
