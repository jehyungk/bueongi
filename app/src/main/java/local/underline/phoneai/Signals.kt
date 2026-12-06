package local.underline.phoneai

/**
 * 2.2 — real signals for the particle layer ("점의 말": waiting, the person speaking, thinking, the AI
 * speaking, a touch/barge-in, showing a thing, phone control). This file only measures and publishes; it draws nothing.
 * The particle view reads [snapshot] or registers a [Listener]. Pure Kotlin, JVM-tested.
 *
 * Where each value comes from (official references, read 2026-11-30):
 *  - mic: RecognitionListener.onRmsChanged(rmsdB) — "The sound level in the audio stream has changed. There is no
 *    guarantee that this method will be called." The dB range is not documented, so we map -2..10 dB to 0..1
 *    (our choice, 확인 안 됨 on the Fold7's recognizer).
 *  - AI speaking: UtteranceProgressListener.onAudioAvailable(id, audio) (API 24) — "a copy of what will be synthesized
 *    to the speakers"; "may not be played for some time depending on buffer sizes", so the level can lead the sound a
 *    little. onBeginSynthesis gives the format; we read 16-bit PCM only (others → no level). No Visualizer, so no extra
 *    permission.
 *  - touch: the point where the person touched the light (normalized 0..1 in the view).
 *  - show: the kind of thing attached (photo, PDF, text) or the camera.
 *  - control: the on-screen bounds of the button the phone-control helper pressed (normalized to the screen).
 * Reduced motion: when the system turns animations off, levels are published as 0 so nothing pulses with sound.
 */
class Signals {
    enum class Phase { IDLE, LISTENING, THINKING, SPEAKING, TOUCH, SHOW, CONTROL, CONFIRM }
    enum class Shown { PHOTO, PDF, TEXT, CAMERA }

    data class Snapshot(
        val phase: Phase = Phase.IDLE,
        val mic: Float = 0f,          // 0..1, the person's voice level (smoothed)
        val speak: Float = 0f,        // 0..1, the AI voice level (smoothed)
        val touchX: Float = -1f, val touchY: Float = -1f,   // 0..1 in the light's view, -1 = none
        val shown: Shown? = null,
        val target: FloatArray? = null,  // left, top, right, bottom, 0..1 of the screen
        val reducedMotion: Boolean = false,
        val atMs: Long = 0,
    )

    fun interface Listener { fun onSignals(s: Snapshot) }

    @Volatile var snapshot = Snapshot(); private set
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Listener>()
    var reducedMotion: () -> Boolean = { false }
    var clock: () -> Long = { System.currentTimeMillis() }

    fun add(l: Listener) { listeners += l; l.onSignals(snapshot) }
    fun remove(l: Listener) { listeners -= l }

    private fun emit(s: Snapshot) {
        val r = reducedMotion()
        snapshot = if (r) s.copy(mic = 0f, speak = 0f, reducedMotion = true, atMs = clock()) else s.copy(reducedMotion = false, atMs = clock())
        listeners.forEach { it.onSignals(snapshot) }
    }

    fun phase(p: Phase) = emit(snapshot.copy(phase = p,
        mic = if (p == Phase.LISTENING) snapshot.mic else 0f,
        speak = if (p == Phase.SPEAKING) snapshot.speak else 0f,
        target = if (p == Phase.CONTROL || p == Phase.CONFIRM) snapshot.target else null))

    fun mic(rmsdB: Float) = emit(snapshot.copy(mic = smooth(snapshot.mic, micLevel(rmsdB))))
    fun speak(pcm: ByteArray, pcm16: Boolean) { if (pcm16) emit(snapshot.copy(speak = smooth(snapshot.speak, pcmLevel(pcm)))) }
    fun touch(x: Float, y: Float) = emit(snapshot.copy(phase = Phase.TOUCH, touchX = x.coerceIn(0f, 1f), touchY = y.coerceIn(0f, 1f)))
    fun show(s: Shown?) = emit(snapshot.copy(phase = if (s == null) snapshot.phase else Phase.SHOW, shown = s))
    fun target(l: Float, t: Float, r: Float, b: Float, confirm: Boolean) =
        emit(snapshot.copy(phase = if (confirm) Phase.CONFIRM else Phase.CONTROL, target = floatArrayOf(l, t, r, b).map { it.coerceIn(0f, 1f) }.toFloatArray()))

    companion object {
        const val MIC_DB_LOW = -2f
        const val MIC_DB_HIGH = 10f

        fun micLevel(rmsdB: Float): Float = ((rmsdB - MIC_DB_LOW) / (MIC_DB_HIGH - MIC_DB_LOW)).coerceIn(0f, 1f)

        /** RMS of little-endian 16-bit PCM, 0..1 (full scale = 1). */
        fun pcmLevel(b: ByteArray): Float {
            val n = b.size / 2
            if (n == 0) return 0f
            var sum = 0.0
            for (i in 0 until n) {
                val v = ((b[i * 2 + 1].toInt() shl 8) or (b[i * 2].toInt() and 0xff)).toShort().toDouble() / 32768.0
                sum += v * v
            }
            return Math.sqrt(sum / n).toFloat().coerceIn(0f, 1f)
        }

        /** Fast rise, slower fall (an envelope follower), so the light follows speech without flicker. */
        fun smooth(prev: Float, next: Float, attack: Float = 0.6f, release: Float = 0.15f): Float =
            prev + (next - prev) * (if (next > prev) attack else release)
    }
}
