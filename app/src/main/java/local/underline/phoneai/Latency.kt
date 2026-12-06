package local.underline.phoneai

import android.content.Context
import java.io.File

/**
 * 3.7: first-sound latency per turn (speech end → first audio), from the moment the speech
 * recognizer reports the end of speech (RecognitionListener.onEndOfSpeech) to the moment the first sentence of the answer
 * starts playing (UtteranceProgressListener.onStart for that sentence). Only the millisecond numbers are kept, in the app's
 * private files (last 200), nothing else and nothing sent anywhere. Shown in 설정 > 기록 > 반응 빠르기.
 */
object Latency {
    private const val FILE = "latency_ms.txt"
    private const val KEEP = 200

    fun record(c: Context, ms: Long) {
        if (ms <= 0 || ms > 120_000) return
        try {
            val f = File(c.filesDir, FILE)
            val old = if (f.isFile) f.readLines().filter { it.isNotBlank() }.takeLast(KEEP - 1) else emptyList()
            f.writeText((old + ms.toString()).joinToString("\n"))
        } catch (e: Throwable) {}
    }

    fun read(c: Context): List<Long> = try { File(c.filesDir, FILE).takeIf { it.isFile }?.readLines()?.mapNotNull { it.trim().toLongOrNull() }.orEmpty() } catch (e: Throwable) { emptyList() }

    /** Plain Korean summary of the numbers: count, middle value, slowest one in ten, last. Pure, JVM-tested. */
    fun summary(ms: List<Long>): String {
        if (ms.isEmpty()) return "아직 잰 것이 없어요. 말로 묻고 대답을 들으면 재요."
        val s = ms.sorted()
        val mid = s[s.size / 2]
        val p90 = s[((s.size - 1) * 9) / 10]
        return "잰 횟수 ${ms.size}번 · 가운데 값 ${sec(mid)} · 느린 열에 하나 ${sec(p90)} · 마지막 ${sec(ms.last())} (말을 마친 때부터 첫 소리까지)"
    }

    private fun sec(ms: Long) = "%.1f초".format(ms / 1000.0)
}
