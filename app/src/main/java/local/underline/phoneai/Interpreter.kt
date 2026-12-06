package local.underline.phoneai

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure parts of the two-way interpreter (Korean ↔ the other person's language), JVM-testable.
 *
 * Languages (1.2): every language in ML Kit's
 * translation list (https://developers.google.com/ml-kit/language/translation/translation-language-support, read 2026-11-30:
 * 59 codes) so the same list works online (Claude) and offline (ML Kit on-device models), plus regional variants where locals
 * speak differently (English, Spanish, Portuguese, French, Arabic). Chinese: Mandarin (zh-CN) only, for interpreting only;
 * recognition, translation and voice stay with non-China providers (the phone's speech service, Claude, ML Kit).
 * Names come from the phone's own locale data (java.util.Locale display names), so each language shows in Korean and in
 * its own script ("Español (México)", "العربية"), as Claude's guide asks: "Use native scripts".
 * Speech tags are BCP-47 tags as RecognizerIntent.EXTRA_LANGUAGE asks ("an IETF language tag (as defined by BCP 47)",
 * https://developer.android.com/reference/android/speech/RecognizerIntent).
 */
data class Lang(val tag: String, val mlkit: String) {
    val locale: Locale get() = Locale.forLanguageTag(tag)
    /** Korean name, with the region only when the list has more than one variant ("스페인어(멕시코)"). */
    val name: String get() = Interpreter.displayName(this, Locale.KOREAN)
    /** The language's own name in its own script ("Español (México)", "中文"). */
    val native: String get() = Interpreter.displayName(this, locale)
    /** Written right to left (Arabic, Hebrew, Persian, Urdu in our list): paragraphs align right, labels 2sp larger. */
    val rtl: Boolean get() = locale.language in Interpreter.RTL
}

data class Turn(val fromKorean: Boolean, val original: String, val translated: String, val how: String)

object Interpreter {
    val KOREAN = Lang("ko-KR", "ko")

    /** Right-to-left languages in our list ("he" is "iw" on older Java). */
    val RTL = setOf("ar", "he", "iw", "fa", "ur")

    /**
     * Languages whose letters stay inside a font's normal height: Latin without stacked marks, Cyrillic, Greek, Georgian,
     * Chinese, Japanese, Korean. Their bubbles get one fixed, loose line height so a mixed bubble keeps one rhythm. The
     * others (Thai, the Indian scripts, Arabic script, Hebrew, Vietnamese with stacked marks) keep Android's taller lines.
     */
    private val EVEN = setOf("ko", "ja", "zh", "en", "es", "fr", "de", "it", "pt", "nl", "sv", "da", "nb", "no", "fi", "is",
        "et", "lv", "lt", "pl", "cs", "sk", "sl", "hr", "hu", "ro", "bg", "ru", "uk", "be", "mk", "sq", "tr", "id", "ms",
        "fil", "tl", "ca", "gl", "cy", "ga", "mt", "sw", "af", "ht", "eo", "el", "ka")

    fun evenScript(l: Lang) = l.locale.language in EVEN

    /** Most asked first (the picker shows these on top), then every other ML Kit language. en-US stays the default. */
    val COMMON = listOf("en-US", "ja-JP", "zh-CN", "es-ES", "fr-FR", "de-DE", "vi-VN", "th-TH", "id-ID", "ru-RU")

    val OTHERS: List<Lang> = listOf(
        Lang("en-US", "en"), Lang("en-GB", "en"), Lang("en-AU", "en"), Lang("en-IN", "en"),
        Lang("ja-JP", "ja"), Lang("zh-CN", "zh"),
        Lang("es-ES", "es"), Lang("es-MX", "es"), Lang("fr-FR", "fr"), Lang("fr-CA", "fr"), Lang("de-DE", "de"),
        Lang("it-IT", "it"), Lang("pt-BR", "pt"), Lang("pt-PT", "pt"), Lang("vi-VN", "vi"), Lang("th-TH", "th"),
        Lang("id-ID", "id"), Lang("ms-MY", "ms"), Lang("fil-PH", "tl"), Lang("ru-RU", "ru"), Lang("uk-UA", "uk"),
        Lang("tr-TR", "tr"), Lang("ar-SA", "ar"), Lang("ar-EG", "ar"), Lang("he-IL", "he"), Lang("fa-IR", "fa"),
        Lang("ur-PK", "ur"), Lang("hi-IN", "hi"), Lang("bn-BD", "bn"), Lang("ta-IN", "ta"), Lang("te-IN", "te"),
        Lang("kn-IN", "kn"), Lang("mr-IN", "mr"), Lang("gu-IN", "gu"), Lang("nl-NL", "nl"), Lang("pl-PL", "pl"),
        Lang("cs-CZ", "cs"), Lang("sk-SK", "sk"), Lang("hu-HU", "hu"), Lang("ro-RO", "ro"), Lang("bg-BG", "bg"),
        Lang("el-GR", "el"), Lang("sv-SE", "sv"), Lang("da-DK", "da"), Lang("nb-NO", "no"), Lang("fi-FI", "fi"),
        Lang("is-IS", "is"), Lang("et-EE", "et"), Lang("lv-LV", "lv"), Lang("lt-LT", "lt"), Lang("hr-HR", "hr"),
        Lang("sl-SI", "sl"), Lang("mk-MK", "mk"), Lang("sq-AL", "sq"), Lang("be-BY", "be"), Lang("ka-GE", "ka"),
        Lang("ca-ES", "ca"), Lang("gl-ES", "gl"), Lang("cy-GB", "cy"), Lang("ga-IE", "ga"), Lang("mt-MT", "mt"),
        Lang("sw-KE", "sw"), Lang("af-ZA", "af"), Lang("ht-HT", "ht"), Lang("eo", "eo"),
    )

    /** Display name from the phone's locale data; the region is added only when the list has that language twice or more. */
    fun displayName(l: Lang, inLocale: Locale): String {
        val loc = l.locale
        val variants = OTHERS.count { it.locale.language == loc.language }
        val base = loc.getDisplayLanguage(inLocale).ifEmpty { l.tag }
        val region = loc.getDisplayCountry(inLocale)
        val s = if (variants > 1 && region.isNotEmpty()) "$base($region)" else base
        return s.replaceFirstChar { if (it.isLowerCase()) it.titlecase(inLocale) else it.toString() }
    }

    /** Picker order: the common ones, then the rest in Korean dictionary order. */
    fun pickerOrder(): List<Lang> {
        val common = COMMON.mapNotNull { t -> OTHERS.firstOrNull { it.tag == t } }
        val coll = java.text.Collator.getInstance(Locale.KOREAN)
        return common + OTHERS.filter { it !in common }.sortedWith { a, b -> coll.compare(a.name, b.name) }
    }

    /** A language the speech service detected ("fr-FR", "fr"), matched to our list: same tag first, else same language. */
    fun match(detected: String?): Lang? {
        if (detected.isNullOrBlank()) return null
        val d = Locale.forLanguageTag(detected)
        return OTHERS.firstOrNull { it.locale == d } ?: OTHERS.firstOrNull { it.locale.language == d.language }
    }

    /** How many earlier turns go along as context, so pronouns and short answers ("yes, two") translate right. */
    const val CONTEXT_TURNS = 4

    /**
     * Claude's multilingual guide (https://platform.claude.com/docs/en/build-with-claude/multilingual-support, read 2026-11-30):
     * name both languages ("Translate the user's message from German to Korean"), ask for "idiomatic speech as if it were a
     * native speaker", and "Consider cultural context" — so the region is named and politeness follows local norms.
     */
    fun system(from: Lang, to: Lang): String {
        val region = to.locale.getDisplayCountry(Locale.ENGLISH)
        val where = if (region.isEmpty()) "" else " as people in $region actually say it"
        return "You are a professional consecutive interpreter helping a Korean traveller talk face to face with a local person. " +
            "Translate the speaker's words from ${from.locale.getDisplayName(Locale.ENGLISH)} (${from.tag}) into " +
            "${to.locale.getDisplayName(Locale.ENGLISH)} (${to.tag}), written in its native script. " +
            "Use idiomatic speech as if you were a native speaker$where: natural spoken words, never word-for-word or textbook phrasing. " +
            "Match the politeness a local would use with a stranger (for Korean, polite 존댓말), keep the same meaning and tone, " +
            "and keep names, numbers, prices, times and addresses exactly. Output only the translation as it should be spoken aloud: " +
            "no notes, quotes, romanisation or explanations. If the words are unclear or cut off, translate what is there; never invent " +
            "missing content. Earlier lines of the conversation, if given, are only context for pronouns and short answers; do not translate them again."
    }

    /** Messages API request body for one utterance. Thinking stays adaptive; effort per ClaudeApi.INTERPRET. */
    fun body(text: String, from: Lang, to: Lang, history: List<Turn>, choice: ModelChoice = ClaudeApi.INTERPRET.first()): String {
        val ctx = history.takeLast(CONTEXT_TURNS).joinToString("\n") { t ->
            val who = if (t.fromKorean) "Korean traveller" else "Local person"
            "$who: ${t.original} => ${t.translated}"
        }
        val user = (if (ctx.isEmpty()) "" else "<context>\n$ctx\n</context>\n") + "<speech>\n${text.trim()}\n</speech>"
        return JSONObject()
            .put("model", choice.id)
            .put("max_tokens", choice.maxTokens)
            .put("output_config", JSONObject().put("effort", choice.effort))
            .put("system", system(from, to))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
            .toString()
    }

    /** Remove wrapping quotes or tags a model sometimes adds, so TextToSpeech does not read them. */
    fun clean(s: String): String = s.trim()
        .removePrefix("<speech>").removeSuffix("</speech>").trim()
        .trim('"', '“', '”', '「', '」').trim()

    /**
     * Short line for the screen (1.2): everything works, what does not work, or not known yet. The full line (offlineLine)
     * is one tap away, so the screen stays short and nothing is hidden.
     */
    fun offlineSummary(other: Lang, listenKo: Boolean?, listenOther: Boolean?, translate: Boolean?, speakKo: Boolean?, speakOther: Boolean?): String {
        val parts = listOf("한국어 듣기" to listenKo, "${other.name} 듣기" to listenOther, "번역" to translate,
            "한국어 읽어 주기" to speakKo, "${other.name} 읽어 주기" to speakOther)
        val no = parts.filter { it.second == false }.map { it.first }
        return when {
            no.isNotEmpty() -> "인터넷 없이 안 되는 것: ${no.joinToString(", ")}"
            parts.all { it.second == true } -> "인터넷 없이도 다 돼요"
            else -> "인터넷 없이 되는지 아직 몰라요"
        }
    }

    /** One line for the screen: which parts work without internet for this pair, as measured on the phone. */
    fun offlineLine(other: Lang, listenKo: Boolean?, listenOther: Boolean?, translate: Boolean?, speakKo: Boolean?, speakOther: Boolean?): String {
        fun m(b: Boolean?) = when (b) { true -> "됨"; false -> "안 됨"; null -> "모름" }
        return "인터넷 없이: 듣기 한국어 ${m(listenKo)}, ${other.name} ${m(listenOther)} · " +
            "번역 ${m(translate)} · 말하기 한국어 ${m(speakKo)}, ${other.name} ${m(speakOther)}"
    }
}
