package local.underline.phoneai

/**
 * 3.1: when to try a failed Claude call again, pure and JVM-tested.
 * Anthropic "Errors", https://platform.claude.com/docs/en/api/errors (read 2026-11-30):
 *  - "Without the SDK, follow `x-should-retry` and `retry-after` in your own code and use backoff and a retry limit."
 *  - "the SDK retries a failed request up to two times (three attempts in all)."
 *  - "Otherwise, the SDK retries connection errors, timeouts, and the statuses 408, 409, 429, and 500 and above."
 *  - "If the response has a `retry-after` header, the SDK waits as long as the header says."
 *    "Otherwise, it uses exponential backoff from 0.5 to 8 seconds."
 *  - "A tier spend-cap 429 has no `retry-after` header and keeps failing until access resumes." → a 429 without
 *    retry-after is not tried again.
 * Our own limit: a person is waiting on a phone, so a wait longer than [MAX_WAIT_MS] is not done; the plain-Korean
 * error is shown instead and the person can press again.
 */
object Retry {
    const val MAX_RETRIES = 2
    const val MAX_WAIT_MS = 20_000L

    /** Milliseconds to wait before retry number [attempt] (0-based), or null to stop. code -1 = no connection/timeout. */
    fun delayMs(attempt: Int, code: Int, shouldRetry: String?, retryAfter: String?): Long? {
        if (attempt >= MAX_RETRIES || code in 200..299) return null
        when (shouldRetry?.trim()?.lowercase()) {
            "false" -> return null
            "true" -> {}
            else -> {
                val retryable = code == -1 || code == 408 || code == 409 || code == 429 || code >= 500
                if (!retryable) return null
                if (code == 429 && retryAfter.isNullOrBlank()) return null
            }
        }
        val after = retryAfter?.trim()?.toDoubleOrNull()
        val wait = if (after != null) (after * 1000).toLong() else minOf(8_000L, 500L shl attempt)
        return if (wait in 0..MAX_WAIT_MS) wait else null
    }
}
