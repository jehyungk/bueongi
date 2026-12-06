package local.underline.phoneai

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor

/**
 * Voice barge-in ("끼어들면 멈춤"). While the phone speaks, a small recorder of our own listens with
 * echo cancellation; when a person starts talking it calls back, and TalkActivity stops the voice and hands over to the
 * normal speech recognizer. Touch barge-in stays as it was.
 *
 * Official references (read 2026-11-30):
 *  - MediaRecorder.AudioSource.VOICE_COMMUNICATION — "Microphone audio source tuned for voice communications such as VoIP.
 *    It will for instance take advantage of echo cancellation or automatic gain control if available."
 *  - AcousticEchoCanceler — isAvailable(); "specify the audio session ID of this AudioRecord when creating the
 *    AcousticEchoCanceler" → create(record.audioSessionId). NoiseSuppressor the same way.
 * Only turned on when the phone reports an echo canceller; without one the phone would hear itself.
 * 확인 안 됨: how well the Fold7's echo canceller removes the phone's own voice (not run on the device).
 */
class BargeIn {
    /** Speech-onset detector on frame levels (0..1). Pure, JVM-tested. */
    /**
     * 3.6: stricter than 2.4 — 0.4 s (20 frames of 20 ms, was 0.2 s)
     * at 5× the room's level (was 3×) and at least 0.05 (was 0.02), so the phone's own voice coming back from its speaker
     * is less likely to count as a person. Our numbers, not from an official page.
     */
    class Onset(private val calibFrames: Int = 15, private val holdFrames: Int = 20, private val ratio: Float = 5f, private val minLevel: Float = 0.05f) {
        private val floor = mutableListOf<Float>()
        private var above = 0
        fun feed(level: Float): Boolean {
            if (floor.size < calibFrames) { floor += level; return false }
            val base = floor.sorted()[floor.size / 2]
            above = if (level > maxOf(base * ratio, minLevel)) above + 1 else 0
            return above >= holdFrames
        }
    }

    @Volatile private var running = false
    private var thread: Thread? = null

    companion object {
        const val RATE = 16_000
        const val FRAME = RATE / 50          // 20 ms
        fun supported(): Boolean = AcousticEchoCanceler.isAvailable()
        /** 3.6: off unless the person turns it on in 설정 (it stopped answers on the Fold7). */
        const val DEFAULT_ON = false
    }

    /** Starts listening for a voice; [onVoice] is called once from the recorder thread. Needs RECORD_AUDIO already granted. */
    @SuppressLint("MissingPermission")
    fun start(onVoice: () -> Unit) {
        if (running || !supported()) return
        running = true
        thread = Thread {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(min, FRAME * 4))
            } catch (e: Exception) { running = false; return@Thread }
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); running = false; return@Thread }
            val aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            // 3.6: no working echo canceller on this recording → do not listen at all (it would hear the phone itself).
            if (aec == null || !aec.enabled) { aec?.release(); rec.release(); running = false; return@Thread }
            val ns = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } else null
            val buf = ByteArray(FRAME * 2)
            val onset = Onset()
            try {
                rec.startRecording()
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    if (onset.feed(Signals.pcmLevel(if (n == buf.size) buf else buf.copyOf(n)))) { running = false; onVoice() }
                }
            } catch (e: Exception) {
                running = false
            } finally {
                try { rec.stop() } catch (e: Exception) {}
                aec?.release(); ns?.release(); rec.release()
            }
        }.apply { name = "barge-in"; start() }
    }

    fun stop() { running = false }
}
