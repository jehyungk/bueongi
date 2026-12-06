package local.underline.phoneai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The launcher icon is the owl the light forms (icon/make_owl_icon.py). Android's own drawable code
 * loads the three layers here, so a broken layer fails the build, not the home screen. With ICON_DIR set it also saves
 * what Android draws (full 108 dp layers, the masked icon, and the one-colour layer) for a look by eye.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class AppIconTest {
    @Test fun owlIconHasAllThreeLayers() {
        val c = RuntimeEnvironment.getApplication()
        for (id in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round)) {
            val d = c.getDrawable(id)
            assertTrue("$id is adaptive", d is AdaptiveIconDrawable)
            d as AdaptiveIconDrawable
            assertNotNull("background", d.background)
            assertNotNull("foreground", d.foreground)
            assertNotNull("monochrome (themed icons)", d.monochrome)
        }
        val d = c.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val n = 432
        fun draw(layer: android.graphics.drawable.Drawable?, bg: Int = Color.TRANSPARENT): Bitmap {
            val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); b.eraseColor(bg)
            checkNotNull(layer).apply { setBounds(0, 0, n, n); draw(Canvas(b)) }
            return b
        }
        val fg = draw(d.foreground)
        // The owl's light is in the middle and the outer 18 dp of each side stays dark (kept for masks and motion).
        val mid = fg.getPixel(n / 2, (n * 0.62).toInt())
        val corner = fg.getPixel(n / 20, n / 20)
        assertTrue("light in the middle of the owl", Color.alpha(mid) > 0 || Color.alpha(fg.getPixel(n / 2, n / 2)) > 0)
        assertTrue("nothing in the corner", Color.alpha(corner) < 8)
        val dir = System.getenv("ICON_DIR") ?: return
        File(dir).mkdirs()
        fun save(b: Bitmap, name: String) = File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        save(draw(d.background), "background.png")
        save(fg, "foreground.png")
        save(draw(d.monochrome, Color.rgb(0x1D, 0x3B, 0x5C)), "monochrome.png")
        val all = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, n, n); d.draw(Canvas(all))
        save(all, "icon_masked.png")
    }
}
