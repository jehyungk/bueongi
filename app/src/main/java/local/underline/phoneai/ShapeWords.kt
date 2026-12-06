package local.underline.phoneai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 3.8 (free shapes: the light's shape should follow the conversation without a fixed limit): before, the light knew
 * two drawn shapes (Shapes.Kind PERSON, CAR) and the app's icons. Now any word can become a shape:
 *  1. a word → an emoji (a built-in Korean table, or the one Claude picked) → drawn with the phone's own colour emoji font
 *     into a small picture offscreen → [Glyph.places] picks the light's points from it. Works with no internet.
 *  2. Claude chooses: a reply may end with one hidden tag `⟦shape:고양이|🐱⟧` ([Tag]); it is cut from the caption and the
 *     speech ([Tag.strip]). The person may also ask: "고양이 모양 보여 줘", "하트로 바뀌어 봐" ([asked]).
 *  3. no emoji for it: Claude may send `⟦shape:낙타|path:M10 80 C…Z⟧` — one SVG path's d (only M L H V C S Q T Z, at most
 *     [SvgPath.MAX_LEN] characters, numbers only, no scripts); [SvgPath] checks it, draws it filled and picks points. Bad
 *     input is refused and the light simply stays as it is.
 * The points then fly with the light's own motion (ParticleOrb.showPlaces: the same pairing, springs, hold and
 * reduce-motion handling as every other shape). Unknown words keep the round light. Country flags are never shown
 * (regional-indicator emoji are refused), which also keeps the no-China rule.
 * How the shapes look (point share, depth) is tuned in [Glyph].
 */
object ShapeWords {
    /** What to show: the word, and the emoji or path to draw (null = use the table). */
    data class Pick(val word: String, val emoji: String? = null, val path: String? = null)

    /** Korean words → emoji. Things people name every day. No flags, no China-linked symbols. */
    val TABLE: Map<String, String> = linkedMapOf(
        "고양이" to "🐱", "비행기" to "✈️", "하트" to "❤️", "사랑" to "❤️", "우산" to "☂️", "음식" to "🍽️", "집" to "🏠",
        "얼굴" to "🙂", "사람얼굴" to "🙂", "별" to "⭐", "지도핀" to "📍", "핀" to "📍", "위치" to "📍", "부엉이" to "🦉", "수리부엉이" to "🦉", "올빼미" to "🦉", "물음표" to "❓",
        "개" to "🐶", "강아지" to "🐶", "토끼" to "🐰", "곰" to "🐻", "새" to "🐦", "물고기" to "🐟", "나비" to "🦋",
        "거북이" to "🐢", "펭귄" to "🐧", "사자" to "🦁", "호랑이" to "🐯", "말" to "🐴", "소" to "🐮", "돼지" to "🐷",
        "닭" to "🐔", "오리" to "🦆", "고래" to "🐳", "꽃" to "🌸", "나무" to "🌳", "해" to "☀️", "태양" to "☀️",
        "달" to "🌙", "구름" to "☁️", "비" to "🌧️", "눈" to "❄️", "눈송이" to "❄️", "번개" to "⚡", "불" to "🔥",
        "물" to "💧", "물방울" to "💧", "산" to "⛰️", "바다" to "🌊", "파도" to "🌊", "무지개" to "🌈", "지구" to "🌍",
        "자동차" to "🚗", "차" to "🚗", "버스" to "🚌", "기차" to "🚆", "지하철" to "🚇", "자전거" to "🚲", "배" to "🚢",
        "로켓" to "🚀", "전화" to "📞", "휴대폰" to "📱", "컴퓨터" to "💻", "책" to "📖", "연필" to "✏️", "시계" to "⏰",
        "열쇠" to "🔑", "선물" to "🎁", "케이크" to "🎂", "커피" to "☕", "사과" to "🍎", "바나나" to "🍌", "수박" to "🍉",
        "피자" to "🍕", "밥" to "🍚", "빵" to "🍞", "음악" to "🎵", "웃음" to "😄", "웃는얼굴" to "😄", "손" to "👋",
        "엄지" to "👍", "좋아요" to "👍", "공" to "⚽", "축구공" to "⚽", "왕관" to "👑", "보석" to "💎", "전구" to "💡",
        "카메라" to "📷", "편지" to "✉️", "메일" to "✉️", "종" to "🔔", "체크" to "✅", "느낌표" to "❗", "풍선" to "🎈",
    )

    /**
     * Words whose drawn outline reads better at a glance than the emoji. The round pushpin 📍 turns into a
     * round head on a thin stick in beads, which reads as a lollipop; a teardrop marker with a round hole does
     * not. Drawn by us in the 0..100 box (even-odd fill makes the hole), used unless Claude sends a path of its own.
     */
    const val PIN = "M50 97 C46 88 36 76 28 64 C22 55 18 47 18 38 C18 20 32 5 50 5 C68 5 82 20 82 38 C82 47 78 55 72 64 C64 76 54 88 50 97 Z " +
        "M50 24 C42 24 36 30 36 38 C36 46 42 52 50 52 C58 52 64 46 64 38 C64 30 58 24 50 24 Z"

    /**
     * The app's own animal, 부엉이 (an owl), drawn by us in the
     * 0..100 box - a front-view eagle-owl (수리부엉이). Proportions read off the National Institute of Biological
     * Resources front-view specimen photo (species.nibr.go.kr/species-detail/120000001859, viewed only), whose text says
     * "귀깃도 길다" and "눈은 주황색을 띤 노란색이다": slender ear tufts flaring up and out (feather tufts, not the cat's
     * triangles), two big round eyes with pupils (rings of beads), a small hooked beak, folded-wing lines, an upright egg
     * body about twice as tall as wide, feathered feet. Even-odd fill makes the eyes, beak and wing lines holes.
     */
    const val OWL = "M50 22 C55 21 60 20 64 19 C67 13 72 7 80 2 C78 9 75 15 73 21 C78 27 79 35 77 42 C82 49 84 59 83 69 C82 80 75 89 66 93 L61 97 L57 94 L53 97 L50 94 L47 97 L43 94 L39 97 L34 93 C25 89 18 80 17 69 C16 59 18 49 23 42 C21 35 22 27 27 21 C25 15 22 9 20 2 C28 7 33 13 36 19 C41 20 45 21 50 22 Z M74 50 C80 60 80 74 72 87 L70.4 86 C77 74 77 61 72.4 51 Z M26 50 C20 60 20 74 28 87 L29.6 86 C23 74 23 61 27.6 51 Z M47.5 35 C47.5 39.7 43.7 43.5 39 43.5 C34.3 43.5 30.5 39.7 30.5 35 C30.5 30.3 34.3 26.5 39 26.5 C43.7 26.5 47.5 30.3 47.5 35 Z M69.5 35 C69.5 39.7 65.7 43.5 61 43.5 C56.3 43.5 52.5 39.7 52.5 35 C52.5 30.3 56.3 26.5 61 26.5 C65.7 26.5 69.5 30.3 69.5 35 Z M42.6 35 C42.6 37 41 38.6 39 38.6 C37 38.6 35.4 37 35.4 35 C35.4 33 37 31.4 39 31.4 C41 31.4 42.6 33 42.6 35 Z M64.6 35 C64.6 37 63 38.6 61 38.6 C59 38.6 57.4 37 57.4 35 C57.4 33 59 31.4 61 31.4 C63 31.4 64.6 33 64.6 35 Z M46.5 44 L53.5 44 L50 51 Z"
    val PATHS: Map<String, String> = mapOf("지도핀" to PIN, "핀" to PIN, "위치" to PIN, "부엉이" to OWL, "수리부엉이" to OWL, "올빼미" to OWL)

    /** Our own drawn outline for [word], or null. */
    fun pathFor(word: String): String? = PATHS[clean(word)]

    /** Words that also have one of the app's own icons (used when this phone's font has no picture for the emoji). */
    val ICONS: Map<String, Int> = mapOf(
        "지도핀" to R.drawable.ic_map, "핀" to R.drawable.ic_map, "위치" to R.drawable.ic_map, "전화" to R.drawable.ic_call,
        "카메라" to R.drawable.ic_camera, "열쇠" to R.drawable.ic_key, "지구" to R.drawable.ic_globe, "구름" to R.drawable.ic_cloud,
        "체크" to R.drawable.ic_check, "물음표" to R.drawable.ic_ask, "음악" to R.drawable.ic_speaker,
    )

    /** Added to the system prompt: when and how Claude may pick a shape (never said aloud). */
    const val PROMPT = "\n\n<light_shape>The phone shows your voice as a light made of beads that can take a shape. When the person asks " +
        "to see a shape, or your answer is about one concrete thing, end the reply with exactly one hidden tag: " +
        "⟦shape:<the thing in Korean>|<one emoji>⟧, for example ⟦shape:고양이|🐱⟧. If no emoji fits, use " +
        "⟦shape:<thing>|path:<one SVG path d in a 0..100 box, only M L H V C S Q T Z and numbers, at most 600 characters, one " +
        "closed filled silhouette seen from the side or the front, the parts that tell it apart drawn large (a camel's humps, an " +
        "elephant's trunk), no part thinner than 6 units>⟧. Never use flags. Never read the tag aloud or mention it. Leave it out when no shape helps.</light_shape>"

    private val PARTICLE = Regex("(으로|로|처럼|모양|을|를|은|는|이|가|의)$")
    private val SAFE = Regex("(으로|로|처럼|모양|을|를)+$")

    /** Spaces gone; trailing particles cut one at a time while a table word may be inside ("고양이로" → 고양이, not 고양). */
    private fun clean(w: String): String {
        var s = w.replace(Regex("\\s+"), "")
        val raw = s
        repeat(3) { if (TABLE.containsKey(s)) return s; val t = PARTICLE.replace(s, ""); if (t == s || t.isEmpty()) return@repeat; s = t }
        if (TABLE.containsKey(s)) return s
        return SAFE.replace(raw, "").ifEmpty { raw }
    }

    /** The table's emoji for [word] (spaces and trailing particles ignored), or null. */
    fun emojiFor(word: String): String? = TABLE[clean(word)]

    fun iconFor(word: String): Int? = ICONS[clean(word)]

    private val ASK_SHAPE = Regex("^(.{1,14}?)\\s*모양(?:으로|을|이)?\\s*(?:좀\\s*)?(?:보여|만들어|바꿔|바뀌어|변해|변신|해\\s*줘|해\\s*봐|돼|되어)")
    private val ASK_TURN = Regex("^(.{1,12}?)\\s*(?:으로|로)\\s*(?:좀\\s*)?(?:바뀌어|바꿔|변해|변신|돼\\s*봐|되어\\s*봐)")

    /**
     * The person asked the light for a shape: "고양이 모양 보여 줘" (any word, Claude may draw it) or "하트로 바뀌어 봐"
     * (only a word the table knows, so "다른 길로 바꿔 줘" stays a way request). Returns the word, or null.
     */
    fun asked(text: String): String? {
        val t = text.trim().trimEnd('.', '!', '?', '요')
        ASK_SHAPE.find(t)?.let { m -> val w = clean(m.groupValues[1]); if (w.isNotEmpty()) return w }
        ASK_TURN.find(t)?.let { m -> val w = clean(m.groupValues[1]); if (w.isNotEmpty() && emojiFor(w) != null) return w }
        return null
    }

    /** Hidden reply tags. */
    object Tag {
        private const val OPEN = "⟦shape"
        private val FULL = Regex("⟦\\s*shape\\s*:([^⟧\\n]{0,1400})⟧")

        /** The last tag in [text] that names something showable (a valid emoji or path, or a table word), or null. */
        fun parse(text: String): Pick? {
            var found: Pick? = null
            for (m in FULL.findAll(text)) {
                val body = m.groupValues[1]
                val bar = body.indexOf('|')
                val word = clean(if (bar < 0) body else body.substring(0, bar)).take(24)
                val what = if (bar < 0) "" else body.substring(bar + 1).trim()
                if (word.isEmpty()) continue
                val pick = when {
                    what.startsWith("path:") -> what.removePrefix("path:").trim().let { if (SvgPath.valid(it)) Pick(word, path = it) else null }
                    what.isNotEmpty() && isEmoji(what) -> Pick(word, emoji = what)
                    else -> null
                } ?: if (emojiFor(word) != null) Pick(word) else null
                if (pick != null) found = pick
            }
            return found
        }

        /**
         * [text] without any tag, and without a tag that has started but not yet closed at the end (while the reply streams
         * in), so neither the caption nor the voice ever shows or reads it.
         */
        fun strip(text: String): String {
            var s = FULL.replace(text, "")
            val open = s.lastIndexOf('⟦')
            if (open >= 0 && s.indexOf('⟧', open) < 0) {
                val tail = s.substring(open)
                if ((OPEN.startsWith(tail) || tail.startsWith(OPEN)) && tail.length <= 1410) s = s.substring(0, open)
            }
            return s
        }
    }

    /**
     * One emoji (with its joiners, variation selectors and skin tones), at most 16 UTF-16 units. Refused: plain letters,
     * digits, CJK characters, and regional indicators (country flags) and tag characters (sub-region flags).
     */
    fun isEmoji(s: String): Boolean {
        if (s.isEmpty() || s.length > 16) return false
        var picture = false
        var i = 0
        while (i < s.length) {
            val c = s.codePointAt(i); i += Character.charCount(c)
            when {
                c == 0x200D || c == 0xFE0F || c == 0xFE0E || c == 0x20E3 -> {}
                c in 0x1F3FB..0x1F3FF -> {}
                c in 0x1F1E6..0x1F1FF || c in 0xE0000..0xE007F -> return false
                c in 0x1F000..0x1FAFF || c in 0x2190..0x21FF || c in 0x2300..0x23FF || c in 0x2460..0x27BF ||
                    c in 0x2900..0x297F || c in 0x2B00..0x2BFF || c == 0x00A9 || c == 0x00AE || c == 0x203C || c == 0x2049 ||
                    c == 0x2122 || c == 0x2139 || c == 0x3030 || c == 0x303D -> picture = true
                else -> return false
            }
        }
        return picture
    }

    /** Places for a pick: (x, y pairs in -0.8..0.8, depth per point), or null when nothing can be drawn (keep the orb). */
    fun places(pick: Pick, n: Int, render: (String) -> IntArray? = { Glyph.render(it) }): Glyph.Places? {
        // our own outline first for the few words where it reads better than the emoji
        if (pick.path == null) pathFor(pick.word)?.let { d -> SvgPath.mask(d)?.let { m -> Glyph.placesFromMask(m, null, SvgPath.SIZE, SvgPath.SIZE, n)?.let { return it } } }
        val emoji = pick.emoji ?: emojiFor(pick.word)
        if (emoji != null) render(emoji)?.let { px -> Glyph.places(px, Glyph.SIZE, Glyph.SIZE, n)?.let { return it } }
        pick.path?.let { d -> SvgPath.mask(d)?.let { m -> Glyph.placesFromMask(m, null, SvgPath.SIZE, SvgPath.SIZE, n)?.let { return it } } }
        return null
    }
}

/**
 * Points from a small picture (pure, JVM-tested): the picture's opaque area is the shape. About [EDGE] of the points sit
 * on its edges at the lens focus — the outline plus the strongest colour edges inside it (an emoji cat's eyes and ears) —
 * and the rest fill the inside a little behind the focus, so it glows soft under a crisp edge (like the large shapes).
 * The shape is centred and fitted in -0.8..0.8 by its own bounds, keeping its proportions.
 */
object Glyph {
    const val SIZE = 192
    const val FOCUS = 0.85f          // ParticleOrb.FOCUS
    // Judged side by side at full size and shrunk to 40 px (a stand-in for a quick look; first impressions come from the
    // overall form, Thorpe, Fize, Marlot 1996 "in under 150 ms"). Five looks
    // of the 11 test shapes (ShapeLookTest): 0.8 / 0.42 kept the outline and the inner lines (a cat's eyes and whiskers, a
    // face's smile, a house's door) clear over a softer inside; edge-to-fill contrast at 40 px 2.49 -> 3.44 (mean of 11).
    // First try was 0.6 / 0.32.
    const val EDGE = 0.8f            // share of points on edges (the outline and strong lines inside)
    const val FILL_BACK = 0.42f      // how far behind the focus the inside sits (more = softer, dimmer glow)

    class Places(val xy: FloatArray, val depth: FloatArray, val src: IntArray)

    /** Draw [emoji] with the phone's colour emoji font, white-free on a clear picture; null if the font has no picture for it. */
    fun render(emoji: String, size: Int = SIZE): IntArray? {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * 0.78f; textAlign = Paint.Align.CENTER }
        if (!p.hasGlyph(emoji)) return null
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawText(emoji, size / 2f, size / 2f - (p.ascent() + p.descent()) / 2f, p)
        val px = IntArray(size * size); bmp.getPixels(px, 0, size, 0, 0, size, size); bmp.recycle()
        return px
    }

    fun places(px: IntArray, w: Int, h: Int, n: Int, seed: Long = 5, edgeShare: Float = EDGE, fillBack: Float = FILL_BACK): Places? {
        val mask = BooleanArray(w * h) { (px[it] ushr 24) > 110 }
        return placesFromMask(mask, px, w, h, n, seed, edgeShare, fillBack)
    }

    fun placesFromMask(mask: BooleanArray, px: IntArray?, w: Int, h: Int, n: Int, seed: Long = 5, edgeShare: Float = EDGE, fillBack: Float = FILL_BACK): Places? {
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1; var count = 0
        for (i in mask.indices) if (mask[i]) { count++; val x = i % w; val y = i / w; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        if (count < 60) return null
        // edges: the outline (an opaque pixel next to a clear one) and strong colour edges inside
        val edge = ArrayList<Int>(); val weight = ArrayList<Float>()
        val lum = px?.let { p -> FloatArray(w * h) { i -> val c = p[i]; 0.2126f * ((c shr 16) and 255) + 0.7152f * ((c shr 8) and 255) + 0.0722f * (c and 255) } }
        val inner = ArrayList<Int>()
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (!mask[i]) continue
            val rim = x == 0 || y == 0 || x == w - 1 || y == h - 1 || !mask[i - 1] || !mask[i + 1] || !mask[i - w] || !mask[i + w]
            if (rim) { edge += i; weight += 255f; continue }
            inner += i
            if (lum != null) {
                val gx = lum[i + 1] - lum[i - 1]; val gy = lum[i + w] - lum[i - w]
                val g = sqrt(gx * gx + gy * gy)
                if (g > 60f) { edge += i; weight += g }
            }
        }
        val cum = DoubleArray(edge.size); var acc = 0.0
        for (j in edge.indices) { acc += weight[j]; cum[j] = acc }
        val half = max(x1 - x0 + 1, y1 - y0 + 1) / 2f
        val cx = (x0 + x1 + 1) / 2f; val cy = (y0 + y1 + 1) / 2f
        val rnd = java.util.Random(seed)
        val xy = FloatArray(n * 2); val depth = FloatArray(n); val src = IntArray(n)
        for (k in 0 until n) {
            val onEdge = inner.isEmpty() || rnd.nextFloat() < edgeShare
            val p = if (onEdge) {
                var j = java.util.Arrays.binarySearch(cum, rnd.nextDouble() * acc); if (j < 0) j = -j - 1
                edge[j.coerceIn(0, edge.size - 1)]
            } else inner[rnd.nextInt(inner.size)]
            src[k] = p
            xy[k * 2] = ((p % w + rnd.nextFloat() - cx) / half) * 0.8f
            xy[k * 2 + 1] = ((p / w + rnd.nextFloat() - cy) / half) * 0.8f
            depth[k] = if (onEdge) FOCUS else FOCUS - fillBack + (rnd.nextFloat() - 0.5f) * 0.12f
        }
        return Places(xy, depth, src)
    }
}

/**
 * One SVG path's d, checked and drawn (pure, JVM-tested). Accepted: M L H V C S Q T Z in either case, numbers, spaces and
 * commas — nothing else (no arcs, no other elements, no scripts, no "url(", no letters outside the commands). At most
 * [MAX_LEN] characters and [MAX_NUMS] numbers, each finite and within ±10000; it must start with a move. Curves are
 * flattened into straight steps; closed parts are filled (even-odd), open parts drawn as lines two pixels wide.
 * Grammar read from the SVG 2 specification, "Paths" chapter (W3C, w3.org/TR/SVG2/paths.html, path data commands).
 */
object SvgPath {
    const val MAX_LEN = 1200
    const val MAX_NUMS = 600
    const val SIZE = 160
    private val TOKEN = Regex("[MmLlHhVvCcSsQqTtZz]|[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")
    private val ALLOWED = Regex("^[MmLlHhVvCcSsQqTtZz0-9eE.,+\\-\\s]*$")
    private val ARGS = mapOf('M' to 2, 'L' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'S' to 4, 'Q' to 4, 'T' to 2, 'Z' to 0)

    fun valid(d: String): Boolean = parse(d) != null

    /** The path as polylines (x, y pairs) with a closed flag each, or null when it breaks any rule above. */
    fun parse(d: String): List<Pair<FloatArray, Boolean>>? {
        if (d.isBlank() || d.length > MAX_LEN || !ALLOWED.matches(d)) return null
        val toks = TOKEN.findAll(d).map { it.value }.toList()
        // every character must belong to a token, a space or a comma
        if (toks.sumOf { it.length } != d.count { !it.isWhitespace() && it != ',' }) return null
        if (toks.isEmpty() || toks[0] !in setOf("M", "m")) return null
        if (toks.count { it[0].isDigit() || it[0] in "+-." } > MAX_NUMS) return null
        val out = ArrayList<Pair<FloatArray, Boolean>>()
        var cur = ArrayList<Float>()
        var x = 0f; var y = 0f; var sx = 0f; var sy = 0f
        var lastC: Pair<Float, Float>? = null; var lastQ: Pair<Float, Float>? = null
        var i = 0
        var cmd = 'M'
        fun flush(closed: Boolean) { if (cur.size >= 4) out += cur.toFloatArray() to closed; cur = ArrayList() }
        fun to(px: Float, py: Float) { cur += px; cur += py; x = px; y = py }
        fun num(): Float? { if (i >= toks.size) return null; val t = toks[i]; if (t[0].isLetter() && t[0] !in "eE") return null; i++; return t.toFloatOrNull()?.takeIf { it.isFinite() && abs(it) <= 10000f } }
        while (i < toks.size) {
            val t = toks[i]
            if (t.length == 1 && t[0].isLetter()) { cmd = t[0]; i++ } else if (cmd == 'Z' || cmd == 'z') return null
            val rel = cmd.isLowerCase(); val c = cmd.uppercaseChar()
            val need = ARGS[c] ?: return null
            val a = FloatArray(need) { num() ?: return null }
            val ox = if (rel) x else 0f; val oy = if (rel) y else 0f
            when (c) {
                'M' -> { flush(false); to(a[0] + ox, a[1] + oy); sx = x; sy = y; cmd = if (rel) 'l' else 'L'; lastC = null; lastQ = null }
                'L' -> { to(a[0] + ox, a[1] + oy); lastC = null; lastQ = null }
                'H' -> { to(a[0] + ox, y); lastC = null; lastQ = null }
                'V' -> { to(x, a[0] + oy); lastC = null; lastQ = null }
                'C', 'S' -> {
                    val (c1x, c1y) = if (c == 'C') (a[0] + ox) to (a[1] + oy) else lastC?.let { (2 * x - it.first) to (2 * y - it.second) } ?: (x to y)
                    val o = if (c == 'C') 2 else 0
                    val c2x = a[o] + ox; val c2y = a[o + 1] + oy; val ex = a[o + 2] + ox; val ey = a[o + 3] + oy
                    val bx = x; val by = y
                    for (s in 1..12) { val u = s / 12f; val v = 1 - u
                        to(v * v * v * bx + 3 * v * v * u * c1x + 3 * v * u * u * c2x + u * u * u * ex, v * v * v * by + 3 * v * v * u * c1y + 3 * v * u * u * c2y + u * u * u * ey) }
                    lastC = c2x to c2y; lastQ = null
                }
                'Q', 'T' -> {
                    val (qx, qy) = if (c == 'Q') (a[0] + ox) to (a[1] + oy) else lastQ?.let { (2 * x - it.first) to (2 * y - it.second) } ?: (x to y)
                    val o = if (c == 'Q') 2 else 0
                    val ex = a[o] + ox; val ey = a[o + 1] + oy
                    val bx = x; val by = y
                    for (s in 1..10) { val u = s / 10f; val v = 1 - u; to(v * v * bx + 2 * v * u * qx + u * u * ex, v * v * by + 2 * v * u * qy + u * u * ey) }
                    lastQ = qx to qy; lastC = null
                }
                'Z' -> { if (cur.isNotEmpty()) to(sx, sy); flush(true); cur += sx; cur += sy; x = sx; y = sy; lastC = null; lastQ = null }
            }
            if (cur.size > 40_000) return null
        }
        flush(false)
        return out.takeIf { it.isNotEmpty() }
    }

    /** The path drawn into a [SIZE]² mask (fitted with a margin, proportions kept), or null if invalid or too small. */
    fun mask(d: String): BooleanArray? {
        val parts = parse(d) ?: return null
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for ((p, _) in parts) for (k in 0 until p.size / 2) { x0 = min(x0, p[k * 2]); x1 = max(x1, p[k * 2]); y0 = min(y0, p[k * 2 + 1]); y1 = max(y1, p[k * 2 + 1]) }
        val span = max(x1 - x0, y1 - y0)
        if (!(span > 0f)) return null
        val s = (SIZE - 12) / span
        val ox = (SIZE - (x1 - x0) * s) / 2f; val oy = (SIZE - (y1 - y0) * s) / 2f
        val m = BooleanArray(SIZE * SIZE)
        val scaled = parts.map { (p, closed) -> FloatArray(p.size) { k -> if (k % 2 == 0) (p[k] - x0) * s + ox else (p[k] - y0) * s + oy } to closed }
        // fill the closed parts, even-odd, one scan line per pixel row
        for (row in 0 until SIZE) {
            val yy = row + 0.5f
            val xs = ArrayList<Float>()
            for ((p, closed) in scaled) if (closed) {
                val c = p.size / 2
                for (k in 0 until c) {
                    val ax = p[k * 2]; val ay = p[k * 2 + 1]; val bx = p[((k + 1) % c) * 2]; val by = p[((k + 1) % c) * 2 + 1]
                    if ((ay <= yy) != (by <= yy)) xs += ax + (yy - ay) / (by - ay) * (bx - ax)
                }
            }
            xs.sort()
            var j = 0
            while (j + 1 < xs.size) {
                for (col in max(0, (xs[j] + 0.5f).toInt())..min(SIZE - 1, (xs[j + 1] - 0.5f).toInt())) m[row * SIZE + col] = true
                j += 2
            }
        }
        // the lines themselves, so open strokes show too
        for ((p, _) in scaled) for (k in 0 until p.size / 2 - 1) {
            val ax = p[k * 2]; val ay = p[k * 2 + 1]; val bx = p[k * 2 + 2]; val by = p[k * 2 + 3]
            val steps = max(1, (max(abs(bx - ax), abs(by - ay)) * 2).toInt())
            for (st in 0..steps) {
                val u = st.toFloat() / steps
                val px = (ax + (bx - ax) * u).toInt(); val py = (ay + (by - ay) * u).toInt()
                for (dy in 0..1) for (dx in 0..1) { val qx = px + dx; val qy = py + dy; if (qx in 0 until SIZE && qy in 0 until SIZE) m[qy * SIZE + qx] = true }
            }
        }
        return m
    }
}
