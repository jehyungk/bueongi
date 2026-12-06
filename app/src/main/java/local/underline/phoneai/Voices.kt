package local.underline.phoneai

import java.util.Locale

/**
 * 2.1: the app's voice should sound like a person. Pure, JVM-tested.
 *
 * Official: TextToSpeech.getVoices() / setVoice(Voice); Voice reference, https://developer.android.com/reference/android/speech/tts/Voice —
 * QUALITY_VERY_HIGH = 500 "Very high, almost human-indistinguishable quality of speech synthesis", QUALITY_HIGH 400,
 * LATENCY_* levels, isNetworkConnectionRequired(), features containing TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED when
 * the voice data is not on the phone. playSilentUtterance(durationInMs, queueMode, id) for pauses between sentences.
 * Network voices send the text to the voice engine's server, so they are off unless the person turns them on
 * (our rule: our data stays on the phone unless the person chooses).
 */
object Voices {
    data class V(val name: String, val locale: Locale, val quality: Int, val latency: Int, val network: Boolean, val installed: Boolean)

    /** Pause between sentences, ms. Our value (a short breath); not taken from a measured human study → 확인 안 됨. */
    const val SENTENCE_PAUSE_MS = 220L

    /** Best voice for [want]: the person's pick if usable, else same language, installed, offline unless allowed,
     *  same country first, highest quality, then lower latency. null when none fits (engine default is kept). */
    fun pick(all: List<V>, want: Locale, allowNetwork: Boolean, preferred: String? = null): V? {
        val usable = all.filter { it.locale.language == want.language && it.installed && (allowNetwork || !it.network) }
        preferred?.let { p -> usable.firstOrNull { it.name == p }?.let { return it } }
        return usable.sortedWith(compareByDescending<V> { it.locale.country == want.country }
            .thenByDescending { it.quality }.thenBy { it.latency }.thenBy { it.name }).firstOrNull()
    }

    /** Ranked list for the chooser (same order as pick). */
    fun ranked(all: List<V>, want: Locale, allowNetwork: Boolean): List<V> =
        all.filter { it.locale.language == want.language && it.installed && (allowNetwork || !it.network) }
            .sortedWith(compareByDescending<V> { it.locale.country == want.country }.thenByDescending { it.quality }.thenBy { it.latency })

    fun label(v: V): String {
        val q = when { v.quality >= 500 -> "아주 자연스러움"; v.quality >= 400 -> "자연스러움"; v.quality >= 300 -> "보통"; else -> "기계 같음" }
        return "$q · ${v.locale.getDisplayCountry(Locale.KOREAN).ifEmpty { v.locale.getDisplayLanguage(Locale.KOREAN) }}" +
            (if (v.network) " · 인터넷" else "") + " · ${v.name}"
    }

    /** Sentences to speak one by one with a short pause between, so the voice breathes like a person. */
    fun sentences(text: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        for ((i, ch) in text.withIndex()) {
            sb.append(ch)
            // 3.1: an ending counts only before a space or the end, so "3.5달러" is not cut into "3." and "5달러".
            if (ch in ".!?。！？…\n" && (i + 1 == text.length || text[i + 1].isWhitespace())) { sb.toString().trim().takeIf { it.isNotEmpty() && it.any(Char::isLetterOrDigit) }?.let { out += it }; sb.clear() }
        }
        sb.toString().trim().takeIf { it.isNotEmpty() }?.let { out += it }
        return out.ifEmpty { listOf(text.trim()) }.filter { it.isNotEmpty() }
    }
}
