package local.underline.phoneai

import android.content.Context
import android.content.Intent
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Interpreting without internet, moved out of TalkActivity in 3.2. Same measures as before:
 * on-device recognizer support (SpeechRecognizer.checkRecognitionSupport, API 33+), ML Kit downloaded translation
 * models, installed offline voices (given by the caller). Each translator is closed when its task is done.
 */
class Offline(private val c: Context) {
    enum class Prep { NO_NET, ASK_DATA, WIFI }

    companion object {
        fun can(l: Lang) = try { TranslateLanguage.fromLanguageTag(l.mlkit) != null } catch (e: Throwable) { false }
        /** Each measure gets this long to answer; one that does not is reported as "모름" instead of waiting. */
        const val ANSWER_MS = 6_000L
        /** After this long a download still going is said out loud (it keeps going). */
        const val SLOW_MS = 60_000L

        /** 3.6: what preparing does, from the connection. Pure, JVM-tested. */
        fun plan(online: Boolean, wifi: Boolean) = when { !online -> Prep.NO_NET; !wifi -> Prep.ASK_DATA; else -> Prep.WIFI }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun translator(from: Lang, to: Lang) = Translation.getClient(TranslatorOptions.Builder()
        .setSourceLanguage(checkNotNull(TranslateLanguage.fromLanguageTag(from.mlkit)))
        .setTargetLanguage(checkNotNull(TranslateLanguage.fromLanguageTag(to.mlkit))).build())

    /** Measures what works offline for Korean ↔ [to] and gives one plain line (Interpreter.offlineSummary). */
    fun status(to: Lang, speakKo: Boolean?, speakTo: Boolean?, line: (String) -> Unit) {
        var listenKo: Boolean? = null; var listenTo: Boolean? = null; var translate: Boolean? = null
        var pending = 3
        var said = false
        fun say() { if (!said) { said = true; line(Interpreter.offlineSummary(to, listenKo, listenTo, translate, speakKo, speakTo)) } }
        fun done() { if (--pending == 0) say() }
        // 3.6: a measure that never answers (offline, recognizer busy) must not hold the line back.
        main.postDelayed({ say() }, ANSWER_MS)
        fun listen(l: Lang, set: (Boolean?) -> Unit) {
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(c)) { set(false); done(); return }
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) { set(null); done(); return }
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(c)
            r.checkRecognitionSupport(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, l.tag),
                ContextCompat.getMainExecutor(c), object : RecognitionSupportCallback {
                    override fun onSupportResult(s: RecognitionSupport) {
                        set(s.installedOnDeviceLanguages.any { java.util.Locale.forLanguageTag(it).language == l.locale.language }); r.destroy(); done()
                    }
                    override fun onError(e: Int) { set(null); r.destroy(); done() }
                })
        }
        // 3.6: every measure is guarded — a failure is "모름", never a crash.
        fun safeListen(l: Lang, set: (Boolean?) -> Unit) = try { listen(l, set) } catch (e: Throwable) { set(null); done() }
        safeListen(Interpreter.KOREAN) { listenKo = it }
        safeListen(to) { listenTo = it }
        try {
            RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java)
                .addOnSuccessListener { ms -> val have = ms.map { it.language }.toSet(); translate = "ko" in have && to.mlkit in have; done() }
                .addOnFailureListener { done() }
        } catch (e: Throwable) { done() }
    }

    fun translate(text: String, from: Lang, to: Lang, ok: (String) -> Unit, fail: () -> Unit) {
        val tr = try { translator(from, to) } catch (e: Throwable) { fail(); return }
        try {
            tr.translate(text).addOnSuccessListener { ok(it) }.addOnFailureListener { fail() }.addOnCompleteListener { try { tr.close() } catch (e: Throwable) {} }
        } catch (e: Throwable) { try { tr.close() } catch (x: Throwable) {}; fail() }
    }

    /** Downloads the Korean ↔ [to] pack (Wi-Fi only unless the person agreed to mobile data). */
    fun prepare(to: Lang, wifiOnly: Boolean, done: (Boolean) -> Unit) {
        val tr = try { translator(Interpreter.KOREAN, to) } catch (e: Throwable) { done(false); return }
        try {
            val cond = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
            tr.downloadModelIfNeeded(cond)
                .addOnSuccessListener { done(true) }.addOnFailureListener { done(false) }.addOnCompleteListener { try { tr.close() } catch (e: Throwable) {} }
        } catch (e: Throwable) { try { tr.close() } catch (x: Throwable) {}; done(false) }
    }
}
