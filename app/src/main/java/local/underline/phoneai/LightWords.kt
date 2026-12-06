package local.underline.phoneai

/**
 * What a screen reader hears about the talk screen's light, so a person who cannot see it
 * still knows what it shows.
 *
 * - The light's state goes into its description and is announced without moving the screen reader's focus, the way W3C
 *   WCAG 2.2 4.1.3 asks for status messages ("presented to the user by assistive technologies without receiving focus"):
 *   the view is a polite live region (TalkActivity).
 * - Words say what the light means, not how it looks (Android "Make apps more accessible": "Use descriptions to convey the
 *   purpose and result of the interaction, not the visual details."). A shape the light holds (a person, a car, a photo's
 *   outline) is added to the description while it is held.
 * - Announcements happen only while the phone itself is silent: while the app's own voice speaks, its words already say
 *   what the speaking wave and the shapes mean, and a second voice on top would hide both (and the app stops its voice
 *   when another sound takes the speaker, TalkActivity.focusLost). Whether TalkBack on a phone really stays quiet then is
 *   not checked on a device (확인 안 됨).
 */
object LightWords {
    /** What the light is doing now, said after its name. */
    fun state(s: Talk.State) = when (s) {
        Talk.State.IDLE -> "쉬는 중"
        Talk.State.LISTENING -> "듣는 중"
        Talk.State.THINKING -> "생각하는 중"
        Talk.State.SPEAKING -> "말하는 중"
    }

    /** What a tap on the light or on the round voice button does now (the voice button shows a send arrow while listening). */
    fun action(s: Talk.State) = when (s) {
        Talk.State.IDLE -> "말하기"
        Talk.State.LISTENING -> "보내기"
        Talk.State.THINKING -> "멈추기"
        Talk.State.SPEAKING -> "말 멈추고 듣기"
    }

    /**
     * The light's whole description: name, state, the shape it holds, and a line that was shown but not said aloud.
     * "모양" is added once: 3.8 word shapes already arrive as "고양이 모양" (TalkActivity.showWord), so adding it
     * again would read "고양이 모양 모양".
     */
    fun describe(s: Talk.State, shown: String? = null, note: String? = null): String = buildString {
        append("인공지능, ").append(state(s))
        val held = shown?.trim()
        if (!held.isNullOrEmpty()) append(", ").append(held).append(if (held.endsWith("모양")) "" else " 모양")
        if (!note.isNullOrBlank()) append(". ").append(note)
    }

    /** True when a change may be announced: never while the app speaks or is about to speak. */
    fun announce(s: Talk.State, voiceComing: Boolean) = s != Talk.State.SPEAKING && !voiceComing
}
