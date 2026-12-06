package local.underline.phoneai

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.text.LineBreakConfig
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt
import androidx.core.view.isGone

/**
 * Shared look for the plain-view screens (1.1 design pass). Every screen builds itself from these parts
 * so colour, type, spacing and shape stay the same everywhere. Sources:
 *  - Android "Android color for mobile design" — colour roles as tokens, light and dark schemes, contrast (values/colors.xml).
 *  - Android "Grids and units" — "If using a baseline grid, stick to measurements of 4 and 8"; fonts in sp.
 *  - Android "Adapt layouts" — "Set a max width on content and components to prevent stretching full width";
 *    "Compact sizes should stick to a one pane layout. Medium can use 1–2 pane layouts."
 *  - Android "Foldable postures and orientation" — "allow for a wider gutter to accommodate the hinge".
 *  - Samsung One UI "Basic layout" — viewing area on top (titles), interaction area below; "Focus blocks" group content.
 *  - Samsung One UI "Grid system" — margins "of at least 24 dp on both the left and right sides".
 *  - Samsung One UI "Buttons" — gray background for moderate emphasis, colored background for high emphasis.
 *  - Samsung "Designing for foldables" — "Avoid positioning interactive elements near the crease".
 *  - Accessibility, https://developer.android.com/guide/topics/ui/accessibility/apps — touch targets "of at least 48dpx48dp".
 *  - Edge-to-edge, https://developer.android.com/develop/ui/views/layout/edge-to-edge — system bar insets become padding.
 */
object Ui {
    /** Width at which a screen splits into two panes (Samsung table: Z Fold unfolded is Medium, 600dp and up). */
    const val PANE_WIDTH_DP = 600
    /** Gap between the two panes, wider than the 24dp margin so nothing interactive sits on the crease. */
    const val CREASE_GAP_DP = 48
    /** One pane never grows wider than this (Android "Adapt layouts": max width instead of stretching). */
    const val MAX_PANE_DP = 560

    /** 1.2 one-box home: the sentence, the language the home picked, and why it picked that screen. */
    const val EXTRA_TEXT = "local.underline.phoneai.TEXT"
    const val EXTRA_LANG = "local.underline.phoneai.LANG"
    const val EXTRA_WHY = "local.underline.phoneai.WHY"

    fun dp(a: Context, v: Int): Int = (v * a.resources.displayMetrics.density).roundToInt()
    fun color(a: Context, id: Int): Int = a.getColor(id)
    fun wide(a: Context): Boolean = a.resources.configuration.screenWidthDp >= PANE_WIDTH_DP

    private fun weight(w: Int): Typeface = Typeface.create(Typeface.DEFAULT, w, false)

    private fun text(a: Context, s: String, sp: Float, colorId: Int, w: Int = 400, leadSp: Float = 0f) = TextView(a).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color(a, colorId))
        typeface = weight(w)
        words(this)
        if (leadSp > 0f) lead(this, leadSp)
    }

    /**
     * Line height in sp (Apple's leading column), so a line keeps the same rhythm when the phone's text size changes. Call it
     * after the typeface is set: Android works the spacing out from the current font. Lines with letters from a fallback font
     * (another script) may still grow taller so nothing is clipped (Android's fallback line spacing, left on).
     */
    fun lead(t: TextView, sp: Float) {
        val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, t.resources.displayMetrics).roundToInt()
        t.setLineHeight(px)
        t.setTag(R.id.lead_px, px)
    }

    /** Korean wraps at spaces (LineBreakConfig: PHRASE wraps "only on meaningful words"; API 33+). */
    fun words(t: TextView) {
        if (Build.VERSION.SDK_INT >= 33) t.lineBreakWordStyle = LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE
    }

    // ---------- type scale: Material 3 type scale roles ----------
    // Material 3 "Type scale tokens" (m3.material.io/styles/typography/type-scale-tokens, token data read 2026-11-30).
    // Sizes and weights are the baseline tokens; line heights are the "Medium (~7% taller)" language height, the category
    // the page gives for Korean ("It's recommended to default to medium language height"). 1.2 used Apple's sizes
    // (17/22 body); now Material 3. Tracking is left as is.

    /** One Material 3 type role: size in sp, line height in sp for Korean (medium language height), weight. */
    enum class Type(val sp: Float, val leadSp: Float, val weight: Int) {
        DISPLAY_SMALL(36f, 47f, 400),
        HEADLINE_LARGE(32f, 42f, 400), HEADLINE_MEDIUM(28f, 38f, 400), HEADLINE_SMALL(24f, 35f, 400),
        TITLE_LARGE(22f, 31f, 400), TITLE_MEDIUM(16f, 27f, 500), TITLE_SMALL(14f, 23f, 500),
        BODY_LARGE(16f, 27f, 400), BODY_MEDIUM(14f, 23f, 400), BODY_SMALL(12f, 18f, 400),
        LABEL_LARGE(14f, 23f, 500), LABEL_MEDIUM(12f, 18f, 500), LABEL_SMALL(11f, 18f, 500),
    }

    /** Set [t] in the type role [role] (size, weight, then the line height, which depends on the typeface). */
    fun type(t: TextView, role: Type) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, role.sp)
        t.typeface = weight(role.weight)
        lead(t, role.leadSp)
    }

    private fun text(a: Context, s: String, role: Type, colorId: Int) = text(a, s, role.sp, colorId, role.weight, role.leadSp)

    /** Large title of a screen (headline large). */
    fun headline(a: Activity, s: String) = text(a, s, Type.HEADLINE_LARGE, R.color.on_surface).apply {
        isAccessibilityHeading = true
    }

    /** Screen titles in the top bar (title large). */
    fun title(a: Activity, s: String) = text(a, s, Type.TITLE_LARGE, R.color.on_surface).apply {
        isFocusable = true
        isAccessibilityHeading = true
        setPadding(0, 0, 0, dp(a, 8))
    }

    /** Small heading above a group inside a card (title small). */
    fun section(a: Activity, s: String) = text(a, s, Type.TITLE_SMALL, R.color.on_surface_var).apply {
        isAccessibilityHeading = true
        setPadding(dp(a, 4), dp(a, 24), 0, dp(a, 8))
    }

    /**
     * Page-level heading in the museum way: a 1px rule across the column with the heading just under it (title medium),
     * as the Getty site sets a thin rule over each section title (www.getty.edu, seen 2026-11-30). The rule is the
     * on-surface ink at full strength, like the museum's black rule on white.
     */
    fun rule(a: Activity, s: String) = text(a, s, Type.TITLE_MEDIUM, R.color.on_surface).apply {
        isAccessibilityHeading = true
        val line = GradientDrawable().apply { setColor(color(a, R.color.on_surface)) }
        background = LayerDrawable(arrayOf(line)).apply {
            setLayerGravity(0, Gravity.TOP or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, maxOf(1, dp(a, 1) / 2))
            setLayerInsetTop(0, dp(a, 12))
        }
        setPadding(0, dp(a, 12 + 10), 0, dp(a, 10))
    }

    /** Body text, the conversation (body large). */
    fun body(a: Activity, s: String = "") = text(a, s, Type.BODY_LARGE, R.color.on_surface).apply {
        setTextIsSelectable(true)
        setPadding(0, dp(a, 4), 0, dp(a, 4))
    }

    /** Secondary text: explanations, notes, status lines (body medium). */
    fun support(a: Activity, s: String = "") = text(a, s, Type.BODY_MEDIUM, R.color.on_surface_var).apply {
        setPadding(0, dp(a, 4), 0, dp(a, 4))
    }

    // ---------- motion (1.2; lengths and curves of the controls from Material 3) ----------
    // Material 3 motion specs (m3.material.io/styles/motion/overview/specs, read 2026-11-30, "Web: Convert springs to
    // curves"): "Standard fast spatial 0.27, 1.06, 0.18, 1.00. Duration = 350ms", "Standard fast effects 0.31, 0.94, 0.34,
    // 1.00. Duration = 150ms", "Standard default effects 0.34, 0.80, 0.34, 1.00. Duration = 200ms". The talk screen's light
    // keeps its own springs (ParticleOrb); these curves are for buttons and new lines.
    // Samsung One UI "Basic motion" (developer.samsung.com/one-ui/motion/basic.html): "One UI Basic Path Interpolator
    // (One UI basic motion values) [0.22, 0.25, 0.00, 1.00]"; "at least 100 ms" and "should never exceed 500 ms".
    // IBM Carbon choreography: "staggering the entrance ... by 20 ms"; "total time is still within 500 ms"; "Start with
    // the most stable content". Lengths from our own UI motion sample (Carbon 110 / 240 / 400).

    /** The phone's own basic curve on a Galaxy (fast start, long gentle stop). */
    fun basic() = PathInterpolator(0.22f, 0.25f, 0f, 1f)

    const val STAGGER_MS = 20L
    const val ARRIVE_MS = 400L

    fun motionOn() = android.animation.ValueAnimator.areAnimatorsEnabled()

    /**
     * Staggered arrival: each group fades in and rises 12dp, 20ms after the one before, most stable first; the last one
     * still ends within 500ms. Nothing moves when the phone's animations are off.
     */
    fun arrive(views: List<View>) {
        if (!motionOn()) return
        val rise = views.firstOrNull()?.let { dp(it.context, 12).toFloat() } ?: return
        // Carbon: "the delay should be adjusted to ensure that total time is still within 500 ms".
        val step = minOf(STAGGER_MS, (500 - ARRIVE_MS) / maxOf(1, views.size - 1))
        views.forEachIndexed { i, v ->
            v.alpha = 0f; v.translationY = rise
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * step).setDuration(ARRIVE_MS).setInterpolator(basic()).start()
        }
    }

    /** Material 3 "standard fast spatial" as a curve (for things that move or change size). */
    fun fastSpatial() = PathInterpolator(0.27f, 1.06f, 0.18f, 1f)
    /** Material 3 "standard default effects" as a curve (for fades). */
    fun defaultEffects() = PathInterpolator(0.34f, 0.80f, 0.34f, 1f)
    const val FAST_SPATIAL_MS = 350L
    const val FAST_EFFECTS_MS = 150L
    const val DEFAULT_EFFECTS_MS = 200L

    /** A new item (a conversation bubble, a result): fades in (default effects, 200ms) while rising 8dp (fast spatial, 350ms). */
    fun appear(v: View) {
        if (!motionOn()) return
        android.animation.ObjectAnimator.ofFloat(v, View.ALPHA, 0f, 1f)
            .apply { duration = DEFAULT_EFFECTS_MS; interpolator = defaultEffects() }.start()
        android.animation.ObjectAnimator.ofFloat(v, View.TRANSLATION_Y, dp(v.context, 8).toFloat(), 0f)
            .apply { duration = FAST_SPATIAL_MS; interpolator = fastSpatial() }.start()
    }

    // ---------- buttons (pill, 48dp tall, label large) ----------
    // Material 3 buttons spec (m3.material.io/components/buttons/specs, read 2026-11-30): round shape "Full"; small button
    // padding "24dp ... Not recommended. Use 16dp"; icon buttons "must have a target size of 48x48dp or larger". The label is
    // label large from the type scale; the one main action uses the emphasized (bolder) style, as the type page lists
    // "Buttons (for primary actions)" among the places for emphasized styles.

    /** Moderate emphasis: tonal pill (the theme's button style, set here too so it holds everywhere). */
    fun button(a: Activity, s: String, onClick: () -> Unit) = Button(a).apply {
        text = s
        isAllCaps = false
        minHeight = dp(a, 48)
        minimumHeight = dp(a, 48)
        minWidth = dp(a, 48)
        minimumWidth = dp(a, 48)
        setPadding(dp(a, 16), 0, dp(a, 16), 0)
        type(this, Type.LABEL_LARGE)
        setBackgroundResource(R.drawable.btn_tonal)
        setTextColor(a.getColorStateList(R.color.btn_on_surface))
        press(this)
        setOnClickListener { onClick() }
    }

    /**
     * Press motion for anything tappable: it settles a little smaller while held and springs back on release, both on
     * Material 3's "standard fast spatial" curve (350ms, a slight overshoot on the way back like a spring; was
     * Carbon 110/240ms). Nothing moves when the phone's animations are off (ValueAnimator.areAnimatorsEnabled()).
     */
    fun press(v: View) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) { v.stateListAnimator = null; return }
        fun to(s: Float) = android.animation.ObjectAnimator.ofPropertyValuesHolder(v,
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, s), android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, s))
            .setDuration(FAST_SPATIAL_MS).apply { interpolator = fastSpatial() }
        v.stateListAnimator = android.animation.StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_pressed), to(0.97f))
            addState(intArrayOf(), to(1f))
        }
    }

    /** High emphasis: the one main action of a screen, in the accent colour. */
    fun primary(a: Activity, s: String, onClick: () -> Unit) = button(a, s, onClick).apply { filled(this, true) }

    fun filled(b: Button, on: Boolean) {
        b.setBackgroundResource(if (on) R.drawable.btn_filled else R.drawable.btn_tonal)
        b.setTextColor(b.context.getColorStateList(if (on) R.color.btn_on_primary else R.color.btn_on_surface))
        b.typeface = weight(if (on) 700 else Type.LABEL_LARGE.weight)
    }

    /** A running action (listening, recording) turns red so it is not shown by colour alone: the label changes too. */
    fun stop(b: Button, on: Boolean, normalFilled: Boolean) {
        if (on) {
            b.setBackgroundResource(R.drawable.btn_stop)
            b.setTextColor(color(b.context, R.color.on_stop))
        } else filled(b, normalFilled)
    }

    /** Icon to the left of a button's label. */
    fun icon(b: Button, iconId: Int) {
        val d = androidx.core.content.ContextCompat.getDrawable(b.context, iconId)?.mutate() ?: return
        val s = dp(b.context, 22)
        d.setBounds(0, 0, s, s)
        d.setTintList(b.textColors)
        b.setCompoundDrawablesRelative(d, null, null, null)
        b.compoundDrawablePadding = dp(b.context, 8)
    }

    // ---------- containers ----------

    fun column(a: Context) = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }

    fun rowOf(a: Context) = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    /**
     * Children laid out left to right and wrapped onto the next line, so a group of
     * chips shows all at once instead of hiding the end behind a sideways scroll (the 3.9 rest screen showed three and a
     * half of six). Material 3 lets chips in a set wrap. Right-to-left layouts start from the right. A child wider than the
     * row is measured to the row's width (its own text wraps).
     */
    class FlowRow(c: Context, private val hGap: Int, private val vGap: Int) : android.view.ViewGroup(c) {
        constructor(c: Context) : this(c, 0, 0)   // for layout tools (lint ViewConstructor)
        private fun place(width: Int, at: (View, Int, Int) -> Unit): Int {
            val inner = width - paddingLeft - paddingRight
            var x = 0; var y = 0; var lineH = 0
            for (i in 0 until childCount) {
                val ch = getChildAt(i); if (ch.isGone) continue
                val w = ch.measuredWidth; val h = ch.measuredHeight
                if (x > 0 && x + w > inner) { x = 0; y += lineH + vGap; lineH = 0 }
                at(ch, x, y)
                x += w + hGap; lineH = maxOf(lineH, h)
            }
            return y + lineH
        }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val inner = (width - paddingLeft - paddingRight).coerceAtLeast(0)
            for (i in 0 until childCount) {
                val ch = getChildAt(i); if (ch.isGone) continue
                ch.measure(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            }
            val h = place(width) { _, _, _ -> } + paddingTop + paddingBottom
            setMeasuredDimension(width, resolveSize(h, heightMeasureSpec))
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            place(width) { ch, x, y ->
                val left = if (rtl) width - paddingRight - x - ch.measuredWidth else paddingLeft + x
                ch.layout(left, paddingTop + y, left + ch.measuredWidth, paddingTop + y + ch.measuredHeight)
            }
        }
    }


    fun rounded(a: Context, colorId: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color(a, colorId))
        cornerRadius = dp(a, radiusDp).toFloat()
    }

    /** Focus block: a rounded surface that groups related things (One UI "Basic layout" → Focus block). */
    fun card(a: Activity, padded: Boolean = true) = column(a).apply {
        background = rounded(a, R.color.surface, 24)
        clipToOutline = true
        if (padded) setPadding(dp(a, 20), dp(a, 16), dp(a, 20), dp(a, 16))
    }

    fun divider(a: Activity, insetStartDp: Int = 76) = View(a).apply {
        setBackgroundColor(color(a, R.color.divider))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 1)).apply { marginStart = dp(a, insetStartDp) }
    }

    /** Coloured square with a white line icon (One UI "Lists": container icon list). */
    fun tile(a: Activity, iconId: Int, colorId: Int, sizeDp: Int = 40) = ImageView(a).apply {
        setImageResource(iconId)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        background = rounded(a, colorId, sizeDp * 3 / 10)
        val p = dp(a, sizeDp / 5)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(dp(a, sizeDp), dp(a, sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * "Glass" surface for the home box: the surface colour slightly see-through with a hairline edge, after Apple's
     * materials guide; plain Views cannot blur what is behind, so this is the light version.
     */
    fun glass(a: Context) = GradientDrawable().apply {
        val s = color(a, R.color.surface)
        setColor(Color.argb(0xEB, Color.red(s), Color.green(s), Color.blue(s)))
        setStroke(dp(a, 1), color(a, R.color.divider))
        cornerRadius = dp(a, 30).toFloat()
    }

    /**
     * Why the home box chose this screen. 1.3: no line on screen any more — the
     * home's light already flew into this job's icon before the screen opened — so the reason goes into the window title,
     * which screen readers announce when the screen appears. Always null (nothing to add to the layout).
     */
    fun why(a: Activity): View? {
        val w = a.intent?.getStringExtra(EXTRA_WHY).orEmpty()
        if (w.isNotEmpty()) a.title = "인공지능이 고른 일. $w"
        return null
    }

    /** Top bar title as the job's icon tile instead of words (1.3); the name stays for screen readers. */
    fun iconTitle(a: Activity, iconId: Int, tileId: Int, name: String) = tile(a, iconId, tileId, 36).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = name
        isAccessibilityHeading = true
    }

    fun ripple(a: Context) = RippleDrawable(ColorStateList.valueOf(color(a, R.color.ripple)), null, GradientDrawable().apply { setColor(Color.WHITE) })

    /**
     * One list row: icon tile, name, one or two lines on what it does, chevron. 72dp tall (more than the 48dp target);
     * read as one item by screen readers.
     */
    fun item(a: Activity, iconId: Int, tileId: Int, name: String, what: String, onClick: () -> Unit) = rowOf(a).apply {
        minimumHeight = dp(a, 72)
        setPadding(dp(a, 16), dp(a, 14), dp(a, 12), dp(a, 14))
        foreground = ripple(a)
        isClickable = true
        isFocusable = true
        press(this)
        contentDescription = "$name. $what"
        setOnClickListener { onClick() }
        addView(tile(a, iconId, tileId))
        addView(column(a).apply {
            addView(text(a, name, Type.TITLE_MEDIUM, R.color.on_surface))
            if (what.isNotEmpty()) addView(text(a, what, Type.BODY_MEDIUM, R.color.on_surface_var).apply { setPadding(0, dp(a, 2), 0, 0) })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(a, 16); marginEnd = dp(a, 8) })
        addView(ImageView(a).apply {
            setImageResource(R.drawable.ic_chevron)
            imageTintList = ColorStateList.valueOf(color(a, R.color.on_surface_var))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(a, 20), dp(a, 20)))
    }

    /** A card of rows with thin dividers between them. */
    fun list(a: Activity, vararg rows: View) = card(a, padded = false).apply {
        rows.forEachIndexed { i, r ->
            if (i > 0) addView(divider(a))
            addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    /**
     * Condensed top bar of a sub-screen: back, title, optional actions on the right (One UI "App bar": back, title,
     * action buttons, "We recommend no more than three buttons").
     */
    fun appBar(a: Activity, title: String, vararg actions: View) = appBar(a, title(a, title).apply {
        setPadding(dp(a, 4), 0, 0, 0)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }, *actions)

    /** Top bar with any view as its title (1.3: an icon tile instead of words). */
    fun appBar(a: Activity, titleView: View, vararg actions: View) = rowOf(a).apply {
        minimumHeight = dp(a, 56)
        addView(ImageButton(a).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = ColorStateList.valueOf(color(a, R.color.on_surface))
            background = RippleDrawable(ColorStateList.valueOf(color(a, R.color.ripple)), null, null)
            contentDescription = "뒤로"
            setOnClickListener { a.finish() }
        }, LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)).apply { marginStart = -dp(a, 12) })
        addView(View(a), LinearLayout.LayoutParams(dp(a, 4), 1))
        addView(titleView)
        addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        actions.forEach { addView(it) }
    }

    /** Round icon-only button for the top bar (48dp target). */
    fun iconButton(a: Activity, iconId: Int, label: String, onClick: () -> Unit) = ImageButton(a).apply {
        setImageResource(iconId)
        imageTintList = ColorStateList.valueOf(color(a, R.color.on_surface))
        background = RippleDrawable(ColorStateList.valueOf(color(a, R.color.ripple)), null, null)
        contentDescription = label
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(a, 48), dp(a, 48))
    }

    /**
     * A thin line that takes the width its parent settles on but never asks for more. A plain View measured "at most" takes
     * all the room, which would stretch a bubble to the full width.
     */
    class Hairline(c: Context) : View(c) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthMeasureSpec) else 0
            setMeasuredDimension(w, getDefaultSize(suggestedMinimumHeight, heightMeasureSpec))
        }
    }

    /** Wrap-content size for a child of a vertical LinearLayout (its default is full width, which defeats maxWidth). */
    fun wrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    /** Round 48dp icon button for the glass bars; [filled] marks the one accent action of the bar (Apple: colour for the primary action). */
    fun roundIcon(a: Activity, iconId: Int, label: String, filled: Boolean, onClick: () -> Unit) = ImageButton(a).apply {
        setImageResource(iconId)
        imageTintList = ColorStateList.valueOf(color(a, if (filled) R.color.on_primary else R.color.on_surface))
        background = RippleDrawable(ColorStateList.valueOf(color(a, R.color.ripple)),
            if (filled) rounded(a, R.color.primary, 999) else null, rounded(a, R.color.surface, 999))
        contentDescription = label
        press(this)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(a, 48), dp(a, 48))
    }

    /** Small rounded label: a status, or a thing waiting to be sent (label large). */
    fun chip(a: Activity, s: String) = text(a, s, Type.LABEL_LARGE, R.color.on_primary_container).apply {
        background = rounded(a, R.color.primary_container, 999)
        setPadding(dp(a, 12), dp(a, 6), dp(a, 12), dp(a, 6))
    }

    /**
     * The right Korean particle after a word, so a spoken line never says "길찾기은(는)": [pair] is
     * "은는", "이가", "을를", "과와" or "으로로" (first = after a final consonant). Hangul syllables carry a final consonant when
     * (code - 0xAC00) % 28 != 0 (Unicode Hangul syllable layout); for "로" a final ㄹ counts as none. Other last characters
     * (digits, Latin) get the vowel form.
     */
    fun josa(word: String, pair: String): String = Josa.after(word, pair)

    // ---------- slider, double-tap words, dialog text ----------

    /**
     * Material 3 slider, extra small size, on the platform SeekBar (so TalkBack, volume keys and swipes work as on any
     * Android slider). Sliders spec (m3.material.io/components/sliders/specs, read 2026-11-30), column XS: "Track height
     * 16dp", "Handle height 44dp", "Handle width 4dp", "Track shape 8dp"; colours: primary for the active track and the
     * handle, secondary container for the inactive track (our palette has no secondary roles, so primary container
     * stands in). The gap on each side of the handle comes from the platform's split track around the handle's bounds:
     * 6dp each side is our choice (the spec page lists no gap value). The SeekBar is 48dp tall, the touch target.
     */
    fun slider(a: Activity, value: Int, max: Int = 100) = android.widget.SeekBar(a).apply {
        this.max = max
        progress = value
        val r = dp(a, 8).toFloat()
        val inactive = GradientDrawable().apply { setColor(color(a, R.color.primary_container)); cornerRadius = r }
        val active = GradientDrawable().apply { setColor(color(a, R.color.primary)); cornerRadius = r }
        progressDrawable = LayerDrawable(arrayOf(inactive, android.graphics.drawable.ClipDrawable(active, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background); setId(1, android.R.id.progress)
        }
        minHeight = dp(a, 16); maxHeight = dp(a, 16)
        val bar = GradientDrawable().apply { setColor(color(a, R.color.primary)); cornerRadius = dp(a, 2).toFloat() }
        thumb = LayerDrawable(arrayOf(GradientDrawable().apply { setColor(Color.TRANSPARENT); setSize(dp(a, 16), dp(a, 44)) }, bar)).apply {
            setLayerInset(1, dp(a, 6), 0, dp(a, 6), 0)
        }
        splitTrack = true
        thumbOffset = dp(a, 8)
        // half the handle's width on each side, so the track lines up with the words above it and the handle never clips
        setPadding(dp(a, 8), 0, dp(a, 8), 0)
        background = null
    }

    /**
     * What a double tap does, said by TalkBack after the name: the click action with a label of our own. Android
     * accessibility guide: "Use descriptions to convey the purpose and result of the interaction, not the visual details."
     */
    fun clickLabel(v: View, label: () -> String) {
        v.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, label()))
            }
        }
    }

    /**
     * The dialog's own text in the Material 3 roles once it is shown: supporting text in body medium, on surface variant
     * (dialogs spec colour roles). The platform sets the message in a fixed larger style that the theme cannot reach.
     */
    fun m3(d: android.app.AlertDialog): android.app.AlertDialog {
        d.findViewById<TextView>(android.R.id.message)?.let { type(it, Type.BODY_MEDIUM); it.setTextColor(color(d.context, R.color.on_surface_var)) }
        return d
    }

    /** Progress bar: track and fill, rounded; percent 0..100. */
    fun bar(a: Activity, percent: Int, warn: Boolean) = LinearLayout(a).apply {
        val p = percent.coerceIn(0, 100)
        weightSum = 100f
        background = rounded(a, R.color.surface_high, 999)
        clipToOutline = true
        if (p > 0) addView(View(a).apply { background = rounded(a, if (warn) R.color.stop else R.color.primary, 999) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, p.toFloat()))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 8))
    }

    /**
     * Two panes for the unfolded screen: left and right are equal so the crease falls in the gap between them
     * (list-detail canonical layout), each pane capped at MAX_PANE_DP and the pair centred.
     */
    fun twoPane(a: Activity, left: View, right: View, fill: Boolean = true) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_HORIZONTAL
        val w = a.resources.configuration.screenWidthDp
        val pane = minOf(MAX_PANE_DP, (w - 2 * 24 - CREASE_GAP_DP) / 2)
        // fill = the pair is given its height by its parent (weight); otherwise each pane wraps its content.
        val h = if (fill) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        addView(left, LinearLayout.LayoutParams(dp(a, pane), h))
        addView(View(a), LinearLayout.LayoutParams(dp(a, CREASE_GAP_DP), 1))
        addView(right, LinearLayout.LayoutParams(dp(a, pane), h))
    }

    fun scroll(a: Context, child: View) = ScrollView(a).apply {
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        addView(child)
    }

    /**
     * Standard sub-screen: top bar, then either one scrolling column (folded) or two scrolling panes (unfolded).
     * [left] holds the inputs and main action, [right] the result or the second group.
     */
    fun page(a: Activity, bar: View, left: List<View>, right: List<View>): View {
        val root = column(a)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(a, 8) })
        why(a)?.let { root.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(a, 8) }) }
        val l = column(a).apply { left.forEach { addView(it, gap(a)) } }
        if (wide(a) && right.isNotEmpty()) {
            val r = column(a).apply { right.forEach { addView(it, gap(a)) } }
            root.addView(twoPane(a, scroll(a, l), scroll(a, r)), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            right.forEach { l.addView(it, gap(a)) }
            root.addView(scroll(a, l), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        return root
    }

    /** Full width with the 8dp rhythm between stacked parts. */
    fun gap(a: Context) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(a, 12) }

    fun full() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = (8 * Resources.getSystem().displayMetrics.density).roundToInt() }

    /**
     * Keep content out from under the status and navigation bars and the keyboard; 24dp side margins
     * (One UI "Grid system": at least 24dp left and right).
     */
    fun insets(a: Activity, root: View) {
        val side = dp(a, 24)
        root.setOnApplyWindowInsetsListener { v, ins ->
            val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left + side, bars.top + dp(a, 8), bars.right + side, bars.bottom + dp(a, 16))
            ins
        }
    }
}
