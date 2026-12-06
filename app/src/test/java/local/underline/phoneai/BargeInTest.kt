package local.underline.phoneai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Speech-onset detector for voice barge-in. No device. */
class BargeInTest {
    private fun run(levels: List<Float>): Boolean { val o = BargeIn.Onset(); return levels.any { o.feed(it) } }

    @Test fun quietRoomNeverTriggers() = assertFalse(run(List(200) { 0.005f }))

    @Test fun residualEchoBelowRatioDoesNotTrigger() = assertFalse(run(List(15) { 0.01f } + List(100) { 0.025f }))

    // 3.6: a person must talk for 0.4 s (20 frames) now; 0.2 s is no longer enough (the Fold7 stopped answers on echo).
    @Test fun voiceForFourHundredMsTriggers() = assertTrue(run(List(15) { 0.01f } + List(20) { 0.2f }))
    @Test fun twoHundredMsNoLongerTriggers() = assertFalse(run(List(15) { 0.01f } + List(10) { 0.2f } + List(20) { 0.01f }))

    @Test fun shortClickDoesNotTrigger() = assertFalse(run(List(15) { 0.01f } + List(5) { 0.5f } + List(50) { 0.01f }))

    @Test fun calibrationFramesNeverTrigger() = assertFalse(run(List(15) { 0.9f }))
}
