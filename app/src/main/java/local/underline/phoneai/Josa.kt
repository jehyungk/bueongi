package local.underline.phoneai

/**
 * The right Korean particle after a word, so spoken and logged lines never read "을(를)"
 * (e.g. "‘스톱워치’을(를) 누를게요").
 *
 * The last sound decides. A Hangul syllable has a final consonant when (code - 0xAC00) % 28 != 0 (the Unicode Hangul
 * syllable layout); for "로" a final ㄹ (index 8) counts as none ("서울로", "부산으로"). Closing quotes and brackets are
 * skipped ("‘스톱워치’를"). Digits are read the Korean way (0 영, 1 일, 2 이, 3 삼, 4 사, 5 오, 6 육, 7 칠, 8 팔, 9 구).
 * Pure, JVM-tested (JosaTest).
 */
object Josa {
    private const val CLOSERS = "’'\"”)]」』〉》>"
    private val DIGIT_FINAL = intArrayOf(21, 8, 0, 16, 0, 0, 1, 8, 8, 0)

    /** The final-consonant index (0 = none) of the last sound of [text], or null when it cannot be told (Latin, empty). */
    fun finalOf(text: String): Int? {
        val c = text.lastOrNull { it !in CLOSERS } ?: return null
        val code = c.code - 0xAC00
        return when {
            code in 0 until 11172 -> code % 28
            c in '0'..'9' -> DIGIT_FINAL[c - '0']
            else -> null
        }
    }

    private fun pick(fin: Int, pair: String): String = when (pair) {
        "으로로" -> if (fin != 0 && fin != 8) "으로" else "로"
        else -> if (fin != 0) pair.substring(0, 1) else pair.substring(1, 2)
    }

    /** [word] + its particle from [pair] ("은는", "이가", "을를", "과와", "으로로"); a sound it cannot tell gets the vowel form. */
    fun after(word: String, pair: String): String {
        val w = word.trimEnd()
        return w + pick(finalOf(w) ?: 0, pair)
    }

    private val BOTH = Regex("을\\(를\\)|를\\(을\\)|이\\(가\\)|가\\(이\\)|은\\(는\\)|는\\(은\\)|과\\(와\\)|와\\(과\\)|\\(으\\)로")

    /** A finished line with each "을(를)"-style pair settled by the sound just before it; left as it was when that is unknown. */
    fun fix(text: String): String = BOTH.replace(text) { m ->
        val fin = finalOf(text.substring(0, m.range.first)) ?: return@replace m.value
        when (m.value) {
            "을(를)", "를(을)" -> pick(fin, "을를")
            "이(가)", "가(이)" -> pick(fin, "이가")
            "은(는)", "는(은)" -> pick(fin, "은는")
            "과(와)", "와(과)" -> pick(fin, "과와")
            else -> pick(fin, "으로로")
        }
    }
}
