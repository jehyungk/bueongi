package local.underline.phoneai

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.pow
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws each screen to a PNG at the Fold7's two widths, light and dark, so a person can look at them.
 * Robolectric native graphics; not a real phone — fonts, theme and system bars differ.
 * The phone is set to Korean (ko-rKR), so Korean text wraps by words as it does on a phone set to Korean.
 * Run: SCREENS_DIR=<folder> gradle testDebugUnitTest --tests '*ScreensTest*' (pictures are written only when SCREENS_DIR is set).
 *
 * Korean font in the pictures: Robolectric's own fonts would draw Hangul with Noto Sans CJK, which our pictures do not
 * use. So every text view is drawn with NanumGothic from
 * NANUM_DIR (default ~/.local/share/fonts/nanumgothic); if it is missing the test stops instead of falling back.
 * On the phone the app keeps the phone's own font (Android "Themes": font settings "should carry into apps").
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ScreensTest {
    /** The light's clock never runs inside Robolectric's loops; tests that need motion move it by hand (advance). */
    @org.junit.Before fun handClock() { ParticleOrb.handClock = true }

    private val nanum: Pair<Typeface, Typeface>? by lazy {
        val dir = System.getenv("NANUM_DIR") ?: (System.getProperty("user.home") + "/.local/share/fonts/nanumgothic")
        val reg = File(dir, "NanumGothic-Regular.ttf")
        val bold = File(dir, "NanumGothic-Bold.ttf")
        check(reg.isFile && bold.isFile) { "NanumGothic not found in $dir: run `bash visuals/pet25d/tools/setup_fonts.sh` or set NANUM_DIR" }
        Typeface.createFromFile(reg) to Typeface.createFromFile(bold)
    }

    private fun useNanum(v: View) {
        val (reg, bold) = nanum ?: return
        if (v is TextView) {
            val t = v.typeface
            v.typeface = if (t != null && (t.isBold || t.weight >= 600)) bold else reg
            // Android works line spacing out from the font in use, so set the intended line height again (Ui.lead).
            (v.getTag(R.id.lead_px) as? Int)?.let { v.setLineHeight(it) }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) useNanum(v.getChildAt(i))
    }

    private fun shot(c: Class<out Activity>, name: String) {
        val dir = System.getenv("SCREENS_DIR") ?: return
        val a = Robolectric.buildActivity(c).setup().get()
        // Let arrival motions finish (1.2 home) before drawing.
        org.robolectric.shadows.ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
        val v: View = a.window.decorView
        val w = v.resources.displayMetrics.widthPixels
        val h = v.resources.displayMetrics.heightPixels
        useNanum(v)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.bg))
        v.draw(Canvas(bmp))
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // 3.3: the old one-job screens were removed; the talk screen is the app.
    private val all = listOf(TalkActivity::class.java to "voice")

    /**
     * The launcher icon drawn the way launchers do: background and foreground layers (108dp each) cut by a mask —
     * a rounded square like One UI's ("square backgrounds with smooth rounded corners") and a circle — plus the monochrome
     * layer tinted as a themed icon. Pictures at 4x (432px for 108dp).
     */
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-xxxhdpi") fun appIcon() {
        val dir = System.getenv("SCREENS_DIR") ?: return
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        val icon = a.getDrawable(R.mipmap.ic_launcher) as android.graphics.drawable.AdaptiveIconDrawable
        val size = 432
        fun layer(d: android.graphics.drawable.Drawable?, c: Canvas) { d?.setBounds(0, 0, size, size); d?.draw(c) }
        fun save(name: String, mask: android.graphics.Path, mono: Boolean) {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.clipPath(mask)
            if (mono) {
                c.drawColor(0xFFF6DFC3.toInt())
                val m = icon.monochrome?.mutate()
                m?.setTint(0xFF6B4C39.toInt())
                layer(m, c)
            } else {
                layer(icon.background, c)
                layer(icon.foreground, c)
            }
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // The visible part is the inner 72dp of the 108dp layers (18dp each side is for effects): 288px of 432.
        val inset = 72f
        val rounded = android.graphics.Path().apply { addRoundRect(inset, inset, size - inset, size - inset, 288 * 0.3f, 288 * 0.3f, android.graphics.Path.Direction.CW) }
        val circle = android.graphics.Path().apply { addCircle(size / 2f, size / 2f, 144f, android.graphics.Path.Direction.CW) }
        save("icon-rounded", rounded, false)
        save("icon-circle", circle, false)
        save("icon-themed", rounded, true)
    }

    /** 1.3: the light after it has flown into a job's icon (now on the talk screen) (what the person sees before the screen opens). */
    private fun homeMorph(name: String, icon: Int) {
        val dir = System.getenv("SCREENS_DIR") ?: return
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
        val v: View = a.window.decorView
        val w = v.resources.displayMetrics.widthPixels
        val h = v.resources.displayMetrics.heightPixels
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        fun find(x: View): ParticleOrb? = if (x is ParticleOrb) x else if (x is ViewGroup) (0 until x.childCount).firstNotNullOfOrNull { find(x.getChildAt(it)) } else null
        val orb = checkNotNull(find(v))
        orb.advance(0.5f)
        orb.morphTo(icon) {}
        orb.advance(0.6f)
        org.robolectric.shadows.ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS)
        useNanum(v)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.bg))
        v.draw(Canvas(bmp))
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    /**
     * 1.4: the talk screen's light in each state, after the springs have moved the points there — at rest,
     * listening to a voice at about 6 dB, thinking, speaking right after a word, and holding an attachment's icon.
     */
    private fun talkStates(prefix: String) {
        val dir = System.getenv("SCREENS_DIR") ?: return
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
        val v: View = a.window.decorView
        val w = v.resources.displayMetrics.widthPixels
        val h = v.resources.displayMetrics.heightPixels
        fun find(x: View): ParticleOrb? = if (x is ParticleOrb) x else if (x is ViewGroup) (0 until x.childCount).firstNotNullOfOrNull { find(x.getChildAt(it)) } else null
        fun shoot(name: String) {
            useNanum(v)
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(a.getColor(R.color.bg))
            v.draw(Canvas(bmp))
            File(dir).mkdirs()
            File(dir, "$prefix-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val orb = checkNotNull(find(v))
        orb.advance(0f)                                     // stop the screen clock: the test moves the light by hand
        // light and posted work (an icon let go after its hold) move together, 10 ms at a time
        fun idle(ms: Long) { var left = ms; while (left > 0) { val d = minOf(10L, left); orb.advance(d / 1000f); org.robolectric.shadows.ShadowLooper.idleMainLooper(d, java.util.concurrent.TimeUnit.MILLISECONDS); left -= d } }
        orb.setMode(ParticleOrb.Mode.IDLE); idle(800); shoot("idle")
        orb.setMode(ParticleOrb.Mode.LISTENING); repeat(8) { orb.setLevel(6f); idle(100) }; shoot("listening")
        orb.setMode(ParticleOrb.Mode.THINKING); idle(800); shoot("thinking")
        orb.setMode(ParticleOrb.Mode.SPEAKING); orb.onSignals(Signals.Snapshot(phase = Signals.Phase.SPEAKING, speak = 0.5f))
        idle(1400); orb.pulse(); idle(90); shoot("speaking")
        orb.onSignals(Signals.Snapshot())
        orb.showIcon(R.drawable.ic_handover, hold = 10_000); idle(800); shoot("attach")
        val cat = File("../../../visuals/pet25d/out/goi.png").takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
        if (cat != null) { orb.showPicture(cat, hold = 10_000); idle(800); shoot("picture") }
        // The person bust drawn by us from the measured profile works (Shapes.PERSON).
        orb.showShape(Shapes.Kind.PERSON, hold = 10_000); idle(800); shoot("person")
        orb.showShape(Shapes.Kind.CAR, hold = 10_000); idle(800); shoot("car")
        // Mid-flight: the ask icon is let go after 420 ms; 140 ms later the points are on their way to the ring (not settled).
        orb.setMode(ParticleOrb.Mode.LISTENING); orb.showIcon(R.drawable.ic_ask, hold = 0); idle(560); shoot("flight")
    }
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-night-xxhdpi") fun talkStatesDark() = talkStates("folded-dark-talk2")
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-xxhdpi") fun talkStatesLight() = talkStates("folded-talk2")

    /**
     * 1.4: a film of the talk screen's light through one conversation turn, drawn frame by frame from the app's own code
     * at 30 frames a second (dark page, 2/3 size): rest → listening to a voice → the ask icon and thinking → speaking with
     * a lift at each word → a touch → a picture's outline → a person's head in profile → a car → rest. The voice level and the word times are made up for the film (not a real voice).
     * Runs only when FILM_DIR is set; ffmpeg joins the frames.
     */
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-night-xxhdpi") fun talkFilm() {
        val dir = System.getenv("FILM_DIR") ?: return
        val a = Robolectric.buildActivity(TalkActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
        val v: View = a.window.decorView
        val w = v.resources.displayMetrics.widthPixels
        val h = v.resources.displayMetrics.heightPixels
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        useNanum(v)
        fun find(x: View): ParticleOrb? = if (x is ParticleOrb) x else if (x is ViewGroup) (0 until x.childCount).firstNotNullOfOrNull { find(x.getChildAt(it)) } else null
        val orb = checkNotNull(find(v))
        orb.advance(0f)                                     // stop the screen clock: each frame moves the light by exactly 1/30 s
        val k = 2f / 3f
        val fw = ((w * k).toInt() / 2) * 2; val fh = ((h * k).toInt() / 2) * 2
        val bmp = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp).apply { scale(k, k) }
        File(dir).mkdirs()
        var frame = 0
        var ms = 0L
        fun next() {
            val target = (frame + 1) * 1000L / 30
            orb.advance((target - ms) / 1000f)
            org.robolectric.shadows.ShadowLooper.idleMainLooper(target - ms, java.util.concurrent.TimeUnit.MILLISECONDS)
            ms = target
            bmp.eraseColor(a.getColor(R.color.bg)); v.draw(c)
            File(dir, "f%04d.jpg".format(frame)).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            frame++
        }
        fun run(seconds: Float, each: (Float) -> Unit = {}) { val n = (seconds * 30).toInt(); for (i in 0 until n) { each(i / 30f); next() } }
        orb.setMode(ParticleOrb.Mode.IDLE); orb.advance(1f)
        run(1.6f)
        orb.setMode(ParticleOrb.Mode.LISTENING)
        run(3.2f) { t ->
            // made-up voice: about 4 syllables a second, a short pause, then a softer phrase end
            val syll = kotlin.math.max(0.0, kotlin.math.sin(2 * Math.PI * 4.2 * t)).pow(0.6)
            val phrase = if (t in 1.5f..1.9f || t > 2.9f) 0.0 else 0.6 + 0.4 * kotlin.math.sin(2 * Math.PI * 0.45 * t)
            orb.setLevel((-2 + 11 * syll * phrase).toFloat())
        }
        orb.setLevel(-2f)
        orb.setMode(ParticleOrb.Mode.THINKING); orb.showIcon(R.drawable.ic_ask)
        run(2.6f)
        orb.setMode(ParticleOrb.Mode.SPEAKING)
        var word = 0.15f
        // made-up voice level for the assistant (as Signals.speak would carry it): syllables about 4 a second
        run(3.6f) { t ->
            if (t >= word) { orb.pulse(); word += 0.3f + 0.07f * kotlin.math.sin(t * 7f) }
            val lv = (kotlin.math.max(0.0, kotlin.math.sin(2 * Math.PI * 4.0 * t)).pow(0.7) * (0.5 + 0.3 * kotlin.math.sin(2 * Math.PI * 0.6 * t))).toFloat()
            orb.onSignals(Signals.Snapshot(phase = Signals.Phase.SPEAKING, speak = lv))
        }
        orb.onSignals(Signals.Snapshot())
        // The person touches the light below and to the right of its middle to stop it and speak: the beads come to the
        // finger, then form the listening ring (as TalkActivity does on a tap).
        orb.touchAt(orb.width * 0.62f, orb.height * 0.58f); orb.gather(); orb.setMode(ParticleOrb.Mode.LISTENING)
        run(2.2f) { t -> orb.setLevel(if (t > 0.8f) (-2 + 8 * kotlin.math.max(0.0, kotlin.math.sin(2 * Math.PI * 3.8 * t))).toFloat() else -2f) }
        orb.setLevel(-2f)
        // The person attaches a picture (our own cat drawing, when the file is there): the beads draw its outline, then rest.
        val cat = File("../../../visuals/pet25d/out/goi.png").takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
        orb.setMode(ParticleOrb.Mode.IDLE)
        if (cat != null) { orb.showPicture(cat, hold = 1600L); run(2.6f) }
        // The light turns into a person's head in profile (drawn by us from measured museum drawings), then rests.
        orb.showShape(Shapes.Kind.PERSON, hold = 2000L); run(3.0f)
        // ... and into a plain car seen from the side (proportions averaged from crash-test photos), then rests.
        orb.showShape(Shapes.Kind.CAR, hold = 2000L); run(3.0f)
        run(1.8f)
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-xxhdpi") fun homeMorphTranslate() = homeMorph("folded-home-morph-translate", R.drawable.ic_translate)
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-night-xxhdpi") fun homeMorphCamera() = homeMorph("folded-dark-home-morph-camera", R.drawable.ic_camera)


    // Fold7 cover screen about 411dp wide (compact), inner screen about 884dp (≥ 600dp): sizes 확인 안 됨 against Samsung's spec page.
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-xxhdpi") fun folded() = all.forEach { (c, n) -> shot(c, "folded-$n") }
    @Test @Config(qualifiers = "ko-rKR-w884dp-h1000dp-xhdpi") fun unfolded() = all.forEach { (c, n) -> shot(c, "unfolded-$n") }
    // Samsung's window size table puts Z Fold devices in Medium (600 ≤ width < 840): the two panes must also fit there.
    @Test @Config(qualifiers = "ko-rKR-w700dp-h900dp-xhdpi") fun unfoldedMedium() = all.forEach { (c, n) -> shot(c, "medium-$n") }
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-night-xxhdpi") fun foldedDark() = all.forEach { (c, n) -> shot(c, "folded-dark-$n") }
    @Test @Config(qualifiers = "ko-rKR-w884dp-h1000dp-night-xhdpi") fun unfoldedDark() = all.forEach { (c, n) -> shot(c, "unfolded-dark-$n") }
}
