package local.underline.phoneai

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The assistant's light as a cloud of points (1.3: particle morphing, everything shown as pictures instead of text;
 * 1.4: one screen where the light changes shape, and everything photoreal).
 *
 * Shapes ([Mode]): at rest a slowly turning sphere; listening, a ring that swells with the voice; thinking, a three-arm
 * whirl; speaking, a wave that rises at each spoken word; and any of the app's own line icons (a job, an attachment).
 * Changing shape: each point is paired with a place in the new shape so the total squared distance is small (Hilbert
 * order, then improving swaps — the optimal transport cost), then pulled
 * there by a spring.
 *
 * Real physics (Material 3 now drives motion by springs: "The physics system is
 * replacing the previous system based on easing and duration", springs "handle gestures, interruptions, and retargeting
 * animations seamlessly" — m3.material.io, Motion physics system): every point is a damped spring ([Spring]: M3 Standard
 * slow spatial, damping ratio 0.9, ω ≈ 17.3 rad/s — within 2 % of its place in about 0.3 s, overshoot under 0.2 %, so no
 * visible bounce, M3's "Standard … minimal bounce"; inside Samsung's 500 ms). A spring keeps each point's speed, so a new shape asked
 * mid-flight bends the path instead of jumping. Rotation stays linear (one turn in 16 s).
 *
 * Real lens (true focus blur and light bloom): the camera focuses at one depth; a point away from it is drawn as a
 * larger disc, its light spread over the disc's area (brightness ∝ 1/diameter²), then the display tone curve (gamma
 * 2.2); far points are a little dimmer. A few brighter amber beads bloom (two soft halos) when in focus. Colours are glass
 * beads (amber with some lapis), the same at every depth; on the dark page light adds up without hard clipping (BlendMode.SCREEN: a TV's soft highlight roll-off instead of PLUS clipping to flat white). Icons sit at the
 * focus depth so they stay sharp to read (the rule's exception for small shapes that must be read).
 *
 * Dark page only, from photos taken by people (Nikon's bokeh lessons, Tate's and The Broad's Kusama rooms, Bruce Munro's
 * Field of Light): sharp lights get a nearly white middle inside their colour, and the light is mirrored faintly on a glossy
 * floor just below it.
 * Drawing: one drawPoints call per depth band and bead kind (24 core calls, up to 24 white-middle and 24 reflection calls,
 * 16 halo calls for 900 points). Battery:
 * the clock runs only while the light is on screen. Animations off: no motion at all — each shape is shown still (M3 with
 * the reduce-motion setting: "Disable decorative effects like parallax or shape morphing").
 * Screen readers read the owner's contentDescription instead of the points.
 */
class ParticleOrb(context: Context) : View(context) {
    /** What the light shows. */
    enum class Mode { IDLE, LISTENING, THINKING, SPEAKING, ICON, GATHER }

    private val n = 900
    private val sphere = FloatArray(n * 3)
    private val pos = FloatArray(n * 3)            // each point now: x, y (unit radius), depth 0 far .. 1 near
    private val vel = FloatArray(n * 3)            // its velocity, units per second
    private var slot = IntArray(n) { it }          // which place of the current shape each point takes
    private var icon: FloatArray? = null           // icon places (unit radius)
    private var iconDepth: FloatArray? = null      // depth of each icon place (null = all at the focus)
    private var mode = Mode.IDLE
    private var after: Mode? = null                // shape to take once the icon has been seen
    private var holding = false                    // an icon is being shown: setMode waits for it
    private var release: Runnable? = null
    private var clock: TimeAnimator? = null
    private var manual = false                     // tests and films move the light by hand (advance)
    private var time = 0f                          // seconds the light has run (kept across pauses, so shapes do not jump)
    private var ca = 1f; private var sa = 0f       // cos and sin of the sphere's turn
    private var breath = 0f
    private var level = 0f; private var levelTarget = 0f
    private var pulse = 0f
    private var speak = 0f; private var speakTarget = 0f   // the assistant's voice level 0..1 (Signals.speak)
    private val flowPrev = FloatArray(n)                   // speaking: where each flowing bead was on its trip (to see it wrap)
    private var gx = 0f; private var gy = 0f        // where the person last touched the light (unit radius)
    private val breathCurve = PathInterpolator(0.37f, 0f, 0.63f, 1f)
    private val tmp = FloatArray(3)
    private val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private val bands = 8
    private val kinds = 3                          // 0 amber glass, 1 lapis glass, 2 a brighter amber bead (blooms)
    private val kindOf = IntArray(n)
    private val ja = FloatArray(n); private val jb = FloatArray(n); private val jc = FloatArray(n)   // fixed random 0..1 per point
    private val pts = Array(bands * kinds) { FloatArray(n * 2) }
    private val cnt = IntArray(bands * kinds)
    private val core = Array(bands * kinds) { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    private val halo = Array(bands * 2) { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    private val hotCore = Array(bands * kinds) { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    private val refl = Array(bands * kinds) { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var haze: Bitmap? = null               // the dark page's haze, dithered once per size

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        // Points evenly over a sphere (Fibonacci spiral).
        val golden = PI * (3 - sqrt(5.0))
        for (i in 0 until n) {
            val y = 1 - 2 * (i + 0.5) / n
            val r = sqrt(1 - y * y)
            val a = golden * i
            sphere[i * 3] = (cos(a) * r).toFloat(); sphere[i * 3 + 1] = y.toFloat(); sphere[i * 3 + 2] = (sin(a) * r).toFloat()
        }
        // Bead kinds: about 14 % lapis, 7 % brighter amber, the rest amber (fixed, so a bead keeps its colour), and three
        // fixed random numbers per point so the shapes look hand-strung, not ruled (no rows or stripes).
        val rnd = java.util.Random(11)
        for (i in 0 until n) {
            val r = rnd.nextFloat(); kindOf[i] = if (r < 0.14f) 1 else if (r < 0.21f) 2 else 0
            ja[i] = rnd.nextFloat(); jb[i] = rnd.nextFloat(); jc[i] = rnd.nextFloat()
            for (j in 0..2) sphere[i * 3 + j] += (rnd.nextFloat() - 0.5f) * 0.035f   // beads on wires are never on a perfect lattice
        }
        snap()
        setLook()
    }

    private fun c(id: Int) = context.getColor(id)

    private fun mix(a: Int, b: Int, t: Float) = Color.argb(255,
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())

    /**
     * Size, blur and brightness per depth band (the lens model in the class comment). Numbers in dp: a point is 1.25 dp
     * far .. 2.7 dp near (perspective); away from focus its disc grows by 6.5 dp per unit of depth.
     */
    private fun setLook() {
        val amber = c(R.color.orb_amber); val lapis = c(R.color.orb_lapis)
        val hot = if (dark) mix(amber, Color.WHITE, 0.55f) else amber    // a clipped highlight looks whiter on film and sensors
        val d = resources.displayMetrics.density
        for (b in 0 until bands) {
            val t = b / (bands - 1f)
            val size = 1.25f + 1.45f * t
            val defocus = abs(t - FOCUS)
            val disc = size + 6.5f * defocus
            val energy = (size / disc).pow(2) * (0.55f + 0.45f * t)
            for (k in 0 until kinds) {
                val src = when (k) { 1 -> 0.9f; 2 -> 2.2f; else -> 1f }
                val v = (src * energy).pow(1 / 2.2f).coerceIn(0.1f, 1f)
                core[b * kinds + k].apply {
                    color = when (k) { 1 -> lapis; 2 -> hot; else -> amber }
                    alpha = (255 * v).toInt(); strokeWidth = d * disc
                    if (dark) blendMode = BlendMode.SCREEN
                }
            }
            val bloom = (1f - defocus / 0.3f).coerceIn(0f, 1f)
            for (k in 0 until kinds) {
                val q = b * kinds + k
                // A sharp light photographs with a nearly white middle (the sensor fills up) inside its colour, as the
                // small lights do in the museum photos of Kusama's mirror rooms; out of focus the disc stays one colour.
                hotCore[q].apply {
                    color = mix(core[q].color, Color.WHITE, 0.75f); alpha = (core[q].alpha * 0.9f * bloom).toInt()
                    strokeWidth = core[q].strokeWidth * 0.42f; if (dark) blendMode = BlendMode.SCREEN
                }
                // The reflection on a glossy floor: the same light, fainter and softer (dark page only).
                refl[q].apply {
                    color = core[q].color; alpha = (core[q].alpha * 0.16f).toInt()
                    strokeWidth = core[q].strokeWidth * 1.25f; if (dark) blendMode = BlendMode.SCREEN
                }
            }
            halo[b * 2].apply { color = amber; alpha = (255 * 0.16f * bloom).toInt(); strokeWidth = d * disc * 2.6f; if (dark) blendMode = BlendMode.SCREEN }
            halo[b * 2 + 1].apply { color = amber; alpha = (255 * 0.06f * bloom).toInt(); strokeWidth = d * disc * 4.4f; if (dark) blendMode = BlendMode.SCREEN }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val r = min(w, h) / 2f
        val warm = c(R.color.primary)
        // Faint light in the air around the beads (haze), strongest at the centre — only on the dark page: in a lit room
        // haze shows no glow, and on the light page it read as a brown stain. Kept faint (10 % at the middle): stronger, it
        // filled the listening ring like a brown disc.
        // The haze is drawn once into a bitmap with triangular (+-1 step) dither on its alpha, so the 8-bit steps of
        // so faint a gradient do not show as rings in a dark room (in our test, flat-band share 92 % -> 25 %); where there
        // is no haze the alpha stays exactly 0 (noise there would lift an OLED's black). Same shape as the old gradient:
        // 10 % (0x1A) out to a tenth of the radius, falling to 0 at the edge.
        glow.shader = null
        glow.color = warm                          // an alpha-only bitmap is drawn in the paint's colour
        haze = if (!dark || r < 1f) null else try { hazeBitmap(r.toInt()) } catch (e: RuntimeException) { null }
        // where an alpha-only bitmap cannot be made (some test renderers), keep the plain gradient
        if (dark && haze == null && r >= 1f) glow.shader = RadialGradient(w / 2f, h / 2f, r,
            intArrayOf(Color.argb(0x1A, Color.red(warm), Color.green(warm), Color.blue(warm)), 0), floatArrayOf(0.1f, 1f), Shader.TileMode.CLAMP)
    }

    /** The haze's alpha (one byte a pixel, so a 1200-pixel circle costs about 1.4 MB), dithered once. */
    private fun hazeBitmap(r: Int): Bitmap {
        val s = 2 * r
        val px = ByteArray(s * s)
        val rnd = java.util.Random(5)
        for (y in 0 until s) for (x in 0 until s) {
            val d = sqrt(((x + 0.5f - r) * (x + 0.5f - r) + (y + 0.5f - r) * (y + 0.5f - r)).toDouble()).toFloat() / r
            val a = ((1f - d) / 0.9f).coerceIn(0f, 1f) * 0x1A
            if (a < 0.5f) continue
            px[y * s + x] = (a + rnd.nextFloat() - rnd.nextFloat() + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return createBitmap(s, s, Bitmap.Config.ALPHA_8).apply { copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(px)) }
    }

    /**
     * Place k of shape [m] at time t: x, y in unit radius and a depth 0 (far) .. 1 (near). Shapes:
     *  IDLE — a turning, slightly tilted sphere; LISTENING — a ring that swells and ripples with the voice level;
     *  THINKING — three arms of a whirl (one turn in about 4 s); SPEAKING — a band that moves like a sound wave, higher at
     *  each spoken word; ICON — the icon, at the focus depth.
     */
    private fun shapeAt(m: Mode, k: Int, t: Float, out: FloatArray) {
        val u = (k + 0.5f) / n
        when (m) {
            Mode.IDLE -> {
                val ct = 0.9394f; val st = 0.3429f                     // lean 0.35 rad toward the viewer
                val x = sphere[k * 3]; val y = sphere[k * 3 + 1]; val z = sphere[k * 3 + 2]
                val x1 = x * ca + z * sa; val z1 = -x * sa + z * ca
                out[0] = x1; out[1] = y * ct - z1 * st; out[2] = ((y * st + z1 * ct) + 1) / 2
            }
            Mode.LISTENING -> {
                // a band of beads 4-5 deep around a ring; two slow low lobes moving opposite ways make it breathe, not jitter
                val a = (2 * PI * u).toFloat() + (ja[k] - 0.5f) * 0.02f + t * 0.35f
                val wobble = 0.03f * (0.3f + level) * (sin(2 * a + t * 1.7f) + 0.6f * sin(3 * a - t * 2.3f + 1.3f))
                val r = 0.6f + 0.2f * level + wobble + (jb[k] - 0.5f) * 0.09f
                out[0] = cos(a) * r; out[1] = sin(a) * r * 0.92f
                out[2] = 0.72f + 0.09f * (sin(a) + 1) + 0.1f * level + (jc[k] - 0.5f) * 0.08f
            }
            Mode.THINKING -> {
                val turn = t * 1.6f                                   // one turn in about 4 s
                if (jc[k] < 0.12f) {                                  // a soft core, like the bright middle of a whirl
                    val rr = 0.14f * sqrt(-2f * kotlin.math.ln(ja[k].coerceAtLeast(1e-3f))) * 0.5f
                    val a = 2 * PI.toFloat() * jb[k] + turn
                    out[0] = cos(a) * rr; out[1] = sin(a) * rr; out[2] = 0.9f
                } else {                                              // three arms, each a loose band of beads
                    val arm = k % 3
                    val rr = sqrt(u) * 0.82f
                    val a = (2 * PI * arm / 3).toFloat() + rr * 5.2f + turn + (ja[k] - 0.5f) * 0.25f
                    val spread = (jb[k] - 0.5f) * (0.04f + 0.1f * rr)
                    out[0] = cos(a) * (rr + spread); out[1] = sin(a) * (rr + spread); out[2] = 0.95f - 0.6f * rr
                }
            }
            Mode.SPEAKING -> {
                // a band of beads that moves like a sound wave: higher with the assistant's voice level (Signals.speak)
                // and at each spoken word (pulse). About a sixth of the beads leave the wave and drift down toward the
                // person (the bottom of the screen), going out of focus as they go.
                val v = (kotlin.math.acos(1f - 2f * u) / PI).toFloat()
                val x = -0.86f + 1.72f * v + (ja[k] - 0.5f) * 0.01f
                val env = sin((PI * v).toFloat())
                val amp = (0.1f + 0.18f * pulse + 0.32f * speak) * env
                val y = amp * sin(x * 9f - t * 7f) * (0.55f + 0.45f * sin(t * 3.1f + x * 2f)) + (jb[k] - 0.5f) * (0.05f + 0.14f * env)
                val depth = 0.6f + 0.3f * (abs(y) / 0.3f).coerceAtMost(1f) + (jc[k] - 0.5f) * 0.1f
                if (jc[k] < FLOW) {
                    val f = flowPhase(k, t)
                    out[0] = x * (1f - 0.55f * f); out[1] = y + f * 0.65f; out[2] = depth - 0.5f * f   // narrows toward the person
                } else {
                    out[0] = x; out[1] = y; out[2] = depth
                }
            }
            Mode.GATHER -> {                                          // the beads come to the finger
                val rr = 0.06f * sqrt(-2f * kotlin.math.ln(ja[k].coerceAtLeast(1e-3f)))
                val a = 2 * PI.toFloat() * jb[k] + t * 0.8f
                out[0] = gx + cos(a) * rr; out[1] = gy + sin(a) * rr; out[2] = FOCUS + (jc[k] - 0.5f) * 0.1f
            }
            Mode.ICON -> {
                val ic = icon
                if (ic == null) { shapeAt(Mode.IDLE, k, t, out); return }
                out[0] = ic[k * 2]; out[1] = ic[k * 2 + 1]; out[2] = iconDepth?.get(k) ?: FOCUS
            }
        }
    }

    /** Where flowing bead k is on its trip from the wave down toward the person, 0..1 (about 2 s a trip, each its own start). */
    private fun flowPhase(k: Int, t: Float): Float { val f = t * 0.5f + ja[k] * 5.3f; return f - kotlin.math.floor(f) }

    /** Every point straight to its place (animations off, or before the first frame). */
    private fun snap() {
        for (i in 0 until n) { shapeAt(mode, slot[i], time, tmp); pos[i * 3] = tmp[0]; pos[i * 3 + 1] = tmp[1]; pos[i * 3 + 2] = tmp[2] }
        vel.fill(0f)
    }

    /** One spring step of h seconds for every point. */
    private fun step(h: Float) {
        for (i in 0 until n) {
            val k = slot[i]
            shapeAt(mode, k, time, tmp)
            if (mode == Mode.SPEAKING && jc[k] < FLOW) {
                val f = flowPhase(k, time)
                if (f < flowPrev[k]) { for (j in 0..2) { pos[i * 3 + j] = tmp[j]; vel[i * 3 + j] = 0f } }
                flowPrev[k] = f
            }
            for (j in 0..2) {
                val q = i * 3 + j
                vel[q] += Spring.accel(pos[q], vel[q], tmp[j]) * h
                pos[q] += vel[q] * h
            }
        }
    }

    private fun tick(t: Float, dt: Float) {
        time = t
        val turn = t * (2 * PI.toFloat() / 16f)                   // one turn in 16 s, linear
        ca = cos(turn); sa = sin(turn)
        val ph = (t / 3.2f) % 2f
        breath = breathCurve.getInterpolation(if (ph < 1f) ph else 2f - ph)
        level += (levelTarget - level) * (1f - exp(-dt / 0.09f))   // smooth the voice level over about 90 ms
        pulse *= exp(-dt / 0.18f)                                   // a word's bump fades in about half a second
        speak += (speakTarget - speak) * (1f - exp(-dt / 0.06f))   // the voice level, smoothed over about 60 ms
        var left = dt
        while (left > 1e-6f) { val h = min(left, 1f / 120f); step(h); left -= h }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(width, height) / 2f * (0.78f + 0.02f * breath)   // breath kept small (Apple: keep oscillation amplitude low)
        haze?.let { canvas.drawBitmap(it, cx - it.width / 2f, cy - it.height / 2f, glow) }
            ?: glow.shader?.let { canvas.drawCircle(cx, cy, min(width, height) / 2f, glow) }
        if (clock == null && !manual) snap()   // still: every point at its place
        cnt.fill(0)
        for (i in 0 until n) {
            val d = pos[i * 3 + 2]
            val b = (d * (bands - 1) + 0.5f).toInt().coerceIn(0, bands - 1)
            val q = b * kinds + kindOf[i]
            val k = cnt[q]
            pts[q][k * 2] = cx + pos[i * 3] * r; pts[q][k * 2 + 1] = cy + pos[i * 3 + 1] * r
            cnt[q] = k + 1
        }
        if (dark) {
            // Reflection on a glossy floor just under the light, as in photos of light installations (the mirror floors of
            // Kusama's rooms): mirrored, squashed by the low view, faint and a little softer.
            val floorY = cy + r * 1.08f
            canvas.save()
            canvas.translate(0f, floorY); canvas.scale(1f, -0.42f); canvas.translate(0f, -floorY)
            for (q in 0 until bands * kinds) if (cnt[q] > 0) canvas.drawPoints(pts[q], 0, cnt[q] * 2, refl[q])
            canvas.restore()
        }
        for (b in 0 until bands) {                                    // far to near
            val hot = b * kinds + 2
            if (cnt[hot] > 0 && halo[b * 2].alpha > 0) {
                canvas.drawPoints(pts[hot], 0, cnt[hot] * 2, halo[b * 2 + 1]); canvas.drawPoints(pts[hot], 0, cnt[hot] * 2, halo[b * 2])
            }
            for (k in 0 until kinds) {
                val q = b * kinds + k
                if (cnt[q] == 0) continue
                canvas.drawPoints(pts[q], 0, cnt[q] * 2, core[q])
                if (dark && hotCore[q].alpha > 0) canvas.drawPoints(pts[q], 0, cnt[q] * 2, hotCore[q])
            }
        }
    }

    private fun go(m: Mode) {
        if (m == mode && m != Mode.ICON) return
        val a = FloatArray(n * 2) { k -> pos[(k / 2) * 3 + k % 2] }
        val b = FloatArray(n * 2)
        for (k in 0 until n) { shapeAt(m, k, time, tmp); b[k * 2] = tmp[0]; b[k * 2 + 1] = tmp[1] }
        slot = Morph.pairIndex(a, b, n)
        mode = m
        invalidate()
    }

    /**
     * What the light holds besides its state, in words for screen readers ("사람 옆얼굴", "자동차", ...), or null.
     * Set while a shape is held and cleared when it is let go; [onShown] tells the owner, which puts it in its description.
     */
    var shown: String? = null
        private set
    var onShown: (() -> Unit)? = null
    private fun shownAs(w: String?) { if (shown != w) { shown = w; onShown?.invoke() } }

    /** Take shape [m] (while an icon is being shown, after it). */
    fun setMode(m: Mode) { if (holding) after = m else go(m) }

    /** The home's speech button: ring while listening, sphere otherwise. */
    fun setListening(on: Boolean) = setMode(if (on) Mode.LISTENING else Mode.IDLE)

    /** Back to the turning sphere. */
    fun reset() = setMode(Mode.IDLE)

    /**
     * Voice level from RecognitionListener.onRmsChanged, in dB. The range is not given in the reference; about -2..10 is
     * what recognisers are commonly seen to send (unverified), so the value is clamped and smoothed.
     */
    fun setLevel(rmsDb: Float) { levelTarget = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f) }

    /** Speaking: a bump at each word (UtteranceProgressListener.onRangeStart, where the engine sends it). */
    fun pulse() { pulse = 1f }

    /**
     * Live signals from [Signals] (2.2): the assistant's voice level lifts the speaking wave. Levels arrive as 0
     * when animations are off (Signals' rule), so nothing then moves with sound.
     */
    fun onSignals(s: Signals.Snapshot) { speakTarget = s.speak.coerceIn(0f, 1f) }

    /**
     * Show a photo the person attached as its own outline in beads: the photo is shrunk to 160
     * pixels, its strongest edges become the beads' places ([Outline]), they stay [hold] ms, then the light goes on. A
     * photo with no clear edges falls back to the attach icon. Nothing leaves the phone.
     */
    fun showPicture(bmp: Bitmap, hold: Long = 1400L) {
        val s = 160f / maxOf(bmp.width, bmp.height)
        val w = maxOf(1, (bmp.width * s).toInt()); val h = maxOf(1, (bmp.height * s).toInt())
        val small = Bitmap.createScaledBitmap(bmp, w, h, true)
        val px = IntArray(w * h); small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bmp) small.recycle()
        val target = Outline.targets(px, w, h, n) ?: run { showIcon(R.drawable.ic_handover, words = "붙인 파일"); return }
        icon = target; iconDepth = null
        hold(Mode.ICON, FLIGHT_MS + hold, null)
        shownAs("붙인 사진의 윤곽")
    }

    /**
     * Show the icon [iconRes]: the points fly into it, it stays [hold] ms, then [then] runs and the light takes the shape
     * asked for meanwhile (or the one it had before). With animations off the icon simply appears for the same time.
     */
    fun showIcon(iconRes: Int, hold: Long = 380L, then: (() -> Unit)? = null, words: String? = null) {
        val target = sampleIcon(iconRes) ?: run { then?.invoke(); return }
        icon = target; iconDepth = null
        hold(Mode.ICON, FLIGHT_MS + hold, then)
        shownAs(words)
    }

    /**
     * The person touched the light (to talk, or to stop it talking): the beads gather at the finger for a moment, then
     * take the shape asked for meanwhile — the touch is answered where it happened.
     */
    fun gather(hold: Long = 260L) = hold(Mode.GATHER, hold, null)

    private fun hold(m: Mode, ms: Long, then: (() -> Unit)?) {
        if (!holding && mode != Mode.ICON && mode != Mode.GATHER) after = mode
        holding = true
        release?.let { removeCallbacks(it) }
        go(m)
        release = Runnable {
            release = null; holding = false
            val next = after; after = null
            shownAs(null)
            then?.invoke()
            if ((mode == Mode.ICON || mode == Mode.GATHER) && next != null) go(next)
        }.also { postDelayed(it, ms) }
    }

    /** Told where a finger came down, 0..1 across and down the view (TalkActivity passes it to Signals.touch). */
    var onTouchDown: ((Float, Float) -> Unit)? = null

    /** Only notes where a finger came down; the view's own touch and click handling (and its accessibility action) is unchanged. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            touchAt(e.x, e.y)
            if (width > 0 && height > 0) onTouchDown?.invoke(e.x / width, e.y / height)
        }
        return super.dispatchTouchEvent(e)
    }

    /** Remember where the light was touched, in the light's own units (so the beads can gather there). */
    internal fun touchAt(xPx: Float, yPx: Float) {
        val r = min(width, height) / 2f * 0.78f
        if (r <= 0f) return
        gx = ((xPx - width / 2f) / r).coerceIn(-1.1f, 1.1f); gy = ((yPx - height / 2f) / r).coerceIn(-1.1f, 1.1f)
    }

    /**
     * Show one of the large object shapes ([Shapes]: a woman's head in profile, a car; measured sources in CREDITS.md) as a bead
     * surface: a sharp outline, hair strands and face lines, the skin lit from the front and above. Stays [hold] ms, then
     * the shape asked for meanwhile.
     */
    fun showShape(kind: Shapes.Kind, hold: Long = 1600L) {
        val (places, depth) = Shapes.beads(kind, n, FOCUS)
        icon = places; iconDepth = depth
        hold(Mode.ICON, FLIGHT_MS + hold, null)
        shownAs(when (kind) { Shapes.Kind.PERSON -> "사람 옆얼굴"; Shapes.Kind.CAR -> "자동차" })
    }

    /**
     * 3.8 (free shapes): show places made elsewhere — a word's emoji or path ([ShapeWords]) — with the same
     * flight, hold and reduce-motion handling as [showIcon]. [places] must hold one x, y pair per point ([points]).
     */
    fun showPlaces(places: FloatArray, depth: FloatArray?, words: String?, hold: Long = 2200L): Boolean {
        if (places.size != n * 2 || (depth != null && depth.size != n)) return false
        icon = places; iconDepth = depth
        hold(Mode.ICON, FLIGHT_MS + hold, null)
        shownAs(words)
        return true
    }

    /** How many points the light has (a shape for [showPlaces] needs this many places). */
    val points: Int get() = n

    /** The home: fly into the job's icon and stay; [done] runs once the points are there (at once with animations off). */
    fun morphTo(iconRes: Int, done: () -> Unit) {
        val target = sampleIcon(iconRes) ?: run { done(); return }
        release?.let { removeCallbacks(it) }; release = null
        icon = target; iconDepth = null; holding = false; after = null
        go(Mode.ICON)
        if (clock == null && !manual) { done(); return }
        postDelayed({ done() }, FLIGHT_MS)
    }

    /**
     * Tests and films: stop the screen clock and move the light by hand, [seconds] at a time (the same springs and shapes,
     * in steps of at most 1/120 s). The test clock then decides every frame, so pictures are the same on every run.
     */
    internal fun advance(seconds: Float) {
        stop(); manual = true
        var left = seconds
        while (left > 1e-6f) { val h = min(left, 1f / 120f); tick(time + h, h); left -= h }
    }

    /**
     * Places for a shape drawn by one of the app's own vector drawables. [fill] is the share of beads that fill the areas
     * the strokes enclose ([Fill]), behind the focus, so the inside glows faint and soft under a crisp edge (large object
     * shapes read as surfaces, not lines). The app's small function icons use fill 0: filled, the document
     * and camera icons stopped being readable (seen in our test pictures), which is the photoreal rule's exception for small
     * icons that must be read. Sets [iconDepth]; returns the x, y places in unit radius (-0.8..0.8).
     */
    private fun sampleIcon(iconRes: Int, fill: Float = 0f): FloatArray? {
        val size = 160
        val d = ContextCompat.getDrawable(context, iconRes)?.mutate() ?: return null
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size); d.setTint(Color.WHITE); d.draw(Canvas(bmp))
        val px = IntArray(size * size); bmp.getPixels(px, 0, size, 0, 0, size, size); bmp.recycle()
        val stroke = BooleanArray(size * size) { (px[it] ushr 24) > 128 }
        val on = stroke.indices.filter { stroke[it] }
        if (on.isEmpty()) return null
        val inside = Fill.interior(stroke, size, size).let { m -> m.indices.filter { m[it] } }
        val out = FloatArray(n * 2)
        val depth = FloatArray(n)
        val rnd = java.util.Random(iconRes.toLong())
        for (i in 0 until n) {
            val inFill = inside.isNotEmpty() && rnd.nextFloat() < fill
            val p = if (inFill) inside[rnd.nextInt(inside.size)] else on[rnd.nextInt(on.size)]
            out[i * 2] = ((p % size + rnd.nextFloat()) / size * 2 - 1) * 0.8f
            out[i * 2 + 1] = ((p / size + rnd.nextFloat()) / size * 2 - 1) * 0.8f
            depth[i] = if (inFill) FOCUS - 0.32f + (rnd.nextFloat() - 0.5f) * 0.12f else FOCUS
        }
        iconDepth = depth
        return out
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); restart() }

    override fun onDetachedFromWindow() {
        stop(); release?.let { removeCallbacks(it) }; release = null; holding = false
        super.onDetachedFromWindow()
    }

    /** Battery: the clock runs only while the light is on screen. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) restart() else stop()
    }

    private fun stop() { clock?.cancel(); clock = null }

    private fun restart() {
        stop()
        if (manual || handClock || !ValueAnimator.areAnimatorsEnabled()) { invalidate(); return }
        val base = time
        clock = TimeAnimator().apply {
            setTimeListener { _, total, dt -> tick(base + total / 1000f, (dt / 1000f).coerceAtMost(0.25f)) }
            start()
        }
    }

    companion object {
        private const val FOCUS = 0.85f        // the depth the "lens" is focused on
        private const val FLIGHT_MS = 420L     // time given to a flight into an icon before moving on
        private const val FLOW = 0.16f         // speaking: the share of beads that drift toward the person
        /** Picture tests: never start the screen clock (the light is still unless the test calls [advance]). */
        internal var handClock = false
    }
}

/**
 * The areas a drawing's strokes enclose (pure, JVM-tested): flood the empty pixels from the picture's border; empty pixels
 * the flood cannot reach are inside.
 */
object Fill {
    fun interior(stroke: BooleanArray, w: Int, h: Int): BooleanArray {
        val outside = BooleanArray(w * h)
        val queue = IntArray(w * h); var head = 0; var tail = 0
        fun push(i: Int) { if (!stroke[i] && !outside[i]) { outside[i] = true; queue[tail++] = i } }
        for (x in 0 until w) { push(x); push((h - 1) * w + x) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
        while (head < tail) {
            val i = queue[head++]; val x = i % w; val y = i / w
            if (x > 0) push(i - 1); if (x < w - 1) push(i + 1); if (y > 0) push(i - w); if (y < h - 1) push(i + w)
        }
        return BooleanArray(w * h) { !stroke[it] && !outside[it] }
    }
}

/**
 * A photo's outline as bead places (pure, JVM-tested). Brightness → a light 3×3 blur (so fine texture does not win) →
 * Sobel edge strength, weighted toward the middle (the thing shown is usually there); the strongest 12 % of edge pixels are
 * kept and [n] places are drawn from them in proportion to strength. The picture is centred and fitted in -0.8..0.8.
 * Returns null when there are too few edges to make a shape.
 */
object Outline {
    fun targets(px: IntArray, w: Int, h: Int, n: Int, seed: Long = 3): FloatArray? {
        if (w < 8 || h < 8) return null
        val lum = FloatArray(w * h) { i -> val c = px[i]; 0.2126f * ((c shr 16) and 255) + 0.7152f * ((c shr 8) and 255) + 0.0722f * (c and 255) }
        val blur = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            var sum = 0f
            for (dy in -1..1) for (dx in -1..1) sum += lum[(y + dy) * w + x + dx]
            blur[y * w + x] = sum / 9f
        }
        val mag = FloatArray(w * h)
        val half = maxOf(w, h) / 2f
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            fun b(xx: Int, yy: Int) = blur[yy * w + xx]
            val gx = -b(x - 1, y - 1) - 2 * b(x - 1, y) - b(x - 1, y + 1) + b(x + 1, y - 1) + 2 * b(x + 1, y) + b(x + 1, y + 1)
            val gy = -b(x - 1, y - 1) - 2 * b(x, y - 1) - b(x + 1, y - 1) + b(x - 1, y + 1) + 2 * b(x, y + 1) + b(x + 1, y + 1)
            val rx = (x - w / 2f) / half; val ry = (y - h / 2f) / half
            mag[y * w + x] = sqrt(gx * gx + gy * gy) * exp(-(rx * rx + ry * ry) / (2 * 0.55f * 0.55f))
        }
        val sorted = mag.copyOf().also { it.sort() }
        val thr = maxOf(sorted[(sorted.size * 0.88f).toInt().coerceAtMost(sorted.size - 1)], 1e-3f)
        val idx = mag.indices.filter { mag[it] >= thr }
        if (idx.size < 40) return null
        val cum = DoubleArray(idx.size); var acc = 0.0
        for (j in idx.indices) { acc += mag[idx[j]]; cum[j] = acc }
        val rnd = java.util.Random(seed)
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            var j = java.util.Arrays.binarySearch(cum, rnd.nextDouble() * acc)
            if (j < 0) j = -j - 1
            val p = idx[j.coerceIn(0, idx.size - 1)]
            out[i * 2] = ((p % w + rnd.nextFloat() - w / 2f) / half) * 0.8f
            out[i * 2 + 1] = ((p / w + rnd.nextFloat() - h / 2f) / half) * 0.8f
        }
        return out
    }
}

/**
 * A damped spring (pure, JVM-tested): acceleration of a unit mass at x with velocity v pulled toward [target].
 * Stepped with semi-implicit Euler (velocity first), which stays stable while ω·h is well below 2 (here h ≤ 1/120 s).
 */
object Spring {
    // Material 3 "Standard" slow spatial spring (damping 0.9, stiffness 300; read from the M3 specs page's token data,
    // m3.material.io/styles/motion/overview/specs, 2026-11-30): the light is a large element, and M3 says "larger elements
    // may use slow". Stiffness taken as ω² for a unit mass (our reading, unverified): ω = √300 ≈ 17.3 rad/s.
    const val OMEGA = 17.3205f         // natural frequency, rad/s
    const val ZETA = 0.9f              // damping ratio (1 would never overshoot)
    fun accel(x: Float, v: Float, target: Float) = OMEGA * OMEGA * (target - x) - 2f * ZETA * OMEGA * v
}

/** Pairing points of two shapes (pure, JVM-tested): Hilbert order first, then cost-lowering pair swaps. */
object Morph {
    fun hilbert(x0: Int, y0: Int, order: Int = 1024): Long {
        var x = x0; var y = y0; var d = 0L; var s = order / 2
        while (s > 0) {
            val rx = if (x and s > 0) 1 else 0; val ry = if (y and s > 0) 1 else 0
            d += s.toLong() * s * ((3 * rx) xor ry)
            if (ry == 0) { if (rx == 1) { x = s - 1 - x; y = s - 1 - y }; val t = x; x = y; y = t }
            s /= 2
        }
        return d
    }

    private fun order(p: FloatArray, n: Int): IntArray {
        val key = LongArray(n) { i ->
            hilbert(((p[i * 2] + 1) / 2 * 1023).toInt().coerceIn(0, 1023), ((p[i * 2 + 1] + 1) / 2 * 1023).toInt().coerceIn(0, 1023))
        }
        return (0 until n).sortedBy { key[it] }.toIntArray()
    }

    fun cost(a: FloatArray, b: FloatArray, n: Int): Double {
        var s = 0.0
        for (i in 0 until n) { val dx = a[i * 2] - b[i * 2]; val dy = a[i * 2 + 1] - b[i * 2 + 1]; s += dx * dx + dy * dy }
        return s
    }

    /**
     * Returns b reordered so that point i of [a] goes to result[i]; coordinates are x, y pairs in -1..1.
     * Hilbert order first (neighbours stay neighbours), then swaps that lower the total squared distance: some between
     * random pairs, most between a point and the owner of a target lying near where that point wants to go (a grid of
     * targets makes such swaps likely to help, so lone far-flying points get fixed).
     */
    fun pair(a: FloatArray, b: FloatArray, n: Int, seed: Long = 7, swaps: Int = 40): FloatArray {
        val t = pairIndex(a, b, n, seed, swaps)
        return FloatArray(n * 2) { k -> b[t[k / 2] * 2 + k % 2] }
    }

    /** Same pairing as [pair], but returns which point of [b] each point of [a] takes (result[i] = index into b). */
    fun pairIndex(a: FloatArray, b: FloatArray, n: Int, seed: Long = 7, swaps: Int = 40): IntArray {
        val oa = order(a, n); val ob = order(b, n)
        val t = IntArray(n)
        for (r in 0 until n) t[oa[r]] = ob[r]
        val owner = IntArray(n); for (i in 0 until n) owner[t[i]] = i
        fun c(i: Int, j: Int): Float { val dx = a[i * 2] - b[j * 2]; val dy = a[i * 2 + 1] - b[j * 2 + 1]; return dx * dx + dy * dy }
        fun trySwap(i: Int, j: Int) {
            if (i == j) return
            if (c(i, t[j]) + c(j, t[i]) < c(i, t[i]) + c(j, t[j])) {
                val k = t[i]; t[i] = t[j]; t[j] = k; owner[t[i]] = i; owner[t[j]] = j
            }
        }
        val rnd = java.util.Random(seed)
        repeat(n * swaps / 2) { trySwap(rnd.nextInt(n), rnd.nextInt(n)) }
        // targets by grid cell
        val g = 16
        fun cell(x: Float, y: Float) = (((x + 1) / 2 * g).toInt().coerceIn(0, g - 1)) * g + ((y + 1) / 2 * g).toInt().coerceIn(0, g - 1)
        val cells = Array(g * g) { mutableListOf<Int>() }
        for (j in 0 until n) cells[cell(b[j * 2], b[j * 2 + 1])].add(j)
        repeat(n * swaps) {
            val i = rnd.nextInt(n)
            val cx = ((a[i * 2] + 1) / 2 * g).toInt().coerceIn(0, g - 1) + rnd.nextInt(3) - 1
            val cy = ((a[i * 2 + 1] + 1) / 2 * g).toInt().coerceIn(0, g - 1) + rnd.nextInt(3) - 1
            if (cx in 0 until g && cy in 0 until g) {
                val list = cells[cx * g + cy]
                if (list.isNotEmpty()) trySwap(i, owner[list[rnd.nextInt(list.size)]])
            }
        }
        return t
    }
}
