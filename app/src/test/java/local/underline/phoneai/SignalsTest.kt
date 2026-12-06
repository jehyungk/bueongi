package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Signals for the particle layer: levels, smoothing, phases, reduced motion, listeners. No device. */
class SignalsTest {
    @Test fun micMapping() {
        assertEquals(0f, Signals.micLevel(-5f), 1e-6f)
        assertEquals(0.5f, Signals.micLevel(4f), 1e-6f)
        assertEquals(1f, Signals.micLevel(20f), 1e-6f)
    }

    @Test fun pcmLevelFullScaleAndSilence() {
        assertEquals(0f, Signals.pcmLevel(ByteArray(100)), 1e-6f)
        val loud = ByteArray(100).also { for (i in 0 until 50) { it[i * 2] = 0xff.toByte(); it[i * 2 + 1] = 0x7f } } // +32767
        assertTrue(Signals.pcmLevel(loud) > 0.99f)
    }

    @Test fun envelopeRisesFastFallsSlow() {
        val up = Signals.smooth(0f, 1f)
        val down = Signals.smooth(1f, 0f)
        assertTrue(up > 0.5f && down > 0.8f)
    }

    @Test fun phasesClearOtherLevels() {
        val s = Signals()
        s.phase(Signals.Phase.LISTENING); s.mic(10f)
        assertTrue(s.snapshot.mic > 0f)
        s.phase(Signals.Phase.THINKING)
        assertEquals(0f, s.snapshot.mic, 0f)
    }

    @Test fun reducedMotionPublishesNoLevels() {
        val s = Signals().apply { reducedMotion = { true } }
        s.phase(Signals.Phase.LISTENING); s.mic(10f)
        assertEquals(0f, s.snapshot.mic, 0f); assertTrue(s.snapshot.reducedMotion)
    }

    @Test fun touchShowTargetAndListener() {
        val s = Signals()
        var seen: Signals.Snapshot? = null
        s.add { seen = it }
        s.touch(0.25f, 1.5f)
        assertEquals(Signals.Phase.TOUCH, seen!!.phase); assertEquals(1f, seen!!.touchY, 0f)
        s.show(Signals.Shown.PDF); assertEquals(Signals.Shown.PDF, s.snapshot.shown)
        s.target(0.1f, 0.2f, 0.3f, 0.4f, confirm = true)
        assertEquals(Signals.Phase.CONFIRM, s.snapshot.phase); assertEquals(0.3f, s.snapshot.target!![2], 0f)
        s.phase(Signals.Phase.IDLE); assertNull(s.snapshot.target)
    }
}
