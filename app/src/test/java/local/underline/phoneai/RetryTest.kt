package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Retry rules quoted from Anthropic "Errors" (platform.claude.com/docs/en/api/errors), see Retry.kt. */
class RetryTest {
    @Test fun overloadedAndServerErrorsBackOff() {
        assertEquals(500L, Retry.delayMs(0, 529, null, null))
        assertEquals(1000L, Retry.delayMs(1, 500, null, null))
        assertNull(Retry.delayMs(2, 529, null, null))          // two retries, three attempts in all
    }
    @Test fun headerWins() {
        assertNull(Retry.delayMs(0, 500, "false", null))
        assertEquals(500L, Retry.delayMs(0, 400, "true", null))
        assertEquals(3000L, Retry.delayMs(0, 529, null, "3"))
    }
    @Test fun spendCap429WithoutRetryAfterStops() {
        assertNull(Retry.delayMs(0, 429, null, null))
        assertEquals(2000L, Retry.delayMs(0, 429, null, "2"))
    }
    @Test fun requestMistakesAndLongWaitsStop() {
        assertNull(Retry.delayMs(0, 400, null, null)); assertNull(Retry.delayMs(0, 401, null, null))
        assertNull(Retry.delayMs(0, 529, null, "60"))         // longer than a person should wait on a phone
        assertEquals(500L, Retry.delayMs(0, -1, null, null))  // no connection
    }
}
