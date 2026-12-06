package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The particle light's pairing (1.3): a true reordering of the target points that lowers the moving cost. */
class MorphTest {
    private fun ring(n: Int, r: Float, cx: Float = 0f) = FloatArray(n * 2) { k ->
        val a = (k / 2) * 2.0 * Math.PI / n
        if (k % 2 == 0) (cx + r * Math.cos(a)).toFloat() else (r * Math.sin(a)).toFloat()
    }

    @Test fun pairingIsAReorderingAndLowersTheCost() {
        val n = 400
        val a = ring(n, 0.8f)
        val rnd = java.util.Random(3)
        val b = FloatArray(n * 2) { rnd.nextFloat() * 1.6f - 0.8f }   // scattered target points
        val p = Morph.pair(a, b, n)
        // same points, other order
        val key = { arr: FloatArray -> (0 until n).map { arr[it * 2] to arr[it * 2 + 1] }.sortedWith(compareBy({ it.first }, { it.second })) }
        assertEquals(key(b), key(p))
        // cheaper than pairing in the order given
        assertTrue(Morph.cost(a, p, n) < Morph.cost(a, b, n) * 0.5)
    }

    @Test fun nearbyShapesStayNearby() {
        val n = 300
        val a = ring(n, 0.6f)
        val b = ring(n, 0.6f, cx = 0.05f)   // the same ring moved a little
        val p = Morph.pair(a, b, n)
        // every point moves only about as far as the ring moved
        for (i in 0 until n) {
            val dx = a[i * 2] - p[i * 2]; val dy = a[i * 2 + 1] - p[i * 2 + 1]
            assertTrue("point $i moved too far", dx * dx + dy * dy < 0.2f * 0.2f)
        }
    }

    @Test fun pairIndexIsAPermutationThatMatchesPair() {
        val n = 300
        val rnd = java.util.Random(5)
        val a = FloatArray(n * 2) { rnd.nextFloat() * 2 - 1 }
        val b = FloatArray(n * 2) { rnd.nextFloat() * 2 - 1 }
        val idx = Morph.pairIndex(a, b, n)
        assertEquals("every place taken exactly once", (0 until n).toSet(), idx.toSet())
        val p = Morph.pair(a, b, n)
        for (i in 0 until n) { assertEquals(b[idx[i] * 2], p[i * 2], 0f); assertEquals(b[idx[i] * 2 + 1], p[i * 2 + 1], 0f) }
    }

    /** The spring's promise in the class comment: within 2 % by the 420 ms flight, overshoot under 0.2 %, at 60 and 120 Hz. */
    @Test fun springSettlesInTheFlightTimeWithoutVisibleBounce() {
        for (hz in listOf(60, 120)) {
            val h = 1f / hz
            var x = 0f; var v = 0f; var t = 0f; var top = 0f; var lastOut = 0f
            while (t < 2f) {
                v += Spring.accel(x, v, 1f) * h; x += v * h; t += h
                top = maxOf(top, x)
                if (kotlin.math.abs(1f - x) > 0.02f) lastOut = t
            }
            assertTrue("settled at ${lastOut}s ($hz Hz)", lastOut + h <= 0.42f)
            assertTrue("overshoot ${(top - 1) * 100}% ($hz Hz)", top - 1f < 0.002f)
            assertEquals("comes to rest at the place", 1f, x, 1e-4f)
        }
    }

    /** A photo's outline: a light square on a dark ground gives places on the square's edge, inside -0.8..0.8. */
    @Test fun outlineOfASquareLiesOnItsEdge() {
        val w = 64; val h = 64
        val px = IntArray(w * h) { i -> val x = i % w; val y = i / w; if (x in 20..43 && y in 20..43) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val t = checkNotNull(Outline.targets(px, w, h, 400))
        val half = 32f
        for (i in 0 until 400) {
            val x = t[i * 2] / 0.8f * half + w / 2f; val y = t[i * 2 + 1] / 0.8f * half + h / 2f   // back to pixels
            val toEdge = minOf(kotlin.math.abs(x - 20f), kotlin.math.abs(x - 44f), kotlin.math.abs(y - 20f), kotlin.math.abs(y - 44f))
            assertTrue("place $i at ($x, $y) is ${toEdge}px from the edge", toEdge <= 3.5f)
            assertTrue(kotlin.math.abs(t[i * 2]) <= 0.81f && kotlin.math.abs(t[i * 2 + 1]) <= 0.81f)
        }
        assertEquals("a flat picture has no outline", null, Outline.targets(IntArray(w * h) { 0xFF808080.toInt() }, w, h, 400))
    }

    /** Fill: the inside of a drawn square ring is found, the outside and the ring itself are not. */
    @Test fun fillFindsTheInsideOfARing() {
        val w = 40; val h = 40
        val stroke = BooleanArray(w * h) { i -> val x = i % w; val y = i / w
            (x in 10..29 && y in 10..29) && (x <= 11 || x >= 28 || y <= 11 || y >= 28) }
        val inside = Fill.interior(stroke, w, h)
        assertTrue("centre is inside", inside[20 * w + 20])
        assertTrue("just inside the ring is inside", inside[12 * w + 12])
        assertTrue("outside is not inside", !inside[5 * w + 5])
        assertTrue("the ring itself is not inside", !inside[10 * w + 15])
        assertEquals("inside pixels = 16 x 16", 256, inside.count { it })
        assertEquals("an open line encloses nothing", 0, Fill.interior(BooleanArray(w * h) { it / w == 20 }, w, h).count { it })
    }

    /** The person: the measured face line bounds the figure, the hair area is above and behind, the light falls on the
     *  front of the face more than under the jaw, and the beads fit in the light's circle. */
    @Test fun personHeadKeepsTheMeasuredFace() {
        val f = Shapes.person
        val sil = Shapes.silhouette(f)
        assertTrue("cheek inside", Shapes.inside(sil, -0.3f, 0.3f))
        assertTrue("behind the lips inside", Shapes.inside(sil, -0.2f, 0.62f))
        assertTrue("air before the nose tip", !Shapes.inside(sil, 0.33f, 0.374f))
        assertTrue("air before the throat", !Shapes.inside(sil, -0.30f, 1.20f))
        val o = f.outline
        val front = (0..f.faceEnd).filter { o[it * 2 + 1] in -0.7f..1.1f }.maxBy { o[it * 2] }
        assertEquals("nose tip is the front-most face point", 0.252f, o[front * 2], 1e-6f)
        assertTrue("top of the head is hair", Shapes.inside(f.hair, -1.2f, -0.7f))
        assertTrue("cheek is not hair", !Shapes.inside(f.hair, -0.4f, 0.3f))
        val r = Shapes.reliefFor(Shapes.Kind.PERSON)
        fun at(x: Float, y: Float): Float {
            val px = ((x - r.x0) / r.size * r.g).toInt(); val py = ((y - r.y0) / r.size * r.g).toInt()
            return r.light[py * r.g + px]
        }
        assertTrue("forehead brighter than under the jaw", at(-0.15f, -0.3f) > at(-0.45f, 1.15f) + 0.2f)
        val (places, depth) = Shapes.beads(Shapes.Kind.PERSON, 900, 0.85f)
        assertEquals(1800, places.size); assertEquals(900, depth.size)
        assertTrue(places.all { kotlin.math.abs(it) <= 0.81f })
        assertTrue(depth.all { it in 0f..1f })
        val again = Shapes.beads(Shapes.Kind.PERSON, 900, 0.85f)
        assertTrue("same seed, same beads", places.contentEquals(again.first))
    }

    /** The car: averaged proportions (length 1, wheelbase 0.62, tyre 0.147, height 0.345), wheels under the arches, glass
     *  left to its frame, and the beads fit in the light's circle. */
    @Test fun carKeepsTheMeasuredProportions() {
        val f = Shapes.car
        val sil = Shapes.silhouette(f)
        var x0 = 9f; var x1 = -9f; var top = 9f
        for (i in 0 until sil.size / 2) { x0 = minOf(x0, sil[i * 2]); x1 = maxOf(x1, sil[i * 2]); top = minOf(top, sil[i * 2 + 1]) }
        assertEquals("length", 1.0f, x1 - x0, 0.01f)
        assertEquals("height", 0.345f, -top, 0.01f)
        assertTrue("door is body", Shapes.inside(sil, 0.55f, -0.15f))
        assertTrue("air above the bonnet", !Shapes.inside(sil, 0.85f, -0.26f))
        assertTrue("arch is open above the front tyre's bottom", !Shapes.inside(sil, 0.82f, -0.02f))
        assertTrue("side glass is bare", Shapes.inside(f.hair, 0.40f, -0.29f))
        val (places, depth) = Shapes.beads(Shapes.Kind.CAR, 900, 0.85f)
        assertEquals(1800, places.size); assertEquals(900, depth.size)
        assertTrue(places.all { kotlin.math.abs(it) <= 0.81f })
        assertTrue(depth.all { it in 0f..1f })
    }

    /** Motion principle "no impossible folds": with the pairing, the beads' straight paths from one shape to the
     *  next cross each other far less than with a random pairing, so the light does not seem to fold through itself. */
    @Test fun pairedPathsCrossFarLessThanRandomOnes() {
        val n = 200
        val a = ring(n, 0.8f)
        val (b, _) = Shapes.beads(Shapes.Kind.PERSON, n, 0.85f, seed = 3)
        fun crossings(idx: IntArray): Int {
            fun ccw(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float) = (cy - ay) * (bx - ax) > (by - ay) * (cx - ax)
            var c = 0
            for (i in 0 until n) for (j in i + 1 until n) {
                val p1x = a[i * 2]; val p1y = a[i * 2 + 1]; val q1x = b[idx[i] * 2]; val q1y = b[idx[i] * 2 + 1]
                val p2x = a[j * 2]; val p2y = a[j * 2 + 1]; val q2x = b[idx[j] * 2]; val q2y = b[idx[j] * 2 + 1]
                if (ccw(p1x, p1y, p2x, p2y, q2x, q2y) != ccw(q1x, q1y, p2x, p2y, q2x, q2y) &&
                    ccw(p1x, p1y, q1x, q1y, p2x, p2y) != ccw(p1x, p1y, q1x, q1y, q2x, q2y)) c++
            }
            return c
        }
        val paired = crossings(Morph.pairIndex(a, b, n))
        val shuffled = (0 until n).shuffled(java.util.Random(5)).toIntArray()
        val random = crossings(shuffled)
        println("crossings paired=$paired random=$random")
        assertTrue("paired $paired vs random $random", paired * 3 < random)
    }
}
