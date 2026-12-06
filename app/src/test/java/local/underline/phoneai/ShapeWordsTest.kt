package local.underline.phoneai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 3.8 free shapes: a word → emoji or path → the light's
 * points. Robolectric native graphics draws the emoji with its own Noto Color Emoji font (the phone uses its own font,
 * so the pictures differ there; not checked on the Fold7). Pictures for a look by eye are written only when
 * SHAPES_DIR is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ShapeWordsTest {
    private val n = 900
    /** The design's list of shape words, plus two more. */
    private val subjects = listOf("고양이", "비행기", "하트", "우산", "음식", "집", "얼굴", "별", "지도핀", "물음표", "강아지", "로켓")

    /**
     * The talk screen first cuts the nickname off ([Owl.wake]), so "부엉이 모양 보여 줘" reaches the shape words as
     * "모양 보여 줘". [Owl.nameIsShape] puts the owl back; a call followed by another shape or another job stays as it was.
     */
    @Test fun owlNameIsTheShapeAskedFor() {
        fun handled(raw: String): String? = Owl.wake(raw)?.let { rest -> if (Owl.nameIsShape(rest)) "${Owl.NAME} $rest" else rest }
        for (raw in listOf("부엉이 모양 보여 줘", "부엉이 모양으로 바뀌어 봐", "부엉아, 부엉이 모양 보여 줘", "부엉이 로 바뀌어 봐", "부엉아 모양 보여 줘")) {
            val text = checkNotNull(handled(raw)) { raw }
            assertEquals(raw, Owl.NAME, ShapeWords.asked(text))
            assertEquals(raw, ShapeWords.OWL, ShapeWords.pathFor(checkNotNull(ShapeWords.asked(text))))
        }
        assertEquals("부엉이", ShapeWords.asked("부엉이로 바뀌어 봐"))   // no space: not a call at all, the shape words read it directly
        assertNull(Owl.wake("부엉이로 바뀌어 봐"))
        assertEquals("하트 모양 보여 줘", handled("부엉아, 하트 모양 보여 줘"))
        assertEquals("길 찾아 줘", handled("부엉아, 길 찾아 줘"))
        assertEquals("다른 길로 바꿔 줘", handled("부엉아 다른 길로 바꿔 줘"))
        assertEquals("", handled("부엉아"))
        assertFalse(Owl.nameIsShape(""))
    }

    @Test fun everySubjectGivesNPointsInsideItsGlyph() {
        for (w in subjects) {
            val emoji = checkNotNull(ShapeWords.emojiFor(w)) { "no emoji for $w" }
            val px = checkNotNull(Glyph.render(emoji)) { "font has no picture for $w $emoji" }
            val mask = BooleanArray(px.size) { (px[it] ushr 24) > 110 }
            val p = checkNotNull(Glyph.places(px, Glyph.SIZE, Glyph.SIZE, n)) { "no places for $w" }
            assertEquals(w, n * 2, p.xy.size); assertEquals(w, n, p.depth.size)
            for (k in 0 until n) {
                assertTrue("$w point $k outside the glyph", mask[p.src[k]])
                assertTrue("$w point $k off the light", p.xy[k * 2] in -0.81f..0.81f && p.xy[k * 2 + 1] in -0.81f..0.81f)
            }
            val sharp = p.depth.count { it == Glyph.FOCUS }
            // the edge share moved from 0.6 to Glyph.EDGE (0.8): the check follows the constant
            assertTrue("$w edge share $sharp", sharp in ((Glyph.EDGE - 0.1f) * n).toInt()..((Glyph.EDGE + 0.1f) * n).toInt())
            // the shape fills the light: its widest side reaches near ±0.8
            val span = maxOf((0 until n).maxOf { p.xy[it * 2] } - (0 until n).minOf { p.xy[it * 2] }, (0 until n).maxOf { p.xy[it * 2 + 1] } - (0 until n).minOf { p.xy[it * 2 + 1] })
            assertTrue("$w span $span", span > 1.45f)
        }
    }

    @Test fun differentWordsGiveDifferentShapes() {
        val a = checkNotNull(ShapeWords.places(ShapeWords.Pick("고양이"), n)); val b = checkNotNull(ShapeWords.places(ShapeWords.Pick("하트"), n))
        assertTrue(Morph.cost(a.xy, b.xy, n) > 0.01)
    }

    @Test fun tagIsParsedAndStripped() {
        val reply = "고양이는 귀가 뾰족해요. ⟦shape:고양이|🐱⟧"
        assertEquals("고양이는 귀가 뾰족해요. ", ShapeWords.Tag.strip(reply))
        assertEquals(ShapeWords.Pick("고양이", emoji = "🐱"), ShapeWords.Tag.parse(reply))
        // while streaming: a started tag is hidden at once, and shown again only if it turns out not to be one
        assertEquals("귀여워요 ", ShapeWords.Tag.strip("귀여워요 ⟦"))
        assertEquals("귀여워요 ", ShapeWords.Tag.strip("귀여워요 ⟦sha"))
        assertEquals("귀여워요 ", ShapeWords.Tag.strip("귀여워요 ⟦shape:고양"))
        assertEquals("귀여워요 ⟦다른 괄호", ShapeWords.Tag.strip("귀여워요 ⟦다른 괄호"))
        // the last good tag wins; a bad emoji falls back to the table; unknown words with nothing drawable give null
        assertEquals("🐶", ShapeWords.Tag.parse("⟦shape:고양이|🐱⟧ ⟦shape:강아지|🐶⟧")?.emoji)
        assertEquals(ShapeWords.Pick("하트"), ShapeWords.Tag.parse("⟦shape:하트|<b>⟧"))
        assertNull(ShapeWords.Tag.parse("⟦shape:낙타|abc⟧"))
        assertNull(ShapeWords.Tag.parse("⟦shape:|🐱⟧"))
        assertNull(ShapeWords.Tag.parse("그냥 대답이에요."))
        // a path tag is kept only when the path passes
        assertEquals("M10 10 L90 10 L50 90 Z", ShapeWords.Tag.parse("⟦shape:삼각형|path:M10 10 L90 10 L50 90 Z⟧")?.path)
        assertNull(ShapeWords.Tag.parse("⟦shape:삼각형|path:M10 10 <script>⟧"))
    }

    @Test fun emojiCheckRefusesFlagsAndLetters() {
        assertTrue(ShapeWords.isEmoji("🐱")); assertTrue(ShapeWords.isEmoji("❤️")); assertTrue(ShapeWords.isEmoji("👍🏽"))
        assertTrue(ShapeWords.isEmoji("👩‍🚀"))
        for (bad in listOf("🇰🇷", "🇺🇸", "abc", "猫", "1", "", "🐱".repeat(9), "🐱a")) assertFalse(bad, ShapeWords.isEmoji(bad))
    }

    @Test fun askedFindsTheWord() {
        assertEquals("고양이", ShapeWords.asked("고양이 모양 보여 줘"))
        assertEquals("고양이", ShapeWords.asked("고양이 모양으로 바뀌어 봐요"))
        assertEquals("하트", ShapeWords.asked("하트로 바뀌어 봐"))
        assertEquals("별", ShapeWords.asked("별로 변해 줘"))
        assertEquals("낙타", ShapeWords.asked("낙타 모양 보여 줘"))          // not in the table: Claude may draw it
        assertNull(ShapeWords.asked("다른 길로 바꿔 줘"))                    // a way request stays a way request
        assertNull(ShapeWords.asked("오늘 날씨 어때?"))
        assertEquals("🐢", ShapeWords.emojiFor("거북이"))                   // a word ending in 이 keeps it
        assertEquals("🐱", ShapeWords.emojiFor("고양이로"))
    }

    @Test fun svgCheckRefusesJunk() {
        val bad = listOf(
            "", "   ", "<script>alert(1)</script>", "javascript:alert(1)", "M0 0 L10 10 A5 5 0 0 1 20 20", "url(#a)",
            "L10 10", "M0 0 L", "M0 0 L10", "M1e999 0 L1 1", "M0 0 L10 10 Z 5", "M0 0 X10 10", "M0 0 L10 10 onload=x",
            "M 0 0 " + "L 1 1 ".repeat(300), "M NaN 0 L 1 1", "M0,0 L99999,0 L0,1Z",
        )
        for (d in bad) assertFalse("accepted: ${d.take(40)}", SvgPath.valid(d))
        val heart = "M50 88 C20 65 5 45 5 30 C5 15 18 5 30 5 C40 5 47 12 50 20 C53 12 60 5 70 5 C82 5 95 15 95 30 C95 45 80 65 50 88 Z"
        assertTrue(SvgPath.valid(heart))
        assertTrue(SvgPath.valid("m10 10 l80 0 l-40 80 z"))
        assertTrue(SvgPath.valid("M10,10 H90 V90 H10 Z M30 30 Q50 10 70 30 T90 30"))
        val m = checkNotNull(SvgPath.mask(heart))
        val p = checkNotNull(ShapeWords.places(ShapeWords.Pick("하트모양", path = heart), n) { null })
        for (k in 0 until n) assertTrue(m[p.src[k]])
        // filled: the middle of the heart is inside
        assertTrue(m[(SvgPath.SIZE / 2) * SvgPath.SIZE + SvgPath.SIZE / 2])
    }

    @Test fun unknownWordKeepsTheOrb() {
        assertNull(ShapeWords.places(ShapeWords.Pick("낙타"), n))
        assertNull(ShapeWords.places(ShapeWords.Pick("고양이"), n) { null })   // this phone's font has no picture for it
    }

    @Test fun orbTakesOnlyWholeShapes() {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val orb = ParticleOrb(a)
        assertFalse(orb.showPlaces(FloatArray(10), null, "x"))
        val p = checkNotNull(ShapeWords.places(ShapeWords.Pick("별"), orb.points))
        assertTrue(orb.showPlaces(p.xy, p.depth, "별 모양"))
        assertEquals("별 모양", orb.shown)
    }

    /** Ten words and one path drawn by the light, dark page, for judging the look by eye. */
    @Test @Config(qualifiers = "ko-rKR-w411dp-h900dp-night-xxhdpi") fun shapePictures() {
        val dir = System.getenv("SHAPES_DIR") ?: return
        ParticleOrb.handClock = true
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val orb = ParticleOrb(a)
        val size = (a.resources.displayMetrics.density * 300).toInt()
        orb.measure(View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY))
        orb.layout(0, 0, size, size)
        orb.advance(0f)
        fun idle(ms: Long) { var left = ms; while (left > 0) { val d = minOf(10L, left); orb.advance(d / 1000f); org.robolectric.shadows.ShadowLooper.idleMainLooper(d, java.util.concurrent.TimeUnit.MILLISECONDS); left -= d } }
        fun shoot(name: String) {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(a.getColor(R.color.bg)); orb.draw(Canvas(bmp))
            File(dir).mkdirs(); File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val names = mapOf("고양이" to "cat", "비행기" to "airplane", "하트" to "heart", "우산" to "umbrella", "음식" to "food", "집" to "house",
            "얼굴" to "face", "별" to "star", "지도핀" to "pin", "물음표" to "question")
        idle(600)
        for ((w, file) in names) {
            val p = checkNotNull(ShapeWords.places(ShapeWords.Pick(w), orb.points))
            orb.showPlaces(p.xy, p.depth, "$w 모양", hold = 10_000); idle(900); shoot("%02d-%s".format(names.keys.indexOf(w) + 1, file))
        }
        val camel = "M10 80 L14 50 C16 40 22 36 28 38 C32 24 40 22 44 34 C48 26 56 24 60 36 C66 34 70 30 74 22 C76 16 84 14 88 20 L92 26 L86 30 C82 40 80 50 80 80 L74 80 L72 56 L40 58 L36 80 L30 80 L28 58 L18 60 L16 80 Z"
        val p = checkNotNull(ShapeWords.places(ShapeWords.Pick("낙타", path = camel), orb.points))
        orb.showPlaces(p.xy, p.depth, "낙타 모양", hold = 10_000); idle(900); shoot("11-camel-path")
    }
}
