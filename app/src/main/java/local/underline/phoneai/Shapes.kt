package local.underline.phoneai

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Large object shapes for the light, drawn by us from proportions measured on public sources (CREDITS.md): a face in
 * profile instead of an icon, with the beads covering the surface. Pure Kotlin, tested on the JVM.
 *
 * The person is a woman's head and neck in profile, facing right, measured on a grid from Pierre-Jean David d'Angers,
 * "Head of a Woman in Profile (George Sand)", 1833, Cleveland Museum of Art 2000.40 (CC0): face line, jaw, throat, hair
 * outline and the hair drawn back into a bun. Two values are averaged with other works because that drawing's head is a
 * little tilted or its nose is strong: the ear (with Meissonier's "Bust of a Man in Profile", Cleveland 1992.344.m) and
 * how far the nose stands out (with the Mulready, Romney and Desboutin profiles in the Art Institute of Chicago). Units:
 * the face height (nose root to chin bottom) is 1, origin at the nose root, x forward, y down. Credits in
 * CREDITS.md; the works are not copied, only these few dozen measured points.
 *
 * Beads: a sharp outline strung along the face line and the hair, strands of hair combed back to the bun (as the drawing's
 * strokes run), the eye, brow, nostril, lips, ear and jaw corner, and the skin as a lit surface — more beads where light
 * from the front and above falls on the form, fewer and softer (out of focus) in the shade under the jaw, the way the
 * drawing shades it; the neck fades out at the bottom like the drawing does. The car ([car]) uses the same surface code.
 */
object Shapes {
    enum class Kind { PERSON, CAR }

    /** A figure: outline, areas left to their lines (hair, glass, wheels), strands, feature lines, relief and light. */
    class Figure(
        val outline: FloatArray,          // chain of (x, y): open and closed by a straight bottom cut, or smoothly closed
        val faceEnd: Int,                 // outline points 0..faceEnd are strung twice as densely (-1: none)
        val hair: FloatArray,             // closed polygon with no surface beads (person: the hair; car: the side glass)
        val strands: List<FloatArray>,    // strung lines, open chains (hair strands; window frame, door cuts)
        val features: List<Pair<FloatArray, Float>>,   // feature lines and their bead weight per length
        val bumps: List<FloatArray>,      // relief: (x, y, sigma, amplitude)
        val shade: List<FloatArray>,      // places the light hardly reaches (folds, sockets): (x, y, sigma, how much darker)
        val fadeFrom: Float, val fadeTo: Float,         // beads thin out between these heights (y)
        val moreBare: List<FloatArray> = emptyList(),   // more polygons with no surface beads (car: the wheels)
        val bands: List<FloatArray> = emptyList(),      // horizontal light bands (y, sigma, amount), like a car's shoulder line
        val light: FloatArray = floatArrayOf(0.50f, -0.45f, 0.74f),   // light from the front (+x), above (-y), the viewer (+z)
        val shares: FloatArray = floatArrayOf(0.22f, 0.24f, 0.12f),   // bead shares: outline, strands, features (rest: surface)
        val closed: Boolean = false,      // outline is a smooth closed curve (no bottom cut)
    )

    private fun pts(vararg v: Float) = v

    val person: Figure by lazy {
        val outline = pts(
            -0.86f, 1.95f,   // cut at the bottom of the neck, front
            -0.86f, 1.78f, -0.82f, 1.62f,                     // top of the breastbone
            -0.749f, 1.478f, -0.668f, 1.397f, -0.587f, 1.275f, -0.547f, 1.194f,   // front of the neck (measured)
            -0.516f, 1.113f,                                  // throat
            -0.466f, 1.073f, -0.385f, 1.053f, -0.263f, 1.057f, -0.142f, 1.043f,   // under the jaw
            -0.02f, 1.0f,                                     // chin bottom
            0.061f, 0.870f,                                   // chin front
            0.030f, 0.779f,                                   // under the lower lip
            0.091f, 0.688f,                                   // lower lip
            0.051f, 0.638f,                                   // between the lips
            0.117f, 0.603f,                                   // upper lip
            0.10f, 0.455f,                                    // under the nose
            0.19f, 0.441f, 0.232f, 0.425f,                    // nose underside
            0.252f, 0.374f,                                   // nose tip (0.30 in the drawing, 0.85 x: averaged with three works)
            0.227f, 0.324f, 0.19f, 0.26f, 0.13f, 0.18f, 0.06f, 0.10f,     // bridge of the nose
            0f, 0f,                                           // nose root
            -0.010f, -0.061f,                                 // brow
            -0.030f, -0.182f, -0.081f, -0.344f,               // forehead
            -0.154f, -0.579f,                                 // hairline   (index 30: end of the face line)
            -0.20f, -0.66f, -0.385f, -0.779f, -0.547f, -0.810f, -0.749f, -0.840f, -0.951f, -0.881f,   // hair over the top
            -1.073f, -0.951f, -1.215f, -1.032f, -1.397f, -1.032f, -1.559f, -0.982f, -1.741f, -0.840f,
            -1.95f, -0.70f, -2.08f, -0.40f, -2.10f, -0.05f, -2.00f, 0.25f,                         // the bun
            -1.86f, 0.48f, -1.76f, 0.68f, -1.59f, 0.80f, -1.39f, 0.88f,                              // hair at the nape
            -1.36f, 0.96f, -1.40f, 1.10f, -1.48f, 1.28f, -1.62f, 1.45f,   // back of the neck, about 0.9 deep like the front
            -1.85f, 1.62f, -2.05f, 1.80f,                                 // slope to the shoulder
            -2.12f, 1.95f,   // cut, back
        )
        // hair area: the outline above, pushed out a little, then the lower edge of the hair forward over the ear
        val hairOuter = pts(-0.12f, -0.62f, -0.18f, -0.72f, -0.38f, -0.84f, -0.55f, -0.87f, -0.75f, -0.90f, -0.95f, -0.94f,
            -1.07f, -1.01f, -1.21f, -1.10f, -1.40f, -1.10f, -1.59f, -1.05f, -1.80f, -0.90f, -2.02f, -0.74f, -2.16f, -0.42f,
            -2.18f, -0.04f, -2.08f, 0.28f, -1.93f, 0.53f, -1.82f, 0.74f, -1.62f, 0.87f, -1.39f, 0.95f)
        val hairInner = pts(-1.30f, 0.84f, -1.22f, 0.66f, -1.17f, 0.42f, -1.14f, 0.14f, -1.06f, -0.02f, -0.94f, -0.07f,
            -0.78f, -0.10f, -0.60f, -0.20f, -0.42f, -0.36f, -0.27f, -0.50f, -0.16f, -0.57f)
        val hair = hairOuter + hairInner
        // strands along the drawing's strokes: from the hairline back over the head and the ear into the bun
        val strands = arrayListOf(
            pts(-0.22f, -0.63f, -0.50f, -0.76f, -0.85f, -0.82f, -1.15f, -0.93f, -1.45f, -0.97f, -1.72f, -0.84f, -1.92f, -0.62f, -2.02f, -0.35f),
            pts(-0.22f, -0.57f, -0.48f, -0.64f, -0.80f, -0.66f, -1.10f, -0.72f, -1.40f, -0.76f, -1.66f, -0.66f, -1.84f, -0.45f, -1.92f, -0.20f),
            pts(-0.25f, -0.50f, -0.48f, -0.48f, -0.78f, -0.45f, -1.08f, -0.48f, -1.36f, -0.52f, -1.60f, -0.44f, -1.76f, -0.25f, -1.82f, -0.02f),
            pts(-0.33f, -0.41f, -0.55f, -0.30f, -0.80f, -0.24f, -1.06f, -0.24f, -1.30f, -0.26f, -1.52f, -0.18f, -1.66f, 0.0f, -1.72f, 0.20f),
            pts(-0.45f, -0.33f, -0.66f, -0.17f, -0.88f, -0.07f, -1.06f, -0.03f, -1.18f, 0.10f, -1.30f, 0.28f, -1.48f, 0.40f, -1.62f, 0.42f),
        )
        // the bun: a coil, tall like the drawing's chignon (about 0.4 wide, 1.1 high)
        val coil = ArrayList<Float>()
        var a = 0.0
        while (a < 3.5 * Math.PI) {
            val rx = 0.04 + 0.045 * a / Math.PI
            coil += (-1.92 + rx * kotlin.math.cos(a)).toFloat(); coil += (-0.05 + rx * 2.6 * kotlin.math.sin(a)).toFloat()
            a += 0.12
        }
        strands += coil.toFloatArray()
        val features = listOf(
            pts(-0.24f, 0.08f, -0.19f, 0.045f, -0.12f, 0.035f, -0.07f, 0.055f, -0.055f, 0.085f) to 1.5f,   // upper eyelid
            pts(-0.065f, 0.11f, -0.14f, 0.12f, -0.23f, 0.09f) to 0.9f,                           // lower eyelid
            pts(-0.03f, -0.035f, -0.12f, -0.07f, -0.24f, -0.065f, -0.33f, -0.02f) to 1.3f,       // brow
            pts(0.20f, 0.442f, 0.15f, 0.415f, 0.13f, 0.37f, 0.16f, 0.335f) to 1.5f,              // wing of the nose
            pts(0.051f, 0.638f, -0.01f, 0.648f, -0.075f, 0.635f) to 1.5f,                        // line between the lips
            pts(-0.90f, 0.06f, -0.96f, 0.0f, -1.04f, 0.0f, -1.10f, 0.07f, -1.12f, 0.20f, -1.09f, 0.34f,
                -1.04f, 0.45f, -0.98f, 0.50f, -0.93f, 0.47f, -0.91f, 0.40f) to 1.1f,             // rim of the ear
            pts(-0.95f, 0.10f, -1.02f, 0.11f, -1.05f, 0.20f, -1.03f, 0.30f, -0.98f, 0.36f) to 0.8f, // inside the ear
            pts(-0.90f, 0.22f, -0.88f, 0.28f, -0.90f, 0.33f) to 0.8f,                            // the flap before the ear
            pts(-0.86f, 0.55f, -0.88f, 0.74f, -0.80f, 0.88f, -0.62f, 1.00f) to 0.55f,           // corner of the jaw
        )
        val bumps = listOf(
            pts(-0.15f, 0.05f, 0.08f, -0.25f),    // eye socket
            pts(-0.40f, 0.28f, 0.14f, 0.15f),     // cheekbone
            pts(-0.45f, 0.62f, 0.14f, -0.08f),    // below the cheekbone
            pts(0.12f, 0.25f, 0.07f, 0.15f),      // ridge of the nose
            pts(0.03f, 0.64f, 0.05f, 0.08f),      // lips
            pts(-0.03f, 0.88f, 0.08f, 0.10f),     // chin
            pts(-0.80f, 0.70f, 0.10f, 0.10f),     // jaw corner
            pts(-1.00f, 0.25f, 0.12f, 0.10f),     // ear
            pts(-0.45f, 1.15f, 0.15f, -0.25f),    // shade under the jaw
        )
        val shade = listOf(
            pts(-0.14f, 0.07f, 0.07f, 0.8f),      // eye socket, so the eye reads
            pts(0.08f, 0.47f, 0.04f, 0.6f),       // under the nose
            pts(-0.07f, 0.64f, 0.04f, 0.5f),      // corner of the mouth
            pts(0.00f, 0.78f, 0.04f, 0.4f),       // under the lower lip
            pts(-0.45f, 1.12f, 0.15f, 0.7f),      // under the jaw (the drawing's darkest skin)
            pts(-1.13f, 0.30f, 0.06f, 0.5f),      // behind the ear
            pts(-1.00f, 0.25f, 0.05f, 0.4f),      // inside the ear
        )
        Figure(outline, 30, hair, strands, features, bumps, shade, fadeFrom = 1.45f, fadeTo = 1.85f)
    }

    /** Points of a circle (closed: the first point repeated at the end), or of an arc from angle [a0] to [a1] in degrees
     *  (0 = forward, 90 = up; y grows downward). */
    private fun arc(cx: Float, cy: Float, r: Float, a0: Double = 0.0, a1: Double = 360.0, steps: Int = 28): FloatArray {
        val out = FloatArray((steps + 1) * 2)
        for (i in 0..steps) {
            val a = Math.toRadians(a0 + (a1 - a0) * i / steps)
            out[i * 2] = cx + r * kotlin.math.cos(a).toFloat(); out[i * 2 + 1] = cy - r * kotlin.math.sin(a).toFloat()
        }
        return out
    }

    /**
     * A plain car seen from the side, front to the right, drawn by us from proportions measured on seven Euro NCAP side
     * photos (Renault Clio 2025, SEAT Ibiza 2022, Mercedes-Benz CLA 2025, Tesla Model S 2022, Mercedes-Benz EQS 2021,
     * Hyundai INSTER 2025, Škoda Peaq 2026) and corrected for the photos' close-range perspective with the maker's flat
     * rescue drawing on the Peaq page (wheelbase 0.680 → 0.62 of the length, overhangs 0.154 / 0.166 → 0.18 / 0.20, tyre
     * 0.154 → 0.147, height 0.349 → 0.345, window line 0.70 of the height). No maker's shape or badge is copied: the curves
     * are generic, only these averaged proportions come from the photos (sources in CREDITS.md).
     * Units: the car's length is 1, x from the rear bumper (0) to the front (1), y down from the ground (0).
     */
    val car: Figure by lazy {
        val r = 0.0735f                  // tyre radius (diameter 0.147)
        val rx = 0.20f; val fx = 0.82f; val wy = -r   // rear and front wheel centres (wheelbase 0.62)
        val ra = 0.092f                  // wheel arch opening
        val outline = pts(0.985f, -0.065f, 0.95f, -0.058f) +
            arc(fx, wy, ra, -8.0, 188.0, 12) +                                    // front wheel arch
            pts(0.715f, -0.052f, 0.69f, -0.046f, 0.50f, -0.044f, 0.33f, -0.046f, 0.305f, -0.052f) +   // sill
            arc(rx, wy, ra, -8.0, 188.0, 12) +                                    // rear wheel arch
            pts(0.09f, -0.058f, 0.03f, -0.066f, 0.012f, -0.08f,                   // rear bumper
                0.002f, -0.12f, 0.004f, -0.17f, 0.014f, -0.205f, 0.03f, -0.235f, 0.05f, -0.252f,   // tail
                0.10f, -0.29f, 0.17f, -0.325f,                                    // rear window up to the roof
                0.25f, -0.338f, 0.36f, -0.345f, 0.46f, -0.343f, 0.53f, -0.335f,   // roof (height 0.345)
                0.61f, -0.29f, 0.69f, -0.248f,                                    // windscreen
                0.78f, -0.232f, 0.88f, -0.215f, 0.95f, -0.200f, 0.985f, -0.185f,  // bonnet
                0.998f, -0.16f, 1.0f, -0.12f, 0.995f, -0.085f)                    // nose
        val glass = pts(0.672f, -0.246f, 0.538f, -0.322f, 0.45f, -0.331f, 0.33f, -0.333f, 0.215f, -0.318f, 0.125f, -0.254f,
            0.30f, -0.246f, 0.50f, -0.245f)
        val strands = listOf(
            glass + pts(0.672f, -0.246f),                                         // window frame
            pts(0.448f, -0.331f, 0.455f, -0.246f),                                // middle pillar
            pts(0.672f, -0.246f, 0.68f, -0.16f, 0.705f, -0.055f),                 // front door, front edge
            pts(0.455f, -0.244f, 0.458f, -0.05f),                                 // between the doors
            pts(0.215f, -0.25f, 0.235f, -0.18f, 0.29f, -0.12f),                   // rear door, rear edge
            pts(0.955f, -0.196f, 0.70f, -0.205f, 0.40f, -0.212f, 0.12f, -0.222f, 0.035f, -0.228f),   // shoulder line
        )
        val features = ArrayList<Pair<FloatArray, Float>>()
        for (cx in floatArrayOf(rx, fx)) {
            features += arc(cx, wy, r) to 1.6f                                    // tyre
            features += arc(cx, wy, r * 0.66f) to 1.2f                            // rim
            features += arc(cx, wy, r * 0.12f, steps = 10) to 1.0f                // hub
            for (k in 0 until 5) {                                                // five spokes
                val a = Math.toRadians(90.0 + k * 72.0)
                val c = kotlin.math.cos(a).toFloat(); val sn = kotlin.math.sin(a).toFloat()
                features += pts(cx + c * r * 0.14f, wy - sn * r * 0.14f, cx + c * r * 0.64f, wy - sn * r * 0.64f) to 1.0f
            }
        }
        features += pts(0.995f, -0.172f, 0.975f, -0.184f, 0.93f, -0.192f) to 2.0f            // headlamp
        features += pts(0.010f, -0.212f, 0.03f, -0.226f, 0.075f, -0.232f) to 2.0f            // tail lamp
        features += pts(0.66f, -0.248f, 0.64f, -0.262f, 0.62f, -0.258f, 0.63f, -0.246f) to 1.0f   // door mirror
        features += pts(0.63f, -0.256f, 0.585f, -0.31f) to 0.6f                              // light on the glass
        features += pts(0.40f, -0.252f, 0.35f, -0.322f) to 0.6f
        Figure(outline, -1, glass, strands, features, bumps = emptyList(), shade = emptyList(), fadeFrom = 10f, fadeTo = 11f,
            moreBare = listOf(arc(rx, wy, r), arc(fx, wy, r)),
            bands = listOf(floatArrayOf(-0.205f, 0.010f, 0.30f), floatArrayOf(-0.06f, 0.035f, -0.25f)),  // shoulder light, darker sill
            light = floatArrayOf(0.25f, -0.45f, 0.86f), shares = floatArrayOf(0.24f, 0.15f, 0.18f), closed = true)
    }

    /** Catmull-Rom curve through the points (x, y pairs), [per] samples per segment; closed joins the end to the start. */
    fun smooth(pts: FloatArray, closed: Boolean, per: Int = 10): FloatArray {
        val n = pts.size / 2
        val out = ArrayList<Float>()
        val segs = if (closed) n else n - 1
        fun px(i: Int) = pts[(((i % n) + n) % n) * 2]
        fun py(i: Int) = pts[(((i % n) + n) % n) * 2 + 1]
        for (s in 0 until segs) {
            val i0 = if (closed || s > 0) s - 1 else 0
            val i3 = if (closed || s + 2 < n) s + 2 else n - 1
            for (k in 0 until per) {
                val t = k / per.toFloat(); val t2 = t * t; val t3 = t2 * t
                fun cr(a: Float, b: Float, c: Float, d: Float) =
                    0.5f * ((2 * b) + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
                out += cr(px(i0), px(s), px(s + 1), px(i3)); out += cr(py(i0), py(s), py(s + 1), py(i3))
            }
        }
        if (!closed) { out += px(n - 1); out += py(n - 1) }
        return out.toFloatArray()
    }

    /** Even-odd test of (x, y) against a closed polygon of (x, y) pairs. */
    fun inside(poly: FloatArray, x: Float, y: Float): Boolean {
        val m = poly.size / 2
        var c = false; var j = m - 1
        for (i in 0 until m) {
            val xi = poly[i * 2]; val yi = poly[i * 2 + 1]; val xj = poly[j * 2]; val yj = poly[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
            j = i
        }
        return c
    }

    /** The smoothed outline as a closed polygon (the open chain plus the straight bottom cut). */
    fun silhouette(f: Figure): FloatArray = smooth(f.outline, closed = f.closed)

    /** Places along a polyline, evenly by length: [count] (x, y) pairs, each moved up to [jitter] across the line. */
    private fun along(line: FloatArray, count: Int, jitter: Float, rnd: java.util.Random, out: MutableList<Float>) {
        if (count <= 0) return
        val m = line.size / 2
        val acc = FloatArray(m)
        for (i in 1 until m) acc[i] = acc[i - 1] + hypot(line[i * 2] - line[i * 2 - 2], line[i * 2 + 1] - line[i * 2 - 1])
        val total = acc[m - 1]
        for (c in 0 until count) {
            val s = (c + rnd.nextFloat()) / count * total
            var i = java.util.Arrays.binarySearch(acc, s); if (i < 0) i = -i - 2
            i = i.coerceIn(0, m - 2)
            val seg = (acc[i + 1] - acc[i]).coerceAtLeast(1e-6f); val t = (s - acc[i]) / seg
            val ax = line[i * 2]; val ay = line[i * 2 + 1]; val bx = line[i * 2 + 2]; val by = line[i * 2 + 3]
            val nx = -(by - ay) / seg; val ny = (bx - ax) / seg
            val j = (rnd.nextFloat() * 2 - 1) * jitter
            out += ax + (bx - ax) * t + nx * j; out += ay + (by - ay) * t + ny * j
        }
    }

    private fun length(line: FloatArray): Float {
        var s = 0f
        for (i in 1 until line.size / 2) s += hypot(line[i * 2] - line[i * 2 - 2], line[i * 2 + 1] - line[i * 2 - 1])
        return s
    }

    /** Light on the skin, 0..1: a dome over the figure (higher away from its edge) plus the relief bumps, lit from the
     *  front, above and the viewer's side. Computed on a [g]×[g] grid over the box (x0, y0, size). */
    class Relief(val g: Int, val x0: Float, val y0: Float, val size: Float, val inside: BooleanArray, val hair: BooleanArray, val light: FloatArray)

    fun relief(f: Figure, g: Int = 200): Relief {
        val sil = silhouette(f)
        var bx0 = Float.MAX_VALUE; var by0 = Float.MAX_VALUE; var bx1 = -Float.MAX_VALUE; var by1 = -Float.MAX_VALUE
        for (i in 0 until sil.size / 2) { bx0 = min(bx0, sil[i * 2]); bx1 = max(bx1, sil[i * 2]); by0 = min(by0, sil[i * 2 + 1]); by1 = max(by1, sil[i * 2 + 1]) }
        val size = max(bx1 - bx0, by1 - by0) * 1.04f
        val x0 = (bx0 + bx1) / 2 - size / 2; val y0 = (by0 + by1) / 2 - size / 2
        val inside = BooleanArray(g * g); val hair = BooleanArray(g * g)
        for (py in 0 until g) for (px in 0 until g) {
            val x = x0 + (px + 0.5f) / g * size; val y = y0 + (py + 0.5f) / g * size
            if (inside(sil, x, y)) { inside[py * g + px] = true; hair[py * g + px] = inside(f.hair, x, y) || f.moreBare.any { inside(it, x, y) } }
        }
        // distance to the edge (two-pass chamfer), then a dome sqrt(d / dmax)
        val big = 1e9f
        val d = FloatArray(g * g) { if (inside[it]) big else 0f }
        for (y in 0 until g) for (x in 0 until g) { val i = y * g + x; if (!inside[i]) continue
            var v = d[i]
            if (x > 0) v = min(v, d[i - 1] + 1); if (y > 0) v = min(v, d[i - g] + 1)
            if (x > 0 && y > 0) v = min(v, d[i - g - 1] + 1.414f); if (x < g - 1 && y > 0) v = min(v, d[i - g + 1] + 1.414f)
            d[i] = v }
        for (y in g - 1 downTo 0) for (x in g - 1 downTo 0) { val i = y * g + x; if (!inside[i]) continue
            var v = d[i]
            if (x < g - 1) v = min(v, d[i + 1] + 1); if (y < g - 1) v = min(v, d[i + g] + 1)
            if (x < g - 1 && y < g - 1) v = min(v, d[i + g + 1] + 1.414f); if (x > 0 && y < g - 1) v = min(v, d[i + g - 1] + 1.414f)
            d[i] = v }
        var dmax = 1f; for (i in d.indices) if (inside[i]) dmax = max(dmax, d[i])
        val h = FloatArray(g * g)
        for (py in 0 until g) for (px in 0 until g) {
            val i = py * g + px; if (!inside[i]) continue
            val x = x0 + (px + 0.5f) / g * size; val y = y0 + (py + 0.5f) / g * size
            var v = sqrt(d[i] / dmax)
            for (b in f.bumps) { val dx = x - b[0]; val dy = y - b[1]; v += b[3] * exp(-(dx * dx + dy * dy) / (2 * b[2] * b[2])) }
            h[i] = v
        }
        // normals from the slope, light from the front (+x), above (-y) and the viewer (+z)
        val k = g * 0.10f
        val lx = f.light[0]; val ly = f.light[1]; val lz = f.light[2]
        val ll = sqrt(lx * lx + ly * ly + lz * lz)
        val light = FloatArray(g * g)
        for (py in 1 until g - 1) for (px in 1 until g - 1) {
            val i = py * g + px; if (!inside[i]) continue
            fun hh(j: Int) = if (inside[j]) h[j] else 0f
            val gx = (hh(i + 1) - hh(i - 1)) * 0.5f * k; val gy = (hh(i + g) - hh(i - g)) * 0.5f * k
            val nl = sqrt(gx * gx + gy * gy + 1f)
            var v = ((-gx * lx - gy * ly + lz) / (nl * ll)).coerceIn(0f, 1f)
            val x = x0 + (px + 0.5f) / g * size; val y = y0 + (py + 0.5f) / g * size
            for (b in f.bands) { val dy = y - b[0]; v = (v + b[2] * exp(-dy * dy / (2 * b[1] * b[1]))).coerceIn(0f, 1f) }
            for (a in f.shade) { val dx = x - a[0]; val dy = y - a[1]; v *= 1f - a[3] * exp(-(dx * dx + dy * dy) / (2 * a[2] * a[2])) }
            light[i] = v
        }
        return Relief(g, x0, y0, size, inside, hair, light)
    }

    private val reliefCache = HashMap<Kind, Relief>()
    fun reliefFor(kind: Kind): Relief = reliefCache.getOrPut(kind) { relief(figure(kind)) }
    fun figure(kind: Kind): Figure = when (kind) { Kind.PERSON -> person; Kind.CAR -> car }

    /**
     * [n] bead places (x, y within -0.8..0.8, the figure fitted in the light's circle) and depths. Shares: 22 % outline
     * (the face line strung twice as densely), 24 % hair strands, 12 % feature lines, the rest lit skin spread evenly.
     * Sharp beads sit at [focus]; skin in the shade and the fading neck move behind it (softer, dimmer).
     */
    fun beads(kind: Kind, n: Int, focus: Float, seed: Long = 21): Pair<FloatArray, FloatArray> {
        val f = figure(kind); val r = reliefFor(kind)
        val rnd = java.util.Random(seed)
        val xy = ArrayList<Float>(n * 2); val dep = ArrayList<Float>(n)
        fun fade(y: Float) = 1f - ((y - f.fadeFrom) / (f.fadeTo - f.fadeFrom)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        fun addLine(line: FloatArray, count: Int, jitter: Float, depthJitter: Float) {
            val tmp = ArrayList<Float>(); along(line, count, jitter, rnd, tmp)
            for (i in 0 until tmp.size / 2) {
                val y = tmp[i * 2 + 1]; val fd = fade(y)
                if (rnd.nextFloat() > fd) continue                        // thin out toward the cut
                xy += tmp[i * 2]; xy += y
                dep += focus + (rnd.nextFloat() - 0.5f) * depthJitter - 0.18f * (1 - fd)
            }
        }
        val outlineShare = (n * f.shares[0]).toInt(); val strandShare = (n * f.shares[1]).toInt(); val featureShare = (n * f.shares[2]).toInt()
        // outline: face line (points 0..faceEnd) twice as dense as the rest; no beads on a bottom cut
        if (f.faceEnd < 0) {
            addLine(silhouette(f), outlineShare, 0.006f, 0.04f)
        } else {
            val face = smooth(f.outline.copyOfRange(0, (f.faceEnd + 1) * 2), closed = false)
            val back = smooth(f.outline.copyOfRange(f.faceEnd * 2, f.outline.size), closed = false)
            val lf = length(face) * 2f; val lb = length(back)
            addLine(face, (outlineShare * lf / (lf + lb)).toInt(), 0.006f, 0.04f)
            addLine(back, (outlineShare * lb / (lf + lb)).toInt(), 0.008f, 0.05f)
        }
        // strands, by length
        val sl = f.strands.map { smooth(it, closed = false) }
        val slt = sl.sumOf { length(it).toDouble() }.toFloat()
        for (s in sl) addLine(s, (strandShare * length(s) / slt).toInt(), 0.006f, 0.05f)
        // features, by weighted length
        val fl = f.features.map { smooth(it.first, closed = false, per = 8) to it.second }
        val flt = fl.sumOf { (length(it.first) * it.second).toDouble() }.toFloat()
        for ((line, w) in fl) addLine(line, (featureShare * length(line) * w / flt).toInt(), 0.004f, 0.03f)
        // skin: evenly spread beads (best-candidate sampling, as stipple engravers space their dots), denser where the
        // light falls; the hair is left to its strands so they read as strands
        val g = r.g
        val skin = ArrayList<Int>(); val sw = ArrayList<Double>(); var acc = 0.0
        for (i in 0 until g * g) {
            if (!r.inside[i] || r.hair[i]) continue
            val y = r.y0 + (i / g + 0.5f) / g * r.size
            acc += (0.02 + r.light[i].toDouble().pow(2.5)) * fade(y); skin += i; sw += acc
        }
        val cum = sw.toDoubleArray()
        val wOf = HashMap<Int, Double>(skin.size)
        for (k in skin.indices) wOf[skin[k]] = cum[k] - (if (k > 0) cum[k - 1] else 0.0)
        val mean = acc / skin.size.coerceAtLeast(1)
        val sx = ArrayList<Float>(); val sy = ArrayList<Float>()
        val skinShare = (n - xy.size / 2).coerceAtLeast(0)
        repeat(skinShare) {
            var bx = 0f; var by = 0f; var bi = skin[0]; var best = -1.0
            repeat(10) {
                var j = java.util.Arrays.binarySearch(cum, rnd.nextDouble() * acc); if (j < 0) j = -j - 1
                val i = skin[j.coerceIn(0, skin.size - 1)]
                val x = r.x0 + (i % g + rnd.nextFloat()) / g * r.size; val y = r.y0 + (i / g + rnd.nextFloat()) / g * r.size
                var d2 = Double.MAX_VALUE
                for (q in sx.indices) { val dx = (sx[q] - x).toDouble(); val dy = (sy[q] - y).toDouble(); d2 = min(d2, dx * dx + dy * dy) }
                val score = d2 * (wOf[i] ?: mean) / mean           // spacing shrinks where the light is strong
                if (score > best) { best = score; bx = x; by = y; bi = i }
            }
            sx += bx; sy += by
            xy += bx; xy += by
            dep += focus - 0.34f * (1 - r.light[bi]) + (rnd.nextFloat() - 0.5f) * 0.06f - 0.18f * (1 - fade(by))
        }
        // fit the figure's box into -0.8..0.8
        val out = FloatArray(n * 2); val depth = FloatArray(n)
        val cx = r.x0 + r.size / 2; val cy = r.y0 + r.size / 2
        for (i in 0 until n) {
            val k = i % (xy.size / 2)
            out[i * 2] = (xy[k * 2] - cx) / r.size * 1.6f
            out[i * 2 + 1] = (xy[k * 2 + 1] - cy) / r.size * 1.6f
            depth[i] = dep[k].coerceIn(0f, 1f)
        }
        return out to depth
    }
}
