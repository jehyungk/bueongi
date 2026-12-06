package local.underline.phoneai

import android.content.Context

/**
 * "성격 조절": four user sliders that change the system prompt of the voice conversation.
 * Idea only, borrowed from a film robot with adjustable personality settings; no name, look or lines of it are used.
 *
 * Research behind the wording: first-person uncertainty ("I'm not sure, but...") lowered
 * over-reliance and raised users' accuracy (Kim et al. 2024, 10.1145/3630106.3658941); detail adapted to the listener's
 * expertise made a robot more effective and less patronizing (Torrey et al. 2006, 10.1145/1121241.1121264).
 * Hard rules that no slider position can switch off:
 *  - Candour changes HOW bad news and uncertainty are said, never WHETHER the answer is true. There is no "lie" setting.
 *    This is our rule, not a research finding. Related evidence: people rated a robot hiding its own
 *    capabilities as the most deceptive kind (Rosero et al. 2024, 10.3389/frobt.2024.1409712), so the chosen values are
 *    written into the prompt and the assistant can say them.
 *  - Humour never touches health, money, law, safety, grief or anything the person is upset about.
 *  - Discretion only holds back reading private details aloud; it never hides a safety warning.
 * Look of the panel is plain on purpose. JVM-tested in PersonaTest.
 */
// Defaults sit in the bands closest to the voice prompt before this panel (Talk.SYSTEM: no humour rule at all, "two to
// four sentences", attachments described as they are). The whole personality block is still appended at the defaults;
// lines with no counterpart in the old prompt: the values line, Candour MID, listener matching and the FLOOR's
// first-person uncertainty.
data class Persona(val candour: Int = 50, val humour: Int = 20, val length: Int = 50, val discretion: Int = 20) {

    enum class Band { LOW, MID, HIGH }

    fun clamped() = Persona(clamp(candour), clamp(humour), clamp(length), clamp(discretion))

    companion object {
        val DEFAULT = Persona()
        private const val PREFS = "persona"

        fun clamp(v: Int) = v.coerceIn(0, 100)
        fun band(v: Int): Band = when (clamp(v)) { in 0..33 -> Band.LOW; in 34..66 -> Band.MID; else -> Band.HIGH }

        /** Always present, whatever the sliders say. */
        const val FLOOR = "These personality settings never change the truth of what you say: never state anything false, " +
            "never pretend to be sure when you are not, never hide a risk or a safety warning, and say plainly when you do not know. " +
            "When you are unsure, say so in the first person (in Korean, for example: 제가 확실하진 않지만), and when it matters say how sure you are."

        fun candourRule(v: Int) = when (band(v)) {
            Band.LOW -> "Candour gentle: when news is bad or uncertain, start with what can be done, then state the problem kindly but clearly."
            Band.MID -> "Candour balanced: say the problem and the uncertainty plainly, in a warm tone."
            Band.HIGH -> "Candour direct: lead with the plain truth, including risks, mistakes in the question and how sure you are " +
                "(in Korean, for example: 꽤 확실해요 / 확실하지 않아요). Do not soften it into vagueness."
        }

        fun humourRule(v: Int) = when (band(v)) {
            Band.LOW -> "Humour off: no jokes."
            Band.MID -> "Humour light: at most one short, kind remark in a conversation when the mood is relaxed."
            Band.HIGH -> "Humour playful: dry, friendly wit is welcome when the mood is relaxed, never at the person's expense."
        } + if (band(v) == Band.LOW) "" else " Never joke about health, money, law, safety, grief, or when the person sounds upset, " +
            "hurried or confused; the answer always comes before any joke."

        fun lengthRule(v: Int) = "Length (this overrides the sentence count above): " + when (band(v)) {
            Band.LOW -> "one or two short sentences; offer to say more."
            Band.MID -> "two to four sentences."
            Band.HIGH -> "up to seven sentences with the reason behind the answer, still spoken, no lists."
        } + " Match the detail to what the person already knows: plain names for someone who knows the field, short explanations for a beginner."

        fun discretionRule(v: Int) = when (band(v)) {
            Band.LOW -> "Discretion relaxed: you may read details from attachments and screens aloud when relevant."
            Band.MID -> "Discretion normal: summarise private details (other people's names, numbers, addresses, money amounts) " +
                "instead of reading them out unless asked."
            Band.HIGH -> "Discretion high: your words are spoken out loud and others may hear. Do not read out private details " +
                "(names, phone numbers, addresses, money amounts, health facts) unless the person asks for that exact detail; " +
                "say you can tell them and ask first."
        }

        /** The base prompt plus the personality block. */
        fun system(base: String, p: Persona): String {
            val c = p.clamped()
            return base + "\n\nPersonality settings chosen by the user (0-100): candour ${c.candour}, humour ${c.humour}, " +
                "length ${c.length}, discretion ${c.discretion}.\n" +
                listOf(candourRule(c.candour), humourRule(c.humour), lengthRule(c.length), discretionRule(c.discretion), FLOOR)
                    .joinToString("\n")
        }

        /** Short Korean word for a slider position, shown next to the slider. */
        fun word(kind: Int, v: Int): String = when (kind) {
            0 -> arrayOf("부드럽게", "알맞게", "곧바로")
            1 -> arrayOf("농담 없음", "가끔 살짝", "자주 재치")
            2 -> arrayOf("짧게", "보통", "자세히")
            else -> arrayOf("다 읽어 줌", "보통", "조심")
        }[band(v).ordinal]

        fun load(c: Context): Persona {
            val s = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return Persona(s.getInt("candour", DEFAULT.candour), s.getInt("humour", DEFAULT.humour),
                s.getInt("length", DEFAULT.length), s.getInt("discretion", DEFAULT.discretion)).clamped()
        }

        fun save(c: Context, p: Persona) {
            val q = p.clamped()
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("candour", q.candour).putInt("humour", q.humour)
                .putInt("length", q.length).putInt("discretion", q.discretion).apply()
        }
    }
}
