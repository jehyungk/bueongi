package local.underline.phoneai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The 3.8 word shapes drawn with several looks (share of points on the edges, how far the inside sits
 * behind the focus), so they can be judged side by side by their silhouettes alone (Thorpe, Fize, Marlot 1996: a
 * picture is told apart "in under 150 ms", by its overall form). Runs only when
 * LOOK_DIR is set; same set-up as ShapeWordsTest.shapePictures (dark page, 300 dp, 0.9 s after the shape was asked).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ShapeLookTest {
    /** The map-pin words use our teardrop outline (a hole in the middle), not the round pushpin emoji. */
    @Test fun pinWordsUseTheDrawnTeardrop() {
        for (w in listOf("지도핀", "핀", "위치", "지도핀 모양으로")) org.junit.Assert.assertEquals(w, ShapeWords.PIN, ShapeWords.pathFor(w))
        org.junit.Assert.assertTrue(SvgPath.valid(ShapeWords.PIN))
        val mask = checkNotNull(SvgPath.mask(ShapeWords.PIN))
        val s = SvgPath.SIZE
        // the hole: the centre of the round part is empty, the ring around it is filled, the tip at the bottom is filled
        org.junit.Assert.assertFalse(mask[(s * 38 / 100) * s + s / 2])
        org.junit.Assert.assertTrue(mask[(s * 15 / 100) * s + s / 2])
        org.junit.Assert.assertTrue(mask[(s * 88 / 100) * s + s / 2])
        val p = checkNotNull(ShapeWords.places(ShapeWords.Pick("지도핀"), 900))
        org.junit.Assert.assertEquals(1800, p.xy.size)
        // a path Claude sends itself still wins
        val own = "M10 10 L90 10 L90 90 L10 90 Z"
        org.junit.Assert.assertNotNull(ShapeWords.places(ShapeWords.Pick("지도핀", path = own), 900))
    }

    /** The app's own animal is drawn by us - eyes and beak are holes, pupils filled again (even-odd). */
    @Test fun owlIsOurDrawing() {
        for (w in listOf("부엉이", "수리부엉이", "올빼미", "부엉이 모양으로")) org.junit.Assert.assertEquals(w, ShapeWords.OWL, ShapeWords.pathFor(w))
        org.junit.Assert.assertTrue(SvgPath.valid(ShapeWords.OWL))
        org.junit.Assert.assertEquals("부엉이", ShapeWords.asked("부엉이 모양 보여 줘"))
        val m = checkNotNull(SvgPath.mask(ShapeWords.OWL))
        val n = SvgPath.SIZE
        fun at(x: Float, y: Float): Boolean {   // the 0..100 box is fitted into the mask with a margin; find it from the mask
            var x0 = n; var y0 = n; var x1 = -1; var y1 = -1
            for (j in 0 until n) for (i in 0 until n) if (m[j * n + i]) { x0 = minOf(x0, i); x1 = maxOf(x1, i); y0 = minOf(y0, j); y1 = maxOf(y1, j) }
            val i = (x0 + (x - 16.75f) / (83.1f - 16.75f) * (x1 - x0)).toInt(); val j = (y0 + (y - 2f) / (97f - 2f) * (y1 - y0)).toInt()
            return m[j * n + i]
        }
        org.junit.Assert.assertTrue("body", at(50f, 70f))
        org.junit.Assert.assertFalse("left eye ring", at(39f, 29.5f))
        org.junit.Assert.assertTrue("left pupil", at(39f, 35f))
        org.junit.Assert.assertFalse("right eye ring", at(61f, 29.5f))
        org.junit.Assert.assertFalse("beak", at(50f, 46f))
        org.junit.Assert.assertTrue("ear tuft", at(73f, 13f))
        org.junit.Assert.assertNotNull(ShapeWords.places(ShapeWords.Pick("부엉이"), 900))
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-night-xxhdpi") fun looks() {
        val dir = System.getenv("LOOK_DIR") ?: return
        ParticleOrb.handClock = true
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val orb = ParticleOrb(a)
        val size = (a.resources.displayMetrics.density * 300).toInt()
        orb.measure(View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY))
        orb.layout(0, 0, size, size)
        orb.advance(0f)
        fun idle(ms: Long) { var left = ms; while (left > 0) { val d = minOf(10L, left); orb.advance(d / 1000f); org.robolectric.shadows.ShadowLooper.idleMainLooper(d, java.util.concurrent.TimeUnit.MILLISECONDS); left -= d } }
        fun shoot(f: File) {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(a.getColor(R.color.bg)); orb.draw(Canvas(bmp))
            f.parentFile?.mkdirs(); f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val words = listOf("고양이", "비행기", "하트", "우산", "음식", "집", "얼굴", "별", "지도핀", "물음표", "부엉이")
        val camel = "M10 80 L14 50 C16 40 22 36 28 38 C32 24 40 22 44 34 C48 26 56 24 60 36 C66 34 70 30 74 22 C76 16 84 14 88 20 L92 26 L86 30 C82 40 80 50 80 80 L74 80 L72 56 L40 58 L36 80 L30 80 L28 58 L18 60 L16 80 Z"
        val looks = (System.getenv("LOOKS") ?: "0.6:0.32,0.7:0.42,0.75:0.48,0.7:0.32").split(",").map { it.split(":").let { (e, b) -> e.toFloat() to b.toFloat() } }
        idle(600)
        for ((edge, back) in looks) {
            val tag = "e%02d-b%02d".format((edge * 100).toInt(), (back * 100).toInt())
            fun show(pick: ShapeWords.Pick, name: String) {
                val emoji = pick.emoji ?: ShapeWords.emojiFor(pick.word)
                val path = pick.path ?: ShapeWords.pathFor(pick.word)
                val p = if (path != null) SvgPath.mask(path)?.let { m -> Glyph.placesFromMask(m, null, SvgPath.SIZE, SvgPath.SIZE, orb.points, edgeShare = edge, fillBack = back) }
                    else Glyph.render(emoji!!)?.let { px -> Glyph.places(px, Glyph.SIZE, Glyph.SIZE, orb.points, edgeShare = edge, fillBack = back) }
                checkNotNull(p) { name }
                orb.showPlaces(p.xy, p.depth, name, hold = 10_000); idle(900); shoot(File(dir, "$tag/$name.png"))
            }
            words.forEachIndexed { i, w -> show(ShapeWords.Pick(w), "%02d".format(i + 1)) }
            show(ShapeWords.Pick("낙타", path = camel), "camel")
        }
    }
}
