package local.underline.phoneai

/**
 * Local cost of one reply, in micro-dollars (1 USD = 1,000,000), from the response "usage" counts.
 *
 * Anthropic "Pricing", https://platform.claude.com/docs/en/about-claude/pricing (read 2026-11-29), per million tokens:
 *   Fable 5.2  input $8, output $40, 5m cache write $10, cache hit $0.20
 *   Opus 5.5   input $4, output $20, 5m cache write $5,  cache hit $0.20
 *   Sonnet 5.5 input $2, output $10, 5m cache write $2.50, cache hit $0.10
 *   Haiku 5.5  input $0.10, output $0.50, 5m cache write $0.125, cache hit $0.01 ("for prompts up to 100,000 tokens";
 *              over 100,000: $0.50 / $2.50 / $0.625 / $0.05)
 *   "The Batch API allows asynchronous processing of large volumes of requests with a 50 percent discount on both
 *   input and output tokens"; "These multipliers stack with other pricing modifiers, including the Batch API discount".
 * Thinking tokens are part of output_tokens. This is our own estimate for the meter; the Console bill is the truth.
 */
object Pricing {
    /** USD per million tokens: input, output, 5-minute cache write, cache hit. */
    data class Rate(val input: Double, val output: Double, val write: Double, val hit: Double)

    private val RATES = mapOf(
        "claude-fable-5-2" to Rate(8.0, 40.0, 10.0, 0.20),
        "claude-opus-5-5" to Rate(4.0, 20.0, 5.0, 0.20),
        "claude-sonnet-5-5" to Rate(2.0, 10.0, 2.50, 0.10),
        "claude-haiku-5-5" to Rate(0.10, 0.50, 0.125, 0.01),
    )
    private val HAIKU_LONG = Rate(0.50, 2.50, 0.625, 0.05)

    fun rate(model: String, promptTokens: Long): Rate? {
        val id = RATES.keys.firstOrNull { model.startsWith(it) } ?: return null
        return if (id == "claude-haiku-5-5" && promptTokens > 100_000) HAIKU_LONG else RATES[id]
    }

    /** null when the model is not in our table (the meter then says it could not count). */
    fun micros(model: String, u: ClaudeApi.Usage, batch: Boolean = false): Long? {
        val prompt = u.input + u.cacheWrite + u.cacheRead
        val r = rate(model, prompt) ?: return null
        val usd = (u.input * r.input + u.output * r.output + u.cacheWrite * r.write + u.cacheRead * r.hit) / 1_000_000.0
        return Math.round(usd * (if (batch) 0.5 else 1.0) * 1_000_000.0)
    }

    /** Two decimals like a bill; below one cent four decimals so a single cheap call is still visible. */
    fun usd(micros: Long): String = if (micros == 0L || micros >= 10_000) "%.2f달러".format(micros / 1_000_000.0) else "%.4f달러".format(micros / 1_000_000.0)
}
