package local.underline.phoneai

import android.content.Context
import java.time.YearMonth
import java.time.ZoneId

/**
 * API spend kept on this phone only, per calendar month, against a cap the person sets. Counts come from each reply's
 * "usage" (Pricing.micros). It is our estimate; the real bill is in Claude Console. Plan (subscription) usage is not read
 * here — the meter screen links to Claude's own Settings > Usage page instead (support.claude.com "Understanding usage
 * and length limits": "You can see how much you've used ... in Settings > Usage"). No scraping.
 */
class Meter(context: Context) {
    private val prefs = context.getSharedPreferences("meter", Context.MODE_PRIVATE)
    private fun month() = YearMonth.now(ZoneId.systemDefault()).toString()

    fun spentMicros(): Long = prefs.getLong("spent_" + month(), 0L)
    fun capMicros(): Long = prefs.getLong("cap", DEFAULT_CAP)
    fun setCapUsd(usd: Double) = prefs.edit().putLong("cap", Math.round(usd * 1_000_000)).apply()
    fun calls(): Int = prefs.getInt("calls_" + month(), 0)
    fun uncounted(): Int = prefs.getInt("uncounted_" + month(), 0)

    @Synchronized
    fun record(model: String, u: ClaudeApi.Usage, batch: Boolean = false): Long? {
        val m = Pricing.micros(model, u, batch)
        val k = month()
        val e = prefs.edit().putInt("calls_$k", calls() + 1)
        if (m == null) e.putInt("uncounted_$k", uncounted() + 1) else e.putLong("spent_$k", spentMicros() + m)
        e.apply()
        return m
    }

    /** 0 = fine, 1 = past 80 % (warn), 2 = at or past the cap (ask before spending). */
    fun level(): Int = level(spentMicros(), capMicros())

    fun line(): String {
        val cap = capMicros()
        val pct = if (cap > 0) (spentMicros() * 100 / cap) else 0
        return "이번 달 열쇠 요금(휴대폰 계산): ${Pricing.usd(spentMicros())} / 한도 ${Pricing.usd(cap)} ($pct%) · 부른 횟수 ${calls()}번" +
            if (uncounted() > 0) " · 계산 못 한 것 ${uncounted()}번" else ""
    }

    companion object {
        const val DEFAULT_CAP = 20_000_000L // 20 USD until the person sets their own
        const val PLAN_USAGE_URL = "https://claude.ai/settings/usage"
        fun level(spent: Long, cap: Long): Int = when { cap <= 0 -> 0; spent >= cap -> 2; spent * 10 >= cap * 8 -> 1; else -> 0 }
    }
}
