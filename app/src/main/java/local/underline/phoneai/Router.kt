package local.underline.phoneai

/**
 * Chooses, for one request, which side pays and which model answers. Pure and JVM-tested.
 *
 *  - Plan side vs API key: Claude Agent SDK overview (code.claude.com/docs/en/agent-sdk/overview, read 2026-11-29):
 *    third-party products use API key authentication, not claude.ai login → the app never
 *    holds plan login or tokens. Code work goes to a Claude Code window (plan side) as a shared queue line; no API call.
 *  - Model by difficulty: Models overview — Haiku 5.5 "For high-volume, latency-sensitive tasks", Sonnet 5.5 "The best
 *    combination of speed and intelligence", Opus 5.5 "start with Claude Opus 5.5 for most workloads"; Effort page —
 *    Haiku "Use low ... for chat", Sonnet "For chat and other latency-sensitive work, start with medium or low".
 *  - Prompt caching: Prompt caching page — automatic caching is "a single cache_control field at the top level";
 *    "512 tokens" minimum for these models; "Shorter prompts cannot be cached, even if marked with cache_control";
 *    Pricing — "5-minute cache write 1.25x base input price", hits much cheaper → cache only when the reused prefix is
 *    long enough to pass the minimum with margin (our token estimate is rough), never on a one-off request.
 *  - Batch: Batch processing page — "well-suited to tasks that do not require immediate responses", "most batches
 *    completing within 1 hour", "Batches expire if processing does not complete within 24 hours"; Pricing — "50 percent
 *    discount" → only for a deliverable the person marks 급하지 않음.
 */
object Router {
    enum class Mode { ASK, HANDOVER, CODE }

    data class Route(
        val usesApi: Boolean,
        val choice: ModelChoice?,
        val batch: Boolean,
        val cache: Boolean,
        val reason: String,
    )

    val HAIKU_LOW = ModelChoice("claude-haiku-5-5", "하이쿠 5.5", "low", 2000, "")
    val SONNET_LOW = ModelChoice("claude-sonnet-5-5", "소넷 5.5", "low", 4000, "")
    val SONNET_MED = ModelChoice("claude-sonnet-5-5", "소넷 5.5", "medium", 8000, "")
    val OPUS_MED = ModelChoice("claude-opus-5-5", "오푸스 5.5", "medium", 16000, "")
    val OPUS_HANDOVER = ModelChoice("claude-opus-5-5", "오푸스 5.5", "medium", 32000, "")

    /** Words that usually mean the request needs reasoning, not a quick fact. */
    private val HARD = listOf("분석", "비교", "계획", "계산", "설계", "검토", "법", "계약", "세금", "왜", "전략", "증명", "코드", "오류", "단계")

    /** Rough token estimate: about 2 characters per token for Korean-heavy text (our estimate, not Anthropic's). */
    fun estimateTokens(chars: Int): Int = (chars + 1) / 2

    /** Cache from about 1,024 estimated tokens: twice the official 512 minimum, because the estimate is rough. */
    const val CACHE_FROM_TOKENS = 1024

    fun route(mode: Mode, text: String, deep: Boolean, notUrgent: Boolean, historyChars: Int = 0): Route = when (mode) {
        Mode.CODE -> Route(false, null, false, false,
            "코드 일은 클로드 코드 창이 요금제로 해요. 여기서는 일감 한 줄만 만들어 보내요(열쇠 안 씀, 돈 안 듦).")
        Mode.HANDOVER -> Route(true, OPUS_HANDOVER, notUrgent, false,
            if (notUrgent) "완성된 결과물이라 오푸스 5.5, 급하지 않으니 묶음 처리로 반값(보통 1시간 안, 늦으면 24시간)."
            else "완성된 결과물이라 오푸스 5.5로 바로 만들어요.")
        Mode.ASK -> {
            val t = text.trim()
            val hard = HARD.any { it in t }
            val cache = estimateTokens(historyChars + t.length) >= CACHE_FROM_TOKENS
            val c = when {
                deep -> OPUS_MED
                t.length > 400 || (hard && t.length > 40) -> SONNET_MED
                hard -> SONNET_LOW
                t.length <= 80 -> HAIKU_LOW
                else -> SONNET_LOW
            }
            val why = when (c) {
                OPUS_MED -> "‘깊게 생각’을 켜서 오푸스 5.5"
                SONNET_MED -> "길거나 생각이 필요한 질문이라 소넷 5.5(보통)"
                SONNET_LOW -> "보통 질문이라 소넷 5.5(빠르게)"
                else -> "짧은 질문이라 가장 싼 하이쿠 5.5"
            }
            Route(true, c, false, cache, why + if (cache) ", 앞 대화가 길어 캐시로 다시 읽어요" else "")
        }
    }
}
